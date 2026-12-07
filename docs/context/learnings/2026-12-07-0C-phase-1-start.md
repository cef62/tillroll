# 2026-12-07 · Step 0C and gate G0 · Phase 1 starts with 0C open, and US receipts join the scope

- Expected: G0 passes with all three Phase 0 steps done, and receipts are Italian only.
- Happened: 0C is still being collected when the owner asked to start Phase 1, and US receipts and payments are needed too
  (ADR 0012, ADR 0013).
- Root cause: the plan was written before asking where and how the owner actually shops.
- Rule from now on: when a step depends on real-world data, ask the owner about its spread (countries, languages,
  currencies, devices) before writing the gate.
- Estimate vs actual: Phase 0 was planned at 3 to 4 days; 0A and 0B took one day, 0C is still open.
