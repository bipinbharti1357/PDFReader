package com.example.pdfreader.parser

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset

/**
 * Text extractor for legacy Word 97-2003 `.doc` files.
 *
 * Implements just enough of the OLE2 Compound File format ([MS-CFB]) to read the
 * `WordDocument` and table streams, then walks the piece table ([MS-DOC] Clx/PlcPcd)
 * to recover the main document text. Field codes are dropped and field results kept.
 */
object DocParser {

    data class Result(val paragraphs: List<String>, val pageBreakBefore: Set<Int>)

    private val CFB_SIGNATURE = byteArrayOf(
        0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(), 0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte()
    )

    fun isCompoundFile(header: ByteArray): Boolean =
        header.size >= 8 && (0 until 8).all { header[it] == CFB_SIGNATURE[it] }

    fun parse(bytes: ByteArray): Result {
        if (!isCompoundFile(bytes)) throw DocumentException.Corrupted("not a Word 97-2003 document")
        val cfb = try {
            CompoundFile(bytes)
        } catch (e: DocumentException) {
            throw e
        } catch (e: Exception) {
            throw DocumentException.Corrupted("invalid compound file", e)
        }
        if (cfb.hasStream("EncryptedPackage") || cfb.hasStream("EncryptionInfo")) {
            throw DocumentException.PasswordProtected() // encrypted DOCX wrapped in OLE2
        }
        val word = cfb.readStream("WordDocument")
            ?: throw DocumentException.Unsupported("This file is not a Word document.")
        return try {
            extractText(word, cfb)
        } catch (e: DocumentException) {
            throw e
        } catch (e: Exception) {
            throw DocumentException.Corrupted("unable to read Word text", e)
        }
    }

    private fun extractText(word: ByteArray, cfb: CompoundFile): Result {
        val fib = ByteBuffer.wrap(word).order(ByteOrder.LITTLE_ENDIAN)
        val ident = fib.getShort(0).toInt() and 0xFFFF
        if (ident != 0xA5EC) throw DocumentException.Corrupted("bad Word header")
        val nFib = fib.getShort(2).toInt() and 0xFFFF
        if (nFib < 101) throw DocumentException.Unsupported("Word 6/95 documents are not supported. Please save as DOCX.")
        val flags = fib.getShort(0x0A).toInt() and 0xFFFF
        if (flags and 0x0100 != 0) throw DocumentException.PasswordProtected()
        val tableName = if (flags and 0x0200 != 0) "1Table" else "0Table"
        val table = cfb.readStream(tableName) ?: throw DocumentException.Corrupted("missing table stream")

        var pos = 32
        val csw = fib.getShort(pos).toInt() and 0xFFFF
        pos += 2 + csw * 2
        val cslw = fib.getShort(pos).toInt() and 0xFFFF
        val rgLw = pos + 2
        val ccpText = fib.getInt(rgLw + 12)
        pos = rgLw + cslw * 4
        val blob = pos + 2
        val fcClx = fib.getInt(blob + 33 * 8)
        val lcbClx = fib.getInt(blob + 33 * 8 + 4)
        if (lcbClx <= 0 || fcClx < 0 || fcClx + lcbClx > table.size) throw DocumentException.Corrupted("missing piece table")

        val tb = ByteBuffer.wrap(table).order(ByteOrder.LITTLE_ENDIAN)
        var p = fcClx
        val end = fcClx + lcbClx
        // Skip Prc entries (clxt == 1).
        while (p < end && table[p].toInt() == 0x01) {
            val cb = tb.getShort(p + 1).toInt() and 0xFFFF
            p += 3 + cb
        }
        if (p >= end || table[p].toInt() != 0x02) throw DocumentException.Corrupted("invalid piece table")
        val lcb = tb.getInt(p + 1)
        val plc = p + 5
        val n = (lcb - 4) / 12
        val cp1252 = Charset.forName("windows-1252")
        val text = StringBuilder(maxOf(ccpText, 0))
        for (i in 0 until n) {
            val cpStart = tb.getInt(plc + i * 4)
            val cpEnd = tb.getInt(plc + (i + 1) * 4)
            if (cpStart >= ccpText) break
            val count = minOf(cpEnd, ccpText) - cpStart
            if (count <= 0) continue
            val pcd = plc + (n + 1) * 4 + i * 8
            val fcRaw = tb.getInt(pcd + 2)
            val compressed = fcRaw and 0x40000000 != 0
            if (compressed) {
                val off = (fcRaw and 0x3FFFFFFF) / 2
                if (off < 0 || off + count > word.size) continue
                text.append(String(word, off, count, cp1252))
            } else {
                val off = fcRaw
                if (off < 0 || off + count * 2 > word.size) continue
                text.append(String(word, off, count * 2, Charsets.UTF_16LE))
            }
        }
        return splitSpecialChars(text)
    }

