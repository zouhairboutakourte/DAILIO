package com.dailio.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dailio.app.data.DashboardBuilder
import com.dailio.app.data.TransactionType
import com.dailio.core.Assistant
import com.dailio.core.AskIntent
import com.dailio.core.Dashboard
import com.dailio.core.Money
import com.dailio.core.ParseResult
import com.dailio.core.ParserService
import com.dailio.core.TxKind
import java.time.LocalDate
import java.time.YearMonth

/** One line of the chat. Drafts are the only thing that can write, and only after Confirm. */
internal sealed interface ChatItem
internal class UserText(val text: String) : ChatItem
internal class BotText(val text: String) : ChatItem
internal class DraftItem(val kind: TxKind, amount: Money, val date: LocalDate, val description: String, category: String) : ChatItem {
    var amount by mutableStateOf(amount)
    var category by mutableStateOf(category)
    var editing by mutableStateOf(false)
    /** 0 pending, 1 saved, 2 cancelled */
    var state by mutableStateOf(0)
}

private val DEBT_WORDS = listOf("dette", "debt", "deuda", "dyoun", "dyali", "ديون", "دين", "ديوني", "ديالي")
private val DARET_WORDS = listOf("daret", "دارت", "tontine")
private val SUMMARY_WORDS = listOf("resume", "résumé", "summary", "resumen", "molakhas", "ملخص")

internal fun assistantModel(st: AppState) =
    DashboardBuilder.build(st.repo.all(), st.ledger.extraFlows(), st.ledger.categories(), st.ledger.capBook(), Ui.profile.period, Ui.profile.periodLabelBy, LocalDate.now())

/** Pure routing: what the assistant answers to a free-text message. Read-only except for the drafts it returns. */
internal fun assistantReply(st: AppState, text: String): List<ChatItem> {
    val q = Assistant.fold(text)
    val cats = st.ledger.categories()
    fun has(ws: List<String>) = ws.any { q.contains(Assistant.fold(it)) }
    val model = assistantModel(st)
    val cards = model.cards.associate { it.key to it.amount }
    if (has(SUMMARY_WORDS)) return listOf(BotText(Ui.t("ai.summary", "s" to Ui.money(cards[Dashboard.REAL_EXPENSES] ?: Money.ZERO), "r" to Ui.money(cards[Dashboard.REMAINING] ?: Money.ZERO), "v" to Ui.money(cards[Dashboard.SAVINGS] ?: Money.ZERO))))
    if (has(DARET_WORDS)) {
        val now = YearMonth.now()
        val due = st.ledger.darets().filter { now !in it.paidMonths && now >= it.firstMonth && now <= it.lastMonth }
        return listOf(BotText(if (due.isEmpty()) Ui.t("ai.daret_none") else Ui.t("ai.daret_due", "n" to "${due.size}", "a" to Ui.money(due.fold(Money.ZERO) { a, d -> a + d.monthlyAmount }))))
    }
    if (has(DEBT_WORDS) && !q.any { it.isDigit() }) {
        val open = st.ledger.debts().filter { !it.remaining.isZero }
        return listOf(BotText(if (open.isEmpty()) Ui.t("ai.debts_none") else Ui.t("ai.debts_total", "a" to Ui.money(open.fold(Money.ZERO) { a, d -> a + d.remaining }), "n" to "${open.size}")))
    }
    fun answer(): List<ChatItem>? {
        val ins = model.insights ?: return null
        val (intent, _) = Assistant.classify(text, cats)
        if (intent == AskIntent.UNKNOWN) return null
        val ctx = com.dailio.core.AssistantContext(ins, cards[Dashboard.REMAINING] ?: Money.ZERO, cards[Dashboard.SAVINGS] ?: Money.ZERO, cats, Ui.profile.language)
        val r = Assistant.answer(text, ctx, { Ui.money(it) }, { c -> com.dailio.core.CategoryNames.display(c.id, c.name, Ui.profile.language) })
        return listOf(BotText(Ui.t(r.key, *r.args.map { it.key to it.value }.toTypedArray())))
    }
    fun draft(): List<ChatItem>? = when (val r = ParserService(cats.map { it.id }.toSet()).parse(text, LocalDate.now(), Ui.profile.currency, Ui.profile.style.decimalSep)) {
        is ParseResult.Draft -> {
            if (r.kind == TxKind.INCOME || r.kind == TxKind.EXPENSE) {
                val cat = r.categoryId?.let { id -> cats.firstOrNull { it.id == id }?.name } ?: ""
                listOf(DraftItem(r.kind, r.amount, r.date, r.description.ifBlank { text }, if (r.kind == TxKind.INCOME) "Revenu" else cat))
            } else listOf(BotText(Ui.t("ai.other_kind")))
        }
        is ParseResult.NeedsInfo -> if (r.missing == "multiple_amounts") listOf(BotText(Ui.t("ai.multi"))) else null
    }
    val question = text.contains('?') || text.contains('؟') || text.none { it.isDigit() }
    return (if (question) answer() ?: draft() else draft() ?: answer())
        ?: listOf(BotText(if (text.any { it.isDigit() }) Ui.t("ai.no_amount") else Ui.t("ask.help")))
}

