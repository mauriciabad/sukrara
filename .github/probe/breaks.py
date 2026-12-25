# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# TEMPORARY, never lands: each rule of the entry broken on purpose; the tests must catch every one.
import os
import re
import shutil
import subprocess
import sys

D = "apps/android/monitor/src/main/kotlin/app/mauri/sukrara/monitor/alerts/"
W, L, R = D + "AlertWake.kt", D + "AlertWakes.kt", D + "AlertRuntime.kt"
BREAKS = [
    ("what the plan rang isn't counted", W, "if (!step(minOf(saved.planned, there - 1))) break", "break"),
    ("a plan cut short counts as whole", W, "if (taken >= plan.size) until else plan[taken].at - 1", "until"),
    ("opened, nothing is asked first", W, "if (!waits) runtime.process(AlertInput.Slept(maxOf(0, now.t - from.t)))", "runtime.tick()"),
    ("opened again, it waits anew", W, "if (!waits) runtime.process", "runtime.process"),
    ("the app's old reading wins", W, "if ((was.latest?.t ?: 0) <= (known.latest?.t ?: 0)) return known", "if (true) return known"),
    ("a claim's rings count as heard", W, "(saved.claimed - Ring.HIGH_CHECK)", "emptySet<String>()"),
    ("a claim keeps its plan", W, "claimed = rings.map { it.slot }.toSet(), planned = 0, claim = true", "claimed = rings.map { it.slot }.toSet(), planned = until, claim = true"),
    ("a Mute that comes late lasts as if it hadn't", W, "mute.minutes - (ago / 60).toInt()", "mute.minutes"),
    ("a tap makes a ring that nobody heard ring", W, "if (events.lastOrNull().let { it !is WakeEvent.Given && it !is WakeEvent.Log && it !is WakeEvent.Seen }) runtime.tick()", "runtime.tick()"),
    ("what is owed rings where the last look ended", R, "decided(answer = true) {\n            if (state", "decided {\n            if (state"),
    ("when it is tried again is forgotten", R, "ringing = it.again\n", "\n"),
    ("Swift's ring isn't believed", W, "if (ring.id in already) return true", ""),
    ("a wrong ring isn't stopped", W, "val stop = already.filterNot { id -> id in rangIds || up.any { id.startsWith(it) } }.toSet()", "val stop = emptySet<String>()"),
    ("Swift's table forgets a Mute", W, "Hush(side, sn.until).takeIf { sn.until > 0 }", "null as Hush?"),
    ("Swift's table forgets Remind less", W, "less?.let { Hush(side, it, shown.kind.severity) }", "null"),
    ("a refused ring is forgotten", W, "return r.slot !in silent", "return true"),
    ("the plan is No data only", W, "                Part.AHEAD -> {\n                    plan += r", "                Part.AHEAD -> {\n                    if (r.slot == \"no_data\") plan += r"),
    ("the plan ends after 12 h without a ring", W, "while (step(start + FURTHEST_S))", "while (step(start + ahead.seconds))"),
    ("the clock's jump isn't measured", W, "            elapsed = now.elapsed\n", ""),
    ("a look is a start", W, "private val ranOn = sameStart && from.app == now.app && !saved.claim", "private val ranOn = false"),
    ("no look is a start", W, "private val ranOn = sameStart && from.app == now.app && !saved.claim", "private val ranOn = true"),
    ("another start of the phone is overlooked", W, "from.boot == now.boot && ", ""),
    ("rings of two starts of the phone are one", W, "@$elapsed/$boot", "@$elapsed"),
    ("the newest look can't be read, and the one before counts as it", L, "if (of != rev) return saved.copy(rev = rev, claim = true, planned = 0)", ""),
    ("the other's look is overwritten", L, "if (put == WakeShelf.Put.TAKEN) continue", ""),
    ("a look under way is taken for one that ended", L, "if (!underWay) return", "return"),
    ("suspended on the way, all that it planned counts as rung", L, "if (since(now) >= CRASHED_AFTER_S) {", "if (false) {"),
    ("suspended on the way, it hears its news again", L, "news = emptyList()", "Unit"),
    ("a low's repeat stands for the very low of its second", W, "${firing?.kind?.wire ?: slot}@$elapsed", "$slot@$elapsed"),
    ("two rings an hour apart are one, the clock set back", W, "${firing?.kind?.wire ?: slot}@$elapsed", "${firing?.kind?.wire ?: slot}@$at"),
    ("the hub's first word on the sensor is believed", W, "val known = if (next.sensorSaid) next else", "val known = if (true) next else"),
    ("what is due now is left to the plan", W, "it !is WakeEvent.Seen }) runtime.tick()", "it !is WakeEvent.Seen }) Unit"),
    ("the runtime starts without the wearer's settings", R, "wearer = it.wearer\n", "\n"),
    ("the runtime starts without the pump", R, "pumpFeed = it.pump\n", "\n"),
]
os.makedirs("breaks", exist_ok=True)
missed = 0
part, parts = (int(a) for a in sys.argv[1:3])
mine = BREAKS[part::parts]
for name, path, old, new in mine:
    src = open(path).read()
    if old not in src:
        print("BREAK ??", name, "| found", src.count(old))
        missed += 1
        continue
    open(path, "w").write(src.replace(old, new))
    shutil.rmtree("apps/android/monitor/build/test-results", ignore_errors=True)
    r = subprocess.run("./gradlew --continue -I ../../.github/probe/heap.gradle :monitor:testDebugUnitTest --tests '*AlertWakeT*' --tests '*AlertWakeP*' --tests '*FollowerTimelinesTest.t*IPhone' --tests '*FollowerTimelinesTest.ownRules*IPhone' --tests '*FollowerTimelinesTest.proposals'",
                       shell=True, cwd="apps/android", capture_output=True, text=True)
    open(path, "w").write(src)
    out = subprocess.run([sys.executable, ".github/probe/said.py", "WAKE"], capture_output=True, text=True).stdout
    open("breaks/" + re.sub("[^a-z0-9]+", "-", name.lower()) + ".txt", "w").write(out + r.stdout[-3000:] + r.stderr[-3000:])
    compiled = "Kotlin FAILED" not in r.stdout and "\ne: " not in r.stderr + r.stdout
    failed = re.findall(r"^FAILED (\S+ \S+)", out, re.M)
    said = re.findall(r"^WAKE PROPOSAL ([^|]{0,90})", out, re.M)
    ok = compiled and failed
    missed += not ok
    print("BREAK", "caught" if ok else "MISSED" if compiled else "doesn't compile", "|", name, "|", ", ".join(failed)[:160], "|", "; ".join(said)[:300], flush=True)
print("BREAK total", len(mine), "of", len(BREAKS), "not caught", missed)
sys.exit(1 if missed else 0)
