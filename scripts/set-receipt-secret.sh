#!/usr/bin/env bash
# Step 2B (ADR 0090): packs the 0C set's receipts.csv and the <image>.ocr.json files it lists into the RECEIPT_SET_0C
# repository secret, which the CI `receipts` job unpacks to run the accuracy gate. No photos leave the folder.
# Needs gh (logged in) and tar with xz (macOS and Linux have both). Usage: scripts/set-receipt-secret.sh <0C folder>
set -euo pipefail
dir="$(cd "${1:?usage: scripts/set-receipt-secret.sh <0C folder>}" && pwd)"
cd "$dir"
[ -f receipts.csv ] || { echo "no receipts.csv in $dir"; exit 1; }
files=()
# First column of every row after the header: CR from Excel and quotes stripped; the last row may lack a newline.
# A missing OCR file stops the script: CI would count that receipt as a parser failure.
while IFS=, read -r image _ || [ -n "$image" ]; do
  image="${image//\"/}"
  [ -n "$image" ] || continue
  [ -f "$image.ocr.json" ] || { echo "no $image.ocr.json in $dir"; exit 1; }
  files+=("$image.ocr.json")
done < <(tail -n +2 receipts.csv | tr -d '\r')
[ ${#files[@]} -gt 0 ] || { echo "no OCR files for the rows of receipts.csv"; exit 1; }
packed="$(tar -cJf - receipts.csv "${files[@]}" | base64 | tr -d '\n')"
# GitHub refuses secrets over 48 KB.
[ ${#packed} -le 48000 ] || { echo "packed set is ${#packed} bytes, over the 48 KB secret limit"; exit 1; }
printf %s "$packed" | gh secret set RECEIPT_SET_0C --repo cef62/tillroll
echo "RECEIPT_SET_0C set: ${#files[@]} OCR files, ${#packed} bytes"
