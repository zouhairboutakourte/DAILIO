package com.dailio.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dailio.app.data.DashboardBuilder
import com.dailio.core.BudgetMode
import com.dailio.core.BudgetStatus
import com.dailio.core.Dashboard
import com.dailio.core.Money
import com.dailio.core.TaskRules
import com.dailio.core.TaskState
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

internal fun uiLocale(): Locale = Locale.forLanguageTag(if (Ui.profile.language.startsWith("ary")) "ar" else Ui.profile.language.substringBefore("-"))

internal class HomeData(
    val period: String, val cards: Map<String, Money>, val shares: List<Pair<String, Long>>, val sharePct: List<Int>,
    val compareValues: List<Long>, val compareLabels: List<String>, val daily: List<Long>, val changeBp: Long?,
    val habitsDone: Int, val habitsTotal: Int, val tasksOpen: Int, val tasksOverdue: Int,
    val alert: Pair<String, String>?, val hasExpenses: Boolean,
)

internal fun buildHome(st: AppState, today: LocalDate): HomeData {
    val rule = Ui.profile.period; val by = Ui.profile.periodLabelBy
    fun build(d: LocalDate) = DashboardBuilder.build(st.repo.all(), st.ledger.extraFlows(), st.ledger.categories(), st.ledger.capBook(), rule, by, d)
    val cats = st.ledger.categories()
    val m0 = build(today)
    val m1 = build(m0.period.start.minusDays(1))
    val m2 = build(m1.period.start.minusDays(1))
    fun exp(m: com.dailio.app.data.DashboardModel) = m.cards.firstOrNull { it.key == Dashboard.REAL_EXPENSES }?.amount?.centimes ?: 0L
    val loc = uiLocale()
    fun lab(m: com.dailio.app.data.DashboardModel) = m.label.month.getDisplayName(TextStyle.SHORT, loc)
    val ins = m0.insights
    val lang = Ui.profile.language
    val names = cats.associate { it.id to it.name }
    val top = ins?.shares.orEmpty()
    val shown = top.take(4)
    val rest = top.drop(4).fold(0L) { a, s -> a + s.amount.centimes }
    val shares = shown.map { com.dailio.core.CategoryNames.display(it.categoryId, names[it.categoryId] ?: it.categoryId, lang) to it.amount.centimes } +
        (if (rest > 0) listOf(Ui.t("common.category") to rest) else emptyList())
    val totalShare = shares.sumOf { it.second }.coerceAtLeast(1L)
    val habits = st.planner.habits()
    val doneToday = habits.count { st.planner.days(it.id).contains(today) }
    val tasks = st.tasks.tasks()
    val open = tasks.count { TaskRules.state(it, today) != TaskState.DONE }
    val over = tasks.count { TaskRules.state(it, today) == TaskState.OVERDUE }
    // Alert: the worst budget line, else the biggest category share, else an invitation to ask the assistant.
    val worst = m0.budget.filter { it.cap != null && (it.status == BudgetStatus.EXCEEDED || it.status == BudgetStatus.ATTENTION) }
        .sortedByDescending { if (it.status == BudgetStatus.EXCEEDED) 2 else 1 }.firstOrNull()
    val alert: Pair<String, String>? = when {
        Ui.profile.budgetMode != BudgetMode.NONE && worst != null -> {
            val n = com.dailio.core.CategoryNames.display(worst.categoryId, worst.name, lang)
            val cap = worst.cap!!
            if (worst.status == BudgetStatus.EXCEEDED) Ui.t("home.alert_over", "c" to n) to Ui.t("home.alert_over_sub", "a" to Ui.money(worst.spent - cap))
            else Ui.t("home.alert_cap", "c" to n, "p" to "${worst.spent.centimes * 100 / cap.centimes.coerceAtLeast(1)}") to Ui.t("home.alert_cap_sub", "a" to Ui.money(cap - worst.spent))
        }
        shown.isNotEmpty() -> Ui.t("home.tip_top", "c" to shares[0].first, "p" to "${top[0].shareBp / 100}") to Ui.t("home.tip_sub")
        else -> Ui.t("home.tip_start") to Ui.t("home.tip_sub")
    }
    return HomeData(
        period = Ui.date(m0.period.start) + " → " + Ui.date(m0.period.endInclusive), cards = m0.cards.associate { it.key to it.amount },
        shares = shares, sharePct = shares.map { (it.second * 100 / totalShare).toInt() },
        compareValues = listOf(exp(m2), exp(m1), exp(m0)), compareLabels = listOf(lab(m2), lab(m1), lab(m0)),
        daily = ins?.daily?.map { it.amount.centimes }.orEmpty(), changeBp = ins?.changeBp,
        habitsDone = doneToday, habitsTotal = habits.size, tasksOpen = open, tasksOverdue = over, alert = alert, hasExpenses = ins != null && !ins.total.isZero,
    )
}

