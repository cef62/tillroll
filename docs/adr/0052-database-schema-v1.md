# 0052. Database schema v1 in `:data`, lost-key handling and no device transfer

- Status: accepted
- Date: 2026-12-16
- Step: 2.0a

## Context

ADR 0040 picked Room 3 on SQLCipher with a Keystore-wrapped data key and left to this step: the exported schema with
migration tests, one app-wide key created under a lock, detecting a lost key instead of starting empty, and
`dataExtractionRules`. The plan wants one Gradle module per lane.

## Options considered

1. Annotate the domain classes with Room annotations.
2. Separate entities with plain SQLite columns, mapped to the domain in `:data`.

## Decision

Option 2, in a new `:data` module (KMP Android library) that implements the `:shared` repository interfaces.

- Tables `expense`, `attachment`, `category`, `account`, `budget`. Money as two columns (minor units, ISO code), dates
  as ISO text (sorts by date, so a month is a range query), instants as epoch milliseconds, enums by name. The
  database reads without the app.
- Indexes: expense by `date`, `at`, `status`; unique `(source, sourceRef)` against a duplicate Wallet notification;
  unique `(categoryKey, currency)` on budgets, where `categoryKey` is `""` for the overall limit because SQLite's
  unique index ignores NULLs. Attachments cascade from their expense. Expenses have no foreign key to category or
  account: those are archived, never deleted, and an import may bring expenses first.
- Writes to tables with a second unique index use update-then-insert in a transaction, not Room's `@Upsert` (turns
  a unique conflict into an update of a missing row, a silent no-op) or `REPLACE` (deletes the old row and cascades
  to its attachments).
- The schema is exported to `data/schemas/` and committed; `scripts/gate.sh` fails when the build changes it, so a
  schema change cannot land without a version bump. Migration tests start with version 2 (there is nothing to
  migrate from yet).
- `TillrollData.open` creates the key only when no database file exists. With a database and no key, or a key that
  does not open it, it returns `KeyLost` and touches nothing; the app must offer an import from the export.
- Attachment files: AES-256-GCM in `noBackupFilesDir/attachments`, keyed by bytes 32-63 of the data key, attachment
  id as associated data; checked against their SHA-256 on add and read. Rows are written after the file and deleted
  before it, so a crash leaves at worst an unreachable encrypted file.
- `androidApp` declares `dataExtractionRules` that exclude every domain from cloud backup and device transfer.
- Spike 1C (`spikes/storage`, its workflow and device script) is deleted; `DataKey` and the file vault moved here.
  The `data-device` workflow runs the `:data` device tests on an API 35 emulator.

## Consequences

- Every column change is a migration plus a migration test, starting from the committed `1.json`.
- `KeyLost` covers any failure to open, so a future migration bug would also show as "key lost"; nothing is deleted
  either way, and the reason string tells them apart.
- No sweep of orphaned attachment files yet (marked `ponytail:`); add one if they appear.
- The SAF export code from the spike lives only in git history (`7c0c66c`); step 2E restores what it needs.
