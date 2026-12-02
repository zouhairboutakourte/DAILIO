package com.dailio.core

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.sql.Connection
import java.sql.DriverManager
import java.time.LocalDate

/**
 * R1 continuation step 3 (core): destination picker model + SqlPort write path for
 * SAVING / DEBT_PAYMENT / CREDIT_PAYMENT rows. Real SQLite via JDBC. Covers: suggestions (never
 * silent), validation, writes with provenance markers, money_currency side rows, re-import = 0,
 * undo with edit protection, and totals semantics (destinations never touch transactions).
 */
class ImportDestinationTest {
    private fun db(): Connection = DriverManager.getConnection("jdbc:sqlite::memory:").also { c ->
        (LedgerSchema.LEGACY_V1 + LedgerSchema.V2 + LedgerSchema.V3 + LedgerSchema.V4 + LedgerSchema.V5 + LedgerSchema.V6 + LedgerSchema.V7)
            .forEach { st -> c.createStatement().use { it.execute(st) } }
    }
    private fun portOf(c: Connection) = object : SqlPort {
        override fun query(sql: String, args: List<Any?>): List<List<Any?>> {
            val st = c.prepareStatement(sql); args.forEachIndexed { i, a -> st.setObject(i + 1, a) }
            val rs = st.executeQuery(); val n = rs.metaData.columnCount; val out = mutableListOf<List<Any?>>()
            while (rs.next()) out += (1..n).map { val v = rs.getObject(it); if (v is Number && v !is Double && v !is Float) v.toLong() else v }
            return out
        }
        override fun exec(sql: String, args: List<Any?>) { c.prepareStatement(sql).use { st -> args.forEachIndexed { i, a -> st.setObject(i + 1, a) }; st.execute() } }
        override fun <T> inTransaction(block: () -> T): T = block()
    }
    private fun seed(port: SqlPort) {
        port.exec("INSERT INTO savings_goal(name, target_minor, created_on) VALUES('Emergency', 1000000, '2026-01-01')", emptyList())
        port.exec("INSERT INTO debt(creditor, original_minor, created_on, sort_order) VALUES('Banque', 1500000, '2026-01-01', 1)", emptyList())
        port.exec("INSERT INTO debt(creditor, original_minor, created_on, sort_order) VALUES('Omar', 300000, '2026-01-01', 2)", emptyList())
        port.exec("INSERT INTO daret(name, monthly_minor, total_months, collect_month_number, first_month, created_on) VALUES('Famille', 300000, 10, 3, '2026-09', '2026-08-01')", emptyList())
        port.exec("INSERT INTO notebook(label, opened_on) VALUES('Carnet credit', '2026-01-01')", emptyList())
    }
    private fun row(line: Int, date: String, centimes: Long, kind: TxKind, desc: String, cat: String = "") =
        UniversalRow(line, ImportState.CONFIRMED, "test", LocalDate.parse(date), Money(centimes), kind, cat, desc, listOf(desc))

    @Test fun `suggestions are sensible and never silent`() {
        val c = db(); val port = portOf(c); seed(port)
        val snap = ImportWrite.readSnapshot(port)
        // daret keyword in description + single matching daret -> Daret suggestion with the row's month
        val daretRow = row(2, "2026-10-28", 300000, TxKind.SAVING, "Daret mensuel")
        assertEquals(ImportDestination.Daret(1, "2026-10"), ImportDestinations.suggest(daretRow, snap))
        // debt: name match wins over snowball order
        val debtRow = row(3, "2026-10-29", 150000, TxKind.DEBT_PAYMENT, "Paiement dette Omar")
        assertEquals(ImportDestination.Debt(2), ImportDestinations.suggest(debtRow, snap))
        // debt without name match -> snowball-first hint
        val debtRow2 = row(4, "2026-10-29", 150000, TxKind.DEBT_PAYMENT, "Remboursement mensuel")
        assertEquals(ImportDestination.Debt(1), ImportDestinations.suggest(debtRow2, snap))
        // credit: exactly one open notebook -> suggested
        val creditRow = row(5, "2026-10-30", 40000, TxKind.CREDIT_PAYMENT, "Khlass carnet")
        assertEquals(ImportDestination.Notebook(1), ImportDestinations.suggest(creditRow, snap))
        // saving without daret keyword, one goal -> goal suggestion
        val saveRow = row(6, "2026-10-28", 50000, TxKind.SAVING, "Tawfir")
        assertEquals(ImportDestination.Goal(1), ImportDestinations.suggest(saveRow, snap))
        // ambiguous: two goals, no name match -> null (picker shows nothing preselected)
        port.exec("INSERT INTO savings_goal(name, target_minor, created_on) VALUES('Travel', 500000, '2026-01-01')", emptyList())
        val snap2 = ImportWrite.readSnapshot(port)
        assertNull(ImportDestinations.suggest(saveRow, snap2))
        c.close()
    }

