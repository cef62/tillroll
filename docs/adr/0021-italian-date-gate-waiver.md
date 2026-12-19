# 0021. Waive the 1B Italian date gate at 83%

- Status: accepted
- Date: 2026-12-08
- Step: 1B

## Context

The 1B gate asks for 85% or more on total and date, and 70% or more on shop, for Italian and US receipts separately
(ADR 0013). On the owner's 26 receipts (12 Italian, 14 US), photographed with the phone camera and read by parser v0
with the OCR-robustness rules of ADR 0020, everything passes except Italian dates: 10 of 12 (83%), one receipt short.
One miss is an OCR misread of the date digits; the other is a document that is not a shop receipt, whose printed
date differs from the date the owner recorded.

## Options considered

1. Rerun the Italian set through the document scanner (the app's real input) and measure again.
2. Accept 83% with a waiver and let step 2B improve dates.
3. Wait for a bigger Italian set.

## Decision

Option 2, on the owner's word (2026-12-08). Spike 1B passes with Italian dates at 10/12.

## Consequences

- Step 2B must measure dates again, on scanner output, and close the gap; its gate is unchanged.
- With about 10 receipts per country one receipt is about 8 points, so the set should grow before 2B's gate.
