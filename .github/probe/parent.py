# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""A stand-in for the C# windows: starts the logic process, follows a made-up wearer over the loopback relay, signs in to
a made-up LibreLinkUp, measures memory, start and pictures, then kills and hangs the logic and counts the seconds until
it is noticed and rings again. parent.py <repo> [<java>]"""
import json, mmap, os, platform, queue, subprocess, sys, tempfile, threading, time, urllib.request
import psutil

repo = os.path.abspath(sys.argv[1])
build = os.path.join(repo, "apps/windows/logic/build")
kit = os.path.join(build, "kit")
exe = ".exe" if os.name == "nt" else ""
java = sys.argv[2] if len(sys.argv) > 2 else os.path.join(build, "jre/bin/java" + exe)
FLAGS = os.environ.get("LOGIC_FLAGS", "-XX:+UseSerialGC -Xms16m -Xmx96m -XX:MinHeapFreeRatio=10 -XX:MaxHeapFreeRatio=25 -Xss512k -XX:ReservedCodeCacheSize=32m -XX:TieredStopAtLevel=1").split()
MB = 1024 * 1024
fails = []


def say(*a):
    print(*a, flush=True)


def check(ok, what):
    say(("ok      " if ok else "FAILED  ") + what)
    if not ok:
        fails.append(what)


def why(p):
    """What the process knew when something didn't come."""
    say("    last states:", json.dumps([{k: v for k, v in m.items() if k not in ("_at",)} for m in p.got if m["m"] == "state"][-2:]))
    say("    others:", json.dumps([m for m in p.got if m["m"] not in ("state", "beat", "pong", "frame")][-12:])[:1500])
    d = os.path.join(tmp, "data", "files", "diag")
    for f in sorted(os.listdir(d)) if os.path.isdir(d) else []:
        say("    diag:", "".join(open(os.path.join(d, f), errors="replace").readlines()[-25:]))


class Proc:
    def __init__(self, name, args):
        self.name, self.got, self.q = name, [], queue.Queue()
        self.t0 = time.time()
        self.last = time.time()
        self.p = subprocess.Popen(args, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=open(os.path.join(tmp, name + ".err"), "ab"))
        threading.Thread(target=self.read, daemon=True).start()

    def read(self):
        for line in self.p.stdout:
            m = json.loads(line)
            m["_at"] = self.last = time.time()
            self.got.append(m)
            self.q.put(m)
            if m["m"] == "ring" and not m["silent"]:
                self.send(m="rang", slot=m["slot"], ok="true")
        self.q.put({"m": "gone", "_at": time.time()})

    def send(self, **m):
        try:
            self.p.stdin.write((json.dumps(m) + "\n").encode())
            self.p.stdin.flush()
        except OSError:
            pass

    def wait(self, what, where=lambda m: True, s=60):
        end = time.time() + s
        while time.time() < end:
            try:
                m = self.q.get(timeout=max(0.01, end - time.time()))
            except queue.Empty:
                break
            if m["m"] == "failed":
                say("   ", self.name, "failed:", m)
            if m["m"] == what and where(m):
                return m
        return None

    def memory(self):
        i = psutil.Process(self.p.pid).memory_info()
        return "%.0f MB working set, %.0f MB private" % (i.rss / MB, getattr(i, "private", getattr(i, "vms", 0) if os.name == "nt" else i.rss) / MB)


def logic(*more, flags=FLAGS, home="data"):
    cp = os.pathsep.join([os.path.join(kit, "lib", "*")])
    return Proc("logic", [java, *flags, "-Dskiko.data.path=" + os.path.join(tmp, "skiko"), "-cp", cp, "app.mauri.sukrara.desktop.MainKt",
                          "--dir", os.path.join(tmp, home), "--res", os.path.join(kit, "res"), "--frames", os.path.join(tmp, "frames"), *more])


def size(d):
    return sum(os.path.getsize(os.path.join(r, f)) for r, _, fs in os.walk(d) for f in fs) / MB


