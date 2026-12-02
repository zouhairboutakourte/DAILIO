package com.dailio.app.data

import android.content.Context
import java.io.File
import java.time.*

/**
 * Edit and delete of operations. Every change first writes a verified full in-app backup (private app
 * storage, never uploaded, never deleted by the app). If the backup cannot be written and verified, the
 * change is NOT made. Uses UPDATE/DELETE on existing columns only.
 */
class TransactionEditor(private val helper: FinanceDatabase, private val context: Context) {
    private fun backupFirst(tag: String): String {
        val text = BackupService.create(helper, LocalDateTime.now().withNano(0).toString()).first
        val dir = File(context.filesDir, "edit-backups").apply { check(exists() || mkdirs()) { "Cannot create backup folder" } }
        val file = File(dir, "${System.currentTimeMillis()}-$tag.json")
        java.io.FileOutputStream(file).use { it.write(text.toByteArray(Charsets.UTF_8)); it.fd.sync() }
        check(BackupService.verify(file.readText(Charsets.UTF_8)) == BackupService.verify(text)) { "Backup verification failed; nothing changed" }
        return file.name
    }

    fun update(id: Long, description: String, amountMinor: Long, type: TransactionType, category: String, occurredAt: Long): Boolean {
        require(description.isNotBlank() && amountMinor > 0 && category.isNotBlank() && occurredAt > 0) { "Invalid operation" }
        val before = helper.all().firstOrNull { it.id == id } ?: return false
        backupFirst("edit-$id")
        val ok = helper.update(before.copy(description = description.trim(), amountMinor = amountMinor, type = type, category = category.trim(), occurredAt = occurredAt)) == 1
        return ok
    }

    fun delete(id: Long): Boolean {
        if (helper.all().none { it.id == id }) return false
        backupFirst("delete-$id")
        return helper.delete(id) == 1
    }

    fun backups(): List<String> = File(context.filesDir, "edit-backups").list()?.sorted() ?: emptyList()
}

/** Pure search/filter over operations. All parts optional; date range inclusive in the given zone. */
data class TransactionFilter(
    val query: String = "", val type: TransactionType? = null, val category: String? = null,
    val from: LocalDate? = null, val to: LocalDate? = null,
) {
    val active: Boolean get() = query.isNotBlank() || type != null || category != null || from != null || to != null
    fun apply(rows: List<FinanceTransaction>, zone: ZoneId = ZoneId.systemDefault()): List<FinanceTransaction> {
        val q = query.trim().lowercase()
        return rows.filter { r ->
            val d = Instant.ofEpochMilli(r.occurredAt).atZone(zone).toLocalDate()
            (q.isEmpty() || r.description.lowercase().contains(q) || r.category.lowercase().contains(q)) &&
                (type == null || r.type == type) && (category == null || r.category.equals(category, ignoreCase = true)) &&
                (from == null || !d.isBefore(from)) && (to == null || !d.isAfter(to))
        }
    }
}
