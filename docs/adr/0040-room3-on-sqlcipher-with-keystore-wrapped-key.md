# 0040. Room 3 on SQLCipher, with a Keystore-wrapped data key and encrypted images

- Status: proposed
- Date: 2026-12-08
- Step: 1C

## Context

ADR 0003 makes an encrypted database in app-private storage the main store, with the ADR 0006 folder export as the
mirror and the only recovery path. Spike 1C compared the two KMP database libraries on SQLCipher and tested key
handling and the export. Every amount is integer minor units plus an ISO currency (ADR 0013).

State of the libraries in December 2026, checked for this spike:

- Room 3.0.3 (stable since July 2026) is KMP-first, runs only on the `androidx.sqlite` driver API and needs KSP.
  Room 2.x is in maintenance mode.
- SQLDelight 2.4.1 is SQL-first with no annotation processor; its Android driver uses the older SupportSQLite API.
- `net.zetetic:sqlcipher-android` 4.21.0 ships both a SupportSQLite factory and an `androidx.sqlite` driver
  (`SQLCipherDriver`). Neither SQLCipher nor Room ships an encrypted driver for iOS.

The spike (`spikes/storage`, PR #11) built both libraries in a `com.android.kotlin.multiplatform.library` module on
AGP 9.5 and Kotlin 2.4.21, ran the same device tests on both, and measured them on an API 35 emulator.

## Options considered

1. Room 3 with SQLCipher's `androidx.sqlite` driver.
2. SQLDelight 2.4 with SQLCipher's SupportSQLite factory.
3. Either library on the unencrypted bundled SQLite, with file-level encryption only. Rejected: the database holds
   the most sensitive data and SQLCipher is a drop-in.

## Decision

Option 1, Room 3 on `SQLCipherDriver`.

- Both options met every functional check (PR #11). SQLDelight was faster. On the API 35 emulator, with the median
  of five rounds in alternating order, creating a database and inserting 500 receipts in one transaction took Room
  83 to 163 ms and SQLDelight 24 to 42 ms (two CI runs; Room 3 to 4 times slower). Reopening and reading 500 took 17 to 48 ms and 10
  to 31 ms. Cold reads in a new process (100 to 1,600 ms, mostly process start and class loading) were noisy and
  favoured neither. At this app's scale (a few receipts a day; inserting 5,000 rows takes under 2 s on either)
  the gap does not matter to a user.
- The choice rests on direction: Room 3 and SQLCipher both target the `androidx.sqlite` driver API, which is where
  Google is taking Android SQLite; SQLDelight's Android path stays on SupportSQLite, which Room has left.
- Room 3 gives `Flow` queries, schema export and migration tests out of the box. KSP in the KMP library module works
  on our toolchain (proved by CI), so the cost of the annotation processor is known.
- Keys: a non-exportable AES-256-GCM key in the Android Keystore (StrongBox when the phone has it, TEE otherwise) wraps
  a random 64-byte data key, stored in `noBackupFilesDir`. Bytes 0-31 are the SQLCipher raw key (`x'<hex>'`, which
  skips SQLCipher's PBKDF2); bytes 32-63 encrypt images. One Keystore call per app start.
- No user authentication on the key: the Google Pay listener (ADR 0005) must write while the phone is locked. Data
  is readable only after the first unlock after boot, because app storage is credential-encrypted.
- Receipt images are stored as AES-256-GCM files in app-private storage, the receipt id bound as associated data.
- The export (ADR 0006) is plaintext by design, in a folder the user picks. Export writes files through
  `DocumentFile`, picks the mime type by extension and renames a file back when a provider appends an extension.
- iOS, if it comes, needs an encrypted driver of our own (SQLCipher linked into a native `SQLiteDriver`); this is a
  known cost, not a blocker for Android.

## Consequences

- Losing the Keystore key (factory reset, cleared app data, a vendor Keystore bug) makes the database unreadable.
  The export is the only recovery, so step 2E must make regular export easy, and the app must say so when the key
  and the database no longer match instead of starting empty.
- Never open the database file with the framework SQLite: its default error handler deletes a file it cannot read
  as "corrupt" (learning 2026-12-08-1C-storage-spike).
- Room's DAOs are `suspend` or `Flow` only, so all database access is coroutine based from the start.
- Step 2.0a adds the `androidx.room3` Gradle plugin with exported schemas and migration tests, and freezes the JSON
  schema; the spike's `Receipt` and JSON are provisional.
- Key handling in 2.0a: one app-wide `DataKey`, created under a lock (two first-run callers would otherwise generate
  two keys and lose one). If the key or its blob is missing while a database exists, SQLCipher fails on every open;
  the app must detect that and offer an import, not start empty or crash in a loop.
- `allowBackup="false"` does not stop device-to-device transfer on targetSdk 31+: it would copy the database but not
  the Keystore key or `no_backup/`. Step 2.0a adds `dataExtractionRules` that exclude the database and images.
- Export and import in step 2E: delete or move a receipt's files when its date changes or it is deleted; import only
  `YYYY/MM/*.json` (the root holds `categories.json` and `settings.json`); report bad files one by one instead of
  aborting; parse dates as real dates. The spike only proves the round trip through `DocumentFile.fromFile`, not a
  real documents provider, so 2E tests export on the owner's phone with the system folder picker.
- The spike stores totals up to `Long.MAX_VALUE`; JavaScript and `jq` round such numbers. The 2.0a JSON schema
  must bound amounts (for example to ±2^53) or write them as strings, so the dashboard can read every export.
- The emulator has no StrongBox; the StrongBox path is proven only when the owner runs the device script on the Pixel.
- `spikes/storage` and its emulator workflow stay until step 2.0a has the real database, then are deleted.
