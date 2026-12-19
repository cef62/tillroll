# 2026-12-19 · Step 2Z (lane Z1) · Wiring the app screens to the store

- Expected: wiring only (each lane had shipped screens and routes), about a day, verified in CI because the sandbox
  cannot reach `dl.google.com`.
- Happened: the wiring needed four pieces no lane owned. The shell could not see the feature modules (they depend on
  `:shared`, not the reverse), so the scan slot pattern grew into `AppSlots`. Three places opened the store, and a
  restore must replace it under all of them, so `AppData` became a state holder and screens draw through `WithStore`,
  keyed on the store. Budget alerts had no caller: putting them in an `ExpenseRepository` decorator covered capture,
  scan and the parallel Z2 form with no code in any of them. And a quick confirm of a Google Pay draft as it is would
  have taught the category learner "no category" for that shop (ADR 0100 treats no category as a choice), so the
  confirm card shows the category chips with the suggestion preselected. Logic tests ran green in a throwaway JVM
  Gradle project before the first CI run; the first CI build compiled, failing only on the expected Settings screenshot.
- Root cause: lanes split by module leave cross-cutting concerns (store lifetime, notifications after a save, the
  learner's view of a confirm) to integration, and each looked like "just wiring" from inside its own lane.
- Rule from now on:
  - A side effect every writer must have (alerts, audit) goes in a repository decorator, not in each writer.
  - Anything that can replace the store (restore) needs one holder with observable state; screens key on the
    instance, caches compare it by identity.
  - Before saving a value the user did not see (a guessed category, a default), check what the learner or a later
    feature reads from it.
  - A read, check and write sequence (confirm a draft, find the month a write touches) runs under the same lock as
    the writes it races; a writer from outside the UI (the Wallet listener) holds the store holder's lock while it
    writes, so a restore cannot erase its save. Copilot found both after review passed.
  - Agree the slot and store API with parallel lanes in the first hour, and push a skeleton early so they build on it.
- Estimate vs actual: estimated one day; skeleton compiled in CI after about 2 hours of agent time.
