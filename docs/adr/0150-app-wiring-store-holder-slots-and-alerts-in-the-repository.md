# 0150. App wiring: one store holder, feature slots, and budget alerts inside the expense repository

- Status: accepted
- Date: 2026-12-19
- Step: 2Z (lane Z1 of the trip-ready release)

## Context

Phase 2 lanes shipped their features in modules above `:shared` (`:spending`, `:scan`, `:backup`) or as stateless
screens with routes that take the repositories, and left the wiring to 2Z (ADR 0090, 0101, 0120). Before this step
the shell showed placeholders on the Overview, Expenses, Budgets and detail screens; the store was opened in three
places (`MainActivity` for the capture screen, `ScanEntry`, the Wallet listener) through `AppData.open`; budget alerts
(ADR 0101) were computed nowhere, because every saver would have had to call `raisedAlerts` itself; backup had no UI.
The trip-ready plan asks for: one store holder opened after unlock, real Expenses list and detail, the 2C dashboard
and limits, budget alerts after every save, and Settings entries for export and restore. Import stays out of the UI
(ADR 0120: not safe beside live saves). The shared add/edit form is lane Z2's; trip export is lane T1's.

## Options considered

1. Shell access to the store: pass a repository bundle into `:shared` and build every screen there; or keep feature
   screens in their modules and let the platform fill named slots, as the scan slot already did (ADR 0090).
2. Budget alerts: each saver (capture, scan, form, quick confirm) calls the budget logic after its save; or one
   `ExpenseRepository` decorator compares the month's budget levels before and after every `upsert`.
3. Restore from Settings while the store is open: refuse unless the key is lost; or close the open store, restore,
   and hand every reader the new store.

## Decision

- **Slots.** `TillrollApp` and `App` take one `AppSlots` (overview, expenses, budgets, expenseDetail, editExpense,
  scan, backup). A null slot shows the shell's placeholder, so the shell stays testable alone. `MainActivity` fills
  the slots with the `:spending` routes (`OverviewRoute`, `ExpensesRoute`, `ExpenseDetailRoute`, `LimitsRoute`), the
  scan flow and `BackupEntry`. Lanes Z2 and T1 add their slot (`editExpense`, `tripExport`) the same way.
- **One store holder.** `AppData` in `:androidApp` holds a `StoreState` (`Opening`, `Ready(Store)`, `KeyLost`,
  `Unavailable`, `Restoring`) as a `StateFlow`. `AppData.open` is the only way to the store. The UI opens it once the
  app is unlocked and retries while it is unavailable; the listener opens it when a payment arrives. Screens draw
  through `WithStore(title, onBack) { store -> }`, which shows opening, key-lost and restoring states and is keyed on
  the `Store`, so a restore that replaces it rebuilds every screen. The capture cache is keyed on the `Store` too.
  The daily reminder check (ADR 0130) is the one exception: it runs in `:reminders`, which cannot see `AppData`,
  and opens its own read-only handle, as before.
- **Alerts in the repository.** `Store.expenses` is `AlertingExpenses` (`:spending`): around each `upsert` and
  `delete` (deleting a refund raises spending) it reads
  the budget statuses of the expense's month, saves, reads them again and passes `raisedAlerts` to `BudgetAlerts`,
  which posts one notification per budget (a later level replaces it). Saves through one store run one at a time.
  Alerts are best effort: a failed read or notification never undoes the save. `Store.data` is the plain store for
  backup and restore, which must not alert.
- **Expenses tab.** Drafts from every month first ("To confirm"), then the month's confirmed expenses with a month
  switcher. The detail shows every field, Edit (the Z2 form), Delete (asks first), and for a draft a confirm card with
  the category chips, preselected with the learner's suggestion (ADR 0100) when the draft has none; Confirm waits
  for the suggestion to load, and a tap always wins over a suggestion that arrives later. Confirming there
  saves the category the user saw, never a hidden guess (the 2B lesson). It reads the stored copy first and leaves an
  expense already confirmed alone.
- **Backup in Settings.** The folder comes from the system picker (`OpenDocumentTree`) with a persisted grant, kept
  in preferences; access lost means no folder. Export and "Erase and restore" (asks first, says what is lost) run in
  `AppData.scope`, so leaving the screen does not stop them. Restore holds the store lock (the listener waits and saves
  into the restored store), closes an open store after a 500 ms pause for screens to drop it, runs `restore`
  (ADR 0120), and reopens the old store when the folder holds no export. The screen shows a key-lost notice and the
  `restorePending` warning. A test-only folder replaces the picker in the device test.

## Consequences

- Every saver gets alerts with no code of its own, including Z2's form and future savers, as long as they save
  through `Store.expenses`. A saver that writes `Store.data.expenses` skips alerts: only backup does.
- Opening the store only after unlock means the capture screen and the tabs show "opening" for a moment after
  unlocking; the listener still opens it in the background, as before (ADR 0110: the lock guards the UI, not the key).
- The 500 ms release pause before closing the store on restore is a heuristic (marked `ponytail:`): a screen still
  reading the closed store fails that query. Restore is rare and deliberate; a reference-counted store fixes it if
  it is ever seen.
- Quick confirm duplicates a small part of the Z2 form (status and category only); everything else goes through Edit.
- Import from a folder into a running app stays out (ADR 0120); restore is the only way back from a folder.
- The gate test runs on the debug build; the R8 build is checked at the release step (ADR 0151).