    @Test fun `validation rejects bad destinations`() {
        val c = db(); val port = portOf(c); seed(port)
        val snap = ImportWrite.readSnapshot(port)
        assertNull(ImportDestinations.validate(ImportDestination.Skip, snap))
        assertNull(ImportDestinations.validate(ImportDestination.Goal(1), snap))
        assertEquals("dest.goal.missing", ImportDestinations.validate(ImportDestination.Goal(99), snap))
        assertEquals("dest.debt.missing", ImportDestinations.validate(ImportDestination.Debt(99), snap))
        assertNull(ImportDestinations.validate(ImportDestination.Daret(1, "2026-10"), snap))
        assertEquals("dest.daret.month.range", ImportDestinations.validate(ImportDestination.Daret(1, "2027-12"), snap))
        port.exec("INSERT INTO daret_payment(daret_id, month, amount_minor, paid_on) VALUES(1, '2026-11', 300000, '2026-11-01')", emptyList())
        val snap2 = ImportWrite.readSnapshot(port)
        assertEquals("dest.daret.month.paid", ImportDestinations.validate(ImportDestination.Daret(1, "2026-11"), snap2))
        port.exec("UPDATE notebook SET closed_on = '2026-11-01' WHERE id = 1", emptyList())
        val snap3 = ImportWrite.readSnapshot(port)
        assertEquals("dest.notebook.closed", ImportDestinations.validate(ImportDestination.Notebook(1), snap3))
        c.close()
    }

    @Test fun `writes land in the right tables with provenance and never touch transactions`() {
        val c = db(); val port = portOf(c); seed(port)
        val mad = Currencies.get("MAD"); val eur = Currencies.get("EUR")
        val w1 = ImportWrite.writeRow(port, "b1", row(2, "2026-10-28", 300000, TxKind.SAVING, "Daret mensuel"), ImportDestination.Daret(1, "2026-10"), mad)
        val w2 = ImportWrite.writeRow(port, "b1", row(3, "2026-10-29", 150000, TxKind.DEBT_PAYMENT, "Paiement dette banque"), ImportDestination.Debt(1), mad)
        val w3 = ImportWrite.writeRow(port, "b1", row(5, "2026-10-30", 40000, TxKind.CREDIT_PAYMENT, "Khlass carnet"), ImportDestination.Notebook(1), eur)
        val w4 = ImportWrite.writeRow(port, "b1", row(6, "2026-10-28", 50000, TxKind.SAVING, "Tawfir"), ImportDestination.Goal(1), mad)
        assertEquals("daret_payment", w1.table); assertEquals("debt_payment", w2.table)
        assertEquals("notebook_entry", w3.table); assertEquals("goal_contribution", w4.table)
        // markers present
        assertEquals(3, ImportWrite.markedCount(port, "b1")) // daret has no note column: 3 marked of 4
        val note = port.query("SELECT note FROM debt_payment WHERE id = ?", listOf(w2.entityId)).first()[0] as String
        assertTrue(note.startsWith("import:b1:r3"), note)
        // notebook payment is a negative delta (payment reduces the carnet balance)
        val delta = (port.query("SELECT delta_minor FROM notebook_entry WHERE id = ?", listOf(w3.entityId)).first()[0] as Number).toLong()
        assertEquals(-40000, delta)
        // EUR row got a money_currency side entry
        val cur = port.query("SELECT currency FROM money_currency WHERE source = 'notebook_entry' AND row_id = ?", listOf(w3.entityId)).first()[0] as String
        assertEquals("EUR", cur)
        // legacy transactions untouched: still empty
        assertEquals(0, (port.query("SELECT COUNT(*) FROM transactions", emptyList()).first()[0] as Number).toInt())
        c.close()
    }

