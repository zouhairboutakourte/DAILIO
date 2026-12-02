package com.dailio.core
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.*
import java.io.ByteArrayOutputStream
import java.util.zip.*

class XlsxImportExtraTest {
    private fun zip(parts:Map<String,String>):ByteArray { val o=ByteArrayOutputStream();ZipOutputStream(o).use { z -> parts.forEach { (n,v) -> z.putNextEntry(ZipEntry(n));z.write(v.toByteArray());z.closeEntry() } };return o.toByteArray() }
    private fun headerOnly():ByteArray = zip(mapOf(
        "xl/workbook.xml" to """<workbook xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="Dépenses" r:id="b"/></sheets></workbook>""",
        "xl/_rels/workbook.xml.rels" to """<Relationships><Relationship Id="b" Target="worksheets/sheet1.xml"/></Relationships>""",
        "xl/worksheets/sheet1.xml" to """<worksheet><sheetData><row r="1"><c r="A1" t="inlineStr"><is><t>Date</t></is></c><c r="B1" t="inlineStr"><is><t>Catégorie</t></is></c><c r="C1" t="inlineStr"><is><t>Description</t></is></c><c r="D1" t="inlineStr"><is><t>Montant (DH)</t></is></c></row></sheetData></worksheet>"""))
    @Test fun validHeaderOnlyWorkbookGivesNoRowsNoErrors() {
        val b=XlsxRead.read(headerOnly());val c=XlsxImport.candidates(b).single()
        val p=XlsxImport.parse(b.sheets.first { it.name==c.sheet },c.headerRow,c.columns,Currencies.MAD)
        assertEquals(0,p.rows.size);assertEquals(0,p.errors.size)
    }
    @Test fun foreignCurrencyMarkersRejected() {
        fun r(a:String)=listOf(XlsxCell("2027-03-27"),XlsxCell("Food"),XlsxCell("x"),XlsxCell(a))
        val hdr=listOf("Date","Catégorie","Description","Montant (DH)").map { XlsxCell(it) }
        val marks=listOf("12.50 EUR","12.50 USD","\$12.50","€12.50","12.50 £","USD 12.50")
        val s=XlsxSheet("Dépenses",listOf(hdr)+marks.map(::r))
        val c=XlsxImport.candidates(XlsxBook(listOf(s))).single()
        val p=XlsxImport.parse(s,c.headerRow,c.columns,Currencies.MAD)
        println("FOREIGN accepted_lines="+p.rows.map { x -> x.line.toString() }.joinToString(",")+" error_lines="+p.errors.map { x -> x.line }.joinToString(","))
        assertEquals(marks.size,p.errors.size);assertEquals(0,p.rows.size)
        assertEquals(listOf("\$12.50","€12.50","12.50 £").size,p.errors.count { it.message==XlsxImport.FOREIGN_CURRENCY });assertEquals(listOf(4,5,6),p.errors.filter { it.message==XlsxImport.FOREIGN_CURRENCY }.map { it.line })
        val ok=XlsxSheet("Dépenses",listOf(hdr,r("12.50 DH"),r("12.50 MAD"),r("12.50 DHS")))
        assertEquals(3,XlsxImport.parse(ok,c.headerRow,c.columns,Currencies.MAD).rows.size)
    }
    @Test fun foreignCurrencyMessageExistsInAllLanguagesAndMentionsMad() {
        for(l in Languages.SUPPORTED) { val m=LanguagePacks.ALL.getValue(l)["xi.foreign_currency"];assertNotNull(m,l);assertTrue(m!!.contains("MAD"),l) }
    }
}
