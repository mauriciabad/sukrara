# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# Writes the Dexcom app's notification fixtures (python3 -I generate.py): apps.json (which apps, their names),
# notification.json (one post -> what it says), readings.json (posts -> readings), health.json (how it's going).
# The rules below are THE reference the Android reader implements (nothing of this on the Mac: it has no such
# notification). Change a rule or a case here, run it, review the diff.
# One principle: a person acts on this number, so what isn't proven is refused, and the last reading just gets older.
# Synthetic readings. The view ids, drawable names and string names are Dexcom's resource names: identifiers the reader
# looks up in the installed app. The quoted words are only the short ones the reader compares with, from Dexcom G7
# 2.16.0's resources (WORDS_G7; Dexcom ONE+ 1.9.0's English ones are the same) and Dexcom G6 1.17.1.336's (WORDS_G6);
# on a phone they are always read from the installed app, never from here.
import json
import math
import os
import re
import unicodedata

HERE = os.path.dirname(os.path.abspath(__file__))


def dump(name, obj):
    with open(os.path.join(HERE, name), "w", encoding="utf-8") as f:
        json.dump(obj, f, ensure_ascii=False, indent=1)
        f.write("\n")


# ================================================================== apps.json: which apps, and their names for things

GOOGLE_G7 = "795f017f66c00a98c62356354df45edad92cdae2db9ac8739208ffe6c04dfc61"
GOOGLE_D1P = "8a99ddc484b886788f377034f6eef58b6365134ac801ea13f6c2924c44f6c8a3"
DEXCOM = "2c5aa799006136a39e7ca2d6d3460856e51470e52ea21c0535ab0c127f2a4da6"

# the bands of contracts/trend/bands.json, and the middle of Dexcom's bands in mg/dL/min (as Dexcom Share's, MiniMed's)
RATE = {-3: -3.5, -2: -2.5, -1: -1.5, 0: 0.0, 1: 1.5, 2: 2.5, 3: 3.5}

LAYOUTS = {
    "quickGlance": {
        "layouts": ["notification_quick_glance"],
        "value": "glucose_value_text",
        "unit": "glucose_unit_of_measure_text",
        "status": ["warning_info_label_text"],
        "arrows": {
            "arrow_icon": {
                "ic_trend_arrow_flat": 0, "ic_trend_arrow_rising_slowly": 1, "ic_trend_arrow_rising": 2,
                "ic_trend_arrow_falling_slowly": -1, "ic_trend_arrow_falling": -2},
            "arrow_icon_double": {"ic_trend_arrow_rising_rapidly": 3, "ic_trend_arrow_falling_rapidly": -3},
        },
        "strings": {
            "high": ["callout_high_egv", "high_no_trend"],
            "low": ["callout_low_egv", "low_no_trend"],
            "empty": ["quick_glance_glucose_empty"],
            "mgdl": ["mgdl_unit_of_measurement"],
            "mmol": ["mmol_unit_of_measurement"],
            "reasons": {
                "signalLoss": ["signal_loss"], "sensorIssue": ["brief_sensor_issue"], "sensorEnded": ["sensor_expired"],
                "sensorFailed": ["sensor_failed"], "warmingUp": ["sensor_warmup"],
                "noReadings": ["quick_glance_no_readings", "no_readings"]},
            "settingName": "quick_glance",
            "appRunning": "dexcom_app_is_running",
        },
    },
    "persistent": {
        "layouts": ["persistent_notification", "persistent_notification_collapsed"],
        "value": "glucose_value",
        "unit": "glucose_units",
        "status": [],
        "arrows": {
            "trend_arrow": {
                "arrow_flat_notif": 0, "arrow_up_forty_five_notif": 1, "arrow_up_one_notif": 2, "arrow_up_two_notif": 3,
                "arrow_down_forty_five_notif": -1, "arrow_down_one_notif": -2, "arrow_down_two_notif": -3},
        },
        "strings": {
            "high": ["high"], "low": ["low"], "empty": ["dex_common_triple_dashes"],
            "mgdl": ["mgdl_unit_of_measurement"], "mmol": ["mmol_unit_of_measurement"], "reasons": {},
            "settingName": "dex_settings_persistent_notifications_title",
            "appRunning": "app_is_running",
        },
    },
}

APPS = [
    {"package": "com.dexcom.g7", "name": "Dexcom G7", "layout": "quickGlance", "certs": [GOOGLE_G7], "seen": "2.16.0"},
    {"package": "com.dexcom.d1plus", "name": "Dexcom ONE+", "layout": "quickGlance", "certs": [GOOGLE_D1P], "seen": "1.9.0"},
    {"package": "com.dexcom.g6", "name": "Dexcom G6", "layout": "persistent", "certs": [DEXCOM], "seen": "1.17.1.336"},
]
NOT_READ = [
    {"package": "com.dexcom.dexcomone", "name": "Dexcom ONE", "why": "noGlucose"},
    {"package": "com.dexcom.stelo", "name": "Stelo", "why": "noGlucose"},
    {"package": "com.dexcom.followglobal", "name": "Dexcom Follow", "why": "unitAndPersonUnproven"},
    {"package": "com.dexcom.g6.region*", "name": "Dexcom G6 (regional)", "why": "notSeen"},
]


def trusted(package, cert):
    """Whether Sukrara reads this package's notifications at all: one of the apps, with its signing certificate."""
    return any(a["package"] == package and cert in a["certs"] for a in APPS)


trust = []


def T(name, package, cert, want):
    assert trusted(package, cert) == want, name
    trust.append({"name": name, "package": package, "cert": cert, "read": want})


T("Dexcom G7", "com.dexcom.g7", GOOGLE_G7, True)
T("Dexcom ONE+", "com.dexcom.d1plus", GOOGLE_D1P, True)
T("Dexcom G6", "com.dexcom.g6", DEXCOM, True)
T("the G7 app rebuilt by somebody (another key)", "com.dexcom.g7", "00" * 32, False)
T("ONE+'s package with the G7 app's key", "com.dexcom.d1plus", GOOGLE_G7, False)
T("Dexcom ONE is signed with the G7 app's key: still not read", "com.dexcom.dexcomone", GOOGLE_G7, False)
T("a regional G6 with Dexcom's own key: not until its resources are seen", "com.dexcom.g6.region1.mmol", DEXCOM, False)
T("Dexcom Follow", "com.dexcom.followglobal", "f9d4c1533e0d6a24fe750ddc17c70f7335ab120713ed906b78ea08d0aa1b8557", False)
T("Stelo", "com.dexcom.stelo", "c467de89aa00245a1c2e2d1904d03d27005ef877e8c486072479b5a9ffca03d7", False)

