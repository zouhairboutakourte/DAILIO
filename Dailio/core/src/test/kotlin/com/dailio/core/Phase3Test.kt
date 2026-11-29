package com.dailio.core

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.YearMonth

private fun d(s: String) = LocalDate.parse(s)
private fun dh(s: String) = Money.parse(s)

class NotebookTest {
    @Test fun addPayOffThenStartNew() {
        var n = Notebook("n1").charge(d("2026-11-01"), dh("500"), "epicerie").charge(d("2026-11-05"), dh("1350"), "pharmacie")
        assertEquals(dh("1850"), n.balance)
        assertEquals(listOf(dh("500"), dh("1850")), n.runningBalances())
        n = n.pay(d("2026-11-10"), dh("1000"))
        assertEquals(dh("850"), n.balance)
        assertThrows(IllegalStateException::class.java) { n.close(d("2026-11-11")) }   // not paid off
        n = n.pay(d("2026-11-12"), dh("850")).close(d("2026-11-12"))
        assertTrue(n.isClosed); assertEquals(Money.ZERO, n.balance)
        assertThrows(IllegalStateException::class.java) { n.charge(d("2026-11-13"), dh("1")) }
        val fresh = Notebook("n2").charge(d("2026-11-14"), dh("100"), "new")
        assertEquals(dh("100"), fresh.balance); assertEquals(dh("0"), n.balance)         // old one untouched
    }
    @Test fun overpaymentRejected() {
        val n = Notebook("n").charge(d("2026-11-01"), dh("100"))
        assertThrows(IllegalArgumentException::class.java) { n.pay(d("2026-11-02"), dh("100.01")) }
    }
    @Test fun adjustmentNeedsLabelAndKeepsBalanceValid() {
        val n = Notebook("n").charge(d("2026-11-01"), dh("100"))
        assertEquals(dh("130"), n.adjust(d("2026-11-02"), dh("30"), "unrecorded gap").balance)
        assertEquals(dh("90"), n.adjust(d("2026-11-02"), dh("-10"), "correction").balance)
        assertThrows(IllegalArgumentException::class.java) { n.adjust(d("2026-11-02"), dh("30"), " ") }
        assertThrows(IllegalArgumentException::class.java) { n.adjust(d("2026-11-02"), dh("-101"), "too much") }
        assertEquals(NotebookEntryKind.ADJUSTMENT, n.adjust(d("2026-11-02"), dh("30"), "gap").entries.last().kind)
    }
    @Test fun paymentReducesCarnetNotCounted() {
        val n = Notebook("n").charge(d("2026-11-01"), dh("100")).pay(d("2026-11-02"), dh("100"))
        assertEquals(Money.ZERO, n.balance)
    }
}

class DaretTest {
    private val dt = Daret("d1", "Daret", dh("3000"), 10, 4, YearMonth.of(2026, 9))
    @Test fun trackedIndependently() {
        assertEquals(YearMonth.of(2027, 6), dt.lastMonth)
        assertEquals(YearMonth.of(2026, 12), dt.collectMonth)
        assertEquals(dh("30000"), dt.payoutAmount)
        assertEquals(10, dt.monthsRemaining)
        val after = dt.markPaid(YearMonth.of(2026, 9)).markPaid(YearMonth.of(2026, 10))
        assertEquals(8, after.monthsRemaining); assertEquals(dh("6000"), after.totalPaid)
        assertTrue(after.isDue(YearMonth.of(2026, 11))); assertFalse(after.isDue(YearMonth.of(2026, 10)))
        assertFalse(after.isDue(YearMonth.of(2027, 7)))
    }
    @Test fun countsAsSavingsInSummary() {
        val p = Periods.periodFor(d("2026-11-29"), 27)
        val txs = listOf(Tx("i", d("2026-11-27"), dh("8200"), TxKind.INCOME),
            Tx("s", d("2026-11-28"), dt.savingsIn(YearMonth.of(2026, 11)), TxKind.SAVING, description = "daret"))
        val s = Summaries.summarize(p, txs, emptyList())
        assertEquals(dh("3000"), s.savings); assertEquals(Money.ZERO, s.realExpenses)
        assertEquals(3659L, s.savingsRateBp)
    }
    @Test fun invalidInputs() {
        assertThrows(IllegalArgumentException::class.java) { Daret("x", "x", dh("1"), 5, 6, YearMonth.of(2026, 1)) }
        assertThrows(IllegalArgumentException::class.java) { dt.markPaid(YearMonth.of(2025, 1)) }
    }
}

class GoalTest {
    @Test fun progressAndMonthlyNeeded() {
        val g = SavingsGoal("g", "Trip", dh("1000"), deadline = d("2027-03-15")).contribute(dh("250"))
        assertEquals(2500L, g.progressBp); assertEquals(dh("750"), g.remaining)
        assertEquals(dh("250"), g.monthlyNeeded(d("2026-12-10")))     // Dec -> Mar = 3 months
        assertEquals(Money(25000), g.monthlyNeeded(d("2026-12-10")))
        assertNull(SavingsGoal("h", "x", dh("10")).monthlyNeeded(d("2026-12-10")))
    }
    @Test fun roundsUpAndCapsAt100() {
        val g = SavingsGoal("g", "x", dh("100"), deadline = d("2027-03-01"))
        assertEquals(Money(3334), g.monthlyNeeded(d("2026-12-01")))   // 10000/3 rounded up
        val done = g.contribute(dh("150"))
        assertEquals(10000L, done.progressBp); assertEquals(Money.ZERO, done.remaining); assertEquals(Money.ZERO, done.monthlyNeeded(d("2026-12-01")))
    }
    @Test fun emergencyFundNotAvailableForDebt() {
        val goals = listOf(SavingsGoal("e", "Emergency", dh("5000"), dh("2000"), isEmergencyFund = true),
            SavingsGoal("t", "Trip", dh("1000"), dh("300")))
        assertEquals(dh("300"), Goals.availableForDebt(goals))
    }
}
