# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""The faces' scenes (screens.py): each a payload as the phone would send it, made-up values, and what the watch is set to. The glucose curves, times and
treatments are those of the approved drawings, so that the two can be laid over each other."""
import calendar
import math
import sys

NOW = calendar.timegm((2026, 12, 26, 14, 35, 0))
NIGHT_NOW = calendar.timegm((2026, 12, 27, 2, 35, 0))
MIN, HOUR = 60, 3600

# minutes ago: mg/dL, joined by half a cosine
DAY = [(0, 112), (20, 108), (45, 118), (90, 152), (120, 176), (146, 193), (180, 160), (240, 104)]
CURVES = {
    "low": [(0, 62), (20, 79), (45, 106), (80, 146), (116, 188), (150, 166), (200, 118), (240, 104)],
    "high": [(0, 214), (15, 197), (40, 158), (70, 116), (110, 97), (150, 110), (240, 104)],
    "treated": [(0, 186), (15, 174), (40, 140), (70, 112), (110, 99), (150, 110), (240, 104)],
    "very-low": [(0, 48), (20, 68), (45, 98), (80, 142), (120, 170), (200, 118), (240, 104)],
    "extreme": [(0, 400), (30, 372), (70, 300), (120, 226), (180, 160), (240, 104)],
    "meal": [(0, 131), (20, 116), (45, 103), (90, 96), (150, 118), (240, 104)],
    "very-high": [(0, 265), (20, 238), (45, 190), (80, 136), (120, 104), (240, 104)],
    "falling": [(0, 118), (10, 146), (25, 186), (45, 206), (70, 198), (110, 150), (150, 112), (240, 104)],
    "rising": [(0, 148), (10, 118), (25, 90), (45, 80), (80, 88), (130, 112), (240, 104)],
}
RAPID, LONG, CARBS = "rapid", "long", "carbs"
AFTER_LUNCH = [(125, RAPID, 4.5), (138, CARBS, 45)]
BEFORE = [(112, RAPID, 4.5), (138, CARBS, 45)]
LONG_AGO = [(155, RAPID, 4.5), (150, CARBS, 45)]


def curve(points, minute):
    for (m0, v0), (m1, v1) in zip(points, points[1:]):
        if minute <= m1:
            return int(v0 + (v1 - v0) * (1 - math.cos(math.pi * (minute - m0) / (m1 - m0))) / 2)
    return points[-1][1]


def packed_history(values):
    """hist (contracts/watchface/payload/README.md): [values] oldest first, None = no reading there"""
    sign = lambda i: chr(35 + i + (1 if 35 + i >= 92 else 0))
    out, last = "", None
    for v in values:
        if v is None:
            out += sign(89)
        elif last is None or abs(v - last) > 44:
            out, last = out + sign(90) + sign(v // 91) + sign(v % 91), v
        else:
            out, last = out + sign(v - last + 44), v
    return out


class Scene:
    """name; v, deg (up is positive), age (minutes), fast: the newest reading, v None = there is none; kind: its curve in CURVES"""

    def __init__(self, name, v=112, deg=10, age=0, fast=False, kind=None, night=False, mmol=False, es=False, twelve=False, rings=(), st=None, pump=None,
                 sensor=None, treatments=AFTER_LUNCH, gap=(), slots=36, version=None, payload=True, event=False, ms=1000, before=None):
        self.name, self.night, self.es, self.twelve, self.version, self.event, self.ms, self.before = name, night, es, twelve, version, event, ms, before
        self.now = now = NIGHT_NOW if night else NOW
        self.has_payload = payload
        points = CURVES.get(kind, DAY)
        reading = None
        if v is not None:
            at = now - age * MIN
            reading = {"t": at, "v": v, "rate": None if deg is None else 0.0, "band": None if deg is None else (3 if deg > 0 else -3) if fast else 0,
                       "deg": None if deg is None else float(-deg), "old": at + 301}
        history = [None if 5 * k in gap or k > slots else curve(points, age + 5 * k) for k in range(36, 0, -1)] if v is not None and slots else []
        tx = [t for t in sorted(treatments, key=lambda t: (-t[0], t[1] != CARBS)) if t[0] < 180]
        last = None
        if treatments:
            newest = min(t[0] for t in treatments if t[1] != LONG)
            last = {"t": now - newest * MIN, "until": -1, "next": None,
                    "items": [{"k": k, "a": float(a), "t": now - m * MIN, "m": -1} for m, k, a in sorted(treatments, key=lambda t: (t[1] != RAPID, t[0]))
                              if k != LONG and m - newest < 5]}
        self.payload = {
            "v": 7, "p": "face", "sent": now, "unit": "mmol" if mmol else "mgdl", "bands": [55, 70, 140, 180, 250, 300], "g": reading,
            "hist": packed_history(history), "st": st and dict(st, **({"until": now + st["until"]} if st.get("until", -1) >= 0 else {})), "last": last,
            "pump": pump and dict(pump, t=now + pump["t"], old=now + pump["old"], lost=now + pump["lost"]),
            "sensor": {k: x if k == "s" else now + x for k, x in (sensor or {"s": "active", "start": -5 * 86400, "end": 5 * 86400}).items()}, "tir": None}
        self.also = {"ring": [{"k": k, "side": side(k), "relaxed": False, "less": False} for k in rings],
                     "tx": {"t": [now - t[0] * MIN for t in tx], "k": [t[1] for t in tx], "a": [float(t[2]) for t in tx], "i": []}}

    def bytes(self, gen, m):
        b = bytearray(gen.pack(m, self.payload, self.also))
        if self.version is not None:  # another version: the head alone, whatever follows
            b[0] = self.version
        return bytes(b)


def side(kind):
    return "none" if kind == "no_data" else "low" if kind in ("very_low", "low", "falling_fast") else "high"


ALL_MUTED = {"k": "muted", "until": 25 * MIN}
TAKEN = {"k": "taken", "side": "high", "until": 50 * MIN}
WARMING = {"s": "warmup", "start": -25 * MIN, "ready": 35 * MIN, "hold": 65 * MIN}
ENDED = {"s": "active", "start": -10 * 86400, "end": -90 * MIN}
PUMP = {"t": -MIN, "old": 14 * MIN, "lost": 60 * MIN, "iob": 2.4, "m": {"k": "paused", "w": "Paused", "until": -1}}
PUMP_OLD = {"t": -22 * MIN, "old": -7 * MIN, "lost": 38 * MIN, "iob": 2.4, "m": None}
LOW = dict(v=62, deg=-38, kind="low", treatments=BEFORE)
VERY_LOW = dict(v=48, deg=-66, kind="very-low", treatments=BEFORE)
HIGH = dict(v=214, deg=34, kind="high", treatments=LONG_AGO)
VERY_HIGH = dict(v=265, deg=40, kind="very-high")
EXTREME = dict(v=400, deg=20, kind="extreme")
TREATED = dict(v=186, deg=16, kind="treated", treatments=[(10, RAPID, 4.5)], st=TAKEN)
OLD = dict(age=12)
NONE = dict(v=152, age=90)
FALLING = dict(v=118, deg=-74, kind="falling", fast=True)
RISING = dict(v=148, deg=72, kind="rising", fast=True)
LO = dict(v=39, deg=None, kind="very-low", treatments=BEFORE)
HI = dict(v=401, deg=None, kind="extreme")


def faces():
    """the names of the approved pictures where there is one"""
    out = [Scene("waiting", payload=False), Scene("waiting-es", payload=False, es=True)]
    for name, x in (("in", {}), ("low", LOW), ("high", HIGH), ("verylow", VERY_LOW), ("veryhigh", VERY_HIGH), ("treated", TREATED), ("old", OLD), ("none", NONE)):
        out += [Scene(name, **x), Scene(name + "-night", night=True, **x)]
    out += [
        Scene("xh", **EXTREME), Scene("lowring", rings=["low"], **LOW), Scene("verylowring", rings=["very_low"], **VERY_LOW),
        Scene("highring", rings=["high"], **HIGH), Scene("lowring-night", rings=["low"], night=True, **LOW),
        Scene("fall", rings=["falling_fast"], **FALLING), Scene("rise", rings=["rising_fast"], **RISING),
        Scene("late", v=128, deg=-4, age=3), Scene("latelow", age=3, **LOW), Scene("lo", **LO), Scene("hi", **HI),
        Scene("allmuted", st=ALL_MUTED), Scene("allmuted-low", st=ALL_MUTED, **LOW), Scene("xh-muted-es", mmol=True, es=True, st=ALL_MUTED, **EXTREME),
        Scene("warm", v=None, sensor=WARMING), Scene("warm-es", v=None, sensor=WARMING, es=True), Scene("ended", sensor=ENDED, **NONE),
        Scene("pump", pump=PUMP), Scene("pumpold", pump=PUMP_OLD), Scene("meal", v=131, deg=24, kind="meal", treatments=[(35, RAPID, 4.5), (35, CARBS, 45)]),
        Scene("mmol", mmol=True, es=True, **EXTREME), Scene("mmol-in", mmol=True), Scene("verylow-es", es=True, **VERY_LOW), Scene("ver", version=0),
        # what the drawings hadn't
        Scene("ver-face", version=2), Scene("ver-none", version=0, age=30), Scene("setup", v=None, sensor={"s": "none"}, treatments=[]),
        Scene("setup-es", v=None, sensor={"s": "none"}, treatments=[], es=True), Scene("ended-es", sensor=ENDED, es=True, **NONE),
        Scene("ended-unknown", sensor={"s": "ended"}, **NONE), Scene("none-day", v=104, age=14 * 60, slots=0), Scene("twelve", twelve=True),
        Scene("twelve-none-es", twelve=True, es=True, v=104, age=95), Scene("gap", gap=(35, 40, 45, 90)), Scene("first", slots=0, deg=None),
        Scene("fallring-night", rings=["falling_fast"], night=True, **FALLING), Scene("xh-late-muted-ring-es", mmol=True, es=True, age=4, st=ALL_MUTED,
                                                                                      rings=["extremely_high"], **EXTREME),
        Scene("old-nodata", v=112, age=17, rings=["no_data"]), Scene("back", v=74, deg=12, kind="low", rings=["low"], treatments=BEFORE),
        # as many treatments as the list holds
        Scene("full", treatments=[(m, (RAPID, CARBS)[m % 2], 12.5) for m in range(4, 175, 3)][:64]),
        Scene("long", treatments=[(60, LONG, 14), (125, RAPID, 12.5)]), Scene("highs-muted-es", es=True, st=dict(TAKEN, until=125 * MIN)),
        # the longest lines, where the Time Round has the least room
        Scene("xh-ring", mmol=True, rings=["extremely_high"], **EXTREME), Scene("fall-es", mmol=True, es=True, rings=["falling_fast"], **FALLING),
        Scene("ver-face-es", mmol=True, es=True, version=2),
    ]
    # a new reading moves in: the one before, then so many ms of the way
    before = dict(v=197, deg=-10, kind="high", treatments=LONG_AGO, age=5)
    out += [Scene("moves-%d" % ms, ms=ms, before=Scene("before", **before), **HIGH) for ms in (0, 60, 140, 240, 340)]
    out += [Scene("peek-" + name, event=True, **x) for name, x in (("in", {}), ("low", LOW), ("high", HIGH), ("verylow", VERY_LOW), ("treated", TREATED), ("xh", EXTREME),
                                                                   ("fall", FALLING), ("none", NONE), ("old", OLD))]
    return out


SCENES = {"hills": faces, "tilt": faces}

if __name__ == "__main__":
    sys.exit("run screens.py")
