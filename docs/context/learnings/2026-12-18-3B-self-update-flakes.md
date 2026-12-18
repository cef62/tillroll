# 2026-12-18 · Step 3B · Self-update check flaked on PR 24

- Expected: the self-update emulator check, green on PR 25, stays green on other PRs.
- Happened: on PR 24's CI the API 35 job failed 3 times with no related code change, then passed on a re-run.
  Each failure looked different: stuck on the "Install unknown apps" page, "Could not reach the update server", and
  "tampered rules file was accepted".
- Root cause: three timing gaps in `scripts/self-update-check.sh`, none in the app:
  1. A late tap on the installer's Settings button: the next pass saw the dialog again, called `tap Settings`, and
     `tap` waited 30 dumps for a button that was already gone (the settings page had opened).
  2. Right after boot the emulator could not reach the host server (10.0.2.2) for a while; the check failed on the
     first tap instead of retrying as a user would.
  3. The parsing rules row sits half under the navigation bar on the 320x640 screen; a one-shot `dump | find_node`
     missed it, with no dump printed to show the screen.
- Rule from now on:
  - Inside a loop that drives system UI, tap only what the current dump shows (`tap_on`), never a waiting `tap`.
  - Retry a network step, bounded by time, while the app reports the server unreachable; then prove from the app's own
    log (not the server log, which logs a GET before the body is sent) that the step under test really happened, so a retry cannot turn into a hollow pass.
  - Scroll a row into view before asserting on it, and assert through `wait_for` so a failure prints the screen.
  - Learning 2026-12-16-3B-self-updater applied: act on the current screen each pass.
- Estimate vs actual: planned 30 minutes; about 45 minutes, most of it reading three CI logs.
