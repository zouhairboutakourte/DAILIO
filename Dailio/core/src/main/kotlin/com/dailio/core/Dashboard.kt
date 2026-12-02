package com.dailio.core

/** The five dashboard cards, in display order. Labels are translated by the UI from [key]. */
data class DashboardCard(val key: String, val amount: Money)

object Dashboard {
    const val AVAILABLE = "solde_disponible"
    const val REAL_EXPENSES = "depenses_reelles"
    const val SAVINGS = "epargne_daret"
    const val OBLIGATIONS = "dettes_remboursements"
    const val REMAINING = "reste_apres_depenses_epargne"

    fun cards(s: Summary): List<DashboardCard> = listOf(
        DashboardCard(AVAILABLE, s.availableBalance),
        DashboardCard(REAL_EXPENSES, s.realExpenses),
        DashboardCard(SAVINGS, s.savings),
        DashboardCard(OBLIGATIONS, s.obligations),
        DashboardCard(REMAINING, s.remainingAfterAll),
    )
}

data class AlertKey(val periodId: String, val categoryId: String, val level: BudgetStatus)
data class BudgetAlert(val key: AlertKey, val spent: Money, val cap: Money)

/** Decides which 80% / over-cap notifications are due. Each (period, category, level) fires once. */
object AlertEngine {
    fun pending(
        periodId: String, spentByCategory: Map<String, Money>, caps: CapBook, alreadySent: Set<AlertKey>,
    ): List<BudgetAlert> = spentByCategory.mapNotNull { (cat, spent) ->
        val cap = caps.capFor(periodId, cat) ?: return@mapNotNull null
        val st = Budget.status(spent, cap)
        if (st != BudgetStatus.ATTENTION && st != BudgetStatus.EXCEEDED) return@mapNotNull null
        val key = AlertKey(periodId, cat, st)
        if (key in alreadySent) null else BudgetAlert(key, spent, cap)
    }
}
