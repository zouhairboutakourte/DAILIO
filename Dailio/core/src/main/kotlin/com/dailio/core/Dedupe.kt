package com.dailio.core

import java.security.MessageDigest

data class DedupeResult(val newTxs: List<Tx>, val duplicates: List<Tx>, val conflicts: List<Tx>)

object Dedupe {
    private fun norm(s: String) = s.trim().lowercase().replace(Regex("\\s+"), " ")
    private fun base(t: Tx) = "${t.date}|${t.amount.centimes}|${t.kind}|${norm(t.description)}"
    private fun sha(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray())
        .joinToString("") { "%02x".format(it) }

    /**
     * One key per row. Identical rows inside one batch get an occurrence number, so two real
     * coffees on the same day stay two rows, but importing the same file twice adds nothing.
     */
    fun keysFor(txs: List<Tx>): List<String> {
        val seen = HashMap<String, Int>()
        return txs.map { t ->
            val b = base(t); val n = (seen[b] ?: 0) + 1; seen[b] = n
            sha("$b#$n")
        }
    }

    /**
     * Compare an incoming batch to stored rows. A row with the same date, amount and kind as a stored
     * row but a different description is a CONFLICT: the app must ask, never silently add or drop.
     */
    fun classify(incoming: List<Tx>, existing: List<Tx>): DedupeResult {
        val existingKeys = keysFor(existing).toSet()
        val loose = existing.map { "${it.date}|${it.amount.centimes}|${it.kind}" }.toSet()
        val keys = keysFor(incoming)
        val n = mutableListOf<Tx>(); val d = mutableListOf<Tx>(); val c = mutableListOf<Tx>()
        incoming.forEachIndexed { i, t ->
            when {
                keys[i] in existingKeys -> d += t
                "${t.date}|${t.amount.centimes}|${t.kind}" in loose -> c += t
                else -> n += t
            }
        }
        return DedupeResult(n, d, c)
    }
}
