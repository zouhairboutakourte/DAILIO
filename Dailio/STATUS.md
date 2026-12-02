# DAILIO STATUS (branch dev/dailio/r1-import)

Labels: PASS local = run on the authoring machine (JVM). VERIFIED via GitHub Actions = not yet (branch not yet pushable — integration is read-only). NOT TESTED on phone = everything.

| Phase | What | Local result |
|---|---|---|
| A | Financial core + CoreBridge, equivalence with old calculator | PASS local |
| B | DB v2 additive: debts, daret, goals, notebook; backup; migration + rollback tests | PASS local (JDBC); Robolectric NOT RUN locally |
| C | DB v3: categories + monthly caps; exact 9 default names | PASS local |
| D | Local parser, Gemini-ready slot (no key, no network) | PASS local |
| E | CSV export/import (preview, all-or-nothing) | PASS local; DB part NOT RUN locally |
| F | DB v4: tasks, notification plan, daily reminder | PASS local (logic); Android part NOT RUN locally |
| G | New screens (10 tabs), dashboard model, settings | dashboard logic PASS local; Compose screens NOT COMPILED here |
| Excel | XLSX import (Apache POI), month-year date fix, preview + undo | core logic PASS local; UI Robolectric NOT RUN locally |
| Phase 0 | Backup exclusion rules, BootReceiver exported=false, manifest security tests | 7 new file-based tests written; NOT RUN locally (no SDK) |
| R1 | Universal import engine | IN PROGRESS |

Tests passing locally: core JVM 170/170 (kotlinc + JUnit 5 standalone, sqlite-jdbc).
App module: 107 tests (100 existing incl. Robolectric + 7 new manifest tests) — NOT RUN locally; they need Android SDK/Gradle (CI or build agent).
VERIFIED via GitHub Actions: NONE on this branch yet (push blocked, see PROGRESS.md).
NOT TESTED on phone: all of it, including upgrading a phone that already has Dailio vc6.
