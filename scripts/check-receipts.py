#!/usr/bin/env python3
"""Checks the 0C receipt set: every image has a CSV row, every row is complete, and the checksum list matches.

The photos stay outside git (the repo is public). Usage:
  scripts/check-receipts.py <dir>            check <dir>/receipts.csv against the images in <dir>
  scripts/check-receipts.py <dir> --write    also (re)write test-fixtures/receipts.sha256
"""
import csv, hashlib, re, sys, unicodedata
from datetime import date
from pathlib import Path

IMAGES = {".jpg", ".jpeg", ".png", ".heic", ".webp"}
COLUMNS = ["file", "total", "currency", "date", "shop", "payment", "kind"]
CURRENCIES = {"EUR", "USD"}
PAYMENTS = {"cash", "card", "google_pay", "other"}
KINDS = {"supermarket", "pharmacy", "restaurant", "fuel", "hotel", "other"}
MIN_TOTAL = 26  # owner's set; plan asked for 30 (ADR 0013)
MIN_PER_CURRENCY = 10
SUMS = Path(__file__).resolve().parent.parent / "test-fixtures" / "receipts.sha256"


def nfc(name: str) -> str:
    """macOS stores file names decomposed (NFD); compare them composed."""
    return unicodedata.normalize("NFC", name)


def main() -> int:
    if len(sys.argv) < 2:
        print(__doc__)
        return 2
    root = Path(sys.argv[1]).expanduser()
    errors = []
    on_disk = {nfc(p.name): p for p in root.iterdir() if p.is_file() and p.suffix.lower() in IMAGES}
    images = set(on_disk)
    with open(root / "receipts.csv", newline="", encoding="utf-8-sig") as f:  # -sig: Excel and Numbers add a BOM
        reader = csv.DictReader(f)
        rows = list(reader)
        header = reader.fieldnames or []
    missing = [c for c in COLUMNS if c not in header]
    if missing:  # a renamed column would read as empty values, e.g. every date "not printed"
        print(f"receipts.csv: missing columns {missing}; header must be {','.join(COLUMNS)}")
        return 1
    seen = set()
    for n, r in enumerate(rows, start=2):  # line 1 is the header
        name = nfc((r.get("file") or "").strip())
        where = f"receipts.csv:{n} ({name or 'no file'})"
        if name in seen:
            errors.append(f"{where}: duplicate row")
        seen.add(name)
        if name not in images:
            errors.append(f"{where}: no such image")
        total = (r.get("total") or "").strip()
        if not re.fullmatch(r"\d+(\.\d{1,2})?", total) or float(total) == 0:
            errors.append(f"{where}: total is {total!r}, must look like 12.34, 12.3 or 12 (no sign or separator)")
        day = (r.get("date") or "").strip()
        try:
            if day:  # empty = no date printed on the receipt; the parser must then report none
                if not re.fullmatch(r"\d{4}-\d\d-\d\d", day):
                    raise ValueError
                date.fromisoformat(day)
        except ValueError:
            errors.append(f"{where}: date is {day!r}, must be YYYY-MM-DD or empty")
        if (r.get("currency") or "").strip() not in CURRENCIES:
            errors.append(f"{where}: currency must be one of {sorted(CURRENCIES)}")
        if not (r.get("shop") or "").strip():
            errors.append(f"{where}: shop is empty")
        if (r.get("payment") or "").strip() not in PAYMENTS:
            errors.append(f"{where}: payment must be one of {sorted(PAYMENTS)}")
        kind = (r.get("kind") or "").strip()
        if kind not in KINDS:
            errors.append(f"{where}: kind is {kind!r}, must be one of {sorted(KINDS)}")
    for name in sorted(images - seen):
        errors.append(f"{name}: image has no CSV row")
    if len(rows) < MIN_TOTAL:
        errors.append(f"only {len(rows)} receipts, need {MIN_TOTAL} or more")
    for cur in sorted(CURRENCIES):
        count = sum((r.get("currency") or "").strip() == cur for r in rows)
        if count < MIN_PER_CURRENCY:
            errors.append(f"only {count} {cur} receipts, need {MIN_PER_CURRENCY} or more (ADR 0013)")

    files = sorted(images | {"receipts.csv"})
    on_disk["receipts.csv"] = root / "receipts.csv"
    sums = "".join(f"{hashlib.sha256(on_disk[f].read_bytes()).hexdigest()}  {f}\n" for f in files)
    if "--write" in sys.argv and errors:
        errors.append("not writing checksums until the problems above are fixed")
    elif "--write" in sys.argv:
        SUMS.write_text(sums)
        print(f"wrote {SUMS}")
    elif not SUMS.exists() or SUMS.read_text() != sums:
        errors.append(f"{SUMS.name} missing or out of date: rerun with --write and commit it")

    for e in errors:
        print(e)
    if errors:
        return 1
    print(f"receipts OK ({len(rows)} receipts)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
