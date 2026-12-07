# Test fixtures

## Receipt set (step 0C)

The receipt photos are personal data and this repository is public, so they stay **outside git**. Only
`receipts.sha256` is committed: it pins the exact set the OCR spike (1B) and the parser accuracy test (2B) ran on.

Keep the photos and `receipts.csv` together in one folder:

```
file,total,date,shop,payment,kind
2026-12-08-esselunga.jpg,23.45,2026-12-08,Esselunga,card,supermarket
```

| Column | Format |
|---|---|
| `file` | image file name in the same folder (`.jpg`, `.jpeg`, `.png`, `.heic`, `.webp`) |
| `total` | amount paid in euros, dot for decimals: `23.45` |
| `date` | date printed on the receipt, `YYYY-MM-DD` |
| `shop` | shop name as you would want it shown in the app |
| `payment` | `cash`, `card`, `google_pay` or `other` |
| `kind` | `supermarket`, `pharmacy`, `restaurant`, `fuel` or `other` |

Check the set, then pin it:

```
scripts/check-receipts.py <folder>           # must print "receipts OK"
scripts/check-receipts.py <folder> --write   # writes test-fixtures/receipts.sha256; commit it
```