dump("apps.json", {
    "_about": [
        "The Dexcom apps whose always-on notification (Quick Glance) Sukrara for Android reads, and their names for things",
        "(resource names, from Dexcom G7 2.16.0's, Dexcom ONE+ 1.9.0's and Dexcom G6 1.17.1.336's resources). 'apps':",
        "'certs' = the SHA-256 of the signing certificate the package must have (PackageManager.hasSigningCertificate),",
        "'seen' = the version whose resources were looked at. Another version is read once the self-check on the phone",
        "passes ('selfCheck'). 'layouts': the custom layout by name, the one view the glucose is read from, the one its",
        "unit is read from, 'status' = the views whose text says why there is no glucose, 'arrows' = per view its",
        "pictures and the trend band each means (contracts/trend/bands.json; 'rates' = that band as mg/dL/min),",
        "'strings' = the string names loaded from the installed app in every language it has. 'notRead' = packages never",
        "read, and why: noGlucose (the app posts no glucose), unitAndPersonUnproven (its text says neither the unit nor,",
        "for certain, whose glucose it is), notSeen. 'trust' = cases: a package with a certificate, read or not. A debug",
        "build may add its stand-in's package without a certificate (tools/dexcom-fake); a release never.",
    ],
    "apps": APPS,
    "layouts": LAYOUTS,
    "rates": {str(k): v for k, v in RATE.items()},
    "selfCheck": [
        "every layout of 'layouts' exists by name, inflates, and has the value and unit views (TextView) and the arrow views (ImageView)",
        "'high', 'low', 'empty', 'mgdl' and 'mmol' load in every language of the app, none blank",
        "no word means two things: 'high', 'low', 'empty', every reason, across all languages",
        "each arrow picture loads, isn't blank, and no two have the same 48 x 48 alpha mask",
        "round trip: the app's own layout filled with each unit x language x arrow, HIGH and LOW reads back as it was filled",
    ],
    "notRead": NOT_READ,
    "trust": trust,
})


# ================================================================== notification.json: one post -> what it says

UNIT_MGDL = "mg/\u2060dL"  # with Dexcom's invisible word joiner before dL
UNIT_MMOL = "mmol/\u2060L"
MGDL_RANGE = (40, 400)
MMOL_RANGE = (2.2, 22.2)
MMOL = 18.0182
HI, LO = 401, 39

# from Dexcom G7 2.16.0's resources: callout_high_egv, callout_low_egv
WORDS_G7 = {
    "en": ("HIGH", "LOW"), "ar": ("مرتفع", "منخفض"), "de": ("HOCH", "NIEDRIG"), "es": ("ALTO", "BAJO"),
    "fi": ("KORKEA", "MATALA"), "fr-CA": ("ÉLEVÉ", "BAS"), "fr-FR": ("ÉLEVÉE", "BASSE"), "it": ("ALTO", "BASSO"),
    "ja": ("高値", "低値"), "ko": ("높음", "낮음"), "nl": ("HOOG", "LAAG"), "pl": ("WYSOKI", "NISKI"),
    "pt": ("ALTO", "BAIXO"), "sv": ("HÖGT", "LÅGT"), "tr": ("YÜKSEK", "DÜŞÜK"),
}
WORDS_G7_MORE = {"pt": ("NÍVEL ALTO", "NÍVEL BAIXO")}  # high_no_trend, low_no_trend, where they differ
# from the same: signal_loss, brief_sensor_issue, sensor_expired, sensor_failed, sensor_warmup, quick_glance_no_readings
REASONS_G7 = {
    "en": {"signalLoss": "Signal Loss", "sensorIssue": "Brief Sensor Issue", "sensorEnded": "Sensor expired",
           "sensorFailed": "Sensor Failed", "warmingUp": "Sensor warmup", "noReadings": "No readings or glucose alerts"},
    "es": {"signalLoss": "Pérdida de señal", "sensorIssue": "Problema temporal del sensor", "sensorEnded": "Sensor caducado",
           "sensorFailed": "Error en el sensor", "warmingUp": "Adaptación del sensor",
           "noReadings": "No hay mediciones ni alertas de glucosa"},
}
# from Dexcom G6 1.17.1.336's resources: high, low (it has English and Spanish); its units have no word joiner
WORDS_G6 = {"en": ("High", "Low"), "es": ("Alto", "Bajo")}
EMPTY = "---"


def norm(s):
    """THE normalisation: format characters (word joiner, direction marks) and variation selectors go, every kind of
    space is a space, runs of them are one, trimmed, lower case."""
    out = []
    for c in s:
        if unicodedata.category(c) == "Cf" or 0xFE00 <= ord(c) <= 0xFE0F:
            continue
        out.append(" " if c.isspace() or unicodedata.category(c) == "Zs" else c)
    return re.sub(" +", " ", "".join(out)).strip().lower()


def vocabulary(words, more, reasons, units):
    v = {"high": sorted({norm(w[0]) for w in list(words.values()) + list(more.values())}),
         "low": sorted({norm(w[1]) for w in list(words.values()) + list(more.values())}),
         "empty": [norm(EMPTY)],
         "mgdl": sorted({norm(u) for u in units[0]}), "mmol": sorted({norm(u) for u in units[1]}),
         "reasons": {}}
    for lang in reasons.values():
        for kind, text in lang.items():
            v["reasons"][norm(text)] = kind
    groups = [v["high"], v["low"], v["empty"], list(v["reasons"])]
    flat = [w for g in groups for w in g]
    assert len(flat) == len(set(flat)), "a word means two things"
    return v


VOCAB = {
    "quickGlance": vocabulary(WORDS_G7, WORDS_G7_MORE, REASONS_G7, ([UNIT_MGDL], [UNIT_MMOL])),
    "persistent": vocabulary(WORDS_G6, {}, {}, (["mg/dL"], ["mmol/L", "mmol/l"])),
}


def number(s):
    """A plain number in any digits, with one decimal mark at most: (value, decimals), else None. No sign, no unit, no
    '<' or '>', no second number."""
    digits, decimals, seen = "", 0, False
    for c in s:
        if unicodedata.category(c) == "Nd":
            digits += str(unicodedata.decimal(c))
            decimals += seen
        elif c in ".,\u066b" and digits and not seen:
            seen = True
            digits += "."
        else:
            return None
    if not digits or digits.endswith("."):
        return None
    return float(digits), decimals


def to_mgdl(n, unit):
    """mg/dL from what is shown, only in the form that unit has: whole mg/dL, mmol/L with one decimal."""
    value, decimals = n
    if unit == "mg/dL":
        return int(value) if decimals == 0 and MGDL_RANGE[0] <= value <= MGDL_RANGE[1] else None
    ok = decimals == 1 and MMOL_RANGE[0] <= value <= MMOL_RANGE[1]
    return int(math.floor(value * MMOL + 0.5)) if ok else None


def result(state, mgdl=None, unit=None, trend=None, reason=None, why=None, note=None):
    return {"state": state, "mgdl": mgdl, "unit": unit, "trend": trend, "reason": reason, "why": why, "note": note}


def shown(views, name):
    x = views.get(name)
    return x if x is not None and x["shown"] else None


