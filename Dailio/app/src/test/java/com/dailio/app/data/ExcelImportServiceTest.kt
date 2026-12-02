package com.dailio.app.data
import com.dailio.core.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class ExcelImportServiceTest {
    private val ctx=RuntimeEnvironment.getApplication()
    private lateinit var h:FinanceDatabase
    private lateinit var svc:ExcelImportService
    @Before fun start() { ctx.deleteDatabase(FinanceDatabase.DATABASE_NAME);h=FinanceDatabase(ctx);svc=ExcelImportService(h,ctx) }
    @After fun end() { h.close();ctx.deleteDatabase(FinanceDatabase.DATABASE_NAME) }
    private fun parsed(extra:Boolean=false)=XlsxParsed(listOf(XlsxImportRow(2,LocalDate.of(2027,3,26),Money(1250),"Food","Tea"),XlsxImportRow(3,LocalDate.of(2027,3,27),Money(700),"Transport","Bus"))+if(extra) listOf(XlsxImportRow(4,LocalDate.of(2027,3,28),Money(340),"Food","Bread")) else emptyList(),emptyList())
    private fun old()=h.insert(FinanceTransaction(description="Existing",amountMinor=900,type=TransactionType.EXPENSE,category="Food",occurredAt=1800000000000))
    @Test fun previewAndCategoryApprovalThenRepeatOnlyNewRows() { val p=svc.plan(parsed());assertTrue(h.all().isEmpty());assertTrue(svc.batches().isEmpty());assertThrows(IllegalArgumentException::class.java) {svc.confirm(p,emptySet(),Currencies.MAD)};val id=svc.confirm(p,p.unknown,Currencies.MAD);assertEquals(2,h.all().size);assertTrue(java.io.File(ctx.filesDir,"excel-backups/$id.json").exists());assertEquals(2,svc.plan(parsed()).duplicates);assertTrue(svc.plan(parsed()).fresh.isEmpty());assertEquals(1,svc.plan(parsed(true)).fresh.size) }
    @Test fun atomicFailureRestoresAll() { old();val before=h.all();val p=svc.plan(parsed());assertThrows(IllegalStateException::class.java) {svc.confirm(p,p.unknown,Currencies.MAD,1)};assertEquals(before,h.all());assertTrue(svc.batches().isEmpty()) }
    @Test fun undoAfterRestartKeepsPriorAndLaterWork() { val before=old();val p=svc.plan(parsed());val id=svc.confirm(p,p.unknown,Currencies.MAD);val after=old();assertEquals(2,ExcelImportService(h,ctx).undo(id));assertEquals(setOf(before,after),h.all().map {it.id}.toSet());assertTrue(svc.batches().isEmpty()) }
    @Test fun editedImportRowsProtectLaterChanges() { val p=svc.plan(parsed());val id=svc.confirm(p,p.unknown,Currencies.MAD);h.writableDatabase.execSQL("UPDATE transactions SET description='Edited' WHERE id=?",arrayOf(h.all().first().id));val before=h.all();assertThrows(IllegalStateException::class.java) {svc.undo(id)};assertEquals(before,h.all()) }
    @Test fun stalePreviewAndInvalidRowsBlock() { val p=svc.plan(parsed());old();assertThrows(IllegalStateException::class.java) {svc.confirm(p,p.unknown,Currencies.MAD)};val bad=svc.plan(parsed().copy(errors=listOf(RowError(4,"bad date"))));assertThrows(IllegalArgumentException::class.java) {svc.confirm(bad,bad.unknown,Currencies.MAD)};assertEquals(1,h.all().size) }
    @Test fun duplicateMultiplicityPreserved() { val rows=parsed().rows;val p=svc.plan(XlsxParsed(listOf(rows[0],rows[0]),emptyList()));svc.confirm(p,p.unknown,Currencies.MAD);assertEquals(2,h.all().size);assertEquals(2,svc.plan(p.parsed).duplicates) }
    @Test fun backupFailureAndCurrencyMismatchBlockWrites() { val p=svc.plan(parsed());assertThrows(IllegalArgumentException::class.java) {svc.confirm(p,p.unknown,Currencies.get("EUR"))};val dir=java.io.File(ctx.filesDir,"excel-backups");dir.deleteRecursively();dir.writeText("file not directory");try {assertThrows(Exception::class.java) {svc.confirm(p,p.unknown,Currencies.MAD)};assertTrue(h.all().isEmpty());assertTrue(svc.batches().isEmpty())} finally {dir.delete()} }
}
