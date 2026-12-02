package com.dailio.core

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.time.LocalDate

class CurrencyAwareIoTest {
    private val d = LocalDate.of(2026, 11, 1)
    @Test fun csvKeepsOldTwoDecimalsByDefaultAndForMad() {
        val t = listOf(Tx("1", d, Money(12550), TxKind.EXPENSE, "x", "a"))
        assertTrue(Csv.export(t).contains(",125.50,")); assertTrue(Csv.export(t, Currencies.MAD).contains(",125.50,"))
    }
    @Test fun csvRoundTripJpyAndKwd() {
        for ((code, minor, text) in listOf(Triple("JPY", 1500L, "1500"), Triple("KWD", 12345L, "12.345"), Triple("USD", 999L, "9.99"))) {
            val c = Currencies.get(code)
            val csv = Csv.export(listOf(Tx("1", d, Money(minor), TxKind.EXPENSE, "x", "a")), c)
            assertTrue(csv.contains(",$text,"), csv)
            val back = Csv.import(csv, c)
            assertTrue(back.errors.isEmpty(), back.errors.toString()); assertEquals(minor, back.txs.single().amount.centimes)
        }
    }
    @Test fun reminderTextUsesProfileCurrency() {
        val dr = Daret("1", "Daret", Money(150000), 3, 2, YearMonth_(2026, 11))
        val r = NotificationPlan.due(d, emptyList(), listOf(dr), emptyList(), emptySet(), Currencies.get("JPY"))
        assertTrue(r.single().body.startsWith("150000 JPY"), r.single().body)
        assertTrue(NotificationPlan.due(d, emptyList(), listOf(dr), emptyList(), emptySet()).single().body.startsWith("1500.00 MAD"))
    }
    private fun YearMonth_(y: Int, m: Int) = java.time.YearMonth.of(y, m)
}
