package com.dailio.core

import java.math.BigDecimal
import java.time.LocalDate

/**
 * Synthetic deterministic fixtures A-Q (brief 5.1). No real data, no network.
 * Every fixture returns the book plus the expected importable rows (date, amount centimes, kind)
 * so precision/recall can be measured exactly.
 */
object ImportFixtures {
    data class Expected(val date: LocalDate, val centimes: Long, val kind: TxKind)
    data class Fixture(val name: String, val book: XlsxBook, val expected: List<Expected>, val csvBytes: ByteArray? = null)

    private fun c(t: String) = XlsxCell(t)
    private fun n(v: Long) = XlsxCell(v.toString(), BigDecimal(v))
    private fun row(vararg cells: XlsxCell?) = cells.toList()

    /** A: simple one-sheet, 25 rows, English headers. */
    fun fixtureA(): Fixture {
        val rows = mutableListOf(row(c("Date"), c("Amount"), c("Category"), c("Nature"), c("Description")))
        val exp = mutableListOf<Expected>()
        for (i in 1..25) {
            val d = LocalDate.of(2026, 11, i)
            val amount = 100L + i
            val kind = if (i % 5 == 0) TxKind.INCOME else TxKind.EXPENSE
            rows += row(c("%02d/11/2026".format(i)), n(amount), c("Cat${i % 4}"), c(if (kind == TxKind.INCOME) "Income" else "Expense"), c("row$i"))
            exp += Expected(d, amount * 100, kind)
        }
        return Fixture("A", XlsxBook(listOf(XlsxSheet("Sheet1", rows))), exp)
    }

    /** B: multi-sheet (3 sheets share the same table shape; totals must not double-count). */
    fun fixtureB(): Fixture {
        val exp = mutableListOf<Expected>()
        val sheets = listOf("Food", "Transport", "House").mapIndexed { si, name ->
            val rows = mutableListOf(row(c("Date"), c("Amount"), c("Category"), c("Nature"), c("Description")))
            for (i in 1..10) {
                val d = LocalDate.of(2026, 11, i + si * 3)
                val amount = 200L + si * 1000 + i
                rows += row(c("%02d/11/2026".format(i + si * 3)), n(amount), c(name), c("Expense"), c("$name $i"))
                exp += Expected(d, amount * 100, TxKind.EXPENSE)
            }
            XlsxSheet(name, rows)
        }
        return Fixture("B", XlsxBook(sheets), exp)
    }

    /** C: Arabic headers and labels. */
    fun fixtureC(): Fixture {
        val rows = mutableListOf(row(c("التاريخ"), c("المبلغ"), c("الفئة"), c("الوصف")))
        val exp = mutableListOf<Expected>()
        for (i in 1..20) {
            val d = LocalDate.of(2026, 11, i)
            val amount = 50L + i
            val income = i % 7 == 0
            rows += row(c("%02d/11/2026".format(i)), n(amount), c("طعام"), c(if (income) "راتب جزئي" else "مصروف يومي"))
            exp += Expected(d, amount * 100, if (income) TxKind.INCOME else TxKind.EXPENSE)
        }
        return Fixture("C", XlsxBook(listOf(XlsxSheet("مصاريف", rows))), exp)
    }

    /** D: French. */
    fun fixtureD(): Fixture {
        val rows = mutableListOf(row(c("Date"), c("Montant"), c("Catégorie"), c("Description")))
        val exp = mutableListOf<Expected>()
        for (i in 1..20) {
            val d = LocalDate.of(2026, 11, i)
            val amount = 75L + i
            rows += row(c("%02d/11/2026".format(i)), n(amount), c("Alimentation"), c(if (i % 6 == 0) "Salaire partiel" else "Achat $i"))
            exp += Expected(d, amount * 100, if (i % 6 == 0) TxKind.INCOME else TxKind.EXPENSE)
        }
        return Fixture("D", XlsxBook(listOf(XlsxSheet("Dépenses", rows))), exp)
    }

