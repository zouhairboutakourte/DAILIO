package com.dailio.core
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.*
import java.math.BigDecimal
import java.io.ByteArrayOutputStream
import java.util.zip.*

class XlsxImportTest {
    private fun zip(parts:Map<String,String>):ByteArray { val o=ByteArrayOutputStream();ZipOutputStream(o).use { z -> parts.forEach { (n,v) -> z.putNextEntry(ZipEntry(n));z.write(v.toByteArray());z.closeEntry() } };return o.toByteArray() }
    private fun fixture(extra:String="",date1904:Boolean=false):ByteArray = zip(mapOf(
        "xl/workbook.xml" to """<workbook xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><workbookPr date1904="$date1904"/><sheets><sheet name="Dashboard" r:id="a"/><sheet name="Dépenses" r:id="b"/><sheet name="Carnet crédit" r:id="c"/></sheets></workbook>""",
        "xl/_rels/workbook.xml.rels" to """<Relationships><Relationship Id="a" Target="worksheets/sheet1.xml"/><Relationship Id="b" Target="worksheets/sheet2.xml"/><Relationship Id="c" Target="worksheets/sheet3.xml"/></Relationships>""",
        "xl/sharedStrings.xml" to """<sst><si><t>Date</t></si><si><t>Catégorie</t></si><si><t>Description</t></si><si><r><t>Montant</t></r><r><t> (DH)</t></r></si></sst>""",
        "xl/worksheets/sheet1.xml" to """<worksheet><sheetData><row r="1"><c r="A1" t="inlineStr"><is><t>Synthetic summary</t></is></c></row></sheetData><mergeCells><mergeCell ref="A1:C1"/></mergeCells></worksheet>""",
        "xl/worksheets/sheet2.xml" to """<worksheet><sheetData><row r="1"><c r="A1" t="s"><v>0</v></c><c r="B1" t="s"><v>1</v></c><c r="C1" t="s"><v>2</v></c><c r="D1" t="s"><v>3</v></c></row>${row(2,"2027-03-26","12.50")}${row(3,"2027-03-27","7.00")}$extra<row r="500"><c r="A500" s="1"/><c r="D500"/></row></sheetData></worksheet>""",
        "xl/worksheets/sheet3.xml" to "<worksheet><sheetData/></worksheet>"
    ))
    private fun row(i:Int,date:String,amount:String)="""<row r="$i"><c r="A$i" t="inlineStr"><is><t>$date</t></is></c><c r="B$i" t="inlineStr"><is><t>Food</t></is></c><c r="C$i" t="inlineStr"><is><t>Synthetic tea $i</t></is></c><c r="D$i"><v>$amount</v></c></row>"""
    private fun parse(extra:String=""):XlsxParsed { val b=XlsxRead.read(fixture(extra));val c=XlsxImport.candidates(b).single();return XlsxImport.parse(b.sheets.first { it.name==c.sheet },c.headerRow,c.columns,Currencies.MAD) }
    @Test fun multiSheetAndSparseRows() { val b=XlsxRead.read(fixture());assertEquals(3,b.sheets.size);assertEquals("Dépenses",XlsxImport.candidates(b).single().sheet);val p=parse();assertEquals(2,p.rows.size);assertTrue(p.errors.isEmpty());assertEquals(1950L,p.rows.sumOf { it.amount.centimes });assertEquals(listOf("2027-02-27","2027-03-27"),p.rows.map { PeriodRule.MonthlyFromDay(27).periodFor(it.date).id }) }
    @Test fun invalidDatesAndAmountsRejectedNotCorrected() { val p=parse(row(4,"31/02/2027","8")+row(5,"2027-03-27","-1")+row(6,"2027-03-28","oops")+row(7,"2027-03-29","0"));assertEquals(4,p.errors.size);assertEquals(2,p.rows.size) }
    @Test fun headersInSixLanguages() { listOf(listOf("Date","Amount","Category","Description"),listOf("Date","Montant (DH)","Catégorie","Libellé"),listOf("Fecha","Importe","Categoría","Descripción"),listOf("التاريخ","المبلغ","الفئة","الوصف"),listOf("تاريخ","مبلغ","فئة","وصف"),listOf("Tarikh","Taman","Sinf","Wasf")).forEach { assertEquals(XlsxColumns(0,1,2,3),XlsxImport.columnsFor(it)) } }
    @Test fun emptyCorruptAndUnsafeFiles() { assertThrows(XlsxException::class.java) { XlsxRead.read(byteArrayOf()) };assertThrows(XlsxException::class.java) { XlsxRead.read("PKbroken".toByteArray()) };assertThrows(XlsxException::class.java) { XlsxRead.read(zip(mapOf("xl/workbook.xml" to "<!DOCTYPE workbook [<!ENTITY x 'boom'>]><workbook/>"))) };assertTrue(XlsxImport.candidates(XlsxBook(listOf(XlsxSheet("Dépenses",emptyList())))).isEmpty()) }
    @Test fun excelDateSystemsAndLeapBug() { assertEquals("1900-01-01",XlsxRead.serialToDate(BigDecimal.ONE,false).toString());assertNull(XlsxRead.serialToDate(BigDecimal(60),false));assertEquals("1900-03-01",XlsxRead.serialToDate(BigDecimal(61),false).toString());assertEquals("1904-01-01",XlsxRead.serialToDate(BigDecimal.ZERO,true).toString()) }
    @Test fun mergedDatesNotForwardFilledAndCurrenciesExact() { val s=XlsxSheet("Dépenses",listOf(emptyList(),listOf(null,XlsxCell("8",BigDecimal(8)))));assertEquals(1,XlsxImport.parse(s,0,XlsxColumns(0,1),Currencies.MAD).errors.size);val k=s.copy(rows=listOf(emptyList(),listOf(XlsxCell("2027-03-27"),XlsxCell("1.234",BigDecimal("1.234")))));assertEquals(1234L,XlsxImport.parse(k,0,XlsxColumns(0,1),Currencies.get("KWD")).rows.single().amount.centimes) }
    @Test fun excessiveRowsRefused() { assertThrows(XlsxException::class.java) { XlsxRead.read(fixture(row(20001,"2027-03-27","1"))) } }
    @Test fun monthOnlyTextDatesBecomeDayOne() {
        fun r(d:String)=listOf(XlsxCell(d),XlsxCell("1.00",BigDecimal("1.00")))
        val hdr=listOf(XlsxCell("Date"),XlsxCell("Montant (DH)"))
        val s=XlsxSheet("Dépenses",listOf(hdr)+listOf(r("Oct 2026"),r("October 2026"),r("oct. 2026"),r("octobre 2026"),r("mars 2027"),r("May 2027"),r("أكتوبر 2026")))
        val c=XlsxImport.candidates(XlsxBook(listOf(s))).single()
        val p=XlsxImport.parse(s,c.headerRow,c.columns,Currencies.MAD)
        assertTrue(p.errors.isEmpty(),p.errors.toString())
        assertEquals(listOf("2026-10-01","2026-10-01","2026-10-01","2026-10-01","2027-03-01","2027-05-01","2026-10-01"),p.rows.map { it.date.toString() })
    }
    @Test fun monthOnlyInvalidTextStillRejected() {
        fun r(d:String)=listOf(XlsxCell(d),XlsxCell("1.00",BigDecimal("1.00")))
        val hdr=listOf(XlsxCell("Date"),XlsxCell("Montant (DH)"))
        val s=XlsxSheet("Dépenses",listOf(hdr)+listOf(r("Oct 202"),r("Foo 2026"),r("Oct 20266"),r("2026"),r("Oct-26")))
        val c=XlsxImport.candidates(XlsxBook(listOf(s))).single()
        val p=XlsxImport.parse(s,c.headerRow,c.columns,Currencies.MAD)
        assertEquals(5,p.errors.size);assertEquals(0,p.rows.size);assertTrue(p.errors.all { it.message=="bad date" })
    }
    @Test fun monthOnlyRowsMatchRealFileShapeTotalsAndFinancialMonth() {
        // Synthetic fixture reproducing the real October 2026 workbook's shape: 59 month-only rows (9,774.50 DH) + 10 dated rows (1,498.00 DH) = 69 rows, 11,272.50 DH.
        val hdr=listOf(XlsxCell("Date"),XlsxCell("Catégorie"),XlsxCell("Description"),XlsxCell("Montant (DH)"))
        val monthAmounts=listOf(BigDecimal("204.50"))+List(58){BigDecimal("165.00")}
        val monthRows=monthAmounts.mapIndexed { i,a -> listOf(XlsxCell("Oct 2026"),XlsxCell("Cat${i%8}"),XlsxCell("Synthetic month row $i"),XlsxCell(a.toPlainString(),a)) }
        val dates=listOf("2026-10-17","2026-10-18","2026-10-19","2026-10-20","2026-10-21","2026-10-22","2026-10-23","2026-10-24","2026-10-25","2026-10-25")
        val datedRows=dates.mapIndexed { i,d -> listOf(XlsxCell(d),XlsxCell("Cat${i%8}"),XlsxCell("Synthetic dated row $i"),XlsxCell("149.80",BigDecimal("149.80"))) }
        val s=XlsxSheet("Dépenses",listOf(hdr)+monthRows+datedRows)
        val c=XlsxImport.candidates(XlsxBook(listOf(s))).single()
        val p=XlsxImport.parse(s,c.headerRow,c.columns,Currencies.MAD)
        assertEquals(69,p.rows.size);assertEquals(0,p.errors.size)
        assertEquals(1127250L,p.rows.sumOf { it.amount.centimes })
        assertTrue(p.rows.take(59).all { it.date==java.time.LocalDate.of(2026,10,1) })
        val rule=PeriodRule.MonthlyFromDay(27)
        val periods=p.rows.map { rule.periodFor(it.date) }.distinctBy { it.id }
        assertEquals(1,periods.size)
        assertEquals("2026-09-27",periods.single().start.toString());assertEquals("2026-10-26",periods.single().endInclusive.toString())
    }
}
