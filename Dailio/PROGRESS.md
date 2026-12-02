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

## In progress
- R1.1 design note (docs/R1_IMPORT_DESIGN.md).

## Blockers
1. GitHub push read-only → branch delivered as bundle at the end; CI deferred.
2. Debug keystore + passwords not in the sanitized tree (REDACTED-SET-LOCALLY) → locally signed APK
   impossible here; to be coordinated with the build agent holding dailio-debug (cert valid to 2054).
