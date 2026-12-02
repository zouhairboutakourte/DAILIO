package com.dailio.core

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.time.LocalDate

class InsightsTest {
    private val cats = listOf(Category("food", "Food"), Category("rent", "Rent"), Category("sav", "Sav", CategoryKind.SAVINGS))
    private fun tx(id: String, d: String, c: Long, cat: String, k: TxKind = TxKind.EXPENSE) = Tx(id, LocalDate.parse(d), Money(c), k, cat)
    private val rule = PeriodRule.CalendarMonth

    @Test fun noDataIsAllZeroNoBudgetNeeded() {
        val i = InsightsEngine.build(rule, LocalDate.of(2026, 11, 10), emptyList(), cats)
        assertEquals(Money.ZERO, i.total); assertTrue(i.shares.isEmpty()); assertEquals(10, i.daysElapsed)
        assertEquals(10, i.noSpendDays); assertNull(i.changeBp); assertNull(i.biggest); assertEquals(Money.ZERO, i.projected)
    }
    @Test fun sharesSortedAndSavingsAndIncomeExcluded() {
        val t = listOf(tx("1", "2026-11-02", 3000, "food"), tx("2", "2026-11-03", 9000, "rent"), tx("3", "2026-11-03", 5000, "sav"),
            tx("4", "2026-11-04", 90000, "x", TxKind.INCOME), tx("5", "2026-11-05", 5000, "x", TxKind.SAVING))
        val i = InsightsEngine.build(rule, LocalDate.of(2026, 11, 10), t, cats)
        assertEquals(Money(12000), i.total)
        assertEquals(listOf("rent", "food"), i.shares.map { it.categoryId })
        assertEquals(7500L, i.shares[0].shareBp); assertEquals(2500L, i.shares[1].shareBp)
        assertEquals(Money(9000), i.biggest!!.amount)
        assertEquals(8, i.noSpendDays)
    }
    @Test fun projectionAndAverage() {
        val t = listOf(tx("1", "2026-11-01", 10000, "food"), tx("2", "2026-11-10", 20000, "food"))
        val i = InsightsEngine.build(rule, LocalDate.of(2026, 11, 10), t, cats)
        assertEquals(Money(3000), i.dailyAverage); assertEquals(Money(90000), i.projected); assertEquals(30, i.daysTotal)
        assertEquals(10, i.daily.size); assertEquals(Money(20000), i.daily.last().amount)
    }
    @Test fun periodOverProjectionEqualsTotal() {
        val t = listOf(tx("1", "2026-10-05", 777, "food"))
        val i = InsightsEngine.build(rule, LocalDate.of(2026, 11, 20), t, cats)
        val j = InsightsEngine.build(rule, LocalDate.of(2026, 12, 20), listOf(tx("1", "2026-12-05", 777, "food")), cats)
        assertEquals(Money.ZERO, i.total)
        assertEquals(Money(777), j.total)
        val k = InsightsEngine.build(rule, LocalDate.of(2027, 1, 5), listOf(tx("1", "2026-12-05", 777, "food")), cats)
        assertEquals(Money.ZERO, k.total)
    }
    @Test fun changeVersusPreviousPeriod() {
        val t = listOf(tx("1", "2026-10-05", 10000, "food"), tx("2", "2026-11-05", 15000, "food"))
        val i = InsightsEngine.build(rule, LocalDate.of(2026, 11, 30), t, cats)
        assertEquals(Money(10000), i.previousTotal); assertEquals(5000L, i.changeBp); assertEquals(Money(15000), i.projected)
    }
    @Test fun worksWithWeeklyRuleAndPreviousEmpty() {
        val w = PeriodRule.Weekly(java.time.DayOfWeek.MONDAY)
        val i = InsightsEngine.build(w, LocalDate.of(2026, 11, 26), listOf(tx("1", "2026-11-24", 700, "food")), cats)
        assertEquals(7, i.daysTotal); assertEquals(4, i.daysElapsed); assertNull(i.previousTotal); assertEquals(Money(700), i.total)
    }
}
