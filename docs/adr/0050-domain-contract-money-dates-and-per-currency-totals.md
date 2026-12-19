# 0050. Domain contract: money per currency, local purchase dates, and frozen repository interfaces

- Status: accepted
- Date: 2026-12-16
- Step: 2.0a

## Context

Phase 2 runs six feature lanes in parallel against one domain model (delivery plan, "Contracts"). ADR 0013 asks for
every amount as integer minor units plus an ISO currency and leaves open how totals and budgets work across EUR and
USD. Other facts the model must hold, from the owner:

- Foreign charges can show both amounts, e.g. USD 1741.47 charged and EUR 1656.83 billed to a euro card.
- Proofs of payment are not always till receipts (an insurance policy), and work expenses must be reimbursable.
- Google Pay payments arrive as Wallet notifications: title = merchant, text = `€33.50 with <card nickname>`, one
  key and post time per payment (ADR 0030).
- Purchases happen in Italy and the US, so the same instant falls on different dates in the two places.

## Options considered

1. Totals: convert everything to one currency with stored rates, or keep a separate total per currency.
2. Dates: store an instant only and derive the date in the phone's current zone; or store the calendar date at the
   place of purchase, with the exact instant when known and the place's zone.
3. Model: one `Receipt` record as in spike 1C, or an expense with separate attachments.

## Decision

- **Separate totals per currency, no conversion** (owner's decision, 2026-12-16). `Money` refuses to add or subtract
  across currencies; `totals()` groups by currency. A budget is one monthly limit in one currency for one category
  (or for all spending); a category can have one per currency.
- **Totals use the charged amount** (`Expense.amount`, the transaction's currency, as the receipt or notification
  shows it). `Expense.converted` holds the billed amount in another currency when known; it is informational (for
  reconciliation and reimbursement) and never enters totals.
- `Money`: `Long` minor units, `Currency` enum `EUR`, `USD` (2 minor digits each; a new currency is an enum entry and
  an ADR), bounded to ±(2^53 − 1) so JavaScript reads every export exactly (ADR 0040). `Money.parse` reads only a
  plain decimal with a point; locale formats stay in the scan and Wallet parsers.
- **`Occurrence` = date + optional instant + zone.** `date` is the calendar date at the place of purchase; months,
  budgets and export folders use it, so a purchase at 21:00 on 31 December in Los Angeles stays in December.
  `at` is the exact instant when the source knows it (Wallet post time, a printed time), used to match a scan to a
  payment. `zone` is the IANA zone of the place (the phone's zone at capture). If `at` is set it must fall on `date`
  in `zone`. A printed time in a DST gap moves forward; in the repeated hour the earlier instant is taken; an exact
  instant keeps its own offset.
- **Instants are millisecond precision.** Database and export store milliseconds, so the domain refuses finer
  instants rather than change them on a round trip; `Instant.toMillis()` cuts a clock reading.
- **Entities**: `Expense` (amount, converted, occurrence, merchant, category, account, `Source` MANUAL/SCAN/GOOGLE_PAY,
  `sourceRef` for duplicates, DRAFT/CONFIRMED, note, `Reimbursement` TO_CLAIM/CLAIMED/REIMBURSED with the amount paid
  back, return-by and warranty dates for step 2F, created/updated instants for last-write-wins sync);
  `Attachment` (RECEIPT, INVOICE, PROOF, OTHER; JPEG, PNG or PDF; size and SHA-256); `Category` and `Account`
  (archived, never deleted; an account carries the Wallet card nickname); `Budget`. Ids are UUID text limited to
  letters, digits and `-`, because they name export files.
- A scan linked to a Google Pay draft keeps `Source.GOOGLE_PAY` and gains an attachment. Google Pay's `sourceRef` is
  `wallet:<notification key>:<post time millis>`, unique per source.
- **Repository interfaces** in `app.tillroll.shared.domain` (`ExpenseRepository`, `AttachmentRepository`,
  `CategoryRepository`, `AccountRepository`, `BudgetRepository`) are frozen: a change after this step needs an ADR.
  Reads that drive screens return `Flow`; the rest are `suspend`.
- Every constructor validates, and JSON decoding and database reads go through the same constructors, so bad data
  fails where it enters.

## Consequences

- A dashboard shows one total per currency. If the owner later wants one combined figure, that is a new ADR with a
  rate source; the stored data already keeps both amounts of foreign charges.
- A US trip paid with a euro card counts in the USD total. That is what "no conversion" means; the billed EUR amount
  stays visible on the expense.
- `zone` is the phone's zone at capture, which is right for payments and for receipts scanned where they were made;
  a receipt scanned later at home gets the home zone unless the user edits it. Only `at` depends on it.
- Lanes depend on `:shared` only; `:data` implements the interfaces (ADR 0052).
