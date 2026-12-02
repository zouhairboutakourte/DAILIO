# R1 — Universal Import Engine: design note

Status: implemented on branch `dev/dailio/r1-import`. This note is the contract the code and tests follow.
Scope: R1 only. Out of scope (per brief §1): encryption/app lock, TRANSFER kind, multi-accounts,
subcategories, Hijri, dashboard widgets, monetization. Home screen unchanged.

## 1. Principles
- **Template-agnostic.** No hardcoded sheet name, currency, period rule, or transaction kind anywhere in
  import logic. The owner's workbook is one test case (fixture), never a default.
- **Never guess silently.** Confidence states gate everything: AMBIGUOUS and UNKNOWN rows are never
  auto-imported; they wait for explicit user confirmation. Unknown rows are never turned into expenses.
- **Structural rows are rejected, not counted.** Subtotals, totals, opening balance and carry-forward
  rows are detected and REJECTED — never counted as income or expense.
- **Additive data only.** v7 adds `import_batch` + `import_row`; the legacy `transactions` table and
  every earlier table stay untouched. Backup-before-upgrade stays automatic.
- **Offline.** No INTERNET permission. AI stays optional behind the existing `ParserPort`; import never
  needs it.

## 2. Architecture
```
app (Android, thin)                core (pure Kotlin, all logic, JVM-testable)
ExcelImportViewModel  ──────────►  UniversalImport        (orchestration)
ImportService (DB write)           ImportProfiles         (profile model + JSON + built-ins)
LedgerStore (v7 tables)            ImportNormalize        (text normalization)
                                   ImportClassify         (confidence + kind + rejection)
                                   ImportDates            (serial/text/month-year/day-order vote)
                                   ImportCsv              (delimiter + encoding detection)
                                   XlsxRead (existing)    (bounded safe OOXML reader, cached formula values)
                                   Dedupe (existing)      (fingerprint + occurrence index, + provenance)
```

