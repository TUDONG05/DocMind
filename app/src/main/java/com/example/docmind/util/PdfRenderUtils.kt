package com.example.docmind.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class PdfRenderSession internal constructor(
    private val snapshot: File,
    private val descriptor: ParcelFileDescriptor,
    private val renderer: PdfRenderer
) {
    private val mutex = Mutex()
    private var closed = false
    val pageCount: Int = renderer.pageCount

    suspend fun renderPage(pageIndex: Int, maxWidth: Int = 1080): Bitmap =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                check(!closed)
                require(pageIndex in 0 until pageCount)
                currentCoroutineContext().ensureActive()
                renderer.openPage(pageIndex).use { page ->
                    val ratio = page.height.toDouble() / page.width
                    val requestedWidth = maxWidth.coerceIn(1, 1600).coerceAtMost(page.width * 2)
                    val width = minOf(requestedWidth, kotlin.math.sqrt(2_000_000.0 / ratio).toInt().coerceAtLeast(1))
                    val height = (width * ratio).toInt().coerceAtLeast(1)
                    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    try {
                        Canvas(bitmap).drawColor(Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        currentCoroutineContext().ensureActive()
                        bitmap
                    } catch (error: Throwable) {
                        bitmap.recycle()
                        throw error
                    }
                }
            }
        }

    suspend fun close() = withContext(NonCancellable + Dispatchers.IO) {
        mutex.withLock {
            if (!closed) {
                closed = true
                try {
                    renderer.close()
                } finally {
                    try {
                        descriptor.close()
                    } finally {
                        snapshot.delete()
                    }
                }
            }
        }
    }
}

object PdfRenderUtils {
    suspend fun <Result> withSession(
        context: Context,
        filePathOrUri: String,
        expectedFingerprint: String? = null,
        block: suspend (PdfRenderSession) -> Result
    ): Result = withContext(Dispatchers.IO) {
        val session = create(context, filePathOrUri, expectedFingerprint)
        try {
            block(session)
        } finally {
            session.close()
        }
    }

    private suspend fun create(
        context: Context,
        filePathOrUri: String,
        expectedFingerprint: String? = null
    ): PdfRenderSession {
        val input = if (filePathOrUri.startsWith("content://") || filePathOrUri.startsWith("file://")) {
            context.contentResolver.openInputStream(Uri.parse(filePathOrUri))
        } else File(filePathOrUri).inputStream()
        requireNotNull(input)
        val bytes = input.use { it.readBytesLimited(15 * 1024 * 1024) }
        currentCoroutineContext().ensureActive()
        if (expectedFingerprint != null) {
            val fingerprint = MessageDigest.getInstance("SHA-256").digest(bytes)
                .joinToString("") { "%02x".format(it) }
            require(fingerprint == expectedFingerprint)
        }
        val snapshot = File.createTempFile("source-pdf-", ".pdf", context.cacheDir)
        var descriptor: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        try {
            snapshot.outputStream().use { it.write(bytes) }
            currentCoroutineContext().ensureActive()
            descriptor = ParcelFileDescriptor.open(snapshot, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(descriptor)
            require(renderer.pageCount in 1..300)
            currentCoroutineContext().ensureActive()
            return PdfRenderSession(snapshot, descriptor, renderer)
        } catch (error: Throwable) {
            renderer?.close()
            descriptor?.close()
            snapshot.delete()
            if (error is CancellationException) throw error
            throw error
        }
    }

    private fun java.io.InputStream.readBytesLimited(limit: Int): ByteArray {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = read(buffer)
            if (count < 0) break
            require(output.size() + count <= limit)
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }
}
