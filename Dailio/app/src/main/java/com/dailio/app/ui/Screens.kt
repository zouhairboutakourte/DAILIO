package com.dailio.app.ui

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Alignment
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dailio.app.DailioApp
import com.dailio.app.Reminders
import com.dailio.app.data.BackupService
import com.dailio.app.data.ExcelService
import com.dailio.app.data.CsvService
import com.dailio.app.data.DashboardBuilder
import com.dailio.app.data.FinanceDatabase
import com.dailio.app.data.FinanceRepository
import com.dailio.app.data.ImportPlan
import com.dailio.app.data.LedgerStore
import com.dailio.app.data.MoneyAmount
import com.dailio.app.data.TaskStore
import com.dailio.app.data.TransactionType
import com.dailio.core.BudgetMode
import com.dailio.core.Dashboard
import com.dailio.core.Money
import com.dailio.core.NotebookEntryKind
import com.dailio.core.ParseResult
import com.dailio.core.PeriodRule
import com.dailio.core.ParserService
import com.dailio.core.TaskRules
import com.dailio.core.TaskState
import com.dailio.core.TxKind
import java.time.LocalDate
import java.time.YearMonth

internal val Navy = Color(0xFF0A0F1D)
internal val PanelBg = Color(0xFF131C31)
internal val Cyan = Color(0xFF00E5FF)
internal val MainText = Color(0xFFF7F8FC)
internal val Muted = Color(0xFFB8CDE2)
internal val Red = Color(0xFFFF718B)
internal val Green = Color(0xFF35D0BA)

/** One database file, several small repositories. The old screen (DailioApp) keeps its own, unchanged. */
internal class AppState(context: Context) {
    val helper = FinanceDatabase(context)
    val repo = FinanceRepository(helper)
    val editor = com.dailio.app.data.TransactionEditor(helper, context)
    val ledger = LedgerStore(helper)
    val tasks = TaskStore(helper)
    val planner = com.dailio.app.data.PlannerStore(helper)
    val csv = CsvService()
    fun close() = helper.close()
}


// ---------- small helpers ----------

internal fun money(s: String): Money? = Ui.parse(s)
internal fun fmt(m: Money) = Ui.money(m)

internal fun safe(setMsg: (String) -> Unit, ok: String, block: () -> Unit) {
    try { block(); setMsg(ok) } catch (e: Exception) { setMsg(Ui.t("msg.not_saved", "e" to (e.message ?: "?"))) }
}

@Composable
internal fun Title(text: String) = Text(text, color = MainText, fontSize = 22.sp, fontWeight = FontWeight.Bold)

@Composable
internal fun Panel(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = PanelBg), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (title.isNotEmpty()) Text(title, color = MainText, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            content()
        }
    }
}

@Composable
internal fun Field(label: String, value: String, onChange: (String) -> Unit, number: Boolean = false) {
    OutlinedTextField(value = value, onValueChange = { onChange(it.take(120)) }, modifier = Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(label) },
        keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Decimal else KeyboardType.Text))
}

@Composable
internal fun Msg(text: String) { if (text.isNotEmpty()) Text(text, color = Cyan, fontSize = 13.sp) }

@Composable
internal fun Line(text: String, color: Color = Muted) = Text(text, color = color, fontSize = 14.sp)

// ---------- Tableau (5 cards, new calculation through the core) ----------

