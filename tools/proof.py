#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""TEMPORARY, never lands: the storage and restart tests over the code as it is, and with one thing broken at a time."""
import glob
import re
import shutil
import subprocess
import sys
import xml.etree.ElementTree as ET

A = "apps/android/"
DATA = A + "core/data/src/main/kotlin/app/mauri/sukrara/core/data/"
APP = A + "app/src/main/kotlin/app/mauri/sukrara/"
MON = A + "monitor/src/main/kotlin/app/mauri/sukrara/monitor/alerts/"
SPEC = A + "core/model/src/main/kotlin/app/mauri/sukrara/settings/SettingsSpec.kt"
FILES = (":core:data:testDebugUnitTest", "FileStoreTest")
PATHS = (":core:data:testDebugUnitTest", "StoragePathsTest")
STORED = (":app:testFullDebugUnitTest", "StoredFilesTest")
RESTART = (":monitor:testDebugUnitTest", "AlertRestartEveryStepTest")
MOVE = "                tmp.delete()\n                throw IOException(\"can't rename"
STATES = '"monitor-record", "alert_state", "sensor_end", "earlier-clock")'
CASES = [
    ("as it is", FILES, [], True),
    ("as it is", PATHS, [], True),
    ("as it is", STORED, [], True),
    ("as it is", RESTART, [], True),
    ("1 the temp file stays", FILES, [(DATA + "files/FileStore.kt", MOVE, MOVE.replace("tmp.delete()", "", 1))], False),
    ("1 the error is swallowed", FILES, [(DATA + "files/FileStore.kt", MOVE, MOVE.replace("throw IOException(", "println("))], False),
    ("1 the old contents go first", FILES, [(DATA + "files/FileStore.kt", "// File.renameTo doesn't", "target.deleteRecursively()\n// File.renameTo doesn't")], False),
    ("2 only a start before the unlock forgets its readings", PATHS, [(DATA + "readings/HubReadings.kt", "recent.add(readings, locked = true)", "recent.add(readings, locked = open.value)")], False),
    ("3 a state file moves behind the unlock", STORED, [(DATA + "DeviceProtected.kt", STATES, STATES.replace('"sensor_end", ', ""))], False),
    ("3 a state file moves before the unlock", STORED, [(DATA + "DeviceProtected.kt", STATES, STATES.replace(")", ', "set_care")'))], False),
    ("3 the pairing moves behind the unlock", STORED, [(DATA + "DeviceProtected.kt", "setOf(SecretName.SENSOR)", "emptySet()")], False),
    ("3 a settings file moves behind the unlock", STORED, [(DATA + "DeviceProtected.kt", "            SettingsSpec.Stores.STATUSBAR,\n", "")], False),
    ("3 a state file is renamed", STORED, [(APP + "HomeModule.kt", 'typedStore("home-banners"', 'typedStore("banners"')], False),
    ("3 a secret is renamed", STORED, [(DATA + "secure/KeystoreSecureStore.kt", '"tidepool-email"', '"tidepool-mail"')], False),
    ("3 a settings file is renamed", STORED, [(SPEC, '"pens:', '"pen:')], False),
    ("3 a new state file", STORED, [(APP + "HomeModule.kt", "import android", "internal fun extra(d: app.mauri.sukrara.core.data.DataModule) = d.typedStore(\"extra\", kotlinx.serialization.serializer<Int>(), 0, 0)\n")], False),
    ("3 a new file beside the module", STORED, [(APP + "HomeModule.kt", "import android", "internal fun extra(c: android.content.Context) = java.io.File(c.filesDir, \"extra\")\n")], False),
    ("4 a field isn't saved", RESTART, [(MON + "AlertStateStore.kt", "    val dismissed: Set<AlertGroup>", "    @kotlinx.serialization.Transient val dismissed: Set<AlertGroup>")], False),
]


def sh(*a, **k):
    return subprocess.run(a, check=True, **k)


def gradle(*a):
    r = subprocess.run(["./gradlew", *a], cwd=A, capture_output=True, text=True)
    return r.returncode, r.stdout + r.stderr


code, out = gradle(":core:data:spotlessApply", ":app:spotlessApply", ":monitor:spotlessApply")
print("FORMATTER", code, "" if code == 0 else out[-3000:])
sh("git", "diff")
sh("git", "checkout", "-q", "--", "apps")
sys.stdout.flush()
bad = 0
for name, (task, test), change, passes in CASES:
    for path, a, b in change:
        text = open(path).read()
        if b.startswith("internal fun extra"):
            text += "\n" + b
        else:
            assert text.count(a) == 1 or path == SPEC, (name, a, text.count(a))
            text = text.replace(a, b)
        open(path, "w").write(text)
    module = A + task.split(":test")[0].strip(":").replace(":", "/")
    shutil.rmtree(module + "/build/test-results", ignore_errors=True)
    code, out = gradle(task, "--tests", "*." + test)
    cases = [c for f in glob.glob(module + "/build/test-results/*/*.xml") for c in ET.parse(f).iter("testcase")]
    failed = {c.get("name"): c.find("failure").get("message") for c in cases if c.find("failure") is not None}
    ok = bool(cases) and (code == 0 and not failed if passes else bool(failed))
    bad += not ok
    print("%s %s, %s: %d tests, %d failed" % ("AS EXPECTED" if ok else "WRONG", name, test, len(cases), len(failed)))
    for t, m in failed.items():
        print("     %s: %s" % (t, (m or "")[:30000 if passes else 900]))
    if not ok and not failed:
        print(out[-6000:])
    sys.stdout.flush()
    sh("git", "checkout", "-q", "--", "apps")
sys.exit(bool(bad))
