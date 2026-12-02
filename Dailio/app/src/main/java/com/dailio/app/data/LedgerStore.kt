package com.dailio.app.data

import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteStatement
import com.dailio.core.CapBook
import com.dailio.core.CapKey
import com.dailio.core.Categories
import com.dailio.core.Category
import com.dailio.core.CategoryKind
import com.dailio.core.Daret
import com.dailio.core.Debt
import com.dailio.core.LedgerSql
import com.dailio.core.Money
import com.dailio.core.Notebook
import com.dailio.core.NotebookEntry
import com.dailio.core.NotebookEntryKind
import com.dailio.core.SavingsGoal
import com.dailio.core.Tx
import com.dailio.core.TxKind
import java.time.LocalDate
import java.time.YearMonth

/**
 * Debts, daret, savings goals and credit notebook. Own tables (v2); the old `transactions` table is never touched.
 * All rules (no overpayment, one daret payment per month, notebook balance) come from the shared core.
 */
class LedgerStore(private val helper: FinanceDatabase) {
    private val db: SQLiteDatabase get() = helper.writableDatabase

    private fun insert(sql: String, vararg args: Any?): Long =
        db.compileStatement(sql).use { st -> bind(st, args); st.executeInsert() }

    private fun bind(st: SQLiteStatement, args: Array<out Any?>) {
        args.forEachIndexed { i, v ->
            val idx = i + 1
            when (v) {
                null -> st.bindNull(idx)
                is Long -> st.bindLong(idx, v)
                is Int -> st.bindLong(idx, v.toLong())
                else -> st.bindString(idx, v.toString())
            }
        }
    }

    private inline fun <T> inTransaction(block: () -> T): T {
        db.beginTransaction()
        try { val r = block(); db.setTransactionSuccessful(); return r } finally { db.endTransaction() }
    }

    // ---- Debts
    fun addDebt(creditor: String, original: Money, createdOn: LocalDate, sortOrder: Int = 0): Long {
        require(creditor.isNotBlank() && original.isPositive)
        return insert(LedgerSql.INSERT_DEBT, creditor.trim(), original.centimes, createdOn.toString(), sortOrder)
    }

    fun debts(): List<Debt> = db.rawQuery(LedgerSql.SELECT_DEBTS, null).use { c ->
        buildList { while (c.moveToNext()) add(Debt(c.getLong(0).toString(), c.getString(1), Money(c.getLong(2) - c.getLong(3)))) }
    }

    /** Rejects a payment bigger than what is still owed. */
    fun payDebt(debtId: Long, amount: Money, paidOn: LocalDate, note: String = ""): Long = inTransaction {
        require(amount.isPositive) { "amount must be positive" }
        val owed = debts().firstOrNull { it.id == debtId.toString() } ?: throw IllegalArgumentException("unknown debt")
        require(amount <= owed.remaining) { "payment is bigger than the remaining debt" }
        insert(LedgerSql.INSERT_DEBT_PAYMENT, debtId, amount.centimes, paidOn.toString(), note)
    }

    fun debtPaymentsAsTx(): List<Tx> = db.rawQuery(LedgerSql.SELECT_DEBT_PAYMENTS, null).use { c ->
        buildList { while (c.moveToNext()) add(Tx("debt-${c.getLong(0)}", LocalDate.parse(c.getString(3)), Money(c.getLong(2)), TxKind.DEBT_PAYMENT, description = "debt ${c.getLong(1)}")) }
    }

    // ---- Daret (savings, never an expense)
    fun addDaret(name: String, monthly: Money, totalMonths: Int, collectMonthNumber: Int, firstMonth: YearMonth, createdOn: LocalDate): Long {
        Daret("check", name, monthly, totalMonths, collectMonthNumber, firstMonth)   // validates with the core rules
        return insert(LedgerSql.INSERT_DARET, name.trim(), monthly.centimes, totalMonths, collectMonthNumber, firstMonth.toString(), createdOn.toString())
    }

    fun markDaretPaid(daretId: Long, month: YearMonth, paidOn: LocalDate): Long = inTransaction {
        val d = darets().firstOrNull { it.id == daretId.toString() } ?: throw IllegalArgumentException("unknown daret")
        d.markPaid(month)                                   // month must be inside the daret
        require(month !in d.paidMonths) { "this month is already paid" }
        insert(LedgerSql.INSERT_DARET_PAYMENT, daretId, month.toString(), d.monthlyAmount.centimes, paidOn.toString())
    }

