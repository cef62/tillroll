#!/usr/bin/env bash
# Quality gate (CONTRIBUTING.md). Same command locally and in CI; commit only after it prints GATE OK.
set -euo pipefail
cd "$(dirname "$0")/.."

# :data has no host tests, so `check` alone would not compile it (nor export its Room schema).
./gradlew --no-daemon check assembleDebug :data:assemble

# The build exports the Room schema (ADR 0052). A change that is not committed means the schema moved without a new
# version and migration: print it so the diff is visible in the CI log, then fail.
if [ -n "$(git status --porcelain -- data/schemas)" ]; then
  echo "data/schemas changed or is not committed:"
  git status --porcelain -- data/schemas
  git diff -- data/schemas
  git ls-files --others --exclude-standard -- data/schemas | xargs -r cat
  exit 1
fi

bash scripts/check-docs.sh

echo "GATE OK"
