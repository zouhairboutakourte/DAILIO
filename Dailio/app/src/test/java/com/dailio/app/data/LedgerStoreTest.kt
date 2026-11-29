package com.dailio.app.data

import com.dailio.core.Money
import com.dailio.core.TxKind
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.time.LocalDate
import java.time.YearMonth

/** Runs only in CI (Robolectric). */
@RunWith(RobolectricTestRunner::class)
class LedgerStoreTest {
    private lateinit var helper: FinanceDatabase
    private lateinit var store: LedgerStore
    private val d = LocalDate.of(2026, 11, 28)

    @Before fun setUp() {
        val app = RuntimeEnvironment.getApplication()
        app.deleteDatabase(FinanceDatabase.DATABASE_NAME)
        helper = FinanceDatabase(app); store = LedgerStore(helper)
    }
    @After fun tearDown() { helper.close() }

    @Test fun debtOverpaymentIsRejectedAndNothingIsSaved() {
        val id = store.addDebt("Nacer", Money(150000), d)
        store.payDebt(id, Money(50000), d)
        assertEquals(Money(100000), store.debts().single().remaining)
        try { store.payDebt(id, Money(100001), d); throw AssertionError("should reject") } catch (e: IllegalArgumentException) {}
        assertEquals(Money(100000), store.debts().single().remaining)
        assertEquals(1, store.debtPaymentsAsTx().size)
        assertEquals(TxKind.DEBT_PAYMENT, store.debtPaymentsAsTx().single().kind)
    }

    @Test fun daretPaymentsAreSavingsAndCannotRepeatAMonth() {
        val id = store.addDaret("Daret", Money(300000), 10, 4, YearMonth.of(2026, 9), d)
        store.markDaretPaid(id, YearMonth.of(2026, 9), d)
        try { store.markDaretPaid(id, YearMonth.of(2026, 9), d); throw AssertionError("should reject") } catch (e: IllegalArgumentException) {}
        try { store.markDaretPaid(id, YearMonth.of(2030, 1), d); throw AssertionError("should reject") } catch (e: IllegalArgumentException) {}
        assertEquals(9, store.darets().single().monthsRemaining)
        assertEquals(listOf(TxKind.SAVING), store.daretPaymentsAsTx().map { it.kind })
    }

    @Test fun goalsAndEmergencyFlag() {
        val g = store.addGoal("Emergency", Money(500000), null, true, d)
        store.contribute(g, Money(100000), d)
        val goal = store.goals().single()
        assertTrue(goal.isEmergencyFund); assertEquals(Money(100000), goal.saved)
    }

    @Test fun notebookAddPayCloseAndStartNew() {
        val n1 = store.openNotebook("carnet 1", d)
        store.charge(n1, d, Money(185000), "epicerie")
        try { store.closeNotebook(n1, d); throw AssertionError("should reject") } catch (e: IllegalStateException) {}
        try { store.payNotebook(n1, d, Money(185001)); throw AssertionError("should reject") } catch (e: IllegalArgumentException) {}
        store.payNotebook(n1, d, Money(185000), "paid")
        store.closeNotebook(n1, d)
        val n2 = store.openNotebook("carnet 2", d)
        store.charge(n2, d, Money(10000))
        val all = store.notebooks()
        assertEquals(2, all.size); assertTrue(all[0].isClosed); assertEquals(Money(10000), all[1].balance)
        assertEquals(listOf(TxKind.CREDIT_PAYMENT), store.notebookPaymentsAsTx().map { it.kind })
    }

    @Test fun oldRepositoryStillWorksNextToTheNewTables() {
        val repo = FinanceRepository(helper)
        val id = repo.add("Salary", 820000, TransactionType.INCOME, "Work", 1_700_000_000_000L)
        assertEquals(1, repo.all().size)
        store.addDebt("x", Money(100), d)
        assertEquals(1, repo.all().size)
        assertTrue(repo.delete(id))
    }

    @Test fun defaultCategoriesAreOptInAndCapsAreIndependentPerMonth() {
        assertEquals(0, store.categories().size)               // nothing seeded by itself
        store.addDefaultCategories(); store.addDefaultCategories()
        assertEquals(9, store.categories().size)               // idempotent
        store.setCap("2026-12", "alimentation", Money(200000))
        store.setCap("2027-01", "alimentation", Money(200000))
        store.setCap("2026-12", "alimentation", Money(250000))
        assertEquals(Money(250000), store.capBook().capFor("2026-12", "alimentation"))
        assertEquals(Money(200000), store.capBook().capFor("2027-01", "alimentation"))
        store.setCap("2026-12", "alimentation", null)
        assertEquals(null, store.capBook().capFor("2026-12", "alimentation"))
        assertEquals(Money(200000), store.capBook().capFor("2027-01", "alimentation"))
        assertEquals(null, store.capBook().capFor("2026-12", "famille"))
    }

    @Test fun csvImportIsAllOrNothingAndTwiceAddsNothing() {
        val repo = FinanceRepository(helper)
        repo.add("Salaire", 820000, TransactionType.INCOME, "Work", 1_764_000_000_000L)
        val svc = CsvService()
        val csv = "date,kind,category,amount,description\n2026-11-10,EXPENSE,Food,25,Pain\n2026-11-11,EXPENSE,Food,30,Lait\n"
        val before = repo.all().size
        assertEquals(2, svc.apply(helper, svc.plan(csv, repo.all())))
        assertEquals(before + 2, repo.all().size)
        assertEquals(0, svc.plan(csv, repo.all()).toInsert.size)
    }

    @Test fun tasksKeepHistoryAndNotificationLogIsOnce() {
        val ts = TaskStore(helper)
        val id = ts.addTask("Payer loyer", d, d)
        ts.addTask("Sans date", null, d)
        assertTrue(ts.complete(id, d)); assertTrue(!ts.complete(id, d.plusDays(1)))
        assertEquals(2, ts.tasks().size)
        assertEquals(d, ts.tasks().first { it.id == id.toString() }.doneOn)
        ts.markSent("k", d); ts.markSent("k", d)
        assertEquals(setOf("k"), ts.sentKeys())
        try { ts.addTask("  ", null, d); throw AssertionError("should reject") } catch (e: IllegalArgumentException) {}
    }

    @Test fun salaryDayDefaultsTo27AndIsValidated() {
        assertEquals(27, store.salaryDay())
        store.setSalaryDay(25); assertEquals(25, store.salaryDay())
        try { store.setSalaryDay(32); throw AssertionError("should reject") } catch (e: IllegalArgumentException) {}
        assertEquals(25, store.salaryDay())
    }
}
