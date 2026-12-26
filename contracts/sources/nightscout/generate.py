# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# Writes the Nightscout source fixtures (python3 -I generate.py): entries.json, treatments.json, sites.json,
# sensor-life.json, poll.json, devicestatus.json (the pump: docs/54 I1).
# The cases and their expectations are written here by hand; this script only computes the ids (UUID v5) and the
# times, so a reviewer reads one file. Change a case here, run it, review the diff.
import json
import os
import uuid
from datetime import datetime, timezone

HERE = os.path.dirname(os.path.abspath(__file__))
NS = uuid.UUID(bytes=b"NightscoutRocks!")  # Nightscout's own v5 namespace, as the upload's identifiers use
T0 = 1792000000  # 2026-10-14 17:46:40 UTC


def pid(key, field):
    """The Sukrara id of a site treatment's entry: field = insulin | carbs | note."""
    return str(uuid.uuid5(NS, f"sukrara-ns_{key}_{field}"))


def iso(s):
    return datetime.fromtimestamp(s, timezone.utc).strftime("%Y-%m-%dT%H:%M:%S.000Z")


def ms(s):
    return s * 1000


def dump(name, obj):
    with open(os.path.join(HERE, name), "w", encoding="utf-8") as f:
        json.dump(obj, f, ensure_ascii=False, indent=1)
        f.write("\n")


# ---------------------------------------------------------------- entries.json
entries = []
E = entries.append
E({"name": "an xDrip+ entry with its delta", "device": None,
   "body": [{"_id": "6730a1", "type": "sgv", "sgv": 118, "date": ms(T0), "dateString": iso(T0), "direction": "Flat",
             "delta": 2.5, "device": "xDrip-DexcomG7"}],
   "readings": [[T0, 118, 0.5]]})
E({"name": "newest first in, oldest first out; an entry without a delta has no rate", "device": None,
   "body": [{"type": "sgv", "sgv": 120, "date": ms(T0 + 300)},
            {"type": "sgv", "sgv": 110, "date": ms(T0), "direction": "FortyFiveUp"}],
   "readings": [[T0, 110, None], [T0 + 300, 120, None]]})
E({"name": "calibrations and finger sticks are not glucose readings", "device": None,
   "body": [{"type": "mbg", "mbg": 104, "date": ms(T0 + 60)}, {"type": "cal", "slope": 1000, "date": ms(T0 + 30)},
            {"type": "sgv", "sgv": 101, "date": ms(T0)}],
   "readings": [[T0, 101, None]]})
E({"name": "an entry without a type but with an sgv counts", "device": None,
   "body": [{"sgv": 99, "date": ms(T0)}], "readings": [[T0, 99, None]]})
E({"name": "the time from mills, then from dateString with its offset", "device": None,
   "body": [{"type": "sgv", "sgv": 130, "mills": ms(T0 + 60)},
            {"type": "sgv", "sgv": 128, "dateString": "2026-10-14T19:46:40.000+02:00"}],
   "readings": [[T0, 128, None], [T0 + 60, 130, None]]})
E({"name": "an sgv sent as text is read, rounded", "device": None,
   "body": [{"type": "sgv", "sgv": "142.6", "date": ms(T0)}], "readings": [[T0, 143, None]]})
E({"name": "entries without a time or a number are skipped", "device": None,
   "body": [{"type": "sgv", "sgv": 100}, {"type": "sgv", "date": ms(T0)},
            {"type": "sgv", "sgv": "high", "date": ms(T0 + 60)}, {"type": "sgv", "sgv": 105, "date": ms(T0 + 120)}],
   "readings": [[T0 + 120, 105, None]]})
E({"name": "LO and HI arrive as Nightscout's 39 and 401", "device": None,
   "body": [{"type": "sgv", "sgv": 401, "date": ms(T0 + 300)}, {"type": "sgv", "sgv": 39, "date": ms(T0)}],
   "readings": [[T0, 39, None], [T0 + 300, 401, None]]})
E({"name": "a Dexcom error code (1 to 12, Nightscout's ?SN, ?NC, ???…) or 0 is no glucose, never a LO", "device": None,
   "body": [{"type": "sgv", "sgv": 10, "date": ms(T0 + 900)}, {"type": "sgv", "sgv": 5, "date": ms(T0 + 600)},
            {"type": "sgv", "sgv": 0, "date": ms(T0 + 300)}, {"type": "sgv", "sgv": 38, "date": ms(T0)}],
   "readings": [[T0, 38, None]]})
E({"name": "this install's own upload is never read back; another Sukrara's is", "device": "Sukrara-1a2b3c",
   "body": [{"type": "sgv", "sgv": 150, "date": ms(T0 + 120), "device": "Sukrara-1a2b3c", "app": "Sukrara"},
            {"type": "sgv", "sgv": 151, "date": ms(T0 + 60), "device": "Sukrara-1a2b3c · Dexcom G7 (untested)",
             "app": "Sukrara"},
            {"type": "sgv", "sgv": 149, "date": ms(T0), "device": "Sukrara-9f8e7d", "app": "Sukrara"}],
   "readings": [[T0, 149, None]]})
E({"name": "two entries at the same time: the first in the body stays", "device": None,
   "body": [{"type": "sgv", "sgv": 112, "date": ms(T0), "device": "xDrip"},
            {"type": "sgv", "sgv": 111, "date": ms(T0), "device": "AndroidAPS"}],
   "readings": [[T0, 112, None]]})
E({"name": "a falling delta", "device": None,
   "body": [{"type": "sgv", "sgv": 80, "date": ms(T0), "delta": -12, "direction": "SingleDown"}],
   "readings": [[T0, 80, -2.4]]})
E({"name": "an empty site", "device": None, "body": [], "readings": []})
E({"name": "an object where the list should be: it can't be read, which isn't that the site is empty", "device": None,
   "body": {"entries": [{"type": "sgv", "sgv": 100, "date": ms(T0)}]}, "readings": None})
E({"name": "entries without a time: none can be read", "device": None,
   "body": [{"type": "sgv", "sgv": 100}, {"sgv": 101, "dateString": "soon"}], "readings": None})
E({"name": "a list of something else", "device": None, "body": ["hello", {"hello": "world"}], "readings": None})
E({"name": "something else among the entries is skipped", "device": None,
   "body": ["hello", {"type": "sgv", "sgv": 100, "date": ms(T0)}], "readings": [[T0, 100, None]]})
E({"name": "only error codes, or only a finger stick: read, and no glucose", "device": None,
   "body": [{"type": "sgv", "sgv": 5, "date": ms(T0)}, {"type": "mbg", "mbg": 104}], "readings": []})
E({"name": "a glucose, a time or a delta no number can be is none", "device": None,
   "body": [{"type": "sgv", "sgv": 1e300, "date": ms(T0 + 600)}, {"type": "sgv", "sgv": "1e300", "date": ms(T0 + 300)},
            {"type": "sgv", "sgv": 102, "date": 1e300}, {"type": "sgv", "sgv": 101, "date": ms(T0), "delta": 1e300}],
   "readings": [[T0, 101, None]]})

dump("entries.json", {
    "_about": [
        "A Nightscout site's glucose entries (GET /api/v1/entries/sgv.json, newest first) -> the readings Sukrara stores",
        "(reading source id 'nightscout', docs/44 step 1). 'body' -> 'readings' ([epoch s, mg/dL, rate mg/dL/min or null],",
        "oldest first, one per time). An entry counts when it is a glucose entry ('type' 'sgv', or no 'type' with an",
        "'sgv'); its time is 'date' (ms), else 'mills' (ms), else 'dateString' (ISO 8601 with its offset); 'sgv' is a",
        "number (a numeric string too, rounded half up); the rate is Nightscout's 5-minute 'delta' / 5 when 'delta' is a",
        "number, else none (Sukrara's trend then comes from the readings, contracts/trend). Values outside 40-400 are kept",
        "as sent: the hub makes them LO / HI and drops impossible ones (GlucoseRange); below 13 they are a sensor's error",
        "codes (Nightscout's errorcodes plugin: 1-3, 5, 6, 9, 10, 12), never glucose: skipped. The own-loop guard (docs/44 'Data'",
        "rule 4): an entry this install uploaded ('device' is this install's upload device name 'device', alone or",
        "followed by ' · ') is never read back; another Sukrara's entries are (a Mac reading the site the phone uploads",
        "to). Two entries at the same time: the first in the body (the newest written) stays. 'readings' null = the answer",
        "can't be read (no list, or entries and none with a time and a number): health 'server', never an empty site. A number",
        "of 1e15 or more is none. Generated by generate.py.",
    ],
    "cases": entries,
})

# ---------------------------------------------------------------- treatments.json
W = [T0 - 86400, T0 + 600]  # the window read: the last 24 h
DEV = "Sukrara-1a2b3c"
OWN = "6f1c2b9a-0d3e-4c5f-8a7b-0123456789ab"
OWN2 = "0b7d2f4e-9a61-4c3b-8e2d-5f6a7b8c9d0e"
cases = []
T = cases.append


def doc(_id, t, **kw):
    d = {"_id": _id, "created_at": iso(t)}
    d.update(kw)
    return d


T({"name": "an AndroidAPS meal bolus becomes two read-only entries: insulin and carbs",
   "site": [doc("a1", T0 - 600, eventType="Meal Bolus", insulin=4.5, carbs=40, enteredBy="AndroidAPS")],
   "local": [], "ledger": {"pulled": [], "pushed": {}},
   "expect": {"upsert": [{"id": pid("a1", "insulin"), "k": "rapid", "a": 4.5, "t": T0 - 600, "n": ""},
                         {"id": pid("a1", "carbs"), "k": "carbs", "a": 40, "t": T0 - 600, "n": ""}],
              "delete": [], "push": [], "remove": []}})
T({"name": "the identifier names the entry when the site has one; the note goes with it",
   "site": [doc("a2", T0 - 300, identifier="ext-77", eventType="Carb Correction", carbs=15, notes="juice")],
   "local": [], "ledger": {"pulled": [], "pushed": {}},
   "expect": {"upsert": [{"id": pid("ext-77", "carbs"), "k": "carbs", "a": 15, "t": T0 - 300, "n": "juice"}],
              "delete": [], "push": [], "remove": []}})
T({"name": "the loop's own insulin is not a treatment the person gave: SMBs and temp basals are skipped",
   "site": [doc("s1", T0 - 900, eventType="Correction Bolus", insulin=0.3, isSMB=True, type="SMB"),
            doc("s2", T0 - 800, eventType="SMB", insulin=0.2),
            doc("s3", T0 - 700, eventType="Temp Basal", rate=0.8, duration=30, insulin=0.4),
            doc("s4", T0 - 650, eventType="Temporary Target", targetTop=140),
            doc("s5", T0 - 600, eventType="Profile Switch"),
            doc("s6", T0 - 550, eventType="Site Change"),
            doc("s7", T0 - 500, eventType="Sensor Start")],
   "local": [], "ledger": {"pulled": [], "pushed": {}},
   "expect": {"upsert": [], "delete": [], "push": [], "remove": []}})
