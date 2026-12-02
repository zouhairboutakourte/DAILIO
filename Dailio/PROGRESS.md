# DAILIO R1 — Universal Import Engine: progress log

Branch: `dev/dailio/r1-import` (from `dailio-redesign-p1` baseline, tag `vc6-local-baseline`).
Mission: R1 only, per the user's overnight brief of 2026-12-02 01:05 (WhatsApp).
Started: 2026-12-02 ~01:05 UTC. Author: Instinct task agent (autonomous run, user asleep).

## Baseline reconciliation (required by brief section 2)
- The sanitized source tree carries `versionCode 3` / `versionName 2.0.1` in `app/build.gradle.kts`.
- The phone runs build `2.1.0-design` / `versionCode 6`, produced by the separate build agent
  from the same code with local versionCode bumps that were never committed to the shared tree
  (a versionCode-4 diff exists separately, marked NOT-APPLIED).
- Safe reconciliation on this branch: `versionCode 7` / `versionName "2.1.0-r1"` — always above 6,
  so the APK installs as an update over the phone build (same debug key required). Never lowered.
- Baseline tree = vc6 content (p32b 748a4f64 reconstruction, sanitized) + date-fix patch
  SHA-256 85458c6b59373eba21d74d012039cc53e29a531197fa6769070d0b2b6c4ded2e. Tagged `vc6-local-baseline`.

## Push status (brief 3.1) — BLOCKED, logged per instructions
The connected GitHub integration is read-only (no push/branch actions, no git credentials).
Per the pre-agreed instruction: do not ask the user (asleep); keep all work local; note it here
and in the final report; deliver the branch as a git bundle/diff at the end.
Consequence: CI cannot run until the branch is pushed; the CI workflow file is fixed and ready (3.2).

## Phase 0 — safety and hygiene
- [x] 3.1 Push backup — BLOCKED (read-only GitHub, see above). Local git bundle will replace it.
- [x] 3.2 CI workflow fixed: `.github/workflows/build-dailio.yml` now triggers on `dev/dailio/**`
      and pull requests; runs all unit tests, then builds + verifies + uploads the debug APK artifact.
      APK step requires the EXISTING debug key via repo secrets (DAILIO_DEBUG_KEYSTORE_B64 /
      DAILIO_DEBUG_STORE_PASSWORD / DAILIO_DEBUG_KEY_PASSWORD) — no new key, no signing config change.
      Without secrets the APK step skips with an explicit message; tests always run.
- [x] 3.3 Manifest: `dataExtractionRules` + `fullBackupContent` added (new `res/xml/` files) excluding
      databases/files/sharedprefs from Auto Backup and device transfer — the app has its own BackupService.
      `BootReceiver` set `exported="false"` (system broadcasts still reach it; reminders keep working).
      New file-based `ManifestSecurityTest` (7 tests) locks all of this in.
- [x] 3.4 STATUS.md / KNOWN_LIMITATIONS.md updated to reality.

## Test counts (honest labels)
- Baseline before changes: core JVM 170/170 PASS (local, kotlinc 2.0.21 + JUnit 5 standalone).
  App module (100 tests incl. Robolectric): NOT RUN locally — no Android SDK/Gradle in this sandbox (JDK 11).
  They run in CI once the branch is pushed, or on the build agent's machine.
- After Phase 0 changes: core JVM 170/170 PASS (unchanged — Phase 0 touched no core code).
  App module: 7 new tests added (ManifestSecurityTest), 107 total; NOT RUN locally (same reason).

## R1 progress
- [x] R1.1 design note: docs/R1_IMPORT_DESIGN.md (commit 2ca9b3b)
- [x] R1.2 core engine: MiniJson, ImportNormalize, ImportProfile (3 built-ins), ImportClassify,
      ImportDates, ImportCsv, UniversalImport + 34 new tests (commit 952880d) — 204/204 green
- [x] R1.3 migration v7 (import_batch, import_row), Backup schema 7, +5 JDBC tests (commit e8c2ccf) — 209/209 green
- [x] R1.4 service + UI: UniversalImportService (v7 provenance, SHA short-circuit, atomic confirm, undo),
      ExcelImportViewModel (StateFlow, Dispatchers.IO, cancel), new panel flow; 4 hardcoded links gone from
      the active flow; legacy panel kept for its tests (commit 49f7dcb)
      APP CODE NOT COMPILED LOCALLY (no SDK) — build agent must compile + run the 107 app tests.
