# Changelog

One section per released version, newest first. A tag `vX.Y.Z` publishes only if this file has a `## [X.Y.Z]`
section; that section becomes the GitHub Release notes (ADR 0070). Add the section in the PR that prepares the release.

## [0.2.1]

- When the receipt scanner fails to open, the reason is written to the phone's log (`adb logcat -s Tillroll`), so
  the v0.2.0 scanner failure can be diagnosed.

## [0.2.0]

First release for daily use, ready for trip expenses.

- Google Pay payments are captured from Google Wallet notifications as drafts to confirm.
- Receipts are scanned on the phone; the amount, date and shop are read and matched to a Google Pay draft.
- One expense form to add, edit and confirm: charged and converted amount, date, shop, category, cash or card,
  work expense with reimbursement status, note, return and warranty dates, receipts and other proofs.
- Categories learn from your choices per shop; monthly limits per currency with alerts at 80 % and 100 %; a month
  overview.
- Trip export: work expenses in a date range to CSV from a template, with both USD and EUR at an editable rate
  (prefilled from the ECB), plus a zip of shrunk receipts.
- Return and warranty reminders.
- App lock with password, fingerprint and auto-lock; unsaved work survives the lock.
- Backup: export to a folder, erase and restore. (Import into a live store is not offered yet.)
- Settings → App updates checks GitHub for a newer release and verifies it before installing.

## [0.1.0]

- First signed release build: R8-shrunk APK, signed with the Tillroll release key, published on GitHub Releases.
- No user features yet: the app shows its placeholder screen.
