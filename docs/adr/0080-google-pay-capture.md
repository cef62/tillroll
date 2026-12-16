# 0080. Google Pay capture: rules file, listener, drafts and onboarding

- Status: proposed
- Date: 2026-12-16
- Step: 2A

## Context

ADR 0005 chose a NotificationListenerService on Google Wallet notifications, with parsing rules as data so a changed
format can be fixed without a release. Spike 1A (ADR 0030, 0031) logged the real shape on the owner's Pixel (title =
merchant, text = `€33.50 with <card nickname>`, channel `tapandpay.transactions.low`; receipt progress on
`wallet.silent_notifications`), showed that Notification access works for an `adb` install under Advanced Protection
with no restricted-settings step, and left a draft parser that passes every fixture. Step 2A builds the production
feature on the 2.0a contract (`Expense`, `Source.GOOGLE_PAY`, `sourceRef`, `AccountRepository.findByWalletLabel`).
Step 3B owns the signed, refreshable copy of the rules file.

## Options considered

1. Rules: keep the 1A parser in code and put only tokens (currency symbols, the word before the card) in data; or a
   list of regex templates with named groups in data, with the amount reading in code.
2. Where the listener lives: a `:capture` module with an Android source set and its own manifest, or `:androidApp`.
3. Onboarding: a separate first-run flow, or the existing Google Pay capture screen from Settings (ADR 0060).
4. Device test: call the listener's methods directly with built `StatusBarNotification`s, or post real notifications
   through the system.

## Decision

- **Rules file** `rules/rules.json`, shipped as the asset `rules.json`. Step 3B owns its top-level `format` and
  `version`, its signature and refresh; 2A owns the `wallet` object: `packages` (apps whose notifications are
  payments), `ignoredChannels`, `currencies` (symbol or code → `EUR`/`USD`) and `templates`. A template is a pair of
  regexes matched against the whole title and the whole text, with named groups `merchant` and `amount` (required)
  and `card` (optional). Templates are tried in order; the first whose `amount` group holds a currency amount wins.
  The amount reading stays in code (1A's reviewed logic: symbol before or after, Italian and US separators, no-break
  spaces, sign, first amount), so a format change is usually a new template, not a release. The file is validated on
  load (regexes compile, groups present, currencies known); `format` other than 1 is refused.
- **Module** `:capture` (KMP, common code only): `WalletRules`, `WalletParser`, `WalletCapture`. The listener, the
  store holder and access checks live in `:androidApp`, which PROJECT_CONTEXT already names as the home of the
  listener; this keeps `:capture` testable on the JVM and free of manifests.
- **Drafts:** one payment = one draft with `source = GOOGLE_PAY`, `status = DRAFT`, `sourceRef =
  wallet:<key>:<postTime>` (ADR 0030), occurrence = post time in the phone's zone, account = the active account
  whose `walletLabel` equals the card nickname, else none; no category (2C learns categories). Check and insert run
  under one lock, so the replay of active notifications on reconnect never doubles a draft.
- **Listener** `WalletListenerService`: filters by package and channel before any work; on connect it replays the
  active notifications (a reboot or update loses nothing still in the shade). Work runs in a process-wide scope
  (`AppData.scope`), not the service's, so an unbind does not cancel a write. A notification that cannot be stored
  (store not open, write error) waits in `files/capture-pending.jsonl` and is retried with the next notification and
  on each connect. `files/capture-log.jsonl` records connects, disconnects, Wallet notifications no template read and
  store failures, trimmed to 256 KB; it holds notification text, so it stays app-private and is never exported.
- **One store per process:** `AppData.open(context)` in `:androidApp` opens `TillrollData` once and is shared by the
  UI and the listener. Other lanes reuse it instead of calling `TillrollData.open` again.
- **Onboarding:** the Google Pay capture screen (Settings → Google Pay payments) says what is read and that nothing
  leaves the phone, opens the system switch (the per-app screen on Android 11+, else the list), and shows the
  restricted-settings path (App info → ⋮ → Allow restricted settings) with a button to App info while access is
  off. It lists the latest 20 drafts, so the owner can check capture against Wallet's history during the trial.
- **Device test:** real notifications through the system. Debug builds also read their own notifications on the
  channel `tillroll.capture.test` as Wallet payments; release builds never do, and no other channel of the app
  counts (so 2C alerts and 2F reminders are never read as payments). The test grants access with
  `cmd notification allow_listener`, posts payments and a non-payment, and reconnects the listener to check the
  replay makes no duplicate. It runs in `.github/workflows/capture-device.yml` on an API 35 emulator.

## Consequences

- A format change is fixed by editing `rules/rules.json`; until 3B lands, that still needs a release.
- A Wallet notification no template reads is not captured: it shows only in `capture-log.jsonl`. The in-app warning
  when Wallet was used but nothing was captured (ADR 0005) is not built yet.
- If Wallet ever re-posts one payment's notification (same key, new post time), it makes a second draft. The 1A log
  shows one notification per payment; the 7-day trial watches for doubles (review R1-m3, deferred).
- A rules file that does not load makes the listener read nothing (logged as `rules-error`, without the payment).
  The bundled file is tested; 3B's refresh must run `WalletRules.parse` on a downloaded file before it replaces the
  current one (review R2-m3, deferred to 3B).
- The amount reading assumes 2 minor digits; a currency with another number of digits needs a code change.
- Debug builds hold `POST_NOTIFICATIONS` for the device test.
- If step 2D makes the store open only after the user unlocks the app, the listener cannot write in the background:
  pending notifications then wait in the plaintext pending file until the store opens. 2D must keep the Keystore
  path for background writes or accept that.
- The 7-day phone trial (zero missed payments against Wallet's history) runs after the 1A log is pulled (about
  2026-12-23), on a debug build `app.tillroll.debug`.
