package com.dailio.core

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.*
import java.math.BigDecimal
import java.time.LocalDate

private fun cell(t: String) = XlsxCell(t)
private fun num(v: String) = XlsxCell(v, BigDecimal(v))
private fun sheet(name: String, vararg rows: List<XlsxCell?>) = XlsxSheet(name, rows.toList())
private fun book(vararg s: XlsxSheet) = XlsxBook(s.toList())

class UniversalImportTest {

    @Test fun `generic expense sheet scores CONFIRMED and rows import`() {
        val b = book(sheet("Sheet1",
            listOf(cell("Date"), cell("Montant"), cell("Catégorie"), cell("Nature"), cell("Description")),
            listOf(cell("25/11/2026"), cell("100"), cell("Food"), cell("Dépense"), cell("Bread")),
            listOf(cell("26/11/2026"), cell("50"), cell("Transport"), cell("Dépense"), cell("Taxi"))))
        val cands = UniversalImport.candidates(b)
        assertTrue(cands.isNotEmpty())
        val best = cands.first { it.profile.id == "generic-expenses" }
        assertEquals(ImportState.CONFIRMED, best.state)
        val parsed = UniversalImport.parseSheet(b.sheets[0], best, Currencies.MAD)
        assertEquals(2, parsed.rows.size)
        assertTrue(parsed.rows.all { it.importable })
        assertEquals(TxKind.EXPENSE, parsed.rows[0].kind)
        assertEquals(Money.ofDh(100), parsed.rows[0].amount)
        assertEquals(LocalDate.of(2026, 11, 25), parsed.rows[0].date)
    }

    @Test fun `kind comes from keywords never from a default`() {
        val b = book(sheet("S",
            listOf(cell("Date"), cell("Montant"), cell("Description")),
            listOf(cell("25/11/2026"), cell("8500"), cell("Salaire octobre")),
            listOf(cell("26/11/2026"), cell("3000"), cell("Daret")),
            listOf(cell("27/11/2026"), cell("42"), cell("xyzzy nothing known"))))
        val best = UniversalImport.candidates(b).first { it.profile.id == "generic-expenses" }
        val parsed = UniversalImport.parseSheet(b.sheets[0], best, Currencies.MAD)
        assertEquals(TxKind.INCOME, parsed.rows[0].kind)
        assertEquals(TxKind.SAVING, parsed.rows[1].kind)
        assertEquals(ImportState.UNKNOWN, parsed.rows[2].state)
        assertNull(parsed.rows[2].kind)
    }

    @Test fun `subtotals totals and opening balances are rejected never counted`() {
        val b = book(sheet("S",
            listOf(cell("Date"), cell("Montant"), cell("Description")),
            listOf(cell("25/11/2026"), cell("100"), cell("a")),
            listOf(cell("26/11/2026"), cell("200"), cell("b")),
            listOf(cell("Total"), cell("300"), cell("")),
            listOf(cell(""), cell("1000"), cell("Solde initial"))))
        val best = UniversalImport.candidates(b).first { it.profile.id == "generic-expenses" }
        val parsed = UniversalImport.parseSheet(b.sheets[0], best, Currencies.MAD)
        assertEquals(4, parsed.rows.size)
        assertEquals(ImportState.REJECTED, parsed.rows[2].state)
        assertEquals(ImportState.REJECTED, parsed.rows[3].state)
        // The two data rows are UNKNOWN (kind never defaulted); the structural rows are REJECTED.
        assertEquals(2, parsed.rows.count { it.state == ImportState.REJECTED })
        assertEquals(2, parsed.rows.count { it.state == ImportState.UNKNOWN })
    }

    @Test fun `running sum row is rejected`() {
        val b = book(sheet("S",
            listOf(cell("Date"), cell("Montant"), cell("Description")),
            listOf(cell("25/11/2026"), cell("100"), cell("a")),
            listOf(cell("26/11/2026"), cell("200"), cell("b")),
            listOf(cell("27/11/2026"), cell("300"), cell("Sous-total semaine"))))
        val best = UniversalImport.candidates(b).first { it.profile.id == "generic-expenses" }
        val parsed = UniversalImport.parseSheet(b.sheets[0], best, Currencies.MAD)
        assertEquals(ImportState.REJECTED, parsed.rows[2].state)
    }

