#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""rest.py <commit> <out folder>: condition 11 but for `-page everyPage` (PAGES.md): the silent app on the 17e. Home, Settings, Source with every scene and pump,
first start, the + form, 12 s each; then `-example live -every 30`: readings arrive, to the background and back, five minutes. A page passes with the yellow mark,
under 20 % of a processor in the last 3 s, alive, and its main thread waiting in a sample. Prints one line each; no new crash report at the end."""
import glob, os, plistlib, subprocess, sys, time
from PIL import Image
commit, OUT = sys.argv[1:]; os.makedirs(OUT, exist_ok=True)
SIM, APP = "30A74534-B9FE-4FBB-87C7-B94BBAB37916", "app.mauri.sukrara"
REPORTS = os.path.expanduser("~/Library/Logs/DiagnosticReports/Sukrara-*")
run = lambda *a, t=60: subprocess.run(a, capture_output=True, text=True, timeout=t).stdout
simctl = lambda *a: run("xcrun", "simctl", *a)
def refused():
    v = plistlib.load(open(os.path.expanduser("~/Library/Developer/CoreSimulator/Devices/%s/data/Library/BulletinBoard/VersionedSectionInfo.plist" % SIM), "rb"))
    def walk(o):
        for k, x in o.items() if isinstance(o, dict) else ():
            if k == APP: yield from (y["authorizationStatus"] for y in plistlib.loads(x)["$objects"] if isinstance(y, dict) and "authorizationStatus" in y)
            else: yield from walk(x)
    return 2 not in walk(v)
def used(pid):
    t = run("ps", "-o", "time=", "-p", pid).strip()
    return sum(float(x) * 60 ** k for k, x in enumerate(reversed(t.split(":")))) if t else None
def share(pid, s=3):
    a = used(pid); time.sleep(s); b = used(pid)
    return None if a is None or b is None else round(100 * (b - a) / s)
def waits(pid):
    """The main thread waits for something to do in nearly all looks of a second."""
    p = os.path.join(OUT, ".sample"); run("sample", pid, "1", "-file", p)
    main = open(p).read().split("Call graph:")[1].split("\n    ") if os.path.exists(p) else []
    first = open(p).read().split("Thread_", 2)[1]; all_ = int(open(p).read().split("Call graph:")[1].split()[0])
    idle = sum(int(l.replace("+", " ").replace("!", " ").replace(":", " ").replace("|", " ").split()[0]) for l in first.splitlines()[1:] if "mach_msg2_trap" in l)
    os.remove(p); return round(100 * idle / all_)
def shot(name):
    p = os.path.join(OUT, name + ".png"); simctl("io", SIM, "screenshot", p); r, g, b = Image.open(p).convert("RGB").getpixel((40, 60))
    return r > 200 and g > 150 and b < 90
def launch(*a): return simctl("launch", "--terminate-running-process", SIM, APP, *a).rpartition(":")[2].strip()
bad = []
def say(name, pid, s=3):
    c, mark = share(pid, s), shot(name); w = waits(pid) if c is not None else 0
    ok = c is not None and c < 20 and mark and w > 80
    if not ok: bad.append(name)
    print("%-4s %-34s %s, main thread waits %d %%%s" % ("ok" if ok else "BAD", name, "ENDED" if c is None else "%d %% of a processor" % c, w, "" if mark else ", NO EXAMPLE MARK"), flush=True)
if not refused(): sys.exit("iOS would let it notify: stop")
before = set(glob.glob(REPORTS))
SCENES = "ordinary saved setChange low veryLow afterCarbs carbsAndStillLow lowsMuted muted high looking lookingNew notFound connected connectedLate noReadings longQuiet elsewhere taken bluetoothOff bluetoothRefused sensorEnded notificationsOff warmUp maintenance following followingLow followingQuiet followingReadOnly otherPhone waiting declined pump pumpLate".split()
jobs = [("home-" + s, ["-scene", s]) for s in "ordinary low pumpLate following".split()] + [("settings", ["-page", "settings"]), ("firstStart", ["-scene", "firstStart"]), ("add", ["-page", "add"])]
jobs += [("source-" + s, ["-page", "source", "-scene", s]) for s in SCENES]
jobs += [("source-pump-" + p, ["-page", "pumpSource", "-pump", p]) for p in "none miniMed partner signedOut medtrum asks elses refused several tandem".split()]
jobs += [("source-" + p, ["-page", p]) for p in "nightscoutSource jugglucoOther jugglucoTwo".split()]
for name, args in jobs:
    pid = launch(*args); time.sleep(9 if not name.startswith("source") else 6); say(name, pid)
# readings arrive; to the background and back; five minutes in all
pid = launch("-example", "live", "-every", "30"); began = time.time(); time.sleep(9); say("live-start", pid)
for n in range(1, 4): time.sleep(25); say("live-%d" % n, pid, 10)
simctl("launch", SIM, "com.apple.Preferences"); time.sleep(20); c = share(pid, 10)
print("     in the background %s" % ("ENDED" if c is None else "%d %% of a processor" % c)); bad += ["background"] if c is None else []
back = simctl("launch", SIM, APP).rpartition(":")[2].strip(); time.sleep(3)
if back != pid: bad.append("back"); print("BAD  it was started anew: %s, before %s" % (back, pid))
say("live-back", pid)
while time.time() - began < 300: time.sleep(20); say("live-%ds" % (time.time() - began), pid, 10)
new = set(glob.glob(REPORTS)) - before
simctl("terminate", SIM, APP)
print("%s: %d bad %s, %d new crash reports %s" % (commit, len(bad), bad, len(new), sorted(new)))