T({"name": "every automatic dose is skipped, a bolus she gave isn't: Loop's automatic bolus, Control-IQ's through "
           "tconnectsync (marked only by its words), a temporary basal (the automatic-dose guard, contracts/pump)",
   "site": [doc("l1", T0 - 900, eventType="Correction Bolus", insulin=0.35, automatic=True, type="normal",
                enteredBy="loop://iPhone"),
            doc("l2", T0 - 850, eventType="Correction Bolus", insulin=1.5, automatic=False, type="normal",
                enteredBy="loop://iPhone"),
            doc("t1", T0 - 800, eventType="Combo Bolus", insulin=0.9, notes="Automatic Bolus",
                enteredBy="Pump (tconnectsync)"),
            doc("t2", T0 - 750, eventType="Combo Bolus", insulin=0.4, notes="Eating Soon Automatic Bolus",
                enteredBy="Pump (tconnectsync)"),
            doc("t3", T0 - 700, eventType="Combo Bolus", insulin=3, carbs=30, notes="Standard Bolus",
                enteredBy="Pump (tconnectsync)"),
            doc("b1", T0 - 650, eventType="Temporary Basal", insulin=0.2, rate=0.4, duration=30)],
   "local": [], "ledger": {"pulled": [], "pushed": {}},
   "expect": {"upsert": [{"id": pid("l2", "insulin"), "k": "rapid", "a": 1.5, "t": T0 - 850, "n": ""},
                         {"id": pid("t3", "carbs"), "k": "carbs", "a": 30, "t": T0 - 700, "n": "Standard Bolus"},
                         {"id": pid("t3", "insulin"), "k": "rapid", "a": 3, "t": T0 - 700, "n": "Standard Bolus"}],
              "delete": [], "push": [], "remove": []}})
T({"name": "a note, and a long-acting dose as another Sukrara writes it",
   "site": [doc("n1", T0 - 400, eventType="Note", notes="run"),
            doc("n2", T0 - 300, eventType="Note", insulinType="long-acting", notes="Long-acting insulin 12 U · morning",
                app="Sukrara", device="Sukrara-9f8e7d", identifier="9e1c2b9a-0d3e-4c5f-8a7b-0123456789aa"),
            doc("n3", T0 - 200, eventType="Correction Bolus", insulin=10, insulinType="Long-acting (Tresiba)")],
   "local": [], "ledger": {"pulled": [], "pushed": {}},
   "expect": {"upsert": [{"id": pid("n1", "note"), "k": "note", "a": 0, "t": T0 - 400, "n": "run"},
                         {"id": pid("9e1c2b9a-0d3e-4c5f-8a7b-0123456789aa", "insulin"), "k": "long", "a": 12,
                          "t": T0 - 300, "n": "morning"},
                         {"id": pid("n3", "insulin"), "k": "long", "a": 10, "t": T0 - 200, "n": ""}],
              "delete": [], "push": [], "remove": []}})
T({"name": "amounts no dose or meal has (1e15 or more): a long-acting dose's note stays a plain note, an insulin or carbs "
           "field says nothing",
   "site": [doc("x1", T0 - 900, eventType="Note", insulinType="long-acting",
                notes="Long-acting insulin 99999999999999999999 U · night"),
            doc("x2", T0 - 850, eventType="Note", insulinType="long-acting", notes="Long-acting insulin 1000000000000000 U"),
            doc("x3", T0 - 800, eventType="Note", insulinType="long-acting",
                notes="Long-acting insulin " + "9" * 60 + " U"),
            doc("x4", T0 - 750, eventType="Meal Bolus", insulin=1e20, carbs=30),
            doc("x5", T0 - 700, eventType="Carb Correction", carbs=1e15),
            doc("x6", T0 - 650, eventType="Correction Bolus", insulin="99999999999999999999"),
            doc("x7", T0 - 600, eventType="Note", insulinType="long-acting", notes="Long-acting insulin 160 U")],
   "local": [], "ledger": {"pulled": [], "pushed": {}},
   "expect": {"upsert": [{"id": pid("x1", "note"), "k": "note", "a": 0, "t": T0 - 900,
                          "n": "Long-acting insulin 99999999999999999999 U · night"},
                         {"id": pid("x2", "note"), "k": "note", "a": 0, "t": T0 - 850,
                          "n": "Long-acting insulin 1000000000000000 U"},
                         {"id": pid("x3", "note"), "k": "note", "a": 0, "t": T0 - 800,
                          "n": "Long-acting insulin " + "9" * 60 + " U"},
                         {"id": pid("x4", "carbs"), "k": "carbs", "a": 30, "t": T0 - 750, "n": ""},
                         {"id": pid("x7", "insulin"), "k": "long", "a": 160, "t": T0 - 600, "n": ""}],
              "delete": [], "push": [], "remove": []}})
T({"name": "an entry already pulled and unchanged: nothing to do",
   "site": [doc("a3", T0 - 600, eventType="Correction Bolus", insulin=2)],
   "local": [{"id": pid("a3", "insulin"), "k": "rapid", "a": 2, "t": T0 - 600, "n": "", "u": ms(T0 - 500), "del": False}],
   "ledger": {"pulled": [pid("a3", "insulin")], "pushed": {}},
   "expect": {"upsert": [], "delete": [], "push": [], "remove": []}})
T({"name": "edited on the site: the new version replaces the pulled one",
   "site": [doc("a3", T0 - 600, eventType="Correction Bolus", insulin=2.5)],
   "local": [{"id": pid("a3", "insulin"), "k": "rapid", "a": 2, "t": T0 - 600, "n": "", "u": ms(T0 - 500), "del": False}],
   "ledger": {"pulled": [pid("a3", "insulin")], "pushed": {}},
   "expect": {"upsert": [{"id": pid("a3", "insulin"), "k": "rapid", "a": 2.5, "t": T0 - 600, "n": ""}],
              "delete": [], "push": [], "remove": []}})
T({"name": "deleted on the site (gone, or isValid false): deleted in Sukrara",
   "site": [doc("a5", T0 - 400, eventType="Carb Correction", carbs=20, isValid=False)],
   "local": [{"id": pid("a4", "insulin"), "k": "rapid", "a": 3, "t": T0 - 600, "n": "", "u": ms(T0 - 500), "del": False},
             {"id": pid("a5", "carbs"), "k": "carbs", "a": 20, "t": T0 - 400, "n": "", "u": ms(T0 - 300), "del": False}],
   "ledger": {"pulled": [pid("a4", "insulin"), pid("a5", "carbs")], "pushed": {}},
   "expect": {"upsert": [], "delete": [pid("a4", "insulin"), pid("a5", "carbs")], "push": [], "remove": []}})
T({"name": "a pulled entry outside the window read is left alone",
   "site": [],
   "local": [{"id": pid("old", "carbs"), "k": "carbs", "a": 30, "t": W[0] - 60, "n": "", "u": ms(W[0]), "del": False}],
   "ledger": {"pulled": [pid("old", "carbs")], "pushed": {}},
   "expect": {"upsert": [], "delete": [], "push": [], "remove": []}})
T({"name": "Sukrara's own new entry goes to the site",
   "site": [],
   "local": [{"id": OWN, "k": "rapid", "a": 2.5, "t": T0 - 120, "n": "", "u": ms(T0 - 100), "del": False}],
   "ledger": {"pulled": [], "pushed": {}},
   "expect": {"upsert": [], "delete": [], "push": [OWN], "remove": []}})
T({"name": "Sukrara's own entry read back from the site is recognised, not copied",
   "site": [doc("x1", T0 - 120, identifier=OWN, eventType="Correction Bolus", insulin=2.5, app="Sukrara", device=DEV)],
   "local": [{"id": OWN, "k": "rapid", "a": 2.5, "t": T0 - 120, "n": "", "u": ms(T0 - 100), "del": False}],
   "ledger": {"pulled": [], "pushed": {OWN: ms(T0 - 100)}},
   "expect": {"upsert": [], "delete": [], "push": [], "remove": []}})
T({"name": "edited in Sukrara after it went up: it goes up again",
   "site": [doc("x1", T0 - 120, identifier=OWN, eventType="Correction Bolus", insulin=2.5, app="Sukrara", device=DEV)],
   "local": [{"id": OWN, "k": "rapid", "a": 3, "t": T0 - 120, "n": "", "u": ms(T0 - 50), "del": False}],
   "ledger": {"pulled": [], "pushed": {OWN: ms(T0 - 100)}},
   "expect": {"upsert": [], "delete": [], "push": [OWN], "remove": []}})
T({"name": "Sukrara's own entry edited on the site: the site's version comes back",
   "site": [doc("x1", T0 - 60, identifier=OWN, eventType="Correction Bolus", insulin=2, app="Sukrara", device=DEV)],
   "local": [{"id": OWN, "k": "rapid", "a": 2.5, "t": T0 - 120, "n": "", "u": ms(T0 - 100), "del": False}],
   "ledger": {"pulled": [], "pushed": {OWN: ms(T0 - 100)}},
   "expect": {"upsert": [{"id": OWN, "k": "rapid", "a": 2, "t": T0 - 60, "n": ""}], "delete": [], "push": [],
              "remove": []}})
T({"name": "Sukrara's own entry deleted on the site: deleted in Sukrara",
   "site": [],
   "local": [{"id": OWN, "k": "rapid", "a": 2.5, "t": T0 - 120, "n": "", "u": ms(T0 - 100), "del": False}],
   "ledger": {"pulled": [], "pushed": {OWN: ms(T0 - 100)}},
   "expect": {"upsert": [], "delete": [OWN], "push": [], "remove": []}})
T({"name": "deleted in Sukrara: removed from the site; one never sent sends nothing",
   "site": [doc("x1", T0 - 120, identifier=OWN, eventType="Correction Bolus", insulin=2.5, app="Sukrara", device=DEV)],
   "local": [{"id": OWN, "k": "rapid", "a": 2.5, "t": T0 - 120, "n": "", "u": ms(T0 - 30), "del": True},
             {"id": OWN2, "k": "carbs", "a": 10, "t": T0 - 90, "n": "", "u": ms(T0 - 20), "del": True}],
   "ledger": {"pulled": [], "pushed": {OWN: ms(T0 - 100)}},
   "expect": {"upsert": [], "delete": [], "push": [], "remove": [OWN]}})
T({"name": "an entry of this install found by its device when the identifier was lost",
   "site": [doc("x2", T0 - 120, eventType="Carb Correction", carbs=12, app="Sukrara", device=DEV)],
   "local": [], "ledger": {"pulled": [], "pushed": {}},
   "expect": {"upsert": [], "delete": [], "push": [], "remove": []}})
T({"name": "a pulled entry is never sent back, even after the site deletes it",
   "site": [],
   "local": [{"id": pid("a6", "carbs"), "k": "carbs", "a": 25, "t": T0 - 300, "n": "", "u": ms(T0 - 200), "del": True}],
   "ledger": {"pulled": [pid("a6", "carbs")], "pushed": {}},
   "expect": {"upsert": [], "delete": [], "push": [], "remove": []}})
T({"name": "times from date when created_at is missing; zero amounts are not treatments",
   "site": [{"_id": "d1", "date": ms(T0 - 240), "eventType": "Bolus", "insulin": 1.5},
            {"_id": "d2", "date": ms(T0 - 230), "eventType": "Meal Bolus", "insulin": 0, "carbs": 0},
            {"_id": "d3", "eventType": "Bolus", "insulin": 1}],
   "local": [], "ledger": {"pulled": [], "pushed": {}},
   "expect": {"upsert": [{"id": pid("d1", "insulin"), "k": "rapid", "a": 1.5, "t": T0 - 240, "n": ""}],
              "delete": [], "push": [], "remove": []}})

