package com.dailio.core

import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode

/** Money in integer centimes (1 DH = 100 centimes). Never uses floating point. */
@JvmInline
value class Money(val centimes: Long) : Comparable<Money> {
    operator fun plus(o: Money) = Money(Math.addExact(centimes, o.centimes))
    operator fun minus(o: Money) = Money(Math.subtractExact(centimes, o.centimes))
    operator fun unaryMinus() = Money(Math.negateExact(centimes))
    operator fun times(n: Long) = Money(Math.multiplyExact(centimes, n))
    operator fun times(n: Int) = times(n.toLong())
    override fun compareTo(other: Money) = centimes.compareTo(other.centimes)

    val isZero get() = centimes == 0L
    val isNegative get() = centimes < 0L
    val isPositive get() = centimes > 0L

    /** "8200.00" (always two decimals, dot separator). Stable for storage/export. */
    fun toPlainString(): String {
        val abs = BigInteger.valueOf(centimes).abs()
        val qr = abs.divideAndRemainder(BigInteger.valueOf(100))
        val sign = if (centimes < 0) "-" else ""
        return sign + qr[0] + "." + qr[1].toString().padStart(2, '0')
    }

    /** this / total in basis points (1% = 100 bp), rounded half up. Null if total is zero. */
    fun ratioBp(total: Money): Long? {
        if (total.centimes == 0L) return null
        val num = BigDecimal(centimes).multiply(BigDecimal(10000))
        return num.divide(BigDecimal(total.centimes), 0, RoundingMode.HALF_UP).toLong()
    }

    /** Split into [parts] pieces that add up exactly; the first pieces get the extra centimes. */
    fun split(parts: Int): List<Money> {
        require(parts > 0) { "parts must be > 0" }
        val base = centimes / parts
        val rem = (centimes % parts).toInt()
        return List(parts) { i -> Money(base + if (i < Math.abs(rem)) Integer.signum(rem) else 0) }
    }

    override fun toString() = toPlainString()

    companion object {
        val ZERO = Money(0)
        fun ofDh(dh: Long) = Money(Math.multiplyExact(dh, 100L))

        /**
         * Parses "25", "25.5", "25,50", "1 200,5", "25dh", "٢٥" (Arabic-Indic digits).
         * Rounds half up to the centime. Returns null if it is not a plain number.
         */
        fun parseOrNull(text: String): Money? {
            var s = text.trim().lowercase()
            for (u in listOf("dirhams", "dirham", "mad", "dhs", "dh", "د.م", "درهم")) s = s.removeSuffix(u).trim()
            s = s.map { c ->
                when (c) {
                    in '\u0660'..'\u0669' -> '0' + (c - '\u0660')
                    in '\u06F0'..'\u06F9' -> '0' + (c - '\u06F0')
                    '\u066B', '\u060C' -> '.'
                    else -> c
                }
            }.joinToString("")
            s = s.replace(" ", "").replace("\u00A0", "").replace(',', '.')
            if (s.isEmpty() || !Regex("[+-]?\\d*\\.?\\d+|[+-]?\\d+\\.").matches(s)) return null
            // several dots = thousands separators like 1.200.50 are ambiguous: refuse
            if (s.count { it == '.' } > 1) return null
            val bd = BigDecimal(s).setScale(2, RoundingMode.HALF_UP)
            return try { Money(bd.movePointRight(2).longValueExact()) } catch (e: ArithmeticException) { null }
        }

        fun parse(text: String): Money =
            parseOrNull(text) ?: throw IllegalArgumentException("Not a valid amount: '$text'")
    }
}
