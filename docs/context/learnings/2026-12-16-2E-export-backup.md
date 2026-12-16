# 2026-12-16 · Step 2E · Export, import and restore

- Expected: export and import over the frozen interfaces, a device round trip of 500 receipts, about half a day.
- Happened: the engine and its host tests were written and run in the sandbox first (a throwaway JVM Gradle project
  over the domain and `:backup` sources), then the device tests went to CI. Things that needed a decision, not code:
  - A mirror export that deletes what the store lacks would wipe the backup when a fresh install (after a lost key)
    exports before it imports. The first fix (delete only files of expenses the store has) was not enough.
  - The frozen interfaces had what export needs (`all()`, `list(expenseId)`, `observeAll().first()`), but restore
    needed a way to drop an unreadable database and its key: `TillrollData.erase`, added to `:data`.
  - A real SAF tree cannot be granted to a test without the picker. A documents provider in the device test app
    gives `TreeFolder` the real `DocumentsContract` calls; it appends extensions on create, like some providers, so
    the rename-back path runs every time.
  - A provider may report no size: sizes are nullable, and a missing size never rejects an attachment.
- Root cause: backup code decides what may be deleted, and the dangerous case (restore) is the rare one, so the safe
  rule had to be designed before the code, not found in a test.
- Rule from now on:
  - Code that deletes user files deletes only what it can prove is a stale copy of data it still holds.
  - Test SAF code through a documents provider in the test app, not `DocumentFile.fromFile`.
  - Mutate the logic once (flip the guard, drop the check) and see a test fail before trusting the suite.
- Review: round 1 failed on 2 Critical. Export rewrote the root files with only the store's entries, so a fresh
  install exporting into the old folder dropped the old categories, accounts and budgets. And export deleted an
  attachment file whose expense the store had but whose attachment it lacked: exactly the state an import leaves
  when `add` fails (disk full), so the only copy of the photo went. Two Minors fixed too: one unreadable attachment
  aborted the whole export; a cancelled restore left a partial store that opened as normal. Rule: an export reads
  the folder first and only ever adds to it; it deletes nothing but its own older copy of a file it just rewrote.
- Estimate vs actual: estimated half a day; about 3 hours of agent time to round 2, three CI rounds (one ktlint
  difference between the CLI and the Gradle plugin). The emulator run measured export 10.1 s and erase + restore
  6.1 s for 500 receipts (~107 MB).
