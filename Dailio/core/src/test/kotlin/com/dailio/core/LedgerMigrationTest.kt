package com.dailio.core

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.util.Random

class LedgerMigrationTest {
    private fun oldShapedDb(c: Connection, rows: Int = 500, seed: Long = 7) {
        c.createStatement().use { s -> LedgerSchema.LEGACY_V1.forEach { s.execute(it) }; s.execute("PRAGMA user_version=1") }
        val r = Random(seed)
        val cats = listOf("Food", "Housing", "Transport", "Work", "épicerie", "كراء", "  odd  cat ")
        c.prepareStatement("INSERT INTO transactions(description, amount_minor, type, category, occurred_at) VALUES(?,?,?,?,?)").use { p ->
            repeat(rows) { i ->
                p.setString(1, "tx $i \"q\" ,; ${if (i % 7 == 0) "قهوة" else "x"}")
                p.setLong(2, when (i % 50) { 0 -> 999_999_999_999_99L; 1 -> 1L; else -> 1L + r.nextInt(2_000_000) })
                p.setString(3, if (r.nextInt(5) == 0) "INCOME" else "EXPENSE")
                p.setString(4, cats[r.nextInt(cats.size)])
                p.setLong(5, 1_600_000_000_000L + r.nextInt(1_000_000_000))
                p.addBatch()
            }
            p.executeBatch()
        }
    }

    private class Snapshot(val rows: List<String>, val count: Int, val sums: Map<String, Long>, val ddl: List<String>, val version: Int)

    private fun snap(c: Connection): Snapshot {
        val rows = mutableListOf<String>()
        c.createStatement().use { s -> s.executeQuery("SELECT id, description, amount_minor, type, category, occurred_at FROM transactions ORDER BY id").use { rs ->
            while (rs.next()) rows += (1..6).joinToString("|") { rs.getString(it) }
        } }
        val sums = linkedMapOf<String, Long>()
        c.createStatement().use { s -> s.executeQuery("SELECT type, SUM(amount_minor) FROM transactions GROUP BY type ORDER BY type").use { rs ->
            while (rs.next()) sums[rs.getString(1)] = rs.getLong(2)
        } }
        val ddl = mutableListOf<String>()
        c.createStatement().use { s -> s.executeQuery("SELECT sql FROM sqlite_master WHERE tbl_name='transactions' ORDER BY name").use { rs ->
            while (rs.next()) ddl += rs.getString(1) ?: ""
        } }
        return Snapshot(rows, rows.size, sums, ddl, Migrator.version(c))
    }

    private fun assertSameOldData(a: Snapshot, b: Snapshot) {
        assertEquals(a.count, b.count)               // same number of transactions
        assertEquals(a.rows, b.rows)                 // same ids, descriptions, amounts, types, categories, dates
        assertEquals(a.sums, b.sums)                 // same totals
        assertEquals(a.ddl, b.ddl)                   // old table and its indexes are byte-identical
    }

    @Test fun upgradeKeepsOldDataIdentical() {
        DriverManager.getConnection("jdbc:sqlite::memory:").use { c ->
            oldShapedDb(c)
            val before = snap(c)
            assertEquals(500, before.count)
            LedgerSchema.applyAtomically(c, LedgerSchema.V2)
            assertSameOldData(before, snap(c))
            val tables = mutableSetOf<String>()
            c.createStatement().use { s -> s.executeQuery("SELECT name FROM sqlite_master WHERE type='table'").use { while (it.next()) tables += it.getString(1) } }
            assertTrue(tables.containsAll(listOf("transactions", "debt", "debt_payment", "daret", "daret_payment", "savings_goal", "goal_contribution", "notebook", "notebook_entry", "setting")))
        }
    }

    @Test fun v2NeverMentionsTheOldTable() {
        LedgerSchema.V2.forEach { assertFalse(it.contains("transactions"), it) }
        LedgerSchema.V2.forEach { assertFalse(it.uppercase().contains("DROP ") || it.uppercase().contains("ALTER "), it) }
    }

