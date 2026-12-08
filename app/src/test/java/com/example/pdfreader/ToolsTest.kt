package com.example.pdfreader

import com.example.pdfreader.parser.Page
import com.example.pdfreader.parser.TextSegmenter
import com.example.pdfreader.tools.DocumentQA
import com.example.pdfreader.tools.Summarizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolsTest {
    private val pages = listOf(
        Page(0, TextSegmenter.buildParagraphs(listOf(
            "Solar energy is the most abundant energy resource on Earth. Solar panels convert sunlight into electricity using photovoltaic cells.",
            "The weather today is pleasant and the birds are singing in the garden behind the old house.",
        ))),
        Page(1, TextSegmenter.buildParagraphs(listOf(
            "The project deadline is the fifteenth of March, and all reports must be submitted before then.",
            "Solar installations have grown quickly because the price of solar panels has fallen every year.",
        ))),
    )

    @Test fun qa_findsRelevantPassage() {
        val answers = DocumentQA.ask(pages, "When is the project deadline?")
        assertTrue(answers.isNotEmpty())
        assertEquals(1, answers.first().position.page)
        assertTrue(answers.first().bestSentence.contains("fifteenth of March"))
    }

    @Test fun qa_noTermsReturnsEmpty() {
        assertTrue(DocumentQA.ask(pages, "is the of").isEmpty())
    }

    @Test fun summary_prefersTopicSentences() {
        val summary = Summarizer.summarize(pages, maxSentences = 3)
        assertTrue(summary.isNotEmpty())
        assertTrue(summary.size <= 4)
        assertTrue(summary.any { it.text.contains("Solar", ignoreCase = true) })
        // Output stays in document order.
        assertEquals(summary.sortedBy { it.position }, summary)
    }
}
