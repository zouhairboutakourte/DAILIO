package com.dailio.core
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.*
import java.io.ByteArrayOutputStream
import java.util.zip.*

class XlsxCurrencyFormatTest {
    private fun zip(parts:Map<String,String>):ByteArray { val o=ByteArrayOutputStream();ZipOutputStream(o).use { z -> parts.forEach { (n,v) -> z.putNextEntry(ZipEntry(n));z.write(v.toByteArray());z.closeEntry() } };return o.toByteArray() }
    private fun fmt(id:Int,code:String)="""<numFmt numFmtId="$id" formatCode="${code.replace("\"","&quot;")}"/>"""
    // style index: 0 general, 1 euro, 2 "DH", 3 [$MAD], 4 "EUR", 5 [$$-409], 6 builtin 5, 7 plain 0.00, 8 [$-409] locale only, 9 arabic dirham, 10 escaped dollar
    private val styles="""<styleSheet><numFmts count="8">${fmt(164,"#,##0.00\\ [${'$'}€-407]")}${fmt(165,"#,##0.00 \"DH\"")}${fmt(166,"[${'$'}MAD] #,##0.00")}${fmt(167,"\"EUR\" 0.00")}${fmt(168,"[${'$'}${'$'}-409]#,##0.00")}${fmt(169,"[${'$'}-409]0.00")}${fmt(170,"#,##0.00 [${'$'}د.م.-1801]")}${fmt(171,"\\${'$'}0.00")}</numFmts><cellStyleXfs count="1"><xf numFmtId="5"/></cellStyleXfs><cellXfs count="11"><xf numFmtId="0"/><xf numFmtId="164"/><xf numFmtId="165"/><xf numFmtId="166"/><xf numFmtId="167"/><xf numFmtId="168"/><xf numFmtId="5"/><xf numFmtId="2"/><xf numFmtId="169"/><xf numFmtId="170"/><xf numFmtId="171"/></cellXfs></styleSheet>"""
    private fun row(i:Int,style:Int)="""<row r="$i"><c r="A$i" t="inlineStr"><is><t>2027-03-27</t></is></c><c r="B$i" t="inlineStr"><is><t>Food</t></is></c><c r="C$i" t="inlineStr"><is><t>Synthetic $i</t></is></c><c r="D$i" s="$style"><v>12.5</v></c></row>"""
    private fun book(withStyles:Boolean=true):ByteArray = zip(mapOf(
        "xl/workbook.xml" to """<workbook xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="Dépenses" r:id="b"/></sheets></workbook>""",
        "xl/_rels/workbook.xml.rels" to """<Relationships><Relationship Id="b" Target="worksheets/sheet1.xml"/></Relationships>""",
        "xl/worksheets/sheet1.xml" to """<worksheet><sheetData><row r="1"><c r="A1" t="inlineStr"><is><t>Date</t></is></c><c r="B1" t="inlineStr"><is><t>Catégorie</t></is></c><c r="C1" t="inlineStr"><is><t>Description</t></is></c><c r="D1" t="inlineStr"><is><t>Montant (DH)</t></is></c></row>${(0..10).joinToString("") { row(it+2,it) }}</sheetData></worksheet>"""
    )+(if(withStyles) mapOf("xl/styles.xml" to styles) else emptyMap()))
    private fun parse(b:ByteArray):XlsxParsed { val bk=XlsxRead.read(b);val c=XlsxImport.candidates(bk).single();return XlsxImport.parse(bk.sheets.first { it.name==c.sheet },c.headerRow,c.columns,Currencies.MAD) }
    @Test fun currencyNumberFormatsAreRejectedAndMadOrPlainAccepted() {
        val p=parse(book())
        println("FMT accepted_lines="+p.rows.map { x -> x.line }.joinToString(",")+" error_lines="+p.errors.map { x -> x.line.toString()+":"+x.message }.joinToString(","))
        // line = style+2. Foreign: 1 euro, 4 EUR, 5 $, 6 builtin 5, 10 escaped $. OK: 0 general, 2 DH, 3 MAD, 7 plain, 8 locale only, 9 arabic dirham
        assertEquals(listOf(3,6,7,8,12),p.errors.map { it.line })
        assertTrue(p.errors.all { it.message==XlsxImport.FOREIGN_CURRENCY })
        assertEquals(listOf(2,4,5,9,10,11),p.rows.map { it.line })
        assertTrue(p.rows.all { it.amount.centimes==1250L })
    }
    @Test fun withoutStylesPartNothingIsFlagged() { val p=parse(book(false));assertEquals(0,p.errors.size);assertEquals(11,p.rows.size) }
    @Test fun formatDetectionRules() {
        assertTrue(XlsxRead.isForeignCurrencyFormat(164,"[\$€-407]#,##0.00"))
        assertTrue(XlsxRead.isForeignCurrencyFormat(164,"#,##0.00 \"USD\""))
        assertTrue(XlsxRead.isForeignCurrencyFormat(164,"£#,##0.00"))
        assertTrue(XlsxRead.isForeignCurrencyFormat(5,null));assertTrue(XlsxRead.isForeignCurrencyFormat(44,null))
        assertFalse(XlsxRead.isForeignCurrencyFormat(164,"#,##0.00 \"MAD\""));assertFalse(XlsxRead.isForeignCurrencyFormat(164,"[\$MAD]#,##0.00"))
        assertFalse(XlsxRead.isForeignCurrencyFormat(164,"0.00 \"DH\""));assertFalse(XlsxRead.isForeignCurrencyFormat(164,"[Red]0.00"))
        assertFalse(XlsxRead.isForeignCurrencyFormat(0,null));assertFalse(XlsxRead.isForeignCurrencyFormat(2,null));assertFalse(XlsxRead.isForeignCurrencyFormat(14,null))
    }
}
