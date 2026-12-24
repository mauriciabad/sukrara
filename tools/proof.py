#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""TEMPORARY, never lands: StoragePathsTest over the code before the moves, after them, and with one path wrong at a time."""
import glob
import re
import subprocess
import sys
import xml.etree.ElementTree as ET

OLD = "788353000"
SRC = "apps/android/core/data/src/main"
PKG = SRC + "/kotlin/app/mauri/sukrara/core/data/"
STORAGE = PKG + "AndroidStorage.kt"
CASES = [
    ("before the moves (788353000)", None, True),
    ("after the moves", [], True),
    ("device files in the credential area", [(STORAGE, "context.createDeviceProtectedStorageContext().filesDir", "context.filesDir")], False),
    ("credential files in no_backup", [(STORAGE, "get() = context.filesDir", "get() = context.noBackupFilesDir")], False),
    ("databases opened in the device area", [(STORAGE, "databaseBuilder(context,", "databaseBuilder(context.createDeviceProtectedStorageContext(),")], False),
    ("damaged databases looked for in the device area", [(STORAGE, "= context.getDatabasePath(name)", "= context.createDeviceProtectedStorageContext().getDatabasePath(name)")], False),
    ("the history's file renamed", [(PKG + "db/SukraraDatabase.kt", '"sukrara.db"', '"history.db"')], False),
    ("the pump's file renamed", [(PKG + "db/PumpDatabase.kt", '"pump.db"', '"pumps.db"')], False),
    ("the recent readings renamed", [(PKG + "DeviceProtected.kt", '"recent-readings.json"', '"recent.json"')], False),
    ("the datastore folder renamed", [(PKG + "DataModule.kt", '.parentFile, "datastore")', '.parentFile, "settings")')], False),
]


def sh(*a, **k):
    return subprocess.run(a, check=True, **k)


bad = 0
for name, change, passes in CASES:
    sh("git", "rm", "-rq", "--cached", SRC)
    sh("rm", "-rf", SRC)
    sh("git", "checkout", "-q", OLD if change is None else "HEAD", "--", SRC)
    for path, a, b in change or []:
        text = open(path).read()
        assert text.count(a) == 1, (name, a, text.count(a))
        open(path, "w").write(text.replace(a, b))
    sh("rm", "-rf", "apps/android/core/data/build/test-results")
    r = subprocess.run(["./gradlew", ":core:data:testDebugUnitTest", "--tests", "*StoragePathsTest", "--rerun"],
                       cwd="apps/android", capture_output=True, text=True)
    cases = [c for f in glob.glob("apps/android/core/data/build/test-results/testDebugUnitTest/*.xml") for c in ET.parse(f).iter("testcase")]
    failed = {c.get("name"): c.find("failure").get("message") for c in cases if c.find("failure") is not None}
    ok = len(cases) == 2 and (r.returncode == 0 and not failed if passes else bool(failed))
    bad += not ok
    print("%s %s: %d tests, %d failed" % ("AS EXPECTED" if ok else "WRONG", name, len(cases), len(failed)))
    for t, m in failed.items():
        print("     %s: %s" % (t, re.sub(r"\s+", " ", m or "")[:700]))
    if not ok:
        print((r.stdout + r.stderr)[-5000:])
    sys.stdout.flush()
sys.exit(bool(bad))
