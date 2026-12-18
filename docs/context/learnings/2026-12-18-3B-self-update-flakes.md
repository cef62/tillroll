# 3B self-update check flakes (2026-12-18)

- What happened: on PR 24's CI the self-update emulator check (API 35) failed 3 times, then passed on a re-run.
  Three different causes, all in `scripts/self-update-check.sh`, none in the app:
  1. A late tap on the installer's Settings button: the next pass saw the dialog again, called `tap Settings`, and
     `tap` waited 30 dumps for a button that was already gone (the settings page had opened).
  2. Right after boot the emulator could not reach the host server (10.0.2.2) for a while: the app showed
     "Could not reach the update server" and the check failed on the first tap.
  3. The parsing rules row sits half under the navigation bar on the 320x640 screen; a one-shot `dump | find_node`
     read missed it and reported "tampered rules file was accepted", with no dump to prove otherwise.
- Rules:
  - Inside a loop that drives system UI, tap only what the current dump shows (`tap_on`), never a waiting `tap`.
  - Retry a network step the way a user would when the app reports the server unreachable.
  - Scroll a row into view before asserting on it, and assert through `wait_for` so a failure prints the screen.
- Review (PASS) also asked: prove step 1 fetched the tampered file (server log), bound the network retry by time
  (180 s), size the swipe from `wm size`.
- Estimate vs actual: planned 30 minutes; about 45 minutes, most of it reading three CI logs.
- Learnings that applied: 2026-12-16-3B-self-updater (act on the current screen each pass).
