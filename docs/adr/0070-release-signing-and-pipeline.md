# 0070. Release pipeline: tag-driven signed APK, key in GitHub secrets, R8, changelog per version

- Status: accepted
- Date: 2026-12-16
- Step: 3A

## Context

ADR 0010 ships a signed APK from GitHub Releases. The step 3A gate: a tagged build installs over the previous one
and keeps all data, and the shrunk build passes the end-to-end test. The owner has `openssl`, `adb` and `gh` on a
Mac but no JDK, so `keytool` is not available. The repository is public.

## Options considered

1. Keystore made with `keytool` (needs a JDK on the owner's Mac) or in the agent sandbox (the private key would
   pass through a machine the owner does not control).
2. PKCS12 keystore made with `openssl` on the owner's Mac by a script that also uploads it with `gh secret set`.
3. Version from a property in the repository, or from the git tag.
4. Build an AAB as well (Play), or APK only.

## Decision

- Option 2: `scripts/make-signing-keys.sh` makes a 4096-bit RSA key (alias `tillroll`, 30 years) into
  `~/tillroll-keys`, uploads `RELEASE_KEYSTORE_BASE64` and `RELEASE_KEYSTORE_PASSWORD`, and refuses to run again
  once a release key exists. The owner keeps an offline backup. Keys never enter the repository.
- Version from the tag `vX.Y.Z`, passed as `-Ptillroll.version`. `versionCode = X * 1_000_000 + Y * 1_000 + Z`,
  so it only grows while versions grow. No tag means `0.0.1` (versionCode 1, as before this step).
- `.github/workflows/release.yml` on a tag: reads the `## [X.Y.Z]` section of `CHANGELOG.md` (fails without one),
  builds the release APK with R8 (`isMinifyEnabled`, `isShrinkResources`), installs the previous GitHub Release on
  an emulator, plants a file in app storage, updates to the new APK, checks the file and `firstInstallTime` survived
  and the app starts without a crash (`scripts/upgrade-check.sh`), then publishes `tillroll-X.Y.Z.apk`, its
  `.sha256` and the signing certificate SHA-256 as a GitHub Release. Before the first release, the "previous" build is
  the same commit built as 0.0.1 with the same key.
- The same workflow runs on PRs that touch the app or build, with a throwaway key and nothing published.
- APK only. No AAB until Play (step 3C) is back in scope.

## Consequences

- Losing the release key or its password ends updates for every installed copy (ADR 0010).
- Until a database exists (2.0a) the "data" in the update check is a planted file, and until the end-to-end test
  exists (2Z) the shrunk build is checked by launching it. 2Z must run its test against the R8 build.
- An R8 rule problem shows on the PR (release workflow), not on tag day.
- The release job holds `contents: write`; on same-repository PRs it runs PR code with that token. Only people who
  can already push open such PRs.
- Learning: docs/context/learnings/2026-12-16-3A-release-pipeline.md.
