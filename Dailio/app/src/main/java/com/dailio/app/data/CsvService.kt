package com.dailio.app.data

import com.dailio.core.Csv
import com.dailio.core.Dedupe
import com.dailio.core.RowError
import com.dailio.core.Tx
import com.dailio.core.TxKind
import java.time.ZoneId

/** What an import WOULD do. Nothing is written until [CsvService.apply] is called after the user confirms the preview. */
data class ImportPlan(
    val toInsert: List<FinanceTransaction>,
    val duplicates: Int,
    val conflicts: List<Tx>,          // same date+amount+kind as a stored row but different text: the user decides, never auto-added
    val unsupportedKinds: List<Tx>,   // savings/debt/carnet rows: not importable into the old table yet, reported not dropped silently
    val errors: List<RowError>,
    val defaultedCategory: Int,       // rows with no category that were stored as "Divers"
)

class CsvService(private val zone: ZoneId = ZoneId.systemDefault()) {

    /** Export of the existing records, original category text kept. Read-only. */
    fun export(rows: List<FinanceTransaction>, currency: com.dailio.core.Currency? = null): String = Csv.export(rows.sortedBy { it.occurredAt }.map {
        CoreBridge.toTx(it, zone).copy(categoryId = it.category)
    }, currency)

    fun plan(csv: String, existing: List<FinanceTransaction>, currency: com.dailio.core.Currency? = null): ImportPlan {
        val parsed = Csv.import(csv, currency)
        val supported = parsed.txs.filter { it.kind == TxKind.INCOME || it.kind == TxKind.EXPENSE }
        val unsupported = parsed.txs - supported.toSet()
        val cls = Dedupe.classify(supported, CoreBridge.toTxs(existing, zone))
        val errors = parsed.errors.toMutableList()
        var defaulted = 0
        val rows = cls.newTxs.mapNotNull { t ->
            if (t.description.isBlank()) { errors += RowError(0, "description required: ${t.date} ${t.amount.toPlainString()}"); return@mapNotNull null }
            val cat = t.categoryId?.takeIf { it.isNotBlank() } ?: "Divers".also { defaulted++ }
            FinanceTransaction(
                description = t.description, amountMinor = t.amount.centimes,
                type = if (t.kind == TxKind.INCOME) TransactionType.INCOME else TransactionType.EXPENSE,
                category = cat, occurredAt = t.date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli(),
            )
        }
        return ImportPlan(rows, cls.duplicates.size, cls.conflicts, unsupported, errors, defaulted)
    }

    /** One transaction: all rows or none. Only INSERTs into the old table; nothing is updated or deleted. */
    fun apply(helper: FinanceDatabase, plan: ImportPlan): Int {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            plan.toInsert.forEach { helper.insert(it) }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        return plan.toInsert.size
    }
}