@Composable
internal fun DashboardScreen(st: AppState, version: Int) {
    val model = remember(version, Ui.profile) {
        DashboardBuilder.build(st.repo.all(), st.ledger.extraFlows(), st.ledger.categories(), st.ledger.capBook(), Ui.profile.period, Ui.profile.periodLabelBy, LocalDate.now())
    }
    val labels = mapOf(
        Dashboard.AVAILABLE to Ui.t("dash.available"), Dashboard.REAL_EXPENSES to Ui.t("dash.real_expenses"),
        Dashboard.SAVINGS to Ui.t("dash.savings"), Dashboard.OBLIGATIONS to Ui.t("dash.obligations"),
        Dashboard.REMAINING to Ui.t("dash.remaining"),
    )
    Title(Ui.t("tab.dashboard"))
    Line("${Ui.date(model.period.start)} → ${Ui.date(model.period.endInclusive)}")
    model.cards.forEach { c ->
        Panel(labels[c.key] ?: c.key) {
            Text(fmt(c.amount), color = if (c.amount.isNegative) Red else Cyan, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
        }
    }
    if (Ui.profile.budgetMode != BudgetMode.NONE && model.budget.isNotEmpty()) Panel("Budget") {
        model.budget.forEach { b ->
            Line(b.name + ": " + fmt(b.spent) + (b.cap?.let { " / " + fmt(it) } ?: " (" + Ui.t("budget.status.NO_CAP") + ")") + "  " + Ui.t("budget.status." + b.status.name),
                if (b.status.name == "EXCEEDED") Red else Muted)
        }
    }
    model.insights?.let { InsightsPanel(it, st.ledger.categories()) }
    Line(Ui.t("dash.note"))
}

// ---------- Dettes ----------

@Composable
internal fun DebtsScreen(st: AppState, version: Int, bump: () -> Unit) {
    var name by remember { mutableStateOf("") }; var amount by remember { mutableStateOf("") }
    var pay by remember { mutableStateOf("") }; var msg by remember { mutableStateOf("") }
    val debts = remember(version) { st.ledger.debts() }
    Title(Ui.t("tab.debts"))
    Panel(Ui.t("debt.new")) {
        Field(Ui.t("debt.creditor"), name, { name = it }); Field(Ui.t("debt.owed", "c" to Ui.code), amount, { amount = it }, true)
        Button(onClick = { safe({ msg = it }, Ui.t("debt.added")) {
            st.ledger.addDebt(name, money(amount) ?: throw IllegalArgumentException(Ui.t("err.invalid_amount")), LocalDate.now()); name = ""; amount = ""; bump()
        } }) { Text(Ui.t("common.add")) }
    }
    Field(Ui.t("debt.payment", "c" to Ui.code), pay, { pay = it }, true)
    debts.forEach { d ->
        Panel(d.name) {
            Line(Ui.t("debt.remaining", "a" to fmt(d.remaining)), if (d.remaining.isZero) Green else MainText)
            if (!d.remaining.isZero) Button(onClick = { safe({ msg = it }, Ui.t("debt.paid")) {
                st.ledger.payDebt(d.id.toLong(), money(pay) ?: throw IllegalArgumentException(Ui.t("err.invalid_amount")), LocalDate.now()); pay = ""; bump()
            } }) { Text(Ui.t("debt.pay")) }
        }
    }
    Msg(msg)
}

// ---------- Daret ----------

@Composable
internal fun DaretScreen(st: AppState, version: Int, bump: () -> Unit) {
    var name by remember { mutableStateOf("") }; var monthly by remember { mutableStateOf("") }
    var total by remember { mutableStateOf("") }; var collect by remember { mutableStateOf("") }
    var first by remember { mutableStateOf(YearMonth.now().toString()) }; var msg by remember { mutableStateOf("") }
    val darets = remember(version) { st.ledger.darets() }
    Title(Ui.t("daret.title"))
    Panel(Ui.t("daret.new")) {
        Field(Ui.t("common.name"), name, { name = it }); Field(Ui.t("daret.monthly", "c" to Ui.code), monthly, { monthly = it }, true)
        Field(Ui.t("daret.months"), total, { total = it }, true); Field(Ui.t("daret.my_turn"), collect, { collect = it }, true)
        Field(Ui.t("daret.first"), first, { first = it })
        Button(onClick = { safe({ msg = it }, Ui.t("daret.added")) {
            st.ledger.addDaret(name, money(monthly) ?: throw IllegalArgumentException(Ui.t("err.invalid_amount")),
                total.toIntOrNull() ?: throw IllegalArgumentException(Ui.t("err.invalid_number")),
                collect.toIntOrNull() ?: throw IllegalArgumentException(Ui.t("err.invalid_number")), YearMonth.parse(first), LocalDate.now())
            name = ""; monthly = ""; total = ""; collect = ""; bump()
        } }) { Text(Ui.t("common.add")) }
    }
    val now = YearMonth.now()
    darets.forEach { d ->
        Panel(d.name) {
            Line(Ui.t("daret.progress", "p" to "${d.paidMonths.size}", "t" to "${d.totalMonths}", "m" to fmt(d.monthlyAmount), "r" to fmt(d.payoutAmount), "n" to "${d.collectMonth}"))
            if (now !in d.paidMonths && now >= d.firstMonth && now <= d.lastMonth)
                Button(onClick = { safe({ msg = it }, Ui.t("daret.month_paid", "m" to "$now")) { st.ledger.markDaretPaid(d.id.toLong(), now, LocalDate.now()); bump() } }) { Text(Ui.t("daret.pay_month", "m" to "$now")) }
            else Line(if (now in d.paidMonths) Ui.t("daret.already_paid") else Ui.t("daret.none_due"))
        }
    }
    Msg(msg)
}

// ---------- Épargne (goals) ----------

@Composable
internal fun GoalsScreen(st: AppState, version: Int, bump: () -> Unit) {
    var name by remember { mutableStateOf("") }; var target by remember { mutableStateOf("") }
    var emergency by remember { mutableStateOf(false) }; var add by remember { mutableStateOf("") }; var msg by remember { mutableStateOf("") }
    val goals = remember(version) { st.ledger.goals() }
    Title(Ui.t("goal.title"))
    Panel(Ui.t("goal.new")) {
        Field(Ui.t("common.name"), name, { name = it }); Field(Ui.t("goal.target", "c" to Ui.code), target, { target = it }, true)
        FilterChip(selected = emergency, onClick = { emergency = !emergency }, label = { Text(Ui.t("goal.emergency")) })
        Button(onClick = { safe({ msg = it }, Ui.t("goal.added")) {
            st.ledger.addGoal(name, money(target) ?: throw IllegalArgumentException(Ui.t("err.invalid_amount")), null, emergency, LocalDate.now()); name = ""; target = ""; bump()
        } }) { Text(Ui.t("common.add")) }
    }
    Field(Ui.t("goal.amount_add", "c" to Ui.code), add, { add = it }, true)
    goals.forEach { g ->
        Panel(g.name + if (g.isEmergencyFund) " " + Ui.t("goal.emergency_tag") else "") {
            Line("${fmt(g.saved)} / ${fmt(g.target)}  (${g.progressBp / 100}%)")
            Button(onClick = { safe({ msg = it }, Ui.t("goal.contributed")) {
                st.ledger.contribute(g.id.toLong(), money(add) ?: throw IllegalArgumentException(Ui.t("err.invalid_amount")), LocalDate.now()); add = ""; bump()
            } }) { Text(Ui.t("goal.add_this")) }
        }
    }
    Msg(msg)
}

// ---------- Carnet de crédit ----------

@Composable
internal fun NotebookScreen(st: AppState, version: Int, bump: () -> Unit) {
    var label by remember { mutableStateOf("") }; var amount by remember { mutableStateOf("") }; var msg by remember { mutableStateOf("") }
    val books = remember(version) { st.ledger.notebooks() }
    Title(Ui.t("nb.title"))
    Panel(Ui.t("nb.new")) {
        Field(Ui.t("nb.name_hint"), label, { label = it })
        Button(onClick = { safe({ msg = it }, Ui.t("nb.opened")) {
            require(label.isNotBlank()) { Ui.t("err.name_needed") }; st.ledger.openNotebook(label, LocalDate.now()); label = ""; bump()
        } }) { Text(Ui.t("common.open")) }
    }
    Field(Ui.t("nb.amount", "c" to Ui.code), amount, { amount = it }, true)
    books.forEach { b ->
        Panel(Ui.t("nb.number", "n" to "${b.id}") + if (b.isClosed) " " + Ui.t("nb.closed_tag") else "") {
            Line(Ui.t("nb.balance", "a" to fmt(b.balance)))
            val paid = b.entries.filter { it.kind == NotebookEntryKind.PAYMENT }.fold(Money.ZERO) { a, e -> a + (-e.delta) }
            Line(Ui.t("nb.paid", "a" to fmt(paid)))
            if (!b.isClosed) {
                Button(onClick = { safe({ msg = it }, Ui.t("nb.charged")) {
                    st.ledger.charge(b.id.toLong(), LocalDate.now(), money(amount) ?: throw IllegalArgumentException(Ui.t("err.invalid_amount"))); amount = ""; bump() } }) { Text(Ui.t("nb.charge")) }
                Button(onClick = { safe({ msg = it }, Ui.t("nb.payment_noted")) {
                    st.ledger.payNotebook(b.id.toLong(), LocalDate.now(), money(amount) ?: throw IllegalArgumentException(Ui.t("err.invalid_amount"))); amount = ""; bump() } }) { Text(Ui.t("nb.pay")) }
                if (b.balance.isZero && b.entries.isNotEmpty()) Button(onClick = { safe({ msg = it }, Ui.t("nb.closed")) { st.ledger.closeNotebook(b.id.toLong(), LocalDate.now()); bump() } }) { Text(Ui.t("nb.close")) }
            }
        }
    }
    Msg(msg)
}

// ---------- Budget (categories + caps of the current period) ----------

@Composable
internal fun BudgetScreen(st: AppState, version: Int, bump: () -> Unit) {
    var newCat by remember { mutableStateOf("") }; var msg by remember { mutableStateOf("") }
    val cats = remember(version) { st.ledger.categories() }
    val model = remember(version, Ui.profile) {
        DashboardBuilder.build(st.repo.all(), st.ledger.extraFlows(), cats, st.ledger.capBook(), Ui.profile.period, Ui.profile.periodLabelBy, LocalDate.now())
    }
    Title(Ui.t("budget.title", "l" to "${model.label}"))
    Line(Ui.t("budget.independent"))
    if (cats.isEmpty()) Button(onClick = { safe({ msg = it }, Ui.t("budget.defaults_added")) { st.ledger.addDefaultCategories(); bump() } }) { Text(Ui.t("budget.add_defaults")) }
    Panel(Ui.t("budget.new_category")) {
        Field(Ui.t("common.name"), newCat, { newCat = it })
        Button(onClick = { safe({ msg = it }, Ui.t("budget.category_added")) { st.ledger.addCategory(newCat); newCat = ""; bump() } }) { Text(Ui.t("common.add")) }
    }
    cats.forEach { c ->
        val line = model.budget.firstOrNull { it.categoryId == c.id }
        var cap by remember(version, c.id) { mutableStateOf(line?.cap?.let { Ui.editText(it) } ?: "") }
        Panel(com.dailio.core.CategoryNames.display(c.id, c.name, Ui.profile.language)) {
            Line(Ui.t("budget.spent_line", "a" to fmt(line?.spent ?: Money.ZERO), "s" to Ui.t("budget.status." + (line?.status?.name ?: "NO_CAP"))))
            Field(Ui.t("budget.cap_label", "c" to Ui.code), cap, { cap = it }, true)
            Button(onClick = { safe({ msg = it }, Ui.t("budget.cap_saved", "k" to model.periodKey)) {
                st.ledger.setCap(model.periodKey, c.id, if (cap.isBlank()) null else (money(cap) ?: throw IllegalArgumentException(Ui.t("err.invalid_amount")))); bump()
            } }) { Text(Ui.t("common.save")) }
        }
    }
    Msg(msg)
}

// ---------- Tâches + agenda ----------

@Composable
internal fun TasksScreen(st: AppState, version: Int, bump: () -> Unit) {
    var title by remember { mutableStateOf("") }; var due by remember { mutableStateOf("") }; var msg by remember { mutableStateOf("") }
    val tasks = remember(version) { st.tasks.tasks() }
    val today = LocalDate.now()
    Title(Ui.t("task.title"))
    Panel(Ui.t("task.new")) {
        Field(Ui.t("task.title_field"), title, { title = it }); Field(Ui.t("task.due"), due, { due = it })
        Button(onClick = { safe({ msg = it }, Ui.t("task.added")) {
            st.tasks.addTask(title, if (due.isBlank()) null else LocalDate.parse(due.trim()), today); title = ""; due = ""; bump()
        } }) { Text(Ui.t("common.add")) }
    }
    tasks.forEach { t ->
        val s = TaskRules.state(t, today)
        Panel(t.title) {
            Line((t.dueOn?.let { Ui.date(it) } ?: Ui.t("task.no_date")) + "  " + s.name, if (s == TaskState.OVERDUE) Red else Muted)
            if (s != TaskState.DONE) Button(onClick = { safe({ msg = it }, Ui.t("common.done")) { st.tasks.complete(t.id.toLong(), today); bump() } }) { Text(Ui.t("common.done")) }
        }
    }
    val agenda = TaskRules.agenda(tasks, YearMonth.from(today))
    Panel(Ui.t("task.agenda", "m" to "${YearMonth.from(today)}")) {
        if (agenda.isEmpty()) Line(Ui.t("task.nothing"))
        agenda.forEach { (day, list) -> Line(day.toString() + ": " + list.joinToString(", ") { it.title }) }
    }
    Msg(msg)
}

// ---------- Réglages, rappels, CSV ----------

@Composable
internal fun SettingsMain(st: AppState, version: Int, bump: () -> Unit, onNews: (Boolean) -> Unit) {
    val context = LocalContext.current
    var msg by remember { mutableStateOf("") }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) { Reminders.schedule(context); msg = Ui.t("rem.enabled") } else msg = Ui.t("rem.denied")
    }
    Panel(Ui.t("settings.profile")) {
        ProfileEditor(Ui.profile, { np ->
            st.ledger.saveProfile(np)
            (np.period as? PeriodRule.MonthlyFromDay)?.let { st.ledger.setSalaryDay(it.day) }
            Ui.profile = np; msg = Ui.t("settings.saved"); bump()
        }, Ui.t("common.save"), showPreset = false)
    }
    Panel(Ui.t("rem.title")) {
        Line(Ui.t("rem.explain"))
        Button(onClick = {
            if (Build.VERSION.SDK_INT >= 33) launcher.launch("android.permission.POST_NOTIFICATIONS")
            else { Reminders.schedule(context); msg = Ui.t("rem.enabled") }
        }) { Text(Ui.t("rem.enable")) }
        Button(onClick = { Reminders.cancel(context); msg = Ui.t("rem.disabled") }) { Text(Ui.t("rem.disable")) }
    }
    NewsPanel(st, onNews)
    Msg(msg)
}

