# 0013. Support Italian and US receipts and payments from v1

- Status: accepted
- Date: 2026-12-07
- Step: G0
- Supersedes: 0004, receipt scope only (Italian and US instead of Italian); the ML Kit choice stands

## Context

The owner often shops in the US, so many receipts and Google Pay payments are in US dollars. The plan and ADR 0004
assumed Italian receipts in euros only. This ADR widens the receipt scope of ADR 0004.

## Options considered

1. Italian receipts only in v1, US later.
2. Italian and US receipts and payments from v1.

## Decision

Option 2, on the owner's word.

- Every amount is stored as integer minor units plus an ISO 4217 currency code (`EUR`, `USD`); there is no amount
  without a currency: the domain money type has no constructor without one (step 2.0a).
- The 0C set mixes both countries: 26 or more receipts (the plan asked for 30), at least 10 per country, and records a currency per receipt (format in
  `test-fixtures/README.md`, added with the 0C checker in PR #6).
- 1B measures accuracy separately for Italian and US receipts. Each must meet the plan's 1B thresholds on its own
  (copied from the plan: 85% or more for total and date, 70% or more for shop).
- The parsers handle both formats: decimal comma and point, `DD/MM` and `MM/DD` dates, US tax and tip lines, and
  Wallet notifications in Italian and English.

## Consequences

- With about 10 receipts per country, one wrong receipt moves that country's score by about 10 points; 1B reports
  counts beside percentages, and the set grows as receipts come in.

- How to show totals and budgets across currencies (convert, or keep per currency) is open. Step 2.0a must decide it
  in an ADR before the domain contract freezes.
- Ambiguous dates such as `03/04` need the receipt's country; the parser takes country or currency as input.
