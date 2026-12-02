package com.dailio.app.data

import com.dailio.core.BudgetStatus
import com.dailio.core.CapBook
import com.dailio.core.Categories
import com.dailio.core.Dashboard
import com.dailio.core.Money
import com.dailio.core.Tx
import com.dailio.core.TxKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class DashboardModelTest {
    private val zone = ZoneId.of("UTC")
    private fun at(d: String) = LocalDate.parse(d).atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
    private fun row(id: Long, desc: String, minor: Long, t: TransactionType, cat: String, d: String) = FinanceTransaction(id, desc, minor, t, cat, at(d))
    private fun card(m: DashboardModel, k: String) = m.cards.single { it.key == k }.amount

    private val rows = listOf(
        row(1, "Salaire", 800000, TransactionType.INCOME, "Work", "2026-11-27"),
        row(2, "Courses", 100000, TransactionType.EXPENSE, "Alimentation", "2026-11-30"),
        row(3, "Cafe", 20000, TransactionType.EXPENSE, "alimentation", "2026-12-05"),
    )

    @Test fun periodIsNamedByEndMonthAndHasFiveCardsInOrder() {
        val m = DashboardBuilder.build(rows, emptyList(), Categories.DEFAULTS, CapBook(), 27, LocalDate.parse("2026-12-10"), zone)
        assertEquals(LocalDate.parse("2026-11-27"), m.period.start); assertEquals(LocalDate.parse("2026-12-26"), m.period.endInclusive)
        assertEquals("2026-12", m.periodKey)
        assertEquals(listOf(Dashboard.AVAILABLE, Dashboard.REAL_EXPENSES, Dashboard.SAVINGS, Dashboard.OBLIGATIONS, Dashboard.REMAINING), m.cards.map { it.key })
        assertEquals(Money(800000), card(m, Dashboard.AVAILABLE)); assertEquals(Money(120000), card(m, Dashboard.REAL_EXPENSES))
        assertEquals(Money(680000), card(m, Dashboard.REMAINING))
    }

    @Test fun savingsAndObligationsReduceRemainingButNotRealExpenses() {
        val extra = listOf(
            Tx("d", LocalDate.parse("2026-12-01"), Money(50000), TxKind.SAVING, description = "daret"),
            Tx("p", LocalDate.parse("2026-12-02"), Money(30000), TxKind.DEBT_PAYMENT, description = "debt"),
        )
        val m = DashboardBuilder.build(rows, extra, Categories.DEFAULTS, CapBook(), 27, LocalDate.parse("2026-12-10"), zone)
        assertEquals(Money(120000), card(m, Dashboard.REAL_EXPENSES))
        assertEquals(Money(50000), card(m, Dashboard.SAVINGS)); assertEquals(Money(30000), card(m, Dashboard.OBLIGATIONS))
        assertEquals(Money(800000 - 120000 - 50000 - 30000), card(m, Dashboard.REMAINING))
    }

    @Test fun nextPeriodOpensWithWhatWasLeftAndCapsAreIndependentPerMonth() {
        val caps = CapBook().withCap("2026-12", "alimentation", Money(100000)).withCap("2027-01", "alimentation", Money(500000))
        val dec = DashboardBuilder.build(rows, emptyList(), Categories.DEFAULTS, caps, 27, LocalDate.parse("2026-12-10"), zone)
        val line = dec.budget.single { it.categoryId == "alimentation" }
        assertEquals(Money(120000), line.spent); assertEquals(BudgetStatus.EXCEEDED, line.status)
        val jan = DashboardBuilder.build(rows, emptyList(), Categories.DEFAULTS, caps, 27, LocalDate.parse("2027-01-10"), zone)
        assertEquals("2027-01", jan.periodKey)
        assertEquals(Money(680000), card(jan, Dashboard.AVAILABLE))   // carried in from December's period
        assertEquals(Money(0), card(jan, Dashboard.REAL_EXPENSES))
        assertEquals(BudgetStatus.OK, jan.budget.single { it.categoryId == "alimentation" }.status)
    }

    @Test fun noCategoriesAndNoDataStillWork() {
        val m = DashboardBuilder.build(emptyList(), emptyList(), emptyList(), CapBook(), 27, LocalDate.parse("2026-12-10"), zone)
        assertTrue(m.cards.all { it.amount == Money.ZERO }); assertTrue(m.budget.isEmpty())
        val n = DashboardBuilder.build(rows, emptyList(), emptyList(), CapBook(), 27, LocalDate.parse("2026-12-10"), zone)
        assertEquals(Money(120000), card(n, Dashboard.REAL_EXPENSES))
    }

    @Test fun noDoubleCountingOldRowsOnlyIncomeOrExpenseAndNewFlowsHaveOwnIds() {
        val extra = listOf(Tx("daret-1-2026-12", LocalDate.parse("2026-12-01"), Money(50000), TxKind.SAVING, description = "daret"))
        val all = CoreBridge.combine(rows, extra, zone)
        assertEquals(rows.size + 1, all.size)
        assertEquals(all.size, all.map { it.id }.toSet().size)                       // every record appears once
        assertTrue(CoreBridge.toTxs(rows, zone).all { it.kind == TxKind.INCOME || it.kind == TxKind.EXPENSE })
        val m = DashboardBuilder.build(rows, extra, Categories.DEFAULTS, CapBook(), 27, LocalDate.parse("2026-12-10"), zone)
        assertEquals(Money(50000), card(m, Dashboard.SAVINGS))                       // counted once
        assertEquals(Money(120000), card(m, Dashboard.REAL_EXPENSES))                // not added to expenses
    }

    @Test fun otherPeriodRulesWorkWithNoBudgetAndKeepOldKeyForMonthly() {
        val calendar = DashboardBuilder.build(rows, emptyList(), emptyList(), CapBook(), com.dailio.core.PeriodRule.CalendarMonth, com.dailio.core.LabelBy.START, LocalDate.parse("2026-12-10"), zone)
        assertEquals(LocalDate.parse("2026-12-01"), calendar.period.start); assertEquals("2026-12", calendar.periodKey)
        assertEquals(Money(20000), card(calendar, Dashboard.REAL_EXPENSES))
        assertTrue("no budget lines without caps or categories", calendar.budget.all { it.cap == null })
        val weekly = DashboardBuilder.build(rows, emptyList(), emptyList(), CapBook(), com.dailio.core.PeriodRule.Weekly(java.time.DayOfWeek.MONDAY), com.dailio.core.LabelBy.START, LocalDate.parse("2026-12-05"), zone)
        assertEquals("2026-11-30", weekly.periodKey); assertEquals(Money(120000), card(weekly, Dashboard.REAL_EXPENSES))
        val old = DashboardBuilder.build(rows, emptyList(), Categories.DEFAULTS, CapBook(), 27, LocalDate.parse("2026-12-10"), zone)
        val viaRule = DashboardBuilder.build(rows, emptyList(), Categories.DEFAULTS, CapBook(), com.dailio.core.PeriodRule.MonthlyFromDay(27), com.dailio.core.LabelBy.END, LocalDate.parse("2026-12-10"), zone)
        assertEquals(old, viaRule)
    }
}
