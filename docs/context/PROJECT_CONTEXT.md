# Project context

The current truth about Tillroll, kept under 2 pages. Update the parts your change affects.

## What it is

A private, local-first Android app for receipts and spending. Key features: automatic capture of Google Pay payments
from Google Wallet notifications (ADR 0005), on-device receipt scanning (ADR 0004), categories and monthly limits,
export in an open layout (ADR 0006). Distributed as a signed APK (ADR 0010). iOS and a desktop/web dashboard are later.

## Status

Phase 2 contracts: steps 2.0a (domain and data contract), 2.0b (app shell) and 3A (release pipeline, ADR 0070) are
merged. Feature lanes 2A-2F run in parallel, each in its own module (2E: `:backup`); 3B adds the self-updater and signed
parsing rules (ADR 0140, 0141); 2D adds the app lock; 2A (Google Pay capture, ADR 0080) is built, its 7-day phone trial
waits for the 1A log pull; 2B (scan and confirm, ADR 0090) adds the `:scan` module. Spikes 1B and 1C are done; 1A
(Google Pay) is still logging payments. Step 2Z (ADR 0150) wires the tabs to the store: one store holder, the
Expenses list and detail, the dashboard and limits, budget alerts after every save, and backup in Settings. Lane T1 of the trip-ready release (v0.2.0) adds the trip export (`:tripexport`, ADR 0170,
0171). The 0C receipt set is pinned (ADR 0012). The delivery plan (phases, steps and
their gate criteria) is kept by the owner outside the repository; each PR restates its step's gate criteria in the "Gate
evidence" table, so the repository stays self-contained.

## Modules