LONG = "a" * 99 + "é"  # 101 bytes: a treatment's note is at most 100 (contracts/treatments/SPEC.md)
CUT = "a" * 99
FULL = "b" * 100
T({"name": "a note of 101 bytes arrives cut to 100, never through a character",
   "site": [doc("n4", T0 - 400, eventType="Note", notes=LONG + "bc"),
            doc("n5", T0 - 300, eventType="Correction Bolus", insulin=2, notes=FULL + "b")],
   "local": [], "ledger": {"pulled": [], "pushed": {}},
   "expect": {"upsert": [{"id": pid("n4", "note"), "k": "note", "a": 0, "t": T0 - 400, "n": CUT},
                         {"id": pid("n5", "insulin"), "k": "rapid", "a": 2, "t": T0 - 300, "n": FULL}],
              "delete": [], "push": [], "remove": []}})
T({"name": "a note of 101 bytes that comes back, another app's and one of Sukrara's made longer on the site: the same, "
           "nothing is written here or there",
   "site": [doc("n4", T0 - 400, eventType="Note", notes=LONG),
            doc("x1", T0 - 120, identifier=OWN, eventType="Note", notes=FULL + "b", app="Sukrara", device=DEV)],
   "local": [{"id": pid("n4", "note"), "k": "note", "a": 0, "t": T0 - 400, "n": CUT, "u": ms(T0 - 300), "del": False},
             {"id": OWN, "k": "note", "a": 0, "t": T0 - 120, "n": FULL, "u": ms(T0 - 100), "del": False}],
   "ledger": {"pulled": [pid("n4", "note")], "pushed": {OWN: ms(T0 - 100)}},
   "expect": {"upsert": [], "delete": [], "push": [], "remove": []}})
T({"name": "a long-acting dose's note of 100 bytes comes back whole: the words before it on the site don't count",
   "site": [doc("x1", T0 - 120, identifier=OWN, eventType="Note", insulinType="long-acting",
                notes="Long-acting insulin 12 U · " + FULL, app="Sukrara", device=DEV)],
   "local": [{"id": OWN, "k": "long", "a": 12, "t": T0 - 120, "n": FULL, "u": ms(T0 - 100), "del": False}],
   "ledger": {"pulled": [], "pushed": {OWN: ms(T0 - 100)}},
   "expect": {"upsert": [], "delete": [], "push": [], "remove": []}})
T({"name": "an amount or a time no number can be: no treatment",
   "site": [doc("e1", T0 - 400, eventType="Correction Bolus", insulin=1e300),
            {"_id": "e2", "date": 1e300, "eventType": "Correction Bolus", "insulin": 2}],
   "local": [], "ledger": {"pulled": [], "pushed": {}},
   "expect": {"upsert": [], "delete": [], "push": [], "remove": []}})

for c in cases:
    c["expect"]["upsert"].sort(key=lambda e: (e["t"], e["id"]))
    for k in ("delete", "push", "remove"):
        c["expect"][k].sort()

# ---------------------------------------------------------------- the pump (devicestatus.json, treatments.json 'pump')
# Each case is built from an uploader's own documented sample or model, cited in SOURCES (times moved to PN). The pump
# read (NsPump / NightscoutPump) maps 'devicestatus' + 'treatments' + 'profile' at 'now' into what 'expect' lists:
# a subset of the read's dump (null = no pump). Expectations written by hand.
PN = T0  # the pump cases' now: 2026-10-14 17:46:40 UTC


def at(minutes):
    return PN + int(minutes * 60)


def ms_at(minutes):
    return at(minutes) * 1000