@Composable
internal fun CsvPanels(st: AppState, bump: () -> Unit) {
    val context = LocalContext.current
    var msg by remember { mutableStateOf("") }
    var csvText by remember { mutableStateOf("") }
    var plan by remember { mutableStateOf<ImportPlan?>(null) }
    ExcelPanel(st) { msg = it }
    ExcelImportPanel(st, bump)
    Panel(Ui.t("csv.export_title")) {
        Line(Ui.t("csv.export_explain"))
        Button(onClick = {
            val csv = st.csv.export(st.repo.all(), Ui.profile.currency)
            if (csv.length > 200_000) msg = Ui.t("csv.too_big")
            else context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, csv) }, "Export CSV"))
        }) { Text(Ui.t("csv.export")) }
    }
    Panel(Ui.t("csv.import_title")) {
        Field(Ui.t("csv.paste"), csvText, { csvText = it })
        Button(onClick = { plan = st.csv.plan(csvText, st.repo.all(), Ui.profile.currency); msg = "" }) { Text(Ui.t("csv.preview")) }
        plan?.let { p ->
            Line(Ui.t("csv.plan", "a" to "${p.toInsert.size}", "d" to "${p.duplicates}", "c" to "${p.conflicts.size}", "u" to "${p.unsupportedKinds.size}", "e" to "${p.errors.size}"))
            p.errors.take(5).forEach { Line(Ui.t("csv.line_error", "l" to "${it.line}", "m" to it.message), Red) }
            if (p.toInsert.isNotEmpty()) Button(onClick = { safe({ msg = it }, Ui.t("csv.done")) {
                val n = st.csv.apply(st.helper, p); plan = null; csvText = ""; msg = Ui.t("csv.added_n", "n" to "$n"); bump()
            } }) { Text(Ui.t("csv.import_n", "n" to "${p.toInsert.size}")) }
        }
    }
    Msg(msg)
}

