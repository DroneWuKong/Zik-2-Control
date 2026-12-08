#!/usr/bin/env python3
"""Identify Parrot's stock Zik 2.05 download and check a copied headset version report."""

import argparse
import hashlib
import re
from pathlib import Path


STOCK_205_BYTES = 7_178_232
STOCK_205_SHA256 = "610b95d7b31b7cf3919d1c6aeb1113882d80a3b2b799406c46561a835cc5a850"


def read_stock_image(path):
    """Return the original file bytes only when they match the archived Parrot download."""
    with Path(path).open("rb") as stream:
        data = stream.read(STOCK_205_BYTES + 1)
    if len(data) != STOCK_205_BYTES:
        raise ValueError(f"file length differs from the stock Zik 2.05 image ({STOCK_205_BYTES:,} bytes)")
    digest = hashlib.sha256(data).hexdigest()
    if digest != STOCK_205_SHA256:
        raise ValueError(f"file differs from the reference Zik 2.05 image (calculated SHA-256 {digest})")
    return data


def report_version(text):
    """Read the Installed software section written by Zik 2 Control 0.9.2."""
    lines = text.strip().splitlines()
    if lines and lines[0].strip() == "Demo headset":
        raise ValueError("The report is from a simulated headset.")
    if not lines or lines[0].strip() != "Installed software":
        raise ValueError("Expected a copied Firmware details report from Zik 2 Control 0.9.2.")
    software = []
    for line in lines[1:]:
        if not line.strip():
            break
        if line.strip().startswith("Main firmware"):
            software.append(line.strip())
    if len(software) != 1:
        raise ValueError("The report does not contain a unique main firmware reading.")
    reading = re.fullmatch(r"Main firmware\s+[vV]?(\d{1,4}(?:\.\d{1,4}){0,3})", software[0])
    if not reading:
        raise ValueError("The report does not contain a readable main firmware version.")
    return reading.group(1)


def check_headset_report(text, before=False):
    try:
        version = report_version(text)
    except ValueError as err:
        return False, str(err)
    if before:
        if version == "2.05":
            return True, "The headset report already shows 2.05."
        if re.fullmatch(r"2\.0[0-4]", version):
            return True, f"The headset report shows {version}. Confirm the physical model is Zik 2.0."
        return False, f"Main firmware {version} does not establish an earlier Zik 2 release for this update."
    return version == "2.05", f"The supplied headset report shows main firmware {version}."


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("image", type=Path, help="local copy of the Zik 2.05 PLF")
    parser.add_argument("--before-report", type=Path, help="check the pre-update version from Firmware details")
    parser.add_argument("--headset-report", type=Path, help="confirm 2.05 in a post-update Firmware details report")
    args = parser.parse_args()
    try:
        read_stock_image(args.image)
        print(f"Stock Zik 2.05 image matched ({STOCK_205_BYTES:,} bytes).\nSHA-256 {STOCK_205_SHA256}")
        for report, before in ((args.before_report, True), (args.headset_report, False)):
            if report is None:
                continue
            matched, message = check_headset_report(report.read_text(encoding="utf-8-sig"), before)
            print(message)
            if not matched:
                return 2
    except (OSError, ValueError) as err:
        parser.exit(1, f"{parser.prog}: {err}\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
