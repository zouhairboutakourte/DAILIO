package com.dailio.core

import java.text.Normalizer

/**
 * Text normalization for the universal import engine (design note section 7).
 * [text] is the canonical form for display/keys; [alias] additionally strips accents for alias matching.
 */
object ImportNormalize {
    private val tatweel = 'ـ'
    private val arabicMarks = Regex("[\\u064B-\\u0652\\u0670\\u0640]")               // harakat, tanwin, dagger alif, tatweel
    private val invisible = Regex("[\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069\\u200B-\\u200D\\uFEFF\\u00AD]")

    /** NFKC, digit folding (Arabic-Indic and Persian), mark/invisible stripping, whitespace collapse, lowercase. */
    fun text(s: String): String {
        var t = Normalizer.normalize(s, Normalizer.Form.NFKC)
        t = t.map { c ->
            when (c) {
                in '٠'..'٩' -> '0' + (c - '٠')
                in '۰'..'۹' -> '0' + (c - '۰')
                '٫' -> '.'
                '٬' -> ','
                else -> c
            }
        }.joinToString("")
        t = t.replace(arabicMarks, "").replace(invisible, "")
        t = t.replace(Regex("\\s+"), " ").trim()
        return t.lowercase(java.util.Locale.ROOT)
    }

    /** [text] plus accent folding (é→e) so "Dépenses" matches "depenses" aliases. */
    fun alias(s: String): String =
        Normalizer.normalize(text(s), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")

    /** True when the normalized label matches a normalized alias: exact, or the alias is a full token inside it. */
    fun matches(label: String, aliasNormalized: String): Boolean {
        if (label == aliasNormalized) return true
        if (aliasNormalized.isEmpty()) return false
        if (label.startsWith(aliasNormalized) && (label.length == aliasNormalized.length || label[aliasNormalized.length] == ' ')) return true
        return label.split(" ").contains(aliasNormalized)
    }
}
