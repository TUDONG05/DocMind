package com.example.docmind

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.example.docmind.model.local.entity.DocumentEntity
import com.example.docmind.model.source.CanonicalDocumentParser
import com.example.docmind.model.source.SourceKind
import com.example.docmind.model.source.SourceLocator
import com.example.docmind.view.source.SourceDocumentViewerDialog
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import java.io.File

class PdfSourceFallbackUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun unembeddedFontAutomaticallyOpensCitedPageAndKeepsEvidence() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        PDFBoxResourceLoader.init(context)
        val file = File.createTempFile("pdf-fallback-", ".pdf", context.cacheDir)
        try {
            PDDocument().use { pdf ->
                repeat(2) { index ->
                    val page = PDPage()
                    pdf.addPage(page)
                    PDPageContentStream(pdf, page).use { content ->
                        content.beginText()
                        content.setFont(PDType1Font.HELVETICA, 18f)
                        content.newLineAtOffset(50f, 700f)
                        content.showText(if (index == 1) "CITED SOURCE" else "FIRST PAGE")
                        content.endText()
                    }
                }
                pdf.save(file)
            }
            val canonical = CanonicalDocumentParser.parse(file.readBytes(), "pdf")
            val block = canonical.blocks.single { it.span.pageNumber == 2 }
            val start = block.text.indexOf("CITED SOURCE")
            check(start >= 0)
            val locator = SourceLocator(SourceKind.PDF,
                listOf(block.span.copy(start = start, end = start + "CITED SOURCE".length)))
            val document = DocumentEntity(documentId = 1, userId = 1, fileName = "fallback.pdf",
                filePath = file.absolutePath, fileType = "application/pdf", fileSize = file.length(),
                processingStatus = "INDEXED", uploadDate = 1)
            val visible = mutableStateOf(true)
            compose.setContent {
                MaterialTheme {
                    if (visible.value) SourceDocumentViewerDialog(document, canonical, locator) { visible.value = false }
                }
            }
            val secondPage = context.getString(R.string.source_page, 2, 2)
            compose.waitUntil(15_000) {
                compose.onAllNodesWithContentDescription(secondPage).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithContentDescription(secondPage).assertIsDisplayed()
            compose.onNodeWithText(context.getString(R.string.source_pdf_without_highlight)).assertIsDisplayed()
            compose.onNodeWithText(context.getString(R.string.source_open)).assertDoesNotExist()
            compose.onNodeWithText(context.getString(R.string.source_snapshot)).performClick()
            compose.onNodeWithText(canonical.evidence(locator)).assertIsDisplayed()
            compose.onNodeWithText(context.getString(R.string.close)).performClick()
            compose.onNodeWithContentDescription(context.getString(R.string.source_previous_page)).performClick()
            compose.onNodeWithText(context.getString(R.string.source_page, 1, 2)).assertIsDisplayed()
            compose.onNodeWithContentDescription(context.getString(R.string.close)).performClick()
            compose.onNodeWithText(document.fileName).assertDoesNotExist()
        } finally {
            compose.runOnIdle { }
            file.delete()
        }
    }
}