- [x] R1.5 performance: XlsxRead limits now configurable (Limits.LARGE opt-in; defaults unchanged).
      Fixture M (50,000 rows): single parseSheet ~5-16 s, full candidate selection ~26 s, measured on this
      sandbox (JDK 11.0.30, shared container). Real device numbers NEEDS-PHONE.
- [x] Fixtures A-Q: 16 acceptance tests (commit below): precision/recall A-E = 1.0/1.0, B/L/Q zero
      double-count, re-import idempotent (Dedupe), J honest states, K foreign-currency flagged,
      N malicious refused (injection neutralized, zip bomb capped, corrupt refused, .xlsm rejected),
      O encodings/delimiters, P arabizi/Arabic-Indic/RTL, Q subtotals rejected.
      Found+fixed en route: kind-keyword precedence (debt/credit before generic expense), candidate
      tie-break by mapping completeness, bestCandidates preselection, case-sensitive month-year parsing,
      running-sum rejection now requires a blank label (no false reject of real rows).
- [x] 12 virtual users (brief asked >=10): VirtualUsersR1Test, one synthetic persona each with own
      habits + file, end-to-end at core level: file -> best candidate -> DMY confirm -> kind/state
      assertions -> dedupe re-import adds 0 rows -> period totals -> JDBC v7 provenance (import_batch/
      import_row) -> backup export/parse/restore preserves row counts. Personas: salarie-27 MAD,
      weekly freelancer EUR, envelopes, debt snowball, bilingual FR/AR, windows-1256 bank CSV,
      heavy 5k rows, messy/ambiguous, multi-currency flagged, arabizi, daret family, subtotal sheet.
      Per-user reports committed at docs/virtual-users/ (index.md + 12 files). All 12 PASS.
- [x] Final section-7 report + Darija phone-test checklist: docs/R1_FINAL_REPORT.md

## Test counts (honest labels)
- Core JVM: 226/226 PASS locally (was 170 at baseline; +56 new: engine 34, migration 5, fixtures 16, virtual users 1).
- App module: 107 tests NOT RUN locally (no Android SDK/Gradle; JDK 11). New app code (R1.4) NOT COMPILED locally.

## Blockers
1. GitHub push read-only → branch delivered as bundle at the end; CI deferred.
2. Debug keystore + passwords not in the sanitized tree (REDACTED-SET-LOCALLY) → locally signed APK
   impossible here; to be coordinated with the build agent holding dailio-debug (cert valid to 2054).

