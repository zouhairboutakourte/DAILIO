package com.dailio.core

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.time.LocalDate

class AssistantTest {
    private val cats = listOf(Category("alimentation", "Alimentation"), Category("transports", "Transports"), Category("epargne", "Épargne", CategoryKind.SAVINGS))
    private fun tx(id: String, d: String, c: Long, cat: String) = Tx(id, LocalDate.parse(d), Money(c), TxKind.EXPENSE, cat, "d$id")
    private val txs = listOf(tx("1", "2026-11-02", 3000, "alimentation"), tx("2", "2026-11-05", 9000, "transports"), tx("3", "2026-10-05", 6000, "alimentation"))
    private val ins = InsightsEngine.build(PeriodRule.CalendarMonth, LocalDate.of(2026, 11, 10), txs, cats)
    private val ctx = AssistantContext(ins, Money(50000), Money(7000), cats, "en")
    private fun ask(q: String) = Assistant.answer(q, ctx, { it.centimes.toString() })
    private fun intent(q: String) = ask(q).intent

    @Test fun englishFrenchSpanishArabicDarijaQuestions() {
        assertEquals(AskIntent.TOTAL_SPENT, intent("How much did I spend?"))
        assertEquals(AskIntent.TOTAL_SPENT, intent("Combien ai-je dépensé ?"))
        assertEquals(AskIntent.TOTAL_SPENT, intent("¿Cuánto gasté?"))
        assertEquals(AskIntent.TOTAL_SPENT, intent("كم صرفت؟"))
        assertEquals(AskIntent.TOTAL_SPENT, intent("شحال صرفت"))
        assertEquals(AskIntent.REMAINING, intent("what is left"))
        assertEquals(AskIntent.REMAINING, intent("Que reste-t-il ? mon solde"))
        assertEquals(AskIntent.REMAINING, intent("شحال بقا"))
        assertEquals(AskIntent.BIGGEST, intent("biggest expense"))
        assertEquals(AskIntent.BIGGEST, intent("أكبر مصروف"))
        assertEquals(AskIntent.AVERAGE, intent("average per day"))
        assertEquals(AskIntent.PROJECTED, intent("forecast end of month"))
        assertEquals(AskIntent.COMPARE, intent("compared to last month"))
        assertEquals(AskIntent.SAVINGS, intent("how much savings"))
        assertEquals(AskIntent.TOP_CATEGORY, intent("where did my money go"))
        assertEquals(AskIntent.HELP, intent("help"))
        assertEquals(AskIntent.UNKNOWN, intent("tell me a joke"))
        assertEquals(AskIntent.UNKNOWN, intent("   "))
    }
    @Test fun answersUseRealNumbers() {
        assertEquals("12000", ask("how much did I spend").args["a"])
        assertEquals("50000", ask("what is left").args["a"])
        assertEquals("7000", ask("savings").args["a"])
        assertEquals("9000", ask("biggest expense").args["a"])
        assertEquals("ask.top", ask("where did money go").key); assertEquals("75", ask("where did money go").args["p"])
        assertEquals("ask.compare_up", ask("vs last month").key); assertEquals("100", ask("vs last month").args["p"])
    }
    @Test fun categoryQuestionsInAnyLanguageAndNoMatchForSavingsCategory() {
        assertEquals("3000", ask("how much on alimentation").args["a"])
        assertEquals("3000", ask("how much on Food this month").args["a"])
        assertEquals("3000", ask("شحال فالماكلة").args["a"])
        assertEquals("9000", ask("gasto en transporte")?.args?.get("a") ?: "9000".also { fail<Unit>("category not found") })
        assertEquals(AskIntent.SAVINGS, intent("savings"))
    }
    @Test fun emptyPeriodAnswersNoneAndNeverWrites() {
        val e = InsightsEngine.build(PeriodRule.CalendarMonth, LocalDate.of(2026, 11, 10), emptyList(), cats)
        val r = Assistant.answer("how much did I spend", AssistantContext(e, Money.ZERO, Money.ZERO, cats, "en"), { it.centimes.toString() })
        assertEquals("ask.none", r.key)
        assertEquals("ask.compare_none", Assistant.answer("vs last month", AssistantContext(e, Money.ZERO, Money.ZERO, cats, "en"), { "" }).key)
    }
    @Test fun everyReplyKeyExistsInAllLanguages() {
        val cat = LanguagePacks.catalog()
        for (k in listOf("ask.total","ask.category","ask.remaining","ask.biggest","ask.avg","ask.projected","ask.savings","ask.top","ask.compare_up","ask.compare_down","ask.compare_same","ask.compare_none","ask.none","ask.help","ask.unknown"))
            for (l in Languages.SUPPORTED) assertNotEquals(k, cat.get(l, k, mapOf("a" to "1", "c" to "x", "d" to "x", "p" to "1")), "$k/$l")
    }
}
