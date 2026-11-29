package com.dailio.core

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.sql.DriverManager
import java.time.LocalDate
import java.time.YearMonth

private fun d(s: String) = LocalDate.parse(s)
private fun dh(s: String) = Money.parse(s)

class MoneyTest {
    @Test fun parsesCommonForms() {
        assertEquals(2500L, dh("25").centimes)
        assertEquals(2550L, dh("25,5").centimes)
        assertEquals(2550L, dh("25.50dh").centimes)
        assertEquals(120050L, dh("1 200,50").centimes)
        assertEquals(2500L, dh("٢٥").centimes)
        assertEquals(2500L, dh("25 DH").centimes)
        assertNull(Money.parseOrNull("abc"))
        assertNull(Money.parseOrNull("1.200.50"))
        assertNull(Money.parseOrNull("1e5"))
        assertNull(Money.parseOrNull(""))
    }
    @Test fun roundsHalfUp() {
        assertEquals(1L, dh("0.005").centimes)
        assertEquals(1L, dh("0.0051").centimes)
        assertEquals(0L, dh("0.004").centimes)
        assertEquals(1001L, dh("10.005").centimes)
    }
    @Test fun noFloatDrift() {
        // 0.1 + 0.2 style sums are exact in centimes
        assertEquals(dh("0.30"), dh("0.10") + dh("0.20"))
        val sum = (1..1000).fold(Money.ZERO) { a, _ -> a + dh("0.10") }
        assertEquals(dh("100"), sum)
    }
    @Test fun formatting() {
        assertEquals("8200.00", Money.ofDh(8200).toPlainString())
        assertEquals("-0.05", Money(-5).toPlainString())
        assertEquals("12.30", Money(1230).toPlainString())
    }
    @Test fun splitKeepsEveryCentime() {
        val parts = dh("100").split(3)
        assertEquals(dh("100"), parts.fold(Money.ZERO) { a, b -> a + b })
        assertEquals(listOf(3334L, 3333L, 3333L), parts.map { it.centimes })
    }
    @Test fun overflowIsLoud() { assertThrows(ArithmeticException::class.java) { Money(Long.MAX_VALUE) + Money(1) } }
    @Test fun ratio() { assertEquals(8000L, dh("80").ratioBp(dh("100"))); assertNull(dh("1").ratioBp(Money.ZERO)) }
}

class PeriodTest {
    @Test fun salaryDay27() {
        val p = Periods.periodFor(d("2026-11-29"), 27)
        assertEquals(d("2026-11-27"), p.start); assertEquals(d("2026-12-26"), p.endInclusive)
        val q = Periods.periodFor(d("2026-11-26"), 27)
        assertEquals(d("2026-10-27"), q.start); assertEquals(d("2026-11-26"), q.endInclusive)
    }
    @Test fun periodsTileWithoutGaps() {
        var p = Periods.periodFor(d("2026-01-15"), 28)
        repeat(30) {
            val n = Periods.next(p, 28)
            assertEquals(p.endInclusive.plusDays(1), n.start)
            assertEquals(p, Periods.previous(n, 28)); p = n
        }
    }
    @Test fun shortMonthsClamp() {
        val p = Periods.periodFor(d("2027-02-28"), 31)
        assertEquals(d("2027-02-28"), p.start)
        assertEquals(d("2027-03-30"), p.endInclusive)
    }
    @Test fun salaryDayOneIsCalendarMonth() {
        val p = Periods.periodFor(d("2026-02-10"), 1)
        assertEquals(d("2026-02-01"), p.start); assertEquals(d("2026-02-28"), p.endInclusive)
    }
    @Test fun labels() {
        val p = Periods.periodFor(d("2026-11-29"), 27)
        assertEquals(YearMonth.of(2026, 11), Periods.label(p, LabelBy.START))
        assertEquals(YearMonth.of(2026, 12), Periods.label(p, LabelBy.END))
        assertEquals(YearMonth.of(2026, 12), Periods.label(p))   // default is END: the 27 Nov period is "December"
        assertEquals(YearMonth.of(2026, 11), Periods.label(Periods.periodFor(d("2026-11-26"), 27)))
    }
}

