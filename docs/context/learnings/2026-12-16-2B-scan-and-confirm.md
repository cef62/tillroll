# 2026-12-16 · Step 2B · Scan and confirm

- Expected: move the spike 1B pipeline into a feature module, add the form and the Google Pay link, and run the
  accuracy gate in CI, in one PR.
- Happened:
  - "Runs in CI" collided with the set being personal data in a public repository. The owner chose an encrypted
    secret (ADR 0091). The existing harness printed every failure with the receipt's expected and parsed values,
    and the CI job uploads `build/reports` on failure: either would have published receipt text. The CI path now
    prints counts only, and the job uploads nothing.
  - kotlinx.serialization and CSV errors quote their input, and the CI logs full exceptions; a malformed set would
    have printed receipt text. The test now names only the error class unless details are asked for.
  - The 1B baseline reproduced exactly from the uploaded OCR files once the three ground-truth corrections the owner
    confirmed in 1B were applied (IT 11/10/10 of 12, US 13/12/11 of 14). Without them the gate fails.
  - Matching needs an instant, which the parser did not read: 1B only used the time to pick the date line. Printed
    time is now parsed; 22 of 26 real receipts give one.
  - The first CI run on the owner's secret came out three receipts under 1B. The owner's local CSV lacked the
    corrections confirmed in 1B, and at least one local OCR file differed from the one uploaded then. The fix was
    to hand back the exact set 1B measured (private project files) and pack that one.
  - Nothing in the app opened the encrypted store yet; this lane added the process-wide holder and told the other
    lanes.
- Root cause: the 1B harness was written for the owner's local runs, where details are the point; CI changes the
  audience to the public.
- Rule from now on:
  - Any test that reads personal data prints aggregates only by default; details need an explicit local switch.
  - Before a CI job touches a secret with personal data, check every output: logs, exception messages, artifacts.
  - Ground-truth corrections belong in the owner's CSV, not only in an agent's copy: say so when handing back.
- Review: round 1 failed with 3 Major findings.
  - ATF contrast: Material's unfocused text-field label is 4.29:1 on the light surface, and a disabled button's
    text fails too. Labels now use `onSurface`, and Save stays enabled but only acts on a valid form.
  - Gate 1 was open while the secret was missing.
  - The Time field opened the number keyboard, which has no colon, and `1532` was refused. Times now also read
    `1532` and `15.32`.
  - Six Minors fixed with regression tests: a cancelled save left half its writes, form values crashed
    `Occurrence`, opening hours beat a labelled time, `AM` in `AMEX`, the secret script dropped a last row with no
    newline, and the rescan error showed as a save error. Also fixed: the store opened on the main thread.
  - Rule: pick the keyboard type from the characters the field's format needs, and test the typed form, not only
    the parsed one.
- Estimate vs actual: no estimate in the plan; about 3 hours of agent work to the first CI run.
