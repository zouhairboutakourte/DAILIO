package com.dailio.core

import java.security.MessageDigest

/** Minimal database port so the same backup code runs on Android (SQLiteDatabase) and in JVM tests (JDBC). */
interface SqlPort {
    /** Rows as lists of Long, String or null. */
    fun query(sql: String, args: List<Any?> = emptyList()): List<List<Any?>>
    fun exec(sql: String, args: List<Any?> = emptyList())
    fun <T> inTransaction(block: () -> T): T
}

class BackupException(message: String) : Exception(message)

data class BackupTable(val name: String, val columns: List<String>, val rows: List<List<Any?>>)
data class BackupDoc(val schema: Int, val createdAt: String, val tables: List<BackupTable>) {
    fun count(table: String) = tables.firstOrNull { it.name == table }?.rows?.size ?: 0
}

/**
 * Full-database backup to one text file (JSON) with a checksum, and a safe restore.
 * Restore never deletes or overwrites: it only fills an EMPTY database, or reports what is there. Old files are never touched.
 */
object Backup {
    const val FORMAT = "dailio-backup"
    const val SCHEMA = 7
    /** Every table the app owns, parents before children (foreign keys). `transactions` is only read, never altered. */
    val TABLES = listOf("transactions", "setting", "category", "period_cap", "debt", "debt_payment", "daret", "daret_payment",
        "savings_goal", "goal_contribution", "notebook", "notebook_entry", "task", "notification_log",
        "money_currency", "fx_rate", "money_conversion", "period_rule", "period_custom", "budget_total", "category_i18n", "user_vocab",
        "habit", "habit_log", "calendar_event", "import_batch", "import_row")

    private val ident = Regex("[A-Za-z_][A-Za-z0-9_]*")

    private fun columnsOf(db: SqlPort, table: String): List<String> {
        require(table in TABLES && ident.matches(table))
        return db.query("PRAGMA table_info($table)").map { it[1] as String }
    }

    fun export(db: SqlPort, createdAt: String): String {
        val tables = TABLES.map { t ->
            val cols = columnsOf(db, t)
            val rows = if (cols.isEmpty()) emptyList() else db.query("SELECT ${cols.joinToString(",")} FROM $t ORDER BY rowid")
            BackupTable(t, cols, rows)
        }.filter { it.columns.isNotEmpty() }
        return write(BackupDoc(SCHEMA, createdAt, tables))
    }

