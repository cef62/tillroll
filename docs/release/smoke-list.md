# Release smoke list (signed APK on the owner's phone)

Run on every release before relying on it, about 20 minutes. It is the R8 check of the whole app (ADR 0151): the
release workflow only starts the shrunk build on an emulator, so every screen below is the first time its code runs
shrunk. A crash, a blank screen or a "cannot open the store" message is a FAIL: note the step and run
`adb logcat -d -b crash > crash.txt` before reopening the app.

Use real data where it says so: it stays in the app. Test entries can be deleted at the end.

## Before

1. Only for the first release install: the spike 1A logger (`app.tillroll`, another key) is uninstalled
   (`adb uninstall app.tillroll`). The debug build (`app.tillroll.debug`) may stay; uninstall it once its trial is
   over, so payments are not captured twice.
2. Release installed with `scripts/install-release.sh vX.Y.Z` (it checks the SHA-256).

## Steps

| # | Do | Expect |
|---|---|---|
| 1 | Open Tillroll | Overview opens, no crash; notification permission asked once |
| 2 | Settings → App lock: set a password, turn on fingerprint. Leave the app for 1 minute, come back | Lock screen; fingerprint and password both unlock |
| 3 | Settings → Google Pay payments: grant notification access | Screen says "Capture is on" |
| 4 | Pay something small with Google Pay (real) | A draft appears in Expenses within a minute |
| 5 | Open the draft, pick a category, Confirm (quick confirm on the detail) or Save (in the editor) | It shows as confirmed; Overview counts it |
| 6 | Budgets: set a USD monthly limit of $10 (alerts fire only when a save crosses 80 % or 100 %, not for a limit already passed) | Limit shows with this month's USD spend, below 80 % |
| 7 | Expenses → Add expense: amount in USD above $10, converted EUR, work expense, return-by date, pick the date with the calendar button, attach a PDF and a photo | Saves; detail shows both amounts, the work status and a thumbnail per file; a tap opens each full screen, pinch zooms, Back returns; a budget alert notification for the USD limit appears |
| 8 | Edit that expense: change the category and the amount | Changes show in the list and the Overview |
| 9 | Scan a paper receipt (real). While the scanner is open, wait 40 s. On the confirm form turn on "Work expense, to be paid back", note the receipt date, Save | Scan returns to the confirm form, not to the lock screen; suggested category is editable; Save works |
| 10 | Settings → Export → Trip export: pick dates covering steps 7-9, including the scanned receipt's printed date, template "Expense claim (USD and EUR)", keep the prefilled rate | CSV and receipts zip are made; the zip size shows; Share opens the share sheet. Open the CSV on the laptop: one row per work expense, $ and € columns, totals row |
| 11 | Settings → Backup: pick a new, empty folder (an old export folder may hold a damaged copy that export reuses and restore then rejects), Export now | Export finishes with no "could not be used" line; the folder has the export. **Any problem line: stop here, do not run step 12** (restore erases first, and real expenses missing from the export would be lost) |
| 12 | Settings → Backup: Erase and restore from that folder | Everything from steps 4-9 is back, each with its attachment rows |
| 13 | Update safety: `scripts/install-release.sh vX.Y.Z` again (same APK, installed as an update) | App opens after unlock with every expense; no "data key lost" screen |
| 14 | Settings → App updates | Says up to date. Once a newer release exists: it shows the new version; tap it to download, and it reaches "Confirm the update in the system dialog" (or Advanced Protection blocks the install), never "failed its security check" (ADR 0180) |
| 15 | Photos survived restore and update: repeat step 10 | The zip holds the receipt from step 7 and the scan from step 9, no "could not be read" line; one image opens on the laptop. In the app, both expenses still show their thumbnails |

## After

- All rows pass: the release is good for daily use. Delete test entries if wanted.
- Any FAIL: tell the release thread the step number and attach `crash.txt`; a fix release follows.
