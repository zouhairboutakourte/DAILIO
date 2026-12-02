package com.dailio.core

import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

enum class NotebookEntryKind { CHARGE, PAYMENT, ADJUSTMENT }

/** [delta] is signed: charges and positive adjustments add to the balance, payments reduce it. */
data class NotebookEntry(val date: LocalDate, val kind: NotebookEntryKind, val delta: Money, val label: String)

/** Credit notebook (carnet de credit). Immutable; every change returns a new notebook. */
data class Notebook(val id: String, val entries: List<NotebookEntry> = emptyList(), val closedOn: LocalDate? = null) {
    val balance: Money get() = entries.fold(Money.ZERO) { a, e -> a + e.delta }
    val isClosed get() = closedOn != null
    fun runningBalances(): List<Money> { var b = Money.ZERO; return entries.map { b += it.delta; b } }

    private fun add(e: NotebookEntry): Notebook {
        check(!isClosed) { "notebook is closed" }
        return copy(entries = entries + e)
    }
    fun charge(date: LocalDate, amount: Money, label: String = "") =
        add(NotebookEntry(date, NotebookEntryKind.CHARGE, positive(amount), label))
    /** Rejects a payment bigger than the balance: the app must ask, not guess. */
    fun pay(date: LocalDate, amount: Money, label: String = ""): Notebook {
        require(positive(amount) <= balance) { "payment is bigger than the balance" }
        return add(NotebookEntry(date, NotebookEntryKind.PAYMENT, -amount, label))
    }
    /** Labeled correction for an unrecorded gap. Signed. */
    fun adjust(date: LocalDate, delta: Money, label: String): Notebook {
        require(label.isNotBlank()) { "an adjustment needs a label" }
        require(!delta.isZero) { "adjustment cannot be zero" }
        require(balance + delta >= Money.ZERO) { "adjustment would make the balance negative" }
        return add(NotebookEntry(date, NotebookEntryKind.ADJUSTMENT, delta, label))
    }
    /** A notebook can only be closed when fully paid off. */
    fun close(date: LocalDate): Notebook {
        check(balance.isZero) { "balance is not zero" }
        return copy(closedOn = date)
    }
    private fun positive(m: Money): Money { require(m.isPositive) { "amount must be positive" }; return m }
}

/** Daret/tontine: monthly payments are SAVINGS. Tracked on its own. */
data class Daret(
    val id: String, val name: String, val monthlyAmount: Money, val totalMonths: Int,
    val collectMonthNumber: Int, val firstMonth: YearMonth, val paidMonths: Set<YearMonth> = emptySet(),
) {
    init {
        require(monthlyAmount.isPositive && totalMonths > 0)
        require(collectMonthNumber in 1..totalMonths) { "collect month must be within 1..totalMonths" }
    }
    val lastMonth: YearMonth get() = firstMonth.plusMonths((totalMonths - 1).toLong())
    val collectMonth: YearMonth get() = firstMonth.plusMonths((collectMonthNumber - 1).toLong())
    val payoutAmount: Money get() = monthlyAmount * totalMonths
    val monthsRemaining: Int get() = totalMonths - paidMonths.size
    val totalPaid: Money get() = monthlyAmount * paidMonths.size
    fun isDue(m: YearMonth) = m >= firstMonth && m <= lastMonth && m !in paidMonths
    fun markPaid(m: YearMonth): Daret {
        require(m >= firstMonth && m <= lastMonth) { "month outside the daret" }
        return copy(paidMonths = paidMonths + m)
    }
    /** Amount counted as savings in month [m] (0 if not a payment month). */
    fun savingsIn(m: YearMonth): Money = if (m >= firstMonth && m <= lastMonth) monthlyAmount else Money.ZERO
}

data class SavingsGoal(
    val id: String, val name: String, val target: Money, val saved: Money = Money.ZERO,
    val deadline: LocalDate? = null, val isEmergencyFund: Boolean = false,
) {
    init { require(target.isPositive) }
    val remaining: Money get() = if (saved >= target) Money.ZERO else target - saved
    val progressBp: Long get() = minOf(10000L, saved.ratioBp(target) ?: 0L)
    fun contribute(a: Money): SavingsGoal { require(a.isPositive); return copy(saved = saved + a) }
    /** Even monthly amount needed to hit the deadline (rounded up to the centime). Null without a deadline. */
    fun monthlyNeeded(today: LocalDate): Money? {
        val dl = deadline ?: return null
        if (remaining.isZero) return Money.ZERO
        val months = maxOf(1L, ChronoUnit.MONTHS.between(YearMonth.from(today), YearMonth.from(dl)))
        val q = (remaining.centimes + months - 1) / months
        return Money(q)
    }
}

object Goals {
    /** Emergency fund is never counted as available for debt repayment. */
    fun availableForDebt(goals: List<SavingsGoal>): Money =
        goals.filter { !it.isEmergencyFund }.fold(Money.ZERO) { a, g -> a + g.saved }
}
