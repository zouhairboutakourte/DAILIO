package com.dailio.app.data

import com.dailio.core.TxKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class CsvServiceTest {
    private val zone = ZoneId.of("Africa/Casablanca")
    private val svc = CsvService(zone)
    private fun at(d: String) = LocalDate.parse(d).atTime(9, 30).atZone(zone).toInstant().toEpochMilli()
    private val old = listOf(
        FinanceTransaction(1, "Salaire", 820000, TransactionType.INCOME, "Work", at("2026-11-02")),
        FinanceTransaction(2, "Café, \"grand\"", 2500, TransactionType.EXPENSE, "Santé", at("2026-11-05")),
        FinanceTransaction(3, "=HYPERLINK(\"x\")", 100, TransactionType.EXPENSE, "Food", at("2026-11-06")),
        FinanceTransaction(4, "Café, \"grand\"", 2500, TransactionType.EXPENSE, "Santé", at("2026-11-05")),
    )

    @Test fun exportThenImportIntoSameDataAddsNothing() {
        val plan = svc.plan(svc.export(old), old)
        assertEquals(0, plan.toInsert.size); assertEquals(4, plan.duplicates)
        assertTrue(plan.errors.isEmpty()); assertTrue(plan.conflicts.isEmpty())
    }

    @Test fun exportIntoEmptyRestoresIdenticalRowsDatesAndSums() {
        val plan = svc.plan(svc.export(old), emptyList())
        assertEquals(4, plan.toInsert.size)
        assertEquals(old.sumOf { it.amountMinor }, plan.toInsert.sumOf { it.amountMinor })
        assertEquals(old.map { Triple(it.description, it.amountMinor, it.type) }.sortedBy { it.first + it.second },
            plan.toInsert.map { Triple(it.description, it.amountMinor, it.type) }.sortedBy { it.first + it.second })
        assertEquals(old.map { it.category }.sorted(), plan.toInsert.map { it.category }.sorted())  // category text kept
        // same calendar day in the same zone
        fun day(m: Long) = java.time.Instant.ofEpochMilli(m).atZone(zone).toLocalDate()
        assertEquals(old.map { day(it.occurredAt) }.sorted(), plan.toInsert.map { day(it.occurredAt) }.sorted())
    }

    @Test fun conflictsAndUnsupportedKindsAreReportedNeverWrittenSilently() {
        val csv = "date,kind,category,amount,description\n" +
            "2026-11-02,INCOME,Work,8200,Autre texte\n" +      // same day/amount/kind, other text: conflict
            "2026-11-10,SAVING,,500,daret\n" +                 // not importable into the old table yet
            "2026-11-11,EXPENSE,,12,Pain\n" +                  // no category: Divers
            "2026-11-12,EXPENSE,Food,5,\n" +                   // blank description: rejected, old table requires one
            "bad,EXPENSE,Food,5,x\n"
        val p = svc.plan(csv, old)
        assertEquals(1, p.conflicts.size); assertEquals(1, p.unsupportedKinds.size); assertEquals(TxKind.SAVING, p.unsupportedKinds[0].kind)
        assertEquals(1, p.toInsert.size); assertEquals("Divers", p.toInsert[0].category); assertEquals(1, p.defaultedCategory)
        assertEquals(2, p.errors.size)
    }

    @Test fun planNeverChangesTheExistingList() {
        val before = old.toList()
        svc.plan(svc.export(old), old)
        assertEquals(before, old)
    }
}
