package com.dailio.core

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.io.File
import java.math.BigDecimal
import java.sql.DriverManager
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * R1 virtual users (brief 5.3): 12 synthetic personas, each with their own habits and file.
 * End-to-end at core level: file -> candidates -> mapping confirm -> row states -> dedupe re-import
 * (0 new rows) -> period totals -> v7 provenance + backup round trip on JDBC. Nothing runs on a phone.
 * Per-user reports are written to build/virtual-users-r1/ (copied into docs/virtual-users/ by the run).
 */
class VirtualUsersR1Test {
    private fun c(t: String) = XlsxCell(t)
    private fun n(v: Long) = XlsxCell(v.toString(), BigDecimal(v))
    private fun row(vararg cells: XlsxCell?) = cells.toList()

    private data class Persona(
        val id: String, val story: String, val currency: String, val period: PeriodRule,
        val headers: List<String>, val rows: List<List<XlsxCell?>>,
        val expectedKinds: Map<String, TxKind>,           // description prefix -> kind we assert
        val expectedImportable: Int, val expectAmbiguous: Int = 0, val expectRejected: Int = 0,
        val csv: Pair<String, String>? = null,            // raw CSV text + delimiter for CSV personas
    )

    private fun monthSheet(name: String, headers: List<String>, start: LocalDate, n: Int, amountBase: Long, descPrefix: String, kindWord: String): MutableList<List<XlsxCell?>> {
        val rows = mutableListOf(row(*headers.map { c(it) }.toTypedArray()))
        for (i in 0 until n) {
            val d = start.plusDays(i.toLong())
            rows += row(c("%02d/%02d/%04d".format(d.dayOfMonth, d.monthValue, d.year)), n(amountBase + i), c("Cat${i % 3}"), c(kindWord), c("$descPrefix $i"))
        }
        return rows
    }

