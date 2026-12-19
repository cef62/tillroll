# 2026-12-07 · Step 0C · Receipt set checker

- Expected: the plan allowed committing the photos to a private fixtures folder or keeping them outside git.
- Happened: the repository is public, so only the outside-git option is safe. The checker pins the set with a
  committed SHA-256 list and validates the CSV before the owner commits it.
- Root cause: the plan was written before the repository's visibility was known.
- Rule from now on: never commit personal data (receipts, notification dumps, card digits) to this repository; keep
  it outside git and commit only checksums or anonymised fixtures.
- Also: the first real run rejected 11 of 26 rows. The checker demanded exactly two decimals and a date on every
  receipt, and had no kind for hotels; real receipts have none of those guarantees. `--write` also pinned a set that
  still had errors. Rule: validate a data format against one real sample before handing it to the owner, and never
  write an output while the input has errors.
- Estimate vs actual: about 30 minutes, as planned; the photo collection itself is the owner's.
