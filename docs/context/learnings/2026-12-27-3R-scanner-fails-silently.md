# 2026-12-27 · Step 3R · The scanner failed on the phone and left no trace

- Expected: the v0.2.0 smoke list passes on the owner's Pixel; any failure can be read from logcat.
- Happened: step 9 failed ("the app fails to start the camera"). The owner's full logcat showed nothing from the app
  and nothing from the ML Kit scanner: `ScanFlow` catches every scanner exception and only shows "could not be
  read". A debug build to compare against could not be downloaded (the Actions artifact host was unreachable from
  the owner's Mac and from the agent sandbox).
- Root cause: an error path that swallows the exception without logging it; and the integrated scan flow
  (`ScanEntry` with the app lock allowance and `rememberLauncherForActivityResult`) had never run on a real phone
  before the release, only on CI emulators that have no ML Kit scanner UI. Root cause of the failure itself: open,
  this release logs it.
- Rule from now on:
  - Every `catch (e: Exception)` that turns an error into UI state logs `e` under the `Tillroll` tag first.
  - A flow that depends on a Google Play services UI (document scanner) gets one real-phone run on a debug build
    before it is part of a release; emulator tests do not cover it.
- Estimate vs actual: unplanned; diagnosis needs one more release round trip (about 1 hour).
