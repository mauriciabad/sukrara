#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""shots.py simulator: the id of the iPhone the pictures are taken on.
shots.py take <simulator> <folder> <pages>: pictures.sh's pages in their looks, and a sheet of each page (needs Pillow)."""
import json
import os
import re
import subprocess
import sys
import time

BUNDLE = "app.mauri.sukrara"
LOOKS = {"light": "Light", "dark": "Dark", "es": "Spanish", "ax": "Largest text"}


def simctl(*args, check=True):
    return subprocess.run(["xcrun", "simctl", *args], capture_output=True, text=True, check=check).stdout


def simulator():
    found = []
    for runtime, devices in json.loads(simctl("list", "devices", "available", "-j"))["devices"].items():
        version = re.search(r"iOS-(\d+)-(\d+)", runtime)
        for d in devices:
            if version and d["name"] == "iPhone 17":
                found.append((tuple(map(int, version.groups())), d["udid"]))
    # the oldest of iOS 27: the one people have, and it starts fastest on GitHub's image
    return sorted(x for x in found if x[0] >= (27, 0))[0][1]


def parse(spec):
    spec, _, more = spec.partition("?")
    parts = spec.split(":")
    looks = [x for x in parts[-1].split(",")] if len(parts) > 1 and set(parts[-1].split(",")) <= set(LOOKS) else None
    if looks:
        parts.pop()
    scene, page = (parts + [None])[:2] if len(parts) > 1 else ("ordinary", parts[0])
    args = [y for x in more.split("&") if x for y in ("-" + x.partition("=")[0], x.partition("=")[2])]
    name = "-".join([x for x in (scene if scene != "ordinary" or page == "home" else None, page) if x])
    if args:
        name += "-" + "-".join(args[1::2])
    return re.sub(r"[^\w.-]", "_", name), scene, page, looks or list(LOOKS), args


def alive(pid):
    try:
        os.kill(int(pid), 0)
        return True
    except (OSError, ValueError):
        return False


def shoot(device, path, scene, page, look, args):
    simctl("ui", device, "appearance", "dark" if look == "dark" else "light")
    simctl("ui", device, "content_size", "accessibility-extra-extra-extra-large" if look == "ax" else "large")
    words = ["-scene", scene] + (["-page", page] if page and page != "home" else []) + args
    if look == "es":
        words += ["-AppleLanguages", "(es)", "-AppleLocale", "es_ES"]
    pid = simctl("launch", "--terminate-running-process", device, BUNDLE, *words).rpartition(":")[2].strip()
    before, started = None, time.time()
    time.sleep(2)
    while True:  # until it stands still
        simctl("io", device, "screenshot", path)
        with open(path, "rb") as f:
            now = f.read()
        if now == before or time.time() - started > 9:
            break
        before = now
        time.sleep(0.7)
    return alive(pid)


def sheet(folder, name, shots):
    from PIL import Image, ImageDraw, ImageFont

    pictures = [(look, Image.open(p).convert("RGB")) for look, p in shots]
    wide, gap, top = 402, 12, 26
    tall = max(round(p.height * wide / p.width) for _, p in pictures)
    whole = Image.new("RGB", (gap + (wide + gap) * len(pictures), top + tall + gap), (120, 120, 128))
    draw = ImageDraw.Draw(whole)
    font = ImageFont.load_default(16)
    for n, (look, p) in enumerate(pictures):
        x = gap + n * (wide + gap)
        draw.text((x, 4), f"{name} · {LOOKS[look]}", fill="white", font=font)
        whole.paste(p.resize((wide, round(p.height * wide / p.width)), Image.LANCZOS), (x, top))
    whole.save(os.path.join(folder, name + ".png"), optimize=True)


def take(device, folder, pages):
    simctl("status_bar", device, "override", "--time", "9:41", "--batteryState", "charged", "--batteryLevel", "100", check=False)
    bad = 0
    for spec in pages.split():
        name, scene, page, looks, args = parse(spec)
        shots, dead = [], []
        for look in looks:
            path = os.path.join(folder, "full", f"{name}-{look}.png")
            try:
                if not shoot(device, path, scene, page, look, args):
                    dead.append(look)
            except subprocess.CalledProcessError as e:
                dead.append(f"{look} ({e.stderr.strip()[:200]})")
            if os.path.exists(path):
                shots.append((look, path))
        if shots:
            sheet(folder, name, shots)
        print(f"{name}.png" + (f"  THE APP ENDED in {', '.join(dead)}" if dead else ""))
        bad += bool(dead)
    reports = os.path.expanduser("~/Library/Logs/DiagnosticReports")
    for f in sorted(os.listdir(reports) if bad and os.path.isdir(reports) else []):
        if f.startswith("Sukrara"):
            with open(os.path.join(reports, f), errors="replace") as r:
                text = r.read()
            print(f, *re.findall(r'"(?:asi|termination)"[^\n]{0,300}', text)[:3], *re.findall(r'"symbol" ?: ?"([^"]{1,120})"', text)[:12], sep="\n    ")
            break
    return bad


if __name__ == "__main__":
    if sys.argv[1] == "simulator":
        print(simulator())
    else:
        sys.exit(1 if take(*sys.argv[2:5]) else 0)
