package com.dailio.core

import java.math.BigDecimal
import java.time.LocalDate

data class ColumnMapping(val field: ImportField, val column: Int, val headerScore: Int)
data class SheetCandidate(
    val sheet: String, val headerRow: Int, val headers: List<String>, val profile: ImportProfile,
    val mappings: Map<ImportField, ColumnMapping>,
    val incomeColumn: Int? = null, val expenseColumn: Int? = null,
    val score: Int, val state: ImportState, val dayOrder: DayOrder,
)
data class UniversalRow(
    val line: Int,                       // 1-based row number in the sheet
    val state: ImportState, val reason: String,
    val date: LocalDate?, val amount: Money?, val kind: TxKind?,
    val category: String, val description: String, val raw: List<String>,
) {
    /** A row the engine can turn into a Tx without asking anything. */
    val importable get() = state == ImportState.CONFIRMED && date != null && amount != null && kind != null
}
data class UniversalParsed(val candidate: SheetCandidate, val rows: List<UniversalRow>) {
    val byState get() = rows.groupBy { it.state }
}

/**
 * Universal import orchestration (design note R1.2). Every rule lives in profiles; nothing here names a
 * sheet, a currency, a period or a kind.
 */
object UniversalImport {
    private const val HEADER_SCAN_ROWS = 15
    private const val SAMPLE_ROWS = 50

    private fun headerTexts(row: List<XlsxCell?>) = row.map { it?.text.orEmpty() }

    /** Map one header row against one profile; null when the sheet cannot be a money table for it. */
    private fun mapHeaders(sheetName: String, headerRow: Int, headers: List<String>, rows: List<List<XlsxCell?>>, p: ImportProfile): SheetCandidate? {
        val n = p.norm
        fun best(field: ImportField): ColumnMapping? {
            val aliases = n.headers[field] ?: return null
            var bestCol: ColumnMapping? = null
            headers.forEachIndexed { col, h ->
                val s = ImportClassify.headerScore(h, aliases)
                if (s > 0 && (bestCol == null || s > bestCol!!.headerScore)) bestCol = ColumnMapping(field, col, s)
            }
            return bestCol
        }
        val mappings = ImportField.entries.mapNotNull { f -> best(f)?.let { f to it } }.toMap()
        fun colOf(aliases: List<String>): Int? {
            var found: Int? = null; var bestS = 0
            headers.forEachIndexed { col, h ->
                val s = ImportClassify.headerScore(h, aliases)
                if (s > bestS) { bestS = s; found = col }
            }
            return found
        }
        val incomeCol = colOf(n.income); val expenseCol = colOf(n.expense)
        val hasSplit = incomeCol != null && expenseCol != null && incomeCol != expenseCol
        val date = mappings[ImportField.DATE] ?: return null
        if (mappings[ImportField.AMOUNT] == null && !hasSplit) return null

        // Value pattern: share of sample rows whose date and amount cells parse.
        val sample = rows.drop(headerRow + 1).take(SAMPLE_ROWS).filter { r -> r.any { it != null && it.text.isNotBlank() } }
        val cur = p.currency?.let { Currencies.get(it) } ?: Currencies.MAD
        val decHint = p.decimalSeparator ?: '.'
        var ok = 0
        for (r in sample) {
            val d = r.getOrNull(date.column)
            val amountOk = when {
                mappings[ImportField.AMOUNT] != null -> {
                    val c = r.getOrNull(mappings[ImportField.AMOUNT]!!.column)
                    c != null && (c.number != null || AmountParser.parseOrNull(ImportNormalize.text(c.text), cur, decHint) != null)
                }
                else -> listOfNotNull(incomeCol, expenseCol).any { col ->
                    val c = r.getOrNull(col); c != null && (c.number != null || AmountParser.parseOrNull(ImportNormalize.text(c.text), cur, decHint) != null)
                }
            }
            val dateOk = d != null && (d.number != null || ImportDates.parseCell(d, false, p, DayOrder.DMY) != null)
            if (amountOk && dateOk) ok++
        }
        val headerPart = (listOfNotNull(date.headerScore, mappings[ImportField.AMOUNT]?.headerScore ?: (if (hasSplit) 50 else null))
            .average() * ImportClassify.HEADER_MAX / 50).toInt()
        val score = headerPart +
            ImportClassify.valueScore(ok, sample.size) +
            ImportClassify.sheetHintScore(sheetName, n.sheetHints) +
            ImportClassify.formulaContextScore(sample.isNotEmpty() && ok * 2 >= sample.size)
        val dateTexts = sample.mapNotNull { r -> r.getOrNull(date.column)?.takeIf { it.number == null }?.text }
        return SheetCandidate(sheetName, headerRow, headers, p, mappings,
            if (hasSplit) incomeCol else null, if (hasSplit) expenseCol else null,
            score, ImportClassify.stateFor(score), ImportDates.voteDayOrder(dateTexts, p))
    }

