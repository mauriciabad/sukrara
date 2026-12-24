# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""Sukrara Aura's pictures in the graphics memory of every watch the face is published for (manifest.xml, #365), in the
Connect IQ simulator. Fails when two looks of the face no longer fit together with ROOM to spare. Python 3.9 stdlib.

  python3 apps/garmin/aura/tools/face_pool.py [--device ID]… [--each] [--all] [--keep DIR]

Watches with the same screen, bits a pixel and pool are one kind: one of each is measured, and every watch is held to
its own pool. All nine measured alike on 2026-12-24, here and on CI; --each measures every one (a minute each on CI,
whose `garmin` job has 30 in all; `garmin-all` measures each watch in its own job).

Why two: the watch lets a frame's pictures go only when the frame is shown, so a look drawn right after another one
(shown, then dimmed at once) needs room for both. Without it the face stops, or shows its plain frame.

The case loader's build (cases.jungle) with a probe: a look a frame, each from a case of contracts/watchface/aura/cases.json
(LOOKS, the largest ones of every kind; --all: every case, to choose them again after a change of the design). The probe
measures every picture and font by itself, as the bytes the pool still gives beside it, then each look, held through the
next look's frame. From the pictures each look took, the largest two looks together: what both show counts once, a dial
twice, as when the face is hidden and shown between them. A watch's bytes are its simulator.json's
(graphicsResourcePoolSize). Linux (CI): under Xvfb (xvfb-run), like garmin_test.py run.

Each watch is measured in a simulator started for it, since a running one now and then goes on with the watch before. The
probe says first which watch it is on (its part number and its pool): another one's numbers never count.
"""
import argparse
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import time

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import cases as case_list  # noqa: E402 (the case loader's cases)
import face_memory as fm  # noqa: E402 (the instrumented build)
import garmin_test as gt  # noqa: E402 (the simulator's helpers)

# bytes that stay free beside the two largest looks: the pool is the whole watch's, and other apps' pictures wait in it
ROOM = 768 * 1024
# the largest looks of every kind: awake, night, always-on, a message in the value's place, the update line, the pills
LOOKS = ["glucose-in-range", "aod-glucose-no-readings", "glucose-no-readings", "sides-level-twice-aod-very-low",
         "sides-battery-both-right", "modes-night", "modes-aod", "glucose-another-day", "alerts-high-insulin-taken",
         "update-aod", "update-phone", "sensor-warmup", "aod-modes-spanish", "fields-health"]

PROBE = """import Toybox.Application;
import Toybox.Graphics;
import Toybox.Lang;
import Toybox.System;
import Toybox.Timer;
import Toybox.WatchUi;

// face_pool.py's probe (never in the face)
(:debug)
module AuraPoolProbe {
    var now as Array = []; // what this look holds
    var ids as Array = []; // its resources
    var before as Array = []; // what the look before it holds
    var whole as Number = 0; // the pool with nothing held
    var names as Dictionary = {}; // each picture's resource → its key

    // the bytes the pool still gives: buffers of 4 bytes a pixel, smaller and smaller, until it refuses
    function free() as Number {
        var held = [];
        var n = 0;
        for (var w = 256; w >= 32; w /= 2) {
            try {
                while (held.size() < 400) {
                    held.add(Graphics.createBufferedBitmap({:width => w, :height => w}).get());
                    n += w * w * 4;
                }
            } catch (e) {
                // full at this size
            }
        }
        return n;
    }
}

(:debug)
class AuraPoolApp extends AuraApp {
    function initialize() {
        AuraApp.initialize();
    }

    function getInitialView() as [WatchUi.Views] or [WatchUi.Views, WatchUi.InputDelegates] {
        return [new AuraPoolView()];
    }
}

(:debug)
class AuraPoolView extends AuraView {
    var at as Number = -1; // the look drawn now
    var sheet as Number = 0; // the picture measured now
    var drawing as Boolean = false;

    function initialize() {
        AuraView.initialize();
        new Timer.Timer().start(method(:next), 80, true);
    }

