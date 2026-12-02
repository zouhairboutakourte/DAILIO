# R1 Final Report - Universal Import Engine

Branch: dev/dailio/r1-import
HEAD: 79158cc214c91a1dbfc5d459e9e83fa562c6e0aa
Baseline: vc6-local-baseline (ea37cff) + date-fix patch (SHA-256 85458c6b...2e verified at Phase 0)
Date: 2026-12-02 (overnight run, sandbox, no phone)

## Verdict
- R1 import engine (core): READY - 226/226 JVM tests pass, fixtures A-Q acceptance met, 12 virtual users pass.
- The app as a whole: NOT READY for phone install until the build agent compiles the app module,
  runs its 107 tests (+ new R1.4 files) and builds the APK. Those steps are impossible in this
  sandbox (no Android SDK, JDK 11 only) and are labelled NEEDS-BUILD-AGENT, not claimed.

## Exact changes (53 files, +2899/-32)
### Phase 0 (safety)
- .github/workflows/build-dailio.yml (NEW): runs on dev/dailio/** and PRs; tests always; APK artifact
  only when DAILIO_DEBUG_* repo secrets exist (no signing change).
- app/src/main/AndroidManifest.xml: dataExtractionRules + fullBackupContent, BootReceiver exported=false.
- app/src/main/res/xml/backup_rules.xml, data_extraction_rules.xml (NEW): DB + backup JSON excluded
  from Google Auto Backup.
- app/src/test/java/com/dailio/app/ManifestSecurityTest.kt (NEW, 7 tests).
- STATUS.md, KNOWN_LIMITATIONS.md: real counts, XLSX support noted.
- PROGRESS.md (NEW): running log, versionCode 3/2.0.1 vs 2.1.0-design/6 reconciled (vc7 / 2.1.0-r1).

### R1.1 Design
- docs/R1_IMPORT_DESIGN.md (NEW): profile JSON schema v1, scoring (50/30/10/10; CONFIRMED>=85,
  SUGGESTED 60-84, AMBIGUOUS 40-59, UNKNOWN<40, REJECTED), classification + rejection rules.

### R1.2 Core engine (all NEW in core/src/main/kotlin/com/dailio/core/)
- MiniJson.kt, ImportNormalize.kt (NFKC, tatweel, diacritics, RTL marks, Arabic-Indic/Persian digits,
  arabizi), ImportProfile.kt (built-ins generic-expenses, generic-bank-statement,
  dailio-budget-workbook; versioned JSON import/export), ImportClassify.kt, ImportDates.kt
  (serial 1900/1904, text formats, month-year, DD/MM vs MM/DD vote, AMBIGUOUS when undecidable),
  ImportCsv.kt (delimiter auto-detect, UTF-8 BOM, windows-1256, ISO-8859-6), UniversalImport.kt
  (candidate scoring, bestCandidates, parseSheet, injection neutralization, .xlsm refused).
- Tests: ImportNormalizeTest, ImportProfileTest, ImportDatesTest, ImportCsvTest, UniversalImportTest (34).

### R1.3 Data layer
- LedgerSchema.kt: V7 adds import_batch + import_row (file SHA-256, sheet, profile id, row ref,
  raw JSON, tx id, state). Legacy transactions table untouched.
- FinanceDatabase.kt: DATABASE_VERSION 7.
- Backup.kt: SCHEMA 7 (schema-6 files still accepted), TABLES += import tables.
- Tests: LedgerMigrationV7Test (5, JDBC v6->v7 data preserved), BackupTest literal follows SCHEMA.

### R1.4 UI/Service
- app/.../data/UniversalImportService.kt (NEW), app/.../ui/ExcelImportViewModel.kt (NEW,
  StateFlow + Dispatchers.IO, cancel), app/.../ui/ExcelImport.kt: new ExcelImportPanel
  (file -> sheets -> mapping w/ confidence+state -> confirm -> currency + period rule -> preview ->
  confirm -> undo). Old panel kept as ExcelImportPanelLegacy; its 5 UI tests unchanged except the name.
- The 4 hardcoded links removed from the ACTIVE flow (sheet "Dépenses", MAD-only, everything-EXPENSE,
  MonthlyFromDay(27)).
- PacksImport.kt: 17 new xi.* keys x 6 languages (ar, ary, ary-Latn, fr, en, es).
- app/build.gradle.kts: lifecycle-viewmodel-compose:2.8.7.

### R1.5 Performance + fixtures
- XlsxRead.kt: Limits (defaults unchanged, LARGE opt-in).
- ImportFixtures.kt + ImportFixturesTest.kt (16 tests, A-Q): precision/recall A-E = 1.0/1.0;
  0 double-count on B/L/Q; re-import idempotent; N malicious refused (injection neutralized,
  zip bomb capped, corrupt refused); O encodings; P arabizi/digits/RTL; Q subtotals rejected.
- Fixture M (50,000 rows): single parseSheet ~5-16 s, full candidate selection ~26 s
  (JDK 11.0.30 shared sandbox). Device numbers NEEDS-PHONE.

### Virtual users (5.3)
- VirtualUsersR1Test.kt (NEW): 12 personas end-to-end; docs/virtual-users/ index + 12 reports, all PASS.

## Test results (honest labels)
- UNIT TESTED (JVM, this sandbox): core 226/226 PASS (baseline 170 -> +56: engine 34, migration 5,
  fixtures 16, virtual users 1).
- INTEGRATION TESTED (JDBC, real SQLite): v6->v7 migration preserves data; backup/restore schema 7
  keeps import_batch/import_row counts; re-import adds 0 rows; undo-batch path exercised in fixtures.
- MOCK TESTED: none new (engine is pure; no mocks used).
- NEEDS-PHONE: device performance on 50k rows, RTL rendering, contentDescription, real-file picker flow.
- APP MODULE (build agent, Android SDK): compiled and ran - 107/107 PASS (25 suites). The suite IS
  Robolectric-based (robolectric:4.14.1, app/build.gradle.kts:47; 18 test classes including
  LedgerMigrationAndroidTest with @RunWith(RobolectricTestRunner)). Two build fixes were needed and
  committed (5274907): a smart-cast compile error in UniversalImportService and v6->v7 schema
  expectations in 4 tests. An earlier claim of "no Robolectric anywhere" was a buggy grep - wrong,
  corrected here. The JDBC LedgerMigrationV7Test (5) complements, not replaces, this.

## Problems fixed during R1
- Kind-keyword precedence: specific kinds (debt/credit/saving) now win over generic EXPENSE.
- Candidate tie-break by mapping completeness; bestCandidates preselection.
- java.time month-name parsing is case-sensitive: capitalized fallback added in ImportDates.monthYear.
- Running-sum rejection now requires a blank label (no false rejection of real rows).
- BackupTest literal now follows Backup.SCHEMA (no future drift).

## Problems remaining / stopped
- SAVING / DEBT_PAYMENT / CREDIT_PAYMENT rows are classified and shown in preview but held from
  writing (they need a destination picker - daret goal, debt, or credit). Never re-labelled EXPENSE.
  This is a deliberate scope stop, logged here and in KNOWN_LIMITATIONS.md.
- GitHub push read-only in this environment: CI could not run; branch delivered as a git bundle.
  3.1 (push backup) and the Actions artifact depend on the push path sorted with the user.
- Property-based money/dedupe tests: covered by deterministic fixture/virtual-user assertions instead
  (no property library in the offline toolchain).
- No app-level tests exist yet for the R1.4 import panel / ViewModel / UniversalImportService.confirm
  path; coverage there is core-level only (UniversalImportTest, LedgerMigrationV7Test,
  ImportFixturesTest, VirtualUsersR1Test). A Robolectric test for confirm() was proposed and is held
  pending the user's decision.

## APK
- Not built in this sandbox. No link exists; none is claimed. Package must stay com.dailio.app,
  versionCode 7, versionName 2.1.0-r1 (per PROGRESS.md reconciliation). The signed debug APK with the
  original dailio-debug key is to be produced by the build agent from HEAD 79158cc214c91a1dbfc5d459e9e83fa562c6e0aa; record its SHA-256
  there. A GitHub Actions artifact URL only exists after the user pushes the branch.

## Phone-test checklist (Darija)
1. قبل والو: دير Backup من التطبيق اللي عندك دابا (Settings -> Backup) و خبّظ الملف.
2. نزّل الـ APK الجديد و install-يه. الـ package كيبقى نفسو: com.dailio.app (تحديث عادي، ماشي تطبيق جديد).
3. حل التطبيق، سير لـ Import، و اختار ملف Excel ديالك الحقيقي (الـ workbook ديالك).
4. شوف الـ preview: تحقق من الـ mapping المقترح و الثقة ديالو، شوف التصنيف (INCOME / EXPENSE /
   SAVING / DEBT / CREDIT)، confirm-ي الحوايج اللي متهيأ ليك، و جرّب undo ملي تسالي.
5. تأكد بلي المجموع ديال المصاريف و المداخيل مطابق للي فالملف ديالك (بلا ما يتعاود والو).
6. سد التطبيق و حلّو من جديد: تأكد بلي المعطيات باقية و ما ضاع والو.
7. عاود نفس الاستيراد بنفس الملف: خاصو يزيد 0 سطر جديد.
8. إيلا لقيتي شي حاجة غالطة: دير undo ديال الـ batch، و سجّل شنو وقع باش نصلحو.
