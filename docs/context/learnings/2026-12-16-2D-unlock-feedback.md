# 2026-12-16 · Step 2D · Unlock felt slow on the phone

- Expected: a one-second password check would go unnoticed behind the Unlock tap.
- Happened: the owner noticed the pause right away on the Pixel: nothing on screen moved while PBKDF2 ran.
- Root cause: the cost was chosen for security (ADR 0110), but the UI gave no sign of work in progress.
- Rule from now on: any user action that waits on deliberate work (key derivation, hashing, crypto) shows progress
  from the first frame; the test holds the work open and checks the progress state, including accessibility.
- Estimate vs actual: planned 15 minutes; about 15 minutes plus one CI round for the new screenshot.
