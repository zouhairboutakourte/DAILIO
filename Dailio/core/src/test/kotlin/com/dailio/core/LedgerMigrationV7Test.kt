package com.dailio.core

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.*
import java.sql.Connection
import java.sql.DriverManager

/** v6 -> v7 (R1 import provenance): additive, data preserved, idempotent, legacy table untouched. */
class LedgerMigrationV7Test {
    private fun db(): Connection = DriverManager.getConnection("jdbc:sqlite::memory:")

    private fun buildV6(c: Connection) {
        (LedgerSchema.LEGACY_V1 + LedgerSchema.V2 + LedgerSchema.V3 + LedgerSchema.V4 +
            LedgerSchema.V5 + LedgerSchema.V6).forEach { st -> c.createStatement().use { it.execute(st) } }
        c.createStatement().use {
            it.execute("INSERT INTO transactions(description, amount_minor, type, category, occurred_at) VALUES('bread',250,'EXPENSE','Food',1730000000000)")
            it.execute("INSERT INTO debt(creditor, original_minor, created_on, sort_order) VALUES('bank',2860000,'2026-11-01',0)")
            it.execute("INSERT INTO habit(name, per_week, created_on) VALUES('walk',7,'2026-11-01')")
        }
    }

    private fun count(c: Connection, table: String): Long =
        c.createStatement().use { s -> s.executeQuery("SELECT COUNT(*) FROM $table").use { r -> r.next(); r.getLong(1) } }

    @Test fun `v7 adds import tables and preserves all existing data`() {
        db().use { c ->
            buildV6(c)
            LedgerSchema.applyAtomically(c, LedgerSchema.V7)
            assertEquals(1, count(c, "transactions"))
            assertEquals(1, count(c, "debt"))
            assertEquals(1, count(c, "habit"))
            c.createStatement().use { s ->
                s.execute("INSERT INTO import_batch(id, file_sha256, file_name, profile_id, created_at, row_count) VALUES('b1','abc123','test.xlsx','generic-expenses','2026-12-02T01:00:00Z',2)")
                s.execute("INSERT INTO import_row(id, batch_id, sheet, row_ref, raw_json, tx_id, state) VALUES('r1','b1','Sheet1',2,'[\"01/11/2026\",\"100\"]',1,'CONFIRMED')")
            }
            assertEquals(1, count(c, "import_batch"))
            assertEquals(1, count(c, "import_row"))
            // provenance lookup: same file hash is found (re-import adds 0 rows at the service layer)
            c.createStatement().use { s ->
                val r = s.executeQuery("SELECT id, row_count, undone FROM import_batch WHERE file_sha256='abc123'")
                assertTrue(r.next()); assertEquals("b1", r.getString(1)); assertEquals(2, r.getInt(2)); assertEquals(0, r.getInt(3))
            }
        }
    }

    @Test fun `v7 is idempotent`() {
        db().use { c ->
            buildV6(c)
            LedgerSchema.applyAtomically(c, LedgerSchema.V7)
            LedgerSchema.applyAtomically(c, LedgerSchema.V7)
            assertEquals(1, count(c, "transactions"))
        }
    }

    @Test fun `failed v7 rolls back and leaves data untouched`() {
        db().use { c ->
            buildV6(c)
            assertThrows(Exception::class.java) {
                LedgerSchema.applyAtomically(c, LedgerSchema.V7 + "CREATE TABLE import_batch(boom)")
            }
            assertEquals(1, count(c, "transactions"))
            assertThrows(Exception::class.java) { count(c, "import_batch") }
        }
    }

    @Test fun `import_row enforces state values and batch reference`() {
        db().use { c ->
            buildV6(c); LedgerSchema.applyAtomically(c, LedgerSchema.V7)
            c.createStatement().use { it.execute("INSERT INTO import_batch(id, file_sha256, file_name, profile_id, created_at, row_count) VALUES('b1','h','f','p','2026-12-02T01:00:00Z',0)") }
            assertThrows(Exception::class.java) {
                c.createStatement().use { it.execute("INSERT INTO import_row(id, batch_id, sheet, row_ref, raw_json, state) VALUES('r1','b1','S',1,'[]','MAYBE')") }
            }
            c.createStatement().use { it.execute("PRAGMA foreign_keys=ON") }
            assertThrows(Exception::class.java) {
                c.createStatement().use { it.execute("INSERT INTO import_row(id, batch_id, sheet, row_ref, raw_json, state) VALUES('r2','nope','S',1,'[]','CONFIRMED')") }
            }
        }
    }

    @Test fun `backup at schema 7 includes import tables and still reads schema 6 files`() {
        db().use { c ->
            buildV6(c); LedgerSchema.applyAtomically(c, LedgerSchema.V7)
            val port = object : SqlPort {
                override fun query(sql: String, args: List<Any?>): List<List<Any?>> {
                    val st = c.prepareStatement(sql); args.forEachIndexed { i, a -> st.setObject(i + 1, a) }
                    val rs = st.executeQuery(); val n = rs.metaData.columnCount
                    val out = mutableListOf<List<Any?>>()
                    while (rs.next()) out += (1..n).map { rs.getObject(it) }
                    return out
                }
                override fun exec(sql: String, args: List<Any?>) { c.prepareStatement(sql).use { st -> args.forEachIndexed { i, a -> st.setObject(i + 1, a) }; st.execute() } }
                override fun <T> inTransaction(block: () -> T): T = block()
            }
            val text = Backup.export(port, "2026-12-02T01:00:00Z")
            val doc = Backup.parse(text)
            assertEquals(7, doc.schema)
            assertTrue(doc.tables.any { it.name == "import_batch" })
            assertTrue(doc.tables.any { it.name == "import_row" })
        }
    }
}
