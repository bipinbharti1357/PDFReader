package com.example.pdfreader.tools

import com.example.pdfreader.parser.Page
import com.example.pdfreader.parser.ReadingPosition
import java.util.Locale
import kotlin.math.ln
import kotlin.math.sqrt

/** Shared tokenisation helpers for the on-device summary and question-answering tools. */
internal object Tokens {
    private val stopWords = setOf(
        "a", "about", "above", "after", "again", "against", "all", "am", "an", "and", "any", "are", "as", "at",
        "be", "because", "been", "before", "being", "below", "between", "both", "but", "by", "can", "could",
        "did", "do", "does", "doing", "down", "during", "each", "few", "for", "from", "further", "had", "has",
        "have", "having", "he", "her", "here", "hers", "herself", "him", "himself", "his", "how", "i", "if",
        "in", "into", "is", "it", "its", "itself", "just", "me", "more", "most", "my", "myself", "no", "nor",
        "not", "now", "of", "off", "on", "once", "only", "or", "other", "our", "ours", "ourselves", "out",
        "over", "own", "same", "she", "should", "so", "some", "such", "than", "that", "the", "their", "theirs",
        "them", "themselves", "then", "there", "these", "they", "this", "those", "through", "to", "too",
        "under", "until", "up", "very", "was", "we", "were", "what", "when", "where", "which", "while", "who",
        "whom", "why", "will", "with", "would", "you", "your", "yours", "yourself", "yourselves", "also",
        "may", "might", "must", "shall", "upon", "us", "however", "therefore", "thus", "one", "two", "many",
        "much", "within", "without", "via", "etc", "per", "tell", "explain", "describe", "please", "document",
    )
    private val wordRegex = Regex("[\\p{L}\\p{N}]+")

    fun words(text: String): List<String> =
        wordRegex.findAll(text.lowercase(Locale.ROOT)).map { it.value }.toList()

    fun terms(text: String): List<String> =
        words(text).filter { it.length > 2 && it !in stopWords && !it.all(Char::isDigit) }.map(::stem)

    /** Very small suffix stripper so "reading", "reads" and "read" match. */
    fun stem(w: String): String = when {
        w.length > 5 && w.endsWith("ing") -> w.dropLast(3)
        w.length > 4 && w.endsWith("ies") -> w.dropLast(3) + "y"
        w.length > 4 && w.endsWith("ed") -> w.dropLast(2)
        w.length > 3 && w.endsWith("s") && !w.endsWith("ss") -> w.dropLast(1)
        else -> w
    }
}

data class SentenceRef(val text: String, val position: ReadingPosition)

/** Extractive summariser: scores sentences by term frequency and position, entirely offline. */
object Summarizer {
    fun summarize(pages: List<Page>, maxSentences: Int = 8): List<SentenceRef> {
        val sentences = ArrayList<SentenceRef>()
        for (page in pages) {
            page.paragraphs.forEachIndexed { pi, para ->
                para.sentences.forEachIndexed { si, span ->
                    val t = para.text.substring(span.start, span.end)
                    if (t.length in 30..500) sentences += SentenceRef(t, ReadingPosition(page.index, pi, si))
                }
            }
            if (sentences.size > MAX_SENTENCES) break
        }
        if (sentences.size <= maxSentences) return sentences

        val freq = HashMap<String, Int>()
        val tokenized = sentences.map { s -> Tokens.terms(s.text).also { t -> t.forEach { freq[it] = (freq[it] ?: 0) + 1 } } }
        val maxFreq = (freq.values.maxOrNull() ?: 1).toDouble()

        val scores = sentences.indices.map { i ->
            val terms = tokenized[i]
            if (terms.isEmpty()) return@map 0.0
            var score = terms.sumOf { (freq[it] ?: 0) / maxFreq } / sqrt(terms.size.toDouble())
            val pos = sentences[i].position
            if (pos.sentence == 0) score *= 1.25 // topic sentences
            if (i < sentences.size / 10) score *= 1.15 // introductions carry the main idea
            score
        }
        val target = (sentences.size * 0.12).toInt().coerceIn(3, maxSentences)
        val chosen = mutableListOf<Int>()
        for (i in scores.indices.sortedByDescending { scores[it] }) {
            if (chosen.size >= target) break
            // Avoid near-duplicate sentences.
            val terms = tokenized[i].toSet()
            val duplicate = chosen.any { j ->
                val other = tokenized[j].toSet()
                val inter = terms.intersect(other).size
                inter > 0 && inter.toDouble() / minOf(terms.size, other.size) > 0.7
            }
            if (!duplicate) chosen += i
        }
        return chosen.sorted().map { sentences[it] }
    }

    private const val MAX_SENTENCES = 6000
}

data class Answer(val position: ReadingPosition, val paragraph: String, val bestSentence: String, val score: Double)

/** Finds the passages that best answer a question using BM25 ranking over paragraphs (offline). */
object DocumentQA {
    fun ask(pages: List<Page>, question: String, limit: Int = 4): List<Answer> {
        val queryTerms = Tokens.terms(question).distinct()
        if (queryTerms.isEmpty()) return emptyList()

        data class Doc(val pos: ReadingPosition, val text: String, val terms: List<String>)
        val docs = pages.flatMap { page ->
            page.paragraphs.mapIndexed { pi, p -> Doc(ReadingPosition(page.index, pi, 0), p.text, Tokens.terms(p.text)) }
        }
        if (docs.isEmpty()) return emptyList()
        val avgLen = docs.sumOf { it.terms.size }.toDouble() / docs.size
        val df = queryTerms.associateWith { q -> docs.count { q in it.terms } }
        val n = docs.size.toDouble()
        val k1 = 1.4
        val b = 0.75

        return docs.mapNotNull { d ->
            var score = 0.0
            val tf = d.terms.groupingBy { it }.eachCount()
            for (q in queryTerms) {
                val f = tf[q] ?: continue
                val idf = ln(1 + (n - df.getValue(q) + 0.5) / (df.getValue(q) + 0.5))
                score += idf * (f * (k1 + 1)) / (f + k1 * (1 - b + b * d.terms.size / avgLen))
            }
            // Reward paragraphs that contain many different query terms.
            val coverage = queryTerms.count { it in tf }.toDouble() / queryTerms.size
            score *= 0.5 + coverage
            if (score <= 0) null else d to score
        }
            .sortedByDescending { it.second }
            .take(limit)
            .map { (d, score) ->
                val sentences = com.example.pdfreader.parser.Paragraph(d.text).let { p ->
                    p.sentences.mapIndexed { i, s -> i to d.text.substring(s.start, s.end) }
                }
                val best = sentences.maxByOrNull { (_, s) -> Tokens.terms(s).count { it in queryTerms } }
                Answer(d.pos.copy(sentence = best?.first ?: 0), d.text, best?.second ?: d.text, score)
            }
    }
}
