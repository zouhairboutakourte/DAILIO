package com.dailio.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.dailio.app.data.*
import com.dailio.core.*

/** Phase 1 only imports the expense table. Original workbook is never saved or modified. */
internal fun ltr(s:String)=if(Ui.profile.isRtl) "⁦"+s+"⁩" else s

/* ===================== R1 universal import flow (ViewModel + StateFlow, Dispatchers.IO) ===================== */

/** Label of a destination choice (picker button + menu entries). */
private fun destLabel(d:ImportDestination,snap:DestinationSnapshot):String = when(d) {
    is ImportDestination.Skip -> Ui.t("xi.dest.skip")
    is ImportDestination.Goal -> Ui.t("xi.dest.goal")+": "+(snap.goals.firstOrNull { it.id==d.goalId }?.name ?: d.goalId.toString())
    is ImportDestination.Debt -> Ui.t("xi.dest.debt")+": "+(snap.debts.firstOrNull { it.id==d.debtId }?.creditor ?: d.debtId.toString())
    is ImportDestination.Daret -> Ui.t("xi.dest.daret")+": "+(snap.darets.firstOrNull { it.id==d.daretId }?.name ?: d.daretId.toString())+" "+d.month
    is ImportDestination.Notebook -> Ui.t("xi.dest.notebook")+": "+(snap.notebooks.firstOrNull { it.id==d.notebookId }?.label ?: d.notebookId.toString())
}

/** Per-row destination picker: kind-appropriate options + Skip. Nothing here writes; confirm() does. */
@Composable private fun DestinationPicker(r:UniversalRow,snap:DestinationSnapshot,picked:ImportDestination?,onPick:(ImportDestination)->Unit) {
    var open by remember { mutableStateOf(false) }
    val options=remember(r,snap) {
        val out=mutableListOf<ImportDestination>(ImportDestination.Skip)
        when(r.kind) {
            TxKind.SAVING -> {
                snap.goals.forEach { out+=ImportDestination.Goal(it.id) }
                snap.darets.forEach { d -> ImportDestinations.monthFor(r,d)?.takeIf { m -> m !in d.paidMonths }?.let { m -> out+=ImportDestination.Daret(d.id,m) } }
            }
            TxKind.DEBT_PAYMENT -> snap.debts.forEach { out+=ImportDestination.Debt(it.id) }
            TxKind.CREDIT_PAYMENT -> snap.notebooks.filter { !it.closed }.forEach { out+=ImportDestination.Notebook(it.id) }
            else -> Unit
        }
        out
    }
    val label=picked?.let { destLabel(it,snap) } ?: Ui.t("xi.dest.choose")
    Box {
        OutlinedButton(modifier=Modifier.fillMaxWidth().semantics { contentDescription="${Ui.t("xi.dest.choose")} #${r.line}: $label" },onClick={ open=true }) {
            Text(label) }
        DropdownMenu(open,{ open=false }) {
            options.forEach { d -> DropdownMenuItem(text={ Text(destLabel(d,snap)) },onClick={ onPick(d);open=false }) }
        }
    }
}

private fun displayName(ctx:android.content.Context,uri:android.net.Uri):String = try {
    ctx.contentResolver.query(uri,null,null,null,null)?.use { c ->
        if(c.moveToFirst()) { val n=c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME); if(n>=0) c.getString(n).orEmpty() else "" } else "" }.orEmpty()
} catch(e:Exception) { "" }