class BudgetTest {
    @Test fun statusThresholds() {
        val cap = dh("100")
        assertEquals(BudgetStatus.OK, Budget.status(dh("79.99"), cap))
        assertEquals(BudgetStatus.ATTENTION, Budget.status(dh("80"), cap))
        assertEquals(BudgetStatus.ATTENTION, Budget.status(dh("100"), cap))
        assertEquals(BudgetStatus.EXCEEDED, Budget.status(dh("100.01"), cap))
        assertEquals(BudgetStatus.NO_CAP, Budget.status(dh("999"), null))
        assertEquals(BudgetStatus.EXCEEDED, Budget.status(dh("1"), Money.ZERO))
        assertEquals(BudgetStatus.OK, Budget.status(Money.ZERO, Money.ZERO))
    }
    @Test fun notifyOnceOnCrossing() {
        assertTrue(Budget.shouldNotify(BudgetStatus.OK, BudgetStatus.ATTENTION))
        assertTrue(Budget.shouldNotify(BudgetStatus.ATTENTION, BudgetStatus.EXCEEDED))
        assertFalse(Budget.shouldNotify(BudgetStatus.ATTENTION, BudgetStatus.ATTENTION))
        assertFalse(Budget.shouldNotify(BudgetStatus.EXCEEDED, BudgetStatus.OK))
        assertFalse(Budget.shouldNotify(BudgetStatus.NO_CAP, BudgetStatus.NO_CAP))
    }
    @Test fun capsAreIndependentPerMonth() {
        val a = "2026-10-27"; val b = "2026-11-27"
        val book = CapBook().withCap(a, "food", dh("1500")).withCap(b, "food", dh("1500"))
        val changed = book.withCap(a, "food", dh("900"))
        assertEquals(dh("900"), changed.capFor(a, "food"))
        assertEquals(dh("1500"), changed.capFor(b, "food"))
        val copied = changed.copyPeriod(a, "2026-12-27").withCap("2026-12-27", "food", dh("2000"))
        assertEquals(dh("900"), copied.capFor(a, "food"))
        assertEquals(dh("2000"), copied.capFor("2026-12-27", "food"))
    }
}

class SummaryTest {
    private val cats = listOf(
        Category("food", "Alimentation"), Category("rent", "Logement"), Category("bills", "Factures"),
        Category("save", "Epargne", CategoryKind.SAVINGS), Category("fam", "Famille (a part)", CategoryKind.FAMILY),
    )
    private val p = Periods.periodFor(d("2026-11-29"), 27)

    @Test fun salaryScenario() {
        val txs = listOf(
            Tx("1", d("2026-11-27"), dh("8200"), TxKind.INCOME, description = "Salary"),
            Tx("2", d("2026-11-28"), dh("1500"), TxKind.EXPENSE, "food"),
            Tx("3", d("2026-11-28"), dh("700"), TxKind.EXPENSE, "bills"),
            Tx("4", d("2026-11-29"), dh("400"), TxKind.EXPENSE, "fam"),
            Tx("5", d("2026-11-29"), dh("3000"), TxKind.SAVING, description = "Daret"),
            Tx("6", d("2026-11-29"), dh("300"), TxKind.CREDIT_PAYMENT, description = "Carnet"),
            Tx("7", d("2026-11-29"), dh("500"), TxKind.DEBT_PAYMENT, description = "Nacer"),
        )
        val s = Summaries.summarize(p, txs, cats, opening = dh("2400"))
        assertEquals(dh("8200"), s.income)              // opening balance NOT income
        assertEquals(dh("2400"), s.openingBalance)
        assertEquals(dh("10600"), s.availableBalance)   // Solde disponible
        assertEquals(dh("2600"), s.realExpenses)        // family counts, daret does not
        assertEquals(dh("3000"), s.savings)             // daret is savings
        assertEquals(dh("800"), s.obligations)          // carnet 300 + debt 500
        assertEquals(dh("4200"), s.remainingAfterAll)   // 10600 - 2600 - 3000 - 800
        assertEquals(dh("1800"), s.periodNet)           // 8200 - 6400, opening excluded
        assertEquals(3659L, s.savingsRateBp)            // 3000/8200 = 36.59%
        assertEquals(Money.ZERO, Summaries.carryForward(s, true))
        assertEquals(dh("4200"), Summaries.carryForward(s, false))
    }
    @Test fun savingsCategorySpendingIsSavingsNotExpense() {
        val s = Summaries.summarize(p, listOf(
            Tx("1", d("2026-11-28"), dh("1000"), TxKind.INCOME),
            Tx("2", d("2026-11-28"), dh("200"), TxKind.EXPENSE, "save")), cats)
        assertEquals(Money.ZERO, s.realExpenses); assertEquals(dh("200"), s.savings)
        assertEquals(dh("800"), s.remainingAfterAll)
    }
    @Test fun bonusEffectiveJan1NotCountedInDecember() {
        val dec = Periods.periodFor(d("2026-12-29"), 27)      // 27 Dec - 26 Jan, contains Jan 1 -> counted here
        val novP = Periods.periodFor(d("2026-11-29"), 27)     // 27 Nov - 26 Dec
        val bonus = Tx("b", d("2026-12-15"), dh("5000"), TxKind.INCOME, effectiveDate = d("2027-01-01"))
        val inNov = Summaries.summarize(novP, listOf(bonus), cats)
        assertEquals(Money.ZERO, inNov.income)               // arrives Dec 15 but not counted in Nov-Dec period
        val inNext = Summaries.summarize(dec, listOf(bonus), cats)
        assertEquals(dh("5000"), inNext.income)
    }
    @Test fun transactionsOutsidePeriodIgnored() {
        val s = Summaries.summarize(p, listOf(Tx("1", d("2026-10-01"), dh("50"), TxKind.EXPENSE, "food")), cats)
        assertEquals(Money.ZERO, s.realExpenses); assertNull(s.savingsRateBp)
    }
}

