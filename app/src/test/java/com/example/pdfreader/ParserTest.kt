package com.example.pdfreader

import com.example.pdfreader.parser.DocParser
import com.example.pdfreader.parser.DocumentException
import com.example.pdfreader.parser.DocxParser
import com.example.pdfreader.parser.RtfParser
import com.example.pdfreader.parser.TextSegmenter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ParserTest {

    private fun resource(name: String) = requireNotNull(javaClass.classLoader!!.getResourceAsStream(name)) { "missing $name" }

    private fun assertSampleText(paragraphs: List<String>) {
        val all = paragraphs.joinToString("\n")
        assertTrue(all, all.contains("Voice Reader Test"))
        assertTrue(all, all.contains("Solar panels convert sunlight into electricity."))
        assertTrue(all, all.contains("fifteenth of March"))
        assertTrue(all, all.contains("café accents and “smart quotes”"))
        assertTrue(all, all.contains("Cell one text"))
        assertTrue(all, all.contains("Example Site"))
        // Field codes (hyperlink instructions) must not leak into the text.
        assertTrue(all, !all.contains("HYPERLINK"))
    }

    @Test fun docx_extractsParagraphsAndPageBreak() {
        val r = DocxParser.parse(resource("sample.docx"))
        assertSampleText(r.paragraphs)
        val pageTwo = r.paragraphs.indexOfFirst { it.startsWith("This paragraph starts on page two") }
        assertTrue("page break expected before paragraph $pageTwo, got ${r.pageBreakBefore}", pageTwo in r.pageBreakBefore)
    }

    @Test fun doc_extractsTextFromWord97() {
        // Page breaks stored as paragraph properties are not read for .doc (virtual pages are used instead).
        val r = DocParser.parse(resource("sample.doc").readBytes())
        assertSampleText(r.paragraphs)
    }

    @Test fun doc_rejectsNonCompoundFile() {
        try {
            DocParser.parse("not a word file".toByteArray())
            fail("expected exception")
        } catch (e: DocumentException.Corrupted) { /* expected */ }
    }

    @Test fun rtf_extractsText() {
        val text = resource("sample.rtf").readBytes().toString(Charsets.ISO_8859_1)
        assertSampleText(RtfParser.parse(text))
    }

    @Test fun docx_rejectsGarbage() {
        try {
            DocxParser.parse("garbage".byteInputStream())
            fail("expected exception")
        } catch (e: DocumentException.Corrupted) { /* expected */ }
    }

    @Test fun sentences_splitAndTrim() {
        val s = TextSegmenter.sentences("Hello world. How are you?  Fine!")
        assertEquals(3, s.size)
        assertEquals("Hello world.", "Hello world. How are you?  Fine!".substring(s[0].start, s[0].end))
    }

    @Test fun sentences_longTextIsChunkedForTts() {
        val long = (1..400).joinToString(", ") { "word$it" }
        val spans = TextSegmenter.sentences(long)
        assertTrue(spans.size > 1)
        spans.forEach { assertTrue(it.end - it.start <= TextSegmenter.MAX_SENTENCE_LENGTH) }
        // Chunks cover the text without losing words.
        val rebuilt = spans.joinToString(" ") { long.substring(it.start, it.end) }
        assertEquals(long.split(Regex("[ ,]+")).size, rebuilt.split(Regex("[ ,]+")).size)
    }

    @Test fun paginate_respectsHardBreaksAndSize() {
        val paragraphs = TextSegmenter.buildParagraphs(List(20) { "Paragraph $it. " + "x ".repeat(200) })
        val pages = TextSegmenter.paginate(paragraphs, hardBreaks = setOf(3))
        assertEquals(3, pages[0].paragraphs.size)
        assertEquals(paragraphs.size, pages.sumOf { it.paragraphs.size })
        pages.forEach { p -> assertTrue(p.paragraphs.sumOf { it.text.length } <= TextSegmenter.VIRTUAL_PAGE_CHARS + 500) }
    }

    @Test fun buildParagraphs_dropsEmptyAndSplitsHuge() {
        val huge = (1..200).joinToString(" ") { "Sentence number $it is here." }
        val out = TextSegmenter.buildParagraphs(listOf("  ", " ", "Real   text\nhere", huge))
        assertEquals("Real text here", out[0].text)
        assertTrue(out.size > 2)
    }
}
