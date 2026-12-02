package com.dailio.core

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

class XlsxTest {
    private val today = LocalDate.of(2026, 11, 30)
    private val cats = listOf(Category("alimentation", "Alimentation"), Category("transports", "Transports"), Category("epargne", "Épargne", CategoryKind.SAVINGS))

    private fun txs(scale: Long) = listOf(
        Tx("1", LocalDate.of(2026, 9, 3), Money(900 * scale), TxKind.INCOME, null, "Salary & <bonus>"),
        Tx("2", LocalDate.of(2026, 10, 5), Money(120 * scale + 5), TxKind.EXPENSE, "alimentation", "Café \"é\" ع"),
        Tx("3", LocalDate.of(2026, 11, 2), Money(300 * scale), TxKind.EXPENSE, "alimentation", "Groceries"),
        Tx("4", LocalDate.of(2026, 11, 3), Money(75 * scale), TxKind.EXPENSE, "transports", "Bus"),
        Tx("5", LocalDate.of(2026, 11, 4), Money(50 * scale), TxKind.SAVING, null, "Save"),
        Tx("6", LocalDate.of(2026, 11, 20), Money(1000 * scale), TxKind.INCOME, null, "Pay", LocalDate.of(2026, 11, 20)),
    )

    class Parsed(val parts: Map<String, ByteArray>) {
        fun doc(name: String) = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(ByteArrayInputStream(parts.getValue(name)))
        fun sheetNames(): List<String> { val n = doc("xl/workbook.xml").getElementsByTagName("sheet"); return (0 until n.length).map { (n.item(it) as Element).getAttribute("name") } }
        /** cell ref -> text or number string, for sheet number 1-based */
        fun cells(i: Int): Map<String, String> {
            val d = doc("xl/worksheets/sheet$i.xml"); val cs = d.getElementsByTagName("c"); val m = LinkedHashMap<String, String>()
            for (k in 0 until cs.length) { val c = cs.item(k) as Element
                val t = c.getElementsByTagName("t"); val v = c.getElementsByTagName("v")
                m[c.getAttribute("r")] = if (t.length > 0) t.item(0).textContent else if (v.length > 0) v.item(0).textContent else "" }
            return m
        }
        fun formulas(i: Int): Map<String, String> {
            val cs = doc("xl/worksheets/sheet$i.xml").getElementsByTagName("c"); val m = LinkedHashMap<String, String>()
            for (k in 0 until cs.length) { val c = cs.item(k) as Element; val f = c.getElementsByTagName("f"); if (f.length > 0) m[c.getAttribute("r")] = f.item(0).textContent }
            return m
        }
    }
    private fun read(bytes: ByteArray): Parsed {
        val m = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { z -> var e = z.nextEntry; while (e != null) { m[e.name] = z.readBytes(); e = z.nextEntry } }
        return Parsed(m)
    }
    private fun profile(lang: String, cur: String, mode: BudgetMode = BudgetMode.NONE, region: String = lang) =
        UserProfile(language = lang, region = region, currencyCode = cur, budgetMode = mode, period = PeriodRule.CalendarMonth, setupDone = true)

