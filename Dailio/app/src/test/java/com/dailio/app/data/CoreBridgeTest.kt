package com.dailio.app.data

import com.dailio.core.Category
import com.dailio.core.FinancialPeriod
import com.dailio.core.Money
import com.dailio.core.Periods
import com.dailio.core.Summaries
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import com.dailio.core.Tx
import com.dailio.core.TxKind
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class CoreBridgeTest {
    private val zone = ZoneId.of("UTC")
    private fun at(d: LocalDate) = d.atTime(10, 0).atZone(zone).toInstant().toEpochMilli()

    private val rows = listOf(
        FinanceTransaction(1, "Salary", 880000, TransactionType.INCOME, "Work", at(LocalDate.of(2026, 11, 2))),
        FinanceTransaction(2, "Groceries", 12550, TransactionType.EXPENSE, "Food", at(LocalDate.of(2026, 11, 5))),
        FinanceTransaction(3, "October rent", 200000, TransactionType.EXPENSE, "Housing", at(LocalDate.of(2026, 10, 20))),
        FinanceTransaction(4, "Taxi", 3000, TransactionType.EXPENSE, "Transport", at(LocalDate.of(2026, 11, 10))),
    )

    @Test fun conversionKeepsEveryCentimeAndDate() {
        val tx = CoreBridge.toTxs(rows, zone)
        assertEquals(rows.map { it.amountMinor }, tx.map { it.amount.centimes })
        assertEquals(LocalDate.of(2026, 11, 5), tx[1].date)
        assertEquals("food", tx[1].categoryId)
    }

    @Test fun coreCalendarMonthEqualsOldCalculatorMonth() {
        val now = at(LocalDate.of(2026, 11, 23))
        val old = FinanceCalculator.summarize(rows, now, zone)
        val period: FinancialPeriod = Periods.periodFor(LocalDate.of(2026, 11, 23), 1)
        val core = Summaries.summarize(period, CoreBridge.toTxs(rows, zone), emptyList<Category>())
        assertEquals(old.monthIncomeMinor, core.income.centimes)
        assertEquals(old.monthExpenseMinor, core.realExpenses.centimes)
        assertEquals(old.monthNetMinor, core.periodNet.centimes)
    }

    @Test fun userFormKeepsStrictOldParsing() {
        // Core Money is more lenient (rounds 1.234). The input form must keep rejecting it.
        assertNull(MoneyAmount.parseMinorUnits("1.234"))
        assertNull(MoneyAmount.parseMinorUnits("0"))
        assertNull(MoneyAmount.parseMinorUnits("-10"))
    }

    @Test fun parsersAgreeOnEveryValidOldInput() {
        listOf("1234.50", "1234,50", "1", "1 000,00", "0.01", "999999999999.99", "5,5").forEach {
            val old = MoneyAmount.parseMinorUnits(it)
            assertNotNull("old should accept $it", old)
            assertEquals("core must agree on $it", old, Money.parseOrNull(it)?.centimes)
        }
    }

    @Test fun randomizedMonthsMatchOldCalculatorExactly() {
        val rnd = java.util.Random(20261129)
        val cats = listOf("Food", "Housing", "Transport", "Work", "Other")
        var checkedMonths = 0
        repeat(40) {
            val today = LocalDate.of(2026, 1, 1).plusDays(rnd.nextInt(700).toLong())
            val now = at(today)
            val data = (1..rnd.nextInt(60) + 1).map { i ->
                val day = today.minusDays(rnd.nextInt(120).toLong())
                FinanceTransaction(i.toLong(), "t$i", 1L + rnd.nextInt(500_000), if (rnd.nextInt(4) == 0) TransactionType.INCOME else TransactionType.EXPENSE, cats[rnd.nextInt(cats.size)], at(day))
            }
            val old = FinanceCalculator.summarize(data, now, zone)
            val period = Periods.periodFor(today, 1)
            val past = data.filter { it.occurredAt <= now }          // the old calculator ignores future rows
            val core = Summaries.summarize(period, CoreBridge.toTxs(past, zone), emptyList<Category>())
            assertEquals(old.monthIncomeMinor, core.income.centimes)
            assertEquals(old.monthExpenseMinor, core.realExpenses.centimes)
            assertEquals(old.monthNetMinor, core.periodNet.centimes)
            checkedMonths++
        }
        assertEquals(40, checkedMonths)
    }

    @Test fun combiningWithNoNewFlowsChangesNothing() {
        val period = Periods.periodFor(LocalDate.of(2026, 11, 23), 1)
        val base = Summaries.summarize(period, CoreBridge.toTxs(rows, zone), emptyList<Category>())
        val merged = Summaries.summarize(period, CoreBridge.combine(rows, emptyList(), zone), emptyList<Category>())
        assertEquals(base, merged)
    }

    @Test fun newFlowsOnlyMoveSavingsAndObligations() {
        val period = Periods.periodFor(LocalDate.of(2026, 11, 23), 1)
        val d = LocalDate.of(2026, 11, 12)
        val extra = listOf(
            Tx("daret-1", d, Money(300000), TxKind.SAVING),
            Tx("debt-1", d, Money(50000), TxKind.DEBT_PAYMENT),
            Tx("carnet-1", d, Money(10000), TxKind.CREDIT_PAYMENT),
        )
        val base = Summaries.summarize(period, CoreBridge.toTxs(rows, zone), emptyList<Category>())
        val merged = Summaries.summarize(period, CoreBridge.combine(rows, extra, zone), emptyList<Category>())
        assertEquals(base.income, merged.income)
        assertEquals(base.realExpenses, merged.realExpenses)          // daret is NOT an expense
        assertEquals(Money(300000), merged.savings)
        assertEquals(Money(60000), merged.obligations)
        assertEquals(base.remainingAfterAll - Money(360000), merged.remainingAfterAll)
        assertTrue(merged.expensesByCategory == base.expensesByCategory)
    }

    @Test fun categoryMappingOnlyChangesCategoryIdNeverAmountsOrDates() {
        val rows = listOf(
            FinanceTransaction(1, "a", 1000, TransactionType.EXPENSE, " SANTÉ ", at(LocalDate.of(2026, 11, 5))),
            FinanceTransaction(2, "b", 2500, TransactionType.EXPENSE, "Café du coin", at(LocalDate.of(2026, 11, 6))),
            FinanceTransaction(3, "c", 9000, TransactionType.INCOME, "Work", at(LocalDate.of(2026, 11, 2))),
        )
        val plain = CoreBridge.toTxs(rows, zone)
        val mapped = CoreBridge.toTxsMapped(rows, com.dailio.core.Categories.DEFAULTS, zone)
        assertEquals(plain.map { it.amount }, mapped.map { it.amount })
        assertEquals(plain.map { it.date }, mapped.map { it.date })
        assertEquals(plain.map { it.kind }, mapped.map { it.kind })
        assertEquals("sante", mapped[0].categoryId)
        assertNull(mapped[1].categoryId)
        assertNull(mapped[2].categoryId)
        assertEquals(" SANTÉ ", rows[0].category) // stored row untouched
    }
}
