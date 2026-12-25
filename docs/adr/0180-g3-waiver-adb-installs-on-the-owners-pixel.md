# 0180. G3 waiver: on the owner's Pixel, updates install over adb

- Status: accepted
- Date: 2026-12-25
- Accepted: 2026-12-16, by the owner (plan approved in step 3B; recorded at the release step)
- Step: 3R (v0.2.0 release, gate G3)

## Context

Gate G3 asks the owner to install the signed release APK and to update it once through the in-app self-updater
(ADR 0140). The owner's Pixel runs Android Advanced Protection, which blocks installs from outside Play: the
installer refuses the self-updater's `PackageInstaller` session, as it refuses APK files opened on the phone. The
self-updater still finds the update, downloads it and checks its hash, package, versionCode and signer. The install
step itself is proven on an emulator by `.github/workflows/self-update.yml` (two release builds, the real system
installer dialog, a bad APK and tampered rules refused). The owner has no other Android phone, and turning
Advanced Protection off for a test is not wanted.

## Options considered

1. Turn Advanced Protection off on the Pixel to run G3 as written.
2. Run G3 on a second phone without Advanced Protection.
3. Waive the on-phone install step: on the Pixel the self-updater finds and verifies the update, and the owner
   installs it over `adb`; the emulator check stands for the install step.

## Decision

Option 3, approved by the owner on 2026-12-16. G3 on the Pixel is met when:

- the signed release installs over `adb` (`scripts/install-release.sh`, which checks the release's SHA-256), and
- once a newer release exists, Settings → App updates on the Pixel shows it, and after a tap downloads it and passes
  its checks (it reaches "Confirm the update in the system dialog", or Advanced Protection blocks the install there;
  never "failed its security check"), and the owner installs that release with `scripts/install-release.sh`,
  keeping all data.

v0.1.0 has no self-updater, so the second point runs at the first release after v0.2.0 (a dry-run fix or v0.2.1).
The in-app install step stays covered by `self-update.yml` on every change to the updater.

## Consequences

- Every update on the Pixel needs the laptop and a USB cable; on the trip a fix can only be installed when the laptop
  is at hand. The dry run (Dec 28-30) exists so that no fix is needed on the road.
- An installer bug that shows only on a real phone would not be caught by the owner. Revisit before Play (step 3C)
  or when a phone without Advanced Protection is available.
- `scripts/install-release.sh` is the supported install path for the owner; `scripts/install-ci-apk.sh` stays for
  debug builds.
- Learning: docs/context/learnings/2026-12-25-3R-release-v0-2-0.md.