class DebtPlanTest {
    private val debts = listOf(
        Debt("a", "Nacer", dh("500")), Debt("b", "Hmed", dh("1200")), Debt("c", "C", dh("300")),
        Debt("d", "D", dh("2000")), Debt("e", "E", dh("800")), Debt("f", "F", dh("150")),
    )
    private val start = YearMonth.of(2026, 12)

    @Test fun sixCreditorsSmallestFirstAndEndDate() {
        val plan = DebtPlanner.snowball(debts, dh("1000"), start)
        assertEquals(start.plusMonths(4), plan.endMonth)       // 4950 / 1000 -> 5 months
        assertEquals(listOf("f", "c", "a", "e"), plan.months[0].payments.map { it.debtId })
        assertEquals(dh("1000"), plan.months[0].payments.fold(Money.ZERO) { a, p -> a + p.amount })
        val paid = plan.months.sumOf { m -> m.payments.sumOf { it.amount.centimes } }
        assertEquals(dh("4950").centimes, paid)                // every centime repaid, none extra
        assertEquals(Money.ZERO, plan.months.last().totalRemainingAfter)
    }
    @Test fun recalculatesWhenCapacityChanges() {
        assertEquals(start.plusMonths(3), DebtPlanner.snowball(debts, dh("1500"), start).endMonth)
        assertEquals(start.plusMonths(9), DebtPlanner.snowball(debts, dh("500"), start).endMonth)
    }
    @Test fun recalculatesAfterAPaidCheck() {
        // month 1 done: debts f, c, a paid, e has 750 left
        val after = debts.filter { it.id !in setOf("f", "c", "a") }
            .map { if (it.id == "e") it.copy(remaining = dh("750")) else it }
        assertEquals(start.plusMonths(4), DebtPlanner.snowball(after, dh("1000"), start.plusMonths(1)).endMonth)
    }
    @Test fun noCapacityMeansNoEndDate() {
        assertNull(DebtPlanner.snowball(debts, Money.ZERO, start).endMonth)
    }
    @Test fun capacityIgnoresOneOffAndNeverNegative() {
        assertEquals(dh("1500"), DebtPlanner.capacity(dh("8200"), dh("3200"), dh("3000"), dh("500")))
        assertEquals(Money.ZERO, DebtPlanner.capacity(dh("1000"), dh("3200"), dh("3000"), Money.ZERO))
    }
}

