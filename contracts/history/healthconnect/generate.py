# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# Writes apps.json, import.json, fill.json, choice.json and delete.json (python3 -I generate.py): Health Connect's glucose records -> what Import
# history keeps (docs/57). Every record is made up. Each case's expectation is written by hand from what really was
# measured; `read` below is a second reading of the rules, and the generator refuses to write when the two disagree.
import json
import os

HERE = os.path.dirname(os.path.abspath(__file__))

MGDL_PER_MMOL = 18.0182
JETPACK = 18.0  # Google's client library turns an app's mg/dL into Health Connect's mmol/L with a plain 18
UNKNOWN, FLUID, CAPILLARY = 0, 1, 2  # BloodGlucoseRecord.SpecimenSource
AUTO, TYPED = 2, 3  # Metadata.RECORDING_METHOD_*; 0 = unknown

SUKRARA = "app.mauri.sukrara"
G7 = "com.dexcom.g7"
LINGO = "com.abbott.lingo.wellness"
JUGGLUCO = "tk.glucodata"
XDRIP = "com.eveningoutpost.dexdrip"
METER = "com.example.meter"
DIARY = "com.example.diary"

RULES = {
    "specimens": [UNKNOWN, FLUID],
    "typed": TYPED,
    "min_readings": 12,
    "max_step_s": 960,
    "clipped": [LINGO],
    "newest_age_s": 900,
    "again_s": 900,
    "look_back_s": 7 * 86400,
    "overlap_s": 86400,
}
WINDOW, GAP = 120, 330  # HistoryImport.SAME_READING, ReadingRank.GAP (contracts/sources/dedup.json)


def mmol(mgdl, factor=JETPACK):
    return round(mgdl / factor, 6)


def mgdl(v):
    return int(v * MGDL_PER_MMOL + 0.5)


def flag(v):
    """LO and HI as Sukrara stores them (GlucoseRange.normalise)."""
    return 39 if v < 40 else 401 if v > 400 else v


def a_sensors(r):
    return r[3] in RULES["specimens"] and r[4] != RULES["typed"]


def app_rows(records):
    out = []
    for app in {r[1] for r in records}:
        mine = sorted((r for r in records if r[1] == app and a_sensors(r)), key=lambda r: r[0])
        steps = [b[0] - a[0] for a, b in zip(mine, mine[1:])]
        near = sum(s <= RULES["max_step_s"] for s in steps)
        dense = len(mine) >= RULES["min_readings"] and near * 2 > len(steps)
        kind = ("own" if app == SUKRARA else "clipped" if app in RULES["clipped"] else "sensor" if dense
                else "few" if 0 < len(mine) < RULES["min_readings"] else "other")
        out.append({"app": app, "kind": kind, "readings": len(mine),
                    "first": mine[0][0] if mine else None, "last": mine[-1][0] if mine else None})
    order = {"own": 0, "sensor": 1, "few": 2, "clipped": 3, "other": 4}
    return sorted(out, key=lambda a: (order[a["kind"]], -a["readings"], a["app"]))


def read(stored, records, chosen, until, start):
    live = [s for s, src, _ in stored if not src.startswith("import-")]
    if live:  # never past the source's last reading (within WINDOW it is that reading): No data counts from it
        until = min(until, max(live) + WINDOW)
    elif start is not None:  # none yet: No data counts from the source's start
        until = min(until, start)
    rows = [a["app"] for a in app_rows(records) if a["app"] in chosen]
    have = {s: [src, v] for s, src, v in stored}
    here = set(have)  # before this import
    tally = {"added": 0, "already": 0, "spare": 0, "too_new": 0, "skipped": 0}

    def covered(t, times):
        before = max((s for s in times if s <= t), default=None)
        after = min((s for s in times if s >= t), default=None)
        near = any(abs(s - t) <= WINDOW for s in (before, after) if s is not None)
        return near or (before is not None and after is not None and after - before <= GAP)

    for app in rows:  # one app after another, never all by time: two apps' clocks would draw two lines
        for t, _, v, specimen, method in sorted(r for r in records if r[1] == app):
            if not a_sensors([t, app, v, specimen, method]):
                tally["skipped"] += 1
            elif t > until:
                tally["too_new"] += 1
            else:
                if covered(t, have):
                    # "already here" only for what was here before: on a new phone nothing was
                    tally["already" if covered(t, here) else "spare"] += 1
                else:
                    have[t] = ["import-health", flag(mgdl(v))]
                    tally["added"] += 1
    return [[s] + have[s] for s in sorted(have)], tally


