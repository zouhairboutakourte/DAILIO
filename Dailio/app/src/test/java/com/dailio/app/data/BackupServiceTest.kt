package com.dailio.app.data

import com.dailio.core.BackupException
import com.dailio.core.Money
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.time.LocalDate

/** Synthetic data only. */
@RunWith(RobolectricTestRunner::class)
class BackupServiceTest {
    private var h: FinanceDatabase? = null
    @After fun tearDown() { h?.close() }
    private fun fresh(): FinanceDatabase { val app = RuntimeEnvironment.getApplication(); app.deleteDatabase(FinanceDatabase.DATABASE_NAME); return FinanceDatabase(app).also { h = it } }

    @Test fun backupOfRealStoresRestoresIntoEmptyAppAndRefusesNonEmpty() {
        val a = fresh(); val repo = FinanceRepository(a); val ledger = LedgerStore(a)
        repo.add("Café é ع", 2500, TransactionType.EXPENSE, "Alimentation", 1_700_000_000_000L)
        repo.add("Salaire", 800000, TransactionType.INCOME, "Revenu", 1_700_000_100_000L)
        ledger.addDebt("Ali", Money(100000), LocalDate.of(2026, 11, 1))
        ledger.putSetting("profile.currency", "EUR")
        val (text, rows) = BackupService.create(a, "2026-11-30T01:00:00")
        assertTrue(rows >= 4)
        assertEquals(rows, BackupService.verify(text).tables.sumOf { it.rows.size })
        // refuses on a non-empty app
        assertThrows(BackupException::class.java) { BackupService.restore(a, text) }
        assertEquals(2, repo.all().size)
        a.close()
        // restores into an empty app and the numbers match
        val b = fresh(); assertEquals(rows, BackupService.restore(b, text))
        val repo2 = FinanceRepository(b)
        assertEquals(listOf(800000L, 2500L), repo2.all().map { it.amountMinor })
        assertEquals("EUR", LedgerStore(b).getSetting("profile.currency"))
        assertEquals(1, LedgerStore(b).debts().size)
        assertEquals(text, BackupService.create(b, "2026-11-30T01:00:00").first)
    }
}