| Module | What lives there |
|---|---|
| `:shared` | Domain logic and Compose Multiplatform UI. KMP with `com.android.kotlin.multiplatform.library`. Tests in `commonTest` run as Android host tests; JVM-only tests (file access) go in `androidHostTest`. `ui/` holds the app shell (ADR 0060): `theme/`, `navigation/` (`Route`, `Navigator`), `components/` (`AttachmentItem`: thumbnail and full-screen viewer, ADR 0190; `DatePickerButton`), `screens/` and `TillrollApp` |
| `:shared` `domain/` | The domain contract (ADR 0050): `Money`, `Occurrence`, `Expense`, `Category`, `Account`, `Attachment`, `Budget`, the frozen repository interfaces, and the export layout types (ADR 0051) |
| `:shared` `expense/`, `ui/expense/` | The one expense form (ADR 0160): `ExpenseForm` (typed text, validation), `ExpenseSaver` (add, edit, confirm, attachments, cash account), `ExpenseFields` (shared with the scan screen), the stateless `ExpenseFormScreen` and the stateful `ExpenseEditor`. `:androidApp`'s `ExpenseFormEntry` fills it with the store, the document scanner and the file picker |
| `:capture` | Google Pay capture logic (ADR 0080), common code only: `WalletRules` (the `wallet` part of `rules/rules.json`), `WalletParser`, `WalletCapture` (notification → draft expense, deduplicated by `sourceRef`). Host tests run every 1A fixture against the bundled rules file |
| `:spending` | Step 2C (ADR 0100, 0101): `CategoryLearner` (category from the latest confirmed choice per shop), budget logic (`budgetStatuses`, levels at 80 % and 100 %, `raisedAlerts`, `limitSave`), `MonthSummary`, money and date display, `AlertingExpenses` (alerts after every save, ADR 0150), the stateless `MonthScreen`, `LimitsScreen`, `ExpensesScreen` and `ExpenseDetailScreen`, and their routes (`OverviewRoute`, `LimitsRoute`, `ExpensesRoute`, `ExpenseDetailRoute`) wired to the repositories, which `MainActivity` puts in the shell's slots |
| `:scan` | Step 2B scan and confirm (ADR 0090): `receipt/` (OCR JSON format and parser, ADR 0020), `Scan.kt` (matching a scan to a Google Pay draft, `scanForm` pre-fill, `ScanSaver` over `ExpenseSaver`), `ui/` (`ScanFlow`, `ConfirmScanScreen` on the shared fields), `androidMain` ML Kit scanner (`rememberMlKitScanner`, and `rememberPhotoScanner` without OCR). Real-set accuracy test in `androidHostTest` (ADR 0091) |
| `:data` | Room 3 on SQLCipher behind the repository interfaces (ADR 0052): entities, DAOs, `TillrollData.open`, `DataKey`, encrypted attachment files. Schema exported to `data/schemas/`. Device tests only (`data-device` workflow, API 35 emulator) |
| `:security` | The app lock (ADR 0110) behind `:shared` `ui/lock/AppLock`: `LockController` (password check, back-off, auto-lock, fingerprint fallback, host-tested with fakes), `PasswordHash` (PBKDF2) and `AndroidAppLock` (SharedPreferences, Keystore key, framework `BiometricPrompt`) |
| `:reminders` | Return and warranty reminders (ADR 0130): `commonMain` holds the logic (`checkReminders`, `nextCheck`) with fake-clock tests; `androidMain` the daily WorkManager check (`Reminders`, `ReminderWorker`) and its notifications. Device tests and the reboot check run in the `reminders-device` workflow |
| `:updater` | Self-updater (ADR 0140): `update.json` parsing, verified download, APK checks, `PackageInstaller`; signed parsing rules (`Rules`, `RulesStore`, ADR 0141). Host tests in `androidHostTest`. The UI talks to it through `AppUpdates` in `:shared` `update/` |
| `:backup` | Export, import and restore in the open layout (ADR 0120): `Backup.export`/`import`, `scan`, `restore` after a lost key, `TreeFolder` over `DocumentsContract`. Host tests over in-memory fakes; device tests (round trip, 500-receipt timing) in the `data-device` workflow through a test documents provider |
| `:tripexport` | Trip export (ADR 0170): `Template` (JSON format, built-in template 1 = `templates/expense-claim.json`), `Rate`/`convert` (integer millionths, half away from zero), `select` (confirmed work expenses by date range), `csv`, `receiptNames`, `parseEcbDaily`; `ui/TripExportScreen` (stateless). `androidMain`: `TripExportRoute` (state, last rates, ECB fetch, user templates), `ReceiptZip` (`shrink` to a 1.92 MP budget, 1600 x 1200 for a 4:3 photo, JPEG q70, zip; `clearTripExportFiles` at app start). Golden CSVs in `src/androidHostTest/golden`; shrink device test in the `data-device` workflow |
| `:androidApp` | Android shell: `MainActivity` (fills `AppSlots`), manifest, `AppData` (the one store holder per process, shared by UI and listener: `StoreState`, `Store` whose `expenses` alert, restore), `WithStore` (screens that need the store), `BudgetAlerts` (notifications), `BackupEntry` (Settings → Backup), `AttachmentRenderer` (draws photos and PDF pages for the previews, ADR 0190), `Updates` (the one self-updater, shared the same way), `TripExportEntry` (fills the trip export slot and shares through the `FileProvider` on `cache/trip-export/` only), `ScanEntry` (fills the scan slot), `capture/` (the Wallet `WalletListenerService`, `NotificationAccess`, pending queue and diagnostic log, ADR 0080). `src/androidTest` holds the capture device test and the 2Z gate test (`AppGateDeviceTest`: draft to alert, export, erase and restore from Settings). `src/debug` holds the spike 1B scan screen and the reminder reboot-check receiver (debug builds only). `src/testDebug` holds the UI tests (Robolectric + Roborazzi, ADR 0061); `screenshots/` their reference images |

## Commands