    fun darets(): List<Daret> {
        val paid = HashMap<Long, MutableSet<YearMonth>>()
        db.rawQuery(LedgerSql.SELECT_DARET_PAYMENTS, null).use { c ->
            while (c.moveToNext()) paid.getOrPut(c.getLong(0)) { mutableSetOf() }.add(YearMonth.parse(c.getString(1)))
        }
        return db.rawQuery(LedgerSql.SELECT_DARETS, null).use { c ->
            buildList { while (c.moveToNext()) add(Daret(c.getLong(0).toString(), c.getString(1), Money(c.getLong(2)), c.getInt(3), c.getInt(4), YearMonth.parse(c.getString(5)), paid[c.getLong(0)] ?: emptySet())) }
        }
    }

    fun daretPaymentsAsTx(): List<Tx> = db.rawQuery(LedgerSql.SELECT_DARET_PAYMENTS, null).use { c ->
        buildList { while (c.moveToNext()) add(Tx("daret-${c.getLong(0)}-${c.getString(1)}", LocalDate.parse(c.getString(3)), Money(c.getLong(2)), TxKind.SAVING, description = "daret")) }
    }

    // ---- Savings goals
    fun addGoal(name: String, target: Money, deadline: LocalDate?, isEmergency: Boolean, createdOn: LocalDate): Long {
        SavingsGoal("check", name, target)
        return insert(LedgerSql.INSERT_GOAL, name.trim(), target.centimes, deadline?.toString(), if (isEmergency) 1 else 0, createdOn.toString())
    }

    fun contribute(goalId: Long, amount: Money, on: LocalDate, note: String = ""): Long {
        require(amount.isPositive)
        return insert(LedgerSql.INSERT_CONTRIBUTION, goalId, amount.centimes, on.toString(), note)
    }

    fun goals(): List<SavingsGoal> = db.rawQuery(LedgerSql.SELECT_GOALS, null).use { c ->
        buildList { while (c.moveToNext()) add(SavingsGoal(c.getLong(0).toString(), c.getString(1), Money(c.getLong(2)), Money(c.getLong(5)), c.getString(3)?.let { LocalDate.parse(it) }, c.getInt(4) == 1)) }
    }

    fun contributionsAsTx(): List<Tx> = db.rawQuery(LedgerSql.SELECT_CONTRIBUTIONS, null).use { c ->
        var n = 0
        buildList { while (c.moveToNext()) add(Tx("goal-${c.getLong(0)}-${n++}", LocalDate.parse(c.getString(2)), Money(c.getLong(1)), TxKind.SAVING, description = "goal")) }
    }

    // ---- Credit notebook
    fun openNotebook(label: String, openedOn: LocalDate): Long = insert(LedgerSql.INSERT_NOTEBOOK, label.trim(), openedOn.toString())

    fun notebooks(): List<Notebook> {
        val entries = HashMap<Long, MutableList<NotebookEntry>>()
        db.rawQuery(LedgerSql.SELECT_NOTEBOOK_ENTRIES, null).use { c ->
            while (c.moveToNext()) entries.getOrPut(c.getLong(0)) { mutableListOf() }.add(
                NotebookEntry(LocalDate.parse(c.getString(1)), NotebookEntryKind.valueOf(c.getString(2)), Money(c.getLong(3)), c.getString(4)))
        }
        return db.rawQuery(LedgerSql.SELECT_NOTEBOOKS, null).use { c ->
            buildList { while (c.moveToNext()) add(Notebook(c.getLong(0).toString(), entries[c.getLong(0)] ?: emptyList(), c.getString(2)?.let { LocalDate.parse(it) })) }
        }
    }

    private fun notebook(id: Long) = notebooks().firstOrNull { it.id == id.toString() } ?: throw IllegalArgumentException("unknown notebook")

    private fun append(id: Long, updated: Notebook) {
        val e = updated.entries.last()
        insert(LedgerSql.INSERT_NOTEBOOK_ENTRY, id, e.date.toString(), e.kind.name, e.delta.centimes, e.label)
    }

    fun charge(id: Long, date: LocalDate, amount: Money, label: String = "") = inTransaction { append(id, notebook(id).charge(date, amount, label)) }
    fun payNotebook(id: Long, date: LocalDate, amount: Money, label: String = "") = inTransaction { append(id, notebook(id).pay(date, amount, label)) }
    fun adjustNotebook(id: Long, date: LocalDate, delta: Money, label: String) = inTransaction { append(id, notebook(id).adjust(date, delta, label)) }
    fun closeNotebook(id: Long, date: LocalDate) = inTransaction {
        notebook(id).close(date)                               // only at zero balance
        db.compileStatement(LedgerSql.CLOSE_NOTEBOOK).use { st -> st.bindString(1, date.toString()); st.bindLong(2, id); st.executeUpdateDelete() }
    }

