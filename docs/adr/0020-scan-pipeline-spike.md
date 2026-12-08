# 0020. Scan pipeline: ML Kit document scanner, bundled text recognition, OCR JSON and parser v0

- Status: accepted
- Date: 2026-12-08
- Step: 1B

## Context

ADR 0004 picks ML Kit for on-device OCR; ADR 0013 asks for Italian and US receipts, each measured on its own. Spike 1B
must show that scanning and parsing meet the plan's gate per country: total and date 85% or more, shop 70% or more,
scan to result under 3 s. The 0C receipt set is not ready (ADR 0012), and it is personal data in a public repository.

## Options considered

1. Text recognition: bundled Latin model (`com.google.mlkit:text-recognition`) or the Play services one
   (`play-services-mlkit-text-recognition`, smaller APK, model downloaded on first use).
2. Measure accuracy on the scanner's output (each 0C photo imported through the scanner by hand) or on the raw 0C
   photos in a batch.
3. Parser test: hand-written Kotlin strings only, or OCR JSON files from the phone run through the parser on the JVM.

## Decision

- Pipeline: ML Kit document scanner (full mode, one page, gallery import allowed) → bundled Latin text recognition
  → parser v0 in `:shared` (`app.tillroll.shared.receipt`). Bundled model: it works offline from the first scan and
  needs no Play download, which matters for a privacy-first app; the cost is a few MB of APK.
- OCR output is saved as `<image>.ocr.json` (`OcrReceipt`: every text line with its pixel box and block index, plus
  `ocrMs` and `parseMs`). Boxes are kept because ML Kit puts a row's label and amount in different blocks.
- "Scan to result" is measured from the scanned image (scanner closed) to parsed fields, decoding included:
  `ocrMs + parseMs`. Time spent in the scanner UI is the user's, not the pipeline's.
- Accuracy is measured on the raw 0C photos in a batch ("OCR photos" on the spike screen), so the set can be rerun
  in one go. Scanner output is checked on a few receipts for timing and to compare with the raw photos.
- The parser is tested on the JVM over OCR JSON files plus the 0C `receipts.csv` (`ReceiptSetTest`). Six invented
  receipts (`test-fixtures/ocr-synthetic/`) run in CI. The real OCR files stay outside git, next to the photos, and
  run with `scripts/receipt-report.sh <folder>`.
- Parser v0: country from keywords (`TOTALE`, `IVA`, `€` vs `TOTAL`, `TAX`, `$`); total from ranked labels with
  qualifier lines (subtotal, VAT or tax, savings, tip suggestions, cash and change) excluded, amount on the same line,
  nearest row or next line; `IMPORTO PAGATO` beats `TOTALE COMPLESSIVO` (cash rounding); the larger amount wins a
  tie (post-tip total); date as day/month in Italy and
  month/day in the US, swapped when only the other order is valid, a date next to a time (`15:32`; in Italy also
  `15.32` beside the date or after `ORE`) preferred, expiry lines skipped; shop as the first clean line among the top six. A shop matches when the parsed
  name, without case, accents or punctuation, contains the true one, or is inside it and covers 3/4 of it.
- OCR robustness (from the first run on real receipts): a label word one or two letters off a known one counts as
  it (`Iotal`, `TAPORTO PAGATO`); dates with a doubled or dropped separator are read, a year like `2826` keeps its
  century, two-digit years of 50 or more are ignored; a short logo line is joined with the clean line under it, and
  `0` between letters in a shop name reads as `O`.
- Real receipt data is ignored by git (`*.ocr.json`, `receipts.csv`, images under `test-fixtures/`), except the
  synthetic fixtures.
- The spike screen lives in `androidApp/src/debug` with its own launcher icon, so release builds carry none of it.

## Consequences

- The parser and harness are the starting point for step 2B; the debug screen is throwaway.
- Raw photos and scanner output can read differently; if they do, the gate is rerun on scanner output. Row matching
  uses box centres only, so a raw photo skewed by most of a row height can pair a label with the row above; storing
  ML Kit's line angle would fix it if the 0C run shows the problem.
- The OCR JSON holds receipt text, so it is personal data: never commit real `.ocr.json` files.
- If parser v0 misses the gate, failures grouped by cause decide between better rules and PaddleOCR (ADR 0004).
