# DAILIO integration log
Base: old Dailio, dev c3a98a8 (pristine copy: dailio-old-c3a98a8-PRISTINE.zip on Drive, SHA-256 30c610ca...f7cf).
## Phase A (done in code, CI NOT RUN)
- Added `core/` (pure Kotlin Financial Core, 61 JVM tests).
- Added `data/CoreBridge.kt` (old rows -> core Tx). Old table stays the only data store.
- Old files untouched: MainActivity, FinanceDatabase, FinanceRepository, FinanceCalculator, FinanceModels, MoneyAmount, old tests.
- Form input keeps the strict old parser (MoneyAmount): "1.234", "0", "-10" are still rejected.
- Workflow now also runs :core:test.
## Status labels
Local JVM: core 61 PASS; old FinanceCalculatorTest + MoneyAmountTest PASS; new CoreBridgeTest PASS (7 tests together).
NOT TESTED: Gradle wiring, Robolectric DB test, APK build (need GitHub Actions).

## Phase B (done in code, CI NOT RUN)
- DB v1 -> v2, additive only (LedgerSchema.V2): setting, debt, debt_payment, daret, daret_payment, savings_goal, goal_contribution, notebook, notebook_entry. The `transactions` table and its indexes are never altered or rebuilt (a test compares the table DDL, rows and sums before and after).
- Safety: file backup dailio_finance.db.bak-v1 before the first upgrade (never overwritten); onUpgrade runs in one transaction (all or nothing); foreign keys enabled.
- LedgerStore: debts (no overpayment), daret (savings, one payment per month), savings goals (emergency flag), credit notebook (add, pay, adjust, close at zero, start new).
- New flows reach the dashboard only through CoreBridge.combine, after tests proved the bridge equals the old calculator on 40 randomized scenarios.
- Old files changed: FinanceDatabase.kt (additive). Not changed: MainActivity, FinanceRepository, FinanceCalculator, FinanceModels, MoneyAmount, old tests.
- Workflow trigger now also fires on dailio/** branches.
## Test status after Phase B
PASS local (JVM): core 70, old app tests 3, CoreBridgeTest 7 = 80 total.
Type-checked locally (compiled) but NOT RUN: LedgerStore, FinanceDatabase changes, LedgerMigrationAndroidTest, LedgerStoreTest (Robolectric, need CI).
VERIFIED via GitHub Actions: nothing yet. NOT TESTED on phone: everything.

## Phase C (categories and monthly caps)
- DB v2 -> v3, additive (LedgerSchema.V3): `category` (id, name unique ignoring case, kind NORMAL/SAVINGS/FAMILY) and `period_cap` (period, category, cap; one row per month and category). Nothing is seeded automatically: default categories are added only on request (addDefaultCategories, 9 categories).
- Old free-text categories are mapped to category ids only inside CoreBridge.toTxsMapped (by name, ignoring case and accents). No match = uncategorized. Stored rows are never rewritten.
- Caps of one month never change another month (tested in JDBC and Robolectric). Famille has no forced cap; it counts in totals.
- 80% attention / over-cap logic reuses core Budget (already tested).
PASS local: core 76, app-side pure 11 (87 total). Compiled but NOT RUN: FinanceDatabase v3, LedgerStore categories/caps, LedgerStoreTest (Robolectric). Not VERIFIED via GitHub Actions. NOT TESTED on phone.

## Phase C fix + Phase D (local parser)
- Default categories now exactly: Alimentation, Logement, Transports, Loisirs, Santé, Factures, Épargne, Divers, Famille (Famille has its own kind, kept apart, no forced cap). "Autres" removed (nothing had been shipped or stored with it).
- ParserService (core): local parser only, drafts always need confirmation, nothing is saved by the parser. A `remote: ParserPort?` slot (null now) is the future Gemini plug-in: its answer is validated (positive amount, known category else dropped and flagged) and falls back to local on error. No network code, no key.
PASS local: core 83, app-side pure 11 (94). NOT RUN: Robolectric. Not VERIFIED via GitHub Actions. NOT TESTED on phone.

## Phase E (CSV)
- CsvService (app): export of existing records (original category text kept); import is two steps: plan() (preview, writes nothing) then apply() (one transaction, INSERT only into the old table; nothing updated or deleted).
- Import rules: same file twice adds 0; same day+amount+kind with different text = conflict, reported not added; SAVING/CREDIT/DEBT rows reported as unsupported (not silently dropped); blank description rejected (old table requires one); no category stored as "Divers"; bad rows listed with line numbers. Formula-injection neutralised, UTF-8 BOM and d/M/yyyy dates accepted.
- Real .xlsx not built (needs a library); CSV opens in Excel.
PASS local: core 83, app-side pure 15 (98). NOT RUN: Robolectric (incl. new all-or-nothing import test). Not VERIFIED via GitHub Actions. NOT TESTED on phone.

## Phase F (tasks, in-app calendar data, notifications)
- DB v3 -> v4, additive (LedgerSchema.V4): `task` (title, due date, done date) and `notification_log` (a key shown once). Tasks are never deleted, only marked done (first done date kept).
- core Tasks.kt: task states (overdue / due today / upcoming / no date / done), month agenda for an in-app calendar (not the phone's Google Calendar, no calendar permission), NotificationPlan.due(): which reminders are due today (tasks due or overdue, unpaid daret of the month, 80%/over-cap alerts from AlertEngine); each key is shown once.
- app: TaskStore.kt, Reminders.kt (daily inexact check at about 9:00 via AlarmManager, no exact-alarm permission; re-armed after reboot). Manifest: POST_NOTIFICATIONS and RECEIVE_BOOT_COMPLETED, two receivers. If notifications are not allowed, nothing is marked as sent.
- NOT wired yet: nothing calls Reminders.schedule (needs UI, Phase G), and budget alerts are not passed in the receiver yet (needs the period/salary-day setting from the UI). MainActivity untouched.
PASS local: core 88, app-side pure 15 (103). Compiled against Android 13 API but NOT RUN: TaskStore, Reminders, Robolectric tests. Not VERIFIED via GitHub Actions. NOT TESTED on phone (notifications cannot be tested without a phone).

## Phase G (screens, settings, docs)
- MainActivity.kt: 2-line edit only: setContent calls DailioRoot() and DailioApp() is `internal` instead of `private`. The old screen code is untouched and is tab "Accueil".
- New ui/Screens.kt: tabs Tableau (5 cards, new calculation), Saisie (parser, confirm first), Dettes, Daret, Epargne, Carnet, Budget (categories, caps of the current month), Taches (+agenda), Reglages (salary day, reminders, CSV export/import preview).
- New data/DashboardModel.kt (pure, tested): period from salary day named by END month, carry-forward of what was left, budget lines. LedgerStore: settings + salary day (default 27).
- Docs: AUDIT.md, STATUS.md, README.md, KNOWN_LIMITATIONS.md, GUIDE_DARIJA.md (steps + checklist).
- Workflow: concurrency group per ref, still runs :core:test :app:testDebugUnitTest :app:assembleDebug and checks package com.dailio.app.
PASS local: core 88, app-side pure 19 (107). Ui/Screens.kt and Reminders were NOT compiled here (no Compose libraries locally). Not VERIFIED via GitHub Actions. NOT TESTED on phone.
