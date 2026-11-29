package com.dailio.core

enum class BudgetStatus { NO_CAP, OK, ATTENTION, EXCEEDED }

object Budget {
    /** NO_CAP if cap is null. EXCEEDED if spent > cap. ATTENTION if spent >= 80% of cap. Exact integer math. */
    fun status(spent: Money, cap: Money?): BudgetStatus {
        if (cap == null) return BudgetStatus.NO_CAP
        if (cap.centimes <= 0L) return if (spent.centimes > 0L) BudgetStatus.EXCEEDED else BudgetStatus.OK
        if (spent > cap) return BudgetStatus.EXCEEDED
        if (Math.multiplyExact(spent.centimes, 100L) >= Math.multiplyExact(cap.centimes, 80L)) return BudgetStatus.ATTENTION
        return BudgetStatus.OK
    }

    /** True only when status moves up into ATTENTION or EXCEEDED (one notification per crossing). */
    fun shouldNotify(before: BudgetStatus, after: BudgetStatus): Boolean =
        after.ordinal > before.ordinal && (after == BudgetStatus.ATTENTION || after == BudgetStatus.EXCEEDED)
}

data class CapKey(val periodId: String, val categoryId: String)

/** Caps per (period, category). Immutable: changing one period returns a new book and never touches another. */
data class CapBook(val caps: Map<CapKey, Money> = emptyMap()) {
    fun capFor(periodId: String, categoryId: String): Money? = caps[CapKey(periodId, categoryId)]
    fun withCap(periodId: String, categoryId: String, cap: Money?): CapBook =
        CapBook(if (cap == null) caps - CapKey(periodId, categoryId) else caps + (CapKey(periodId, categoryId) to cap))
    /** Independent copy of one period's caps into another (a starting point the user then edits). */
    fun copyPeriod(fromId: String, toId: String): CapBook {
        val copied = caps.filterKeys { it.periodId == fromId }.map { (k, v) -> CapKey(toId, k.categoryId) to v }
        return CapBook(caps.filterKeys { it.periodId != toId } + copied)
    }
}