@Composable internal fun ExcelImportPanel(st:AppState,bump:()->Unit,testBytes:ByteArray?=null,testName:String="",testScope:kotlinx.coroutines.CoroutineScope?=null) {
    val ctx=LocalContext.current
    val svc=remember(st) { UniversalImportService(st.helper,ctx) }
    val vm:ExcelImportViewModel=if(testScope!=null) remember { ExcelImportViewModel(testScope) } else androidx.lifecycle.viewmodel.compose.viewModel()
    val s by vm.state.collectAsState()
    var undoId by remember { mutableStateOf<String?>(null) }
    var undoLegacyId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        vm.refreshBatches(svc)
        if(s.currencyCode.isEmpty()) vm.setCurrency(Ui.code)
        vm.setPeriod(Ui.profile.period)
        if(testBytes!=null) vm.load(svc,{ testBytes },"test",testName)
    }
    fun resolver(uriText:String):ByteArray? = ctx.contentResolver.openInputStream(android.net.Uri.parse(uriText))?.use { input ->
        val out=java.io.ByteArrayOutputStream();val buf=ByteArray(8192)
        while(true) { val n=input.read(buf);if(n<0) break;require(out.size()+n<=12*1024*1024) { "12 MB maximum" };out.write(buf,0,n) };out.toByteArray() }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri!=null) {
            try { ctx.contentResolver.takePersistableUriPermission(uri,android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch(_:Exception) { }
            vm.load(svc,::resolver,uri.toString(),displayName(ctx,uri).ifEmpty { uri.lastPathSegment.orEmpty() })
        }
    }
    fun stateLabel(st2:ImportState)=Ui.t("xi.state."+st2.name.lowercase())
    Panel(Ui.t("xi.title")) {
        Line(if(s.status.isEmpty()) Ui.t("xi.st.none") else s.fileName+" | "+s.status)
        Row {
            Button(modifier=Modifier.semantics { contentDescription=Ui.t("xi.pick") },enabled=!s.busy,onClick={ picker.launch(arrayOf("*/*")) }) { Text(Ui.t("xi.pick")) }
            if(s.busy) OutlinedButton(onClick={ vm.cancel() }) { Text(Ui.t("xi.cancel_busy")) }
        }
        if(s.alreadyImported) Line(Ui.t("xi.already"),Cyan)
        if(s.candidates.isNotEmpty()) {
            Line(Ui.t("xi.choose_sheet"))
            s.candidates.take(8).forEach { c ->
                val mark=if(c==s.picked) "* " else ""
                OutlinedButton(modifier=Modifier.fillMaxWidth(),onClick={ vm.pick(c) }) {
                    Text(ltr("$mark${c.sheet} | ${c.profile.name} | ${Ui.t("xi.confidence")} ${c.score} | ${stateLabel(c.state)}"))
                }
            }
            Line(Ui.t("xi.currency_pick"))
            var cur by remember { mutableStateOf("") }
            LaunchedEffect(s.currencyCode) { cur=s.currencyCode }
            Field(Ui.t("xi.currency_pick"),cur,{ cur=it;Currencies.find(it)?.let { c -> vm.setCurrency(c.code) } },false)
            Line(Ui.t("xi.period_pick"))
            Row {
                OutlinedButton(onClick={ vm.setPeriod(PeriodRule.CalendarMonth) }) { Text(Ui.t("xi.period_calendar")+(if(s.periodRule==PeriodRule.CalendarMonth) " *" else "")) }
                OutlinedButton(onClick={ vm.setPeriod(PeriodRule.Weekly(java.time.DayOfWeek.MONDAY)) }) { Text(Ui.t("xi.period_weekly")+(if(s.periodRule is PeriodRule.Weekly) " *" else "")) }
            }
            var dayText by remember { mutableStateOf(((s.periodRule as? PeriodRule.MonthlyFromDay)?.day ?: ((Ui.profile.period as? PeriodRule.MonthlyFromDay)?.day ?: 1)).toString()) }
            Row {
                OutlinedButton(onClick={ dayText.toIntOrNull()?.let { if(it in 1..31) vm.setPeriod(PeriodRule.MonthlyFromDay(it)) } }) {
                    Text(Ui.t("xi.period_monthly")+(if(s.periodRule is PeriodRule.MonthlyFromDay) " *" else ""))
                }
                Field("1-31",dayText,{ dayText=it.filter { ch -> ch.isDigit() };dayText.toIntOrNull()?.let { d -> if(d in 1..31) vm.setPeriod(PeriodRule.MonthlyFromDay(d)) } },true)
            }
            Button(modifier=Modifier.semantics { contentDescription=Ui.t("xi.preview") },enabled=!s.busy && s.picked!=null && Currencies.find(s.currencyCode)!=null,onClick={
                Currencies.find(s.currencyCode)?.let { vm.preview(svc,it) }
            }) { Text(Ui.t("xi.preview")) }
        }
        s.plan?.let { p ->
            Line("${Ui.t("xi.fresh")}: ${p.fresh.size} | ${Ui.t("xi.duplicates")}: ${p.duplicates}")
            if(p.held.isNotEmpty()) {
                Line("${Ui.t("xi.held")}: ${p.held.size}",Red)
                p.held.forEach { r ->
                    val amt=r.amount
                    val heldKind=r.date!=null && amt!=null && amt.isPositive &&
                        (r.kind==TxKind.SAVING || r.kind==TxKind.DEBT_PAYMENT || r.kind==TxKind.CREDIT_PAYMENT)
                    if(!heldKind) Line(ltr("#${r.line} ${r.description} [${stateLabel(r.state)}]"),Red)
                    else {
                        Line(ltr("#${r.line} ${r.date} | ${Ui.money(amt!!)} | ${r.description}"))
                        DestinationPicker(r,p.destSnap,s.destinations[r.line]) { vm.setDestination(r.line,it) }
                    }
                }
            }
            if(p.needsAttention.isNotEmpty()) Line("${Ui.t("xi.attention")}: ${p.needsAttention.size}",Red)
            val unknown=p.parsed.rows.filter { it.state==ImportState.UNKNOWN }
            if(unknown.isNotEmpty()) {
                Row { OutlinedButton(onClick={ vm.setAllKinds(svc,TxKind.EXPENSE) }) { Text(Ui.t("xi.review.all_expense")) }
                    OutlinedButton(onClick={ vm.setAllKinds(svc,TxKind.INCOME) }) { Text(Ui.t("xi.review.all_income")) } }
                unknown.forEach { r ->
                    val k=s.kindOverrides[r.line]
                    Line(ltr("#${r.line} ${r.date} | ${r.amount?.let { Ui.money(it) } ?: "-"} | ${r.description}")+(k?.let { " ["+Ui.t(if(it==TxKind.INCOME) "xi.review.income" else "xi.review.expense")+"]" } ?: ""))
                    Row { TextButton(onClick={ vm.setKindOverride(svc,r.line,TxKind.EXPENSE) }) { Text(Ui.t("xi.review.expense")) }
                        TextButton(onClick={ vm.setKindOverride(svc,r.line,TxKind.INCOME) }) { Text(Ui.t("xi.review.income")) } }
                }
            }
            val rej=p.parsed.byState[ImportState.REJECTED]?.size ?: 0
            if(rej>0) Line("${Ui.t("xi.rejected")}: $rej")
            p.totals.toList().sortedBy { it.first.start }.forEach { (period,total) ->
                Line(ltr("${period.start} / ${period.endInclusive}: ${Ui.money(total)}"))
            }
            Line(Ui.t("xi.rows"))
            var page by remember(p) { mutableStateOf(0) }
            Row { OutlinedButton(enabled=page>0,onClick={page--}) { Text("<") }; Text(" ${page+1}/${((p.parsed.rows.size+49)/50).coerceAtLeast(1)} ",color=MainText);OutlinedButton(enabled=(page+1)*50<p.parsed.rows.size,onClick={page++}) { Text(">") } }
            p.parsed.rows.drop(page*50).take(50).forEach { r ->
                Line(ltr("#${r.line} ${r.date?:"-"} | ${r.amount?.let { Ui.money(it) }?:"-"} | ${r.kind?:"-"} | ${r.category} | ${r.description} [${stateLabel(r.state)}]"),
                    if(r.state==ImportState.REJECTED) Muted else MainText)
            }
            if(p.unknownCategories.isNotEmpty()) {
                Line(p.unknownCategories.joinToString(", "))
                Row { Checkbox(s.approved,{ vm.setApproved(it) });Text(Ui.t("xi.approve"),color=MainText) }
            }
            Line(Ui.t("xi.backup"))
            Button(modifier=Modifier.semantics { contentDescription=Ui.t("xi.confirm") },enabled=!s.busy && (p.fresh.isNotEmpty() || s.destinations.values.any { it !is ImportDestination.Skip }) && (p.unknownCategories.isEmpty() || s.approved),onClick={ vm.confirm(svc);bump() }) { Text(Ui.t("xi.confirm")) }
            OutlinedButton(onClick={ s.picked?.let { vm.pick(it) } }) { Text(Ui.t("xi.cancel")) }
        }
        s.batches.forEach { b -> if(!b.undone) OutlinedButton(modifier=Modifier.semantics { contentDescription=Ui.t("xi.undo")+" "+b.fileName },onClick={ undoId=b.id }) { Text(Ui.t("xi.undo")+" "+b.fileName+" ("+b.id.take(8)+")") } }
        s.legacyBatches.forEach { b -> OutlinedButton(modifier=Modifier.semantics { contentDescription=Ui.t("xi.undo_legacy")+" "+b.id.take(8) },onClick={ undoLegacyId=b.id }) { Text(Ui.t("xi.undo_legacy")+" ("+b.id.take(8)+", "+b.rowCount+")") } }
        Msg(s.msg)
    }
    undoId?.let { id -> AlertDialog(onDismissRequest={undoId=null},title={Text(Ui.t("xi.undo"))},text={Text(Ui.t("xi.undo_explain"))},
        confirmButton={TextButton(onClick={ vm.undo(svc,id) { };undoId=null;bump() }) {Text(Ui.t("xi.undo"))}},
        dismissButton={TextButton(onClick={undoId=null}) {Text(Ui.t("xi.cancel"))}}) }
    undoLegacyId?.let { id -> AlertDialog(onDismissRequest={undoLegacyId=null},title={Text(Ui.t("xi.undo_legacy"))},text={Text(Ui.t("xi.undo_explain"))},
        confirmButton={TextButton(onClick={ vm.undoLegacy(svc,id) { };undoLegacyId=null;bump() }) {Text(Ui.t("xi.undo_legacy"))}},
        dismissButton={TextButton(onClick={undoLegacyId=null}) {Text(Ui.t("xi.cancel"))}}) }
}
