# 0030. Wallet notification capture: how spike 1A measures formats and access

- Status: accepted
- Date: 2026-12-08
- Step: 1A

## Context

ADR 0005 chose a NotificationListenerService on Google Wallet notifications. Before building the feature we need
real notification texts (Italian and US, EUR and USD) and proof that the owner's Pixel, which runs Android Advanced
Protection, lets an `adb`-installed app get Notification access.

What the platform does, as far as public sources say:

- Android 13+ "restricted settings" block Notification access for apps installed from a local file or a download
  (package source `LOCAL_FILE` or `DOWNLOADED_FILE`). Apps installed through the session-based installer API are not
  restricted. `adb install` records no such source, so it is expected to be unrestricted (confirmed below).
- Advanced Protection documents blocked sideloading, 2G/WEP off, forensic logging, unknown-caller blocking and link
  scanning. It names no rule for Notification access or for `adb` (confirmed below: it does not block either).

Measured on 2026-12-08 on the owner's Pixel with Advanced Protection on, build installed over `adb`: Notification
access was granted from the app's button, with no restricted-settings block. `adb shell appops get app.tillroll
ACCESS_RESTRICTED_SETTINGS` printed `default; rejectTime=+47s392ms ago` (`default`, not `deny`: the app is not
restricted; the reject time is probably Settings checking the op when the screen opened, and did not block the grant).

## Options considered

1. Write the parser from Wallet screenshots found online.
2. Ship a spike build that logs every Wallet notification on the owner's phone for 7 days of real purchases, then
   write the parser against anonymised copies.

## Decision

Option 2.

- `WalletListener` (androidApp) appends each notification from `com.google.android.apps.walletnfcrel` and
  `com.google.android.gms` to `files/wallet-log.jsonl` in app-private storage: post time, key, channel, category,
  title, text, big text, sub text, info text, text lines. On connect it also logs the active notifications, so a
  restart loses nothing still in the shade. Connect and disconnect events are logged to spot gaps.
- The log never leaves the phone except by `adb`; it is never committed. Fixtures are anonymised by hand (merchant
  names and card digits replaced) before they enter `WalletParserTest`.
- `WalletParser` (shared) is the draft parser: the first amount with a currency symbol or code (`€`, `EUR`, `$`, `US$`,
  `USD`) before or after the number, Italian or US separators (including the no-break spaces of locale formatting), sign kept for refunds, integer minor
  units; the other field is the merchant.
  Its fixtures are synthetic until the log lands.

Granting access, in order of preference:

1. In the app, tap "Grant notification access" and switch Tillroll on.
2. If the switch is greyed out as "Restricted setting": App info → ⋮ → "Allow restricted settings", confirm, then
   step 1 again. Under Advanced Protection this menu may be missing; record what the phone shows.
3. Developer fallback over USB:
   `adb shell cmd notification allow_listener app.tillroll/app.tillroll.android.WalletListener`.

Keeping the log: each CI build has its own debug key, so installing a newer build may need `adb uninstall`, which
deletes the log and the access grant. Before any reinstall during the 7 days, pull the log to a file outside the
repository: `adb exec-out run-as app.tillroll cat files/wallet-log.jsonl > ~/wallet-log-$(date +%F).jsonl`.

Counting capture: a payment is one unique `key` + `postTime` from `com.google.android.apps.walletnfcrel` with event
`posted` or `active` (the `active` replay on connect repeats entries). Capture rate = payments logged / payments in
Wallet's activity list for the same days. `com.google.android.gms` entries are logged only to learn whether payments
ever come from there; they do not count.

Diagnostics to record in the PR: `adb shell appops get app.tillroll ACCESS_RESTRICTED_SETTINGS` and
`adb shell dumpsys package app.tillroll | grep -i packageSource`.

## Findings from the log (2026-12-08 to 2026-12-15)

57 lines, 1 log file, phone UI in English, all purchases in Italy:

- 5 payments, all EUR, all from `com.google.android.apps.walletnfcrel` on channel `tapandpay.transactions.low`,
  notification id `1001`, one key per payment. Shape: title = merchant as the terminal sends it (often upper case,
  truncated, e.g. `SumUp  *name`), text = `€33.50 with <card nickname>`. The card nickname is the user's own label,
  not digits. No big text, sub text or lines.
- Number format follows the phone language, not the merchant country: English UI prints `€33.50` with a decimal point
  for Italian purchases. Italian UI and USD formats are not observed yet; the parser covers both from synthetic cases.
- Wallet non-payments: `Preparing your receipt` / `We're adding the location to your receipt` on channel
  `wallet.silent_notifications`, posted seconds before the payment it belongs to.
- `com.google.android.gms` sent no payment: Cast media controls (most of the log), an Android update prompt,
  contacts sync showing the account email, and a Google Pay "Complete your purchase" verification for an online
  purchase on another device. Play services is dropped from the listener's sources.
- Connect events show the listener came back by itself after each restart, including an OS update.

Parser change: none needed; all 5 real shapes pass. The anonymised fixtures (merchant names and card nicknames
replaced, amounts and spacing kept) now live in `:capture` `WalletParserTest.real`, which step 2A built on this spike.

Capture rate against Wallet's activity list (owner's screenshots of 4 cards, 2026-12-16): Wallet lists 6 payments
from 2026-12-08 18:54 to 2026-12-15 10:55; the log has 5 (83%). Missed: one supermarket payment of 2026-12-12 with no
notification in the log and no listener disconnect logged. The owner did nothing unusual for it. No `connected`
event between 2026-12-10 and 2026-12-15, so the listener process was not restarted; the likely cause is that Wallet
posted no notification. To check the next miss, the owner is asked to turn on Android's Notification history (kept
24 hours).

USD format, from the same activity list (not from notifications): English UI shows USD as `US$18.30` and EUR as
`€16.10`. A US merchant can also charge in EUR (currency conversion at the terminal), so the currency comes from the
amount, never from the merchant's country.

Second pull (2026-12-19): 10 payments in total, all EUR, same shape. New: a card without a nickname shows its
default name with the last digits (`€51.30 with <Bank> Mastercard ••NNNN`); the amount comes first, so the digits
never compete with it. Online purchases confirmed on another device ("Complete your purchase" from Play services) also
get a normal Wallet payment notification about 25 seconds later.

Final capture rate (owner's Wallet screenshots of all 4 cards, 2026-12-19): Wallet lists 11 payments from
2026-12-08 18:54 to 2026-12-19 15:30; the log has 10 (91%). The only miss is still the payment of 2026-12-12. The
Wallet website shows USD as `$38.99`, the phone app as `US$18.30`: the symbol depends on the surface, and the parser
reads both. The USD notification is waived (ADR 0031).

Spike code (`WalletListener`, the draft parser in `:shared`) stays in this PR's history and is not merged: step 2A's
`:capture` module and `WalletListenerService` replace it.

## Consequences

The status becomes accepted, with the measured answers and the real formats, once the 7-day log is in. If only the
`adb` fallback works under Advanced Protection, release builds (ADR 0010) cannot rely on Notification access for this
owner and 2A onboarding must change; that would be a new ADR.
