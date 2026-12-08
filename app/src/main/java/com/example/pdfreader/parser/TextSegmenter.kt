package com.example.pdfreader.parser

import java.text.BreakIterator
import java.util.Locale

/** Splits raw text into paragraphs, sentences and pages. */
object TextSegmenter {
    /** Longest chunk passed to the TTS engine at once (engines usually accept up to 4000 chars). */
    const val MAX_SENTENCE_LENGTH = 600
    /** Long paragraphs are split so highlighting and scrolling stay smooth. */
    private const val MAX_PARAGRAPH_LENGTH = 1800
    /** Target characters per virtual page for formats without real pages (DOCX, DOC, TXT). */
    const val VIRTUAL_PAGE_CHARS = 3000

    private val whitespace = Regex("[\\s\\u00A0\\u2000-\\u200B\\u3000]+")

    fun cleanParagraph(raw: String): String = raw.replace(whitespace, " ").trim()

    /** Converts raw paragraph strings into display paragraphs (cleaned, split if very long). */
    fun buildParagraphs(raw: List<String>): List<Paragraph> {
        val out = ArrayList<Paragraph>(raw.size)
        for (r in raw) {
            val clean = cleanParagraph(r)
            if (clean.isEmpty() || clean.all { !it.isLetterOrDigit() } && clean.length < 3) continue
            if (clean.length <= MAX_PARAGRAPH_LENGTH) {
                out += Paragraph(clean)
            } else {
                splitLong(clean).forEach { out += Paragraph(it) }
            }
        }
        return out
    }

    private fun splitLong(text: String): List<String> {
        val parts = mutableListOf<String>()
        val sb = StringBuilder()
        for (s in sentences(text)) {
            val sentence = text.substring(s.start, s.end)
            if (sb.length + sentence.length > MAX_PARAGRAPH_LENGTH && sb.isNotEmpty()) {
                parts += sb.toString().trim(); sb.clear()
            }
            sb.append(sentence).append(' ')
        }
        if (sb.isNotBlank()) parts += sb.toString().trim()
        return parts
    }

    /** Groups flowing paragraphs into virtual pages. [hardBreaks] holds paragraph indexes that start a new page. */
    fun paginate(paragraphs: List<Paragraph>, hardBreaks: Set<Int> = emptySet()): List<Page> {
        val pages = mutableListOf<Page>()
        var current = mutableListOf<Paragraph>()
        var chars = 0
        paragraphs.forEachIndexed { i, p ->
            val forceBreak = i in hardBreaks && current.isNotEmpty()
            if (forceBreak || (chars + p.text.length > VIRTUAL_PAGE_CHARS && current.isNotEmpty())) {
                pages += Page(pages.size, current); current = mutableListOf(); chars = 0
            }
            current += p; chars += p.text.length
        }
        if (current.isNotEmpty()) pages += Page(pages.size, current)
        return pages
    }

    fun sentences(text: String, locale: Locale = Locale.getDefault()): List<TextSpan> {
        if (text.isBlank()) return emptyList()
        val it = BreakIterator.getSentenceInstance(locale)
        it.setText(text)
        val result = mutableListOf<TextSpan>()
        var start = it.first()
        var end = it.next()
        while (end != BreakIterator.DONE) {
            addTrimmed(text, start, end, result)
            start = end
            end = it.next()
        }
        if (result.isEmpty()) addTrimmed(text, 0, text.length, result)
        return result
    }

    private fun addTrimmed(text: String, s: Int, e: Int, out: MutableList<TextSpan>) {
        var start = s
        var end = e
        while (start < end && text[start].isWhitespace()) start++
        while (end > start && text[end - 1].isWhitespace()) end--
        if (start >= end) return
        if (end - start <= MAX_SENTENCE_LENGTH) {
            out += TextSpan(start, end)
            return
        }
        // Split over-long sentences at punctuation or whitespace so the TTS engine accepts them.
        var chunkStart = start
        while (chunkStart < end) {
            var chunkEnd = minOf(chunkStart + MAX_SENTENCE_LENGTH, end)
            if (chunkEnd < end) {
                val window = text.substring(chunkStart, chunkEnd)
                val cut = listOf(window.lastIndexOf(", "), window.lastIndexOf("; "), window.lastIndexOf(": "))
                    .maxOrNull()?.takeIf { it > MAX_SENTENCE_LENGTH / 3 }?.plus(1)
                    ?: window.lastIndexOf(' ').takeIf { it > MAX_SENTENCE_LENGTH / 3 }
                    ?: window.length
                chunkEnd = chunkStart + cut
            }
            var cs = chunkStart
            var ce = chunkEnd
            while (cs < ce && text[cs].isWhitespace()) cs++
            while (ce > cs && text[ce - 1].isWhitespace()) ce--
            if (cs < ce) out += TextSpan(cs, ce)
            chunkStart = chunkEnd
        }
    }
}
