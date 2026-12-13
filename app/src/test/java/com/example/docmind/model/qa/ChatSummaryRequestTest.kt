package com.example.docmind.model.qa

import com.example.docmind.model.local.entity.DocumentEntity
import org.junit.Assert.*
import org.junit.Test

class ChatSummaryRequestTest {
    private fun document(id: Long, name: String) = DocumentEntity(
        documentId = id, userId = 1, fileName = name, filePath = "/$name",
        fileType = "text/plain", fileSize = 1, processingStatus = "READY", uploadDate = 1
    )

    @Test fun recognizesVietnameseAndEnglishCommands() {
        listOf("tóm tắt", "TÓM TẮT tài liệu này", "hãy tóm tắt giúp tôi",
            "bạn có thể tóm tắt tài liệu không?", "tom tat tat ca tai lieu",
            "Please summarize this document", "Can you please summarise report.pdf").forEach {
            assertTrue(it, ChatSummaryRequest.matches(it))
        }
        listOf("Tóm tắt là gì?", "Không tóm tắt", "Giải thích cách tóm tắt",
            "Báo cáo có phần tóm tắt không?", "What is a summary?", "Tom tat nghia la gi?").forEach {
            assertFalse(it, ChatSummaryRequest.matches(it))
        }
    }

    @Test fun resolvesSingleNamedAndExplicitAllDocuments() {
        val first = document(1, "Bao_cao.pdf")
        val second = document(2, "Ke_hoach.docx")
        val docs = listOf(first, second)
        assertEquals(listOf(first), ChatSummaryRequest.select("tóm tắt", listOf(first)))
        assertTrue(ChatSummaryRequest.select("tóm tắt", docs).isEmpty())
        assertEquals(listOf(second), ChatSummaryRequest.select("tóm tắt Ke_hoach.docx", docs))
        assertEquals(listOf(first), ChatSummaryRequest.select("tom tat Bao_cao", docs))
        assertEquals(docs, ChatSummaryRequest.select("tóm tắt tất cả tài liệu", docs))
        assertEquals(docs, ChatSummaryRequest.select("summarize all documents", docs))
        assertTrue(ChatSummaryRequest.select("tóm tắt missing.pdf", listOf(first)).isEmpty())
    }

    @Test fun exactFileNameWinsAndAmbiguousStemsRequireSelection() {
        val pdf = document(1, "report.pdf")
        val word = document(2, "report.docx")
        assertEquals(listOf(pdf), ChatSummaryRequest.select("summarize report.pdf", listOf(pdf, word)))
        assertTrue(ChatSummaryRequest.select("summarize report", listOf(pdf, word)).isEmpty())
        assertTrue(ChatSummaryRequest.select("summarize planetary.pdf", listOf(document(3, "planet.pdf"))).isEmpty())
        assertTrue(ChatSummaryRequest.select("summarize report-2024.pdf", listOf(pdf)).isEmpty())
    }
}