class DedupeTest {
    private fun file() = listOf(
        Tx("1", d("2026-11-10"), dh("25"), TxKind.EXPENSE, "food", "Cafe"),
        Tx("2", d("2026-11-10"), dh("25"), TxKind.EXPENSE, "food", "cafe"),   // real second coffee
        Tx("3", d("2026-11-11"), dh("150"), TxKind.EXPENSE, "food", "Essence"),
    )
    @Test fun sameFileTwiceAddsNothing() {
        val first = Dedupe.classify(file(), emptyList())
        assertEquals(3, first.newTxs.size)
        val second = Dedupe.classify(file(), first.newTxs)
        assertEquals(0, second.newTxs.size); assertEquals(3, second.duplicates.size); assertEquals(0, second.conflicts.size)
    }
    @Test fun keysAreStableAndDistinct() {
        val k = Dedupe.keysFor(file())
        assertEquals(3, k.toSet().size); assertEquals(k, Dedupe.keysFor(file()))
    }
    @Test fun sameDateAmountDifferentTextIsConflictNotSilent() {
        val existing = listOf(Tx("x", d("2026-11-11"), dh("150"), TxKind.EXPENSE, "food", "Gasoil"))
        val r = Dedupe.classify(listOf(Tx("y", d("2026-11-11"), dh("150"), TxKind.EXPENSE, "food", "Essence")), existing)
        assertEquals(1, r.conflicts.size); assertEquals(0, r.newTxs.size)
    }
    @Test fun addingOneRowToABiggerFileAddsOnlyThatRow() {
        val first = Dedupe.classify(file(), emptyList()).newTxs
        val bigger = file() + Tx("4", d("2026-11-12"), dh("20"), TxKind.EXPENSE, "food", "Transport")
        assertEquals(1, Dedupe.classify(bigger, first).newTxs.size)
    }
}

class MigrationTest {
    private fun conn() = DriverManager.getConnection("jdbc:sqlite::memory:")
    @Test fun freshInstallCreatesV1() {
        conn().use { c ->
            assertEquals(1, Migrator.migrate(c))
            c.createStatement().use { it.execute("INSERT INTO category(id,name,kind) VALUES('f','Alimentation','NORMAL')") }
            c.createStatement().use { it.execute("INSERT INTO tx(id,date,amount_centimes,kind,category_id,created_at) VALUES('1','2026-11-10',2500,'EXPENSE','f','t')") }
        }
    }
    @Test fun moneyColumnsRejectBadValuesAndFloatsAreInteger() {
        conn().use { c ->
            Migrator.migrate(c)
            assertThrows(Exception::class.java) { c.createStatement().use { it.execute("INSERT INTO tx(id,date,amount_centimes,kind,created_at) VALUES('1','2026-11-10',0,'INCOME','t')") } }
            assertThrows(Exception::class.java) { c.createStatement().use { it.execute("INSERT INTO tx(id,date,amount_centimes,kind,created_at) VALUES('1','2026-11-10',5,'BOGUS','t')") } }
            assertThrows(Exception::class.java) { c.createStatement().use { it.execute("INSERT INTO tx(id,date,amount_centimes,kind,category_id,created_at) VALUES('2','2026-11-10',5,'EXPENSE','nope','t')") } }
        }
    }
    @Test fun uniqueDedupeKeyBlocksDuplicateRows() {
        conn().use { c ->
            Migrator.migrate(c)
            val ins = "INSERT INTO tx(id,date,amount_centimes,kind,dedupe_key,created_at) VALUES('%s','2026-11-10',5,'INCOME','k','t')"
            c.createStatement().use { it.execute(ins.format("1")) }
            assertThrows(Exception::class.java) { c.createStatement().use { it.execute(ins.format("2")) } }
        }
    }
    @Test fun upgradeKeepsExistingData() {
        conn().use { c ->
            Migrator.migrate(c)
            c.createStatement().use { it.execute("INSERT INTO tx(id,date,amount_centimes,kind,created_at) VALUES('1','2026-11-10',2500,'INCOME','t')") }
            val v2 = Migration(2, listOf("CREATE TABLE debt(id TEXT PRIMARY KEY, remaining_centimes INTEGER NOT NULL)"))
            assertEquals(2, Migrator.migrate(c, Schema.ALL + v2))
            c.createStatement().use { s -> s.executeQuery("SELECT amount_centimes FROM tx").use { it.next(); assertEquals(2500L, it.getLong(1)) } }
            assertEquals(2, Migrator.migrate(c, Schema.ALL + v2))   // idempotent
        }
    }
    @Test fun failedMigrationRollsBack() {
        conn().use { c ->
            Migrator.migrate(c)
            val bad = Migration(2, listOf("CREATE TABLE ok_table(id TEXT)", "THIS IS NOT SQL"))
            assertThrows(Exception::class.java) { Migrator.migrate(c, Schema.ALL + bad) }
            assertEquals(1, Migrator.version(c))
            assertThrows(Exception::class.java) { c.createStatement().use { it.execute("SELECT * FROM ok_table") } }
        }
    }
    @Test fun gapsRejected() { conn().use { c -> assertThrows(IllegalArgumentException::class.java) { Migrator.migrate(c, listOf(Migration(2, emptyList()))) } } }
}

