package com.example.docmind

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.docmind.model.local.DocMindDatabase
import com.example.docmind.model.local.entity.DocumentEntity
import com.example.docmind.model.local.entity.UserEntity
import com.example.docmind.model.qa.*
import com.example.docmind.model.quiz.QuizQuestion
import com.example.docmind.model.repository.DocMindRepository
import com.example.docmind.model.repository.QuizRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class DocumentQuizServiceTest {
    @Test fun sendsWholeLongDocumentAndPersistsValidatedQuestions() = runBlocking {
        fixture { database, documents, quizzes, owner, document, file ->
            val content = "DocMind dung Room. ".repeat(15_000) + "KET LUAN CUOI"
            file.writeText(content)
            var calls = 0
            val service = service(documents, quizzes) { title, actual, count, language ->
                calls++
                assertEquals(document.fileName, title)
                assertEquals(content, actual)
                assertTrue(actual.length > 200_000)
                assertTrue(actual.endsWith("KET LUAN CUOI"))
                assertEquals(5, count)
                assertEquals("vi", language)
                questions("KET LUAN CUOI")
            }
            val attempt = service.generate(owner, document.documentId, 5, "vi")
            assertEquals(1, calls)
            assertEquals(5, attempt.questions.size)
            assertEquals(attempt, QuizRepository(database).get(owner, attempt.id))
            assertEquals(List(5) { null }, attempt.answers)
            assertTrue(attempt.sourceFingerprint.isNotBlank())
            assertTrue(attempt.sourceVersion.isNotBlank())
        }
    }

    @Test fun rejectsInvalidCountUngroundedEvidenceAndMalformedResponseWithoutSaving() = runBlocking {
        fixture { _, documents, quizzes, owner, document, _ ->
            var calls = 0
            val invalidCount = service(documents, quizzes) { _, _, _, _ ->
                calls++
                questions("Source evidence")
            }
            assertNotNull(runCatching { invalidCount.generate(owner, document.documentId, 0, "vi") }.exceptionOrNull())
            assertEquals(0, calls)
            val invalidResponses = listOf(
                questions("Invented evidence"),
                questions("Source evidence").take(4),
                questions("Source evidence").map { it.copy(options = listOf("A", "A", "C", "D")) }
            )
            invalidResponses.forEach { response ->
                val generator = service(documents, quizzes) { _, _, _, _ -> response }
                assertNotNull(runCatching { generator.generate(owner, document.documentId, 5, "vi") }.exceptionOrNull())
                assertTrue(quizzes.list(owner, document.documentId).isEmpty())
            }
        }
    }

    @Test fun rejectsSourceChangedDuringGeneration() = runBlocking {
        fixture { _, documents, quizzes, owner, document, file ->
            val generator = service(documents, quizzes) { _, _, _, _ ->
                file.writeText("Changed source after generation began")
                questions("Source evidence")
            }
            val failure = runCatching { generator.generate(owner, document.documentId, 5, "vi") }.exceptionOrNull()
            assertTrue(failure is QaFailure)
            assertEquals("quiz_changed", (failure as QaFailure).code)
            assertTrue(quizzes.list(owner, document.documentId).isEmpty())
        }
    }

    @Test fun rejectsDocumentDeletedDuringGeneration() = runBlocking {
        fixture { database, documents, quizzes, owner, document, _ ->
            val generator = service(documents, quizzes) { _, _, _, _ ->
                documents.deleteDocument(document)
                questions("Source evidence")
            }
            assertNotNull(runCatching { generator.generate(owner, document.documentId, 5, "vi") }.exceptionOrNull())
            database.openHelper.readableDatabase.query("SELECT COUNT(*) FROM QuizAttempts").use {
                assertTrue(it.moveToFirst())
                assertEquals(0, it.getInt(0))
            }
        }
    }

    @Test fun distributesTwentyAndFiftyQuestionsAcrossEverySourceWithTrustedLabels() = runBlocking {
        fixture { database, documents, quizzes, owner, document, _ ->
            secondDocument(documents, owner) { second, _ ->
                for (total in listOf(20, 50)) {
                    val requested = mutableListOf<Pair<String, Int>>()
                    val generator = service(documents, quizzes) { title, content, count, _ ->
                        requested += title to count
                        questions(content, count, title).map {
                            it.copy(sourceDocumentId = 999, sourceDocumentName = "Forged name")
                        }
                    }
                    val attempt = generator.generate(owner, listOf(second.documentId, document.documentId), total, "vi")
                    assertEquals(listOf(total / 2, total / 2), requested.map { it.second })
                    assertEquals(total, attempt.questions.size)
                    assertEquals(setOf(document.documentId, second.documentId), attempt.sources.map { it.documentId }.toSet())
                    assertTrue(attempt.questions.all {
                        it.sourceDocumentId == document.documentId && it.sourceDocumentName == document.fileName ||
                            it.sourceDocumentId == second.documentId && it.sourceDocumentName == second.fileName
                    })
                    assertEquals(attempt, QuizRepository(database).get(owner, attempt.id))
                }
            }
        }
    }

    @Test fun multiSourceFailureAndInsufficientCountNeverSavePartialAttempts() = runBlocking {
        fixture { _, documents, quizzes, owner, document, _ ->
            secondDocument(documents, owner) { second, _ ->
                var calls = 0
                val generator = service(documents, quizzes) { title, content, count, _ ->
                    calls++
                    if (calls == 2) throw QaFailure("quiz_insufficient")
                    questions(content, count, title)
                }
                val ids = listOf(document.documentId, second.documentId)
                val tooFew = runCatching { generator.generate(owner, ids, 1, "vi") }.exceptionOrNull()
                assertEquals("quiz_count_sources", (tooFew as QaFailure).code)
                assertEquals(0, calls)
                val failure = runCatching { generator.generate(owner, ids, 20, "vi") }.exceptionOrNull()
                assertEquals("quiz_insufficient", (failure as QaFailure).code)
                assertTrue(quizzes.list(owner, ids).isEmpty())
            }
        }
    }

    @Test fun rechecksEarlierSourceAfterLastDocumentGeneration() = runBlocking {
        fixture { _, documents, quizzes, owner, document, file ->
            secondDocument(documents, owner) { second, _ ->
                val generator = service(documents, quizzes) { title, content, count, _ ->
                    if (title == second.fileName) file.writeText("Changed while the other source was processed")
                    questions(content, count, title)
                }
                val ids = listOf(document.documentId, second.documentId)
                val failure = runCatching { generator.generate(owner, ids, 20, "vi") }.exceptionOrNull()
                assertEquals("quiz_changed", (failure as QaFailure).code)
                assertTrue(quizzes.list(owner, ids).isEmpty())
            }
        }
    }

    @Test fun duplicateQuestionsAcrossSourcesAndAggregateOverflowFailWithoutSaving() = runBlocking {
        fixture { _, documents, quizzes, owner, document, file ->
            secondDocument(documents, owner) { second, secondFile ->
                val ids = listOf(document.documentId, second.documentId)
                var calls = 0
                val generator = service(documents, quizzes) { _, content, count, _ ->
                    calls++
                    questions(content, count)
                }
                val duplicate = runCatching { generator.generate(owner, ids, 20, "vi") }.exceptionOrNull()
                assertEquals("response", (duplicate as QaFailure).code)
                assertEquals(2, calls)
                assertTrue(quizzes.list(owner, ids).isEmpty())
                file.writeText("a".repeat(1_100_000))
                secondFile.writeText("b".repeat(1_100_000))
                calls = 0
                val large = runCatching { generator.generate(owner, ids, 20, "vi") }.exceptionOrNull()
                assertEquals("large", (large as QaFailure).code)
                assertEquals(0, calls)
                assertTrue(quizzes.list(owner, ids).isEmpty())
            }
        }
    }

    @Test fun checksEverySourceOwnerBeforeCallingAi() = runBlocking {
        fixture { _, documents, quizzes, owner, document, _ ->
            val otherOwner = documents.insertUser(UserEntity(fullName = "Other", email = "other-quiz@test.com",
                passwordHash = "x", createdAt = "now"))
            secondDocument(documents, otherOwner) { second, _ ->
                var calls = 0
                val generator = service(documents, quizzes) { _, _, _, _ ->
                    calls++
                    error("Must not generate from another account")
                }
                assertNotNull(runCatching {
                    generator.generate(owner, listOf(document.documentId, second.documentId), 20, "vi")
                }.exceptionOrNull())
                assertEquals(0, calls)
                assertTrue(quizzes.list(owner, document.documentId).isEmpty())
            }
        }
    }

    private suspend fun secondDocument(documents: DocMindRepository, owner: Long,
        block: suspend (DocumentEntity, File) -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.cacheDir, "quiz-second-${UUID.randomUUID()}.md")
        try {
            file.writeText("Second source evidence")
            val document = DocumentEntity(userId = owner, fileName = file.name, filePath = file.absolutePath,
                fileType = "text/markdown", fileSize = file.length(), processingStatus = "READY", uploadDate = 2)
                .let { it.copy(documentId = documents.insertDocument(it)) }
            block(document, file)
        } finally {
            file.delete()
        }
    }

    private fun service(
        documents: DocMindRepository,
        quizzes: QuizRepository,
        generate: suspend (String, String, Int, String) -> List<QuizQuestion>
    ) = DocumentQuizService(documents, quizzes,
        DocumentTextExtractor(InstrumentationRegistry.getInstrumentation().targetContext),
        object : QaApi {
            override suspend fun embed(texts: List<String>, query: Boolean): EmbeddingBatch = error("unused")
            override suspend fun answer(question: String, history: List<QaHistory>, sources: List<QaSource>): QaAnswer = error("unused")
            override suspend fun generateQuiz(title: String, content: String, questionCount: Int, language: String) =
                generate(title, content, questionCount, language)
        })

    private fun questions(evidence: String, count: Int = 5, prefix: String = "Question") = List(count) { index ->
        QuizQuestion("$prefix $index", listOf("A", "B", "C", "D"), index % 4, "Explanation $index", evidence)
    }

    private suspend fun fixture(
        block: suspend (DocMindDatabase, DocMindRepository, QuizRepository, Long, DocumentEntity, File) -> Unit
    ) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, DocMindDatabase::class.java)
            .addCallback(DocMindDatabase.QUIZ_SOURCE_CALLBACK).build()
        val file = File(context.cacheDir, "quiz-${UUID.randomUUID()}.md")
        try {
            file.writeText("Source evidence")
            val documents = DocMindRepository(database)
            val owner = documents.insertUser(UserEntity(fullName = "Owner", email = "quiz@test.com", passwordHash = "x", createdAt = "now"))
            val document = DocumentEntity(userId = owner, fileName = file.name, filePath = file.absolutePath,
                fileType = "text/markdown", fileSize = file.length(), processingStatus = "READY", uploadDate = 1)
                .let { it.copy(documentId = documents.insertDocument(it)) }
            block(database, documents, QuizRepository(database), owner, document, file)
        } finally {
            database.close()
            file.delete()
        }
    }
}