def isoz(s):
    """Loop's ISO dates: no fractional seconds."""
    return datetime.fromtimestamp(s, timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def iso_off(s, hours):
    """A local time with its offset ('2018-09-05T09:44:11-05:00'; tconnectsync writes a space for the T)."""
    from datetime import timedelta
    tz = timezone(timedelta(hours=hours))
    return datetime.fromtimestamp(s, tz).isoformat()


def tcs_time(s):
    return iso_off(s, -4).replace("T", " ")


SOURCES = {
    "aaps": "AAPS 4.0.1 https://github.com/nightscout/AndroidAPS/blob/9c8787bc00cd6c82cdd8bce87135f9073fd05c6f/ "
            "core/nssdk/src/commonMain/kotlin/app/aaps/core/nssdk/remotemodel/examples.json (its own devicestatus and "
            "treatment samples), implementation/.../pump/PumpStatusProviderImpl.kt (pump{}), core/nssdk/.../mapper/"
            "TreatmentMapper.kt and plugins/sync/.../nsclientV3/extensions/RunningModeExtension.kt (treatments)",
    "aaps34": "AAPS 3.4.2.6 https://github.com/nightscout/AndroidAPS/blob/598e2eb39c7e15876e4c42876a2162bffcb4fe5f/ "
              "pump/omnipod/dash/.../OmnipodDashPumpPlugin.kt (RESERVOIR_OVER_50_UNITS_DEFAULT = 75), issue #5572",
    "loop": "Loop 3.8.2: NightscoutKit https://github.com/LoopKit/NightscoutKit/blob/ece8646e2b51594a9ab3a693f06cb75b91386ed9/"
            "Sources/NightscoutKit/Models/ (DeviceStatus, PumpStatus, LoopStatus, Treatments/), NightscoutService "
            "https://github.com/LoopKit/NightscoutService/blob/a2723bbcb4014ac079c09c310d62484761aedf04/NightscoutServiceKit/"
            "Extensions/ (StoredDosingDecision, DoseEntry, OverrideTreament, StoredSettings: loopSettings.dosingEnabled)",
    "trio": "Trio 1.0.2 https://github.com/nightscout/Trio/blob/0b29cd53415e7f0e668677749cad8daf81c68c2f/ "
            "Trio/Sources/Models/NightscoutStatus.swift, DosingMode.swift, APS/Storage/PumpHistoryStorage.swift, "
            "OverrideStorage.swift, TempTargetsStorage.swift",
    "openaps": "oref0 https://github.com/openaps/oref0/blob/88cf032aa74ff25f69464a7d9cd601ee3940c0b3/bin/ns-status.js and "
               "tests/command-behavior.tests.sh (its fixture)",
    "tconnectsync": "tconnectsync https://github.com/jwoglom/tconnectsync/blob/96627162f7344f058e02e77bbb4461e6df5f2336/ "
                    "tconnectsync/parser/nightscout.py and tests/sync/tandemsource/ (its fixtures)",
    "glooko": "nightscout-connect https://github.com/nightscout/nightscout-connect/blob/4dde1ecdcad1fd923e69d458e5e2faa7bc78e4f1/"
              "lib/sources/glooko/ (map.js, pump-state.js, test/glooko-pump-state.test.js)",
    "xdrip": "an xDrip+ uploader's devicestatus (its phone battery only), AAPS examples.json",
}

# the profile: Nightscout's profile store (UTC; basal 0.8 / 1.0 from 06:00 / 0.8 from 22:00; target 100-110 mg/dL)
PROFILE = {
    "defaultProfile": "Default", "created_at": iso(at(-5 * 1440)), "units": "mg/dl",
    "store": {"Default": {
        "timezone": "UTC", "units": "mg/dl", "dia": 6,
        "basal": [{"time": "00:00", "value": 0.8, "timeAsSeconds": 0}, {"time": "06:00", "value": 1.0, "timeAsSeconds": 21600},
                  {"time": "22:00", "value": 0.8, "timeAsSeconds": 79200}],
        "target_low": [{"time": "00:00", "value": 100, "timeAsSeconds": 0}],
        "target_high": [{"time": "00:00", "value": 110, "timeAsSeconds": 0}],
    }},
}


def loop_profile(dosing):
    p = json.loads(json.dumps(PROFILE))
    p["enteredBy"] = "Loop"
    p["loopSettings"] = {"dosingEnabled": dosing, "dosingStrategy": "automaticBolus"}
    return p


def trio_profile():
    p = json.loads(json.dumps(PROFILE))
    p["enteredBy"] = "Trio"
    p["overridePresets"] = [{"name": "Running", "duration": 60, "percentage": 80, "target": 140}]
    return p


# ---- devicestatus documents, as each uploader writes them
def aaps_doc(t, status_t=None, pump=True, reservoir=None, **ext):
    d = {"app": "AAPS", "date": ms(t), "device": "openaps://Google Pixel 8", "uploaderBattery": 74, "isCharging": False,
         "openaps": {"iob": {"iob": 1.21, "basaliob": 0.18, "activity": 0.011, "time": iso(t - 2)}}}
    if pump:
        d["pump"] = {"clock": iso(t), "battery": {}, "status": {"status": "Closed Loop", "timestamp": iso(status_t or t)},
                     "extended": dict({"Version": "4.0.1-9c8787bc00", "ActiveProfile": "Default"}, **ext)}
        if reservoir is not None:
            d["pump"]["reservoir"] = reservoir
            # a pod above what it measures (AAPS 4.0.1, PumpStatusProviderImpl)
            if reservoir == 50:
                d["pump"]["reservoir_display_override"] = "50+ U"
    else:
        d["pump"] = {}
    return d


def loop_doc(t, device="loop://iPhone", iob=1.21, **pump):
    p = {"clock": isoz(t), "pumpID": "1F0B3A21", "manufacturer": "Insulet", "model": "Dash", "suspended": False,
         "bolusing": False, "secondsFromGMT": 0}
    p.update(pump)
    return {"device": device, "created_at": isoz(t), "pump": p,
            "uploader": {"name": "iPhone", "timestamp": isoz(t), "battery": 74},
            "loop": {"name": "Loop", "version": "3.8.2", "timestamp": isoz(t), "iob": {"timestamp": isoz(t), "iob": iob},
                     "cob": {"timestamp": isoz(t), "cob": 12},
                     "enacted": {"rate": 1.35, "duration": 30, "timestamp": isoz(t - 2), "received": True, "bolusVolume": 0.3}},
            "override": {"timestamp": isoz(t), "active": False}}


def trio_doc(t, mode="closed", iob=1.21):
    return {"device": "Trio", "created_at": iso(t),
            "openaps": {"iob": {"iob": iob, "activity": 0.011, "basaliob": 0.18, "bolusiob": 1.03, "time": iso(t)},
                        "version": "1.0.2", "recommendedBolus": 0, "dosingMode": mode},
            "pump": {"clock": iso(t + 1), "battery": {"percent": 100, "string": "normal", "display": False},
                     "status": {"status": "normal", "bolusing": False, "suspended": False, "timestamp": iso(t - 48)},
                     "bolusIncrement": 0.05},
            "uploader": {"battery": 74, "isCharging": False}}


def xdrip_doc(t):
    return {"device": "xDrip-LimiTTer", "created_at": iso(t), "uploader": {"battery": 60}}


LOOP_INFO = {"model": "omnipod", "algorithm": "phone", "liveRate": True, "separatesAutoBoluses": True, "sendsIob": True,
             "sendsMinus": True, "sendsMax": False, "liveBolus": False, "rank": "online", "everyS": 300, "delayS": 60,
             "bolusWindowMin": None}

pump_status = []
S = pump_status.append

S({"name": "AAPS's own sample (examples.json, a Dana): its pump's last contact, a zero temp it leaves its rate out of, "
          "net active insulin, the phone's battery; no running mode sent: automation unknown",
   "source": "aaps",
   "devicestatus": [{
       "_id": "635abf2069a34517e83768cd", "created_at": iso(at(-1)), "device": "openaps://samsung SM-G970F",
       "pump": {"battery": {"percent": 100}, "status": {"status": "normal", "timestamp": iso(at(-1) - 578)},
                "extended": {"Version": "3.1.0.3-dev-c-nscv3-8da78d7351-2022.10.25-19:56", "LastBolus": "10/27/22 18:40",
                             "LastBolusAmount": 0.35, "TempBasalAbsoluteRate": 0, "TempBasalStart": "10/27/22 18:50",
                             "TempBasalRemaining": 24, "BaseBasalRate": 1, "ActiveProfile": "LocalProfile1"},
                "reservoir": 191, "clock": iso(at(-1))},
       "openaps": {"suggested": {"temp": "absolute", "bg": 72, "tick": -6, "eventualBG": 4, "COB": 0, "IOB": 0.052,
                                 "reason": "COB: 0, Dev: -66, BGI: -0.88, ISF: 2.0, Target: 6.0; no action required",
                                 "timestamp": iso(at(-1))},
                   "iob": {"iob": 0.052, "basaliob": 0.052, "activity": 0.0049, "time": iso(at(-1))}},
       "uploaderBattery": 100,
       "configuration": {"insulin": 5, "sensitivity": 2, "pump": "DanaR", "version": "3.1.0.3-dev-c-nscv3"},
       "mills": ms(at(-1))}],
   "treatments": [], "profile": None,
   "expect": {"uploader": "aaps",
              "info": dict(LOOP_INFO, model="dana"),
              "status": {"t": at(-1) - 578,
                         "automation": {"state": "unknown", "name": None, "since": None, "t": at(-1)},
                         "delivery": {"kind": "automated", "why": None, "rate": 0, "until": at(-1) - 578 + 24 * 60, "t": at(-1) - 578},
                         "iob": {"units": 0.052, "counts": "net", "t": at(-1)},
                         "insulin": {"units": 191, "atLeast": None, "t": at(-1) - 578},
                         "battery": {"pct": 100, "charging": None, "t": at(-1) - 578},
                         "controller": {"pct": 100, "charging": None, "t": at(-1)}},
              "iob": [[at(-1), 0.052]], "doses": [], "intervals": [], "modes": [], "parts": []}})

S({"name": "AAPS 4.0.1 on an Omnipod DASH above 50 U ('50+ U'), closed loop by its running mode (OpenAPS Offline): "
          "a temp it set, its time left; a pod's empty battery left out",
   "source": "aaps",
   "devicestatus": [aaps_doc(at(-1), status_t=at(-1.8), reservoir=50, TempBasalAbsoluteRate=1.35, TempBasalRemaining=25, BaseBasalRate=0.9)],
   "treatments": [{"identifier": "rm-closed", "eventType": "OpenAPS Offline", "date": ms_at(-2 * 1440), "utcOffset": 120,
                   "app": "AAPS", "isValid": True, "duration": 0, "originalDuration": 0, "reason": "OTHER",
                   "mode": "CLOSED_LOOP", "autoForced": False, "pumpType": "OMNIPOD_DASH", "pumpSerial": "4241234"}],
   "profile": None,
   "expect": {"uploader": "aaps", "info": LOOP_INFO,
              "status": {"t": at(-1.8),
                         "automation": {"state": "automatic", "name": "Closed loop", "since": at(-2 * 1440), "t": at(-1)},
                         "delivery": {"kind": "automated", "why": None, "rate": 1.35, "until": at(-1.8) + 25 * 60, "t": at(-1.8)},
                         "iob": {"units": 1.21, "counts": "net", "t": at(-1) - 2},
                         "insulin": {"units": None, "atLeast": 50, "t": at(-1.8)},
                         "battery": None,
                         "controller": {"pct": 74, "charging": False, "t": at(-1)}}}})

d75 = aaps_doc(at(-1), TempBasalAbsoluteRate=0.8, TempBasalRemaining=10)
d75["pump"]["reservoir"] = 75
S({"name": "AAPS before 4.0.1 sent a pod's stand-in 75 U: a pod measures up to 50, so it reads 'at least 50' (Omnipod's rule)",
   "source": "aaps34",
   "devicestatus": [d75],
   "treatments": [{"identifier": "smb-pod", "eventType": "Correction Bolus", "date": ms_at(-30), "app": "AAPS",
                   "isValid": True, "insulin": 0.2, "type": "SMB", "pumpType": "OMNIPOD_DASH"}],
   "profile": None,
   "expect": {"uploader": "aaps", "status": {"insulin": {"units": None, "atLeast": 50, "t": at(-1)}}}})

S({"name": "AAPS sends pump {} once its pump is over an hour out of touch: the last contact it said stands, nothing else is known",
   "source": "aaps",
   "devicestatus": [aaps_doc(at(-70), status_t=at(-71), TempBasalAbsoluteRate=1.0, TempBasalRemaining=5),
                    aaps_doc(at(-1), pump=False)],
   "treatments": [], "profile": None,
   "expect": {"uploader": "aaps", "status": {"t": at(-71), "insulin": None, "battery": None,
                                             "controller": {"pct": 74, "charging": False, "t": at(-1)}}}})

S({"name": "Loop 3.8.2 on an OmniBLE pod above 50 U: no reservoir from an Insulet pump is 'at least 50' (Nightscout's rule); "
          "its enacted temp shows in open loop too, so without its profile automation is unknown",
   "source": "loop",
   "devicestatus": [loop_doc(at(-1))], "treatments": [], "profile": None,
   "expect": {"uploader": "loop", "info": LOOP_INFO,
              "status": {"t": at(-1), "model": "omnipod",
                         "automation": {"state": "unknown", "name": None, "since": None, "t": at(-1)},
                         "delivery": None,
                         "iob": {"units": 1.21, "counts": "net", "t": at(-1)},
                         "insulin": {"units": None, "atLeast": 50, "t": at(-1)},
                         "battery": None,
                         "controller": {"pct": 74, "charging": None, "t": at(-1)}},
              "iob": [[at(-1), 1.21]]}})

S({"name": "numbers nothing can be (a reservoir, a battery, a time left, a temp's length): each as if it weren't sent",
   "source": "aaps",
   "devicestatus": [aaps_doc(at(-1), reservoir=1e300, TempBasalRemaining=1e300, BaseBasalRate=0.9)],
   "treatments": [{"_id": "z1", "created_at": iso(at(-20)), "eventType": "Temp Basal", "absolute": 1.2,
                   "durationInMilliseconds": 1e300, "duration": 1e300, "app": "AAPS"}],
   "profile": None,
   "expect": {"uploader": "aaps", "status": {"insulin": None, "delivery": {"kind": "scheduled", "rate": 0.9}}}})

S({"name": "Loop's profile says closed loop (loopSettings.dosingEnabled): automatic since the profile was saved; a Medtronic's "
          "reservoir and battery",
   "source": "loop",
   "devicestatus": [loop_doc(at(-1), manufacturer="Medtronic", model="723", reservoir=112.5, battery={"percent": 64})], "treatments": [], "profile": loop_profile(True),
   "expect": {"uploader": "loop", "info": dict(LOOP_INFO, model="minimed"),
              "status": {"automation": {"state": "automatic", "name": "Closed loop", "since": at(-5 * 1440), "t": at(-1)},
                         "insulin": {"units": 112.5, "atLeast": None, "t": at(-1)},
                         "battery": {"pct": 64, "charging": None, "t": at(-1)}}}})

S({"name": "Loop's profile says open loop: manual",
   "source": "loop",
   "devicestatus": [loop_doc(at(-1))], "treatments": [], "profile": loop_profile(False),
   "expect": {"uploader": "loop",
              "status": {"automation": {"state": "manual", "name": "Open loop", "since": at(-5 * 1440), "t": at(-1)}}}})

S({"name": "Loop suspended: pump.suspended and its suspend (a Temp Basal with reason suspend): suspended by her until its set end",
   "source": "loop",
   "devicestatus": [loop_doc(at(-1), suspended=True)],
   "treatments": [{"_id": "loop-suspend", "eventType": "Temp Basal", "created_at": isoz(at(-15)), "timestamp": isoz(at(-15)),
                   "enteredBy": "loop://iPhone", "temp": "absolute", "rate": 0, "absolute": 0, "duration": 14.5,
                   "automatic": False, "reason": "suspend", "syncIdentifier": "5d1c"}],
   "profile": None,
   "expect": {"uploader": "loop",
              "status": {"automation": {"state": "unknown", "name": None, "since": None, "t": at(-1)},
                         "delivery": {"kind": "suspended", "why": "person", "rate": 0, "until": at(-0.5), "t": at(-1)}}}})

S({"name": "Trio closed loop (its raw dosingMode, since the first status that said it); a pod: no battery (display false), "
          "no reservoir above 50 and no maker said: insulin unknown",
   "source": "trio",
   "devicestatus": [trio_doc(at(-15), mode="open", iob=0.9), trio_doc(at(-10), iob=1.0), trio_doc(at(-5), iob=1.1), trio_doc(at(-1))],
   "treatments": [], "profile": None,
   "expect": {"uploader": "trio", "info": dict(LOOP_INFO, model=None),
              "status": {"t": at(-1) + 1,
                         "automation": {"state": "automatic", "name": "Closed loop", "since": at(-10), "t": at(-1)},
                         "iob": {"units": 1.21, "counts": "net", "t": at(-1)},
                         "insulin": None, "battery": None,
                         "controller": {"pct": 74, "charging": False, "t": at(-1)}},
              "iob": [[at(-15), 0.9], [at(-10), 1.0], [at(-5), 1.1], [at(-1), 1.21]]}})

S({"name": "Trio's low glucose suspend: automation limited, its own words",
   "source": "trio",
   "devicestatus": [trio_doc(at(-1), mode="lowGlucoseSuspend")], "treatments": [], "profile": None,
   "expect": {"uploader": "trio",
              "status": {"automation": {"state": "limited", "name": "Low glucose suspend", "since": at(-1), "t": at(-1)}}}})

S({"name": "Trio's open loop: manual",
   "source": "trio",
   "devicestatus": [trio_doc(at(-1), mode="open")], "treatments": [], "profile": None,
   "expect": {"uploader": "trio",
              "status": {"automation": {"state": "manual", "name": "Open loop", "since": at(-1), "t": at(-1)}}}})

S({"name": "an OpenAPS rig (oref0's own fixture): the pump's local clock, a Medtronic battery in volts only (no level said), "
          "its reservoir; it enacted lately: automatic",
   "source": "openaps",
   "devicestatus": [{
       "device": "openaps://edison", "created_at": iso(at(-1)),
       "openaps": {"iob": {"iob": -0.154, "activity": -0.0007, "basaliob": -0.259, "bolusiob": 0.105, "timestamp": iso(at(-2)),
                           "mills": ms_at(-2)},
                   "suggested": {"temp": "absolute", "bg": 124, "tick": "+15", "eventualBG": 202, "rate": 0.13, "duration": 30,
                                 "units": 0.2, "reason": "COB: 0, Dev: 89; setting 30m low temp of 0.13U/h. Microbolusing 0.2U."},
                   "enacted": {"temp": "absolute", "bg": 124, "rate": 0.13, "duration": 30, "units": 0.2, "received": True,
                               "timestamp": iso(at(-1.5))},
                   "version": "0.7.1"},
       "pump": {"clock": iso_off(at(-1.2), -5), "battery": {"voltage": 1.56, "string": "normal"}, "reservoir": 51.05,
                "status": {"status": "normal", "bolusing": True, "suspended": False, "timestamp": iso(at(-1.2))}},
       "uploader": {"battery": 50}}],
   "treatments": [], "profile": None,
   "expect": {"uploader": "openaps", "info": dict(LOOP_INFO, model=None),
              "status": {"t": at(-1.2),
                         "automation": {"state": "automatic", "name": "Closed loop", "since": None, "t": at(-1)},
                         "iob": {"units": -0.154, "counts": "net", "t": at(-2)},
                         "insulin": {"units": 51.05, "atLeast": None, "t": at(-1.2)},
                         "battery": None,
                         "controller": {"pct": 50, "charging": None, "t": at(-1)}}}})

S({"name": "the newest per device: an xDrip+ uploader newer than the loop says nothing of the pump; another loop phone's old "
          "status is not this one's series",
   "source": "loop",
   "devicestatus": [loop_doc(at(-12), device="loop://iPad", iob=3.0), loop_doc(at(-6), iob=1.0), loop_doc(at(-1)),
                    xdrip_doc(at(-0.5))],
   "treatments": [], "profile": None,
   "expect": {"uploader": "loop", "status": {"t": at(-1)}, "iob": [[at(-6), 1.0], [at(-1), 1.21]]}})

S({"name": "tconnectsync (Tandem, Control-IQ on the pump): its battery once a day in a devicestatus of its own, its events "
          "hours late; no active insulin, no live rate, Control-IQ's state unknown",
   "source": "tconnectsync",
   "devicestatus": [{"created_at": tcs_time(at(-360)), "device": "Pump (tconnectsync)",
                     "pump": {"clock": tcs_time(at(-360)), "battery": {"status": "55%", "percent": 55, "voltage": 3.83}},
                     "pump_event_id": "1046436"}],
   "treatments": [{"eventType": "Temp Basal", "reason": "Algorithm", "duration": 5.0, "absolute": 1.28, "rate": 1.28,
                   "created_at": tcs_time(at(-90)), "carbs": None, "insulin": None, "enteredBy": "Pump (tconnectsync)",
                   "pump_event_id": "441311", "_id": "tcs-1"}],
   "profile": None,
   "expect": {"uploader": "tconnectsync",
              "info": {"model": "tandem", "algorithm": "pump", "liveRate": False, "separatesAutoBoluses": True,
                       "sendsIob": False, "sendsMinus": False, "sendsMax": False, "liveBolus": False, "rank": "online",
                       "everyS": 900, "delayS": 3600, "bolusWindowMin": 60},
              "status": {"t": at(-90),
                         "automation": {"state": "unknown", "name": None, "since": None, "t": at(-360)},
                         "iob": None, "insulin": None,
                         "battery": {"pct": 55, "charging": None, "t": at(-360)},
                         "controller": None},
              "iob": []}})

S({"name": "Glooko through nightscout-connect: its active insulin is a bolus's old snapshot, not sent as live; Omnipod 5's "
          "algorithm runs on the pod",
   "source": "glooko",
   "devicestatus": [{"device": "nightscout-connect-glooko", "created_at": iso(at(-40)),
                     "pump": {"clock": iso(at(-40)), "iob": {"iob": 2.35, "timestamp": iso(at(-40))}}}],
   "treatments": [], "profile": None,
   "expect": {"uploader": "glooko",
              "info": {"model": "omnipod_5", "algorithm": "pump", "liveRate": False, "separatesAutoBoluses": False,
                       "sendsIob": False, "sendsMinus": False, "sendsMax": False, "liveBolus": False, "rank": "online",
                       "everyS": 3600, "delayS": 2400, "bolusWindowMin": None},
              "status": {"t": at(-40), "iob": None}, "iob": []}})

S({"name": "no pump: only an xDrip+ uploader's battery", "source": "xdrip",
   "devicestatus": [xdrip_doc(at(-1))], "treatments": [], "profile": None, "expect": None})

S({"name": "no pump now: a loop's last status four days ago", "source": "loop",
   "devicestatus": [loop_doc(at(-4 * 1440))], "treatments": [], "profile": None, "expect": None})

# ---- treatments
pump_tx = []
X = pump_tx.append
AAPS_NOW = aaps_doc(at(-1))
LOOP_NOW = loop_doc(at(-1))
TRIO_NOW = trio_doc(at(-1))


def v3(identifier, minutes, event, **kw):
    d = {"identifier": identifier, "eventType": event, "date": ms_at(minutes), "utcOffset": 120, "app": "AAPS", "isValid": True}
    d.update(kw)
    return d


def loop_tx(_id, minutes, event, **kw):
    d = {"_id": _id, "eventType": event, "created_at": isoz(at(minutes)), "timestamp": isoz(at(minutes)),
         "enteredBy": "loop://iPhone"}
    d.update(kw)
    return d


def trio_tx(_id, minutes, event, **kw):
    d = {"_id": _id, "eventType": event, "created_at": iso(at(minutes)), "enteredBy": "Trio"}
    d.update(kw)
    return d


def tcs(_id, minutes, event, **kw):
    d = {"_id": _id, "eventType": event, "created_at": tcs_time(at(minutes)), "enteredBy": "Pump (tconnectsync)",
         "pump_event_id": _id}
    d.update(kw)
    return d


def glk(identifier, minutes, event, **kw):
    d = {"identifier": identifier, "eventType": event, "eventTime": iso(at(minutes)), "created_at": iso(at(minutes)),
         "enteredBy": "nightscout-connect-glooko", "glookoGuid": identifier}
    d.update(kw)
    return d


def iv(kind, start, end, rate=None, expectedEnd=None, percent=None, why=None):
    return {"kind": kind, "start": start, "end": end, "expectedEnd": expectedEnd, "rate": rate, "percent": percent, "why": why}


def mode(_id, kind, name, start, expectedEnd=None, end=None, target=None, percent=None, by="person"):
    return {"id": "ns-" + _id, "kind": kind, "name": name, "target": target, "percent": percent, "start": start,
            "expectedEnd": expectedEnd, "end": end, "by": by}


X({"name": "AAPS: an SMB (Correction Bolus, type SMB) is an automatic dose; a Meal Bolus is hers (a treatment, not here)",
   "source": "aaps", "devicestatus": [AAPS_NOW], "profile": None,
   "treatments": [v3("smb-1", -20, "Correction Bolus", insulin=0.25, type="SMB", isBasalInsulin=False, pumpType="DANA_I"),
                  v3("meal-1", -40, "Meal Bolus", insulin=4.0, type="NORMAL", pumpType="DANA_I")],
   "expect": {"doses": [[at(-20), 0.25, True]]}})

X({"name": "AAPS temp basals: its rate is absolute (a percent temp keeps its 70 %), the gaps at the profile's basal, a zero "
          "temp it leaves out of pump.extended still runs (its time left)",
   "source": "aaps",
   "devicestatus": [aaps_doc(at(-1), TempBasalRemaining=40, BaseBasalRate=1.0)], "profile": PROFILE,
   "treatments": [v3("tb-1", -120, "Temp Basal", rate=1.5, absolute=1.5, duration=30, durationInMilliseconds=1800000, type="NORMAL"),
                  v3("tb-2", -60, "Temp Basal", rate=0.7, percent=-30, duration=30, durationInMilliseconds=1800000, type="NORMAL"),
                  v3("tb-3", -20, "Temp Basal", rate=0, absolute=0, duration=60, durationInMilliseconds=3600000, type="NORMAL")],
   "expect": {"intervals": [iv("automated", at(-120), at(-90), 1.5, at(-90)),
                            iv("scheduled", at(-90), at(-60), 1.0),
                            iv("automated", at(-60), at(-30), 0.7, at(-30), percent=70),
                            iv("scheduled", at(-30), at(-20), 1.0),
                            iv("automated", at(-20), None, 0, at(40))],
              "status": {"delivery": {"kind": "automated", "why": None, "rate": 0, "until": at(-1) + 40 * 60, "t": at(-1)}}}})

X({"name": "Loop temp basals: the loop's own are automated, a cancel (duration 0) goes back to the profile's basal, its "
          "suspend (reason suspend) stops it",
   "source": "loop", "devicestatus": [LOOP_NOW], "profile": loop_profile(True),
   "treatments": [loop_tx("tb-a", -50, "Temp Basal", temp="absolute", rate=1.35, absolute=1.35, duration=30, amount=0.23, automatic=True),
                  loop_tx("tb-b", -40, "Temp Basal", temp="absolute", rate=0, absolute=0, duration=0, automatic=True),
                  loop_tx("tb-c", -25, "Temp Basal", temp="absolute", rate=0, absolute=0, duration=10, automatic=False, reason="suspend")],
   "expect": {"intervals": [iv("automated", at(-50), at(-40), 1.35, at(-20)),
                            iv("scheduled", at(-40), at(-25), 1.0),
                            iv("suspended", at(-25), at(-15), 0, at(-15), why="person"),
                            iv("scheduled", at(-15), None, 1.0)],
              "status": {"automation": {"state": "automatic", "name": "Closed loop", "since": at(-5 * 1440), "t": at(-1)},
                         "delivery": {"kind": "scheduled", "why": None, "rate": 1.0, "until": None, "t": at(-1)}}}})

zoned = json.loads(json.dumps(PROFILE))
zoned["store"]["Default"]["timezone"] = "Europe/Madrid"
zoned["store"]["Default"]["basal"] = [{"time": "00:00", "value": 0.8, "timeAsSeconds": 0},
                                      {"time": "06:00", "value": 1.0, "timeAsSeconds": 21600},
                                      {"time": "19:30", "value": 1.2, "timeAsSeconds": 70200}]
X({"name": "the profile's basal in its own time zone: a scheduled stretch splits where the schedule changes (19:30 in Madrid)",
   "source": "loop", "devicestatus": [LOOP_NOW], "profile": zoned,
   "treatments": [loop_tx("tb-z", -30, "Temp Basal", temp="absolute", rate=0, absolute=0, duration=0, automatic=True)],
   "expect": {"intervals": [iv("scheduled", at(-30), PN - 1000, 1.0), iv("scheduled", PN - 1000, None, 1.2)]}})

X({"name": "a percent temp a person entered in the careportal (no rate): the profile's basal changed by its percent, a manual temp",
   "source": "trio", "devicestatus": [TRIO_NOW], "profile": PROFILE,
   "treatments": [{"_id": "cp-1", "eventType": "Temp Basal", "created_at": iso(at(-10)), "enteredBy": "Maria", "percent": -30,
                   "duration": 30}],
   "expect": {"intervals": [iv("temp", at(-10), None, 0.7, at(20), percent=70)]}})

X({"name": "AAPS running modes: a disconnect (and its emulated suspend) over the closed loop: a pause, the loop off until it ends",
   "source": "aaps", "devicestatus": [AAPS_NOW], "profile": None,
   "treatments": [v3("rm-closed", -2 * 1440, "OpenAPS Offline", duration=0, originalDuration=0, reason="OTHER", mode="CLOSED_LOOP", autoForced=False),
                  v3("rm-disc", -20, "OpenAPS Offline", duration=60, durationInMilliseconds=3600000, originalDuration=3600000,
                     reason="OTHER", mode="DISCONNECTED_PUMP", autoForced=False),
                  v3("tb-susp", -20, "Temp Basal", rate=0, absolute=0, duration=60, durationInMilliseconds=3600000, type="EMULATED_PUMP_SUSPEND")],
   "expect": {"status": {"automation": {"state": "off", "name": "Pump disconnected", "since": at(-20), "t": at(-1)},
                         "delivery": {"kind": "suspended", "why": "person", "rate": 0, "until": at(40), "t": at(-1)}},
              "modes": [mode("rm-disc", "pause", "Pump disconnected", at(-20), expectedEnd=at(40))],
              "intervals": [iv("suspended", at(-20), None, 0, at(40), why="person")]}})

X({"name": "AAPS running modes: LGS is automation limited and lasts; a loop suspend for 30 min over it is a manual stretch "
          "that ends at its set end, the LGS still running",
   "source": "aaps", "devicestatus": [AAPS_NOW], "profile": None,
   "treatments": [v3("rm-lgs", -180, "OpenAPS Offline", duration=0, originalDuration=0, reason="OTHER", mode="CLOSED_LOOP_LGS", autoForced=False),
                  v3("rm-sus", -30, "OpenAPS Offline", duration=30, durationInMilliseconds=1800000, originalDuration=1800000,
                     reason="OTHER", mode="SUSPENDED_BY_USER", autoForced=False)],
   "expect": {"status": {"automation": {"state": "limited", "name": "LGS", "since": at(-180), "t": at(-1)}},
              "modes": [mode("rm-lgs", "limited", "LGS", at(-180)),
                        mode("rm-sus", "manual", "Loop suspended", at(-30), expectedEnd=PN, end=PN)]}})

X({"name": "AAPS temporary targets (mg/dL): Activity is less insulin with its target, Eating Soon more, a Custom one by the "
          "profile's target (higher: less); a cancel (duration 0) ends the one before",
   "source": "aaps", "devicestatus": [AAPS_NOW], "profile": PROFILE,
   "treatments": [v3("tt-custom", -180, "Temporary Target", duration=30, durationInMilliseconds=1800000, targetBottom=120, targetTop=120, units="mg/dl", reason="Custom"),
                  v3("tt-act", -50, "Temporary Target", duration=60, durationInMilliseconds=3600000, targetBottom=140, targetTop=140, units="mg/dl", reason="Activity"),
                  v3("tt-cancel", -30, "Temporary Target", duration=0, durationInMilliseconds=0, targetBottom=0, targetTop=0, units="mg/dl", reason="Custom"),
                  v3("tt-eat", -20, "Temporary Target", duration=45, durationInMilliseconds=2700000, targetBottom=90, targetTop=90, units="mg/dl", reason="Eating Soon")],
   "expect": {"modes": [mode("tt-custom", "less", "Custom", at(-180), expectedEnd=at(-150), end=at(-150), target=120),
                        mode("tt-act", "less", "Activity", at(-50), expectedEnd=at(10), end=at(-30), target=140),
                        mode("tt-eat", "more", "Eating Soon", at(-20), expectedEnd=at(25), target=90)]}})

X({"name": "Loop overrides: the insulin factor says the direction and the percent (0.7 = 70 %), Pre-Meal is more insulin, "
          "an indefinite one runs until it's ended",
   "source": "loop", "devicestatus": [LOOP_NOW], "profile": loop_profile(True),
   "treatments": [{"_id": "ov-run", "eventType": "Temporary Override", "created_at": isoz(at(-360)), "timestamp": isoz(at(-360)),
                   "enteredBy": "Loop", "reason": "🏃 Running", "duration": 60, "insulinNeedsScaleFactor": 0.7, "correctionRange": [140, 160]},
                  {"_id": "ov-meal", "eventType": "Temporary Override", "created_at": isoz(at(-240)), "timestamp": isoz(at(-240)),
                   "enteredBy": "Loop", "reason": "Pre-Meal", "duration": 60, "insulinNeedsScaleFactor": 1.0, "correctionRange": [80, 80]},
                  {"_id": "ov-sick", "eventType": "Temporary Override", "created_at": isoz(at(-30)), "timestamp": isoz(at(-30)),
                   "enteredBy": "Loop", "reason": "🤒 Sick day", "durationType": "indefinite", "insulinNeedsScaleFactor": 1.2}],
   "expect": {"modes": [mode("ov-run", "less", "🏃 Running", at(-360), expectedEnd=at(-300), end=at(-300), target=150, percent=70),
                        mode("ov-meal", "more", "Pre-Meal", at(-240), expectedEnd=at(-180), end=at(-180), target=80),
                        mode("ov-sick", "more", "🤒 Sick day", at(-30), percent=120)]}})

X({"name": "Trio: a temporary target named in its notes; an override goes up as Exercise, its preset in the profile gives "
          "its percent and target, an open-ended one is 43 200 min; PumpSuspend / PumpResume notes are a suspend",
   "source": "trio", "devicestatus": [TRIO_NOW], "profile": trio_profile(),
   "treatments": [trio_tx("tt-trio", -120, "Temporary Target", duration=60, notes="Activity", targetTop=140, targetBottom=140),
                  trio_tx("ex-run", -50, "Exercise", duration=60, notes="Running"),
                  trio_tx("ex-custom", -20, "Exercise", duration=43200, notes="Custom Override"),
                  trio_tx("n-sus", -15, "Note", notes="PumpSuspend"),
                  trio_tx("n-res", -5, "Note", notes="PumpResume")],
   "expect": {"modes": [mode("tt-trio", "less", "Activity", at(-120), expectedEnd=at(-60), end=at(-60), target=140),
                        mode("ex-run", "less", "Running", at(-50), expectedEnd=at(10), target=140, percent=80),
                        mode("ex-custom", "less", "Custom Override", at(-20))],
              "intervals": [iv("suspended", at(-15), at(-5), 0)]}})

X({"name": "AAPS profile switch: 80 % for 2 h is less insulin; at 100 % or with no duration it isn't a mode",
   "source": "aaps", "devicestatus": [AAPS_NOW], "profile": None,
   "treatments": [v3("ps-80", -60, "Profile Switch", profile="Default(80%)", originalProfileName="Default", percentage=80,
                     timeshift=0, duration=120, durationInMilliseconds=7200000),
                  v3("ps-100", -180, "Profile Switch", profile="Default", percentage=100, timeshift=0, duration=0),
                  v3("ps-120", -240, "Profile Switch", profile="Default(120%)", percentage=120, timeshift=0, duration=0)],
   "expect": {"modes": [mode("ps-80", "less", "Profile switch", at(-60), expectedEnd=at(60), percent=80)]}})

X({"name": "tconnectsync: every basal segment by what set it (the profile, Control-IQ, a suspend before a low until the "
          "resume), Control-IQ's Automatic Bolus a dose and a bolus she gave not, Sleep and an Exercise not ended yet, the "
          "cartridge and the cannula filled",
   "source": "tconnectsync", "devicestatus": [], "profile": None,
   "treatments": [tcs("10", -180, "Temp Basal", reason="Profile", duration=30.0, absolute=0.8, rate=0.8, carbs=None, insulin=None),
                  tcs("11", -150, "Temp Basal", reason="Algorithm", duration=60.0, absolute=1.28, rate=1.28, carbs=None, insulin=None),
                  tcs("12", -90, "Basal Suspension", reason="AutoSuspendByPlgs", notes="AutoSuspendByPlgs"),
                  tcs("13", -75, "Basal Resume", reason="Basal resumed", notes="Basal resumed"),
                  tcs("14", -75, "Temp Basal", reason="Algorithm", duration=75.0, absolute=0.9, rate=0.9, carbs=None, insulin=None),
                  tcs("15", -70, "Combo Bolus", carbs=0, insulin=1.1, notes="Automatic Bolus"),
                  tcs("16", -120, "Combo Bolus", carbs=15, insulin=3.14, notes="BLE Standard Bolus", glucose="131"),
                  tcs("17", -600, "Sleep", reason="Sleep (Manual)", notes="Sleep (Manual)", duration=300.0),
                  tcs("18", -20, "Exercise", reason="Exercise - Not Ended", notes="Exercise - Not Ended", duration=20.0),
                  tcs("19", -2 * 1440, "Site Change", reason="Cannula Filled (0.3u primed)", notes="Cannula Filled (0.3u primed)"),
                  tcs("20", -2 * 1440 - 10, "Insulin Change", reason="Cartridge Filled (180u filled)", notes="Cartridge Filled (180u filled)")],
   "expect": {"uploader": "tconnectsync",
              "status": {"t": at(-20),
                         "delivery": {"kind": "automated", "why": None, "rate": 0.9, "until": PN, "t": at(-20)}},
              "doses": [[at(-70), 1.1, True]],
              "intervals": [iv("scheduled", at(-180), at(-150), 0.8, at(-150)),
                            iv("automated", at(-150), at(-90), 1.28, at(-90)),
                            iv("suspended", at(-90), at(-75), 0, why="low"),
                            iv("automated", at(-75), PN, 0.9, PN),
                            iv("scheduled", PN, None)],
              "modes": [mode("17", "sleep", "Sleep (Manual)", at(-600), expectedEnd=at(-300), end=at(-300)),
                        mode("18", "less", "Exercise", at(-20))],
              "parts": [{"kind": "insulin", "look": None, "type": None, "lifeDays": None, "start": at(-2 * 1440 - 10), "by": "pump"},
                        {"kind": "site", "look": None, "type": None, "lifeDays": None, "start": at(-2 * 1440), "by": "pump"}]}})

X({"name": "Glooko (nightscout-connect, Omnipod 5): limited and activity modes from its pump-state notes, automated "
          "delivery paused before a low, its delivered basal, the pod's activation (a pod: 3 days)",
   "source": "glooko", "devicestatus": [], "profile": None,
   "treatments": [glk("ps-lim", -150, "Note", duration=60, notes="Automated delivery (limited mode)", glookoSource="pump-state",
                      glookoPumpState={"state": "automated", "mode": "limited", "sourceSeries": "basalBarAutomated", "end": iso(at(-90)), "historical": True}),
                  glk("ps-act", -90, "Note", duration=20, notes="Automated delivery (activity mode)", glookoSource="pump-state",
                      glookoPumpState={"state": "automated", "mode": "activity", "sourceSeries": "basalBarAutomated", "end": iso(at(-70)), "historical": True}),
                  glk("ps-pause", -60, "Note", duration=30, notes="Automated delivery paused", glookoSource="pump-state",
                      glookoPumpState={"state": "paused", "mode": "automatic", "sourceSeries": "basalBarAutomatedSuspend", "end": iso(at(-30)), "historical": True}),
                  glk("bas-1", -30, "Temp Basal", absolute=0.6, rate=0.6, duration=30, glookoBasalType="delivered", notes="Glooko: Delivered basal"),
                  glk("pod-1", -1440, "Site Change", notes="Glooko: pod_activating")],
   "expect": {"uploader": "glooko",
              "status": {"t": at(-30), "automation": {"state": "automatic", "name": "Automated mode", "since": at(-60), "t": at(-30)}},
              "modes": [mode("ps-lim", "limited", "Limited", at(-150), expectedEnd=at(-90), end=at(-90)),
                        mode("ps-act", "less", "Activity", at(-90), expectedEnd=at(-70), end=at(-70))],
              "intervals": [iv("suspended", at(-60), at(-30), 0, why="low"),
                            iv("automated", at(-30), PN, 0.6, PN),
                            iv("scheduled", PN, None)],
              "parts": [{"kind": "site", "look": "pod", "type": "omnipod-5", "lifeDays": 3, "start": at(-1440), "by": "pump"}]}})

X({"name": "an Exercise she logged in the careportal on a Loop site is her exercise, not a mode",
   "source": "loop", "devicestatus": [LOOP_NOW], "profile": None,
   "treatments": [{"_id": "ex-her", "eventType": "Exercise", "created_at": iso(at(-60)), "enteredBy": "Maria", "duration": 30, "notes": "Bike"}],
   "expect": {"modes": []}})

X({"name": "Loop's pod activation is the pod's site (3 days, the pump's own event)",
   "source": "loop", "devicestatus": [LOOP_NOW], "profile": None,
   "treatments": [loop_tx("site-pod", -2 * 1440, "Site Change", notes="Pod Activated")],
   "expect": {"parts": [{"kind": "site", "look": "pod", "type": None, "lifeDays": 3, "start": at(-2 * 1440), "by": "pump"}]}})

X({"name": "AAPS on a Dana: a Site Change she logged in the careportal is a set of a life not known (My infusion sets says it); the "
          "insulin and the battery changed in AAPS",
   "source": "aaps", "devicestatus": [AAPS_NOW], "profile": None,
   "treatments": [{"_id": "site-her", "eventType": "Site Change", "created_at": iso(at(-1440)), "enteredBy": "careportal"},
                  v3("ins-1", -1440, "Insulin Change", pumpType="DANA_I"),
                  v3("bat-1", -10 * 1440, "Pump Battery Change", pumpType="DANA_I")],
   "expect": {"parts": [{"kind": "battery", "look": None, "type": None, "lifeDays": None, "start": at(-10 * 1440), "by": "pump"},
                        {"kind": "site", "look": None, "type": None, "lifeDays": None, "start": at(-1440), "by": "person"},
                        {"kind": "insulin", "look": None, "type": None, "lifeDays": None, "start": at(-1440), "by": "pump"}]}})

WINDOW_TX = [v3("tb-old", -1500, "Temp Basal", rate=1.5, absolute=1.5, duration=120, durationInMilliseconds=7200000, type="NORMAL"),
             v3("smb-a", -200, "Correction Bolus", insulin=0.2, type="SMB", isBasalInsulin=False, pumpType="DANA_I"),
             v3("tb-w", -120, "Temp Basal", rate=1.5, absolute=1.5, duration=30, durationInMilliseconds=1800000, type="NORMAL"),
             v3("smb-b", -20, "Correction Bolus", insulin=0.25, type="SMB", isBasalInsulin=False, pumpType="DANA_I")]
X({"name": "the 24-hour window read in full ('windowFrom'): from its first temp basal to now its doses and intervals are "
          "all the site has (covers), so an SMB or temp basal deleted or edited there goes; an older temp's stretch at the "
          "profile's basal isn't known, so nothing before that first temp is cleared",
   "source": "aaps", "devicestatus": [AAPS_NOW], "profile": None, "windowFrom": at(-1440),
   "treatments": WINDOW_TX,
   "expect": {"doses": [[at(-200), 0.2, True], [at(-20), 0.25, True]], "covers": [at(-120), PN]}})

X({"name": "the window not read in full (failed, or as long as the count asked for: capped): nothing is cleared",
   "source": "aaps", "devicestatus": [AAPS_NOW], "profile": None,
   "treatments": WINDOW_TX,
   "expect": {"covers": None}})

X({"name": "no temp basal in the window: what started in it isn't known apart from an older temp's, nothing is cleared",
   "source": "aaps", "devicestatus": [AAPS_NOW], "profile": None, "windowFrom": at(-1440),
   "treatments": [WINDOW_TX[0], WINDOW_TX[3]],
   "expect": {"covers": None}})

PUMP_ABOUT = [
    "The site's pump (docs/53 §3.1, docs/54 I1; contracts/pump the model): the read (Android NsPump, Mac NightscoutPump)",
    "maps 'devicestatus' (any devices), 'treatments' (the 24-hour window plus each part's and long mode's newest) and",
    "'profile' (GET /api/v1/profile/current, null = none) at 'now' (epoch s) into the pump source's description and one",
    "update. 'expect' is a subset of the read's dump (null = no pump): uploader; info {model, algorithm, the caps, rank,",
    "everyS, delayS, bolusWindowMin}; status {t, model, automation {state, name, since, t}, delivery {kind, why, rate,",
    "until, t}, iob {units, counts, t}, insulin {units, atLeast, t}, battery / controller {pct, charging, t}}; iob",
    "[[t, units]]; doses [[t, units, bolus]]; intervals [{kind, start, end, expectedEnd, rate, percent, why}]; modes [{id,",
    "kind, name, target mg/dL, percent, start, expectedEnd, end, by}]; parts [{kind, look, type, lifeDays, start, by}];",
    "covers [from, to] (null = none). 'windowFrom' (epoch s, absent = null): the treatments hold every one created since",
    "then (the window read in full, not capped); then the update covers from the window's first Temp Basal / Temporary",
    "Basal to now (an older temp's stretch at the profile's basal isn't known before it), none without one.",
    "A key in expect must match (null = absent or null); a list matches element by element; numbers to 1e-6.",
    "Rules: the newest devicestatus with pump / loop / openaps from the last 3 days names the device, its documents are",
    "the series; uploader: loop -> Loop; openaps with device Trio / iAPS / FreeAPS or dosingMode -> Trio; openaps with",
    "uploaderBattery or pump.extended -> AAPS; other openaps -> OpenAPS; device 'Pump (tconnectsync)' -> tconnectsync; a",
    "device or treatment of Glooko -> Glooko; else Generic; with no devicestatus, tconnectsync's or Glooko's treatments",
    "of the last 3 days. The status: t = the pump's last contact (AAPS pump.status.timestamp, the newest said; else",
    "pump.clock; a history uploader's newest event); automation: Trio dosingMode, AAPS's running mode (OpenAPS Offline:",
    "a temporary one running over the lasting one), Loop's profile loopSettings.dosingEnabled (its enacted shows in open",
    "loop too) or a manual temp running, OpenAPS's enacted in the last 35 min, Glooko's newest pump-state note; else",
    "unknown (Control-IQ through tconnectsync too). Insulin: pump.reservoir; a pod above 50 U is 'at least 50' (AAPS's",
    "'50+ U', its older 75 stand-in, an Insulet pump with no reservoir). Battery: pump.battery.percent (not Trio's",
    "display false). Controller (a phone-run loop): uploaderBattery / uploader.battery. Intervals: PumpDelivery.fromTemps",
    "over the Temp Basals (absolute, else AAPS's rate, else the profile's basal by the percent), the gaps at the profile's",
    "basal split where it changes, a loop's own temps automated unless manual (automatic false, entered by a person,",
    "automation manual), tconnectsync's and Glooko's segments by what set them, suspends (Loop reason suspend, AAPS",
    "suspend types, Suspend Pump / Basal Suspension / PumpSuspend notes to the resume, Glooko paused = before a low).",
    "Doses: the automatic-dose guard's (contracts/pump/cases/automatic.json). Modes: Temporary Target (reason or notes:",
    "activity / hypo less, eating soon / pre-meal more, else against the profile's target), Temporary Override (the",
    "factor), Exercise / Sleep from a loop or tconnectsync (Trio's preset in the profile), Profile Switch != 100 % with a",
    "duration, AAPS's running modes, Glooko's notes. Parts: Site Change (a pod's: 3 days), Insulin Change, Pump Battery",
    "Change; by the pump when the uploader wrote it. Sources: " + "; ".join(f"{k}: {v}" for k, v in SOURCES.items()),
]

dump("treatments.json", {
    "_about": [
        "Treatments both ways with a Nightscout source (docs/44 'Data', Treatments): one sync over a window the app has",
        "just read in full ('window' [from, to] epoch s; the site's treatments with created_at in it, GET",
        "/api/v1/treatments.json) -> what to change. Inputs: 'site' (the documents read), 'local' (this device's",
        "treatments with t in the window: id, k rapid|long|carbs|note, a, t, n, u ms, del), 'ledger' ('pulled': the ids",
        "this device took from the site; 'pushed': id -> the u that went up), 'device' (this install's name on the site).",
        "Outputs: 'upsert' (entries to write here, id, k, a, t, n; read-only when pulled), 'delete' (ids to delete here),",
        "'push' (own entries to create or replace on the site, by identifier = id), 'remove' (own entries to delete",
        "there). Rules: a site document stands for up to three entries, its 'insulin' (> 0; long-acting when",
        "'insulinType' says long, else rapid), its 'carbs' (> 0) and, with neither, a 'Note' / 'Announcement' with notes;",
        "a Note with insulinType long-acting and 'Long-acting insulin <n> U[ · note]' (how Sukrara writes one) is that dose.",
        "An amount of 1e15 or more is none (no dose is; real pens give up to 160 U at once): such a note stays a plain note.",
        "Its id is UUID v5 (Nightscout's namespace 'NightscoutRocks!') of 'sukrara-ns_<identifier, else _id>_<insulin|",
        "carbs|note>', so reading it again never copies it. Skipped: the loop's own insulin (the automatic-dose guard,",
        "contracts/pump/cases/automatic.json: isSMB, type or eventType SMB, Temp Basal / Temporary Basal, Loop's",
        "automatic true, tconnectsync's 'Automatic Bolus' notes) and every other event (Temporary Target, Profile Switch, Site / Sensor events: sensor life from",
        "the site is step 2's), a document without a time (created_at, else date / mills ms), isValid false (= deleted).",
        "Ours (identifier = a local or a pushed id, or app Sukrara with this install's device) are never pulled: edited there with",
        "nothing changed here since it went up -> the site's version comes back (upsert, same id); deleted there -> delete",
        "here. Own entries: new or changed since they went up -> push; deleted and once sent -> remove. Pulled entries",
        "missing from the read -> delete; never pushed. Entries outside the window are left alone. Order: upsert by time,",
        "then id; delete, push and remove by id. Generated by generate.py.",
    ],
    "window": W,
    "device": DEV,
    "cases": cases,
    "pump_about": PUMP_ABOUT,
    "pumpNow": PN,
    "pump": pump_tx,
})

# ---------------------------------------------------------------- sites.json
dump("sites.json", {
    "_about": [
        "The Nightscout address a person types or pastes (setup's Connect, Settings › Source) -> the site Sukrara reads:",
        "'parse': input -> 'root' (scheme + host [+ port] + path, lowercase scheme and host, without the default port,",
        "a trailing '/', or an API path '/api/v1' / '/api/v3' at its end), 'token' (a '?token=' in the pasted address,",
        "Nightscout's way of sharing a site with a token, taken out of the address) and 'problem' (url: not a web address,",
        "or one with a user name; https: plain http to anything but this device, docs CLAUDE.md 'Cleartext'). No scheme =",
        "https. 'same': two addresses are the same site when their roots are equal (docs/44 'Data' rule 2: glucose from",
        "site X never goes back to X; Nightscout upload to the same site is off while it is the source).",
    ],
    "parse": [
        {"input": "https://ns.example.org", "root": "https://ns.example.org", "token": None, "problem": None},
        {"input": "  https://ns.example.org/  ", "root": "https://ns.example.org", "token": None, "problem": None},
        {"input": "ns.example.org", "root": "https://ns.example.org", "token": None, "problem": None},
        {"input": "HTTPS://NS.Example.ORG:443/", "root": "https://ns.example.org", "token": None, "problem": None},
        {"input": "https://ns.example.org:8443", "root": "https://ns.example.org:8443", "token": None, "problem": None},
        {"input": "https://ns.example.org/?token=reader-0123456789abcdef", "root": "https://ns.example.org",
         "token": "reader-0123456789abcdef", "problem": None},
        {"input": "https://ns.example.org/api/v1/", "root": "https://ns.example.org", "token": None, "problem": None},
        {"input": "https://host.example.org/ana/", "root": "https://host.example.org/ana", "token": None,
         "problem": None},
        {"input": "http://ns.example.org", "root": "http://ns.example.org", "token": None, "problem": "https"},
        {"input": "http://192.168.1.20:1337", "root": "http://192.168.1.20:1337", "token": None, "problem": "https"},
        {"input": "http://127.0.0.1:1337", "root": "http://127.0.0.1:1337", "token": None, "problem": None},
        {"input": "http://localhost:1337/", "root": "http://localhost:1337", "token": None, "problem": None},
        # names that only look like this device
        {"input": "http://127.example.org", "root": "http://127.example.org", "token": None, "problem": "https"},
        {"input": "http://127.0.0.1.example.org", "root": "http://127.0.0.1.example.org", "token": None,
         "problem": "https"},
        {"input": "http://localhost.example.org", "root": "http://localhost.example.org", "token": None,
         "problem": "https"},
        {"input": "https://127.example.org", "root": "https://127.example.org", "token": None, "problem": None},
        {"input": "https://user:pass@ns.example.org", "root": "https://user:pass@ns.example.org", "token": None,
         "problem": "url"},
        {"input": "ftp://ns.example.org", "root": "ftp://ns.example.org", "token": None, "problem": "url"},
        {"input": "", "root": "", "token": None, "problem": "url"},
        {"input": "not a site", "root": "not a site", "token": None, "problem": "url"},
    ],
    "same": [
        ["https://ns.example.org", "https://NS.example.org/", True],
        ["https://ns.example.org", "https://ns.example.org:443", True],
        ["https://ns.example.org", "https://ns.example.org/?token=reader-0123456789abcdef", True],
        ["https://ns.example.org/api/v1", "https://ns.example.org", True],
        ["https://ns.example.org", "ns.example.org", True],
        ["https://ns.example.org", "https://other.example.org", False],
        ["https://host.example.org/ana", "https://host.example.org/ben", False],
        ["https://ns.example.org", "https://ns.example.org:8443", False],
    ],
})

# ---------------------------------------------------------------- sensor-life.json
with open(os.path.join(HERE, "..", "..", "sensor", "life.json"), encoding="utf-8") as f:
    LIFE = json.load(f)
WARM = LIFE["defaultWarmupMin"] * 60
WEAR = LIFE["defaultWearMin"] * 60
DAY = 86400


def life(key, start, state):
    return {"id": key, "start": start, "warmupEnd": start + WARM, "end": start + WEAR, "state": state}


sensor_cases = [
    {"name": "a Sensor Start 2 days ago, readings since: active, ends after the default wear",
     "site": [doc("s1", T0 - 2 * DAY, eventType="Sensor Start", enteredBy="xDrip+")], "latest": T0 - 60,
     "expect": life("s1", T0 - 2 * DAY, "active")},
    {"name": "the newest of Sensor Start and Sensor Change wins",
     "site": [doc("s1", T0 - 9 * DAY, eventType="Sensor Start"), doc("s2", T0 - DAY, eventType="Sensor Change")],
     "latest": T0 - 60, "expect": life("s2", T0 - DAY, "active")},
    {"name": "both at the same time (Sukrara writes both for one sensor): the Sensor Start names it",
     "site": [doc("c1", T0 - DAY, eventType="Sensor Change", identifier="id-change"),
              doc("c2", T0 - DAY, eventType="Sensor Start", identifier="id-start")],
     "latest": T0 - 60, "expect": life("id-start", T0 - DAY, "active")},
    {"name": "started 30 min ago, no reading since: warming up",
     "site": [doc("w1", T0 - 1800, eventType="Sensor Start")], "latest": T0 - 2000,
     "expect": life("w1", T0 - 1800, "warming")},
    {"name": "a reading since the start ends the warm-up",
     "site": [doc("w1", T0 - 1800, eventType="Sensor Start")], "latest": T0 - 60,
     "expect": life("w1", T0 - 1800, "active")},
    {"name": "past the default wear: ended (no data stays quiet)",
     "site": [doc("e1", T0 - 16 * DAY, eventType="Sensor Change")], "latest": T0 - 3600,
     "expect": life("e1", T0 - 16 * DAY, "ended")},
    {"name": "past the default wear, readings still come: past its end (no data stays quiet)",
     "site": [doc("e1", T0 - 16 * DAY, eventType="Sensor Change")], "latest": T0 - 60,
     "expect": life("e1", T0 - 16 * DAY, "past_end")},
    {"name": "a deleted one (isValid false) doesn't count",
     "site": [doc("d1", T0 - DAY, eventType="Sensor Start", isValid=False), doc("d0", T0 - 5 * DAY, eventType="Sensor Start")],
     "latest": T0 - 60, "expect": life("d0", T0 - 5 * DAY, "active")},
    {"name": "one logged ahead of now doesn't count yet",
     "site": [doc("f1", T0 + 3600, eventType="Sensor Start"), doc("f0", T0 - 3 * DAY, eventType="Sensor Start")],
     "latest": T0 - 60, "expect": life("f0", T0 - 3 * DAY, "active")},
    {"name": "no sensor event on the site: the sensor's life is unknown",
     "site": [doc("x1", T0 - 600, eventType="Site Change"), doc("x2", T0 - 300, eventType="Note", notes="new sensor?")],
     "latest": T0 - 60, "expect": None},
]

dump("sensor-life.json", {
    "_about": [
        "The sensor's life from a Nightscout source (docs/44 'Person × Source': Nightscout's sensor life = its Sensor",
        "Start): the newest treatment whose eventType is 'Sensor Start' or 'Sensor Change' (isValid not false, its",
        "created_at (else date / mills) not after 'now'; at the same time the Sensor Start's) starts the sensor; its 'id'",
        "is that document's identifier, else _id (a new sensor = a new id: its reminders start again). The site doesn't",
        "say how long the sensor lasts, so contracts/sensor/life.json's defaults apply (a sensor that doesn't say:",
        "defaultWarmupMin warm-up, defaultWearMin wear), and its warm-up rule: warming from the start until a reading",
        "newer than it ('latest'), at most warmupGraceS past the warm-up's end; from 'end' on 'past_end' while readings",
        "still come (they alert as usual), then 'ended' (life.json 'phases'; no data stays quiet in both). 'expect' null = no sensor event: life unknown (no reminders, no",
        "countdown). Your glucose only drives the sensor reminders (sources.json keying 'owner'); someone else's shows",
        "on the card. Generated by generate.py from these cases and life.json.",
    ],
    "now": T0,
    "cases": sensor_cases,
})

# ---------------------------------------------------------------- poll.json
dump("poll.json", {
    "_about": [
        "When a Nightscout source asks the site again (docs/44 'Living with two apps': as live as possible without",
        "asking all the time). After an answer: the next reading is expected one cadence after the newest ('cadence_s':",
        "the gap between the two newest readings, clamped to [min_cadence_s, max_cadence_s]; one reading or none:",
        "max_cadence_s) plus 'upload_lag_s', and the source asks then, never sooner than 'min_s' from now (an empty site:",
        "every 'late_s'); once it is",
        "overdue it asks every 'overdue_s', and every 'late_s' once it is more than 'late_after_s' overdue. After a",
        "failure: 'backoff_s' by the number of failures in a row (the last value from then on); rate-limited: the site's",
        "Retry-After when longer than the backoff; refused (signed out): 'refused_s', or at once when the person",
        "saves another token. Cases: 'now', 'newest' / 'previous' (reading times, null = none), 'failures' (in a row,",
        "0 = the last call answered), 'retryAfter_s', 'refused' -> 'wait_s'.",
    ],
    "min_s": 15, "upload_lag_s": 45, "min_cadence_s": 60, "max_cadence_s": 300, "overdue_s": 30, "late_s": 60,
    "late_after_s": 300, "backoff_s": [30, 60, 120, 300], "refused_s": 1800,
    "cases": [
        {"name": "a 5-minute uploader: ask 45 s after the next reading is due", "now": T0 + 60, "newest": T0,
         "previous": T0 - 300, "failures": 0, "wait_s": 285},
        {"name": "a 1-minute uploader (xDrip+ with a Libre 2)", "now": T0 + 10, "newest": T0, "previous": T0 - 60,
         "failures": 0, "wait_s": 95},
        {"name": "gaps longer than 5 min count as 5", "now": T0 + 30, "newest": T0, "previous": T0 - 900,
         "failures": 0, "wait_s": 315},
        {"name": "one reading: 5 minutes", "now": T0, "newest": T0, "previous": None, "failures": 0, "wait_s": 345},
        {"name": "never sooner than 15 s", "now": T0 + 340, "newest": T0, "previous": T0 - 300, "failures": 0,
         "wait_s": 15},
        {"name": "overdue: every 30 s", "now": T0 + 400, "newest": T0, "previous": T0 - 300, "failures": 0,
         "wait_s": 30},
        {"name": "long overdue (the uploader is silent): every minute", "now": T0 + 700, "newest": T0,
         "previous": T0 - 300, "failures": 0, "wait_s": 60},
        {"name": "an empty site: every minute", "now": T0, "newest": None, "previous": None, "failures": 0,
         "wait_s": 60},
        {"name": "first failure", "now": T0, "newest": T0 - 60, "previous": T0 - 360, "failures": 1, "wait_s": 30},
        {"name": "third failure", "now": T0, "newest": T0 - 60, "previous": T0 - 360, "failures": 3, "wait_s": 120},
        {"name": "many failures: every 5 min", "now": T0, "newest": None, "previous": None, "failures": 9,
         "wait_s": 300},
        {"name": "rate-limited: the site's Retry-After", "now": T0, "newest": None, "previous": None, "failures": 1,
         "retryAfter_s": 600, "wait_s": 600},
        {"name": "rate-limited with a short Retry-After: the backoff", "now": T0, "newest": None, "previous": None,
         "failures": 2, "retryAfter_s": 5, "wait_s": 60},
        {"name": "refused: half an hour, or a new token", "now": T0, "newest": T0 - 60, "previous": None,
         "failures": 1, "refused": True, "wait_s": 1800},
    ],
})

# ---------------------------------------------------------------- devicestatus.json
dump("devicestatus.json", {
    "_about": PUMP_ABOUT,
    "now": PN,
    "cases": pump_status,
})
