package com.dailio.core

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.time.LocalDate

/** Direct proofs of the six points in PROOF.md. */
class ProofTest {
    private fun d(s: String) = LocalDate.parse(s)
    private val cats = Categories.DEFAULTS
    private val dec = FinancialPeriod(d("2026-11-27"), d("2026-12-26"))
    private val jan = FinancialPeriod(d("2026-12-27"), d("2027-01-26"))

    @Test fun carryForwardIsNeverIncome() {
        val txs = listOf(Tx("1", d("2026-12-28"), Money(100000), TxKind.EXPENSE, "alimentation"))
        val s = Summaries.summarize(jan, txs, cats, opening = Money(500000))
        assertEquals(Money.ZERO, s.income)                    // opening money is not income
        assertEquals(Money(500000), s.openingBalance)
        assertEquals(Money(500000), s.availableBalance)       // shown as available, separately
        assertEquals(Money(-100000), s.periodNet)             // period net ignores the opening balance
        assertNull(s.savingsRateBp)                           // no income, so no savings rate
        val withIncome = Summaries.summarize(jan, txs + Tx("2", d("2026-12-29"), Money(800000), TxKind.INCOME), cats, opening = Money(500000))
        assertEquals(Money(800000), withIncome.income)
    }

    @Test fun daretIsSavingsNotConsumptionExpense() {
        val txs = listOf(Tx("1", d("2026-12-01"), Money(50000), TxKind.SAVING, description = "daret"),
            Tx("2", d("2026-12-02"), Money(20000), TxKind.EXPENSE, "alimentation"))
        val s = Summaries.summarize(dec, txs, cats)
        assertEquals(Money(50000), s.savings); assertEquals(Money(20000), s.realExpenses)
        assertTrue(s.expensesByCategory.keys.none { it.contains("daret") })
    }

    @Test fun eachMonthHasItsOwnFiguresAndCaps() {
        val txs = listOf(Tx("1", d("2026-12-02"), Money(20000), TxKind.EXPENSE, "alimentation"),
            Tx("2", d("2027-01-05"), Money(70000), TxKind.EXPENSE, "alimentation"))
        assertEquals(Money(20000), Summaries.summarize(dec, txs, cats).realExpenses)
        assertEquals(Money(70000), Summaries.summarize(jan, txs, cats).realExpenses)
        val caps = CapBook().withCap("2026-12", "alimentation", Money(30000)).withCap("2027-01", "alimentation", Money(60000))
        assertEquals(BudgetStatus.OK, Budget.status(Money(20000), caps.capFor("2026-12", "alimentation")))
        assertEquals(BudgetStatus.EXCEEDED, Budget.status(Money(70000), caps.capFor("2027-01", "alimentation")))
        assertNull(caps.withCap("2026-12", "alimentation", null).capFor("2026-12", "alimentation"))
        assertEquals(Money(60000), caps.withCap("2026-12", "alimentation", null).capFor("2027-01", "alimentation"))
    }
}
