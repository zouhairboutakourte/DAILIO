package com.dailio.app.data

import android.content.Context
import com.dailio.core.*
import java.io.File
import java.time.ZoneId
import java.util.UUID
import org.json.JSONObject

/**
 * R1 universal import write path. Currency, period rule and kinds are parameters, never constants.
 * INCOME/EXPENSE rows are written to the legacy transactions table (never altered). Rows classified
 * SAVING / DEBT_PAYMENT / CREDIT_PAYMENT get a user-picked destination (goal/debt/daret/notebook)
 * written via ImportWrite inside the SAME transaction, with provenance markers; Skip writes nothing.
 * No destination row is ever re-labeled EXPENSE, and none counts as consumption anywhere.
 */
class UniversalImportService(private val helper: FinanceDatabase, private val context: Context, private val zone: ZoneId = ZoneId.systemDefault()) {
    private val ledger = LedgerStore(helper)
    private fun norm(s: String) = s.trim().lowercase(java.util.Locale.ROOT).replace(Regex("\\s+"), " ")
    private fun key(r: FinanceTransaction) = listOf(java.time.Instant.ofEpochMilli(r.occurredAt).atZone(zone).toLocalDate(), r.amountMinor, r.type, norm(r.description), norm(r.category)).joinToString("|")
    private fun destKey(date: java.time.LocalDate, amountMinor: Long, kind: TxKind, description: String) =
        listOf(date, amountMinor, kind, norm(description)).joinToString("|")

    /** A row the write path can persist today: CONFIRMED/SUGGESTED (after user ok), INCOME or EXPENSE. */
    private fun writable(r: UniversalRow): Boolean {
        val amount = r.amount
        return (r.state == ImportState.CONFIRMED || r.state == ImportState.SUGGESTED) &&
            (r.kind == TxKind.INCOME || r.kind == TxKind.EXPENSE) && r.date != null && amount != null && amount.isPositive
    }

    /** A classified held-kind row (SAVING / DEBT_PAYMENT / CREDIT_PAYMENT) awaiting a destination choice. */
    private fun heldKind(r: UniversalRow): Boolean {
        val amount = r.amount
        return (r.state == ImportState.CONFIRMED || r.state == ImportState.SUGGESTED) &&
            (r.kind == TxKind.SAVING || r.kind == TxKind.DEBT_PAYMENT || r.kind == TxKind.CREDIT_PAYMENT) &&
            r.date != null && amount != null && amount.isPositive
    }

    data class UniversalPlan(
        val parsed: UniversalParsed, val currency: Currency, val periodRule: PeriodRule,
        val fresh: List<Pair<UniversalRow, FinanceTransaction>>, val duplicates: Int,
        val held: List<UniversalRow>, val needsAttention: List<UniversalRow>,
        val unknownCategories: Set<String>, val snapshot: List<FinanceTransaction>,
        val destSnap: DestinationSnapshot, val suggestions: Map<Int, ImportDestination>,
    ) {
        val totals: Map<Period, Money> get() = fresh.groupBy { periodRule.periodFor(it.first.date!!) }
            .mapValues { (_, r) -> r.fold(Money.ZERO) { a, b -> a + b.first.amount!! } }
    }

