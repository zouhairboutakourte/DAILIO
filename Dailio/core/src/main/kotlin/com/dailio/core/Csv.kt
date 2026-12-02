package com.dailio.core

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

data class RowError(val line: Int, val message: String)
data class CsvImport(val txs: List<Tx>, val errors: List<RowError>)

object Csv {
    const val HEADER = "date,effective_date,kind,category,amount,description"
    private val dmy = DateTimeFormatter.ofPattern("d/M/uuuu")

    private fun safe(s: String): String =       // stop spreadsheet formula injection, undone on import
        if (s.isNotEmpty() && s[0] in "=+-@\t\r") "'$s" else s
    private fun unsafe(s: String): String = if (s.length > 1 && s[0] == '\'' && s[1] in "=+-@\t\r") s.substring(1) else s
    private fun esc(s: String): String =
        if (s.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + s.replace("\"", "\"\"") + "\"" else s

        private fun amountText(m: Money, c: Currency?) = if (c == null || c.code == "MAD") m.toPlainString() else Amount(m.centimes, c).toPlainString()
    private fun amountParse(s: String, c: Currency?): Money? =
        if (c == null || c.code == "MAD") Money.parseOrNull(s) else AmountParser.parseOrNull(s.trim(), c, '.')?.let { Money(it.minor) }

    /** [currency] null or MAD keeps the original 2-decimal output. Other currencies write their own decimals (JPY 0, KWD 3). */
    fun export(txs: List<Tx>, currency: Currency? = null): String = buildString {
        append(HEADER).append("\r\n")
        for (t in txs) {
            append(listOf(t.date.toString(), t.effectiveDate?.toString() ?: "", t.kind.name,
                esc(safe(t.categoryId ?: "")), amountText(t.amount, currency), esc(safe(t.description))).joinToString(","))
            append("\r\n")
        }
    }

    /** RFC 4180 style parser: quotes, doubled quotes, commas and newlines inside quotes. */
    fun parseRows(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>(); var row = mutableListOf<String>(); val cell = StringBuilder()
        var inQ = false; var i = 0; var any = false
        val t = text.removePrefix("\uFEFF")
        while (i < t.length) {
            val c = t[i]
            if (inQ) {
                if (c == '"') { if (i + 1 < t.length && t[i + 1] == '"') { cell.append('"'); i++ } else inQ = false } else cell.append(c)
            } else when (c) {
                '"' -> { inQ = true; any = true }
                ',' -> { row.add(cell.toString()); cell.clear(); any = true }
                '\r' -> {}
                '\n' -> { if (any || cell.isNotEmpty()) { row.add(cell.toString()); rows.add(row) }; row = mutableListOf(); cell.clear(); any = false }
                else -> { cell.append(c); any = true }
            }
            i++
        }
        if (any || cell.isNotEmpty()) { row.add(cell.toString()); rows.add(row) }
        return rows
    }

    private fun parseDate(s: String): LocalDate? = try { LocalDate.parse(s.trim()) } catch (e: DateTimeParseException) {
        try { LocalDate.parse(s.trim(), dmy) } catch (e2: DateTimeParseException) { null }
    }

    /** Keeps original dates. Bad rows are reported with their line number, never silently dropped or fixed. */
    fun import(text: String, currency: Currency? = null): CsvImport {
        val rows = parseRows(text)
        if (rows.isEmpty()) return CsvImport(emptyList(), listOf(RowError(1, "empty file")))
        val head = rows[0].map { it.trim().lowercase() }
        val need = listOf("date", "kind", "amount")
        val missing = need.filter { it !in head }
        if (missing.isNotEmpty()) return CsvImport(emptyList(), listOf(RowError(1, "missing columns: ${missing.joinToString()}")))
        fun col(r: List<String>, n: String) = head.indexOf(n).let { if (it in r.indices) r[it] else "" }
        val parsed = mutableListOf<Tx>(); val errs = mutableListOf<RowError>()
        for ((idx, r) in rows.drop(1).withIndex()) {
            val line = idx + 2
            val date = parseDate(col(r, "date"))
            val effRaw = col(r, "effective_date").trim()
            val eff = if (effRaw.isEmpty()) null else parseDate(effRaw)
            val kind = runCatching { TxKind.valueOf(col(r, "kind").trim().uppercase()) }.getOrNull()
            val amt = amountParse(col(r, "amount"), currency)
            val problem = when {
                date == null -> "bad date"
                effRaw.isNotEmpty() && eff == null -> "bad effective_date"
                kind == null -> "bad kind"
                amt == null -> "bad amount"
                !amt.isPositive -> "amount must be positive"
                else -> null
            }
            if (problem != null) { errs += RowError(line, problem); continue }
            val cat = unsafe(col(r, "category")).trim().ifEmpty { null }
            parsed += Tx("pending", date!!, amt!!, kind!!, cat, unsafe(col(r, "description")), eff)
        }
        val keys = Dedupe.keysFor(parsed)
        return CsvImport(parsed.mapIndexed { i, t -> t.copy(id = "imp-" + keys[i].take(16)) }, errs)
    }
}
