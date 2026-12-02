package com.dailio.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/** [perWeek] 1..7: how many days a week count as on track (7 = every day). */
data class Habit(val id: Long, val name: String, val perWeek: Int = 7, val createdOn: LocalDate, val archivedOn: LocalDate? = null) {
    init { require(name.isNotBlank()) { "habit name is required" }; require(perWeek in 1..7) { "perWeek 1..7" } }
}

data class HabitStats(val currentStreak: Int, val longestStreak: Int, val doneThisWeek: Int, val weekTarget: Int, val doneToday: Boolean, val onTrack: Boolean)

object HabitEngine {
    /**
     * Daily habit (perWeek 7): streak = consecutive days ending today (or yesterday, so a not-yet-done today does not break it).
     * Weekly target (perWeek < 7): streak = consecutive weeks (starting on [weekStart]) that met the target, counting the current week only if met.
     */
    fun stats(h: Habit, days: Set<LocalDate>, today: LocalDate, weekStart: DayOfWeek = DayOfWeek.MONDAY): HabitStats {
        val ws = today.with(TemporalAdjusters.previousOrSame(weekStart))
        val doneWeek = days.count { !it.isBefore(ws) && !it.isAfter(ws.plusDays(6)) && !it.isAfter(today) }
        val relevant = days.filter { !it.isBefore(h.createdOn) && !it.isAfter(today) }.toSet()
        val (cur, longest) = if (h.perWeek == 7) dailyStreaks(relevant, today) else weeklyStreaks(relevant, h.perWeek, today, weekStart)
        val daysLeft = (ChronoUnit.DAYS.between(today, ws.plusDays(6))).toInt()
        return HabitStats(cur, longest, doneWeek, h.perWeek, today in days, doneWeek + daysLeft + (if (today in days) 0 else 1) - 0 >= h.perWeek || doneWeek >= h.perWeek)
    }

    private fun dailyStreaks(days: Set<LocalDate>, today: LocalDate): Pair<Int, Int> {
        var cur = 0
        var d = if (today in days) today else today.minusDays(1)
        while (d in days) { cur++; d = d.minusDays(1) }
        var longest = 0; var run = 0; var prev: LocalDate? = null
        for (x in days.sorted()) { run = if (prev != null && prev.plusDays(1) == x) run + 1 else 1; if (run > longest) longest = run; prev = x }
        return cur to longest
    }

    private fun weeklyStreaks(days: Set<LocalDate>, target: Int, today: LocalDate, weekStart: DayOfWeek): Pair<Int, Int> {
        if (days.isEmpty()) return 0 to 0
        fun wk(d: LocalDate) = d.with(TemporalAdjusters.previousOrSame(weekStart))
        val counts = days.groupingBy { wk(it) }.eachCount()
        val met = counts.filterValues { it >= target }.keys
        val thisWeek = wk(today)
        var cur = 0
        var w = if (thisWeek in met) thisWeek else thisWeek.minusWeeks(1)
        while (w in met) { cur++; w = w.minusWeeks(1) }
        var longest = 0; var run = 0; var prev: LocalDate? = null
        for (x in met.sorted()) { run = if (prev != null && prev.plusWeeks(1) == x) run + 1 else 1; if (run > longest) longest = run; prev = x }
        return cur to longest
    }
}

enum class Repeat { NONE, WEEKLY, MONTHLY, YEARLY }
data class CalEvent(val id: Long, val title: String, val on: LocalDate, val repeat: Repeat = Repeat.NONE, val note: String = "") {
    init { require(title.isNotBlank()) { "event title is required" } }
}
data class Occurrence(val event: CalEvent, val date: LocalDate)

object CalendarEngine {
    /** All dates of [e] inside [from]..[to] inclusive. Monthly/yearly on a missing day (31st, 29 Feb) fall on the last day of that month. */
    fun occurrences(e: CalEvent, from: LocalDate, to: LocalDate): List<LocalDate> {
        if (to.isBefore(from)) return emptyList()
        val out = ArrayList<LocalDate>()
        when (e.repeat) {
            Repeat.NONE -> if (e.on in from..to) out += e.on
            Repeat.WEEKLY -> {
                var d = e.on
                if (d.isBefore(from)) d = d.plusWeeks(ChronoUnit.WEEKS.between(d, from).let { if (d.plusWeeks(it).isBefore(from)) it + 1 else it })
                while (!d.isAfter(to)) { out += d; d = d.plusWeeks(1) }
            }
            Repeat.MONTHLY -> {
                var m = java.time.YearMonth.from(from).minusMonths(1)
                val end = java.time.YearMonth.from(to)
                while (m <= end) { val d = m.atDay(minOf(e.on.dayOfMonth, m.lengthOfMonth())); if (!d.isBefore(e.on) && d in from..to) out += d; m = m.plusMonths(1) }
            }
            Repeat.YEARLY -> for (y in from.year..to.year) {
                val ym = java.time.YearMonth.of(y, e.on.month); val d = ym.atDay(minOf(e.on.dayOfMonth, ym.lengthOfMonth()))
                if (!d.isBefore(e.on) && d in from..to) out += d
            }
        }
        return out
    }

    fun agenda(events: List<CalEvent>, from: LocalDate, to: LocalDate): Map<LocalDate, List<CalEvent>> =
        events.flatMap { e -> occurrences(e, from, to).map { Occurrence(e, it) } }
            .groupBy({ it.date }, { it.event }).toSortedMap()
}
