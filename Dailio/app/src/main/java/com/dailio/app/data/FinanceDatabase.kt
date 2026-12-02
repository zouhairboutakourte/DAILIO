package com.dailio.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.dailio.core.LedgerSchema
import java.io.File

class FinanceDatabase(context: Context) : SQLiteOpenHelper(
    context.applicationContext, DATABASE_NAME, null, DATABASE_VERSION
) {
    init { backupBeforeUpgrade(context) }

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE transactions (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                description TEXT NOT NULL,
                amount_minor INTEGER NOT NULL CHECK(amount_minor > 0),
                type TEXT NOT NULL CHECK(type IN ('INCOME', 'EXPENSE')),
                category TEXT NOT NULL,
                occurred_at INTEGER NOT NULL CHECK(occurred_at > 0)
            )""".trimIndent()
        )
        db.execSQL("CREATE INDEX idx_transactions_occurred_at ON transactions(occurred_at)")
        db.execSQL("CREATE INDEX idx_transactions_type_date ON transactions(type, occurred_at)")
        LedgerSchema.V2.forEach { db.execSQL(it) }
        LedgerSchema.V3.forEach { db.execSQL(it) }
        LedgerSchema.V4.forEach { db.execSQL(it) }
        LedgerSchema.V5.forEach { db.execSQL(it) }
        LedgerSchema.V6.forEach { db.execSQL(it) }
        LedgerSchema.V7.forEach { db.execSQL(it) }
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Additive only. SQLiteOpenHelper runs this in one transaction: if any statement fails, everything
        // rolls back and the database stays at the old version with all rows untouched.
        if (oldVersion < 2) LedgerSchema.V2.forEach { db.execSQL(it) }
        if (oldVersion < 3) LedgerSchema.V3.forEach { db.execSQL(it) }
        if (oldVersion < 4) LedgerSchema.V4.forEach { db.execSQL(it) }
        if (oldVersion < 5) LedgerSchema.V5.forEach { db.execSQL(it) }
        if (oldVersion < 6) LedgerSchema.V6.forEach { db.execSQL(it) }
        if (oldVersion < 7) LedgerSchema.V7.forEach { db.execSQL(it) }
    }

    fun insert(transaction: FinanceTransaction): Long {
        val values = ContentValues().apply {
            put("description", transaction.description.trim())
            put("amount_minor", transaction.amountMinor)
            put("type", transaction.type.name)
            put("category", transaction.category.trim())
            put("occurred_at", transaction.occurredAt)
        }
        return writableDatabase.insertOrThrow("transactions", null, values)
    }

    /** UPDATE of existing columns only (no schema change). Returns the number of rows changed (1 or 0). */
    fun update(transaction: FinanceTransaction): Int {
        val values = ContentValues().apply {
            put("description", transaction.description.trim())
            put("amount_minor", transaction.amountMinor)
            put("type", transaction.type.name)
            put("category", transaction.category.trim())
            put("occurred_at", transaction.occurredAt)
        }
        return writableDatabase.update("transactions", values, "id = ?", arrayOf(transaction.id.toString()))
    }

    fun delete(id: Long): Int =
        writableDatabase.delete("transactions", "id = ?", arrayOf(id.toString()))

    fun all(): List<FinanceTransaction> {
        val result = mutableListOf<FinanceTransaction>()
        readableDatabase.query(
            "transactions",
            arrayOf("id", "description", "amount_minor", "type", "category", "occurred_at"),
            null, null, null, null, "occurred_at DESC, id DESC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result += FinanceTransaction(
                    id = cursor.getLong(0),
                    description = cursor.getString(1),
                    amountMinor = cursor.getLong(2),
                    type = TransactionType.valueOf(cursor.getString(3)),
                    category = cursor.getString(4),
                    occurredAt = cursor.getLong(5)
                )
            }
        }
        return result
    }

    companion object {
        const val DATABASE_NAME = "dailio_finance.db"

        /**
         * Before the first open at a newer version, copy the old database file next to itself
         * (dailio_finance.db.bak-v1). Never overwrites an existing backup. If the copy fails we stop
         * here rather than migrate without a backup.
         */
        internal fun backupBeforeUpgrade(context: Context) {
            val file = context.applicationContext.getDatabasePath(DATABASE_NAME)
            if (!file.exists()) return
            val version = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { it.version }
            if (version in 1 until DATABASE_VERSION) {
                val target = File(file.parentFile, "$DATABASE_NAME.bak-v$version")
                if (!target.exists()) {
                    file.copyTo(target)
                    check(target.length() == file.length()) { "Database backup is incomplete; migration stopped." }
                }
            }
        }
        const val DATABASE_VERSION = 7
    }
}