@Composable
internal fun AssistantScreen(st: AppState, bump: () -> Unit, onClose: () -> Unit) {
    val items = remember { mutableStateListOf<ChatItem>(BotText(Ui.t("ai.hello"))) }
    var input by remember { mutableStateOf("") }
    val list = rememberLazyListState()
    fun send(t: String) {
        val text = t.trim(); if (text.isEmpty()) return
        items.add(UserText(text)); input = ""
        items.addAll(try { assistantReply(st, text) } catch (e: Exception) { listOf(BotText(Ui.t("msg.not_saved", "e" to (e.message ?: "?")))) })
    }
    LaunchedEffect(items.size) { list.animateScrollToItem((items.size - 1).coerceAtLeast(0)) }
    Column(Modifier.fillMaxSize().background(Navy).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            IconButton(onClick = onClose, modifier = Modifier.semantics { contentDescription = "ai:close" }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Muted) }
            Box(Modifier.size(38.dp).background(Color(0xFF1B2552), RoundedCornerShape(19.dp)), contentAlignment = Alignment.Center) { Icon(Icons.Filled.AutoAwesome, null, tint = Dt.Violet) }
            Column { Text(Ui.t("ai.title"), color = MainText, fontWeight = FontWeight.Bold, fontSize = 18.sp); Text(Ui.t("ai.sub"), color = Muted, fontSize = 12.sp) }
        }
        LazyColumn(Modifier.weight(1f).padding(horizontal = 12.dp), state = list, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(items) { it ->
                when (it) {
                    is UserText -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        Box(Modifier.widthIn(max = 280.dp).background(Color(0xFF0B6E85), RoundedCornerShape(16.dp)).padding(12.dp)) { Text(it.text, color = MainText, fontSize = 15.sp) }
                    }
                    is BotText -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
                        Box(Modifier.widthIn(max = 300.dp).background(PanelBg, RoundedCornerShape(16.dp)).border(1.dp, Dt.Border, RoundedCornerShape(16.dp)).padding(12.dp)) { Text(it.text, color = MainText, fontSize = 15.sp) }
                    }
                    is DraftItem -> DraftBubble(it, st, bump) { items.add(BotText(it)) }
                }
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("ai.chip_debts", "ai.chip_summary", "ai.chip_daret").forEach { k ->
                Box(Modifier.clip(RoundedCornerShape(50)).background(PanelBg).border(1.dp, Dt.Border, RoundedCornerShape(50)).clickable { send(Ui.t(k)) }.padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Text(Ui.t(k), color = Muted, fontSize = 12.sp)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = input, onValueChange = { input = it.take(240) }, modifier = Modifier.weight(1f).semantics { contentDescription = "ai:input" }, singleLine = true,
                placeholder = { Text(Ui.t("ai.placeholder"), fontSize = 13.sp) }, shape = RoundedCornerShape(24.dp))
            FilledIconButton(onClick = { send(input) }, modifier = Modifier.semantics { contentDescription = "ai:send" }) { Icon(Icons.AutoMirrored.Filled.Send, Ui.t("ai.send")) }
        }
    }
}