| Task | Command |
|---|---|
| Quality gate (before every finishing commit) | `scripts/gate.sh` → must end with `GATE OK` |
| Unit tests only | `./gradlew :shared:testAndroidHostTest :scan:testAndroidHostTest` |
| Format Kotlin | `./gradlew ktlintFormat` |
| Debug APK | `./gradlew :androidApp:assembleDebug` → `androidApp/build/outputs/apk/debug/` |
| Release | add a `## [X.Y.Z]` section to `CHANGELOG.md`, merge, then tag `main` with `vX.Y.Z` and push the tag (ADR 0070) |
| Make the signing keys (owner, once; needs `openssl` and `gh`) | `scripts/make-signing-keys.sh` → `~/tillroll-keys`, back it up |
| Install on a phone (USB debugging on) | `./gradlew :androidApp:installDebug` |
| Install the latest green CI APK (no local build; needs `gh` and `adb`) | `scripts/install-ci-apk.sh [branch]` (default `main`) |
| Install a published release on the phone (checks its SHA-256; needs `gh` and `adb`) | `scripts/install-release.sh [vX.Y.Z]` (default the latest), then run `docs/release/smoke-list.md` |
| Check and pin the receipt set (0C) | `scripts/check-receipts.py <folder> [--write]`, see `test-fixtures/README.md` |
| Publish new parsing rules (owner; bump `version` in `rules/rules.json` and merge first) | tag `main` with `rules-vN` (N = that version) and push the tag (ADR 0141) |
| Sign a rules file by hand (`$KEYPASS` = keystore password) | `scripts/sign-rules.sh <release.p12> <rules.json>` |
| Docs and retro shape | `scripts/check-docs.sh` |
| UI tests only (screenshots verified) | `./gradlew :androidApp:testDebugUnitTest -Proborazzi.test.verify=true` |
| Accept new or changed screenshots from the failed CI run of HEAD (needs only `gh`) | `scripts/accept-screenshots.sh`, then review `git diff` and commit |
| Copy OCR files from the phone (spike 1B screen) | `scripts/pull-ocr.sh <0C folder>` |
| Receipt accuracy per country on the 0C set, with failures | `scripts/receipt-report.sh <0C folder>` (needs the Android SDK) |
| Put the 0C set in CI (owner; after the set or its CSV changes) | `scripts/set-receipt-secret.sh <0C folder>` (needs only `gh`) |
| Show a copied database cannot be opened (debug build on the phone, needs `adb` and `sqlite3`) | `scripts/check-db-copy.sh` |
| Data and backup device tests (emulator or phone over adb) | `./gradlew :data:connectedAndroidDeviceTest :backup:connectedAndroidDeviceTest` |
| Trip export: rewrite golden CSVs after a deliberate change (review the diff) | `UPDATE_GOLDEN=1 ./gradlew :tripexport:testAndroidHostTest` |
| Trip export: rebuild the owner's real claim sheet row for row (local only, prints counts) | `TRIP_SAMPLE_CSV=<sheet.csv> ./gradlew :tripexport:testAndroidHostTest` |
| Receipt shrink device test | `./gradlew :tripexport:connectedAndroidDeviceTest` |
| Capture and app gate device tests (emulator or phone over adb, debug build; the gate test erases the store) | `./gradlew :androidApp:connectedDebugAndroidTest` |
| Read the capture log on a phone (debug build) | `adb exec-out run-as app.tillroll.debug cat files/capture-log.jsonl` |
| Reminder device tests | `./gradlew :reminders:connectedAndroidDeviceTest` |
| Reminder fires after reboot (reboots the device: emulator only) | `./gradlew :androidApp:assembleDebug`, then `scripts/reminder-reboot-check.sh androidApp/build/outputs/apk/debug/*.apk` |

CI (`.github/workflows/ci.yml`) runs the gate on JDK 21 on every PR and uploads the debug APK as an artifact, signed
with the fixed debug key from the `DEBUG_KEYSTORE_BASE64` secret (ADR 0071). On failure it uploads the reports and new
screenshots, and prints the screenshots and full test failures to the log.
Its `receipts` job runs the parser over the owner's real receipt set from the `RECEIPT_SET_0C` secret and fails below
the spike 1B result; it prints counts only and uploads nothing (ADR 0091).
`.github/workflows/release.yml` on a `vX.Y.Z` tag builds the signed R8 APK, checks on an emulator that it updates the
previous release with data kept (`scripts/upgrade-check.sh`: a planted file survives, and the new build logs
`store open: ready` on the store the old build made) and publishes a GitHub Release; on PRs it runs the same
checks with a throwaway key. The R8 check of every screen is the owner's smoke list on the signed APK
(`docs/release/smoke-list.md`, ADR 0151).
A release also publishes `update.json`, the self-updater's version file (ADR 0140).
`.github/workflows/self-update.yml` builds two release versions against a local server and checks on an emulator
that the app updates itself through the system installer and refuses a bad APK and tampered rules
(`scripts/self-update-check.sh`). `.github/workflows/rules.yml` on a `rules-vN` tag signs `rules/rules.json` with the
release key and publishes it on the pre-release `rules` (ADR 0141).
`.github/workflows/data-device.yml` runs the `:data`, `:backup` and `:tripexport` device tests on an emulator when
`data/`, `backup/`, `tripexport/` or the domain changes, and prints the backup timings and receipt sizes
(`BackupPerf`, `TripExportPerf` in logcat) to the job log;
`.github/workflows/capture-device.yml` runs the capture and app gate device tests when capture, rules, data or the app change.
`.github/workflows/reminders-device.yml` runs the `:reminders` device tests and the reboot check on an emulator.
The gate fails when the build changes `data/schemas/`: a schema change needs a new version and a migration test.
`.github/workflows/pr-retro.yml` fails a PR whose body has no `## Retro` section.

