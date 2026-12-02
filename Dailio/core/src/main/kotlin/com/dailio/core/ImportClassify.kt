package com.dailio.core

import java.math.BigDecimal

/** Confidence states (design note section 4). AMBIGUOUS and UNKNOWN never auto-import. REJECTED never counts. */
enum class ImportState { CONFIRMED, SUGGESTED, AMBIGUOUS, UNKNOWN, REJECTED }

object ImportClassify {
    const val HEADER_MAX = 50
    const val VALUES_MAX = 30
    const val SHEET_HINT = 10
    const val FORMULA_CTX = 10

    fun stateFor(score: Int): ImportState = when {
        score >= 85 -> ImportState.CONFIRMED
        score >= 60 -> ImportState.SUGGESTED
        score >= 40 -> ImportState.AMBIGUOUS
        else -> ImportState.UNKNOWN
    }

    /** 50 = exact alias match, 30 = prefix/contains match, 0 = none. */
    fun headerScore(header: String, aliases: List<String>): Int {
        val h = ImportNormalize.alias(header)
        if (h.isEmpty()) return 0
        if (aliases.any { it == h }) return 50
        if (aliases.any { ImportNormalize.matches(h, it) || (h.length >= 4 && it.startsWith(h)) || (it.length >= 4 && h.startsWith(it)) }) return 30
        return 0
    }

    /** Share of non-empty sampled cells that parse, scaled to [max]. */
    fun valueScore(parsed: Int, total: Int, max: Int = VALUES_MAX): Int =
        if (total == 0) 0 else (parsed.toLong() * max / total).toInt()

    fun sheetHintScore(sheetName: String, hints: List<String>): Int {
        val s = ImportNormalize.alias(sheetName)
        if (s.length < 3) return 0
        return if (hints.any { it.length >= 3 && (s.contains(it) || it.contains(s)) }) SHEET_HINT else 0
    }

    /** Consistent cached values (numbers where amounts live) add up to 10. */
    fun formulaContextScore(consistent: Boolean) = if (consistent) FORMULA_CTX else 0

    /** Kind from a kind column value, or description/category keywords. Null = unknown, never guessed. */
    fun kindFor(profile: ImportProfile, kindText: String, description: String, category: String): TxKind? {
        val n = profile.norm
        val texts = listOf(kindText, description, category).map { ImportNormalize.alias(it) }.filter { it.isNotEmpty() }
        for (t in texts) for ((kind, kws) in n.kind)
            if (kws.any { kw -> ImportNormalize.matches(t, kw) }) return kind
        return null
    }

    /** Keyword-based structural rejection (subtotal, total, opening balance, carry-forward). */
    fun isRejectLabel(profile: ImportProfile, label: String): Boolean {
        val n = profile.norm
        val t = ImportNormalize.alias(label)
        if (t.isEmpty()) return false
        return n.reject.any { kw -> ImportNormalize.matches(t, kw) }
    }

    /**
     * Running-sum detection: a row whose amount equals the sum of previous amounts (within 1 minor unit)
     * is a subtotal and is rejected. Checked per contiguous block (a blank or rejected row resets the sum).
     */
    fun runningSumReject(amounts: List<BigDecimal?>, index: Int, running: BigDecimal): Boolean {
        val a = amounts[index] ?: return false
        return running.signum() != 0 && a.subtract(running).abs() <= BigDecimal("0.01")
    }

    /** A row with an amount but neither date nor description carries no evidence: reject it. */
    fun isEvidenceLess(amount: BigDecimal?, date: Any?, description: String): Boolean =
        amount != null && date == null && description.isBlank()
}
