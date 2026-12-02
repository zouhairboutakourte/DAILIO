package com.dailio.core

/** CSV bytes -> text -> rows, with encoding and delimiter detection (design note section 9). */
object ImportCsv {
    enum class Encoding { UTF8, WINDOWS_1256, ISO_8859_6 }
    data class Decoded(val text: String, val encoding: Encoding)

    /** BOM wins; then strict UTF-8 validity; otherwise the Arabic-script char count decides 1256 vs 8859-6. */
    fun decode(bytes: ByteArray): Decoded {
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte())
            return Decoded(String(bytes, 3, bytes.size - 3, Charsets.UTF_8), Encoding.UTF8)
        try {
            val dec = Charsets.UTF_8.newDecoder()
            dec.onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
            dec.onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
            return Decoded(dec.decode(java.nio.ByteBuffer.wrap(bytes)).toString(), Encoding.UTF8)
        } catch (e: java.nio.charset.CharacterCodingException) { /* fall through */ }
        fun arabicCount(s: String) = s.count { it in '\u0621'..'\u064A' }
        val w1256 = String(bytes, charset("windows-1256"))
        val iso6 = String(bytes, charset("ISO-8859-6"))
        return if (arabicCount(w1256) >= arabicCount(iso6)) Decoded(w1256, Encoding.WINDOWS_1256) else Decoded(iso6, Encoding.ISO_8859_6)
    }

    /** Among , ; tab: the delimiter giving the most consistent column count (>1) over the first rows. */
    fun detectDelimiter(text: String): Char {
        val lines = text.lines().filter { it.isNotBlank() }.take(50)
        if (lines.isEmpty()) return ','
        var best = ','; var bestScore = -1
        for (d in charArrayOf(',', ';', '\t')) {
            val counts = lines.map { parseRows(it, d).firstOrNull()?.size ?: 1 }
            val modal = counts.groupingBy { it }.eachCount().maxByOrNull { it.value }!!
            val score = if (modal.key > 1) modal.value * 100 + modal.key else 0
            if (score > bestScore) { bestScore = score; best = d }
        }
        return best
    }

    /** RFC-4180 style rows with a configurable delimiter: quotes, doubled quotes, newlines inside quotes. */
    fun parseRows(text: String, delimiter: Char): List<List<String>> {
        val rows = mutableListOf<List<String>>(); var row = mutableListOf<String>(); val cell = StringBuilder()
        var inQ = false; var i = 0; var any = false
        val t = text.removePrefix("\uFEFF")
        while (i < t.length) {
            val c = t[i]
            if (inQ) {
                if (c == '"') { if (i + 1 < t.length && t[i + 1] == '"') { cell.append('"'); i++ } else inQ = false } else cell.append(c)
            } else when (c) {
                '"' -> { inQ = true; any = true }
                delimiter -> { row.add(cell.toString()); cell.clear(); any = true }
                '\r' -> {}
                '\n' -> { if (any || cell.isNotEmpty()) { row.add(cell.toString()); rows.add(row) }; row = mutableListOf(); cell.clear(); any = false }
                else -> { cell.append(c); any = true }
            }
            i++
        }
        if (any || cell.isNotEmpty()) { row.add(cell.toString()); rows.add(row) }
        return rows
    }

    /** Injection guard (design note section 9): a value that would execute in a spreadsheet is imported as text. */
    fun neutralize(value: String): String =
        if (value.isNotEmpty() && value[0] in "=+-@\t\r") "'" + value else value
}
