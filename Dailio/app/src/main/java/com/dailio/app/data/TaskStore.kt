package com.dailio.app.data

import android.database.sqlite.SQLiteDatabase
import com.dailio.core.LedgerSql
import com.dailio.core.Task
import com.dailio.core.TaskRules
import java.time.LocalDate

/** Tasks (table task) and the once-only notification log. Own tables (v4); the old `transactions` table is never touched. */
class TaskStore(private val helper: FinanceDatabase) {
    private val db: SQLiteDatabase get() = helper.writableDatabase

    fun addTask(title: String, dueOn: LocalDate?, today: LocalDate): Long {
        require(title.isNotBlank()) { "task title is required" }
        return db.compileStatement(LedgerSql.INSERT_TASK).use { st ->
            st.bindString(1, title.trim()); if (dueOn == null) st.bindNull(2) else st.bindString(2, dueOn.toString())
            st.bindString(3, today.toString()); st.executeInsert()
        }
    }

    /** Marks done with a date. Never deletes; completing twice changes nothing. */
    fun complete(id: Long, on: LocalDate): Boolean = db.compileStatement(LedgerSql.COMPLETE_TASK).use { st ->
        st.bindString(1, on.toString()); st.bindLong(2, id); st.executeUpdateDelete() == 1
    }

    fun tasks(): List<Task> = db.rawQuery(LedgerSql.SELECT_TASKS, null).use { c ->
        buildList { while (c.moveToNext()) add(Task(c.getLong(0).toString(), c.getString(1), c.getString(2)?.let { LocalDate.parse(it) }, c.getString(3)?.let { LocalDate.parse(it) })) }
    }

    fun sentKeys(): Set<String> = db.rawQuery(LedgerSql.SELECT_NOTIFICATION_LOG, null).use { c ->
        buildSet { while (c.moveToNext()) add(c.getString(0)) }
    }

    fun markSent(key: String, on: LocalDate) {
        db.compileStatement(LedgerSql.INSERT_NOTIFICATION_LOG).use { st -> st.bindString(1, key); st.bindString(2, on.toString()); st.executeInsert() }
    }
}
