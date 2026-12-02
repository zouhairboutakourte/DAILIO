package com.dailio.app.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.dailio.core.Amount
import com.dailio.core.AmountParser
import com.dailio.core.BudgetMode
import com.dailio.core.Currencies
import com.dailio.core.Formatters
import com.dailio.core.LabelBy
import com.dailio.core.LanguagePacks
import com.dailio.core.Languages
import com.dailio.core.Money
import com.dailio.core.PeriodRule
import com.dailio.core.UserProfile
import java.time.DayOfWeek
import java.time.LocalDate

/** The one place the screens read language, currency and number style from. Changing [profile] recomposes everything. */
internal object Ui {
    var profile by mutableStateOf(UserProfile())
    private val catalog = LanguagePacks.catalog()

    fun t(key: String, vararg args: Pair<String, String>): String = catalog.get(profile.language, key, args.toMap())
    fun money(m: Money): String = Formatters.money(Amount(m.centimes, profile.currency), profile.style, profile.showCurrencyCode)
    fun number(m: Money): String = Formatters.number(Amount(m.centimes, profile.currency), profile.style)
    fun date(d: LocalDate): String = Formatters.date(d, profile.style)
    /** Plain input text for a stored amount, in the user's own decimal style, without grouping (so it can be edited and re-parsed). */
    fun editText(m: Money): String = Formatters.number(Amount(m.centimes, profile.currency), profile.style.copy(groupSep = null))
    /** Parses what the user typed with the profile currency and decimal style. Positive amounts only. */
    fun parse(s: String): Money? =
        AmountParser.parseOrNull(s, profile.currency, profile.style.decimalSep)?.takeIf { it.minor > 0 }?.let { Money(it.minor) }
    val code: String get() = profile.currencyCode

    private val regionOfLanguage = mapOf("ar" to "ar", "ary" to "ary", "ary-Latn" to "ary-Latn", "fr" to "fr", "en" to "en", "es" to "es-MX")
    fun regionFor(lang: String) = regionOfLanguage[lang] ?: "en"
}

private val TOP_CURRENCIES = listOf("USD", "EUR", "GBP", "MAD", "AED", "SAR", "MXN", "ARS", "COP", "BRL", "CAD", "CHF", "TRY", "EGP", "TND", "DZD", "JPY", "INR", "CNY")

@Composable
private fun ChipRow(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)