    /** Converts Word control characters into paragraphs and page breaks; removes field codes. */
    private fun splitSpecialChars(text: CharSequence): Result {
        val paragraphs = mutableListOf<String>()
        val breaks = mutableSetOf<Int>()
        val sb = StringBuilder()
        // Field nesting: true while inside the field *code* part (between 0x13 and 0x14).
        val fieldStack = ArrayDeque<Boolean>()
        var pendingBreak = false
        fun endParagraph() {
            if (sb.isNotBlank()) {
                if (pendingBreak && paragraphs.isNotEmpty()) breaks += paragraphs.size
                pendingBreak = false
                paragraphs += sb.toString()
            }
            sb.clear()
        }
        for (c in text) {
            when (c) {
                '\u0013' -> { fieldStack.addLast(true); continue }
                '\u0014' -> { if (fieldStack.isNotEmpty()) { fieldStack.removeLast(); fieldStack.addLast(false) }; continue }
                '\u0015' -> { fieldStack.removeLastOrNull(); continue }
            }
            if (fieldStack.any { it }) continue
            when (c) {
                '\r', '\u0007' -> endParagraph()
                '\u000C' -> { endParagraph(); pendingBreak = true }
                '\u000B', '\t', ' ' -> sb.append(' ')
                '\u001E' -> sb.append('-')
                '\u001F', '\u0001', '\u0008', '\u0002', '\u0005' -> Unit
                else -> if (c >= ' ') sb.append(c)
            }
        }
        endParagraph()
        return Result(paragraphs, breaks)
    }

    /** Minimal read-only OLE2 compound file reader. */
    private class CompoundFile(private val data: ByteArray) {
        private val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        private val sectorSize = 1 shl (buf.getShort(0x1E).toInt() and 0xFFFF)
        private val miniSectorSize = 1 shl (buf.getShort(0x20).toInt() and 0xFFFF)
        private val miniCutoff = buf.getInt(0x38)
        private val fat: IntArray
        private val miniFat: IntArray
        private val entries: List<Entry>
        private val miniStream: ByteArray

        private class Entry(val name: String, val type: Int, val start: Int, val size: Long)

        init {
            require(sectorSize in setOf(512, 4096)) { "bad sector size" }
            // DIFAT: 109 entries in header, then a chain of DIFAT sectors.
            val fatSectors = mutableListOf<Int>()
            for (i in 0 until 109) {
                val s = buf.getInt(0x4C + i * 4)
                if (s >= 0) fatSectors += s
            }
            var difat = buf.getInt(0x44)
            var guard = 0
            val perSector = sectorSize / 4
            while (difat >= 0 && guard++ < 10_000) {
                val off = sectorOffset(difat)
                for (i in 0 until perSector - 1) {
                    val s = buf.getInt(off + i * 4)
                    if (s >= 0) fatSectors += s
                }
                difat = buf.getInt(off + (perSector - 1) * 4)
            }
            fat = IntArray(fatSectors.size * perSector)
            fatSectors.forEachIndexed { idx, s ->
                val off = sectorOffset(s)
                for (i in 0 until perSector) fat[idx * perSector + i] = buf.getInt(off + i * 4)
            }
            val dirBytes = readChain(buf.getInt(0x30), Long.MAX_VALUE)
            val dir = ByteBuffer.wrap(dirBytes).order(ByteOrder.LITTLE_ENDIAN)
            entries = (0 until dirBytes.size / 128).map { i ->
                val base = i * 128
                val nameLen = (dir.getShort(base + 0x40).toInt() and 0xFFFF).coerceIn(0, 64)
                val name = String(dirBytes, base, maxOf(nameLen - 2, 0), Charsets.UTF_16LE)
                Entry(name, dirBytes[base + 0x42].toInt(), dir.getInt(base + 0x74), dir.getInt(base + 0x78).toLong() and 0xFFFFFFFFL)
            }
            miniFat = readChain(buf.getInt(0x3C), Long.MAX_VALUE).let { b ->
                val bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
                IntArray(b.size / 4) { bb.getInt(it * 4) }
            }
            val root = entries.firstOrNull { it.type == 5 }
            miniStream = if (root != null && root.start >= 0) readChain(root.start, root.size) else ByteArray(0)
        }

        private fun sectorOffset(sector: Int): Int {
            val off = (sector.toLong() + 1) * sectorSize
            require(off + sectorSize <= data.size) { "sector out of range" }
            return off.toInt()
        }

        private fun readChain(start: Int, size: Long): ByteArray {
            if (start < 0) return ByteArray(0)
            val out = java.io.ByteArrayOutputStream()
            var s = start
            var guard = 0
            while (s >= 0 && s < fat.size && guard++ < 2_000_000 && out.size() < size) {
                val off = sectorOffset(s)
                val len = if (size == Long.MAX_VALUE) sectorSize else minOf(sectorSize.toLong(), size - out.size()).toInt()
                out.write(data, off, len)
                s = fat[s]
            }
            return out.toByteArray()
        }

        private fun readMiniChain(start: Int, size: Long): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            var s = start
            var guard = 0
            while (s >= 0 && s < miniFat.size && guard++ < 2_000_000 && out.size() < size) {
                val off = s * miniSectorSize
                if (off + miniSectorSize > miniStream.size) break
                val len = minOf(miniSectorSize.toLong(), size - out.size()).toInt()
                out.write(miniStream, off, len)
                s = miniFat[s]
            }
            return out.toByteArray()
        }

        fun hasStream(name: String) = entries.any { it.type == 2 && it.name == name }

        fun readStream(name: String): ByteArray? {
            val e = entries.firstOrNull { it.type == 2 && it.name == name } ?: return null
            return if (e.size < miniCutoff) readMiniChain(e.start, e.size) else readChain(e.start, e.size)
        }
    }
}
