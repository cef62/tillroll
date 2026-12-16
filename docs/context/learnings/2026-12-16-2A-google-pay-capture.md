# 2026-12-16 · Step 2A · Google Pay capture

- Expected: parser, listener, drafts, onboarding screen and a device test in one PR, about a day, with several CI
  rounds because the sandbox cannot build Android.
- Happened: the parser and capture logic were tested in a throwaway JVM Gradle project (Kotlin from Maven Central,
  sources pointed at `:shared` `domain/` and `:capture`), which caught a JUnit "method should be void" error and
  proved the lock against a duplicate draft by removing it and watching the test fail. The device test passed on its
  first CI run. The first gate run failed only on ktlint: the plugin's ktlint flags an operand at the end of a
  wrapped condition, which ktlint 1.8.0 run locally did not. The plugin (14.2.0) runs ktlint 1.5.0; the same jar run locally reproduces CI. `srcDir` on AGP 9's asset source set is deprecated in
  favour of `directories`.
- Root cause: the local ktlint was a newer version than the one the Gradle plugin runs, with other rule defaults.
- Rule from now on:
  - Run ktlint locally with the version the Gradle plugin pins (`KtlintExtension`, 1.5.0 for plugin 14.2.0).
  - Test the platform-free logic of a lane in a throwaway JVM project before the first push; it turns a CI round of
    about 8 minutes into a 1-minute local run.
  - A device test that posts real notifications needs a test-only source that release builds never read; restrict it
    to one channel so the app's own other notifications never count.
  - Device test workflows print their JUnit XML on success too: a green job with no visible test count proves
    nothing to a reviewer.
- Estimate vs actual: about a day planned; code and first green device test in about 2 hours, review rounds pending.
