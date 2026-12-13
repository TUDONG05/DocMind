package com.example.docmind.model.source

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

enum class SourceKind { PDF, DOCX, XLSX, TEXT }

data class SourceSpan(
    val start: Int,
    val end: Int,
    val pageNumber: Int? = null,
    val blockIndex: Int? = null,
    val tableIndex: Int? = null,
    val row: Int? = null,
    val column: Int? = null,
    val sheetId: String? = null,
    val sheetName: String? = null,
    val cellReference: String? = null
) {
    init {
        require(start >= 0 && end > start)
        require(pageNumber == null || pageNumber > 0)
        require(listOf(blockIndex, tableIndex, row, column).all { it == null || it >= 0 })
        require(listOf(sheetId, sheetName, cellReference).all { it == null || it.length <= 1024 })
    }
}

data class SourceLocator(
    val kind: SourceKind,
    val spans: List<SourceSpan>,
    val version: Int = VERSION
) {
    init {
        require(version == VERSION && spans.isNotEmpty() && spans.size <= MAX_SPANS)
        spans.forEach { span ->
            require(when (kind) {
                SourceKind.PDF -> span.pageNumber != null
                SourceKind.DOCX -> span.blockIndex != null
                SourceKind.XLSX -> !span.sheetId.isNullOrBlank() &&
                    span.cellReference?.matches(Regex("[A-Z]{1,3}[1-9][0-9]{0,6}")) == true
                SourceKind.TEXT -> true
            })
        }
    }

    fun encode(): String {
        val bytes = ByteArrayOutputStream().also { output ->
            DataOutputStream(output).use { data ->
                data.writeInt(version)
                data.writeUTF(kind.name)
                data.writeInt(spans.size)
                spans.forEach { span ->
                    data.writeInt(span.start)
                    data.writeInt(span.end)
                    listOf(span.pageNumber, span.blockIndex, span.tableIndex, span.row, span.column)
                        .forEach { data.writeInt(it ?: -1) }
                    listOf(span.sheetId, span.sheetName, span.cellReference).forEach {
                        data.writeBoolean(it != null)
                        if (it != null) data.writeUTF(it)
                    }
                }
            }
        }.toByteArray()
        require(bytes.size * 2 <= MAX_PAYLOAD_BYTES)
        return bytes.joinToString("") { "%02x".format(it.toInt() and 255) }
    }

    companion object {
        const val VERSION = 1
        const val MAX_SPANS = 256
        const val MAX_PAYLOAD_BYTES = 65_536

        fun decode(payload: String): SourceLocator {
            require(payload.length in 1..MAX_PAYLOAD_BYTES && payload.length % 2 == 0)
            require(payload.all { it in '0'..'9' || it in 'a'..'f' })
            try {
                val bytes = ByteArray(payload.length / 2) { index ->
                    payload.substring(index * 2, index * 2 + 2).toInt(16).toByte()
                }
                return DataInputStream(ByteArrayInputStream(bytes)).use { data ->
                    val version = data.readInt()
                    require(version == VERSION)
                    val kind = SourceKind.valueOf(data.readUTF())
                    val count = data.readInt()
                    require(count in 1..MAX_SPANS)
                    val spans = List(count) {
                        val start = data.readInt()
                        val end = data.readInt()
                        fun optionalInt(): Int? = data.readInt().let {
                            require(it >= -1)
                            it.takeIf { value -> value >= 0 }
                        }
                        val page = optionalInt()
                        val block = optionalInt()
                        val table = optionalInt()
                        val row = optionalInt()
                        val column = optionalInt()
                        fun optionalString(): String? = if (data.readBoolean()) data.readUTF() else null
                        SourceSpan(start, end, page, block, table, row, column,
                            optionalString(), optionalString(), optionalString())
                    }
                    require(data.available() == 0)
                    SourceLocator(kind, spans, version)
                }
            } catch (error: Exception) {
                throw IllegalArgumentException("Invalid source locator", error)
            }
        }
    }
}
