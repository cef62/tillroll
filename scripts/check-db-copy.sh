#!/usr/bin/env bash
# Step 2D manual gate: copies the debug app's database off the phone and shows that it cannot be opened.
# Needs only adb and the sqlite3 that ships with macOS. Works on stock macOS bash 3.2.
# The app must have created its database (open it once). run-as works only on debug builds.
# Usage: scripts/check-db-copy.sh [package]   (default app.tillroll.debug)
set -euo pipefail

pkg=${1:-app.tillroll.debug}
command -v sqlite3 >/dev/null || { echo "FAIL: sqlite3 not found"; exit 1; }
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
copy="$tmp/tillroll.db"

adb exec-out run-as "$pkg" cat databases/tillroll.db >"$copy" || true
if [ ! -s "$copy" ]; then
  echo "FAIL: no database copied from $pkg (installed debug build? opened once?)"
  exit 1
fi
echo "copied $(wc -c <"$copy" | tr -d ' ') bytes from $pkg"

header=$(head -c 15 "$copy")
if [ "$header" = "SQLite format 3" ]; then
  echo "FAIL: the file starts with the plain SQLite header: it is not encrypted"
  exit 1
fi
echo "ok: no plain SQLite header"

if out=$(sqlite3 "$copy" 'SELECT count(*) FROM sqlite_master;' 2>&1); then
  echo "FAIL: sqlite3 opened the copy: $out"
  exit 1
fi
case "$out" in
  *"not a database"*) echo "ok: sqlite3 refuses it: $out" ;;
  *) echo "FAIL: sqlite3 failed for another reason: $out"; exit 1 ;;
esac
echo "PASS: a copied database cannot be opened"