def one(views, layout, v):
    """One layout (collapsed or expanded) that has the value view."""
    value = shown(views, layout["value"])
    text = norm(value.get("text") or "") if value else ""
    unit_view = shown(views, layout["unit"])
    unit_text = norm(unit_view.get("text") or "") if unit_view else ""
    unit = "mg/dL" if unit_text in v["mgdl"] else "mmol/L" if unit_text in v["mmol"] else None
    reason, note = None, None
    for name in layout["status"]:
        x = shown(views, name)
        said = norm(x.get("text") or "") if x else ""
        if said:
            reason = v["reasons"].get(said)
            note = None if reason else "unknownStatus"
    # why there is no glucose wins over a number beside it: that number is the last one, not a new one
    if reason:
        return result("NO_VALUE", reason=reason)
    if text == "" or text in v["empty"]:
        return result("NO_VALUE", note=note)
    if text in v["high"]:
        return result("HIGH", mgdl=HI, note=note)
    if text in v["low"]:
        return result("LOW", mgdl=LO, note=note)
    n = number(text)
    if n is None:
        return result("NOT_RECOGNISED", why="value")
    if unit is None:
        return result("NOT_RECOGNISED", why="unit")
    mgdl = to_mgdl(n, unit)
    if mgdl is None:
        return result("NOT_RECOGNISED", why="range")
    # the arrow: exactly one picture showing, one of that view's own; else the reading has no trend
    pictures = [(name, shown(views, name)["drawable"]) for name in layout["arrows"]
                if shown(views, name) and shown(views, name)["drawable"] is not None]
    trend = None
    if len(pictures) == 1:
        trend = layout["arrows"][pictures[0][0]].get(pictures[0][1])
    if pictures and trend is None:
        note = "arrow"
    return result("VALUE", mgdl=mgdl, unit=unit, trend=trend, note=note)


def decide(post):
    layout, v = LAYOUTS[post["layout"]], VOCAB[post["layout"]]
    reads = [one(views, layout, v) for views in (post["collapsed"], post["expanded"])
             if views is not None and layout["value"] in views]
    if not reads:
        return result("IGNORED")
    if len(reads) == 2:
        a, b = reads
        same = all(a[k] == b[k] for k in ("state", "mgdl", "unit"))
        if not same:
            # the small one has no room for the reason: the big one says it
            for x, y in ((a, b), (b, a)):
                if x["state"] == "NO_VALUE" and x["reason"]:
                    return x
            return result("NOT_RECOGNISED", why="layoutsDisagree")
        if a["trend"] != b["trend"]:
            if a["trend"] is not None and b["trend"] is not None:
                return {**a, "trend": None, "note": "arrow"}
            return a if a["trend"] is not None else b
        return a if a["reason"] or not b["reason"] else b
    return reads[0]


# ---- the posts, in the shape Dexcom's layouts have

def view(on=True, text=None, drawable=None, kind="text"):
    return {"shown": on, "drawable": drawable} if kind == "image" else {"shown": on, "text": text}


SINGLE = {0: "flat", 1: "rising_slowly", 2: "rising", -1: "falling_slowly", -2: "falling"}


def glance(value=EMPTY, unit=UNIT_MGDL, trend=None, status=None, urgent=None, conflicts=None, silenced=False):
    """notification_quick_glance as the G7 and ONE+ apps have it: hidden views keep their default picture."""
    double = trend in (3, -3)
    return {
        "glucose_value_text": view(text=value),
        "glucose_unit_of_measure_text": view(unit is not None, text=unit or ""),
        "arrow_icon": view(trend is not None and not double,
                           drawable="ic_trend_arrow_" + SINGLE.get(trend, "flat"), kind="image"),
        "arrow_icon_double": view(double, kind="image",
                                  drawable="ic_trend_arrow_" + ("falling" if trend == -3 else "rising") + "_rapidly"),
        "warning_info_label_text": view(status is not None, text=status or ""),
        "urgent_label_text": view(urgent is not None, text=urgent or ""),
        "settings_conflict_count": view(conflicts is not None, text=str(conflicts or "")),
        "silence_icon": view(silenced, kind="image"),
    }


NOTIF = {0: "flat", 1: "up_forty_five", 2: "up_one", 3: "up_two", -1: "down_forty_five", -2: "down_one", -3: "down_two"}


def g6(value, unit="mg/dL", trend=None, soon=None, expanded=False):
    """persistent_notification(_collapsed) as the G6 app has it: the arrow's view always shows, empty without a trend."""
    v = {"glucose_value": view(text=value), "glucose_units": view(text=unit),
         "trend_arrow": view(drawable=None if trend is None else f"arrow_{NOTIF[trend]}_notif", kind="image")}
    if expanded:
        v["notification_uls_banner"] = view(soon is not None, text=soon or "")
    return v


def post(layout, collapsed, expanded, title=None, text=None, ongoing=True, channel="channel_alerts"):
    return {"layout": layout, "ongoing": ongoing, "channel": channel, "title": title, "text": text,
            "collapsed": collapsed, "expanded": expanded}


def Q(value=EMPTY, small=True, **kw):
    views = glance(value, **kw)
    return post("quickGlance", views if small else None, views)


def P(value, unit="mg/dL", trend=None, soon=None):
    return post("persistent", g6(value, unit, trend), g6(value, unit, trend, soon, True), channel=None)


cases = []


def C(name, p, want):
    got = decide(p)
    for k, x in want.items():
        assert got[k] == x, (name, k, got)
    cases.append({"name": name, "post": p, "expect": got})


for t in range(-3, 4):
    C(f"G7: 137 mg/dL, trend {t}", Q("137", trend=t), {"state": "VALUE", "mgdl": 137, "unit": "mg/dL", "trend": t, "note": None})
    C(f"G6: 7,6 mmol/L, trend {t}", P("7,6", "mmol/l", t), {"state": "VALUE", "mgdl": 137, "unit": "mmol/L", "trend": t, "note": None})
C("G7: 7.6 mmol/L", Q("7.6", unit=UNIT_MMOL, trend=0), {"state": "VALUE", "mgdl": 137, "unit": "mmol/L"})
C("G7: a decimal comma", Q("7,6", unit=UNIT_MMOL, trend=0), {"state": "VALUE", "mgdl": 137})
C("G7: a unit without the word joiner", Q("137", unit="mg/dL", trend=0), {"state": "VALUE", "mgdl": 137})
C("G7: no-break space and direction marks around it", Q("\u200f137\u00a0", unit="\u200emg/\u2060dL"), {"state": "VALUE", "mgdl": 137})
C("G7: Arabic digits", Q("١٣٧", trend=0), {"state": "VALUE", "mgdl": 137})
C("G7: Arabic digits with their decimal mark", Q("٧٫٦", unit=UNIT_MMOL), {"state": "VALUE", "mgdl": 137, "unit": "mmol/L"})
C("G7: no arrow showing: no trend, whatever picture its hidden view holds", Q("137"), {"state": "VALUE", "trend": None, "note": None})
C("G7: only the expanded layout", Q("137", small=False, trend=1), {"state": "VALUE", "mgdl": 137, "trend": 1})
C("G7: not ongoing (newer versions): the same", {**Q("137", trend=0), "ongoing": False}, {"state": "VALUE", "mgdl": 137})
C("G7: the lowest and highest numbers: 40", Q("40"), {"state": "VALUE", "mgdl": 40})
C("G7: 400", Q("400"), {"state": "VALUE", "mgdl": 400})
C("G7: 2.2 mmol/L", Q("2.2", unit=UNIT_MMOL), {"state": "VALUE", "mgdl": 40})
C("G7: 22.2 mmol/L", Q("22.2", unit=UNIT_MMOL), {"state": "VALUE", "mgdl": 400})
for lang, (hi, lo) in WORDS_G7.items():
    C(f"G7: HIGH in {lang}", Q(hi), {"state": "HIGH", "mgdl": HI, "trend": None})
    C(f"G7: LOW in {lang}", Q(lo), {"state": "LOW", "mgdl": LO, "trend": None})
