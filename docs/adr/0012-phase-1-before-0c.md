# 0012. Start Phase 1 before the 0C receipt set is complete

- Status: accepted
- Date: 2026-12-07
- Step: G0

## Context

Gate G0 needs 0A, 0B and 0C passed. 0A and 0B are merged and the owner installed the debug build. 0C (30 or more real
receipts with ground truth) is the owner's and is still being collected. The owner asked to start Phase 1 meanwhile. The plan
says a gate passes with an exception only on the owner's word, recorded as an ADR.

## Options considered

1. Wait for 0C before any Phase 1 step.
2. Pass G0 with 0C as a recorded exception and start 1A, 1B and 1C now.

## Decision

Option 2, on the owner's word. 1A and 1C do not use the receipt set. 1B builds the scan pipeline and its evaluation
harness now, and runs its accuracy gate only once 0C is merged. G1 cannot pass until 0C is merged.

## Consequences

- 1B may tune its parser on too few examples before the real set arrives; its gate numbers count only on the full set.
- Phase 1 runs about one week sooner.
