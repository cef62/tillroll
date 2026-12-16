# 0051. Export layout v1: attachments, root files and a published JSON Schema

- Status: accepted
- Date: 2026-12-16
- Step: 2.0a
- Supersedes: 0006, file naming only (one image per receipt becomes any number of attachments); the folder-tree
  layout stands

## Context

ADR 0006 chose `YYYY/MM/<id>.jpg` and `YYYY/MM/<id>.json` per receipt, with `categories.json` and `settings.json` at
the root, and left the JSON schema to step 2.0a. Since then: an expense may have several files, some of them PDFs
(an invoice for reimbursement, an insurance policy), or none (a Google Pay payment); ADR 0040 asks to bound amounts
for JavaScript readers; a desktop dashboard (Phase 6) must read exports without the app.

## Options considered

1. Keep one `<id>.jpg` per expense and put other files elsewhere.
2. Name every attachment `<expense id>.<attachment id>.<ext>` beside the expense's JSON.
3. One folder per expense.

## Decision

Option 2. Layout v1, in the folder the user picks:

- `YYYY/MM/<expense id>.json`: `{"version": 1, "expense": {...}, "attachments": [...]}`, foldered by the expense's
  local purchase date (ADR 0050).
- `YYYY/MM/<expense id>.<attachment id>.<ext>`: each attachment's plain bytes; `ext` is `jpg`, `png` or `pdf` from
  its MIME type. The JSON lists each attachment's size and SHA-256.
- `categories.json`, `accounts.json`, `budgets.json` at the root, each `{"version": 1, "<name>": [...]}`.
  `settings.json` waits for the step that has settings.
- JSON shape: money as `{"minor": <integer>, "currency": "EUR"}` within ±(2^53 − 1); dates `YYYY-MM-DD`; instants
  ISO 8601 UTC with at most milliseconds; enums by name; every key always written, absent values as `null`.
- The JSON Schema is `docs/export/export-v1.schema.json` (draft 2020-12). `ExportSchemaTest` validates every file
  the app writes against it and checks that it refuses what the app's reader refuses.
- Readers refuse an unknown `version` and unknown keys. A new field means version 2 and a migration in the reader.

## Consequences

- One file per attachment keeps per-file sync (last write wins per file) and lets any tool open the PDFs and photos.
- Strict readers make a newer export unreadable by an older app on purpose: better a clear refusal than lost fields.
- Step 2E writes and reads this layout; its round trip must use these types (`ExpenseFile`, `CategoriesFile`, ...),
  so export and schema cannot drift apart.
