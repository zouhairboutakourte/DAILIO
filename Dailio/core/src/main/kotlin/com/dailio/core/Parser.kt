package com.dailio.core

import java.text.Normalizer
import java.time.LocalDate

sealed class ParseResult {
    /** Always a draft: the app shows it and the user confirms before anything is saved. */
    data class Draft(
        val amount: Money, val kind: TxKind, val categoryId: String?, val description: String,
        val date: LocalDate, val ambiguous: List<String> = emptyList(),
    ) : ParseResult() { val requiresConfirmation: Boolean get() = true }
    /** Not enough information: the app asks the user. [missing] is "amount" or "multiple_amounts". */
    data class NeedsInfo(val missing: String) : ParseResult()
}

/** Offline rule-based parser: "25dh 9hiwa", "150 essence", "300dh wife", "100 dh carnet", Arabic, Arabizi, French. */
object LocalParser {
    private val digits = "0-9\u0660-\u0669\u06F0-\u06F9"
    private val cur = "(?:dhs|dh|mad|dirhams?|درهم|د\\.م)"
    private val amountRe = Regex("(?<![\\p{L}$digits.,])([$digits]+(?:[.,\u066B][$digits]+)?)(?:\\s*$cur)?(?![\\p{L}$digits])", RegexOption.IGNORE_CASE)

    private fun fold(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}"), "")

    private val categoryWords: Map<String, List<String>> = mapOf(
        "alimentation" to "9hiwa 9ahwa qahwa cafe coffee khobz 5obz makla courses marjane carrefour legumes viande pain boulangerie restaurant resto ftour ghda 3cha قهوة خبز أكل اكل ماكلة".split(" "),
        "transports" to "essence gasoil carburant transport taxi tram bus train parking autoroute peage uber بنزين طاكسي نقل ترامواي".split(" "),
        "logement" to "loyer kira kera rent syndic كراء".split(" "),
        "factures" to "facture lydec redal amendis iam inwi internet wifi eau electricite telephone recharge فاتورة ماء كهرباء".split(" "),
        "sante" to "pharmacie medecin docteur dawa doctor clinique صيدلية دواء طبيب".split(" "),
        "loisirs" to "cinema sortie jeux netflix loisir game ترفيه".split(" "),
        "famille" to "wife zawja mra famille oummi walida abba زوجتي مراتي عائلة ماما".split(" "),
    )
    private val savingWords = "daret epargne saving tawfir دارت توفير".split(" ").toSet()
    private val creditWords = "carnet credit كارني".split(" ").toSet()
    private val incomeWords = "salaire salary rateb ratib prime bonus dkhel recu راتب دخل".split(" ").toSet()
    private val yesterdayWords = "hier yesterday lbare7 lbar7 البارح".split(" ").toSet()

    /**
     * Currency-aware entry point. With [currency] null the legacy MAD behavior is used unchanged.
     * With a currency, the number is read with that currency's decimals and the locale's [decimalHint]; amounts stay in minor units.
     */
    fun parse(input: String, today: LocalDate, currency: Currency?, decimalHint: Char = '.'): ParseResult {
        if (currency == null) return parse(input, today)
        val text = input.trim()
        val codes = Currencies.all.joinToString("|") { Regex.escape(it.code.lowercase()) }
        val re = Regex("(?<![\\p{L}$digits.,])([$digits]+(?:[.,\u066B\u066C][$digits]+)*)(?:\\s*(?:$codes|dhs|dh|dirhams?|درهم|د\\.م|\\p{Sc}))?(?![\\p{L}$digits])", RegexOption.IGNORE_CASE)
        val matches = re.findAll(text).toList()
        if (matches.isEmpty()) return ParseResult.NeedsInfo("amount")
        if (matches.size > 1) return ParseResult.NeedsInfo("multiple_amounts")
        val a = AmountParser.parseOrNull(matches[0].groupValues[1], currency, decimalHint) ?: return ParseResult.NeedsInfo("amount")
        if (a.minor <= 0L) return ParseResult.NeedsInfo("amount")
        // Re-run the classic rules on the text with the amount replaced by a neutral number, then swap in the exact amount.
        val neutral = text.substring(0, matches[0].range.first) + " 1 " + text.substring(matches[0].range.last + 1)
        return when (val r = parse(neutral, today)) {
            is ParseResult.Draft -> r.copy(amount = Money(a.minor))
            is ParseResult.NeedsInfo -> r
        }
    }

    fun parse(input: String, today: LocalDate): ParseResult {
        val text = input.trim()
        val matches = amountRe.findAll(text).toList()
        if (matches.isEmpty()) return ParseResult.NeedsInfo("amount")
        if (matches.size > 1) return ParseResult.NeedsInfo("multiple_amounts")
        val m = matches[0]
        val amount = Money.parseOrNull(m.groupValues[1]) ?: return ParseResult.NeedsInfo("amount")
        if (!amount.isPositive) return ParseResult.NeedsInfo("amount")
        val rest = (text.substring(0, m.range.first) + " " + text.substring(m.range.last + 1)).trim()
        val tokens = rest.split(Regex("[\\s,;:!?()]+")).filter { it.isNotBlank() }
        val folded = tokens.map { fold(it) }
        val amb = mutableListOf<String>()

        val cats = linkedSetOf<String>()
        for (t in folded) categoryWords.forEach { (id, ws) -> if (t in ws.map(::fold)) cats += id }
        val isSaving = folded.any { it in savingWords.map(::fold) }
        val isCredit = folded.any { it in creditWords.map(::fold) }
        val isIncome = text.startsWith("+") || folded.any { it in incomeWords.map(::fold) }

        val kinds = listOfNotNull(
            if (isSaving) TxKind.SAVING else null, if (isCredit) TxKind.CREDIT_PAYMENT else null,
            if (isIncome) TxKind.INCOME else null)
        val kind = when {
            kinds.size > 1 -> { amb += "kind"; TxKind.EXPENSE }
            kinds.size == 1 -> kinds[0]
            else -> TxKind.EXPENSE
        }
        if ((kind == TxKind.INCOME || kind == TxKind.SAVING || kind == TxKind.CREDIT_PAYMENT) && cats.isNotEmpty() && kinds.size == 1) {
            // e.g. "salaire 8200 famille": a category word on a non-expense is not an error, just ignored
            cats.clear()
        }
        val category = when {
            kind != TxKind.EXPENSE -> null
            cats.size == 1 -> cats.first()
            cats.size > 1 -> { amb += "category"; null }
            else -> { amb += "category"; null }
        }
        val date = if (folded.any { it in yesterdayWords.map(::fold) }) today.minusDays(1) else today
        val desc = tokens.filter { fold(it) !in yesterdayWords.map(::fold) }.joinToString(" ")
        return ParseResult.Draft(amount, kind, category, desc, date, amb)
    }
}