def series(app, start, n, step, value=6.0, specimen=UNKNOWN, method=0):
    return [[start + i * step, app, round(value + i * 0.1, 6), specimen, method] for i in range(n)]


# --- apps.json -------------------------------------------------------------------------------------------------------
def app(name, kind, readings, first, last):
    return {"app": name, "kind": kind, "readings": readings, "first": first, "last": last}


APPS = [
    ("a sensor's app that doesn't say where it measured (Dexcom, by the 5 minutes between its readings)",
     series(G7, 0, 14, 300), [app(G7, "sensor", 14, 0, 3900)]),
    ("a meter: fingersticks are never a sensor's",
     series(METER, 0, 14, 300, specimen=CAPILLARY), [app(METER, "other", 0, None, None)]),
    ("a meter that doesn't say so: a reading every few hours isn't a sensor",
     series(METER, 0, 16, 14400), [app(METER, "other", 16, 0, 216000)]),
    ("a diary: typed by hand", series(DIARY, 0, 12, 600, method=TYPED), [app(DIARY, "other", 0, None, None)]),
    ("a sensor's stream with fingersticks among it: only they are left out",
     series(JUGGLUCO, 0, 13, 300, specimen=FLUID) + [[700, JUGGLUCO, 5.1, CAPILLARY, 0]],
     [app(JUGGLUCO, "sensor", 13, 0, 3600)]),
    ("a sensor with a long hole is still a sensor",
     series(XDRIP, 0, 7, 300, specimen=FLUID) + series(XDRIP, 40000, 7, 300, specimen=FLUID),
     [app(XDRIP, "sensor", 14, 0, 41800)]),
    ("a reading each 15 minutes is a sensor's", series(XDRIP, 0, 12, 900), [app(XDRIP, "sensor", 12, 0, 9900)]),
    ("under an hour of readings: too few to tell yet", series(XDRIP, 0, 11, 300), [app(XDRIP, "few", 11, 0, 3000)]),
    ("a Dexcom app linked to Health Connect half an hour before its 3 hours were over: six, too few to tell yet",
     series(G7, 0, 6, 300), [app(G7, "few", 6, 0, 1500)]),
    ("Lingo shares only 55 to 200 mg/dL: its lows would be missing",
     series(LINGO, 0, 20, 300, value=5.0), [app(LINGO, "clipped", 20, 0, 5700)]),
    ("Sukrara's own from before come first, however few; then the app with the most readings",
     series(SUKRARA, 0, 3, 60, specimen=FLUID, method=AUTO) + series(XDRIP, 0, 12, 300) + series(G7, 0, 20, 300)
     + series(METER, 0, 5, 9000, specimen=CAPILLARY),
     [app(SUKRARA, "own", 3, 0, 120), app(G7, "sensor", 20, 0, 5700), app(XDRIP, "sensor", 12, 0, 3300),
      app(METER, "other", 0, None, None)]),
    ("nobody wrote glucose", [], []),
]

ACCESS = [
    # Health Connect there, Sukrara may write, read, read older days, was refused before -> what the page is
    ({"available": False, "write": False, "read": False, "history": False, "refused": False}, "unavailable"),
    ({"available": True, "write": False, "read": False, "history": False, "refused": False}, "ask"),
    ({"available": True, "write": False, "read": False, "history": False, "refused": True}, "refused"),
    ({"available": True, "write": True, "read": False, "history": False, "refused": False}, "own"),
    ({"available": True, "write": True, "read": False, "history": False, "refused": True}, "own"),
    ({"available": True, "write": False, "read": True, "history": False, "refused": False}, "recent"),
    ({"available": True, "write": True, "read": True, "history": False, "refused": True}, "recent"),
    ({"available": True, "write": False, "read": True, "history": True, "refused": False}, "all"),
]


def access(a):
    if not a["available"]:
        return "unavailable"
    if a["read"]:
        return "all" if a["history"] else "recent"
    return "own" if a["write"] else "refused" if a["refused"] else "ask"


