# 2026-12-16 · Step 2F · Warranty and return reminders

- Expected: date logic with fake-clock tests, a WorkManager worker and a reboot test, in about a day; the editing of
  the dates in the expense form inside this lane.
- Happened:
  - The domain already had both dates and `withReminderFrom`, so 2F needed no contract change. The form that edits
    the dates is lane 2B's; this lane ships the engine only.
  - A self-rescheduling one-time job is a trap: re-queuing it under its own unique name with `REPLACE` cancels the
    worker that is running, and `KEEP` drops the new run because the running one counts as pending. Only
    `APPEND_OR_REPLACE` works, and only if the run never fails (a failed prerequisite fails the queued run).
  - "Fires after reboot" cannot be proven by an instrumented test alone: the test process dies with the reboot. The
    check is split: the debug app arms it (a debug-only receiver only the shell can call), a shell script reboots
    the emulator and polls `dumpsys notification`. Notifications do not survive a reboot, so any one seen afterwards
    is new. Arming from an instrumented test failed twice (see Review).
  - The reminder logic ran green on the first try in the sandbox's throwaway JVM project (learning 2.0a).
- Root cause: WorkManager's unique-work policies are documented per policy, not for the case of a worker queuing its
  own successor; the plan's gate named a device event that only a script outside the app can cause.
- Rule from now on:
  - A worker that queues its own next run uses `APPEND_OR_REPLACE`, queues first, adds a successor only when none is
    pending (else refreshes its delay with `updateWork`), and never returns `failure` (`retry` if queueing failed).
  - Keep "what is due" as pure functions over a `Clock` in `commonMain`; the Android worker only wires them up.
  - A device event (reboot, process death) is tested by a script around the real app, armed through a debug-only,
    shell-only entry point; never from an instrumented test, whose package is force-stopped when it ends.
- Review: round 1 failed on 2 Major. The reboot check found no job after the reboot: `am instrument` force-stops
  the package when the instrumentation ends (unless `--no-restart`), and a force-stop drops its jobs. And a re-run of
  an interrupted worker queued a second successor, so each interruption lengthened the chain for good and one late
  run later moved checks to 3 a.m. Two Minors fixed: the script could read `boot_completed` from the old boot, and
  the lock screen showed merchant names. The first fix, `am instrument --no-restart`, failed with a
  NullPointerException in the activity manager (it needs the target process already running). Rules: arm a device event in the real app, never
  from instrumentation, and assert the armed state (the job exists) before the event; a self-queuing worker adds a successor only when none is pending;
  wait for a new `boot_id`, not only `boot_completed`.
- Review round 2 passed with 5 Minors, all fixed: a device test read `activeNotifications` right after `notify()`,
  which is asynchronous, and flaked on a busy emulator; the 40-notification cap read the same lagging list; a test
  comment, the docs' "always returns success" and the reboot workflow's path filter were stale or too narrow. Rule:
  `notify()` is asynchronous, so poll before asserting on `activeNotifications`, and count your own posts in a run.
- Merging main twice (2A, 2C, 2D landed meanwhile) cost two rounds: a PR with a merge conflict runs no workflows,
  which looked like CI never starting. The permission dialog also broke the release upgrade check (the relaunch
  after the update went to the dialog on top of the task); the check now grants the permission first.
- Estimate vs actual: planned about a day; about 2 hours of agent time to the PR, CI and review still to run.