    /** E: English with income + expense mixed via a Nature column. */
    fun fixtureE(): Fixture {
        val rows = mutableListOf(row(c("Date"), c("Amount"), c("Kind"), c("Description")))
        val exp = mutableListOf<Expected>()
        for (i in 1..30) {
            val d = LocalDate.of(2026, 11, i)
            val amount = 500L + i
            val income = i % 4 == 0
            rows += row(c("%02d/11/2026".format(i)), n(amount), c(if (income) "Income" else "Expense"), c("item$i"))
            exp += Expected(d, amount * 100, if (income) TxKind.INCOME else TxKind.EXPENSE)
        }
        return Fixture("E", XlsxBook(listOf(XlsxSheet("Main", rows))), exp)
    }

    /** F: weekly periods (dates across 3 ISO weeks). */
    fun fixtureF(): Fixture {
        val rows = mutableListOf(row(c("Date"), c("Amount"), c("Category"), c("Nature"), c("Description")))
        val exp = mutableListOf<Expected>()
        for (i in 0..20) {
            val d = LocalDate.of(2026, 11, 2).plusDays(i.toLong())  // Monday 2026-11-02 + i
            val amount = 100L + i
            rows += row(c("%02d/11/2026".format(d.dayOfMonth)), n(amount), c("Weekly"), c("Expense"), c("week row$i"))
            exp += Expected(d, amount * 100, TxKind.EXPENSE)
        }
        return Fixture("F", XlsxBook(listOf(XlsxSheet("Weekly", rows))), exp)
    }

    /** G: salary cycle (27 -> 26). */
    fun fixtureG(): Fixture {
        val rows = mutableListOf(row(c("Date"), c("Amount"), c("Category"), c("Nature"), c("Description")))
        val exp = mutableListOf<Expected>()
        for (i in 0..14) {
            val d = LocalDate.of(2026, 10, 27).plusDays(i.toLong())
            val amount = 300L + i
            rows += row(c("%02d/%02d/2026".format(d.dayOfMonth, d.monthValue)), n(amount), c("Cycle"), c("Expense"), c("cycle $i"))
            exp += Expected(d, amount * 100, TxKind.EXPENSE)
        }
        return Fixture("G", XlsxBook(listOf(XlsxSheet("Cycle", rows))), exp)
    }

    /** H: envelope budget (category per row, weekly envelopes). */
    fun fixtureH(): Fixture {
        val envelopes = listOf("Food", "Transport", "Fun", "Health")
        val rows = mutableListOf(row(c("Date"), c("Amount"), c("Category"), c("Nature"), c("Description")))
        val exp = mutableListOf<Expected>()
        for (i in 1..24) {
            val d = LocalDate.of(2026, 11, i)
            val amount = 40L + i
            rows += row(c("%02d/11/2026".format(i)), n(amount), c(envelopes[i % 4]), c("Expense"), c("envelope $i"))
            exp += Expected(d, amount * 100, TxKind.EXPENSE)
        }
        return Fixture("H", XlsxBook(listOf(XlsxSheet("Envelopes", rows))), exp)
    }

    /** I: debt and savings rows (kinds detected, held at write time). */
    fun fixtureI(): Fixture {
        val rows = mutableListOf(row(c("Date"), c("Amount"), c("Description")))
        val exp = mutableListOf<Expected>()
        val defs = listOf(
            Triple("Daret mensuel", 3000L, TxKind.SAVING),
            Triple("Paiement dette banque", 1500L, TxKind.DEBT_PAYMENT),
            Triple("Ancien crédit payé", 1250L, TxKind.CREDIT_PAYMENT),
            Triple("Salaire", 8500L, TxKind.INCOME),
            Triple("Courses", 400L, TxKind.EXPENSE),
        )
        defs.forEachIndexed { i, (desc, amount, kind) ->
            val d = LocalDate.of(2026, 11, i + 1)
            rows += row(c("%02d/11/2026".format(i + 1)), n(amount), c(desc))
            exp += Expected(d, amount * 100, kind)
        }
        return Fixture("I", XlsxBook(listOf(XlsxSheet("Obligations", rows))), exp)
    }

