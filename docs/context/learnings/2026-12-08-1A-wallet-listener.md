# 2026-12-08 · Step 1A · Wallet listener spike

- Expected: one session to build the listener, prove access on the owner's Pixel and start the 7-day log.
- Happened: the code was written in about an hour, but the access check needs the owner's phone, so it waits on the owner.
  Public sources do not say how Advanced Protection treats Notification access for `adb` installs. The parser
  fixtures are synthetic until real notifications are logged. The sandbox cannot run Gradle with AGP, so the parser
  was checked with a standalone `kotlinc` build of the same test; ktlint and the Android build run in CI only.
- Root cause: the key unknowns are device behaviour, which no sandbox can test.
- Rule from now on: for a platform-permission question, ship the smallest build that asks for the permission and a
  copy-paste adb diagnostic in the first hour, then build the rest while the owner tests.
- Estimate vs actual: planned at 7 days of calendar time for the log; code done in about an hour, device result
  pending.
