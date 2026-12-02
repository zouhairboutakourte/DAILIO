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

    /**
     * v4 -> v5 (Foundation), additive only. The legacy `transactions` table and every v2..v4 table are untouched.
     * Currency of a row lives in a side table keyed by (source, id); rows without an entry are in the profile's base currency.
     */
    val V5: List<String> = listOf(
        """CREATE TABLE IF NOT EXISTS money_currency(
            source TEXT NOT NULL CHECK(source IN ('transactions','debt','debt_payment','daret','daret_payment','savings_goal','goal_contribution','notebook_entry')),
            row_id INTEGER NOT NULL, currency TEXT NOT NULL, decimals INTEGER NOT NULL CHECK(decimals BETWEEN 0 AND 4),
            PRIMARY KEY(source, row_id))""",
        """CREATE TABLE IF NOT EXISTS fx_rate(
            id INTEGER PRIMARY KEY AUTOINCREMENT, from_code TEXT NOT NULL, to_code TEXT NOT NULL,
            rate TEXT NOT NULL, as_of TEXT NOT NULL, CHECK(from_code <> to_code))""",
        "CREATE INDEX IF NOT EXISTS idx_fx_rate_pair ON fx_rate(from_code, to_code, as_of)",
        """CREATE TABLE IF NOT EXISTS money_conversion(
            source TEXT NOT NULL, row_id INTEGER NOT NULL, original_minor INTEGER NOT NULL, original_currency TEXT NOT NULL,
            converted_minor INTEGER NOT NULL, converted_currency TEXT NOT NULL, rate TEXT NOT NULL, as_of TEXT NOT NULL,
            PRIMARY KEY(source, row_id, converted_currency))""",
        "CREATE TABLE IF NOT EXISTS period_rule(id INTEGER PRIMARY KEY CHECK(id = 1), rule TEXT NOT NULL, label_by TEXT NOT NULL DEFAULT 'START')",
        "CREATE TABLE IF NOT EXISTS period_custom(start_on TEXT PRIMARY KEY)",
        "CREATE TABLE IF NOT EXISTS budget_total(period_id TEXT PRIMARY KEY, cap_minor INTEGER NOT NULL CHECK(cap_minor >= 0))",
        """CREATE TABLE IF NOT EXISTS category_i18n(
            category_id TEXT NOT NULL REFERENCES category(id), lang TEXT NOT NULL, name TEXT NOT NULL,
            PRIMARY KEY(category_id, lang))""",
        "CREATE TABLE IF NOT EXISTS user_vocab(term TEXT PRIMARY KEY, category_id TEXT NOT NULL, learned_on TEXT NOT NULL)",
    )

    /** v5 -> v6 (Planner), additive only. Habits with daily check-ins and calendar events. */
    val V6: List<String> = listOf(
        """CREATE TABLE IF NOT EXISTS habit(
            id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL CHECK(length(trim(name)) > 0),
            per_week INTEGER NOT NULL DEFAULT 7 CHECK(per_week BETWEEN 1 AND 7),
            created_on TEXT NOT NULL, archived_on TEXT)""",
        """CREATE TABLE IF NOT EXISTS habit_log(
            habit_id INTEGER NOT NULL REFERENCES habit(id), day TEXT NOT NULL, PRIMARY KEY(habit_id, day))""",
        """CREATE TABLE IF NOT EXISTS calendar_event(
            id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL CHECK(length(trim(title)) > 0),
            on_date TEXT NOT NULL, repeat TEXT NOT NULL DEFAULT 'NONE' CHECK(repeat IN ('NONE','WEEKLY','MONTHLY','YEARLY')),
            note TEXT NOT NULL DEFAULT '')""",
        "CREATE INDEX IF NOT EXISTS idx_calendar_event_date ON calendar_event(on_date)",
    )

    /**
     * v6 -> v7 (R1 universal import), additive only. Import provenance: every import batch and every row
     * it produced (or rejected). The legacy `transactions` table and every v2..v6 table are untouched.
     */
    val V7: List<String> = listOf(
        """CREATE TABLE IF NOT EXISTS import_batch(
            id TEXT PRIMARY KEY,
            file_sha256 TEXT NOT NULL,
            file_name TEXT NOT NULL,
            profile_id TEXT NOT NULL,
            created_at TEXT NOT NULL,
            row_count INTEGER NOT NULL CHECK(row_count >= 0),
            undone INTEGER NOT NULL DEFAULT 0 CHECK(undone IN (0,1)))""",
        "CREATE INDEX IF NOT EXISTS idx_import_batch_file ON import_batch(file_sha256)",
        """CREATE TABLE IF NOT EXISTS import_row(
            id TEXT PRIMARY KEY,
            batch_id TEXT NOT NULL REFERENCES import_batch(id),
            sheet TEXT NOT NULL,
            row_ref INTEGER NOT NULL,
            raw_json TEXT NOT NULL,
            tx_id INTEGER,
            state TEXT NOT NULL CHECK(state IN ('CONFIRMED','SUGGESTED','AMBIGUOUS','UNKNOWN','REJECTED')))""",
        "CREATE INDEX IF NOT EXISTS idx_import_row_batch ON import_row(batch_id)",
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