## R1 continuation (2026-12-02, second overnight brief) - CORE side
- [x] Synced tree to converged bundle (HEAD fef52cc = my 7a8319d + build agent's 5274907 + docs fix).
- [x] Step 3 core: destination model + write path for SAVING / DEBT_PAYMENT / CREDIT_PAYMENT.
      New: ImportDestinations.kt (ImportDestination: Skip/Goal/Debt/Daret/Notebook; suggest() -
      a suggestion is NEVER applied silently, null when ambiguous; validate() against live entities:
      missing goal/debt, closed notebook, daret month out of range or already paid).
      New: ImportWrite.kt (SqlPort, same pattern as Backup): readSnapshot, readDestinationTxs
      (Dedupe input), writeRow -> existing v2 tables (goal_contribution, debt_payment,
      daret_payment, notebook_entry 'PAYMENT' with negative delta), provenance marker
      "import:<batchId>:r<line>" in note/label, money_currency side row for foreign currency,
      undoMarked (marked tables) + undoDaretRows (daret_payment has NO note column: verified by
      exact id+amount+paid_on+month match, refuse on mismatch), markedCount (edit protection:
      count < expected => refuse undo). NO schema change beyond v7 - none was needed.
      Totals: destination rows never touch the legacy transactions table => never consumption/income.
- [x] Fixture R (salary + daret + debt + carnet + 2 expenses) in ImportFixtures.kt.
- [x] Strings: 10 new xi.dest.* keys x 6 languages in PacksImport.kt.
- [x] ImportDestinationTest (6 tests): suggestions, validation, writes+provenance+currency,
      re-import = 0 new (identical file row = duplicate; a same date+amount repeat surfaces as
      CONFLICT for the user, never silent), undo exactness + edit-refusal, fixture R kinds.
- Core JVM: 232/232 PASS (was 226; +6 new).
- App side (build agent): Robolectric tests, legacy cleanup, picker UI, quality, vc8 build.

## R1 continuation - Stage A (app service destination support)
- UniversalImportService rewritten: plan() builds DestinationSnapshot, dedupes held-kind rows vs readDestinationTxs, per-line destination suggestions.
- confirm(destinations) validates against live snapshot inside the same transaction, writes via ImportWrite.writeRow; destination rows recorded in import_row.state as DEST|<table>|<amountMinor>|<paidOn>|<monthOr->|<origState> (no schema change).
- undo() splits legacy vs DEST rows, checks markedCount == expected (refuses on edit), helper.delete + undoMarked + undoDaretRows + batch undone=1 in one transaction.
- :app:compileDebugKotlin OK; existing app suite 107/107 PASS local (Robolectric), NOT phone-tested.

## R1 continuation - Stages B+C (app tests + destination picker UI)
- UniversalImportServiceTest (12 tests, Robolectric): fresh-only writes, Skip keeps tx_id NULL, held row with Goal/Daret/Notebook destination writes entity + provenance marker + DEST payload in import_row.raw_json (state column keeps the v7 CHECK), invalid destination refuses inside the transaction, re-import adds 0, undo removes exactly one batch incl. destination entities, mid-confirm crash leaves no partial data, verified backup before confirm, edited goal_contribution/daret_payment blocks undo, hand-typed destination payment dedupes, stale preview + unknown categories block.
- Destination undo payload moved from import_row.state to import_row.raw_json (first line DEST|table|amount|paidOn|month) after the v7 CHECK rejected it; no schema change.
- ExcelImportFlowTest (new-panel flow): load CSV, choose sheet/profile explicitly, preview writes nothing, destination picker with prefilled suggestion picked explicitly, unknown-category approval, confirm writes 2 txs + 1 daret_payment + 3 import_rows, undo removes everything.
- ViewModel: destinations state + setDestination, preview prefills suggestions, confirm passes destinations; currency/period preserved across load; testScope injection for Robolectric (paused main looper).
- Panel: per-row DestinationPicker (kind-appropriate options + Skip), xi.held replaced by picker rows, confirm enabled when a non-Skip destination is picked even with 0 fresh rows.
- App suite: 120/120 PASS local (Robolectric). NOT phone-tested.

## R1 continuation - Stage D (part 1): legacy ExcelImportUiTest ported
- ExcelImportFlowTest now runs the full new-panel flow in en AND ar(RTL): bidi-isolate assertion (>=3 nodes in ar, 0 in en) ported from the legacy CurrencyTest, same preview/confirm/undo assertions as legacy ExcelImportUiTest.
- Remaining legacy files to port: Currency (foreign currency: legacy blocks confirm, new panel holds the row as AMBIGUOUS and never writes it - behavioral difference to surface), Restore (legacy rememberSaveable mapping vs new ViewModel), Status, Undo; then delete ExcelImportPanelLegacy + legacy service + 4 links.

## R1 continuation - Stage D (part 2): UndoTest + CurrencyTest assertions ported
- Undo dialog assertions ported into the flow test: dialog exists while rows untouched (2 txs), dismissed after undo, DB empty.
- CurrencyTest intent ported (en + ar): a foreign-currency row is flagged AMBIGUOUS in the preview and NEVER written; confirm is disabled while unknown categories are unapproved; valid rows import. Behavioral difference vs legacy (which blocked the whole import and had a MAD-only lock) is by R1 design (held rows + currency picker) and is documented here.
- App suite: 123/123 PASS local (Robolectric). NOT phone-tested.

## R1 continuation - Stage D (part 3): legacy deleted, edit protection restored
- UniversalImportService undo now stores expected row content in import_row.raw_json as MiniJson objects ({"tx":[...]} for transactions, {"dest":[...]} for destination rows) and refuses undo on ANY content edit, the same strength the legacy ExcelImportService had via its setting row. No schema change.
- Ported: TransactionEditorTest.importUndoRefusesAfterEditOfImportedRow -> editedImportedTransactionBlocksUndo; ExcelImportServiceExtraTest totalsSplitAt26And27 + sameFileDuplicatesKeptAgainstEmptyDb; ExcelImportServiceTest behaviors already covered by the 14+2 service tests; ExcelImportUiStatusTest -> ExcelImportStatusTest (initial status + pick enabled; the legacy MAD-only lock is gone by R1 design, currency is a user choice); ExcelImportUiRestoreTest -> ExcelImportRestoreTest (sheet choice back after recreation, broken file shows failure status).
- Deleted: ExcelImportPanelLegacy (+ ImportColumn/fileInfo), ExcelImportService.kt, 5 legacy UI test files, 2 legacy service test files, the legacy Dépenses hardcoded links.
- Suites: core 232/232, app 103/103 PASS local (Robolectric). NOT phone-tested.

## R1 continuation - Stage E: quality pass
- 6 languages: xi.dest.* present in all 6 packs (grep count = 6); flow tests run en + ar(RTL) + fr status.
- RTL: ar flow test with bidi-isolate assertions.
- contentDescription on pick/preview/confirm/undo buttons and every destination picker (label includes row line).
- No main-thread DB: ViewModel does reads/writes on Dispatchers.IO; progress = busy status with cancel button (unchanged from R1).
- Suites after cleanup: core 232/232, app 103/103 PASS local.

## R1 continuation - Stage F: delivery vc8 / 2.1.1-r1
- APK: dailio-2.1.1-r1-vc8-debug.apk, versionCode 8, SHA-256 80a6126f415f958a5c14b80ec36da213dc4afc4dd047cc58d18024726569310a, 17,401,859 bytes, same dailio-debug keystore, cert SHA-256 664e7f97df6135684012da0991c59cb95e968b841b2c56d37aba0d8a61c53baf (matches vc5/vc6/vc7 via apksigner).
- Bundle: dailio-r1-import-vc8.bundle (HEAD 106d0c0), SHA-256 5c54b97bf97ae1b45c0fb0b8ccd289366baa54ab0a9517a1e0ee2f37024f4070, verified by fresh clone: core 232/232, app 103/103 PASS.
- Secrets scan of ALL 19 branch commits: no keystore file, no password strings (a mid-night mistake that committed them in two unpushed commits was caught and fixed by local history rewrite before any push; branch is fully clean).
- Drive: bundle uploaded (id 18u5HiyRy0xdASULv4MD-ZwrxCY2Dzpvc). APK NOT uploaded: Drive quota full (16,099,908,830 / 16,106,127,360 bytes, ~6.2 MB free < 17.4 MB needed). APK ready locally at /downloads/dailio-2.1.1-r1-vc8-debug.apk.

## Post-R1 phone-test fix: legacy import undo restored (vc9 / 2.1.2-r1)
- User GO (Dec 2): an import made with the old APK (payload `excel.batch.*` in the setting table) must be removable with one tap in vc8, then re-imported fresh.
- UniversalImportService: legacyBatches() lists `excel.batch.*` payloads (id, rowCount, backup file); undoLegacy(id) is byte-compatible with the pre-R1 payload: refuses on any later edit (a manually deleted row is skipped), deletes exactly the batch rows, drops the setting row, one transaction.
- ViewModel + panel: legacy batches listed under the R1 batches with their own confirm dialog; new key xi.undo_legacy in all 6 language packs. No empty-state hint, no preview-only label (not approved).
- Tests: LegacyImportUndoTest (5): listed separately from R1 batches, removes exactly its rows and keeps later work, refuses after edit and rolls back, skips a manually deleted row, refuses unknown id.
- Suites: core 232/232, app 108/108 PASS local (Robolectric/JVM, not CI).

## Post-R1 phone-test fix 2: kind review for UNKNOWN rows (vc10 / 2.1.3-r1)
- Phone-test finding: a file whose rows the engine cannot classify (state UNKNOWN, "kind unknown, never defaulted") showed "Needs your review" with no review path, and Confirm stayed disabled ("Nothing new to import"). User's real file mixes expenses and salary, so the review must set kind per row, not one blanket assignment (his GO, Dec 2 14:43, after stating the file has both).
- UniversalImportService.plan() takes kindOverrides (line -> INCOME/EXPENSE): an overridden UNKNOWN row becomes writable and runs through the SAME dedupe path; overrides never touch already classified rows.
- ViewModel: setKindOverride / setAllKinds + re-plan; UI lists every UNKNOWN row with Expense/Income buttons plus bulk "All expenses"/"All income"; rows stay listed with their assignment so bulk-then-fix-exceptions works. Keys xi.review.* in all 6 packs.
- Tests: ImportKindReviewTest (6): no override = stays out + confirm refuses; expense override writes EXPENSE; income override writes INCOME; mixed bulk+per-row; overridden rows dedupe against existing rows; override on classified row changes nothing.
- Suites: core 232/232, app 114/114 PASS local (Robolectric/JVM, not CI, not phone-tested).
