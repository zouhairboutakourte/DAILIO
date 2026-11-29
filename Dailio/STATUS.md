# DAILIO STATUS (branch dailio/integration)

Labels: PASS local = run on the authoring machine (JVM). VERIFIED via GitHub Actions = not yet. NOT TESTED on phone = everything.

| Phase | What | Local result |
|---|---|---|
| A | Financial core + CoreBridge, equivalence with old calculator | PASS local |
| B | DB v2 additive: debts, daret, goals, notebook; backup; migration + rollback tests | PASS local (JDBC); Robolectric NOT RUN |
| C | DB v3: categories + monthly caps; exact 9 default names | PASS local |
| D | Local parser, Gemini-ready slot (no key, no network) | PASS local |
| E | CSV export/import (preview, all-or-nothing) | PASS local; DB part NOT RUN |
| F | DB v4: tasks, notification plan, daily reminder | PASS local (logic); Android part NOT RUN |
| G | New screens (10 tabs), dashboard model, settings | dashboard logic PASS local; Compose screens NOT COMPILED here |

Tests passing locally: core 91 + app-side pure 20 = 111. See PROOF.md.
VERIFIED via GitHub Actions: NONE yet. The first Actions run is the first time Gradle, the Compose screens, the manifest and the Robolectric tests are built.
NOT TESTED on phone: all of it, including upgrading a phone that already has the old Dailio.
