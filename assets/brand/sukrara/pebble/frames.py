#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""The made-up day (day.py) on a watch, picture by picture, drawn by the watch's own software in its silent emulator: the whole day on
a face; in the app a look around, a dose logged, a low answered with carbs, the night; on the first Pebble its one page.

    apps/pebble/build.sh app|hills|tilt --screens
    ~/.local/share/uv/tools/pebble-tool/bin/python assets/brand/sukrara/pebble/frames.py app|hills|tilt <watch>[,<watch>…] <folder>

The pictures go where the approved screens are (apps/pebble/test/screens/screens.py, whose runner this is, with other scenes):
<folder>/<app>/<watch>/<name>.png. A picture that is there stays, so a run that broke off goes on; after a change of the app or of the
day, begin with an empty folder. One emulator at a time, 2 to 3 minutes for a watch and an app. One that hangs while it starts (nothing in log.txt):
end it, and move ~/Library/Application Support/Pebble SDK/<version>/<watch>/qemu_spi_flash.bin away, the tool makes a new one."""
import calendar
import os
import subprocess
import sys
import time

HERE = os.path.dirname(os.path.abspath(__file__))
PEBBLE = os.path.join(HERE, "../../../../apps/pebble")
sys.path[:0] = [HERE, os.path.join(PEBBLE, "test/screens")]
import scenes  # noqa: E402
import screens  # noqa: E402
from day import TREATMENTS, glucose, minutes, quiet  # noqa: E402
from scenes import CARBS, EXTREME, HIGH, LONG, LOW, MIN, OLD, RAPID, VERY_HIGH, VERY_LOW, App, Scene, Step, packed_history  # noqa: E402

MIDNIGHT = calendar.timegm((2026, 12, 26, 0, 0, 0))
USUAL = {"rapid": {"last": 2.5, "usual": [2.0, 5.0], "q": {"side": "high", "min": 60}}, "long": {"last": 14.0, "usual": [14.0], "q": None},
         "carbs": {"last": 15.0, "usual": [15.0, 45.0], "q": {"side": "low", "min": 15}}}


def spread():
    """the day's time in each range, per mille, from very low up"""
    v = [glucose(m) for m in range(1440)]
    edges = (0, 54.5, 69.5, 140.5, 180.5, 250.5, 999)
    return [round(1000 * sum(a <= x < b for x in v) / 1440) for a, b in zip(edges, edges[1:])]


# days: the time in each range, average, GMI, variability
REPORTS = {1: (spread(), 134, 6.5, 33.0), 7: ([4, 26, 520, 290, 135, 25], 131, 6.4, 29.0), 14: ([5, 35, 480, 300, 150, 30], 136, 6.6, 31.0),
           30: ([6, 39, 465, 305, 152, 33], 138, 6.6, 32.0)}


class At(Scene):
    """a face at this minute of the day"""

    def __init__(self, minute, name=None, night=None, **x):
        super().__init__(name or "day-%04d" % minute, night=quiet(minute) if night is None else night, **x)
        self.now = now = MIDNIGHT + minute * MIN
        rate = (glucose(minute) - glucose(minute - 12)) / 12
        deg = max(-90, min(90, 30 * rate))  # contracts/trend/bands.json, "angles"
        band = max(-3, min(3, int(abs(rate)) * (1 if rate > 0 else -1)))
        given = [(minute - t - day, k, a) for day in (0, -1440) for t, k, a in TREATMENTS if minute >= t + day]
        newest = min(t[0] for t in given)
        shown = sorted((t for t in given if t[0] < 180), key=lambda t: (-t[0], t[1] != CARBS))
        self.payload.update(
            sent=now, g={"t": now, "v": round(glucose(minute)), "rate": rate, "band": band, "deg": -deg, "old": now + 301},
            hist=packed_history([round(glucose(minute - 5 * k)) for k in range(36, 0, -1)]),
            last={"t": now - newest * MIN, "until": -1, "next": None,
                  "items": [{"k": k, "a": float(a), "t": now - m * MIN, "m": -1} for m, k, a in sorted(given, key=lambda t: (t[1] != RAPID, t[0])) if m - newest < 15]},
            sensor={"s": "active", "start": now - 5 * 86400, "end": now + 5 * 86400})
        self.also["tx"] = {"t": [now - m * MIN for m, _, _ in shown], "k": [k for _, k, _ in shown], "a": [float(a) for _, _, a in shown], "i": []}