# --- import.json -----------------------------------------------------------------------------------------------------
H = "import-health"


def dex(*pairs):
    return [[t, G7, mmol(v), UNKNOWN, 0] for t, v in pairs]


def tally(added=0, already=0, spare=0, too_new=0, skipped=0):
    return {"added": added, "already": already, "spare": spare, "too_new": too_new, "skipped": skipped}


IMPORT = [
    ("a mg/dL value comes back as it was, whichever factor wrote it", 90000, [G7, XDRIP, SUKRARA], [],
     dex((0, 70), (300, 180), (600, 400)) + [[3000, XDRIP, 5.6, FLUID, 0]]
     + [[6000, SUKRARA, mmol(55, MGDL_PER_MMOL), FLUID, AUTO]],
     [[0, H, 70], [300, H, 180], [600, H, 400], [3000, H, 101], [6000, H, 55]], tally(added=5)),
    ("below 40 is LO, above 400 is HI, as everywhere", 90000, [G7], [], dex((0, 38), (300, 415)),
     [[0, H, 39], [300, H, 401]], tally(added=2)),
    ("the same readings through two apps, 40 s apart: one each", 90000, [G7, XDRIP], [],
     dex((0, 100), (300, 104), (600, 108)) + [[t + 40, XDRIP, mmol(v), FLUID, 0] for t, v in ((0, 100), (300, 104))],
     [[0, H, 100], [300, H, 104], [600, H, 108]], tally(added=3, spare=2)),
    ("two apps on clocks 150 s apart: the fuller one draws the line, the other adds nothing between", 90000, [G7, XDRIP],
     [], dex((0, 100), (300, 104), (600, 108), (900, 112)) + [[t, XDRIP, mmol(v), FLUID, 0] for t, v in
                                                             ((150, 100), (450, 104), (750, 108))],
     [[0, H, 100], [300, H, 104], [600, H, 108], [900, H, 112]], tally(added=4, spare=3)),
    ("the other app fills what the fuller one missed", 90000, [G7, XDRIP], [],
     dex((0, 100), (300, 104), (1200, 116), (1500, 120)) + [[t, XDRIP, mmol(v), FLUID, 0] for t, v in
                                                            ((20, 100), (620, 108), (920, 112))],
     [[0, H, 100], [300, H, 104], [620, H, 108], [920, H, 112], [1200, H, 116], [1500, H, 120]],
     tally(added=6, spare=1)),
    ("an app turned off brings nothing", 90000, [G7], [],
     dex((0, 100)) + [[1500, XDRIP, 9.0, FLUID, 0]], [[0, H, 100]], tally(added=1)),
    ("what Sukrara wrote and still has adds nothing", 90000, [SUKRARA], [[0, "libre3", 100], [60, "libre3", 101]],
     [[0, SUKRARA, mmol(100, MGDL_PER_MMOL), FLUID, AUTO], [60, SUKRARA, mmol(101, MGDL_PER_MMOL), FLUID, AUTO]],
     [[0, "libre3", 100], [60, "libre3", 101]], tally(already=2)),
    ("a new phone: what Sukrara wrote on the old one comes back, a reading each 3 minutes as every import", 90000, [SUKRARA],
     [], [[60 * i, SUKRARA, mmol(100 + i, MGDL_PER_MMOL), FLUID, AUTO] for i in range(7)],
     [[0, H, 100], [180, H, 103], [360, H, 106]], tally(added=3, spare=4)),
    ("a phone that has some of it: what was here and what is one too many are told apart", 90000, [SUKRARA], [[0, H, 100]],
     [[60 * i, SUKRARA, mmol(100 + i, MGDL_PER_MMOL), FLUID, AUTO] for i in range(7)],
     [[0, H, 100], [180, H, 103], [360, H, 106]], tally(added=2, already=3, spare=2)),
    ("the sensor's own readings stay, the hole between them fills", 90000, [G7],
     [[0, "dexcom-g7", 100], [1200, "dexcom-g7", 116]], dex((2, 100), (302, 104), (602, 108), (902, 112), (1202, 116)),
     [[0, "dexcom-g7", 100], [302, H, 104], [602, H, 108], [902, H, 112], [1200, "dexcom-g7", 116]],
     tally(added=3, already=2)),
    ("importing again adds nothing", 90000, [G7], [[0, H, 100], [300, H, 104]], dex((0, 100), (300, 104)),
     [[0, H, 100], [300, H, 104]], tally(already=2)),
    ("a record another app edited later: what is here stays", 90000, [G7], [[0, H, 100], [300, H, 104]],
     dex((0, 140), (300, 104)), [[0, H, 100], [300, H, 104]], tally(already=2)),
    ("fingersticks and typed values never come in", 90000, [JUGGLUCO], [],
     [[0, JUGGLUCO, mmol(100), FLUID, 0], [600, JUGGLUCO, mmol(180), CAPILLARY, 0], [900, JUGGLUCO, mmol(90), UNKNOWN, TYPED]],
     [[0, H, 100]], tally(added=1, skipped=2)),
    ("an app that writes at once: the last 15 minutes are left to the source", 1800, [XDRIP], [],
     [[t, XDRIP, mmol(v), FLUID, 0] for t, v in ((600, 100), (900, 104), (901, 104), (1500, 110), (2400, 110))],
     [[600, H, 100], [900, H, 104]], tally(added=2, too_new=3)),
    ("the source is quiet and the other app isn't: nothing newer than the source's last reading, so No data still rings", 9000,
     [XDRIP], [[0, "dexcom-g7", 100], [1200, "dexcom-g7", 116]],
     [[t, XDRIP, mmol(v), FLUID, 0] for t, v in ((620, 108), (1210, 116), (1500, 120), (7000, 60))],
     [[0, "dexcom-g7", 100], [620, H, 108], [1200, "dexcom-g7", 116]], tally(added=1, already=1, too_new=2)),
    ("an imported reading isn't the source's: importing again reaches as far as the first time", 9000, [XDRIP],
     [[0, H, 100]], [[t, XDRIP, mmol(v), FLUID, 0] for t, v in ((0, 100), (1500, 120))],
     [[0, H, 100], [1500, H, 120]], tally(added=1, already=1)),
    ("the source started and never gave a reading: nothing newer than its start, so No data still counts from it", 9000, [XDRIP],
     [[0, H, 100]], [[t, XDRIP, mmol(v), FLUID, 0] for t, v in ((1200, 116), (1210, 116), (7000, 60))],
     [[0, H, 100], [1200, H, 116]], tally(added=1, too_new=2), 1200),
    ("another source since, quiet too: nothing newer than the last reading of the one before", 9000, [XDRIP],
     [[1200, "dexcom-g7", 116]], [[t, XDRIP, mmol(v), FLUID, 0] for t, v in ((620, 108), (1500, 120), (5900, 60))],
     [[620, H, 108], [1200, "dexcom-g7", 116]], tally(added=1, too_new=2), 6000),
]
IMPORT = [c if len(c) == 8 else c + (None,) for c in IMPORT]