    /** All sheet candidates, best score first. Every profile is tried; the owner workbook profile never wins by default. */
    fun candidates(book: XlsxBook, profiles: List<ImportProfile> = ImportProfile.builtIns()): List<SheetCandidate> =
        book.sheets.flatMap { s ->
            profiles.mapNotNull { p ->
                s.rows.take(HEADER_SCAN_ROWS).mapIndexedNotNull { i, r ->
                    mapHeaders(s.name, i, headerTexts(r), s.rows, p)
                }.maxByOrNull { it.score }
            }
        }.sortedWith(compareByDescending<SheetCandidate> { it.score }
            .thenByDescending { it.mappings.size + (if (it.incomeColumn != null && it.expenseColumn != null) 2 else 0) }
            .thenBy { it.profile.id })

    private fun amountOf(raw: String, number: BigDecimal?, currency: Currency, decHint: Char): Money? {
        if (number != null) return runCatching { Money(number.movePointRight(currency.decimals).setScale(0, java.math.RoundingMode.HALF_UP).longValueExact()) }.getOrNull()
        val t = ImportNormalize.text(raw).replace(Regex("(?i)\\s*(mad|dhs|dh|د\\.م\\.?|درهم)$"), "")
        if (t.any { it.isLetter() }) return null
        return AmountParser.parseOrNull(t, currency, decHint)?.let { Money(it.minor) }
    }

    /**
     * Best candidate per sheet: among CONFIRMED/SUGGESTED candidates, the one whose parse yields the
     * most fully-understood (importable) rows; ties break on score. The UI still lists every candidate
     * with its score — this only chooses the preselection, exactly what a careful user would pick.
     */
    fun bestCandidates(book: XlsxBook, profiles: List<ImportProfile> = ImportProfile.builtIns(), currency: Currency? = null): List<SheetCandidate> =
        candidates(book, profiles).groupBy { it.sheet }.values.map { group ->
            group.filter { it.state == ImportState.CONFIRMED || it.state == ImportState.SUGGESTED }
                .maxByOrNull { c ->
                    val cur = currency ?: c.profile.currency?.let { Currencies.get(it) } ?: Currencies.MAD
                    val sheet = book.sheets.first { it.name == c.sheet }
                    parseSheet(sheet, c, cur).rows.count { r ->
                        (r.state == ImportState.CONFIRMED || r.state == ImportState.SUGGESTED) && r.date != null && r.amount != null && r.kind != null
                    } * 1000 + c.score
                } ?: group.maxByOrNull { it.score }!!
        }

