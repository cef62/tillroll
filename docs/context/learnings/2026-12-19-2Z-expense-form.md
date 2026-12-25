# 2026-12-19 · Lane Z2 · Shared expense form

- Expected: one add/edit/confirm form with every field the trip claim needs, the scan screen moved onto it, the
  scanner allowance wired, in about a day, with the logic verified in the sandbox and the UI in CI.
- Happened:
  - Three lanes (Z1 wiring, Z2 form, T1 export) started the same minute and all touch the expense. Agreeing the
    boundary first (Z1 owns `MainActivity`, `TillrollApp` and the slots; Z2 owns the form and one entry composable;
    T1 reads cash/card from the account kind) took a few messages and avoided editing the same lines.
  - The schema has no payment method, but the claim needs cash or card. Linking one "Cash" account, created on first
    use, covers it with no migration (ADR 0160).
  - The 2D allowance only covers time spent in the scanner. The bigger loss was the lock engaging on the confirm
    screen itself (phone in a pocket), which dropped the scan. `rememberSaveable` cannot hold the JPEG; a small store
    above the lock branch that keeps state only while the lock is the reason fixed it (ADR 0161).
  - A save cancelled by the lock (the screen leaves the composition) still completes, being non-cancellable, but the
    code after it did not run, so the form came back and a second tap would have added the expense twice. The
    bookkeeping (mark done, remember the saved expense) now runs inside the non-cancellable part.
  - A suggestion lookup that finished after the user kept typing would have written back the form as it was when
    the lookup started; the suggestion is now applied as an update to the current form.
  - The sandbox still cannot reach Google's Maven, so the domain, form, saver and scan logic (38 tests) ran in a
    throwaway JVM Gradle project, and ktlint ran from its release jar; Compose and Robolectric run only in CI.
- Root cause: the lock removes the whole app from composition by design, so any screen holding work in `remember`
  silently loses it; the earlier lanes each noted it as a ponytail instead of fixing it once.
- Rule from now on:
  - A screen that holds unsaved user work keeps it in `rememberRetained`, never plain `remember`.
  - Anything that must happen once a save succeeded goes inside the save's non-cancellable block.
  - A late async result is applied as an update to the current state, never by replacing it with a captured copy.
  - Parallel lanes on one feature agree file ownership in the first hour, in writing, before any code.
- Estimate vs actual: estimated a day; about 2 hours of agent time to the first CI run.
