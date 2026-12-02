package com.dailio.core

/**
 * Optional budgets. With [BudgetMode.NONE] (the default) there is nothing to exceed and nothing to
 * warn about: statistics, charts and forecasts never depend on a budget existing.
 * Works on legacy [Money] (2 decimals) and on [Amount] through minor units.
 */
data class BudgetPlan(
    val mode: BudgetMode = BudgetMode.NONE,
    /** Total cap per period id, in minor units of the profile currency. */
    val totals: Map<String, Long> = emptyMap(),
    /** Per-category caps per period id (minor units). */
    val perCategory: Map<CapKey, Long> = emptyMap(),
) {
    fun totalCap(periodId: String): Long? = if (mode == BudgetMode.TOTAL || mode == BudgetMode.BOTH) totals[periodId] else null
    fun categoryCap(periodId: String, categoryId: String): Long? =
        if (mode == BudgetMode.PER_CATEGORY || mode == BudgetMode.BOTH) perCategory[CapKey(periodId, categoryId)] else null

    fun withTotal(periodId: String, cap: Long?) = copy(totals = if (cap == null) totals - periodId else totals + (periodId to cap))
    fun withCategoryCap(periodId: String, categoryId: String, cap: Long?) =
        copy(perCategory = if (cap == null) perCategory - CapKey(periodId, categoryId) else perCategory + (CapKey(periodId, categoryId) to cap))

    fun totalStatus(periodId: String, spentMinor: Long): BudgetStatus = statusOf(spentMinor, totalCap(periodId))
    fun categoryStatus(periodId: String, categoryId: String, spentMinor: Long): BudgetStatus =
        statusOf(spentMinor, categoryCap(periodId, categoryId))

    /** Remaining minor units (negative when over). Null when there is no applicable cap. */
    fun remaining(periodId: String, spentMinor: Long): Long? = totalCap(periodId)?.let { it - spentMinor }

    companion object {
        fun statusOf(spent: Long, cap: Long?): BudgetStatus = Budget.status(Money(spent), cap?.let { Money(it) })
    }
}
