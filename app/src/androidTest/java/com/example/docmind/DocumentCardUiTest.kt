package com.example.docmind

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.example.docmind.model.local.entity.DocumentEntity
import com.example.docmind.model.qa.DocumentIndexProgress
import com.example.docmind.view.screens.DocumentItemCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import kotlin.math.abs

class DocumentCardUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun actionsStayAlignedAtNarrowWidthsAndLargeFontsAndKeepCallbacks() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val width = mutableStateOf(280)
        val fontScale = mutableStateOf(1f)
        val actions = mutableListOf<String>()
        val document = DocumentEntity(
            documentId = 1, userId = 1,
            fileName = "Tuyển_sinh_đại_học_chính_quy_đợt_2_năm_2026.md",
            filePath = "/unused.md", fileType = "text/markdown", fileSize = 7000,
            processingStatus = "INDEXED", uploadDate = 1
        )
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale.value)) {
                MaterialTheme {
                    Box(Modifier.width(width.value.dp)) {
                        DocumentItemCard(document, DocumentIndexProgress.fromStored("INDEXED"),
                            onIndex = { actions += "index" },
                            onSummarize = { actions += "summary" },
                            onView = { actions += "view" },
                            onDelete = { actions += "delete" },
                            onQuiz = { actions += "quiz" })
                    }
                }
            }
        }
        val summary = compose.onNodeWithText(context.getString(R.string.summarize_document))
        val quiz = compose.onNodeWithText(context.getString(R.string.quiz_action))
        val view = compose.onNodeWithText(context.getString(R.string.view_document))
        val delete = compose.onNodeWithContentDescription(context.getString(R.string.delete_document))
        for ((cardWidth, scale) in listOf(280 to 1f, 360 to 1f, 280 to 1.5f)) {
            compose.runOnIdle {
                width.value = cardWidth
                fontScale.value = scale
            }
            summary.assertIsDisplayed()
            quiz.assertIsDisplayed()
            view.assertIsDisplayed()
            delete.assertIsDisplayed()
            val summaryBounds = summary.fetchSemanticsNode().boundsInRoot
            val quizBounds = quiz.fetchSemanticsNode().boundsInRoot
            val viewBounds = view.fetchSemanticsNode().boundsInRoot
            val deleteBounds = delete.fetchSemanticsNode().boundsInRoot
            val minimumHeight = with(compose.density) { 48.dp.toPx() }
            assertTrue(abs(summaryBounds.width - quizBounds.width) <= 1f)
            assertTrue(abs(summaryBounds.height - quizBounds.height) <= 1f)
            assertTrue(abs(summaryBounds.top - quizBounds.top) <= 1f)
            assertTrue(abs(summaryBounds.left - viewBounds.left) <= 1f)
            assertTrue(abs(quizBounds.right - viewBounds.right) <= 1f)
            assertTrue(viewBounds.top > summaryBounds.bottom)
            assertTrue(deleteBounds.bottom < summaryBounds.top)
            listOf(summaryBounds, quizBounds, viewBounds, deleteBounds).forEach {
                assertTrue(it.height >= minimumHeight - 1f)
            }
        }
        summary.performClick()
        quiz.performClick()
        view.performClick()
        delete.performClick()
        compose.runOnIdle { assertEquals(listOf("summary", "quiz", "view", "delete"), actions) }
    }
}
