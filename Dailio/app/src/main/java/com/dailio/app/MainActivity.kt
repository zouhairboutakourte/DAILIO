package com.dailio.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.TrendingDown
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dailio.app.data.FinanceCalculator
import com.dailio.app.data.FinanceDatabase
import com.dailio.app.data.FinanceRepository
import com.dailio.app.data.FinanceTransaction
import com.dailio.app.data.MoneyAmount
import com.dailio.app.data.TransactionType
import java.util.Locale

private val Navy = Color(0xFF0A0F1D)
private val Panel = Color(0xFF131C31)
private val Raised = Color(0xFF1B2942)
private val Cyan = Color(0xFF00E5FF)
private val Green = Color(0xFF35D0BA)
private val Red = Color(0xFFFF718B)
private val MainText = Color(0xFFF7F8FC)
private val Muted = Color(0xFFB8CDE2)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { com.dailio.app.ui.DailioRoot() }
    }
}

@Composable
internal fun DailioApp() {
    val context = LocalContext.current
    val repository = remember { FinanceRepository(FinanceDatabase(context)) }
    DisposableEffect(repository) { onDispose { repository.close() } }

    var transactions by remember { mutableStateOf(repository.all()) }
    var description by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("Divers") }
    var selectedType by remember { mutableStateOf(TransactionType.EXPENSE) }
    var feedback by remember { mutableStateOf(com.dailio.app.ui.Ui.t("home.feedback_default")) }
    val summary = remember(transactions) { FinanceCalculator.summarize(transactions) }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = Cyan, secondary = Green, background = Navy, surface = Panel,
        onPrimary = Navy, onSecondary = Navy, onBackground = MainText, onSurface = MainText
    )) {
        Scaffold(containerColor = Navy) { padding ->
            LazyColumn(
                modifier = Modifier.fillMaxSize()
                    .background(Brush.verticalGradient(listOf(Navy, Color(0xFF0D1729), Navy)))
                    .padding(padding).padding(horizontal = 18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Spacer(Modifier.height(12.dp))
                    Card(colors = CardDefaults.cardColors(containerColor = Raised), shape = RoundedCornerShape(24.dp)) {
                        Row(Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("DAILIO", color = Cyan, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 2.sp)
                                Text(com.dailio.app.ui.Ui.t("home.tagline"), color = MainText, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                                Text(com.dailio.app.ui.Ui.t("home.sub"), color = Muted, fontSize = 13.sp)
                            }
                            Icon(Icons.Default.AccountBalanceWallet, contentDescription = null, tint = Cyan, modifier = Modifier.size(38.dp))
                        }
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SummaryCard(com.dailio.app.ui.Ui.t("home.income"), summary.allIncomeMinor, Green, Modifier.weight(1f))
                        SummaryCard(com.dailio.app.ui.Ui.t("home.expenses"), summary.allExpenseMinor, Red, Modifier.weight(1f))
                    }
                }
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(20.dp)) {
                        Column(Modifier.fillMaxWidth().padding(16.dp)) {
                            Text(com.dailio.app.ui.Ui.t("home.balance"), color = Muted, fontSize = 14.sp)
                            Text(formatMad(summary.balanceMinor), color = if (summary.balanceMinor >= 0) Cyan else Red, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold)
                            Spacer(Modifier.height(12.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(com.dailio.app.ui.Ui.t("home.this_period"), color = Muted, fontWeight = FontWeight.SemiBold)
                                Text(com.dailio.app.ui.Ui.t("home.net", "a" to formatMad(summary.monthNetMinor)), color = if (summary.monthNetMinor >= 0) Green else Red, fontWeight = FontWeight.Bold)
                            }
                            Spacer(Modifier.height(7.dp))
                            Text(com.dailio.app.ui.Ui.t("home.income_line", "a" to formatMad(summary.monthIncomeMinor)), color = Green, fontSize = 13.sp)
                            Text(com.dailio.app.ui.Ui.t("home.expense_line", "a" to formatMad(summary.monthExpenseMinor)), color = Red, fontSize = 13.sp)
                        }
                    }
                }
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(20.dp)) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(com.dailio.app.ui.Ui.t("home.add_title"), color = MainText, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = selectedType == TransactionType.EXPENSE,
                                    onClick = { selectedType = TransactionType.EXPENSE },
                                    label = { Text(com.dailio.app.ui.Ui.t("common.expense")) },
                                    leadingIcon = { Icon(Icons.Default.TrendingDown, null) }
                                )
                                FilterChip(
                                    selected = selectedType == TransactionType.INCOME,
                                    onClick = { selectedType = TransactionType.INCOME },
                                    label = { Text(com.dailio.app.ui.Ui.t("common.income")) },
                                    leadingIcon = { Icon(Icons.Default.TrendingUp, null) }
                                )
                            }
                            OutlinedTextField(
                                value = description, onValueChange = { description = it.take(120) },
                                modifier = Modifier.fillMaxWidth(), singleLine = true,
                                label = { Text(com.dailio.app.ui.Ui.t("home.description")) }, placeholder = { Text(com.dailio.app.ui.Ui.t("home.desc_hint")) }
                            )
                            OutlinedTextField(
                                value = amount, onValueChange = { amount = it.take(24) },
                                modifier = Modifier.fillMaxWidth(), singleLine = true,
                                label = { Text(com.dailio.app.ui.Ui.t("home.amount", "c" to com.dailio.app.ui.Ui.code)) }, placeholder = { Text(com.dailio.app.ui.Ui.number(com.dailio.core.Money(0))) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                            )
                            OutlinedTextField(
                                value = category, onValueChange = { category = it.take(40) },
                                modifier = Modifier.fillMaxWidth(), singleLine = true,
                                label = { Text(com.dailio.app.ui.Ui.t("common.category")) }, placeholder = { Text(com.dailio.app.ui.Ui.t("home.category_hint")) }
                            )
                            Button(
                                onClick = {
                                    val minor = com.dailio.app.ui.Ui.parse(amount)?.centimes
                                    if (description.isBlank() || category.isBlank() || minor == null) {
                                        feedback = com.dailio.app.ui.Ui.t("home.invalid")
                                    } else {
                                        runCatching {
                                            repository.add(description, minor, selectedType, category)
                                            transactions = repository.all()
                                            description = ""
                                            amount = ""
                                            feedback = com.dailio.app.ui.Ui.t("home.saved")
                                        }.onFailure {
                                            feedback = com.dailio.app.ui.Ui.t("home.save_failed")
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.Add, null)
                                Spacer(Modifier.width(6.dp))
                                Text(com.dailio.app.ui.Ui.t("home.save"))
                            }
                            Text(feedback, color = Cyan, fontSize = 13.sp)
                        }
                    }
                }
                item { Text(com.dailio.app.ui.Ui.t("home.recent"), color = MainText, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
                if (transactions.isEmpty()) {
                    item { Text(com.dailio.app.ui.Ui.t("home.empty"), color = Muted) }
                } else {
                    items(transactions, key = { it.id }) { transaction ->
                        TransactionRow(transaction) {
                            if (repository.delete(transaction.id)) {
                                transactions = repository.all()
                                feedback = com.dailio.app.ui.Ui.t("home.deleted")
                            } else feedback = com.dailio.app.ui.Ui.t("home.delete_failed")
                        }
                    }
                }
                item { Spacer(Modifier.height(20.dp)) }
            }
        }
    }
}