    private val personas: List<Persona> = listOf(
        Persona("u01-salarié-27", "Salaried, financial month 27->26, MAD, salary + expenses + daret + old credit",
            "MAD", PeriodRule.MonthlyFromDay(27),
            listOf("Date", "Montant", "Catégorie", "Nature", "Description"),
            listOf(
                row(c("27/10/2026"), n(16000), c("Revenus"), c("Revenu"), c("Salaire octobre")),
                row(c("28/10/2026"), n(3000), c("Daret"), c("Daret"), c("Daret mensuel")),
                row(c("29/10/2026"), n(1250), c("Crédit"), c("Crédit"), c("Ancien crédit payé")),
                row(c("30/10/2026"), n(480), c("Food"), c("Dépense"), c("Courses Marjane")),
                row(c("02/11/2026"), n(120), c("Transport"), c("Dépense"), c("Taxi")),
            ),
            mapOf("Salaire" to TxKind.INCOME, "Daret" to TxKind.SAVING, "Ancien crédit" to TxKind.CREDIT_PAYMENT, "Courses" to TxKind.EXPENSE, "Taxi" to TxKind.EXPENSE),
            expectedImportable = 3),  // INCOME+EXPENSE writable; SAVING/CREDIT held at write time (service level)
        Persona("u02-freelance-weekly", "Freelancer, weekly periods Monday, EUR, irregular income",
            "EUR", PeriodRule.Weekly(DayOfWeek.MONDAY),
            listOf("Date", "Amount", "Kind", "Description"),
            (0..13).map { i ->
                val d = LocalDate.of(2026, 11, 2).plusDays(i * 2L)
                row(c("%02d/11/2026".format(d.dayOfMonth)), n(500L + i * 37), c(if (i % 3 == 0) "Income" else "Expense"), c("gig $i"))
            },
            mapOf("gig 0" to TxKind.INCOME, "gig 1" to TxKind.EXPENSE), expectedImportable = 14),
        Persona("u03-envelopes", "Envelope budgeter, calendar month, MAD",
            "MAD", PeriodRule.CalendarMonth,
            listOf("Date", "Amount", "Category", "Nature", "Description"),
            (1..20).map { i -> row(c("%02d/11/2026".format(i)), n(40L + i), c(listOf("Food", "Fun", "Health")[i % 3]), c("Expense"), c("env $i")) },
            mapOf("env" to TxKind.EXPENSE), expectedImportable = 20),
        Persona("u04-debt-snowball", "Six debts snowball, MAD, monthly from day 1",
            "MAD", PeriodRule.MonthlyFromDay(1),
            listOf("Date", "Montant", "Nature", "Description"),
            listOf(
                row(c("25/11/2026"), n(1500), c("Dette"), c("Paiement dette banque")),
                row(c("25/11/2026"), n(800), c("Dette"), c("Paiement dette ami")),
                row(c("26/11/2026"), n(8500), c("Revenu"), c("Salaire")),
                row(c("27/11/2026"), n(350), c("Dépense"), c("Médicaments")),
            ),
            mapOf("Paiement dette" to TxKind.DEBT_PAYMENT, "Salaire" to TxKind.INCOME, "Médicaments" to TxKind.EXPENSE),
            expectedImportable = 2),
        Persona("u05-bilingue-fr-ar", "Mixed French/Arabic sheet, MAD",
            "MAD", PeriodRule.CalendarMonth,
            listOf("Date", "المبلغ", "Description"),
            listOf(
                row(c("25/11/2026"), n(200), c("مصروف مقهى")),
                row(c("26/11/2026"), n(9000), c("راتب")),
                row(c("27/11/2026"), n(150), c("Achat livres")),
            ),
            mapOf("مصروف" to TxKind.EXPENSE, "راتب" to TxKind.INCOME, "Achat" to TxKind.EXPENSE),
            expectedImportable = 3),
        Persona("u06-csv-bank", "Bank CSV export, windows-1256 Arabic, semicolons",
            "MAD", PeriodRule.CalendarMonth, emptyList(), emptyList(),
            mapOf("virement" to TxKind.INCOME), expectedImportable = 2,
            csv = ("Date;Libellé;Débit;Crédit\n25/11/2026;virement salaire;;16000\n26/11/2026;paiement carte;250;\n" to ";")),
        Persona("u07-heavy", "Heavy user, 5k rows one sheet, MAD",
            "MAD", PeriodRule.CalendarMonth,
            listOf("Date", "Amount", "Category", "Nature", "Description"),
            monthSheet("Bulk", listOf("Date", "Amount", "Category", "Nature", "Description"), LocalDate.of(2026, 1, 1), 5000, 100, "bulk", "Expense").drop(1),
            mapOf("bulk" to TxKind.EXPENSE), expectedImportable = 5000),
        Persona("u08-messy", "Messy file: missing dates, unknown labels, duplicates",
            "MAD", PeriodRule.CalendarMonth,
            listOf("Date", "Amount", "Description"),
            listOf(
                row(c("25/11/2026"), n(100), c("Coffee")),
                row(c("25/11/2026"), n(100), c("Coffee")),
                row(c(""), n(50), c("unknown day")),
                row(c("26/11/2026"), c("xyz"), c("bad amount")),
            ),
            emptyMap(), expectedImportable = 0),
        Persona("u09-traveler", "Multi-currency traveler, EUR base, some USD rows flagged",
            "EUR", PeriodRule.CalendarMonth,
            listOf("Date", "Amount", "Nature", "Description"),
            listOf(
                row(c("25/11/2026"), n(120), c("Expense"), c("hotel Paris")),
                row(c("26/11/2026"), c("\$80"), c("Expense"), c("taxi JFK")),
            ),
            mapOf("hotel" to TxKind.EXPENSE), expectedImportable = 1, expectAmbiguous = 1),
        Persona("u10-arabizi", "Darija in Latin letters, MAD, salary cycle 27",
            "MAD", PeriodRule.MonthlyFromDay(27),
            listOf("Date", "Montant", "Description"),
            listOf(
                row(c("27/10/2026"), n(7500), c("dkhol khedma")),
                row(c("28/10/2026"), n(300), c("masrouf souk")),
                row(c("29/10/2026"), n(200), c("khlass credit")),
            ),
            mapOf("dkhol" to TxKind.INCOME, "masrouf" to TxKind.EXPENSE, "khlass" to TxKind.CREDIT_PAYMENT),
            expectedImportable = 2),
        Persona("u11-daret-family", "Family head with daret + goals, MAD",
            "MAD", PeriodRule.CalendarMonth,
            listOf("Date", "Montant", "Catégorie", "Nature", "Description"),
            listOf(
                row(c("25/11/2026"), n(9000), c("Revenus"), c("Revenu"), c("Salaire papa")),
                row(c("26/11/2026"), n(3000), c("Daret"), c("Daret"), c("Daret famille")),
                row(c("27/11/2026"), n(600), c("École"), c("Dépense"), c("Frais école")),
            ),
            mapOf("Salaire" to TxKind.INCOME, "Daret" to TxKind.SAVING, "Frais" to TxKind.EXPENSE),
            expectedImportable = 2),
        Persona("u12-subtotals", "Sheet with section subtotals and opening balance, MAD",
            "MAD", PeriodRule.CalendarMonth,
            listOf("Date", "Montant", "Description"),
            listOf(
                row(c(""), n(5000), c("Solde initial")),
                row(c("25/11/2026"), n(100), c("Achat a")),
                row(c("26/11/2026"), n(200), c("Achat b")),
                row(c("Total"), n(300), c("")),
                row(c("27/11/2026"), n(400), c("Achat c")),
            ),
            mapOf("Achat" to TxKind.EXPENSE), expectedImportable = 3, expectRejected = 2),
    )

