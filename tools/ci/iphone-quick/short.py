#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""short.py build|tests <log>: what to know of a log of `swift build`, `swift test` or xcodebuild, in short lines: errors with file and
line, failed tests with their words. `tests` ends with 1 when no test ran."""
import re
import subprocess
import sys

ROOT = subprocess.run(["git", "rev-parse", "--show-toplevel"], capture_output=True, text=True).stdout.strip() + "/"


def clean(line):
    return re.sub(r"\x1b\[[0-9;]*[A-Za-z]", "", line.rstrip("\n")).replace("/private" + ROOT, "").replace(ROOT, "")


def build(lines):
    seen, out = set(), []
    for n, line in enumerate(lines):
        kotlin = re.match(r"e: (?:file://)?(\S+\.kts?:\d+:\d+):? (.*)", line)
        if kotlin:
            line = f"{kotlin.group(1)}: error: {kotlin.group(2)}"
        elif line.startswith("Please submit a bug report"):  # the compiler itself crashed: where it was
            at = [x for x in (re.match(r"(?:\d+\.)?\s*(While .*|for '.*)\(at (\S+:\d+:\d+)\)", y) for y in lines[n : n + 25]) if x]
            line = f"{at[-1].group(2)}: error: the Swift compiler crashes here: {at[-1].group(1).strip()}" if at else "error: the Swift compiler crashed: " + lines[n + 2][:200]
        # what only repeats that something failed, and the drawing under a line of code
        if not re.search(r"(^|[ :])(fatal )?error: ", line) or line in seen or re.match(r"\s*\d* *\||error: (SwiftCompile|SwiftEmitModule|SwiftDriver|Build failed)", line):
            continue
        seen.add(line)
        out.append(line[:400])
        for more in lines[n + 1 : n + 12]:
            if re.search(r": (error|warning): ", more):
                break
            note = re.match(r"\s*\| +[|`]- (note: .*)", more)
            if note and "    " + note.group(1)[:300] != out[-1]:
                out.append("    " + note.group(1)[:300])
    return out[:200] or ["(no line with an error; the end of the log:)"] + [x[:300] for x in lines[-40:]]


def tests(lines):
    failed, passed, ran = [], [], 0
    for n, line in enumerate(lines):
        if re.search(r"Test run with \d+ tests?", line):
            count = int(re.search(r"Test run with (\d+)", line).group(1))
            ran += count
            if count:
                passed.append(line.strip()[:200])
        elif re.search(r"Executed [1-9]\d* tests?,", line):
            ran += 1
            passed.append(line.strip()[:200])
        elif re.search(r"recorded an issue|(^|[ :])error: |Fatal error|unexpected signal|Crash|crashed", line):
            failed.append(line.strip()[:600])
            for more in lines[n + 1 : n + 8]:
                if not re.match(r"\s*(↳|􀄵|[+−-] |//)", more):
                    break
                failed.append("    " + more.strip()[:400])
    out, seen = [], set()
    for line in failed:
        if line not in seen or line.startswith("    "):
            seen.add(line)
            out.append(line)
    if not ran and not out:
        out = ["no test has this name"] + [x[:300] for x in lines[-8:]]
    return out[:150] + sorted(set(passed)), ran


if __name__ == "__main__":
    kind, path = sys.argv[1:3]
    with open(path, errors="replace") as f:
        text = [clean(x) for x in f]
    if kind == "build":
        print("\n".join(build(text)))
    else:
        words, count = tests(text)
        print("\n".join(words))
        sys.exit(0 if count else 1)
