package com.dailio.app.data

import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.time.*

/** Synthetic data only. */
@RunWith(RobolectricTestRunner::class)
class TransactionEditorTest {
    private var h: FinanceDatabase? = null
    @After fun tearDown() { h?.close() }
    private fun fresh(): FinanceDatabase { val app = RuntimeEnvironment.getApplication(); app.deleteDatabase(FinanceDatabase.DATABASE_NAME); return FinanceDatabase(app).also { h = it } }
    private val z = ZoneId.systemDefault()
    private fun ms(y: Int, m: Int, d: Int) = LocalDate.of(y, m, d).atTime(12, 0).atZone(z).toInstant().toEpochMilli()

    @Test fun updateChangesOnlyTargetRowAndWritesVerifiedBackupFirst() {
        val db = fresh(); val repo = FinanceRepository(db); val ed = TransactionEditor(db, RuntimeEnvironment.getApplication())
        val a = repo.add("Tea", 1250, TransactionType.EXPENSE, "Food", ms(2027, 3, 1))
        val b = repo.add("Bus", 700, TransactionType.EXPENSE, "Transport", ms(2027, 3, 2))
        assertTrue(ed.update(a, "Green tea", 1500, TransactionType.EXPENSE, "Drinks", ms(2027, 3, 5)))
        val rows = repo.all().associateBy { it.id }
        assertEquals(2, rows.size)
        assertEquals(FinanceTransaction(a, "Green tea", 1500, TransactionType.EXPENSE, "Drinks", ms(2027, 3, 5)), rows[a])
        assertEquals("Bus", rows[b]!!.description); assertEquals(700, rows[b]!!.amountMinor)
        assertEquals(1, ed.backups().size)
        // the backup holds the row as it was BEFORE the edit
        val file = java.io.File(RuntimeEnvironment.getApplication().filesDir, "edit-backups/" + ed.backups().first())
        val text = file.readText(); assertTrue(text.contains("Tea")); assertFalse(text.contains("Green tea"))
    }

    @Test fun deleteRemovesOneRowAfterBackupAndUnknownIdChangesNothing() {
        val db = fresh(); val repo = FinanceRepository(db); val ed = TransactionEditor(db, RuntimeEnvironment.getApplication())
        val a = repo.add("Tea", 1250, TransactionType.EXPENSE, "Food", ms(2027, 3, 1))
        repo.add("Bus", 700, TransactionType.EXPENSE, "Transport", ms(2027, 3, 2))
        assertFalse(ed.delete(9999)); assertEquals(2, repo.all().size); assertEquals(0, ed.backups().size)
        assertTrue(ed.delete(a)); assertEquals(listOf("Bus"), repo.all().map { it.description })
        assertEquals(1, ed.backups().size)
    }

    @Test fun invalidEditIsRefusedWithoutChange() {
        val db = fresh(); val repo = FinanceRepository(db); val ed = TransactionEditor(db, RuntimeEnvironment.getApplication())
        val a = repo.add("Tea", 1250, TransactionType.EXPENSE, "Food", ms(2027, 3, 1))
        assertThrows(IllegalArgumentException::class.java) { ed.update(a, " ", 1, TransactionType.EXPENSE, "Food", ms(2027, 3, 1)) }
        assertThrows(IllegalArgumentException::class.java) { ed.update(a, "x", 0, TransactionType.EXPENSE, "Food", ms(2027, 3, 1)) }
        assertEquals("Tea", repo.all().single().description); assertEquals(0, ed.backups().size)
    }

    @Test fun dbVersionAndSchemaUnchangedByEdit() {
        val db = fresh(); val repo = FinanceRepository(db); val ed = TransactionEditor(db, RuntimeEnvironment.getApplication())
        val a = repo.add("Tea", 1250, TransactionType.EXPENSE, "Food", ms(2027, 3, 1))
        ed.update(a, "Tea2", 1300, TransactionType.EXPENSE, "Food", ms(2027, 3, 1))
        assertEquals(7, db.readableDatabase.version)
    }

    @Test fun filterBySearchTypeCategoryAndInclusiveDates() {
        val rows = listOf(
            FinanceTransaction(1, "Tea at café", 1000, TransactionType.EXPENSE, "Food", ms(2027, 3, 1)),
            FinanceTransaction(2, "Bus", 700, TransactionType.EXPENSE, "Transport", ms(2027, 3, 10)),
            FinanceTransaction(3, "Salary", 800000, TransactionType.INCOME, "Revenu", ms(2027, 3, 27)),
        )
        assertEquals(3, TransactionFilter().apply(rows).size)
        assertEquals(listOf(1L), TransactionFilter(query = "CAFÉ").apply(rows).map { it.id })
        assertEquals(listOf(2L), TransactionFilter(query = "transp").apply(rows).map { it.id })
        assertEquals(listOf(3L), TransactionFilter(type = TransactionType.INCOME).apply(rows).map { it.id })
        assertEquals(listOf(2L), TransactionFilter(category = "transport").apply(rows).map { it.id })
        assertEquals(listOf(2L, 3L), TransactionFilter(from = LocalDate.of(2027, 3, 10)).apply(rows).map { it.id })
        assertEquals(listOf(1L, 2L), TransactionFilter(to = LocalDate.of(2027, 3, 10)).apply(rows).map { it.id })
        assertEquals(listOf(2L), TransactionFilter(from = LocalDate.of(2027, 3, 10), to = LocalDate.of(2027, 3, 10)).apply(rows).map { it.id })
        assertTrue(TransactionFilter(query = "zzz").apply(rows).isEmpty())
        assertTrue(TransactionFilter(query = " ").active.not())
    }

    @Test fun importUndoRefusesAfterEditOfImportedRow() {
        // documents the guarantee in ExcelImportService.undo: edited imported rows block Undo
        val db = fresh(); val app = RuntimeEnvironment.getApplication()
        val svc = ExcelImportService(db, app); val repo = FinanceRepository(db); val ed = TransactionEditor(db, app)
        val rows = listOf(listOf("Date","Catégorie","Description","Montant (DH)"), listOf("2027-03-27","Food","Tea","12.50"))
            .map { r -> r.map { com.dailio.core.XlsxCell(it) } }
        val book = com.dailio.core.XlsxBook(listOf(com.dailio.core.XlsxSheet("Dépenses", rows)))
        val cand = com.dailio.core.XlsxImport.candidates(book).first { it.sheet == "Dépenses" }
        val plan = svc.plan(com.dailio.core.XlsxImport.parse(book.sheets.first(), cand.headerRow, cand.columns, com.dailio.core.Currencies.MAD))
        val id = svc.confirm(plan, plan.unknown, com.dailio.core.Currencies.MAD)
        val row = repo.all().single()
        ed.update(row.id, "Tea edited", row.amountMinor, row.type, row.category, row.occurredAt)
        assertThrows(Exception::class.java) { svc.undo(id) }
        assertEquals(1, repo.all().size)
    }
}
