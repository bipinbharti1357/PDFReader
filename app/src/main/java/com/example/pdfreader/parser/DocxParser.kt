package com.example.pdfreader.parser

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import org.xmlpull.v1.XmlPullParserFactory
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipException
import java.util.zip.ZipInputStream

/**
 * Lightweight DOCX (Office Open XML) text extractor. Streams `word/document.xml` with an
 * XmlPullParser, so large documents never need to be fully loaded as a DOM.
 */
object DocxParser {

    data class Result(val paragraphs: List<String>, val pageBreakBefore: Set<Int>)

    fun parse(input: InputStream): Result {
        try {
            ZipInputStream(input.buffered()).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (entry.name.equals("word/document.xml", ignoreCase = true)) {
                        return parseDocumentXml(zip)
                    }
                    entry = zip.nextEntry
                }
            }
        } catch (e: ZipException) {
            throw DocumentException.Corrupted("invalid DOCX archive", e)
        } catch (e: XmlPullParserException) {
            throw DocumentException.Corrupted("invalid DOCX content", e)
        } catch (e: IOException) {
            throw DocumentException.Corrupted(e.message, e)
        }
        throw DocumentException.Corrupted("word/document.xml not found")
    }

    private fun parseDocumentXml(stream: InputStream): Result {
        val parser = XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }.newPullParser()
        parser.setInput(stream, null)

        val paragraphs = mutableListOf<String>()
        val breaks = mutableSetOf<Int>()
        val current = StringBuilder()
        var inText = false
        // A page break seen before any text of a paragraph starts a page at that paragraph;
        // one seen after text means the *next* paragraph starts a new page.
        var pendingPageBreak = false
        var breakBefore = false
        var breakAfter = false
        fun pageBreak() { if (current.isBlank()) breakBefore = true else breakAfter = true }
        var skipDepth = 0 // inside deleted text or field instructions

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "t" -> inText = true
                    "tab" -> if (skipDepth == 0) current.append(' ')
                    "br", "cr" -> {
                        if (attr(parser, "type") == "page") pageBreak()
                        if (skipDepth == 0) current.append(' ')
                    }
                    "lastRenderedPageBreak" -> pageBreak()
                    "pageBreakBefore" -> if (attr(parser, "val") !in setOf("false", "0", "off")) breakBefore = true
                    "noBreakHyphen" -> if (skipDepth == 0) current.append('-')
                    "del", "instrText", "delText" -> skipDepth++
                }
                XmlPullParser.TEXT -> if (inText && skipDepth == 0) current.append(parser.text)
                XmlPullParser.END_TAG -> when (parser.name) {
                    "t" -> inText = false
                    "del", "instrText", "delText" -> if (skipDepth > 0) skipDepth--
                    "p" -> {
                        val text = current.toString()
                        current.clear()
                        if (text.isNotBlank()) {
                            if ((pendingPageBreak || breakBefore) && paragraphs.isNotEmpty()) breaks += paragraphs.size
                            pendingPageBreak = breakAfter
                            paragraphs += text
                        } else if (breakBefore || breakAfter) {
                            pendingPageBreak = true
                        }
                        breakBefore = false
                        breakAfter = false
                    }
                }
            }
            event = parser.next()
        }
        if (current.isNotBlank()) paragraphs += current.toString()
        return Result(paragraphs, breaks)
    }

    private fun attr(parser: XmlPullParser, localName: String): String? {
        for (i in 0 until parser.attributeCount) {
            if (parser.getAttributeName(i) == localName) return parser.getAttributeValue(i)
        }
        return null
    }
}
