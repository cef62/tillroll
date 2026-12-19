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
- Review round 2 failed on 2 Major in the round 1 fixes: a merged `budgets.json` kept a replaced budget that
  clashed with its successor on category and currency, so a restore kept the old one; and carrying attachments from
  the checked scan dropped the ones whose file was missing (still syncing), orphaning the photo with no warning.
  Rule: when carrying data from the folder, carry what the file says (not what passed checks), and drop what clashes
  with the store on any unique key, not only on id. A Minor was deferred: in-place writes can damage a root file
  on disk full.
- Review round 3 failed on 1 Major: export read the old folder but ignored read errors, so one provider hiccup
  on `categories.json` or an expense JSON overwrote data found nowhere else. Rule: when a write depends on what was
  read first, a failed read blocks that write; it never counts as "empty".
- Review round 4 (the hard maximum) failed on 1 Critical from the round 1-2 carry logic: a carried attachment
  counted as "placed" even when its file was not at the new path, so a photo arriving late in the old month folder
  was swept as a stale copy. Fixed with two tests; the owner decides how to close the review. Rule: mark a file as
  moved only after checking that the new copy exists; a list entry is not a file.
- The owner asked for a scoped fifth round on the round 4 fix; it failed on 3 Major: a truncated or still-syncing
  file counted as the attachment, so the good copy was deleted. Fixed: a file counts only with the listed size.
  Rule: "the file exists" is never proof; check the size (or hash) the record promises before deleting the other copy.
- Round 6 (scoped, on the owner's word) failed on 2 Major: the size rule rejected every copy when the provider
  reports no size (SAF may not), orphaning a moved photo; and a short read from the store still counted as placed.
  Both now check the bytes actually read. Rule: a size the provider may omit is a hint; the bytes read are the proof.
- Round 7 (scoped, on the owner's word) failed on 1 Major: with unknown sizes the file at its own path was the
  first copy source and was rewritten onto itself, so a disk-full write could truncate the only copy. Fixed: a file
  already at its path is never rewritten; a candidate whose read fails is skipped. Rule: never write a file onto
  itself to "move" it.
- Copilot review after round 7 found three more: a provider rename-back that lands on "name (1)" was written to
  anyway; erase destroyed the key even if the database file survived; an older duplicate expense JSON was deleted
  while it was the only one listing a photo. Fixed with a host test for the last. Rule: when export deletes a file,
  everything that file referenced must be carried by what replaces it.
- Copilot's next pass: the same " (1)" rename for month folders, a valid empty export refused by restore, and
  renamed JSON files skipped without a problem. Fixed; the non-atomic import check is recorded in ADR 0120.
- Estimate vs actual: estimated half a day; about 4 hours of agent time over four review rounds, five CI rounds (one ktlint
  difference between the CLI and the Gradle plugin). The emulator run measured export 10.1 s and erase + restore
  6.1 s for 500 receipts (~107 MB).
