#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""release-run.py <Release app for the simulator> <container before.tgz> <container after.tgz> <seconds>: the work of release-run.sh."""
import glob, json, os, plistlib, shutil, subprocess, sys, tarfile, time
APP_FILE, BEFORE, AFTER, SECONDS = sys.argv[1], sys.argv[2], sys.argv[3], int(sys.argv[4])
H = os.path.expanduser("~/sukrara-backups/ios-foundation"); SIM, APP = "30A74534-B9FE-4FBB-87C7-B94BBAB37916", "app.mauri.sukrara"
OUT = AFTER[:-4]; shutil.rmtree(OUT, ignore_errors=True); os.makedirs(OUT)
REPORTS = os.path.expanduser("~/Library/Logs/DiagnosticReports/Sukrara*")
def run(*a, t=300): return subprocess.run(a, capture_output=True, text=True, timeout=t).stdout
def simctl(*a, t=300): return run("xcrun", "simctl", *a, t=t)
def booted(): return any(SIM in l and "Booted" in l for l in simctl("list", "devices").splitlines())
bad = []
def say(ok, text):
    print("%s %-4s %s" % (time.strftime("%-I:%M:%S"), "ok" if ok else "BAD", text), flush=True)
    if not ok: bad.append(text)
def permission(): return run("python3", H + "/packages/PAGES-tools/allowed.py").split("[", 1)[-1].strip().rstrip("]")
def of_the_sim(name):
    """The simulator's own process of that name: a child of ITS launchd, never another simulator's."""
    rows = [l.split(None, 2) for l in run("ps", "axo", "pid=,ppid=,command=").splitlines()]
    ours = {p for p, _, c in rows if "launchd_sim" in c and SIM in c}
    return [p for p, pp, c in rows if pp in ours and os.path.basename(c.split()[0]) == name]
def end(name):
    for p in of_the_sim(name): subprocess.run(["kill", "-9", p])
def used(pid):
    t = run("ps", "-o", "time=", "-p", pid).strip()
    return sum(float(x) * 60 ** k for k, x in enumerate(reversed(t.split(":")))) if t else None
def share(pid, s=5):
    a = used(pid); time.sleep(s); b = used(pid)
    return None if a is None or b is None else round(100 * (b - a) / s)
def waits(pid, name):
    """In how many looks of a second the main thread waits for something to do, in %; a burst of work is no hang: three seconds, the best counts. A bad one's sample stays."""
    best = 0
    for n in range(3):
        p = "%s/%s-sample-%d.txt" % (OUT, name, n); run("sample", pid, "1", "-file", p)
        try:
            text = open(p).read(); first = text.split("Thread_", 2)[1]; total = int(text.split("Call graph:")[1].split()[0])
            idle = sum(int("".join(" " if c in "+!:|" else c for c in l).split()[0]) for l in first.splitlines()[1:] if "mach_msg2_trap" in l)
            best = max(best, round(100 * idle / total))
        except (OSError, IndexError, ValueError): continue
        if best > 80:
            os.remove(p); return best
        time.sleep(4)
    return best
def places(): return [simctl("get_app_container", SIM, APP, k).strip() for k in ("data", "group.app.mauri.sukrara")]
def empty(folder):
    if "/CoreSimulator/Devices/%s/data/Containers/" % SIM not in folder: sys.exit("not the simulator's: %r" % folder)
    for name in os.listdir(folder):
        if name.startswith(".com.apple"): continue
        p = os.path.join(folder, name)
        if os.path.isdir(p) and not os.path.islink(p):
            shutil.rmtree(p, ignore_errors=True)
            if name in ("Documents", "Library", "tmp"): os.makedirs(p, exist_ok=True)
        else: os.remove(p)
def live(name, seconds):
    """Starts it and looks every 20 s; in the middle to the background and back."""
    began = time.time(); pid = simctl("launch", SIM, APP).rpartition(":")[2].strip()
    if not pid.isdigit(): return say(False, name + ": doesn't start")
    time.sleep(15); there, highest = False, 0
    while time.time() - began < seconds:
        c = share(pid)
        if c is None: return say(False, "%s: ENDED after %d s" % (name, time.time() - began))
        highest = max(highest, c)
        if not there and time.time() - began > seconds / 2:
            there = True; simctl("launch", SIM, "com.apple.Preferences"); time.sleep(15)
            back = simctl("launch", SIM, APP).rpartition(":")[2].strip()
            say(back == pid, "%s: to the background and back is %s" % (name, "the same run" if back == pid else "a new one: it had ended"))
            if back != pid: return
        time.sleep(15)
    c, w = share(pid), waits(pid, name); simctl("io", SIM, "screenshot", "%s/%s.png" % (OUT, name))
    say(c is not None and c < 20 and w > 80, "%s: alive after %d s, %s %% of a processor now (highest %d), main thread waits %d %%" % (name, time.time() - began, c, highest, w))
