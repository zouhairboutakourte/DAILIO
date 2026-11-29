package com.dailio.app.ui

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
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
import com.dailio.app.data.CsvService
import com.dailio.app.data.DashboardBuilder
import com.dailio.app.data.FinanceDatabase
import com.dailio.app.data.FinanceRepository
import com.dailio.app.data.ImportPlan
import com.dailio.app.data.LedgerStore
import com.dailio.app.data.MoneyAmount
import com.dailio.app.data.TaskStore
import com.dailio.app.data.TransactionType
import com.dailio.core.Dashboard
import com.dailio.core.Money
import com.dailio.core.NotebookEntryKind
import com.dailio.core.ParseResult
import com.dailio.core.ParserService
import com.dailio.core.TaskRules
import com.dailio.core.TaskState
import com.dailio.core.TxKind
import java.time.LocalDate
import java.time.YearMonth

private val Navy = Color(0xFF0A0F1D)
private val PanelBg = Color(0xFF131C31)
private val Cyan = Color(0xFF00E5FF)
private val MainText = Color(0xFFF7F8FC)
private val Muted = Color(0xFFB8CDE2)
private val Red = Color(0xFFFF718B)
private val Green = Color(0xFF35D0BA)

/** One database file, several small repositories. The old screen (DailioApp) keeps its own, unchanged. */
internal class AppState(context: Context) {
    val helper = FinanceDatabase(context)
    val repo = FinanceRepository(helper)
    val ledger = LedgerStore(helper)
    val tasks = TaskStore(helper)
    val csv = CsvService()
    fun close() = helper.close()
}

private val TABS = listOf("Accueil", "Tableau", "Saisie", "Dettes", "Daret", "Épargne", "Carnet", "Budget", "Tâches", "Réglages")

/** Entry point. Tab 0 is the previous screen, untouched. The other tabs are new. */
@Composable
fun DailioRoot() {
    val context = LocalContext.current
    val st = remember { AppState(context) }
    DisposableEffect(st) { onDispose { st.close() } }
    var tab by remember { mutableStateOf(0) }
    var version by remember { mutableStateOf(0) }
    val bump = { version += 1 }
    MaterialTheme(colorScheme = darkColorScheme(primary = Cyan, secondary = Green, background = Navy, surface = PanelBg,
        onPrimary = Navy, onSecondary = Navy, onBackground = MainText, onSurface = MainText)) {
        Column(Modifier.fillMaxSize().background(Navy)) {
            Box(Modifier.weight(1f)) {
                if (tab == 0) DailioApp()
                else Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    when (tab) {
                        1 -> DashboardScreen(st, version)
                        2 -> QuickEntryScreen(st, bump)
                        3 -> DebtsScreen(st, version, bump)
                        4 -> DaretScreen(st, version, bump)
                        5 -> GoalsScreen(st, version, bump)
                        6 -> NotebookScreen(st, version, bump)
                        7 -> BudgetScreen(st, version, bump)
                        8 -> TasksScreen(st, version, bump)
                        else -> SettingsScreen(st, version, bump)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().navigationBarsPadding().horizontalScroll(rememberScrollState()).padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TABS.forEachIndexed { i, name -> FilterChip(selected = tab == i, onClick = { tab = i }, label = { Text(name) }) }
            }
        }
    }
}

// ---------- small helpers ----------

private fun money(s: String): Money? = MoneyAmount.parseMinorUnits(s)?.let { if (it > 0) Money(it) else null }
private fun fmt(m: Money) = m.toPlainString() + " MAD"

private fun safe(setMsg: (String) -> Unit, ok: String, block: () -> Unit) {
    try { block(); setMsg(ok) } catch (e: Exception) { setMsg("Non enregistré: " + (e.message ?: "erreur")) }
}

@Composable
private fun Title(text: String) = Text(text, color = MainText, fontSize = 22.sp, fontWeight = FontWeight.Bold)

@Composable
private fun Panel(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = PanelBg), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (title.isNotEmpty()) Text(title, color = MainText, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            content()
        }
    }
}

@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit, number: Boolean = false) {
    OutlinedTextField(value = value, onValueChange = { onChange(it.take(120)) }, modifier = Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(label) },
        keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Decimal else KeyboardType.Text))
}

@Composable
private fun Msg(text: String) { if (text.isNotEmpty()) Text(text, color = Cyan, fontSize = 13.sp) }

@Composable
private fun Line(text: String, color: Color = Muted) = Text(text, color = color, fontSize = 14.sp)

