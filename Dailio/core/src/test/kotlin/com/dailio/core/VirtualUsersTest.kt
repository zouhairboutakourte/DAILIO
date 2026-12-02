package com.dailio.core

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.io.File
import java.sql.DriverManager
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

/**
 * 60 synthetic Virtual Users. Each one has its own language, currency, region, period rule and budget mode, and runs the same
 * end-to-end checks through the core. All data is synthetic. A PASS/FAIL table is written to build/virtual-users.md.
 * Label: "PASS local" only. Nothing here runs on a phone.
 */
class VirtualUsersTest {
    private data class VU(val n: Int, val p: UserProfile, val persona: String)
    private val today = LocalDate.of(2026, 11, 30)
    private val CURS = listOf("USD", "EUR", "MAD", "JPY", "KWD", "MXN", "BRL", "INR", "EGP", "GBP", "AED", "CHF")
    private val REGION = mapOf("ar" to "ar", "ary" to "ary", "ary-Latn" to "ary-Latn", "fr" to "fr", "en" to "en", "es" to "es-MX")
    private val PERIODS = listOf<PeriodRule>(PeriodRule.CalendarMonth, PeriodRule.MonthlyFromDay(27), PeriodRule.Weekly(DayOfWeek.SUNDAY),
        PeriodRule.BiWeekly(LocalDate.of(2026, 1, 2)), PeriodRule.EveryMonths(3, YearMonth.of(2026, 1)), PeriodRule.MonthlyFromDay(1), PeriodRule.Weekly(DayOfWeek.MONDAY))
    private val PERSONAS = listOf("student", "freelancer", "family head", "retiree", "expat", "shop owner", "traveler", "saver", "no-budget minimalist", "daret member")
    private val ASK_TOTAL = mapOf("en" to "how much did I spend", "fr" to "combien ai-je dépensé", "es" to "cuánto gasté", "ar" to "كم صرفت", "ary" to "شحال صرفت", "ary-Latn" to "chhal sreft")
    private val ASK_LEFT = mapOf("en" to "what is left", "fr" to "que reste-t-il", "es" to "cuánto me queda", "ar" to "كم تبقى", "ary" to "شحال بقا", "ary-Latn" to "chhal b9a")

    private val users: List<VU> = (0 until 60).map { i ->
        val lang = Languages.SUPPORTED[i % 6]
        val p = UserProfile(language = lang, region = REGION.getValue(lang), currencyCode = CURS[(i * 5 + i / 6) % CURS.size],
            showCurrencyCode = i % 4 == 0, weekStart = if (i % 3 == 0) DayOfWeek.SUNDAY else DayOfWeek.MONDAY, period = PERIODS[i % PERIODS.size],
            periodLabelBy = if (i % 2 == 0) LabelBy.START else LabelBy.END,
            budgetMode = if (i % 5 == 4) BudgetMode.values().last() else BudgetMode.NONE, setupDone = true, digitsIndic = (lang == "ar" && i % 12 == 0))
        VU(i + 1, p, PERSONAS[i % PERSONAS.size])
    }