## Conventions

- Versions only in `gradle/libs.versions.toml`. GitHub Actions pinned by commit SHA with the version in a comment.
- Package root `app.tillroll`. Application id `app.tillroll`; debug builds `app.tillroll.debug` (ADR 0071). minSdk 26,
  compileSdk 37.1, targetSdk 36. Version from the release tag (`-Ptillroll.version`), default `0.0.1`.
- Network only for the self-updater, only when the user taps "App updates" (ADR 0140), and the ECB daily rate
  file when Trip export opens (ADR 0171). Read the parsing rules
  through `Updates.get(context).rules()`, never the asset directly: it is the bundled file or a newer signed copy that
  the Wallet parser accepts (ADR 0141).
- Signing keys only in GitHub secrets and the owner's backup, never in the repository (ADR 0070).
- Expenses are added, edited and confirmed through the one form (ADR 0160): saving confirms; the category shown is
  the learner's suggestion until the user picks one, so nothing unseen is saved; work expense = non-null
  `reimbursement`; cash = the one `CASH` account, card = no account or a card account.
- Budgets count every expense dated in the month (drafts too, refunds subtract) in the limit's currency; alerts at
  80 % and 100 % in integer arithmetic. Category suggestions come from stored expenses, never a rules table (ADR 0100).
- Money as integer minor units plus an ISO 4217 currency (`EUR`, `USD`), never floating point, bounded to ±2^53−1
  (`Money`, ADR 0050). Totals and budgets stay per currency, never converted; totals use the charged amount.
- An expense's month and export folder come from the local date at the place of purchase (`Occurrence.date`), not
  from the phone's current zone. Instants are millisecond precision.
- Wallet parsing rules are data: `rules/rules.json` (shipped as the asset `rules.json`). Step 3B owns its `format`,
  `version`, signature and refresh; the `wallet` object is 2A's (ADR 0080). A Wallet format change is a template
  edit there. Open the store only through `AppData.open`, never a second `TillrollData.open`. Save expenses through
  `Store.expenses`, which raises budget alerts; only backup uses `Store.data` (ADR 0150). The daily reminder check
  in `:reminders` is the one reader that opens its own handle. In Compose, reach the
  store through `WithStore`, which rebuilds its content when a restore replaces the store.
- Repository interfaces in `shared/domain/Repositories.kt` and the export schema `docs/export/export-v1.schema.json`
  are frozen: changing either needs an ADR.
- Storage (ADR 0040): Room 3 on SQLCipher's `androidx.sqlite` driver; a Keystore key wraps the data key; images are
  AES-GCM files. Never open the database file with the framework SQLite: it deletes files it reads as corrupt.
  `TillrollData.open` returns `KeyLost` (and changes nothing) when a database exists without a working key.
  Don't use Room's `@Upsert` or `REPLACE` on tables with a second unique index or cascading children (ADR 0052).
- Backup (ADR 0120): export never drops what the folder holds and the store lacks, and deletes only old copies of
  files it rewrote elsewhere (an expense that moved month); import merges and never deletes (expenses by
  `updatedAt`, other entities only when missing) and reports bad files one by one. Restore after `KeyLost` scans
  first and erases nothing if the folder holds no export; `restorePending()` flags a restore cut short. The picker,
  export action and restore screen are in Settings → Backup (ADR 0150); import has no UI yet (ADR 0120).
- App lock (ADR 0110): a UI lock; the data key never depends on the password, so background writers keep working.
  `App(appLock)` shows only the lock screen while locked; `MainActivity` calls `onStart`/`onStop` for the 30 s
  auto-lock. Call `AndroidAppLock.allowExternalActivity()` right before launching an activity that returns a result
  (the document scanner, the file picker): that one stay away may last 10 minutes. Screens keep unsaved work across
  the lock with `rememberRetained(key)` (ADR 0161), not `remember`. Password fields use `remember`, never `rememberSaveable` (it would put the password in the Bundle).
