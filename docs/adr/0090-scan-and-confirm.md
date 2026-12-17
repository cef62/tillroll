# 0090. Scan and confirm: a :scan module, a 10-minute link to Google Pay drafts, and the form as the only editor

- Status: proposed
- Date: 2026-12-16
- Step: 2B

## Context

Step 2B turns spike 1B (ADR 0020) into the app's scan flow: document scanner, OCR, parser, a pre-filled form, and a
link from the scan to the Google Pay draft of the same purchase. Its gate: parser accuracy over the 0C set runs in CI
and does not drop below the 1B result; "same amount within 10 minutes" links; a UI test covers the whole flow. Six
lanes run in parallel, each in its own module, against the frozen domain contract (ADR 0050). Nothing in the app
opened the encrypted store yet (ADR 0052).

## Options considered

1. Where the code lives: keep the parser in `:shared` and the scan UI there too, or a new `:scan` module.
2. Matching: by amount and time only; by amount, time and merchant name; or by amount on the same day.
3. A linked scan: confirm the Google Pay draft and attach the receipt to it, or keep two expenses linked by a field.
4. Keeping the form across activity recreation: a ViewModel (needs `lifecycle-viewmodel-navigation3`), saved state,
   or letting the activity handle configuration changes itself.

## Decision

- **Module `:scan`** (KMP library on `:shared`): the OCR format and parser moved here from `:shared` `receipt/`
  (package `app.tillroll.scan.receipt`), plus matching, saving, the confirm form and the scan flow in `commonMain`,
  and the ML Kit scanner in `androidMain`. ML Kit leaves `:androidApp`'s debug-only dependencies for `:scan`; the
  spike screen stays in debug builds for measuring the set and reads photos with ML Kit directly.
- **Printed time.** The parser also reads the receipt's time (`ParsedReceipt.time`): on the date's line first, else
  a line labelled `ORE`, `ORA` or `TIME`, else the first time anywhere; `HH:MM`, `HH:MM:SS`, `h:mm AM/PM`, and in
  Italy `15.32` next to the date or after `ORE`. Lines with an expiry word or opening hours are skipped. On the real set it finds a time on 22 of 26 receipts; the other four print
  none or an impossible one (`18:63`).
- **Matching** (`findPaymentFor`): same amount and currency, a Google Pay **draft**, whose instant is within
  **10 minutes** of the printed time in the phone's zone, bounds included. The nearest wins; a tie goes to the older
  payment. A receipt with no time is never linked: without an instant the rule cannot hold. Merchant names are not
  compared: Wallet's (`SumUp *Bar`) and the receipt's rarely agree.
- **The form decides.** The match is recomputed whenever the amount, date or time changes, so the card always shows
  the payment that will be linked; a switch on the card unlinks it. The saver checks the rule again against the
  form as saved.
- **Saving** (`ScanSaver`): linked, the draft becomes `CONFIRMED`, keeps its id, source, `sourceRef`, account and
  exact Wallet instant (ADR 0050), takes the form's shop name and gains the JPEG as a `RECEIPT` attachment. Not
  linked, a new `SCAN` expense, confirmed. Expense and attachment are stored together or not at all: the second step
  undoes the first on failure or cancellation. The draft is read again before saving; if it was confirmed or deleted
  meanwhile, the scan is saved as a new expense rather than overwrite the user's edit.
- **No category yet.** A scanned expense is saved without a category. Step 2C's suggestion (ADR 0100) learns only
  from categories the user chose, so a suggestion stored without being shown would teach the learner its own guess.
  Step 2Z adds the suggested category to the form, editable, together with budget alerts after a save.
- **Return-by and warranty dates** are optional fields of the form and saved on the expense, so step 2F's reminders
  have data from scanned purchases.
- **Store holder.** `AppData` in `:androidApp` opens `TillrollData` once per process for the first screen that needs
  it; `KeyLost` and `Unavailable` show a message and change nothing (ADR 0040). The app lock (2D) does not touch the
  data key, so it builds on this.
- **Navigation.** `TillrollApp` takes the scan flow as a slot, filled by `:androidApp`, because `:scan` sits above
  `:shared`. The placeholder stays the default for the shell's own tests.
- **Recreation.** `MainActivity` handles rotation, size, density and keyboard changes itself
  (`android:configChanges`), so the flow's state, which lives in the composition, survives them. A dark-mode switch
  still recreates the activity (`enableEdgeToEdge` sets the status bar icons only in `onCreate`), and so does process
  death: both start the scan over.
- **Form input.** Times are typed as `15:32`, `15.32` or `1532` (the number keyboard has no colon), minutes only.
  Save stays enabled and does nothing on an invalid form, whose errors show under each field: a disabled button's
  text fails the contrast check. The save itself is not cancellable, so Back cannot leave half of it.

## Consequences

- Other lanes add their own slots to `TillrollApp`; small merge conflicts there and in `MainActivity` are expected
  and left to whoever merges second (2Z).
- A receipt scanned long after paying, or in another zone than the payment, will not link; the user saves it as a new
  expense. If that turns out to be common, a same-day fallback with exactly one candidate is the next step.
- The manual add/edit form is not built here; it should reuse `ScanForm`'s validation when it is.
- The app lock (ADR 0110) removes the whole app from the composition while locked. The scanner is another activity,
  so a scan that keeps the scanner open past the auto-lock delay comes back to a locked app and starts over. If
  that bites, the flow's state moves to a holder outside the composition. `rememberMlKitScanner(onLaunch)` is the
  hook for the lock's longer allowance for the scanner, proposed by 2D in pull request 28; it is wired once that
  merges.
- `configChanges` is app-wide: a screen that relies on the activity being recreated (none today) must not.
