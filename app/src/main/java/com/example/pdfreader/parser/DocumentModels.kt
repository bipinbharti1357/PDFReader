package com.example.pdfreader.parser

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update

/** Supported document formats. Detection is done by magic bytes, not only by extension. */
enum class DocumentType(val label: String) {
    PDF("PDF"), DOCX("DOCX"), DOC("DOC"), RTF("RTF"), TXT("TXT");

    val isWord: Boolean get() = this == DOCX || this == DOC || this == RTF

    companion object {
        fun fromName(name: String?): DocumentType? = entries.firstOrNull { it.name == name }

        fun guess(mimeType: String?, fileName: String?): DocumentType {
            val ext = fileName?.substringAfterLast('.', "")?.lowercase()
            return when {
                mimeType == "application/pdf" || ext == "pdf" -> PDF
                mimeType == MIME_DOCX || ext == "docx" -> DOCX
                mimeType == "application/msword" || ext == "doc" -> DOC
                mimeType == "application/rtf" || mimeType == "text/rtf" || ext == "rtf" -> RTF
                else -> TXT
            }
        }

        const val MIME_DOCX = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        val PICKER_ALL = arrayOf(
            "application/pdf", "application/msword", MIME_DOCX,
            "application/rtf", "text/rtf", "text/plain",
        )
        val PICKER_PDF = arrayOf("application/pdf")
        val PICKER_WORD = arrayOf("application/msword", MIME_DOCX, "application/rtf", "text/rtf")
    }
}

/** A span of characters inside a paragraph, [start, end). */
data class TextSpan(val start: Int, val end: Int)

class Paragraph(val text: String) {
    /** Sentence boundaries used for speech and highlighting; computed on first use. */
    val sentences: List<TextSpan> by lazy { TextSegmenter.sentences(text) }
    fun sentenceText(i: Int): String = sentences.getOrNull(i)?.let { text.substring(it.start, it.end) } ?: ""
}

class Page(val index: Int, val paragraphs: List<Paragraph>) {
    val isEmpty: Boolean get() = paragraphs.isEmpty()
    val text: String get() = paragraphs.joinToString("\n\n") { it.text }
}

/** Position inside a document: page -> paragraph -> sentence. */
data class ReadingPosition(val page: Int = 0, val paragraph: Int = 0, val sentence: Int = 0) :
    Comparable<ReadingPosition> {
    override fun compareTo(other: ReadingPosition): Int =
        compareValuesBy(this, other, { it.page }, { it.paragraph }, { it.sentence })
}

/**
 * Document text that may still be loading. Large PDFs publish pages incrementally so the
 * user can start reading/listening before the whole file has been processed.
 */
class DocumentContent(val documentId: Long, val type: DocumentType, expectedPages: Int) {
    data class Snapshot(
        val pages: List<Page> = emptyList(),
        val expectedPages: Int = 0,
        val complete: Boolean = false,
    ) {
        val totalPages: Int get() = if (complete) pages.size else maxOf(expectedPages, pages.size)
    }

    private val _state = MutableStateFlow(Snapshot(expectedPages = expectedPages))
    val state: StateFlow<Snapshot> = _state.asStateFlow()

    val pages: List<Page> get() = _state.value.pages
    val isComplete: Boolean get() = _state.value.complete
    val totalPages: Int get() = _state.value.totalPages

    fun setExpectedPages(count: Int) = _state.update { it.copy(expectedPages = count) }
    fun addPages(newPages: List<Page>) = _state.update { it.copy(pages = it.pages + newPages) }
    fun markComplete() = _state.update { it.copy(complete = true) }

    fun page(i: Int): Page? = pages.getOrNull(i)

    /** Suspends until page [i] is available or loading has finished. */
    suspend fun awaitPage(i: Int): Page? =
        state.first { it.pages.size > i || it.complete }.pages.getOrNull(i)

    fun paragraph(pos: ReadingPosition): Paragraph? = page(pos.page)?.paragraphs?.getOrNull(pos.paragraph)

    fun fullText(): String = pages.joinToString("\n\n") { it.text }
}

sealed class DocumentException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class PasswordProtected(val wrongPassword: Boolean = false) :
        DocumentException(if (wrongPassword) "Incorrect password." else "This document is password protected.")
    class Corrupted(detail: String? = null, cause: Throwable? = null) :
        DocumentException("The document appears to be damaged or is not a valid file." + (detail?.let { " ($it)" } ?: ""), cause)
    class Unsupported(detail: String) : DocumentException(detail)
    class NoText : DocumentException("No readable text was found. The document may contain only scanned images.")
    class NotAccessible(cause: Throwable? = null) :
        DocumentException("The file could not be opened. It may have been moved or deleted, or access was revoked.", cause)
    class TooLarge : DocumentException("This document is too large to open on this device.")
}
