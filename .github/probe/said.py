# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# TEMPORARY, never lands: what the tests printed (lines that begin with the given word) and which failed.
import glob
import sys
import xml.etree.ElementTree as ET

word, ran, bad = sys.argv[1], 0, 0
for f in sorted(glob.glob("build/test-results/test/*.xml")):
    root = ET.parse(f).getroot()
    for line in (root.findtext("system-out") or "").splitlines():
        if line.startswith(word):
            print(line[:600])
    for case in root.iter("testcase"):
        ran += 1
        fail = case.find("failure")
        if fail is not None:
            bad += 1
            print("FAILED", case.get("classname").split(".")[-1], case.get("name"), (fail.get("message") or "")[:300].replace("\n", " "))
print("TOTAL", ran, "failed", bad)
sys.exit(1 if bad or not ran else 0)
