package com.dailio.core

import java.math.BigDecimal
import java.time.LocalDate

/** Builds the Excel Center report. Pure: same inputs give the same file. Read-only on the app data. */
object XlsxReport {
    fun moneyFormat(p: UserProfile): String {
        val c = p.currency
        val num = "#,##0" + if (c.decimals > 0) "." + "0".repeat(c.decimals) else ""
        fun lit(s: String) = "\"" + s.replace("\"", "") + "\""
        val label = if (p.showCurrencyCode) c.code else c.symbol
        return if (p.style.symbol == SymbolPlacement.BEFORE) lit(label) + num else num + " " + lit(label)
    }
    fun dateFormat(p: UserProfile): String {
        val sep = p.style.dateSep.let { if (it in "/-.") it.toString() else "\"$it\"" }
        return when (p.style.dateOrder) { DateOrder.DMY -> "dd${sep}mm${sep}yyyy"; DateOrder.MDY -> "mm${sep}dd${sep}yyyy"; DateOrder.YMD -> "yyyy${sep}mm${sep}dd" }
    }
    private fun dec(minor: Long, p: UserProfile) = BigDecimal(minor).movePointLeft(p.currency.decimals).toPlainString()
    private fun q(sheet: String) = "'" + sheet.replace("'", "''") + "'"

