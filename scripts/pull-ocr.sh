#!/usr/bin/env bash
# Copies the spike 1B OCR files (<image>.ocr.json, plus scanned images) from the phone into a folder, normally the
# 0C receipt folder, next to the photos. Needs adb and a debug build. Usage: scripts/pull-ocr.sh <folder>
set -euo pipefail
command -v adb >/dev/null || { echo "needs adb on PATH"; exit 1; }
dest="${1:?usage: scripts/pull-ocr.sh <folder>}"
mkdir -p "$dest"
# files/ is app-private; run-as works because the build is debuggable.
adb exec-out run-as app.tillroll tar -cf - -C files ocr | tar -xf - -C "$dest" --strip-components=1
echo "copied $(ls "$dest"/*.ocr.json 2>/dev/null | wc -l | tr -d ' ') OCR files to $dest"
