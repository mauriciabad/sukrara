#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""logic_start.py <folder of the logic> <contracts/windows/logic.json>: starts a release build of Sukrara for Windows' logic
(docs/67) over an empty folder of its own, with nobody chosen and no network, sees it ready and ends it. It is given what a test build would take (a made-up world, a relay of this
machine): a release takes neither, so there is no reading in anything it says."""
import json
import os
import subprocess
import sys
import tempfile
import threading

folder, contract = sys.argv[1:3]
start = next(m for m in json.load(open(contract, encoding="utf-8"))["window"] if m["m"] == "start")
java = os.path.join(folder, "bin", "java.exe" if os.name == "nt" else "java")
with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as data:
    start.update(data=data, online=False, settings={})
    p = subprocess.Popen([os.path.abspath(java), "-jar", "lib/logic.jar", "--test", "--relay", "ws://127.0.0.1:9"], cwd=folder,
                         stdin=subprocess.PIPE, stdout=subprocess.PIPE, encoding="utf-8")
    late = threading.Timer(90, p.kill)
    late.start()
    said = []

    def tell(**m):
        p.stdin.write(json.dumps(m) + "\n")
        p.stdin.flush()

    tell(**start)
    for line in p.stdout:
        said.append(json.loads(line))
        if said[-1]["m"] == "ready":
            tell(m="quit", q=1)
    code = p.wait()
    late.cancel()
kinds = [m["m"] for m in said]
print("it said", kinds, "and ended with", code)
glucose = [m for m in said if m["m"] == "glucose"]
wrong = ["it never was ready"] if "ready" not in kinds else []
# only its own loop says so: in a made-up world the messages are the time
wrong += ["its rules don't run: it took --test"] if "beat" not in kinds else []
wrong += ["it ended with %s" % code] if code else []
wrong += ["it has a reading: %s" % m for m in glucose if m.get("reading")]
sys.exit("; ".join(wrong) if wrong else 0)
