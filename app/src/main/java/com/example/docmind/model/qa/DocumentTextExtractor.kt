package com.example.docmind.model.qa

import android.content.Context
import com.example.docmind.model.local.entity.DocumentEntity
import com.example.docmind.model.source.CanonicalDocumentParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class QaFailure(val code: String, val document: String? = null) : Exception(code)

class DocumentTextExtractor(context: Context) {
    private val context = context.applicationContext

    suspend fun fingerprint(document: DocumentEntity): String = withContext(Dispatchers.IO) {
        CanonicalDocumentParser.fingerprint(CanonicalDocumentParser.read(context, document.filePath))
    }

    suspend fun extract(document: DocumentEntity): List<TextChunk> = withContext(Dispatchers.IO) {
        try {
            val bytes = CanonicalDocumentParser.read(context, document.filePath)
            CanonicalDocumentParser.parse(bytes, document.fileName.substringAfterLast('.', ""), document.fileType).chunks()
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            if (error is QaFailure) throw QaFailure(error.code, error.document ?: document.fileName)
            throw QaFailure("document", document.fileName)
        }
    }
}
