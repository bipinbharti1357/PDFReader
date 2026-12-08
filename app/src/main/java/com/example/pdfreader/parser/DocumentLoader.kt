package com.example.pdfreader.parser

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream

/**
 * Detects the real format of a file, extracts its text with the matching parser and keeps an
 * on-device text cache so documents reopen instantly. Nothing ever leaves the device.
 */
class DocumentLoader(private val context: Context) {

    private val pdfParser by lazy { PdfParser(context) }
    private val cacheDir = File(context.filesDir, "text_cache").apply { mkdirs() }

    data class Fingerprint(val size: Long, val lastModified: Long)

    fun cacheFile(documentId: Long) = File(cacheDir, "$documentId.txt")

    fun deleteCache(documentId: Long) {
        cacheFile(documentId).delete()
    }

    /**
     * Fills [content] with pages. Returns the detected [DocumentType].
     * Throws [DocumentException] for user-facing failures.
     */
    suspend fun load(
        uri: Uri,
        typeHint: DocumentType,
        fingerprint: Fingerprint?,
        password: String?,
        content: DocumentContent,
    ): DocumentType = withContext(Dispatchers.IO) {
        readCache(content.documentId, fingerprint)?.let { (type, pages) ->
            content.addPages(pages)
            content.markComplete()
            return@withContext type
        }

        val type: DocumentType
        try {
            type = openStream(uri).use { detect(it, typeHint) }
            when (type) {
                DocumentType.PDF -> openStream(uri).use { stream ->
                    pdfParser.parse(
                        stream, password,
                        onPageCount = { content.setExpectedPages(it) },
                        onPages = { content.addPages(it) },
                    )
                }
                DocumentType.DOCX -> {
                    val r = openStream(uri).use { DocxParser.parse(it) }
                    publishFlowing(content, r.paragraphs, r.pageBreakBefore)
                }
                DocumentType.DOC -> {
                    val bytes = openStream(uri).use { readAllLimited(it) }
                    val r = DocParser.parse(bytes)
                    publishFlowing(content, r.paragraphs, r.pageBreakBefore)
                }
                DocumentType.RTF -> {
                    val text = openStream(uri).use { String(readAllLimited(it), Charsets.ISO_8859_1) }
                    publishFlowing(content, RtfParser.parse(text), emptySet())
                }
                DocumentType.TXT -> {
                    val text = openStream(uri).use { decodeText(readAllLimited(it)) }
                    publishFlowing(content, text.split(Regex("\\r?\\n\\s*\\r?\\n|\\r?\\n(?=\\s{2,}|\\t)")), emptySet())
                }
            }
        } catch (e: OutOfMemoryError) {
            throw DocumentException.TooLarge()
        }
        content.markComplete()
        writeCache(content.documentId, type, fingerprint, content.pages)
        type
    }

    private fun publishFlowing(content: DocumentContent, raw: List<String>, breaks: Set<Int>) {
        // Map raw-paragraph break indexes onto built paragraphs (empty ones are dropped).
        val built = mutableListOf<Paragraph>()
        val builtBreaks = mutableSetOf<Int>()
        raw.forEachIndexed { i, r ->
            val ps = TextSegmenter.buildParagraphs(listOf(r))
            if (i in breaks && ps.isNotEmpty()) builtBreaks += built.size
            built += ps
        }
        if (built.isEmpty()) throw DocumentException.NoText()
        // Use real page breaks only if they produce sensible page sizes, otherwise paginate virtually.
        val avg = if (builtBreaks.isEmpty()) Int.MAX_VALUE else built.sumOf { it.text.length } / (builtBreaks.size + 1)
        val pages = if (avg in 200..TextSegmenter.VIRTUAL_PAGE_CHARS * 3) {
            TextSegmenter.paginate(built, builtBreaks).let { paginateOversized(it) }
        } else {
            TextSegmenter.paginate(built)
        }
        content.addPages(pages)
    }

    private fun paginateOversized(pages: List<Page>): List<Page> {
        val out = mutableListOf<Page>()
        for (p in pages) {
            val chars = p.paragraphs.sumOf { it.text.length }
            if (chars > TextSegmenter.VIRTUAL_PAGE_CHARS * 3) {
                TextSegmenter.paginate(p.paragraphs).forEach { out += Page(out.size, it.paragraphs) }
            } else {
                out += Page(out.size, p.paragraphs)
            }
        }
        return out
    }

