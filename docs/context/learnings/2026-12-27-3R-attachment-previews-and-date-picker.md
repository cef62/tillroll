# 2026-12-27 · v0.2.x · Attachment previews and date picker

- Expected: a thumbnail that opens on tap and Material's date picker on every date field, small enough for the
  30 December freeze, half a day.
- Happened:
  - The gap was known: smoke list step 15 said "no screen opens an attachment yet". Every gate passed, because each
    checked that the file is stored, none that the owner can see it.
  - `PdfRenderer` accepts only a seekable file. Deleting the file before writing to its open descriptor gives it one
    with no readable copy to clean up afterwards.
  - The form's key for a new file is its place in the list, which shifts when an earlier one is removed. Previews are
    matched by SHA-256 instead.
  - `rememberDatePickerState` refuses a start date outside 1900-2100, while the typed fields accept up to 9999.
- Root cause: gates written from the data's side (stored, exported, restored) do not notice what the user cannot see.
- Rule from now on:
  - A smoke list line that explains a missing feature is a feature request: raise it with the owner before the release.
  - A decrypted file the platform insists on is unlinked before it is written, not cleaned up later.
  - Async content in a list is keyed by what it shows, never by position.
- Estimate vs actual: estimated half a day; about an hour of agent time to the first CI run.
