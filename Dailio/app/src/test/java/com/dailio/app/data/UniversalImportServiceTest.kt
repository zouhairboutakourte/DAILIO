package com.dailio.app.data

import com.dailio.core.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.time.LocalDate

/**
 * R1 continuation stage B: app-side write-path tests for UniversalImportService with destinations.
 * Synthetic fixtures only; every assertion runs against a fresh in-app database.
 */
@RunWith(RobolectricTestRunner::class)
class UniversalImportServiceTest {
    private val ctx = RuntimeEnvironment.getApplication()
    private lateinit var h: FinanceDatabase
    private lateinit var svc: UniversalImportService

    @Before fun start() {
        ctx.deleteDatabase(FinanceDatabase.DATABASE_NAME)
        h = FinanceDatabase(ctx)
        svc = UniversalImportService(h, ctx)
    }
    @After fun end() { h.close(); ctx.deleteDatabase(FinanceDatabase.DATABASE_NAME) }

    private fun candidate() = SheetCandidate("Sheet1", 0, listOf("Date", "Amount"),
        ImportProfile(schema = ImportProfile.SCHEMA_VERSION, id = "test-fixture", name = "Test fixture"),
        emptyMap(), null, null, 100, ImportState.CONFIRMED, DayOrder.DMY)
    private fun row(line: Int, state: ImportState, date: LocalDate?, centimes: Long?, kind: TxKind?,
                    cat: String = "Food", desc: String = "row$line") =
        UniversalRow(line, state, "ok", date, centimes?.let { Money(it) }, kind, cat, desc, listOf(desc))
    private fun parsed(vararg rows: UniversalRow) = UniversalParsed(candidate(), rows.toList())

    private fun seedGoal(name: String = "Trip"): Long {
        h.writableDatabase.execSQL("INSERT INTO savings_goal(name, target_minor, deadline, is_emergency, created_on) VALUES(?,100000,NULL,0,'2027-01-01')", arrayOf(name))
        return h.readableDatabase.rawQuery("SELECT id FROM savings_goal WHERE name = ?", arrayOf(name)).use { it.moveToFirst(); it.getLong(0) }
    }
    private fun seedDebt(): Long {
        h.writableDatabase.execSQL("INSERT INTO debt(creditor, original_minor, created_on, sort_order) VALUES('Bank',500000,'2027-01-01',0)")
        return h.readableDatabase.rawQuery("SELECT id FROM debt", null).use { it.moveToFirst(); it.getLong(0) }
    }
    private fun seedDaret(): Long {
        h.writableDatabase.execSQL("INSERT INTO daret(name, monthly_minor, total_months, collect_month_number, first_month, created_on) VALUES('Daret A',100000,12,1,'2027-01','2027-01-01')")
        return h.readableDatabase.rawQuery("SELECT id FROM daret", null).use { it.moveToFirst(); it.getLong(0) }
    }
    private fun seedNotebook(closed: Boolean = false): Long {
        h.writableDatabase.execSQL("INSERT INTO notebook(label, opened_on, closed_on) VALUES('Carnet','2027-01-01',?)", arrayOf(if (closed) "2027-02-01" else null))
        return h.readableDatabase.rawQuery("SELECT id FROM notebook", null).use { it.moveToFirst(); it.getLong(0) }
    }
    private fun count(table: String): Long = h.readableDatabase.rawQuery("SELECT COUNT(*) FROM $table", null).use { it.moveToFirst(); it.getLong(0) }
    private data class Rec(val txId: Long?, val rawJson: String, val rowRef: Int)
    private fun rowsOf(batch: String): List<Rec> = h.readableDatabase
        .rawQuery("SELECT tx_id, raw_json, row_ref FROM import_row WHERE batch_id = ? ORDER BY row_ref", arrayOf(batch))
        .use { c -> buildList { while (c.moveToNext()) add(Rec(if (c.isNull(0)) null else c.getLong(0), c.getString(1), c.getInt(2))) } }

