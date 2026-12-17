# 0091. The real receipt set runs in CI from an encrypted secret, with counts-only output

- Status: accepted
- Date: 2026-12-16
- Step: 2B

## Context

The 2B gate asks that parser accuracy over the 0C set runs in CI and never drops below spike 1B (ADR 0020, 0021).
The set is the owner's real receipts: the OCR text holds names, addresses, a fiscal code and purchases. The
repository is public, so its files, CI logs and Actions artifacts are public too.

## Options considered

1. Pack the OCR files and `receipts.csv` into an Actions secret; CI unpacks them into the runner's temp folder.
2. Keep the set local only and waive "runs in CI".
3. Commit anonymised copies (invented names and addresses, real amounts and dates).

## Decision

Option 1, on the owner's choice (2026-12-16).

- `scripts/set-receipt-secret.sh <0C folder>` (owner, needs only `gh`) packs `receipts.csv` and the `.ocr.json` of
  each row, `tar.xz` + base64, into the `RECEIPT_SET_0C` secret. No photos. The 26-receipt set packs to about
  31 KB, under GitHub's 48 KB limit.
- The CI `receipts` job unpacks it and runs `ReceiptSetTest.realSetDoesNotDropBelowSpike1B`. The test prints a
  per-country table of counts only; the report with receipt details is written only when
  `TILLROLL_RECEIPTS_DETAILS=1` (set by `scripts/receipt-report.sh`, local runs). A set that cannot be read fails
  with the error's class name only, since JSON and CSV errors quote their input. The job uploads no artifacts.
- The gate per country: at least as many receipts as 1B measured (12 IT, 14 US) and, for total, date and shop, a
  share not below 1B's (IT 11/10/10 of 12, US 13/12/11 of 14). Slowest scan to result stays under 3 s.
- Without the secret the job fails, except on forks and Dependabot, which get no secrets and skip with a warning.

## Consequences

- When the set grows or its ground truth changes, the owner reruns the script; the gate compares shares, so a larger
  set keeps working.
- A workflow change in a pull request from this repository could print the secret: review workflow diffs as closely
  as code (the signing keys carry the same risk, ADR 0070).
- Accuracy on scanner output (ADR 0021) still needs the owner to scan the Italian receipts through the app and
  refresh the secret with those OCR files.
