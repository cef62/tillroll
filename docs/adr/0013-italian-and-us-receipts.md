# 0013. Support Italian and US receipts and payments from v1

- Status: accepted
- Date: 2026-12-07
- Step: G0

## Context

Matteo travels to the US often for work, so many of his receipts and Google Pay payments are in US dollars. The plan
assumed Italian receipts in euros only.

## Options considered

1. Italian receipts only in v1, US later.
2. Italian and US receipts and payments from v1.

## Decision

Option 2, on Matteo's word.

- Every amount is stored as integer minor units plus an ISO 4217 currency code (`EUR`, `USD`); there is no amount
  without a currency.
- The 0C set mixes both countries and records a currency per receipt (`test-fixtures/README.md`).
- 1B measures accuracy separately for Italian and US receipts. Each must meet the gate on its own: 85% or more for
  total and date, 70% or more for shop.
- The parsers handle both formats: decimal comma and point, `DD/MM` and `MM/DD` dates, US tax and tip lines, and
  Wallet notifications in Italian and English.

## Consequences

- How to show totals and budgets across currencies (convert, or keep per currency) is open. Step 2.0a must decide it
  in an ADR before the domain contract freezes.
- Ambiguous dates such as `03/04` need the receipt's country; the parser takes country or currency as input.