# --- fill.json -------------------------------------------------------------------------------------------------------
DAY = 86400
NOW = 100 * DAY
BASE = {"now": NOW, "own_glucose": True, "read": True, "apps": [G7], "importing": False, "last": NOW - 3600,
        "held": None, "newest_live": NOW - 60}
FILL = [
    ("opened an hour after the last look: the last week, up to 15 minutes ago", {}, [NOW - 7 * DAY, NOW - 900]),
    ("opened again 14 minutes later: not yet", {"last": NOW - 840}, None),
    ("15 minutes later", {"last": NOW - 900}, [NOW - 7 * DAY, NOW - 900]),
    ("not opened for a month: from a day before the last look", {"last": NOW - 30 * DAY}, [NOW - 31 * DAY, NOW - 900]),
    ("the source has been quiet for 2 hours: never newer than its last reading, so No data still counts from it",
     {"newest_live": NOW - 7200}, [NOW - 7 * DAY, NOW - 7200]),
    ("quiet for 10 days: the last week has nothing older than its last reading", {"newest_live": NOW - 10 * DAY}, None),
    ("it reads again after 10 days: from where the last look had to stop", {"held": NOW - 10 * DAY}, [NOW - 10 * DAY, NOW - 900]),
    ("it stopped an hour ago: the last week, as always", {"held": NOW - 3600}, [NOW - 7 * DAY, NOW - 900]),
    ("the source never gave a reading: nothing by itself", {"newest_live": None}, None),
    ("nothing imported yet, so no app is on: only the person starts it", {"last": None, "apps": []}, None),
    ("the import was stopped or cut off, so no look ever ended: the last week all the same, the app is on", {"last": None},
     [NOW - 7 * DAY, NOW - 900]),
    ("every app turned off", {"apps": []}, None),
    ("only Sukrara's own records: what it wrote it has", {"apps": [SUKRARA]}, None),
    ("reading taken away in Health Connect", {"read": False}, None),
    ("this phone shows someone else's glucose", {"own_glucose": False}, None),
    ("another import runs", {"importing": True}, None),
    ("the phone's clock went back: not before the last look again", {"last": NOW + 5000}, None),
]


