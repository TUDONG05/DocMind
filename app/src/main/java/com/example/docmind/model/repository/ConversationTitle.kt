package com.example.docmind.model.repository

object ConversationTitle {
    private const val MAX_LENGTH = 80
    private val defaultTitles = setOf("Cuộc trò chuyện mới", "New conversation")

    fun isDefault(title: String?): Boolean = title == null ||
        normalizeWhitespace(title).let { it.isEmpty() || it in defaultTitles }

    fun fromFirstQuestion(question: String): String {
        val normalized = normalizeWhitespace(question)
        if (normalized.length <= MAX_LENGTH) return normalized
        var end = MAX_LENGTH - 1
        if (normalized[end - 1].isHighSurrogate() && normalized[end].isLowSurrogate()) end--
        return normalized.substring(0, end).trimEnd() + "…"
    }

    private fun normalizeWhitespace(text: String): String = buildString {
        var pendingSpace = false
        text.forEach { character ->
            if (character.isWhitespace() || character == '\u0085') {
                if (isNotEmpty()) pendingSpace = true
            } else {
                if (pendingSpace) append(' ')
                append(character)
                pendingSpace = false
            }
        }
    }
}
