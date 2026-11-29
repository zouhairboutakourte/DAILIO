package com.dailio.core

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.time.LocalDate

class ParserServiceTest {
    private val today = LocalDate.parse("2026-11-29")
    private val ids = Categories.DEFAULTS.map { it.id }.toSet()
    private fun draft(r: ParseResult) = r as ParseResult.Draft

    @Test fun localOnlyAlwaysReturnsAConfirmableDraftNeverSaves() {
        val d = draft(ParserService(ids).parse("25dh 9hiwa", today))
        assertEquals(Money.parse("25"), d.amount); assertEquals("alimentation", d.categoryId); assertTrue(d.requiresConfirmation)
    }
    @Test fun moreDarijaPhrases() {
        val s = ParserService(ids)
        assertEquals("transports", draft(s.parse("150 essence", today)).categoryId)
        assertEquals("logement", draft(s.parse("2000 loyer", today)).categoryId)
        assertEquals("sante", draft(s.parse("80dh pharmacie", today)).categoryId)
        assertEquals(TxKind.INCOME, draft(s.parse("salaire 8200", today)).kind)
        assertEquals(TxKind.SAVING, draft(s.parse("500 daret", today)).kind)
        assertEquals(today.minusDays(1), draft(s.parse("30 qahwa lbare7", today)).date)
    }
    @Test fun unknownWordsAreAskedNotGuessed() {
        val d = draft(ParserService(ids).parse("45dh blabla", today))
        assertNull(d.categoryId); assertTrue("category" in d.ambiguous)
        assertEquals(ParseResult.NeedsInfo("amount"), ParserService(ids).parse("9hiwa", today))
    }
    @Test fun remoteNonsenseOrFailureFallsBackToLocal() {
        val bad = ParserPort { _, t -> ParseResult.Draft(Money(-5), TxKind.EXPENSE, "x", "x", t) }
        assertEquals("alimentation", draft(ParserService(ids, bad).parse("25dh 9hiwa", today)).categoryId)
        val boom = ParserPort { _, _ -> throw IllegalStateException("network") }
        assertEquals(Money.parse("25"), draft(ParserService(ids, boom).parse("25dh 9hiwa", today)).amount)
    }
    @Test fun remoteUnknownCategoryIsDroppedAndFlagged() {
        val r = ParserPort { _, t -> ParseResult.Draft(Money(2500), TxKind.EXPENSE, "madeup", "x", t) }
        val d = draft(ParserService(ids, r).parse("anything", today))
        assertNull(d.categoryId); assertTrue("category" in d.ambiguous); assertTrue(d.requiresConfirmation)
    }
    @Test fun parserNeverTouchesTheNetworkOrKeys() {
        val src = java.io.File("src/main/kotlin/com/dailio/core").walkTopDown().filter { it.extension == "kt" }.joinToString { it.readText() }
        if (src.isNotEmpty()) { assertFalse(src.contains("java.net")); assertFalse(src.contains("API_KEY")) }
    }
}
