package com.dailio.core

/**
 * R1 continuation step 3 (core write path). Writes destination rows (SAVING / DEBT_PAYMENT /
 * CREDIT_PAYMENT) into the EXISTING v2 tables via SqlPort (same pattern as Backup): JDBC-testable
 * in :core, usable from the Android service. NO schema change beyond v7.
 *
 * Provenance contract (per batch):
 *  - import_row.tx_id = the rowid of the entity written (goal_contribution / debt_payment /
 *    daret_payment / notebook_entry). Skip and still-held rows keep tx_id NULL.
 *  - the entity's own note/label starts with "import:<batchId>:r<line>" so undoBatch finds exactly
 *    what this batch wrote and refuses when a row was edited afterwards (note no longer matches),
 *    the same protection the transactions undo has.
 *  - multi-currency rows also get a v5 money_currency entry (sources allowed by its CHECK).
 * Totals semantics: destination rows never touch the legacy transactions table, so they are never
 * counted as consumption (expense) or income anywhere totals are computed.
 */
object ImportWrite {
    const val PROVENANCE_PREFIX = "import:"
    fun marker(batchId: String, line: Int) = "$PROVENANCE_PREFIX$batchId:r$line"

    data class Written(val rowLine: Int, val table: String, val entityId: Long)

    /** Reads the live destination entities for the picker and for dedupe. */
    fun readSnapshot(port: SqlPort): DestinationSnapshot {
        val goals = port.query("SELECT id, name FROM savings_goal ORDER BY id", emptyList())
            .map { GoalInfo((it[0] as Number).toLong(), it[1] as String) }
        val debts = port.query("SELECT id, creditor, sort_order FROM debt ORDER BY sort_order, id", emptyList())
            .map { DebtInfo((it[0] as Number).toLong(), it[1] as String, (it[2] as Number).toInt()) }
        val darets = port.query("SELECT id, name, monthly_minor, total_months, first_month FROM daret ORDER BY id", emptyList())
            .map { row ->
                val id = (row[0] as Number).toLong()
                val paid = port.query("SELECT month FROM daret_payment WHERE daret_id = ?", listOf(id))
                    .map { it[0] as String }.toSet()
                DaretInfo(id, row[1] as String, (row[2] as Number).toLong(), (row[3] as Number).toInt(), row[4] as String, paid)
            }
        val notebooks = port.query("SELECT id, label, closed_on FROM notebook ORDER BY id", emptyList())
            .map { NotebookInfo((it[0] as Number).toLong(), it[1] as String, it[2] != null) }
        return DestinationSnapshot(goals, debts, darets, notebooks)
    }

    /**
     * Existing destination payments as Tx rows (for Dedupe.classify): re-import of a file with the
     * same savings/debt/daret/carnet lines finds duplicates; a legitimate repeated payment with the
     * same date and amount survives thanks to the occurrence index. Only rows written by imports
     * are excluded from this? No: ALL existing destination rows count, so a payment the user typed
     * by hand also dedupes against the file.
     */
    fun readDestinationTxs(port: SqlPort): List<Tx> {
        val out = mutableListOf<Tx>()
        port.query("SELECT id, amount_minor, contributed_on, note FROM goal_contribution", emptyList()).forEach {
            out += Tx("gc${it[0]}", java.time.LocalDate.parse(it[2] as String), Money((it[1] as Number).toLong()), TxKind.SAVING, null, stripMarker(it[3] as String))
        }
        port.query("SELECT id, amount_minor, paid_on, note FROM debt_payment", emptyList()).forEach {
            out += Tx("dp${it[0]}", java.time.LocalDate.parse(it[2] as String), Money((it[1] as Number).toLong()), TxKind.DEBT_PAYMENT, null, stripMarker(it[3] as String))
        }
        port.query("SELECT id, amount_minor, paid_on, daret_id, month FROM daret_payment", emptyList()).forEach {
            out += Tx("dt${it[0]}", java.time.LocalDate.parse(it[2] as String), Money((it[1] as Number).toLong()), TxKind.SAVING, null, "daret ${it[3]} ${it[4]}")
        }
        port.query("SELECT id, delta_minor, entry_date, label FROM notebook_entry WHERE kind = 'PAYMENT'", emptyList()).forEach {
            out += Tx("ne${it[0]}", java.time.LocalDate.parse(it[2] as String), Money(kotlin.math.abs((it[1] as Number).toLong())), TxKind.CREDIT_PAYMENT, null, stripMarker(it[3] as String))
        }
        return out
    }

    private fun stripMarker(note: String) =
        if (note.startsWith(PROVENANCE_PREFIX)) note.substringAfter('·').trim() else note

