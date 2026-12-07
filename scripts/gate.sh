#!/usr/bin/env bash
# Quality gate (CONTRIBUTING.md). Same command locally and in CI; commit only after it prints GATE OK.
set -euo pipefail
cd "$(dirname "$0")/.."

./gradlew --no-daemon check assembleDebug
# Docs checks arrive with the knowledge system (step 0B); skip until the script exists.
if [ -e scripts/check-docs.sh ]; then bash scripts/check-docs.sh; fi

echo "GATE OK"
