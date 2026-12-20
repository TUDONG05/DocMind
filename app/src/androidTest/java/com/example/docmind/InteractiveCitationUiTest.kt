package com.example.docmind

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.test.platform.app.InstrumentationRegistry
import com.example.docmind.model.local.entity.*
import com.example.docmind.model.local.relation.CompleteConversation
import com.example.docmind.model.source.*
import com.example.docmind.view.screens.ChatDetailScreen
import com.example.docmind.view.source.SourceDocumentViewerDialog
import com.example.docmind.viewmodel.QaUiState
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class InteractiveCitationUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun tapSourceHighlightsCorrectRepeatedBlockAndClosingKeepsDraft() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val document = document()
        val blocks = List(40) { index ->
            val text = if (index == 30) "Target paragraph" else "Repeated paragraph"
            CanonicalBlock(text, SourceSpan(0, text.length, blockIndex = index))
        }
        val canonical = CanonicalDocument("hash", "v", SourceKind.DOCX, blocks)
        val locator = SourceLocator(SourceKind.DOCX, listOf(blocks[30].span.copy(start = 7, end = 16)))
        val citation = citation(locator, canonical.evidence(locator))
        val conversation = CompleteConversation(
            ConversationEntity(conversationId = 1, userId = 1, title = "QA", createdAt = 1, updatedAt = 1),
            listOf(MessageEntity(messageId = 1, conversationId = 1, role = "assistant",
                content = "Answer [1]", createdAt = 1)), listOf(document))
        compose.setContent {
            var showSource by remember { mutableStateOf(false) }
            MaterialTheme {
                ChatDetailScreen(conversation, {}, {}, QaUiState(), {}, listOf(document), false, null,
                    {}, { _, _, _ -> }, listOf(citation), { _, _ -> showSource = true })
                if (showSource) SourceDocumentViewerDialog(document, canonical, locator) { showSource = false }
            }
        }
        compose.onNode(hasSetTextAction()).performTextInput("Saved draft")
        compose.onNodeWithText(context.getString(R.string.source_open)).performClick()
        compose.onNodeWithText("Target paragraph").assertIsDisplayed()
        val annotated = compose.onNodeWithText("Target paragraph").fetchSemanticsNode()
            .config[SemanticsProperties.Text].single()
        assertTrue(annotated.spanStyles.any { it.start == 7 && it.end == 16 })
        compose.onNodeWithContentDescription(context.getString(R.string.close)).performClick()
        compose.onNodeWithText("Saved draft").assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.source_open)).assertIsDisplayed()
    }

    @Test fun draftSurvivesRestorationWhileConversationDetailsReload() {
        val conversation = CompleteConversation(
            ConversationEntity(conversationId = 1, userId = 1, title = "QA", createdAt = 1, updatedAt = 1),
            emptyList(), listOf(document()))
        var details by mutableStateOf<CompleteConversation?>(conversation)
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            MaterialTheme {
                ChatDetailScreen(details, {}, {}, QaUiState(), {}, listOf(document()), false, null,
                    {}, { _, _, _ -> }, conversationId = 1)
            }
        }
        compose.onNode(hasSetTextAction()).performTextInput("Restored Vietnamese draft Việt Nam")
        compose.runOnIdle { details = null }
        restoration.emulateSavedInstanceStateRestore()
        compose.runOnIdle { details = conversation }
        compose.onNodeWithText("Restored Vietnamese draft Việt Nam").assertIsDisplayed()
    }

    @Test fun spreadsheetSelectsActualSheetSparseRowAndFarColumn() {
        val target = SourceSpan(0, 11, sheetId = "9", sheetName = "Scores", row = 11, column = 51, cellReference = "AZ12")
        val canonical = CanonicalDocument("hash", "v", SourceKind.XLSX, listOf(
            CanonicalBlock("Other", SourceSpan(0, 5, sheetId = "3", sheetName = "Other", row = 1, column = 0, cellReference = "A2")),
            CanonicalBlock("Near", SourceSpan(0, 4, sheetId = "9", sheetName = "Scores", row = 11, column = 2, cellReference = "C12")),
            CanonicalBlock("Target cell", target)))
        compose.setContent { MaterialTheme {
            SourceDocumentViewerDialog(document(), canonical, SourceLocator(SourceKind.XLSX, listOf(target))) {}
        } }
        compose.onAllNodesWithText("Scores!AZ12").onLast().assertIsDisplayed()
        compose.onNodeWithText("Target cell").assertIsDisplayed()
    }

    @Test fun plainTextAndMarkdownScrollToUtf16RangeAfterManyLines() {
        val text = "Repeated line\n".repeat(500) + "Target Vietnamese Việt Nam 👩‍💻\n"
        val start = text.indexOf("Target")
        val canonical = CanonicalDocument("hash", "v", SourceKind.TEXT,
            listOf(CanonicalBlock(text, SourceSpan(0, text.length))))
        compose.setContent { MaterialTheme {
            SourceDocumentViewerDialog(document(), canonical,
                SourceLocator(SourceKind.TEXT, listOf(SourceSpan(start, text.length)))) {}
        } }
        compose.onNodeWithText("Target Vietnamese Việt Nam 👩‍💻\n").assertIsDisplayed()
    }

    @Test fun boldAnswerKeepsCitationOffsetsAndCallbacks() {
        val locator = SourceLocator(SourceKind.TEXT, listOf(SourceSpan(0, 6)))
        val source = citation(locator, "Source")
        var opened: Long? = null
        compose.setContent {
            MaterialTheme {
                androidx.compose.material3.Text(
                    com.example.docmind.view.source.citationBody("**Answer** [1] and **more [1]** [9]",
                        listOf(source)) { opened = it })
            }
        }
        val text = compose.onNodeWithText("Answer [1] and more [1] [9]").fetchSemanticsNode()
            .config[SemanticsProperties.Text].single()
        assertTrue(text.spanStyles.any { it.start == 0 && it.end == 6 &&
            it.item.fontWeight == androidx.compose.ui.text.font.FontWeight.Bold })
        val links = text.getLinkAnnotations(0, text.length)
        assertEquals(2, links.size)
        assertEquals(listOf("[1]", "[1]"), links.map { text.text.substring(it.start, it.end) })
        compose.runOnIdle {
            val link = links.last().item as androidx.compose.ui.text.LinkAnnotation.Clickable
            link.linkInteractionListener?.onClick(link)
            assertEquals(source.citationId, opened)
        }
    }

    private fun document() = DocumentEntity(documentId = 1, userId = 1, fileName = "source.docx",
        filePath = "/unused", fileType = "application/octet-stream", fileSize = 1,
        processingStatus = "INDEXED", uploadDate = 1)

    private fun citation(locator: SourceLocator, evidence: String) = MessageCitationEntity(citationId = 1,
        messageId = 1, ordinal = 1, documentId = 1, labelSnapshot = "source.docx", evidenceText = evidence,
        sourceFingerprint = "hash", sourceVersion = "v", locatorVersion = 1, locatorPayload = locator.encode())
}
