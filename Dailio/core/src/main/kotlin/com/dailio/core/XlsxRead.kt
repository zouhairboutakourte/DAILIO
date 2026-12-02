package com.dailio.core

import java.math.BigDecimal
import java.time.LocalDate
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

class XlsxException(message: String): Exception(message)
data class XlsxCell(val text: String, val number: BigDecimal? = null, val isDate: Boolean = false, val foreignCurrency: Boolean = false)
data class XlsxSheet(val name: String, val rows: List<List<XlsxCell?>>, val date1904: Boolean = false)
data class XlsxBook(val sheets: List<XlsxSheet>)

/** Bounded read-only OOXML parser. Never evaluates formulas, opens relationships or makes network requests. */
object XlsxRead {
    /** Safety bounds. Defaults are the shipped values; LARGE is an explicit opt-in for big files (R1.5). */
    data class Limits(val maxBytes: Int = 12*1024*1024, val maxRows: Int = 20000, val maxCols: Int = 200,
                      val maxPartBytes: Int = 4*1024*1024, val maxTotalBytes: Int = 12*1024*1024, val maxEntries: Int = 500) {
        companion object { val LARGE = Limits(24*1024*1024, 60000, 200, 16*1024*1024, 32*1024*1024, 500) }
    }
    private fun Element.elements(tag: String) = getElementsByTagNameNS("*",tag).let { n -> (0 until n.length).map { n.item(it) as Element } }
    private fun xml(b: ByteArray): Element {
        // OOXML is UTF-8. Refuse alternate encodings before XML parsing to make the DTD check reliable.
        if (b.any { it == 0.toByte() }) throw XlsxException("Unsupported XML encoding")
        val s = b.toString(Charsets.UTF_8)
        if (s.contains("<!DOCTYPE",true) || s.contains("<!ENTITY",true)) throw XlsxException("Unsafe XML")
        val f=DocumentBuilderFactory.newInstance(); f.isNamespaceAware=true
        try { f.setFeature("http://xml.org/sax/features/external-general-entities",false); f.setFeature("http://xml.org/sax/features/external-parameter-entities",false) } catch (_:Exception) {}
        val parser=f.newDocumentBuilder()
        parser.setEntityResolver { _,_ -> throw XlsxException("External entity refused") }
        return parser.parse(b.inputStream()).documentElement
    }
    fun read(bytes:ByteArray, limits:Limits=Limits()):XlsxBook {
        try { return readSafe(bytes,limits) } catch(e:XlsxException) { throw e } catch(e:Exception) { throw XlsxException("Invalid or damaged .xlsx") }
    }
    private fun readSafe(bytes:ByteArray,limits:Limits):XlsxBook {
        if (bytes.size>limits.maxBytes || bytes.size<4 || bytes[0]!=80.toByte() || bytes[1]!=75.toByte()) throw XlsxException("Choose a valid .xlsx (12 MB maximum)")
        val parts=mutableMapOf<String,ByteArray>(); var total=0
        ZipInputStream(bytes.inputStream()).use { z ->
            var count=0
            while(true) {
                val e=z.nextEntry?:break; if (++count>limits.maxEntries) throw XlsxException("Too many ZIP entries")
                val wanted=e.name in listOf("xl/workbook.xml","xl/_rels/workbook.xml.rels","xl/styles.xml","xl/sharedStrings.xml") || e.name.matches(Regex("xl/worksheets/[^/]+\\.xml"))
                if(!wanted) continue
                val out=java.io.ByteArrayOutputStream(); val buf=ByteArray(8192)
                while(true) { val n=z.read(buf); if(n<0) break; total+=n; if(out.size()+n>limits.maxPartBytes || total>limits.maxTotalBytes) throw XlsxException("Expanded workbook too large"); out.write(buf,0,n) }
                if(parts.put(e.name,out.toByteArray())!=null) throw XlsxException("Duplicate workbook part")
            }
        }
        val wb=xml(parts["xl/workbook.xml"]?:throw XlsxException("Workbook missing"))
        val date1904=wb.elements("workbookPr").firstOrNull()?.getAttribute("date1904") in listOf("1","true")
        val rels=xml(parts["xl/_rels/workbook.xml.rels"]?:throw XlsxException("Workbook relationships missing")).elements("Relationship").associate { r ->
            if(r.getAttribute("TargetMode")=="External") throw XlsxException("External workbook link refused")
            r.getAttribute("Id") to r.getAttribute("Target")
        }
        val strings=parts["xl/sharedStrings.xml"]?.let { xml(it).elements("si").map { s -> s.elements("t").joinToString("") { t -> t.textContent } } }?:emptyList()
        val styles=parts["xl/styles.xml"]?.let { xml(it) }
        val customFormats=styles?.elements("numFmt")?.associate { it.getAttribute("numFmtId").toIntOrNull() to it.getAttribute("formatCode") }?:emptyMap()
        val xfFormat=styles?.elements("cellXfs")?.firstOrNull()?.elements("xf")?.map { it.getAttribute("numFmtId").toIntOrNull()?:0 }?:emptyList()
        val foreignStyle=xfFormat.map { id -> isForeignCurrencyFormat(id,customFormats[id]) }
        val sheets=wb.elements("sheet").map { meta ->
            val rid=meta.getAttributeNS("http://schemas.openxmlformats.org/officeDocument/2006/relationships","id").ifEmpty { meta.getAttribute("r:id") }
            val target=rels[rid]?:throw XlsxException("Sheet relationship missing")
            val path=if(target.startsWith("/")) target.drop(1) else "xl/$target"
            if(!path.matches(Regex("xl/worksheets/[^/]+\\.xml"))) throw XlsxException("Unsupported sheet path")
            val sheet=xml(parts[path]?:throw XlsxException("Sheet missing")); val rows=mutableMapOf<Int,List<XlsxCell?>>()
            sheet.elements("row").forEachIndexed { index,row ->
                val rn=(row.getAttribute("r").toIntOrNull()?:index+1)-1
                if(rn !in 0 until limits.maxRows) throw XlsxException("Maximum "+limits.maxRows+" rows")
                val cells=mutableMapOf<Int,XlsxCell>(); var auto=0
                row.elements("c").forEach { c ->
                    val ref=c.getAttribute("r"); val letters=ref.takeWhile { it.isLetter() }
                    val col=if(letters.isEmpty()) auto else letters.fold(0) { a,ch -> a*26+(ch.uppercaseChar()-'A'+1) }-1; auto=col+1
                    if(col !in 0 until limits.maxCols) throw XlsxException("Maximum "+limits.maxCols+" columns")
                    val v=c.elements("v").firstOrNull()?.textContent.orEmpty()
                    val cell=when(c.getAttribute("t")) {
                        "s" -> XlsxCell(strings.getOrNull(v.toIntOrNull()?:-1)?:throw XlsxException("Invalid shared string"))
                        "inlineStr" -> XlsxCell(c.elements("t").joinToString("") { it.textContent })
                        "e" -> XlsxCell("#ERROR")
                        "str","d","b" -> XlsxCell(v)
                        else -> XlsxCell(v,v.toBigDecimalOrNull(),foreignCurrency=foreignStyle.getOrNull(c.getAttribute("s").toIntOrNull()?:-1)==true)
                    }
                    if(cell.text.isNotBlank()) cells[col]=cell
                }
                if(cells.isNotEmpty()) rows[rn]=(0..cells.keys.max()).map { cells[it] }
            }
            XlsxSheet(meta.getAttribute("name"),(0..(rows.keys.maxOrNull()?:-1)).map { rows[it]?:emptyList() },date1904)
        }
        if(sheets.isEmpty()) throw XlsxException("Workbook has no sheets")
        return XlsxBook(sheets)
    }
    private val allowedCurrencyText=setOf("mad","dh","dhs","\u062F.\u0645","\u062F.\u0645.")
    /** True when a number format shows a currency other than MAD/DH, so a plain number in that cell may not be dirhams.
     *  Built-in ids 5-8, 42 and 44 are currency formats whose symbol depends on the creator's locale, so they are refused too. */
    fun isForeignCurrencyFormat(numFmtId:Int,code:String?):Boolean {
        if(code==null) return numFmtId in setOf(5,6,7,8,42,44)
        val quoted=mutableListOf<String>(); val rest=StringBuilder(); var i=0
        while(i<code.length) {
            val ch=code[i]
            when {
                ch=='"' -> { val end=code.indexOf('"',i+1).let { if(it<0) code.length else it }; quoted+=code.substring(i+1,end); i=end+1 }
                ch=='[' -> {
                    val end=code.indexOf(']',i+1).let { if(it<0) code.length else it }; val part=code.substring(i+1,end)
                    if(part.startsWith("$")) { val t=part.drop(1).substringBefore('-').trim(); if(t.isNotEmpty() && t.lowercase() !in allowedCurrencyText) return true }
                    i=end+1
                }
                ch=='\\' -> { if(i+1<code.length) rest.append(code[i+1]); i+=2 }
                else -> { rest.append(ch); i++ }
            }
        }
        if(rest.any { Character.getType(it)==Character.CURRENCY_SYMBOL.toInt() }) return true
        return quoted.any { q -> val t=q.trim(); t.any { Character.getType(it)==Character.CURRENCY_SYMBOL.toInt() } || (Regex("[A-Z]{3}").matches(t) && t!="MAD") }
    }
    fun serialToDate(n:BigDecimal,date1904:Boolean):LocalDate? {
        val d=try { n.setScale(0,java.math.RoundingMode.FLOOR).longValueExact() } catch(_:Exception) { return null }
        if(d<0 || d>2958465 || (!date1904 && (d==0L || d==60L))) return null
        return if(date1904) LocalDate.of(1904,1,1).plusDays(d) else if(d<60) LocalDate.of(1899,12,31).plusDays(d) else LocalDate.of(1899,12,30).plusDays(d)
    }
}
