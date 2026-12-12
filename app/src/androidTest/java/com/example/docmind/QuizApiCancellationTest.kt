package com.example.docmind

import com.example.docmind.model.qa.QaApiClient
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.system.measureTimeMillis

class QuizApiCancellationTest {
    @Test fun cancellingStalledQuizRequestDisconnectsPromptly() = runBlocking {
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val executor = Executors.newSingleThreadExecutor()
        val received = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        val handler = executor.submit {
            server.accept().use { socket ->
                socket.soTimeout = 5000
                val input = socket.getInputStream().bufferedReader()
                while (true) {
                    val line = input.readLine() ?: break
                    if (line.isEmpty()) break
                }
                received.complete(Unit)
                release.await(5, TimeUnit.SECONDS)
            }
        }
        val request = launch(Dispatchers.IO) {
            QaApiClient("http://127.0.0.1:${server.localPort}", true)
                .generateQuiz("lesson.md", "Source text", 5, "vi")
        }
        try {
            withTimeout(5000) { received.await() }
            val elapsed = measureTimeMillis {
                withContext(Dispatchers.IO) { request.cancelAndJoin() }
            }
            assertTrue("Cancellation took ${elapsed}ms", elapsed < 3000)
            assertTrue(request.isCancelled)
        } finally {
            release.countDown()
            request.cancelAndJoin()
            server.close()
            handler.get(5, TimeUnit.SECONDS)
            executor.shutdownNow()
        }
    }
}
