# 0111. Auto-lock allows 10 minutes in an activity the app opens

- Status: accepted
- Date: 2026-12-16
- Step: 2D

## Context

ADR 0110 locks the app 30 s after `MainActivity` stops. The scan lane (2B, ADR 0090) opens the ML Kit document
scanner as a separate activity, so a scan that takes longer than 30 s came back locked. While locked, `App` drops
the app from composition, so the scan flow restarted and the scan was lost.

## Options considered

1. Keep the app composed under the lock screen. Rejected: Back, TalkBack and focus could still reach the hidden app.
2. Pause auto-lock entirely while the scanner is open. Rejected: pressing Home from the scanner would leave the app
   open for good.
3. A bounded allowance: the caller says it is opening an activity that returns, and that one stay away may last
   10 minutes.

## Decision

Option 3. `AndroidAppLock.allowExternalActivity()` sets the limit for the next stay away to 10 minutes; `onForeground`
uses it once and returns to 30 s. A new process still starts locked.

## Consequences

- Lanes that launch an activity for a result call `allowExternalActivity()` right before the launch.
- Someone who opens the scanner and leaves the phone gets up to 10 minutes instead of 30 s; accepted for a scan.
- If the launch fails, the allowance applies to the next stay away (marked `ponytail:`); still bounded at 10 minutes.
