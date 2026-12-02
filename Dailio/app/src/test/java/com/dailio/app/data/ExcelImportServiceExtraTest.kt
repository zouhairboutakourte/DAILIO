package com.dailio.app.data
import com.dailio.core.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class ExcelImportServiceExtraTest {
    private val ctx=RuntimeEnvironment.getApplication()
    private lateinit var h:FinanceDatabase
    private lateinit var svc:ExcelImportService
    @Before fun start() { ctx.deleteDatabase(FinanceDatabase.DATABASE_NAME);h=FinanceDatabase(ctx);svc=ExcelImportService(h,ctx) }
    @After fun end() { h.close();ctx.deleteDatabase(FinanceDatabase.DATABASE_NAME) }
    private fun r(line:Int,d:LocalDate,m:Long)=XlsxImportRow(line,d,Money(m),"Food","Tea")
    @Test fun totalsSplitAt26And27() {
        val p=svc.plan(XlsxParsed(listOf(r(2,LocalDate.of(2027,3,26),1250),r(3,LocalDate.of(2027,3,27),700)),emptyList()))
        val t=p.totals.toList().sortedBy { it.first.start }
        println("PERIODS "+t.map { "${it.first.start}..${it.first.endInclusive}=${it.second.centimes}" })
        assertEquals(2,t.size)
        assertEquals(LocalDate.of(2027,2,27),t[0].first.start);assertEquals(LocalDate.of(2027,3,26),t[0].first.endInclusive);assertEquals(1250L,t[0].second.centimes)
        assertEquals(LocalDate.of(2027,3,27),t[1].first.start);assertEquals(LocalDate.of(2027,4,26),t[1].first.endInclusive);assertEquals(700L,t[1].second.centimes)
    }
    @Test fun sameFileDuplicatesKeptAgainstEmptyDb() {
        assertTrue(h.all().isEmpty())
        val row=r(2,LocalDate.of(2027,3,27),1250)
        val p=svc.plan(XlsxParsed(listOf(row,row.copy(line=3),row.copy(line=4)),emptyList()))
        assertEquals(3,p.fresh.size);assertEquals(0,p.duplicates)
        svc.confirm(p,p.unknown,Currencies.MAD);assertEquals(3,h.all().size)
        val again=svc.plan(XlsxParsed(listOf(row,row.copy(line=3),row.copy(line=4),row.copy(line=5)),emptyList()))
        assertEquals(3,again.duplicates);assertEquals(1,again.fresh.size)
    }
}
