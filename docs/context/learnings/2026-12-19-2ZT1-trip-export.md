# 2026-12-19 · Step T1 · Trip export

- Expected: rebuild the owner's claim sheet from a template, with both currencies at one export-time rate, in a
  day, with "totals equal the sum of rounded rows" and "the sample rebuilt row for row" as two gates that agree.
- Happened:
  - The sample uses two rates, one per direction (1.09 and 0.92), not a rate and its inverse; with one rate four
    rows came out a cent off. The export keeps one editable rate per direction and prefills the second as the
    inverse of the ECB rate.
  - The two gates disagree on the sample: its EUR total is the USD total times 0.92, which double-converts the one
    EUR charge. Every row matches; the EUR total does not. The export sums the rounded cells (ADR 0170) and
    the difference is reported to the owner, not copied.
  - The sample is personal data in a public repository: the row-for-row check runs only locally with
    `TRIP_SAMPLE_CSV`, and CI uses an invented trip of the same shape as golden files.
  - The logic and its tests ran in the sandbox in a throwaway JVM Gradle project (learning 2026-12-16-2.0a); the
    Compose screen, the Bitmap shrinking and the FileProvider are verified in CI only.
  - The payment form column has no field in the schema; lane Z2's form links cash to a "Cash" account, so the
    account kind carries it.
  - CI found two shell regressions the sandbox could not: a new last parameter on `TillrollApp` captured the
    scan tests' trailing lambda, and the new Settings section pushed "App updates" below the fold on the API 35
    self-update emulator (320x640), whose script waited for it before scrolling. The script now scrolls first.
  - Re-encoding is also a privacy step: copying a small JPEG's original bytes would have shipped its GPS EXIF
    (caught by lane Z2). Every image is re-encoded; an undecodable one is left out.
- Root cause: a user's spreadsheet is a sample of what they need, not a spec; its formulas can hold mistakes the
  owner never noticed.
- Rule from now on:
  - Add new composable slot parameters before the existing last lambda parameter, never after it.
  - Device scripts that look for a Settings row scroll to it; never assume it is above the fold.
  - Files leaving the app are rebuilt from decoded content, never copied, unless the format has no metadata.
  - Rebuild a user's sample cell by cell before coding the rule, and report every cell the rule cannot match.
  - When a gate quotes personal data, run that check locally behind an environment variable, print counts only,
    and put an invented equivalent in CI.
- Review: round 1 failed on 1 Major: the trip's dates and the sample's source event were in a public ADR and the
  PR body; 7 Minors (sample check compared 2 of 5 cells, header formula guard, errors quoting the file, reserved
  name near-copies, unbounded receipt names, decrypted files left in the cache, stale PR body). Round 2 failed on
  1 Major: one amount from the private sheet was still used as an example in three places; 2 Minors (repeated
  placeholders got around the name cap; name comparison and file key normalised differently). Rule: when a sample
  is private, no value from it (dates, places, amounts) appears anywhere, not even as an example; check by grepping
  every value of the sample against the diff.
- Copilot round on d3bb807 (8 comments, all fixed): cleanup skipped when Android restores the activity in a new
  process (savedInstanceState is non-null there too); mirrored EXIF orientations ignored; a finished export stayed
  shareable after a rate refresh, a template import or a new export start, and an export finishing after the fields
  changed published files for the old fields; the template picker had no app-lock allowance. Rules: "once per app
  start" means once per process, not `savedInstanceState == null`; any async result checks that its inputs still
  match the screen before it is published; apply all eight EXIF orientations, not only the rotations.
  Second Copilot round (3 fixed): a same-name template swap passed the name-only input check; re-exporting reused
  the shared URI, so an app keeping an old read grant could open the new files; a parse error in the owner sample
  check would print a private cell. Rules: compare whole values, not keys; each share gets a fresh path; a
  counts-only check catches every exception per row.
  Third Copilot round (3 fixed): `String.hashCode` collides on short tails ("!_" and "\"@"), so the template file
  name could overwrite another template; one typed rate made the opening fetch skip both fields; lookups ran once
  per expense. Rules: never key files by `hashCode`; apply async results field by field.
  Fourth Copilot round (2 fixed): the startup cleanup ran as a background job and could delete a newer export;
  it now runs on the main thread before any screen draws. The leading-dot check ran on the placeholder-stripped
  text, refusing `{date}.{category}`.
  Fifth round (2 fixed): Export read this composition's copies (parsed rates, trip, range), so an edit and a tap
  before recomposition exported stale values; queued taps could start two operations. Rule: a Compose callback
  reads state, not values computed at composition, and sets `busy` before it launches.
- Estimate vs actual: estimated one day; about 2 hours of agent time to the first CI run.
