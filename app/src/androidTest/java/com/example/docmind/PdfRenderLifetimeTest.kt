package com.example.docmind

import android.content.ContextWrapper
import android.system.Os
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.docmind.util.PdfRenderSession
import com.example.docmind.util.PdfRenderUtils
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(AndroidJUnit4::class)
class PdfRenderLifetimeTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun cancellationDuringOpenDeletesSnapshotWithoutEnteringBlock() = runBlocking {
        PDFBoxResourceLoader.init(context)
        val cache = File(context.cacheDir, "pdf-open-lifetime-${UUID.randomUUID()}").apply { mkdirs() }
        val input = fixture()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val called = AtomicBoolean(false)
        val gatedContext = object : ContextWrapper(context) {
            override fun getCacheDir(): File {
                entered.countDown()
                check(release.await(10, TimeUnit.SECONDS))
                return cache
            }
        }
        val job = launch(Dispatchers.IO) {
            PdfRenderUtils.withSession(gatedContext, input.absolutePath) {
                called.set(true)
            }
        }
        try {
            assertTrue(withContext(Dispatchers.IO) { entered.await(5, TimeUnit.SECONDS) })
            job.cancel()
            release.countDown()
            withTimeout(5000) { job.join() }
            assertFalse(called.get())
            assertTrue(cache.listFiles().orEmpty().isEmpty())
            assertTrue(snapshotDescriptors(cache).isEmpty())
        } finally {
            release.countDown()
            job.cancelAndJoin()
            input.delete()
            cache.deleteRecursively()
        }
    }

    @Test fun cancellationInsideBlockClosesDescriptorAndRejectsFurtherRendering() = runBlocking {
        PDFBoxResourceLoader.init(context)
        val cache = File(context.cacheDir, "pdf-active-lifetime-${UUID.randomUUID()}").apply { mkdirs() }
        val input = fixture()
        val isolatedContext = object : ContextWrapper(context) {
            override fun getCacheDir(): File = cache
        }
        val entered = CompletableDeferred<PdfRenderSession>()
        val job = launch(Dispatchers.IO) {
            PdfRenderUtils.withSession(isolatedContext, input.absolutePath) { session ->
                entered.complete(session)
                awaitCancellation()
            }
        }
        try {
            val retained = withTimeout(5000) { entered.await() }
            assertEquals(1, cache.listFiles().orEmpty().size)
            retained.renderPage(0, 64).also { bitmap ->
                assertTrue(bitmap.width > 0 && bitmap.height > 0)
                bitmap.recycle()
            }
            withTimeout(5000) { job.cancelAndJoin() }
            assertTrue(cache.listFiles().orEmpty().isEmpty())
            assertTrue(snapshotDescriptors(cache).isEmpty())
            val failure = runCatching { retained.renderPage(0) }.exceptionOrNull()
            assertTrue(failure is IllegalStateException)
        } finally {
            job.cancelAndJoin()
            input.delete()
            cache.deleteRecursively()
        }
    }

    @Test fun threeHundredPagesRenderLastAndFirstWithinPerBitmapBudget() = runBlocking {
        PDFBoxResourceLoader.init(context)
        val cache = File(context.cacheDir, "pdf-bounded-lifetime-${UUID.randomUUID()}").apply { mkdirs() }
        val input = fixture(300)
        val isolatedContext = object : ContextWrapper(context) {
            override fun getCacheDir(): File = cache
        }
        try {
            PdfRenderUtils.withSession(isolatedContext, input.absolutePath) { session ->
                assertEquals(300, session.pageCount)
                for (pageIndex in listOf(299, 0)) {
                    val bitmap = session.renderPage(pageIndex, 1600)
                    try {
                        assertTrue(bitmap.width > 0 && bitmap.height > 0)
                        assertTrue(bitmap.allocationByteCount <= 8 * 1024 * 1024)
                        assertEquals(1, cache.listFiles().orEmpty().size)
                    } finally {
                        bitmap.recycle()
                    }
                }
            }
            assertTrue(cache.listFiles().orEmpty().isEmpty())
            assertTrue(snapshotDescriptors(cache).isEmpty())
        } finally {
            input.delete()
            cache.deleteRecursively()
        }
    }

    private fun fixture(pageCount: Int = 1): File {
        val file = File.createTempFile("pdf-lifetime-input-", ".pdf", context.cacheDir)
        PDDocument().use { document ->
            repeat(pageCount) { document.addPage(PDPage()) }
            document.save(file)
        }
        return file
    }

    private fun snapshotDescriptors(cache: File): List<String> =
        File("/proc/self/fd").listFiles().orEmpty().mapNotNull { descriptor ->
            runCatching { Os.readlink(descriptor.absolutePath) }.getOrNull()
        }.filter { target -> target.startsWith(cache.absolutePath + "/") }
}