@Composable
private fun SummaryCard(label: String, minor: Long, tint: Color, modifier: Modifier) {
    Card(modifier = modifier, colors = CardDefaults.cardColors(containerColor = Raised), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.padding(14.dp)) {
            Text(label, color = Muted, fontSize = 13.sp)
            Text(formatMad(minor), color = tint, fontSize = 19.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun TransactionRow(transaction: FinanceTransaction, onDelete: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 14.dp, top = 8.dp, bottom = 8.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(transaction.description, color = MainText, fontWeight = FontWeight.SemiBold)
                Text(transaction.category + " · " + com.dailio.app.ui.Ui.date(java.time.Instant.ofEpochMilli(transaction.occurredAt).atZone(java.time.ZoneId.systemDefault()).toLocalDate()), color = Muted, fontSize = 12.sp)
            }
            Text(
                (if (transaction.type == TransactionType.INCOME) "+" else "−") + formatMad(transaction.amountMinor),
                color = if (transaction.type == TransactionType.INCOME) Green else Red,
                fontWeight = FontWeight.Bold
            )
            IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, contentDescription = com.dailio.app.ui.Ui.t("common.delete"), tint = Muted) }
        }
    }
}

private fun formatMad(minor: Long): String = com.dailio.app.ui.Ui.money(com.dailio.core.Money(minor))
