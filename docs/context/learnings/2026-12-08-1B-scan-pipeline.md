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
- Estimate vs actual: no estimate in the plan; about 3 hours of agent work to the PR. The gate run waits on 0C.
