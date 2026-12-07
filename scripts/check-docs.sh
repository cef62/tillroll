#!/usr/bin/env bash
# Checks the shape of the knowledge system (CONTRIBUTING.md, "Knowledge system"). Run by scripts/gate.sh.
set -euo pipefail
cd "$(dirname "$0")/.."
fail=0

for f in docs/adr/[0-9][0-9][0-9][0-9]-*.md; do
  [ "$f" = docs/adr/0000-template.md ] && continue
  grep -qE '^- Status: (proposed|accepted|superseded by [0-9]{4})$' "$f" || { echo "$f: missing or invalid '- Status:' line"; fail=1; }
  grep -qE '^- Date: [0-9]{4}-[0-9]{2}-[0-9]{2}$' "$f" || { echo "$f: missing or invalid '- Date:' line"; fail=1; }
done

# ADR numbers must be unique: two parallel PRs can pick the same one.
dupes=$(ls docs/adr | grep -oE '^[0-9]{4}' | sort | uniq -d)
[ -z "$dupes" ] || { echo "duplicate ADR numbers: $dupes"; fail=1; }

for f in docs/context/learnings/*.md; do
  [ -e "$f" ] || continue
  [[ $(basename "$f") =~ ^[0-9]{4}-[0-9]{2}-[0-9]{2}-.+\.md$ ]] || { echo "$f: name must be YYYY-MM-DD-<step>-<topic>.md"; fail=1; }
  for h in '- Expected:' '- Happened:' '- Root cause:' '- Rule from now on:'; do
    grep -qF -- "$h" "$f" || { echo "$f: missing '$h'"; fail=1; }
  done
done

[ "$fail" -eq 0 ] && echo "docs OK"
exit "$fail"
