package com.dailio.app.data

import android.database.sqlite.SQLiteDatabase
import com.dailio.core.BudgetMode
import com.dailio.core.LedgerSchema
import com.dailio.core.PeriodRule
import com.dailio.core.UserProfile
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Runs only in CI (Robolectric). Synthetic databases only. */
@RunWith(RobolectricTestRunner::class)
class ProfileStoreTest {
    private var helper: FinanceDatabase? = null
    @After fun tearDown() { helper?.close() }

    private fun fresh(): LedgerStore {
        val app = RuntimeEnvironment.getApplication()
        app.deleteDatabase(FinanceDatabase.DATABASE_NAME)
        helper = FinanceDatabase(app); return LedgerStore(helper!!)
    }

    @Test fun newInstallIsNeutralWithNoBudget() {
        val p = fresh().profile()
        assertEquals(UserProfile(), p)
        assertEquals(BudgetMode.NONE, p.budgetMode); assertFalse(p.setupDone)
    }

    @Test fun profileSurvivesRestart() {
        val s = fresh()
        val mine = UserProfile(language = "es", region = "es-MX", currencyCode = "MXN", period = PeriodRule.Weekly(java.time.DayOfWeek.SUNDAY), budgetMode = BudgetMode.TOTAL, setupDone = true)
        s.saveProfile(mine)
        helper!!.close()
        val again = LedgerStore(FinanceDatabase(RuntimeEnvironment.getApplication()).also { helper = it })
        assertEquals(mine, again.profile())
    }

    @Test fun existingV4InstallKeepsOldBehaviorAfterUpgrade() {
        val app = RuntimeEnvironment.getApplication()
        app.deleteDatabase(FinanceDatabase.DATABASE_NAME)
        val file = app.getDatabasePath(FinanceDatabase.DATABASE_NAME); file.parentFile!!.mkdirs()
        val old = SQLiteDatabase.openOrCreateDatabase(file, null)
        LedgerSchema.LEGACY_V1.forEach { old.execSQL(it) }
        LedgerSchema.V2.forEach { old.execSQL(it) }; LedgerSchema.V3.forEach { old.execSQL(it) }; LedgerSchema.V4.forEach { old.execSQL(it) }
        old.execSQL("INSERT INTO setting(key,value) VALUES('salary_day','25')")
        old.execSQL("INSERT INTO transactions(description, amount_minor, type, category, occurred_at) VALUES('x', 1000, 'EXPENSE', 'Alimentation', 1700000000000)")
        old.version = 4; old.close()
        helper = FinanceDatabase(app)
        val s = LedgerStore(helper!!)
        val p = s.profile()
        assertEquals("MAD", p.currencyCode); assertEquals(PeriodRule.MonthlyFromDay(25), p.period); assertTrue(p.setupDone)
        assertEquals(6, helper!!.writableDatabase.version)
        assertTrue(java.io.File(file.parentFile, FinanceDatabase.DATABASE_NAME + ".bak-v4").exists())
        helper!!.writableDatabase.rawQuery("SELECT amount_minor FROM transactions", null).use { c -> assertEquals(1, c.count); c.moveToFirst(); assertEquals(1000L, c.getLong(0)) }
    }
}
