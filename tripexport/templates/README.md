# Trip export templates

A template is a JSON file that tells Tillroll how to write the trip export CSV (ADR 0170). Copy
`expense-claim.json`, give it a new `name` (the built-in name is reserved), change the rest, save it on the phone,
then in Tillroll open Settings → Trip export → "Add template from file". A template with the same `name` (ignoring
case and surrounding spaces) replaces the older one.

```json
{
    "format": 1,
    "name": "Acme claim",
    "date": "long-en",
    "columns": [
        { "header": "expense date", "value": "date" },
        { "header": "expense reason", "value": "category" },
        { "header": "amount $", "value": "amount", "currency": "USD" },
        { "header": "amount €", "value": "amount", "currency": "EUR" },
        { "header": "payment form", "value": "payment", "labels": { "CARD": "card", "CASH": "cash", "NONE": "card" } }
    ],
    "totals": true,
    "receipts": "{date}_{category}"
}
```

| Key | Meaning |
|---|---|
| `format` | Always `1` |
| `name` | Shown in the template list; must differ from the built-in "Expense claim (USD and EUR)" |
| `date` | `iso` (2026-03-05), `long-en` (March 5, 2026), `dd/mm/yyyy`, `mm/dd/yyyy`; default `iso` |
| `columns` | In order. `value` is one of `date`, `category`, `amount` (needs `currency`: `EUR` or `USD`), `payment`, `merchant`, `note` |
| `labels` | For `payment`: text for `CARD`, `CASH`, `BANK`, `OTHER` account kinds and `NONE` (no account). Missing kinds print as their lower-case name, `NONE` as empty |
| `totals` | `true` adds a last row summing each amount column; default `true` |
| `receipts` | Receipt file names in the zip: must contain `{date}`, may contain `{category}` and up to 100 letters, digits, spaces, `.`, `-`, `_` |

An amount column copies a charge in its own currency and converts any other at the rate on the export screen.
Unknown keys are refused, so a misspelt key shows an error instead of being ignored.