    @Test fun `missing date and foreign currency are AMBIGUOUS`() {
        val b = book(sheet("S",
            listOf(cell("Date"), cell("Montant"), cell("Description")),
            listOf(cell(""), cell("100"), cell("no date here")),
            listOf(cell("25/11/2026"), cell("\$5"), cell("dollars"))))
        val best = UniversalImport.candidates(b).first { it.profile.id == "generic-expenses" }
        val parsed = UniversalImport.parseSheet(b.sheets[0], best, Currencies.MAD)
        assertEquals(ImportState.AMBIGUOUS, parsed.rows[0].state)
        assertEquals("missing or unreadable date", parsed.rows[0].reason)
        assertEquals(ImportState.AMBIGUOUS, parsed.rows[1].state)
        assertEquals("foreign currency", parsed.rows[1].reason)
    }

    @Test fun `undecidable day order makes rows AMBIGUOUS`() {
        val b = book(sheet("S",
            listOf(cell("Date"), cell("Montant"), cell("Description")),
            listOf(cell("05/06/2026"), cell("10"), cell("x")),
            listOf(cell("07/08/2026"), cell("20"), cell("y"))))
        val best = UniversalImport.candidates(b).first { it.profile.id == "generic-expenses" }
        assertEquals(DayOrder.AUTO, best.dayOrder)
        val parsed = UniversalImport.parseSheet(b.sheets[0], best, Currencies.MAD)
        assertTrue(parsed.rows.all { it.state == ImportState.AMBIGUOUS && it.reason == "DD/MM vs MM/DD undecidable" })
    }

    @Test fun `bank statement debit credit columns give the kind`() {
        val b = book(sheet("Releve",
            listOf(cell("Date"), cell("Libellé"), cell("Débit"), cell("Crédit")),
            listOf(cell("01/11/2026"), cell("Virement salaire"), cell(""), num("8500")),
            listOf(cell("02/11/2026"), cell("Paiement carte"), num("250"), cell("")),
            listOf(cell("25/11/2026"), cell("Retrait"), num("100"), cell(""))))
        val cands = UniversalImport.candidates(b)
        val bank = cands.firstOrNull { it.profile.id == "generic-bank-statement" }
        val bc = bank ?: error("expected a bank-statement candidate")
        val parsed = UniversalImport.parseSheet(b.sheets[0], bc, Currencies.MAD)
        assertEquals(TxKind.INCOME, parsed.rows[0].kind)
        assertEquals(TxKind.EXPENSE, parsed.rows[1].kind)
        assertTrue(parsed.rows.all { it.importable })
    }

    @Test fun `sheet name hint raises the score but never decides alone`() {
        val b = book(sheet("Dépenses",
            listOf(cell("Date"), cell("Montant"), cell("Catégorie")),
            listOf(cell("Oct 2026"), cell("100"), cell("Food"))))
        val cands = UniversalImport.candidates(b)
        val dailio = cands.firstOrNull { it.profile.id == "dailio-budget-workbook" }
        val dc = dailio ?: error("expected a dailio-workbook candidate")
        assertTrue(dc.score >= 60)
    }

    @Test fun `nothing is hardcoded to the owner workbook`() {
        // A sheet named exactly like the owner's, with no matching headers, must not import.
        val b = book(sheet("Dépenses",
            listOf(cell("zzz"), cell("qqq")),
            listOf(cell("a"), cell("b"))))
        val cands = UniversalImport.candidates(b)
        assertTrue(cands.isEmpty() || cands.none { it.state == ImportState.CONFIRMED })
    }

    @Test fun `xlsm and legacy xls are explicitly rejected`() {
        assertThrows(IllegalArgumentException::class.java) { UniversalImport.planXlsx(ByteArray(10), "book.xlsm") }
        assertThrows(IllegalArgumentException::class.java) { UniversalImport.planXlsx(ByteArray(10), "book.xls") }
    }

    @Test fun `csv plan detects encoding and delimiter and imports`() {
        val csv = "Date;Montant;Description\n01/11/2026;100;Pain\n02/11/2026;50;Taxi\n"
        val (decoded, cands) = UniversalImport.planCsv(csv.toByteArray(Charsets.UTF_8))
        assertEquals(ImportCsv.Encoding.UTF8, decoded.encoding)
        assertTrue(cands.isNotEmpty())
        assertEquals(ImportState.CONFIRMED, cands.first().state)
    }

    @Test fun `multi sheet book gives one candidate per sheet and zero double count`() {
        val b = book(
            sheet("Income", listOf(cell("Date"), cell("Montant"), cell("Description")),
                listOf(cell("25/11/2026"), cell("8500"), cell("Salaire"))),
            sheet("Spending", listOf(cell("Date"), cell("Montant"), cell("Description")),
                listOf(cell("26/11/2026"), cell("100"), cell("Pain"))))
        val cands = UniversalImport.candidates(b)
        val sheets = cands.filter { it.state == ImportState.CONFIRMED }.map { it.sheet }.distinct()
        assertEquals(2, sheets.size)
    }
}
