package com.dailio.core

import java.time.YearMonth

data class Debt(val id: String, val name: String, val remaining: Money)
data class DebtPayment(val debtId: String, val amount: Money)
data class PlanMonth(val month: YearMonth, val payments: List<DebtPayment>, val totalRemainingAfter: Money)
data class DebtPlan(val months: List<PlanMonth>, val endMonth: YearMonth?)

object DebtPlanner {
    /** Monthly capacity from RECURRING figures only. One-off income must not be passed in here. */
    fun capacity(recurringIncome: Money, plannedExpenses: Money, daret: Money, emergencyContribution: Money): Money {
        val c = recurringIncome - plannedExpenses - daret - emergencyContribution
        return if (c.isNegative) Money.ZERO else c
    }

    /** Snowball: smallest remaining first; extra capacity rolls to the next debt. Recompute by calling again. */
    fun snowball(debts: List<Debt>, monthlyCapacity: Money, start: YearMonth, maxMonths: Int = 600): DebtPlan {
        val open = debts.filter { it.remaining.isPositive }
            .sortedWith(compareBy<Debt>({ it.remaining.centimes }, { it.name }, { it.id }))
        if (open.isEmpty()) return DebtPlan(emptyList(), null)
        if (!monthlyCapacity.isPositive) return DebtPlan(emptyList(), null)
        val rem = open.associate { it.id to it.remaining }.toMutableMap()
        val months = mutableListOf<PlanMonth>()
        var m = start
        while (rem.values.any { it.isPositive } && months.size < maxMonths) {
            var avail = monthlyCapacity
            val pays = mutableListOf<DebtPayment>()
            for (d in open) {
                val r = rem.getValue(d.id)
                if (!r.isPositive || !avail.isPositive) continue
                val p = if (r < avail) r else avail
                pays += DebtPayment(d.id, p); rem[d.id] = r - p; avail -= p
            }
            months += PlanMonth(m, pays, rem.values.fold(Money.ZERO) { a, b -> a + b })
            m = m.plusMonths(1)
        }
        val done = rem.values.none { it.isPositive }
        return DebtPlan(months, if (done) months.last().month else null)
    }
}
