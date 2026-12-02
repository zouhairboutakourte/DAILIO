package com.dailio.core

import java.text.Normalizer

enum class AskIntent { CATEGORY_SPENT, BIGGEST, AVERAGE, PROJECTED, COMPARE, SAVINGS, REMAINING, TOP_CATEGORY, TOTAL_SPENT, HELP, UNKNOWN }

/** What the assistant needs to answer. Everything is already computed by the core; the assistant only reads. */
data class AssistantContext(
    val insights: Insights,
    val remaining: Money,
    val savings: Money,
    val categories: List<Category>,
    val language: String,
)

data class AssistantReply(val intent: AskIntent, val key: String, val args: Map<String, String> = emptyMap())

/**
 * Local, rule-based question answering (no network, no key, no model). It is READ-ONLY: it never writes anything.
 * Adding or changing data always goes through the quick-entry draft, which asks for confirmation.
 * Keywords of all supported languages are accepted together, so a user can mix languages.
 */
object Assistant {
    fun fold(s: String): String =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}"), "")
            .replace(Regex("[أإآ]"), "ا").replace('ى', 'ي').replace('ة', 'ه')

    private fun kw(vararg w: String) = w.map(::fold)
    private val BIGGEST = kw("kbar mesrouf", "akbar mesrouf", "kbar msrouf", "biggest", "largest", "most expensive", "plus gros", "plus grosse", "plus grande", "mayor gasto", "mas grande", "اكبر", "كبر", "اغلي")
    private val AVERAGE = kw("lm3adel", "f nhar", "kol nhar", "average", "per day", "a day", "moyenne", "par jour", "promedio", "por dia", "متوسط", "معدل", "كل يوم", "فنهار", "كل نهار")
    private val PROJECTED = kw("tawaqo3", "akhir chhar", "akhir lfetra", "projection", "project", "forecast", "end of month", "end of the month", "fin de mois", "prevision", "proyeccion", "fin de mes", "توقع", "نهايه الشهر", "اخر الشهر", "اخر الفتره")
    private val COMPARE = kw("chhar li fat", "lfetra li fatet", "chhar lfayet", "mo9arana", "compared", "previous", "last month", "versus", " vs ", "precedent", "dernier mois", "mois dernier", "anterior", "mes pasado", "مقارنه", "السابقه", "الشهر الماضي", "شهر الفايت", "اللي فاتت", "الفايت")
    private val SAVINGS = kw("tawfir", "tdkhir", "twfir", "saving", "saved", "epargne", "econom", "daret", "ahorro", "ahorr", "ادخار", "توفير", "تدخير", "دارت")
    private val REMAINING = kw("b9a", "bqa", "chhal b9a", "rsid", "left", "remaining", "balance", "reste", "solde", "disponible", "queda", "quedan", "saldo", "available", "متبقي", "باقي", "الرصيد", "بقا", "بقى", "فضل", "رصيد", "المتبقي")
    private val TOP = kw("fin mchat", "fin mcha", "kter", "most", "top", "where did", "where is", "ou est passe", "ou va", "donde fue", "donde va", "اين ذهب", "فين مشات", "فين مشا", "اكثر", "كثر")
    private val TOTAL = kw("sreft", "srefti", "mesrouf", "msarif", "msrouf", "khsert", "spent", "spend", "spending", "expenses", "expense", "depense", "depenses", "gasto", "gastos", "gaste", "مصروف", "مصاريف", "صرفت", "خسرت", "نفقات", "صرف")
    private val HELP = kw("3awen", "3awni", "3awnni", "help", "aide", "ayuda", "what can you", "مساعده", "عاون", "اش تقدر", "شنو تقدر")

    private fun has(q: String, words: List<String>) = words.any { q.contains(it) }

    private fun isArabic(c: Char) = c in '\u0600'..'\u06FF'
    /** Whole-word match. Arabic words may carry a one-letter prefix (و ف ب ل ك) and the article ال. */
    private fun mentions(q: String, name: String): Boolean {
        val core = if (isArabic(name[0])) name.removePrefix("ال") else name
        val pre = if (isArabic(name[0])) "[وفبلك]?(?:ال)?" else ""
        return Regex("(^|[^\\p{L}])" + pre + Regex.escape(core) + "($|[^\\p{L}])").containsMatchIn(q)
    }

    /** Category named in the question, by its stored name or its translated display name in any language. */
    fun findCategory(q: String, cats: List<Category>): Category? =
        cats.filter { it.kind != CategoryKind.SAVINGS }.firstOrNull { c ->
            val names = listOf(c.name) + Languages.SUPPORTED.map { l -> CategoryNames.display(c.id, c.name, l) }
            names.any { n -> n.isNotBlank() && mentions(q, fold(n)) }
        }

    fun classify(question: String, cats: List<Category>): Pair<AskIntent, Category?> {
        val q = " " + fold(question.trim()) + " "
        if (q.isBlank()) return AskIntent.UNKNOWN to null
        val cat = findCategory(q, cats)
        return when {
            has(q, HELP) -> AskIntent.HELP to null
            cat != null -> AskIntent.CATEGORY_SPENT to cat
            has(q, BIGGEST) -> AskIntent.BIGGEST to null
            has(q, AVERAGE) -> AskIntent.AVERAGE to null
            has(q, PROJECTED) -> AskIntent.PROJECTED to null
            has(q, COMPARE) -> AskIntent.COMPARE to null
            has(q, SAVINGS) -> AskIntent.SAVINGS to null
            has(q, REMAINING) -> AskIntent.REMAINING to null
            has(q, TOP) -> AskIntent.TOP_CATEGORY to null
            has(q, TOTAL) -> AskIntent.TOTAL_SPENT to null
            else -> AskIntent.UNKNOWN to null
        }
    }

    fun answer(question: String, ctx: AssistantContext, money: (Money) -> String, name: (Category) -> String = { it.name }): AssistantReply {
        val (intent, cat) = classify(question, ctx.categories)
        val i = ctx.insights
        return when (intent) {
            AskIntent.HELP -> AssistantReply(intent, "ask.help")
            AskIntent.CATEGORY_SPENT -> {
                val spent = i.shares.firstOrNull { it.categoryId == cat!!.id }?.amount ?: Money.ZERO
                AssistantReply(intent, "ask.category", mapOf("c" to name(cat!!), "a" to money(spent)))
            }
            AskIntent.BIGGEST -> i.biggest?.let { b ->
                AssistantReply(intent, "ask.biggest", mapOf("d" to b.description.ifBlank { b.categoryId ?: "" }, "a" to money(b.amount)))
            } ?: AssistantReply(intent, "ask.none")
            AskIntent.AVERAGE -> if (i.total.isZero) AssistantReply(intent, "ask.none") else AssistantReply(intent, "ask.avg", mapOf("a" to money(i.dailyAverage)))
            AskIntent.PROJECTED -> if (i.total.isZero) AssistantReply(intent, "ask.none") else AssistantReply(intent, "ask.projected", mapOf("p" to money(i.projected)))
            AskIntent.COMPARE -> when {
                i.changeBp == null -> AssistantReply(intent, "ask.compare_none")
                i.changeBp > 0 -> AssistantReply(intent, "ask.compare_up", mapOf("p" to "${i.changeBp / 100}"))
                i.changeBp < 0 -> AssistantReply(intent, "ask.compare_down", mapOf("p" to "${-i.changeBp / 100}"))
                else -> AssistantReply(intent, "ask.compare_same")
            }
            AskIntent.SAVINGS -> AssistantReply(intent, "ask.savings", mapOf("a" to money(ctx.savings)))
            AskIntent.REMAINING -> AssistantReply(intent, "ask.remaining", mapOf("a" to money(ctx.remaining)))
            AskIntent.TOP_CATEGORY -> i.shares.firstOrNull()?.let { s ->
                val c = ctx.categories.firstOrNull { it.id == s.categoryId }
                AssistantReply(intent, "ask.top", mapOf("c" to (c?.let(name) ?: s.categoryId), "a" to money(s.amount), "p" to "${s.shareBp / 100}"))
            } ?: AssistantReply(intent, "ask.none")
            AskIntent.TOTAL_SPENT -> if (i.total.isZero) AssistantReply(intent, "ask.none") else AssistantReply(intent, "ask.total", mapOf("a" to money(i.total)))
            AskIntent.UNKNOWN -> AssistantReply(intent, "ask.unknown")
        }
    }
}
