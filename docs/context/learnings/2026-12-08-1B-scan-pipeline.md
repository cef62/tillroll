# 2026-12-08 · Step 1B · Scan pipeline spike

- Expected: build the scanner screen, run it on the 0C set and report accuracy in one go.
- Happened: the 0C set was not ready (ADR 0012), so the pipeline, parser v0 and harness were built first and the
  accuracy gate waits for the photos. The sandbox cannot build Android, so the parser was developed in a throwaway
  JVM Gradle project that points at the `:shared` receipt sources and runs ktlint the same way; only CI builds the APK.
  A synthetic US receipt then exposed a parser bug: address words ("STREET") rejected the shop line
  "MAIN STREET PHARMACY". Address words now reject a line only when it has a number.
- Root cause: shop names and addresses share words; the rule was written from Italian addresses only.
- Rule from now on:
  - Keep pure parsing logic in `:shared` `commonMain` so it can be built and tested without the Android SDK.
  - Write each parser fixture for both countries before trusting a rule.
  - OCR output of real receipts is personal data: keep it next to the photos, outside git.
- Review: round 1 failed with 3 Major findings, all in the harness: it could not read CSVs that the 0C checker
  accepts (totals like `83.5` or `1656`, a byte order mark, an empty date). Root cause: the harness was written from
  the 0C format in the open PR, not the version merged to `main`. Rule: when two parallel PRs share a file format,
  test against the version on `main` and rebase before review. 8 of 9 Minor findings fixed (parser and harness ones
  with regression tests; scripts, git ignore and file naming checked by hand); skewed-row matching deferred (ADR
  0020). Round 2 passed with 6 Minor findings, all fixed: the round-1 fixes for dotted times
  and expiry words were too broad or too narrow. Rule: a fix to a heuristic gets a test for what it must still not
  match, not only for the case that failed.
- Estimate vs actual: no estimate in the plan; about 3 hours of agent work to the PR. The gate run waits on 0C.
