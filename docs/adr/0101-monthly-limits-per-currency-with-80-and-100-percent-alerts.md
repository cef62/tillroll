# 0101. Monthly limits per currency, alerts at 80 % and 100 %, and the 2C module

- Status: proposed
- Date: 2026-12-16
- Step: 2C

## Context

Step 2C adds monthly limits with alerts at 80 % and 100 %, a month view and per-category bars. ADR 0050 fixes that
budgets and totals stay per currency with no conversion, totals use the charged amount, and the month comes from the
purchase date at the place of purchase. Phase 2 lanes run in parallel and each owns its own Gradle module.

## Options considered

1. Which expenses count: confirmed only, or drafts too.
2. Alert delivery: system notifications now, or the alert logic and in-app alerts now with notifications wired where
   expenses are saved.
3. Where the screens live: in `:shared` next to the shell, or in a lane module the shell wires in.

## Decision

- **Counting:** an expense counts toward a limit when its `Occurrence.date` is in the month, its charged amount is
  in the limit's currency, and its category matches (no category on the limit = all spending). Drafts count: a
  captured Google Pay payment is money spent before it is confirmed (owner confirmed, 2026-12-16). Refunds
  (negative amounts) reduce the total.
  Reimbursed work expenses still count; the charged amount was spent.
- **Levels:** `NEAR` when spent × 100 ≥ limit × 80, `OVER` when spent ≥ limit, in integer minor units (no rounding;
  amounts are below 2^53, so the product fits a `Long`). Percent shown is rounded down and never below 0.
- **Alerts:** the month view lists every limit at `NEAR` or `OVER`, over-limit first, and colours its bar.
  `raisedAlerts(before, after)` returns the limits whose level rose between two readings; whoever saves an expense
  (2A listener, 2B confirm, 2Z wiring) posts one system notification for each. Posting them needs the store opened
  in the app, which this step does not do.
- **One limit per category and currency:** saving a limit onto a category and currency that already have one
  updates that one (`limitSave`), so the repository's uniqueness rule never fails in the UI. Limit writes run one at
  a time and are planned on the stored budgets (not the screen's snapshot), in a scope the app passes in that
  outlives the screen. A merge updates first and deletes second: interrupted, it leaves an extra limit, never a lost
  one (the frozen repository has no transaction across both).
- **Month view:** per currency, in `Currency` order: total, count, the all-spending limit, and one bar per category
  scaled to the largest category in that currency. A category with a limit but no spending shows at zero.
- **Module:** `:spending` (KMP, depends on `:shared`) holds the logic, the stateless `MonthScreen` and
  `LimitsScreen`, and `OverviewRoute` / `LimitsRoute`, which wire them to the repositories. The shell's Overview and
  Budgets entries switch to the routes in step 2Z, once the app opens the store; until then the shell keeps its
  empty screens. Screenshot tests use demo data in `:androidApp` `src/testDebug`.

## Consequences

- No contract change: all of 2C reads the frozen repository interfaces.
- Until 2Z, the dashboard is visible in screenshot tests only, not in the installed app.
- If the owner prefers drafts not to count, it is a one-line filter in `budgetStatuses` and `MonthSummary.of`.
- Amounts are formatted in English (`€1,234.56`) until a second language comes.
