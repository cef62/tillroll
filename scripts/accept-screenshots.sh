#!/usr/bin/env bash
# Accepts the screenshots CI rendered for the current commit as the new references in androidApp/screenshots.
# Use it after a red CI run whose only failures are screenshot changes you meant to make, then review the
# image diff before committing. Needs only gh (no JDK or Android SDK). Works on stock macOS bash 3.2.
# Usage: scripts/accept-screenshots.sh
set -euo pipefail
cd "$(dirname "$0")/.."

commit=$(git rev-parse HEAD)
run=$(gh run list --workflow ci.yml --commit "$commit" --status failure --limit 1 --json databaseId \
  --jq '.[0].databaseId // empty' || true)
[ -n "$run" ] || { echo "no failed CI run for $commit; push and wait for CI first"; exit 1; }

tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
gh run download "$run" --name screenshots --dir "$tmp" || { echo "run $run uploaded no screenshots"; exit 1; }

count=0
for f in $(find "$tmp" -name '*_actual.png'); do
  name=$(basename "$f" _actual.png)
  cp "$f" "androidApp/screenshots/$name.png"
  echo "accepted $name.png"
  count=$((count + 1))
done
[ "$count" -gt 0 ] || { echo "run $run has no new or changed screenshots"; exit 1; }
echo "$count screenshots accepted from run $run; review them with git diff, then commit"
