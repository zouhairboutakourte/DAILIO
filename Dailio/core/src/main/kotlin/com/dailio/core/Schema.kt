package com.dailio.core

import java.sql.Connection

class Migration(val toVersion: Int, val statements: List<String>)

/** SQL schema (mirrored by the Room entities in the Android module). Money columns are INTEGER centimes. */
object Schema {
    val V1 = Migration(1, listOf(
        """CREATE TABLE category(
            id TEXT PRIMARY KEY, name TEXT NOT NULL UNIQUE,
            kind TEXT NOT NULL CHECK(kind IN ('NORMAL','SAVINGS','FAMILY')),
            is_default INTEGER NOT NULL DEFAULT 0, sort_order INTEGER NOT NULL DEFAULT 0)""",
        """CREATE TABLE tx(
            id TEXT PRIMARY KEY, date TEXT NOT NULL, effective_date TEXT,
            amount_centimes INTEGER NOT NULL CHECK(amount_centimes > 0),
            kind TEXT NOT NULL CHECK(kind IN ('INCOME','EXPENSE','SAVING','CREDIT_PAYMENT','DEBT_PAYMENT')),
            category_id TEXT REFERENCES category(id), description TEXT NOT NULL DEFAULT '',
            dedupe_key TEXT UNIQUE, created_at TEXT NOT NULL)""",
        "CREATE INDEX idx_tx_counted ON tx(COALESCE(effective_date, date))",
        """CREATE TABLE period_cap(
            period_id TEXT NOT NULL, category_id TEXT NOT NULL REFERENCES category(id),
            cap_centimes INTEGER NOT NULL CHECK(cap_centimes >= 0),
            PRIMARY KEY(period_id, category_id))""",
        "CREATE TABLE setting(key TEXT PRIMARY KEY, value TEXT NOT NULL)",
    ))
    val ALL = listOf(V1)
}

object Migrator {
    fun version(c: Connection): Int = c.createStatement().use { s -> s.executeQuery("PRAGMA user_version").use { it.next(); it.getInt(1) } }

    /** Applies pending migrations in order, each in one transaction. On failure that step rolls back. */
    fun migrate(c: Connection, migrations: List<Migration> = Schema.ALL): Int {
        c.createStatement().use { it.execute("PRAGMA foreign_keys=ON") }
        val sorted = migrations.sortedBy { it.toVersion }
        require(sorted.map { it.toVersion } == (1..sorted.size).toList()) { "migrations must be 1..N without gaps" }
        for (m in sorted) {
            if (m.toVersion <= version(c)) continue
            val auto = c.autoCommit
            c.autoCommit = false
            try {
                c.createStatement().use { s -> m.statements.forEach { s.execute(it) }; s.execute("PRAGMA user_version=${m.toVersion}") }
                c.commit()
            } catch (e: Exception) { c.rollback(); throw e } finally { c.autoCommit = auto }
        }
        return version(c)
    }
}
