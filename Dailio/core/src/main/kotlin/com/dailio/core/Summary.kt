package com.dailio.core

import java.time.LocalDate

enum class TxKind { INCOME, EXPENSE, SAVING, CREDIT_PAYMENT, DEBT_PAYMENT }
enum class CategoryKind { NORMAL, SAVINGS, FAMILY }

data class Category(val id: String, val name: String, val kind: CategoryKind = CategoryKind.NORMAL)

/** [amount] is always positive; the kind gives the direction. [effectiveDate] decides which period counts it. */
data class Tx(
    val id: String,
    val date: LocalDate,
    val amount: Money,
    val kind: TxKind,
    val categoryId: String? = null,
    val description: String = "",
    val effectiveDate: LocalDate? = null,
) {
    init { require(amount.isPositive) { "amount must be positive" } }
    val countedOn: LocalDate get() = effectiveDate ?: date
}

/**
 * Dashboard figures (user decision, Nov 29): daret and savings are NOT consumption expenses, and the
 * remaining cash is reduced by savings actually paid and by obligations (credit notebook + debts) paid.
 * The app imposes no savings strategy: a user with no savings or daret simply sees zeros.
 */
data class Summary(
    val income: Money,                 // real income only (never opening balance / carry-forward)
    val openingBalance: Money,         // carried in, shown separately
    val availableBalance: Money,       // "Solde disponible" = opening + income
    val expensesByCategory: Map<String, Money>,
    val realExpenses: Money,           // "Depenses reelles": normal + family categories, no savings, no debt
    val savings: Money,                // "Epargne / Daret": recorded independently, only what was actually paid
    val creditPayments: Money,         // carnet de credit payments
    val debtPayments: Money,           // creditor repayments
    val obligations: Money,            // "Dettes et remboursements" = credit + debt payments
    val remainingAfterAll: Money,      // "Reste apres depenses et epargne" = available - real expenses - savings - obligations
    val periodNet: Money,              // income - all outflows, without the opening balance
    val savingsRateBp: Long?,          // savings / income in basis points, null if no income
)

object Summaries {
    fun summarize(
        period: FinancialPeriod,
        txs: List<Tx>,
        categories: List<Category>,
        opening: Money = Money.ZERO,
    ): Summary {
        val kindOf = categories.associate { it.id to it.kind }
        var income = Money.ZERO; var expenses = Money.ZERO; var savings = Money.ZERO
        var credit = Money.ZERO; var debt = Money.ZERO
        val byCat = linkedMapOf<String, Money>()
        for (t in txs) {
            if (t.countedOn !in period) continue
            when (t.kind) {
                TxKind.INCOME -> income += t.amount
                TxKind.SAVING -> savings += t.amount
                TxKind.CREDIT_PAYMENT -> credit += t.amount
                TxKind.DEBT_PAYMENT -> debt += t.amount
                TxKind.EXPENSE -> {
                    val cid = t.categoryId ?: "uncategorized"
                    byCat[cid] = (byCat[cid] ?: Money.ZERO) + t.amount
                    if (kindOf[cid] == CategoryKind.SAVINGS) savings += t.amount else expenses += t.amount
                }
            }
        }
        val obligations = credit + debt
        val available = opening + income
        val outflows = expenses + savings + obligations
        return Summary(income, opening, available, byCat, expenses, savings, credit, debt, obligations,
            available - outflows, income - outflows, savings.ratioBp(income))
    }

    /** Carry-forward into the next period. 0 if the user says nothing remained. */
    fun carryForward(s: Summary, userSaidNothingRemained: Boolean): Money =
        if (userSaidNothingRemained) Money.ZERO else s.remainingAfterAll
}
