# 0141. Parsing rules: one JSON file, signed with the release key, refreshed from a fixed pre-release

- Status: accepted
- Date: 2026-12-16
- Step: 3B

## Context

The plan's top risk is Google changing Wallet's notification text, which silently stops Google Pay capture. The
mitigation is parsing rules in a data file the app can refresh without a new APK, and step 3B's gate requires that
a tampered rules file is rejected. Lane 2A writes the parser and owns the rules' content. The repository is public
and the release key lives in GitHub secrets (ADR 0070).

## Options considered

1. Key: a new rules signing key (embedded public key, new secret, another key for the owner to keep), or the
   release APK key, whose certificate the app already knows at runtime from its own package.
2. Who signs: CI on every merge to `main`, or CI on a tag the owner pushes, as for app releases.
3. Where the app fetches it: the repository's raw files, or a fixed GitHub pre-release named `rules`.

## Decision

- `rules/rules.json` is one JSON object. `format` (now 1) and `version` (grows with each publish) belong to the
  updater; everything else (for now `wallet`) belongs to the parsers. The APK bundles it as the asset `rules.json`.
- A tag `rules-vN` runs `.github/workflows/rules.yml`: it checks `version` is N, signs the file with the release key
  (`scripts/sign-rules.sh`: SHA256withRSA, detached `rules.json.sig`, verified against the certificate before
  upload) and replaces both assets on the pre-release `rules`.
- The app fetches `releases/download/rules/rules.json` and `.sig` during each update check. It keeps a download only
  when the signature checks against one of its own signing certificates, the format is one it knows, and the version
  is higher than the rules in use. Signatures are checked again on every load. The rules in use are the newer of the
  bundled copy and the valid download (`RulesStore.current()`). The parsers pass their own check of the full text
  (`AppUpdater.get(…, acceptRules)`): a signed file they cannot read is refused on download and ignored on load, so
  it never replaces a working bundled copy. The Android app passes `WalletRules.parse` (lane 2A) as that check,
  and the Wallet listener reads its rules through the same updater (`Updates.get(context).rules()`), re-parsing
  them when a refresh changes the version.

## Consequences

- No new key or secret. Debug, throwaway and release builds each trust only rules signed with their own key, so the
  emulator check signs with its throwaway key.
- Publishing rules is the owner's act (a tag), like a release. Anyone who can push a tag can publish rules; the same
  people can already publish an APK.
- A valid but older file cannot roll the rules back, and a file in a newer format is ignored until an app update
  understands it.
- Rotating the release key would need a new rules trust root: rules would have to be signed by the key the
  installed apps have.