    @Test fun v2IsIdempotent() {
        DriverManager.getConnection("jdbc:sqlite::memory:").use { c ->
            oldShapedDb(c, 20); val before = snap(c)
            LedgerSchema.applyAtomically(c, LedgerSchema.V2)
            LedgerSchema.applyAtomically(c, LedgerSchema.V2)
            assertSameOldData(before, snap(c))
        }
    }

    @Test fun failedMigrationLeavesOriginalDatabaseUntouched() {
        val f = File.createTempFile("dailio", ".db"); f.deleteOnExit()
        DriverManager.getConnection("jdbc:sqlite:${f.path}").use { c ->
            oldShapedDb(c)
            val before = snap(c)
            val backup = File(f.path + ".bak-v1"); f.copyTo(backup, overwrite = true); backup.deleteOnExit()
            val broken = LedgerSchema.V2 + "THIS IS NOT SQL"
            assertThrows(Exception::class.java) { LedgerSchema.applyAtomically(c, broken) }
            assertSameOldData(before, snap(c))
            val newTables = mutableListOf<String>()
            c.createStatement().use { s -> s.executeQuery("SELECT name FROM sqlite_master WHERE name IN ('debt','daret','notebook')").use { while (it.next()) newTables += it.getString(1) } }
            assertTrue(newTables.isEmpty(), "rolled back: no half-created tables")
            // a retry with the good migration then works
            LedgerSchema.applyAtomically(c, LedgerSchema.V2)
            assertSameOldData(before, snap(c))
            // the pre-migration backup file is itself a valid, identical v1 database
            DriverManager.getConnection("jdbc:sqlite:${backup.path}").use { b -> assertSameOldData(before, snap(b)) }
        }
    }

    @Test fun backupCopyOpensAndMatches() {
        val f = File.createTempFile("dailio2", ".db"); f.deleteOnExit()
        DriverManager.getConnection("jdbc:sqlite:${f.path}").use { c -> oldShapedDb(c, 50) }
        val b = File(f.path + ".bak"); f.copyTo(b, overwrite = true); b.deleteOnExit()
        var s1: Snapshot? = null; var s2: Snapshot? = null
        DriverManager.getConnection("jdbc:sqlite:${f.path}").use { s1 = snap(it) }
        DriverManager.getConnection("jdbc:sqlite:${b.path}").use { s2 = snap(it) }
        assertSameOldData(s1!!, s2!!)
    }
}

class LedgerSqlTest {
    private fun db(): Connection = DriverManager.getConnection("jdbc:sqlite::memory:").also { c ->
        c.createStatement().use { it.execute("PRAGMA foreign_keys=ON") }
        c.createStatement().use { s -> LedgerSchema.LEGACY_V1.forEach { s.execute(it) } }
        LedgerSchema.applyAtomically(c, LedgerSchema.V2)
    }
    private fun Connection.exec(sql: String, vararg a: Any?): Long {
        prepareStatement(sql, java.sql.Statement.RETURN_GENERATED_KEYS).use { p ->
            a.forEachIndexed { i, v -> when (v) { is Long -> p.setLong(i + 1, v); is Int -> p.setLong(i + 1, v.toLong()); null -> p.setObject(i + 1, null); else -> p.setString(i + 1, v.toString()) } }
            p.executeUpdate(); return p.generatedKeys.use { if (it.next()) it.getLong(1) else -1 }
        }
    }

