#!/usr/bin/env bash
# Installs a published release APK (default: the latest) onto the phone connected over adb, after checking its
# SHA-256 against the release's .sha256 file. Updates in place and keeps app data; Android refuses it if the installed
# app.tillroll has another signing key. For phones where Advanced Protection blocks the self-updater's install step
# (ADR 0180). Needs: gh (signed in), adb, shasum or sha256sum, USB debugging on.
# Usage: scripts/install-release.sh [vX.Y.Z]
set -euo pipefail
for c in gh adb; do command -v "$c" >/dev/null || { echo "needs $c on PATH"; exit 1; }; done
tag="${1:-$(gh release list -R cef62/tillroll --exclude-drafts --exclude-pre-releases -L 1 --json tagName -q '.[0].tagName')}"
[ -n "$tag" ] || { echo "no published release"; exit 1; }
dir=$(mktemp -d)
trap 'rm -rf "$dir"' EXIT
gh release download "$tag" -R cef62/tillroll -p 'tillroll-*.apk' -p 'tillroll-*.apk.sha256' -D "$dir"
cd "$dir"
sum=$(ls ./*.sha256)
if command -v sha256sum >/dev/null; then sha256sum -c "$sum"; else shasum -a 256 -c "$sum"; fi
# adb's own error comes first. With more than one device connected, set ANDROID_SERIAL (see `adb devices`).
if ! out=$(adb install -r ./tillroll-*.apk 2>&1); then
  echo "$out"
  if [[ $out == *INSTALL_FAILED_UPDATE_INCOMPATIBLE* ]]; then
    echo "The installed app.tillroll has another key (the spike 1A logger)."
    echo "Pull anything you need from it, then: adb uninstall app.tillroll (its data is lost), and rerun."
  fi
  exit 1
fi
echo "$out"
echo "Installed $tag"
