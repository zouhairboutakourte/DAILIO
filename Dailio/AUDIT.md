# DAILIO recovery audit (integration)

Base: the old standalone Dailio, `Dailio/` folder of zouhairboutakourte/Dailysmart, branch dev, commit c3a98a8
(added in e1abcfb on 2026-11-23). Its CI run "Build Dailio Android APK" succeeded on 2026-11-24.
A pristine copy of that base is kept unmodified: dailio-old-c3a98a8-PRISTINE.zip (SHA-256 30c610ca9d759535533e2094f0dd966a035c883685bfa4057c90a9205e45cf7f).
Not found anywhere: branch dailio/source-import and commit f7ad336. The repo zouhairboutakourte/DAILIO is empty.

## What the old app has (kept, unchanged)
Compose screen: add income/expense, list, delete, week/month summary, SQLite table `transactions` (integer centimes), strict amount parser, tests.

## What was missing and is now added (all additive)
Financial core module (pure Kotlin), debts, daret, savings goals, credit notebook, categories + monthly caps, local parser, CSV, tasks, reminders, new screens.
The old table, FinanceRepository, FinanceCalculator, FinanceModels, MoneyAmount and their tests are byte-identical to the base.

## Known differences between old and new calculations
Old: calendar week/month, all-time balance. New: financial period from the salary day, named by its END month, daret/debt separate from expenses, carry-forward of what was left. Both are shown: tab "Accueil" = old, tab "Tableau" = new. They are not merged.
