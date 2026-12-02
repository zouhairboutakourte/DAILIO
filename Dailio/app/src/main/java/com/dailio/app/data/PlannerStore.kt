package com.dailio.app.data

import android.database.sqlite.SQLiteDatabase
import com.dailio.core.CalEvent
import com.dailio.core.Habit
import com.dailio.core.Repeat
import java.time.LocalDate

/** Habits, check-ins and calendar events (v6 tables). Never touches `transactions`. */
class PlannerStore(private val helper: FinanceDatabase) {
    private val db: SQLiteDatabase get() = helper.writableDatabase

    fun addHabit(name: String, perWeek: Int, today: LocalDate): Long {
        require(name.isNotBlank()) { "habit name is required" }; require(perWeek in 1..7) { "perWeek 1..7" }
        return db.compileStatement("INSERT INTO habit(name, per_week, created_on) VALUES(?,?,?)").use { s ->
            s.bindString(1, name.trim()); s.bindLong(2, perWeek.toLong()); s.bindString(3, today.toString()); s.executeInsert() }
    }
    fun habits(): List<Habit> = db.rawQuery("SELECT id, name, per_week, created_on, archived_on FROM habit WHERE archived_on IS NULL ORDER BY id", null).use { c ->
        buildList { while (c.moveToNext()) add(Habit(c.getLong(0), c.getString(1), c.getInt(2), LocalDate.parse(c.getString(3)), c.getString(4)?.let { LocalDate.parse(it) })) } }
    fun days(habitId: Long): Set<LocalDate> = db.rawQuery("SELECT day FROM habit_log WHERE habit_id = ?", arrayOf(habitId.toString())).use { c ->
        buildSet { while (c.moveToNext()) add(LocalDate.parse(c.getString(0))) } }
    /** Marks [day] done. Doing it twice changes nothing. */
    fun check(habitId: Long, day: LocalDate) {
        db.execSQL("INSERT OR IGNORE INTO habit_log(habit_id, day) VALUES(?,?)", arrayOf(habitId, day.toString()))
    }
    fun uncheck(habitId: Long, day: LocalDate) { db.execSQL("DELETE FROM habit_log WHERE habit_id = ? AND day = ?", arrayOf(habitId, day.toString())) }
    /** History is kept: archiving hides the habit, check-ins stay. */
    fun archive(habitId: Long, on: LocalDate) { db.execSQL("UPDATE habit SET archived_on = ? WHERE id = ?", arrayOf(on.toString(), habitId)) }

    fun addEvent(title: String, on: LocalDate, repeat: Repeat, note: String = ""): Long {
        require(title.isNotBlank()) { "event title is required" }
        return db.compileStatement("INSERT INTO calendar_event(title, on_date, repeat, note) VALUES(?,?,?,?)").use { s ->
            s.bindString(1, title.trim()); s.bindString(2, on.toString()); s.bindString(3, repeat.name); s.bindString(4, note); s.executeInsert() }
    }
    fun events(): List<CalEvent> = db.rawQuery("SELECT id, title, on_date, repeat, note FROM calendar_event ORDER BY on_date, id", null).use { c ->
        buildList { while (c.moveToNext()) add(CalEvent(c.getLong(0), c.getString(1), LocalDate.parse(c.getString(2)), Repeat.valueOf(c.getString(3)), c.getString(4))) } }
    fun deleteEvent(id: Long) { db.execSQL("DELETE FROM calendar_event WHERE id = ?", arrayOf(id)) }
}
