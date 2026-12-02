package com.dailio.core

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.sql.Connection
import java.sql.DriverManager
import java.time.LocalDate
import java.time.YearMonth

class PhaseFTest {
    private val today = LocalDate.parse("2026-12-10")
    private fun d(s: String) = LocalDate.parse(s)
    private fun db(): Connection = DriverManager.getConnection("jdbc:sqlite::memory:").also { c ->
        LedgerSchema.LEGACY_V1.forEach { s -> c.createStatement().use { it.execute(s) } }
        listOf(LedgerSchema.V2, LedgerSchema.V3, LedgerSchema.V4).forEach { LedgerSchema.applyAtomically(c, it) }
    }
    private fun Connection.run(sql: String, vararg a: Any?) = prepareStatement(sql).use { st -> a.forEachIndexed { i, v -> st.setObject(i + 1, v) }; st.executeUpdate() }
    private fun Connection.one(sql: String): Long = createStatement().use { s -> s.executeQuery(sql).use { it.next(); it.getLong(1) } }

    @Test fun v4AdditiveIdempotentKeepsOldRows() {
        LedgerSchema.V4.forEach { assertFalse(it.contains("transactions")); assertFalse(it.uppercase().contains("DROP ") || it.uppercase().contains("ALTER ")) }
        DriverManager.getConnection("jdbc:sqlite::memory:").use { c ->
            LedgerSchema.LEGACY_V1.forEach { s -> c.createStatement().use { it.execute(s) } }
            for (i in 1..30) c.run("INSERT INTO transactions(description, amount_minor, type, category, occurred_at) VALUES(?,?,?,?,?)", "d$i", i * 91L, "EXPENSE", "c", 1_700_000_000_000L + i)
            val q = "SELECT COUNT(*)*1000003 + SUM(amount_minor) + SUM(occurred_at) FROM transactions"
            val before = c.one(q)
            listOf(LedgerSchema.V2, LedgerSchema.V3, LedgerSchema.V4, LedgerSchema.V4).forEach { LedgerSchema.applyAtomically(c, it) }
            assertEquals(before, c.one(q))
        }
    }

    @Test fun failedV4RollsBack() {
        DriverManager.getConnection("jdbc:sqlite::memory:").use { c ->
            assertThrows(Exception::class.java) { LedgerSchema.applyAtomically(c, LedgerSchema.V4 + "NOT SQL") }
            assertEquals(0, c.one("SELECT COUNT(*) FROM sqlite_master WHERE name IN ('task','notification_log')"))
        }
    }

    @Test fun taskSqlRulesHistoryKeptAndCompleteOnce() {
        db().use { c ->
            c.run(LedgerSql.INSERT_TASK, "Payer loyer", "2026-12-10", "2026-12-01")
            c.run(LedgerSql.INSERT_TASK, "Sans date", null, "2026-12-01")
            assertThrows(Exception::class.java) { c.run(LedgerSql.INSERT_TASK, "   ", null, "2026-12-01") }
            assertEquals(1, c.run(LedgerSql.COMPLETE_TASK, "2026-12-10", 1))
            assertEquals(0, c.run(LedgerSql.COMPLETE_TASK, "2026-12-11", 1))      // second completion changes nothing
            assertEquals(2, c.one("SELECT COUNT(*) FROM task"))                     // history kept
            c.run(LedgerSql.INSERT_NOTIFICATION_LOG, "k1", "x"); c.run(LedgerSql.INSERT_NOTIFICATION_LOG, "k1", "y")
            assertEquals(1, c.one("SELECT COUNT(*) FROM notification_log"))
            c.createStatement().use { it.executeQuery(LedgerSql.SELECT_TASKS).close(); it.executeQuery(LedgerSql.SELECT_NOTIFICATION_LOG).close() }
        }
    }

    @Test fun taskStatesAndAgenda() {
        val t = listOf(Task("1", "a", d("2026-12-09")), Task("2", "b", today), Task("3", "c", d("2026-12-20")),
            Task("4", "d"), Task("5", "e", d("2026-12-01"), d("2026-12-02")), Task("6", "f", d("2027-01-03")))
        assertEquals(listOf(TaskState.OVERDUE, TaskState.DUE_TODAY, TaskState.UPCOMING, TaskState.NO_DATE, TaskState.DONE, TaskState.UPCOMING),
            t.map { TaskRules.state(it, today) })
        val ag = TaskRules.agenda(t, YearMonth.of(2026, 12))
        assertEquals(listOf(d("2026-12-01"), d("2026-12-09"), d("2026-12-10"), d("2026-12-20")), ag.keys.toList())
        assertEquals(d("2026-12-02"), TaskRules.complete(t[4], d("2026-12-30")).doneOn)  // first date kept
        assertThrows(IllegalArgumentException::class.java) { Task("x", " ") }
    }

    @Test fun notificationPlanOncePerKeyAndOnlyWhatIsDue() {
        val tasks = listOf(Task("1", "overdue", d("2026-12-01")), Task("2", "today", today), Task("3", "later", d("2026-12-30")),
            Task("4", "done", d("2026-12-01"), d("2026-12-02")), Task("5", "nodate"))
        val daret = Daret("9", "Daret", Money(50000), 6, 2, YearMonth.of(2026, 10), paidMonths = setOf(YearMonth.of(2026, 10), YearMonth.of(2026, 11)))
        val paid = daret.copy(id = "8", paidMonths = daret.paidMonths + YearMonth.of(2026, 12))
        val over = Daret("7", "later daret", Money(1000), 3, 1, YearMonth.of(2027, 3))
        val alert = BudgetAlert(AlertKey("2026-12", "alimentation", BudgetStatus.ATTENTION), Money(80000), Money(100000))
        val first = NotificationPlan.due(today, tasks, listOf(daret, paid, over), listOf(alert), emptySet())
        assertEquals(4, first.size)  // overdue task, today task, unpaid daret, budget alert
        assertTrue(first.none { it.key.contains("task:3") || it.key.contains("task:4") || it.key.contains("task:5") || it.key.contains("daret:8") || it.key.contains("daret:7") })
        val again = NotificationPlan.due(today, tasks, listOf(daret), listOf(alert), first.map { it.key }.toSet())
        assertTrue(again.isEmpty())                                           // never shown twice
        // next day: the task that was due today is now overdue (new key), everything else already sent stays quiet
        assertEquals(listOf("task:2:overdue"), NotificationPlan.due(today.plusDays(1), tasks, emptyList(), emptyList(), first.map { it.key }.toSet()).map { it.key })
    }
}
