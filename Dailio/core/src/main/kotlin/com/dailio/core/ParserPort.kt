package com.dailio.core

import java.time.LocalDate

/** Anything that turns free text into a draft. Today only [LocalParserPort] exists (offline, no key, no network). */
fun interface ParserPort { fun parse(input: String, today: LocalDate): ParseResult }

object LocalParserPort : ParserPort {
    override fun parse(input: String, today: LocalDate): ParseResult = LocalParser.parse(input, today)
}

/**
 * Entry point for the app. A future remote parser (e.g. Gemini) can be plugged in as [remote] without changing
 * callers; its answer is never trusted: it goes through the same validation, and if it fails or returns nonsense
 * the local parser answers. [remote] is null in this version: no AI service, no key, no network.
 */
class ParserService(
    private val knownCategoryIds: Set<String>,
    private val remote: ParserPort? = null,
    private val local: ParserPort = LocalParserPort,
) {
    fun parse(input: String, today: LocalDate): ParseResult {
        if (remote != null) {
            val r = try { remote.parse(input, today) } catch (e: Exception) { null }
            val checked = (r as? ParseResult.Draft)?.let { validate(it) }
            if (checked != null) return checked
        }
        val l = local.parse(input, today)
        return if (l is ParseResult.Draft) validate(l) ?: ParseResult.NeedsInfo("amount") else l
    }

    /** Currency-aware entry (no remote parser in this version): amounts are read in [currency] and stay in its minor units. */
    fun parse(input: String, today: LocalDate, currency: Currency, decimalHint: Char): ParseResult {
        val l = LocalParser.parse(input, today, currency, decimalHint)
        return if (l is ParseResult.Draft) validate(l) ?: ParseResult.NeedsInfo("amount") else l
    }

    /** Null = unusable draft. An unknown category id is dropped and flagged, never invented. Always needs confirmation. */
    internal fun validate(d: ParseResult.Draft): ParseResult.Draft? {
        if (!d.amount.isPositive) return null
        val cat = d.categoryId
        return if (cat != null && cat !in knownCategoryIds)
            d.copy(categoryId = null, ambiguous = (d.ambiguous + "category").distinct())
        else d
    }
}
