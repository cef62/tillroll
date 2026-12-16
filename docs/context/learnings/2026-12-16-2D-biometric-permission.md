# 2026-12-16 · Step 2D · Crash on the phone: USE_BIOMETRIC missing

- Expected: the app lock merged with green CI and two review rounds would work on the owner's Pixel.
- Happened: the app crashed right after the owner set a password, and then on every launch. With a password set,
  the lock asks `BiometricManager.canAuthenticate`, which throws `SecurityException` without the
  `USE_BIOMETRIC` permission. The manifest did not declare it. Before a password exists the call is skipped, so
  every test path with no password passed.
- Root cause: no test ran the real Android adapter (`KeystoreBiometrics`): host tests used a fake, Robolectric tests
  used `FixedAppLock` or the fake, and the CI emulator cannot enrol a fingerprint. Neither reviewer checked the
  manifest against the platform calls.
- Rule from now on:
  - Every new platform API call: read its `@RequiresPermission` and check the merged manifest; a Robolectric test
    asserts the permission (`ManifestTest`).
  - A platform query read at app start or on every state change never throws: a failure means "feature off".
  - Add the manifest and the platform calls to the reviewer's attack list for any Android adapter behind a fake.
- Estimate vs actual: found and fixed in about 15 minutes after the owner's report.
