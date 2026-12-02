package com.dailio.app.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * Legacy-import undo (pre-R1 `excel.batch.*` payloads in the setting table): an import written by
 * the old APK must still be listable and removable with one tap in vc8, with the exact legacy
 * protection (refuse on later edits). Synthetic fixtures only; fresh in-app database per test.
 */
@RunWith(RobolectricTestRunner::class)
class LegacyImportUndoTest {
    private val ctx = RuntimeEnvironment.getApplication()
    private lateinit var h: FinanceDatabase
    private lateinit var svc: UniversalImportService

    @Before fun start() {
        ctx.deleteDatabase(FinanceDatabase.DATABASE_NAME)
        h = FinanceDatabase(ctx)
        svc = UniversalImportService(h, ctx)
    }
    @After fun end() { h.close(); ctx.deleteDatabase(FinanceDatabase.DATABASE_NAME) }

    /** Writes rows + the exact legacy setting payload, byte-compatible with the old ExcelImportService. */
    private fun seedLegacyBatch(id: String, vararg specs: Pair<String, Long>): List<Long> {
        val ids = specs.map { (desc, amount) ->
            h.insert(FinanceTransaction(description = desc, amountMinor = amount,
                type = TransactionType.EXPENSE, category = "Food", occurredAt = 1760000000000L))
        }
        val rows = JSONArray()
        specs.forEachIndexed { i, (desc, amount) ->
            rows.put(JSONObject().put("id", ids[i]).put("description", desc).put("amount", amount)
                .put("type", "EXPENSE").put("category", "Food").put("at", 1760000000000L))
        }
        LedgerStore(h).putSetting("excel.batch.$id",
            JSONObject().put("rows", rows).put("backup", "$id.json").toString())
        return ids
    }

    private fun settingExists(key: String): Boolean = h.readableDatabase
        .rawQuery("SELECT COUNT(*) FROM setting WHERE key = ?", arrayOf(key))
        .use { it.moveToFirst(); it.getLong(0) > 0 }

    @Test fun legacyBatchAppearsInListSeparatelyFromR1Batches() {
        seedLegacyBatch("legacy-1", "Tea" to 1250L, "Bread" to 800L)
        val legacy = svc.legacyBatches()
        assertEquals(1, legacy.size)
        assertEquals("legacy-1", legacy[0].id)
        assertEquals(2, legacy[0].rowCount)
        assertEquals("legacy-1.json", legacy[0].backupFile)
        assertTrue("R1 batches stay empty for a legacy import", svc.batches().isEmpty())
    }

    @Test fun undoLegacyRemovesExactlyItsRowsAndKeepsLaterWork() {
        val ids = seedLegacyBatch("legacy-2", "Tea" to 1250L, "Bread" to 800L)
        val laterId = h.insert(FinanceTransaction(description = "Later work", amountMinor = 500,
            type = TransactionType.EXPENSE, category = "Food", occurredAt = 1760000100000L))
        val removed = svc.undoLegacy("legacy-2")
        assertEquals(2, removed)
        val remaining = h.all().map { it.id }
        assertFalse(ids[0] in remaining); assertFalse(ids[1] in remaining)
        assertTrue("later manual work is kept", laterId in remaining)
        assertFalse("setting row is dropped", settingExists("excel.batch.legacy-2"))
        assertTrue(svc.legacyBatches().isEmpty())
    }

    @Test fun undoLegacyRefusesAfterEditAndRollsBack() {
        val ids = seedLegacyBatch("legacy-3", "Tea" to 1250L)
        h.update(FinanceTransaction(id = ids[0], description = "Tea", amountMinor = 9999,
            type = TransactionType.EXPENSE, category = "Food", occurredAt = 1760000000000L))
        val err = assertThrows(IllegalStateException::class.java) { svc.undoLegacy("legacy-3") }
        assertTrue(err.message!!.contains("edited"))
        val live = h.all().single { it.id == ids[0] }
        assertEquals("edited row survives the rollback", 9999L, live.amountMinor)
        assertTrue("batch stays listed after a refused undo", settingExists("excel.batch.legacy-3"))
    }

    @Test fun undoLegacySkipsRowTheUserDeletedManually() {
        val ids = seedLegacyBatch("legacy-4", "Tea" to 1250L, "Bread" to 800L)
        h.delete(ids[0])
        val removed = svc.undoLegacy("legacy-4")
        assertEquals("only the still-present row is counted", 1, removed)
        assertTrue(h.all().isEmpty())
        assertFalse(settingExists("excel.batch.legacy-4"))
    }

    @Test fun undoLegacyRefusesUnknownId() {
        assertThrows(IllegalStateException::class.java) { svc.undoLegacy("nope") }
    }
}
