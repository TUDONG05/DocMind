package com.example.docmind.model.source

import android.content.Context
import android.net.Uri
import android.util.Xml
import com.example.docmind.model.qa.QaFailure
import com.tom_roush.pdfbox.pdmodel.PDDocument
import kotlinx.coroutines.ensureActive
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import kotlin.coroutines.coroutineContext

object CanonicalDocumentParser {
    const val CURRENT_SOURCE_VERSION = "extractor-3/canonical-1/chunker-2"
    const val MAX_FILE_BYTES = 15 * 1024 * 1024

    fun fingerprint(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes).joinToString("") { "%02x".format(it.toInt() and 255) }

    suspend fun read(context: Context, path: String): ByteArray {
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(context.applicationContext)
        return (if (path.startsWith("content://") || path.startsWith("file://"))
            context.contentResolver.openInputStream(Uri.parse(path)) else File(path).inputStream())
            ?.use { readBounded(it, MAX_FILE_BYTES) } ?: throw QaFailure("document")
    }

    suspend fun parse(bytes: ByteArray, extension: String, mimeType: String = "", maxTextChars: Int = 200_000): CanonicalDocument {
        if (bytes.size > MAX_FILE_BYTES) throw QaFailure("large")
        val kind = when {
            extension.lowercase() == "pdf" || mimeType == "application/pdf" -> SourceKind.PDF
            extension.lowercase() == "docx" -> SourceKind.DOCX
            extension.lowercase() == "xlsx" -> SourceKind.XLSX
            extension.lowercase() in setOf("txt", "md") ||
                mimeType in setOf("text/plain", "text/markdown", "text/x-markdown") -> SourceKind.TEXT
            else -> throw QaFailure("unsupported")
        }
        val blocks = when (kind) {
            SourceKind.PDF -> pdf(bytes, maxTextChars)
            SourceKind.DOCX -> word(unzip(bytes))
            SourceKind.XLSX -> excel(unzip(bytes))
            SourceKind.TEXT -> {
                if (bytes.size > maxTextChars.toLong() * 4) throw QaFailure("large")
                val text = bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")
                    .replace("\r\n", "\n").replace('\r', '\n')
                if (text.isEmpty()) emptyList()
                else listOf(CanonicalBlock(text, SourceSpan(0, text.length)))
            }
        }
        if (blocks.sumOf { it.text.length.toLong() } > maxTextChars) throw QaFailure("large")
        if (blocks.none { it.text.isNotBlank() }) throw QaFailure("empty")
        return CanonicalDocument(fingerprint(bytes), CURRENT_SOURCE_VERSION, kind, blocks)
    }

    private suspend fun pdf(bytes: ByteArray, maxTextChars: Int): List<CanonicalBlock> =
        PDDocument.load(bytes).use { document ->
            if (document.numberOfPages > 300) throw QaFailure("large")
            if (!document.currentAccessPermission.canExtractContent()) throw QaFailure("document")
            val blocks = mutableListOf<CanonicalBlock>()
            for (page in 1..document.numberOfPages) {
                coroutineContext.ensureActive()
                val text = PdfTextGeometry.extractPage(document, page).text
                if (text.isNotEmpty()) blocks += CanonicalBlock(text, SourceSpan(0, text.length, pageNumber = page))
                if (blocks.sumOf { it.text.length.toLong() } > maxTextChars) throw QaFailure("large")
            }
            blocks
        }

