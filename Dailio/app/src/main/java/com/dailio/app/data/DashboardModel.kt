package com.dailio.app.data

import com.dailio.core.BudgetStatus
import com.dailio.core.Budget
import com.dailio.core.CapBook
import com.dailio.core.Categories
import com.dailio.core.Category
import com.dailio.core.Dashboard
import com.dailio.core.DashboardCard
import com.dailio.core.FinancialPeriod
import com.dailio.core.Money
import com.dailio.core.Periods
import com.dailio.core.Summaries
import com.dailio.core.Tx
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

data class BudgetLine(val categoryId: String, val name: String, val spent: Money, val cap: Money?, val status: BudgetStatus)
data class DashboardModel(val period: FinancialPeriod, val label: YearMonth, val cards: List<DashboardCard>, val budget: List<BudgetLine>) {
    /** Key of this period's caps: the END month, e.g. "2026-12" for 27 Nov to 26 Dec. */
    val periodKey: String get() = label.toString()
}

/** Pure (no Android): builds the 5-card dashboard from the stored rows and the new flows through CoreBridge. */
object DashboardBuilder {
    fun build(
        oldRows: List<FinanceTransaction>, extras: List<Tx>, categories: List<Category>, caps: CapBook,
        salaryDay: Int, today: LocalDate, zone: ZoneId = ZoneId.systemDefault(),
    ): DashboardModel {
        val old = if (categories.isEmpty()) CoreBridge.toTxs(oldRows, zone) else CoreBridge.toTxsMapped(oldRows, categories, zone)
        val all = old + extras
        val period = Periods.periodFor(today, salaryDay)
        // Carry-forward: what each earlier period left (remaining after expenses, savings and obligations) opens the next one.
        var opening = Money.ZERO
        val first = all.minOfOrNull { it.countedOn }
        if (first != null && first < period.start) {
            var p = Periods.periodFor(first, salaryDay); var guard = 0
            while (p.start < period.start && guard++ < 1200) {
                opening = Summaries.carryForward(Summaries.summarize(p, all, categories, opening), false)
                p = Periods.next(p, salaryDay)
            }
        }
        val s = Summaries.summarize(period, all, categories, opening)
        val label = Periods.label(period)
        val key = label.toString()
        val names = categories.associate { it.id to it.name }
        val lines = (s.expensesByCategory.keys + categories.filter { caps.capFor(key, it.id) != null }.map { it.id }).distinct().map { id ->
            val spent = s.expensesByCategory[id] ?: Money.ZERO
            val cap = caps.capFor(key, id)
            BudgetLine(id, names[id] ?: id, spent, cap, Budget.status(spent, cap))
        }
        return DashboardModel(period, label, Dashboard.cards(s), lines)
    }
}
