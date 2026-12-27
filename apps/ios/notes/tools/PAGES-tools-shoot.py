#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""shoot.py <commit> <es|dark|ax|light> [only, a part of a name]: every page of ios-wave in one look on the iPhone 17e, silent, and sheets of ten.
Pictures: pictures/<commit>/<look>/<P>-<page>.png, sheets SHEET-<look>-01.webp … there. Which pages: wave.py's own list (packages/*-pages.txt and the rest).
Run it with quick/venv/bin/python. The app is the one quiet-app.sh installed; shoot.py stops if a sound in it isn't silent or iOS would let it notify."""
import io, json, os, plistlib, re, subprocess, sys, time
sys.dont_write_bytecode = True
H = os.path.expanduser("~/sukrara-backups/ios-foundation"); sys.path.insert(0, H)
commit, look = sys.argv[1:3]; only = sys.argv[3] if len(sys.argv) > 3 else ""
sys.argv = ["wave.py"]
import wave as worker   # HOME's wave.py, not Python's
from PIL import Image, ImageChops, ImageDraw, ImageFont
SIM, APP = "30A74534-B9FE-4FBB-87C7-B94BBAB37916", "app.mauri.sukrara"
OUT = os.path.join(H, "pictures", commit, look); os.makedirs(OUT, exist_ok=True)

def simctl(*a, check=True):
    return subprocess.run(["xcrun", "simctl", *a], capture_output=True, text=True, check=check, timeout=60).stdout

def refused():
    v = plistlib.load(open(os.path.expanduser("~/Library/Developer/CoreSimulator/Devices/%s/data/Library/BulletinBoard/VersionedSectionInfo.plist" % SIM), "rb"))
    def walk(o):
        for k, x in o.items() if isinstance(o, dict) else ():
            if k == APP: yield from (y["authorizationStatus"] for y in plistlib.loads(x)["$objects"] if isinstance(y, dict) and "authorizationStatus" in y)
            else: yield from walk(x)
    return 2 not in walk(v)

def frame():
    p = os.path.join(OUT, ".now.png"); simctl("io", SIM, "screenshot", p)
    i = Image.open(p).convert("RGB"); i.load(); return i

def same(a, b):
    """Nothing moves any more; the status bar's own signs don't count."""
    box = (0, 160, 1170, 2532); d = ImageChops.difference(a.crop(box).resize((390, 791)), b.crop(box).resize((390, 791))).convert("L")
    return not d.point(lambda v: 255 if v > 12 else 0).getbbox()

def ready(i):
    """The page is there: every made-up page has the yellow *Example data* on top, the start's empty screen hasn't."""
    r, g, b = i.getpixel((40, 60)); return r > 200 and g > 150 and b < 90

def take(name, scene, page, args):
    words = ["-scene", scene] + (["-page", page] if page != "home" else []) + args + (["-AppleLanguages", "(es)", "-AppleLocale", "es_ES"] if look == "es" else ["-AppleLanguages", "(en)", "-AppleLocale", "en_US"])
    # `-example live` keeps what an earlier page did with it (settings taken from a file)
    box = simctl("get_app_container", SIM, APP, "data").strip()
    if box: subprocess.run(["rm", "-rf", os.path.join(box, "tmp", "example")])
    pid = simctl("launch", "--terminate-running-process", SIM, APP, *words).rpartition(":")[2].strip()
    began, before = time.time(), None; time.sleep(1.0)
    while True:
        now = frame()
        if before is not None and same(now, before) and (ready(now) or time.time() - began > 14): break
        if time.time() - began > (9 if ready(now) else 16): break
        before = now; time.sleep(0.25)
    now.save(os.path.join(OUT, name + ".png"))
    # a page that hangs lives on and leaves no crash report: only the processor shows it (HANG, 26 Dec)
    def used():
        t = subprocess.run(["ps", "-o", "time=", "-p", pid], capture_output=True, text=True).stdout.strip()
        return sum(float(x) * 60 ** k for k, x in enumerate(reversed(t.split(":")))) if t else None
    a = used(); time.sleep(0.5); b = used()
    ended = "THE APP ENDED" if a is None or b is None else "HANGS OR HAS NO REST: %d %% of a processor" % ((b - a) * 200) if b - a > 0.25 else ""
    return ended or ("" if ready(now) else "NO EXAMPLE MARK")