def rows(path): return sum(1 for f in glob.glob(path, recursive=True) for l in open(f) if l[:1].isdigit())

if booted(): print("the 17e is in use: packages/wave.md"); sys.exit(4)
if permission() != "1": print("iOS would let it notify (%s): packages/PAGES.md" % permission()); sys.exit(2)
crashed = set(glob.glob(REPORTS)); since = time.strftime("%Y-%m-%d %H:%M:%S")
try:
    simctl("boot", SIM); simctl("bootstatus", SIM, "-b"); end("dasd")     # its scheduler hangs after a boot, and with it whoever asks for notifications
    print(run(H + "/ios-app/quiet-app.sh", APP_FILE, SIM).strip().splitlines()[-1][:60])
    if permission() != "1": sys.exit("the permission changed: stopped")
    data, group = places(); support = data + "/Library/Application Support/" + APP
    say(os.path.isdir(group), "it has its App Group" if os.path.isdir(group) else "no App Group: not built as the iPhone's is")
    simctl("terminate", SIM, APP); empty(data); empty(group); end("cfprefsd")
    live("empty", 60); simctl("terminate", SIM, APP)
    empty(data); empty(group)
    with tarfile.open(BEFORE) as t: t.extractall(data)
    end("cfprefsd"); kept = lambda name: json.load(open(support + "/live/" + name))
    was = {n: kept(n) for n in ("alerts.json", "look.json", "source.json")}; readings = rows(support + "/live/histories/*/readings.csv"); imports = rows(support + "/live/imports/**/*.csv")
    live("before", SECONDS)
    damaged = [os.path.relpath(p, data) for p in glob.glob(data + "/**/*.corrupt-*", recursive=True)]
    say(not damaged, "every store could be read" if not damaged else "couldn't be read: %s" % damaged)
    now = {n: kept(n) if os.path.exists(support + "/live/" + n) else None for n in was}
    say(now["alerts.json"] == was["alerts.json"] and now["look.json"] == was["look.json"], "the settings on the disk are the ones of before")
    say(bool(now["source.json"]) and now["source.json"].get("history") == was["source.json"].get("history"), "still the same person's history")
    after = rows(support + "/live/histories/*/readings.csv"); say(after >= readings > 0, "%d readings before, %d now" % (readings, after))
    say(rows(support + "/live/imports/**/*.csv") == imports, "%d rows of imported files are there" % imports)
    try:   # what it hands its widget is what it has read, not only what lies there
        w = json.load(open(group + "/glucose.json")); shutil.copy(group + "/glucose.json", OUT)
        low = was["alerts.json"]["alerts"]["low"]["mgdl"]; bands = w["config"].get("bands", {})
        say(w["unit"] == was["look.json"]["unit"] and bands == was["look.json"]["config"].get("bands", bands), "its widget has the unit and the ranges of before (%s, %s; low alert %d)" % (w["unit"], bands, low))
        say(len(w["data"]["readings"]) > 0, "its widget has %d readings of before" % len(w["data"]["readings"]))
    except (OSError, KeyError, ValueError) as e: say(False, "nothing for its widget: %r" % e)
    simctl("terminate", SIM, APP)
    open(data + "/MADE-UP.txt", "w").write("Made up for release-run.sh, nobody's. Left by %s at %s.\n" % (os.path.basename(APP_FILE), time.strftime("%Y-%m-%d %H:%M")))
    with tarfile.open(AFTER, "w:gz") as t:
        for n in ("MADE-UP.txt", "Library/Application Support", "Library/Preferences", "Library/Logs"):
            if os.path.exists(data + "/" + n): t.add(data + "/" + n, n)
    log = simctl("spawn", SIM, "log", "show", "--start", since, "--style", "compact", "--predicate", 'process == "Sukrara" AND (messageType == fault OR messageType == error)'); open(OUT + "/faults.txt", "w").write(log)
    denied = [l for l in log.splitlines() if "privacy-sensitive data without a usage description" in l or "TCC deny" in l]
    say(len(log.splitlines()) > 1 and not denied, "%d errors and faults in the simulator's log of it (none at all = the log wasn't read): %s/faults.txt %s" % (max(0, len(log.splitlines()) - 1), OUT, denied[:3]))
finally:
    simctl("terminate", SIM, APP); simctl("shutdown", SIM)
new = sorted(set(glob.glob(REPORTS)) - crashed); say(not new, "no crash report" if not new else "CRASH REPORTS: %s" % new)
if bad and os.path.exists(AFTER): os.remove(AFTER)
print("%s: %s. Look at %s/empty.png and before.png" % ("FAIL" if bad else "PASS", os.path.basename(APP_FILE), OUT)); sys.exit(1 if bad else 0)