    @Test fun `twelve personas end to end`() {
        val outDir = File("build/virtual-users-r1").apply { mkdirs() }
        val summary = StringBuilder("# R1 virtual users (synthetic, JVM only)\n\n")
        var failures = 0
        for (p in personas) {
            val report = StringBuilder("# ${p.id}\n\n${p.story}\n\n")
            try {
                val currency = Currencies.get(p.currency)
                val book: XlsxBook
                if (p.csv != null) {
                    val rows = ImportCsv.parseRows(p.csv.first, p.csv.second.single()).map { cells -> cells.map { XlsxCell(it) } }
                    book = XlsxBook(listOf(XlsxSheet("csv", rows)))
                } else {
                    book = XlsxBook(listOf(XlsxSheet("Main", listOf(p.headers.map { c(it) }) + p.rows)))
                }
                val cands = UniversalImport.bestCandidates(book)
                assertTrue(cands.isNotEmpty(), "${p.id}: no candidate")
                val cand = cands.first()
                val confirmed = if (cand.dayOrder == DayOrder.AUTO) cand.copy(dayOrder = DayOrder.DMY) else cand
                val parsed = UniversalImport.parseSheet(book.sheets.first { it.name == confirmed.sheet }, confirmed, currency)
                report.append("Candidate: ${confirmed.profile.id} (score ${confirmed.score}, ${confirmed.state})\n\n")

                // 1. kind classification
                for ((prefix, kind) in p.expectedKinds) {
                    val r = parsed.rows.firstOrNull { it.description.startsWith(prefix) }
                    assertEquals(kind, r?.kind, "${p.id}: kind for '$prefix'")
                }
                val expectedAmb = if (p.expectAmbiguous > 0) p.expectAmbiguous else -1
                // 2. states
                val writable = parsed.rows.filter {
                    (it.state == ImportState.CONFIRMED || it.state == ImportState.SUGGESTED) &&
                        (it.kind == TxKind.INCOME || it.kind == TxKind.EXPENSE) && it.date != null && it.amount != null }
                assertEquals(p.expectedImportable, writable.size, "${p.id}: writable count")
                if (expectedAmb >= 0 && p.expectAmbiguous > 0) assertEquals(p.expectAmbiguous, parsed.rows.count { it.state == ImportState.AMBIGUOUS }, "${p.id}: ambiguous")
                if (p.expectRejected > 0) assertEquals(p.expectRejected, parsed.rows.count { it.state == ImportState.REJECTED }, "${p.id}: rejected")
                // 3. no income/expense mixing
                val incomes = writable.filter { it.kind == TxKind.INCOME }.fold(Money.ZERO) { a, b -> a + b.amount!! }
                val expenses = writable.filter { it.kind == TxKind.EXPENSE }.fold(Money.ZERO) { a, b -> a + b.amount!! }
                assertTrue(incomes.centimes >= 0 && expenses.centimes >= 0)
                // 4. re-import idempotent (dedupe fingerprints)
                val txs = writable.mapIndexed { i, r -> Tx("x$i", r.date!!, r.amount!!, r.kind!!, null, r.description) }
                assertEquals(0, Dedupe.classify(txs, txs).newTxs.size, "${p.id}: re-import adds rows")
                // 5. period totals
                val perPeriod = writable.groupBy { p.period.periodFor(it.date!!).id }
                if (writable.isNotEmpty()) assertTrue(perPeriod.isNotEmpty())
                report.append("Writable ${writable.size} (income $incomes, expenses $expenses), periods: ${perPeriod.keys.size}\n\n")
                // 6. v7 provenance + backup round trip (JDBC)
                val db = DriverManager.getConnection("jdbc:sqlite::memory:")
                db.use { c ->
                    (LedgerSchema.LEGACY_V1 + LedgerSchema.V2 + LedgerSchema.V3 + LedgerSchema.V4 + LedgerSchema.V5 + LedgerSchema.V6 + LedgerSchema.V7)
                        .forEach { st -> c.createStatement().use { it.execute(st) } }
                    c.createStatement().use { it.execute("INSERT INTO import_batch(id, file_sha256, file_name, profile_id, created_at, row_count) VALUES('b-${p.id}','sha-${p.id}','${p.id}.xlsx','${confirmed.profile.id}','2026-12-02T02:00:00Z',${parsed.rows.size})") }
                    parsed.rows.forEachIndexed { i, r ->
                        c.prepareStatement("INSERT INTO import_row(id, batch_id, sheet, row_ref, raw_json, tx_id, state) VALUES(?,?,?,?,?,?,?)").use { st ->
                            st.setString(1, "r-${p.id}-$i"); st.setString(2, "b-${p.id}"); st.setString(3, confirmed.sheet)
                            st.setInt(4, r.line); st.setString(5, MiniJson.write(r.raw))
                            st.setNull(6, java.sql.Types.INTEGER); st.setString(7, r.state.name); st.execute()
                        }
                    }
                    val port = object : SqlPort {
                        override fun query(sql: String, args: List<Any?>): List<List<Any?>> {
                            val st = c.prepareStatement(sql); args.forEachIndexed { i, a -> st.setObject(i + 1, a) }
                            val rs = st.executeQuery(); val n2 = rs.metaData.columnCount; val out = mutableListOf<List<Any?>>()
                            while (rs.next()) out += (1..n2).map { val v = rs.getObject(it); if (v is Number && v !is Double && v !is Float && v !is BigDecimal) v.toLong() else v }; return out
                        }
                        override fun exec(sql: String, args: List<Any?>) { c.prepareStatement(sql).use { st -> args.forEachIndexed { i, a -> st.setObject(i + 1, a) }; st.execute() } }
                        override fun <T> inTransaction(block: () -> T): T = block()
                    }
                    val text = Backup.export(port, "2026-12-02T02:00:00Z")
                    val doc = Backup.parse(text)
                    assertEquals(parsed.rows.size, doc.count("import_row"), "${p.id}: backup lost import rows")
                    assertEquals(1, doc.count("import_batch"))
                    // restore into an empty db and compare counts
                    val db2 = DriverManager.getConnection("jdbc:sqlite::memory:")
                    db2.use { c2 ->
                        (LedgerSchema.LEGACY_V1 + LedgerSchema.V2 + LedgerSchema.V3 + LedgerSchema.V4 + LedgerSchema.V5 + LedgerSchema.V6 + LedgerSchema.V7)
                            .forEach { st -> c2.createStatement().use { it.execute(st) } }
                        Backup.restore(object : SqlPort {
                            override fun query(sql: String, args: List<Any?>): List<List<Any?>> {
                                val st = c2.prepareStatement(sql); args.forEachIndexed { i, a -> st.setObject(i + 1, a) }
                                val rs = st.executeQuery(); val n2 = rs.metaData.columnCount; val out = mutableListOf<List<Any?>>()
                                while (rs.next()) out += (1..n2).map { val v = rs.getObject(it); if (v is Number && v !is Double && v !is Float && v !is BigDecimal) v.toLong() else v }; return out
                            }
                            override fun exec(sql: String, args: List<Any?>) { c2.prepareStatement(sql).use { st -> args.forEachIndexed { i, a -> st.setObject(i + 1, a) }; st.execute() } }
                            override fun <T> inTransaction(block: () -> T): T = block()
                        }, doc)
                        val cnt = c2.createStatement().use { s -> s.executeQuery("SELECT COUNT(*) FROM import_row").use { r -> r.next(); r.getLong(1) } }
                        assertEquals(parsed.rows.size.toLong(), cnt, "${p.id}: restore lost rows")
                    }
                }
                report.append("PASS\n")
                summary.append("| ${p.id} | ${p.story.take(40)} | PASS |\n")
            } catch (e: Throwable) {
                failures++
                report.append("FAIL: ${e.message}\n")
                summary.append("| ${p.id} | ${p.story.take(40)} | FAIL: ${e.message?.take(60)} |\n")
            }
            File(outDir, "${p.id}.md").writeText(report.toString())
        }
        File(outDir, "index.md").writeText(summary.toString())
        assertEquals(0, failures, "virtual user failures: $failures")
    }
}