def sheets(names, wide=390):
    f, made = ImageFont.load_default(15), []
    for n in range(0, len(names), 10):
        ten = names[n:n + 10]; tall = round(wide * 2532 / 1170); g = 8
        s = Image.new("RGB", (g + 5 * (wide + g), g + 2 * (tall + 24 + g)), (110, 110, 118)); d = ImageDraw.Draw(s)
        for k, x in enumerate(ten):
            i = Image.open(os.path.join(OUT, x + ".png")).convert("RGB"); X, Y = g + k % 5 * (wide + g), g + k // 5 * (tall + 24 + g)
            d.text((X, Y), x[:50], fill="white", font=f); s.paste(i.resize((wide, tall), Image.LANCZOS), (X, Y + 20))
        d.text((s.width - 150, 0), commit, fill="yellow", font=f)
        p = os.path.join(OUT, "SHEET-%s-%02d.webp" % (look, n // 10 + 1)); s.save(p, quality=88); made.append(p)
    return made

if __name__ == "__main__":
    head = subprocess.run(["git", "-C", worker.quick.REPO, "rev-parse", commit], capture_output=True, text=True).stdout.strip()
    # sources first by package, P1 … P13, JOIN
    todo, order = [], lambda k: [int(x) if x.isdigit() else x for x in re.findall(r"\d+|\D+", k)]
    for group, pages in sorted(worker.looks_of(head).items(), key=lambda x: order(x[0])):
        if group.endswith("@" + look):
            for spec in pages:
                spec, _, more = spec.partition("?"); parts = spec.split(":")[:-1]
                scene, page = parts if len(parts) > 1 else ("ordinary", parts[0])
                args = [y for x in more.split("&") if x for y in ("-" + x.partition("=")[0], x.partition("=")[2])]
                name = "-".join([group.split(".")[0].split("@")[0]] + ([scene] if scene != "ordinary" else []) + [page] + args[1::2])
                todo.append((re.sub(r"[^\w.-]", "_", name), scene, page, args))
    if only == "missing":  # what has no picture yet, or one taken too early
        there = lambda n: os.path.exists(os.path.join(OUT, n + ".png")) and ready(Image.open(os.path.join(OUT, n + ".png")).convert("RGB"))
        todo, only = [t for t in todo if not there(t[0])], ""
    else: todo = [t for t in todo if only in t[0]]
    if not refused(): sys.exit("iOS would let the app notify: not started")
    simctl("ui", SIM, "appearance", "dark" if look == "dark" else "light")
    simctl("ui", SIM, "content_size", "accessibility-extra-extra-extra-large" if look == "ax" else "large")
    simctl("status_bar", SIM, "override", "--time", "9:41", "--batteryState", "charged", "--batteryLevel", "100")
    said, t0, done = [], time.time(), []
    for n, t in enumerate(todo):
        for again in range(2):
            try: word = take(*t)
            except (subprocess.CalledProcessError, subprocess.TimeoutExpired) as e: word = "NOT TAKEN " + str(getattr(e, "stderr", e))[:200]
            if not word: break
        if os.path.exists(os.path.join(OUT, t[0] + ".png")): done.append(t[0])
        if word: said.append(t[0] + ": " + word); print(said[-1], flush=True)
        if n % 10 == 9 or n == len(todo) - 1:
            print("%d of %d, %.1f s a page" % (n + 1, len(todo), (time.time() - t0) / (n + 1)), flush=True)
            if not refused(): sys.exit("iOS lets the app notify now: stopped")
    simctl("terminate", SIM, APP, check=False)
    if not only:
        for f in os.listdir(OUT):
            if f.startswith("SHEET-"): os.remove(os.path.join(OUT, f))
        print("\n".join(sheets(sorted((f[:-4] for f in os.listdir(OUT) if f.endswith(".png") and f[0] != "."), key=order))))
    with open(os.path.join(OUT, "said.txt"), "w") as f: f.write("%s, %s, %d pages\n" % (commit, look, len(done)) + "\n".join(said) + "\n")
