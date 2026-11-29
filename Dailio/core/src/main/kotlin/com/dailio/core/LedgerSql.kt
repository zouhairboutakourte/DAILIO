package com.dailio.core

/** SQL used by the Android repositories. Kept here so the exact same statements are tested on the JVM. */
object LedgerSql {
    const val INSERT_DEBT = "INSERT INTO debt(creditor, original_minor, created_on, sort_order) VALUES(?,?,?,?)"
    const val INSERT_DEBT_PAYMENT = "INSERT INTO debt_payment(debt_id, amount_minor, paid_on, note) VALUES(?,?,?,?)"
    const val SELECT_DEBTS =
        """SELECT d.id, d.creditor, d.original_minor, COALESCE(SUM(p.amount_minor),0)
           FROM debt d LEFT JOIN debt_payment p ON p.debt_id = d.id
           GROUP BY d.id ORDER BY d.sort_order, d.id"""
    const val SELECT_DEBT_PAYMENTS = "SELECT id, debt_id, amount_minor, paid_on FROM debt_payment ORDER BY paid_on, id"

    const val INSERT_DARET = "INSERT INTO daret(name, monthly_minor, total_months, collect_month_number, first_month, created_on) VALUES(?,?,?,?,?,?)"
    const val INSERT_DARET_PAYMENT = "INSERT INTO daret_payment(daret_id, month, amount_minor, paid_on) VALUES(?,?,?,?)"
    const val SELECT_DARETS = "SELECT id, name, monthly_minor, total_months, collect_month_number, first_month FROM daret ORDER BY id"
    const val SELECT_DARET_PAYMENTS = "SELECT daret_id, month, amount_minor, paid_on FROM daret_payment ORDER BY month, id"

    const val INSERT_GOAL = "INSERT INTO savings_goal(name, target_minor, deadline, is_emergency, created_on) VALUES(?,?,?,?,?)"
    const val INSERT_CONTRIBUTION = "INSERT INTO goal_contribution(goal_id, amount_minor, contributed_on, note) VALUES(?,?,?,?)"
    const val SELECT_GOALS =
        """SELECT g.id, g.name, g.target_minor, g.deadline, g.is_emergency, COALESCE(SUM(c.amount_minor),0)
           FROM savings_goal g LEFT JOIN goal_contribution c ON c.goal_id = g.id GROUP BY g.id ORDER BY g.id"""
    const val SELECT_CONTRIBUTIONS = "SELECT goal_id, amount_minor, contributed_on FROM goal_contribution ORDER BY contributed_on, id"

    const val INSERT_NOTEBOOK = "INSERT INTO notebook(label, opened_on) VALUES(?,?)"
    const val CLOSE_NOTEBOOK = "UPDATE notebook SET closed_on = ? WHERE id = ? AND closed_on IS NULL"
    const val INSERT_NOTEBOOK_ENTRY = "INSERT INTO notebook_entry(notebook_id, entry_date, kind, delta_minor, label) VALUES(?,?,?,?,?)"
    const val SELECT_NOTEBOOKS = "SELECT id, label, closed_on FROM notebook ORDER BY id"
    const val SELECT_NOTEBOOK_ENTRIES = "SELECT notebook_id, entry_date, kind, delta_minor, label FROM notebook_entry ORDER BY notebook_id, entry_date, id"

    const val INSERT_CATEGORY = "INSERT OR IGNORE INTO category(id, name, kind, is_default) VALUES(?,?,?,?)"
    const val SELECT_CATEGORIES = "SELECT id, name, kind FROM category ORDER BY is_default DESC, name"
    const val UPSERT_CAP = "INSERT OR REPLACE INTO period_cap(period_id, category_id, cap_minor) VALUES(?,?,?)"
    const val DELETE_CAP = "DELETE FROM period_cap WHERE period_id = ? AND category_id = ?"
    const val SELECT_CAPS = "SELECT period_id, category_id, cap_minor FROM period_cap"

    const val INSERT_TASK = "INSERT INTO task(title, due_on, created_on) VALUES(?,?,?)"
    const val COMPLETE_TASK = "UPDATE task SET done_on = ? WHERE id = ? AND done_on IS NULL"
    const val SELECT_TASKS = "SELECT id, title, due_on, done_on FROM task ORDER BY (due_on IS NULL), due_on, id"
    const val INSERT_NOTIFICATION_LOG = "INSERT OR IGNORE INTO notification_log(key, sent_at) VALUES(?,?)"
    const val SELECT_NOTIFICATION_LOG = "SELECT key FROM notification_log"

    const val GET_SETTING = "SELECT value FROM setting WHERE key = ?"
    const val PUT_SETTING = "INSERT OR REPLACE INTO setting(key, value) VALUES(?,?)"
}
