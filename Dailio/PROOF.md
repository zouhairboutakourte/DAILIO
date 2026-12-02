# Proof of the six points

Labels: PASS local = run on the authoring machine. VERIFIED via GitHub Actions = NOT YET. NOT TESTED on phone = all.
Paths are under Dailio/. Run counts: core 91 (JUnit 5, real JDBC SQLite), app-side pure 20 (JUnit 4).

## 1. The old Accueil still works
- Code: app/src/main/java/com/dailio/app/MainActivity.kt differs from the base (c3a98a8) by 2 lines only: `setContent { DailioRoot() }` and `DailioApp()` private -> internal. The body of DailioApp (the old screen) is unchanged. `git diff 551451b HEAD -- Dailio/app/src/main/java/com/dailio/app/MainActivity.kt`.
- FinanceRepository.kt, FinanceCalculator.kt, FinanceModels.kt, MoneyAmount.kt and the tests FinanceCalculatorTest, MoneyAmountTest, FinanceDatabaseTest are byte-identical to the base.
- Tests: FinanceCalculatorTest and MoneyAmountTest PASS local (unchanged). The old FinanceDatabaseTest and the upgrade of an old-shaped file (LedgerMigrationTest.upgradeKeepsOldDataIdentical, 500 rows: same count, rows, sums, table DDL) need Robolectric/CI for the Android side: NOT RUN.
- Honest limit: that the old screen renders and saves on a phone is NOT TESTED.

## 2. Tableau uses the new core
- Code: app/.../data/DashboardModel.kt `DashboardBuilder.build` calls core `Periods.periodFor`, `Summaries.summarize`, `Summaries.carryForward`, `Dashboard.cards`; ui/Screens.kt `DashboardScreen` only displays the result.
- Tests: DashboardModelTest (period named by END month, 5 cards in order, savings/debt effects, carry-forward, empty data); CoreBridgeTest.randomizedMonthsMatchOldCalculatorExactly (40 scenarios: core equals old calculator on income, expense, net) proves the bridge before the new numbers were used.
- Honest limit: the screen itself (Compose) is NOT COMPILED here and NOT TESTED on phone.
- Note: Accueil keeps the OLD calculation, Tableau shows the NEW one, on purpose; they are not merged.

## 3. No double recording of a transaction
- Design: old rows live only in table `transactions` and become only INCOME/EXPENSE (CoreBridge.toTx). Daret, savings, debts, carnet live only in their own tables and become SAVING/DEBT_PAYMENT/CREDIT_PAYMENT (LedgerStore.extraFlows). Nothing is copied between them. The quick-entry screen saves only income/expense; a savings or carnet draft is not saved (it points to its tab).
- Tests: DashboardModelTest.noDoubleCountingOldRowsOnlyIncomeOrExpenseAndNewFlowsHaveOwnIds (every record once, unique ids, savings counted once, not added to expenses); CoreBridgeTest.newFlowsOnlyMoveSavingsAndObligations; core CoreTest.sameFileTwiceAddsNothing and CsvServiceTest.exportThenImportIntoSameDataAddsNothing (re-importing adds 0); LedgerStoreTest daret one payment per month (UNIQUE(daret_id, month), Robolectric: NOT RUN).
- Honest limit: nothing can stop the USER from typing the same daret payment once as a normal expense in Accueil and once in the Daret tab. The app does not guess that.

## 4. Carry-forward is never income
- Code: core Summary.kt `Summaries.summarize(period, txs, categories, opening)`: `income` sums INCOME rows only; `openingBalance` is separate; `availableBalance = opening + income`; `periodNet` and `savingsRateBp` use income only. DashboardModel passes the carry as `opening`.
- Tests: core ProofTest.carryForwardIsNeverIncome (opening 5000 MAD: income 0, available 5000, periodNet ignores it, no savings rate); DashboardModelTest.nextPeriodOpensWithWhatWasLeftAndCapsAreIndependentPerMonth.
- Status: PASS local.

## 5. Daret counts as savings, not a consumption expense
- Code: core Phase3.kt Daret; LedgerStore.daretPaymentsAsTx makes TxKind.SAVING; Summary.kt adds SAVING to `savings`, never to `realExpenses` or `expensesByCategory`.
- Tests: core ProofTest.daretIsSavingsNotConsumptionExpense; Phase3Test.countsAsSavingsInSummary; DashboardModelTest.savingsAndObligationsReduceRemainingButNotRealExpenses (Reste is still reduced by what was actually paid, as he decided).
- Status: PASS local (logic). DB side NOT RUN.

## 6. Each month has its own budget and financial context
- Code: LedgerSchema.V3 `period_cap` primary key (period_id, category_id); core Budget.kt CapBook keyed by (period, category); Summaries.summarize only counts rows inside its period.
- Tests: core ProofTest.eachMonthHasItsOwnFiguresAndCaps; PhaseCTest.capsOfOneMonthNeverChangeAnotherAndSqlRoundTrips (real SQLite); CoreTest.capsAreIndependentPerMonth; CoreTest.transactionsOutsidePeriodIgnored; LedgerStoreTest.defaultCategoriesAreOptInAndCapsAreIndependentPerMonth (Robolectric: NOT RUN).
- Carry-forward chain: a month opens with what the previous period left; it does not copy that month's caps.
- Status: PASS local (logic and SQL). Screens NOT TESTED on phone.