    @Test fun confirmWritesFreshOnlyAndSkipKeepsNullTxId() {
        val p = svc.plan(parsed(
            row(2, ImportState.CONFIRMED, LocalDate.of(2027, 3, 26), 1250, TxKind.EXPENSE, desc = "Tea"),
            row(3, ImportState.CONFIRMED, LocalDate.of(2027, 3, 27), 7000, TxKind.INCOME, cat = "Salary", desc = "Pay"),
            row(4, ImportState.CONFIRMED, LocalDate.of(2027, 3, 28), 3000, TxKind.SAVING, cat = "Saving", desc = "Aside"),
            row(5, ImportState.REJECTED, null, null, null),
            row(6, ImportState.UNKNOWN, LocalDate.of(2027, 3, 29), 500, null)), Currencies.MAD, PeriodRule.CalendarMonth)
        assertEquals(2, p.fresh.size); assertEquals(1, p.held.size); assertEquals(1, p.needsAttention.size)
        val id = svc.confirm(p, "f.xlsx", "sha1", p.unknownCategories, mapOf(4 to ImportDestination.Skip))
        assertEquals(2, h.all().size)
        assertEquals(0, count("goal_contribution")); assertEquals(0, count("debt_payment"))
        val rows = rowsOf(id)
        assertEquals(listOf(2, 3, 4, 6), rows.map { it.rowRef }) // REJECTED rows are not recorded at all
        assertNotNull(rows[0].txId); assertNotNull(rows[1].txId)
        assertNull("Skip keeps tx_id NULL", rows[2].txId)
        assertFalse(rows[2].rawJson.startsWith("{"))
        assertTrue(rows[0].rawJson.contains("\"tx\":"))        // written tx rows carry their undo expectation
        assertNull("undecided rows keep tx_id NULL", rows[3].txId)
    }

    @Test fun heldRowWithGoalDestinationWritesEntityAndProvenance() {
        val goalId = seedGoal()
        val p = svc.plan(parsed(row(2, ImportState.CONFIRMED, LocalDate.of(2027, 3, 26), 3000, TxKind.SAVING, cat = "Saving", desc = "Trip saving")), Currencies.MAD, PeriodRule.CalendarMonth)
        assertEquals(1, p.held.size); assertTrue(p.fresh.isEmpty())
        val id = svc.confirm(p, "f.xlsx", "sha2", p.unknownCategories, mapOf(2 to ImportDestination.Goal(goalId)))
        assertEquals(0, h.all().size)                          // destination rows never touch transactions
        assertEquals(1, count("goal_contribution"))
        val c = h.readableDatabase.rawQuery("SELECT id, goal_id, amount_minor, contributed_on, note FROM goal_contribution", null).use {
            it.moveToFirst(); listOf(it.getLong(0), it.getLong(1), it.getLong(2), it.getString(3), it.getString(4))
        }
        assertEquals(goalId, c[1]); assertEquals(3000L, c[2]); assertEquals("2027-03-26", c[3])
        assertTrue((c[4] as String).startsWith("import:$id:r2"))
        val r = rowsOf(id).single()
        assertEquals(c[0], r.txId)                             // import_row.tx_id = entity rowid
        assertTrue(r.rawJson.contains("\"dest\":[\"goal_contribution\",3000,\"2027-03-26\",\"-\"]"))
        assertEquals(1, count("money_currency"))               // MAD row recorded by the write path
    }

    @Test fun daretAndNotebookDestinationsWriteTheirTables() {
        val daretId = seedDaret(); val nbId = seedNotebook()
        val p = svc.plan(parsed(
            row(2, ImportState.CONFIRMED, LocalDate.of(2027, 3, 10), 10000, TxKind.SAVING, cat = "Daret", desc = "Daret A"),
            row(3, ImportState.CONFIRMED, LocalDate.of(2027, 3, 11), 1500, TxKind.CREDIT_PAYMENT, cat = "Carnet", desc = "Pay carnet")), Currencies.MAD, PeriodRule.CalendarMonth)
        val id = svc.confirm(p, "f.xlsx", "sha3", p.unknownCategories,
            mapOf(2 to ImportDestination.Daret(daretId, "2027-03"), 3 to ImportDestination.Notebook(nbId)))
        assertEquals(1, count("daret_payment")); assertEquals(1, count("notebook_entry"))
        val rows = rowsOf(id)
        assertTrue(rows[0].rawJson.contains("\"dest\":[\"daret_payment\",10000,\"2027-03-10\",\"2027-03\"]"))
        assertTrue(rows[1].rawJson.contains("\"dest\":[\"notebook_entry\",1500,\"2027-03-11\",\"-\"]"))
        val nb = h.readableDatabase.rawQuery("SELECT kind, delta_minor, label FROM notebook_entry", null).use {
            it.moveToFirst(); Triple(it.getString(0), it.getLong(1), it.getString(2)) }
        assertEquals("PAYMENT", nb.first); assertEquals(-1500L, nb.second)
        assertTrue(nb.third.startsWith("import:$id:r3"))
    }