    @Test fun debtRemainingFromPayments() {
        db().use { c ->
            val a = c.exec(LedgerSql.INSERT_DEBT, "Nacer", 150000L, "2026-11-01", 0)
            c.exec(LedgerSql.INSERT_DEBT, "Hmed", 80000L, "2026-11-01", 1)
            c.exec(LedgerSql.INSERT_DEBT_PAYMENT, a, 50000L, "2026-11-28", "")
            c.createStatement().use { s -> s.executeQuery(LedgerSql.SELECT_DEBTS).use { rs ->
                assertTrue(rs.next()); assertEquals(100000L, rs.getLong(3) - rs.getLong(4))
                assertTrue(rs.next()); assertEquals(80000L, rs.getLong(3) - rs.getLong(4))
            } }
        }
    }
    @Test fun constraintsRejectBadRows() {
        db().use { c ->
            assertThrows(Exception::class.java) { c.exec(LedgerSql.INSERT_DEBT, "x", 0L, "2026-11-01", 0) }
            assertThrows(Exception::class.java) { c.exec(LedgerSql.INSERT_DEBT_PAYMENT, 999L, 100L, "2026-11-01", "") }   // FK
            assertThrows(Exception::class.java) { c.exec(LedgerSql.INSERT_DARET, "d", 300000L, 10, 11, "2026-09", "2026-09-01") }  // collect > total
            val d = c.exec(LedgerSql.INSERT_DARET, "d", 300000L, 10, 4, "2026-09", "2026-09-01")
            c.exec(LedgerSql.INSERT_DARET_PAYMENT, d, "2026-09", 300000L, "2026-09-27")
            assertThrows(Exception::class.java) { c.exec(LedgerSql.INSERT_DARET_PAYMENT, d, "2026-09", 300000L, "2026-09-28") }  // same month twice
            val nb = c.exec(LedgerSql.INSERT_NOTEBOOK, "carnet", "2026-11-01")
            assertThrows(Exception::class.java) { c.exec(LedgerSql.INSERT_NOTEBOOK_ENTRY, nb, "2026-11-02", "CHARGE", 0L, "") }
            assertThrows(Exception::class.java) { c.exec(LedgerSql.INSERT_NOTEBOOK_ENTRY, nb, "2026-11-02", "BOGUS", 5L, "") }
        }
    }
    @Test fun goalsSumContributionsAndKeepEmergencyFlag() {
        db().use { c ->
            val g = c.exec(LedgerSql.INSERT_GOAL, "Emergency", 500000L, null, 1, "2026-11-01")
            c.exec(LedgerSql.INSERT_CONTRIBUTION, g, 100000L, "2026-11-10", "")
            c.exec(LedgerSql.INSERT_CONTRIBUTION, g, 25050L, "2026-11-20", "")
            c.createStatement().use { s -> s.executeQuery(LedgerSql.SELECT_GOALS).use { rs ->
                assertTrue(rs.next()); assertEquals(1, rs.getInt(5)); assertEquals(125050L, rs.getLong(6)); assertNull(rs.getString(4))
            } }
        }
    }
    @Test fun everySelectRunsAndCloseOnlyOnce() {
        db().use { c ->
            listOf(LedgerSql.SELECT_DEBTS, LedgerSql.SELECT_DEBT_PAYMENTS, LedgerSql.SELECT_DARETS, LedgerSql.SELECT_DARET_PAYMENTS,
                LedgerSql.SELECT_GOALS, LedgerSql.SELECT_CONTRIBUTIONS, LedgerSql.SELECT_NOTEBOOKS, LedgerSql.SELECT_NOTEBOOK_ENTRIES)
                .forEach { q -> c.createStatement().use { it.executeQuery(q).close() } }
            val nb = c.exec(LedgerSql.INSERT_NOTEBOOK, "n", "2026-11-01")
            c.prepareStatement(LedgerSql.CLOSE_NOTEBOOK).use { it.setString(1, "2026-11-30"); it.setLong(2, nb); assertEquals(1, it.executeUpdate()) }
            c.prepareStatement(LedgerSql.CLOSE_NOTEBOOK).use { it.setString(1, "2026-12-30"); it.setLong(2, nb); assertEquals(0, it.executeUpdate()) }
        }
    }
}
