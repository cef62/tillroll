#!/usr/bin/env bash
# Installs the debug APK from the latest green CI run on a branch (default main) onto the phone connected over adb.
# Needs: gh (signed in), adb, USB debugging on. Usage: scripts/install-ci-apk.sh [branch]
set -euo pipefail
for c in gh adb; do command -v "$c" >/dev/null || { echo "needs $c on PATH"; exit 1; }; done
branch="${1:-main}"
run=$(gh run list -R cef62/tillroll -w CI -b "$branch" -s success -L 1 --json databaseId -q '.[0].databaseId')
[ -n "$run" ] || { echo "no green CI run on $branch"; exit 1; }
dir=$(mktemp -d)
trap 'rm -rf "$dir"' EXIT
gh run download -R cef62/tillroll "$run" -n tillroll-debug-apk -D "$dir"
# Each CI run signs with a new debug key, so an update can fail; then uninstall first (app data is lost).
adb install -r "$dir"/*.apk || {
  echo "If INSTALL_FAILED_UPDATE_INCOMPATIBLE: uninstalling deletes app data, including the spike 1A Wallet log."
  echo "Pull it first: adb exec-out run-as app.tillroll cat files/wallet-log.jsonl > ~/wallet-log-\$(date +%F).jsonl"
  echo "Then: adb uninstall app.tillroll, and rerun."
  exit 1
}
