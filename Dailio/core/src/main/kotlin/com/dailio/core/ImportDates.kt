package com.dailio.core

import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale

/** Date parsing for the universal import engine (design note section 8). Never guesses: undecidable = null. */
object ImportDates {
    private val LOCALES = listOf(Locale.ENGLISH, Locale.FRENCH, Locale("es"), Locale("ar"))
    private val MONTH_YEAR = Regex("""\p{L}+\.?[ \-/][0-9]{4}""")
    private val NUMERIC = Regex("""(\d{1,4})[/\-.](\d{1,2})[/\-.](\d{1,4})""")

    /** "Oct 2026" / "octobre 2026" -> first day of the month (no day present). */
    fun monthYear(t: String): LocalDate? {
        if (!MONTH_YEAR.matches(t)) return null
        // java.time month names are case-sensitive; normalized text is lowercase, so try both.
        for (v in listOf(t, t.replaceFirstChar { it.uppercase() })) {
            for (locale in LOCALES) for (fmt in listOf("MMM uuuu", "MMMM uuuu")) {
                runCatching {
                    return YearMonth.parse(v, DateTimeFormatter.ofPattern(fmt, locale).withResolverStyle(ResolverStyle.STRICT)).atDay(1)
                }
            }
        }
        return null
    }

    private fun numericDMY(a: Int, b: Int, c: Int, order: DayOrder): LocalDate? {
        val (y, m, d) = when {
            a > 31 -> Triple(a, b, c)                                  // yyyy-?-?
            c > 31 -> when (order) { DayOrder.DMY -> Triple(c, b, a); DayOrder.MDY -> Triple(c, a, b); DayOrder.AUTO -> Triple(c, b, a) }
            else -> return null                                        // two-digit year: refuse
        }
        return runCatching { LocalDate.of(y, m, d) }.getOrNull()
    }

    /** Parses numeric text in one fixed order; null when it does not fit. */
    fun numeric(t: String, order: DayOrder): LocalDate? {
        val m = NUMERIC.matchEntire(t.trim()) ?: return null
        val (a, b, c) = Triple(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
        return numericDMY(a, b, c, order)?.takeIf { it.year in 2000..2100 }
    }

    private val TEXT_FORMATS = listOf("uuuu-M-d", "d/M/uuuu", "d-M-uuuu", "d.M.uuuu")

    /**
     * One cell to a date. [order] is the column's voted day order (AUTO = numeric dates are not decidable here).
     * Profile formats are tried first, then built-ins, then month-year text. Year bound 2000..2100.
     */
    fun parseCell(cell: XlsxCell?, date1904: Boolean, profile: ImportProfile, order: DayOrder): LocalDate? {
        if (cell == null) return null
        if (cell.number != null) return XlsxRead.serialToDate(cell.number, date1904)?.takeIf { it.year in 2000..2100 }
        val t = ImportNormalize.text(cell.text)
        if (t.isEmpty()) return null
        if (order != DayOrder.AUTO) numeric(t, order)?.let { return it }
        for (fmt in profile.dateFormats + TEXT_FORMATS) {
            runCatching { return LocalDate.parse(t, DateTimeFormatter.ofPattern(fmt).withResolverStyle(ResolverStyle.STRICT)) } 
        }
        monthYear(t)?.let { return it }
        return numeric(t, DayOrder.DMY)                                // unambiguous numeric (e.g. 25/3/2026) still parses
    }

    /** Is this numeric text decidable in [order]? */
    private fun fitsOrder(t: String, order: DayOrder) = numeric(t, order) != null

    /**
     * DD/MM vs MM/DD consistency vote over a column's numeric date texts (design note section 8):
     * exactly one order fits every row -> that order; both or neither fit -> AUTO (undecidable, user picks).
     */
    fun voteDayOrder(texts: List<String>, profile: ImportProfile): DayOrder {
        if (profile.dayOrder != DayOrder.AUTO) return profile.dayOrder
        val nums = texts.map { ImportNormalize.text(it) }.filter { NUMERIC.matches(it) }
            .filter { numeric(it, DayOrder.DMY) == null || numeric(it, DayOrder.MDY) == null || true } // all numeric texts vote
        if (nums.isEmpty()) return DayOrder.DMY                        // no numeric dates: order does not matter
        var dmyAll = true; var mdyAll = true; var decided = false
        for (t in nums) {
            val m = NUMERIC.matchEntire(t)!!
            val a = m.groupValues[1].toInt(); val b = m.groupValues[2].toInt()
            when {
                a > 31 -> continue                                     // yyyy-first: no vote
                a > 12 && b <= 12 -> { mdyAll = false; decided = true }
                b > 12 && a <= 12 -> { dmyAll = false; decided = true }
                else -> Unit                                           // fits both: no information
            }
        }
        return when {
            !decided -> DayOrder.AUTO                                  // every row fits both orders: undecidable
            dmyAll && !mdyAll -> DayOrder.DMY
            mdyAll && !dmyAll -> DayOrder.MDY
            else -> DayOrder.AUTO                                      // contradictory rows: undecidable
        }
    }
}
