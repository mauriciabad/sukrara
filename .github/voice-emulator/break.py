# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""Temporary (assist-voice-android): breaks one thing about AboutToSound, to see that a test tells."""
import sys

M = "apps/android/monitor/src/main/kotlin/app/mauri/sukrara/monitor/"
CALL = "        ahead?.begins()\n        rings?.awake()\n"
BREAKS = {
    "after the wake lock": [("alerts/AlertNotifier.kt", CALL, "        rings?.awake()\n        ahead?.begins()\n")],
    "after the alarm": [
        ("alerts/AlertNotifier.kt", CALL, "        rings?.awake()\n"),
        (
            "alerts/AlertNotifier.kt",
            "override suspend fun beforeRing() = delay(SoundGap.shared.alertWaitMs())",
            "override suspend fun beforeRing() {\n        ahead?.begins()\n        delay(SoundGap.shared.alertWaitMs())\n    }",
        ),
    ],
    "the rings' wire cut": [("alerts/AlertsModule.kt", "            ahead = AboutToSound.shared,\n", "")],
    "the notices' wire cut": [("notify/SoundGap.kt", ", AboutToSound.shared::begins)", ")")],
}
for path, old, new in BREAKS[sys.argv[1]]:
    s = open(M + path).read()
    assert s.count(old) == 1, (path, s.count(old))
    open(M + path, "w").write(s.replace(old, new))
print("broken:", sys.argv[1])