class NoStrategyTest {
    @Test fun userWithNoSavingsOrDebtSeesZeros() {
        val p = Periods.periodFor(LocalDate.parse("2026-11-29"), 27)
        val s = Summaries.summarize(p, listOf(
            Tx("1", d("2026-11-28"), dh("5000"), TxKind.INCOME),
            Tx("2", d("2026-11-28"), dh("1200"), TxKind.EXPENSE, "x")), emptyList())
        assertEquals(Money.ZERO, s.savings); assertEquals(Money.ZERO, s.obligations)
        assertEquals(0L, s.savingsRateBp); assertEquals(dh("3800"), s.remainingAfterAll)
    }
    @Test fun savingsOnlyCountWhenActuallyPaid() {
        val p = Periods.periodFor(LocalDate.parse("2026-11-29"), 27)
        val planned = Daret("d", "d", dh("3000"), 10, 4, YearMonth.of(2026, 11))
        // planned but not yet recorded as paid: no SAVING tx, so nothing is subtracted
        val s0 = Summaries.summarize(p, listOf(Tx("1", d("2026-11-28"), dh("8200"), TxKind.INCOME)), emptyList())
        assertEquals(dh("8200"), s0.remainingAfterAll); assertTrue(planned.isDue(YearMonth.of(2026, 11)))
        val s1 = Summaries.summarize(p, listOf(Tx("1", d("2026-11-28"), dh("8200"), TxKind.INCOME),
            Tx("2", d("2026-11-29"), planned.monthlyAmount, TxKind.SAVING)), emptyList())
        assertEquals(dh("5200"), s1.remainingAfterAll)
    }
}

class DashboardAlertTest {
    @Test fun fiveCardsInOrder() {
        val p = Periods.periodFor(LocalDate.parse("2026-11-29"), 27)
        val s = Summaries.summarize(p, listOf(Tx("1", d("2026-11-28"), dh("100"), TxKind.INCOME)), emptyList(), dh("50"))
        val c = Dashboard.cards(s)
        assertEquals(listOf(Dashboard.AVAILABLE, Dashboard.REAL_EXPENSES, Dashboard.SAVINGS, Dashboard.OBLIGATIONS, Dashboard.REMAINING), c.map { it.key })
        assertEquals(listOf(dh("150"), Money.ZERO, Money.ZERO, Money.ZERO, dh("150")), c.map { it.amount })
    }
    @Test fun alertAt80AndOverFiresOncePerLevel() {
        val per = "2026-11-27"
        val caps = CapBook().withCap(per, "food", dh("100")).withCap(per, "fun", dh("100"))
        var sent = emptySet<AlertKey>()
        assertTrue(AlertEngine.pending(per, mapOf("food" to dh("79")), caps, sent).isEmpty())
        val a = AlertEngine.pending(per, mapOf("food" to dh("80"), "fun" to dh("10")), caps, sent)
        assertEquals(listOf(BudgetStatus.ATTENTION), a.map { it.key.level })
        sent = sent + a.map { it.key }
        assertTrue(AlertEngine.pending(per, mapOf("food" to dh("90")), caps, sent).isEmpty())          // no repeat
        val b = AlertEngine.pending(per, mapOf("food" to dh("101")), caps, sent)
        assertEquals(listOf(BudgetStatus.EXCEEDED), b.map { it.key.level })
        assertTrue(AlertEngine.pending(per, mapOf("zzz" to dh("999")), caps, sent).isEmpty())          // no cap, no alert
        assertTrue(AlertEngine.pending("2026-12-27", mapOf("food" to dh("90")), caps, emptySet()).isEmpty()) // other month has no cap
    }
}
