package com.example.docmind

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.docmind.util.FileUtils
import kotlinx.coroutines.CancellationException
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class FileUploadLimitsTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun acceptsActualStreamExactlyAtLimitWithoutProviderSizeMetadata() {
        withFiles { source, folder ->
            val bytes = ByteArray(31) { it.toByte() }
            source.writeBytes(bytes)
            val path = FileUtils.copyUriToInternalStorage(
                context, Uri.fromFile(source), folder.name, "accepted.md", maxBytes = bytes.size.toLong()
            )
            assertNotNull(path)
            assertArrayEquals(bytes, File(requireNotNull(path)).readBytes())
        }
    }

    @Test fun rejectsOneExtraByteDeletesPartialOutputAndAllowsTheNextGoodFile() {
        withFiles { source, folder ->
            val limit = DEFAULT_BUFFER_SIZE.toLong()
            source.writeBytes(ByteArray(DEFAULT_BUFFER_SIZE + 1) { 7 })
            try {
                FileUtils.copyUriToInternalStorage(
                    context, Uri.fromFile(source), folder.name, "too-large.md", maxBytes = limit
                )
                fail("Expected actual streamed size to be rejected")
            } catch (_: FileUtils.FileSizeLimitExceededException) {
            }
            assertFalse(File(folder, "too-large.md").exists())
            assertTrue(folder.listFiles().orEmpty().isEmpty())

            source.writeBytes(byteArrayOf(1, 2, 3))
            val path = FileUtils.copyUriToInternalStorage(
                context, Uri.fromFile(source), folder.name, "next.md", maxBytes = limit
            )
            assertArrayEquals(byteArrayOf(1, 2, 3), File(requireNotNull(path)).readBytes())
            assertEquals(listOf("next.md"), folder.listFiles().orEmpty().map { it.name })
        }
    }

    @Test fun cancellationAfterWritingTheFirstBufferDeletesPartialOutputAndPropagates() {
        withFiles { source, folder ->
            source.writeBytes(ByteArray(DEFAULT_BUFFER_SIZE * 2) { 1 })
            val destination = File(folder, "cancelled.md")
            var checks = 0
            val cancellation = CancellationException("Cancelled test copy")
            try {
                FileUtils.copyUriToInternalStorage(
                    context, Uri.fromFile(source), folder.name, destination.name,
                    checkCancelled = {
                        checks++
                        if (destination.exists() && destination.length() > 0) throw cancellation
                    },
                    maxBytes = (DEFAULT_BUFFER_SIZE * 2).toLong()
                )
                fail("Expected cancellation")
            } catch (exception: CancellationException) {
                assertSame(cancellation, exception)
            }
            assertTrue(checks >= 4)
            assertFalse(destination.exists())
            assertTrue(folder.listFiles().orEmpty().isEmpty())
        }
    }

    @Test fun missingInputDoesNotLeaveAnEmptyDestination() {
        withFiles { source, folder ->
            source.delete()
            assertNull(FileUtils.copyUriToInternalStorage(
                context, Uri.fromFile(source), folder.name, "missing.md", maxBytes = 10
            ))
            assertFalse(File(folder, "missing.md").exists())
        }
    }

    private fun withFiles(block: (File, File) -> Unit) {
        val id = UUID.randomUUID().toString()
        val source = File(context.cacheDir, "upload-limit-source-$id.md")
        val folder = File(context.filesDir, "upload-limit-test-$id")
        try {
            block(source, folder)
        } finally {
            source.delete()
            folder.deleteRecursively()
        }
    }
}