    private suspend fun readBounded(input: InputStream, limit: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            coroutineContext.ensureActive()
            val count = input.read(buffer)
            if (count < 0) break
            if (output.size() + count > limit) throw QaFailure("large")
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private suspend fun unzip(bytes: ByteArray): Map<String, ByteArray> {
        val entries = mutableMapOf<String, ByteArray>()
        ZipInputStream(bytes.inputStream()).use { zip ->
            var count = 0
            var total = 0
            while (true) {
                coroutineContext.ensureActive()
                val entry = zip.nextEntry ?: break
                if (++count > 1024) throw QaFailure("large")
                val value = readBounded(zip, 4 * 1024 * 1024)
                total += value.size
                if (total > 16 * 1024 * 1024) throw QaFailure("large")
                if (entry.name == "word/document.xml" || entry.name == "xl/sharedStrings.xml" ||
                    entry.name == "xl/workbook.xml" || entry.name == "xl/_rels/workbook.xml.rels" ||
                    entry.name.matches(Regex("xl/worksheets/[^/]+\\.xml"))) {
                    require(!entries.containsKey(entry.name))
                    entries[entry.name] = value
                }
                zip.closeEntry()
            }
        }
        return entries
    }

    private suspend fun parseXml(bytes: ByteArray, consume: (XmlPullParser) -> Unit) {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        parser.setInput(bytes.inputStream(), null)
        while (parser.eventType != XmlPullParser.END_DOCUMENT) {
            coroutineContext.ensureActive()
            if (parser.eventType == XmlPullParser.DOCDECL) throw QaFailure("document")
            consume(parser)
            parser.next()
        }
    }

    private suspend fun word(entries: Map<String, ByteArray>): List<CanonicalBlock> {
        val xml = entries["word/document.xml"] ?: throw QaFailure("document")
        val blocks = mutableListOf<CanonicalBlock>()
        var blockIndex = -1
        var tableIndex = -1
        var tableDepth = 0
        var row = -1
        var column = -1
        var inCell = false
        var heading = false
        var paragraph = StringBuilder()
        var cell = StringBuilder()
        parseXml(xml) { parser ->
            if (parser.eventType == XmlPullParser.START_TAG) {
                when (parser.name) {
                    "tbl" -> {
                        tableDepth++
                        if (tableDepth != 1) throw QaFailure("unsupported")
                        blockIndex++
                        tableIndex++
                        row = -1
                    }
                    "tr" -> { row++; column = -1 }
                    "tc" -> { column++; inCell = true; cell = StringBuilder() }
                    "p" -> {
                        if (!inCell) blockIndex++
                        paragraph = StringBuilder()
                        heading = false
                    }
                    "pStyle" -> heading = parser.getAttributeValue(
                        "http://schemas.openxmlformats.org/wordprocessingml/2006/main", "val"
                    )?.startsWith("Heading", ignoreCase = true) == true
                    "t" -> paragraph.append(parser.nextText())
                    "tab" -> paragraph.append('\t')
                    "br", "cr" -> paragraph.append('\n')
                }
            } else if (parser.eventType == XmlPullParser.END_TAG) {
                when (parser.name) {
                    "p" -> {
                        val text = paragraph.toString()
                        if (inCell) {
                            if (cell.isNotEmpty()) cell.append('\n')
                            cell.append(text)
                        } else if (text.isNotEmpty()) {
                            blocks += CanonicalBlock(text,
                                SourceSpan(0, text.length, blockIndex = blockIndex), heading)
                        }
                    }
                    "tc" -> {
                        val text = cell.toString()
                        if (text.isNotEmpty()) blocks += CanonicalBlock(text,
                            SourceSpan(0, text.length, blockIndex = blockIndex,
                                tableIndex = tableIndex, row = row, column = column))
                        inCell = false
                    }
                    "tbl" -> tableDepth--
                }
            }
        }
        return blocks
    }

    private suspend fun excel(entries: Map<String, ByteArray>): List<CanonicalBlock> {
        val shared = mutableListOf<String>()
        var sharedText = StringBuilder()
        entries["xl/sharedStrings.xml"]?.let { xml ->
            parseXml(xml) { parser ->
                if (parser.eventType == XmlPullParser.START_TAG) {
                    if (parser.name == "si") sharedText = StringBuilder()
                    if (parser.name == "t") sharedText.append(parser.nextText())
                } else if (parser.eventType == XmlPullParser.END_TAG && parser.name == "si") {
                    shared += sharedText.toString()
                }
            }
        }
        data class Sheet(val id: String, val name: String, val relationship: String)
        val sheets = mutableListOf<Sheet>()
        val relationships = mutableMapOf<String, String>()
        parseXml(entries["xl/workbook.xml"] ?: throw QaFailure("document")) { parser ->
            if (parser.eventType == XmlPullParser.START_TAG && parser.name == "sheet") {
                val id = parser.getAttributeValue(null, "sheetId") ?: throw QaFailure("document")
                val name = parser.getAttributeValue(null, "name") ?: throw QaFailure("document")
                val relationship = parser.getAttributeValue(
                    "http://schemas.openxmlformats.org/officeDocument/2006/relationships", "id"
                ) ?: throw QaFailure("document")
                sheets += Sheet(id, name, relationship)
            }
        }
        parseXml(entries["xl/_rels/workbook.xml.rels"] ?: throw QaFailure("document")) { parser ->
            if (parser.eventType == XmlPullParser.START_TAG && parser.name == "Relationship" &&
                parser.getAttributeValue(null, "TargetMode") != "External") {
                val id = parser.getAttributeValue(null, "Id") ?: throw QaFailure("document")
                val target = parser.getAttributeValue(null, "Target") ?: throw QaFailure("document")
                val segments = mutableListOf<String>()
                val relative = if (target.startsWith("/")) target.drop(1) else "xl/$target"
                relative.split('/').forEach { segment ->
                    when (segment) {
                        "", "." -> Unit
                        ".." -> { if (segments.isEmpty()) throw QaFailure("document"); segments.removeAt(segments.lastIndex) }
                        else -> segments += segment
                    }
                }
                val path = segments.joinToString("/")
                if (path.startsWith("xl/worksheets/")) relationships[id] = path
            }
        }
        if (sheets.isEmpty()) throw QaFailure("document")
        val blocks = mutableListOf<CanonicalBlock>()
        sheets.forEach { sheet ->
            val path = relationships[sheet.relationship] ?: throw QaFailure("document")
            val xml = entries[path] ?: throw QaFailure("document")
            var reference = ""
            var type: String? = null
            var value = StringBuilder()
            var inline = StringBuilder()
            var inCell = false
            parseXml(xml) { parser ->
                if (parser.eventType == XmlPullParser.START_TAG) {
                    when (parser.name) {
                        "c" -> {
                            reference = parser.getAttributeValue(null, "r")?.uppercase() ?: throw QaFailure("document")
                            if (!reference.matches(Regex("[A-Z]{1,3}[1-9][0-9]{0,6}"))) throw QaFailure("document")
                            type = parser.getAttributeValue(null, "t")
                            value = StringBuilder()
                            inline = StringBuilder()
                            inCell = true
                        }
                        "v" -> if (inCell) value.append(parser.nextText())
                        "t" -> if (inCell) inline.append(parser.nextText())
                    }
                } else if (parser.eventType == XmlPullParser.END_TAG && parser.name == "c") {
                    val text = when (type) {
                        "s" -> shared.getOrNull(value.toString().toIntOrNull() ?: -1) ?: throw QaFailure("document")
                        "inlineStr" -> inline.toString()
                        else -> value.toString()
                    }
                    val row = reference.dropWhile { it.isLetter() }.toInt()
                    val column = columnNumber(reference.takeWhile { it.isLetter() })
                    if (row > 1_048_576 || column > 16_384) throw QaFailure("document")
                    if (text.isNotEmpty()) blocks += CanonicalBlock(text, SourceSpan(
                        0, text.length, row = row - 1, column = column - 1,
                        sheetId = sheet.id, sheetName = sheet.name, cellReference = reference))
                    inCell = false
                }
            }
        }
        return blocks
    }

    private fun columnNumber(letters: String): Int =
        letters.fold(0) { total, letter -> total * 26 + (letter - 'A' + 1) }
}