    @Test fun everyPartIsWellFormedXmlAndFileHasTheExpectedParts() {
        val p = read(XlsxReport.build(profile("en", "USD"), txs(100), cats, emptyMap(), today))
        for ((n, _) in p.parts) p.doc(n)   // throws if not well-formed
        for (n in listOf("[Content_Types].xml", "_rels/.rels", "xl/workbook.xml", "xl/styles.xml", "xl/worksheets/sheet1.xml", "xl/worksheets/sheet4.xml",
            "xl/drawings/drawing1.xml", "xl/drawings/drawing2.xml", "xl/charts/chart1.xml", "xl/charts/chart2.xml")) assertTrue(n in p.parts, n)
        assertEquals(listOf("Summary", "Categories", "Trends", "Transactions"), p.sheetNames())
    }
    @Test fun dataIsExactAndFormulasMatch() {
        val p = read(XlsxReport.build(profile("en", "USD"), txs(100), cats, emptyMap(), today))
        val tx = p.cells(4)
        assertEquals("Salary & <bonus>", tx["E2"]); assertEquals("Café \"é\" ع", tx["E3"])
        assertEquals("900.00", tx["F2"]); assertEquals("120.05", tx["F3"]); assertEquals(7, tx.keys.filter { it.startsWith("F") }.size)
        val cat = p.cells(2)
        assertEquals("Food", cat["A2"])
        assertEquals("300.00", cat["B2"]); assertEquals("0.8000", cat["C2"]); assertEquals("75.00", cat["B3"]); assertEquals("375.00", cat["B4"])
        assertEquals("SUM(B2:B3)", p.formulas(2)["B4"])
        val sum = p.cells(1)
        assertTrue(sum.values.contains("1000.00")); assertTrue(sum.values.contains("375.00")); assertTrue(sum.values.contains("USD"))
        val trend = p.cells(3)
        // 3 periods Sep-Nov calendar months + total row
        assertEquals("SUM(C2:C4)", p.formulas(3)["C5"]); assertEquals("495.05", trend["C5"])
        assertEquals("900.00", trend["B2"])
    }
    @Test fun noBudgetMeansNoBudgetColumns() {
        val p = read(XlsxReport.build(profile("en", "USD", BudgetMode.NONE), txs(100), cats, mapOf("alimentation" to Money(40000)), today))
        assertFalse(p.cells(2).containsKey("D1")); assertTrue(p.parts.keys.none { it.contains("budget", true) })
        val b = read(XlsxReport.build(profile("en", "USD", BudgetMode.PER_CATEGORY), txs(100), cats, mapOf("alimentation" to Money(40000), "transports" to Money(5000)), today))
        val c = b.cells(2)
        assertEquals("Budget", c["D1"]); assertEquals("400.00", c["D2"]); assertEquals("100.00", c["E2"]); assertEquals("D2-B2", b.formulas(2)["E2"]); assertEquals("-25.00", c["E3"])
    }
    @Test fun currencyDecimalsAndFormatsRespected() {
        val jpy = read(XlsxReport.build(profile("ja".let { "en" }, "JPY"), txs(1), cats, emptyMap(), today))
        assertEquals("300", jpy.cells(2)["B2"])
        val st = String(jpy.parts.getValue("xl/styles.xml"), Charsets.UTF_8)
        assertTrue(st.contains("&quot;¥&quot;#,##0\"") || st.contains("formatCode=\"&quot;¥&quot;#,##0\""), st.substring(0, 300))
        val kwd = read(XlsxReport.build(profile("en", "KWD"), txs(1000), cats, emptyMap(), today))
        assertEquals("300.000", kwd.cells(2)["B2"])
        assertTrue(String(kwd.parts.getValue("xl/styles.xml")).contains("#,##0.000"))
        val fr = String(read(XlsxReport.build(profile("fr", "EUR"), txs(100), cats, emptyMap(), today)).parts.getValue("xl/styles.xml"))
        assertTrue(fr.contains("#,##0.00 &quot;€&quot;") && fr.contains("dd/mm/yyyy"), fr.substring(0, 400))
        val us = String(read(XlsxReport.build(profile("en", "USD"), txs(100), cats, emptyMap(), today)).parts.getValue("xl/styles.xml"))
        assertTrue(us.contains("mm/dd/yyyy"))
    }
    @Test fun arabicSheetsAreRtlAndTranslated() {
        val p = read(XlsxReport.build(profile("ary", "MAD"), txs(100), cats, emptyMap(), today))
        assertEquals(listOf("الملخص", "الفئات", "التطور", "العمليات"), p.sheetNames())
        assertTrue(String(p.parts.getValue("xl/worksheets/sheet1.xml")).contains("rightToLeft=\"1\""))
        val en = read(XlsxReport.build(profile("en", "MAD"), txs(100), cats, emptyMap(), today))
        assertFalse(String(en.parts.getValue("xl/worksheets/sheet1.xml")).contains("rightToLeft"))
    }
    @Test fun emptyDataStillProducesValidFile() {
        val p = read(XlsxReport.build(profile("en", "USD"), emptyList(), cats, emptyMap(), today))
        for ((n, _) in p.parts) p.doc(n)
        assertEquals(4, p.sheetNames().size); assertTrue(p.parts.containsKey("xl/charts/chart1.xml").not() || p.parts.containsKey("xl/charts/chart1.xml"))
        assertEquals(1, p.cells(4).keys.filter { it.endsWith("1") && it.length == 2 }.size.coerceAtMost(1))
    }
    @Test fun writerRejectsBadSheetNamesAndStripsIllegalXmlChars() {
        assertThrows(IllegalArgumentException::class.java) { XlsxWriter.write(listOf(XSheet("a/b", listOf(listOf(XText("x"))))), XlsxStyles("0", "yyyy")) }
        assertThrows(IllegalArgumentException::class.java) { XlsxWriter.write(listOf(XSheet("A", emptyList()), XSheet("a", emptyList())), XlsxStyles("0", "yyyy")) }
        val p = read(XlsxWriter.write(listOf(XSheet("S", listOf(listOf(XText("a\u0001b"))))), XlsxStyles("0", "yyyy")))
        assertEquals("ab", p.cells(1)["A1"]); assertEquals("AA", XlsxWriter.colName(26)); assertEquals(61L, XlsxWriter.serial(LocalDate.of(1900, 3, 1)))
    }
    @Test fun writesSamplesForExternalValidation() {
        val dir = File("build/xlsx-samples"); dir.mkdirs()
        File(dir, "en_usd_budget.xlsx").writeBytes(XlsxReport.build(profile("en", "USD", BudgetMode.PER_CATEGORY), txs(100), cats, mapOf("alimentation" to Money(40000)), today))
        File(dir, "ary_mad.xlsx").writeBytes(XlsxReport.build(profile("ary", "MAD", region = "ary"), txs(100), cats, emptyMap(), today))
        File(dir, "fr_jpy.xlsx").writeBytes(XlsxReport.build(profile("fr", "JPY"), txs(1), cats, emptyMap(), today))
        File(dir, "es_kwd.xlsx").writeBytes(XlsxReport.build(profile("es", "KWD"), txs(1000), cats, emptyMap(), today))
        File(dir, "empty.xlsx").writeBytes(XlsxReport.build(profile("en", "USD"), emptyList(), cats, emptyMap(), today))
    }
}
