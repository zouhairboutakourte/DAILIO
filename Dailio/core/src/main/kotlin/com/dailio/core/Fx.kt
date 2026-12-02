package com.dailio.core

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.time.LocalDate

/** A rate the user typed by hand: 1 [from] = [rate] [to]. Offline only, no network. */
data class FxRate(val from: String, val to: String, val rate: BigDecimal, val asOf: LocalDate) {
    init { require(rate.signum() > 0) { "rate must be > 0" }; require(from != to) { "same currency" } }
}

/** What was converted, kept forever so the original amount is never lost and nothing changes retroactively. */
data class Conversion(val original: Amount, val converted: Amount, val rate: BigDecimal, val inverse: Boolean, val asOf: LocalDate)

class FxBook(rates: List<FxRate> = emptyList()) {
    private val list = rates.toList()
    fun with(r: FxRate) = FxBook(list + r)
    fun all(): List<FxRate> = list

    /** Latest user rate on or before [on] for the pair (direct, else inverse). Null when the user never typed one. */
    fun find(from: String, to: String, on: LocalDate): Pair<FxRate, Boolean>? {
        val ok = list.filter { !it.asOf.isAfter(on) }
        val direct = ok.filter { it.from == from && it.to == to }.maxByOrNull { it.asOf }
        val inv = ok.filter { it.from == to && it.to == from }.maxByOrNull { it.asOf }
        return when {
            direct != null && (inv == null || !inv.asOf.isAfter(direct.asOf)) -> direct to false
            inv != null -> inv to true
            else -> null
        }
    }

    /** Converts with the user's own rate. Returns null if no rate exists (the app then asks the user, never guesses). */
    fun convert(a: Amount, to: Currency, on: LocalDate): Conversion? {
        if (a.currency.code == to.code) return Conversion(a, a, BigDecimal.ONE, false, on)
        val (r, inv) = find(a.currency.code, to.code, on) ?: return null
        val effective = if (inv) BigDecimal.ONE.divide(r.rate, MathContext(20, RoundingMode.HALF_UP)) else r.rate
        val major = BigDecimal(a.minor).movePointLeft(a.currency.decimals).multiply(effective)
        val minor = major.setScale(to.decimals, RoundingMode.HALF_UP).movePointRight(to.decimals).longValueExact()
        return Conversion(a, Amount(minor, to), r.rate, inv, r.asOf)
    }
}