// ---------- Tableau (5 cards, new calculation through the core) ----------

@Composable
private fun DashboardScreen(st: AppState, version: Int) {
    val model = remember(version) {
        DashboardBuilder.build(st.repo.all(), st.ledger.extraFlows(), st.ledger.categories(), st.ledger.capBook(), st.ledger.salaryDay(), LocalDate.now())
    }
    val labels = mapOf(
        Dashboard.AVAILABLE to "Solde disponible", Dashboard.REAL_EXPENSES to "Dépenses réelles",
        Dashboard.SAVINGS to "Épargne / Daret", Dashboard.OBLIGATIONS to "Dettes et remboursements",
        Dashboard.REMAINING to "Reste après dépenses et épargne",
    )
    Title("Tableau")
    Line("Période ${model.period.start} → ${model.period.endInclusive} (nom: ${model.label})")
    model.cards.forEach { c ->
        Panel(labels[c.key] ?: c.key) {
            Text(fmt(c.amount), color = if (c.amount.isNegative) Red else Cyan, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
        }
    }
    if (model.budget.isNotEmpty()) Panel("Budget du mois") {
        model.budget.forEach { b ->
            Line(b.name + ": " + fmt(b.spent) + (b.cap?.let { " / " + fmt(it) } ?: " (sans plafond)") + "  " + b.status.name,
                if (b.status.name == "EXCEEDED") Red else Muted)
        }
    }
    Line("L'onglet Accueil montre l'ancien calcul. Ici: le nouveau calcul (épargne et dettes séparées des dépenses).")
}

// ---------- Saisie rapide (local parser, always asks for confirmation) ----------

@Composable
private fun QuickEntryScreen(st: AppState, bump: () -> Unit) {
    var text by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<ParseResult?>(null) }
    var category by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    val cats = remember(msg) { st.ledger.categories() }
    Title("Saisie rapide")
    Panel("") {
        Field("Ex: 25dh 9hiwa, 150 essence, salaire 8200", text, { text = it })
        Button(onClick = {
            val r = ParserService(cats.map { it.id }.toSet()).parse(text, LocalDate.now())
            result = r; msg = ""
            category = (r as? ParseResult.Draft)?.categoryId?.let { id -> cats.firstOrNull { it.id == id }?.name } ?: ""
        }, modifier = Modifier.fillMaxWidth()) { Text("Analyser") }
    }
    when (val r = result) {
        is ParseResult.NeedsInfo -> Line(if (r.missing == "multiple_amounts") "Plusieurs montants: écris une seule opération." else "Je ne trouve pas de montant.")
        is ParseResult.Draft -> Panel("Brouillon (rien n'est enregistré avant ta confirmation)") {
            Line("Montant: ${fmt(r.amount)}   Type: ${r.kind.name}   Date: ${r.date}")
            if (r.kind == TxKind.INCOME || r.kind == TxKind.EXPENSE) {
                if (r.kind == TxKind.EXPENSE) Field("Catégorie (à confirmer)", category, { category = it })
                Button(onClick = {
                    safe({ msg = it }, "Enregistré.") {
                        val cat = if (r.kind == TxKind.EXPENSE) category else "Revenu"
                        require(cat.isNotBlank()) { "choisis une catégorie" }
                        st.repo.add(r.description.ifBlank { text }, r.amount.centimes,
                            if (r.kind == TxKind.INCOME) TransactionType.INCOME else TransactionType.EXPENSE, cat,
                            r.date.atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli())
                        result = null; text = ""; bump()
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text("Confirmer et enregistrer") }
            } else Line("Ce type (épargne ou carnet) se saisit dans son onglet: Daret, Épargne ou Carnet. Rien n'a été enregistré.")
        }
        null -> {}
    }
    Msg(msg)
}

// ---------- Dettes ----------

@Composable
private fun DebtsScreen(st: AppState, version: Int, bump: () -> Unit) {
    var name by remember { mutableStateOf("") }; var amount by remember { mutableStateOf("") }
    var pay by remember { mutableStateOf("") }; var msg by remember { mutableStateOf("") }
    val debts = remember(version) { st.ledger.debts() }
    Title("Dettes")
    Panel("Nouvelle dette") {
        Field("Créancier", name, { name = it }); Field("Montant dû (MAD)", amount, { amount = it }, true)
        Button(onClick = { safe({ msg = it }, "Dette ajoutée.") {
            st.ledger.addDebt(name, money(amount) ?: throw IllegalArgumentException("montant invalide"), LocalDate.now()); name = ""; amount = ""; bump()
        } }) { Text("Ajouter") }
    }
    Field("Montant du paiement (MAD)", pay, { pay = it }, true)
    debts.forEach { d ->
        Panel(d.name) {
            Line("Reste à payer: " + fmt(d.remaining), if (d.remaining.isZero) Green else MainText)
            if (!d.remaining.isZero) Button(onClick = { safe({ msg = it }, "Paiement enregistré.") {
                st.ledger.payDebt(d.id.toLong(), money(pay) ?: throw IllegalArgumentException("montant invalide"), LocalDate.now()); pay = ""; bump()
            } }) { Text("Payer ce montant") }
        }
    }
    Msg(msg)
}

// ---------- Daret ----------

@Composable
private fun DaretScreen(st: AppState, version: Int, bump: () -> Unit) {
    var name by remember { mutableStateOf("") }; var monthly by remember { mutableStateOf("") }
    var total by remember { mutableStateOf("") }; var collect by remember { mutableStateOf("") }
    var first by remember { mutableStateOf(YearMonth.now().toString()) }; var msg by remember { mutableStateOf("") }
    val darets = remember(version) { st.ledger.darets() }
    Title("Daret (épargne, pas une dépense)")
    Panel("Nouvelle daret") {
        Field("Nom", name, { name = it }); Field("Mensualité (MAD)", monthly, { monthly = it }, true)
        Field("Nombre de mois", total, { total = it }, true); Field("Mon tour (numéro du mois)", collect, { collect = it }, true)
        Field("Premier mois (aaaa-mm)", first, { first = it })
        Button(onClick = { safe({ msg = it }, "Daret ajoutée.") {
            st.ledger.addDaret(name, money(monthly) ?: throw IllegalArgumentException("mensualité invalide"),
                total.toIntOrNull() ?: throw IllegalArgumentException("nombre de mois invalide"),
                collect.toIntOrNull() ?: throw IllegalArgumentException("tour invalide"), YearMonth.parse(first), LocalDate.now())
            name = ""; monthly = ""; total = ""; collect = ""; bump()
        } }) { Text("Ajouter") }
    }
    val now = YearMonth.now()
    darets.forEach { d ->
        Panel(d.name) {
            Line("Payé ${d.paidMonths.size}/${d.totalMonths}, ${fmt(d.monthlyAmount)} par mois. Je reçois ${fmt(d.payoutAmount)} au mois ${d.collectMonth}.")
            if (now !in d.paidMonths && now >= d.firstMonth && now <= d.lastMonth)
                Button(onClick = { safe({ msg = it }, "Mois $now payé.") { st.ledger.markDaretPaid(d.id.toLong(), now, LocalDate.now()); bump() } }) { Text("Payer le mois $now") }
            else Line(if (now in d.paidMonths) "Ce mois est déjà payé." else "Pas de paiement dû ce mois.")
        }
    }
    Msg(msg)
}

// ---------- Épargne (goals) ----------

@Composable
private fun GoalsScreen(st: AppState, version: Int, bump: () -> Unit) {
    var name by remember { mutableStateOf("") }; var target by remember { mutableStateOf("") }
    var emergency by remember { mutableStateOf(false) }; var add by remember { mutableStateOf("") }; var msg by remember { mutableStateOf("") }
    val goals = remember(version) { st.ledger.goals() }
    Title("Épargne")
    Panel("Nouvel objectif") {
        Field("Nom", name, { name = it }); Field("Objectif (MAD)", target, { target = it }, true)
        FilterChip(selected = emergency, onClick = { emergency = !emergency }, label = { Text("Fonds d'urgence") })
        Button(onClick = { safe({ msg = it }, "Objectif ajouté.") {
            st.ledger.addGoal(name, money(target) ?: throw IllegalArgumentException("objectif invalide"), null, emergency, LocalDate.now()); name = ""; target = ""; bump()
        } }) { Text("Ajouter") }
    }
    Field("Montant à ajouter (MAD)", add, { add = it }, true)
    goals.forEach { g ->
        Panel(g.name + if (g.isEmergencyFund) " (urgence)" else "") {
            Line("${fmt(g.saved)} / ${fmt(g.target)}  (${g.progressBp / 100}%)")
            Button(onClick = { safe({ msg = it }, "Ajouté.") {
                st.ledger.contribute(g.id.toLong(), money(add) ?: throw IllegalArgumentException("montant invalide"), LocalDate.now()); add = ""; bump()
            } }) { Text("Ajouter ce montant") }
        }
    }
    Msg(msg)
}

// ---------- Carnet de crédit ----------

@Composable
private fun NotebookScreen(st: AppState, version: Int, bump: () -> Unit) {
    var label by remember { mutableStateOf("") }; var amount by remember { mutableStateOf("") }; var msg by remember { mutableStateOf("") }
    val books = remember(version) { st.ledger.notebooks() }
    Title("Carnet de crédit")
    Panel("Nouveau carnet") {
        Field("Nom (ex: épicier)", label, { label = it })
        Button(onClick = { safe({ msg = it }, "Carnet ouvert.") {
            require(label.isNotBlank()) { "donne un nom" }; st.ledger.openNotebook(label, LocalDate.now()); label = ""; bump()
        } }) { Text("Ouvrir") }
    }
    Field("Montant (MAD)", amount, { amount = it }, true)
    books.forEach { b ->
        Panel("Carnet #${b.id}" + if (b.isClosed) " (fermé)" else "") {
            Line("Solde dû: " + fmt(b.balance))
            val paid = b.entries.filter { it.kind == NotebookEntryKind.PAYMENT }.fold(Money.ZERO) { a, e -> a + (-e.delta) }
            Line("Déjà payé: " + fmt(paid))
            if (!b.isClosed) {
                Button(onClick = { safe({ msg = it }, "Achat noté.") {
                    st.ledger.charge(b.id.toLong(), LocalDate.now(), money(amount) ?: throw IllegalArgumentException("montant invalide")); amount = ""; bump() } }) { Text("Noter un achat à crédit") }
                Button(onClick = { safe({ msg = it }, "Paiement noté.") {
                    st.ledger.payNotebook(b.id.toLong(), LocalDate.now(), money(amount) ?: throw IllegalArgumentException("montant invalide")); amount = ""; bump() } }) { Text("Noter un paiement") }
                if (b.balance.isZero && b.entries.isNotEmpty()) Button(onClick = { safe({ msg = it }, "Carnet fermé.") { st.ledger.closeNotebook(b.id.toLong(), LocalDate.now()); bump() } }) { Text("Fermer (solde 0)") }
            }
        }
    }
    Msg(msg)
}

// ---------- Budget (categories + caps of the current period) ----------

@Composable
private fun BudgetScreen(st: AppState, version: Int, bump: () -> Unit) {
    var newCat by remember { mutableStateOf("") }; var msg by remember { mutableStateOf("") }
    val cats = remember(version) { st.ledger.categories() }
    val model = remember(version) {
        DashboardBuilder.build(st.repo.all(), st.ledger.extraFlows(), cats, st.ledger.capBook(), st.ledger.salaryDay(), LocalDate.now())
    }
    Title("Budget ${model.label}")
    Line("Chaque mois a ses propres plafonds. Changer le plafond de ce mois ne change pas les autres mois.")
    if (cats.isEmpty()) Button(onClick = { safe({ msg = it }, "Catégories ajoutées.") { st.ledger.addDefaultCategories(); bump() } }) { Text("Ajouter les 9 catégories par défaut") }
    Panel("Nouvelle catégorie") {
        Field("Nom", newCat, { newCat = it })
        Button(onClick = { safe({ msg = it }, "Catégorie ajoutée.") { st.ledger.addCategory(newCat); newCat = ""; bump() } }) { Text("Ajouter") }
    }
    cats.forEach { c ->
        val line = model.budget.firstOrNull { it.categoryId == c.id }
        var cap by remember(version, c.id) { mutableStateOf(line?.cap?.toPlainString() ?: "") }
        Panel(c.name) {
            Line("Dépensé: " + fmt(line?.spent ?: Money.ZERO) + "   État: " + (line?.status?.name ?: "NO_CAP"))
            Field("Plafond de ce mois (MAD, vide = aucun)", cap, { cap = it }, true)
            Button(onClick = { safe({ msg = it }, "Plafond enregistré pour ${model.periodKey}.") {
                st.ledger.setCap(model.periodKey, c.id, if (cap.isBlank()) null else (money(cap) ?: throw IllegalArgumentException("montant invalide"))); bump()
            } }) { Text("Enregistrer") }
        }
    }
    Msg(msg)
}

// ---------- Tâches + agenda ----------

@Composable
private fun TasksScreen(st: AppState, version: Int, bump: () -> Unit) {
    var title by remember { mutableStateOf("") }; var due by remember { mutableStateOf("") }; var msg by remember { mutableStateOf("") }
    val tasks = remember(version) { st.tasks.tasks() }
    val today = LocalDate.now()
    Title("Tâches")
    Panel("Nouvelle tâche") {
        Field("Titre", title, { title = it }); Field("Date limite (aaaa-mm-jj, facultatif)", due, { due = it })
        Button(onClick = { safe({ msg = it }, "Tâche ajoutée.") {
            st.tasks.addTask(title, if (due.isBlank()) null else LocalDate.parse(due.trim()), today); title = ""; due = ""; bump()
        } }) { Text("Ajouter") }
    }
    tasks.forEach { t ->
        val s = TaskRules.state(t, today)
        Panel(t.title) {
            Line((t.dueOn?.toString() ?: "sans date") + "  " + s.name, if (s == TaskState.OVERDUE) Red else Muted)
            if (s != TaskState.DONE) Button(onClick = { safe({ msg = it }, "Fait.") { st.tasks.complete(t.id.toLong(), today); bump() } }) { Text("Fait") }
        }
    }
    val agenda = TaskRules.agenda(tasks, YearMonth.from(today))
    Panel("Agenda ${YearMonth.from(today)}") {
        if (agenda.isEmpty()) Line("Rien ce mois-ci.")
        agenda.forEach { (day, list) -> Line(day.toString() + ": " + list.joinToString(", ") { it.title }) }
    }
    Msg(msg)
}

// ---------- Réglages, rappels, CSV ----------

@Composable
private fun SettingsScreen(st: AppState, version: Int, bump: () -> Unit) {
    val context = LocalContext.current
    var salary by remember(version) { mutableStateOf(st.ledger.salaryDay().toString()) }
    var msg by remember { mutableStateOf("") }
    var csvText by remember { mutableStateOf("") }
    var plan by remember { mutableStateOf<ImportPlan?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) { Reminders.schedule(context); msg = "Rappels activés (vers 9h chaque jour)." } else msg = "Permission refusée: pas de rappels."
    }
    Title("Réglages")
    Panel("Jour du salaire") {
        Field("Jour (1 à 31, ex: 27)", salary, { salary = it }, true)
        Button(onClick = { safe({ msg = it }, "Jour du salaire enregistré.") {
            st.ledger.setSalaryDay(salary.toIntOrNull() ?: throw IllegalArgumentException("jour invalide")); bump() } }) { Text("Enregistrer") }
    }
    Panel("Rappels") {
        Line("Une notification par jour vers 9h: tâches, daret du mois non payée.")
        Button(onClick = {
            if (Build.VERSION.SDK_INT >= 33) launcher.launch("android.permission.POST_NOTIFICATIONS")
            else { Reminders.schedule(context); msg = "Rappels activés (vers 9h chaque jour)." }
        }) { Text("Activer les rappels") }
        Button(onClick = { Reminders.cancel(context); msg = "Rappels désactivés." }) { Text("Désactiver") }
    }
    Panel("Export CSV") {
        Line("Partage tes transactions en texte CSV (s'ouvre dans Excel).")
        Button(onClick = {
            val csv = st.csv.export(st.repo.all())
            if (csv.length > 200_000) msg = "Fichier trop gros pour le partage direct."
            else context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, csv) }, "Export CSV"))
        }) { Text("Exporter") }
    }
    Panel("Import CSV (aperçu d'abord)") {
        Field("Colle le contenu CSV ici", csvText, { csvText = it })
        Button(onClick = { plan = st.csv.plan(csvText, st.repo.all()); msg = "" }) { Text("Aperçu (n'écrit rien)") }
        plan?.let { p ->
            Line("À ajouter: ${p.toInsert.size}   Déjà présentes: ${p.duplicates}   À vérifier: ${p.conflicts.size}   Non importables: ${p.unsupportedKinds.size}   Erreurs: ${p.errors.size}")
            p.errors.take(5).forEach { Line("Ligne ${it.line}: ${it.message}", Red) }
            if (p.toInsert.isNotEmpty()) Button(onClick = { safe({ msg = it }, "Import terminé.") {
                val n = st.csv.apply(st.helper, p); plan = null; csvText = ""; msg = "$n lignes ajoutées."; bump()
            } }) { Text("Importer ${p.toInsert.size} lignes") }
        }
    }
    Msg(msg)
}
