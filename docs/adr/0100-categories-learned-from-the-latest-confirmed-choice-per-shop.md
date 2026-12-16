# 0100. Categories learned from the latest confirmed choice per shop, with no stored rules

- Status: proposed
- Date: 2026-12-16
- Step: 2C

## Context

Step 2C asks for categories that learn from shop names: a Google Pay draft or a scanned receipt should arrive with
the category the user would pick. The repository interfaces and the database schema are frozen (ADR 0050, 0052), so a
new rules table would need a schema version, a migration and an export schema change. The same shop shows up under
different names: `Esselunga` in a Wallet notification, `ESSELUNGA S.P.A. VIA ROMA 12 MILANO` on the receipt,
`SumUp *Bar Centrale` from a card terminal.

## Options considered

1. A stored rules table (shop pattern → category), edited by the user.
2. Derive the rules from the expenses already stored: most frequent category per shop.
3. Derive them from the expenses: the latest confirmed choice per shop.

## Decision

Option 3, in `CategoryLearner` (`:spending`):

- Only `CONFIRMED` expenses teach; drafts carry the learner's own guess and would repeat it. A confirmed expense with
  no category is a choice too, so clearing a wrong category sticks.
- Per shop, the expense with the latest `updatedAt` wins (expense id breaks ties), so one correction changes the
  next suggestion. A most-frequent rule (option 2) would ignore a correction until it outnumbers the old choice.
- Archived categories are never suggested; an older choice in an active category is used instead.
- Shops match on a key: lower case; dots and apostrophes dropped; other punctuation as spaces; words with digits
  (store numbers, dates) and legal forms (`srl`, `spa`, `inc`, `llc`, `the`, …) removed when a name remains (a shop
  may be called "Spa"); a leading card-terminal name
  (`sumup`, `sq`, `zettle`, `paypal`, `nexi`, `satispay`) dropped when a name follows.
- No exact key: the first word of the key matches when every learned shop starting with it agrees on one category,
  and the word has three letters or more and is not an Italian article or preposition (`La Rinascente` must not
  match `La Piadineria`).
- Nothing is stored. The capture (2A) and scan (2B) lanes build the learner from `ExpenseRepository.all()` and call
  `suggest(merchant)` when they create a draft.

## Consequences

- No schema, export or interface change; deleting or recategorising expenses changes suggestions at once.
- Building the learner reads every expense (O(n)); fine for years of personal spending, cache it if that grows.
- First-word matching can guess wrong for unrelated shops sharing a first word until the user corrects one; then the
  two disagree and the first word stops matching.
- Accents are kept (`caffè` ≠ `caffe`): common Kotlin has no Unicode normaliser.
