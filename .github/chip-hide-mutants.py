# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""Each fix taken back alone: its test must fail. Run on CI only, from apps/android (needs Gradle)."""
import subprocess, sys
I = "integrations/src/main/kotlin/app/mauri/sukrara/integrations/"
M = "monitor/src/main/kotlin/app/mauri/sukrara/monitor/"
WATCH = (":integrations:testDebugUnitTest", "*LiveUpdateWatchTest")
CHIP = (":monitor:testDebugUnitTest", "*ChipBesideTest")
MUTANTS = [
    ("the end of a Live Update isn't told", I + "minimed/MiniMedListener.kt", "        LiveUpdatesFeed.removed(sbn.key)\n", "", WATCH),
    ("its start isn't told", I + "minimed/MiniMedListener.kt", "        LiveUpdatesFeed.posted(sbn, packageName)\n", "", WATCH),
    ("what shows at the connect isn't told", I + "minimed/MiniMedListener.kt", "        LiveUpdatesFeed.showing(now.toList(), packageName)\n", "", WATCH),
    ("the list is read on any thread", I + "minimed/MiniMedListener.kt", "{ s.launch(Dispatchers.Main.immediate) { handAgain() } }", "{ handAgain() }", WATCH),
    ("MiniMed Mobile is read when it isn't the pump", I + "minimed/MiniMedListener.kt", " || MiniMedFeed.wanted.value != true", "", WATCH),
    ("Omnipod 5 is read when it isn't the pump", I + "minimed/MiniMedListener.kt", "if (Omnipod5Feed.wanted.value == true) omnipod(sbn)", "omnipod(sbn)", WATCH),
    ("only what fires goes on", M + "alerts/AlertRuntime.kt", ".any { it.on && it.quiet != null }", ".any { it.on && it.quiet != null && it.n < 0 }", CHIP),
    ("a follower's low is over when quiet", M + "alerts/AlertRuntime.kt", "if (m.role != AlertRole.FOLLOWER_MIRROR) return false", "if (m.role != AlertRole.FOLLOWER_MIRROR || now > 0) return false", CHIP),
    ("the lock screen is looked at last", M + "LiveNotification.kt", "        return when {\n            hidden -> {", "        return when {\n            hidden && content.beside != ChipBeside.HIDES -> {", CHIP),
    ("the inputs forget it", M + "NotificationInputs.kt", "inputs.copy(beside = b)", "inputs.copy(beside = if (b == ChipBeside.HIDES) ChipBeside.ALONE else b)", (":monitor:testDebugUnitTest", "*NotificationInputsTest")),
]
bad = 0
for what, path, old, new, (task, tests) in MUTANTS:
    src = open(path).read()
    assert src.count(old) == 1, (what, src.count(old))
    open(path, "w").write(src.replace(old, new))
    r = subprocess.run(["./gradlew", "-q", task, "--tests", tests], capture_output=True, text=True)
    open(path, "w").write(src)
    out = r.stdout + r.stderr
    compiled = "Compilation error" not in out and "compileDebug" not in out
    caught = r.returncode != 0 and compiled
    failed = [l.strip() for l in out.splitlines() if "FAILED" in l and " > " in l]
    print(("CAUGHT  " if caught else "MISSED  " if r.returncode == 0 else "BROKEN  ") + what, *["\n    " + f for f in failed[:6]], flush=True)
    if not caught:
        bad += 1
        print(out[-1500:])
sys.exit(bad)