    function next() as Void {
        drawing = true;
        WatchUi.requestUpdate();
    }

    function onUpdate(dc as Graphics.Dc) as Void {
        if (!drawing) {
            return; // the simulator's own update
        }
        drawing = false;
        if (AuraPoolProbe.whole == 0) {
            AuraPoolProbe.whole = AuraPoolProbe.free();
            System.println("WATCH|" + System.getDeviceSettings().partNumber + "|" + AuraPoolProbe.whole);
            return;
        }
        if (picture(sheet)) {
            sheet += 1;
            return;
        }
        at += 1;
        if (at >= AuraCaseTable.COUNT) {
            System.println("DONE");
            System.exit(); // else the simulator goes on with it, and the next app's run finds it there
        }
        AuraPoolProbe.before = AuraPoolProbe.now;
        AuraPoolProbe.now = [];
        AuraPoolProbe.ids = [];
        AuraDraw.release();
        var refused = "";
        try {
            AuraDraw.draw(dc, new AuraModel(AuraCases.input(at)), 0, 0);
        } catch (e) {
            refused = e.getErrorMessage();
        }
        var shown = AuraDials.cache != null ? "dial" : "";
        for (var i = 0; i < AuraPoolProbe.ids.size(); i++) {
            shown += "," + AuraPoolProbe.names[AuraPoolProbe.ids[i]];
        }
        AuraDraw.release();
        var both = AuraPoolProbe.whole - AuraPoolProbe.free();
        AuraPoolProbe.before = [];
        System.println("POOL|" + AuraCases.id(at) + "|" + (AuraPoolProbe.whole - AuraPoolProbe.free()) + "|" + both + "|" + AuraPoolProbe.whole + "|" + refused + "|" + shown);
    }

    // before the looks, each picture by itself: its resource's name and its bytes; false after the last
    function picture(i as Number) as Boolean {
        var keys = [%(keys)s];
        if (i >= keys.size()) {
            return false;
        }
        var icons = keys[i].substring(0, 1).equals("i");
        var id = icons ? AuraFontTable.icon("carbs", keys[i].substring(1, 3).toNumber())[0] : AuraFontTable.atlas(keys[i])[0];
        AuraPoolProbe.names[id] = keys[i];
        var p = AuraDraw.held(WatchUi.loadResource(id));
        System.println("PICTURE|" + keys[i] + "|" + (AuraPoolProbe.whole - AuraPoolProbe.free()));
        AuraPoolProbe.now = [];
        return true;
    }
}
"""


def devices():
    return re.findall(r'<iq:product id="(\w+)"/>', open(os.path.join(gt.APP, "manifest.xml"), encoding="utf-8").read())


def device_file(device, name):
    for d in ("~/Library/Application Support/Garmin/ConnectIQ/Devices", "~/.Garmin/ConnectIQ/Devices"):
        p = os.path.join(os.path.expanduser(d), device, name)
        if os.path.exists(p):
            return json.load(open(p, encoding="utf-8"))
    raise SystemExit("face_pool: no device files for %s (the SDK Manager installs them)" % device)


def pool_size(device):
    return device_file(device, "simulator.json")["graphicsResourcePoolSize"]


def kind(device):
    """What a watch's numbers depend on: its screen, its bits a pixel and its pool."""
    c = device_file(device, "compiler.json")
    return c["resolution"]["width"], c["resolution"]["height"], c["bitsPerPixel"], pool_size(device)


