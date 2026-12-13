package com.example.docmind.model.quiz

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

@OptIn(ExperimentalEncodingApi::class)
object QuizPayloadCodec {
    private const val VERSION = 2
    private const val PREFIX = "b2:"
    private const val MAX_PAYLOAD_LENGTH = 2_500_000
    private const val MAX_DECODED_BYTES = 1_500_000
    private const val LEGACY_MAX_PAYLOAD_LENGTH = 600_000

    fun encodeQuestions(questions: List<QuizQuestion>): String {
        QuizValidation.validateQuestions(questions)
        return encode { output ->
            output.writeInt(questions.size)
            questions.forEach { question ->
                output.writeUTF(question.question)
                question.options.forEach(output::writeUTF)
                output.writeInt(question.correctAnswerIndex)
                output.writeUTF(question.explanation)
                output.writeUTF(question.evidence)
                output.writeBoolean(question.sourceDocumentId != null)
                question.sourceDocumentId?.let {
                    output.writeLong(it)
                    output.writeUTF(requireNotNull(question.sourceDocumentName))
                }
            }
        }
    }

    fun decodeQuestions(payload: String): List<QuizQuestion> = decode(payload) { input, version ->
        val count = input.readInt()
        require(count in QuizValidation.MIN_QUESTIONS..QuizValidation.MAX_QUESTIONS) { "Invalid question count" }
        List(count) {
            val question = input.readUTF()
            val options = List(4) { input.readUTF() }
            val correctAnswerIndex = input.readInt()
            val explanation = input.readUTF()
            val evidence = input.readUTF()
            val hasSource = version >= 2 && input.readBoolean()
            QuizQuestion(
                question, options, correctAnswerIndex, explanation, evidence,
                if (hasSource) input.readLong() else null,
                if (hasSource) input.readUTF() else null
            )
        }.also(QuizValidation::validateQuestions)
    }

    fun encodeAnswers(answers: List<Int?>): String {
        require(answers.size in QuizValidation.MIN_QUESTIONS..QuizValidation.MAX_QUESTIONS && answers.all { it == null || it in 0..3 }) { "Invalid answers" }
        return encode { output ->
            output.writeInt(answers.size)
            answers.forEach { output.writeInt(it ?: -1) }
        }
    }

    fun decodeAnswers(payload: String): List<Int?> = decode(payload) { input, _ ->
        val count = input.readInt()
        require(count in QuizValidation.MIN_QUESTIONS..QuizValidation.MAX_QUESTIONS) { "Invalid answer count" }
        List(count) {
            val answer = input.readInt()
            require(answer in -1..3) { "Invalid answer" }
            answer.takeIf { it >= 0 }
        }
    }

    private fun encode(write: (DataOutputStream) -> Unit): String {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { output ->
            output.writeInt(VERSION)
            write(output)
        }
        require(bytes.size() <= MAX_DECODED_BYTES) { "Invalid payload size" }
        return (PREFIX + Base64.Default.encode(bytes.toByteArray()))
            .also { require(it.length <= MAX_PAYLOAD_LENGTH) { "Invalid payload size" } }
    }

    private fun <T> decode(payload: String, read: (DataInputStream, Int) -> T): T {
        require(payload.length in 1..MAX_PAYLOAD_LENGTH) { "Invalid payload size" }
        val framed = payload.startsWith(PREFIX)
        val bytes = if (framed) {
            require(payload.length > PREFIX.length) { "Invalid payload size" }
            try {
                Base64.Default.decode(payload.substring(PREFIX.length))
            } catch (exception: IllegalArgumentException) {
                throw IllegalArgumentException("Invalid payload encoding", exception)
            }
        } else {
            require(payload.length <= LEGACY_MAX_PAYLOAD_LENGTH && payload.length % 2 == 0) { "Invalid payload size" }
            ByteArray(payload.length / 2) { index ->
                val high = payload[index * 2].digitToIntOrNull(16)
                val low = payload[index * 2 + 1].digitToIntOrNull(16)
                require(high != null && low != null) { "Invalid payload encoding" }
                ((high shl 4) or low).toByte()
            }
        }
        require(bytes.size <= MAX_DECODED_BYTES) { "Invalid payload size" }
        try {
            return DataInputStream(ByteArrayInputStream(bytes)).use { input ->
                val version = input.readInt()
                require(version == if (framed) VERSION else 1) { "Unsupported quiz payload" }
                val result = read(input, version)
                require(input.available() == 0) { "Unexpected payload content" }
                result
            }
        } catch (exception: java.io.IOException) {
            throw IllegalArgumentException("Invalid quiz payload", exception)
        }
    }
}
