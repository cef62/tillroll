# 0170. Trip export: CSV from JSON templates, two-way export rate, shrunk receipts zip

- Status: accepted
- Date: 2026-12-19
- Step: T1 (trip-ready release v0.2.0)

## Context

The owner claims work trip expenses (a week in the USA, charges in EUR and USD) from the employer with a sheet:
expense date, expense reason (the category), amount in USD, amount in EUR, payment form, and a totals row. Each
row holds what was charged and its conversion at one fixed rate per direction (the sample uses 1.09 for EUR to USD
and 0.92 for USD to EUR, not inverses). The employer needs date and category only; the shop name is the owner's.
The claim goes with the receipts, which must be small enough to email, named by date and category
(`2026-03-05_food`). Other employers' forms will follow, so the layout must be data, not code. The v1 schema is
frozen (ADR 0050, 0052), and the release is two weeks away.

## Options considered

1. Trip selection: a trip entity or tags (schema change and migration), or a date range plus the work flag
   (`Expense.reimbursement` set).
2. Layout: code per employer, an in-app template editor, or JSON template files the user picks.
3. Output: XLSX (needs a library or hand-written OOXML), or CSV that every spreadsheet opens.
4. Conversion: the card's converted amount (`Expense.converted`, only on some expenses), one rate and its inverse,
   or one editable rate per direction taken at export time.
5. Totals: convert the total, or sum the rounded cells.

## Decision

- A new `:tripexport` module. The trip is the date range (inclusive, by `Occurrence.date`, the date at the place of
  purchase) plus the work flag; only confirmed expenses are exported, and drafts in the range are counted on screen
  ("2 drafts not included: confirm them first"). No schema change.
- Templates are JSON (`format: 1`): `name`, `date` style (`iso`, `long-en`, `dd/mm/yyyy`, `mm/dd/yyyy`), `columns`
  (each a `header` and a `value`: `date`, `category`, `amount` with a `currency`, `payment` with optional
  `labels` per account kind and `NONE`, `merchant`, `note`), `totals`, and `receipts` (file name pattern with
  `{date}` and `{category}`). Unknown keys are refused, so a typo is an error, not a silently ignored field. Template
  1 ("Expense claim (USD and EUR)") is built in and also kept as `tripexport/templates/expense-claim.json`, a test
  holds the two equal. Users add templates by picking a file; a copy lives in app storage, and adding a template
  with the same name replaces it. Errors never quote the file.
- CSV only, UTF-8 with a byte order mark (Excel reads `€`), CRLF, RFC 4180 quoting. Amounts are plain numbers
  with two decimals (`1385.29`), so the header alone names the currency. Text cells starting with `= + - @` get a
  leading apostrophe, so a category cannot run as a formula.
- Each amount column copies a charge in its own currency and converts any other at the export rate, one rate per
  direction, each editable, as on the owner's sheet. `Expense.converted` is not used: the owner asked for the rate
  at export time for every row. Rates are integer millionths; conversion rounds half away from zero to the cent in
  Long arithmetic (exact up to Money's ±2^53 bound).
- The totals row sums the rounded cells, so it always equals the rows above it. The owner's sheet instead converts
  the USD total, which double-converts EUR charges, so its EUR total differs from the sum of its rows.
- Payment form comes from the account kind: `CASH` cash, `CARD` card, no account card (Google Pay drafts and the
  form's default, agreed with lane Z2). Templates relabel each.
- Receipts zip: every attachment of the exported expenses. Images are shrunk to a budget of 1.92 MP (1600 x 1200
  for a 4:3 photo; a budget rather than a long side keeps a long till receipt readable) at JPEG quality 70, upright per EXIF, transparency on white, always re-encoded so no EXIF (GPS location from a gallery
  photo) reaches the zip; PDFs go in as stored; an image that does not decode is left out and counted. Names follow the
  template (`2026-03-05_food.jpg`), clashes get `_2`, `_3`, compared ignoring case. An attachment that does not
  read is left out and counted on screen. The screen shows the zip's size before sharing.
- Files are written to `cache/trip-export/` and leave the app only through the share sheet, via a `FileProvider`
  that exposes only that folder. The folder is cleared on each export and at each app start, so the plain copies
  do not outlive the session (the store keeps receipts encrypted, ADR 0040).
- Template names compare trimmed and ignoring case; the built-in name is reserved. Errors name columns by number.
  Headers pass the same formula guard as text cells. The receipt pattern uses each placeholder once and adds at
  most 100 characters; a name is cut to 200 UTF-8 bytes, under the 255-byte file-name limit.

## Consequences

- XLSX, a template editor and a trip entity are deferred; each can come later without breaking templates
  (`format` is versioned).
- A template can only name the fields above; a new field is a code change and a `format` bump if it changes meaning.
- The rate fields are the user's to check: the export trusts them. ADR 0171 covers where the default comes from.
- Measured gates: golden CSVs byte-exact for two templates; 200 expenses in 19 ms on the JVM; the owner's sheet
  rebuilt 17 of 17 rows (local test, the sheet stays out of the repository); receipt sizes on the emulator in the
  data-device job log (`TripExportPerf`). Learning 2026-12-19-2ZT1-trip-export.
