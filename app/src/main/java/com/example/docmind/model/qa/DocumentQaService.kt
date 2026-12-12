package com.example.docmind.model.qa

import com.example.docmind.model.repository.DocMindRepository
import com.example.docmind.model.source.CitedSourceSnapshot
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

class DocumentQaService(
    private val repository: DocMindRepository,
    extractor: DocumentTextExtractor,
    private val api: QaApi,
    private val indexer: DocumentIndexer = DocumentIndexer(repository, extractor, api),
    private val summaryService: DocumentSummaryService = DocumentSummaryService(repository, extractor, api)
) {
    suspend fun ask(userId: Long, conversationId: Long, question: String, retryId: Long?, sourcesTitle: String,
        noEvidence: String, onQuestion: (Long) -> Unit, onProgress: (Boolean) -> Unit,
        language: String = "auto", summaryTitle: String = "Overview", keyPointsTitle: String = "Key takeaways",
        chooseSummaryDocument: String = "Please specify a file name or select one document in the conversation scope."): String {
        if (ChatSummaryRequest.matches(question)) {
            return summarizeInChat(userId, conversationId, question, retryId, onQuestion, onProgress,
                language, summaryTitle, keyPointsTitle, chooseSummaryDocument)
        }
        val context = repository.qaContext(userId, conversationId)
        if (context.documents.isEmpty()) throw QaFailure("documents")
        val questionId = repository.beginQaQuestion(userId, conversationId, question, retryId, context.conversation.scopeRevision)
        onQuestion(questionId)
        onProgress(true)
        val query = api.embed(listOf(question), query = true)
        val queryVector = query.vectors.single()
        val model = query.model + "|chunk-v1"
        val candidates = mutableListOf<VectorChunk>()
        val sourcesById = mutableMapOf<String, QaSource>()
        val snapshots = mutableMapOf<String, CitedSourceSnapshot>()
        for (doc in context.documents) {
            coroutineContext.ensureActive()
            val chunks = indexer.ensureIndexed(userId, doc.documentId, query.model, queryVector.size)
            val indexedDocument = repository.ownedDocument(userId, doc.documentId)
            chunks.forEach { chunk ->
                val id = "d${doc.documentId}:c${chunk.chunkIndex}"
                candidates += VectorChunk(id, chunk.content, RagMath.decode(chunk.embedding!!), model)
                sourcesById[id] = QaSource(id,
                    doc.fileName + (chunk.pageNumber?.let { " (p. $it)" } ?: ""), chunk.content)
                snapshots[id] = CitedSourceSnapshot(id, doc.documentId, chunk.chunkIndex,
                    indexedDocument.indexRevision, doc.fileName, chunk.content,
                    chunk.sourceFingerprint, chunk.sourceVersion, chunk.locatorPayload)
            }
            val top = RagMath.retrieve(queryVector, model, candidates)
            candidates.clear()
            candidates.addAll(top)
            val retained = top.map { it.id }.toSet()
            sourcesById.keys.retainAll(retained)
            snapshots.keys.retainAll(retained)
        }
        val selected = RagMath.retrieve(queryVector, model, candidates).map { sourcesById.getValue(it.id) }
        onProgress(false)
        val history = context.messages.filter { it.messageId != retryId && it.messageId > context.conversation.scopeStartMessageId }.sortedBy { it.messageId }.takeLast(8)
            .map { QaHistory(it.role, it.content.take(4000)) }
        val result = if (selected.isEmpty()) QaAnswer(noEvidence, emptyList(), false)
            else api.answer(question, history, selected)
        require(result.sourceIds.all { id -> selected.any { it.id == id } })
        if (result.grounded && result.sourceIds.isEmpty()) throw QaFailure("response")
        val answer = if (!result.grounded) noEvidence else {
            val cited = result.sourceIds.distinct().map { id -> sourcesById.getValue(id) }
            var answerText = result.answer
            cited.forEachIndexed { index, source -> answerText = answerText.replace("[${source.id}]", "[${index + 1}]") }
            answerText
        }
        coroutineContext.ensureActive()
        val current = repository.qaContext(userId, conversationId)
        require(current.conversation.scopeRevision == context.conversation.scopeRevision)
        require(current.documents.map { it.documentId }.toSet().containsAll(context.documents.map { it.documentId }))
        repository.completeQaAnswer(userId, conversationId, questionId, answer,
            context.conversation.scopeRevision, context.documents.map { it.documentId }.toSet(),
            if (result.grounded) result.sourceIds.distinct().map { snapshots.getValue(it) } else emptyList())
        return answer
    }

    private suspend fun summarizeInChat(
        userId: Long, conversationId: Long, question: String, retryId: Long?,
        onQuestion: (Long) -> Unit, onProgress: (Boolean) -> Unit,
        language: String, summaryTitle: String, keyPointsTitle: String, chooseDocument: String
    ): String {
        val context = repository.qaContext(userId, conversationId, includeUnindexed = true)
        if (context.documents.isEmpty()) throw QaFailure("summary_documents")
        val selected = ChatSummaryRequest.select(question, context.documents)
        if (selected.size > 10) throw QaFailure("summary_limit")
        val questionId = repository.beginQaQuestion(userId, conversationId, question, retryId,
            context.conversation.scopeRevision)
        onQuestion(questionId)
        onProgress(false)
        val answer = if (selected.isEmpty()) {
            chooseDocument + "\n\n" + context.documents.take(10).joinToString("\n") { "• ${it.fileName}" }
        } else {
            selected.map { document ->
                coroutineContext.ensureActive()
                val result = try {
                    summaryService.summarize(userId, document.documentId, language)
                } catch (failure: QaFailure) {
                    throw QaFailure(when (failure.code) {
                        "large" -> "summary_large"
                        "unsupported" -> "summary_unsupported"
                        else -> failure.code
                    }, failure.document)
                }
                buildString {
                    appendLine(document.fileName)
                    appendLine()
                    appendLine(summaryTitle)
                    appendLine(result.summary)
                    appendLine()
                    appendLine(keyPointsTitle)
                    result.keyPoints.forEach { appendLine("• $it") }
                }.trim()
            }.joinToString("\n\n")
        }
        coroutineContext.ensureActive()
        repository.completeQaAnswer(userId, conversationId, questionId, answer,
            expectedScopeRevision = context.conversation.scopeRevision,
            expectedDocumentIds = selected.map { it.documentId }.toSet(),
            includeUnindexed = true)
        return answer
    }
}
