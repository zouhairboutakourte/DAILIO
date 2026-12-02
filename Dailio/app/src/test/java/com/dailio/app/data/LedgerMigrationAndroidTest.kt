package com.dailio.app.data

import android.database.sqlite.SQLiteDatabase
import com.dailio.core.LedgerSchema
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

/** Runs only in CI (Robolectric). Proves the real Android helper migrates an old-shaped database safely. */
@RunWith(RobolectricTestRunner::class)
class LedgerMigrationAndroidTest {
    private fun rowsOf(path: String): List<String> =
        SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery("SELECT id, description, amount_minor, type, category, occurred_at FROM transactions ORDER BY id", null).use { c ->
                buildList { while (c.moveToNext()) add((0..5).joinToString("|") { c.getString(it) }) }
            }
        }

    @Test fun oldV1DatabaseUpgradesWithBackupAndIdenticalData() {
        val app = RuntimeEnvironment.getApplication()
        app.deleteDatabase(FinanceDatabase.DATABASE_NAME)
        val file = app.getDatabasePath(FinanceDatabase.DATABASE_NAME)
        file.parentFile!!.mkdirs()
        val old = SQLiteDatabase.openOrCreateDatabase(file, null)
        LedgerSchema.LEGACY_V1.forEach { old.execSQL(it) }
        repeat(120) { i ->
            old.execSQL("INSERT INTO transactions(description, amount_minor, type, category, occurred_at) VALUES(?,?,?,?,?)",
                arrayOf("tx $i", 100L + i * 37, if (i % 5 == 0) "INCOME" else "EXPENSE", "cat${i % 4}", 1_700_000_000_000L + i * 86_400_000L))
        }
        old.version = 1
        old.close()
        val before = rowsOf(file.path)

        val db = FinanceDatabase(app)
        val migrated = db.writableDatabase
        assertEquals("DB version after upgrade from v1 (current schema version)", 6, migrated.version)
        migrated.close()
        db.close()

        val backup = File(file.parentFile, FinanceDatabase.DATABASE_NAME + ".bak-v1")
        assertTrue("backup must exist", backup.exists())
        assertEquals("backup is the old data", before, rowsOf(backup.path))
        assertEquals("old rows identical after upgrade", before, rowsOf(file.path))
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use {
            it.rawQuery("SELECT name FROM sqlite_master WHERE name IN ('debt','daret','savings_goal','notebook')", null).use { c -> assertEquals(4, c.count) }
            it.rawQuery("SELECT name FROM sqlite_master WHERE name IN ('category','period_cap','task','notification_log')", null).use { c -> assertEquals(4, c.count) }
            it.rawQuery("SELECT name FROM sqlite_master WHERE name IN ('money_currency','fx_rate','money_conversion','period_rule','period_custom','budget_total','category_i18n','user_vocab')", null).use { c -> assertEquals(8, c.count) }
        }
    }

    @Test fun freshInstallHasAllTablesAndNoBackup() {
        val app = RuntimeEnvironment.getApplication()
        app.deleteDatabase(FinanceDatabase.DATABASE_NAME)
        val db = FinanceDatabase(app)
        assertEquals("fresh install is created at the current schema version", 6, db.writableDatabase.version)
        db.writableDatabase.rawQuery("SELECT name FROM sqlite_master WHERE name IN ('debt','category','period_cap','task','notification_log')", null).use { c -> assertEquals(5, c.count) }
        db.close()
        assertFalse(File(app.getDatabasePath(FinanceDatabase.DATABASE_NAME).parentFile, FinanceDatabase.DATABASE_NAME + ".bak-v1").exists())
    }
}