def prepare(work, ids):
    """The probe's source, cases and jungle in [work]."""
    src, _, key = fm.copy_source(work)
    p = os.path.join(src, "AuraDraw.mc")
    t = open(p, encoding="utf-8").read()
    for old, new in (("        return held(WatchUi.loadResource(id)", "        AuraPoolProbe.ids.add(id);\n        return held(WatchUi.loadResource(id)"),
                     ("        return p;\n", "        AuraPoolProbe.now.add(p);\n        return p;\n")):
        if t.count(old) != 1:
            raise SystemExit("face_pool: AuraDraw no longer has %r: every picture goes through picture() or held(), and the probe with them" % old.strip())
        t = t.replace(old, new)
    open(p, "w", encoding="utf-8").write(t)
    table = open(os.path.join(src, "AuraFontTable.mc"), encoding="utf-8").read()
    keys = re.search(r"var i = \[(.*?)\]\.indexOf\(key\)", table).group(1)
    keys += "".join(', "i%s"' % s for s in sorted(set(re.findall(r"Rez\.Drawables\.i(\d+)", table))))
    open(os.path.join(work, "probe", "AuraPoolProbe.mc"), "w", encoding="utf-8").write(PROBE.replace("%(keys)s", keys))
    case_list.OUT = os.path.join(work, "cases")
    os.environ["AURA_CASES"] = ",".join(ids)
    case_list.main()
    jungle = fm.jungle(work, src, resources=os.path.join(work, "cases", "resources"))
    manifest = open(os.path.join(gt.APP, "manifest-cases.xml"), encoding="utf-8").read()
    open(os.path.join(work, "manifest.xml"), "w", encoding="utf-8").write(manifest.replace("AuraCasesApp", "AuraPoolApp"))
    rules = open(jungle).read()
    rules = re.sub(r"(?m)^project.manifest = .*$", "project.manifest = " + os.path.join(work, "manifest.xml"), rules)
    rules = re.sub(r"(?m)^(base.excludeAnnotations = .*)$", r"\1;complications", rules)
    rules = re.sub(r"(?m)^(base.sourcePath = .*)$", r"\1;%s;%s" % (
        os.path.join(gt.APP, "source-cases"), os.path.join(work, "cases", "source")), rules)
    open(jungle, "w").write(rules)
    return jungle, key


def other_watch(device, text):
    """What the probe says it ran on when that isn't [device], None when it is or before it says: a watch by its part number, and
    by its pool, for one whose number the simulator doesn't know."""
    said = next((l.split("|") for l in text.split("\n")[:-1] if l.startswith("WATCH|")), None)  # whole lines only
    if said is None:
        return None
    c, pool = device_file(device, "compiler.json"), pool_size(device)
    numbers = [n["number"] for n in c["partNumbers"]] + [c.get("worldWidePartNumber")]
    if said[1] in numbers and abs(int(said[2]) - pool) <= pool * 0.05:
        return None
    return "a watch %s with a pool of %s B, not %s with %d B" % (said[1], said[2].strip(), numbers[0], pool)


def looks(device, work, jungle, key, count):
    """What the probe says on [device]: ([(look, its bytes, its and the look's before it, what refused it, its pictures)],
    {picture: bytes}, the pool's bytes)."""
    prg = os.path.join(work, device + ".prg")
    b = subprocess.run([os.path.join(gt.sdk(), "bin", "monkeyc"), "-d", device, "-f", jungle, "-o", prg, "-y", key, "-w", "-O", "2z"],
                       capture_output=True, text=True, env=gt.env())
    if b.returncode != 0 or not os.path.exists(prg):
        print(b.stdout[-4000:], b.stderr[-4000:])
        raise SystemExit("face_pool: the build failed (%s)" % device)
    rows, text, other = [], "", None
    if gt.simulator_running():
        gt.stop_simulator()  # it may go on with the watch before this one
    for attempt in range(3):
        if not gt.simulator_running():
            gt.start_simulator()
        log = os.path.join(work, "%s-%d.log" % (device, attempt))
        with open(log, "w") as f:
            gt.DEVICE = device
            proc = gt.play(prg, f)
            size, still = -1, time.time()
            while time.time() - still < 20:
                time.sleep(0.5)
                text = open(log, encoding="utf-8", errors="replace").read()
                if len(text) != size:
                    size, still = len(text), time.time()
                other = other_watch(device, text)
                if other or "DONE" in text or "app crash" in text:
                    break
            gt.end(proc)
        if other:
            print("face_pool: %s: the simulator ran %s; once more in a new one" % (device, other))
            gt.stop_simulator()
            continue
        rows = [l.split("|") for l in text.splitlines() if l.startswith("POOL|")]
        if len(rows) == count or "app crash" in text:
            break
        gt.stop_simulator()  # monkeydo lost it, as face_memory.py
    if other:
        raise SystemExit("face_pool: %s: nothing measured, the simulator ran %s" % (device, other))
    if len(rows) != count:
        print(text[-2000:])
        raise SystemExit("face_pool: %d of %d looks drawn on %s" % (len(rows), count, device))
    pictures = {l.split("|")[1]: int(l.split("|")[2]) for l in text.splitlines() if l.startswith("PICTURE|")}
    return [(r[1], int(r[2]), int(r[3]), r[5], {n for n in r[6].split(",") if n}) for r in rows], pictures, int(rows[0][4])