// ---------- Backup / restore (file chosen by the user; restore only into an empty app) ----------

@Composable
internal fun BackupPanel(st: AppState, report: (String) -> Unit) {
    val context = LocalContext.current
    var pending by remember { mutableStateOf<String?>(null) }
    fun read(uri: android.net.Uri): String = context.contentResolver.openInputStream(uri)!!.use { String(it.readBytes(), Charsets.UTF_8) }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val text = pending; pending = null
        if (uri != null && text != null) try {
            context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray(Charsets.UTF_8)) }
            val rows = BackupService.verify(read(uri)).tables.sumOf { it.rows.size }
            report(Ui.t("backup.created", "n" to "$rows"))
        } catch (e: Exception) { report(Ui.t("msg.not_saved", "e" to (e.message ?: "?"))) }
    }
    val verify = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) try {
            val d = BackupService.verify(read(uri))
            report(Ui.t("backup.verified", "n" to "${d.tables.sumOf { it.rows.size }}", "d" to d.createdAt))
        } catch (e: Exception) { report(Ui.t("backup.bad_file", "e" to (e.message ?: "?"))) }
    }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) try {
            val n = BackupService.restore(st.helper, read(uri))
            Ui.profile = st.ledger.profile()
            report(Ui.t("backup.restored", "n" to "$n"))
        } catch (e: com.dailio.core.BackupException) {
            val ex = BackupService.existing(st.helper)
            report(if (ex.isNotEmpty()) Ui.t("backup.refused", "t" to ex.keys.joinToString()) else Ui.t("backup.bad_file", "e" to (e.message ?: "?")))
        } catch (e: Exception) { report(Ui.t("backup.bad_file", "e" to (e.message ?: "?"))) }
    }
    Panel(Ui.t("backup.title")) {
        Line(Ui.t("backup.explain"))
        Button(onClick = {
            val (text, _) = BackupService.create(st.helper, java.time.LocalDateTime.now().withNano(0).toString())
            pending = text; create.launch("dailio-backup-" + LocalDate.now() + ".json")
        }) { Text(Ui.t("backup.create")) }
        OutlinedButton(onClick = { verify.launch(arrayOf("*/*")) }) { Text(Ui.t("backup.verify")) }
        Line(Ui.t("backup.restore_explain"))
        OutlinedButton(onClick = { restore.launch(arrayOf("*/*")) }) { Text(Ui.t("backup.restore")) }
    }
}