def fill(c):
    if not (c["own_glucose"] and c["read"]) or c["importing"] or c["newest_live"] is None:
        return None
    if not [a for a in c["apps"] if a != SUKRARA]:
        return None
    if c["last"] is not None and c["now"] - c["last"] < RULES["again_s"]:
        return None
    start = c["now"] - RULES["look_back_s"]
    if c["last"] is not None:
        start = min(start, c["last"] - RULES["overlap_s"])
    if c["held"] is not None:
        start = min(start, c["held"])
    end = min(c["now"] - RULES["newest_age_s"], c["newest_live"])
    return [start, end] if start < end else None


# --- choice.json -----------------------------------------------------------------------------------------------------
# the apps on in the setting, the apps on the page (its kinds), the ones on there at *Import* -> the setting after it
CHOICE = [
    ("the first import: the one turned on", [], [SUKRARA, G7], [G7], [G7]),
    ("the page holds fewer apps than before (reading taken away, or nothing in the last 30 days): the one not shown stays on",
     [G7], [SUKRARA], [SUKRARA], [SUKRARA, G7]),
    ("one shown and turned off goes, the one not shown stays", [G7, XDRIP], [SUKRARA, XDRIP], [SUKRARA], [SUKRARA, G7]),
    ("everything shown and turned on", [G7], [SUKRARA, G7, XDRIP], [SUKRARA, G7, XDRIP], [SUKRARA, G7, XDRIP]),
]


def choose(stored, shown, on):
    return sorted((set(stored) - set(shown)) | set(on))


# --- delete.json -----------------------------------------------------------------------------------------------------
# *Delete what came from Health Connect*: what is stored -> what stays and how many went
DELETE = [
    ("a child's Dexcom app among one's own readings: only what Health Connect brought goes",
     [[0, "libre3", 100], [300, H, 240], [600, H, 260], [900, "libre3", 104]],
     [[0, "libre3", 100], [900, "libre3", 104]], 2),
    ("other imports stay: a file's, Tidepool's, LibreView's, CareLink's",
     [[0, "import-file", 100], [300, "import-tidepool", 101], [600, H, 102], [900, "import-libreview", 103],
      [1200, "import-carelink", 104]],
     [[0, "import-file", 100], [300, "import-tidepool", 101], [900, "import-libreview", 103], [1200, "import-carelink", 104]], 1),
    ("nothing came from it", [[0, "dexcom-g7", 100]], [[0, "dexcom-g7", 100]], 0),
]


def check(name, said, found):
    if said != found:
        raise SystemExit("%s:\n  written: %s\n  rules:   %s" % (name, said, found))


def write(name, about, body):
    lines = ["{", ' "_about": ' + json.dumps(about, ensure_ascii=False)]
    for key, value in body.items():
        lines[-1] += ","
        if isinstance(value, list):
            lines.append(' "%s": [' % key)
            lines += ["  " + json.dumps(v, ensure_ascii=False) + ("," if i < len(value) - 1 else "")
                      for i, v in enumerate(value)]
            lines.append(" ]")
        else:
            lines.append(' "%s": %s' % (key, json.dumps(value, ensure_ascii=False)))
    with open(os.path.join(HERE, name), "w", encoding="utf-8") as f:
        f.write("\n".join(lines + ["}"]) + "\n")


RECORD = "A record = [seconds, the app that wrote it, mmol/L, specimen (0 unknown, 1 interstitial fluid, 2 capillary blood), " \
         "recording method (0 unknown, 2 automatic, 3 typed)]. "

