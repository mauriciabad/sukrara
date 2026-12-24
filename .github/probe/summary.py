# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""JUnit XML -> counts per class, then each failure's first line."""
import collections, glob, sys
import xml.etree.ElementTree as ET

tot = collections.Counter()
rows, fails = [], []
for f in glob.glob(sys.argv[1] + "/**/*.xml", recursive=True):
    s = ET.parse(f).getroot()
    if s.tag != "testsuite":
        continue
    n, bad, skip = int(s.get("tests")), int(s.get("failures")) + int(s.get("errors")), int(s.get("skipped"))
    tot.update(tests=n, failed=bad, skipped=skip)
    rows.append((s.get("name").replace("app.mauri.sukrara.", ""), n, bad, skip, float(s.get("time"))))
    for c in s.iter("testcase"):
        for k in ("failure", "error"):
            e = c.find(k)
            if e is not None:
                fails.append((s.get("name").split(".")[-1], c.get("name")[:110], (e.get("message") or e.text or "").strip().replace("\n", " | ")[:int(sys.argv[2]) if len(sys.argv) > 2 else 260]))
for r in sorted(rows):
    print("%-70s %5d tests %3d failed %3d skipped %7.1f s" % r)
print("TOTAL", dict(tot), "classes", len(rows))
for f in fails[:120]:
    print("FAILED %s: %s\n    %s" % f)
