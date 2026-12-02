# DAILIO Feature Map (state at commit after V1)
Evidence labels: PASS local / VERIFIED via GitHub Actions / NOT TESTED on phone / Design Concept.
No GitHub push was approved, so nothing is VERIFIED via GitHub Actions. Nothing is tested on a phone.

| Area | Feature | Status | Evidence |
|---|---|---|---|
| Foundation | Currencies (42, decimals 0/2/3), Amount, parser, formatters, manual FX | done | PASS local |
| Foundation | UserProfile (language, region, currency, week start, period, budget mode), existing install keeps old behavior | done | PASS local |
| Foundation | PeriodRule: calendar month, from day N, weekly, bi-weekly, every N months, custom | done | PASS local |
| Foundation | Budget optional (NONE by default), all stats work without it | done | PASS local |
| Data | DB v5 (8 additive tables) and v6 (planner), old `transactions` untouched, .bak before upgrade | done, synthetic DBs only | PASS local |
| Languages | ar, ary (Darija), ary-Latn, fr, en, es; key coverage + placeholder parity test | done; es and Darija need native review | PASS local |
| UI | Setup/Settings profile editor, all tabs translated, RTL | done | PASS local, NOT TESTED on phone |
| Backup | JSON file + SHA-256, verify, restore into empty app only, all-or-nothing | done | PASS local |
| Dashboard | 5 cards, insights (category share, daily bars, average, projection, vs previous, biggest, no-spend days) | done | PASS local |
| Planner | Habits (streak, weekly target), calendar events with repeat, tasks | done | PASS local |
| Assistant | Local rule-based Q&A, read-only, 6 languages | done | PASS local |
| Virtual Users | 60 synthetic users x 10 checks | 60/60 | PASS local (docs/VIRTUAL_USERS.md) |
| Excel Center | XLSX report export, no external library: Summary, Categories (+pie chart, +Actual vs Budget only if budget on), Trends (+column chart), Transactions; currency decimals, symbol/code, date order, RTL sheets, SUM/difference formulas. XLSX import is NOT built (CSV import exists). | done (export) | PASS local; opened and read back with openpyxl and LibreOffice in the sandbox; NOT TESTED in Excel or on phone |
| News | Optional switch in Settings, OFF by default; tab appears only when on; no network, no data access. In this version the tab is a placeholder (no news source). | done as switch/placeholder | PASS local |
| Hardening | Manifest test: no INTERNET, no storage/location/contacts/camera/mic permissions; only POST_NOTIFICATIONS and RECEIVE_BOOT_COMPLETED. Restore only into empty DB. All writes confirmed by user. | done | PASS local |
| CI | GitHub Actions run | NOT VERIFIED: no token approved, GitHub not connected, nothing pushed | n/a |
| CSV/reminders | follow the profile currency (decimals, code); MAD keeps old output | fixed | PASS local |
