package com.dailio.core

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.sql.DriverManager
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

class FoundationTest {
    private fun d(s: String) = LocalDate.parse(s)
    private val usd = Currencies.get("USD"); private val mad = Currencies.MAD
    private val jpy = Currencies.get("JPY"); private val kwd = Currencies.get("KWD")

    // F2 currency + parsing
    @Test fun decimalsPerCurrency() {
        assertEquals("1234.50", Amount(123450, usd).toPlainString())
        assertEquals("1234", Amount(1234, jpy).toPlainString())
        assertEquals("1.234", Amount(1234, kwd).toPlainString())
        assertEquals("-0.05", Amount(-5, usd).toPlainString())
    }
    @Test fun parseVariants() {
        assertEquals(2550L, AmountParser.parseOrNull("25,5", mad, ',')?.minor)
        assertEquals(2500L, AmountParser.parseOrNull("25 dh", mad, ',')?.minor)
        assertEquals(2500L, AmountParser.parseOrNull("٢٥", mad, ',')?.minor)
        assertEquals(123456L, AmountParser.parseOrNull("1,234.56", usd)?.minor)
        assertEquals(123456L, AmountParser.parseOrNull("1.234,56", usd)?.minor)
        assertEquals(123400L, AmountParser.parseOrNull("1,234", usd, '.')?.minor)
        assertEquals(1234L, AmountParser.parseOrNull("1,234", jpy, '.')?.minor)
        assertEquals(1234L, AmountParser.parseOrNull("1.234", jpy, ',')?.minor)
        assertEquals(1234L, AmountParser.parseOrNull("1.234", kwd, '.')?.minor)
        assertEquals(1000L, AmountParser.parseOrNull("\$10", usd)?.minor)
        assertEquals(-1050L, AmountParser.parseOrNull("-10.5 USD", usd)?.minor)
        assertEquals(2500L, AmountParser.parseOrNull("25 د.م.", mad, ',')?.minor)
        assertNull(AmountParser.parseOrNull("abc", usd))
        assertNull(AmountParser.parseOrNull("", usd))
        assertNull(AmountParser.parseOrNull("1.2.3,4.5", usd))
    }
    @Test fun roundTripAllCurrencies() {
        for (c in Currencies.all) for (v in listOf(0L, 1L, 99L, 12345L, -777L, 100000000L)) {
            val a = Amount(v, c)
            assertEquals(a, AmountParser.parseOrNull(a.toPlainString(), c, '.'), c.code)
            for (tag in Formatters.STYLES.keys) {
                val st = Formatters.STYLES.getValue(tag)
                val txt = Formatters.number(a, st)
                assertEquals(a, AmountParser.parseOrNull(txt, c, st.decimalSep), "${c.code} $tag $txt")
            }
        }
    }
    @Test fun legacyMoneyMatchesAmount() {
        val m = Money.parse("8200")
        assertEquals(m.toPlainString(), Amount.fromMoney(m).toPlainString())
        assertThrows(IllegalArgumentException::class.java) { Amount.fromMoney(m, jpy) }
    }
    @Test fun currencyMismatchRejected() {
        assertThrows(IllegalArgumentException::class.java) { Amount(1, usd) + Amount(1, mad) }
    }
    @Test fun formatting() {
        assertEquals("\$1,234.50", Formatters.money(Amount(123450, usd), Formatters.styleFor("en")))
        assertEquals("1\u202F234,50\u00A0€", Formatters.money(Amount(123450, Currencies.get("EUR")), Formatters.styleFor("fr")))
        assertEquals("١٬٢٣٤٫٥٠\u00A0DH", Formatters.money(Amount(123450, mad), Formatters.STYLES.getValue("ar-Indic")))
        assertEquals("¥1,234", Formatters.money(Amount(1234, jpy), Formatters.styleFor("en")))
        assertEquals("-5.00", Formatters.number(Amount(-500, usd), Formatters.styleFor("en")))
        assertEquals("31/12/2026", Formatters.date(d("2026-12-31"), Formatters.styleFor("fr")))
        assertEquals("12/31/2026", Formatters.date(d("2026-12-31"), Formatters.styleFor("en")))
        assertEquals("٣١/١٢/٢٠٢٦", Formatters.date(d("2026-12-31"), Formatters.STYLES.getValue("ar-Indic")))
        assertEquals("12,5%", Formatters.percent(1250, Formatters.styleFor("fr")).replace("\u00A0", ""))
    }
    // F1 profile
    @Test fun defaultProfileIsNeutral() {
        val p = UserProfile()
        assertEquals(BudgetMode.NONE, p.budgetMode)
        assertEquals(PeriodRule.CalendarMonth, p.period)
        assertFalse(p.isRtl)
        assertFalse(p.setupDone)
    }
    @Test fun profileRoundTripAndCorruption() {
        val p = UserProfile.PERSONAL_PRESET_MOROCCO
        assertEquals(p, UserProfile.fromSettings(p.toSettings()))
        assertTrue(p.isRtl)
        val bad = p.toSettings() + mapOf("profile.currency" to "ZZZ", "profile.period" to "garbage", "profile.week_start" to "FUNDAY", "profile.language" to "xx")
        val r = UserProfile.fromSettings(bad)
        assertEquals("USD", r.currencyCode); assertEquals(PeriodRule.CalendarMonth, r.period)
        assertEquals(DayOfWeek.MONDAY, r.weekStart); assertEquals("en", r.language)
        assertEquals(BudgetMode.PER_CATEGORY, r.budgetMode)
    }
    @Test fun existingInstallKeepsOldBehavior() {
        val p = UserProfile.forExistingInstall(null)
        assertEquals("MAD", p.currencyCode); assertEquals(PeriodRule.MonthlyFromDay(27), p.period); assertEquals(LabelBy.END, p.periodLabelBy)
        assertEquals(PeriodRule.MonthlyFromDay(15), UserProfile.forExistingInstall(15).period)
        assertEquals(PeriodRule.MonthlyFromDay(27), UserProfile.forExistingInstall(99).period)
        assertTrue(p.setupDone)
    }
    @Test fun parserWithCurrency() {
        val today = d("2026-11-30")
        fun amt(t: String, c: Currency, h: Char) = (LocalParser.parse(t, today, c, h) as ParseResult.Draft).amount.centimes
        assertEquals(1500L, amt("lunch 1500 JPY", jpy, '.'))
        assertEquals(1500L, amt("ramen ¥1,500", jpy, '.'))
        assertEquals(1234L, amt("taxi 1.234 KWD", kwd, '.'))
        assertEquals(1250L, amt("coffee 12.50", usd, '.'))
        assertEquals(125000L, amt("rent 1,250.00 usd", usd, '.'))
        assertEquals(2500L, amt("25dh 9hiwa", mad, ','))
        assertTrue(LocalParser.parse("hello", today, usd, '.') is ParseResult.NeedsInfo)
        assertTrue(LocalParser.parse("5 and 6", today, usd, '.') is ParseResult.NeedsInfo)
        assertEquals((LocalParser.parse("salary 3000", today, usd, '.') as ParseResult.Draft).kind, TxKind.INCOME)
        assertEquals(LocalParser.parse("25dh 9hiwa", today), LocalParser.parse("25dh 9hiwa", today, null))
    }
    // F4 periods
    @Test fun periodRules() {
        assertEquals(Period(d("2026-02-01"), d("2026-02-28")), PeriodRule.CalendarMonth.periodFor(d("2026-02-14")))
        assertEquals(Period(d("2028-02-01"), d("2028-02-29")), PeriodRule.CalendarMonth.periodFor(d("2028-02-29")))
        val m27 = PeriodRule.MonthlyFromDay(27)
        assertEquals(Period(d("2026-11-27"), d("2026-12-26")), m27.periodFor(d("2026-12-01")))
        assertEquals(Period(d("2026-01-31"), d("2026-02-27")), PeriodRule.MonthlyFromDay(31).periodFor(d("2026-02-10")))
        assertEquals(Period(d("2026-11-23"), d("2026-11-29")), PeriodRule.Weekly(DayOfWeek.MONDAY).periodFor(d("2026-11-29")))
        assertEquals(Period(d("2026-11-29"), d("2026-12-05")), PeriodRule.Weekly(DayOfWeek.SUNDAY).periodFor(d("2026-11-29")))
        val bw = PeriodRule.BiWeekly(d("2026-01-02"))
        assertEquals(Period(d("2026-01-02"), d("2026-01-15")), bw.periodFor(d("2026-01-15")))
        assertEquals(Period(d("2025-12-19"), d("2026-01-01")), bw.periodFor(d("2025-12-25")))
        val q = PeriodRule.EveryMonths(3, YearMonth.of(2026, 1))
        assertEquals(Period(d("2026-04-01"), d("2026-06-30")), q.periodFor(d("2026-05-17")))
        assertEquals(Period(d("2025-10-01"), d("2025-12-31")), q.periodFor(d("2025-11-01")))
        val c = PeriodRule.Custom(listOf(d("2026-03-05"), d("2026-04-10")))
        assertEquals(Period(d("2026-03-05"), d("2026-04-09")), c.periodFor(d("2026-04-01")))
        assertTrue(d("2026-02-01") in c.periodFor(d("2026-02-01")))
        assertTrue(d("2026-09-09") in c.periodFor(d("2026-09-09")))
    }
    @Test fun everyRuleTilesWithoutGapsOrOverlaps() {
        val rules = listOf(PeriodRule.CalendarMonth, PeriodRule.MonthlyFromDay(1), PeriodRule.MonthlyFromDay(15), PeriodRule.MonthlyFromDay(31),
            PeriodRule.Weekly(DayOfWeek.WEDNESDAY), PeriodRule.BiWeekly(d("2026-03-03")), PeriodRule.EveryMonths(12, YearMonth.of(2020, 7)),
            PeriodRule.Custom(listOf(d("2026-01-10"), d("2026-02-02"), d("2026-02-20"))))
        for (r in rules) {
            var day = d("2025-06-01")
            var prev: Period? = null
            while (day.isBefore(d("2028-06-01"))) {
                val p = r.periodFor(day)
                assertTrue(day in p, "$r $day")
                assertEquals(p, r.periodFor(p.start)); assertEquals(p, r.periodFor(p.endInclusive))
                if (prev != null && prev != p) assertEquals(prev.endInclusive.plusDays(1), p.start, "$r gap at $day")
                prev = p; day = day.plusDays(1)
            }
        }
    }
    @Test fun serializeRoundTrip() {
        val rules = listOf(PeriodRule.CalendarMonth, PeriodRule.MonthlyFromDay(27), PeriodRule.Weekly(DayOfWeek.FRIDAY),
            PeriodRule.BiWeekly(d("2026-01-02")), PeriodRule.EveryMonths(3, YearMonth.of(2026, 1)), PeriodRule.Custom(listOf(d("2026-01-01"), d("2026-02-01"))))
        for (r in rules) assertEquals(r, PeriodRule.parse(r.serialize()))
        assertThrows(IllegalArgumentException::class.java) { PeriodRule.parse("nope") }
    }
    @Test fun legacyPeriodEqualsNewRule() {
        for (day in listOf(1, 27, 31)) for (n in 0L..800L) {
            val x = d("2025-01-01").plusDays(n)
            val old = Periods.periodFor(x, day)
            assertEquals(Period(old.start, old.endInclusive), PeriodRule.MonthlyFromDay(day).periodFor(x))
        }
    }
    // F5 budget
    @Test fun noBudgetByDefault() {
        val b = BudgetPlan()
        assertEquals(BudgetStatus.NO_CAP, b.totalStatus("2026-11-01", 999_999))
        assertNull(b.remaining("2026-11-01", 5))
        assertEquals(BudgetStatus.NO_CAP, b.categoryStatus("p", "c", 1))
    }
    @Test fun budgetModesAreRespected() {
        val tot = BudgetPlan(BudgetMode.TOTAL).withTotal("p", 10000).withCategoryCap("p", "c", 100)
        assertEquals(BudgetStatus.EXCEEDED, tot.totalStatus("p", 10001))
        assertEquals(BudgetStatus.NO_CAP, tot.categoryStatus("p", "c", 500))
        assertEquals(2000L, tot.remaining("p", 8000))
        val cat = tot.copy(mode = BudgetMode.PER_CATEGORY)
        assertEquals(BudgetStatus.EXCEEDED, cat.categoryStatus("p", "c", 101))
        assertEquals(BudgetStatus.NO_CAP, cat.totalStatus("p", 5))
        val both = tot.copy(mode = BudgetMode.BOTH)
        assertEquals(BudgetStatus.ATTENTION, both.totalStatus("p", 8000))
        assertEquals(BudgetStatus.OK, both.totalStatus("p", 100))
        assertEquals(null, both.withTotal("p", null).totalCap("p"))
    }
    // F6 FX
    @Test fun fxConversion() {
        val book = FxBook(listOf(FxRate("USD", "MAD", BigDecimal("10.00"), d("2026-11-01"))))
        val c = book.convert(Amount(1000, usd), mad, d("2026-11-05"))!!
        assertEquals(10000L, c.converted.minor); assertEquals(1000L, c.original.minor)
        val inv = book.convert(Amount(10000, mad), usd, d("2026-11-05"))!!
        assertEquals(1000L, inv.converted.minor); assertTrue(inv.inverse)
        assertNull(book.convert(Amount(1000, usd), mad, d("2026-10-01")))      // no rate yet: ask the user, never guess
        assertNull(book.convert(Amount(1000, usd), Currencies.get("EUR"), d("2026-11-05")))
        val newer = book.with(FxRate("USD", "MAD", BigDecimal("9.50"), d("2026-11-20")))
        assertEquals(10000L, newer.convert(Amount(1000, usd), mad, d("2026-11-10"))!!.converted.minor) // old date keeps old rate
        assertEquals(9500L, newer.convert(Amount(1000, usd), mad, d("2026-11-25"))!!.converted.minor)
        assertEquals(1000L, book.convert(Amount(1000, usd), usd, d("2026-11-05"))!!.converted.minor)
        assertEquals(150L, FxBook(listOf(FxRate("USD", "JPY", BigDecimal("150"), d("2026-01-01")))).convert(Amount(100, usd), jpy, d("2026-02-01"))!!.converted.minor)
        assertThrows(IllegalArgumentException::class.java) { FxRate("USD", "MAD", BigDecimal.ZERO, d("2026-01-01")) }
    }
    // F7 i18n
    @Test fun everyLanguageHasEveryKey() {
        val cat = LanguagePacks.catalog()
        for (l in Languages.SUPPORTED) for (k in LanguagePacks.ALL_KEYS) { assertTrue(cat.has(l, k), "$l:$k"); assertTrue(cat.get(l, k).isNotBlank()) }
        assertTrue(cat.missing.isEmpty())
    }
    @Test fun placeholdersSurviveInEveryLanguage() {
        val cat = LanguagePacks.catalog()
        for (l in Languages.SUPPORTED) for (k in listOf("budget.exceeded", "budget.attention"))
            assertTrue(cat.get(l, k, mapOf("name" to "Food")).contains("Food") && !cat.get(l, k, mapOf("name" to "Food")).contains("{name}"), "$l:$k")
    }
    @Test fun fallbackAndMissing() {
        val cat = StringCatalog(mapOf("en" to mapOf("a" to "A"), "ar" to mapOf("b" to "ب")))
        assertEquals("ب", cat.get("ary", "b")); assertEquals("A", cat.get("ary", "a")); assertEquals("zzz", cat.get("fr", "zzz"))
        assertTrue(cat.missing.contains("fr:zzz"))
    }
    @Test fun arabicPlurals() {
        val cat = LanguagePacks.catalog()
        assertEquals("لا عناصر", cat.plural("ar", "items.count", 0)); assertEquals("عنصران", cat.plural("ar", "items.count", 2))
        assertEquals("5 عناصر", cat.plural("ar", "items.count", 5)); assertEquals("11 عنصراً", cat.plural("ar", "items.count", 11))
        assertEquals("100 عنصر", cat.plural("ar", "items.count", 100))
        assertEquals("1 item", cat.plural("en", "items.count", 1)); assertEquals("3 items", cat.plural("en", "items.count", 3))
        assertEquals("0 élément", cat.plural("fr", "items.count", 0))
    }
    @Test fun rtlAndNames() {
        assertTrue(Languages.isRtl("ar") && Languages.isRtl("ary")); assertFalse(Languages.isRtl("ary-Latn") || Languages.isRtl("fr"))
        for (id in CategoryNames.ids) for (l in Languages.SUPPORTED) assertNotNull(CategoryNames.defaultFor(id, l), "$id $l")
        assertEquals("Food", CategoryNames.display("alimentation", "Alimentation", "en"))
        assertEquals("Mon nom", CategoryNames.display("alimentation", "Alimentation", "en", mapOf("alimentation" to "Mon nom")))
        assertEquals("Custom", CategoryNames.display("custom1", "Custom", "ar"))
    }
    @Test fun vocabLearnsOnlyWhatItIsTold() {
        val v = UserVocab().learn("Café", "alimentation")
        assertEquals("alimentation", v.lookup("cafe 25")); assertNull(v.lookup("taxi")); assertNull(UserVocab().learn("  ", "x").lookup("x"))
        assertNull(v.forget("cafe").lookup("café"))
    }
    // F3 migration v5 on a synthetic database
    @Test fun v5MigrationKeepsOldDataIdentical() {
        DriverManager.getConnection("jdbc:sqlite::memory:").use { c ->
            LedgerSchema.applyAtomically(c, LedgerSchema.LEGACY_V1)
            c.createStatement().use { s ->
                for (i in 1..50) s.execute("INSERT INTO transactions(description, amount_minor, type, category, occurred_at) VALUES('t$i', ${i * 137}, '${if (i % 3 == 0) "INCOME" else "EXPENSE"}', 'Alimentation', ${1700000000 + i})")
            }
            fun fingerprint(): String = c.createStatement().use { s ->
                s.executeQuery("SELECT group_concat(id||'|'||description||'|'||amount_minor||'|'||type||'|'||category||'|'||occurred_at, ';') FROM (SELECT * FROM transactions ORDER BY id)").use { it.next(); it.getString(1) }
            }
            fun ddl(): String = c.createStatement().use { s ->
                s.executeQuery("SELECT sql FROM sqlite_master WHERE name='transactions'").use { it.next(); it.getString(1) }
            }
            val before = fingerprint(); val ddlBefore = ddl()
            for (v in listOf(LedgerSchema.V2, LedgerSchema.V3, LedgerSchema.V4, LedgerSchema.V5)) LedgerSchema.applyAtomically(c, v)
            LedgerSchema.applyAtomically(c, LedgerSchema.V5) // idempotent
            assertEquals(before, fingerprint()); assertEquals(ddlBefore, ddl())
            val tables = c.createStatement().use { s -> s.executeQuery("SELECT name FROM sqlite_master WHERE type='table'").use { rs -> generateSequence { if (rs.next()) rs.getString(1) else null }.toSet() } }
            for (t in listOf("money_currency", "fx_rate", "money_conversion", "period_rule", "period_custom", "budget_total", "category_i18n", "user_vocab")) assertTrue(t in tables, t)
            c.createStatement().use { s ->
                s.execute("INSERT INTO money_currency(source,row_id,currency,decimals) VALUES('transactions',1,'USD',2)")
                assertThrows(Exception::class.java) { s.execute("INSERT INTO money_currency(source,row_id,currency,decimals) VALUES('nope',1,'USD',2)") }
                assertThrows(Exception::class.java) { s.execute("INSERT INTO money_currency(source,row_id,currency,decimals) VALUES('transactions',2,'USD',9)") }
                assertThrows(Exception::class.java) { s.execute("INSERT INTO fx_rate(from_code,to_code,rate,as_of) VALUES('USD','USD','1','2026-01-01')") }
                assertThrows(Exception::class.java) { s.execute("INSERT INTO period_rule(id,rule) VALUES(2,'x')") }
            }
            assertEquals(before, fingerprint())
        }
    }
}
