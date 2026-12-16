# 0071. Debug builds: `app.tillroll.debug` with a fixed CI debug key

- Status: accepted
- Date: 2026-12-16
- Step: 3A

## Context

Each CI run signed the debug APK with a fresh key, so installing a newer CI build over an older one failed with
`INSTALL_FAILED_UPDATE_INCOMPATIBLE` and the owner had to uninstall and lose app data (ADR 0011). Debug and release
builds also shared the id `app.tillroll`, so a debug build could not sit next to the release the owner uses daily.

## Options considered

1. Commit a debug keystore to the repository.
2. Keep one debug keystore in a GitHub secret (`DEBUG_KEYSTORE_BASE64`) and use it in CI.
3. Debug builds keep `app.tillroll`, or get the suffix `.debug`.

## Decision

- Option 2. `scripts/make-signing-keys.sh` makes it with AGP's standard settings (password `android`, alias
  `androiddebugkey`). It is not a real secret, but the public repository never carries keys.
- Debug builds use `applicationIdSuffix = ".debug"` and the label "Tillroll debug". Release keeps `app.tillroll`.

## Consequences

- CI debug builds from this repository update in place and keep data. Fork and Dependabot PRs get no secrets, so
  their APKs still have a one-off key.
- The first debug build after this change installs as a new app: debug data under `app.tillroll` stays with
  whatever is installed there.
- The spike 1A logger (PR 8) is installed as `app.tillroll` with a one-off debug key, so the first release APK
  cannot install over it: uninstall it only after its log is pulled.
- `adb run-as` commands for debug builds use `app.tillroll.debug`.