    @Test fun invalidDestinationRefusesInsideTransaction() {
        seedNotebook(closed = true)
        val p = svc.plan(parsed(row(2, ImportState.CONFIRMED, LocalDate.of(2027, 3, 11), 1500, TxKind.CREDIT_PAYMENT, desc = "Pay")), Currencies.MAD, PeriodRule.CalendarMonth)
        val nbId = h.readableDatabase.rawQuery("SELECT id FROM notebook", null).use { it.moveToFirst(); it.getLong(0) }
        assertThrows(IllegalStateException::class.java) {
            svc.confirm(p, "f.xlsx", "sha4", emptySet(), mapOf(2 to ImportDestination.Notebook(nbId))) }
        assertEquals(0, count("notebook_entry")); assertTrue(svc.batches().isEmpty())
    }

    @Test fun reimportOfSameFileAddsZeroRows() {
        val goalId = seedGoal()
        val parsed = parsed(
            row(2, ImportState.CONFIRMED, LocalDate.of(2027, 3, 26), 1250, TxKind.EXPENSE, desc = "Tea"),
            row(3, ImportState.CONFIRMED, LocalDate.of(2027, 3, 26), 3000, TxKind.SAVING, cat = "Saving", desc = "Trip saving"))
        val p1 = svc.plan(parsed, Currencies.MAD, PeriodRule.CalendarMonth)
        svc.confirm(p1, "f.xlsx", "sha5", p1.unknownCategories, mapOf(3 to ImportDestination.Goal(goalId)))
        assertTrue(svc.alreadyImported("sha5"))
        val p2 = svc.plan(parsed, Currencies.MAD, PeriodRule.CalendarMonth)
        assertTrue(p2.fresh.isEmpty()); assertTrue(p2.held.isEmpty()); assertEquals(2, p2.duplicates)
        assertThrows(IllegalArgumentException::class.java) { svc.confirm(p2, "f.xlsx", "sha5", emptySet()) }
        assertEquals(1, h.all().size); assertEquals(1, count("goal_contribution"))
    }

    @Test fun handTypedDestinationPaymentDedupesAgainstFile() {
        val goalId = seedGoal()
        h.writableDatabase.execSQL("INSERT INTO goal_contribution(goal_id, amount_minor, contributed_on, note) VALUES(?,3000,'2027-03-26','Trip saving')", arrayOf(goalId))
        val p = svc.plan(parsed(row(2, ImportState.CONFIRMED, LocalDate.of(2027, 3, 26), 3000, TxKind.SAVING, cat = "Saving", desc = "Trip saving")), Currencies.MAD, PeriodRule.CalendarMonth)
        assertTrue(p.held.isEmpty()); assertEquals(1, p.duplicates)
    }

