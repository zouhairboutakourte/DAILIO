package com.dailio.app.data

import android.content.Context
import com.dailio.core.*
import java.io.File
import java.time.ZoneId
import java.util.UUID

/**
 * R1 universal import write path. Currency, period rule and kinds are parameters, never constants.
 * INCOME/EXPENSE rows are written to the legacy transactions table (never altered). Rows classified
 * SAVING / DEBT_PAYMENT / CREDIT_PAYMENT are held (listed in the preview, recorded in import_row)
 * because they need a destination (goal/daret/debt/notebook) the user must pick — never re-labeled.
 */
class UniversalImportService(private val helper: FinanceDatabase, private val context: Context, private val zone: ZoneId = ZoneId.systemDefault()) {
    private val ledger = LedgerStore(helper)
    private fun norm(s: String) = s.trim().lowercase(java.util.Locale.ROOT).replace(Regex("\\s+"), " ")
    private fun key(r: FinanceTransaction) = listOf(java.time.Instant.ofEpochMilli(r.occurredAt).atZone(zone).toLocalDate(), r.amountMinor, r.type, norm(r.description), norm(r.category)).joinToString("|")

    /** A row the write path can persist today: CONFIRMED/SUGGESTED (after user ok), INCOME or EXPENSE. */
    private fun writable(r: UniversalRow): Boolean {
        val amount = r.amount
        return (r.state == ImportState.CONFIRMED || r.state == ImportState.SUGGESTED) &&
            (r.kind == TxKind.INCOME || r.kind == TxKind.EXPENSE) && r.date != null && amount != null && amount.isPositive
    }

    data class UniversalPlan(
        val parsed: UniversalParsed, val currency: Currency, val periodRule: PeriodRule,
        val fresh: List<Pair<UniversalRow, FinanceTransaction>>, val duplicates: Int,
        val held: List<UniversalRow>, val needsAttention: List<UniversalRow>,
        val unknownCategories: Set<String>, val snapshot: List<FinanceTransaction>,
    ) {
        val totals: Map<Period, Money> get() = fresh.groupBy { periodRule.periodFor(it.first.date!!) }
            .mapValues { (_, r) -> r.fold(Money.ZERO) { a, b -> a + b.first.amount!! } }
    }

    fun plan(parsed: UniversalParsed, currency: Currency, periodRule: PeriodRule): UniversalPlan {
        val old = helper.all()
        val known = (old.map { it.category } + ledger.categories().map { it.name }).map(::norm).toSet()
        val counts = old.groupingBy(::key).eachCount().toMutableMap()
        var dup = 0
        val fresh = mutableListOf<Pair<UniversalRow, FinanceTransaction>>()
        val held = mutableListOf<UniversalRow>()
        val attention = mutableListOf<UniversalRow>()
        for (r in parsed.rows) {
            when {
                r.state == ImportState.REJECTED -> Unit
                writable(r) -> {
                    val ft = FinanceTransaction(
                        description = r.description.trim(), amountMinor = r.amount!!.centimes,
                        type = if (r.kind == TxKind.INCOME) TransactionType.INCOME else TransactionType.EXPENSE,
                        category = r.category.trim(), occurredAt = r.date!!.atTime(12, 0).atZone(zone).toInstant().toEpochMilli())
                    val k = key(ft); val n = counts[k] ?: 0
                    if (n > 0) { counts[k] = n - 1; dup++ } else fresh += r to ft
                }
                r.state == ImportState.CONFIRMED || r.state == ImportState.SUGGESTED -> held += r  // classified but needs a destination
                else -> attention += r                                                             // AMBIGUOUS / UNKNOWN: user decides
            }
        }
        return UniversalPlan(parsed, currency, periodRule, fresh, dup, held, attention,
            fresh.map { it.second.category }.filter { norm(it) !in known }.toSet(), old)
    }

    /** True when this exact file content was already imported and not undone (re-import adds 0 rows). */
    fun alreadyImported(fileSha256: String): Boolean = helper.readableDatabase
        .rawQuery("SELECT COUNT(*) FROM import_batch WHERE file_sha256 = ? AND undone = 0", arrayOf(fileSha256))
        .use { c -> c.moveToFirst() && c.getLong(0) > 0 }

    /** Atomic write: snapshot check, verified private backup, rows + v7 provenance in one transaction. */
    fun confirm(p: UniversalPlan, fileName: String, fileSha256: String, approved: Set<String>, failAfter: Int = -1): String {
        require(p.fresh.isNotEmpty()) { "Nothing new to import" }
        require(approved.containsAll(p.unknownCategories)) { "Approve unknown category names first" }
        val db = helper.writableDatabase
        val id = UUID.randomUUID().toString()
        db.beginTransaction()
        try {
            check(helper.all() == p.snapshot) { "Data changed; preview again" }
            val backup = BackupService.create(helper, java.time.LocalDateTime.now().toString()).first
            val dir = File(context.filesDir, "excel-backups").apply { check(exists() || mkdirs()) }
            val file = File(dir, "$id.json")
            java.io.FileOutputStream(file).use { it.write(backup.toByteArray(Charsets.UTF_8)); it.fd.sync() }
            check(BackupService.verify(file.readText()) == BackupService.verify(backup)) { "Backup verification failed" }
            db.execSQL("INSERT INTO import_batch(id, file_sha256, file_name, profile_id, created_at, row_count) VALUES(?,?,?,?,?,?)",
                arrayOf(id, fileSha256, fileName, p.parsed.candidate.profile.id, java.time.Instant.now().toString(), p.parsed.rows.size))
            val freshByLine = p.fresh.associate { it.first.line to it }
            p.parsed.rows.forEachIndexed { i, r ->
                if (r.state == ImportState.REJECTED) return@forEachIndexed
                if (i == failAfter) error("Synthetic failure")
                val txId = freshByLine[r.line]?.let { (_, ft) -> helper.insert(ft) }
                db.execSQL("INSERT INTO import_row(id, batch_id, sheet, row_ref, raw_json, tx_id, state) VALUES(?,?,?,?,?,?,?)",
                    arrayOf(UUID.randomUUID().toString(), id, p.parsed.candidate.sheet, r.line,
                        MiniJson.write(r.raw), txId, r.state.name))
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        return id
    }

    data class BatchInfo(val id: String, val fileName: String, val createdAt: String, val rowCount: Int, val undone: Boolean)
    fun batches(): List<BatchInfo> = helper.readableDatabase
        .rawQuery("SELECT id, file_name, created_at, row_count, undone FROM import_batch ORDER BY created_at DESC", null)
        .use { c -> buildList { while (c.moveToNext()) add(BatchInfo(c.getString(0), c.getString(1), c.getString(2), c.getInt(3), c.getInt(4) == 1)) } }

    /** Undo keeps its protection: if an imported row was edited afterwards, undo refuses. */
    fun undo(id: String): Int {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            val rows = helper.readableDatabase.rawQuery("SELECT tx_id FROM import_row WHERE batch_id = ? AND tx_id IS NOT NULL", arrayOf(id))
                .use { c -> buildList { while (c.moveToNext()) add(c.getLong(0)) } }
            check(rows.isNotEmpty()) { "Unknown import or nothing to undo" }
            val current = helper.all().associateBy { it.id }
            check(rows.all { current[it] != null }) { "Imported rows edited or deleted; undo refused to protect later work" }
            var count = 0
            rows.forEach { count += helper.delete(it) }
            db.execSQL("UPDATE import_batch SET undone = 1 WHERE id = ?", arrayOf(id))
            db.setTransactionSuccessful()
            return count
        } finally { db.endTransaction() }
    }
}
