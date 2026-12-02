package com.dailio.core

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.sql.DriverManager

class PlannerTest {
    private fun d(s: String) = LocalDate.parse(s)
    private fun habit(per: Int = 7) = Habit(1, "Walk", per, d("2026-01-01"))

    @Test fun dailyStreakCountsTodayOrYesterday() {
        val days = setOf("2026-11-27", "2026-11-28", "2026-11-29").map(::d).toSet()
        assertEquals(3, HabitEngine.stats(habit(), days, d("2026-11-29")).currentStreak)
        assertEquals(3, HabitEngine.stats(habit(), days, d("2026-11-30")).currentStreak) // today not yet done keeps the streak
        assertEquals(0, HabitEngine.stats(habit(), days, d("2026-12-02")).currentStreak)
        assertEquals(3, HabitEngine.stats(habit(), days, d("2026-12-02")).longestStreak)
    }
    @Test fun longestStreakFindsOldRun() {
        val days = (listOf("2026-10-01", "2026-10-02", "2026-10-03", "2026-10-04", "2026-11-10")).map(::d).toSet()
        val s = HabitEngine.stats(habit(), days, d("2026-11-10"))
        assertEquals(1, s.currentStreak); assertEquals(4, s.longestStreak); assertTrue(s.doneToday)
    }
    @Test fun weeklyTargetStreakInWeeks() {
        val h = habit(3)
        // weeks starting Mon 2026-11-09 and 2026-11-16 met (3 days), current week 2026-11-23 has 1 day so far
        val days = listOf("2026-11-09", "2026-11-10", "2026-11-12", "2026-11-16", "2026-11-17", "2026-11-19", "2026-11-23").map(::d).toSet()
        val s = HabitEngine.stats(h, days, d("2026-11-25"))
        assertEquals(2, s.currentStreak); assertEquals(1, s.doneThisWeek); assertEquals(3, s.weekTarget); assertTrue(s.onTrack)
    }
    @Test fun noCheckinsIsZeroEverywhere() {
        val s = HabitEngine.stats(habit(), emptySet(), d("2026-11-30"))
        assertEquals(0, s.currentStreak); assertEquals(0, s.longestStreak); assertFalse(s.doneToday)
    }
    @Test fun daysBeforeCreationOrInFutureAreIgnored() {
        val h = Habit(1, "x", 7, d("2026-11-10"))
        val s = HabitEngine.stats(h, setOf(d("2026-11-01"), d("2026-12-05")), d("2026-11-30"))
        assertEquals(0, s.longestStreak)
    }
    @Test fun calendarRepeats() {
        val w = CalEvent(1, "Gym", d("2026-11-02"), Repeat.WEEKLY)
        assertEquals(listOf("2026-11-09", "2026-11-16", "2026-11-23", "2026-11-30").map(::d), CalendarEngine.occurrences(w, d("2026-11-05"), d("2026-11-30")))
        val m = CalEvent(2, "Rent", d("2026-01-31"), Repeat.MONTHLY)
        assertEquals(listOf(d("2026-02-28"), d("2026-03-31")), CalendarEngine.occurrences(m, d("2026-02-01"), d("2026-03-31")))
        val y = CalEvent(3, "Birthday", d("2024-02-29"), Repeat.YEARLY)
        assertEquals(listOf(d("2026-02-28")), CalendarEngine.occurrences(y, d("2026-01-01"), d("2026-12-31")))
        assertTrue(CalendarEngine.occurrences(CalEvent(4, "x", d("2026-12-01")), d("2026-11-01"), d("2026-11-30")).isEmpty())
        assertTrue(CalendarEngine.occurrences(m, d("2025-12-01"), d("2025-12-31")).isEmpty()) // never before its start
    }
    @Test fun agendaGroupsAndSorts() {
        val ev = listOf(CalEvent(1, "A", d("2026-11-10")), CalEvent(2, "B", d("2026-11-10")), CalEvent(3, "C", d("2026-11-03")))
        val a = CalendarEngine.agenda(ev, d("2026-11-01"), d("2026-11-30"))
        assertEquals(listOf(d("2026-11-03"), d("2026-11-10")), a.keys.toList()); assertEquals(2, a[d("2026-11-10")]!!.size)
    }
    @Test fun schemaV6IsAdditiveOnSyntheticDb() {
        DriverManager.getConnection("jdbc:sqlite::memory:").use { c ->
            c.createStatement().use { it.execute("CREATE TABLE transactions(id INTEGER PRIMARY KEY, x TEXT)"); it.execute("INSERT INTO transactions VALUES(1,'keep')") }
            LedgerSchema.applyAtomically(c, LedgerSchema.V6)
            LedgerSchema.applyAtomically(c, LedgerSchema.V6) // idempotent
            c.createStatement().use { s ->
                s.execute("INSERT INTO habit(name, created_on) VALUES('Walk','2026-11-01')")
                s.execute("INSERT INTO habit_log VALUES(1,'2026-11-02')")
                assertThrows(Exception::class.java) { s.execute("INSERT INTO habit_log VALUES(1,'2026-11-02')") }
                assertThrows(Exception::class.java) { s.execute("INSERT INTO calendar_event(title,on_date,repeat) VALUES('x','2026-11-01','DAILY')") }
                s.executeQuery("SELECT x FROM transactions").use { r -> r.next(); assertEquals("keep", r.getString(1)) }
            }
        }
    }
}