for name, records, said in APPS:
    check(name, said, app_rows(records))
for a, said in ACCESS:
    check(str(a), said, access(a))
write("apps.json", RECORD + "The apps that saved glucose in Health Connect -> the page's rows in order (docs/57): 'kind' own = "
      "Sukrara's own from before, sensor = offered, few = greyed (under min_readings: too few to tell yet), clipped = greyed (it leaves out lows and "
      "highs), other = greyed (fingersticks, typed, or too far apart). Every one is off until the person turns it on: nothing "
      "says whose glucose it is. 'readings', 'first' and 'last' count a sensor's readings only: neither "
      "capillary (any specimen not in rules.specimens) nor typed. sensor = min_readings or more, and more than half of the "
      "steps between them at most max_step_s. 'access' = Health Connect's permissions -> what the page shows. Written by "
      "generate.py.",
      {"rules": {k: RULES[k] for k in ("specimens", "typed", "min_readings", "max_step_s", "clipped")},
       "cases": [{"name": n, "records": r, "apps": s} for n, r, s in APPS],
       "access": [dict(a, page=s) for a, s in ACCESS]})

for name, now, chosen, stored, records, kept, counts, start in IMPORT:
    check(name, [kept, counts], list(read(stored, records, chosen, now - RULES["newest_age_s"], start)))
write("import.json", RECORD + "'stored' ([seconds, reading id, mg/dL]) + the records of the 'chosen' apps -> 'kept', all that is "
      "stored after it. One app after another in apps.json's order, each whole through THE import path (HistoryImport), "
      "up to 'newest_age_s' ago and never past the newest stored reading that isn't imported (its own copy, 'window_s' around "
      "it, is already here), nor, while there is none, past 'source_start' (when the glucose's source started, null = nothing is read): "
      "No data counts from the newest reading, or from that start. mg/dL = mmol/L x 18.0182, rounded; 39 = LO, 401 = HI. The counts are the import card's: "
      "added, already here (before this import), spare (this import brought one close enough: a reading each 3 minutes is kept), "
      "too new, left out. Written by generate.py.",
      {"newest_age_s": RULES["newest_age_s"], "window_s": WINDOW,
       "cases": [{"name": n, "now": w, "source_start": b, "chosen": c, "stored": s, "records": r, "kept": k, "counts": t}
                 for n, w, c, s, r, k, t, b in IMPORT]})

for name, change, said in FILL:
    check(name, said, fill(dict(BASE, **change)))
write("fill.json", "When Sukrara comes to the front: which span of Health Connect it reads by itself, [from, until] in seconds, "
      "null = nothing. 'last' = the last look that ended (an import or a fill; null = none did), 'held' = where it had to stop because the source was quiet (its last reading; null = it didn't), 'newest_live' = the newest reading that isn't "
      "imported, 'apps' = the apps turned on. Written by generate.py.",
      {"rules": {k: RULES[k] for k in ("again_s", "look_back_s", "overlap_s", "newest_age_s")},
       "cases": [dict({"name": n}, **dict(BASE, **c), expect=s) for n, c, s in FILL]})

for name, stored, shown, on, said in CHOICE:
    check(name, sorted(said), choose(stored, shown, on))
write("choice.json", "Which apps are on after *Import* ('setting', healthConnect.importApps): 'stored' = the ones on before, 'shown' = "
      "the apps the page offers now, 'on' = the ones turned on there. An app that isn't on the page keeps what it had. "
      "Written by generate.py.",
      {"cases": [{"name": n, "stored": b, "shown": v, "on": o, "setting": sorted(s)} for n, b, v, o, s in CHOICE]})

for name, stored, kept, deleted in DELETE:
    left = [r for r in stored if r[1] != H]
    check(name, [kept, deleted], [left, len(stored) - len(left)])
write("delete.json", "*Delete what came from Health Connect*: 'stored' ([seconds, reading id, mg/dL]) -> 'kept', and how many were "
      "'deleted'. After it every app is off, so nothing comes in by itself (fill.json with no apps), and importing "
      "again brings back what Health Connect still has. Written by generate.py.",
      {"cases": [{"name": n, "stored": s, "kept": k, "deleted": d} for n, s, k, d in DELETE]})
