package com.dailio.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dailio.app.data.TransactionType
import com.dailio.core.BudgetMode
import java.time.Instant
import java.time.ZoneId

/** Modules the user can turn off. Stored as a comma list of OFF modules in settings; empty means everything is on (existing installs keep every feature). */
internal object Modules {
    const val KEY = "modules.off"
    val ALL = listOf("goals", "debts", "daret", "notebook", "planner")
    fun enabled(st: AppState): Set<String> {
        val off = st.ledger.getSetting(KEY).orEmpty().split(',').filter { it.isNotBlank() }.toSet()
        return ALL.filter { it !in off }.toSet()
    }
    fun save(st: AppState, on: Set<String>) { st.ledger.putSetting(KEY, ALL.filter { it !in on }.joinToString(",")) }
}

internal fun tab(l: String, c: @Composable () -> Unit): Pair<String, @Composable () -> Unit> = Pair(l, c)

@Composable
internal fun FinanceScreen(st: AppState, version: Int, bump: () -> Unit, modules: Set<String>) {
    // Each entry: label, content
    val entries = mutableListOf<Pair<String, @Composable () -> Unit>>().apply {
        add(tab(Ui.t("fin.operations")) { OperationsScreen(st, version, bump) })
        add(tab(Ui.t("tab.dashboard")) { DashboardScreen(st, version) })
        if (Ui.profile.budgetMode != BudgetMode.NONE) add(tab(Ui.t("tab.budget")) { BudgetScreen(st, version, bump) })
        if ("debts" in modules) add(tab(Ui.t("tab.debts")) { DebtsScreen(st, version, bump) })
        if ("daret" in modules) add(tab(Ui.t("tab.daret")) { DaretScreen(st, version, bump) })
        if ("goals" in modules) add(tab(Ui.t("tab.savings")) { GoalsScreen(st, version, bump) })
        if ("notebook" in modules) add(tab(Ui.t("tab.notebook")) { NotebookScreen(st, version, bump) })
    }
    var sel by remember { mutableStateOf(0) }
    if (sel >= entries.size) sel = 0
    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(Ui.t("nav.finance"), color = MainText, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        SubTabs(entries.map { it.first }, sel) { sel = it }
        entries[sel].second()
        Spacer(Modifier.height(90.dp))
    }
}

private fun zoneNow() = ZoneId.systemDefault()
/** Today keeps the current time of day; any other day (new entry) is stamped at 12:00 so ordering is stable. */
private fun stampFor(d: java.time.LocalDate, keepFrom: Long? = null): Long {
    val z = zoneNow()
    val t = when {
        keepFrom != null -> Instant.ofEpochMilli(keepFrom).atZone(z).toLocalTime()
        d == java.time.LocalDate.now(z) -> java.time.LocalTime.now(z).withNano(0)
        else -> java.time.LocalTime.NOON
    }
    return d.atTime(t).atZone(z).toInstant().toEpochMilli()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DateField(label: String, value: java.time.LocalDate?, onPick: (java.time.LocalDate?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { open = true }) { Text(label + ": " + ltr(value?.let { Ui.date(it) } ?: "-")) }
    if (open) {
        val state = rememberDatePickerState(initialSelectedDateMillis = (value ?: java.time.LocalDate.now(zoneNow())).atStartOfDay(ZoneId.of("UTC")).toInstant().toEpochMilli())
        DatePickerDialog(onDismissRequest = { open = false },
            confirmButton = { TextButton(onClick = { state.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneId.of("UTC")).toLocalDate()) }; open = false }) { Text(Ui.t("common.confirm")) } },
            dismissButton = { TextButton(onClick = { open = false }) { Text(Ui.t("common.cancel")) } }) { DatePicker(state = state) }
    }
}

