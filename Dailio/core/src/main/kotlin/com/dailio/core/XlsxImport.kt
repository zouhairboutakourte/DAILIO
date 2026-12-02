package com.dailio.core

import java.text.Normalizer
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale

data class XlsxColumns(val date:Int,val amount:Int,val category:Int?=null,val description:Int?=null)
data class XlsxCandidate(val sheet:String,val headerRow:Int,val headers:List<String>,val columns:XlsxColumns)
data class XlsxImportRow(val line:Int,val date:LocalDate,val amount:Money,val category:String,val description:String)
data class XlsxParsed(val rows:List<XlsxImportRow>,val errors:List<RowError>)
object XlsxImport {
    const val FOREIGN_CURRENCY="foreign currency"
    private fun norm(s:String)=Normalizer.normalize(s.lowercase(java.util.Locale.ROOT),Normalizer.Form.NFD).replace(Regex("\\p{M}+"),"").replace(Regex("\\([^)]*\\)"),"").trim()
    fun columnsFor(h:List<String>):XlsxColumns? {
        fun find(vararg names:String)=h.indexOfFirst { norm(it) in names.map(::norm) }.takeIf { it>=0 }
        return XlsxColumns(find("Date","Fecha","التاريخ","تاريخ","Tarikh")?:return null,find("Montant","Amount","Importe","Monto","المبلغ","مبلغ","Taman","Flous")?:return null,
            find("Catégorie","Category","Categoría","الفئة","فئة","Sinf"),find("Description","Libellé","Note","Descripción","الوصف","وصف","Wasf"))
    }
    fun candidates(b:XlsxBook)=b.sheets.mapNotNull { s -> s.rows.take(15).mapIndexedNotNull { i,r -> val h=r.map { it?.text.orEmpty() }; columnsFor(h)?.let { XlsxCandidate(s.name,i,h,it) } }.firstOrNull() }
    private fun digits(s:String)=s.map { c -> when(c) { in '٠'..'٩' -> '0'+(c-'٠'); in '۰'..'۹' -> '0'+(c-'۰'); else -> c } }.joinToString("")
    private val MONTH_YEAR_LOCALES=listOf(Locale.ENGLISH,Locale.FRENCH,Locale("es"),Locale("ar"))
    private val MONTH_YEAR_PATTERN=Regex("""\p{L}+\.?[ \-/][0-9]{4}""")
    /** Month+year text with no day ("Oct 2026", "octobre 2026") counts as day 01 of that month. */
    private fun monthYear(t:String):LocalDate? {
        if(!MONTH_YEAR_PATTERN.matches(t)) return null
        for(locale in MONTH_YEAR_LOCALES) for(fmt in listOf("MMM uuuu","MMMM uuuu"))
            runCatching { return YearMonth.parse(t,DateTimeFormatter.ofPattern(fmt,locale).withResolverStyle(ResolverStyle.STRICT)).atDay(1) }
        return null
    }
    private fun date(c:XlsxCell?,flag:Boolean):LocalDate? {
        if(c==null) return null
        val t=digits(c.text.trim())
        val d=if(c.number!=null) XlsxRead.serialToDate(c.number,flag) else {
            listOf("uuuu-M-d","d/M/uuuu","d-M-uuuu","d.M.uuuu").firstNotNullOfOrNull { fmt -> runCatching { LocalDate.parse(t,DateTimeFormatter.ofPattern(fmt).withResolverStyle(ResolverStyle.STRICT)) }.getOrNull() }
                ?: monthYear(t)
        }
        return d?.takeIf { it.year in 2000..2100 }
    }
    fun parse(s:XlsxSheet,header:Int,c:XlsxColumns,currency:Currency):XlsxParsed {
        val good=mutableListOf<XlsxImportRow>(); val bad=mutableListOf<RowError>()
        s.rows.drop(header+1).forEachIndexed { i,r ->
            fun text(col:Int?)=col?.let { r.getOrNull(it)?.text?.trim() }.orEmpty()
            if(listOf(c.date,c.amount,c.category,c.description).all { text(it).isEmpty() }) return@forEachIndexed
            val d=date(r.getOrNull(c.date),s.date1904)
            val raw=digits(text(c.amount)).replace(Regex("(?i)\\s*(MAD|DHS|DH)$"),"")
            val amt=if(raw.any { it.isLetter() }) null else AmountParser.parseOrNull(raw,currency,'.')
            val cat=text(c.category);val desc=text(c.description)
            val foreign=text(c.amount).any { ch -> Character.getType(ch)==Character.CURRENCY_SYMBOL.toInt() } || r.getOrNull(c.amount)?.foreignCurrency==true
            val error=when { d==null -> "bad date"; foreign -> FOREIGN_CURRENCY; amt==null || amt.minor<=0 -> "bad amount"; cat.length>300 || desc.length>300 -> "text too long"; else -> null }
            if(error!=null) bad+=RowError(header+i+2,error)
            else good+=XlsxImportRow(header+i+2,d!!,Money(amt!!.minor),cat.ifEmpty { "Excel" },desc.ifEmpty { cat.ifEmpty { "Excel" } })
        }
        return XlsxParsed(good,bad)
    }
}
