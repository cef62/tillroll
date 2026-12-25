# 0171. The ECB reference rate is fetched when the trip export opens

- Status: accepted
- Date: 2026-12-19
- Step: T1 (trip-ready release v0.2.0)

## Context

ADR 0140 limits network use to the self-updater, only when the user taps "App updates". The trip export (ADR 0170)
needs a EUR/USD rate at export time, and the owner asked for it prefilled. Exports happen on the phone, sometimes
offline (abroad, no roaming).

## Options considered

1. No network: the user always types the rate.
2. Fetch on a button tap only.
3. Fetch once each time the trip export screen opens, plus a button to fetch again.

## Decision

Option 3. Opening Trip export is the user's action. The app downloads the ECB daily reference rates file
(`https://www.ecb.europa.eu/stats/eurofxref/eurofxref-daily.xml`): public, no account, no key, and the request
carries nothing about the user or their data. It reads at most 64 KB with 10 s timeouts. The USD rate fills
"1 EUR in USD" and its inverse, rounded to six decimals, fills "1 USD in EUR"; the source line says
"ECB rate of <date>". A rate typed while the fetch runs is kept. Offline, or on any unreadable answer, the fields
keep the last rates used for an export ("Last rate used"), and Export works with them. The rates used are saved on
each export.

## Consequences

- The app's network rule becomes: the self-updater on "App updates", and the ECB file when Trip export opens.
  Nothing else; PROJECT_CONTEXT says so.
- The ECB publishes once per working day around 16:00 CET, so the rate can be a day or a weekend old; the date is on
  screen and the field stays editable.
- If the ECB moves the file, the fetch fails quietly and the user types the rate.
