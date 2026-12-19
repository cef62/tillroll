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
# Debug builds install as app.tillroll.debug with a fixed CI key (ADR 0071). An update still fails if the installed
# copy has another key (a build from before the fixed key, or a fork PR); then uninstall first (its data is lost).
adb install -r "$dir"/*.apk || { echo "If INSTALL_FAILED_UPDATE_INCOMPATIBLE: adb uninstall app.tillroll.debug, then rerun."; exit 1; }