    @Test fun undoRemovesExactlyOneBatchIncludingDestinationEntities() {
        val goalId = seedGoal(); val daretId = seedDaret()
        val before = h.insert(FinanceTransaction(description = "Prior", amountMinor = 900, type = TransactionType.EXPENSE, category = "Food", occurredAt = 1800000000000))
        val p = svc.plan(parsed(
            row(2, ImportState.CONFIRMED, LocalDate.of(2027, 3, 26), 1250, TxKind.EXPENSE, desc = "Tea"),
            row(3, ImportState.CONFIRMED, LocalDate.of(2027, 3, 26), 3000, TxKind.SAVING, cat = "Saving", desc = "Trip saving"),
            row(4, ImportState.CONFIRMED, LocalDate.of(2027, 3, 10), 10000, TxKind.SAVING, cat = "Daret", desc = "Daret A")), Currencies.MAD, PeriodRule.CalendarMonth)
        val id = svc.confirm(p, "f.xlsx", "sha6", p.unknownCategories,
            mapOf(3 to ImportDestination.Goal(goalId), 4 to ImportDestination.Daret(daretId, "2027-03")))
        val after = h.insert(FinanceTransaction(description = "Later", amountMinor = 400, type = TransactionType.EXPENSE, category = "Food", occurredAt = 1800000100000))
        assertEquals(3, svc.undo(id))
        assertEquals(setOf(before, after), h.all().map { it.id }.toSet())
        assertEquals(0, count("goal_contribution")); assertEquals(0, count("daret_payment")); assertEquals(0, count("money_currency"))
        assertTrue(svc.batches().single().undone)
        assertThrows(IllegalStateException::class.java) { svc.undo(id) }
    }

    @Test fun midConfirmCrashLeavesNoPartialData() {
        seedGoal()
        val goalId = h.readableDatabase.rawQuery("SELECT id FROM savings_goal", null).use { it.moveToFirst(); it.getLong(0) }
        val p = svc.plan(parsed(
            row(2, ImportState.CONFIRMED, LocalDate.of(2027, 3, 26), 1250, TxKind.EXPENSE, desc = "Tea"),
            row(3, ImportState.CONFIRMED, LocalDate.of(2027, 3, 26), 3000, TxKind.SAVING, cat = "Saving", desc = "Trip saving")), Currencies.MAD, PeriodRule.CalendarMonth)
        assertThrows(IllegalStateException::class.java) {
            svc.confirm(p, "f.xlsx", "sha7", p.unknownCategories, mapOf(3 to ImportDestination.Goal(goalId)), failAfter = 1) }
        assertTrue(h.all().isEmpty()); assertEquals(0, count("goal_contribution"))
        assertTrue(svc.batches().isEmpty()); assertEquals(0, count("money_currency"))
    }

    @Test fun backupIsCreatedAndVerifiedBeforeConfirm() {
        val p = svc.plan(parsed(row(2, ImportState.CONFIRMED, LocalDate.of(2027, 3, 26), 1250, TxKind.EXPENSE, desc = "Tea")), Currencies.MAD, PeriodRule.CalendarMonth)
        val id = svc.confirm(p, "f.xlsx", "sha8", p.unknownCategories)
        val file = java.io.File(ctx.filesDir, "excel-backups/$id.json")
        assertTrue(file.exists())
        val doc = BackupService.verify(file.readText())        // parses: the backup is restorable
        assertTrue(doc.tables.isNotEmpty())
    }

    @Test fun editedMarkedDestinationRowBlocksUndo() {
        val goalId = seedGoal()
        val p = svc.plan(parsed(row(2, ImportState.CONFIRMED, LocalDate.of(2027, 3, 26), 3000, TxKind.SAVING, cat = "Saving", desc = "Trip saving")), Currencies.MAD, PeriodRule.CalendarMonth)
        val id = svc.confirm(p, "f.xlsx", "sha9", p.unknownCategories, mapOf(2 to ImportDestination.Goal(goalId)))
        h.writableDatabase.execSQL("UPDATE goal_contribution SET note = 'user edit'")
        assertThrows(IllegalStateException::class.java) { svc.undo(id) }
        assertEquals(1, count("goal_contribution"))            // refused: nothing was deleted
    }

    @Test fun editedDaretRowBlocksUndo() {
        val daretId = seedDaret()
        val p = svc.plan(parsed(row(2, ImportState.CONFIRMED, LocalDate.of(2027, 3, 10), 10000, TxKind.SAVING, cat = "Daret", desc = "Daret A")), Currencies.MAD, PeriodRule.CalendarMonth)
        val id = svc.confirm(p, "f.xlsx", "sha10", p.unknownCategories, mapOf(2 to ImportDestination.Daret(daretId, "2027-03")))
        h.writableDatabase.execSQL("UPDATE daret_payment SET amount_minor = 9999")
        assertThrows(IllegalStateException::class.java) { svc.undo(id) }
        assertEquals(1, count("daret_payment"))
    }