def check(device, on, rows, pictures, whole):
    """The device's line, and what is wrong with it, by the numbers measured [on] a watch of its kind."""
    pool = pool_size(device)
    bad = ["%s: refused \"%s\": %s" % (device, r[0], r[3]) for r in rows if r[3]]
    if whole < pool * 0.95:
        bad.append("%s: the simulator gives %d B, not simulator.json's %d" % (device, whole, pool))
    # a dial's bytes: what a look takes beside its pictures
    dial = max([r[1] - sum(pictures[n] for n in r[4] - {"dial"}) for r in rows if "dial" in r[4] and not r[3]] or [0])

    def together(a, b):
        return sum(pictures[n] for n in (a[4] | b[4]) - {"dial"}) + dial * (("dial" in a[4]) + ("dial" in b[4]))
    whole_looks = [r for r in rows if not r[3]] or rows
    one = max(whole_looks, key=lambda r: r[1])
    two, a, b = max((together(a, b), a[0], b[0]) for a in whole_looks for b in whole_looks)
    print("face_pool: %-16s %d B; the largest look %d B (%s); the largest two together %d B (%s, %s): %d B stay free%s" % (
        device, pool, one[1], one[0], two, a, b, pool - two, "" if on == device else " (measured on %s)" % on))
    if pool - two < ROOM:
        bad.append("%s: two looks leave %d B free, under %d (%s, %s)" % (device, pool - two, ROOM, a, b))
    seen = max(r[2] for r in rows)
    if seen > two:
        bad.append("%s: two looks held together took %d B, more than their pictures' %d: a picture isn't counted" % (device, seen, two))
    return bad


def run(only, each, every, keep):
    ids = [c["id"] for c in case_list.all_cases()] if every else LOOKS
    work = keep or tempfile.mkdtemp(prefix="face-pool-")
    if keep:
        shutil.rmtree(work, ignore_errors=True)
        os.makedirs(work)
    bad = []
    try:
        jungle, key = prepare(work, ids)
        measured = {}  # kind → (the watch measured, its numbers)
        for device in only or devices():
            k = device if each else kind(device)
            fresh = k not in measured
            if fresh:
                measured[k] = (device,) + looks(device, work, jungle, key, len(ids))
            on, rows, pictures, whole = measured[k]
            bad += check(device, on, rows, pictures, whole)
            sys.stdout.flush()
            if every and fresh:
                print("\n".join("  %7d  %s: %s" % (r[1], r[0], " ".join(sorted(r[4]))) for r in sorted(rows, key=lambda r: -r[1])))
                print("  the pictures: " + ", ".join("%s %d" % p for p in sorted(pictures.items(), key=lambda p: -p[1])))
    finally:
        if not keep:
            shutil.rmtree(work, ignore_errors=True)
    for b in bad:
        print("face_pool: " + b)
    if bad:
        print("face_pool: two looks don't fit: make the pictures smaller (apps/garmin/aura/README.md › Memory), don't lower ROOM")
    return 1 if bad else 0


def main(argv):
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("--device", action="append", help="this watch only (again for another)")
    ap.add_argument("--each", action="store_true", help="measure every watch, not one of each kind")
    ap.add_argument("--all", action="store_true", help="every case, largest first")
    ap.add_argument("--keep", help="build and log here (kept)")
    a = ap.parse_args(argv)
    return run(a.device, a.each, a.all, a.keep)


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
