#!/usr/bin/env bash
# Quality gate (CONTRIBUTING.md). Same command locally and in CI; commit only after it prints GATE OK.
# roborazzi.test.verify: screenshot tests fail when a screen differs from androidApp/screenshots (ADR 0061).
set -euo pipefail
cd "$(dirname "$0")/.."

# :data has no host tests, so `check` alone would not compile it (nor export its Room schema).
./gradlew --no-daemon check assembleDebug :data:assemble -Proborazzi.test.verify=true

# The build exports the Room schema (ADR 0052). A change that is not committed means the schema moved without a new
# version and migration: print it so the diff is visible in the CI log, then fail.
if [ -n "$(git status --porcelain -- data/schemas)" ]; then
  echo "data/schemas changed or is not committed:"
  git status --porcelain -- data/schemas
  git diff -- data/schemas
  git ls-files --others --exclude-standard -- data/schemas | xargs -r cat
  exit 1
fi

# A schema version that is already on main is published: phones have databases in it, so its file must never
# change (a change needs a new version and a migration). Skipped when main cannot be fetched (offline).
# --depth only in a shallow clone (CI): in a full clone it would make the repository shallow.
depth=$([ "$(git rev-parse --is-shallow-repository)" = true ] && echo --depth=1 || true)
if git fetch -q $depth origin main 2>/dev/null; then
  for f in $(git ls-tree -r --name-only FETCH_HEAD -- data/schemas); do
    git diff --quiet FETCH_HEAD -- "$f" || { echo "$f is published on main and must not change: bump the version"; exit 1; }
  done
fi

bash scripts/check-docs.sh

echo "GATE OK"
