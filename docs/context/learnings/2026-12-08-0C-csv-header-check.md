# 2026-12-08 · Step 0C · Receipt CSV header check

- Expected: two adversarial review rounds on the receipt checker would catch its input edge cases.
- Happened: Copilot's review of #6 found, after it was merged, that a renamed or missing column (`data` for `date`) read as
  empty values, so a set with no dates passed and could be pinned.
- Root cause: the checker validated values, not the header; an empty value is legal for `date`, which hid the gap.
- Rule from now on: any script that reads a CSV checks the header against the required columns first, and an
  "empty is allowed" field gets a test where the column is missing.
- Estimate vs actual: 15 minutes, as expected.