    /** Parse one sheet with one confirmed candidate into row states (design note sections 4-6). */
    fun parseSheet(sheet: XlsxSheet, c: SheetCandidate, currency: Currency): UniversalParsed {
        val p = c.profile; val n = p.norm
        val decHint = p.decimalSeparator ?: '.'
        val dateCol = c.mappings.getValue(ImportField.DATE).column
        val amountCol = c.mappings[ImportField.AMOUNT]?.column
        val kindCol = c.mappings[ImportField.KIND]?.column
        val catCol = c.mappings[ImportField.CATEGORY]?.column
        val descCol = c.mappings[ImportField.DESCRIPTION]?.column
        val rows = mutableListOf<UniversalRow>()
        var running = BigDecimal.ZERO
        sheet.rows.drop(c.headerRow + 1).forEachIndexed { i, r ->
            val line = c.headerRow + i + 2
            fun cell(col: Int?) = col?.let { r.getOrNull(it) }
            fun text(col: Int?) = cell(col)?.text?.trim().orEmpty()
            val raw = r.map { it?.text.orEmpty() }
            if (raw.all { it.isBlank() }) { running = BigDecimal.ZERO; return@forEachIndexed }

            val dateCell = cell(dateCol)
            val date = ImportDates.parseCell(dateCell, sheet.date1904, p, c.dayOrder)
            // Undecidable numeric day order (every row fits DD/MM and MM/DD): never silently pick one.
            val dateText = dateCell?.takeIf { it.number == null }?.text?.trim().orEmpty()
            val dayOrderAmbiguous = c.dayOrder == DayOrder.AUTO && p.dayOrder == DayOrder.AUTO &&
                dateText.isNotEmpty() && ImportDates.numeric(dateText, DayOrder.DMY) != null && ImportDates.numeric(dateText, DayOrder.MDY) != null
            val (amtRaw, amtCell, fromCol) = when {
                amountCol != null -> Triple(text(amountCol), cell(amountCol), amountCol)
                else -> {
                    val inc = cell(c.incomeColumn); val exp = cell(c.expenseColumn)
                    when {
                        inc?.text?.isNotBlank() == true || inc?.number != null -> Triple(text(c.incomeColumn), inc, c.incomeColumn!!)
                        else -> Triple(text(c.expenseColumn), exp, c.expenseColumn!!)
                    }
                }
            }
            val desc = ImportCsv.neutralize(text(descCol))
            val cat = text(catCol)
            val label = listOf(desc, cat, text(dateCol)).firstOrNull { it.isNotBlank() }.orEmpty()

            // Structural rejection: keywords, running sums, evidence-less rows.
            val amtNumber = amtCell?.number ?: amtRaw.toBigDecimalOrNull()
            val rejected = when {
                ImportClassify.isRejectLabel(p, label) -> "structural row (subtotal/total/opening balance)"
                ImportClassify.isEvidenceLess(amtNumber, date, desc) -> "amount without date or description"
                desc.isBlank() && cat.isBlank() && ImportClassify.runningSumReject(listOf(amtNumber), 0, running) -> "subtotal (equals running sum)"
                else -> null
            }
            if (amtNumber != null && rejected == null) running = running.add(amtNumber)
            if (rejected != null) {
                rows += UniversalRow(line, ImportState.REJECTED, rejected, date, null, null, cat, desc, raw)
                return@forEachIndexed
            }

            val money = amountOf(amtRaw, amtCell?.number, currency, decHint)
            val foreign = amtRaw.any { ch -> Character.getType(ch) == Character.CURRENCY_SYMBOL.toInt() } || amtCell?.foreignCurrency == true
            var kind = when {
                c.incomeColumn != null && fromCol == c.incomeColumn -> TxKind.INCOME
                c.expenseColumn != null && fromCol == c.expenseColumn -> TxKind.EXPENSE
                else -> ImportClassify.kindFor(p, text(kindCol), desc, cat)
            }
            if (money != null && money.isNegative) {
                if (p === ImportProfile.GENERIC_BANK_STATEMENT || p.id == "generic-bank-statement") {
                    kind = when (kind) { TxKind.EXPENSE -> TxKind.INCOME; TxKind.INCOME -> TxKind.EXPENSE; else -> kind }
                }
            }
            val absMoney = money?.let { if (it.isNegative) -it else it }

            val (state, reason) = when {
                c.state == ImportState.AMBIGUOUS || c.state == ImportState.UNKNOWN -> c.state to "column mapping needs confirmation"
                date == null -> ImportState.AMBIGUOUS to "missing or unreadable date"
                dayOrderAmbiguous -> ImportState.AMBIGUOUS to "DD/MM vs MM/DD undecidable"
                money == null -> ImportState.AMBIGUOUS to "missing or unreadable amount"
                money.isNegative && kind != TxKind.INCOME && kind != TxKind.EXPENSE -> ImportState.AMBIGUOUS to "negative amount"
                money.isNegative && p.id != "generic-bank-statement" -> ImportState.AMBIGUOUS to "negative amount"
                foreign -> ImportState.AMBIGUOUS to "foreign currency"
                kind == null -> ImportState.UNKNOWN to "kind unknown (never defaulted)"
                cat.length > 300 || desc.length > 300 -> ImportState.AMBIGUOUS to "text too long"
                else -> c.state to "ok"
            }
            rows += UniversalRow(line, state, reason, date, absMoney?.takeIf { state != ImportState.AMBIGUOUS || reason != "missing or unreadable amount" } ?: absMoney,
                kind, cat.ifEmpty { "Import" }, desc.ifEmpty { cat.ifEmpty { "Import" } }, raw)
        }
        return UniversalParsed(c, rows)
    }

    /** XLSX entry point: explicit rejection of macro/legacy formats, then the safe bounded reader. */
    fun planXlsx(bytes: ByteArray, fileName: String, profiles: List<ImportProfile> = ImportProfile.builtIns()): List<SheetCandidate> {
        val lower = fileName.lowercase()
        require(!lower.endsWith(".xlsm")) { "Macro workbooks (.xlsm) are not supported" }
        require(!lower.endsWith(".xls")) { "Legacy .xls is not supported; save as .xlsx" }
        return candidates(XlsxRead.read(bytes), profiles)
    }

    /** CSV entry point: encoding + delimiter detection, then the same candidate machinery on a virtual sheet. */
    fun planCsv(bytes: ByteArray, profiles: List<ImportProfile> = ImportProfile.builtIns()): Pair<ImportCsv.Decoded, List<SheetCandidate>> {
        val decoded = ImportCsv.decode(bytes)
        val delimiter = ImportCsv.detectDelimiter(decoded.text)
        val rows = ImportCsv.parseRows(decoded.text, delimiter).map { cells -> cells.map { XlsxCell(it) } }
        val sheet = XlsxSheet("csv", rows)
        return decoded to candidates(XlsxBook(listOf(sheet)), profiles)
    }
}