    /** J: missing dates, ambiguous labels, duplicate-looking rows. Expected = only the clean rows. */
    fun fixtureJ(): Fixture {
        val rows = mutableListOf(row(c("Date"), c("Amount"), c("Description")),
            row(c("25/11/2026"), n(100), c("Coffee")),
            row(c("25/11/2026"), n(100), c("Coffee")),       // legitimate repeat (same day, same amount)
            row(c(""), n(50), c("no date")),
            row(c("26/11/2026"), n(75), c("zzq unknown label")),
            row(c("26/11/2026"), c("abc"), c("bad amount")))
        val exp = listOf(
            Expected(LocalDate.of(2026, 11, 25), 10000, TxKind.EXPENSE),
            Expected(LocalDate.of(2026, 11, 25), 10000, TxKind.EXPENSE))
        // NB: "Coffee"/"zzq" kinds are UNKNOWN at engine level; expected[] models what a confirmed
        // import after user kind choice would hold. Tests assert states, not silent import.
        return Fixture("J", XlsxBook(listOf(XlsxSheet("Messy", rows))), exp)
    }

    /** K: multiple currencies (foreign symbols must be flagged, not converted). */
    fun fixtureK(): Fixture {
        val rows = mutableListOf(row(c("Date"), c("Amount"), c("Description")),
            row(c("25/11/2026"), n(100), c("mad row")),
            row(c("26/11/2026"), c("\u20AC50"), c("euro row")),
            row(c("27/11/2026"), c("\$75"), c("dollar row")))
        val exp = listOf(Expected(LocalDate.of(2026, 11, 25), 10000, TxKind.EXPENSE))
        return Fixture("K", XlsxBook(listOf(XlsxSheet("Multi", rows))), exp)
    }

    /** L: cached formula values, empty rows, mixed date formats. */
    fun fixtureL(): Fixture {
        val rows = mutableListOf(row(c("Date"), c("Amount"), c("Nature"), c("Description")),
            row(c("25/11/2026"), n(100), c("Expense"), c("plain")),
            row(c("2026-11-26"), n(200), c("Expense"), c("iso date")),
            row(XlsxCell("Oct 2026"), n(300), c("Expense"), c("month year")),
            row(null, null, null, null),
            row(c("28/11/2026"), XlsxCell("400", BigDecimal(400)), c("Expense"), c("cached formula value")),
            row(c("Total"), n(1000), c(""), c("")))
        val exp = listOf(
            Expected(LocalDate.of(2026, 11, 25), 10000, TxKind.EXPENSE),
            Expected(LocalDate.of(2026, 11, 26), 20000, TxKind.EXPENSE),
            Expected(LocalDate.of(2026, 10, 1), 30000, TxKind.EXPENSE),
            Expected(LocalDate.of(2026, 11, 28), 40000, TxKind.EXPENSE))
        return Fixture("L", XlsxBook(listOf(XlsxSheet("Mixed", rows))), exp)
    }