tmp = tempfile.mkdtemp(prefix="sukrara-probe-")
say(platform.platform(), platform.machine(), "%.0f GB RAM" % (psutil.virtual_memory().total / MB / 1024), "flags:", " ".join(FLAGS))
say("runtime %.0f MB, jars %.0f MB" % (size(os.path.dirname(os.path.dirname(java))), size(os.path.join(kit, "lib"))))
relay = subprocess.Popen([sys.executable, os.path.join(repo, "tools/relay/relay.py"), "--port", "7447", "--quiet"])
time.sleep(1.5)
R = "ws://127.0.0.1:7447"
try:
    # ---- LibreLinkUp, against the repository's fake of it
    fake = subprocess.Popen([sys.executable, os.path.join(repo, "tools/librelinkup-probe/fake.py"), "--port", "8766"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    time.sleep(1.5)
    urllib.request.urlopen("http://127.0.0.1:8766/_fake?people=other").read()
    l = logic("--relay", R, "--llu", "http://127.0.0.1:8766", home="llu", flags=["-Xmx256m"])
    l.wait("ready"); l.send(m="signIn", email="ana@example.com", password="right")
    r = l.wait("signedIn", s=30)
    check(bool(r) and "Connected" in r["result"], "LibreLinkUp signs in: %s" % (r and r["result"][:90]))
    s = l.wait("state", lambda m: m.get("mgdl"), 40)
    check(s is not None and s["source"] == "libreLinkUp", "and its readings show: %s" % (s and {k: s[k] for k in ("source", "whose", "readings")}))
    if not s:
        why(l)
    time.sleep(3)
    say("the same with Java's own defaults (-Xmx256m only):", l.memory())
    l.p.stdin.close(); l.p.wait(20); fake.kill()

    # ---- idle: nothing set up
    a = logic("--relay", R)
    r = a.wait("ready")
    check(r is not None, "the logic starts")
    say("start: %s ms by its own clock, %.0f ms until this parent heard" % (r and r["ms"], (time.time() - a.t0) * 1000))
    time.sleep(3)
    say("idle, nothing followed:", a.memory())
    lat = []
    for _ in range(200):
        t = time.perf_counter(); a.send(m="ping"); a.wait("pong"); lat.append((time.perf_counter() - t) * 1000)
    lat.sort(); say("question and answer over the pipe: median %.2f ms, p99 %.2f ms" % (lat[100], lat[197]))

    # ---- follow a wearer
    w = Proc("wearer", [java, "-Xmx256m", "-cp", os.pathsep.join([os.path.join(kit, "demo"), os.path.join(kit, "demo", "*"), os.path.join(kit, "lib", "*")]), "app.mauri.sukrara.desktop.Wearer", R])
    inv = w.wait("invite")
    check(bool(inv and inv.get("link")), "the wearer's invite is on the relay")
    a.send(m="invite", link=inv["link"])
    who = a.wait("invited", s=30)
    check(bool(who) and who["by"] == "Ana", "the invite opens and says who invites")
    a.send(m="join", name="PC")
    j = a.wait("joined", s=30)
    check(bool(j) and "Joined" in j["result"], "joined: %s" % j)
    check(w.wait("allowed", s=40) is not None, "the wearer got the request and allowed it")
    now = int(time.time())
    first = [(now - 60 * i, 110 + i % 9) for i in range(60, 0, -1)]
    w.send(m="readings", list=" ".join("%d:%d" % x for x in first))
    s = a.wait("state", lambda m: m.get("mgdl") and m["readings"] >= 55, 60)
    check(s is not None, "an hour of the wearer's readings arrived: %s" % (s and {k: s[k] for k in ("whose", "mgdl", "readings")}))
    w.send(m="treatment", t=str(now - 600), g="15")
    w.send(m="settings", graph='{"low":80}', alerts='{"alerts":{"low":{"on":true,"mgdl":80}}}')
    # ---- an alert: her glucose falls; the message must come and the answer count
    t = time.time()
    # a follower with the wearer's settings rings when the wearer's phone does (SPEC §3 `source`): its reading and its alert
    w.send(m="readings", list="%d:%d" % (int(t), 48)); w.send(m="alert", id="probe1", kind="very_low", t=str(int(t)), sgv="48")
    ring = a.wait("ring", s=40)
    check(ring is not None, "very low rings here %.1f s after the wearer's phone had it: %s" % ((ring["_at"] - t) if ring else -1, ring and {k: ring[k] for k in ("kind", "title", "body", "alarm")}))
    if not ring:
        why(a)
    a.send(m="settings")
    time.sleep(2)
    say("following:", a.memory())

    # ---- an hour's worth of new readings, one by one
    for i in range(60):
        w.send(m="readings", list="%d:%d" % (int(time.time()), 100 + i % 20))
        time.sleep(1.1)
    time.sleep(2)
    say("after 60 more readings, one a second:", a.memory())
    a.send(m="gc"); g = a.wait("heap"); say("live heap after a collection: %.1f MB;" % (g["kb"] / 1024), a.memory())

    # ---- the card as pictures in shared memory
    a.send(m="draw", w="340", h="330", d="1", n="first")
    t = time.time(); f = a.wait("frame", s=30)
    check(f is not None, "a card drawn by the logic process")
    say("first picture (Skia loads) %.0f ms" % ((time.time() - t) * 1000), a.memory())
    for name, d in (("100 %", 1), ("200 %", 2)):
        for part, h in (("ALL", 330), ("GRAPH", 180)):
            ms = []
            for i in range(200):
                e = int(time.time()) - i * 97
                t = time.perf_counter()
                a.send(m="draw", w=str(340 * d), h=str(h * d), d=str(d), part=part, end=str(e), n=str(i))
                a.wait("frame", s=10); ms.append((time.perf_counter() - t) * 1000)
            ms = sorted(ms[50:]); say("scrolled frame, %s, %s: median %.1f ms, p95 %.1f ms, worst %.1f ms (asked, drawn, answered)" % (part, name, ms[75], ms[142], ms[-1]))
    say("with Skia loaded:", a.memory())
    a.send(m="draw", w="680", h="660", d="2", n="save"); f = a.wait("frame")
    with open(os.path.join(tmp, "frames"), "rb") as fh:
        px = mmap.mmap(fh.fileno(), 0, access=mmap.ACCESS_READ)[f["at"]:f["at"] + 680 * 660 * 4]
    check(len(set(px[::997])) > 10, "the parent reads the picture out of the shared memory")
    open(os.path.join(build, "card.bgra"), "wb").write(px)

    # ---- killed while following: noticed, started again, alert state kept
    before = len(a.got)
    t = time.time(); a.p.kill(); a.wait("gone", s=20)
    say("killed: the parent knows after %.0f ms (the pipe closes)" % ((time.time() - t) * 1000))
    b = logic("--relay", R)
    r = b.wait("ready")
    check(r is not None, "started again on the same files after a kill, %.1f s after the kill" % (time.time() - t))
    s = b.wait("state", lambda m: m.get("readings", 0) > 100, 40)
    check(s is not None, "history, the follow and the source are back: %s" % (s and {k: s[k] for k in ("source", "whose", "mgdl", "readings")}))
    # live readings and alerts are never kept by a relay (PROTOCOL-v2): what comes before the link is up again is lost
    t = time.time(); got = None; v = 130
    while not got and time.time() - t < 60:
        v += 1; w.send(m="readings", list="%d:%d" % (int(time.time()), v))
        got = b.wait("state", lambda m: 130 < (m.get("mgdl") or 0) <= v, 1)
    check(got is not None, "live readings come again %.1f s after it was ready" % (time.time() - t))
    t = time.time()
    w.send(m="readings", list="%d:%d" % (int(t), 45)); w.send(m="alert", id="probe2", kind="very_low", t=str(int(t)), sgv="45")
    ring = b.wait("ring", s=40)
    if not ring:
        why(b)
    check(ring is not None, "it rings after the restart, %.1f s after the reading" % (time.time() - t))

    # ---- killed right in the middle of writing, ten times: the database must open each time
    ok = 0
    for i in range(10):
        w.send(m="readings", list=" ".join("%d:%d" % (int(time.time()) - 86400 * (i + 1) - k * 60, 120) for k in range(200)))
        b.send(m="set", id="graph.gridHours", value=str(1 + i % 3))
        time.sleep(0.05 + 0.03 * i)
        b.p.kill(); b.wait("gone", s=10)
        b = logic("--relay", R)
        ok += b.wait("ready") is not None
    check(ok == 10, "killed while writing: opened again %d of 10 times" % ok)
    dam = [f for r, _, fs in os.walk(os.path.join(tmp, "data")) for f in fs if "corrupt" in f or "quarant" in f]
    check(not dam, "no file was found damaged: %s" % dam)

    # ---- hung: alive but silent; the beat stops
    b.wait("beat", s=10)
    psutil.Process(b.p.pid).suspend()
    t = time.time()
    while time.time() - b.last < 12:
        time.sleep(0.2)
    say("hung: no beat for 12 s (a beat every 5 s) is noticed %.1f s after it hung" % (time.time() - t))
    b.p.kill(); c = logic("--relay", R)
    check(c.wait("ready") is not None, "and started again %.1f s after it hung" % (time.time() - t))

    # ---- the parent hangs: it stops reading; the logic must not wait for it for ever
    d = subprocess.Popen([java, *FLAGS, "-cp", os.path.join(kit, "lib", "*"), "app.mauri.sukrara.desktop.MainKt", "--dir", os.path.join(tmp, "stuck"), "--res", os.path.join(kit, "res"), "--relay", R],
                         stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL)
    d.stdout.readline(); t = time.time()
    try:
        for _ in range(20000):
            d.stdin.write(b'{"m":"ping"}\n')
        d.stdin.flush()
    except OSError:
        pass
    try:
        d.wait(30); check(d.returncode == 76, "a parent that reads nothing: the logic ends by itself (%s) after %.1f s of a full pipe" % (d.returncode, time.time() - t))
    except subprocess.TimeoutExpired:
        check(False, "the logic waits for a parent that doesn't read"); d.kill()

    # ---- the parent dies: the logic must not stay behind
    c.p.stdin.close(); t = time.time()
    try:
        c.p.wait(20); check(True, "the parent gone, the logic ends after %.1f s" % (time.time() - t))
    except subprocess.TimeoutExpired:
        check(False, "the logic stayed behind its parent"); c.p.kill()

    # ---- a damaged database: found, set aside, rows brought back
    db = os.path.join(tmp, "data", "databases", "sukrara.db")
    for side in ("-wal", "-shm"):
        if os.path.exists(db + side):
            say("   beside the database after a clean end:", side, os.path.getsize(db + side))
    with open(db, "r+b") as fh:
        fh.seek(0, 2); n = fh.tell(); fh.seek(n // 2 // 4096 * 4096); fh.write(b"\x5a" * 4096)
    c = logic("--relay", R)
    r = c.wait("ready", s=60)
    check(r is not None, "it starts with a damaged database")
    s = c.wait("state", lambda m: m.get("readings", 0) > 50, 30)
    say("   files:", sorted(os.listdir(os.path.dirname(db))))
    check(s is not None, "and the rows it could still read are back: %s" % (s and s["readings"]))
    c.p.stdin.close(); c.p.wait(20)
    say("secrets on disk:", sorted(os.listdir(os.path.join(tmp, "data", "keys"))))
finally:
    relay.kill()
    for f in ("logic.err", "wearer.err"):
        p = os.path.join(tmp, f)
        if os.path.exists(p):
            say("---", f); say("".join(open(p, errors="replace").readlines()[-40:]))
say("FAILED: %d" % len(fails), fails)
sys.exit(1 if fails else 0)
