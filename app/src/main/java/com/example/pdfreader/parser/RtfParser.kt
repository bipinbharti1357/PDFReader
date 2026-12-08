package com.example.pdfreader.parser

/** Minimal RTF to plain text converter (handles groups, control words, escapes and unicode). */
object RtfParser {
    private val skipDestinations = setOf(
        "fonttbl", "colortbl", "stylesheet", "info", "pict", "header", "footer", "headerl", "headerr",
        "footerl", "footerr", "object", "datastore", "themedata", "listtable", "listoverridetable",
        "rsidtbl", "generator", "xmlnstbl", "latentstyles", "fldinst", "colorschememapping",
    )

    fun parse(rtf: String): List<String> {
        val paragraphs = mutableListOf<String>()
        val sb = StringBuilder()
        // Stack of "skip" flags for nested groups.
        val skipStack = ArrayDeque<Boolean>()
        var skip = false
        var ucSkip = 1
        var pendingSkipChars = 0
        var i = 0
        val n = rtf.length
        fun emit(c: Char) {
            if (skip) return
            if (pendingSkipChars > 0) { pendingSkipChars--; return }
            sb.append(c)
        }
        fun endParagraph() {
            if (!skip && sb.isNotBlank()) paragraphs += sb.toString()
            if (!skip) sb.clear()
        }
        while (i < n) {
            val c = rtf[i]
            when (c) {
                '{' -> { skipStack.addLast(skip); i++ }
                '}' -> { skip = skipStack.removeLastOrNull() ?: false; i++ }
                '\\' -> {
                    i++
                    if (i >= n) break
                    val next = rtf[i]
                    when {
                        next == '*' -> { skip = true; i++ }
                        next == '\'' -> {
                            val hex = rtf.substring(i + 1, minOf(i + 3, n))
                            hex.toIntOrNull(16)?.let { emit(String(byteArrayOf(it.toByte()), charset("windows-1252"))[0]) }
                            i += 3
                        }
                        next == '\\' || next == '{' || next == '}' -> { emit(next); i++ }
                        next == '~' -> { emit(' '); i++ }
                        next == '_' -> { emit('-'); i++ }
                        next == '\n' || next == '\r' -> { endParagraph(); i++ }
                        next.isLetter() -> {
                            val start = i
                            while (i < n && rtf[i].isLetter()) i++
                            val word = rtf.substring(start, i)
                            val numStart = i
                            if (i < n && (rtf[i] == '-' || rtf[i].isDigit())) {
                                i++
                                while (i < n && rtf[i].isDigit()) i++
                            }
                            val param = rtf.substring(numStart, i).toIntOrNull()
                            if (i < n && rtf[i] == ' ') i++
                            when (word) {
                                "par", "line", "sect", "page", "row", "cell" -> endParagraph()
                                "tab" -> emit(' ')
                                "uc" -> ucSkip = param ?: 1
                                "u" -> {
                                    param?.let { emit((if (it < 0) it + 65536 else it).toChar()) }
                                    pendingSkipChars = ucSkip
                                }
                                "emdash" -> emit('—')
                                "endash" -> emit('–')
                                "bullet" -> emit('•')
                                "lquote" -> emit('‘')
                                "rquote" -> emit('’')
                                "ldblquote" -> emit('“')
                                "rdblquote" -> emit('”')
                                else -> if (word in skipDestinations) skip = true
                            }
                        }
                        else -> i++
                    }
                }
                '\r', '\n' -> i++
                else -> { emit(c); i++ }
            }
        }
        if (sb.isNotBlank()) paragraphs += sb.toString()
        return paragraphs
    }
}
