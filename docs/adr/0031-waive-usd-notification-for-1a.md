# 0031. Spike 1A closes without a USD notification

- Status: accepted
- Date: 2026-12-16
- Step: 1A

## Context

The 1A gate asks for 10+ logged Wallet payments in Italy and the US. The owner expects no US trip soon, so no USD
payment notification can be logged in the spike window. Wallet's activity list does show the USD format with an
English UI (`US$18.30`), and the parser reads it (ADR 0030).

## Options considered

1. Keep 1A open until the next US trip.
2. Waive the USD part of the gate; keep the 10+ payments and 90%+ capture criteria, met with EUR payments.
3. Waive the whole gate now.

## Decision

Option 2, chosen by the owner on 2026-12-16. Logging continues with the current build until 10+ EUR payments are
logged and the missed payment of 2026-12-12 is explained or shown not to repeat. The USD format stays covered by the
activity-list fixture and synthetic cases.

## Consequences

The first real USD notification may differ from the activity list. On the owner's next US trip, pull the log and add
an anonymised USD fixture; if it fails, fix the parser then. This ADR is the waiver record CONTRIBUTING.md requires.
