package com.dailio.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dailio.core.HabitEngine
import com.dailio.core.TaskRules
import java.time.LocalDate
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters

@Composable
internal fun PlannerScreen(st: AppState, version: Int, bump: () -> Unit, modules: Set<String>) {
    var sel by remember { mutableStateOf(0) }
    val labels = listOf(Ui.t("plan.tab_habits"), Ui.t("plan.tab_tasks"), Ui.t("plan.tab_agenda"))
    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(Ui.t("nav.planner"), color = MainText, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        if ("planner" !in modules) {
            DCard(Modifier.fillMaxWidth()) { Text(Ui.t("mod.planner") + " (" + Ui.t("more.modules") + ")", color = Muted) }
        } else {
            SubTabs(labels, sel) { sel = it }
            when (sel) {
                0 -> HabitsScreen(st, version, bump)
                1 -> TasksScreen(st, version, bump)
                else -> AgendaScreen(st, version, bump)
            }
        }
        Spacer(Modifier.height(90.dp))
    }
}

@Composable
internal fun HabitsScreen(st: AppState, version: Int, bump: () -> Unit) {
    val today = LocalDate.now()
    var hName by remember { mutableStateOf("") }; var perWeek by remember { mutableStateOf("7") }; var msg by remember { mutableStateOf("") }
    val habits = remember(version) { st.planner.habits() }
    val stats = habits.map { it to HabitEngine.stats(it, st.planner.days(it.id), today, Ui.profile.weekStart) }
    val done = stats.count { it.second.doneToday }
    DCard(Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Ring(if (habits.isEmpty()) 0f else done.toFloat() / habits.size, Green, size = 64.dp, stroke = 7.dp, label = "$done/${habits.size}")
            Column { Text(Ui.t("plan.today"), color = MainText, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Text(Ui.t("plan.done_of", "d" to "$done", "t" to "${habits.size}"), color = Muted, fontSize = 13.sp) }
        }
    }
    stats.forEach { (h, s) ->
        DCard(Modifier.fillMaxWidth()) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Ring(if (s.weekTarget == 0) 0f else s.doneThisWeek.toFloat() / s.weekTarget, if (s.onTrack) Green else Dt.Amber, label = "${s.doneThisWeek}/${s.weekTarget}")
                Column(Modifier.weight(1f)) {
                    Text(h.name, color = MainText, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Text(Ui.t("plan.streak", "n" to "${s.currentStreak}") + "  ·  " + Ui.t("plan.best", "n" to "${s.longestStreak}"), color = Muted, fontSize = 12.sp)
                    Text(Ui.t("plan.goal_week", "d" to "${s.doneThisWeek}", "t" to "${s.weekTarget}"), color = Muted, fontSize = 12.sp)
                }
                if (s.doneToday) OutlinedButton(onClick = { st.planner.uncheck(h.id, today); bump() }) { Text(Ui.t("plan.undo"), fontSize = 12.sp) }
                else Button(onClick = { st.planner.check(h.id, today); bump() }) { Text(Ui.t("plan.checkin"), fontSize = 12.sp) }
            }
        }
    }
    Panel(Ui.t("plan.habit_new")) {
        Field(Ui.t("plan.habit_name"), hName, { hName = it }); Field(Ui.t("plan.per_week"), perWeek, { perWeek = it })
        Button(onClick = { safe({ msg = it }, Ui.t("plan.habit_added")) { st.planner.addHabit(hName, perWeek.trim().toInt(), today); hName = ""; bump() } }) { Text(Ui.t("common.add")) }
    }
    Msg(msg)
}

@Composable
internal fun AgendaScreen(st: AppState, version: Int, bump: () -> Unit) {
    val today = LocalDate.now()
    var eTitle by remember { mutableStateOf("") }; var eDate by remember { mutableStateOf(today.toString()) }
    var eRepeat by remember { mutableStateOf(com.dailio.core.Repeat.NONE) }; var msg by remember { mutableStateOf("") }
    val events = remember(version) { st.planner.events() }
    val tasks = remember(version) { st.tasks.tasks() }
    val monday = today.with(TemporalAdjusters.previousOrSame(Ui.profile.weekStart))
    val week = (0..6).map { monday.plusDays(it.toLong()) }
    val occ = com.dailio.core.CalendarEngine.agenda(events, week.first(), week.last())
    DCard(Modifier.fillMaxWidth()) {
        Text(today.month.getDisplayName(TextStyle.FULL, uiLocale()) + " " + today.year, color = MainText, fontWeight = FontWeight.Bold, fontSize = 17.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            week.forEach { d ->
                val has = occ.containsKey(d) || tasks.any { it.dueOn == d && it.doneOn == null }
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(if (d == today) Color(0xFF0B8FB0) else Color.Transparent).padding(horizontal = 6.dp, vertical = 6.dp)) {
                    Text(d.dayOfWeek.getDisplayName(TextStyle.NARROW, uiLocale()), color = Muted, fontSize = 11.sp)
                    Text("${d.dayOfMonth}", color = MainText, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Box(Modifier.size(5.dp).background(if (has) Dt.Amber else Color.Transparent, RoundedCornerShape(3.dp)))
                }
            }
        }
    }
    val agenda = TaskRules.agenda(tasks, java.time.YearMonth.from(today))
    DCard(Modifier.fillMaxWidth()) {
        Text(Ui.t("plan.upcoming"), color = MainText, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        val upcoming = com.dailio.core.CalendarEngine.agenda(events, today, today.plusDays(30))
        if (upcoming.isEmpty() && agenda.isEmpty()) Text(Ui.t("plan.none_upcoming"), color = Muted, fontSize = 13.sp)
        upcoming.forEach { (d, list) -> Line(Ui.date(d) + ": " + list.joinToString(", ") { it.title }, MainText) }
        agenda.forEach { (day, list) -> Line(Ui.date(day) + ": " + list.joinToString(", ") { it.title }, Muted) }
        events.forEach { e -> OutlinedButton(onClick = { st.planner.deleteEvent(e.id); bump() }) { Text(Ui.t("plan.delete_event") + ": " + e.title, fontSize = 12.sp) } }
    }
    Panel(Ui.t("plan.event_new")) {
        Field(Ui.t("plan.event_title"), eTitle, { eTitle = it }); Field(Ui.t("plan.event_date"), eDate, { eDate = it })
        ChipRowSimple { com.dailio.core.Repeat.values().forEach { r -> FilterChip(selected = eRepeat == r, onClick = { eRepeat = r }, label = { Text(Ui.t("plan.repeat." + r.name)) }) } }
        Button(onClick = { safe({ msg = it }, Ui.t("plan.event_added")) { st.planner.addEvent(eTitle, LocalDate.parse(eDate.trim()), eRepeat); eTitle = ""; bump() } }) { Text(Ui.t("common.add")) }
    }
    Msg(msg)
}