C("G7: HIGH in pt, the other string", Q("NÍVEL ALTO"), {"state": "HIGH"})
C("G7: LOW in pt, the other string", Q("NÍVEL BAIXO"), {"state": "LOW"})
for lang, (hi, lo) in WORDS_G6.items():
    C(f"G6: High in {lang}", P(hi), {"state": "HIGH", "mgdl": HI})
    C(f"G6: Low in {lang}", P(lo), {"state": "LOW", "mgdl": LO})
C("G7: HIGH without its unit is still HIGH", Q("HIGH", unit=None), {"state": "HIGH"})
C("G7: ---", Q(), {"state": "NO_VALUE", "reason": None})
C("G6: ---", P("---"), {"state": "NO_VALUE"})
C("G7: the value's view empty", Q(""), {"state": "NO_VALUE"})
for lang, texts in REASONS_G7.items():
    for kind, said in texts.items():
        C(f"G7: --- and {kind} in {lang}", Q(status=said), {"state": "NO_VALUE", "reason": kind})
C("G7: the last number left beside Signal Loss is not a reading", Q("137", trend=0, status="Signal Loss"),
  {"state": "NO_VALUE", "mgdl": None, "reason": "signalLoss"})
C("G7: a warning Sukrara doesn't know beside a number: the number counts, the warning goes to the report",
  Q("137", trend=0, status="Lorem ipsum"), {"state": "VALUE", "mgdl": 137, "note": "unknownStatus"})
C("G7: urgent low soon: the banner's 55 is never the glucose",
  Q("83", trend=-3, urgent="55 mg/dL within 20 minutes"), {"state": "VALUE", "mgdl": 83, "trend": -3})
C("G6: urgent low soon: the banner's 3,1 is never the glucose",
  P("4,8", "mmol/l", -3, soon="3,1 mmol/l within 20 minutes"), {"state": "VALUE", "mgdl": 86, "trend": -3})
C("G7: --- with a banner that has a number", Q(urgent="55 mg/dL within 10 minutes"), {"state": "NO_VALUE", "mgdl": None})
C("G7: the count of phone setting conflicts is never the glucose", Q("137", trend=0, conflicts=2), {"state": "VALUE", "mgdl": 137})
C("G7: --- with 2 phone setting conflicts", Q(conflicts=2), {"state": "NO_VALUE", "mgdl": None})
C("G7: silenced", Q("137", trend=0, silenced=True), {"state": "VALUE", "mgdl": 137})
C("G6: the layout's own mg/dL left over a mmol/L number: refused", P("7.6", "mg/dL"), {"state": "NOT_RECOGNISED", "why": "range"})
C("G7: a mg/dL number said to be mmol/L", Q("137", unit=UNIT_MMOL), {"state": "NOT_RECOGNISED", "why": "range"})
C("G7: a whole number of mmol/L (12: never shown so)", Q("12", unit=UNIT_MMOL), {"state": "NOT_RECOGNISED", "why": "range"})
C("G7: two decimals", Q("7.61", unit=UNIT_MMOL), {"state": "NOT_RECOGNISED", "why": "range"})
C("G7: no unit", Q("137", unit=None), {"state": "NOT_RECOGNISED", "why": "unit"})
C("G7: a unit Sukrara doesn't know", Q("137", unit="mg/l"), {"state": "NOT_RECOGNISED", "why": "unit"})
C("G7: 39 is below what a Dexcom shows as a number", Q("39"), {"state": "NOT_RECOGNISED", "why": "range"})
C("G7: 401", Q("401"), {"state": "NOT_RECOGNISED", "why": "range"})
C("G7: 0", Q("0"), {"state": "NOT_RECOGNISED", "why": "range"})
C("G7: a sign", Q("+12"), {"state": "NOT_RECOGNISED", "why": "value"})
C("G7: < 40", Q("<40"), {"state": "NOT_RECOGNISED", "why": "value"})
C("G7: a time", Q("10:35"), {"state": "NOT_RECOGNISED", "why": "value"})
C("G7: two numbers", Q("137 140"), {"state": "NOT_RECOGNISED", "why": "value"})
C("G7: number and unit in one text", Q("137 mg/dL"), {"state": "NOT_RECOGNISED", "why": "value"})
C("G7: a word Sukrara doesn't know", Q("Lorem"), {"state": "NOT_RECOGNISED", "why": "value"})
odd = glance("137", trend=0)
odd["arrow_icon"]["drawable"] = "other"
C("G7: an arrow picture Sukrara doesn't know: the glucose without a trend",
  post("quickGlance", odd, odd), {"state": "VALUE", "mgdl": 137, "trend": None, "note": "arrow"})
both = glance("137", trend=3)
both["arrow_icon"]["shown"] = True
C("G7: both arrow views showing: no trend", post("quickGlance", both, both), {"state": "VALUE", "trend": None, "note": "arrow"})
swap = glance("137", trend=0)
swap["arrow_icon"]["drawable"] = "ic_trend_arrow_falling_rapidly"
C("G7: the double arrow in the single one's view: no trend", post("quickGlance", swap, swap), {"state": "VALUE", "trend": None, "note": "arrow"})
C("G7: the small and the big layout say different numbers", post("quickGlance", glance("137"), glance("142")),
  {"state": "NOT_RECOGNISED", "why": "layoutsDisagree"})
C("G7: the big layout says Signal Loss, the small one still a number",
  post("quickGlance", glance("137"), glance("137", status="Signal Loss")), {"state": "NO_VALUE", "reason": "signalLoss"})
C("G7: the arrow only in the big layout", post("quickGlance", glance("137"), glance("137", trend=2)), {"state": "VALUE", "trend": 2})
C("G7: different arrows in the two layouts", post("quickGlance", glance("137", trend=0), glance("137", trend=2)),
  {"state": "VALUE", "trend": None, "note": "arrow"})