class AppAt(App):
    """the app at this minute of the day, after these steps; [logged]: treatments from now on, beside the day's"""

    def __init__(self, name, minute, *steps, rings=(), logged=(), st=None, night=None, **x):
        night = quiet(minute) if night is None else night
        super().__init__(name, *steps, night=night, rings=rings, st=st, **x)
        face, p = At(minute, night=night), self.payload
        self.now = now = face.now
        slots = [5 * k if k <= 144 else 5 * (144 + 2 * (k - 144)) for k in range(216, 0, -1)]
        ago = [((minute - t) % 1440, k, a) for t, k, a in TREATMENTS if (t, k, a) not in logged]
        ago += [(0, k, a) for _, k, a in logged] + [((minute - 23 * 60) % 1440, LONG, 14)]
        ago.sort(reverse=True)
        newest = min(m for m, k, _ in ago if k != LONG)
        p.update(sent=now, g=face.payload["g"], hist=packed_history([round(glucose(minute - m)) for m in slots]), sensor=face.payload["sensor"], unit="mgdl",
                 last={"t": now - newest * MIN, "until": -1, "next": None, "items": [{"k": k, "a": float(a), "t": now - m * MIN, "m": -1} for m, k, a in ago if m == newest]},
                 tx={"t": [now - m * MIN for m, _, _ in ago], "k": [k for _, k, _ in ago], "a": [float(a) for _, _, a in ago], "i": []})
        p["st"] = st and dict(st, until=now + st["until"])
        p["log"] = dict(USUAL, order=[CARBS, RAPID, LONG] if p["g"]["v"] < 70 else [RAPID, LONG, CARBS])
        p["ranges"] = [{"w": d * 86400, "pct": round((REPORTS[d][0][2] + REPORTS[d][0][3]) / 10), "b": REPORTS[d][0]} for d in (1, 7)]
        p["rep"] = [{"d": d, "cov": 980, "b": b, "avg": avg, "gmi": gmi, "cv": cv, "ok": 255} for d, (b, avg, gmi, cv) in REPORTS.items()]


