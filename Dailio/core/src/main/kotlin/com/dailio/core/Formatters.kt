package com.dailio.core

import java.math.BigInteger
import java.time.LocalDate

enum class DigitScript { LATIN, ARABIC_INDIC }
enum class SymbolPlacement { BEFORE, AFTER }
enum class DateOrder { DMY, MDY, YMD }

/** How numbers, money and dates look for one region. Independent of the UI language (user can mix). */
data class NumberStyle(
    val decimalSep: Char = '.',
    val groupSep: Char? = ',',
    val digits: DigitScript = DigitScript.LATIN,
    val symbol: SymbolPlacement = SymbolPlacement.BEFORE,
    val spaceBeforeSymbol: Boolean = false,
    val dateOrder: DateOrder = DateOrder.MDY,
    val dateSep: Char = '/',
)

object Formatters {
    /** Built-in regional styles, keyed by language tag. A user can still override each field. */
    val STYLES: Map<String, NumberStyle> = mapOf(
        "en" to NumberStyle('.', ',', DigitScript.LATIN, SymbolPlacement.BEFORE, false, DateOrder.MDY, '/'),
        "en-GB" to NumberStyle('.', ',', DigitScript.LATIN, SymbolPlacement.BEFORE, false, DateOrder.DMY, '/'),
        "fr" to NumberStyle(',', '\u202F', DigitScript.LATIN, SymbolPlacement.AFTER, true, DateOrder.DMY, '/'),
        "es" to NumberStyle(',', '.', DigitScript.LATIN, SymbolPlacement.AFTER, true, DateOrder.DMY, '/'),
        "es-MX" to NumberStyle('.', ',', DigitScript.LATIN, SymbolPlacement.BEFORE, false, DateOrder.DMY, '/'),
        "ar" to NumberStyle('.', ',', DigitScript.LATIN, SymbolPlacement.AFTER, true, DateOrder.DMY, '/'),
        "ar-Indic" to NumberStyle('\u066B', '\u066C', DigitScript.ARABIC_INDIC, SymbolPlacement.AFTER, true, DateOrder.DMY, '/'),
        "ary" to NumberStyle(',', ' ', DigitScript.LATIN, SymbolPlacement.AFTER, true, DateOrder.DMY, '/'),
        "ary-Latn" to NumberStyle(',', ' ', DigitScript.LATIN, SymbolPlacement.AFTER, true, DateOrder.DMY, '/'),
    )
    fun styleFor(tag: String): NumberStyle = STYLES[tag] ?: STYLES[tag.substringBefore('-')] ?: STYLES.getValue("en")

    private fun script(s: String, d: DigitScript): String =
        if (d == DigitScript.LATIN) s else s.map { if (it in '0'..'9') '\u0660' + (it - '0') else it }.joinToString("")

    private fun group(intDigits: String, sep: Char?): String {
        if (sep == null || intDigits.length <= 3) return intDigits
        val sb = StringBuilder()
        intDigits.reversed().forEachIndexed { i, ch -> if (i > 0 && i % 3 == 0) sb.append(sep); sb.append(ch) }
        return sb.reverse().toString()
    }

    /** "1 234,50" style number for [a] without symbol. Minus sign is always ASCII '-' (safe in RTL via LRM). */
    fun number(a: Amount, st: NumberStyle): String {
        val abs = BigInteger.valueOf(a.minor).abs()
        val dec = a.currency.decimals
        val ip: String; val fp: String
        if (dec == 0) { ip = abs.toString(); fp = "" } else {
            val qr = abs.divideAndRemainder(BigInteger.valueOf(a.currency.scale))
            ip = qr[0].toString(); fp = qr[1].toString().padStart(dec, '0')
        }
        val body = group(ip, st.groupSep) + (if (dec > 0) st.decimalSep + fp else "")
        return (if (a.minor < 0) "-" else "") + script(body, st.digits)
    }

    /** Money with symbol, e.g. "1 234,50 DH", "$1,234.50", "‏١٬٢٣٤٫٥٠ د.إ". */
    fun money(a: Amount, st: NumberStyle, useCode: Boolean = false): String {
        val sym = if (useCode) a.currency.code else a.currency.symbol
        val n = number(a, st)
        val gap = if (st.spaceBeforeSymbol || useCode) "\u00A0" else ""
        return if (st.symbol == SymbolPlacement.BEFORE) sym + gap + n else n + gap + sym
    }

    fun percent(bp: Long, st: NumberStyle): String {
        val whole = bp / 100; val frac = Math.abs(bp % 100)
        val body = if (frac == 0L) "$whole" else "$whole${st.decimalSep}${frac.toString().padStart(2, '0').trimEnd('0')}"
        return script(body, st.digits) + (if (st.symbol == SymbolPlacement.AFTER && st.spaceBeforeSymbol) "\u00A0%" else "%")
    }

    fun date(d: LocalDate, st: NumberStyle): String {
        val dd = d.dayOfMonth.toString().padStart(2, '0'); val mm = d.monthValue.toString().padStart(2, '0'); val yy = d.year.toString()
        val parts = when (st.dateOrder) { DateOrder.DMY -> listOf(dd, mm, yy); DateOrder.MDY -> listOf(mm, dd, yy); DateOrder.YMD -> listOf(yy, mm, dd) }
        return script(parts.joinToString(st.dateSep.toString()), st.digits)
    }
}
