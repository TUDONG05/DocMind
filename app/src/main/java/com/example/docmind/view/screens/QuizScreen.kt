package com.example.docmind.view.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.docmind.R
import com.example.docmind.model.quiz.QuizQuestion
import com.example.docmind.util.FileUtils
import com.example.docmind.viewmodel.QuizUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuizScreen(
    state: QuizUiState,
    onBack: () -> Unit,
    onCount: (Int) -> Unit,
    onGenerate: () -> Unit,
    onOpenAttempt: (Long) -> Unit,
    onAnswer: (Int, Int) -> Unit,
    onSubmit: () -> Unit,
    onHistory: () -> Unit
) {
    BackHandler { if (!state.saving) onBack() }
    val attempt = state.attempt
    val submitted = attempt?.submittedAt != null
    val answered = attempt?.answers?.count { it != null } ?: 0
    val sourceIds = state.documentIds.ifEmpty { state.documentId?.let { listOf(it) }.orEmpty() }
    var countInput by rememberSaveable(sourceIds.joinToString(","), state.questionCount) {
        mutableStateOf(state.questionCount.toString())
    }
    val validCount = countInput.takeIf { it.matches(Regex("[0-9]{1,2}")) }?.toIntOrNull()?.takeIf { it in 1..50 }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.quiz_title))
                        Text(stringResource(R.string.quiz_documents_label, sourceIds.size),
                            style = MaterialTheme.typography.bodySmall)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack, enabled = !state.saving) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.quiz_back))
                    }
                }
            )
        },
        bottomBar = {
            if (attempt != null && !state.loading) {
                Surface(tonalElevation = 3.dp) {
                    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (submitted) {
                            Button(onClick = onHistory, modifier = Modifier.fillMaxWidth()) {
                                Text(stringResource(R.string.quiz_new))
                            }
                        } else {
                            Text(stringResource(if (state.saving) R.string.quiz_saving else R.string.quiz_saved),
                                style = MaterialTheme.typography.bodySmall)
                            if (answered < attempt.questions.size) {
                                Text(stringResource(R.string.quiz_remaining, attempt.questions.size - answered),
                                    style = MaterialTheme.typography.bodySmall)
                            }
                            Button(onClick = onSubmit, enabled = !state.saving && answered == attempt.questions.size,
                                modifier = Modifier.fillMaxWidth()) {
                                Text(stringResource(R.string.quiz_submit))
                            }
                        }
                    }
                }
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            state.error?.let { error ->
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                        Text(error, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onErrorContainer)
                    }
                }
            }
            if (state.loading) {
                item {
                    Column(Modifier.fillMaxWidth().padding(vertical = 48.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        CircularProgressIndicator()
                        Text(stringResource(R.string.quiz_loading))
                    }
                }
            } else if (attempt == null) {
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (sourceIds.size > 1) {
                                Text(state.documentName, modifier = Modifier.testTag("quiz_source_list"),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(stringResource(R.string.quiz_count), style = MaterialTheme.typography.titleMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                listOf(5, 10, 20).forEach { count ->
                                    FilterChip(selected = validCount == count, onClick = {
                                        countInput = count.toString()
                                        onCount(count)
                                    },
                                        label = { Text(stringResource(R.string.quiz_count_option, count)) })
                                }
                            }
                            OutlinedTextField(
                                value = countInput,
                                onValueChange = { value ->
                                    countInput = value
                                    value.takeIf { it.matches(Regex("[0-9]{1,2}")) }?.toIntOrNull()
                                        ?.takeIf { it in 1..50 }?.let(onCount)
                                },
                                modifier = Modifier.fillMaxWidth().testTag("quiz_custom_count"),
                                label = { Text(stringResource(R.string.quiz_custom_count)) },
                                supportingText = { Text(stringResource(R.string.quiz_count_hint)) },
                                isError = validCount == null,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true
                            )
                            Text(stringResource(R.string.quiz_privacy), style = MaterialTheme.typography.bodySmall)
                            Button(onClick = onGenerate, enabled = validCount != null && !state.saving,
                                modifier = Modifier.fillMaxWidth().testTag("quiz_generate")) {
                                Text(stringResource(if (state.error == null) R.string.quiz_generate else R.string.quiz_retry))
                            }
                        }
                    }
                }
                item { Text(stringResource(R.string.quiz_history), style = MaterialTheme.typography.titleMedium) }
                if (state.history.isEmpty()) {
                    item { Text(stringResource(R.string.quiz_history_empty), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                items(state.history, key = { it.id }) { saved ->
                    OutlinedCard(onClick = { onOpenAttempt(saved.id) }, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            val count = saved.questions.size
                            Text(
                                if (saved.submittedAt == null) stringResource(R.string.quiz_draft, saved.answers.count { it != null }, count)
                                else stringResource(R.string.quiz_result, saved.correctCount, count, saved.correctCount * 100 / count),
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(FileUtils.formatDate(saved.createdAt), style = MaterialTheme.typography.bodySmall)
                            Text(stringResource(if (saved.submittedAt == null) R.string.quiz_resume else R.string.quiz_review),
                                color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            } else {
                item {
                    if (submitted) {
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                            modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(stringResource(R.string.quiz_result, attempt.correctCount, attempt.questions.size,
                                    attempt.correctCount * 100 / attempt.questions.size),
                                    style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                                Text(stringResource(R.string.quiz_ai_notice), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(stringResource(R.string.quiz_progress, answered, attempt.questions.size))
                            LinearProgressIndicator(progress = { answered.toFloat() / attempt.questions.size },
                                modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
                items(attempt.questions.size, key = { it }) { index ->
                    QuizQuestionCard(index, attempt.questions[index], attempt.answers[index],
                        submitted, !state.saving, onAnswer)
                }
            }
        }
    }
}

@Composable
private fun QuizQuestionCard(
    index: Int, question: QuizQuestion, selected: Int?, submitted: Boolean,
    enabled: Boolean, onAnswer: (Int, Int) -> Unit
) {
    val correctColor = if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) Color(0xFF81C784) else Color(0xFF2E7D32)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.quiz_question, index + 1),
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Text(question.question, style = MaterialTheme.typography.titleMedium)
            if (submitted) {
                Text(stringResource(if (selected == question.correctAnswerIndex) R.string.quiz_correct else R.string.quiz_incorrect),
                    fontWeight = FontWeight.Bold,
                    color = if (selected == question.correctAnswerIndex) correctColor else MaterialTheme.colorScheme.error)
            }
            Column(Modifier.selectableGroup()) {
                question.options.forEachIndexed { optionIndex, option ->
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .selectable(selected = selected == optionIndex, enabled = enabled && !submitted,
                                role = Role.RadioButton, onClick = { onAnswer(index, optionIndex) })
                            .defaultMinSize(minHeight = 48.dp).padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val correctOption = submitted && optionIndex == question.correctAnswerIndex
                        val wrongSelection = submitted && optionIndex == selected && !correctOption
                        RadioButton(
                            selected = selected == optionIndex || correctOption,
                            onClick = null,
                            enabled = enabled && !submitted,
                            modifier = Modifier.testTag("quiz_answer_indicator_${index}_$optionIndex"),
                            colors = RadioButtonDefaults.colors(
                                disabledSelectedColor = when {
                                    correctOption -> correctColor
                                    wrongSelection -> MaterialTheme.colorScheme.error
                                    else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                                }
                            )
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text("${('A'.code + optionIndex).toChar()}. $option")
                            if (submitted && optionIndex == selected) {
                                Text(stringResource(R.string.quiz_selected), style = MaterialTheme.typography.labelSmall)
                            }
                            if (submitted && optionIndex == question.correctAnswerIndex) {
                                Text(stringResource(R.string.quiz_correct_answer), style = MaterialTheme.typography.labelSmall,
                                    color = correctColor, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
            if (submitted) {
                HorizontalDivider()
                SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.quiz_explanation), fontWeight = FontWeight.SemiBold)
                        Text(question.explanation)
                        Text(stringResource(R.string.quiz_evidence), fontWeight = FontWeight.SemiBold)
                        question.sourceDocumentName?.let { name ->
                            Text(stringResource(R.string.quiz_source_label, name),
                                style = MaterialTheme.typography.labelMedium)
                        }
                        Text(question.evidence, style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
