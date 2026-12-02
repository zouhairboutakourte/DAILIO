package com.dailio.app.data

import android.content.Context
import com.dailio.core.*
import java.io.File
import java.time.ZoneId
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

data class ExcelImportPlan(val parsed:XlsxParsed,val fresh:List<FinanceTransaction>,val duplicates:Int,val unknown:Set<String>,val snapshot:List<FinanceTransaction>) {
    val totals:Map<Period,Money> get()=parsed.rows.groupBy { PeriodRule.MonthlyFromDay(27).periodFor(it.date) }.mapValues { (_,r) -> r.fold(Money.ZERO) { a,b -> a+b.amount } }
}
class ExcelImportService(private val helper:FinanceDatabase,private val context:Context,private val zone:ZoneId=ZoneId.systemDefault()) {
    private val ledger=LedgerStore(helper)
    private fun norm(s:String)=s.trim().lowercase(java.util.Locale.ROOT).replace(Regex("\\s+")," ")
    private fun key(r:FinanceTransaction)=listOf(java.time.Instant.ofEpochMilli(r.occurredAt).atZone(zone).toLocalDate(),r.amountMinor,r.type,norm(r.description),norm(r.category)).joinToString("|")
    fun plan(p:XlsxParsed):ExcelImportPlan {
        val old=helper.all();val known=(old.map { it.category }+ledger.categories().map { it.name }).map(::norm).toSet()
        val counts=old.groupingBy(::key).eachCount().toMutableMap();var dup=0
        val fresh=p.rows.map { r -> FinanceTransaction(description=r.description.trim(),amountMinor=r.amount.centimes,type=TransactionType.EXPENSE,category=r.category.trim(),occurredAt=r.date.atTime(12,0).atZone(zone).toInstant().toEpochMilli()) }.filter { r ->
            val k=key(r);val n=counts[k]?:0
            if(n>0) { counts[k]=n-1;dup++;false } else true
        }
        return ExcelImportPlan(p,fresh,dup,fresh.map { it.category }.filter { norm(it) !in known }.toSet(),old)
    }
    /** Exact preview, explicit confirmation and category approval required. MAD-only phase 1, no conversion. */
    fun confirm(p:ExcelImportPlan,approved:Set<String>,currency:Currency,failAfter:Int=-1):String {
        require(currency.code=="MAD") { "This phase imports DH/MAD only. No conversion." }
        require(p.parsed.errors.isEmpty() && p.fresh.isNotEmpty()) { "Fix invalid rows; preview again" }
        require(approved.containsAll(p.unknown)) { "Approve unknown category names first" }
        val db=helper.writableDatabase;val id=UUID.randomUUID().toString()
        db.beginTransaction()
        try {
            check(helper.all()==p.snapshot) { "Data changed; preview again" }
            val backup=BackupService.create(helper,java.time.LocalDateTime.now().toString()).first
            val dir=File(context.filesDir,"excel-backups").apply { check(exists() || mkdirs()) }
            val file=File(dir,"$id.json")
            java.io.FileOutputStream(file).use { it.write(backup.toByteArray(Charsets.UTF_8));it.fd.sync() }
            check(BackupService.verify(file.readText())==BackupService.verify(backup)) { "Backup verification failed" }
            val rows=JSONArray()
            p.fresh.forEachIndexed { i,r -> if(i==failAfter) error("Synthetic failure");rows.put(encode(r.copy(id=helper.insert(r)))) }
            ledger.putSetting("excel.batch.$id",JSONObject().put("rows",rows).put("backup",file.name).toString())
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        return id
    }
    fun batches():List<String> = helper.readableDatabase.rawQuery("SELECT key FROM setting WHERE key LIKE 'excel.batch.%' ORDER BY rowid DESC",null).use { c -> buildList { while(c.moveToNext()) add(c.getString(0).removePrefix("excel.batch.")) } }
    fun undo(id:String):Int {
        val db=helper.writableDatabase;db.beginTransaction()
        try {
            val a=JSONObject(ledger.getSetting("excel.batch.$id")?:error("Unknown import")).getJSONArray("rows")
            val expected=(0 until a.length()).map { decode(a.getJSONObject(it)) };val current=helper.all().associateBy { it.id }
            check(expected.all { current[it.id]==null || current[it.id]==it }) { "Imported rows edited; undo refused to protect later work" }
            var count=0;expected.forEach { count+=helper.delete(it.id) }
            db.delete("setting","key = ?",arrayOf("excel.batch.$id"));db.setTransactionSuccessful();return count
        } finally { db.endTransaction() }
    }
    private fun encode(r:FinanceTransaction)=JSONObject().put("id",r.id).put("description",r.description).put("amount",r.amountMinor).put("type",r.type.name).put("category",r.category).put("at",r.occurredAt)
    private fun decode(j:JSONObject)=FinanceTransaction(j.getLong("id"),j.getString("description"),j.getLong("amount"),TransactionType.valueOf(j.getString("type")),j.getString("category"),j.getLong("at"))
}
