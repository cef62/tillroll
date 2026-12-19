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
- First run on the 26 real receipts (12 IT, 14 US), photos taken with the phone camera, no scanner:
  - v0: IT total 10/12, date 7/12, shop 9/12; US total 11/14, date 12/14, shop 8/14. Slowest scan to result 2.7 s.
  - Failures by cause: OCR misread label words (`Iotal`, `TAPORTO PAGATO`) so no label matched and the largest
    amount won (3); damaged dates (doubled or dropped separator, `2826` for 2026, `17: 46`) (4); logo names split over
    two lines or `0` for `O` (4); a US total labelled `Payment` (1); OCR misread digits in a total or date (2); a
    document that is not a shop receipt and a bill paid with currency conversion (3); mistakes in the
    ground truth (3, confirmed and corrected by the owner).
  - After generic OCR-robustness rules (ADR 0020) and the ground-truth corrections: IT total 11/12, date 10/12,
    shop 10/12; US total 13/14, date 12/14, shop 11/14. IT date is one receipt under the gate; the owner waived it
    (ADR 0021).
  - Real receipt text must not reach the repo, not even as test strings: review round 3 found real amounts, times
    and a shop from the set in tests and comments; they were replaced with invented ones.
  - Raw 12 MP photos take about 2 s, almost all decoding; the scanner's cropped JPEG took 0.33 to 0.40 s.
- Root cause (accuracy): v0 matched label words exactly, but OCR on raw photos misreads single letters in them.
- Rule from now on: test parser rules against OCR misreads, not only clean text; measure on the input the app will
  really get (scanner output), and keep receipts and other documents apart in the set.
- Estimate vs actual: no estimate in the plan; about 3 hours of agent work to the PR. The gate run waits on 0C.
