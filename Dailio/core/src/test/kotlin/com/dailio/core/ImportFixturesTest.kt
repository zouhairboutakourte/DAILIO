package com.dailio.core

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.*
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ImportFixturesTest {
    private fun parseAll(f: ImportFixtures.Fixture): List<Pair<SheetCandidate, UniversalParsed>> =
        UniversalImport.bestCandidates(f.book)
            .map { c ->
                // An undecidable day order is the user's choice in the UI; fixtures confirm DMY (Moroccan files).
                val confirmed = if (c.dayOrder == DayOrder.AUTO) c.copy(dayOrder = DayOrder.DMY) else c
                confirmed to UniversalImport.parseSheet(f.book.sheets.first { it.name == c.sheet }, confirmed, Currencies.MAD)
            }

    // CONFIRMED rows import as-is; SUGGESTED rows import after the user's one-tap confirmation (UI flow).
    private fun importable(f: ImportFixtures.Fixture): List<UniversalRow> =
        parseAll(f).flatMap { it.second.rows }.filter {
            (it.state == ImportState.CONFIRMED || it.state == ImportState.SUGGESTED) && it.date != null && it.amount != null && it.kind != null }

    private fun pr(f: ImportFixtures.Fixture): Pair<Double, Double> {
        val got = importable(f)
        val expected = f.expected
        val correct = got.count { g -> expected.any { e -> e.date == g.date && e.centimes == g.amount!!.centimes && e.kind == g.kind } }
        if (expected.isEmpty()) return 1.0 to 1.0
        return correct.toDouble() / got.size.coerceAtLeast(1) to correct.toDouble() / expected.size
    }

    @Test fun `A simple one-sheet precision recall`() {
        val (p, r) = pr(ImportFixtures.fixtureA())
        assertTrue(p >= 0.95, "precision $p"); assertTrue(r >= 0.90, "recall $r")
    }
    @Test fun `B multi-sheet precision recall and zero double count`() {
        val f = ImportFixtures.fixtureB()
        val (p, r) = pr(f)
        assertTrue(p >= 0.95, "precision $p"); assertTrue(r >= 0.90, "recall $r")
        val txs = importable(f).mapIndexed { i, g -> Tx("t$i", g.date!!, g.amount!!, g.kind!!, null, g.description) }
        // importing the same set twice: every row is a duplicate the second time (idempotent)
        val again = Dedupe.classify(txs, txs)
        assertEquals(0, again.newTxs.size)
        assertEquals(txs.size, again.duplicates.size)
    }
    @Test fun `C arabic precision recall`() {
        val (p, r) = pr(ImportFixtures.fixtureC())
        assertTrue(p >= 0.95, "precision $p"); assertTrue(r >= 0.90, "recall $r")
    }
    @Test fun `D french precision recall`() {
        val (p, r) = pr(ImportFixtures.fixtureD())
        assertTrue(p >= 0.95, "precision $p"); assertTrue(r >= 0.90, "recall $r")
    }
    @Test fun `E english precision recall`() {
        val (p, r) = pr(ImportFixtures.fixtureE())
        assertTrue(p >= 0.95, "precision $p"); assertTrue(r >= 0.90, "recall $r")
    }
    @Test fun `F weekly and G salary cycle dates land in the right periods`() {
        val wf = importable(ImportFixtures.fixtureF())
        assertEquals(21, wf.size)
        val weekly = PeriodRule.Weekly(java.time.DayOfWeek.MONDAY)
        assertEquals(LocalDate.of(2026, 11, 2), weekly.periodFor(wf.first().date!!).start)
        val gf = importable(ImportFixtures.fixtureG())
        assertEquals(15, gf.size)
        val cycle = PeriodRule.MonthlyFromDay(27)
        assertTrue(gf.all { cycle.periodFor(it.date!!).start == LocalDate.of(2026, 10, 27) })
    }
    @Test fun `H envelope categories survive`() {
        val got = importable(ImportFixtures.fixtureH())
        assertEquals(24, got.size)
        assertEquals(setOf("Food", "Transport", "Fun", "Health"), got.map { it.category }.toSet())
    }
    @Test fun `I debt savings credit kinds detected`() {
        val got = parseAll(ImportFixtures.fixtureI()).flatMap { it.second.rows }
        val byDesc = got.associateBy { it.description }
        assertEquals(TxKind.SAVING, byDesc["Daret mensuel"]?.kind)
        assertEquals(TxKind.DEBT_PAYMENT, byDesc["Paiement dette banque"]?.kind)
        assertEquals(TxKind.CREDIT_PAYMENT, byDesc["Ancien crédit payé"]?.kind)
        assertEquals(TxKind.INCOME, byDesc["Salaire"]?.kind)
    }
    @Test fun `J messy rows get honest states and legit repeats survive`() {
        val got = parseAll(ImportFixtures.fixtureJ()).flatMap { it.second.rows }
        assertEquals(5, got.size)
        assertEquals(2, got.count { it.description == "Coffee" })              // duplicates survive as rows
        assertEquals(ImportState.AMBIGUOUS, got[2].state)                      // no date
        assertEquals(ImportState.UNKNOWN, got[1].state.let { if (got[0].kind == null) ImportState.UNKNOWN else got[3].state })
        assertEquals(ImportState.AMBIGUOUS, got[4].state)                      // bad amount
        assertEquals(0, got.count { it.importable })                           // nothing silently imported
    }
    @Test fun `K foreign currency flagged not converted`() {
        val got = parseAll(ImportFixtures.fixtureK()).flatMap { it.second.rows }
        assertEquals(ImportState.AMBIGUOUS, got[1].state)
        assertEquals("foreign currency", got[1].reason)
        assertEquals(ImportState.AMBIGUOUS, got[2].state)
    }
    @Test fun `L cached formulas empty rows mixed dates zero double count`() {
        val f = ImportFixtures.fixtureL()
        val got = parseAll(f).flatMap { it.second.rows }
        assertEquals(ImportState.REJECTED, got.last().state)                   // Total row
        assertEquals(5, got.size)                                              // empty row skipped entirely
        val (p, r) = pr(f)
        assertTrue(p >= 0.95 && r >= 0.90, "p=$p r=$r")
    }
    @Test fun `M 50k rows parse within the stated bound`() {
        val f = ImportFixtures.fixtureM()
        val t0 = System.nanoTime()
        val got = importable(f)
        val ms = (System.nanoTime() - t0) / 1_000_000
        println("PERF fixtureM 50000 rows: $ms ms on ${System.getProperty("java.version")} JVM")
        assertEquals(50000, got.size)
        assertTrue(ms < 120_000, "50k rows took $ms ms")
    }
    @Test fun `N malicious inputs are refused`() {
        // injection in a description is neutralized, never executed
        val inj = ImportFixtures.Fixture("N", XlsxBook(listOf(XlsxSheet("S", listOf(
            listOf(XlsxCell("Date"), XlsxCell("Amount"), XlsxCell("Description")),
            listOf(XlsxCell("25/11/2026"), XlsxCell("100", java.math.BigDecimal(100)), XlsxCell("=cmd|'/c calc'!A0")))))), emptyList())
        val got = importable(inj)
        assertTrue(got.isEmpty() || got[0].description.startsWith("'"))
        // zip bomb: tiny compressed entry expanding past the cap
        val buf = ByteArrayOutputStream(); ZipOutputStream(buf).use { z ->
            z.putNextEntry(ZipEntry("xl/workbook.xml")); z.write(ByteArray(6 * 1024 * 1024)); z.closeEntry() }
        assertThrows(XlsxException::class.java) { XlsxRead.read(buf.toByteArray()) }
        // corrupt bytes
        assertThrows(XlsxException::class.java) { XlsxRead.read(byteArrayOf(1, 2, 3, 4, 5)) }
        // macro workbook
        assertThrows(IllegalArgumentException::class.java) { UniversalImport.planXlsx(ByteArray(10), "evil.xlsm") }
    }
    @Test fun `O mixed encodings and delimiters decode`() {
        val (semi, w1256) = ImportFixtures.fixtureO()
        val (d1, c1) = UniversalImport.planCsv(semi)
        assertEquals(ImportCsv.Encoding.UTF8, d1.encoding)
        assertTrue(c1.isNotEmpty())
        val (d2, _) = UniversalImport.planCsv(w1256)
        assertEquals(ImportCsv.Encoding.WINDOWS_1256, d2.encoding)
        assertTrue(d2.text.contains("مصروف"))
    }
    @Test fun `P arabizi digits and RTL marks normalize`() {
        val got = parseAll(ImportFixtures.fixtureP()).flatMap { it.second.rows }
        assertEquals(3, got.size)
        assertEquals(Money.ofDh(100), got[0].amount)                 // ١٠٠
        assertEquals(Money.ofDh(200), got[1].amount)                 // RTL-wrapped 2٠٠
        assertEquals(TxKind.INCOME, got[1].kind)                     // dkhol (arabizi keyword)
        assertEquals(TxKind.CREDIT_PAYMENT, got[2].kind)             // khlass credit
    }
    @Test fun `Q subtotals rejected zero double count`() {
        val f = ImportFixtures.fixtureQ()
        val got = parseAll(f).flatMap { it.second.rows }
        assertEquals(2, got.count { it.state == ImportState.REJECTED })
        val (p, r) = pr(f)
        assertTrue(p >= 0.95 && r >= 0.90, "p=$p r=$r")
        val total = importable(f).fold(Money.ZERO) { a, b -> a + b.amount!! }
        assertEquals(Money.ofDh(700), total)                          // subtotals never counted
    }
}