    private fun openStream(uri: Uri): InputStream = try {
        context.contentResolver.openInputStream(uri) ?: throw DocumentException.NotAccessible()
    } catch (e: FileNotFoundException) {
        throw DocumentException.NotAccessible(e)
    } catch (e: SecurityException) {
        throw DocumentException.NotAccessible(e)
    } catch (e: IllegalArgumentException) {
        throw DocumentException.NotAccessible(e)
    }

    private fun detect(stream: InputStream, hint: DocumentType): DocumentType {
        val input = BufferedInputStream(stream)
        val head = ByteArray(1024)
        val n = try { input.read(head) } catch (e: IOException) { throw DocumentException.NotAccessible(e) }
        if (n <= 0) throw DocumentException.NoText()
        val str = String(head, 0, n, Charsets.ISO_8859_1)
        return when {
            str.startsWith("%PDF") || str.contains("%PDF-") -> DocumentType.PDF
            n >= 4 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte() && head[2].toInt() == 3 && head[3].toInt() == 4 -> DocumentType.DOCX
            DocParser.isCompoundFile(head) -> DocumentType.DOC
            str.startsWith("{\\rtf") -> DocumentType.RTF
            hint == DocumentType.PDF -> throw DocumentException.Corrupted("missing PDF header")
            hint == DocumentType.DOCX || hint == DocumentType.DOC -> {
                if (head.take(n).count { it.toInt() == 0 } > n / 10) throw DocumentException.Corrupted("unrecognised Word format")
                DocumentType.TXT // e.g. HTML or plain text saved with a .doc extension
            }
            else -> DocumentType.TXT
        }
    }

    private fun readAllLimited(stream: InputStream): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val r = stream.read(buffer)
            if (r < 0) break
            out.write(buffer, 0, r)
            if (out.size() > MAX_IN_MEMORY_BYTES) throw DocumentException.TooLarge()
        }
        return out.toByteArray()
    }

    private fun decodeText(bytes: ByteArray): String {
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        val text = String(bytes, Charsets.UTF_8).removePrefix("﻿")
        if (text.count { it == '\u0000' } > text.length / 20) throw DocumentException.Unsupported("This file type is not supported.")
        // Strip markup if this is actually an HTML file (common for ".doc" exports).
        return if (text.trimStart().startsWith("<")) {
            text.replace(Regex("(?is)<(script|style)[^>]*>.*?</\\1>"), " ")
                .replace(Regex("(?i)<\\s*(br|/p|/div|/h\\d|/li|/tr)[^>]*>"), "\n\n")
                .replace(Regex("<[^>]+>"), " ")
                .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
        } else text
    }

    // ---- cache -------------------------------------------------------------------------------

    private fun header(type: DocumentType, fp: Fingerprint?) = "$CACHE_MAGIC\t${type.name}\t${fp?.size ?: -1}\t${fp?.lastModified ?: -1}"

    private fun writeCache(id: Long, type: DocumentType, fp: Fingerprint?, pages: List<Page>) {
        runCatching {
            val tmp = File(cacheDir, "$id.tmp")
            tmp.bufferedWriter().use { w ->
                w.write(header(type, fp)); w.write("\n")
                pages.forEachIndexed { i, page ->
                    if (i > 0) w.write(PAGE_SEPARATOR)
                    page.paragraphs.forEach { w.write(it.text); w.write("\n") }
                }
            }
            tmp.renameTo(cacheFile(id))
        }
    }

    private fun readCache(id: Long, fp: Fingerprint?): Pair<DocumentType, List<Page>>? = runCatching {
        val f = cacheFile(id)
        if (!f.exists()) return null
        val all = f.readText()
        val headerEnd = all.indexOf('\n')
        val parts = all.substring(0, headerEnd).split('\t')
        if (parts.size < 4 || parts[0] != CACHE_MAGIC) return null
        val type = DocumentType.fromName(parts[1]) ?: return null
        val size = parts[2].toLong()
        val modified = parts[3].toLong()
        // Validate against the source file when we know its fingerprint.
        if (fp != null && (fp.size >= 0 && size >= 0 && fp.size != size || fp.lastModified > 0 && modified > 0 && fp.lastModified != modified)) {
            return null
        }
        val body = all.substring(headerEnd + 1)
        val pages = body.split(PAGE_SEPARATOR).mapIndexed { i, pageText ->
            Page(i, pageText.split('\n').filter { it.isNotBlank() }.map { Paragraph(it) })
        }
        type to pages
    }.getOrNull()

    companion object {
        private const val CACHE_MAGIC = "VDR1"
        private const val PAGE_SEPARATOR = "\u000C\n"
        private const val MAX_IN_MEMORY_BYTES = 150L * 1024 * 1024
    }
}
