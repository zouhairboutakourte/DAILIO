package com.dailio.core

import java.io.ByteArrayOutputStream
import java.math.BigDecimal
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Minimal, dependency-free .xlsx writer (SpreadsheetML in a zip). Text, numbers, dates, formulas with cached values, styles, column widths, RTL sheets and charts. */
enum class XStyle(val id: Int) { DEFAULT(0), HEADER(1), TITLE(2), MONEY(3), DATE(4), PERCENT(5), INT(6), MONEY_BOLD(7), BOLD(8), NOTE(9) }

sealed class XCell { abstract val style: XStyle }
data class XText(val text: String, override val style: XStyle = XStyle.DEFAULT) : XCell()
/** [value] is an exact decimal string such as "12.345". */
data class XNum(val value: String, override val style: XStyle = XStyle.DEFAULT, val formula: String? = null) : XCell()
data class XDate(val date: LocalDate, override val style: XStyle = XStyle.DATE) : XCell()
object XEmpty : XCell() { override val style = XStyle.DEFAULT }

enum class ChartKind { PIE, COLUMN }
/** Ranges are written as sheet-qualified A1 references, e.g. "'Categories'!$A$2:$A$7". */
data class XChart(val kind: ChartKind, val title: String, val categories: String, val values: String, val seriesName: String,
                  val fromCol: Int, val fromRow: Int, val toCol: Int, val toRow: Int)
data class XSheet(val name: String, val rows: List<List<XCell>>, val widths: List<Int> = emptyList(), val rtl: Boolean = false, val charts: List<XChart> = emptyList(), val freezeHeaderRow: Int? = null)

class XlsxStyles(val moneyFormat: String, val dateFormat: String)

object XlsxWriter {
    private fun esc(s: String): String {
        val b = StringBuilder()
        for (ch in s) when {
            ch == '&' -> b.append("&amp;"); ch == '<' -> b.append("&lt;"); ch == '>' -> b.append("&gt;"); ch == '"' -> b.append("&quot;")
            ch.code < 32 && ch != '\n' && ch != '\t' -> {}   // illegal in XML 1.0
            else -> b.append(ch)
        }
        return b.toString()
    }
    fun colName(i: Int): String { var n = i; val s = StringBuilder(); do { s.insert(0, 'A' + n % 26); n = n / 26 - 1 } while (n >= 0); return s.toString() }
    private val EPOCH = LocalDate.of(1899, 12, 30)
    fun serial(d: LocalDate): Long = ChronoUnit.DAYS.between(EPOCH, d)
    /** Sheet names: max 31 chars, none of []:*?/\ , unique. */
    fun safeSheetName(s: String): String = s.replace(Regex("[\\[\\]:*?/\\\\]"), " ").trim().take(31).ifEmpty { "Sheet" }

