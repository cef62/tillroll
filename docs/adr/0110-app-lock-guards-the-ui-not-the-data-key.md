# 0110. App lock: a password and fingerprint guard the UI, not the data key

- Status: accepted
- Date: 2026-12-16
- Step: 2D

## Context

Step 2D asks for a password, fingerprint unlock, auto-lock after 30 s and an encrypted database and images. The
encryption already exists (ADR 0040, 0052): SQLCipher with a Keystore-wrapped key, AES-GCM image files, no backup or
device transfer. ADR 0040 keeps that key free of user authentication because the Google Pay listener (ADR 0005)
must write while the phone or the app is locked. The threat left is someone holding the owner's unlocked phone.

## Options considered

1. Derive the data key from the password (or bind it to a biometric key). A locked app could not decrypt anything,
   but the Wallet listener could not write while locked, and a forgotten password would lose all data. Rejected:
   it breaks ADR 0005 and 0040.
2. A UI lock: the password and fingerprint decide whether the app's screens show; the data key stays as in ADR 0040.

## Decision

Option 2, in a new `:security` module behind a UI contract in `:shared` (`ui/lock/AppLock.kt`).

- Off by default. Setting a password (6 characters or more) turns it on. A new process starts locked.
- Password: PBKDF2-HMAC-SHA256, 600,000 iterations (OWASP 2023), 16-byte random salt, constant-time compare. The
  iteration count is stored with the hash, so it can grow. Hashing runs off the main thread. Stored in
  SharedPreferences `app_lock` with `commit()`; excluded from backup and transfer like all app data (ADR 0052).
- Wrong passwords: 5 free tries, then a 30 s wait that doubles per further failure, capped at 64 minutes. The count
  and the retry time persist, so killing the app does not reset them. The clock is `elapsedRealtime`, which a user
  cannot set; after a reboot a retry time from the old boot is reset to now plus the delay, so the wait restarts once instead of
  lasting until the new uptime catches up. Changing
  or removing the password needs the current one and counts towards the same limit.
- Fingerprint: optional, needs a password (the fallback) and Android 11+. A Keystore AES-GCM key with
  `setUserAuthenticationParameters(0, AUTH_BIOMETRIC_STRONG)` and `setInvalidatedByBiometricEnrollment(true)`
  encrypts a random token when turned on; unlock decrypts it through the framework `BiometricPrompt` with a
  `CryptoObject`, so the Keystore must authorise the operation (a hooked callback alone does not unlock). A new or
  removed fingerprint makes `Cipher.init` throw `KeyPermanentlyInvalidatedException`: the app deletes the key,
  turns fingerprint unlock off, says why and asks for the password. The framework prompt avoids `androidx.biometric`,
  which needs a `FragmentActivity`.
- Auto-lock: `MainActivity.onStop` starts the count and `onStart` locks when 30 s or more passed. Screen off stops
  the activity, so it counts too. While locked, `App` composes only the lock screen, so nothing of the app is
  reachable by touch, TalkBack or Back; the back stack survives, so unlocking returns to the same screen.
- With the lock on, the recent-apps thumbnail is disabled on Android 13+ (`setRecentsScreenshotEnabled(false)`).
  Android 8 to 12 still show it: `FLAG_SECURE` would also block the owner's own screenshots.
- No password reset: the way back is clearing the app's data and importing the export (step 2E). The settings
  screen says so.

## Consequences

- The lock does not protect data from someone who can read app storage (root, a debug build's `run-as`); the
  Keystore-wrapped encryption of ADR 0040 does. A device test checks a copied database cannot be opened with plain
  SQLite or another key; `scripts/check-db-copy.sh` repeats it on the owner's phone once the app creates its database.
- Unsaved text in a form that keeps it in `remember` is lost when the app locks (marked `ponytail:` in `App`).
- Fingerprint invalidation is tested with a fake Keystore on the host: the emulator in CI cannot enrol a
  fingerprint. The real path (add a finger, reopen the app) is a manual check on the owner's Pixel.
- Android 8 to 10 phones get the password only.
- Feature lanes add screens under `App`, so they are covered by the lock without doing anything.
