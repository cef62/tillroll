# 2026-12-07 · Step 0C · Receipt set checker

- Expected: the plan allowed committing the photos to a private fixtures folder or keeping them outside git.
- Happened: the repository is public, so only the outside-git option is safe. The checker pins the set with a
  committed SHA-256 list and validates the CSV before the owner commits it.
- Root cause: the plan was written before the repository's visibility was known.
- Rule from now on: never commit personal data (receipts, notification dumps, card digits) to this repository; keep
  it outside git and commit only checksums or anonymised fixtures.
- Estimate vs actual: about 30 minutes, as planned; the photo collection itself is the owner's.
