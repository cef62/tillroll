# 2026-12-08 · Step 1A · Wallet listener spike

- Expected: one session to build the listener, prove access on the owner's Pixel and start the 7-day log.
- Happened: the code was written in about an hour, but the access check needs the owner's phone, so it waits on the owner.
  Public sources do not say how Advanced Protection treats Notification access for `adb` installs. The parser
  fixtures are synthetic until real notifications are logged. The sandbox cannot run Gradle with AGP, so the parser
  was checked with a standalone `kotlinc` build of the same test; ktlint and the Android build run in CI only.
- Root cause: the key unknowns are device behaviour, which no sandbox can test.
- Rule from now on: for a platform-permission question, ship the smallest build that asks for the permission and a
  copy-paste adb diagnostic in the first hour, then build the rest while the owner tests.
- Review round 1 failed (2 Major): the parser used `\s` next to the currency, which misses the U+00A0 that Italian
  locale formatting puts before `€`; and the documented reinstall (`adb uninstall`) would have wiped the 7-day log.
  Rule: test money parsing against `NumberFormat.getCurrencyInstance(locale)` output, not hand-typed strings; any
  on-device data collection documents how to keep the data across reinstalls.
- Review round 2 failed (1 Major): the install script and PROJECT_CONTEXT still told the owner to uninstall without
  pulling the log; the round-1 leftmost-match rewrite also let card digits beat a symbol-first amount. Round 3 passed;
  its one regression (a date after an amount stole the currency) was fixed. Rule: a data-safety step goes in the tool
  message the user sees at the moment of risk, not only in an ADR; every parser rewrite reruns the previous round's
  inputs.
- Device result: the owner granted Notification access under Advanced Protection to the `adb` build on the first try,
  about 2 hours after the build was ready.
- Log result: 7 days gave only 5 Wallet payments, all EUR, no US trip in the window; the 10+ and USD criteria need
  more days. The phone language, not the merchant country, set the number format (`€33.50`). Logging Play services
  captured the account email in a contacts-sync notification. Rule: size a capture window from the owner's real
  payment rate and travel dates, not a fixed 7 days; log only the package you need, since a broad listener sweeps in
  personal data.
- Close: 10 payments and 91% capture after 11 days; step 2A merged its own listener and parser (with 1A's fixtures)
  before 1A closed, so 1A's code was dropped at merge and only docs and new fixtures landed. Rule: when a later step
  builds on a spike before the spike merges, merge the spike as docs and fixtures only.
- Estimate vs actual: planned at 7 days of calendar time for the log; code done in about an hour, device result
  pending.