    private fun digest(tables: List<BackupTable>): String {
        val md = MessageDigest.getInstance("SHA-256")
        for (t in tables) {
            md.update(("T:" + t.name + ":" + t.columns.joinToString(",") + "\n").toByteArray())
            for (r in t.rows) md.update((r.joinToString("\u001F") { if (it == null) "\u0000" else it.toString() } + "\n").toByteArray())
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    // ---------- JSON (tiny, exact) ----------
    private fun jstr(s: String): String = buildString {
        append('"'); for (c in s) when {
            c == '"' -> append("\\\""); c == '\\' -> append("\\\\"); c == '\n' -> append("\\n"); c == '\r' -> append("\\r"); c == '\t' -> append("\\t")
            c < ' ' -> append("\\u%04x".format(c.code)); else -> append(c)
        }; append('"')
    }
    private fun jval(v: Any?): String = when (v) { null -> "null"; is Long -> v.toString(); is Int -> v.toString(); is String -> jstr(v)
        else -> throw BackupException("unsupported value type ${v::class.simpleName}") }

    fun write(doc: BackupDoc): String = buildString {
        append("{\"format\":").append(jstr(FORMAT)).append(",\"schema\":").append(doc.schema)
        append(",\"created_at\":").append(jstr(doc.createdAt))
        append(",\"counts\":{").append(doc.tables.joinToString(",") { jstr(it.name) + ":" + it.rows.size }).append('}')
        append(",\"sha256\":").append(jstr(digest(doc.tables))).append(",\"tables\":[")
        append(doc.tables.joinToString(",") { t ->
            "{\"name\":" + jstr(t.name) + ",\"columns\":[" + t.columns.joinToString(",") { jstr(it) } + "],\"rows\":[" +
                t.rows.joinToString(",") { r -> "[" + r.joinToString(",") { jval(it) } + "]" } + "]}"
        })
        append("]}")
    }

    private class P(val s: String) {
        var i = 0
        fun ws() { while (i < s.length && s[i].isWhitespace()) i++ }
        fun peek(): Char { ws(); if (i >= s.length) throw BackupException("unexpected end"); return s[i] }
        fun expect(c: Char) { if (peek() != c) throw BackupException("expected '$c' at $i"); i++ }
        fun value(): Any? = when (peek()) {
            '{' -> { i++; val m = LinkedHashMap<String, Any?>(); if (peek() == '}') i++ else while (true) { val k = str(); expect(':'); m[k] = value(); if (peek() == ',') i++ else { expect('}'); break } }; m }
            '[' -> { i++; val l = ArrayList<Any?>(); if (peek() == ']') i++ else while (true) { l += value(); if (peek() == ',') i++ else { expect(']'); break } }; l }
            '"' -> str()
            'n' -> { if (!s.startsWith("null", i)) throw BackupException("bad token"); i += 4; null }
            else -> { val st = i; if (s[i] == '-') i++; while (i < s.length && s[i].isDigit()) i++; if (st == i || (s[st] == '-' && i == st + 1)) throw BackupException("bad number at $st"); s.substring(st, i).toLongOrNull() ?: throw BackupException("number too large") }
        }
        fun str(): String {
            expect('"'); val sb = StringBuilder()
            while (true) {
                if (i >= s.length) throw BackupException("unterminated string")
                val c = s[i++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> { if (i >= s.length) throw BackupException("bad escape"); when (val e = s[i++]) {
                        'n' -> sb.append('\n'); 'r' -> sb.append('\r'); 't' -> sb.append('\t'); '"' -> sb.append('"'); '\\' -> sb.append('\\'); '/' -> sb.append('/')
                        'u' -> { if (i + 4 > s.length) throw BackupException("bad unicode"); sb.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4 }
                        else -> throw BackupException("bad escape \\$e") } }
                    else -> sb.append(c)
                }
            }
        }
    }

    /** Reads and fully validates a backup text. Throws [BackupException] with a clear reason; never touches a database. */
    @Suppress("UNCHECKED_CAST")
    fun parse(text: String): BackupDoc {
        val p = P(text)
        val root = try { p.value() as? Map<String, Any?> } catch (e: BackupException) { throw e } catch (e: Exception) { throw BackupException("not a valid backup file") }
            ?: throw BackupException("not a valid backup file")
        p.ws(); if (p.i != text.length) throw BackupException("extra data after the backup")
        if (root["format"] != FORMAT) throw BackupException("not a DAILIO backup")
        val schema = (root["schema"] as? Long)?.toInt() ?: throw BackupException("missing schema")
        if (schema < 2 || schema > SCHEMA) throw BackupException("backup schema $schema is not supported by this version")
        val created = root["created_at"] as? String ?: throw BackupException("missing date")
        val tables = (root["tables"] as? List<Any?>)?.map { tv ->
            val t = tv as? Map<String, Any?> ?: throw BackupException("bad table")
            val name = t["name"] as? String ?: throw BackupException("bad table name")
            if (name !in TABLES) throw BackupException("unknown table '$name'")
            val cols = (t["columns"] as? List<Any?>)?.map { it as? String ?: throw BackupException("bad column") } ?: throw BackupException("bad columns")
            if (cols.isEmpty() || cols.any { !ident.matches(it) }) throw BackupException("bad column name in '$name'")
            val rows = (t["rows"] as? List<Any?>)?.map { r ->
                val row = r as? List<Any?> ?: throw BackupException("bad row")
                if (row.size != cols.size) throw BackupException("row length mismatch in '$name'")
                row.forEach { if (it != null && it !is Long && it !is String) throw BackupException("bad value in '$name'") }
                row
            } ?: throw BackupException("bad rows")
            BackupTable(name, cols, rows)
        } ?: throw BackupException("missing tables")
        if (tables.map { it.name }.toSet().size != tables.size) throw BackupException("duplicate table")
        val doc = BackupDoc(schema, created, tables)
        val counts = root["counts"] as? Map<String, Any?> ?: throw BackupException("missing counts")
        for (t in tables) if ((counts[t.name] as? Long)?.toInt() != t.rows.size) throw BackupException("row count mismatch in '${t.name}'")
        if (root["sha256"] != digest(tables)) throw BackupException("checksum mismatch: the file is damaged or was edited")
        return doc
    }

    /** What is already in the target database (so the app can say why a restore is refused). */
    fun existingCounts(db: SqlPort): Map<String, Int> = TABLES.associateWith { t ->
        if (columnsOf(db, t).isEmpty()) 0 else (db.query("SELECT COUNT(*) FROM $t").first()[0] as Long).toInt()
    }.filterValues { it > 0 }

    /**
     * Restore into an EMPTY database only (a fresh install, or one after the user cleared it). Refuses, changing nothing, if any
     * data table already has rows (the `setting` rows written at first start are the one allowed exception).
     * All-or-nothing; afterwards every table is read back and compared with the backup checksum.
     */
    fun restore(db: SqlPort, doc: BackupDoc) {
        val existing = existingCounts(db).filterKeys { it != "setting" }
        if (existing.isNotEmpty()) throw BackupException("database is not empty: ${existing.keys.joinToString()}")
        db.inTransaction {
            db.exec("DELETE FROM setting")
            for (name in TABLES) {
                val t = doc.tables.firstOrNull { it.name == name } ?: continue
                val live = columnsOf(db, name)
                if (live.isEmpty()) throw BackupException("table '$name' does not exist in this version")
                val unknown = t.columns.filter { it !in live }
                if (unknown.isNotEmpty()) throw BackupException("unknown columns in '$name': ${unknown.joinToString()}")
                val sql = "INSERT INTO $name(${t.columns.joinToString(",")}) VALUES(${t.columns.joinToString(",") { "?" }})"
                for (r in t.rows) db.exec(sql, r)
            }
            val back = TABLES.mapNotNull { n ->
                val t = doc.tables.firstOrNull { it.name == n } ?: return@mapNotNull null
                BackupTable(n, t.columns, db.query("SELECT ${t.columns.joinToString(",")} FROM $n ORDER BY rowid"))
            }
            if (digest(back) != digest(doc.tables)) throw BackupException("verification after restore failed; nothing was changed")
        }
    }
}
