package com.dailio.app.data

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.dailio.core.Backup
import com.dailio.core.BackupDoc
import com.dailio.core.BackupException
import com.dailio.core.SqlPort

/** [SqlPort] over the app's SQLiteDatabase. */
class AndroidSqlPort(private val db: SQLiteDatabase) : SqlPort {
    private fun bind(args: List<Any?>): Array<Any?> = args.toTypedArray()
    override fun query(sql: String, args: List<Any?>): List<List<Any?>> =
        db.rawQuery(sql, args.map { it?.toString() }.toTypedArray()).use { c ->
            val out = ArrayList<List<Any?>>()
            while (c.moveToNext()) out += (0 until c.columnCount).map { i ->
                when (c.getType(i)) { Cursor.FIELD_TYPE_NULL -> null; Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
                    Cursor.FIELD_TYPE_STRING -> c.getString(i); else -> c.getString(i) }
            }
            out
        }
    override fun exec(sql: String, args: List<Any?>) { if (args.isEmpty()) db.execSQL(sql) else db.execSQL(sql, bind(args)) }
    override fun <T> inTransaction(block: () -> T): T {
        db.beginTransaction()
        try { val r = block(); db.setTransactionSuccessful(); return r } finally { db.endTransaction() }
    }
}

/** Backup file service used by Settings. Never overwrites app data: restore only fills an empty database. */
object BackupService {
    fun create(helper: FinanceDatabase, createdAt: String): Pair<String, Int> {
        val text = Backup.export(AndroidSqlPort(helper.readableDatabase), createdAt)
        val rows = Backup.parse(text).tables.sumOf { it.rows.size }
        return text to rows
    }
    fun verify(text: String): BackupDoc = Backup.parse(text)
    fun restore(helper: FinanceDatabase, text: String): Int {
        val doc = Backup.parse(text)
        Backup.restore(AndroidSqlPort(helper.writableDatabase), doc)
        return doc.tables.sumOf { it.rows.size }
    }
    fun existing(helper: FinanceDatabase): Map<String, Int> = Backup.existingCounts(AndroidSqlPort(helper.readableDatabase)).filterKeys { it != "setting" }
}

/** Excel Center: builds the .xlsx bytes from the app's data. Read-only. */
object ExcelService {
    fun build(
        oldRows: List<FinanceTransaction>, extras: List<com.dailio.core.Tx>, cats: List<com.dailio.core.Category>,
        capBook: com.dailio.core.CapBook, profile: com.dailio.core.UserProfile, today: java.time.LocalDate,
    ): Pair<ByteArray, Int> {
        val txs = DashboardBuilder.allTxs(oldRows, extras, cats)
        val model = DashboardBuilder.build(oldRows, extras, cats, capBook, profile.period, profile.periodLabelBy, today)
        val caps = model.budget.mapNotNull { b -> b.cap?.let { b.categoryId to it } }.toMap()
        return com.dailio.core.XlsxReport.build(profile, txs, cats, caps, today) to txs.size
    }
}
