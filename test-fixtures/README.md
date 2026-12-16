# Test fixtures

## Receipt set (step 0C)

The receipt photos are personal data and this repository is public, so they stay **outside git**. Only
`receipts.sha256` is committed: it pins the exact set the OCR spike (1B) and the parser accuracy test (2B) ran on.

The set mixes Italian (EUR) and US (USD) receipts; 26 or more in total and at least 10 of each, so each country can be measured on its own (ADR 0013).

Keep the photos and `receipts.csv` together in one folder:

```
file,total,currency,date,shop,payment,kind
2026-12-08-esselunga.jpg,23.45,EUR,2026-12-08,Esselunga,card,supermarket
2026-11-14-walgreens.jpg,18.07,USD,2026-11-14,Walgreens,google_pay,pharmacy
```

| Column | Format |
|---|---|
| `file` | image file name in the same folder (`.jpg`, `.jpeg`, `.png`, `.heic`, `.webp`) |
| `total` | amount actually paid (tax and tip included), dot for decimals: `23.45`, `83.5` or `1656` |
| `currency` | `EUR` or `USD` |
| `date` | date printed on the receipt, written `YYYY-MM-DD` (US receipts print `MM/DD/YY`); empty if the receipt shows none |
| `shop` | shop name as you would want it shown in the app |
| `payment` | `cash`, `card`, `google_pay` or `other` |
| `kind` | `supermarket`, `pharmacy`, `restaurant`, `fuel`, `hotel` or `other` |

CI runs the accuracy gate on this set from an encrypted repository secret (ADR 0091). After the set or its
`receipts.csv` changes, refresh it (packs only `receipts.csv` and the `.ocr.json` files, never photos):

```
scripts/set-receipt-secret.sh <folder>
```

Check the set, then pin it:

```
scripts/check-receipts.py <folder>           # must print "receipts OK"
scripts/check-receipts.py <folder> --write   # writes test-fixtures/receipts.sha256; commit it
```