    @Test fun editedImportedTransactionBlocksUndo() {
        // Ported from TransactionEditorTest.importUndoRefusesAfterEditOfImportedRow (legacy service deleted).
        val p = svc.plan(parsed(row(2, ImportState.CONFIRMED, LocalDate.of(2027, 3, 26), 1250, TxKind.EXPENSE, desc = "Tea")), Currencies.MAD, PeriodRule.CalendarMonth)
        val id = svc.confirm(p, "f.xlsx", "sha12", p.unknownCategories)
        val row = h.all().single()
        TransactionEditor(h, ctx).update(row.id, "Tea edited", row.amountMinor, row.type, row.category, row.occurredAt)
        assertThrows(IllegalStateException::class.java) { svc.undo(id) }
        assertEquals(1, h.all().size)
        assertEquals("Tea edited", h.all().single().description)
    }

    @Test fun deletedImportedTransactionBlocksUndo() {
        val p = svc.plan(parsed(row(2, ImportState.CONFIRMED, LocalDate.of(2027, 3, 26), 1250, TxKind.EXPENSE, desc = "Tea")), Currencies.MAD, PeriodRule.CalendarMonth)
        val id = svc.confirm(p, "f.xlsx", "sha13", p.unknownCategories)
        h.delete(h.all().single().id)
        assertThrows(IllegalStateException::class.java) { svc.undo(id) }
    }

    @Test fun totalsSplitAtPeriodBoundary() {
        // Ported from ExcelImportServiceExtraTest.totalsSplitAt26And27.
        val p = svc.plan(parsed(
            row(2, ImportState.CONFIRMED, LocalDate.of(2027, 3, 26), 1250, TxKind.EXPENSE, desc = "Tea"),
            row(3, ImportState.CONFIRMED, LocalDate.of(2027, 3, 27), 700, TxKind.EXPENSE, desc = "Bus")), Currencies.MAD, PeriodRule.MonthlyFromDay(27))
        val t = p.totals.toList().sortedBy { it.first.start }
        assertEquals(2, t.size)
        assertEquals(LocalDate.of(2027, 2, 27), t[0].first.start); assertEquals(1250L, t[0].second.centimes)
        assertEquals(LocalDate.of(2027, 3, 27), t[1].first.start); assertEquals(700L, t[1].second.centimes)
    }

    @Test fun sameFileDuplicatesKeptByMultiplicity() {
        // Ported from ExcelImportServiceExtraTest.sameFileDuplicatesKeptAgainstEmptyDb.
        fun r(line: Int) = row(line, ImportState.CONFIRMED, LocalDate.of(2027, 3, 27), 1250, TxKind.EXPENSE, desc = "Tea")
        val p = svc.plan(parsed(r(2), r(3), r(4)), Currencies.MAD, PeriodRule.CalendarMonth)
        assertEquals(3, p.fresh.size); assertEquals(0, p.duplicates)
        svc.confirm(p, "f.xlsx", "sha14", p.unknownCategories)
        assertEquals(3, h.all().size)
        val again = svc.plan(parsed(r(2), r(3), r(4), r(5)), Currencies.MAD, PeriodRule.CalendarMonth)
        assertEquals(3, again.duplicates); assertEquals(1, again.fresh.size)
    }

    @Test fun stalePreviewAndUnknownCategoriesBlock() {
        val p = svc.plan(parsed(row(2, ImportState.CONFIRMED, LocalDate.of(2027, 3, 26), 1250, TxKind.EXPENSE, cat = "NewCat", desc = "Tea")), Currencies.MAD, PeriodRule.CalendarMonth)
        assertThrows(IllegalArgumentException::class.java) { svc.confirm(p, "f.xlsx", "sha11", emptySet()) }
        h.insert(FinanceTransaction(description = "Other", amountMinor = 100, type = TransactionType.EXPENSE, category = "Food", occurredAt = 1800000000000))
        assertThrows(IllegalStateException::class.java) { svc.confirm(p, "f.xlsx", "sha11", p.unknownCategories) }
        assertEquals(1, h.all().size)
    }
}
