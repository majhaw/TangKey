#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Ensure the current traceability matrix covers the normative requirement IDs exactly."""
from collections import Counter
from pathlib import Path
import re

ROW = re.compile(r"^\| ((?:FR|SR)-[0-9]{3}) \|", re.MULTILINE)
START = "## Current requirements-to-evidence matrix\n"
END = "## Current release blockers and decision\n"

def check(srs, matrix):
    if matrix.count(START) != 1 or matrix.count(END) != 1:
        raise ValueError("Missing or duplicate active matrix boundaries")
    active = matrix.split(START, 1)[1].split(END, 1)[0]
    normative, traced = Counter(ROW.findall(srs)), Counter(ROW.findall(active))
    if not normative or any(n != 1 for n in normative.values()):
        raise ValueError("Missing or duplicate normative requirement IDs")
    if normative != traced:
        raise ValueError("Traceability IDs missing, duplicated or unknown: " +
                         str(sorted((normative - traced).elements())) + " / " +
                         str(sorted((traced - normative).elements())))
    return len(normative)

if __name__ == "__main__":
    root = Path(__file__).resolve().parents[2]
    print("Current traceability requirements:", check(
        (root / "docs/SRS.md").read_text(), (root / "docs/REQUIREMENTS_TRACEABILITY.md").read_text()))
