package com.dailio.core

object Categories {
    /** The 9 default categories. Added only when the user taps "add default categories"; never forced. */
    val DEFAULTS: List<Category> = listOf(
        Category("alimentation", "Alimentation"), Category("logement", "Logement"),
        Category("transports", "Transports"), Category("loisirs", "Loisirs"),
        Category("sante", "Santé"), Category("factures", "Factures"),
        Category("epargne", "Épargne", CategoryKind.SAVINGS), Category("divers", "Divers"),
        Category("famille", "Famille", CategoryKind.FAMILY), // Famille is kept apart (own kind), no forced cap
    )

    private fun norm(s: String) = java.text.Normalizer.normalize(s.trim(), java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").lowercase()

    /**
     * Maps the old free-text category of a legacy row to a category id by case/accent-insensitive name or id.
     * No match -> null (the row stays "uncategorized"). The old row is never rewritten.
     */
    fun resolve(oldText: String, known: List<Category>): String? {
        val n = norm(oldText)
        if (n.isEmpty()) return null
        return known.firstOrNull { norm(it.id) == n || norm(it.name) == n }?.id
    }
}
