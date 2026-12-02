package com.dailio.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/** A span of days the user cares about (a "period"). End is inclusive. [id] is the start date text. */
data class Period(val start: LocalDate, val endInclusive: LocalDate) {
    operator fun contains(d: LocalDate) = !d.isBefore(start) && !d.isAfter(endInclusive)
    val id: String get() = start.toString()
    val days: Long get() = ChronoUnit.DAYS.between(start, endInclusive) + 1
}

/** How the user wants time cut into periods. Every rule works with or without a budget. */
sealed class PeriodRule {
    abstract fun periodFor(d: LocalDate): Period
    abstract fun serialize(): String
    fun next(p: Period) = periodFor(p.endInclusive.plusDays(1))
    fun previous(p: Period) = periodFor(p.start.minusDays(1))
    /** Periods that overlap [from]..[to], oldest first. */
    fun between(from: LocalDate, to: LocalDate): List<Period> {
        val out = ArrayList<Period>(); var p = periodFor(from)
        while (!p.start.isAfter(to)) { out.add(p); p = next(p) }
        return out
    }

    /** 1st to last day of each calendar month (the neutral default). */
    object CalendarMonth : PeriodRule() {
        override fun periodFor(d: LocalDate) = Period(d.withDayOfMonth(1), d.withDayOfMonth(d.lengthOfMonth()))
        override fun serialize() = "calendar_month"
    }

    /** Month starting on [day] (1..31, clamped to short months), like a salary day. */
    data class MonthlyFromDay(val day: Int) : PeriodRule() {
        init { require(day in 1..31) { "day must be 1..31" } }
        override fun periodFor(d: LocalDate): Period {
            val p = Periods.periodFor(d, day)
            return Period(p.start, p.endInclusive)
        }
        override fun serialize() = "monthly_from_day:$day"
    }

    data class Weekly(val startsOn: DayOfWeek) : PeriodRule() {
        override fun periodFor(d: LocalDate): Period {
            val s = d.with(TemporalAdjusters.previousOrSame(startsOn))
            return Period(s, s.plusDays(6))
        }
        override fun serialize() = "weekly:${startsOn.name}"
    }

    /** Every 14 days counted from [anchor]. */
    data class BiWeekly(val anchor: LocalDate) : PeriodRule() {
        override fun periodFor(d: LocalDate): Period {
            val n = Math.floorDiv(ChronoUnit.DAYS.between(anchor, d), 14L)
            val s = anchor.plusDays(n * 14)
            return Period(s, s.plusDays(13))
        }
        override fun serialize() = "biweekly:$anchor"
    }

    /** Every [months] months (3 = quarter, 12 = year) aligned to [anchorMonth]'s first day. */
    data class EveryMonths(val months: Int, val anchorMonth: YearMonth) : PeriodRule() {
        init { require(months in 1..120) }
        override fun periodFor(d: LocalDate): Period {
            val diff = Math.floorDiv(ChronoUnit.MONTHS.between(anchorMonth.atDay(1), d.withDayOfMonth(1)), months.toLong())
            val s = anchorMonth.plusMonths(diff * months).atDay(1)
            val e = YearMonth.from(s).plusMonths(months.toLong()).atDay(1).minusDays(1)
            return Period(s, e)
        }
        override fun serialize() = "every_months:$months:$anchorMonth"
    }

    /**
     * User-chosen start dates. Between two starts the period ends the day before the next start.
     * Before the first start and after the last start, days are cut into 31-day blocks so every date has a period.
     */
    data class Custom(val starts: List<LocalDate>) : PeriodRule() {
        private val sorted = starts.distinct().sorted()
        init { require(sorted.isNotEmpty()) { "custom rule needs at least one start date" } }
        override fun periodFor(d: LocalDate): Period {
            val first = sorted.first()
            if (d.isBefore(first)) {
                val n = Math.floorDiv(ChronoUnit.DAYS.between(d, first) + 30, 31L)
                val s = first.minusDays(n * 31)
                return Period(s, s.plusDays(30))
            }
            val idx = sorted.indexOfLast { !it.isAfter(d) }
            val s = sorted[idx]
            if (idx + 1 < sorted.size) return Period(s, sorted[idx + 1].minusDays(1))
            val n = Math.floorDiv(ChronoUnit.DAYS.between(s, d), 31L)
            val st = s.plusDays(n * 31)
            return Period(st, st.plusDays(30))
        }
        override fun serialize() = "custom:" + sorted.joinToString(",")
    }

    companion object {
        fun parse(s: String): PeriodRule {
            val parts = s.split(":", limit = 2)
            return when (parts[0]) {
                "calendar_month" -> CalendarMonth
                "monthly_from_day" -> MonthlyFromDay(parts[1].toInt())
                "weekly" -> Weekly(DayOfWeek.valueOf(parts[1]))
                "biweekly" -> BiWeekly(LocalDate.parse(parts[1]))
                "every_months" -> { val q = parts[1].split(":"); EveryMonths(q[0].toInt(), YearMonth.parse(q[1])) }
                "custom" -> Custom(parts[1].split(",").filter { it.isNotBlank() }.map { LocalDate.parse(it) })
                else -> throw IllegalArgumentException("unknown period rule")
            }
        }
    }
}
