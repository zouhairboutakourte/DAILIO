package com.dailio.app.data

import com.dailio.core.CalendarEngine
import com.dailio.core.HabitEngine
import com.dailio.core.Repeat
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.time.LocalDate

/** Synthetic data only. */
@RunWith(RobolectricTestRunner::class)
class PlannerStoreTest {
    private var h: FinanceDatabase? = null
    @After fun tearDown() { h?.close() }
    private fun fresh(): FinanceDatabase { val app = RuntimeEnvironment.getApplication(); app.deleteDatabase(FinanceDatabase.DATABASE_NAME); return FinanceDatabase(app).also { h = it } }

    @Test fun habitsCheckinsAndEventsRoundTrip() {
        val db = fresh(); val p = PlannerStore(db); val t = LocalDate.of(2026, 11, 30)
        val id = p.addHabit("  Walk ", 7, t.minusDays(10))
        p.check(id, t); p.check(id, t); p.check(id, t.minusDays(1))
        assertEquals(2, p.days(id).size)
        val s = HabitEngine.stats(p.habits().single(), p.days(id), t)
        assertEquals("Walk", p.habits().single().name); assertEquals(2, s.currentStreak); assertTrue(s.doneToday)
        p.uncheck(id, t); assertFalse(HabitEngine.stats(p.habits().single(), p.days(id), t).doneToday)
        p.archive(id, t); assertTrue(p.habits().isEmpty()); assertEquals(1, p.days(id).size) // history kept
        assertThrows(IllegalArgumentException::class.java) { p.addHabit("x", 8, t) }
        val e = p.addEvent("Gym", LocalDate.of(2026, 11, 2), Repeat.WEEKLY)
        assertEquals(4, CalendarEngine.occurrences(p.events().single(), t.minusDays(20), t.plusDays(7)).size)
        p.deleteEvent(e); assertTrue(p.events().isEmpty())
    }
    @Test fun plannerDataSurvivesBackupRestore() {
        val a = fresh(); val p = PlannerStore(a)
        val id = p.addHabit("Read", 3, LocalDate.of(2026, 11, 1)); p.check(id, LocalDate.of(2026, 11, 2)); p.addEvent("Rent", LocalDate.of(2026, 11, 5), Repeat.MONTHLY)
        val (text, rows) = BackupService.create(a, "2026-11-30T01:00:00"); a.close()
        val b = fresh(); assertEquals(rows, BackupService.restore(b, text))
        val q = PlannerStore(b); assertEquals(1, q.habits().size); assertEquals(1, q.days(q.habits().single().id).size); assertEquals(Repeat.MONTHLY, q.events().single().repeat)
    }
}
