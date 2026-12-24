# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""What the tests printed, from their JUnit XML."""
import glob, sys
import xml.etree.ElementTree as ET

for f in glob.glob(sys.argv[1] + "/**/*.xml", recursive=True):
    s = ET.parse(f).getroot()
    print("TESTS", s.get("name"), s.get("tests"), "failed", s.get("failures"), s.get("errors"))
    for c in s.iter("failure"):
        print("THREW", (c.text or "")[:900])
    for o in s.iter("system-out"):
        print(o.text or "")
