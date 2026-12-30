# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""Sukrara Aura on data it doesn't expect (#365): the face in the Connect IQ simulator, a case a frame. A watch
puts its own face in the place of one that stops, so nothing the phone sends, the watch says or storage holds may stop
it. Python 3.9 stdlib.

  python3 apps/garmin/aura/tools/face_odd.py [--keep DIR] [--only TEXT]

Built as a watch-app, as the case loader (cases.jungle): room for the cases and a timer. The face's memory is
face_memory.py's.

Each case goes in the way real data does: the payload through the background's hand-over in storage (Link.pickUp), then
read, laid out and drawn; the watch's own values (complications, weather) and the graphics pool's answer through a stub
in a copy of the source, as face_memory.py's probe. A case that stops the face is named with the simulator's error, and
the run goes on from the next one; so is one that leaves the plain frame (AuraPlain) in the face's place, but for the two
where the pool gives no pictures. Linux (CI): under Xvfb (xvfb-run), like garmin_test.py run.
"""
import argparse
import copy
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
import face_memory as fm  # noqa: E402 (the instrumented build)
import garmin_test as gt  # noqa: E402 (the simulator's helpers)

CASES = json.load(open(os.path.join(gt.ROOT, "contracts", "watchface", "payload", "cases.json")))
NOW = CASES["now"]
GONE = object()  # a key taken out


def put(p, path, value):
    """A copy of [p] with the value at [path] ("last.items.0.a") changed, or taken out (GONE)."""
    p = copy.deepcopy(p)
    at = p
    keys = [int(k) if k.isdigit() else k for k in path.split(".")]
    for k in keys[:-1]:
        at = at[k]
    if value is GONE:
        at.pop(keys[-1], None) if isinstance(at, dict) else at.pop(keys[-1])
    else:
        at[keys[-1]] = value
    return p


def cases():
    """[{n: name, p: the payload (or d: the whole hand-over), c: every complication's value, w: the weather
    [temperature, condition], f: the forecast's days [[high, low, condition]], s: settings, x: what else}]"""
    base = CASES["cases"][0]["payload"]
    pump = next(c["payload"] for c in CASES["cases"] if c["payload"].get("pump"))
    warm = next(c["payload"] for c in CASES["cases"] if (c["payload"].get("sensor") or {}).get("s") == "warmup")
    need = next(c["payload"] for c in CASES["cases"] if c["payload"].get("st"))
    out = [{"n": c["name"][:60], "p": c["payload"]} for c in CASES["cases"]]
    bad = [None, "x", {}, GONE]
    paths = {
        "base": (base, ["g", "g.t", "g.v", "g.rate", "g.band", "g.deg", "g.old", "hist", "bands", "unit", "st", "last", "last.t", "last.items",
                        "last.items.0", "last.items.0.k", "last.items.0.a", "last.until", "sensor", "sensor.s",
                        "sensor.start", "sensor.end", "sensor.warn", "tir", "tir.pct", "tir.until"]),
        "pump": (pump, ["pump", "pump.t", "pump.iob", "pump.old", "pump.lost", "pump.m", "pump.m.k", "pump.m.w", "pump.m.until"]),
        "warm": (warm, ["sensor.start", "sensor.ready", "sensor.hold"]),
        "need": (need, ["st.k", "st.side", "st.until"]),
    }
    for p, ps in paths.values():
        for path in ps:
            for b in bad:
                out.append({"n": "%s = %s" % (path, "missing" if b is GONE else json.dumps(b)), "p": put(p, path, b)})
    for v in (-5, 0, 39, 401, 10000):
        out.append({"n": "a value of %d" % v, "p": put(base, "g.v", v)})
    for name, s in (("an hour ahead", 3600), ("two days ahead", 172800), ("40 days old", -40 * 86400), ("a second ago", 0)):
        out.append({"n": "a reading " + name, "p": put(base, "g.t", NOW + s)})
    hist = base["hist"]
    for name, h in (("only gaps", "}" * 36), ("one reading", "~$&"), ("cut in a reading", "~$"), ("cut at its start", "~"),
                    ("ten days", "~$&" + "P" * 2880), ("not Sukrara's letters", "é ñ\n"), ("a wild fall", hist[:3] + "#" * 33),
                    ("a wild rise", hist[:3] + "|" * 33)):
        out.append({"n": "history: " + name, "p": put(base, "hist", h)})
    for name, b in (("three limits", [55, 70, 140]), ("empty limits", [None] * 6), ("limits all 0", [0] * 6),
                    ("limits upside down", [300, 250, 180, 140, 70, 55]), ("limits in words", ["a"] * 6)):
        out.append({"n": name, "p": put(base, "bands", b)})
    for name, i in (("no treatment items", []), ("twelve items", base["last"]["items"] * 12)):
        out.append({"n": name, "p": put(base, "last.items", i)})
    out.append({"n": "a sensor of no time", "p": put(base, "sensor.start", base["sensor"]["end"])})
    out.append({"n": "a sensor of a year", "p": put(base, "sensor.start", base["sensor"]["end"] - 365 * 86400)})
    for name, d in (("a word", "x"), ("a number", 7), ("nothing", None), ("a list", []), ("an empty one", {}),
                    ("a failed fetch", {"k": "fetch", "c": -104, "d": None}), ("a page of words", {"k": "fetch", "c": 200, "d": "<html>"}),
                    ("a push without its count", {"k": "push", "d": base})):
        out.append({"n": "handed over: " + name, "d": d})
    # the watch's own values: every kind of field (AuraFields.spec's formats), each with what a watch may answer
    keys = re.findall(r'"(\w+)"', re.search(r"function OPTIONS_0.*?\[(.*?)\]", open(os.path.join(
        gt.APP, "source", "SettingsSpec.mc"), encoding="utf-8").read(), re.S).group(1))
    spots = ("topField", "topField2", "field1", "field2")
    for fields in (("steps", "bodyBattery", "temperature", "sunrise"), ("altitude", "runWeek", "pressure", "recovery"),
                   ("race5k", "pace5k", "events", "training"), ("date", "weekday", "tz2", "battery")):
        for v in (None, "", "abc", "10.2K", 0, -1, 7.25, 1e12):
            out.append({"n": "%s say %s" % (", ".join(fields), json.dumps(v)), "p": base, "c": v,
                        "s": {s: keys.index(f) for s, f in zip(spots, fields)}})
    wf = {"topField": keys.index("weather"), "topField2": keys.index("highLow"), "field1": keys.index("forecast1"),
          "field2": keys.index("forecast3")}
    for name, w, f in (("none", None, None), ("no days", [21, 1], []), ("no temperatures", [None, None], [[None, None, None]] * 4),
                       ("no low", [21.5, 99], [[21, None, 3]] * 4), ("no high", [21, -1], [[None, 9, 3]] * 4),
                       ("a usual day", [21, 1], [[21, 9, 3]] * 4)):
        out.append({"n": "weather: " + name, "p": base, "w": w, "f": f, "s": wf})
    out.append({"n": "settings no list has", "p": base, "s": {"dial": 99, "halo": -1, "topField": 999, "field1": -7, "tz2": 500}})
    out.append({"n": "always-on", "p": base, "x": "aod"})
    out.append({"n": "a draw after always-on", "p": base})
    out.append({"n": "the pool gives no pictures", "p": base, "x": "gone"})
    out.append({"n": "a draw after that", "p": base})
    out.append({"n": "no graphics memory", "p": put(base, "g.v", 240), "x": "full"})
    out.append({"n": "a draw after that one", "p": put(base, "g.v", 240)})
    out.append({"n": "storage full", "p": put(base, "g.v", 130), "x": "store"})
    out.append({"n": "a usual reading after all that", "p": put(base, "g.v", 118)})
    return out


STUB = """import Toybox.Application;
import Toybox.Graphics;
import Toybox.Lang;
import Toybox.System;
import Toybox.Time;
import Toybox.Timer;
import Toybox.WatchUi;

// face_odd.py's cases (never in the face)
class OddDay {
    var temperature;
    var highTemperature;
    var lowTemperature;
    var condition;
    function initialize(hi, lo, c) {
        temperature = hi;
        highTemperature = hi;
        lowTemperature = lo;
        condition = c;
    }
}

// the watch's complications are not a watch-app's to ask (as source-cases/AuraCompStub.mc)
module AuraComp {
    function sync(types as Array) as Void {}
}

(:background)
class AuraOddApp extends AuraApp {
    function initialize() {
        AuraApp.initialize();
    }

    function getInitialView() as [WatchUi.Views] or [WatchUi.Views, WatchUi.InputDelegates] {
        return [new AuraOddView()];
    }
}

class AuraOddView extends AuraView {
    function initialize() {
        AuraView.initialize();
        new Timer.Timer().start(method(:tick), 60, true);
    }

    function onUpdate(dc as Graphics.Dc) as Void {
        if (AuraOdd.start()) {
            if (AuraOdd.on("store")) {
                AuraView.onUpdate(dc); // a report that finds no room may cost one frame, never the next ones too
            }
            AuraOdd.plain = false;
            AuraView.onUpdate(dc);
            AuraOdd.finish();
        }
    }
}

module AuraOdd {
    var k = null; // the case drawn now
    var at as Number = 0;
    var plain as Boolean = false; // the draw showed the plain frame
    const NEXT = "odd%(run)d"; // where the next case waits; this run's own (the simulator keeps an app's storage)

    // the cases' times moved to the watch's now
    function moved(x, by as Number) {
        if (x instanceof Number) {
            return x > 1500000000 ? x + by : x;
        }
        if (x instanceof Array) {
            for (var i = 0; i < x.size(); i++) {
                x[i] = moved(x[i], by);
            }
        } else if (x instanceof Dictionary) {
            var ks = x.keys();
            for (var i = 0; i < ks.size(); i++) {
                x[ks[i]] = moved(x[ks[i]], by);
            }
        }
        return x;
    }

    // the next case, ready to draw; false when all are drawn
    function start() as Boolean {
        var n = Application.Storage.getValue(NEXT);
        at = n instanceof Number ? n : 0;
        k = null;
        if (at >= %(count)d) {
            System.println("DONE");
            return false;
        }
        Application.Storage.setValue(NEXT, at + 1);
        System.println("ODD|" + at);
        k = moved(WatchUi.loadResource(id(at)), Time.now().value() - %(now)d) as Dictionary;
        var s = {"dial" => 0, "halo" => 0, "topField" => 2, "topField2" => 45, "field1" => 0, "field2" => 1, "tz2" => 26};
        var o = k["s"];
        var ks = s.keys();
        for (var i = 0; i < ks.size(); i++) {
            var v = o != null ? o[ks[i]] : null;
            Application.Properties.setValue(ks[i] as String, v != null ? v : s[ks[i]]);
        }
        AuraWatch.changed();
        AuraWatch.lowPower = "aod".equals(k["x"]);
        if (!"store".equals(k["x"])) {
            Link.reset();
        }
        AuraData._cache = null;
        var d = k.hasKey("d") ? k["d"] : {"k" => "fetch", "c" => 200, "d" => k["p"]};
        if (d instanceof Dictionary) {
            d["id"] = "odd" + at;
        }
        if (d != null) {
            Application.Storage.setValue(LinkBackground.HANDOFF, d);
        }
        // as after a restart: the stored payload is read again, too
        try {
            Link.pickUp(1);
        } catch (e) {
            // a full storage: the draw meets it again, as on the watch
        }
        Link.unload();
        Link._pickedAt = 0;
        return true;
    }

    function finish() as Void {
        System.println((plain ? "PLAIN|" : "DREW|") + at);
        k = null;
    }

    function on(x as String) as Boolean {
        return k != null && x.equals(k["x"]);
    }

    function comp(type) {
        return k == null ? null : k["c"];
    }

    function weather() {
        var w = k == null ? null : k["w"];
        return w == null ? null : new OddDay(w[0], null, w[1]);
    }

    function days() {
        var f = k == null ? null : k["f"];
        if (f == null) {
            return null;
        }
        var out = [];
        for (var i = 0; i < f.size(); i++) {
            out.add(new OddDay(f[i][0], f[i][1], f[i][2]));
        }
        return out;
    }

    // a reference's bitmap, as the pool answers: gone (null), or no memory for it (it throws)
    function bitmap(ref) {
        if (on("full")) {
            throw new Lang.InvalidValueException("no graphics memory");
        }
        return on("gone") ? null : ref.get();
    }

    function store(key, value) as Void {
        if (on("store")) {
            throw new Lang.InvalidValueException("storage full");
        }
        Application.Storage.setValue(key, value);
    }

    function id(i as Number) as ResourceId {
        return [%(ids)s][i];
    }
}
"""


def instrument(src, link):
    """The stub's calls in copies of the face's source and the shared link's; each anchor must be there (a face that
    changed shape fails here, so this file follows it)."""
    def edit(path, pairs):
        t = open(path, encoding="utf-8").read()
        for old, new in pairs:
            if old not in t:
                raise SystemExit("face_odd: %s no longer has %r: update instrument()" % (os.path.basename(path), old.strip()))
            t = t.replace(old, new)
        open(path, "w", encoding="utf-8").write(t)

    edit(os.path.join(src, "AuraWatch.mc"), [("AuraComp.vals[type]", "AuraOdd.comp(type)"),
                                             ("Weather.getCurrentConditions()", "AuraOdd.weather()"),
                                             ("Weather.getDailyForecast()", "AuraOdd.days()")])
    edit(os.path.join(src, "AuraDraw.mc"), [("r.get()", "AuraOdd.bitmap(r)")])
    edit(os.path.join(src, "AuraPlain.mc"), [('AuraWatch.drew("p");', 'AuraWatch.drew("p"); AuraOdd.plain = true;')])
    edit(os.path.join(link, "Link.mc"), [("Application.Storage.setValue(", "AuraOdd.store(")])


def run(keep, only):
    todo = [c for c in cases() if only is None or only in c["n"]]
    work = keep or tempfile.mkdtemp(prefix="face-odd-")
    if keep:
        shutil.rmtree(work, ignore_errors=True)
        os.makedirs(work)
    try:
        src, prg, key = fm.copy_source(work)
        link = os.path.join(work, "link")
        shutil.copytree(os.path.join(gt.GARMIN, "shared", "link"), link)
        instrument(src, link)
        res = os.path.join(work, "res", "odd")
        os.makedirs(res)
        for i, c in enumerate(todo):
            json.dump({k: v for k, v in c.items() if k != "n"}, open(os.path.join(res, "odd%d.json" % i), "w"))
        open(os.path.join(res, "odd.xml"), "w").write("<resources>\n%s</resources>\n" % "".join(
            '    <jsonData id="odd%d" filename="odd%d.json"/>\n' % (i, i) for i in range(len(todo))))
        open(os.path.join(work, "probe", "AuraOdd.mc"), "w").write(STUB % {
            "count": len(todo), "run": int(time.time()), "now": NOW, "ids": ", ".join("Rez.JsonData.odd%d" % i for i in range(len(todo)))})
        jungle = fm.jungle(work, src, {"../shared/link": link}, os.path.join(work, "res"))
        manifest = open(os.path.join(gt.APP, "manifest-cases.xml"), encoding="utf-8").read()
        open(os.path.join(work, "manifest.xml"), "w", encoding="utf-8").write(manifest.replace("AuraCasesApp", "AuraOddApp"))
        rules = open(jungle).read()
        rules = re.sub(r"(?m)^project.manifest = .*$", "project.manifest = " + os.path.join(work, "manifest.xml"), rules)
        rules = re.sub(r"(?m)^(base.excludeAnnotations = .*)$", r"\1;complications", rules)
        open(jungle, "w").write(rules)
        cmd = [os.path.join(gt.sdk(), "bin", "monkeyc"), "-d", gt.DEVICE, "-f", jungle, "-o", prg, "-y", key, "-w", "-O", "2z", "-r"]
        b = subprocess.run(cmd, capture_output=True, text=True, env=gt.env())
        if b.returncode != 0 or not os.path.exists(prg):
            print(b.stdout[-4000:], b.stderr[-4000:])
            raise SystemExit("face_odd: the build failed")
        return simulate(todo, prg, work)
    finally:
        if not keep:
            shutil.rmtree(work, ignore_errors=True)


def simulate(todo, prg, work):
    """Runs the cases; a stopped face is started again and goes on with the next one (its place is in its storage)."""
    drew, plain, failed, idle, runs = set(), set(), {}, 0, 0
    while len(drew) + len(failed) < len(todo) and idle < 3:
        if not gt.simulator_running():
            gt.start_simulator()
        runs += 1
        log = os.path.join(work, "run%d.log" % runs)
        with open(log, "w") as f:
            proc = gt.play(prg, f)
            size, still = -1, time.time()
            while time.time() - still < 20:
                time.sleep(1)
                text = open(log, encoding="utf-8", errors="replace").read()
                if len(text) != size:
                    size, still = len(text), time.time()
                if "DONE" in text or "app crash" in text:
                    time.sleep(1)
                    break
            gt.end(proc)
        text = open(log, encoding="utf-8", errors="replace").read()
        before = len(drew) + len(failed)
        drew |= {int(l.split("|")[1]) for l in text.splitlines() if l.startswith(("DREW|", "PLAIN|"))}
        plain |= {int(l.split("|")[1]) for l in text.splitlines() if l.startswith("PLAIN|")}
        began = [int(l.split("|")[1]) for l in text.splitlines() if l.startswith("ODD|")]
        crashed = "app crash" in text  # a caught error prints its own "Error:", too
        if crashed and began and began[-1] not in drew:
            failed[began[-1]] = text[text.rindex("ODD|"):].split("\n", 1)[1]
        idle = 0 if len(drew) + len(failed) > before else idle + 1
        if idle:
            gt.stop_simulator()  # monkeydo lost it, as face_memory.py
    for i in sorted(failed):
        print("face_odd: STOPPED by \"%s\"\n    %s" % (todo[i]["n"], "\n    ".join(failed[i].strip().splitlines()[:8])))
    missing = [i for i in range(len(todo)) if i not in drew and i not in failed]
    if missing:
        print("face_odd: %d cases not drawn, the first \"%s\"" % (len(missing), todo[missing[0]]["n"]))
    # the plain frame is for a pool that gives nothing; data that always brings it would hide the face for good
    hidden = [i for i in sorted(plain) if todo[i].get("x") not in ("gone", "full")]
    for i in hidden:
        print("face_odd: the plain frame in the face's place by \"%s\"" % todo[i]["n"])
    print("face_odd: %d cases, %d drawn (%d of them plain), %d stopped the face" % (len(todo), len(drew), len(plain), len(failed)))
    return 1 if failed or missing or hidden else 0


def main(argv):
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("--keep", help="build and log here (kept)")
    ap.add_argument("--only", help="the cases whose name has this text")
    a = ap.parse_args(argv)
    return run(a.keep, a.only)


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