C("G7: Dexcom app is running (no layout of its own)",
  post("quickGlance", None, None, title="Dexcom app is running", channel="foreground"), {"state": "IGNORED"})
C("G7: an alert as text, with a limit in it, on the glucose's own channel",
  post("quickGlance", None, None, title="Lorem ipsum", text="Below 70 mg/dL", ongoing=False), {"state": "IGNORED"})
C("G7: the empty group Android 16 puts over an app's notifications, in the app's name and with the glucose's id",
  post("quickGlance", None, None), {"state": "IGNORED"})
C("G7: a layout without the glucose's view", post("quickGlance", {"title": view(text="137")}, None), {"state": "IGNORED"})
C("G6: an alert as text", post("persistent", None, None, title="Lorem ipsum", text="55 mg/dL", ongoing=False, channel=None), {"state": "IGNORED"})

dump("notification.json", {
    "_about": [
        "One post of a Dexcom app's notification -> what it says (apps.json has the names). Run by Android DexcomReadTest.",
        "'post': 'layout' = apps.json's, 'collapsed' / 'expanded' = the views of the post's contentView / bigContentView by",
        "name (null = the post has none): 'shown' = visible up to the root, 'text', or 'drawable' = the picture by its name,",
        "recognised by its alpha mask ('other' = none of them, null = no picture). Title, text, ongoing and channel are",
        "there to show they decide nothing: the glucose has come ongoing and not, and on the alerts' own channel.",
        "'expect': state VALUE | HIGH | LOW | NO_VALUE | NOT_RECOGNISED | IGNORED (a post that isn't the glucose), 'mgdl',",
        "'unit' as shown, 'trend' = band -3..3 (null = none), 'reason' = why there's no glucose, 'why' = what was refused,",
        "'note' = a line for the report, the reading still counts. HIGH = 401 (HI) and LOW = 39 (LO), as every source.",
        "The rules (generate.py 'decide'): the number only from the value's view and the unit only from the unit's, both",
        "showing; no other text, description, title or number form is ever used. A number is whole mg/dL in 40-400 or",
        "mmol/L with one decimal in 2.2-22.2, in any digits; anything else is refused. A known reason beside a number wins.",
        "Both layouts, when both have the value, say the same or the post is refused. The arrow is a picture of its own",
        "view, exactly one showing; one that isn't known only takes the trend away. 'norm' of every text and word: format",
        "characters (Unicode Cf: word joiner, direction marks) and U+FE00-FE0F removed, every space one space, trimmed,",
        "lower case (no locale). 'vocabulary' = these cases' words; a phone's come from the installed app.",
    ],
    "vocabulary": VOCAB,
    "cases": cases,
})


# ================================================================== readings.json: posts -> readings

# clockBack_s: a post this much older than the newest one means that the clock was set back (the alert rules' tolerance, SPEC §1
# "The clock"); the first post after connecting may be older by up to handedBack_s, since the listener hands again what shows.
# alive_s: after a longer silence nothing that was known before counts, health.json's too.
ALIVE_S = 720
SLOT = {"slot_s": 300, "revise_s": 150, "clockBack_s": 60, "handedBack_s": 600, "alive_s": ALIVE_S}
NOTHING = {"shown": None, "shownUnit": None, "lastT": None, "lastMgdl": None, "lastRate": None}


def readings(events, state=None):
    """The readings of a run of events, in order, and what each event did.
    A third list: the held numbers, [t, mg/dL]: another number than the last reading's, of unknown age. No readings: the alert
    engine judges them for a low alone (alerts SPEC §1 "A number of unknown age").
    ["connect"]: the listener (re)connects; what is shown next may be old.
    ["forget"]: it is read again after a time in which nobody read it: nothing from before is known.
    [t, state, mgdl, unit, trend]: a post at t (epoch s), as notification.json decides it."""
    s = dict(state or {**NOTHING, "postT": None})
    out, did, held = [], [], []
    fresh = False  # whether what is shown was posted under this connection
    handed = True  # whether the next post is the first of this connection: it may be one from before, handed again
    for e in events:
        if e[0] == "connect":
            fresh, handed = False, True
            did.append("connect")
            continue
        if e[0] == "forget":
            s = {**NOTHING, "postT": None}
            fresh, handed = False, True
            did.append("forget")
            continue
        t, kind, mgdl, unit, trend = e
        again, handed = handed, False
        if s["postT"] is not None and t <= s["postT"]:
            back = s["postT"] - t
            if back <= SLOT["clockBack_s"] or (again and back < SLOT["handedBack_s"]):
                did.append("older")
                continue
            # the phone's clock went back: nothing before compares
            s.update(NOTHING)
            fresh = False
        elif s["postT"] is not None and t - s["postT"] > SLOT["alive_s"]:
            # nobody saw what it showed meanwhile: an equal number can be another reading, and a different one an old one
            s.update(NOTHING)
            fresh = False
        s["postT"] = t
        if kind not in ("VALUE", "HIGH", "LOW"):
            did.append("none")
            continue
        unit = unit if kind == "VALUE" else s["shownUnit"]
        changed = mgdl != s["shown"]
        known = s["shown"] is not None and (unit is None or s["shownUnit"] is None or unit == s["shownUnit"])
        s.update(shown=mgdl, shownUnit=unit)
        if not known or (changed and not fresh):
            # the first number after connecting, or the same glucose in another unit: how old it is isn't known
            fresh = True
            did.append("held")
            if mgdl != s["lastMgdl"]:
                held.append([t, mgdl])
            continue
        fresh = True
        rate = RATE[trend] if kind == "VALUE" and trend is not None else None
        near = s["lastT"] is not None and t - s["lastT"] < SLOT["revise_s"]
        other_arrow = not changed and rate is not None and rate != s["lastRate"]
        # a held number posted again corrects nothing: only one that was seen changing, or the reading's own with its arrow
        if near and (changed or (other_arrow and mgdl == s["lastMgdl"])):
            s.update(lastMgdl=mgdl, lastRate=rate)
            out.append([s["lastT"], mgdl, rate])
            did.append("revised")
        elif not changed or near:
            did.append("same")
        else:
            s.update(lastT=t, lastMgdl=mgdl, lastRate=rate)
            out.append([t, mgdl, rate])
            did.append("reading")
    return out, did, held, s


runs = []


def V(t, mgdl, trend=0, unit="mg/dL"):
    return [t, "VALUE", mgdl, unit, trend]


def W(t, kind):
    return [t, kind, {"HIGH": HI, "LOW": LO}.get(kind), None, None]


CONNECT = ["connect"]


def R(name, events, want, did=None, about=None, state=None, held=None):
    got, what, unsure, _ = readings(events, state)
    assert got == want, (name, got)
    if did is not None:
        assert what == did, (name, what)
    if held is not None:
        assert unsure == held, (name, unsure)
    c = {"name": name}
    if about:
        c["about"] = about
    if state:
        c["state"] = state
    c.update(events=events, readings=got, did=what, held=unsure)
    runs.append(c)