    @Test fun `reimport adds zero rows and a legitimate repeat survives`() {
        val c = db(); val port = portOf(c); seed(port)
        ImportWrite.writeRow(port, "b1", row(3, "2026-10-29", 150000, TxKind.DEBT_PAYMENT, "Paiement dette banque"), ImportDestination.Debt(1))
        val existing = ImportWrite.readDestinationTxs(port)
        assertEquals(1, existing.size)
        // same file again: same row classified as duplicate
        val again = listOf(Tx("n1", LocalDate.of(2026, 10, 29), Money(150000), TxKind.DEBT_PAYMENT, null, "Paiement dette banque"))
        assertEquals(0, Dedupe.classify(again, existing).newTxs.size)
        // legitimate second payment same date+amount: never silently added or dropped - it surfaces
        // as a CONFLICT the user confirms (Dedupe design: same date+amount+kind beyond stored occurrences).
        val two = again + again
        val res = Dedupe.classify(two, existing)
        assertEquals(0, res.newTxs.size); assertEquals(1, res.duplicates.size); assertEquals(1, res.conflicts.size)
        c.close()
    }

    @Test fun `undo removes exactly the batch and refuses after edits`() {
        val c = db(); val port = portOf(c); seed(port)
        val wDaret = ImportWrite.writeRow(port, "b1", row(2, "2026-10-28", 300000, TxKind.SAVING, "Daret mensuel"), ImportDestination.Daret(1, "2026-10"))
        ImportWrite.writeRow(port, "b1", row(3, "2026-10-29", 150000, TxKind.DEBT_PAYMENT, "Paiement dette banque"), ImportDestination.Debt(1))
        ImportWrite.writeRow(port, "b2", row(3, "2026-10-29", 150000, TxKind.DEBT_PAYMENT, "Paiement dette banque"), ImportDestination.Debt(1)) // other batch, legit repeat
        // undo b1: marked rows + verified daret rows
        assertEquals(1, ImportWrite.markedCount(port, "b1"))
        assertEquals(1, ImportWrite.undoMarked(port, "b1"))
        assertEquals(1, ImportWrite.undoDaretRows(port, listOf(ImportWrite.DaretExpectation(wDaret.entityId, 300000, "2026-10-28", "2026-10"))))
        // b2's payment survived
        assertEquals(1, (port.query("SELECT COUNT(*) FROM debt_payment", emptyList()).first()[0] as Number).toInt())
        assertEquals(0, (port.query("SELECT COUNT(*) FROM daret_payment", emptyList()).first()[0] as Number).toInt())
        // edited marker -> count drops -> caller refuses (simulated: verify mismatch path)
        ImportWrite.writeRow(port, "b3", row(3, "2026-10-29", 150000, TxKind.DEBT_PAYMENT, "X"), ImportDestination.Debt(1))
        port.exec("UPDATE debt_payment SET note = 'edited by hand' WHERE note LIKE 'import:b3:%'", emptyList())
        assertEquals(0, ImportWrite.markedCount(port, "b3")) // caller sees 0 < 1 and refuses
        // daret verification refuses a tampered expectation
        val w2 = ImportWrite.writeRow(port, "b4", row(2, "2026-10-28", 300000, TxKind.SAVING, "Daret"), ImportDestination.Daret(1, "2026-10"))
        assertThrows(IllegalStateException::class.java) {
            ImportWrite.undoDaretRows(port, listOf(ImportWrite.DaretExpectation(w2.entityId, 999, "2026-10-28", "2026-10")))
        }
        c.close()
    }

    @Test fun `fixture R classifies all five kinds`() {
        val f = ImportFixtures.fixtureR()
        val cands = UniversalImport.bestCandidates(f.book)
        assertTrue(cands.isNotEmpty())
        val cand = cands.first().let { if (it.dayOrder == DayOrder.AUTO) it.copy(dayOrder = DayOrder.DMY) else it }
        val parsed = UniversalImport.parseSheet(f.book.sheets.first { it.name == cand.sheet }, cand, Currencies.get("MAD"))
        for (e in f.expected) {
            val r = parsed.rows.firstOrNull { it.date == e.date && it.amount?.centimes == e.centimes }
            assertEquals(e.kind, r?.kind, "kind for ${e.date} ${e.centimes}")
        }
        // only INCOME+EXPENSE are writable; the three destination kinds are the picker's input
        val writable = parsed.rows.count { (it.kind == TxKind.INCOME || it.kind == TxKind.EXPENSE) && it.state != ImportState.REJECTED }
        assertEquals(3, writable)
        val destKinds = parsed.rows.count { it.kind == TxKind.SAVING || it.kind == TxKind.DEBT_PAYMENT || it.kind == TxKind.CREDIT_PAYMENT }
        assertEquals(3, destKinds)
    }
}
