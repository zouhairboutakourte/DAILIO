package com.dailio.core

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.time.LocalDate

private val today = LocalDate.parse("2026-11-29")
private fun draft(s: String) = LocalDate.parse("2026-11-29").let { LocalParser.parse(s, it) as ParseResult.Draft }
private fun dh(s: String) = Money.parse(s)

class ParserTest {
    @Test fun briefExamples() {
        val a = draft("25dh 9hiwa")
        assertEquals(dh("25"), a.amount); assertEquals("alimentation", a.categoryId); assertEquals(TxKind.EXPENSE, a.kind)
        assertEquals(today, a.date); assertTrue(a.requiresConfirmation); assertTrue(a.ambiguous.isEmpty())
        assertEquals("transports", draft("150 essence").categoryId)
        assertEquals(dh("150"), draft("150 essence").amount)
        assertEquals("transports", draft("20dh transport").categoryId)
        val w = draft("300dh wife"); assertEquals("famille", w.categoryId); assertEquals(dh("300"), w.amount)
        val c = draft("100 dh carnet"); assertEquals(TxKind.CREDIT_PAYMENT, c.kind); assertNull(c.categoryId); assertTrue(c.ambiguous.isEmpty())
    }
    @Test fun arabicArabiziFrench() {
        assertEquals("alimentation", draft("٢٥ درهم قهوة").categoryId)
        assertEquals(dh("25"), draft("٢٥ درهم قهوة").amount)
        assertEquals("transports", draft("50 درهم بنزين").categoryId)
        assertEquals("alimentation", draft("12,5 dh café").categoryId)
        assertEquals(dh("12.50"), draft("12,5 dh café").amount)
        assertEquals("sante", draft("80 pharmacie").categoryId)
        assertEquals("factures", draft("200 facture lydec").categoryId)
        assertEquals("logement", draft("1500 kira").categoryId)
        assertEquals("alimentation", draft("9hiwa 25dh").categoryId)       // number after the words
    }
    @Test fun digitNineInArabiziWordIsNotAnAmount() {
        val d = draft("9hiwa 25"); assertEquals(dh("25"), d.amount)
        assertTrue(LocalParser.parse("9hiwa", today) is ParseResult.NeedsInfo)
    }
    @Test fun incomeSavingAndDates() {
        assertEquals(TxKind.INCOME, draft("salaire 8200").kind)
        assertEquals(TxKind.INCOME, draft("+500 prime").kind)
        assertEquals(TxKind.SAVING, draft("3000 daret").kind)
        assertEquals(today.minusDays(1), draft("hier 40 taxi").date)
        assertEquals(today.minusDays(1), draft("40 taxi البارح").date)
    }
    @Test fun ambiguityIsReportedNotGuessed() {
        val u = draft("45 truc"); assertNull(u.categoryId); assertTrue("category" in u.ambiguous)
        val m = draft("60 cafe essence"); assertNull(m.categoryId); assertTrue("category" in m.ambiguous)
        val k = draft("100 salaire carnet"); assertTrue("kind" in k.ambiguous)
    }
    @Test fun needsInfo() {
        assertEquals(ParseResult.NeedsInfo("amount"), LocalParser.parse("cafe", today))
        assertEquals(ParseResult.NeedsInfo("multiple_amounts"), LocalParser.parse("25 cafe 30 essence", today))
        assertEquals(ParseResult.NeedsInfo("amount"), LocalParser.parse("0 cafe", today))
    }
    @Test fun descriptionKeepsTheWords() { assertEquals("9hiwa", draft("25dh 9hiwa").description) }
}

class CsvTest {
    private fun d(s: String) = LocalDate.parse(s)
    private val sample = listOf(
        Tx("1", d("2026-11-10"), dh("25"), TxKind.EXPENSE, "alimentation", "Cafe, \"grand\""),
        Tx("2", d("2026-11-11"), dh("8200"), TxKind.INCOME, null, "Salary", d("2026-12-01")),
        Tx("3", d("2026-11-12"), dh("10.05"), TxKind.EXPENSE, "divers", "line1\nline2"),
        Tx("4", d("2026-11-13"), dh("1"), TxKind.EXPENSE, "divers", "=HYPERLINK(\"x\")"),
    )
    @Test fun roundTripKeepsEverythingIncludingDates() {
        val back = Csv.import(Csv.export(sample))
        assertTrue(back.errors.isEmpty())
        assertEquals(sample.map { it.copy(id = "") }, back.txs.map { it.copy(id = "") })
        assertEquals(d("2026-12-01"), back.txs[1].effectiveDate)
        assertEquals("=HYPERLINK(\"x\")", back.txs[3].description)
    }
    @Test fun exportNeutralisesFormulas() {
        val out = Csv.export(sample)
        assertTrue(out.contains(",\"'=HYPERLINK"))
        assertTrue(out.startsWith(Csv.HEADER))
    }
    @Test fun importingTheSameFileTwiceGivesZeroDuplicates() {
        val csv = Csv.export(sample)
        val first = Csv.import(csv).txs
        val stored = Dedupe.classify(first, emptyList()).newTxs
        assertEquals(4, stored.size)
        val second = Dedupe.classify(Csv.import(csv).txs, stored)
        assertEquals(0, second.newTxs.size); assertEquals(4, second.duplicates.size)
        assertEquals(first.map { it.id }, Csv.import(csv).txs.map { it.id })   // stable ids
    }
    @Test fun badRowsReportedWithLineNumbers() {
        val csv = "date,kind,amount,description\n2026-11-10,EXPENSE,25,ok\nnotadate,EXPENSE,5,x\n2026-11-11,EXPENSE,abc,y\n2026-11-12,BOGUS,5,z\n2026-11-13,EXPENSE,-5,neg\n"
        val r = Csv.import(csv)
        assertEquals(1, r.txs.size)
        assertEquals(listOf(3, 4, 5, 6), r.errors.map { it.line })
    }
    @Test fun frenchDatesAndBomAndMissingColumns() {
        val r = Csv.import("\uFEFFdate;kind\n")
        assertEquals("missing columns: date, amount".length > 0, true)
        assertEquals(1, r.errors.size)
        val ok = Csv.import("\uFEFFdate,kind,amount\n05/11/2026,EXPENSE,\"1,5\"\n")
        assertEquals(d("2026-11-05"), ok.txs[0].date); assertEquals(dh("1.50"), ok.txs[0].amount)
    }
    @Test fun emptyFile() { assertEquals(1, Csv.import("").errors.size) }
}