@Composable
internal fun OperationsScreen(st: AppState, version: Int, bump: () -> Unit) {
    var adding by remember { mutableStateOf(false) }
    var income by remember { mutableStateOf(false) }
    var desc by remember { mutableStateOf("") }; var amount by remember { mutableStateOf("") }; var category by remember { mutableStateOf("") }
    var addDate by remember { mutableStateOf(java.time.LocalDate.now(zoneNow())) }
    var msg by remember { mutableStateOf("") }
    var q by remember { mutableStateOf("") }; var fType by remember { mutableStateOf<TransactionType?>(null) }
    var fCat by remember { mutableStateOf<String?>(null) }
    var fFrom by remember { mutableStateOf<java.time.LocalDate?>(null) }; var fTo by remember { mutableStateOf<java.time.LocalDate?>(null) }
    var limit by remember { mutableStateOf(50) }
    var editing by remember { mutableStateOf<com.dailio.app.data.FinanceTransaction?>(null) }
    var deleting by remember { mutableStateOf<com.dailio.app.data.FinanceTransaction?>(null) }
    val allRows = remember(version, msg) { st.repo.all().sortedByDescending { it.occurredAt } }
    val filter = com.dailio.app.data.TransactionFilter(q, fType, fCat, fFrom, fTo)
    val matched = remember(allRows, q, fType, fCat, fFrom, fTo) { filter.apply(allRows) }
    val rows = matched.take(limit)
    val cats = remember(version) { st.ledger.categories().filter { it.kind != com.dailio.core.CategoryKind.SAVINGS } }
    val usedCats = remember(allRows) { allRows.filter { it.type == TransactionType.EXPENSE }.map { it.category }.distinct().sorted() }
    Button(onClick = { adding = !adding }) { Text(Ui.t("fin.add")) }
    if (adding) DCard(Modifier.fillMaxWidth()) {
        Text(Ui.t("fin.new"), color = MainText, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !income, onClick = { income = false }, label = { Text(Ui.t("common.expense")) })
            FilterChip(selected = income, onClick = { income = true }, label = { Text(Ui.t("common.income")) })
        }
        Field(Ui.t("fin.desc"), desc, { desc = it }); Field(Ui.t("home.amount", "c" to Ui.code), amount, { amount = it }, true)
        DateField(Ui.t("tx.date"), addDate) { addDate = it ?: addDate }
        if (!income) {
            Field(Ui.t("fin.category"), category, { category = it })
            Row(Modifier.fillMaxWidth().horizontalScroll(androidx.compose.foundation.rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                cats.forEach { c -> AssistChip(onClick = { category = c.name }, label = { Text(com.dailio.core.CategoryNames.display(c.id, c.name, Ui.profile.language), fontSize = 12.sp) }) }
            }
        }
        Button(onClick = {
            val m = money(amount)
            if (desc.isBlank() || m == null || (!income && category.isBlank())) msg = Ui.t("fin.invalid")
            else safe({ msg = it }, Ui.t("fin.saved")) {
                st.repo.add(desc, m.centimes, if (income) TransactionType.INCOME else TransactionType.EXPENSE, if (income) "Revenu" else category, stampFor(addDate))
                desc = ""; amount = ""; category = ""; adding = false; addDate = java.time.LocalDate.now(zoneNow()); bump()
            }
        }) { Text(Ui.t("common.save")) }
    }
    DCard(Modifier.fillMaxWidth()) {
        Field(Ui.t("tx.search"), q, { q = it; limit = 50 })
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = fType == null, onClick = { fType = null; limit = 50 }, label = { Text(Ui.t("tx.all")) })
            FilterChip(selected = fType == TransactionType.EXPENSE, onClick = { fType = TransactionType.EXPENSE; limit = 50 }, label = { Text(Ui.t("common.expense")) })
            FilterChip(selected = fType == TransactionType.INCOME, onClick = { fType = TransactionType.INCOME; limit = 50 }, label = { Text(Ui.t("common.income")) })
        }
        if (usedCats.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            usedCats.forEach { c -> FilterChip(selected = fCat == c, onClick = { fCat = if (fCat == c) null else c; limit = 50 }, label = { Text(c, fontSize = 12.sp) }) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DateField(Ui.t("tx.from"), fFrom) { fFrom = it; limit = 50 }
            DateField(Ui.t("tx.to"), fTo) { fTo = it; limit = 50 }
        }
        if (filter.active) TextButton(onClick = { q = ""; fType = null; fCat = null; fFrom = null; fTo = null; limit = 50 }) { Text(Ui.t("tx.clear")) }
    }
    DCard(Modifier.fillMaxWidth()) {
        Text(Ui.t("fin.latest"), color = MainText, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        if (allRows.isEmpty()) Text(Ui.t("fin.none"), color = Muted, fontSize = 13.sp)
        else if (matched.isEmpty()) Text(Ui.t("tx.nomatch"), color = Muted, fontSize = 13.sp)
        else Text(Ui.t("tx.shown") + ": " + ltr(rows.size.toString() + "\u00A0/\u00A0" + matched.size), color = Muted, fontSize = 12.sp)
        rows.forEach { r ->
            val minor = com.dailio.core.Money(r.amountMinor)
            val day = Instant.ofEpochMilli(r.occurredAt).atZone(ZoneId.systemDefault()).toLocalDate()
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(r.description, color = MainText, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                    Text(r.category + " · " + ltr(Ui.date(day)), color = Muted, fontSize = 12.sp, maxLines = 2)
                }
                Text(ltr((if (r.type == TransactionType.INCOME) "+" else "-") + fmt(minor)), color = if (r.type == TransactionType.INCOME) Green else Red, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                TextButton(onClick = { editing = r }) { Text(Ui.t("common.edit"), fontSize = 11.sp) }
                TextButton(onClick = { deleting = r }) { Text(Ui.t("common.delete"), fontSize = 11.sp) }
            }
        }
        if (matched.size > rows.size) OutlinedButton(onClick = { limit += 50 }) { Text(Ui.t("tx.more")) }
    }
    deleting?.let { r ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text(Ui.t("tx.delete_title")) },
            text = { Text(r.description + " · " + fmt(com.dailio.core.Money(r.amountMinor)) + "\n" + Ui.t("tx.delete_explain")) },
            confirmButton = { TextButton(onClick = { safe({ msg = it }, Ui.t("fin.deleted")) { check(st.editor.delete(r.id)) { "Operation not found" }; bump() }; deleting = null }) { Text(Ui.t("common.delete")) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(Ui.t("common.cancel")) } })
    }
    editing?.let { r ->
        var eDesc by remember(r.id) { mutableStateOf(r.description) }
        var eAmt by remember(r.id) { mutableStateOf(Ui.editText(com.dailio.core.Money(r.amountMinor))) }
        var eCat by remember(r.id) { mutableStateOf(r.category) }
        var eDate by remember(r.id) { mutableStateOf(Instant.ofEpochMilli(r.occurredAt).atZone(zoneNow()).toLocalDate()) }
        var eErr by remember(r.id) { mutableStateOf("") }
        DCard(Modifier.fillMaxWidth()) {
            Text(Ui.t("tx.edit_title"), color = MainText, fontWeight = FontWeight.SemiBold)
            Field(Ui.t("fin.desc"), eDesc, { eDesc = it }); Field(Ui.t("home.amount", "c" to Ui.code), eAmt, { eAmt = it }, true)
            if (r.type == TransactionType.EXPENSE) Field(Ui.t("fin.category"), eCat, { eCat = it })
            DateField(Ui.t("tx.date"), eDate) { eDate = it ?: eDate }
            Text(Ui.t("tx.backup_note"), color = Muted, fontSize = 12.sp)
            if (eErr.isNotEmpty()) Text(eErr, color = Red, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    val m = money(eAmt)
                    if (eDesc.isBlank() || m == null || eCat.isBlank()) eErr = Ui.t("fin.invalid")
                    else try {
                        val sameDay = Instant.ofEpochMilli(r.occurredAt).atZone(zoneNow()).toLocalDate() == eDate
                        check(st.editor.update(r.id, eDesc, m.centimes, r.type, eCat, if (sameDay) r.occurredAt else stampFor(eDate, r.occurredAt))) { "Operation not found" }
                        editing = null; msg = Ui.t("tx.updated"); bump()
                    } catch (e: Exception) { eErr = Ui.t("msg.not_saved", "e" to (e.message ?: "?")) }
                }) { Text(Ui.t("common.save")) }
                OutlinedButton(onClick = { editing = null }) { Text(Ui.t("common.cancel")) }
            }
        }
    }
    Msg(msg)
}
