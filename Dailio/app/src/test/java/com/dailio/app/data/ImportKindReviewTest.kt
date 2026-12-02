package com.dailio.app.data

import com.dailio.core.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.time.LocalDate

/**
 * Kind-review fix: UNKNOWN-kind rows ("kind unknown, never defaulted" — the engine never guesses)
 * become writable only through an explicit user assignment (per-row or bulk), then flow through the
 * normal dedupe + confirm path. Mixed files (expenses + salary) must survive: both kinds supported.
 * Synthetic fixtures only; fresh in-app database per test.
 */
@RunWith(RobolectricTestRunner::class)
class ImportKindReviewTest {
    private val ctx = RuntimeEnvironment.getApplication()
    private lateinit var h: FinanceDatabase
    private lateinit var svc: UniversalImportService
    private val mad = Currency("MAD", 2, "DH")

    @Before fun start() {
        ctx.deleteDatabase(FinanceDatabase.DATABASE_NAME)
        h = FinanceDatabase(ctx)
        svc = UniversalImportService(h, ctx)
    }
    @After fun end() { h.close(); ctx.deleteDatabase(FinanceDatabase.DATABASE_NAME) }

    private fun candidate() = SheetCandidate("Sheet1", 0, listOf("Date", "Amount"),
        ImportProfile(schema = ImportProfile.SCHEMA_VERSION, id = "test-fixture", name = "Test fixture"),
        emptyMap(), null, null, 100, ImportState.CONFIRMED, DayOrder.DMY)
    private fun unknownRow(line: Int, centimes: Long, desc: String, cat: String = "Food") =
        UniversalRow(line, ImportState.UNKNOWN, "kind unknown (never defaulted)",
            LocalDate.of(2027, 3, 10), Money(centimes), null, cat, desc, listOf(desc))
    private fun parsed(vararg rows: UniversalRow) = UniversalParsed(candidate(), rows.toList())

    @Test fun unknownRowWithoutOverrideStaysOutAndConfirmRefuses() {
        val p = svc.plan(parsed(unknownRow(2, 1250, "Tea")), mad, PeriodRule.CalendarMonth)
        assertEquals(0, p.fresh.size)
        assertEquals(1, p.needsAttention.size)
        assertThrows(IllegalArgumentException::class.java) {
            svc.confirm(p, "f.xlsx", "sha", p.unknownCategories, emptyMap())
        }
        assertTrue(h.all().isEmpty())
    }

    @Test fun overrideExpenseMakesRowWritableAndConfirmWritesExpense() {
        val p = svc.plan(parsed(unknownRow(2, 1250, "Tea")), mad, PeriodRule.CalendarMonth,
            mapOf(2 to TxKind.EXPENSE))
        assertEquals(1, p.fresh.size)
        assertEquals(0, p.needsAttention.size)
        svc.confirm(p, "f.xlsx", "sha", p.unknownCategories, emptyMap())
        val live = h.all().single()
        assertEquals(TransactionType.EXPENSE, live.type)
        assertEquals(1250L, live.amountMinor)
        assertEquals("Tea", live.description)
    }

    @Test fun overrideIncomeWritesIncome() {
        val p = svc.plan(parsed(unknownRow(5, 800000, "Salary", "Work")), mad, PeriodRule.CalendarMonth,
            mapOf(5 to TxKind.INCOME))
        svc.confirm(p, "f.xlsx", "sha", p.unknownCategories, emptyMap())
        val live = h.all().single()
        assertEquals(TransactionType.INCOME, live.type)
        assertEquals(800000L, live.amountMinor)
    }

    @Test fun mixedFileBulkThenPerRowCorrection() {
        // Bulk: everything expense, then the salary row flipped to income (the user's real file shape).
        val rows = arrayOf(unknownRow(2, 1000, "Bread"), unknownRow(3, 500, "Tea"), unknownRow(4, 900000, "Salary", "Work"))
        val bulk = rows.associate { it.line to TxKind.EXPENSE } + (4 to TxKind.INCOME)
        val p = svc.plan(parsed(*rows), mad, PeriodRule.CalendarMonth, bulk)
        assertEquals(3, p.fresh.size)
        svc.confirm(p, "f.xlsx", "sha", p.unknownCategories, emptyMap())
        val byDesc = h.all().associateBy { it.description }
        assertEquals(TransactionType.EXPENSE, byDesc["Bread"]!!.type)
        assertEquals(TransactionType.EXPENSE, byDesc["Tea"]!!.type)
        assertEquals(TransactionType.INCOME, byDesc["Salary"]!!.type)
    }

    @Test fun overriddenRowsRunThroughTheNormalDedupe() {
        h.insert(FinanceTransaction(description = "Tea", amountMinor = 1250,
            type = TransactionType.EXPENSE, category = "Food",
            occurredAt = LocalDate.of(2027, 3, 10).atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()))
        val p = svc.plan(parsed(unknownRow(2, 1250, "Tea")), mad, PeriodRule.CalendarMonth,
            mapOf(2 to TxKind.EXPENSE))
        assertEquals("already-present row is a duplicate, not a fresh write", 1, p.duplicates)
        assertEquals(0, p.fresh.size)
        assertEquals(1, h.all().size)
    }

    @Test fun overrideOnNonUnknownRowChangesNothing() {
        val ok = UniversalRow(2, ImportState.CONFIRMED, "ok", LocalDate.of(2027, 3, 10),
            Money(1250), TxKind.EXPENSE, "Food", "Tea", listOf("Tea"))
        val p = svc.plan(parsed(ok), mad, PeriodRule.CalendarMonth, mapOf(2 to TxKind.INCOME))
        svc.confirm(p, "f.xlsx", "sha", p.unknownCategories, emptyMap())
        assertEquals("a classified row keeps its engine kind; overrides only fix UNKNOWN",
            TransactionType.EXPENSE, h.all().single().type)
    }
}
