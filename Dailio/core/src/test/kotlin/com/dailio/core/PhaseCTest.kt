package com.dailio.core

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.sql.Connection
import java.sql.DriverManager

class PhaseCTest {
    private fun v3db(): Connection = DriverManager.getConnection("jdbc:sqlite::memory:").also { c ->
        c.createStatement().use { it.execute("PRAGMA foreign_keys=ON") }
        LedgerSchema.LEGACY_V1.forEach { s -> c.createStatement().use { it.execute(s) } }
        LedgerSchema.applyAtomically(c, LedgerSchema.V2)
        LedgerSchema.applyAtomically(c, LedgerSchema.V3)
    }
    private fun Connection.run(sql: String, vararg a: Any?) = prepareStatement(sql).use { st -> a.forEachIndexed { i, v -> st.setObject(i + 1, v) }; st.executeUpdate() }
    private fun Connection.one(sql: String): Long = createStatement().use { s -> s.executeQuery(sql).use { it.next(); it.getLong(1) } }

    @Test fun v3IsAdditiveIdempotentAndNeverMentionsOldTable() {
        LedgerSchema.V3.forEach {
            assertFalse(it.contains("transactions")); assertFalse(it.uppercase().contains("DROP ") || it.uppercase().contains("ALTER "))
        }
        v3db().use { LedgerSchema.applyAtomically(it, LedgerSchema.V3) }
    }

    @Test fun v3KeepsOldRowsIdentical() {
        DriverManager.getConnection("jdbc:sqlite::memory:").use { c ->
            LedgerSchema.LEGACY_V1.forEach { s -> c.createStatement().use { it.execute(s) } }
            for (i in 1..50) c.run("INSERT INTO transactions(description, amount_minor, type, category, occurred_at) VALUES(?,?,?,?,?)", "d$i", i * 137L, if (i % 3 == 0) "INCOME" else "EXPENSE", "Cat $i", 1_700_000_000_000L + i)
            val before = c.one("SELECT COUNT(*)*1000003 + SUM(amount_minor) + SUM(occurred_at) FROM transactions")
            LedgerSchema.applyAtomically(c, LedgerSchema.V2); LedgerSchema.applyAtomically(c, LedgerSchema.V3)
            assertEquals(before, c.one("SELECT COUNT(*)*1000003 + SUM(amount_minor) + SUM(occurred_at) FROM transactions"))
        }
    }

    @Test fun failedV3RollsBack() {
        v3db().use { c ->
            c.createStatement().use { it.execute("DROP TABLE period_cap"); it.execute("DROP TABLE category") }
            assertThrows(Exception::class.java) { LedgerSchema.applyAtomically(c, LedgerSchema.V3 + "NOT SQL") }
            assertEquals(0, c.one("SELECT COUNT(*) FROM sqlite_master WHERE name IN ('category','period_cap')"))
        }
    }

    @Test fun capsOfOneMonthNeverChangeAnotherAndSqlRoundTrips() {
        v3db().use { c ->
            Categories.DEFAULTS.forEach { c.run(LedgerSql.INSERT_CATEGORY, it.id, it.name, it.kind.name, 1) }
            c.run(LedgerSql.INSERT_CATEGORY, "alimentation", "Alimentation", "NORMAL", 1) // duplicate ignored
            assertEquals(9, c.one("SELECT COUNT(*) FROM category"))
            c.run(LedgerSql.UPSERT_CAP, "2026-12", "alimentation", 200000L)
            c.run(LedgerSql.UPSERT_CAP, "2027-01", "alimentation", 200000L)
            c.run(LedgerSql.UPSERT_CAP, "2026-12", "alimentation", 250000L)
            assertEquals(250000L, c.one("SELECT cap_minor FROM period_cap WHERE period_id='2026-12'"))
            assertEquals(200000L, c.one("SELECT cap_minor FROM period_cap WHERE period_id='2027-01'"))
            c.run(LedgerSql.DELETE_CAP, "2026-12", "alimentation")
            assertEquals(1, c.one("SELECT COUNT(*) FROM period_cap"))
            assertThrows(Exception::class.java) { c.run(LedgerSql.UPSERT_CAP, "2026-12", "ghost", 1L) }
            assertThrows(Exception::class.java) { c.run(LedgerSql.UPSERT_CAP, "2026-12", "famille", -1L) }
            c.createStatement().use { it.executeQuery(LedgerSql.SELECT_CATEGORIES).close(); it.executeQuery(LedgerSql.SELECT_CAPS).close() }
        }
    }

    @Test fun resolveMapsByNameIgnoringCaseAndAccentsWithoutRewriting() {
        val k = Categories.DEFAULTS
        assertEquals("sante", Categories.resolve("  SANTE ", k))
        assertEquals("sante", Categories.resolve("Santé", k))
        assertEquals("epargne", Categories.resolve("épargne", k))
        assertNull(Categories.resolve("Café du coin", k))
        assertNull(Categories.resolve("", k))
    }

    @Test fun defaultsAreNineAndFamilyHasNoForcedCap() {
        assertEquals(9, Categories.DEFAULTS.size)
        assertEquals(9, Categories.DEFAULTS.map { it.id }.toSet().size)
        assertEquals(BudgetStatus.NO_CAP, Budget.status(Money(999_999), null))
        val book = CapBook().withCap("2026-12", "alimentation", Money(100000))
        val b2 = book.withCap("2027-01", "alimentation", Money(50000))
        assertEquals(Money(100000), b2.capFor("2026-12", "alimentation"))
        assertNull(b2.capFor("2026-12", "famille"))
        assertEquals(BudgetStatus.ATTENTION, Budget.status(Money(80000), Money(100000)))
        assertEquals(BudgetStatus.OK, Budget.status(Money(79999), Money(100000)))
        assertEquals(BudgetStatus.EXCEEDED, Budget.status(Money(100001), Money(100000)))
    }

    @Test fun defaultNamesAreExactlyTheUsersList() {
        assertEquals(listOf("Alimentation", "Logement", "Transports", "Loisirs", "Santé", "Factures", "Épargne", "Divers", "Famille"),
            Categories.DEFAULTS.map { it.name })
        assertEquals(CategoryKind.FAMILY, Categories.DEFAULTS.single { it.id == "famille" }.kind)
        assertEquals(CategoryKind.SAVINGS, Categories.DEFAULTS.single { it.id == "epargne" }.kind)
        assertNull(Categories.resolve("Autres", Categories.DEFAULTS))
        assertEquals("divers", Categories.resolve("DIVERS", Categories.DEFAULTS))
    }
}
