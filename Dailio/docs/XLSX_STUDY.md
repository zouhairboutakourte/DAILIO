# XLSX study (no library added)
Goal: import and export .xlsx for the Excel Center, offline, small APK, no paid service.
Facts below come from general knowledge, not checked online in this run: verify versions and licenses before any decision.

| Option | Size / weight | Pros | Cons |
|---|---|---|---|
| A. Own minimal writer/reader (java.util.zip + XML, no dependency) | 0 KB library | No license, no APK growth, full control, easy to test on synthetic data | We maintain it; only simple sheets (text, numbers, dates), no styles beyond basics |
| B. FastExcel (MIT, small) for writing, fastexcel-reader for reading | small | Less code to maintain | New dependency; Android compatibility must be tested |
| C. Apache POI | very large | Full features | Too heavy for Android, long build times, known Android issues |

Recommendation: A for version 1 (export: one sheet per table with header row; import: read the first sheet, strings and numbers, show a preview and ask before writing, using the same duplicate detection as CSV). Revisit B only if users need styles or large files.
Decision needed from the user before any production code: A, B or keep CSV only.
