# 0008. Google Drive in v1.1; Dropbox out of scope

- Status: accepted
- Date: 2026-12-07
- Step: 0B (seed, decided before the repository existed)

## Context

Sync between devices, and later a dashboard, needs a shared folder. The owner dropped Dropbox.

## Options considered

1. Google Drive with the `drive.file` scope.
2. Google Drive app data folder.
3. Dropbox App folder.

## Decision

Option 1, in v1.1 (Phase 4), mirroring the ADR 0006 layout. `drive.file` is a non-sensitive scope and the folder stays visible to the user. Dropbox is not planned.

## Consequences

v1 ships with folder export only. The sync code sits behind an interface so another provider can be added later.
