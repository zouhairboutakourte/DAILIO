package com.dailio.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.dailio.app.data.*
import com.dailio.core.*

/** Phase 1 only imports the expense table. Original workbook is never saved or modified. */
private fun fileInfo(ctx:android.content.Context,uri:android.net.Uri):String = try {
    ctx.contentResolver.query(uri,null,null,null,null)?.use { c ->
        if(c.moveToFirst()) {
            val n=c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);val z=c.getColumnIndex(android.provider.OpenableColumns.SIZE)
            val name=if(n>=0) c.getString(n).orEmpty() else "";val size=if(z>=0&&!c.isNull(z)) c.getLong(z) else -1L
            name+(if(size>=0) " ("+(if(size>=1024*1024) "%.1f MB".format(size/1048576.0) else "%d KB".format((size+1023)/1024))+")" else "")
        } else "" }.orEmpty()
} catch(e:Exception) { "" }
internal fun ltr(s:String)=if(Ui.profile.isRtl) "\u2066"+s+"\u2069" else s
/** Phase-1 panel kept unchanged for its existing UI tests. The R1 flow is [ExcelImportPanel]. */
@Composable internal fun ExcelImportPanelLegacy(st:AppState,bump:()->Unit,initialBook:XlsxBook?=null,initialPicked:String="") {
    val ctx=LocalContext.current;val svc=remember(st) { ExcelImportService(st.helper,ctx) }
    var book by remember { mutableStateOf(initialBook) }
    var candidate by remember { mutableStateOf(initialBook?.let { XlsxImport.candidates(it).firstOrNull { c -> c.sheet=="Dépenses" } }) }
    var cols by remember { mutableStateOf(candidate?.columns) }
    var preview by remember { mutableStateOf<ExcelImportPlan?>(null) }
    var approved by remember { mutableStateOf(false) };var msg by remember { mutableStateOf("") }
    var batches by remember { mutableStateOf(svc.batches()) };var undo by remember { mutableStateOf<String?>(null) }
    fun reset() { preview=null;approved=false }
    var status by rememberSaveable { mutableStateOf("") };var busy by remember { mutableStateOf(false) }
    var pickedUri by rememberSaveable { mutableStateOf(initialPicked) };var savedCols by rememberSaveable { mutableStateOf("") }
    var step by rememberSaveable { mutableStateOf("") }
    fun encode(c:XlsxColumns)=listOf(c.date,c.amount,c.category?:-1,c.description?:-1).joinToString(",")
    fun decode(t:String,n:Int):XlsxColumns? = t.split(",").mapNotNull { it.toIntOrNull() }.takeIf { it.size==4 }?.let { v ->
        if(v[0] in 0 until n && v[1] in 0 until n && v[2] < n && v[3] < n) XlsxColumns(v[0],v[1],v[2].takeIf { it>=0 },v[3].takeIf { it>=0 }) else null }
    fun load(b:XlsxBook,restore:String="") {
        reset();book=b;candidate=XlsxImport.candidates(b).firstOrNull { it.sheet=="Dépenses" }
        cols=candidate?.let { c -> (if(restore.isNotEmpty()) decode(restore,c.headers.size) else null) ?: c.columns }
        msg=if(candidate==null) Ui.t("xi.none") else ""
        step=step+" | 4 "+(if(candidate==null) "sheet Dépenses NOT found" else "sheet Dépenses found")
    }
    LaunchedEffect(cols) { cols?.let { savedCols=encode(it) } }
    val scope=rememberCoroutineScope()
    /** Reads the picked document off the main thread. Every stage is recorded in `step` (kept across Activity recreation). */
    fun readUri(uriText:String,restoreMapping:String="") {
        val uri=android.net.Uri.parse(uriText)
        val info=fileInfo(ctx,uri);status=Ui.t("xi.st.sel")+": "+ltr(info)+" | "+Ui.t("xi.st.reading");busy=true
        reset();book=null;candidate=null;cols=null;msg="";step="1 picked | 2 reading"
        scope.launch {
            var stage="2 open"
            val res=withContext(Dispatchers.IO) { try {
                val bytes=ctx.contentResolver.openInputStream(uri)!!.use { stream ->
                    val out=java.io.ByteArrayOutputStream();val buf=ByteArray(8192)
                    while(true) { val n=stream.read(buf);if(n<0) break;require(out.size()+n<=12*1024*1024) { "12 MB maximum" };out.write(buf,0,n) };out.toByteArray()
                }
                stage="3 parse"
                val b=XlsxRead.read(bytes)
                Triple(Result.success(b),bytes.size,b.sheets.size)
            } catch(e:Throwable) { Triple(Result.failure<XlsxBook>(e),-1,-1) } }
            busy=false
            res.first.onSuccess { step="1 picked | 2 read ${res.second} bytes | 3 parsed ${res.third} sheets";load(it,restoreMapping);status=Ui.t("xi.st.sel")+": "+ltr(info)+" | "+Ui.t("xi.st.ok") }
                .onFailure { step="1 picked | FAILED at $stage: ${it.javaClass.simpleName}";pickedUri=if(it is SecurityException) "" else pickedUri
                    status=Ui.t("xi.st.sel")+": "+ltr(info)+" | "+Ui.t("xi.st.fail");msg=(if(it is OutOfMemoryError) "12 MB maximum" else it.message)?:"Invalid .xlsx" }
        }
    }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri==null) { status=Ui.t("xi.st.none") } else {
            try { ctx.contentResolver.takePersistableUriPermission(uri,android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch(_:Exception) { }
            pickedUri=uri.toString();savedCols="";readUri(pickedUri)
        }
    }
    // After the Activity is recreated (rotation, system picker in front, low memory) the loaded workbook is gone: read the same document again and restore the column mapping.
    LaunchedEffect(Unit) { if(initialBook==null && book==null && pickedUri.isNotEmpty() && !busy) readUri(pickedUri,savedCols) }
    Panel(Ui.t("xi.title")) {
        Line(Ui.t("xi.scope"));Line(Ui.t("xi.period"));Line(Ui.t("xi.warning"))
        Line(if(status.isEmpty()) Ui.t("xi.st.none") else status)
        if(step.isNotEmpty()) Line(Ui.t("xi.step")+": "+ltr(step))
        if(Ui.code!="MAD") Line(Ui.t("xi.why_mad")+": "+ltr(Ui.code),Red)
        Button(enabled=!busy,onClick={ picker.launch(arrayOf("*/*")) }) { Text(Ui.t("xi.pick")) }
        candidate?.let { c ->
            Line("${Ui.t("xi.sheet")}: ${c.sheet}");Line(Ui.t("xi.currency"))
            cols?.let { m ->
                ImportColumn(Ui.t("xi.date"),c.headers,m.date,false) { cols=m.copy(date=it!!);reset() }
                ImportColumn(Ui.t("xi.amount"),c.headers,m.amount,false) { cols=m.copy(amount=it!!);reset() }
                ImportColumn(Ui.t("xi.category"),c.headers,m.category,true) { cols=m.copy(category=it);reset() }
                ImportColumn(Ui.t("xi.description"),c.headers,m.description,true) { cols=m.copy(description=it);reset() }
                Button(enabled=Ui.code=="MAD",onClick={ try {
                    val used=listOfNotNull(m.date,m.amount,m.category,m.description)
                    require(used.distinct().size==used.size) { Ui.t("xi.mapping_error") }
                    preview=svc.plan(XlsxImport.parse(book!!.sheets.first { it.name==c.sheet },c.headerRow,m,Currencies.MAD));approved=false;msg=""
                } catch(e:Exception) { msg=e.message?:"Preview failed" } }) { Text(Ui.t("xi.preview")) }
            }
        }
        preview?.let { p ->
            Line("${Ui.t("xi.fresh")}: ${p.fresh.size} | ${Ui.t("xi.duplicates")}: ${p.duplicates} | ${Ui.t("xi.errors")}: ${p.parsed.errors.size}")
            p.totals.toList().sortedBy { it.first.start }.forEach { (period,total) ->
                Line(ltr("${period.start} / ${period.endInclusive}: ${Ui.money(total)}"))
                var expected by remember(p,period) { mutableStateOf("") }
                Field(Ui.t("xi.expected"),expected,{ expected=it },true)
                AmountParser.parseOrNull(expected,Currencies.MAD,Ui.profile.style.decimalSep)?.takeIf { it.minor>=0 }?.let { Line(Ui.t("xi.difference")+": "+Ui.money(total-Money(it.minor))) }
            }
            Line(Ui.t("xi.compare"));Line(Ui.t("xi.rows"))
            var page by remember(p) { mutableStateOf(0) }
            Row { OutlinedButton(enabled=page>0,onClick={page--}) { Text("<") }; Text(" ${page+1}/${((p.parsed.rows.size+49)/50).coerceAtLeast(1)} ",color=MainText);OutlinedButton(enabled=(page+1)*50<p.parsed.rows.size,onClick={page++}) { Text(">") } }
            p.parsed.rows.drop(page*50).take(50).forEach { r -> Line(ltr("#${r.line} ${r.date} | ${Ui.money(r.amount)} | ${r.category} | ${r.description}")) }
            p.parsed.errors.take(50).forEach { Line("#${it.line}: ${if(it.message==XlsxImport.FOREIGN_CURRENCY) Ui.t("xi.foreign_currency") else it.message}",Red) }
            if(p.parsed.errors.isNotEmpty()) Line(Ui.t("xi.invalid"),Red)
            if(p.unknown.isNotEmpty()) {
                Line(p.unknown.joinToString(", "))
                Row { Checkbox(approved,{approved=it});Text(Ui.t("xi.approve"),color=MainText) }
            }
            Line(Ui.t("xi.backup"))
            Button(enabled=Ui.code=="MAD" && p.fresh.isNotEmpty() && p.parsed.errors.isEmpty() && (p.unknown.isEmpty() || approved),onClick={ try {
                svc.confirm(p,if(approved) p.unknown else emptySet(),Ui.profile.currency)
                reset();book=null;candidate=null;cols=null;pickedUri="";savedCols="";step="";status="";batches=svc.batches();msg=Ui.t("xi.done");bump()
            } catch(e:Exception) { msg=e.message?:"Import refused";reset() } }) { Text(Ui.t("xi.confirm")) }
            OutlinedButton(onClick={reset()}) { Text(Ui.t("xi.cancel")) }
        }
        batches.forEach { id -> OutlinedButton(onClick={undo=id}) { Text(Ui.t("xi.undo")+" "+id.take(8)) } }
        Msg(msg)
    }
    undo?.let { id -> AlertDialog(onDismissRequest={undo=null},title={Text(Ui.t("xi.undo"))},text={Text(Ui.t("xi.undo_explain"))},
        confirmButton={TextButton(onClick={try { svc.undo(id);batches=svc.batches();reset();bump();msg=Ui.t("xi.done") } catch(e:Exception) { msg=e.message?:"Undo refused" };undo=null}) {Text(Ui.t("xi.undo"))}},
        dismissButton={TextButton(onClick={undo=null}) {Text(Ui.t("xi.cancel"))}}) }
}
@Composable private fun ImportColumn(label:String,headers:List<String>,selected:Int?,optional:Boolean,onSelect:(Int?)->Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(modifier=Modifier.fillMaxWidth(),onClick={open=true}) { Text(label+": "+(selected?.let { "${ltr("${it+1}.")} ${headers.getOrNull(it).orEmpty()}" }?:"-")) }
        DropdownMenu(open,{open=false}) {
            if(optional) DropdownMenuItem(text={Text("-")},onClick={onSelect(null);open=false})
            headers.forEachIndexed { i,h -> DropdownMenuItem(text={Text("${ltr("${i+1}.")} $h")},onClick={onSelect(i);open=false}) }
        }
    }
}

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
    Box {
        OutlinedButton(modifier=Modifier.fillMaxWidth(),onClick={ open=true }) {
            Text((picked?.let { destLabel(it,snap) } ?: Ui.t("xi.dest.choose"))+(if(picked==null) "" else "")) }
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
            Button(enabled=!s.busy,onClick={ picker.launch(arrayOf("*/*")) }) { Text(Ui.t("xi.pick")) }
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
            Button(enabled=!s.busy && s.picked!=null && Currencies.find(s.currencyCode)!=null,onClick={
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
            Button(enabled=!s.busy && (p.fresh.isNotEmpty() || s.destinations.values.any { it !is ImportDestination.Skip }) && (p.unknownCategories.isEmpty() || s.approved),onClick={ vm.confirm(svc);bump() }) { Text(Ui.t("xi.confirm")) }
            OutlinedButton(onClick={ s.picked?.let { vm.pick(it) } }) { Text(Ui.t("xi.cancel")) }
        }
        s.batches.forEach { b -> if(!b.undone) OutlinedButton(onClick={ undoId=b.id }) { Text(Ui.t("xi.undo")+" "+b.fileName+" ("+b.id.take(8)+")") } }
        Msg(s.msg)
    }
    undoId?.let { id -> AlertDialog(onDismissRequest={undoId=null},title={Text(Ui.t("xi.undo"))},text={Text(Ui.t("xi.undo_explain"))},
        confirmButton={TextButton(onClick={ vm.undo(svc,id) { };undoId=null;bump() }) {Text(Ui.t("xi.undo"))}},
        dismissButton={TextButton(onClick={undoId=null}) {Text(Ui.t("xi.cancel"))}}) }
}
