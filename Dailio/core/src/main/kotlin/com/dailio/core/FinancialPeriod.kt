package com.dailio.core

import java.time.LocalDate
import java.time.YearMonth

/** A financial month: starts on the salary day, ends the day before the next salary day. */
data class FinancialPeriod(val start: LocalDate, val endInclusive: LocalDate) {
    operator fun contains(d: LocalDate) = !d.isBefore(start) && !d.isAfter(endInclusive)
    /** Stable id used as key for caps/budgets, e.g. "2026-11-27". */
    val id: String get() = start.toString()
}

enum class LabelBy { START, END }

object Periods {
    fun startOf(ym: YearMonth, salaryDay: Int): LocalDate {
        require(salaryDay in 1..31) { "salaryDay must be 1..31" }
        return ym.atDay(minOf(salaryDay, ym.lengthOfMonth()))
    }

    fun periodFor(date: LocalDate, salaryDay: Int): FinancialPeriod {
        val ym = YearMonth.from(date)
        val thisStart = startOf(ym, salaryDay)
        val start = if (!date.isBefore(thisStart)) thisStart else startOf(ym.minusMonths(1), salaryDay)
        val nextStart = startOf(YearMonth.from(start).plusMonths(1), salaryDay)
        return FinancialPeriod(start, nextStart.minusDays(1))
    }

    fun next(p: FinancialPeriod, salaryDay: Int) = periodFor(p.endInclusive.plusDays(1), salaryDay)
    fun previous(p: FinancialPeriod, salaryDay: Int) = periodFor(p.start.minusDays(1), salaryDay)

    /** Which calendar month name the period carries (a setting; default END: 27 Nov-26 Dec is "December", user decision Nov 29). */
    fun label(p: FinancialPeriod, by: LabelBy = LabelBy.END): YearMonth =
        YearMonth.from(if (by == LabelBy.START) p.start else p.endInclusive)
}
