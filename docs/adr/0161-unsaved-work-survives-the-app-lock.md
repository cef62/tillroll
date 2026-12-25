# 0161. Unsaved work survives the app lock

- Status: proposed
- Date: 2026-12-19
- Step: Z2 (trip-ready release)

## Context

While the app is locked, `App` composes only the lock screen (ADR 0110, 0111: keeping the app composed under it
would leave it reachable by Back and TalkBack). Every screen leaves the composition, so a scan in progress or a
half-typed expense was lost whenever the auto-lock engaged: put the phone in a pocket for 30 s on the confirm
screen and the receipt had to be scanned again. ADR 0111's allowance covers only the time spent in the scanner.
`rememberSaveable` does not help: a scan holds the JPEG, too large for the saved-state Bundle.

## Options considered

1. Keep the app composed under the lock screen. Rejected in ADR 0111.
2. A ViewModel per screen. Needs a new dependency and navigation-entry scoping; state still has to be cleared when
   the screen closes.
3. A small in-memory store above the lock branch in `App`, keyed by screen, that keeps a value while the lock is the
   reason its screen left the composition and drops it otherwise.

## Decision

Option 3. `RetainedStore` lives in `App` above the lock branch; `App` tells it the lock state while composing, and it
counts lock engagements. `rememberRetained(key)` returns the stored value, or creates it, and drops it on dispose
only if the app is unlocked and no lock engaged since that screen was composed. The count matters because Compose
can dispose a subcomposition (a Scaffold's content) late, after the app is unlocked again. `ScanFlow` and `ExpenseEditor` keep
their whole state there. `ScanFlow` remembers which scan attempt already returned, so coming back does not open the
scanner again; a save marks the flow done inside its non-cancellable part, so a lock during a save closes the flow
after unlock instead of offering to save twice.

## Consequences

- A scan or a typed expense survives any lock length while the activity lives. Process death, or a change that
  recreates the activity (dark mode, locale, font scale), still loses it.
- Screens that use `rememberRetained` must use a key unique among screens composed at once, and close through
  `rememberClosing(key, onClose)`, which drops the value at once: an exiting screen stays composed during its exit
  animation, and a new one with the same key would otherwise get the old state.
- `ponytail:` a screen left by the system Back gesture whose exit animation is cut short by Home and a lock keeps its
  value until the same screen opens again (one value per key, never more). A purge of keys no composition took
  after the first unlocked frame is the upgrade if that matters.
- Without a store (tests, previews) `rememberRetained` is `remember`.