    private fun checks(u: VU): List<Pair<String, () -> Unit>> {
        val p = u.p; val cur = p.currency
        val cats = listOf(Category("alimentation", "Alimentation"), Category("transports", "Transports"), Category("epargne", "Épargne", CategoryKind.SAVINGS))
        val scale = cur.scale
        val st = p.period.periodFor(today).start
        val txs = listOf(
            Tx("a", st, Money(30 * scale), TxKind.EXPENSE, "alimentation", "bread"),
            Tx("b", st, Money(70 * scale), TxKind.EXPENSE, "transports", "bus"),
            Tx("c", st, Money(1000 * scale), TxKind.INCOME, null, "pay"),
            Tx("d", st, Money(50 * scale), TxKind.SAVING, null, "save"),
        )
        return listOf(
            "profile settings round-trip" to { assertEquals(p, UserProfile.fromSettings(p.toSettings())) },
            "RTL matches language" to { assertEquals(p.language == "ar" || p.language == "ary", p.isRtl) },
            "amount format then parse is exact" to {
                for (minor in listOf(1L, 99L, 12345L, 123456789L)) {
                    val txt = Formatters.number(Amount(minor, cur), p.style.copy(groupSep = null))
                    assertEquals(minor, AmountParser.parseOrNull(txt, cur, p.style.decimalSep)?.minor, "$txt in ${cur.code}")
                }
            },
            "quick entry is a draft that needs confirmation" to {
                val r = LocalParser.parse("coffee 25", today, cur, p.style.decimalSep)
                assertTrue(r is ParseResult.Draft && r.requiresConfirmation); assertEquals(25 * scale, (r as ParseResult.Draft).amount.centimes)
            },
            "period contains today and chains without gaps" to {
                val per = p.period.periodFor(today); assertTrue(today in per)
                assertEquals(per.endInclusive.plusDays(1), p.period.next(per).start); assertEquals(per.start.minusDays(1), p.period.previous(per).endInclusive)
            },
            "insights work with no budget" to {
                val i = InsightsEngine.build(p.period, today, txs, cats)
                assertTrue(i.total.centimes in 0..(100 * scale)); assertTrue(i.shares.sumOf { it.amount.centimes } == i.total.centimes)
                assertTrue(i.daily.size == i.daysElapsed); assertTrue(i.projected >= i.total)
            },
            "assistant answers in the user's language" to {
                val i = InsightsEngine.build(p.period, today, txs, cats)
                val ctx = AssistantContext(i, Money(880 * scale), Money(50 * scale), cats, p.language)
                val fmt = { m: Money -> Formatters.money(Amount(m.centimes, cur), p.style, p.showCurrencyCode) }
                val r = Assistant.answer(ASK_TOTAL.getValue(p.language), ctx, fmt)
                assertEquals(AskIntent.TOTAL_SPENT, r.intent); assertEquals(fmt(i.total), r.args["a"])
                val l = Assistant.answer(ASK_LEFT.getValue(p.language), ctx, fmt)
                assertEquals(AskIntent.REMAINING, l.intent); assertEquals(fmt(Money(880 * scale)), l.args["a"])
                val text = LanguagePacks.catalog().get(p.language, r.key, r.args); assertFalse(text.contains("{")); assertNotEquals(r.key, text)
            },
            "all screens' keys exist in the language" to {
                for (k in LanguagePacks.ALL_KEYS) assertTrue(!LanguagePacks.ALL.getValue(p.language)[k].isNullOrBlank(), "missing $k")
            },
            "habit streak counts 5 days" to {
                val h = Habit(1, "h", 7, today.minusDays(30)); val days = (0..4).map { today.minusDays(it.toLong()) }.toSet()
                assertEquals(5, HabitEngine.stats(h, days, today, p.weekStart).currentStreak)
            },
            "excel report opens, values and decimals match" to {
                val bytes = XlsxReport.build(p, txs, cats, emptyMap(), today)
                val parsed = XlsxTest.Parsed(java.util.zip.ZipInputStream(java.io.ByteArrayInputStream(bytes)).use { z ->
                    val m = LinkedHashMap<String, ByteArray>(); var e = z.nextEntry; while (e != null) { m[e.name] = z.readBytes(); e = z.nextEntry }; m })
                for ((n, _) in parsed.parts) parsed.doc(n)
                assertEquals(4, parsed.sheetNames().size)
                val cell = parsed.cells(4)["F2"]!!   // first transaction by date: 30 units
                assertEquals(java.math.BigDecimal(30L * scale).movePointLeft(cur.decimals).toPlainString(), cell)
                assertEquals(p.isRtl, String(parsed.parts.getValue("xl/worksheets/sheet1.xml")).contains("rightToLeft=\"1\""))
            },
            "csv export and import round-trip in the currency" to {
                val csv = Csv.export(txs, cur); val back = Csv.import(csv, cur)
                assertTrue(back.errors.isEmpty(), back.errors.toString()); assertEquals(txs.map { it.amount }.sortedBy { it.centimes }, back.txs.map { it.amount }.sortedBy { it.centimes })
            },
            "backup export and restore is exact" to {
                val a = DriverManager.getConnection("jdbc:sqlite::memory:"); val b = DriverManager.getConnection("jdbc:sqlite::memory:")
                for (c in listOf(a, b)) for (v in listOf(LedgerSchema.LEGACY_V1, LedgerSchema.V2, LedgerSchema.V3, LedgerSchema.V4, LedgerSchema.V5, LedgerSchema.V6)) LedgerSchema.applyAtomically(c, v)
                val pa = JdbcPort(a)
                for ((k, v) in p.toSettings()) pa.exec("INSERT INTO setting(key,value) VALUES(?,?)", listOf(k, v))
                pa.exec("INSERT INTO transactions(description, amount_minor, type, category, occurred_at) VALUES(?,?,?,?,?)", listOf("u${u.n} ${u.persona} é ع", 12345L * scale / 100 + 1, "EXPENSE", "Alimentation", 1700000000000L))
                val text = Backup.export(pa, "2026-11-30T01:00:00")
                Backup.restore(JdbcPort(b), Backup.parse(text))
                assertEquals(text, Backup.export(JdbcPort(b), "2026-11-30T01:00:00"))
                a.close(); b.close()
            },
        )
    }

    @Test fun sixtyVirtualUsersAllPass() {
        assertEquals(60, users.size)
        assertTrue(users.map { it.p.language }.toSet().size == 6); assertTrue(users.map { it.p.currencyCode }.toSet().size >= 10)
        val names = checks(users[0]).map { it.first }
        val rows = StringBuilder("| # | persona | lang | currency | period | budget | " + names.joinToString(" | ") + " | result |\n|" + "---|".repeat(7 + names.size) + "\n")
        var failed = 0; val details = StringBuilder()
        for (u in users) {
            val res = checks(u).map { (n, f) -> try { f(); "PASS" } catch (e: Throwable) { details.append("u${u.n} $n: ${e.message}\n"); "FAIL" } }
            val ok = res.all { it == "PASS" }; if (!ok) failed++
            rows.append("| ${u.n} | ${u.persona} | ${u.p.language} | ${u.p.currencyCode} | ${u.p.period.serialize()} | ${u.p.budgetMode} | ${res.joinToString(" | ")} | ${if (ok) "PASS local" else "FAIL"} |\n")
        }
        val out = File("build/virtual-users.md"); out.parentFile.mkdirs()
        out.writeText("# DAILIO Virtual Users (60 synthetic users), label: PASS local\n\n${60 - failed} of 60 PASS.\n\n$rows\n$details")
        assertEquals(0, failed, details.toString())
    }
}