    fun write(sheets: List<XSheet>, styles: XlsxStyles): ByteArray {
        require(sheets.isNotEmpty()) { "no sheets" }
        val names = sheets.map { it.name }
        require(names.all { it == safeSheetName(it) } && names.map { it.lowercase() }.toSet().size == names.size) { "bad or duplicate sheet names" }
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            fun put(name: String, xml: String) { z.putNextEntry(ZipEntry(name)); z.write(("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n" + xml).toByteArray(Charsets.UTF_8)); z.closeEntry() }
            var chartNo = 0
            val drawingOf = HashMap<Int, Int>()   // sheet index -> drawing number
            sheets.forEachIndexed { i, s -> if (s.charts.isNotEmpty()) drawingOf[i] = drawingOf.size + 1 }
            val ct = StringBuilder("<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/><Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>")
            sheets.forEachIndexed { i, _ -> ct.append("<Override PartName=\"/xl/worksheets/sheet${i + 1}.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>") }
            drawingOf.values.forEach { ct.append("<Override PartName=\"/xl/drawings/drawing$it.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.drawing+xml\"/>") }
            val totalCharts = sheets.sumOf { it.charts.size }
            for (c in 1..totalCharts) ct.append("<Override PartName=\"/xl/charts/chart$c.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.drawingml.chart+xml\"/>")
            ct.append("</Types>")
            put("[Content_Types].xml", ct.toString())
            put("_rels/.rels", "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>")
            put("xl/workbook.xml", "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"><sheets>" +
                sheets.mapIndexed { i, s -> "<sheet name=\"${esc(s.name)}\" sheetId=\"${i + 1}\" r:id=\"rId${i + 1}\"/>" }.joinToString("") + "</sheets></workbook>")
            put("xl/_rels/workbook.xml.rels", "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
                sheets.mapIndexed { i, _ -> "<Relationship Id=\"rId${i + 1}\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet${i + 1}.xml\"/>" }.joinToString("") +
                "<Relationship Id=\"rId${sheets.size + 1}\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/></Relationships>")
            put("xl/styles.xml", stylesXml(styles))
            sheets.forEachIndexed { i, s ->
                put("xl/worksheets/sheet${i + 1}.xml", sheetXml(s, drawingOf[i] != null))
                val dn = drawingOf[i]
                if (dn != null) {
                    put("xl/worksheets/_rels/sheet${i + 1}.xml.rels", "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/drawing\" Target=\"../drawings/drawing$dn.xml\"/></Relationships>")
                    val first = chartNo + 1
                    put("xl/drawings/drawing$dn.xml", drawingXml(s.charts))
                    put("xl/drawings/_rels/drawing$dn.xml.rels", "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
                        s.charts.indices.joinToString("") { k -> "<Relationship Id=\"rId${k + 1}\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/chart\" Target=\"../charts/chart${first + k}.xml\"/>" } + "</Relationships>")
                    s.charts.forEach { c -> chartNo++; put("xl/charts/chart$chartNo.xml", chartXml(c, s.rtl)) }
                }
            }
        }
        return out.toByteArray()
    }

    private fun stylesXml(st: XlsxStyles): String =
        "<styleSheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">" +
        "<numFmts count=\"3\"><numFmt numFmtId=\"164\" formatCode=\"${esc(st.moneyFormat)}\"/><numFmt numFmtId=\"165\" formatCode=\"${esc(st.dateFormat)}\"/><numFmt numFmtId=\"166\" formatCode=\"0.0%\"/></numFmts>" +
        "<fonts count=\"4\"><font><sz val=\"11\"/><name val=\"Calibri\"/></font><font><b/><sz val=\"11\"/><color rgb=\"FFFFFFFF\"/><name val=\"Calibri\"/></font><font><b/><sz val=\"16\"/><color rgb=\"FF0B3C5D\"/><name val=\"Calibri\"/></font><font><b/><sz val=\"11\"/><name val=\"Calibri\"/></font></fonts>" +
        "<fills count=\"3\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill><fill><patternFill patternType=\"solid\"><fgColor rgb=\"FF0B3C5D\"/><bgColor indexed=\"64\"/></patternFill></fill></fills>" +
        "<borders count=\"1\"><border><left/><right/><top/><bottom/><diagonal/></border></borders>" +
        "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>" +
        "<cellXfs count=\"10\">" +
        "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/>" +
        "<xf numFmtId=\"0\" fontId=\"1\" fillId=\"2\" borderId=\"0\" xfId=\"0\" applyFont=\"1\" applyFill=\"1\" applyAlignment=\"1\"><alignment horizontal=\"center\" vertical=\"center\" wrapText=\"1\"/></xf>" +
        "<xf numFmtId=\"0\" fontId=\"2\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyFont=\"1\"/>" +
        "<xf numFmtId=\"164\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/>" +
        "<xf numFmtId=\"165\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/>" +
        "<xf numFmtId=\"166\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/>" +
        "<xf numFmtId=\"1\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/>" +
        "<xf numFmtId=\"164\" fontId=\"3\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\" applyFont=\"1\"/>" +
        "<xf numFmtId=\"0\" fontId=\"3\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyFont=\"1\"/>" +
        "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyAlignment=\"1\"><alignment wrapText=\"1\" vertical=\"top\"/></xf>" +
        "</cellXfs><cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles></styleSheet>"

    private fun sheetXml(s: XSheet, hasDrawing: Boolean): String {
        val b = StringBuilder("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">")
        b.append("<sheetViews><sheetView workbookViewId=\"0\"${if (s.rtl) " rightToLeft=\"1\"" else ""}>")
        s.freezeHeaderRow?.let { r -> b.append("<pane ySplit=\"$r\" topLeftCell=\"A${r + 1}\" activePane=\"bottomLeft\" state=\"frozen\"/>") }
        b.append("</sheetView></sheetViews><sheetFormatPr defaultRowHeight=\"15\"/>")
        if (s.widths.isNotEmpty()) b.append("<cols>" + s.widths.mapIndexed { i, w -> "<col min=\"${i + 1}\" max=\"${i + 1}\" width=\"$w\" customWidth=\"1\"/>" }.joinToString("") + "</cols>")
        b.append("<sheetData>")
        s.rows.forEachIndexed { r, row ->
            b.append("<row r=\"${r + 1}\">")
            row.forEachIndexed { c, cell ->
                val ref = colName(c) + (r + 1); val st = cell.style.id
                when (cell) {
                    is XEmpty -> {}
                    is XText -> b.append("<c r=\"$ref\" s=\"$st\" t=\"inlineStr\"><is><t xml:space=\"preserve\">${esc(cell.text)}</t></is></c>")
                    is XNum -> {
                        require(BigDecimal(cell.value).toString().isNotEmpty())
                        b.append("<c r=\"$ref\" s=\"$st\">${cell.formula?.let { "<f>${esc(it)}</f>" } ?: ""}<v>${cell.value}</v></c>")
                    }
                    is XDate -> b.append("<c r=\"$ref\" s=\"$st\"><v>${serial(cell.date)}</v></c>")
                }
            }
            b.append("</row>")
        }
        b.append("</sheetData>")
        if (hasDrawing) b.append("<drawing r:id=\"rId1\"/>")
        b.append("</worksheet>")
        return b.toString()
    }

    private fun drawingXml(charts: List<XChart>): String =
        "<xdr:wsDr xmlns:xdr=\"http://schemas.openxmlformats.org/drawingml/2006/spreadsheetDrawing\" xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\" xmlns:c=\"http://schemas.openxmlformats.org/drawingml/2006/chart\">" +
        charts.mapIndexed { k, c ->
            "<xdr:twoCellAnchor><xdr:from><xdr:col>${c.fromCol}</xdr:col><xdr:colOff>0</xdr:colOff><xdr:row>${c.fromRow}</xdr:row><xdr:rowOff>0</xdr:rowOff></xdr:from>" +
            "<xdr:to><xdr:col>${c.toCol}</xdr:col><xdr:colOff>0</xdr:colOff><xdr:row>${c.toRow}</xdr:row><xdr:rowOff>0</xdr:rowOff></xdr:to>" +
            "<xdr:graphicFrame macro=\"\"><xdr:nvGraphicFramePr><xdr:cNvPr id=\"${k + 2}\" name=\"Chart ${k + 1}\"/><xdr:cNvGraphicFramePr/></xdr:nvGraphicFramePr>" +
            "<xdr:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"0\" cy=\"0\"/></xdr:xfrm><a:graphic><a:graphicData uri=\"http://schemas.openxmlformats.org/drawingml/2006/chart\"><c:chart r:id=\"rId${k + 1}\"/></a:graphicData></a:graphic></xdr:graphicFrame><xdr:clientData/></xdr:twoCellAnchor>"
        }.joinToString("") + "</xdr:wsDr>"

    private fun chartXml(c: XChart, rtl: Boolean): String {
        val ser = "<c:ser><c:idx val=\"0\"/><c:order val=\"0\"/><c:tx><c:v>${esc(c.seriesName)}</c:v></c:tx>" +
            (if (c.kind == ChartKind.COLUMN) "<c:spPr><a:solidFill><a:srgbClr val=\"0B3C5D\"/></a:solidFill></c:spPr><c:invertIfNegative val=\"0\"/>" else "") +
            "<c:cat><c:strRef><c:f>${esc(c.categories)}</c:f></c:strRef></c:cat><c:val><c:numRef><c:f>${esc(c.values)}</c:f></c:numRef></c:val></c:ser>"
        val plot = when (c.kind) {
            ChartKind.PIE -> "<c:pieChart><c:varyColors val=\"1\"/>$ser<c:firstSliceAng val=\"0\"/></c:pieChart>"
            ChartKind.COLUMN -> "<c:barChart><c:barDir val=\"col\"/><c:grouping val=\"clustered\"/><c:varyColors val=\"0\"/>$ser<c:gapWidth val=\"80\"/><c:axId val=\"111\"/><c:axId val=\"222\"/></c:barChart>" +
                "<c:catAx><c:axId val=\"111\"/><c:scaling><c:orientation val=\"${if (rtl) "maxMin" else "minMax"}\"/></c:scaling><c:delete val=\"0\"/><c:axPos val=\"b\"/><c:crossAx val=\"222\"/></c:catAx>" +
                "<c:valAx><c:axId val=\"222\"/><c:scaling><c:orientation val=\"minMax\"/></c:scaling><c:delete val=\"0\"/><c:axPos val=\"l\"/><c:majorGridlines/><c:crossAx val=\"111\"/></c:valAx>"
        }
        return "<c:chartSpace xmlns:c=\"http://schemas.openxmlformats.org/drawingml/2006/chart\" xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"><c:roundedCorners val=\"0\"/><c:chart>" +
            "<c:title><c:tx><c:rich><a:bodyPr/><a:p><a:r><a:t>${esc(c.title)}</a:t></a:r></a:p></c:rich></c:tx><c:overlay val=\"0\"/></c:title><c:autoTitleDeleted val=\"0\"/>" +
            "<c:plotArea><c:layout/>$plot</c:plotArea><c:legend><c:legendPos val=\"b\"/><c:overlay val=\"0\"/></c:legend><c:plotVisOnly val=\"1\"/></c:chart></c:chartSpace>"
    }
}
