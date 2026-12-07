# 0005. Capture Google Pay payments from Google Wallet notifications

- Status: accepted
- Date: 2026-12-07
- Step: 0B (seed, decided before the repository existed)

## Context

Automatic capture of Google Pay payments is a key feature. Google offers no API for a user's own Wallet transactions.

## Options considered

1. Manual entry only.
2. Bank APIs or open banking aggregators.
3. A NotificationListenerService that reads Google Wallet's payment notifications on the device.

## Decision

Option 3, with the user's explicit permission and an in-app explanation before asking. Parsing rules are data, not code, so a changed notification format can be fixed without a release. Bank-app notifications are a possible second source.

## Consequences

Android only. The notification text is not an API and can change; the app warns when Wallet was used but nothing was captured. Sideloaded installs need "Allow restricted settings" before Notification access (ADR 0010).
