#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""watch-shots.py <app> <folder> <pages>: watch.sh's pages on two watches, and a sheet of each page (needs Pillow)."""
import json
import os
import re
import subprocess
import sys
import time

BUNDLE = "app.mauri.sukrara.watchkitapp"
LOOKS = {"en": "English", "es": "Spanish", "ax": "Largest text"}
WATCHES = [("Ultra 3 (49mm)", "49"), ("Series 11 (42mm)", "42"), ("Series 11 (46mm)", "46")]


def simctl(*args, check=True, timeout=240):
    return subprocess.run(["xcrun", "simctl", *args], capture_output=True, text=True, check=check, timeout=timeout).stdout


def watches():
    """The largest and the smallest, of the newest watchOS that has them."""
    found = {}
    for runtime, devices in json.loads(simctl("list", "devices", "available", "-j"))["devices"].items():
        version = re.search(r"watchOS-(\d+)-(\d+)", runtime)
        for d in devices if version else []:
            for name, size in WATCHES:
                if name in d["name"]:
                    v = tuple(map(int, version.groups()))
                    if size not in found or found[size][0] < v:
                        found[size] = (v, d["udid"], d["name"])
    return [(size, *found[size][1:]) for size in ("49", "42", "46") if size in found][:2]


def made():
    """GitHub's Mac may have no watch, or no watchOS: it is fetched (4 GB, some minutes), and the two are made."""
    def runtimes():
        found = json.loads(simctl("list", "runtimes", "available", "-j"))["runtimes"]
        return sorted((r for r in found if r["platform"] == "watchOS"), key=lambda r: tuple(map(int, r["version"].split("."))))

    if not runtimes():
        began = time.time()
        r = subprocess.run(["xcodebuild", "-downloadPlatform", "watchOS"], capture_output=True, text=True, timeout=2400)
        print("watchOS fetched in %d s: %s" % (time.time() - began, (r.stdout + r.stderr).strip()[-300:]))
    there = runtimes()
    if not there:
        return []
    types = json.loads(simctl("list", "devicetypes", "-j"))["devicetypes"]
    for name, _ in WATCHES[:2]:
        for t in types:
            if name in t["name"]:
                simctl("create", t["name"], t["identifier"], there[-1]["identifier"], check=False)
                break
    return watches()


def used(pid):
    """Seconds of a processor so far."""
    t = subprocess.run(["ps", "-o", "time=", "-p", str(pid)], capture_output=True, text=True).stdout.strip()
    return sum(float(x) * 60**k for k, x in enumerate(reversed(t.split(":")))) if t else 0


def parse(spec):
    spec, _, more = spec.partition("?")
    parts = spec.split(":")
    looks = parts.pop().split(",") if len(parts) > 1 and set(parts[-1].split(",")) <= set(LOOKS) else list(LOOKS)
    scene, page = parts if len(parts) > 1 else ("ordinary", parts[0])
    args = [y for x in more.split("&") if x for y in ("-" + x.partition("=")[0], x.partition("=")[2])]
    name = "-".join([scene, page] + [a.lstrip("-") for a in args])
    return re.sub(r"[^\w.-]", "_", name), scene, page, looks, args


def main():
    from PIL import Image, ImageDraw, ImageFont

    app, folder, pages = sys.argv[1:4]
    devices, bad = watches() or made(), 0
    if not devices:
        print("no watch simulator:", simctl("list", "runtimes"), simctl("list", "devicetypes")[-1500:])
        return 1
    for _, udid, _ in devices:
        subprocess.run(["xcrun", "simctl", "boot", udid], capture_output=True)
    for _, udid, _ in devices:
        simctl("bootstatus", udid, "-b", timeout=600)
        simctl("install", udid, app)
    for spec in pages.split():
        name, scene, page, looks, args = parse(spec)
        shots = []
        for size, udid, _ in devices:
            for look in looks:
                words = ["-scene", scene, "-page", page] + args
                words += ["-AppleLanguages", "(es)", "-AppleLocale", "es_ES"] if look == "es" else ["-text", "ax"] if look == "ax" else []
                path = os.path.join(folder, "full", f"{name}-{size}-{look}.png")
                pid = 0
                try:
                    for n in (1, 2, 3):  # a watch that is still putting the last one away says no
                        said = subprocess.run(["xcrun", "simctl", "launch", udid, BUNDLE, *words], capture_output=True, text=True, timeout=90)
                        if said.returncode == 0:
                            pid = int(said.stdout.rpartition(":")[2])
                            break
                        time.sleep(4 * n)
                    else:
                        raise OSError("not started: " + said.stderr[-300:])
                    before, began = None, time.time()
                    time.sleep(2.5)
                    while time.time() - began < 12:
                        simctl("io", udid, "screenshot", path)
                        now = open(path, "rb").read()
                        if now == before:
                            break
                        before = now
                        time.sleep(0.8)
                    os.kill(pid, 0)
                    if page.startswith(("graph", "bell-pushed")):
                        said = subprocess.run(["xcrun", "simctl", "spawn", udid, "log", "show", "--last", "8s", "--info", "--debug", "--style", "compact",
                                               "--predicate", 'subsystem == "com.apple.SwiftUI"'], capture_output=True, text=True, timeout=90).stdout
                        open(path[:-4] + ".log.txt", "w").write(said[-60000:])
                    busy = used(pid)
                    time.sleep(0.5)
                    busy = used(pid) - busy
                    if busy > 0.25:  # it has no rest: a page that hangs lives on and leaves no crash report
                        bad += 1
                        print(f"HANGS: {name} {size} {look}, {busy * 200:.0f} % of a processor")
                        subprocess.run(["sample", str(pid), "1", "-file", path[:-4] + ".sample.txt"], capture_output=True, timeout=60)
                    shots.append((f"{size} {LOOKS[look]}", path))
                except (OSError, ValueError, subprocess.SubprocessError) as e:
                    bad += 1
                    print(f"{name} {size} {look}: {e} {getattr(e, 'stderr', '') or ''}"[:500])
                finally:
                    if pid:  # at once: one that hangs would hold up the next
                        subprocess.run(["kill", "-9", str(pid)], capture_output=True)
                        time.sleep(0.7)
        if shots:
            pictures = [(w, Image.open(p).convert("RGB")) for w, p in shots]
            top, gap = 20, 10
            whole = Image.new(
                "RGB", (gap + sum(p.width + gap for _, p in pictures), top + max(p.height for _, p in pictures) + gap), (120, 120, 128))
            draw, x = ImageDraw.Draw(whole), gap
            for w, p in pictures:
                draw.text((x, 2), f"{name} · {w}", fill="white", font=ImageFont.load_default(14))
                whole.paste(p, (x, top))
                x += p.width + gap
            whole.save(os.path.join(folder, name + ".png"), optimize=True)
            print(name + ".png")
    reports = os.path.expanduser("~/Library/Logs/DiagnosticReports")
    for f in sorted(os.listdir(reports) if bad and os.path.isdir(reports) else []):
        if f.startswith("SukraraWatch"):
            text = open(os.path.join(reports, f), errors="replace").read()
            print(f, *re.findall(r'"(?:asi|termination)"[^\n]{0,300}', text)[:3], *re.findall(r'"symbol" ?: ?"([^"]{1,120})"', text)[:12], sep="\n    ")
            break
    return bad


if __name__ == "__main__":
    sys.exit(1 if main() else 0)