    fun plan(parsed: UniversalParsed, currency: Currency, periodRule: PeriodRule,
             kindOverrides: Map<Int, TxKind> = emptyMap()): UniversalPlan {
        val old = helper.all()
        val known = (old.map { it.category } + ledger.categories().map { it.name }).map(::norm).toSet()
        val counts = old.groupingBy(::key).eachCount().toMutableMap()
        val port = AndroidSqlPort(helper.readableDatabase)
        val destSnap = ImportWrite.readSnapshot(port)
        val destCounts = ImportWrite.readDestinationTxs(port)
            .groupingBy { destKey(it.date, it.amount.centimes, it.kind, it.description.orEmpty()) }.eachCount().toMutableMap()
        var dup = 0
        val fresh = mutableListOf<Pair<UniversalRow, FinanceTransaction>>()
        val held = mutableListOf<UniversalRow>()
        val attention = mutableListOf<UniversalRow>()
        val suggestions = mutableMapOf<Int, ImportDestination>()
        for (r in parsed.rows) {
            // Review fix: an UNKNOWN-kind row the user explicitly marked INCOME/EXPENSE becomes writable
            // through the same dedupe path as any classified row. The engine itself still never guesses,
            // and an override touches ONLY UNKNOWN-kind rows, never an already classified one.
            val ov = kindOverrides[r.line]
            val kindFixed = r.state == ImportState.UNKNOWN && r.kind == null &&
                (ov == TxKind.INCOME || ov == TxKind.EXPENSE) && r.date != null &&
                r.amount?.let { it.isPositive } == true
            val effKind = if (kindFixed) ov else r.kind
            when {
                r.state == ImportState.REJECTED -> Unit
                writable(r) || kindFixed -> {
                    val ft = FinanceTransaction(
                        description = r.description.trim(), amountMinor = r.amount!!.centimes,
                        type = if (effKind == TxKind.INCOME) TransactionType.INCOME else TransactionType.EXPENSE,
                        category = r.category.trim(), occurredAt = r.date!!.atTime(12, 0).atZone(zone).toInstant().toEpochMilli())
                    val k = key(ft); val n = counts[k] ?: 0
                    if (n > 0) { counts[k] = n - 1; dup++ } else fresh += r to ft
                }
                heldKind(r) -> {
                    val k = destKey(r.date!!, r.amount!!.centimes, r.kind!!, r.description.trim())
                    val n = destCounts[k] ?: 0
                    if (n > 0) { destCounts[k] = n - 1; dup++ } else {
                        held += r
                        ImportDestinations.suggest(r, destSnap)?.let { suggestions[r.line] = it }
                    }
                }
                r.state == ImportState.CONFIRMED || r.state == ImportState.SUGGESTED -> held += r  // classified but needs a destination
                else -> attention += r                                                             // AMBIGUOUS / UNKNOWN: user decides
            }
        }
        return UniversalPlan(parsed, currency, periodRule, fresh, dup, held, attention,
            fresh.map { it.second.category }.filter { norm(it) !in known }.toSet(), old, destSnap, suggestions)
    }

    /** True when this exact file content was already imported and not undone (re-import adds 0 rows). */
    fun alreadyImported(fileSha256: String): Boolean = helper.readableDatabase
        .rawQuery("SELECT COUNT(*) FROM import_batch WHERE file_sha256 = ? AND undone = 0", arrayOf(fileSha256))
        .use { c -> c.moveToFirst() && c.getLong(0) > 0 }

    /** import_row.raw_json carries the undo payload as a MiniJson object (state keeps the v7 CHECK):
     *  transaction rows: {"tx":[description,amountMinor,type,category,occurredAt],"raw":[...]};
     *  destination rows: {"dest":["table",amountMinor,"paidOn","monthOr-"],"raw":[...]}.
     *  Undo compares the stored expectation with the live row and refuses on ANY edit, the same
     *  protection the legacy ExcelImportService had (its expectation lived in a setting row). */
    private fun txRawJson(ft: FinanceTransaction, r: UniversalRow): String =
        MiniJson.write(mapOf("tx" to listOf(ft.description, ft.amountMinor, ft.type.name, ft.category, ft.occurredAt), "raw" to r.raw))
    private fun destRawJson(table: String, r: UniversalRow, month: String): String =
        MiniJson.write(mapOf("dest" to listOf(table, r.amount!!.centimes, r.date!!.toString(), month), "raw" to r.raw))

