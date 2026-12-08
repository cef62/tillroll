#!/usr/bin/env bash
# Spike 1B accuracy gate: parser v0 over the 0C folder (photos, receipts.csv and <image>.ocr.json from
# scripts/pull-ocr.sh). Prints per-country accuracy with counts and failures by cause, and fails below the gate.
# The report holds receipt details, so it stays in shared/build/ (not in git). Usage: scripts/receipt-report.sh <folder>
set -euo pipefail
dir="$(cd "${1:?usage: scripts/receipt-report.sh <folder>}" && pwd)"
cd "$(dirname "$0")/.."
rm -f shared/build/reports/receipts/report.md  # never show an older run's report as this one
TILLROLL_RECEIPTS="$dir" ./gradlew --no-daemon :shared:testAndroidHostTest --tests '*ReceiptSetTest.realSetMeetsGate' --rerun ||
  status=$?
cat shared/build/reports/receipts/report.md 2>/dev/null || true
exit "${status:-0}"