// ---------- Insights: bars follow the reading direction (Row mirrors automatically in RTL) ----------

@Composable
internal fun Bar(fraction: Float, color: Color, modifier: Modifier = Modifier) =
    Box(modifier.height(10.dp).fillMaxWidth(fraction.coerceIn(0.02f, 1f)).background(color, RoundedCornerShape(5.dp)))

@Composable
internal fun InsightsPanel(i: com.dailio.core.Insights, cats: List<com.dailio.core.Category>) {
    val lang = Ui.profile.language
    Panel(Ui.t("ins.title")) {
        if (i.total.isZero) { Line(Ui.t("ins.empty")); return@Panel }
        Text(Ui.t("ins.by_category"), color = MainText, fontWeight = FontWeight.SemiBold)
        Donut(i.shares.take(5).map { it.amount.centimes.toFloat() })
        i.shares.take(6).forEach { s ->
            val name = cats.firstOrNull { it.id == s.categoryId }?.name ?: s.categoryId
            Line(com.dailio.core.CategoryNames.display(s.categoryId, name, lang) + "  " + Ui.money(s.amount) + "  (" + (s.shareBp / 100) + "%)", MainText)
            Bar(s.shareBp / 10000f, Cyan)
        }
        Text(Ui.t("ins.daily"), color = MainText, fontWeight = FontWeight.SemiBold)
        val max = i.daily.maxOf { it.amount.centimes }.coerceAtLeast(1)
        Row(Modifier.fillMaxWidth().height(60.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom) {
            i.daily.takeLast(31).forEach { d ->
                Box(Modifier.weight(1f).fillMaxHeight((d.amount.centimes.toFloat() / max).coerceIn(0.03f, 1f)).background(if (d.amount.isZero) Muted else Cyan, RoundedCornerShape(2.dp)))
            }
        }
        Line(Ui.t("ins.avg", "a" to Ui.money(i.dailyAverage)))
        Line(Ui.t("ins.projected", "p" to Ui.money(i.projected)))
        i.changeBp?.let { c ->
            val pct = kotlin.math.abs(c) / 100
            Line(if (c > 0) Ui.t("ins.up", "p" to "$pct") else if (c < 0) Ui.t("ins.down", "p" to "$pct") else Ui.t("ins.same"))
        }
        i.biggest?.let { b -> Line(Ui.t("ins.biggest", "d" to (b.description.ifBlank { b.categoryId ?: "" }), "a" to Ui.money(b.amount))) }
        Line(Ui.t("ins.nospend", "n" to "${i.noSpendDays}", "t" to "${i.daysElapsed}"))
    }
}

@Composable
internal fun ChipRowSimple(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)

// ---------- Excel Center: one .xlsx report written where the user chooses ----------

@Composable
internal fun ExcelPanel(st: AppState, report: (String) -> Unit) {
    val context = LocalContext.current
    var pending by remember { mutableStateOf<Pair<ByteArray, Int>?>(null) }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")) { uri ->
        val data = pending; pending = null
        if (uri != null && data != null) try {
            context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(data.first) }
            report(Ui.t("xl.exported", "n" to "${data.second}"))
        } catch (e: Exception) { report(Ui.t("msg.not_saved", "e" to (e.message ?: "?"))) }
    }
    Panel(Ui.t("xl.export_title")) {
        Line(Ui.t("xl.explain"))
        Button(onClick = {
            try {
                pending = ExcelService.build(st.repo.all(), st.ledger.extraFlows(), st.ledger.categories(), st.ledger.capBook(), Ui.profile, LocalDate.now())
                create.launch("dailio-report-" + LocalDate.now() + ".xlsx")
            } catch (e: Exception) { report(Ui.t("msg.not_saved", "e" to (e.message ?: "?"))) }
        }) { Text(Ui.t("xl.export_btn")) }
    }
}

// ---------- News switch: off by default, no network, no data access ----------

@Composable
internal fun NewsPanel(st: AppState, onNews: (Boolean) -> Unit) {
    var on by remember { mutableStateOf(com.dailio.core.NewsFeature.isEnabled(st.ledger.getSetting(com.dailio.core.NewsFeature.KEY))) }
    Panel(Ui.t("news.title")) {
        Line(Ui.t("news.explain"))
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Switch(checked = on, onCheckedChange = { on = it; st.ledger.putSetting(com.dailio.core.NewsFeature.KEY, com.dailio.core.NewsFeature.value(it)); onNews(it) })
            Text(Ui.t("news.toggle"), color = MainText)
        }
    }
}