    /**
     * [caps] = this period's per-category caps (empty when none). Budget sheets/columns appear only when the profile's budget mode is not NONE and caps exist.
     */
    fun build(p: UserProfile, txs: List<Tx>, categories: List<Category>, caps: Map<String, Money>, today: LocalDate, now: LocalDate = today): ByteArray {
        val cat = LanguagePacks.catalog(); val lang = p.language
        fun t(k: String) = cat.get(lang, k, emptyMap())
        fun money(m: Money, style: XStyle = XStyle.MONEY) = XNum(dec(m.centimes, p), style)
        fun name(id: String): String = categories.firstOrNull { it.id == id }?.let { CategoryNames.display(it.id, it.name, lang) } ?: id
        val rtl = p.isRtl
        val period = p.period.periodFor(today)
        val fp = FinancialPeriod(period.start, period.endInclusive)
        val sum = Summaries.summarize(fp, txs, categories)
        val ins = InsightsEngine.build(p.period, today, txs, categories)
        val showBudget = p.budgetMode != BudgetMode.NONE && caps.isNotEmpty()
        val sSummary = XlsxWriter.safeSheetName(t("xl.summary")); val sCat = XlsxWriter.safeSheetName(t("xl.categories"))
        val sTrend = XlsxWriter.safeSheetName(t("xl.monthly")); val sTx = XlsxWriter.safeSheetName(t("xl.transactions"))

        // Summary
        val summaryRows = mutableListOf<List<XCell>>(
            listOf(XText(t("xl.title"), XStyle.TITLE)),
            listOf(XText(t("xl.period"), XStyle.BOLD), XDate(period.start), XDate(period.endInclusive)),
            listOf(XText(t("xl.currency"), XStyle.BOLD), XText(p.currency.code)),
            listOf(XText(t("xl.generated"), XStyle.BOLD), XDate(now)),
            listOf(XEmpty),
            listOf(XText(t("xl.income"), XStyle.BOLD), money(sum.income)),
            listOf(XText(t("xl.available"), XStyle.BOLD), money(sum.availableBalance)),
            listOf(XText(t("xl.expenses"), XStyle.BOLD), money(sum.realExpenses)),
            listOf(XText(t("xl.savings"), XStyle.BOLD), money(sum.savings)),
            listOf(XText(t("xl.obligations"), XStyle.BOLD), money(sum.obligations)),
            listOf(XText(t("xl.remaining"), XStyle.BOLD), money(sum.remainingAfterAll, XStyle.MONEY_BOLD)),
            listOf(XText(t("xl.avg"), XStyle.BOLD), money(ins.dailyAverage)),
            listOf(XText(t("xl.projected"), XStyle.BOLD), money(ins.projected)),
        )

        // Categories (+ optional budget)
        val rows = ins.shares
        val catHeader = mutableListOf<XCell>(XText(t("xl.category"), XStyle.HEADER), XText(t("xl.amount"), XStyle.HEADER), XText(t("xl.share"), XStyle.HEADER))
        if (showBudget) { catHeader += XText(t("xl.budget"), XStyle.HEADER); catHeader += XText(t("xl.diff"), XStyle.HEADER) }
        val catRows = mutableListOf<List<XCell>>(catHeader)
        val ids = (rows.map { it.categoryId } + if (showBudget) caps.keys.filter { k -> rows.none { it.categoryId == k } } else emptyList())
        ids.forEachIndexed { i, id ->
            val s = rows.firstOrNull { it.categoryId == id }
            val amount = s?.amount ?: Money.ZERO
            val r = i + 2
            val row = mutableListOf<XCell>(XText(name(id)), money(amount),
                XNum(BigDecimal(s?.shareBp ?: 0L).movePointLeft(4).toPlainString(), XStyle.PERCENT))
            if (showBudget) {
                val cap = caps[id]
                if (cap != null) { row += money(cap); row += XNum(dec(cap.centimes - amount.centimes, p), XStyle.MONEY, "D$r-B$r") }
                else { row += XEmpty; row += XEmpty }
            }
            catRows += row
        }
        if (ids.isNotEmpty()) {
            val last = ids.size + 1
            val tot = mutableListOf<XCell>(XText(t("xl.total"), XStyle.BOLD), XNum(dec(ins.total.centimes, p), XStyle.MONEY_BOLD, "SUM(B2:B$last)"), XEmpty)
            catRows += tot
        }
        val catCharts = if (rows.isNotEmpty()) listOf(XChart(ChartKind.PIE, t("xl.chart_cat"), "${q(sCat)}!\$A\$2:\$A\$${rows.size + 1}", "${q(sCat)}!\$B\$2:\$B\$${rows.size + 1}", t("xl.amount"),
            if (showBudget) 6 else 4, 1, if (showBudget) 14 else 12, 18)) else emptyList()

        // Trends: one row per period from the first data period to the current one (max 24 most recent)
        val first = txs.minOfOrNull { it.countedOn }
        val periods = if (first == null || first.isAfter(today)) listOf(period) else p.period.between(first, today).takeLast(24)
        val trendRows = mutableListOf<List<XCell>>(listOf(XText(t("xl.period"), XStyle.HEADER), XText(t("xl.income"), XStyle.HEADER), XText(t("xl.expenses"), XStyle.HEADER),
            XText(t("xl.savings"), XStyle.HEADER), XText(t("xl.net"), XStyle.HEADER)))
        periods.forEachIndexed { i, per ->
            val s = Summaries.summarize(FinancialPeriod(per.start, per.endInclusive), txs, categories)
            val r = i + 2
            trendRows += listOf(XText(Formatters.date(per.start, p.style)), money(s.income), money(s.realExpenses), money(s.savings), money(s.periodNet))
        }
        val tl = periods.size + 1
        val sums = periods.map { Summaries.summarize(FinancialPeriod(it.start, it.endInclusive), txs, categories) }
        trendRows += listOf(XText(t("xl.total"), XStyle.BOLD),
            XNum(dec(sums.fold(0L) { a, s -> a + s.income.centimes }, p), XStyle.MONEY_BOLD, "SUM(B2:B$tl)"),
            XNum(dec(sums.fold(0L) { a, s -> a + s.realExpenses.centimes }, p), XStyle.MONEY_BOLD, "SUM(C2:C$tl)"),
            XNum(dec(sums.fold(0L) { a, s -> a + s.savings.centimes }, p), XStyle.MONEY_BOLD, "SUM(D2:D$tl)"),
            XNum(dec(sums.fold(0L) { a, s -> a + s.periodNet.centimes }, p), XStyle.MONEY_BOLD, "SUM(E2:E$tl)"))
        val trendChart = listOf(XChart(ChartKind.COLUMN, t("xl.chart_trend"), "${q(sTrend)}!\$A\$2:\$A\$$tl", "${q(sTrend)}!\$C\$2:\$C\$$tl", t("xl.expenses"), 6, 1, 15, 18))

        // Source transactions
        val txRows = mutableListOf<List<XCell>>(listOf(XText(t("xl.date"), XStyle.HEADER), XText(t("xl.effective"), XStyle.HEADER), XText(t("xl.kind"), XStyle.HEADER),
            XText(t("xl.category"), XStyle.HEADER), XText(t("xl.description"), XStyle.HEADER), XText(t("xl.amount"), XStyle.HEADER)))
        for (x in txs.sortedWith(compareBy({ it.date }, { it.id }))) {
            txRows += listOf(XDate(x.date), x.effectiveDate?.let { XDate(it) } ?: XEmpty, XText(x.kind.name), XText(x.categoryId?.let(::name) ?: ""), XText(x.description), money(x.amount))
        }
        val sheets = listOf(
            XSheet(sSummary, summaryRows, listOf(30, 18, 18), rtl),
            XSheet(sCat, catRows, listOf(28, 16, 10, 16, 18), rtl, catCharts, 1),
            XSheet(sTrend, trendRows, listOf(16, 16, 16, 16, 16), rtl, trendChart, 1),
            XSheet(sTx, txRows, listOf(13, 13, 16, 22, 40, 16), rtl, emptyList(), 1),
        )
        return XlsxWriter.write(sheets, XlsxStyles(moneyFormat(p), dateFormat(p)))
    }
}