R("the first number after connecting is held: it may be old. The next one that differs is a reading",
  [CONNECT, V(0, 120), V(30, 120), V(66, 124, 1), V(96, 124, 1)], [[66, 124, 1.5]],
  ["connect", "held", "same", "reading", "same"])
R("a post every 30 s, three at once with each new reading, the last number once more 6 s before the new one",
  [CONNECT, V(0, 120)] + [V(30 * i, 120) for i in range(1, 3)] + [V(66, 130, 1), V(67, 130, 1), V(68, 130, 1)]
  + [V(84 + 30 * i, 130, 1) for i in range(10)] + [V(360, 133, 1), V(361, 133, 1), V(385, 133, 1)]
  + [V(655, 133, 1), V(659, 128, -1), V(660, 128, -1)],
  [[66, 130, 1.5], [360, 133, 1.5], [659, 128, -1.5]],
  about="the pace of a G7 2.11.2 on Android 15 (xDrip+ discussion 4327's log), with made-up numbers")
R("the same number for 25 min: nothing new is claimed, the last reading gets older; the change is a reading",
  [CONNECT, V(0, 120), V(30, 124)] + [V(330 + 300 * i, 124) for i in range(5)] + [V(1830, 126)],
  [[30, 124, 0.0], [1830, 126, 0.0]],
  about="a steady glucose and a sensor out of range can look the same. health.json: what No data does meanwhile")
R("LOW that stays LOW is one reading", [CONNECT, V(0, 60, -3), W(300, "LOW"), W(600, "LOW"), V(900, 48, 1)],
  [[300, LO, None], [900, 48, 1.5]])
R("HIGH after a number", [CONNECT, V(0, 390, 2), W(300, "HIGH"), V(600, 396)], [[300, HI, None], [600, 396, 0.0]])
R("--- and the same number again is no reading; another number is",
  [CONNECT, V(0, 120), V(30, 124), W(330, "NO_VALUE"), V(360, 124), V(660, 124), V(960, 119, -1)],
  [[30, 124, 0.0], [960, 119, -1.5]])
R("out of range for an hour, then another number: a reading, nothing in between",
  [CONNECT, V(0, 120), V(30, 124)] + [W(330 + 600 * i, "NO_VALUE") for i in range(6)] + [V(3650, 98, -1)],
  [[30, 124, 0.0], [3650, 98, -1.5]])
R("nothing posted for an hour, then another number: when it changed isn't known, held",
  [CONNECT, V(0, 120), V(30, 124), V(3650, 98, -1), V(3950, 95, -1)], [[30, 124, 0.0], [3950, 95, -1.5]],
  ["connect", "held", "reading", "held", "reading"], held=[[0, 120], [3650, 98]])
R("nothing posted for over 12 min, then the last number again: a possible low is said, it isn't the one from before",
  [CONNECT, V(0, 90), V(30, 64), V(751, 64), V(1051, 60)], [[30, 64, 0.0], [1051, 60, 0.0]],
  ["connect", "held", "reading", "held", "reading"], held=[[0, 90], [751, 64]])
R("nothing posted for 12 min to the second: the number is still the last reading's",
  [CONNECT, V(0, 90), V(30, 64), V(750, 64)], [[30, 64, 0.0]], ["connect", "held", "reading", "same"], held=[[0, 90]])
R("back to the Dexcom app after another source, with the number of last time: held, so a low is said",
  [CONNECT, V(0, 90), V(30, 64), ["forget"], CONNECT, V(330, 64), V(630, 60)], [[30, 64, 0.0], [630, 60, 0.0]],
  ["connect", "held", "reading", "forget", "connect", "held", "reading"], held=[[0, 90], [330, 64]])
R("the same with LOW, days later", [CONNECT, V(0, 60), W(300, "LOW"), CONNECT, W(300000, "LOW")], [[300, LO, None]],
  held=[[0, 60], [300000, LO]])
R("another number 20 s after a reading corrects it (a calibration, or a catch-up): the same reading's time",
  [CONNECT, V(0, 120), V(30, 124), V(50, 131), V(330, 135)], [[30, 124, 0.0], [30, 131, 0.0], [330, 135, 0.0]],
  ["connect", "held", "reading", "revised", "reading"])
R("the arrow comes a second after the number", [CONNECT, V(0, 120), V(30, 131, None), V(31, 131, 2)],
  [[30, 131, None], [30, 131, 2.5]])
R("another arrow with the same number 5 min later proves nothing by itself",
  [CONNECT, V(0, 120), V(30, 124, 0), V(330, 124, 1)], [[30, 124, 0.0]])
R("the unit changed in the Dexcom app: the same glucose, no reading",
  [CONNECT, V(0, 120), V(30, 124), V(200, 124, 0, "mmol/L"), V(330, 124, 0, "mmol/L"), V(630, 121, 0, "mmol/L")],
  [[30, 124, 0.0], [630, 121, 0.0]], ["connect", "held", "reading", "held", "same", "reading"],
  about="6.9 mmol/L reads back as 124, another number would be held too")
R("the unit changed and the number rounds to another one: held",
  [CONNECT, V(0, 120), V(30, 125), V(200, 124, 0, "mmol/L")], [[30, 125, 0.0]], ["connect", "held", "reading", "held"])
R("the listener connects again with the same number", [CONNECT, V(0, 120), V(30, 124), CONNECT, V(400, 124), V(630, 126)],
  [[30, 124, 0.0], [630, 126, 0.0]])
R("the listener connects again with another number: how old it is isn't known, held",
  [CONNECT, V(0, 120), V(30, 124), CONNECT, V(4000, 98), V(4030, 98), V(4300, 95, -1)], [[30, 124, 0.0], [4300, 95, -1.5]])
R("Sukrara restarted (the state restored): held the same", [CONNECT, V(4000, 98), V(4300, 95, -1)], [[4300, 95, -1.5]],
  state={"shown": 124, "shownUnit": "mg/dL", "lastT": 30, "lastMgdl": 124, "lastRate": 0.0, "postT": 330})
R("84, the listener connects again and the app shows 52: no reading, but a possible low is said at once",
  [CONNECT, V(0, 90), V(30, 84), CONNECT, V(90, 52), V(120, 52), V(400, 52)], [[30, 84, 0.0]],
  ["connect", "held", "reading", "connect", "held", "same", "same"], held=[[0, 90], [90, 52]])
R("Sukrara starts at 7:00 and the app stopped at 2:00 with 52 on: held, at the time of its post",
  [CONNECT, V(7200, 52), V(25230, 97), V(25530, 99)], [[25530, 99, 0.0]], held=[[7200, 52], [25230, 97]])
R("LOW is the first thing after choosing the source", [CONNECT, W(0, "LOW"), W(30, "LOW"), V(300, 48, 1)], [[300, 48, 1.5]],
  held=[[0, LO]])
R("the listener connects again and the app shows the last reading's number: nothing to tell",
  [CONNECT, V(0, 90), V(30, 64), CONNECT, V(90, 64)], [[30, 64, 0.0]], held=[[0, 90]])
