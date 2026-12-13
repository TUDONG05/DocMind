package com.example.docmind.model.quiz

import org.junit.Assert.*
import org.junit.Test

class QuizModelsTest {
    private fun question() = QuizQuestion(
        question = "Room dùng để làm gì?",
        options = listOf("Lưu dữ liệu", "Vẽ ảnh", "Phát nhạc", "Gửi email"),
        correctAnswerIndex = 0,
        explanation = "Room là thư viện cơ sở dữ liệu.",
        evidence = "Ứng dụng lưu dữ liệu bằng Room."
    )

    @Test fun roundTripsVietnameseQuestionsAndIncompleteAnswers() {
        val questions = listOf(question())
        assertEquals(questions, QuizPayloadCodec.decodeQuestions(QuizPayloadCodec.encodeQuestions(questions)))
        val answers = listOf(null, 0, 3)
        assertEquals(answers, QuizPayloadCodec.decodeAnswers(QuizPayloadCodec.encodeAnswers(answers)))
    }

    @Test fun validatesQuestionCountAndDistinctOptionsAndQuestions() {
        reject { QuizValidation.validateQuestions(emptyList()) }
        reject { QuizValidation.validateQuestions(listOf(question()), expectedCount = 5) }
        reject { QuizValidation.validateQuestions(listOf(question(), question())) }
        reject { QuizValidation.validateQuestions(listOf(question().copy(options = listOf("Room", " room ", "A", "B")))) }
        reject { QuizValidation.validateQuestions(listOf(question().copy(options = listOf("A", "B", "C")))) }
    }

    @Test fun rejectsInvalidIndexesBlankFieldsAndOversizedText() {
        val invalid = listOf(
            question().copy(correctAnswerIndex = 4),
            question().copy(question = " "),
            question().copy(explanation = ""),
            question().copy(evidence = ""),
            question().copy(question = "a".repeat(2_001)),
            question().copy(options = listOf("a".repeat(501), "B", "C", "D")),
            question().copy(explanation = "a".repeat(3_001)),
            question().copy(evidence = "a".repeat(1_501))
        )
        invalid.forEach { item -> reject { QuizValidation.validateQuestions(listOf(item)) } }
        reject { QuizPayloadCodec.encodeAnswers(listOf(4)) }
    }

    @Test fun rejectsMalformedUnsupportedTruncatedAndTrailingPayloads() {
        reject { QuizPayloadCodec.decodeQuestions("zz") }
        reject { QuizPayloadCodec.decodeQuestions("00000002") }
        reject { QuizPayloadCodec.decodeQuestions("000000010000000b") }
        reject { QuizPayloadCodec.decodeAnswers("000000010000000100000004") }
        val valid = QuizPayloadCodec.encodeQuestions(listOf(question()))
        reject { QuizPayloadCodec.decodeQuestions(valid.dropLast(2)) }
        reject { QuizPayloadCodec.decodeQuestions(valid + "00") }
    }

    @Test fun supportsMaximumBoundedUnicodePayload() {
        val questions = List(50) { index ->
            question().copy(
                question = "$index".padEnd(2_000, '界'),
                options = List(4) { "選$it" + "界".repeat(498) },
                explanation = "界".repeat(3_000),
                evidence = "界".repeat(1_500),
                sourceDocumentId = 1,
                sourceDocumentName = "界".repeat(500)
            )
        }
        val payload = QuizPayloadCodec.encodeQuestions(questions)
        assertTrue(payload.toByteArray(Charsets.UTF_8).size < 2 * 1024 * 1024 - 16_384)
        assertEquals(questions, QuizPayloadCodec.decodeQuestions(payload))
        assertEquals(List(50) { it % 4 }, QuizPayloadCodec.decodeAnswers(QuizPayloadCodec.encodeAnswers(List(50) { it % 4 })))
    }

    @Test fun readsFixedVersionOneQuestionAndAnswerPayloads() {
        val legacy = "000000010000000100015100014100014200014300014400000002000145000158"
        assertEquals(listOf(QuizQuestion("Q", listOf("A", "B", "C", "D"), 2, "E", "X")), QuizPayloadCodec.decodeQuestions(legacy))
        assertEquals(listOf(null, 2), QuizPayloadCodec.decodeAnswers("0000000100000002ffffffff00000002"))
    }

    @Test fun rejectsIncompleteSourceAttributionAndOversizedFrames() {
        reject { QuizValidation.validateQuestions(listOf(question().copy(sourceDocumentId = 1))) }
        reject { QuizValidation.validateQuestions(listOf(question().copy(sourceDocumentName = "doc"))) }
        reject { QuizValidation.validateQuestions(listOf(question().copy(sourceDocumentId = 0, sourceDocumentName = "doc"))) }
        reject { QuizValidation.validateQuestions(List(51) { question().copy(question = "Q $it") }) }
        reject { QuizPayloadCodec.decodeQuestions("b2:" + "A".repeat(2_500_000)) }
        reject { QuizPayloadCodec.decodeQuestions("b2:!!!!") }
    }

    @Test fun computesScoreFromStoredAnswers() {
        val questions = List(5) { question().copy(question = "Câu $it") }
        val attempt = QuizAttempt(1, 1, "doc", questions, listOf(0, 1, 0, 3, 0), 1, 2, "fingerprint", "v1")
        assertEquals(3, attempt.correctCount)
        assertEquals(60, attempt.scorePercent)
    }

    private fun reject(block: () -> Unit) {
        try {
            block()
            fail("Expected invalid quiz to be rejected")
        } catch (_: IllegalArgumentException) {
        }
    }
}
