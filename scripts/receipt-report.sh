#!/usr/bin/env bash
# Receipt accuracy on the 0C folder (photos, receipts.csv and <image>.ocr.json from scripts/pull-ocr.sh): per-country
# counts, failures by cause, and a failure when a country drops below the spike 1B result (ADR 0090).
# The report holds receipt details, so it stays in scan/build/ (not in git). Usage: scripts/receipt-report.sh <folder>
set -euo pipefail
dir="$(cd "${1:?usage: scripts/receipt-report.sh <folder>}" && pwd)"
cd "$(dirname "$0")/.."
rm -f scan/build/reports/receipts/report.md  # never show an older run's report as this one
TILLROLL_RECEIPTS="$dir" TILLROLL_RECEIPTS_DETAILS=1 ./gradlew --no-daemon :scan:testAndroidHostTest \
  --tests '*ReceiptSetTest.realSetDoesNotDropBelowSpike1B' --rerun || status=$?
cat scan/build/reports/receipts/report.md 2>/dev/null || true
exit "${status:-0}"