    /**
     * Writes ONE destination row. Validates first (validate() must have passed); amount/date come from
     * the parsed row, currency from the import (a money_currency row is added when [currency] is set
     * and differs from the base, mirroring the app's convention that rows without an entry are base).
     * Returns the written entity id, to be stored in import_row.tx_id. Runs inside the caller's
     * transaction (the service wraps the whole confirm in one).
     */
    fun writeRow(port: SqlPort, batchId: String, row: UniversalRow, dest: ImportDestination,
                 currency: Currency? = null): Written {
        val amount = requireNotNull(row.amount) { "destination row without amount (line ${row.line})" }
        val date = requireNotNull(row.date) { "destination row without date (line ${row.line})" }
        val note = "${marker(batchId, row.line)} · ${row.description.trim()}"
        val day = date.toString()
        fun insert(table: String, sql: String, args: List<Any?>, source: String): Written {
            port.exec(sql, args)
            val id = (port.query("SELECT last_insert_rowid()", emptyList()).first()[0] as Number).toLong()
            if (currency != null) port.exec(
                "INSERT OR REPLACE INTO money_currency(source, row_id, currency, decimals) VALUES(?,?,?,?)",
                listOf(source, id, currency.code, currency.decimals))
            return Written(row.line, table, id)
        }
        return when (dest) {
            is ImportDestination.Skip -> Written(row.line, "", 0)
            is ImportDestination.Goal -> insert("goal_contribution",
                "INSERT INTO goal_contribution(goal_id, amount_minor, contributed_on, note) VALUES(?,?,?,?)",
                listOf(dest.goalId, amount.centimes, day, note), "goal_contribution")
            is ImportDestination.Debt -> insert("debt_payment",
                "INSERT INTO debt_payment(debt_id, amount_minor, paid_on, note) VALUES(?,?,?,?)",
                listOf(dest.debtId, amount.centimes, day, note), "debt_payment")
            is ImportDestination.Daret -> insert("daret_payment",
                "INSERT INTO daret_payment(daret_id, month, amount_minor, paid_on) VALUES(?,?,?,?)",
                listOf(dest.daretId, dest.month, amount.centimes, day), "daret_payment")
            is ImportDestination.Notebook -> insert("notebook_entry",
                "INSERT INTO notebook_entry(notebook_id, entry_date, kind, delta_minor, label) VALUES(?,?,'PAYMENT',?,?)",
                listOf(dest.notebookId, day, -amount.centimes, note), "notebook_entry")
        }
    }

    /**
     * Undo of the marked destination rows of one batch (goal_contribution, debt_payment,
     * notebook_entry): deletes exactly the entities still carrying this batch's marker.
     * The caller checks markedCount() first: if it is lower than the number of destination rows the
     * batch wrote, a marked entity was edited afterwards and undo must REFUSE (same protection as
     * the transactions undo). money_currency side rows are removed with their entity.
     */
    fun undoMarked(port: SqlPort, batchId: String): Int {
        val like = "$PROVENANCE_PREFIX$batchId:r%"
        var deleted = 0
        for (t in listOf(
            Triple("goal_contribution", "note", "goal_contribution"),
            Triple("debt_payment", "note", "debt_payment"),
            Triple("notebook_entry", "label", "notebook_entry"),
        )) {
            val ids = port.query("SELECT id FROM ${t.first} WHERE ${t.second} LIKE ?", listOf(like))
                .map { (it[0] as Number).toLong() }
            for (id in ids) {
                port.exec("DELETE FROM money_currency WHERE source = ? AND row_id = ?", listOf(t.third, id))
                port.exec("DELETE FROM ${t.first} WHERE id = ?", listOf(id))
                deleted++
            }
        }
        return deleted
    }

    /** One daret_payment the caller expects a batch to have written (recovered from import_row + plan). */
    data class DaretExpectation(val entityId: Long, val amountMinor: Long, val paidOn: String, val month: String)

    /**
     * daret_payment has NO note/label column, so provenance markers cannot live there. Undo verifies
     * each expected row by exact field match (id + amount + paid_on + month) before deleting; any
     * mismatch (edited or foreign row) throws and the whole undo transaction rolls back.
     */
    fun undoDaretRows(port: SqlPort, expected: List<DaretExpectation>): Int {
        var deleted = 0
        for (e in expected) {
            val rows = port.query("SELECT amount_minor, paid_on, month FROM daret_payment WHERE id = ?", listOf(e.entityId))
            check(rows.size == 1) { "daret_payment ${e.entityId} edited or deleted after import; undo refused" }
            val r = rows.first()
            check((r[0] as Number).toLong() == e.amountMinor && r[1] == e.paidOn && r[2] == e.month) {
                "daret_payment ${e.entityId} no longer matches the imported row; undo refused" }
            port.exec("DELETE FROM money_currency WHERE source = 'daret_payment' AND row_id = ?", listOf(e.entityId))
            port.exec("DELETE FROM daret_payment WHERE id = ?", listOf(e.entityId))
            deleted++
        }
        return deleted
    }

    /** Count of marked destination rows of a batch (goal/debt/notebook). Compare before undo. */
    fun markedCount(port: SqlPort, batchId: String): Int {
        val like = "$PROVENANCE_PREFIX$batchId:r%"
        var n = 0
        n += (port.query("SELECT COUNT(*) FROM goal_contribution WHERE note LIKE ?", listOf(like)).first()[0] as Number).toInt()
        n += (port.query("SELECT COUNT(*) FROM debt_payment WHERE note LIKE ?", listOf(like)).first()[0] as Number).toInt()
        n += (port.query("SELECT COUNT(*) FROM notebook_entry WHERE label LIKE ?", listOf(like)).first()[0] as Number).toInt()
        return n
    }
}
