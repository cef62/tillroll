# 0120. Backup: mirror export, merging import, and restore by erase then import

- Status: accepted
- Date: 2026-12-16
- Step: 2E

## Context

ADR 0051 fixed the export layout and asked step 2E to write and read it. ADR 0040 and 0052 make the export the only
recovery when the data key is lost (`TillrollData.Opened.KeyLost`), and list what 2E must handle: move or delete a
receipt's files when its date changes, import only `YYYY/MM/*.json`, report bad files one by one, check duplicate ids
in the root files. The export goes to a folder the user picks with the Storage Access Framework, which may be a
cloud provider. The plan's gate: export, wipe, import with zero differences, and 500 receipts in under 30 s.

## Options considered

1. Export: a mirror that deletes every file the store does not have; or a mirror that deletes only files of expenses
   the store still has; or append only.
2. Import: replace the store with the folder; or merge without deleting.
3. Folder access: `DocumentFile` (needs `androidx.documentfile`, one provider call per child and property); or
   `DocumentsContract` directly (platform API, one query per folder).

## Decision

A new `:backup` module (lane 2E) over the frozen repository interfaces, with `Backup.export`, `scan`,
`Backup.import` and `restore`.

- **Export** writes the root files, then for each expense its attachments and then its JSON, so a cut-short export
  never lists a file it has not written. Root lists are sorted by id, so an unchanged store writes the same bytes.
  An attachment already in the folder with the same name and size is not rewritten: its bytes never change for an
  id. Files of an expense that moved month or lost an attachment are deleted, **only for expenses the store has**;
  files of any other id are never deleted, because they may be the only copy (a restore not yet imported, a fresh
  install exporting into the old folder).
- **Import** merges and never deletes. Expenses: last write wins on `updatedAt` (the phone's copy is kept when it
  is newer; the file wins a tie). Categories, accounts and budgets are added only when the store lacks their id.
  Attachments are added for expenses written or already equal, checked against size and SHA-256 by the store.
  Every bad file (unreadable JSON, unknown version or key, name or folder that disagree with the content, missing or
  damaged attachment, a Wallet duplicate under another id, a budget clashing on category and currency) becomes a
  `Problem` and the rest goes on. The same expense in two files: the newest `updatedAt` wins.
- **Restore** (after `KeyLost`): `scan` the folder first and stop, erasing nothing, if it holds no export; else
  `TillrollData.erase` (database, data key, attachment files), `open` a new store and import. `erase` is new in
  `:data`; the repository interfaces do not change.
- **Folder**: `BackupFolder` interface, `TreeFolder` over `DocumentsContract`, with one cached listing per folder and
  only the root and `YYYY/MM` folders walked. A provider that renames a new file (appends an extension) is renamed
  back. No new dependency.

## Consequences

- An expense deleted on the phone keeps its files in the folder and comes back on the next import (marked
  `ponytail:`). Tombstones fix that; Drive sync (phase 4) needs them anyway.
- An attachment damaged in place at the same size is not rewritten by export; import's SHA-256 check reports it.
- Merging by `updatedAt` relies on the phone's clock. Good enough for one phone; Drive sync must revisit it.
- The app still needs the UI: a folder picker with `takePersistableUriPermission`, an export action, and a restore
  screen on `KeyLost` that asks before erasing. That wiring is integration step 2Z's; the owner's phone check with
  the system picker and a real provider waits for it.
- The device test runs `TreeFolder` through a test documents provider, not a cloud provider; Drive and others may be
  slower than the measured times.