R("a refused post between two readings changes nothing",
  [CONNECT, V(0, 120), V(30, 124), [330, "NOT_RECOGNISED", None, None, None], V(631, 129, 1)],
  [[30, 124, 0.0], [631, 129, 1.5]])
R("a post older than the last one is skipped", [CONNECT, V(0, 120), V(330, 124), V(300, 120), V(331, 124)], [[330, 124, 0.0]],
  ["connect", "held", "reading", "older", "same"])
R("the phone's clock set back an hour: starts over", [CONNECT, V(7200, 120), V(7500, 124), V(4000, 124), V(4300, 127)],
  [[7500, 124, 0.0], [4300, 127, 0.0]], ["connect", "held", "reading", "held", "reading"])
R("the clock set back 9 min while the glucose falls: starts over at once, the low isn't lost",
  [CONNECT, V(0, 104), V(30, 100, -2), V(60, 100, -2), V(-450, 100, -2), V(-420, 60, -2), V(-120, 52, -1)],
  [[30, 100, -2.5], [-420, 60, -2.5], [-120, 52, -1.5]], ["connect", "held", "reading", "same", "held", "reading", "reading"])
R("a minute back is a correction of the clock: the posts of that minute are skipped",
  [CONNECT, V(0, 120), V(330, 124), V(270, 124), V(300, 124), V(331, 127)], [[330, 124, 0.0], [330, 127, 0.0]],
  ["connect", "held", "reading", "older", "older", "revised"])
R("the listener connects again and hands the post from before the newest: skipped, the next one counts",
  [CONNECT, V(0, 120), V(330, 124), CONNECT, V(90, 120), V(360, 124), V(630, 127)], [[330, 124, 0.0], [630, 127, 0.0]],
  ["connect", "held", "reading", "connect", "older", "same", "reading"])

dump("readings.json", {
    "_about": [
        "A Dexcom app's posts -> readings. Run by Android DexcomReadingsTest. The notification doesn't say when its glucose",
        "was measured, the app posts it again every 30 s, and it may keep the last number while the sensor is out of range. So",
        "a post is a reading only when its number is another one than the number before it, watched arriving; its time is",
        "the post's (seconds after the sensor sent it). The same number again is never a new reading: a steady glucose and",
        "an old one can look the same, and an old number shown as new is worse than none. It gets older on every surface;",
        "only the No data alert waits (health.json 'shown'). 'events': \"connect\" = the listener",
        "(re)connects, \"forget\" = read again after a time as another source's, or [post time s, state, mg/dL, unit, trend] as notification.json decides it. 'readings' = [t, mg/dL,",
        "rate] in the order they come (the same t again replaces it, dedup.json), rate = apps.json 'rates' (null for HI, LO",
        "and no arrow). 'did' per event: held (a number of unknown age: the first after connecting, or in another unit), same,",
        "reading, revised (another number or arrow within 'revise_s' of the reading: that reading's), none (no glucose),",
        "older (skipped). HIGH and LOW are numbers here (401, 39). 'state' = what is kept over a restart. A post older than the",
        "last by more than 'clockBack_s' means the clock was set back, but for the first one after connecting, handed again (up",
        "to 'handedBack_s'). After more than 'alive_s' without a post nothing from before is known. 'held' = [t, mg/dL] of each held number that isn't",
        "the last reading's: never a reading, graphed, sent or stored, but given to the alert engine at once, which judges it",
        "for a low alone (contracts/alerts SPEC \u00a71 'A number of unknown age'). t is always the post's own time: a number",
        "left up since the night isn't news when Sukrara starts in the morning.",
    ],
    **SLOT,
    "cases": runs,
})


# ================================================================== health.json: how it's going

# late_after_s: the second reading missed: no longer only late.
# low_below: a held number from here up is a low by nobody's rules (settings.json thresholdLow's highest).
# alive_s: how long a glucose post counts as a sign that the Dexcom app works: two rounds of the sensor and 2 min, so that
# an app that posts only with each reading may miss one (Android may also hold posts back while the phone sleeps).
HEALTH = {"steady_after_s": 360, "quiet_after_s": 60, "late_after_s": 600, "alive_s": ALIVE_S, "low_below": 120}
with open(os.path.join(HERE, "..", "..", "settings", "settings.json"), encoding="utf-8") as f:
    assert json.load(f)["numbers"]["thresholdLow"]["max"] == HEALTH["low_below"]
ST = {"accessNeeded": "dexcomAccess", "appMissing": "dexcomMissing", "appChanged": "dexcomChanged", "notPosting": "dexcomQuiet",
      "quickGlanceOff": "dexcomQuiet", "notRecognised": "dexcomChanged", "warmingUp": "warmingUp", "sensorEnded": "ended",
      "noReading": "noNewReadings", "waiting": "connecting", "unchanged": "late", "live": "live"}


def shown(f, state):
    """Whether an app that still posts shows a number that brings no reading, and which (contracts/alerts SPEC §1): "steady" = the last
    reading's with a flat arrow, so it can be a steady glucose and the No data alert waits ("The same number"); "old" = the last
    reading's, and it can't: LOW, HIGH, or a slanted arrow (1 mg/dL a minute moves any number between two readings); "held" = one of
    unknown age. With any of them the alert of a low goes on ("A low that lasts"). None = nothing of it."""
    if f["last"] not in ("VALUE", "HIGH", "LOW") or f["post_s"] > HEALTH["alive_s"]:
        return None
    if state == "waiting":
        return None if f["held_s"] is None else "held"
    if state != "unchanged":
        return None
    return "steady" if f["last"] == "VALUE" and f["arrow"] == 0 else "old"


def status(f, state):
    """What a wearer's phone tells followers."""
    what = shown(f, state)
    # at once: a follower's own No data may be set to 10 min, or less
    if what in ("steady", "old"):
        return {"steady": "dexcomSame", "old": "dexcomOld"}[what]
    # their phone has this number (sent as an alert event): before it is 15 min old they hear that it is still shown
    if what == "held" and f["held_s"] > HEALTH["steady_after_s"] and f["mgdl"] < HEALTH["low_below"]:
        return "dexcomUnsure"
    if state in ("unchanged", "waiting") and (f["reading_s"] or 0) > HEALTH["late_after_s"]:
        return "noNewReadings"
    return ST[state]


def health(f):
    """The state from what the phone knows, first match."""
    if not f["access"]:
        return "accessNeeded"
    if not f["installed"]:
        return "appMissing"
    if f["check"] == "failed":
        return "appChanged"
    if f["showing"] != "glucose" and f["showingFor_s"] >= HEALTH["quiet_after_s"]:
        return "quickGlanceOff" if f["showing"] == "other" else "notPosting"
    if f["refusedInARow"] >= 2:
        return "notRecognised"
    if f["last"] == "NO_VALUE":
        return f["reason"] if f["reason"] == "warmingUp" else "sensorEnded" if f["reason"] in ("sensorEnded", "sensorFailed") \
            else "noReading"
    if f["reading_s"] is None or f["held_s"] is not None:
        return "waiting"
    return "unchanged" if f["reading_s"] > HEALTH["steady_after_s"] else "live"


