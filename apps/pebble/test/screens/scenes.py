# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""The faces' and the app's scenes (screens.py): each a payload as the phone would send it, made-up values, and what the watch is set to. The glucose curves, times and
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


# ---- the app: a payload, then what the person and the phone do ----

LONGER = [(300, 88), (360, 96), (420, 72), (450, 61), (480, 78), (560, 120), (640, 141), (720, 128), (800, 116), (900, 109), (1000, 122), (1100, 205),
          (1180, 228), (1260, 160), (1500, 118)]
THE_DAY = [(446, CARBS, 15), (640, RAPID, 5), (648, CARBS, 40), (880, LONG, 14), (1085, RAPID, 6), (1120, CARBS, 60)]
KINDS = ["very_low", "low", "high", "very_high", "extremely_high", "falling_fast", "rising_fast", "no_data"]  # as gen/sk_payload.h counts them
GONE = dict(v=152, age=90)  # what the curve had then
STORED, PEN, OFF, DONE, BAD = 10, 9, 8, 14, 16  # what the phone answers (gen/sk_contract.h)
HELD = 900  # ms: a hold that has logged
USUAL = {"rapid": {"last": 4.5, "usual": [4.5, 6.0], "q": {"side": "high", "min": 60}}, "long": {"last": 14.0, "usual": [14.0], "q": None},
         "carbs": {"last": 45.0, "usual": [45.0, 60.0], "q": {"side": "low", "min": 15}}}


class Step:
    """[ms] after the payload: the buttons [keys] (screens.c), the phone's answer [said], or another payload, that of the scene [then];
    far = the phone is out of reach"""

    def __init__(self, ms, keys="", said=None, far=False, then=None):
        self.ms, self.keys, self.said, self.far, self.then = ms, keys, said, far, then
        if then:
            then.payload["sent"] += 1  # the newer one


class App(Scene):
    """steps: Step…; far = out of reach from the start; announce = (kinds, how) as the phone rings; one = the first Pebble's page"""

    def __init__(self, name, *steps, far=False, announce=None, log=True, relaxed=False, less=True, goals=255, again=False, jagged=False, large=False, **x):
        super().__init__(name, **x)
        self.steps, self.far, self.announce, self.again, self.large = steps, far, announce, again, large
        now, p = self.now, self.payload
        if p["g"] and x.get("deg", 10) is not None:  # as a phone sends it for that angle
            deg = x.get("deg", 10)
            p["g"]["band"] = (3 if x.get("fast") else 2 if abs(deg) > 50 else 1 if abs(deg) > 12 else 0) * (1 if deg > 0 else -1)
        kind = CURVES.get(x.get("kind"), DAY)
        # 5 minutes each for 12 h, then every 10
        slots = [5 * k if k <= 144 else 5 * (144 + 2 * (k - 144)) for k in range(216, 0, -1)]
        points = [q for q in kind if q[0] < 240] + [(240, 104)] + LONGER
        history = packed_history([curve(points, m + x.get("age", 0)) + (50 if jagged and i % 2 else 0) for i, m in enumerate(slots)]) if p["g"] and x.get("slots", 1) else ""
        given = x.get("treatments", AFTER_LUNCH)
        day = sorted(list(given) + (THE_DAY if len(given) < 20 else []), reverse=True)
        low = x.get("v") is not None and x["v"] < 70
        self.payload = {
            "v": 7, "p": "app", "sent": now, "unit": p["unit"], "bands": p["bands"], "g": p["g"], "hist": history, "st": p["st"],
            "ring": [{"k": k, "side": side(k), "relaxed": relaxed, "less": less and k != "no_data"} for k in x.get("rings", ())],
            "last": p["last"], "pump": p["pump"], "sensor": p["sensor"],
            "tx": {"t": [now - m * MIN for m, _, _ in day], "k": [k for _, k, _ in day], "a": [float(a) for _, _, a in day], "i": []},
            "ranges": [{"w": w, "pct": 78, "b": [5, 35, 480, 300, 150, 30]} for w in (86400, 604800)],
            "m": [], "else": None, "ro": [2, 3, 1, 0, 4, 5],
            "log": dict(USUAL, order=[CARBS, RAPID, LONG] if low else [RAPID, LONG, CARBS]) if log else None,
            "key": "a0" * 32, "w": "1", "ds": {"hours": 3, "marks": {k: ["point"] for k in (RAPID, LONG, CARBS, "note")}, "side": True, "crown": True},
            "rep": [{"d": d, "cov": 980, "b": [5, 35, 480, 300, 150, 30], "avg": 136, "gmi": 6.6, "cv": 27.0, "ok": goals} for d in (1, 7, 14, 30)],
            "repD": 7}
        self.also = {}


