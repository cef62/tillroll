# 0160. One shared expense form, where saving confirms

- Status: proposed
- Date: 2026-12-19
- Step: Z2 (trip-ready release)

## Context

The trip-ready release (v0.2.0) needs manual add, edit, Google Pay draft confirm and scan confirm, and the owner's
work-trip claim needs, per expense, the date, a category, both currencies when they differ, cash or card, and the
receipts. Step 2B had its own scan form (`ScanForm`) with only amount, date, time, shop and reminder dates, and saved
no category, because a category guessed at save would have taught the 2C learner its own guess (learning
2026-12-16-2B). The schema is frozen (ADR 0050, 0052): `Expense` already has `converted`, `reimbursement`, `note`,
`accountId`, `returnBy` and `warrantyUntil`, but there is no payment-method field.

## Options considered

1. A separate form per entry point (add, edit, confirm, scan). Rejected: four copies of the same validation.
2. One form state (`ExpenseForm`) and one saver (`ExpenseSaver`) in `:shared`, one set of fields
   (`ExpenseFields`) that the add/edit screen and the scan confirm screen both draw, and a separate "confirm"
   action for drafts.
3. As 2, but saving the form always confirms, so a draft is confirmed by opening it in the form and saving.

## Decision

Option 3.

- `ExpenseForm` (`:shared` `expense/`) holds every field as typed text; `isValid` checks: amount and converted
  amount are non-zero minor units of their currency; the converted amount is optional, in another currency than
  the charge, with the same sign; dates are real and in years 1900-9999; the time is optional (`15:32`, `1532`,
  `15.32`); the shop is not blank. `ScanForm` is gone; `scanForm(parsed, today)` pre-fills an `ExpenseForm`.
- `ExpenseSaver.save` writes a new expense or an edit, adds and removes attachments, and leaves the store as it was
  on failure. Saving sets `CONFIRMED`. An edit keeps the stored id, source, `sourceRef`, creation time, zone and
  reimbursed amount; when the user did not touch the date and time it keeps the exact stored instant (a Wallet
  notification's milliseconds). An expense deleted while the form was open is not brought back.
- Category: the form shows the 2C learner's suggestion in the category chips with a "Suggested" hint, and follows
  the shop name until the user picks a chip (None included). A saved category is therefore always one the user saw
  (ADR 0100). A draft's empty category is open to suggestions; a confirmed expense's choice, even none, is kept.
  New categories can be added from the form by name; an active one with the same name (any case) is reused.
- Work expense: a switch; on, `reimbursement` is set with the chosen status (to claim, claimed, paid back) and
  keeps any stored reimbursed amount; off, it is null.
- Cash or card, with no schema change: cash links the one active `CASH` account, created on first use and named
  "Cash"; card keeps the expense's account (a Wallet card) unless it is the cash account, and otherwise has none.
  The trip export reads no account, or a `CARD` account, as card.
- Proofs: a receipt is taken with the ML Kit document scanner (camera or gallery); an invoice or other proof is
  picked as a photo or PDF (at most 20 MB; HEIC and other image types are converted to JPEG). Files are stored at
  full size; the trip export makes the small copies.
- Wiring: `ExpenseEditor` (stateful, takes the repositories) is the add/edit/confirm screen; `:androidApp`'s
  `ExpenseFormEntry` fills it with the real store. Z1 owns navigation and puts it in the Edit slot.

## Consequences

- One place to change a field or a rule; the scan screen gained category, cash/card, work, note and converted.
- A linked scan applies the whole form to the Google Pay draft. Drafts come only from capture (no category, note
  or converted amount), so nothing is overwritten that the user entered.
- The cash account's currency is the first cash expense's; it is informational.
- `ponytail:` "the other currency" is unique while there are two (ADR 0013); a third makes it a picker.
