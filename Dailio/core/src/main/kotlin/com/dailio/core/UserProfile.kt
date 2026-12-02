package com.dailio.core

import java.time.DayOfWeek

enum class BudgetMode { NONE, TOTAL, PER_CATEGORY, BOTH }
enum class ThemeChoice { SYSTEM, LIGHT, DARK }

/**
 * Everything that makes the app adapt to the person. Nothing is imposed: the neutral default has
 * no budget, no salary day and no currency preset other than the one the user picks at setup.
 * Stored as key/value rows in the existing `setting` table (no schema change needed).
 */
data class UserProfile(
    val language: String = "en",
    val region: String = "en",
    val currencyCode: String = "USD",
    val showCurrencyCode: Boolean = false,
    val weekStart: DayOfWeek = DayOfWeek.MONDAY,
    val period: PeriodRule = PeriodRule.CalendarMonth,
    val periodLabelBy: LabelBy = LabelBy.START,
    val budgetMode: BudgetMode = BudgetMode.NONE,
    val theme: ThemeChoice = ThemeChoice.SYSTEM,
    val setupDone: Boolean = false,
    val digitsIndic: Boolean = false,
) {
    val currency: Currency get() = Currencies.get(currencyCode)
    val style: NumberStyle get() {
        val base = Formatters.styleFor(region)
        return if (digitsIndic) Formatters.STYLES.getValue("ar-Indic").copy(symbol = base.symbol, dateOrder = base.dateOrder) else base
    }
    val isRtl: Boolean get() = Languages.isRtl(language)

    fun toSettings(): Map<String, String> = mapOf(
        "profile.language" to language, "profile.region" to region, "profile.currency" to currencyCode,
        "profile.show_code" to (if (showCurrencyCode) "1" else "0"), "profile.week_start" to weekStart.name,
        "profile.period" to period.serialize(), "profile.period_label" to periodLabelBy.name,
        "profile.budget_mode" to budgetMode.name, "profile.theme" to theme.name,
        "profile.setup_done" to (if (setupDone) "1" else "0"), "profile.digits_indic" to (if (digitsIndic) "1" else "0"),
    )

    companion object {
        /** Unknown or corrupt values fall back to the neutral default for that field only. */
        fun fromSettings(m: Map<String, String>): UserProfile {
            val d = UserProfile()
            fun <T> safe(f: () -> T?, def: T): T = try { f() ?: def } catch (e: Exception) { def }
            return UserProfile(
                language = m["profile.language"]?.takeIf { Languages.isSupported(it) } ?: d.language,
                region = m["profile.region"]?.takeIf { it in Formatters.STYLES } ?: d.region,
                currencyCode = m["profile.currency"]?.takeIf { Currencies.find(it) != null } ?: d.currencyCode,
                showCurrencyCode = m["profile.show_code"] == "1",
                weekStart = safe({ m["profile.week_start"]?.let { DayOfWeek.valueOf(it) } }, d.weekStart),
                period = safe({ m["profile.period"]?.let { PeriodRule.parse(it) } }, d.period),
                periodLabelBy = safe({ m["profile.period_label"]?.let { LabelBy.valueOf(it) } }, d.periodLabelBy),
                budgetMode = safe({ m["profile.budget_mode"]?.let { BudgetMode.valueOf(it) } }, d.budgetMode),
                theme = safe({ m["profile.theme"]?.let { ThemeChoice.valueOf(it) } }, d.theme),
                setupDone = m["profile.setup_done"] == "1",
                digitsIndic = m["profile.digits_indic"] == "1",
            )
        }

        /**
         * An install that already has data and no profile yet keeps the exact behavior it had before profiles existed
         * (MAD, French, salary-day period, per-category caps). Nothing changes for existing users until they choose otherwise.
         */
        fun forExistingInstall(salaryDay: Int?): UserProfile = UserProfile(
            language = "fr", region = "fr", currencyCode = "MAD", weekStart = DayOfWeek.MONDAY,
            period = PeriodRule.MonthlyFromDay(salaryDay?.takeIf { it in 1..31 } ?: 27), periodLabelBy = LabelBy.END,
            budgetMode = BudgetMode.PER_CATEGORY, setupDone = true,
        )

        /** The original author's setup, offered as an optional preset. Never applied by default. */
        val PERSONAL_PRESET_MOROCCO = UserProfile(
            language = "ary", region = "ary", currencyCode = "MAD", weekStart = DayOfWeek.MONDAY,
            period = PeriodRule.MonthlyFromDay(27), periodLabelBy = LabelBy.END, budgetMode = BudgetMode.PER_CATEGORY, setupDone = true,
        )
    }
}
