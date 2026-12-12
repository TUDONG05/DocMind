package com.example.docmind.model.qa

import java.text.Normalizer
import java.util.Locale

object ChatQuizRequest {
    private const val NUMBER_PATTERN = """[+-]?(?:\d+(?:[.,]\d+)?|[.,]\d+)"""
    private fun normalize(question: String): String = Normalizer.normalize(question.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").replace('đ', 'd').replace(Regex("\\s+"), " ").trim()

    fun matches(question: String): Boolean {
        val text = normalize(question)
        if (Regex("\\b(trac nghiem|quiz) +(la gi|nghia la gi|means?|is what)\\b").containsMatchIn(text)) return false
        val prefix = """(?:(?:hay|vui long|lam on|ban|co the|giup toi|giup minh|toi muon|minh muon|please|can you|could you) +)*(?:tao|lap|soan|sinh|generate|create|make)"""
        val shorthand = Regex("""^$prefix *$NUMBER_PATTERN *(?:cau(?: *hoi)?|questions?)\b(?: *(?:di|please))?(?: +(?:tu|from|dua tren|based on) +.+)?(?: *(?:di|please))?[.!?]*$""")
        return shorthand.matches(text) || Regex("^$prefix +(?:.* )?(?:trac nghiem|cau hoi trac nghiem|quiz|multiple choice questions)\\b")
            .containsMatchIn(text)
    }

    fun questionCount(question: String): Int {
        val text = normalize(question)
        val requested = Regex("""(?<![\d.,+-])($NUMBER_PATTERN) *(?:cau(?: *hoi)?|questions?)\b""").find(text)?.groupValues?.get(1)
        val count = if (requested == null) 5 else requested.toIntOrNull() ?: throw QaFailure("quiz_count")
        if (count !in 1..50) throw QaFailure("quiz_count")
        return count
    }
}
