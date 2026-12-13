package com.example.docmind.model.qa

import com.example.docmind.model.local.entity.DocumentEntity
import java.text.Normalizer
import java.util.Locale

object ChatSummaryRequest {
    private fun normalize(text: String): String = Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").replace('đ', 'd')
        .replace(Regex("\\s+"), " ").trim()

    fun matches(question: String): Boolean {
        val text = normalize(question)
        if (Regex("\\b(tom tat|summary) (la gi|nghia la gi|means)\\b").containsMatchIn(text)) return false
        return Regex("^(?:(?:hay|vui long|lam on|ban|co the|giup toi|giup minh|toi muon|minh muon|please|can you|could you) +)*(?:tom tat|summarize|summarise)(?:\\b|$)")
            .containsMatchIn(text)
    }

    fun select(question: String, documents: List<DocumentEntity>): List<DocumentEntity> {
        val text = normalize(question)
        fun mentions(name: String): Boolean =
            Regex("(?<![\\p{L}\\p{N}_])" + Regex.escape(name) + "(?![\\p{L}\\p{N}_])").containsMatchIn(text)
        val exact = documents.filter { mentions(normalize(it.fileName)) }
        if (exact.isNotEmpty()) return exact
        if (Regex("\\S+\\.(pdf|docx|xlsx|txt|md)\\b").containsMatchIn(text)) return emptyList()
        val named = documents.filter { document ->
            val stem = normalize(document.fileName).substringBeforeLast('.')
            stem.length >= 4 && mentions(stem)
        }
        if (named.isNotEmpty()) return named.takeIf { it.size == 1 }.orEmpty()
        if (Regex("\\b(tat ca|toan bo cac|all|every)\\b").containsMatchIn(text)) return documents
        return documents.takeIf { it.size == 1 }.orEmpty()
    }
}