- UI (ADR 0060): fixed Material 3 colours from one seed, light and dark, no dynamic colour. One back stack with
  Overview at the root; a new screen adds a `Route`, an `entry` in `TillrollApp` and a case in `ScreensTest`.
  Feature screens from modules above `:shared` go in an `AppSlots` slot that `MainActivity` fills (ADR 0150).
  Screens take callbacks, not the navigator. Strings live in `ui/Strings.kt`.
- `TillrollApp` takes feature flows that live above `:shared` as slots (the scan flow, ADR 0090). `MainActivity`
  handles rotation, size, density and keyboard changes itself (`android:configChanges`), so state kept in the
  composition survives them; dark mode, font scale and locale changes still recreate it.
- Real receipt text never reaches the repository, a CI log or an artifact: tests print counts only (ADR 0091). The
  owner's claim sheet likewise stays out; its check runs only locally (`TRIP_SAMPLE_CSV`).
- Trip export (ADR 0170): the trip is a date range plus the work flag, confirmed expenses only; totals sum the
  rounded cells; templates are JSON (`tripexport/templates/README.md`), unknown keys refused.
- Every screen has light and dark screenshots and passes the accessibility checks (ATF plus labels and 48 dp
  targets). Record references only from CI (ADR 0061).
- Attachments open only inside the app (ADR 0190): decrypted in memory, drawn by `AttachmentRenderer`, never handed to
  another app or left as a readable file. The viewer uses plain `remember`, so the app lock closes it.
- Date fields stay typed text; each has a `DatePickerButton` that writes `YYYY-MM-DD` into it.
- Reminders (ADR 0130): one WorkManager check a day at 09:00 local, no per-reminder jobs; a worker that queues its
  own next run uses `APPEND_OR_REPLACE`, adds a successor only when none is pending, and never returns `failure`. `MainActivity` starts it and asks for
  `POST_NOTIFICATIONS`.
- Agent rules: `AGENTS.md` (mirrored for other tools in `.github/`, `.cursor/`, `.clinerules/`, `.windsurf/`,
  `.opencode/`). Process: `CONTRIBUTING.md`.

## Environment quirks

- Cloud agent sandboxes may not reach `dl.google.com`: AGP, the Android SDK and every Compose artifact fail to
  resolve there, so Android and UI builds are verified in CI only. Maven Central and the Gradle plugin portal work.
  The sandbox also cannot download Actions artifacts; read job logs with `gh api` instead.

## Device quirks

- The owner's Pixel runs Android Advanced Protection, which blocks installing APK files on the phone. Install over
  `adb` instead (commands above). CI debug builds share one key (ADR 0071) and update in place. An install
  still fails with `INSTALL_FAILED_UPDATE_INCOMPATIBLE` over a copy with another key (older builds, fork PRs): then
  uninstall first (app data is lost).
- Advanced Protection also blocks the self-updater's install step (ADR 0140): on the owner's Pixel, install
  updates over `adb` with `scripts/install-release.sh` (G3 waiver, ADR 0180).
- The spike 1A logger was installed as `app.tillroll` with a one-off key: uninstall it before the first release
  install (spike 1A is closed).
- Package state (stopped flag, enabled components) reaches disk only 10 s after it changes, and `adb reboot` skips
  the flush. A device check that reboots waits 15 s first and uses `adb shell svc power reboot`
  (learning 2026-12-17-2F-reboot-check-flake).
- App data is credential-encrypted: after a reboot the app can read its database only once the phone is unlocked.
- Notification access works for an `adb`-installed app under Advanced Protection with no restricted-settings step
  (ADR 0030). Sideloaded installs on other phones may need App info → ⋮ → Allow restricted settings first; the
  capture screen shows the steps.
- Receipt scanning (spike 1B, ADR 0020): debug builds add a second launcher icon, "Tillroll scan spike". It writes
  `<image>.ocr.json` to the app's private `files/ocr`; `scripts/pull-ocr.sh` reads it with
  `adb run-as app.tillroll.debug`, which works only on debug builds. Real OCR files are personal data and stay outside git.
