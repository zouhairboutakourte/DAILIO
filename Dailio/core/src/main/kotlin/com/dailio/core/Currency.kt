package com.dailio.core

import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode

/** ISO-4217 style currency. [decimals] is the number of minor-unit digits (JPY 0, MAD 2, KWD 3). */
data class Currency(val code: String, val decimals: Int, val symbol: String) {
    init {
        require(code.length in 3..8 && code.all { it.isLetterOrDigit() }) { "bad currency code" }
        require(decimals in 0..4) { "decimals must be 0..4" }
    }
    val scale: Long get() = BigInteger.TEN.pow(decimals).toLong()
}

object Currencies {
    private fun c(code: String, d: Int, sym: String = code) = Currency(code, d, sym)
    val all: List<Currency> = listOf(
        c("MAD", 2, "DH"), c("USD", 2, "$"), c("EUR", 2, "€"), c("GBP", 2, "£"), c("CHF", 2),
        c("CAD", 2, "CA$"), c("AUD", 2, "A$"), c("AED", 2, "د.إ"), c("SAR", 2, "ر.س"), c("QAR", 2, "ر.ق"),
        c("KWD", 3, "د.ك"), c("BHD", 3, "د.ب"), c("OMR", 3, "ر.ع"), c("JOD", 3, "د.أ"), c("TND", 3, "د.ت"),
        c("DZD", 2, "د.ج"), c("EGP", 2, "ج.م"), c("LYD", 3, "د.ل"), c("IQD", 0, "د.ع"),
        c("MXN", 2, "MX$"), c("ARS", 2, "AR$"), c("COP", 2, "CO$"), c("CLP", 0, "CL$"), c("PEN", 2, "S/"),
        c("BRL", 2, "R$"), c("UYU", 2, "\$U"), c("BOB", 2, "Bs"), c("PYG", 0, "₲"),
        c("TRY", 2, "₺"), c("INR", 2, "₹"), c("PKR", 2, "Rs"), c("CNY", 2, "¥"), c("JPY", 0, "¥"),
        c("KRW", 0, "₩"), c("IDR", 2, "Rp"), c("NGN", 2, "₦"), c("ZAR", 2, "R"), c("XOF", 0, "CFA"),
        c("SEK", 2, "kr"), c("NOK", 2, "kr"), c("DKK", 2, "kr"), c("PLN", 2, "zł"),
    )
    private val byCode = all.associateBy { it.code }
    val MAD: Currency = byCode.getValue("MAD")
    fun find(code: String): Currency? = byCode[code.trim().uppercase()]
    fun get(code: String): Currency = find(code) ?: throw IllegalArgumentException("Unknown currency: $code")
}

/** An amount in the minor units of its [currency]. Never floating point. */
data class Amount(val minor: Long, val currency: Currency) : Comparable<Amount> {
    operator fun plus(o: Amount): Amount { same(o); return Amount(Math.addExact(minor, o.minor), currency) }
    operator fun minus(o: Amount): Amount { same(o); return Amount(Math.subtractExact(minor, o.minor), currency) }
    operator fun unaryMinus() = Amount(Math.negateExact(minor), currency)
    override fun compareTo(other: Amount): Int { same(other); return minor.compareTo(other.minor) }
    private fun same(o: Amount) = require(o.currency.code == currency.code) { "currency mismatch ${currency.code}/${o.currency.code}" }

    /** Stable storage/export text: dot, no grouping, exactly [Currency.decimals] digits. */
    fun toPlainString(): String {
        val abs = BigInteger.valueOf(minor).abs()
        val sign = if (minor < 0) "-" else ""
        if (currency.decimals == 0) return sign + abs
        val qr = abs.divideAndRemainder(BigInteger.valueOf(currency.scale))
        return sign + qr[0] + "." + qr[1].toString().padStart(currency.decimals, '0')
    }
    override fun toString() = "${toPlainString()} ${currency.code}"

    companion object {
        fun zero(c: Currency) = Amount(0, c)
        fun ofMajor(major: Long, c: Currency) = Amount(Math.multiplyExact(major, c.scale), c)
        fun fromMoney(m: Money, c: Currency = Currencies.MAD): Amount {
            require(c.decimals == 2) { "legacy Money is centimes (2 decimals)" }
            return Amount(m.centimes, c)
        }
    }
}

/** Plain-text amount parser, independent of language. Rounds half up to the currency's minor unit. */
object AmountParser {
    private fun normalizeDigits(s: String): String = buildString {
        for (ch in s) append(when (ch) {
            in '\u0660'..'\u0669' -> '0' + (ch - '\u0660')
            in '\u06F0'..'\u06F9' -> '0' + (ch - '\u06F0')
            '\u066B' -> '.'          // Arabic decimal separator
            '\u066C', '\u060C' -> ','  // Arabic thousands separator / comma
            '\u00A0', '\u202F', '\u2009', ' ', '\'', '\u2019' -> ' '
            else -> ch
        })
    }

    /**
     * [decimalHint] is the locale's decimal separator, used only for the ambiguous case "1,234" / "1.234".
     * Returns null when [text] is not a plain number (after removing currency words/symbols).
     */
    fun parseOrNull(text: String, currency: Currency, decimalHint: Char = '.'): Amount? {
        var s = normalizeDigits(text.trim())
        s = s.replace(Regex("[\\p{Sc}]"), " ")
        s = s.replace(Regex("(?i)\\b[a-z]{2,8}\\b\\.?"), " ").replace(Regex("[\\u0621-\\u064A]+\\.?[\\u0621-\\u064A]*\\.?"), " ")
        s = s.trim()
        if (s.isEmpty()) return null
        var sign = 1
        if (s.startsWith("-")) { sign = -1; s = s.substring(1).trim() } else if (s.startsWith("+")) s = s.substring(1).trim()
        s = s.replace(" ", "")
        if (!Regex("[0-9.,]+").matches(s) || s.none { it.isDigit() }) return null
        val lastDot = s.lastIndexOf('.'); val lastComma = s.lastIndexOf(',')
        val dec: Char? = when {
            lastDot >= 0 && lastComma >= 0 -> if (lastDot > lastComma) '.' else ','
            lastDot >= 0 || lastComma >= 0 -> {
                val sep = if (lastDot >= 0) '.' else ','
                val count = s.count { it == sep }
                val tail = s.length - 1 - s.lastIndexOf(sep)
                when {
                    count > 1 -> null                       // 1.234.567 : grouping only
                    tail == 3 && currency.decimals != 3 && sep != decimalHint -> null  // 1,234 in a '.' locale
                    else -> sep
                }
            }
            else -> null
        }
        if (dec != null && s.count { it == dec } > 1) return null
        val clean = if (dec == null) s.replace(".", "").replace(",", "") else {
            val i = s.lastIndexOf(dec)
            val intPart = s.substring(0, i).replace(".", "").replace(",", "")
            val frac = s.substring(i + 1)
            if (frac.isEmpty() && intPart.isEmpty()) return null
            (if (intPart.isEmpty()) "0" else intPart) + "." + frac
        }
        if (clean.count { it == '.' } > 1) return null
        val bd = try { BigDecimal(clean) } catch (e: NumberFormatException) { return null }
        val scaled = bd.multiply(BigDecimal(sign)).setScale(currency.decimals, RoundingMode.HALF_UP).movePointRight(currency.decimals)
        return try { Amount(scaled.longValueExact(), currency) } catch (e: ArithmeticException) { null }
    }
}
