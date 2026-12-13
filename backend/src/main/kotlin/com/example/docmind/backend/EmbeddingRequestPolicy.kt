package com.example.docmind.backend

import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.ceil

class EmbeddingRequestPolicy(
    private val nowMillis: () -> Long = { System.nanoTime() / 1_000_000 },
    private val wallClockMillis: () -> Long = { System.currentTimeMillis() },
    private val operationTimeoutMillis: Long = 240_000,
    private val waitMillis: suspend (Long) -> Unit = { delay(it) }
) {
    private val mutex = Mutex()
    private var nextAttemptAt: Long? = null
    private var cooldownUntil: Long? = null

    internal suspend fun <Result> execute(request: suspend () -> Result): Result {
        val completed = withTimeoutOrNull(operationTimeoutMillis) {
            Completed(mutex.withLock {
            val now = nowMillis()
            if (cooldownUntil?.let { it > now } == true) throw quota()
            repeat(4) { retries ->
                currentCoroutineContext().ensureActive()
                val wait = nextAttemptAt?.let { it - nowMillis() } ?: 0
                if (wait > 0) waitMillis(wait)
                currentCoroutineContext().ensureActive()
                nextAttemptAt = after(nowMillis(), 2_000)
                try {
                    return@withLock request()
                } catch (error: EmbeddingQuotaException) {
                    val hint = retryAfterMillis(error.retryAfter)
                    if (retries == 3 || hint > 60_000) {
                        cooldownUntil = after(nowMillis(), maxOf(60_000, hint))
                        throw quota()
                    }
                    val backoff = 5_000L shl retries
                    nextAttemptAt = maxOf(nextAttemptAt ?: 0, after(nowMillis(), maxOf(backoff, hint)))
                }
            }
            throw quota()
            })
        }
        currentCoroutineContext().ensureActive()
        if (completed == null) throw quota()
        return completed.value
    }

    private data class Completed<Result>(val value: Result)

    private fun retryAfterMillis(value: String?): Long {
        val trimmed = value?.trim() ?: return 0
        val seconds = trimmed.toDoubleOrNull()?.takeIf { it >= 0 && !it.isNaN() }
        if (seconds != null) return ceil(seconds * 1_000).coerceAtMost(Long.MAX_VALUE.toDouble()).toLong()
        return try {
            val target = ZonedDateTime.parse(trimmed, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
            val now = wallClockMillis()
            if (target <= now) 0 else Math.subtractExact(target, now)
        } catch (_: java.time.DateTimeException) {
            0
        } catch (_: ArithmeticException) {
            Long.MAX_VALUE
        }
    }

    private fun after(now: Long, duration: Long): Long =
        if (duration > 0 && now > Long.MAX_VALUE - duration) Long.MAX_VALUE else now + duration

    private fun quota() = ApiError(HttpStatusCode.TooManyRequests, "quota")
}

internal class EmbeddingQuotaException(val retryAfter: String?) : Exception()
