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

# exec-out has no stderr: a run-as or cat error would land in the copy and look like an encrypted file. So check
# the file exists first, and that the copy has the size of a database (whole pages of 1024 bytes or more).
if ! adb shell run-as "$pkg" ls databases/tillroll.db >/dev/null 2>&1; then
  echo "FAIL: $pkg has no databases/tillroll.db (debug build installed? app opened once?)"
  exit 1
fi
adb exec-out run-as "$pkg" cat databases/tillroll.db >"$copy" || true
size=$(wc -c <"$copy" | tr -d ' ')
if [ "$size" -lt 4096 ] || [ $((size % 1024)) -ne 0 ]; then
  echo "FAIL: copied $size bytes, not a database file: $(head -c 200 "$copy")"
  exit 1
fi
echo "copied $size bytes from $pkg"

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