    fun notebookPaymentsAsTx(): List<Tx> = notebooks().flatMap { nb ->
        nb.entries.filter { it.kind == NotebookEntryKind.PAYMENT }.mapIndexed { i, e ->
            Tx("carnet-${nb.id}-$i", e.date, -e.delta, TxKind.CREDIT_PAYMENT, description = e.label)
        }
    }

    /** All non-income/expense flows as core transactions. Merged with old rows only through CoreBridge.combine. */
    fun extraFlows(): List<Tx> = debtPaymentsAsTx() + daretPaymentsAsTx() + contributionsAsTx() + notebookPaymentsAsTx()

    // ---- Phase C: categories and independent monthly caps (tables category, period_cap) ----

    /** Only when the user asks. Existing ids are kept (INSERT OR IGNORE), nothing is overwritten. */
    fun addDefaultCategories() = inTransaction {
        Categories.DEFAULTS.forEach { insert(LedgerSql.INSERT_CATEGORY, it.id, it.name, it.kind.name, 1) }
    }

    fun addCategory(name: String, kind: CategoryKind = CategoryKind.NORMAL): String {
        val clean = name.trim()
        require(clean.isNotEmpty()) { "empty category name" }
        val id = "c-" + java.util.UUID.randomUUID().toString().take(8)
        insert(LedgerSql.INSERT_CATEGORY, id, clean, kind.name, 0)
        return id
    }

    fun categories(): List<Category> = db.rawQuery(LedgerSql.SELECT_CATEGORIES, null).use { c ->
        buildList { while (c.moveToNext()) add(Category(c.getString(0), c.getString(1), CategoryKind.valueOf(c.getString(2)))) }
    }

    /** cap == null removes the cap for that month only. Other months are never touched. */
    fun setCap(periodId: String, categoryId: String, cap: Money?) {
        if (cap == null) db.compileStatement(LedgerSql.DELETE_CAP).use { st -> st.bindString(1, periodId); st.bindString(2, categoryId); st.executeUpdateDelete() }
        else insert(LedgerSql.UPSERT_CAP, periodId, categoryId, cap.centimes)
    }

    fun capBook(): CapBook = db.rawQuery(LedgerSql.SELECT_CAPS, null).use { c ->
        CapBook(buildMap { while (c.moveToNext()) put(CapKey(c.getString(0), c.getString(1)), Money(c.getLong(2))) })
    }

    // ---- Settings (table setting, v2)
    fun getSetting(key: String): String? = db.rawQuery(LedgerSql.GET_SETTING, arrayOf(key)).use { c -> if (c.moveToFirst()) c.getString(0) else null }
    fun putSetting(key: String, value: String) { insert(LedgerSql.PUT_SETTING, key, value) }
    /** Salary day 1..31, default 27. */
    /** Profile from the setting table. An install with old data and no profile keeps its old behavior; a brand-new install gets the neutral default. */
    fun profile(): com.dailio.core.UserProfile {
        val keys = listOf("profile.language", "profile.region", "profile.currency", "profile.show_code", "profile.week_start", "profile.period",
            "profile.period_label", "profile.budget_mode", "profile.theme", "profile.setup_done", "profile.digits_indic")
        val m = keys.mapNotNull { k -> getSetting(k)?.let { k to it } }.toMap()
        if (m.isNotEmpty()) return com.dailio.core.UserProfile.fromSettings(m)
        val hasData = getSetting("salary_day") != null ||
            db.rawQuery("SELECT 1 FROM transactions LIMIT 1", null).use { it.moveToFirst() } ||
            db.rawQuery("SELECT 1 FROM category LIMIT 1", null).use { it.moveToFirst() }
        return if (hasData) com.dailio.core.UserProfile.forExistingInstall(getSetting("salary_day")?.toIntOrNull()) else com.dailio.core.UserProfile()
    }
    fun saveProfile(p: com.dailio.core.UserProfile) { p.toSettings().forEach { (k, v) -> putSetting(k, v) } }

    fun salaryDay(): Int = getSetting("salary_day")?.toIntOrNull()?.takeIf { it in 1..31 } ?: 27
    fun setSalaryDay(day: Int) { require(day in 1..31) { "salary day must be 1..31" }; putSetting("salary_day", day.toString()) }
}