    /** M: 50k rows in memory (perf). */
    /**
     * R (R1 continuation): salary cycle with savings, debt and daret lines - the destination-picker
     * acceptance fixture. Kinds: INCOME 1, SAVING 1 (daret), DEBT_PAYMENT 1, CREDIT_PAYMENT 1, EXPENSE 2.
     */
    fun fixtureR(): Fixture {
        val rows = mutableListOf(row(c("Date"), c("Montant"), c("Nature"), c("Description")),
            row(c("27/10/2026"), n(16000), c("Revenu"), c("Salaire octobre")),
            row(c("28/10/2026"), n(3000), c("Daret"), c("Daret mensuel")),
            row(c("29/10/2026"), n(1500), c("Dette"), c("Paiement dette banque")),
            row(c("30/10/2026"), n(400), c("Credit"), c("Khlass carnet")),
            row(c("01/11/2026"), n(250), c("Depense"), c("Courses Marjane")),
            row(c("02/11/2026"), n(120), c("Depense"), c("Taxi")))
        val exp = listOf(
            Expected(LocalDate.of(2026, 10, 27), 1600000, TxKind.INCOME),
            Expected(LocalDate.of(2026, 10, 28), 300000, TxKind.SAVING),
            Expected(LocalDate.of(2026, 10, 29), 150000, TxKind.DEBT_PAYMENT),
            Expected(LocalDate.of(2026, 10, 30), 40000, TxKind.CREDIT_PAYMENT),
            Expected(LocalDate.of(2026, 11, 1), 25000, TxKind.EXPENSE),
            Expected(LocalDate.of(2026, 11, 2), 12000, TxKind.EXPENSE))
        return Fixture("R", XlsxBook(listOf(XlsxSheet("Octobre", rows))), exp)
    }

    fun fixtureM(size: Int = 50000): Fixture {
        val rows = ArrayList<List<XlsxCell?>>(size + 1)
        rows += row(c("Date"), c("Amount"), c("Category"), c("Nature"), c("Description"))
        var d = LocalDate.of(2026, 1, 1)
        for (i in 1..size) {
            d = d.plusDays(1); if (d.year > 2027) d = LocalDate.of(2026, 1, 1)
            rows += row(c("%02d/%02d/%04d".format(d.dayOfMonth, d.monthValue, d.year)), n(100L + (i % 90)), c("C${i % 8}"), c("Expense"), c("bulk $i"))
        }
        return Fixture("M", XlsxBook(listOf(XlsxSheet("Bulk", rows))), emptyList())
    }

    /** O: mixed encodings and delimiters (CSV bytes). */
    fun fixtureO(): Pair<ByteArray, ByteArray> {
        val semi = "Date;Montant;Description\n25/11/2026;100;Pain\n26/11/2026;50;Taxi\n".toByteArray(Charsets.UTF_8)
        val arabic = "التاريخ,المبلغ,الوصف\n25/11/2026,100,مصروف\n"
        val w1256 = arabic.toByteArray(charset("windows-1256"))
        return semi to w1256
    }

    /** P: Arabizi labels, Arabic-Indic digits, RTL marks. */
    fun fixtureP(): Fixture {
        val rows = mutableListOf(row(c("Date"), c("Amount"), c("Description")),
            row(c("25/11/2026"), c("١٠٠"), c("masrouf")),
            row(c("26/11/2026"), c("\u20662٠٠\u2069"), c("flous salary dkhol")),
            row(c("27/11/2026"), c("300"), c("khlass credit")))
        return Fixture("P", XlsxBook(listOf(XlsxSheet("Arabizi", rows))), emptyList())
    }

    /** Q: merged-style blanks + subtotals (subtotals must be rejected, zero double count). */
    fun fixtureQ(): Fixture {
        val rows = mutableListOf(row(c("Date"), c("Amount"), c("Nature"), c("Description")),
            row(c("25/11/2026"), n(100), c("Expense"), c("Food week1")),
            row(c("26/11/2026"), n(200), c("Expense"), c("Food week1")),
            row(c("Sous-total"), n(300), c(""), c("")),
            row(c("27/11/2026"), n(150), c("Expense"), c("Food week2")),
            row(c("28/11/2026"), n(250), c("Expense"), c("Food week2")),
            row(c("Total"), n(700), c(""), c("")))
        val exp = listOf(
            Expected(LocalDate.of(2026, 11, 25), 10000, TxKind.EXPENSE),
            Expected(LocalDate.of(2026, 11, 26), 20000, TxKind.EXPENSE),
            Expected(LocalDate.of(2026, 11, 27), 15000, TxKind.EXPENSE),
            Expected(LocalDate.of(2026, 11, 28), 25000, TxKind.EXPENSE))
        return Fixture("Q", XlsxBook(listOf(XlsxSheet("Merged", rows))), exp)
    }
}