@Composable
internal fun HomeScreen(st: AppState, version: Int, onAi: () -> Unit, goPlanner: () -> Unit, modules: Set<String>) {
    val today = LocalDate.now()
    val d = remember(version, Ui.profile) { buildHome(st, today) }
    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(Ui.t("home.title"), color = MainText, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Pill(d.period)
        }
        val rem = d.cards[Dashboard.REMAINING] ?: Money.ZERO
        DCard(Modifier.fillMaxWidth()) {
            Text(Ui.t("dash.remaining"), color = Muted, fontSize = 13.sp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(Ui.money(rem), color = if (rem.isNegative) Red else Cyan, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold)
                d.changeBp?.let { c -> Pill(Ui.t("home.vs_prev", "p" to "${(if (c > 0) "+" else if (c < 0) "-" else "") + kotlin.math.abs(c) / 100}"), if (c > 0) Red else Green) }
            }
            if (d.daily.size >= 2) LineChart(d.daily.runningFold(0L) { a, b -> a + b }.drop(1))
        }
        @Composable fun card(k: String, color: Color, mod: Modifier) = DCard(mod) {
            Text(Ui.t("dash." + k), color = Muted, fontSize = 12.sp, maxLines = 2)
            val v = d.cards[when (k) { "available" -> Dashboard.AVAILABLE; "real_expenses" -> Dashboard.REAL_EXPENSES; "savings" -> Dashboard.SAVINGS; else -> Dashboard.OBLIGATIONS }] ?: Money.ZERO
            Text(Ui.money(v), color = color, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
        Row(Modifier.height(androidx.compose.foundation.layout.IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            card("available", MainText, Modifier.weight(1f).fillMaxHeight()); card("real_expenses", Red, Modifier.weight(1f).fillMaxHeight())
        }
        Row(Modifier.height(androidx.compose.foundation.layout.IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            card("savings", Green, Modifier.weight(1f).fillMaxHeight()); card("obligations", Dt.Amber, Modifier.weight(1f).fillMaxHeight())
        }
        DCard(Modifier.fillMaxWidth()) {
            Text(Ui.t("home.where"), color = MainText, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            if (!d.hasExpenses) Text(Ui.t("home.no_chart"), color = Muted, fontSize = 13.sp)
            else Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Donut(d.shares.map { it.second.toFloat() })
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    d.shares.forEachIndexed { i, s ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(8.dp).background(Dt.donut[i % Dt.donut.size], RoundedCornerShape(4.dp)))
                                Text(s.first, color = MainText, fontSize = 13.sp, maxLines = 1)
                            }
                            Text("${d.sharePct[i]}%", color = MainText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
        DCard(Modifier.fillMaxWidth()) {
            Text(Ui.t("home.compare"), color = MainText, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            if (d.compareValues.all { it == 0L }) Text(Ui.t("chart.empty"), color = Muted, fontSize = 13.sp) else BarsChart(d.compareValues, d.compareLabels)
        }
        if ("planner" in modules) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            DCard(Modifier.weight(1f), onClick = goPlanner) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Ring(if (d.habitsTotal == 0) 0f else d.habitsDone.toFloat() / d.habitsTotal, Green, label = "${d.habitsDone}/${d.habitsTotal}")
                    Column { Text(Ui.t("home.habits"), color = MainText, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text(if (d.habitsTotal == 0) Ui.t("home.no_habits") else Ui.t("home.habits_sub", "d" to "${d.habitsDone}", "t" to "${d.habitsTotal}"), color = Muted, fontSize = 11.sp) }
                }
            }
            DCard(Modifier.weight(1f), onClick = goPlanner) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Ring(if (d.tasksOpen == 0) 1f else (d.tasksOpen - d.tasksOverdue).toFloat() / d.tasksOpen, Dt.Amber, label = "${d.tasksOpen}")
                    Column { Text(Ui.t("home.tasks"), color = MainText, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text(Ui.t("home.tasks_sub", "n" to "${d.tasksOpen}", "o" to "${d.tasksOverdue}"), color = Muted, fontSize = 11.sp) }
                }
            }
        }
        d.alert?.let { (a, b) ->
            DCard(Modifier.fillMaxWidth(), onClick = onAi) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Filled.AutoAwesome, null, tint = Dt.Violet)
                    Column { Text(a, color = MainText, fontWeight = FontWeight.SemiBold, fontSize = 14.sp); Text(b, color = Muted, fontSize = 12.sp) }
                }
            }
        }
        Spacer(Modifier.height(80.dp))
    }
}