def logs(ms=0, keys="SS"):
    """from Now to a dose that has just gone: [keys] lead to the amount"""
    return [Step(ms, keys + "h"), Step(ms + HELD)]


def app():
    """the names of the approved pictures where there is one"""
    low, high = dict(rings=["low"], **LOW), dict(rings=["high"], **HIGH)
    muted_lows = {"k": "paused", "side": "low", "until": 25 * MIN}
    out = [App("now" + n, **x) for n, x in (
        ("", {}), ("-high", HIGH), ("-low", LOW), ("-verylow", VERY_LOW), ("-veryhigh", VERY_HIGH), ("-xh", EXTREME), ("-lo", LO), ("-hi", HI),
        ("-late", dict(v=128, deg=-4, age=3)), ("-latelow", dict(age=3, **LOW)), ("-fall", FALLING), ("-treated", TREATED), ("-old", dict(far=True, **OLD)),
        ("-none", GONE), ("-warm", dict(v=None, sensor=WARMING)), ("-ended", dict(sensor=ENDED, **GONE)), ("-allmuted", dict(st=ALL_MUTED)),
        ("-allmuted-low", dict(st=ALL_MUTED, **LOW)), ("-pump", dict(pump=PUMP)), ("-pumpold", dict(pump=PUMP_OLD)),
        ("-mmol-es", dict(mmol=True, es=True, **EXTREME)), ("-treated-es", dict(es=True, **TREATED)), ("-night", dict(night=True)),
        ("-low-night", dict(night=True, **LOW)), ("-verylow-night", dict(night=True, **VERY_LOW)), ("-veryhigh-night", dict(night=True, **VERY_HIGH)),
        ("-gap", dict(gap=(35, 40, 45), v=112)), ("-first", dict(slots=0, deg=None, treatments=[])))]
    out += [App("wait", payload=False), App("wait-es", payload=False, es=True), App("qr", Step(0, "S"), payload=False),
            App("setup", v=None, sensor={"s": "none"}, treatments=[]), App("setup-es", v=None, sensor={"s": "none"}, treatments=[], es=True),
            App("update-phone", version=0), App("update-app", version=2), App("update-es", version=0, es=True)]
    out += [App("now-waits", *logs(), Step(1000, "B"), far=True, **HIGH), App("now-waits-es", *logs(), Step(1000, "B"), far=True, es=True, **HIGH),
            App("now-waits-two", *logs(), Step(1000, "B"), *logs(1100, "SDSU"), Step(2100, "B"), far=True)]
    for hours, keys in ((3, "D"), (6, "DS"), (12, "DSS"), (24, "DSSS")):
        out.append(App("graph-%d" % hours, Step(0, keys), **HIGH))
    out += [App("graph-12-night", Step(0, "DSS"), night=True), App("graph-12-mmol-es", Step(0, "DSS"), mmol=True, es=True), App("graph-6-low", Step(0, "DS"), **LOW),
            App("graph-3-verylow", Step(0, "D"), **VERY_LOW), App("graph-12-old", Step(0, "DSS"), **OLD), App("graph-12-none", Step(0, "DSS"), **GONE),
            App("graph-12-xh-es", Step(0, "DSS"), mmol=True, es=True, **EXTREME), App("graph-12-twelve", Step(0, "DSS"), twelve=True)]
    out += [App("range", Step(0, "DD"), goals=247), App("range-night", Step(0, "DD"), night=True, goals=247),
            App("range-es", Step(0, "DD"), es=True, goals=247), App("avg", Step(0, "DDD")), App("avg-mmol-es", Step(0, "DDD"), mmol=True, es=True)]
    out += [App("list-%d" % i, Step(0, "S" + "D" * i)) for i in range(4)]
    out += [App("list-low", Step(0, "S"), **LOW), App("list-muted", Step(0, "SDDD"), st=ALL_MUTED), App("list-lowsmuted", Step(0, "SDDD"), st=muted_lows),
            App("list-waits", *logs(), Step(1000, "BS"), far=True, **HIGH), App("list-waits-es", *logs(), Step(1000, "BS"), far=True, es=True, **HIGH),
            App("list-off", Step(0, "S"), log=False), App("list-off-es", Step(0, "S"), log=False, es=True),
            App("list-less", Step(1100, "BSDDD"), relaxed=True, **low), App("list-less-es", Step(1100, "BSDDD"), relaxed=True, es=True, **low),
            App("list-es", Step(0, "S"), es=True), App("list-es-3", Step(0, "SDDD"), es=True), App("list-night", Step(0, "S"), night=True)]
    out += [App("amount-rapid", Step(0, "SS")), App("amount-long", Step(0, "SDS")), App("amount-carbs", Step(0, "SDDS")),
            App("amount-when", Step(0, "SSSDDD")), App("amount-twice", Step(0, "SS"), treatments=[(3, RAPID, 4.5)]), App("amount-es", Step(0, "SS"), es=True),
            App("amount-when-es", Step(0, "SSSDDD"), es=True), App("amount-carbs-es", Step(0, "SDDS"), es=True), App("amount-night", Step(0, "SS"), night=True),
            App("amount-most", Step(0, "SS" + "u" * 12)), App("amount-carbs-most", Step(0, "SDDS" + "u" * 11))]
    out += [App("hold-%d" % t, Step(0, "SSh"), Step(125 + t * 675 // 100)) for t in (12, 28, 46, 66, 84)]
    out += [App("hold-46-carbs", Step(0, "SDDSh"), Step(436)), App("hold-66-night", Step(0, "SSh"), Step(570), night=True),
            App("hold-let-go", Step(0, "SSh"), Step(570, "r"))]
    done = lambda ms=1000: Step(ms, said=DONE)
    out += [App("sending-%d" % i, *logs(), Step(HELD + 300 * i)) for i in (1, 2)]
    out += [App("logged-rapid", *logs(), Step(1000, said=STORED), Step(4000)), App("logged-carbs", *logs(0, "SDDS"), Step(1000, said=STORED), Step(4000)),
            App("logged-long", *logs(0, "SDS"), Step(1000, said=STORED), Step(4000)), App("logged-es", *logs(), Step(1000, said=STORED), Step(4000), es=True),
            App("undo-5", *logs(), Step(1000, said=STORED), Step(10500)), App("undone", *logs(), Step(1000, said=STORED), Step(2100, "S"), done(1300), Step(1600)),
            App("logged-over", *logs(), Step(1000, said=STORED), Step(11200))]
    out += [App("now-sent", *logs(), Step(1000, "B")), App("now-sent-es", *logs(), Step(1000, "B"), es=True), App("list-sent-es", *logs(), Step(1000, "BS"), es=True),
            App("queued-late-es", *logs(), Step(12000), es=True), App("queued-mute-late", Step(0, "SDDDSS"), Step(12000))]
    out += [App("queued", *logs(), far=True), App("queued-es", *logs(), far=True, es=True), App("queued-late", *logs(), Step(11000)),
            App("queued-undo", *logs(), Step(1000, said=STORED), Step(2100, "S", far=True)),
            App("queued-mute", Step(1100, "DS"), far=True, **low), App("queued-mute-es", Step(1100, "DS"), far=True, es=True, **low),
            App("lost", *logs(), Step(1000, said=OFF)), App("lost-es", *logs(), Step(1000, said=OFF), es=True),
            App("pen", *logs(), Step(1000, said=PEN)), App("pen-es", *logs(), Step(1000, said=PEN), es=True), App("pen-other", *logs(), Step(1000, said=PEN), Step(2100, "D")),
            App("pen-skipped", *logs(), Step(1000, said=PEN), Step(2100, "US")), App("pen-skipped-es", *logs(), Step(1000, said=PEN), Step(2100, "US"), es=True)]
    out += [App("mute", Step(0, "SDDDS")), App("mute-es", Step(0, "SDDDS"), es=True), App("mute-forever", Step(0, "SDDDSUUU")),
            App("mute-forever-es", Step(0, "SDDDSUUU"), es=True), App("mute-lows", Step(1100, "D"), **low), App("mute-lows-es", Step(1100, "D"), es=True, **low),
            App("mute-highs", Step(1100, "D"), **high), App("sending-mute", Step(1100, "DS"), Step(1400), **low), App("mute-lows-on", Step(1100, "DS"), done(1300), **low),
            App("mute-on", Step(0, "SDDDSS"), done(300)), App("mute-on-night", Step(0, "SDDDSS"), done(300), night=True),
            App("unmuted", Step(0, "SDDDSS"), done(300), Step(600), st=ALL_MUTED), App("unmuted-lows", Step(0, "SDDDSS"), done(300), Step(600), st=muted_lows)]
    out += [App("alert-low-flash", announce=(["low"], 1), **low), App("alert-low", Step(1100), announce=(["low"], 1), **low),
            App("alert-verylow", Step(1100), rings=["very_low"], announce=(["very_low"], 7), **VERY_LOW),
            App("alert-back", Step(1100), rings=["low"], v=78, deg=0, kind="low", treatments=BEFORE)]
    out += [App("alert-" + n, **x) for n, x in (
        ("high", high),
        ("veryhigh", dict(rings=["very_high"], **VERY_HIGH)), ("xh", dict(rings=["extremely_high"], **EXTREME)), ("fall", dict(rings=["falling_fast"], **FALLING)),
        ("rise", dict(rings=["rising_fast"], **RISING)), ("lo", dict(rings=["very_low"], **LO)), ("hi", dict(rings=["extremely_high"], **HI)),
        ("none", dict(rings=["no_data"], **GONE)), ("low-es", dict(es=True, **low)), ("fall-es", dict(rings=["falling_fast"], es=True, **FALLING)),
        ("verylow-es-mmol", dict(rings=["very_low"], es=True, mmol=True, **VERY_LOW)), ("xh-es-mmol", dict(rings=["extremely_high"], es=True, mmol=True, **EXTREME)),
        ("low-night", dict(night=True, **low)), ("fall-night", dict(rings=["falling_fast"], night=True, **FALLING)))]
    out += [App("alert-list", Step(1100, "S"), **low), App("alert-list-less", Step(1100, "S"), relaxed=True, **low), App("alert-list-high-es", Step(1100, "S"), es=True, **high),
            App("alert-over-amount", Step(0, "SS"), Step(1100, "U"), **low), App("less", Step(1100, "SS"), done(1200), Step(5200), **low),
            App("less-es", Step(1100, "SS"), done(1200), Step(5200), es=True, **low), App("usual", Step(1100, "SS"), done(1200), Step(1500), relaxed=True, **low)]
    # what waits, wasn't done or is on, wherever the person is
    nothing = dict(v=None, sensor={"s": "none"}, treatments=[])
    out += [App("list-alert", Step(1100, "BS"), **low), App("list-alert-es", Step(1100, "BS"), es=True, **low),
            App("mute-refused", Step(1100, "DS"), Step(1300, said=BAD), **low), App("mute-refused-es", Step(1100, "DS"), Step(1300, said=BAD), es=True, **low),
            App("less-waits", Step(1100, "SS"), far=True, **low), App("less-waits-es", Step(1100, "SS"), far=True, es=True, **low),
            App("list-less-waits-es", Step(1100, "SS"), Step(1200, "BS"), far=True, es=True, **low),
            App("less-refused-es", Step(1100, "SS"), Step(1300, said=BAD), es=True, **low),
            App("undo-unsure", *logs(), Step(11500), Step(12500, "S"), Step(23500)), App("undo-unsure-es", *logs(), Step(11500), Step(12500, "S"), Step(23500), es=True),
            App("setup-waits", *logs(), Step(1000, "B"), Step(1100, then=App("", **nothing)), far=True),
            App("setup-waits-es", *logs(), Step(1000, "B"), Step(1100, then=App("", es=True, **nothing)), far=True, es=True),
            App("update-waits", *logs(), Step(1000, "B"), Step(1100, then=App("", version=0)), far=True)]
    # the watch's texts set larger
    out += [App("list-0-large", Step(0, "S"), large=True), App("list-es-3-large", Step(0, "SDDD"), es=True, large=True), App("list-off-es-large", Step(0, "S"), log=False, es=True, large=True),
            App("amount-es-large", Step(0, "SS"), es=True, large=True), App("amount-when-es-large", Step(0, "SSSDDD"), es=True, large=True),
            App("logged-es-large", *logs(), Step(1000, said=STORED), Step(4000), es=True, large=True), App("queued-es-large", *logs(), far=True, es=True, large=True),
            App("pen-es-large", *logs(), Step(1000, said=PEN), es=True, large=True), App("mute-es-large", Step(0, "SDDDS"), es=True, large=True),
            App("mute-lows-large", Step(1100, "D"), large=True, **low), App("sending-large", *logs(), Step(1200), large=True)]
    # the most memory: a payload as long as they get, sixteen doses that wait, every font a screen can load, and an alert over the amount
    # with the same payload coming once more
    busy = [(m, (RAPID, CARBS)[m % 2], 12.5) for m in range(4, 1400, 22)][:64]
    full = [step for i in range(16) for step in (*logs(1000 * i, "SSh"[:2] if i == 0 else "S" + "D" * i + "S"), Step(1000 * i + 950, "B"))]
    calm = dict(jagged=True, pump=PUMP, treatments=busy, far=True)
    out += [App("most", *full, Step(16000, "DSDDUUU"), Step(16100, "S" + "D" * 14), Step(16200, "DDS"), Step(16300, then=App("", rings=["low"], announce=(["low"], 1), **dict(LOW, **calm))),
                Step(17600, "U"), again=True, **calm)]
    return out


def one():
    """the first Pebble's: a page, and what stands there before anything has come"""
    out = [Scene("wait", payload=False), Scene("wait-es", payload=False, es=True), Scene("setup", v=None, sensor={"s": "none"}, treatments=[]),
           Scene("update-phone", version=0), Scene("update-app", version=2)]
    return out + [Scene("one" + n, **x) for n, x in (
        ("", {}), ("-low", LOW), ("-verylow", VERY_LOW), ("-high", HIGH), ("-old", OLD), ("-none", NONE), ("-warm", dict(v=None, sensor=WARMING)),
        ("-ended", dict(v=104, age=90, sensor=ENDED)), ("-xh-es", dict(mmol=True, es=True, **EXTREME)), ("-es", dict(es=True, **LOW)), ("-night", dict(night=True)),
        ("-allmuted-low", dict(st=ALL_MUTED, **LOW)), ("-fall", dict(rings=["falling_fast"], **FALLING)),
        ("-full", dict(treatments=[(m, (RAPID, CARBS)[m % 2], 12.5) for m in range(4, 175, 3)][:64])))]


SCENES = {"hills": lambda watch: faces(), "tilt": lambda watch: faces(), "app": lambda watch: one() if watch == "aplite" else app()}

if __name__ == "__main__":
    sys.exit("run screens.py")
