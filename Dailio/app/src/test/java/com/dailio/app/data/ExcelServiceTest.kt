package com.dailio.app.data

import com.dailio.core.Currencies
import com.dailio.core.UserProfile
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.ByteArrayInputStream
import java.time.LocalDate
import java.util.zip.ZipInputStream

/** Synthetic data only. Builds the report from the real stores (old `transactions` table + new tables). */
@RunWith(RobolectricTestRunner::class)
class ExcelServiceTest {
    private var h: FinanceDatabase? = null
    @After fun tearDown() { h?.close() }
    @Test fun reportFromRealStoresHasAllSheetsAndTheOldRows() {
        val app = RuntimeEnvironment.getApplication(); app.deleteDatabase(FinanceDatabase.DATABASE_NAME)
        val db = FinanceDatabase(app).also { h = it }; val repo = FinanceRepository(db); val ledger = LedgerStore(db)
        val zone = java.time.ZoneId.systemDefault()
        fun at(d: LocalDate) = d.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        repo.add("Café", 2550, TransactionType.EXPENSE, "Alimentation", at(LocalDate.of(2026, 11, 5)))
        repo.add("Salaire", 800000, TransactionType.INCOME, "Revenu", at(LocalDate.of(2026, 11, 1)))
        val profile = UserProfile(currencyCode = "MAD", language = "fr", region = "fr", setupDone = true)
        val (bytes, n) = ExcelService.build(repo.all(), ledger.extraFlows(), ledger.categories(), ledger.capBook(), profile, LocalDate.of(2026, 11, 30))
        assertEquals(2, n)
        val names = ArrayList<String>(); ZipInputStream(ByteArrayInputStream(bytes)).use { z -> var e = z.nextEntry; while (e != null) { names += e.name; e = z.nextEntry } }
        assertTrue(names.contains("xl/worksheets/sheet4.xml")); assertTrue(names.contains("xl/charts/chart1.xml"))
        val sheet4 = ZipInputStream(ByteArrayInputStream(bytes)).use { z -> var e = z.nextEntry; var t = ""; while (e != null) { if (e.name == "xl/worksheets/sheet4.xml") t = String(z.readBytes()); e = z.nextEntry }; t }
        assertTrue(sheet4.contains("25.5") || sheet4.contains("25.50")); assertTrue(sheet4.contains("8000"))
        assertEquals(2, repo.all().size) // read-only
    }
}