/** Used by the first-run Setup and by Settings. Every choice is optional and reversible. */
@Composable
internal fun ProfileEditor(initial: UserProfile, onApply: (UserProfile) -> Unit, applyLabel: String, showPreset: Boolean) {
    var p by remember(initial) { mutableStateOf(initial) }
    var day by remember(initial) { mutableStateOf(((initial.period as? PeriodRule.MonthlyFromDay)?.day ?: 1).toString()) }
    var invalid by remember { mutableStateOf(false) }
    val kind = when (p.period) {
        is PeriodRule.CalendarMonth -> 0; is PeriodRule.MonthlyFromDay -> 1; is PeriodRule.Weekly -> 2; else -> 3
    }
    fun pick(l: String) { p = p.copy(language = l, region = Ui.regionFor(l), digitsIndic = false) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(Ui.t("setup.language"), fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
        ChipRow { Languages.SUPPORTED.forEach { l -> FilterChip(selected = p.language == l, onClick = { pick(l) }, label = { Text(Languages.NATIVE_NAMES.getValue(l)) }) } }
        Text(Ui.t("setup.currency"), fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
        ChipRow {
            (TOP_CURRENCIES + p.currencyCode).distinct().forEach { c ->
                FilterChip(selected = p.currencyCode == c, onClick = { p = p.copy(currencyCode = c) }, label = { Text(c) })
            }
        }
        var other by remember { mutableStateOf("") }
        OutlinedTextField(value = other, onValueChange = { other = it.take(3).uppercase(); Currencies.find(other)?.let { c -> p = p.copy(currencyCode = c.code) } },
            singleLine = true, label = { Text("ISO (JPY, KWD, ...)") }, modifier = Modifier.fillMaxWidth())
        Text(Ui.t("setup.number_style"), fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
        ChipRow {
            listOf("en", "en-GB", "fr", "es", "es-MX", "ar", "ary").forEach { r ->
                val sample = Formatters.money(Amount(123450, p.currency), Formatters.styleFor(r), false) + "  " + Formatters.date(LocalDate.of(2026, 12, 31), Formatters.styleFor(r))
                FilterChip(selected = p.region == r, onClick = { p = p.copy(region = r) }, label = { Text(sample) })
            }
        }
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Switch(checked = p.digitsIndic, onCheckedChange = { p = p.copy(digitsIndic = it) }); Spacer(Modifier.width(8.dp)); Text(Ui.t("setup.digits_indic"))
        }
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Switch(checked = p.showCurrencyCode, onCheckedChange = { p = p.copy(showCurrencyCode = it) }); Spacer(Modifier.width(8.dp)); Text(Ui.t("setup.show_code"))
        }
        Text(Ui.t("setup.period"), fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
        ChipRow {
            FilterChip(selected = kind == 0, onClick = { p = p.copy(period = PeriodRule.CalendarMonth) }, label = { Text(Ui.t("setup.period.calendar")) })
            FilterChip(selected = kind == 1, onClick = { p = p.copy(period = PeriodRule.MonthlyFromDay(day.toIntOrNull()?.takeIf { it in 1..31 } ?: 1)) }, label = { Text(Ui.t("setup.period.monthday")) })
            FilterChip(selected = kind == 2, onClick = { p = p.copy(period = PeriodRule.Weekly(p.weekStart)) }, label = { Text(Ui.t("setup.period.weekly")) })
            FilterChip(selected = kind == 3, onClick = { p = p.copy(period = PeriodRule.BiWeekly(LocalDate.now().with(java.time.temporal.TemporalAdjusters.previousOrSame(p.weekStart)))) }, label = { Text(Ui.t("setup.period.biweekly")) })
        }
        if (kind == 1) {
            OutlinedTextField(value = day, onValueChange = { day = it.take(2); invalid = false; day.toIntOrNull()?.takeIf { d -> d in 1..31 }?.let { d -> p = p.copy(period = PeriodRule.MonthlyFromDay(d)) } },
                singleLine = true, label = { Text(Ui.t("setup.period.day")) }, modifier = Modifier.fillMaxWidth())
            ChipRow {
                FilterChip(selected = p.periodLabelBy == LabelBy.START, onClick = { p = p.copy(periodLabelBy = LabelBy.START) }, label = { Text("↦ start") })
                FilterChip(selected = p.periodLabelBy == LabelBy.END, onClick = { p = p.copy(periodLabelBy = LabelBy.END) }, label = { Text("end ↤") })
            }
        }
        if (kind == 2 || kind == 3) ChipRow {
            DayOfWeek.values().forEach { d ->
                FilterChip(selected = p.weekStart == d, onClick = {
                    p = p.copy(weekStart = d, period = if (kind == 2) PeriodRule.Weekly(d) else p.period)
                }, label = { Text(d.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.forLanguageTag(if (p.language.startsWith("ary")) "ar" else p.language.substringBefore("-")))) })
            }
        }
        Text(Ui.t("setup.budget"), fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
        ChipRow {
            FilterChip(selected = p.budgetMode == BudgetMode.NONE, onClick = { p = p.copy(budgetMode = BudgetMode.NONE) }, label = { Text(Ui.t("setup.budget.none")) })
            FilterChip(selected = p.budgetMode == BudgetMode.TOTAL, onClick = { p = p.copy(budgetMode = BudgetMode.TOTAL) }, label = { Text(Ui.t("setup.budget.total")) })
            FilterChip(selected = p.budgetMode == BudgetMode.PER_CATEGORY, onClick = { p = p.copy(budgetMode = BudgetMode.PER_CATEGORY) }, label = { Text(Ui.t("setup.budget.category")) })
            FilterChip(selected = p.budgetMode == BudgetMode.BOTH, onClick = { p = p.copy(budgetMode = BudgetMode.BOTH) }, label = { Text("+") })
        }
        Text(Ui.t("settings.budget_hint"), style = MaterialTheme.typography.bodySmall)
        if (showPreset) OutlinedButton(onClick = { p = UserProfile.PERSONAL_PRESET_MOROCCO; day = "27" }, modifier = Modifier.fillMaxWidth()) { Text(Ui.t("setup.preset")) }
        if (invalid) Text(Ui.t("settings.invalid_day"), color = MaterialTheme.colorScheme.error)
        Button(onClick = {
            if (kind == 1 && day.toIntOrNull()?.let { it in 1..31 } != true) invalid = true else onApply(p.copy(setupDone = true))
        }, modifier = Modifier.fillMaxWidth()) { Text(applyLabel) }
    }
}
