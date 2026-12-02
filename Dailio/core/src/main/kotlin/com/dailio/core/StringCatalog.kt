package com.dailio.core

/** Supported UI languages. ary = Darija (Arabic script), ary-Latn = Darija in Latin letters (Arabizi). */
object Languages {
    val SUPPORTED = listOf("ar", "ary", "ary-Latn", "fr", "en", "es")
    private val RTL = setOf("ar", "ary")
    fun isSupported(tag: String) = tag in SUPPORTED
    fun isRtl(tag: String) = tag in RTL
    /** Order tried when a key is missing in a language. Always ends in "en". */
    fun fallbackChain(tag: String): List<String> = when (tag) {
        "ary" -> listOf("ary", "ar", "fr", "en")
        "ary-Latn" -> listOf("ary-Latn", "fr", "en")
        "ar" -> listOf("ar", "en")
        "es" -> listOf("es", "en")
        "fr" -> listOf("fr", "en")
        else -> listOf("en")
    }
    val NATIVE_NAMES = mapOf("ar" to "العربية", "ary" to "الدارجة", "ary-Latn" to "Darija (Latin)", "fr" to "Français", "en" to "English", "es" to "Español")
}

enum class Plural { ZERO, ONE, TWO, FEW, MANY, OTHER }

/**
 * Own string engine (no Android resources): packs are plain maps, so the language can change at
 * runtime and every key can be tested on the JVM. Placeholders look like {name}.
 */
class StringCatalog(private val packs: Map<String, Map<String, String>>) {
    val missing = LinkedHashSet<String>()

    fun has(lang: String, key: String) = packs[lang]?.containsKey(key) == true

    fun get(lang: String, key: String, args: Map<String, String> = emptyMap()): String {
        for (l in Languages.fallbackChain(lang)) {
            val raw = packs[l]?.get(key) ?: continue
            return fill(raw, args)
        }
        missing.add("$lang:$key")
        return key
    }

    fun plural(lang: String, key: String, n: Long, args: Map<String, String> = emptyMap()): String {
        val cat = category(lang, n).name.lowercase()
        val k = when {
            has(lang, "$key.$cat") -> "$key.$cat"
            else -> "$key.other"
        }
        return get(lang, k, args + ("n" to n.toString()))
    }

    private fun fill(raw: String, args: Map<String, String>): String {
        var s = raw
        for ((k, v) in args) s = s.replace("{$k}", v)
        return s
    }

    companion object {
        fun category(lang: String, n: Long): Plural = when (lang) {
            "ar", "ary" -> when { n == 0L -> Plural.ZERO; n == 1L -> Plural.ONE; n == 2L -> Plural.TWO
                n % 100 in 3..10 -> Plural.FEW; n % 100 in 11..99 -> Plural.MANY; else -> Plural.OTHER }
            "fr" -> if (n == 0L || n == 1L) Plural.ONE else Plural.OTHER
            else -> if (n == 1L) Plural.ONE else Plural.OTHER
        }
    }
}

/** Display names of categories per language, keyed by stable category id (ids never change). */
object CategoryNames {
    private val T: Map<String, Map<String, String>> = mapOf(
        "alimentation" to mapOf("en" to "Food", "fr" to "Alimentation", "es" to "Alimentación", "ar" to "الغذاء", "ary" to "الماكلة", "ary-Latn" to "Makla"),
        "logement" to mapOf("en" to "Housing", "fr" to "Logement", "es" to "Vivienda", "ar" to "السكن", "ary" to "السكن", "ary-Latn" to "Skan"),
        "transports" to mapOf("en" to "Transport", "fr" to "Transports", "es" to "Transporte", "ar" to "المواصلات", "ary" to "النقل", "ary-Latn" to "Naql"),
        "loisirs" to mapOf("en" to "Leisure", "fr" to "Loisirs", "es" to "Ocio", "ar" to "الترفيه", "ary" to "الترفيه", "ary-Latn" to "Tarfih"),
        "sante" to mapOf("en" to "Health", "fr" to "Santé", "es" to "Salud", "ar" to "الصحة", "ary" to "الصحة", "ary-Latn" to "Sa77a"),
        "factures" to mapOf("en" to "Bills", "fr" to "Factures", "es" to "Facturas", "ar" to "الفواتير", "ary" to "الفواتير", "ary-Latn" to "Fawatir"),
        "epargne" to mapOf("en" to "Savings", "fr" to "Épargne", "es" to "Ahorros", "ar" to "المدخرات", "ary" to "التوفير", "ary-Latn" to "Tawfir"),
        "divers" to mapOf("en" to "Other", "fr" to "Divers", "es" to "Otros", "ar" to "أخرى", "ary" to "حوايج أخرى", "ary-Latn" to "Hwayj okhra"),
        "famille" to mapOf("en" to "Family", "fr" to "Famille", "es" to "Familia", "ar" to "العائلة", "ary" to "العائلة", "ary-Latn" to "L3a2ila"),
    )
    /** User-typed name wins; otherwise translated default; otherwise the stored name. */
    fun display(id: String, storedName: String, lang: String, custom: Map<String, String> = emptyMap()): String =
        custom[id] ?: T[id]?.get(lang) ?: storedName
    fun defaultFor(id: String, lang: String): String? = T[id]?.get(lang)
    val ids: Set<String> get() = T.keys
}

/** Words the user taught the assistant, learned only from confirmed corrections. term (normalized) -> category id. */
class UserVocab(private val map: Map<String, String> = emptyMap()) {
    private fun norm(s: String) = java.text.Normalizer.normalize(s.trim(), java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").lowercase()
    fun learn(term: String, categoryId: String): UserVocab = if (norm(term).isEmpty()) this else UserVocab(map + (norm(term) to categoryId))
    fun forget(term: String) = UserVocab(map - norm(term))
    fun lookup(text: String): String? {
        val words = norm(text).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
        return words.firstNotNullOfOrNull { map[it] } ?: map[norm(text)]
    }
    fun entries(): Map<String, String> = map
}
