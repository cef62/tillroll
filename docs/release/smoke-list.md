# Release smoke list (signed APK on the owner's phone)

Run on every release before relying on it, about 15 minutes. It is the R8 check of the whole app (ADR 0151): the
release workflow only starts the shrunk build on an emulator, so every screen below is the first time its code runs
shrunk. A crash, a blank screen or a "cannot open the store" message is a FAIL: note the step and run
`adb logcat -d -b crash > crash.txt` before reopening the app.

Use real data where it says so: it stays in the app. Test entries can be deleted at the end.

## Before

1. Release installed with `scripts/install-release.sh vX.Y.Z` (it checks the SHA-256).
2. Only for the first release install: the spike 1A logger (`app.tillroll`, another key) is uninstalled. The debug
   build (`app.tillroll.debug`) may stay; uninstall it once its trial is over, so payments are not captured twice.

## Steps

| # | Do | Expect |
|---|---|---|
| 1 | Open Tillroll | Overview opens, no crash; notification permission asked once |
| 2 | Settings → App lock: set a password, turn on fingerprint. Leave the app for 1 minute, come back | Lock screen; fingerprint and password both unlock |
| 3 | Settings → Google Pay payments: grant notification access | Status shows granted |
| 4 | Pay something small with Google Pay (real) | A draft appears in Expenses within a minute |
| 5 | Open the draft, pick a category, Confirm | It shows as confirmed; Overview counts it |
| 6 | Budgets: set a monthly limit below this month's spend in that currency | A budget alert notification appears after the next save |
| 7 | Expenses → add manually: amount in USD, converted EUR, work expense, return-by date, attach a PDF or photo | Saves; detail shows both amounts, the work status and the attachment |
| 8 | Edit that expense: change the category and the amount | Changes show in the list and the Overview |
| 9 | Scan a paper receipt (real). While the scanner is open, wait 40 s | Scan returns to the confirm form, not to the lock screen; suggested category is editable; Save works |
| 10 | Settings → Export → Trip export: pick dates covering steps 7-9, template "Expense claim (USD and EUR)", keep the prefilled rate | CSV and receipts zip are made; the zip size shows; Share opens the share sheet. Open the CSV on the laptop: one row per work expense, $ and € columns, totals row |
| 11 | Settings → Backup: pick a folder, Export | Export finishes; the folder has the export |
| 12 | Settings → Backup: Erase and restore from that folder | Everything from steps 4-9 is back, attachments open |
| 13 | Update safety: `scripts/install-release.sh vX.Y.Z` again (same APK, installed as an update) | App opens after unlock with every expense and attachment; no "data key lost" screen |
| 14 | Settings → App updates | Says up to date (or, once a newer release exists, shows it as verified: ADR 0180) |

## After

- All rows pass: the release is good for daily use. Delete test entries if wanted.
- Any FAIL: tell the release thread the step number and attach `crash.txt`; a fix release follows.