    /**
     * Atomic write: snapshot check, verified private backup, rows + destination rows + v7 provenance
     * in ONE transaction. [destinations]: line -> user-picked destination for held-kind rows
     * (Skip or a missing entry writes nothing and keeps tx_id NULL).
     */
    fun confirm(p: UniversalPlan, fileName: String, fileSha256: String, approved: Set<String>,
                destinations: Map<Int, ImportDestination> = emptyMap(), failAfter: Int = -1): String {
        require(p.fresh.isNotEmpty() || destinations.values.any { it !is ImportDestination.Skip }) { "Nothing new to import" }
        require(approved.containsAll(p.unknownCategories)) { "Approve unknown category names first" }
        val db = helper.writableDatabase
        val port = AndroidSqlPort(db)
        val id = UUID.randomUUID().toString()
        db.beginTransaction()
        try {
            check(helper.all() == p.snapshot) { "Data changed; preview again" }
            val liveSnap = ImportWrite.readSnapshot(port)
            val backup = BackupService.create(helper, java.time.LocalDateTime.now().toString()).first
            val dir = File(context.filesDir, "excel-backups").apply { check(exists() || mkdirs()) }
            val file = File(dir, "$id.json")
            java.io.FileOutputStream(file).use { it.write(backup.toByteArray(Charsets.UTF_8)); it.fd.sync() }
            check(BackupService.verify(file.readText()) == BackupService.verify(backup)) { "Backup verification failed" }
            db.execSQL("INSERT INTO import_batch(id, file_sha256, file_name, profile_id, created_at, row_count) VALUES(?,?,?,?,?,?)",
                arrayOf(id, fileSha256, fileName, p.parsed.candidate.profile.id, java.time.Instant.now().toString(), p.parsed.rows.size))
            val freshByLine = p.fresh.associate { it.first.line to it }
            val heldByLine = p.held.associateBy { it.line }
            p.parsed.rows.forEachIndexed { i, r ->
                if (r.state == ImportState.REJECTED) return@forEachIndexed
                if (i == failAfter) error("Synthetic failure")
                val heldRow = heldByLine[r.line]
                val dest = heldRow?.let { destinations[it.line] }
                var txId: Long? = null
                var rawJson = MiniJson.write(r.raw)
                when {
                    dest == null || dest is ImportDestination.Skip -> txId = freshByLine[r.line]?.let { (_, ft) ->
                        rawJson = txRawJson(ft, r)
                        helper.insert(ft)
                    }
                    else -> {
                        val err = ImportDestinations.validate(dest, liveSnap)
                        check(err == null) { "Invalid destination for line ${r.line}: $err" }
                        val w = ImportWrite.writeRow(port, id, r, dest, p.currency)
                        txId = w.entityId
                        rawJson = when (dest) {
                            is ImportDestination.Daret -> destRawJson("daret_payment", r, dest.month)
                            is ImportDestination.Goal -> destRawJson("goal_contribution", r, "-")
                            is ImportDestination.Debt -> destRawJson("debt_payment", r, "-")
                            is ImportDestination.Notebook -> destRawJson("notebook_entry", r, "-")
                            else -> rawJson
                        }
                    }
                }
                db.execSQL("INSERT INTO import_row(id, batch_id, sheet, row_ref, raw_json, tx_id, state) VALUES(?,?,?,?,?,?,?)",
                    arrayOf(UUID.randomUUID().toString(), id, p.parsed.candidate.sheet, r.line,
                        rawJson, txId, r.state.name))
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        return id
    }

    data class BatchInfo(val id: String, val fileName: String, val createdAt: String, val rowCount: Int, val undone: Boolean)
    fun batches(): List<BatchInfo> = helper.readableDatabase
        .rawQuery("SELECT id, file_name, created_at, row_count, undone FROM import_batch ORDER BY created_at DESC", null)
        .use { c -> buildList { while (c.moveToNext()) add(BatchInfo(c.getString(0), c.getString(1), c.getString(2), c.getInt(3), c.getInt(4) == 1)) } }

    data class LegacyBatchInfo(val id: String, val rowCount: Int, val backupFile: String)

    /** Pre-R1 imports stored their undo payload in the setting table as `excel.batch.<id>`
     *  (rows JSON + backup file name; no import_batch/import_row, no file hash). Listed here so an
     *  old import can still be removed with one tap, then re-imported fresh. */
    fun legacyBatches(): List<LegacyBatchInfo> = helper.readableDatabase
        .rawQuery("SELECT key, value FROM setting WHERE key LIKE 'excel.batch.%' ORDER BY rowid DESC", null)
        .use { c -> buildList {
            while (c.moveToNext()) {
                val o = runCatching { JSONObject(c.getString(1)) }.getOrNull() ?: continue
                add(LegacyBatchInfo(c.getString(0).removePrefix("excel.batch."),
                    o.optJSONArray("rows")?.length() ?: 0, o.optString("backup")))
            }
        } }

    /** Legacy undo, byte-compatible with the pre-R1 ExcelImportService payload: refuse if any
     *  imported row was edited afterwards (a row the user deleted manually is simply skipped),
     *  delete exactly the batch's rows, drop the setting row. One transaction for everything. */
    fun undoLegacy(id: String): Int {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            val json = ledger.getSetting("excel.batch.$id") ?: error("Unknown import")
            val a = JSONObject(json).getJSONArray("rows")
            val expected = (0 until a.length()).map { decodeLegacyRow(a.getJSONObject(it)) }
            val current = helper.all().associateBy { it.id }
            check(expected.all { current[it.id] == null || current[it.id] == it }) { "Imported rows edited; undo refused to protect later work" }
            var count = 0
            expected.forEach { count += helper.delete(it.id) }
            db.delete("setting", "key = ?", arrayOf("excel.batch.$id"))
            db.setTransactionSuccessful()
            return count
        } finally { db.endTransaction() }
    }

    private fun decodeLegacyRow(j: JSONObject) = FinanceTransaction(j.getLong("id"), j.getString("description"),
        j.getLong("amount"), TransactionType.valueOf(j.getString("type")), j.getString("category"), j.getLong("at"))

    /** Undo keeps its protection: if any imported row (transaction or destination entity) was edited
     *  afterwards, undo refuses and rolls back. One transaction for everything. */
    fun undo(id: String): Int {
        val db = helper.writableDatabase
        val port = AndroidSqlPort(db)
        db.beginTransaction()
        try {
            data class RowRef(val txId: Long, val txExpect: List<Any?>?, val destExpect: List<Any?>?)
            val rows = helper.readableDatabase.rawQuery("SELECT tx_id, raw_json FROM import_row WHERE batch_id = ? AND tx_id IS NOT NULL", arrayOf(id))
                .use { c -> buildList {
                    while (c.moveToNext()) {
                        val raw = c.getString(1)
                        val obj = if (raw.startsWith("{")) MiniJson.parse(raw) as? Map<*, *> else null
                        @Suppress("UNCHECKED_CAST")
                        add(RowRef(c.getLong(0), obj?.get("tx") as? List<Any?>, obj?.get("dest") as? List<Any?>))
                    }
                } }
            check(rows.isNotEmpty()) { "Unknown import or nothing to undo" }
            val legacy = rows.filter { it.destExpect == null }
            val destRows = rows.filter { it.destExpect != null }
            val current = helper.all().associateBy { it.id }
            check(legacy.all { ref ->
                val live = current[ref.txId] ?: return@all false
                ref.txExpect == null || listOf<Any?>(live.description, live.amountMinor, live.type.name, live.category, live.occurredAt) == ref.txExpect
            }) { "Imported rows edited or deleted; undo refused to protect later work" }
            val daretExpect = mutableListOf<ImportWrite.DaretExpectation>()
            var markedExpected = 0
            for (d in destRows) {
                val parts = d.destExpect!!
                check(parts.size == 4) { "Corrupt import_row raw_json" }
                val table = parts[0] as String
                if (table == "daret_payment") {
                    daretExpect += ImportWrite.DaretExpectation(d.txId, (parts[1] as Number).toLong(), parts[2] as String, parts[3] as String)
                } else {
                    check(table == "goal_contribution" || table == "debt_payment" || table == "notebook_entry") { "Corrupt import_row raw_json" }
                    markedExpected++
                }
            }
            check(ImportWrite.markedCount(port, id) == markedExpected) { "Imported destination rows edited or deleted; undo refused to protect later work" }
            var count = 0
            legacy.forEach { count += helper.delete(it.txId) }
            count += ImportWrite.undoMarked(port, id)
            count += ImportWrite.undoDaretRows(port, daretExpect)
            db.execSQL("UPDATE import_batch SET undone = 1 WHERE id = ?", arrayOf(id))
            db.setTransactionSuccessful()
            return count
        } finally { db.endTransaction() }
    }
}
