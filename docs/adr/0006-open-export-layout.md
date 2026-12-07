# 0006. Open export layout: one image and one JSON file per receipt

- Status: accepted
- Date: 2026-12-07
- Step: 0B (seed, decided before the repository existed)

## Context

Exports, backups, Drive sync and a future dashboard should read the same format, without the app.

## Options considered

1. Export the SQLite database file.
2. A zip of the database and images.
3. A folder tree with one `id.jpg` and one `id.json` per receipt.

## Decision

Option 3: `YYYY/MM/<id>.jpg` and `YYYY/MM/<id>.json`, plus `categories.json` and `settings.json` at the root. The JSON schema is defined and frozen in step 2.0a.

## Consequences

Readable by any tool. Per-file records sync with few conflicts (last write wins per receipt). Optional per-file encryption can be added without changing the layout.
