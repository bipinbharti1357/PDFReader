package com.example.pdfreader.parser

import android.content.Context
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.IOException
import java.io.InputStream

/**
 * Extracts text page-by-page with PdfBox-Android. Runs entirely on-device.
 * Pages are delivered in small batches through [onPages] so the UI can show them early.
 */
class PdfParser(private val context: Context) {

    private val pageNumberLine = Regex("^(page\\s*)?\\d{1,4}(\\s*(of|/)\\s*\\d{1,4})?$", RegexOption.IGNORE_CASE)

    init {
        PDFBoxResourceLoader.init(context.applicationContext)
    }

    suspend fun parse(
        input: InputStream,
        password: String?,
        onPageCount: (Int) -> Unit,
        onPages: (List<Page>) -> Unit,
    ) {
        val memory = MemoryUsageSetting.setupMixed(48L * 1024 * 1024).setTempDir(context.cacheDir)
        val document = try {
            PDDocument.load(input, password ?: "", memory)
        } catch (e: InvalidPasswordException) {
            throw DocumentException.PasswordProtected(wrongPassword = !password.isNullOrEmpty())
        } catch (e: IOException) {
            throw DocumentException.Corrupted(e.message, e)
        } catch (e: OutOfMemoryError) {
            throw DocumentException.TooLarge()
        }

        document.use { doc ->
            val count = doc.numberOfPages
            if (count == 0) throw DocumentException.NoText()
            onPageCount(count)

            val stripper = PDFTextStripper().apply {
                lineSeparator = "\n"
                paragraphStart = ""
                paragraphEnd = PARAGRAPH_MARK
                pageEnd = ""
                addMoreFormatting = true
            }
            val batch = ArrayList<Page>(BATCH)
            var anyText = false
            for (i in 0 until count) {
                currentCoroutineContext().ensureActive()
                val raw = try {
                    stripper.startPage = i + 1
                    stripper.endPage = i + 1
                    stripper.getText(doc)
                } catch (e: IOException) {
                    "" // A single damaged page should not prevent reading the rest.
                } catch (e: OutOfMemoryError) {
                    throw DocumentException.TooLarge()
                }
                val paragraphs = TextSegmenter.buildParagraphs(splitParagraphs(raw))
                if (paragraphs.isNotEmpty()) anyText = true
                batch += Page(i, paragraphs)
                if (batch.size >= BATCH || i == count - 1) {
                    onPages(ArrayList(batch)); batch.clear()
                }
            }
            if (!anyText) throw DocumentException.NoText()
        }
    }

    /** Turns PdfBox output (lines + paragraph markers) into paragraphs with lines re-joined. */
    private fun splitParagraphs(raw: String): List<String> {
        val blocks = raw.split(PARAGRAPH_MARK).flatMap { it.split(Regex("\\n\\s*\\n")) }
        return blocks.mapNotNull { block ->
            val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() && !pageNumberLine.matches(it) }
            if (lines.isEmpty()) return@mapNotNull null
            val sb = StringBuilder()
            for (line in lines) {
                if (sb.isEmpty()) { sb.append(line); continue }
                val last = sb.last()
                if (last == '-' && sb.length > 1 && sb[sb.length - 2].isLetter() && line.first().isLowerCase()) {
                    sb.setLength(sb.length - 1) // de-hyphenate words split across lines
                    sb.append(line)
                } else {
                    sb.append(' ').append(line)
                }
            }
            sb.toString()
        }
    }

    private companion object {
        const val PARAGRAPH_MARK = " "
        const val BATCH = 4
    }
}
