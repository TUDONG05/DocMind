package com.example.docmind.backend

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.TimeoutCancellationException
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class EmbeddingRequestPolicyTest {
    private class Clock {
        var now = 0L
        val waits = mutableListOf<Long>()
        fun policy() = EmbeddingRequestPolicy({ now }) { duration ->
            waits += duration
            now += duration
        }
    }

    @Test fun serializesConcurrentOperationsAndPacesAttemptStarts() = runBlocking {
        val clock = Clock()
        val policy = clock.policy()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val times = mutableListOf<Long>()
        val first = async {
            policy.execute {
                times += clock.now
                started.complete(Unit)
                release.await()
                "first"
            }
        }
        started.await()
        val second = async { policy.execute { times += clock.now; "second" } }
        yield()
        assertEquals(listOf(0L), times)
        release.complete(Unit)
        assertEquals("first", first.await())
        assertEquals("second", second.await())
        assertEquals(listOf(0L, 2_000L), times)
        assertEquals(listOf(2_000L), clock.waits)
    }

    @Test fun retriesOnlyQuotaWithFiveTenTwentySecondBackoffAndCanSucceed() = runBlocking {
        val clock = Clock()
        var attempts = 0
        val result = clock.policy().execute {
            if (++attempts <= 3) throw EmbeddingQuotaException(null)
            "success"
        }
        assertEquals("success", result)
        assertEquals(4, attempts)
        assertEquals(listOf(5_000L, 10_000L, 20_000L), clock.waits)
    }

    @Test fun exhaustedQuotaHasSharedCooldownAndDoesNotExposeResponse() = runBlocking {
        val clock = Clock()
        val policy = clock.policy()
        var attempts = 0
        val failure = runCatching {
            policy.execute { attempts++; throw EmbeddingQuotaException(null) }
        }.exceptionOrNull() as ApiError
        assertEquals(4, attempts)
        assertEquals(HttpStatusCode.TooManyRequests, failure.status)
        assertEquals("quota", failure.code)
        assertTrue(runCatching { policy.execute { attempts++ } }.exceptionOrNull() is ApiError)
        assertEquals(4, attempts)
        clock.now += 60_000
        policy.execute { attempts++ }
        assertEquals(5, attempts)
    }

    @Test fun honorsNumericRetryAfterAndRejectsHintsAboveSixtySeconds() = runBlocking {
        val clock = Clock()
        var attempts = 0
        clock.policy().execute {
            if (++attempts == 1) throw EmbeddingQuotaException(" 12.5 ")
        }
        assertEquals(listOf(12_500L), clock.waits)
        val longClock = Clock()
        val policy = longClock.policy()
        var longAttempts = 0
        assertTrue(runCatching {
            policy.execute { longAttempts++; throw EmbeddingQuotaException("120") }
        }.exceptionOrNull() is ApiError)
        assertEquals(1, longAttempts)
        assertTrue(longClock.waits.isEmpty())
        longClock.now = 60_001
        assertTrue(runCatching { policy.execute { longAttempts++ } }.exceptionOrNull() is ApiError)
        assertEquals(1, longAttempts)
        longClock.now = 120_000
        policy.execute { longAttempts++ }
        assertEquals(2, longAttempts)
    }

    @Test fun honorsHttpDateRetryAfterUsingWallClockButKeepsMonotonicPacing() = runBlocking {
        val epoch = 1_700_000_000_000L
        fun date(offset: Long) = DateTimeFormatter.RFC_1123_DATE_TIME.format(
            Instant.ofEpochMilli(epoch + offset).atZone(ZoneOffset.UTC))
        for ((offset, expectedWait) in listOf(-10_000L to 5_000L, 12_000L to 12_000L)) {
            val clock = Clock()
            val policy = EmbeddingRequestPolicy({ clock.now }, { epoch + clock.now }) { duration ->
                clock.waits += duration
                clock.now += duration
            }
            var attempts = 0
            policy.execute { if (++attempts == 1) throw EmbeddingQuotaException(date(offset)) }
            assertEquals(listOf(expectedWait), clock.waits)
            assertEquals(2, attempts)
        }
        val clock = Clock()
        val policy = EmbeddingRequestPolicy({ clock.now }, { epoch + clock.now }) { duration ->
            clock.waits += duration
            clock.now += duration
        }
        var calls = 0
        val failure = runCatching {
            policy.execute { calls++; throw EmbeddingQuotaException(date(120_000)) }
        }.exceptionOrNull() as ApiError
        assertEquals("quota", failure.code)
        assertEquals(1, calls)
        assertTrue(clock.waits.isEmpty())
        clock.now = 60_001
        assertTrue(runCatching { policy.execute { calls++ } }.exceptionOrNull() is ApiError)
        assertEquals(1, calls)
        clock.now = 120_000
        policy.execute { calls++ }
        assertEquals(2, calls)
    }

    @Test fun ownDeadlineBecomesQuotaWhileExternalAndChildTimeoutsRemainCancellation() = runBlocking {
        val policy = EmbeddingRequestPolicy(operationTimeoutMillis = 30)
        var calls = 0
        val ownTimeout = runCatching {
            policy.execute { calls++; awaitCancellation() }
        }.exceptionOrNull() as ApiError
        assertEquals(HttpStatusCode.TooManyRequests, ownTimeout.status)
        assertEquals("quota", ownTimeout.code)
        assertEquals(1, calls)
        val fresh = EmbeddingRequestPolicy(operationTimeoutMillis = 1_000)
        val externalTimeout = runCatching {
            withTimeout(30) { fresh.execute { awaitCancellation() } }
        }.exceptionOrNull()
        assertTrue(externalTimeout is TimeoutCancellationException)
        val childTimeout = runCatching {
            EmbeddingRequestPolicy(operationTimeoutMillis = 1_000).execute {
                withTimeout(30) { delay(1_000) }
            }
        }.exceptionOrNull()
        assertTrue(childTimeout is TimeoutCancellationException)
        assertNull(EmbeddingRequestPolicy().execute<String?> { null })
    }

    @Test fun invalidRetryAfterFallsBackAndNonQuotaFailuresNeverRetry() = runBlocking {
        for (hint in listOf("not-a-number", "-1", "NaN")) {
            val clock = Clock()
            var attempts = 0
            clock.policy().execute {
                if (++attempts == 1) throw EmbeddingQuotaException(hint)
            }
            assertEquals(listOf(5_000L), clock.waits)
        }
        val clock = Clock()
        var calls = 0
        val upstream = ApiError(HttpStatusCode.BadGateway, "upstream")
        assertSame(upstream, runCatching { clock.policy().execute { calls++; throw upstream } }.exceptionOrNull())
        assertEquals(1, calls)
        assertTrue(clock.waits.isEmpty())
    }

    @Test fun cancellationDuringBackoffOrMutexWaitPropagatesAndReleasesMutex() = runBlocking {
        val waiting = CompletableDeferred<Unit>()
        var now = 0L
        var waits = 0
        val policy = EmbeddingRequestPolicy({ now }) { duration ->
            if (++waits == 1) {
                waiting.complete(Unit)
                awaitCancellation()
            } else now += duration
        }
        var calls = 0
        val first = launch { policy.execute { calls++; throw EmbeddingQuotaException(null) } }
        waiting.await()
        val queued = launch { policy.execute { calls++ } }
        yield()
        queued.cancelAndJoin()
        assertTrue(queued.isCancelled)
        assertEquals(1, calls)
        first.cancelAndJoin()
        assertTrue(first.isCancelled)
        assertEquals(1, calls)
        assertEquals("unlocked", policy.execute { calls++; "unlocked" })
        assertEquals(2, calls)
        val immediate = runCatching {
            Clock().policy().execute<String> { throw CancellationException("cancel") }
        }.exceptionOrNull()
        assertTrue(immediate is CancellationException)
    }

    @Test fun gatewayUsesRetryAfterForEmbeddingButNeverRetriesAnswerQuota() = runBlocking {
        val clock = Clock()
        var embeds = 0
        var answers = 0
        val client = HttpClient(MockEngine { request ->
            if (request.url.toString().contains("batchEmbedContents")) {
                if (++embeds == 1) {
                    respond("private upstream quota body", HttpStatusCode.TooManyRequests,
                        headersOf(HttpHeaders.RetryAfter, "9"))
                } else {
                    val output = buildJsonObject {
                        put("embeddings", buildJsonArray { add(buildJsonObject {
                            put("values", buildJsonArray { repeat(768) { add(if (it == 0) 1.0 else 0.0) } })
                        }) })
                    }
                    respond(output.toString(), headers = headersOf(HttpHeaders.ContentType, "application/json"))
                }
            } else {
                answers++
                respond("private upstream quota body", HttpStatusCode.TooManyRequests)
            }
        })
        try {
            val gateway = GeminiGateway(client, "test-key", embeddingPolicy = clock.policy())
            val result = gateway.embed(buildJsonObject {
                put("texts", buildJsonArray { add("hi") }); put("task", "RETRIEVAL_QUERY")
            })
            assertEquals(768, result.getValue("dimensions").jsonPrimitive.int)
            assertEquals(2, embeds)
            assertEquals(listOf(9_000L), clock.waits)
            val failure = runCatching { gateway.answer(buildJsonObject {}) }.exceptionOrNull() as ApiError
            assertEquals("quota", failure.code)
            assertFalse(failure.message.orEmpty().contains("private"))
            assertEquals(1, answers)
        } finally { client.close() }
    }

    @Test fun gatewayDoesNotRetryConfigurationOrServerFailures() = runBlocking {
        for (status in listOf(HttpStatusCode.BadRequest, HttpStatusCode.Unauthorized,
            HttpStatusCode.Forbidden, HttpStatusCode.NotFound, HttpStatusCode.InternalServerError)) {
            val clock = Clock()
            var calls = 0
            val client = HttpClient(MockEngine { calls++; respond("private", status) })
            try {
                val failure = runCatching {
                    GeminiGateway(client, "test-key", embeddingPolicy = clock.policy()).embed(buildJsonObject {
                        put("texts", buildJsonArray { add("hi") }); put("task", "RETRIEVAL_QUERY")
                    })
                }.exceptionOrNull() as ApiError
                assertEquals(if (status.value == 500) "upstream" else "configuration", failure.code)
                assertEquals(1, calls)
                assertTrue(clock.waits.isEmpty())
            } finally { client.close() }
        }
    }
}
