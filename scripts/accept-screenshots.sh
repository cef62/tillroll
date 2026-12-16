#!/usr/bin/env bash
# Accepts the screenshots CI rendered for the current commit as the new references in androidApp/screenshots.
# Use it after a red CI run whose only failures are screenshot changes you meant to make, then review the
# image diff before committing. Reads the images from the CI job log, so it needs only gh (no JDK, no Android
# SDK, no artifact download). Works on stock macOS bash 3.2.
# Usage: scripts/accept-screenshots.sh
set -euo pipefail
cd "$(dirname "$0")/.."

repo=${REPO:-cef62/tillroll}
commit=$(git rev-parse HEAD)
job=$(gh api "repos/$repo/commits/$commit/check-runs?check_name=gate" \
  --jq '[.check_runs[] | select(.conclusion == "failure")][0].id // empty' || true)
[ -n "$job" ] || { echo "no failed CI gate job for $commit; push and wait for CI first"; exit 1; }

tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
# Log lines start with a timestamp and a space; keep what follows, between the markers.
gh api "repos/$repo/actions/jobs/$job/logs" | cut -d' ' -f2- | tr -d '\r' |
  sed -n '/^TILLROLL-SCREENSHOTS-BEGIN$/,/^TILLROLL-SCREENSHOTS-END$/p' | sed '1d;$d' >"$tmp/images.b64"
[ -s "$tmp/images.b64" ] || { echo "job $job printed no new or changed screenshots"; exit 1; }
base64 --decode <"$tmp/images.b64" | tar -xzf - -C "$tmp"

count=0
for f in "$tmp"/*_actual.png; do
  name=$(basename "$f" _actual.png)
  cp "$f" "androidApp/screenshots/$name.png"
  echo "accepted $name.png"
  count=$((count + 1))
done
echo "$count screenshots accepted from job $job; review them with git diff, then commit"
