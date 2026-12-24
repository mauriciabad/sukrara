#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""compare.py OUT android|mac COUNT: each variant's dump against the old engine's, line by line. Fails when the new engine says
anything else, when a line is missing, when a shared timeline misses its own expectations, or when a planted fault isn't found."""
import os
import re
import sys

out, app, count = sys.argv[1], sys.argv[2], int(sys.argv[3])
shared = int(open(f"{out}/scenarios").read())


def read(variant):
    """timeline -> hash; timeline -> its own failed expectations; the totals' lines"""
    said, wrong, totals = {}, {}, []
    for line in open(f"{out}/{app}-{variant}.txt", encoding="utf-8"):
        line = line.rstrip("\n")
        if m := re.fullmatch(r"([0-9a-f]{24}) (seed \d+)", line):
            said[m[2]] = m[1]
        elif m := re.fullmatch(r"([0-9a-f]{24}) (\d+) (\S+\.txt: .*)", line):
            assert m[3] not in said, f"twice: {m[3]}"
            said[m[3]], wrong[m[3]] = m[1], int(m[2])
        elif re.match(r"(scenarios|random) \d+ alerts \d+ checks \d+$", line):
            totals.append(line)
        else:
            sys.exit(f"{variant}: a line nobody knows: {line}")
    assert len(totals) == 2, totals
    return said, wrong, totals


old, old_wrong, old_totals = read("old")
bad = []
text = [f"### {app}: old against new, {shared} shared and {count} random timelines", "",
        "| Engine | Timelines compared | Differ from the old | Shared ones that miss an expectation | Totals |", "|---|---|---|---|---|",
        f"| old | {len(old)} | | {sum(map(bool, old_wrong.values()))} | {' · '.join(old_totals)} |"]
if len(old) != shared + count:
    bad.append(f"old: {len(old)} timelines instead of {shared + count}")
if any(old_wrong.values()):
    bad.append("old: a shared timeline misses an expectation")
for v in ("new", "bug1", "bug2"):
    said, wrong, totals = read(v)
    want = shared + (count if v == "new" else min(count, 2000))
    if len(said) != want or not said.keys() <= old.keys():
        bad.append(f"{v}: {len(said)} timelines instead of {want}, or others than the old engine's")
    differ = [k for k in said if old.get(k) != said[k]]
    text.append(f"| {v} | {len(said)} | {len(differ)} | {sum(map(bool, wrong.values()))} | {' · '.join(totals)} |")
    if v == "new":
        if differ or totals != old_totals:
            bad.append(f"new: {len(differ)} timelines differ: {differ[:8]}; totals {totals}")
        if any(wrong.values()):
            bad.append(f"new: misses an expectation: {[k for k in wrong if wrong[k]][:8]}")
    elif not differ:
        bad.append(f"{v}: the planted fault isn't found")
text += ["", "**" + ("; ".join(bad) if bad else "nothing differs, both planted faults found") + "**", ""]
print("\n".join(text))
if summary := os.environ.get("GITHUB_STEP_SUMMARY"):
    open(summary, "a", encoding="utf-8").write("\n".join(text) + "\n")
sys.exit(1 if bad else 0)