hs = []


def H(name, want, **kw):
    f = {"access": True, "installed": True, "check": "passed", "showing": "glucose", "showingFor_s": 600, "refusedInARow": 0,
         "last": "VALUE", "mgdl": 112, "arrow": 0, "reason": None, "post_s": 20, "reading_s": 60, "held_s": None, **kw}
    if f["last"] != "VALUE":
        f["arrow"] = None
        f["mgdl"] = {"HIGH": HI, "LOW": LO}.get(f["last"])
    if f["last"] is None:
        f["post_s"] = None
    got = health(f)
    assert got == want, (name, got)
    hs.append({"name": name, "facts": f, "state": got, "st": status(f, got), "shown": shown(f, got)})


H("readings coming", "live")
H("notification access never given, or taken away", "accessNeeded", access=False, installed=False)
H("no Dexcom app Sukrara reads on this phone", "appMissing", installed=False, showing="none", last=None, reading_s=None)
H("the Dexcom app updated and the self-check failed", "appChanged", check="failed")
H("only Dexcom app is running shows: Quick Glance is off", "quickGlanceOff", showing="other", last=None, reading_s=None)
H("the same, just after a restart of the Dexcom app", "live", showing="other", showingFor_s=10)
H("the person swiped the glucose away; Dexcom app is running stays", "quickGlanceOff", showing="other", reading_s=700)
H("no Dexcom notification at all: notifications off, or the app isn't running", "notPosting", showing="none", last=None, reading_s=None)
H("the first number waits for the next: it can't hold No data back", "waiting", reading_s=None, held_s=90)
H("another number after the listener connected again: held, the reading before it is another one", "waiting", held_s=600, reading_s=1500, mgdl=142)
H("the same, a moment after", "waiting", held_s=30, reading_s=90)
H("a held low for 6 min: followers hear that it is still shown", "waiting", held_s=361, reading_s=500, mgdl=52)
H("a held LOW for 40 min, and never a reading", "waiting", held_s=2400, reading_s=None, last="LOW")
H("a held 119 is a low by somebody's rules, 120 by nobody's", "waiting", held_s=400, reading_s=460, mgdl=119)
H("a held 120", "waiting", held_s=400, reading_s=460, mgdl=120)
H("a held low from an app that posted nothing for longer than 12 min", "waiting", held_s=1500, reading_s=1600, post_s=721, mgdl=52)
H("the same number for over 6 min: steady, or out of range", "unchanged", reading_s=700)
H("the same number for 6 min to the second: on time", "live", reading_s=360)
H("a second later: No data waits and followers know why", "unchanged", reading_s=361)
H("the same number for 10 min, its arrow rises", "unchanged", arrow=1, reading_s=600)
H("a 52 with a flat arrow: No data's own rule says that it doesn't wait there, the low goes on", "unchanged", reading_s=1500, mgdl=52)
H("the same number, but its arrow rises: not a steady glucose", "unchanged", arrow=1, reading_s=1500)
H("the same number without an arrow", "unchanged", arrow=None, reading_s=1500)
H("the same number, and the Dexcom app posted nothing for 12 min: the last sign still counts", "unchanged", post_s=720, reading_s=1500)
H("no post for longer: the app may have died with its notification up", "unchanged", post_s=721, reading_s=1500)
H("the same number for 50 min: the alert's own limit (45 min) isn't decided here", "unchanged", reading_s=3000)
H("LOW that stays", "unchanged", last="LOW", reading_s=700)
H("LOW that stays for longer: No data never waits for it", "unchanged", last="LOW", reading_s=1100)
H("HIGH that stays", "unchanged", last="HIGH", reading_s=1100)
H("---", "noReading", last="NO_VALUE", reading_s=700)
H("Signal Loss", "noReading", last="NO_VALUE", reason="signalLoss", reading_s=900)
H("the sensor warming up", "warmingUp", last="NO_VALUE", reason="warmingUp", reading_s=None)
H("the sensor's time is over", "sensorEnded", last="NO_VALUE", reason="sensorEnded", reading_s=1200)
H("the sensor failed", "sensorEnded", last="NO_VALUE", reason="sensorFailed", reading_s=1200)
H("one post refused", "live", refusedInARow=1)
H("one post refused while the number repeats at night: the newest one Sukrara could read still counts", "unchanged", refusedInARow=1,
  reading_s=1500)
H("one post refused while LOW stays", "unchanged", last="LOW", refusedInARow=1, reading_s=1500)
H("two posts in a row refused", "notRecognised", refusedInARow=2, reading_s=400)
H("two in a row refused while the number repeats: nobody knows what it shows now", "notRecognised", refusedInARow=2, reading_s=1500)
H("only posts that aren't signed by Dexcom, or whose resources don't load: they show, so it isn't *no notification*", "notRecognised",
  last=None, refusedInARow=2, reading_s=None)

dump("health.json", {
    "_about": [
        "How reading a Dexcom app's notification is going. Run by Android DexcomHealthTest. 'facts': 'showing' = what of the",
        "app is in the notification shade now (getActiveNotifications: glucose = a post with the glucose's view, other = only",
        "other posts of it, none; one Sukrara refuses counts as glucose), 'showingFor_s' = since when, 'last' = the state of the last",
        "glucose post Sukrara could read (one it refused only counts in 'refusedInARow'), 'mgdl' = its number, 'reason' = its reason,",
        "'arrow' = its trend (null = none), 'post_s' = the newest post's age, 'reading_s' = the newest reading's age (null = none",
        "since it was chosen), 'held_s' = the age of the number shown when it is a held one (readings.json), null = the last reading's.",
        "States, first match: accessNeeded, appMissing, appChanged, quickGlanceOff, notPosting (after 'quiet_after_s'),",
        "notRecognised (two in a row), warmingUp, sensorEnded, noReading, waiting (no reading yet, or a held number), unchanged",
        "(the last reading's number for more than 'steady_after_s'), live. 'st' = what a wearer's phone tells followers",
        "(contracts/sources/status.json). 'shown' = the number an app that still posts (within 'alive_s') shows without bringing a",
        "reading: 'steady' (the last reading's, a flat arrow), 'old' (the last reading's: LOW, HIGH, a slanted or no arrow), 'held' (one",
        "of unknown age), null. The alert engine gets it with 'the last post + alive_s' as the time it may believe it (contracts/alerts",
        "SPEC \u00a71 'The same number', 'A low that lasts'; scenarios/dexcomapp.txt), and its end as soon as it is null. Followers:",
        "'dexcomSame', 'dexcomOld', and for a held one below 'low_below' that is older than 'steady_after_s' 'dexcomUnsure'.",
    ],
    **HEALTH,
    "cases": hs,
})
