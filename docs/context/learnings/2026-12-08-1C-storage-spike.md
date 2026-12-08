# 2026-12-08 · Step 1C · Storage and security spike

- Expected: compare Room and SQLDelight on SQLCipher on paper, build one, about a day.
- Happened: both libraries built on AGP 9 + Kotlin 2.4.21 on the first CI run, so the spike measured both with the
  same device tests. Three things surprised:
  - SQLCipher 4.21 now ships an `androidx.sqlite` driver, so Room 3 (driver API only) works with it directly. The
    older guides that wrap SupportSQLite are out of date.
  - Android's own `SQLiteDatabase` deletes a database file it reads as corrupt by default; an encrypted file opened
    without its key looks corrupt. SQLCipher's handler skips the delete when a codec is present.
  - `DocumentFile.fromFile` always appends the mime type's extension (`x.json.json`), and real providers may too.
  - The first emulator workflow, set up by hand, hung waiting for the emulator; the standard emulator runner action
    replaced it.
- Root cause: library guidance moves faster than blog posts; framework defaults built for unencrypted databases.
- Rule from now on:
  - Check the current release of every security library (Maven Central, release notes) before choosing an API.
  - Never open the database file with the framework SQLite or a default error handler; pass a no-op handler in any
    tool that probes the file.
  - Export code checks the created file's name and renames it back when a provider changed it.
  - Run emulator jobs with `reactivecircus/android-emulator-runner`, not a hand-rolled boot loop, and put a timeout
    on every wait.
- Review: round 1 failed on one Major: the draft ADR said the two libraries' timings were "within noise", written
  before the numbers came in; the numbers showed Room slower on bulk inserts. Rule: write measured claims in an ADR
  only after the run that measures them, and quote the numbers.
- Estimate vs actual: estimated one day; done in about 4 hours of agent time, about half of it waiting on CI.