@Composable
private fun DraftBubble(d: DraftItem, st: AppState, bump: () -> Unit, say: (String) -> Unit) {
    val cats = remember(d.state) { st.ledger.categories() }
    var amountText by remember(d.editing) { mutableStateOf(Ui.editText(d.amount)) }
    var err by remember { mutableStateOf("") }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
        Column(Modifier.widthIn(max = 320.dp).background(PanelBg, RoundedCornerShape(16.dp)).border(1.dp, Cyan.copy(alpha = 0.4f), RoundedCornerShape(16.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val kindName = if (d.kind == TxKind.INCOME) Ui.t("ai.kind_income") else Ui.t("ai.kind_expense")
            Text(Ui.t("ai.understood", "k" to kindName, "a" to Ui.money(d.amount), "d" to Ui.date(d.date)), color = MainText, fontSize = 15.sp)
            if (d.kind == TxKind.EXPENSE) Text(Ui.t("common.category") + ": " + (cats.firstOrNull { it.name == d.category }?.let { com.dailio.core.CategoryNames.display(it.id, it.name, Ui.profile.language) } ?: d.category.ifBlank { "?" }), color = Muted, fontSize = 13.sp)
            when {
                d.state == 1 -> Text(Ui.t("ai.saved"), color = Green, fontSize = 13.sp)
                d.state == 2 -> Text(Ui.t("ai.cancelled"), color = Muted, fontSize = 13.sp)
                d.editing -> {
                    OutlinedTextField(value = amountText, onValueChange = { amountText = it.take(20) }, singleLine = true, label = { Text(Ui.t("ai.edit_amount")) }, modifier = Modifier.fillMaxWidth())
                    if (d.kind == TxKind.EXPENSE) {
                        OutlinedTextField(value = d.category, onValueChange = { d.category = it.take(40) }, singleLine = true, label = { Text(Ui.t("ai.pick_cat")) }, modifier = Modifier.fillMaxWidth())
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            cats.filter { it.kind != com.dailio.core.CategoryKind.SAVINGS }.forEach { c ->
                                val n = com.dailio.core.CategoryNames.display(c.id, c.name, Ui.profile.language)
                                AssistChip(onClick = { d.category = c.name }, label = { Text(n, fontSize = 12.sp) })
                            }
                        }
                    }
                    Button(onClick = { Ui.parse(amountText)?.let { d.amount = it; d.editing = false; err = "" } ?: run { err = Ui.t("err.invalid_amount") } }) { Text(Ui.t("ai.apply")) }
                }
                else -> {
                    if (d.kind == TxKind.EXPENSE && d.category.isBlank()) {
                        Text(Ui.t("ai.category_q"), color = Muted, fontSize = 13.sp)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            cats.filter { it.kind != com.dailio.core.CategoryKind.SAVINGS }.forEach { c ->
                                AssistChip(onClick = { d.category = c.name }, label = { Text(com.dailio.core.CategoryNames.display(c.id, c.name, Ui.profile.language), fontSize = 12.sp) })
                            }
                        }
                        if (cats.isEmpty()) Text(Ui.t("budget.add_defaults"), color = Muted, fontSize = 12.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            safe({ err = if (it == Ui.t("msg.saved")) "" else it }, Ui.t("msg.saved")) {
                                val cat = if (d.kind == TxKind.INCOME) "Revenu" else d.category
                                require(cat.isNotBlank()) { Ui.t("err.pick_category") }
                                st.repo.add(d.description, d.amount.centimes, if (d.kind == TxKind.INCOME) TransactionType.INCOME else TransactionType.EXPENSE, cat,
                                    d.date.atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli())
                                d.state = 1; bump(); say(Ui.t("ai.saved"))
                            }
                        }, modifier = Modifier.semantics { contentDescription = "ai:confirm" }) { Text(Ui.t("common.confirm"), fontSize = 13.sp) }
                        OutlinedButton(onClick = { d.editing = true }) { Text(Ui.t("common.edit"), fontSize = 13.sp) }
                        OutlinedButton(onClick = { d.state = 2 }, modifier = Modifier.semantics { contentDescription = "ai:cancel" }) { Text(Ui.t("common.cancel"), fontSize = 13.sp) }
                    }
                    Text(Ui.t("ai.nothing_saved"), color = Muted, fontSize = 11.sp)
                }
            }
            if (err.isNotEmpty()) Text(err, color = Red, fontSize = 12.sp)
        }
    }
}
