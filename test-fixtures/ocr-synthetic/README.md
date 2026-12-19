# Synthetic OCR fixtures

Six invented receipts (three Italian, three US) in the `<image>.ocr.json` format of ADR 0020, with a
`receipts.csv` in the 0C format. No real shop or person: they exist so `ReceiptSetTest` checks parser v0 in CI.
Each pair of columns is split into two OCR blocks, as ML Kit does on real receipts. Add a receipt here, invented,
whenever a real failure needs a regression test.
