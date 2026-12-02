package com.dailio.app.data

import com.dailio.core.Money
import com.dailio.core.Tx
import com.dailio.core.TxKind
import java.time.Instant
import java.time.ZoneId

/**
 * Phase A bridge: lets the new Financial Core read the existing records without changing them.
 * The old table (transactions) stays the single source of truth; nothing is copied or duplicated.
 */
object CoreBridge {
    fun toMoney(minor: Long): Money = Money(minor)

    fun toTx(row: FinanceTransaction, zone: ZoneId = ZoneId.systemDefault()): Tx = Tx(
        id = row.id.toString(),
        date = Instant.ofEpochMilli(row.occurredAt).atZone(zone).toLocalDate(),
        amount = Money(row.amountMinor),
        kind = when (row.type) {
            TransactionType.INCOME -> TxKind.INCOME
            TransactionType.EXPENSE -> TxKind.EXPENSE
        },
        categoryId = row.category.trim().lowercase(),
        description = row.description,
    )

    fun toTxs(rows: List<FinanceTransaction>, zone: ZoneId = ZoneId.systemDefault()): List<Tx> =
        rows.map { toTx(it, zone) }

    /**
     * Old income/expense rows + the new flows (savings, debt payments, carnet payments).
     * The new flows can only change Savings and Obligations; they never alter income or real expenses.
     */
    fun combine(oldRows: List<FinanceTransaction>, extra: List<Tx>, zone: ZoneId = ZoneId.systemDefault()): List<Tx> =
        toTxs(oldRows, zone) + extra

    /**
     * Phase C: same rows, but the old free-text category is mapped to a known category id by name (case and accent
     * insensitive). No match -> null = "uncategorized". Only the Tx copy changes; the stored row is never rewritten.
     * Income/expense amounts and dates are identical to [toTxs].
     */
    fun toTxsMapped(rows: List<FinanceTransaction>, known: List<com.dailio.core.Category>, zone: ZoneId = ZoneId.systemDefault()): List<Tx> =
        rows.map { r -> toTx(r, zone).copy(categoryId = com.dailio.core.Categories.resolve(r.category, known)) }
}
