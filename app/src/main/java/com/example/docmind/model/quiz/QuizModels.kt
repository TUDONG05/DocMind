package com.example.docmind.model.quiz

data class QuizQuestion(
    val question: String,
    val options: List<String>,
    val correctAnswerIndex: Int,
    val explanation: String,
    val evidence: String,
    val sourceDocumentId: Long? = null,
    val sourceDocumentName: String? = null
)

data class QuizSource(
    val documentId: Long,
    val documentName: String,
    val sourceFingerprint: String,
    val sourceVersion: String
)

data class QuizAttempt(
    val id: Long,
    val documentId: Long,
    val documentName: String,
    val questions: List<QuizQuestion>,
    val answers: List<Int?>,
    val createdAt: Long,
    val submittedAt: Long?,
    val sourceFingerprint: String,
    val sourceVersion: String,
    val sources: List<QuizSource> = emptyList()
) {
    val correctCount: Int
        get() = questions.indices.count { answers.getOrNull(it) == questions[it].correctAnswerIndex }

    val scorePercent: Int
        get() = if (questions.isEmpty()) 0 else correctCount * 100 / questions.size
}

object QuizValidation {
    const val MIN_QUESTIONS = 1
    const val MAX_QUESTIONS = 50
    const val MAX_SOURCES = 10
    const val MAX_SOURCE_NAME_LENGTH = 500

    fun validateQuestions(questions: List<QuizQuestion>, expectedCount: Int? = null) {
        require(questions.size in MIN_QUESTIONS..MAX_QUESTIONS) { "Quiz must contain between 1 and 50 questions" }
        require(expectedCount == null || questions.size == expectedCount) { "Unexpected question count" }
        require(questions.map { it.question.trim().lowercase() }.distinct().size == questions.size) {
            "Questions must be distinct"
        }
        questions.forEach { question ->
            require(question.question.isNotBlank() && question.question.length <= 2_000) { "Invalid question" }
            require(question.options.size == 4) { "Each question must have four options" }
            require(question.options.all { it.isNotBlank() && it.length <= 500 }) { "Invalid option" }
            require(question.options.map { it.trim().lowercase() }.distinct().size == 4) { "Options must be distinct" }
            require(question.correctAnswerIndex in 0..3) { "Invalid correct answer" }
            require(question.explanation.isNotBlank() && question.explanation.length <= 3_000) { "Invalid explanation" }
            require(question.evidence.isNotBlank() && question.evidence.length <= 1_500) { "Invalid evidence" }
            require((question.sourceDocumentId == null) == (question.sourceDocumentName == null)) { "Incomplete source attribution" }
            require(question.sourceDocumentId == null || question.sourceDocumentId > 0) { "Invalid source ID" }
            require(question.sourceDocumentName == null || (question.sourceDocumentName.isNotBlank() && question.sourceDocumentName.length <= MAX_SOURCE_NAME_LENGTH)) { "Invalid source name" }
        }
    }
}