## 3. Mapping profile (versioned JSON)
```json
{
  "schema": 1,
  "id": "dailio-budget-workbook",
  "name": "Dailio budget workbook",
  "sheetHints": ["depenses", "revenues", "dette", "daret"],
  "headers": {
    "date":        ["date", "التاريخ", "fecha", "tarikh"],
    "amount":      ["montant", "amount", "المبلغ", "flous"],
    "description": ["description", "libelle", "وصف", "wasf"],
    "category":    ["categorie", "category", "الفئة", "sinf"],
    "kind":        ["type", "nature", "النوع"]
  },
  "incomeColumns":  ["credit", "entree", "revenu", "دخل"],
  "expenseColumns": ["debit", "sortie", "depense", "مصروف"],
  "kindKeywords": {
    "INCOME":          ["salaire", "salary", "revenu", "income", "راتب", "دخل", "dkhol"],
    "EXPENSE":         ["depense", "expense", "masrouf", "مصروف", "شراء"],
    "SAVING":          ["epargne", "saving", "daret", "توفير", "ادخار"],
    "DEBT_PAYMENT":    ["dette", "debt", "قرض", "dayn", "سداد"],
    "CREDIT_PAYMENT":  ["credit", "khlass", "خلاص", "paiement credit"]
  },
  "rejectKeywords":  ["total", "sous-total", "subtotal", "solde initial", "opening balance",
                      "report", "carry forward", "المجموع", "رصيد افتتاحي"],
  "dateFormats":     ["d/M/uuuu", "uuuu-M-d"],
  "dayOrder":        "DMY",
  "decimalSeparator": ",",
  "currency":        null,
  "arabizi":         true
}
```
Rules: `schema` is the version (1 now); unknown fields are ignored (forward compatible); missing fields
fall back to the built-in generic defaults. Validation rejects bad ids, empty header maps, and unknown
kind names. Profiles serialize to/from JSON with the core's own minimal JSON (no new dependencies).
Built-in profiles: `generic-expenses`, `generic-bank-statement` (debit/credit columns), and
`dailio-budget-workbook` (shape of the owner's workbook, used by fixtures, never defaulted to).
Users can export their confirmed mapping as a new profile (id `user-*`) and re-import it later.

## 4. Confidence scoring (deterministic)
Per column mapping, per sheet candidate:
- Header match vs profile aliases: 0–50 (exact normalized match = 50; prefix/contains = 30; none = 0).
- Value pattern in the first 50 data rows (dates parse in the date column, amounts parse as positive
  numbers in the amount column): 0–30 proportional to the parsed share.
- Sheet-name hint match: +10.  Formula context (cached values present, consistent types): +10.
States: **CONFIRMED ≥ 85 · SUGGESTED 60–84 · AMBIGUOUS 40–59 · UNKNOWN < 40 · REJECTED** (structural).
Import executes only CONFIRMED mappings automatically; SUGGESTED is shown pre-selected for one-tap
confirmation; AMBIGUOUS and UNKNOWN require an explicit user choice and are never guessed.

## 5. Kind classification
Order: (1) explicit kind column keyword via profile; (2) separate income/expense columns (a row with a
value only in the income column is INCOME, only in the expense column is EXPENSE); (3) description/category
keyword via profile `kindKeywords`; (4) otherwise UNKNOWN (never defaulted). Sign conventions: negative
amounts are normalized to positive with kind flipped only when the profile declares a signed convention
(bank statement); otherwise a negative amount is AMBIGUOUS.

## 6. Subtotal / opening-balance rejection
A row is REJECTED when: its label matches `rejectKeywords` (normalized); or it repeats the running sum
of previous rows within rounding (detected over the amount column); or it has an amount but no date and
no description; or the sheet restarts with a "carry forward" of the previous sheet's total.
Rejected rows appear in the preview as rejected with the reason; they are never imported.

## 7. Normalization
NFKC; strip tatweel (ـ), Arabic diacritics (tanwin, harakat), invisible bidi marks (LRM/RLM/LRE/RLE/PDF,
ZWJ/ZWNJ isolates); map Arabic-Indic (٠-٩) and Persian (۰-۹) digits and Arabic decimal/thousands marks;
collapse whitespace; lowercase with ROOT locale; fold `é→e` etc. for alias matching (NFD strip marks).
Mixed-script cells are matched per-token. Arabizi labels (flous, khlass, masrouf, dayn, dkhol…) live in
profiles, not code.

## 8. Dates
- Excel serial: 1900 and 1904 epoch (workbook flag), existing `XlsxRead.serialToDate`, year bound 2000–2100.
- Text formats: profile list + built-ins (ISO, d/M/yyyy, d-M-yyyy, d.M.yyyy, month-year like "Oct 2026"
  → day 01).
- DD/MM vs MM/DD: consistency vote across the column — if every parsed date fits exactly one order, use
  it; if both orders fit everywhere or neither dominates, the column is AMBIGUOUS and the user picks.
- Missing date: row stays AMBIGUOUS ("choose a date or drop the row"), never today, never guessed.

## 9. CSV
Delimiter auto-detect among `, ; \t` (most consistent column count over the first 50 logical rows).
Encoding: UTF-8 (with BOM), Windows-1256, ISO-8859-6 detection by BOM, UTF-8 validity, then byte-profile
heuristic (Arabic byte ranges); the decoded preview shows the choice. Formula/CSV injection: values
starting with `= + - @` are quoted on export (existing `Csv.safe`) and neutralized on import for
execution contexts — imported as text, never evaluated.

## 10. Files and safety
- `.xlsm` explicitly rejected with a clear message. `.xls` (legacy binary) rejected (reader is OOXML-only).
- Formulas: cached values only (`XlsxRead` never evaluates); a formula cell without a cached value is an
  explicit row error ("no cached value — open and save the file in Excel first"), never 0.
- Zip bombs: existing bounds stay (12 MB file, 20k rows × 200 cols per sheet, entry count, expansion cap).
- Corrupt zip/XML: `XlsxException` with a user-readable message.
- R1.5: imports run in a single atomic DB transaction with progress callbacks (rows done / total) and a
  cancellation token; cancel or crash rolls back everything (existing failAfter crash test stays green).
  Target: 50k-row file measured and reported with the real machine and time in PROGRESS.md.

## 11. Data layer (v7, additive)
```sql
CREATE TABLE import_batch(
  id TEXT PRIMARY KEY,            -- uuid
  file_sha256 TEXT NOT NULL,
  file_name TEXT NOT NULL,
  profile_id TEXT NOT NULL,
  created_at TEXT NOT NULL,       -- ISO instant
  row_count INTEGER NOT NULL,
  undone INTEGER NOT NULL DEFAULT 0);
CREATE TABLE import_row(
  id TEXT PRIMARY KEY,            -- uuid
  batch_id TEXT NOT NULL REFERENCES import_batch(id),
  sheet TEXT NOT NULL,
  row_ref TEXT NOT NULL,          -- 1-based row number in the sheet
  raw_json TEXT NOT NULL,         -- normalized raw cell values
  tx_id TEXT,                     -- ledger row id when imported, NULL when rejected/skipped
  state TEXT NOT NULL);           -- CONFIRMED|SUGGESTED|AMBIGUOUS|UNKNOWN|REJECTED
```
Dedupe keeps the existing fingerprint + occurrence index and gains provenance: re-import of the same file
(same SHA-256) adds 0 rows (batch-level short-circuit + row-level fingerprints); legitimate repeats
(same date+amount, different day life) survive via the occurrence index. Undo stays per batch and keeps
its "rows edited → refuse" protection.

## 12. Testing plan
Fixtures A–Q generated programmatically (deterministic, synthetic, no real data):
A simple one-sheet · B multi-sheet · C Arabic · D French · E English · F weekly · G salary-cycle ·
H envelope · I debt+savings · J missing dates/ambiguous labels/duplicate-looking rows · K multi-currency ·
L formulas/empty rows/mixed date formats · M 50k rows · N malicious (injection, zip bomb, corrupt) ·
O mixed encodings/delimiters · P Arabizi/Arabic-Indic/RTL marks · Q merged cells + subtotals.
Acceptance: precision ≥95% and recall ≥90% on A–E; 0 double-count on B, L, Q; re-import 100% idempotent;
0 data loss in crash simulation; v6→v7 preserves all data. Property-based tests for money arithmetic and
dedupe (seeded, in core).
Virtual users: ≥10 independent synthetic personas, full end-to-end scenarios, one report each in
docs/virtual-users/.
