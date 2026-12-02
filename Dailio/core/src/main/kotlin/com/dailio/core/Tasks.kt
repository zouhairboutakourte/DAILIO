package com.dailio.core

import java.time.LocalDate
import java.time.YearMonth

enum class TaskState { OVERDUE, DUE_TODAY, UPCOMING, NO_DATE, DONE }

data class Task(val id: String, val title: String, val dueOn: LocalDate? = null, val doneOn: LocalDate? = null) {
    init { require(title.isNotBlank()) { "task title is required" } }
}

object TaskRules {
    fun state(t: Task, today: LocalDate): TaskState = when {
        t.doneOn != null -> TaskState.DONE
        t.dueOn == null -> TaskState.NO_DATE
        t.dueOn < today -> TaskState.OVERDUE
        t.dueOn == today -> TaskState.DUE_TODAY
        else -> TaskState.UPCOMING
    }

    /** Done history is kept: completing sets a date, it never deletes. Completing twice keeps the first date. */
    fun complete(t: Task, on: LocalDate): Task = if (t.doneOn != null) t else t.copy(doneOn = on)

    /** In-app calendar: tasks by due day inside one month (done tasks included, shown as done by the UI). */
    fun agenda(tasks: List<Task>, month: YearMonth): Map<LocalDate, List<Task>> =
        tasks.filter { it.dueOn != null && YearMonth.from(it.dueOn) == month }.groupBy { it.dueOn!! }.toSortedMap()
}

/** One notification to show. [key] is stable, so the same reminder is shown once. */
data class Reminder(val key: String, val title: String, val body: String)

object NotificationPlan {
    /**
     * Pure: decides what should be notified today. Nothing here touches Android. Keys already in [alreadySent] are skipped.
     * Budget alerts reuse AlertEngine (80% and over-cap, once per level). A daret is due while this month is unpaid.
     */
    fun due(
        today: LocalDate, tasks: List<Task>, darets: List<Daret>,
        budgetAlerts: List<BudgetAlert>, alreadySent: Set<String>, currency: Currency = Currencies.MAD,
    ): List<Reminder> {
        fun fmt(m: Money) = Amount(m.centimes, currency).toPlainString()
        val out = mutableListOf<Reminder>()
        for (t in tasks) when (TaskRules.state(t, today)) {
            TaskState.DUE_TODAY -> out += Reminder("task:${t.id}:due:${t.dueOn}", t.title, "today")
            TaskState.OVERDUE -> out += Reminder("task:${t.id}:overdue", t.title, "overdue since ${t.dueOn}")
            else -> {}
        }
        val month = YearMonth.from(today)
        for (d in darets) if (month >= d.firstMonth && month <= d.lastMonth && month !in d.paidMonths)
            out += Reminder("daret:${d.id}:$month", d.name, "${fmt(d.monthlyAmount)} ${currency.code}, $month")
        for (a in budgetAlerts)
            out += Reminder("budget:${a.key.periodId}:${a.key.categoryId}:${a.key.level}", a.key.categoryId,
                "${fmt(a.spent)} / ${fmt(a.cap)} (${a.key.level})")
        return out.filter { it.key !in alreadySent }.distinctBy { it.key }
    }
}
