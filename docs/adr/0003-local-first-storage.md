# 0003. Local-first: the app's private storage is the main store

- Status: accepted
- Date: 2026-12-07
- Step: 0B (seed, decided before the repository existed)

## Context

Receipts and payments are private. The owner wants the app to work fully offline and stay private, with cloud storage optional.

## Options considered

1. Cloud folder (Drive or Dropbox) as the main store.
2. A user-visible folder (Storage Access Framework) as the main store.
3. App-private storage as the main store, with optional mirrors.

## Decision

Option 3. An encrypted database and receipt images live in app-private storage. Export to a folder the user picks and, later, Google Drive are mirrors in the open layout of ADR 0006. Android auto backup is off.

## Consequences

Most private and fastest. Uninstalling without an export loses data, so export and backup must be easy and tested (step 2E).