def logs(name, minute, keys, opened=0, **x):
    """from a screen to an amount, held until it is logged: [keys] lead there, [opened] ms after the payload"""
    held = [Step(opened, keys + "h")]
    out = [AppAt("%s-hold-%03d" % (name, t), minute, *held, Step(opened + 125 + t * 675 // 100), **x) for t in range(4, 100, 8)]
    gone = held + [Step(opened + 900)]
    out += [AppAt("%s-sending-%d" % (name, i), minute, *gone, Step(opened + 900 + 300 * i), **x) for i in (1, 2)]
    said = gone + [Step(opened + 1000, said=scenes.STORED)]
    return out + [AppAt("%s-logged-%d" % (name, i), minute, *said, Step(opened + 1200 + 1000 * i), **x) for i in range(4)]


def face():
    """and the banners' moments (banners.py) in Spanish"""
    return [At(m) for m in minutes()] + [At(m, "es-day-%04d" % m, es=True) for m in (615, 1290)]


def app():
    # a look around, in the afternoon
    out = [AppAt("look-" + name, 16 * 60 + 25, *([Step(0, keys)] if keys else [])) for name, keys in (
        ("now", ""), ("graph-3", "D"), ("graph-6", "DS"), ("graph-12", "DSS"), ("graph-24", "DSSS"), ("range-7", "DD"), ("range-14", "DDS"),
        ("range-30", "DDSS"), ("avg-30", "DDSSD"))]
    # a high after dinner: from Now to a dose, held, logged, and the phone's next message
    at, high = 22 * 60, dict(night=False)
    out += [AppAt("es-log-now", at - 1, es=True, **high), AppAt("log-now", at - 1, **high), AppAt("log-list", at - 1, Step(0, "S"), **high), AppAt("log-amount-0", at - 1, Step(0, "SS"), **high),
            AppAt("log-amount-1", at - 1, Step(0, "SSU"), **high)] + logs("log", at - 1, "SSU", **high)
    out.append(AppAt("log-after", at, logged=[(1320, RAPID, 2.5)], st={"k": "taken", "side": "high", "until": 60 * MIN}, **high))
    # a low while out: the alert, carbs from its first button, held, logged
    at, low = 18 * 60 + 13, dict(rings=["low"], night=False)
    out += [AppAt("low-before", at - 9, night=False), AppAt("low-flash", at - 1, announce=(["low"], 1), **low),
            AppAt("low-alert", at - 1, Step(1100), announce=(["low"], 1), **low), AppAt("low-amount", at - 1, Step(1100, "U"), **low)]
    out += logs("low", at - 1, "U", 1100, **low) + [AppAt("low-after", at + 57, night=False)]
    at = 23 * 60 + 20
    out += [AppAt("night-" + name, at, *([Step(0, keys)] if keys else [])) for name, keys in (("now", ""), ("graph-12", "DSS"), ("range", "DD"), ("list", "S"), ("amount", "SS"))]
    # the plugin's banner takes its pieces from these
    return out + [AppAt("breakfast-now", 8 * 60 + 25), AppAt("breakfast-graph", 8 * 60 + 25, Step(0, "D"))]


def one_page():
    """the first Pebble's app, all it has: the day on its page, the hours that Up and Down choose, the ranges, an alert, the night"""
    out = [At(m) for m in minutes()] + [At(1319, "log-now", night=False)]
    for hours, keys in ((3, ""), (2, "D"), (1, "DD")):
        s = At(940, "hours-0940-%d" % hours)
        s.steps = [Step(0, keys)] if keys else []
        out.append(s)
    out += [Scene("range-" + n, **x) for n, x in (("in", {}), ("high", HIGH), ("veryhigh", VERY_HIGH), ("xh", EXTREME), ("low", LOW), ("verylow", VERY_LOW), ("old", OLD))]
    return out + [At(18 * 60 + 4, "low-before"), At(18 * 60 + 12, "low-alert", rings=["low"]), At(19 * 60 + 10, "low-over"), At(23 * 60 + 20, "night-now")]


def presses(watch, parts, send):
    """the test's build has no buttons of its own on the first Pebble: the emulator's are pressed"""
    from libpebble2.communication.transports.qemu.protocol import QemuButton
    from pebble_tool.commands.emucontrol import send_data_to_qemu
    for k in parts.pop(screens.KEYS, b"").decode():
        send_data_to_qemu(watch.pb.transport, QemuButton(state={"U": QemuButton.Button.Up, "D": QemuButton.Button.Down}[k]))
        time.sleep(.12)
        send_data_to_qemu(watch.pb.transport, QemuButton(state=0))
        time.sleep(.3)
    return send(watch, parts)


def draw(name, watch, folder):
    one = name == "app" and watch == "aplite"
    made = one_page() if one else app() if name == "app" else face()
    left = [s.name for s in made if not os.path.exists(os.path.join(folder, s.name + ".png"))]
    if not left:
        print("%s %s: all %d pictures are there" % (name, watch, len(made)))
        return
    screens.SCENES = {name: lambda _: made}
    if one:
        send = screens.Watch.send
        screens.Watch.send = lambda self, parts: presses(self, parts, send)
    elif name == "app":  # the phone's answer must not come before the frame that logs the dose: a moment between the steps
        drawn = screens.Watch.drawn
        screens.Watch.drawn = lambda self, n: drawn(self, n) and not time.sleep(.3)
    prints, wrong = screens.run(name, watch, folder, left)
    print("%s %s: %d pictures%s" % (name, watch, len(prints), "".join("\n  FAIL " + w for w in wrong)), flush=True)
    os._exit(1 if wrong else 0)  # the connection's threads don't end by themselves


def main():
    one = sys.argv[1:2] == ["--one"]
    args = sys.argv[2 if one else 1:]
    if len(args) != 3 or args[0] not in screens.SCENES:
        sys.exit(__doc__)
    if one:
        return draw(*args)
    name, watches, folder = args
    if subprocess.run(["pgrep", "-x", "qemu-pebble"], capture_output=True).returncode == 0:
        sys.exit("frames.py: another Pebble emulator is running: wait until it has ended")
    failed = []
    for watch in watches.split(","):
        env = dict(screens.own(), PEBBLE_QEMU_PATH=os.path.join(PEBBLE, "tools/qemu-quiet.sh"), PYTHONUNBUFFERED="1")
        try:
            at = os.path.abspath(os.path.join(folder, name, watch))
            if subprocess.run([sys.executable, os.path.abspath(__file__), "--one", name, watch, at], env=env, timeout=2400).returncode:
                failed.append(watch)
        finally:
            screens.gone(env["TMPDIR"])
    if failed:
        sys.exit("not complete: " + ", ".join(failed))


if __name__ == "__main__":
    main()
