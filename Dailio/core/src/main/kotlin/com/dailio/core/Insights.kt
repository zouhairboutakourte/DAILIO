package com.dailio.core

import java.time.LocalDate
import java.time.temporal.ChronoUnit

data class CategoryShare(val categoryId: String, val amount: Money, val shareBp: Long)
data class DayBar(val date: LocalDate, val amount: Money)

/** Everything here needs no budget. Only real expenses count (no savings, no obligations), like the dashboard card. */
data class Insights(
    val period: FinancialPeriod,
    val daysElapsed: Int,
    val daysTotal: Int,
    val total: Money,
    val shares: List<CategoryShare>,        // largest first
    val daily: List<DayBar>,                // one bar per elapsed day, oldest first
    val dailyAverage: Money,
    val projected: Money,                   // average * total days (simple, honest projection); equals total when the period is over
    val previousTotal: Money?,              // same measure for the previous period, null if it had no data
    val changeBp: Long?,                    // (total - previous) / previous, null if no previous
    val biggest: Tx?,
    val noSpendDays: Int,
)

object InsightsEngine {
    private fun isReal(t: Tx, kindOf: Map<String, CategoryKind>) =
        t.kind == TxKind.EXPENSE && kindOf[t.categoryId ?: "uncategorized"] != CategoryKind.SAVINGS

    fun build(rule: PeriodRule, today: LocalDate, txs: List<Tx>, categories: List<Category>): Insights {
        val kindOf = categories.associate { it.id to it.kind }
        val p = rule.periodFor(today)
        val period = FinancialPeriod(p.start, p.endInclusive)
        val real = txs.filter { isReal(it, kindOf) }
        val inPeriod = real.filter { it.countedOn in period }
        val total = inPeriod.fold(Money.ZERO) { a, t -> a + t.amount }
        val daysTotal = (ChronoUnit.DAYS.between(p.start, p.endInclusive) + 1).toInt()
        val last = if (today.isAfter(p.endInclusive)) p.endInclusive else today
        val elapsed = (ChronoUnit.DAYS.between(p.start, last) + 1).toInt().coerceIn(1, daysTotal)
        val byCat = linkedMapOf<String, Money>()
        for (t in inPeriod) { val c = t.categoryId ?: "uncategorized"; byCat[c] = (byCat[c] ?: Money.ZERO) + t.amount }
        val shares = byCat.entries.sortedByDescending { it.value.centimes }
            .map { CategoryShare(it.key, it.value, it.value.ratioBp(total) ?: 0L) }
        val byDay = inPeriod.groupBy { it.countedOn }.mapValues { e -> e.value.fold(Money.ZERO) { a, t -> a + t.amount } }
        val daily = (0 until elapsed).map { i -> p.start.plusDays(i.toLong()).let { DayBar(it, byDay[it] ?: Money.ZERO) } }
        val avg = Money(total.centimes / elapsed)
        val projected = if (elapsed >= daysTotal) total else Money(Math.multiplyExact(total.centimes / elapsed, daysTotal.toLong()) + (total.centimes % elapsed) * daysTotal / elapsed)
        val prev = rule.previous(p)
        val prevTx = real.filter { !it.countedOn.isBefore(prev.start) && !it.countedOn.isAfter(prev.endInclusive) }
        val prevTotal = if (prevTx.isEmpty()) null else prevTx.fold(Money.ZERO) { a, t -> a + t.amount }
        val change = prevTotal?.takeIf { it.isPositive }?.let { (total - it).ratioBp(it) }
        return Insights(period, elapsed, daysTotal, total, shares, daily, avg, projected, prevTotal, change,
            inPeriod.maxByOrNull { it.amount }, daily.count { it.amount.isZero })
    }
}
