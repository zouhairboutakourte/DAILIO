package com.dailio.core

import java.sql.Connection

/**
 * Schema of the Dailio app database (dailio_finance.db).
 * The old `transactions` table (v1) is NEVER altered or rebuilt: v2 only adds tables.
 * The same strings are executed by Android (SQLiteOpenHelper) and by the JVM tests (JDBC).
 */
object LedgerSchema {
    /** Exact copy of the shipped v1 DDL (c3a98a8). Used by tests to build an old-shaped database. */
    val LEGACY_V1: List<String> = listOf(
        """CREATE TABLE transactions (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                description TEXT NOT NULL,
                amount_minor INTEGER NOT NULL CHECK(amount_minor > 0),
                type TEXT NOT NULL CHECK(type IN ('INCOME', 'EXPENSE')),
                category TEXT NOT NULL,
                occurred_at INTEGER NOT NULL CHECK(occurred_at > 0)
            )""",
        "CREATE INDEX idx_transactions_occurred_at ON transactions(occurred_at)",
        "CREATE INDEX idx_transactions_type_date ON transactions(type, occurred_at)",
    )

    /** v1 -> v2, additive only. Dates in new tables are ISO text (yyyy-MM-dd or yyyy-MM). Money is integer centimes. */
    val V2: List<String> = listOf(
        "CREATE TABLE IF NOT EXISTS setting(key TEXT PRIMARY KEY, value TEXT NOT NULL)",
        """CREATE TABLE IF NOT EXISTS debt(
            id INTEGER PRIMARY KEY AUTOINCREMENT, creditor TEXT NOT NULL,
            original_minor INTEGER NOT NULL CHECK(original_minor > 0),
            created_on TEXT NOT NULL, sort_order INTEGER NOT NULL DEFAULT 0)""",
        """CREATE TABLE IF NOT EXISTS debt_payment(
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            debt_id INTEGER NOT NULL REFERENCES debt(id),
            amount_minor INTEGER NOT NULL CHECK(amount_minor > 0),
            paid_on TEXT NOT NULL, note TEXT NOT NULL DEFAULT '')""",
        "CREATE INDEX IF NOT EXISTS idx_debt_payment_debt ON debt_payment(debt_id)",
        """CREATE TABLE IF NOT EXISTS daret(
            id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL,
            monthly_minor INTEGER NOT NULL CHECK(monthly_minor > 0),
            total_months INTEGER NOT NULL CHECK(total_months > 0),
            collect_month_number INTEGER NOT NULL CHECK(collect_month_number > 0),
            first_month TEXT NOT NULL, created_on TEXT NOT NULL,
            CHECK(collect_month_number <= total_months))""",
        """CREATE TABLE IF NOT EXISTS daret_payment(
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            daret_id INTEGER NOT NULL REFERENCES daret(id),
            month TEXT NOT NULL, amount_minor INTEGER NOT NULL CHECK(amount_minor > 0),
            paid_on TEXT NOT NULL, UNIQUE(daret_id, month))""",
        """CREATE TABLE IF NOT EXISTS savings_goal(
            id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL,
            target_minor INTEGER NOT NULL CHECK(target_minor > 0),
            deadline TEXT, is_emergency INTEGER NOT NULL DEFAULT 0 CHECK(is_emergency IN (0,1)),
            created_on TEXT NOT NULL)""",
        """CREATE TABLE IF NOT EXISTS goal_contribution(
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            goal_id INTEGER NOT NULL REFERENCES savings_goal(id),
            amount_minor INTEGER NOT NULL CHECK(amount_minor > 0),
            contributed_on TEXT NOT NULL, note TEXT NOT NULL DEFAULT '')""",
        "CREATE INDEX IF NOT EXISTS idx_goal_contribution_goal ON goal_contribution(goal_id)",
        """CREATE TABLE IF NOT EXISTS notebook(
            id INTEGER PRIMARY KEY AUTOINCREMENT, label TEXT NOT NULL,
            opened_on TEXT NOT NULL, closed_on TEXT)""",
        """CREATE TABLE IF NOT EXISTS notebook_entry(
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            notebook_id INTEGER NOT NULL REFERENCES notebook(id),
            entry_date TEXT NOT NULL,
            kind TEXT NOT NULL CHECK(kind IN ('CHARGE','PAYMENT','ADJUSTMENT')),
            delta_minor INTEGER NOT NULL CHECK(delta_minor <> 0),
            label TEXT NOT NULL DEFAULT '')""",
        "CREATE INDEX IF NOT EXISTS idx_notebook_entry_nb ON notebook_entry(notebook_id)",
    )

    /** v2 -> v3, additive only. Categories and independent monthly caps. No data is seeded here. */
    val V3: List<String> = listOf(
        """CREATE TABLE IF NOT EXISTS category(
            id TEXT PRIMARY KEY, name TEXT NOT NULL COLLATE NOCASE UNIQUE,
            kind TEXT NOT NULL DEFAULT 'NORMAL' CHECK(kind IN ('NORMAL','SAVINGS','FAMILY')),
            is_default INTEGER NOT NULL DEFAULT 0 CHECK(is_default IN (0,1)))""",
        """CREATE TABLE IF NOT EXISTS period_cap(
            period_id TEXT NOT NULL, category_id TEXT NOT NULL REFERENCES category(id),
            cap_minor INTEGER NOT NULL CHECK(cap_minor >= 0),
            PRIMARY KEY(period_id, category_id))""",
    )

    /** v3 -> v4, additive only. Tasks and a once-only notification log. */
    val V4: List<String> = listOf(
        """CREATE TABLE IF NOT EXISTS task(
            id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL CHECK(length(trim(title)) > 0),
            due_on TEXT, done_on TEXT, created_on TEXT NOT NULL)""",
        "CREATE INDEX IF NOT EXISTS idx_task_due ON task(due_on)",
        "CREATE TABLE IF NOT EXISTS notification_log(key TEXT PRIMARY KEY, sent_at TEXT NOT NULL)",
    )

    /** Applies [statements] atomically on a JDBC connection (tests). Android's helper gives the same all-or-nothing behaviour. */
    fun applyAtomically(c: Connection, statements: List<String>) {
        val auto = c.autoCommit
        c.autoCommit = false
        try {
            c.createStatement().use { s -> statements.forEach { s.execute(it) } }
            c.commit()
        } catch (e: Exception) { c.rollback(); throw e } finally { c.autoCommit = auto }
    }
}
