package com.example.docmind.model.qa

import org.junit.Assert.*
import org.junit.Test

class ChatQuizRequestTest {
    @Test fun matchesImperativeVietnameseAndEnglishRequests() {
        listOf("tạo trắc nghiệm đi", "Hãy tạo 10 câu hỏi trắc nghiệm từ report.pdf",
            "tao trac nghiem", "Vui lòng soạn câu hỏi trắc nghiệm", "tạo 20 câu trắc nghiệm",
            "Please generate a quiz", "Can you create 5 multiple choice questions",
            "tạo 20 câu", "tạo20câu", "Tạo 20 câu hỏi đi", "Hãy tạo20câu hỏi từ first.txt",
            "create 20 questions", "Please create 37 questions from selected documents",
            "tạo 50 câu từ tài liệu đang chọn đi").forEach {
            assertTrue(it, ChatQuizRequest.matches(it))
        }
    }

    @Test fun ordinaryQuestionsAndSummaryRequestsStayOnTheirExistingRoute() {
        listOf("Trắc nghiệm là gì?", "Tóm tắt tài liệu", "What is a quiz?",
            "Tài liệu mô tả cách tạo trắc nghiệm như thế nào?", "tạo20câuvăn",
            "tạo 20 câu văn", "create 20 questions means what?", "Cách tạo 20 câu hỏi như thế nào?").forEach {
            assertFalse(it, ChatQuizRequest.matches(it))
        }
    }

    @Test fun defaultsToFiveAndSupportsEveryCountFromOneToFifty() {
        assertEquals(5, ChatQuizRequest.questionCount("tạo trắc nghiệm đi"))
        assertEquals(5, ChatQuizRequest.questionCount("tạo 5 câu trắc nghiệm"))
        assertEquals(10, ChatQuizRequest.questionCount("tạo 10 câu hỏi trắc nghiệm"))
        assertEquals(10, ChatQuizRequest.questionCount("create 10 questions quiz"))
        assertEquals(20, ChatQuizRequest.questionCount("tạo20câu"))
        assertEquals(37, ChatQuizRequest.questionCount("create 37 questions"))
        (1..50).forEach { count ->
            assertEquals(count, ChatQuizRequest.questionCount("tạo $count câu trắc nghiệm"))
        }
    }

    @Test fun rejectsUnsupportedAndOverflowCounts() {
        listOf("0", "51", "-5", "5.5", "5,5", ".5", "999999999999999999999").forEach { count ->
            assertTrue(count, ChatQuizRequest.matches("tạo $count câu"))
            assertTrue(count, ChatQuizRequest.matches("tạo${count}câu"))
            val failure = runCatching { ChatQuizRequest.questionCount("tạo $count câu") }.exceptionOrNull()
            assertTrue(count, failure is QaFailure)
            assertEquals("quiz_count", (failure as QaFailure).code)
        }
    }
}
