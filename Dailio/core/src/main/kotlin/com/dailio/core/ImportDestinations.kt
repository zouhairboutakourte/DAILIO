package com.dailio.core

import java.time.LocalDate

/**
 * R1 continuation step 3 (core side): destination support for rows classified
 * SAVING / DEBT_PAYMENT / CREDIT_PAYMENT. They are no longer "held": the user picks a destination
 * per row in the preview, with a suggestion that is NEVER applied silently. Everything reuses the
 * existing v2 tables (savings_goal/goal_contribution, debt/debt_payment, daret/daret_payment,
 * notebook/notebook_entry) and v5 money_currency. NO schema change beyond v7.
 * Provenance: import_row.tx_id = entity rowid; the entity's own note/label carries
 * "import:<batchId>:r<line>" so undo finds exactly what a batch wrote and refuses if it was edited.
 */

/** A destination the user explicitly picked (or Skip). Suggestions are labels, never writes. */
sealed interface ImportDestination {
    /** User explicitly skips this row: nothing is written, import_row keeps tx_id NULL. */
    data object Skip : ImportDestination
    data class Goal(val goalId: Long) : ImportDestination
    data class Debt(val debtId: Long) : ImportDestination
    /** month is yyyy-MM; must be inside the daret range and not already paid (UNIQUE(daret_id, month)). */
    data class Daret(val daretId: Long, val month: String) : ImportDestination
    /** Carnet entry: notebook must be open; written as kind PAYMENT. */
    data class Notebook(val notebookId: Long) : ImportDestination
}

data class GoalInfo(val id: Long, val name: String)
data class DebtInfo(val id: Long, val creditor: String, val sortOrder: Int)
data class DaretInfo(val id: Long, val name: String, val monthlyMinor: Long, val totalMonths: Int,
                     val firstMonth: String, val paidMonths: Set<String>)
data class NotebookInfo(val id: Long, val label: String, val closed: Boolean)

data class DestinationSnapshot(
    val goals: List<GoalInfo>, val debts: List<DebtInfo>,
    val darets: List<DaretInfo>, val notebooks: List<NotebookInfo>)

object ImportDestinations {
    private fun norm(s: String) = ImportNormalize.alias(s)

    /**
     * A suggestion for the picker, or null when nothing is sensible. Returning null is a feature:
     * the UI then shows "choose" with nothing preselected. A suggestion is never applied silently.
     */
    fun suggest(row: UniversalRow, snap: DestinationSnapshot): ImportDestination? {
        val text = norm(row.description + " " + row.category)
        return when (row.kind) {
            TxKind.SAVING -> {
                val daretHit = snap.darets.filter { norm(it.name).let { n -> n.isNotEmpty() && text.contains(n) } || text.contains("daret") }
                if (daretHit.size == 1) {
                    val d = daretHit.first()
                    val m = monthFor(row, d) ?: return null
                    if (m !in d.paidMonths) ImportDestination.Daret(d.id, m) else null
                } else {
                    val byName = snap.goals.filter { norm(it.name).let { n -> n.length >= 3 && text.contains(n) } }
                    when {
                        byName.size == 1 -> ImportDestination.Goal(byName.first().id)
                        snap.goals.size == 1 -> ImportDestination.Goal(snap.goals.first().id)
                        else -> null
                    }
                }
            }
            TxKind.DEBT_PAYMENT -> {
                val byName = snap.debts.filter { norm(it.creditor).let { n -> n.length >= 3 && text.contains(n) } }
                when {
                    byName.size == 1 -> ImportDestination.Debt(byName.first().id)
                    snap.debts.size == 1 -> ImportDestination.Debt(snap.debts.first().id)
                    snap.debts.isNotEmpty() -> ImportDestination.Debt(snap.debts.minBy { it.sortOrder }.id) // snowball order hint
                    else -> null
                }
            }
            TxKind.CREDIT_PAYMENT -> {
                val open = snap.notebooks.filter { !it.closed }
                val byName = open.filter { norm(it.label).let { n -> n.length >= 3 && text.contains(n) } }
                when {
                    byName.size == 1 -> ImportDestination.Notebook(byName.first().id)
                    open.size == 1 -> ImportDestination.Notebook(open.first().id)
                    else -> null
                }
            }
            else -> null
        }
    }

    /** The daret month a row belongs to: yyyy-MM of the row date, clamped into the daret range. */
    fun monthFor(row: UniversalRow, d: DaretInfo): String? {
        val d8 = row.date ?: return null
        val m = "%04d-%02d".format(d8.year, d8.monthValue)
        val last = try {
            val fm = LocalDate.parse(d.firstMonth + "-01")
            "%04d-%02d".format(fm.plusMonths(d.totalMonths - 1L).year, fm.plusMonths(d.totalMonths - 1L).monthValue)
        } catch (e: Exception) { return null }
        return if (m >= d.firstMonth && m <= last) m else null
    }

    /** Validates a picked destination against live entities. Returns an error key or null when valid. */
    fun validate(dest: ImportDestination, snap: DestinationSnapshot): String? = when (dest) {
        is ImportDestination.Skip -> null
        is ImportDestination.Goal -> if (snap.goals.any { it.id == dest.goalId }) null else "dest.goal.missing"
        is ImportDestination.Debt -> if (snap.debts.any { it.id == dest.debtId }) null else "dest.debt.missing"
        is ImportDestination.Notebook -> {
            val nb = snap.notebooks.firstOrNull { it.id == dest.notebookId }
                ?: return "dest.notebook.missing"
            if (nb.closed) "dest.notebook.closed" else null
        }
        is ImportDestination.Daret -> {
            val d = snap.darets.firstOrNull { it.id == dest.daretId }
                ?: return "dest.daret.missing"
            when {
                dest.month in d.paidMonths -> "dest.daret.month.paid"
                monthInRange(dest.month, d) != true -> "dest.daret.month.range"
                else -> null
            }
        }
    }

    private fun monthInRange(month: String, d: DaretInfo): Boolean? = try {
        val fm = LocalDate.parse(d.firstMonth + "-01")
        val last = fm.plusMonths(d.totalMonths - 1L)
        val m = LocalDate.parse(month + "-01")
        (!m.isBefore(fm) && !m.isAfter(last))
    } catch (e: Exception) { null }
}
