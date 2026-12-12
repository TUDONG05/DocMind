package com.example.docmind

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.example.docmind.model.quiz.QuizAttempt
import com.example.docmind.model.quiz.QuizQuestion
import com.example.docmind.view.screens.QuizScreen
import com.example.docmind.viewmodel.QuizUiState
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class QuizUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun submittedIndicatorsShowCorrectGreenAndSelectedWrongRedInBothThemes() {
        val question = QuizQuestion("Question?", listOf("Alpha", "Beta", "Gamma", "Delta"), 1,
            "Explanation", "Evidence")
        val attempt = QuizAttempt(1, 1, "lesson.md", listOf(question), listOf(0), 1, null, "hash", "v1")
        val state = mutableStateOf(QuizUiState(documentId = 1, documentName = "lesson.md", attempt = attempt))
        val darkTheme = mutableStateOf(false)
        compose.setContent {
            MaterialTheme(colorScheme = if (darkTheme.value) darkColorScheme() else lightColorScheme()) {
                QuizScreen(state.value, {}, {}, {}, {}, { _, _ -> }, {}, {})
            }
        }
        for (dark in listOf(false, true)) {
            compose.runOnIdle {
                darkTheme.value = dark
                state.value = state.value.copy(attempt = attempt)
            }
            val green = if (dark) Color(0xFF81C784) else Color(0xFF2E7D32)
            val red = (if (dark) darkColorScheme() else lightColorScheme()).error
            assertNotEquals(green, indicatorCenter(1))
            compose.runOnIdle { state.value = state.value.copy(attempt = attempt.copy(submittedAt = 2)) }
            assertEquals(red, indicatorCenter(0))
            assertEquals(green, indicatorCenter(1))
            assertNotEquals(red, indicatorCenter(2))
            assertNotEquals(green, indicatorCenter(2))
            compose.onNodeWithText("A. Alpha").assertIsSelected().assertIsNotEnabled()
            compose.onNodeWithText("B. Beta").assertIsNotSelected().assertIsNotEnabled()
            compose.runOnIdle {
                state.value = state.value.copy(attempt = attempt.copy(answers = listOf(1), submittedAt = 2))
            }
            assertEquals(green, indicatorCenter(1))
            assertNotEquals(red, indicatorCenter(0))
        }
    }

    @Test fun supportsTwentyCustomThirtySevenAndDisablesInvalidCounts() {
        val state = mutableStateOf(QuizUiState(documentId = 1, documentName = "lesson.md"))
        var requested: Int? = null
        compose.setContent {
            MaterialTheme {
                QuizScreen(state.value, {}, { count -> state.value = state.value.copy(questionCount = count) },
                    { requested = state.value.questionCount }, {}, { _, _ -> }, {}, {})
            }
        }
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        compose.onNodeWithText(context.getString(R.string.quiz_count_option, 20)).performClick()
        compose.onNodeWithTag("quiz_generate").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(20, requested) }
        compose.onNodeWithTag("quiz_custom_count").performScrollTo().performTextReplacement("37")
        compose.onNodeWithTag("quiz_generate").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(37, requested) }
        for (invalid in listOf("", "0", "51", "-1", "3.7", "99999999999999999999")) {
            compose.onNodeWithTag("quiz_custom_count").performScrollTo().performTextReplacement(invalid)
            compose.onNodeWithTag("quiz_custom_count").assertTextContains(invalid)
            compose.onNodeWithTag("quiz_generate").performScrollTo().assertIsNotEnabled()
        }
    }

    @Test fun setupShowsAllSourceNamesBeyondTwoLineAppBar() {
        compose.setContent {
            MaterialTheme {
                QuizScreen(QuizUiState(documentId = 1, documentName = "first.md\nsecond.md\nthird.md",
                    documentIds = listOf(1, 2, 3)), {}, {}, {}, {}, { _, _ -> }, {}, {})
            }
        }
        compose.onNodeWithTag("quiz_source_list").performScrollTo().assertIsDisplayed()
            .assertTextContains("first.md\nsecond.md\nthird.md")
    }

    @Test fun multipleSourceLabelsAreVisibleOnlyAfterSubmission() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val question = QuizQuestion("Question?", listOf("Alpha", "Beta", "Gamma", "Delta"), 1,
            "Explanation", "Evidence", sourceDocumentId = 2, sourceDocumentName = "second.md")
        val attempt = QuizAttempt(1, 1, "first.md", listOf(question), listOf(1), 1, null, "hash", "v1")
        val state = mutableStateOf(QuizUiState(documentId = 1, documentName = "first.md\nsecond.md",
            documentIds = listOf(1, 2), attempt = attempt))
        compose.setContent {
            MaterialTheme { QuizScreen(state.value, {}, {}, {}, {}, { _, _ -> }, {}, {}) }
        }
        compose.onNodeWithText(context.getString(R.string.quiz_documents_label, 2)).assertIsDisplayed()
        compose.onNodeWithText("first.md\nsecond.md").assertDoesNotExist()
        val label = context.getString(R.string.quiz_source_label, "second.md")
        compose.onNodeWithText(label).assertDoesNotExist()
        compose.runOnIdle { state.value = state.value.copy(attempt = attempt.copy(submittedAt = 2)) }
        compose.onNodeWithText(label).performScrollTo().assertIsDisplayed()
    }

    private fun indicatorCenter(option: Int): Color {
        val pixels = compose.onNodeWithTag("quiz_answer_indicator_0_$option", useUnmergedTree = true)
            .captureToImage().toPixelMap()
        return pixels[pixels.width / 2, pixels.height / 2]
    }

    @Test fun hidesSolutionsUntilSubmitThenShowsScoreExplanationAndEvidence() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val question = QuizQuestion("Unique question?", listOf("Alpha", "Beta", "Gamma", "Delta"), 1,
            "Unique explanation", "Unique source evidence")
        val attempt = QuizAttempt(1, 1, "lesson.md", listOf(question), listOf(null), 1, null, "hash", "v1")
        val state = mutableStateOf(QuizUiState(documentId = 1, documentName = "lesson.md", attempt = attempt))
        var selected: Pair<Int, Int>? = null
        compose.setContent {
            MaterialTheme {
                QuizScreen(state.value, {}, {}, {}, {}, { index, answer ->
                    selected = index to answer
                    state.value = state.value.copy(attempt = attempt.copy(answers = listOf(answer)))
                }, {
                    state.value = state.value.copy(attempt = state.value.attempt!!.copy(submittedAt = 2))
                }, {})
            }
        }
        compose.onNodeWithText("Unique explanation").assertDoesNotExist()
        compose.onNodeWithText("Unique source evidence").assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.quiz_correct_answer)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.quiz_submit)).assertIsNotEnabled()
        compose.onNodeWithText("B. Beta").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(0 to 1, selected) }
        compose.onNodeWithText(context.getString(R.string.quiz_submit)).assertIsEnabled().performClick()
        compose.onNodeWithText(context.getString(R.string.quiz_result, 1, 1, 100)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Unique explanation").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Unique source evidence").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("B. Beta").performScrollTo().assertIsNotEnabled()
    }
}
