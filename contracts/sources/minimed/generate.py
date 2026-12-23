# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# Writes the MiniMed notification fixtures (python3 -I generate.py): notification.json, slots.json, health.json.
# docs/51 "Contracts", docs/49 "The notification". The rules below are THE reference both readers implement (Android
# :core:model minimed/MiniMedRead, MiniMedSlots, MiniMedHealth; the Mac only the CareLink half of health.json); change
# a rule or a case here, run it, review the diff.
# Synthetic only: the words are our own (never MiniMed's strings), the readings are made up. The view ids, the
# drawable names and the status channel's prefix are MiniMed's resource names (identifiers the reader looks up by name
# in the installed app, docs/49): the reader needs them, nothing a person reads.
import json
import math
import os
import re

HERE = os.path.dirname(os.path.abspath(__file__))


def dump(name, obj):
    with open(os.path.join(HERE, name), "w", encoding="utf-8") as f:
        json.dump(obj, f, ensure_ascii=False, indent=1)
        f.write("\n")


# ================================================================== notification.json: one post -> what it says

STATUS_CHANNEL = "STATUS_CHANNEL_ID"  # the status notification's channel id starts with it
VIEWS = ["sg", "sg_value", "sg_trend", "updating", "reconnecting_to_pump", "message", "message_icon",
         "message_active_insulin_value", "auto_mode_shield", "plgm_state"]
ARROWS = {}
for n in (1, 2, 3):
    for d, sign in (("up", 1), ("down", -1)):
        for tone in ("black", "white"):
            ARROWS[f"sg_rate_{n}_{'arrow' if n == 1 else 'arrows'}_{d}_{tone}"] = sign * n
MGDL_RANGE = (40, 400)  # what MiniMed shows; outside it: its high / low phrases
MMOL_RANGE = (2.2, 22.2)
MMOL = 18.0182

# The words a reader loads from the installed app, per language, in the shapes the app has them: the unit words, the
# high / low phrases in three forms (with a line break; without the unit, 'nu'; one line with the unit as %s, 'line'),
# the status texts, the active-insulin label and value format, and the sensor messages with their kind. Our own words.
WORDS = {
    "en": {
        "sep": ".", "mgdl": "mg/dL", "mmol": "mmol/L", "empty": "--- {unit}", "updating": "Refreshing…",
        "reconnecting": "Looking for the pump…", "iobLabel": "Insulin on board", "iob": "{v} U",
        "high": {"mgdl": ["Over 400\nmg/dL", "Over 400", "Over 400 %s"], "mmol": ["Over 22.2\nmmol/L", "Over 22.2", "Over 22.2 %s"]},
        "low40": {"mgdl": ["Under 40\nmg/dL", "Under 40", "Under 40 %s"], "mmol": ["Under 2.2\nmmol/L", "Under 2.2", "Under 2.2 %s"]},
        "low50": {"mgdl": ["Under 50\nmg/dL", "Under 50", "Under 50 %s"], "mmol": ["Under 2.8\nmmol/L", "Under 2.8", "Under 2.8 %s"]},
        "messages": {"warmUp": "Sensor getting ready", "noSignal": "Sensor not heard", "calibration": "Fingerstick needed",
                     "suspended": "Insulin paused"},
    },
    "es": {
        "sep": ",", "mgdl": "mg/dL", "mmol": "mmol/L", "empty": "--- {unit}", "updating": "Refrescando…",
        "reconnecting": "Buscando la bomba…", "iobLabel": "Insulina a bordo", "iob": "{v} U",
        "high": {"mgdl": ["Más de 400\nmg/dL", "Más de 400", "Más de 400 %s"], "mmol": ["Más de 22,2\nmmol/L", "Más de 22,2", "Más de 22,2 %s"]},
        "low40": {"mgdl": ["Menos de 40\nmg/dL", "Menos de 40", "Menos de 40 %s"], "mmol": ["Menos de 2,2\nmmol/L", "Menos de 2,2", "Menos de 2,2 %s"]},
        "low50": {"mgdl": ["Menos de 50\nmg/dL", "Menos de 50", "Menos de 50 %s"], "mmol": ["Menos de 2,8\nmmol/L", "Menos de 2,8", "Menos de 2,8 %s"]},
        "messages": {"warmUp": "Sensor preparándose", "noSignal": "Sin noticias del sensor", "calibration": "Hace falta un pinchazo",
                     "suspended": "Insulina en pausa"},
    },
    "de": {
        "sep": ",", "mgdl": "mg/dl", "mmol": "mmol/l", "empty": "--- {unit}", "updating": "Wird erneuert …",
        "reconnecting": "Pumpe wird gesucht …", "iobLabel": "Insulin im Körper", "iob": "{v} E",
        "high": {"mgdl": ["Mehr als 400\nmg/dl", "Mehr als 400", "Mehr als 400 %s"], "mmol": ["Mehr als 22,2\nmmol/l", "Mehr als 22,2", "Mehr als 22,2 %s"]},
        "low40": {"mgdl": ["Weniger als 40\nmg/dl", "Weniger als 40", "Weniger als 40 %s"], "mmol": ["Weniger als 2,2\nmmol/l", "Weniger als 2,2", "Weniger als 2,2 %s"]},
        "low50": {"mgdl": ["Weniger als 50\nmg/dl", "Weniger als 50", "Weniger als 50 %s"], "mmol": ["Weniger als 2,8\nmmol/l", "Weniger als 2,8", "Weniger als 2,8 %s"]},
        "messages": {"warmUp": "Sensor macht sich bereit", "noSignal": "Sensor nicht gehört", "calibration": "Blutzucker messen",
                     "suspended": "Insulin pausiert"},
    },
}
LIMITS = {"high": 400, "low40": 40, "low50": 50}


def norm(s):
    """THE text normalisation: … and ... as one '.', any run of whitespace (space, tab, line break) as one space,
    trimmed, lower case (locale-independent). Applied to the loaded words and to every text compared with them."""
    s = s.replace("…", ".").replace("...", ".")
    s = re.sub(r"[ \t\n\r\f\v]+", " ", s).strip()
    return s.lower()


def vocabulary():
    """What the loader gives the reader: every language's words, normalised and merged."""
    mg, mmol, high, low, msgs = set(), set(), {}, {}, {}
    for w in WORDS.values():
        mg.add(norm(w["mgdl"]))
        mmol.add(norm(w["mmol"]))
        for key, limit in LIMITS.items():
            into = high if key == "high" else low
            for unit in ("mgdl", "mmol"):
                plain, nu, line = w[key][unit]
                into[norm(plain)] = limit
                into[norm(nu)] = limit
                into[norm(line.replace("%s", w[unit]))] = limit
        for kind, text in w["messages"].items():
            msgs[norm(text)] = kind
    return {
        "mgdl": sorted(mg), "mmol": sorted(mmol),
        "high": dict(sorted(high.items())), "low": dict(sorted(low.items())),
        "arrows": ARROWS, "messages": dict(sorted(msgs.items())),
    }


VOCAB = vocabulary()
NUMBER = re.compile(r"([0-9]{1,3}(?:[.,][0-9]{1,3})?)")
VALUE = re.compile(r"^([0-9]{1,3}(?:[.,][0-9]{1,2})?) ?(.*)$")
TITLE = re.compile(r"^[ \t]*([↑↓⇈⇊]*)[ \t]*([0-9]{1,3}(?:[.,][0-9]{1,2})?)[ \t]*(.*?)[ \t]*$")
TITLE_ARROWS = {"↑": 1, "↓": -1, "⇈": 2, "⇊": -2}


def number(s):
    m = NUMBER.search(s or "")
    return float(m.group(1).replace(",", ".")) if m else None


def round_half_up(x):
    return int(math.floor(x + 0.5))


def unit_of(word, shown, v):
    w = norm(word)
    if w in v["mgdl"]:
        return "mg/dL"
    if w in v["mmol"]:
        return "mmol/L"
    if w == "":
        return "mmol/L" if ("." in shown or "," in shown or float(shown.replace(",", ".")) < 35) else "mg/dL"
    return None


def to_mgdl(value, unit):
    if unit == "mg/dL":
        return int(value) if MGDL_RANGE[0] <= value <= MGDL_RANGE[1] and value == math.floor(value) else None
    return round_half_up(value * MMOL) if MMOL_RANGE[0] <= value <= MMOL_RANGE[1] else None


def result(state, **kw):
    r = {"state": state, "mgdl": None, "unit": None, "arrows": None, "iob": None, "smartGuard": None,
         "message": None, "messageKind": None, "via": None}
    r.update(kw)
    return r


def decide(snap, v=VOCAB):
    """One post -> what it says. IGNORED: not MiniMed's status notification (not ongoing; neither the status layout nor
    the status channel). Then the layout by view id when it has `sg_value`, else the title and text."""
    if not snap["ongoing"]:
        return result("IGNORED")
    views = snap["views"]
    if views is not None and views.get("sg_value") is not None:
        return layout(snap, views, v)
    if (snap["channel"] or "").startswith(STATUS_CHANNEL):
        return text(snap, v)
    return result("IGNORED")


def layout(snap, views, v):
    def shown(name):
        x = views.get(name)
        return x is not None and x["shown"]

    iobv = views.get("message_active_insulin_value")
    iob = number(iobv["text"]) if iobv is not None else None
    base = {"iob": iob, "smartGuard": shown("auto_mode_shield"), "via": "layout"}
    if shown("reconnecting_to_pump"):
        return result("RECONNECTING", **base)
    if shown("updating"):
        return result("UPDATING", **base)
    if not shown("sg"):
        msg = (views.get("message") or {}).get("text")
        if shown("message") and msg and msg.strip():
            return result("MESSAGE", message=msg, messageKind=v["messages"].get(norm(msg)), **base)
        return result("NOT_RECOGNISED", **base)
    raw = norm(views["sg_value"]["text"] or "")
    if raw in v["high"]:
        return result("HIGH", mgdl=v["high"][raw], **base)
    if raw in v["low"]:
        return result("LOW", mgdl=v["low"][raw], **base)
    m = VALUE.match(raw)
    if not m:
        if not re.search(r"[0-9]", raw) and "--" in raw:
            return result("NO_VALUE", **base)
        return result("NOT_RECOGNISED", **base)
    shown_n = m.group(1)
    unit = unit_of(m.group(2), shown_n, v)
    if unit is None:
        return result("NOT_RECOGNISED", **base)
    mgdl = to_mgdl(float(shown_n.replace(",", ".")), unit)
    if mgdl is None:
        return result("NOT_RECOGNISED", **base)
    arrows = 0
    if shown("sg_trend"):
        d = views["sg_trend"].get("drawable")
        if d not in v["arrows"]:
            return result("NOT_RECOGNISED", **base)
        arrows = v["arrows"][d]
    t = NUMBER.search(snap["title"] or "")
    if t and t.group(1).replace(",", ".") != shown_n.replace(",", "."):
        return result("NOT_RECOGNISED", **base)
    return result("VALUE", mgdl=mgdl, unit=unit, arrows=arrows, **base)


def text(snap, v):
    found = NUMBER.findall(snap["text"] or "")
    iob = float(found[-1].replace(",", ".")) if found else None
    base = {"iob": iob, "via": "text"}
    title = snap["title"]
    if title is None:
        return result("NOT_RECOGNISED", **base)
    nt = norm(title)
    if nt in v["high"]:
        return result("HIGH", mgdl=v["high"][nt], **base)
    if nt in v["low"]:
        return result("LOW", mgdl=v["low"][nt], **base)
    m = TITLE.match(title)
    if not m:
        return result("NOT_RECOGNISED", **base)
    unit = unit_of(m.group(3), m.group(2), v)
    if unit is None:
        return result("NOT_RECOGNISED", **base)
    mgdl = to_mgdl(float(m.group(2).replace(",", ".")), unit)
    if mgdl is None:
        return result("NOT_RECOGNISED", **base)
    return result("VALUE", mgdl=mgdl, unit=unit, arrows=sum(TITLE_ARROWS[c] for c in m.group(1)), **base)


# ------------------------------------------------------------------ the cases

T = 1797120000  # a post time (2026-12-12 21:20 UTC); only slots.json uses times


def view(shown=True, text=None, drawable=None, kind="text"):
    if kind == "image":
        return {"shown": shown, "drawable": drawable}
    if kind == "flag":
        return {"shown": shown}
    return {"shown": shown, "text": text}


def status(w, value=None, drawable=None, updating=False, reconnecting=False, message=None, iob="1{sep}250",
           shield=True):
    """MiniMed's status layout filled the way the app fills it (docs/49 SelfTest): every view present."""
    return {
        "sg": view(value is not None, kind="flag"),
        "sg_value": view(value is not None, value),
        "sg_trend": view(drawable is not None, drawable=drawable, kind="image"),
        "updating": view(updating, w["updating"] if updating else None),
        "reconnecting_to_pump": view(reconnecting, w["reconnecting"] if reconnecting else None),
        "message": view(message is not None, message),
        "message_icon": view(message is not None, kind="flag"),
        "message_active_insulin_value": view(True, w["iob"].format(v=iob.format(sep=w["sep"]))),
        "auto_mode_shield": view(shield, kind="flag"),
        "plgm_state": view(False, kind="flag"),
    }


def snap(views, title=None, text_=None, ongoing=True, channel=STATUS_CHANNEL + "_1"):
    return {"ongoing": ongoing, "channel": channel, "postTime": T, "title": title, "text": text_, "views": views}


def arrow_title(arrows, n, unit):
    return ("↑" * arrows if arrows > 0 else "↓" * -arrows) + f" {n} {unit}"


cases = []


def C(name, s, expect=None):
    got = decide(s)
    if expect is not None:
        for k, want in expect.items():
            assert got[k] == want, (name, k, got[k], want)
    cases.append({"name": name, "snapshot": s, "expect": got})


trend_list = [(0, None)] + [(sign * n, f"sg_rate_{n}_{'arrow' if n == 1 else 'arrows'}_{d}_white")
                            for n in (1, 2, 3) for d, sign in (("up", 1), ("down", -1))]
for lang, w in WORDS.items():
    sep = w["sep"]
    mmol_n = f"7{sep}6"
    for arrows, drawable in trend_list:
        C(f"{lang}: 137 mg/dL, {arrows} arrows", snap(status(w, f"137 {w['mgdl']}", drawable), arrow_title(arrows, 137, w["mgdl"])),
          {"state": "VALUE", "mgdl": 137, "unit": "mg/dL", "arrows": arrows, "iob": 1.25, "smartGuard": True})
        C(f"{lang}: {mmol_n} mmol/L, {arrows} arrows", snap(status(w, f"{mmol_n} {w['mmol']}", drawable), arrow_title(arrows, mmol_n, w["mmol"])),
          {"state": "VALUE", "mgdl": 137, "unit": "mmol/L", "arrows": arrows})
    for key, limit in LIMITS.items():
        state = "HIGH" if key == "high" else "LOW"
        for unit in ("mgdl", "mmol"):
            plain, nu, line = w[key][unit]
            C(f"{lang}: {key} {unit}, with a line break", snap(status(w, plain), plain), {"state": state, "mgdl": limit})
            C(f"{lang}: {key} {unit}, without the unit", snap(status(w, nu)), {"state": state, "mgdl": limit})
            C(f"{lang}: {key} {unit}, on one line", snap(status(w, line.replace("%s", w[unit]))), {"state": state, "mgdl": limit})
    empty = w["empty"].format(unit=w["mgdl"])
    C(f"{lang}: no value yet", snap(status(w, empty), empty), {"state": "NO_VALUE"})
    C(f"{lang}: updating", snap(status(w, updating=True), w["updating"]), {"state": "UPDATING"})
    C(f"{lang}: reconnecting to the pump, no active insulin", snap(status(w, reconnecting=True, iob="---"), w["reconnecting"]),
      {"state": "RECONNECTING", "iob": None})
    for kind, msg in w["messages"].items():
        C(f"{lang}: a sensor message ({kind})", snap(status(w, message=msg), msg), {"state": "MESSAGE", "message": msg, "messageKind": kind})
    C(f"{lang}: a message Sukrara doesn't know: said as it is", snap(status(w, message="Lorem ipsum"), "Lorem ipsum"),
      {"state": "MESSAGE", "messageKind": None})
    # refused, never guessed
    C(f"{lang}: 999 mg/dL is out of range", snap(status(w, f"999 {w['mgdl']}")), {"state": "NOT_RECOGNISED"})
    C(f"{lang}: 30 mmol/L is out of range", snap(status(w, f"30 {w['mmol']}")), {"state": "NOT_RECOGNISED"})
    C(f"{lang}: an unknown unit word", snap(status(w, "137 xyz")), {"state": "NOT_RECOGNISED"})
    C(f"{lang}: words in the value's place", snap(status(w, "Lorem ipsum")), {"state": "NOT_RECOGNISED"})
    C(f"{lang}: the title disagrees with the layout", snap(status(w, f"137 {w['mgdl']}"), f" 150 {w['mgdl']}"), {"state": "NOT_RECOGNISED"})
    C(f"{lang}: a fractional mg/dL", snap(status(w, f"137{sep}5 {w['mgdl']}")), {"state": "NOT_RECOGNISED"})
    C(f"{lang}: an arrow picture Sukrara doesn't know", snap(status(w, f"137 {w['mgdl']}", "sg_rate_4_arrows_up_white")), {"state": "NOT_RECOGNISED"})
    C(f"{lang}: neither a value nor a message", snap(status(w)), {"state": "NOT_RECOGNISED"})
    # the text path: the layout gone (MiniMed changed it), the status channel still
    iob_text = f"{w['iobLabel']} " + w["iob"].format(v=f"1{sep}250")
    C(f"{lang}: text, rising", snap(None, f"↑ 168 {w['mgdl']}", iob_text), {"state": "VALUE", "mgdl": 168, "arrows": 1, "iob": 1.25, "via": "text", "smartGuard": None})
    C(f"{lang}: text, steady", snap(None, f" 137 {w['mgdl']}", iob_text), {"state": "VALUE", "mgdl": 137, "arrows": 0, "via": "text"})
    C(f"{lang}: text, mmol/L", snap(None, f" {mmol_n} {w['mmol']}", iob_text), {"state": "VALUE", "mgdl": 137, "unit": "mmol/L", "via": "text"})
    C(f"{lang}: text, high", snap(None, w["high"]["mgdl"][0]), {"state": "HIGH", "mgdl": 400, "via": "text"})
    C(f"{lang}: text, words only", snap(None, "MiniMed Mobile"), {"state": "NOT_RECOGNISED", "via": "text"})

en = WORDS["en"]
other = {k: None for k in VIEWS}
other["notification_header"] = view(True, "Low glucose")
C("another of MiniMed's layouts on the status channel: its ids are missing, the title decides",
  snap(other, " 137 mg/dL"), {"state": "VALUE", "mgdl": 137, "via": "text", "iob": None})
C("an alert (not ongoing) is ignored, whatever it says",
  snap(status(en, "55 mg/dL"), " 55 mg/dL", ongoing=False, channel="ALERT_CHANNEL_ID_2"), {"state": "IGNORED"})
C("another ongoing notification of MiniMed's (not the status one) is ignored",
  snap(None, "Sending logs", ongoing=True, channel="LOGS_CHANNEL_ID"), {"state": "IGNORED"})
C("SmartGuard off: the shield hidden", snap(status(en, "120 mg/dL", shield=False), " 120 mg/dL"),
  {"state": "VALUE", "smartGuard": False})
C("an arrow shown without a picture", snap(dict(status(en, "120 mg/dL"), sg_trend=view(True, drawable=None, kind="image")), " 120 mg/dL"),
  {"state": "NOT_RECOGNISED"})
C("the value's view hidden by its parent: a message instead", snap(dict(status(en, message=en["messages"]["noSignal"]))),
  {"state": "MESSAGE", "messageKind": "noSignal"})
C("German active insulin with a comma", snap(status(WORDS["de"], "120 mg/dl", iob="0{sep}500"), " 120 mg/dl"),
  {"state": "VALUE", "iob": 0.5})
C("a value without a unit word: a whole number is mg/dL", snap(status(en, "120")), {"state": "VALUE", "unit": "mg/dL", "mgdl": 120})
C("a value without a unit word: a decimal is mmol/L", snap(status(en, "6.7")), {"state": "VALUE", "unit": "mmol/L", "mgdl": 121})
C("the edges: 40 mg/dL", snap(status(en, "40 mg/dL")), {"state": "VALUE", "mgdl": 40})
C("the edges: 400 mg/dL", snap(status(en, "400 mg/dL")), {"state": "VALUE", "mgdl": 400})
C("the edges: 2.2 mmol/L", snap(status(en, "2.2 mmol/L")), {"state": "VALUE", "mgdl": 40})
C("the edges: 22.2 mmol/L", snap(status(en, "22.2 mmol/L")), {"state": "VALUE", "mgdl": 400})
C("39 mg/dL is below what MiniMed shows: refused", snap(status(en, "39 mg/dL")), {"state": "NOT_RECOGNISED"})

dump("notification.json", {
    "_about": [
        "THE MiniMed Mobile notification reader (docs/51 'Contracts', docs/49 'The notification'): one post of MiniMed",
        "Mobile's ongoing status notification -> what it says. Run by Android MiniMedReadTest (:core:model, pure JVM);",
        "every future reader takes the same snapshot. Synthetic: the words are Sukrara's own, in three languages (one with",
        "a comma decimal); the view ids, drawable names and the status channel's prefix are MiniMed's resource names, which",
        "the reader looks up by name in the installed app. 'words' = what the loader reads per language (unit words; the",
        "high / low phrases with a line break, without the unit, on one line with the unit as %s; the status texts; the",
        "sensor messages and their kind); 'vocabulary' = what the reader gets: every language's words through 'norm' and",
        "merged ('high' / 'low': phrase -> the limit in mg/dL; 'arrows': drawable name -> arrows, + up, - down;",
        "'messages': message -> its kind). 'norm' = … and ... as one '.', each run of whitespace (space, tab, line break)",
        "as one space, trimmed, lower case (locale-independent).",
        "'snapshot' = {ongoing, channel, postTime (epoch s), title, text, views}: 'views' by MiniMed's view id, each",
        "{shown, text} / {shown, drawable} / {shown}, null = the layout has no such view; 'views' null = no custom layout.",
        "'shown' = visible up to the layout's root (the extractor's job); 'drawable' = the arrow picture's name as the",
        "extractor matched it against MiniMed's arrows (null = no match).",
        "The rule (generate.py 'decide'), first match: not ongoing -> IGNORED. With 'sg_value' in the layout, by view:",
        "reconnecting_to_pump shown -> RECONNECTING; updating shown -> UPDATING; sg hidden -> MESSAGE when message is shown",
        "and not blank (its text as it is, its kind from 'messages' or null), else NOT_RECOGNISED; the value's text",
        "normalised is a high / low phrase -> HIGH / LOW with its limit; '<number> <unit word>' (number = 1-3 digits, '.'",
        "or ',' and 1-2 decimals) else '---' without digits -> NO_VALUE; the unit from the unit words (none: a decimal or",
        "a number under 35 is mmol/L); in range (40-400 whole mg/dL, 2.2-22.2 mmol/L -> mg/dL = round half up of x",
        "18.0182); sg_trend shown -> its drawable must be a known arrow; the title's first number, if any, must equal the",
        "value's -> VALUE. Anything else NOT_RECOGNISED, never a guess. Without 'sg_value': the status channel (its id",
        "starts with 'statusChannel') -> the title and text ('via' text): a high / low phrase, else '<arrows> <number>",
        "<unit>' with ↑ ↓ (1) ⇈ ⇊ (2) as arrows; the active insulin = the text's last number. Else IGNORED.",
        "'expect': state VALUE / HIGH / LOW / NO_VALUE / UPDATING / RECONNECTING / MESSAGE / NOT_RECOGNISED / IGNORED,",
        "mgdl (VALUE; the limit for HIGH / LOW), unit, arrows, iob (the first number of message_active_insulin_value,",
        "null when it has none: '--- U'), smartGuard (auto_mode_shield shown; null on the text path), message,",
        "messageKind, via (layout / text). Every key is always there."
    ],
    "statusChannel": STATUS_CHANNEL,
    "views": VIEWS,
    "words": WORDS,
    "vocabulary": VOCAB,
    "cases": cases,
})


# ================================================================== slots.json: posts -> readings

SLOTS = {"delay_s": 65, "settle_s": 5, "slot_s": 300, "window_s": [40, 150], "learn": 6, "learnMin": 3,
         "resetOff_s": 30}
RATE = {0: 0.0, 1: 1.5, -1: -1.5, 2: 2.5, -2: -2.5, 3: 3.5, -3: -3.5}
LO, HI = 39, 401
GLUCOSE = ("VALUE", "HIGH", "LOW")


def circ(d, slot=SLOTS["slot_s"]):
    """d folded into (-slot/2, slot/2]."""
    d %= slot
    return d - slot if d > slot // 2 else d


def phase_of(offsets):
    ref = offsets[0]
    ds = sorted(circ(o - ref) for o in offsets)
    return (ref + ds[(len(ds) - 1) // 2]) % SLOTS["slot_s"]


def slots(posts, care_link_phase=None):
    """posts: [post time, state, mgdl, arrows] (decided). Returns (readings [t, mgdl, rate], final phase)."""
    s = SLOTS
    settled = []
    for p in posts:
        if settled and p[0] - settled[-1][0] <= s["settle_s"]:
            settled[-1] = p  # a burst settles to its last post
        else:
            settled.append(p)
    offsets, last, before, out = [], None, None, []
    phase = care_link_phase
    for post, state, mgdl, arrows in settled:
        if state not in GLUCOSE:
            continue
        value = mgdl if state == "VALUE" else (HI if state == "HIGH" else LO)
        rate = RATE[arrows] if state == "VALUE" else None
        changed = last is None or value != last[1]
        if changed and last is not None:
            off = (post - s["delay_s"]) % s["slot_s"]
            if care_link_phase is None:
                if phase is not None and abs(circ(off - phase)) > s["resetOff_s"]:
                    offsets = []
                    phase = None
                offsets = (offsets + [off])[-s["learn"]:]
                phase = phase_of(offsets) if len(offsets) >= s["learnMin"] else None
        # the grid: the learnt (or CareLink's) phase, else the one the last reading gives (its post - delay_s): a
        # steady value is a reading from the first one on
        grid = phase if phase is not None else (last[0] % s["slot_s"] if last is not None else None)
        g = None
        if grid is not None:
            k = math.ceil((post - s["window_s"][1] - grid) / s["slot_s"])
            cand = grid + k * s["slot_s"]
            if s["window_s"][0] <= post - cand <= s["window_s"][1]:
                g = cand
        t = g if g is not None else post - s["delay_s"]
        if not changed and (g is None or g == last[0]):
            continue
        if last is not None and abs(t - last[0]) < s["slot_s"] // 2:
            # two values in one slot: the post before still said the reading before this one (after a reconnect, docs/49
            # "Timing"). This is the slot's; that one was the slot's before, unless that has its own
            t, was = last[0], last[0] - s["slot_s"]
            if before is not None and before < was - s["slot_s"] // 2:
                out.append([was, last[1], None])
                before = was
        elif last is not None:
            before = last[0]
        last = (t, value)
        out.append([t, value, rate])
    # a re-send of a slot replaces it: the last one per time stays
    seen = {}
    for r in out:
        seen[r[0]] = r
    return [seen[t] for t in sorted(seen)], phase


seqs = []


def S(name, posts, care_link_phase=None, expect=None, about=None):
    readings, phase = slots(posts, care_link_phase)
    if expect is not None:
        assert readings == expect, (name, readings)
    c = {"name": name}
    if about:
        c["about"] = about
    c.update({"careLinkPhase": care_link_phase, "posts": posts, "readings": readings, "phase": phase})
    seqs.append(c)


def V(t, mgdl, arrows=0):
    return [t, "VALUE", mgdl, arrows]


# the pump's grid at 0, 300, 600 … (seconds); MiniMed posts 55-76 s after each reading (docs/49)
S("a changing value: unsnapped until the phase is learnt (3 changes), then on the grid",
  [V(55, 120), V(367, 124, 1), V(676, 129, 1), V(960, 135, 2), V(1270, 138, 1), V(1565, 140)],
  about="the first reading at its post - 65; the phase is the median of (post - 65) mod 300 over the changes")
S("the 20:19 double post: the old glucose with the new active insulin, then the new one 1 s later: one reading",
  [V(60, 120), V(365, 124), V(665, 128), V(975, 128), V(976, 133, 1)])
S("a steady value with the phase known: one reading per slot",
  [V(65, 118)] + [V(65 + 300 * i, 118) for i in range(1, 4)], care_link_phase=0)
S("a steady value before the phase is known: one reading a slot, on the grid the first reading gives",
  [V(60, 118), V(362, 118), V(661, 118)],
  about="the first at 60 - 65 = -5: the next slots are 295, 595, each taken by the first post in its window")
# the field trace of 2026-12-12 (a 780G at a flat 53 ↓, here 120): the real posts 300 s apart, active-insulin-only
# re-posts 10 s and 68 s after them; Sukrara connected after the first real post
S("a steady value from the first reading: the field trace (re-posts of active insulin 10 s and 68 s after)",
  [V(55, 120, -1), V(65, 120, -1), V(353, 120, -1), V(363, 120, -1), V(421, 120, -1), V(655, 120, -1),
   V(665, 120, -1), V(723, 120, -1), V(955, 121, -1)],
  about="readings at -10, 290, 590, 890: the re-posts in a slot's window after its reading are ignored")
S("connected on an active-insulin-only re-post: its post - 65 is the grid until the phase is learnt",
  [V(65, 120, -1), V(353, 120, -1), V(421, 120, -1), V(655, 120, -1), V(723, 120, -1), V(955, 124, -1)],
  about="the first post is the re-post 10 s after the real one (the 23:20:05 kind): readings at 0, 300, 600, 900")
S("active insulin changes mid-cycle re-post the same glucose: ignored",
  [V(65, 120), V(200, 120), V(250, 120), V(366, 123)], care_link_phase=0)
S("reconnect, updating, no value, then the value",
  [V(65, 120), [330, "RECONNECTING", None, None], [600, "RECONNECTING", None, None], [905, "UPDATING", None, None],
   [930, "NO_VALUE", None, None], V(966, 131, 1)], care_link_phase=0)
S("the phase from CareLink: snapped from the first post (an active notification found at connect)",
  [V(-170, 120), V(131, 122)], care_link_phase=10, about="CareLink's grid mapped to the phone clock: 10")
S("high and low phrases: HI and LO, no rate",
  [V(65, 380, 2), [366, "HIGH", 400, None], [665, "HIGH", 400, None], [966, "LOW", 50, None]], care_link_phase=0)
S("a jump off the grid (the pump's clock changed): the phase starts over",
  [V(60, 120), V(365, 124), V(665, 128), V(966, 131), V(1150, 135), V(1450, 139), V(1752, 142), V(2050, 145)])
S("after a reconnect the value from before comes first, 24 s before the new one (docs/49: 20:04:31 and 20:04:55), no grid "
  "yet: the new one is the slot's, at once", [V(60, 95), V(360, 72), V(1031, 72), V(1055, 52, -1)],
  expect=[[-5, 95, 0.0], [295, 72, 0.0], [595, 72, None], [895, 52, -1.5]])
S("the same after a reading never shown: the older value goes to the slot before, the new one is the newest",
  [V(60, 95), [330, "RECONNECTING", None, None], V(1060, 72), V(1084, 52, -1)],
  expect=[[-5, 95, 0.0], [695, 72, None], [995, 52, -1.5]])
S("the same on the grid: both its slots",
  [V(65, 95), [330, "RECONNECTING", None, None], V(971, 72), V(995, 52, -1)], care_link_phase=0,
  expect=[[0, 95, 0.0], [600, 72, None], [900, 52, -1.5]])
S("a post outside every window with the same value (late re-post): ignored",
  [V(65, 120), V(220, 120)], care_link_phase=0)
S("not recognised or a message: no reading, the next value still counts",
  [V(65, 120), [366, "NOT_RECOGNISED", None, None], [665, "MESSAGE", None, None], V(966, 120)], care_link_phase=0)

dump("slots.json", {
    "_about": [
        "MiniMed Mobile's posts -> readings (docs/51 D2, docs/49 'Timing'): the notification has no reading time, its post",
        "comes 55-76 s after the sensor's reading, and a post can repeat the previous value. Run by Android",
        "MiniMedSlotsTest. 'posts' = [post time s, state, mg/dL (the limit for HIGH / LOW), arrows] as notification.json",
        "decides them; 'readings' = [t, mg/dL, rate] (rate mg/dL/min from the pump's arrows, D3: 0, ±1.5, ±2.5, ±3.5 for",
        "0-3; HIGH = 401 (HI) and LOW = 39 (LO), no rate). The rule (generate.py 'slots'): posts within 'settle_s' of the",
        "previous one settle to the last; only glucose posts (VALUE / HIGH / LOW) count. A value change (not the first",
        "post) adds (post - delay_s) mod slot_s to the last 'learn' offsets; one more than 'resetOff_s' (circular) from",
        "the phase starts them over; the phase = their circular median (the lower middle) once there are 'learnMin',",
        "unless CareLink's phase is known ('careLinkPhase': its grid on the phone's clock, which then never moves here).",
        "With a phase, the grid time g with post - g in 'window_s' is the reading's time: a new reading when the value",
        "changed or g is a new slot (a steady value is still a reading); else nothing. Without a phase, the grid is the",
        "last reading's time (mod slot_s): from the first reading on, the first post in the next slot's window is its",
        "reading even with the value unchanged, and later posts in that window (active insulin re-posts) are ignored.",
        "Without any grid (the first post) or outside every window: a reading at post - delay_s only when the value",
        "changed. Another value less than half a slot from the last reading is that slot's (after a reconnect MiniMed",
        "posts the value from before first, docs/49): it takes its time, and the value it replaces goes to the slot before",
        "when that has none (no rate). One reading per time: a re-send replaces it",
        "(the same source at the same time, dedup.json). 'phase' = the phase at the end (null = not known)."
    ],
    **SLOTS,
    "rates": {str(k): v for k, v in RATE.items()},
    "cases": seqs,
})


# ================================================================== health.json: the channels -> the source

# a warm-up brings no reading, so MiniMed has nothing to post again: its message counts while its notification is up, at most
# as long as no data is quiet for it (contracts/sensor/life.json saidWarmupMin + warmupGraceS, #344)
NOTIFY = {"notPosting_s": 360, "warmUpNotPosting_s": 8100}
CHANNEL_STATES = ["accessNeeded", "appMissing", "appChanged", "notPosting", "pumpOutOfRange", "notRecognised",
                  "warmingUp", "noReading", "live"]
# CareLink: contracts/sources/health.json's states
FLOWING = {"live", "late", "warmingUp"}
ST = {
    "accessNeeded": "notificationAccess", "appMissing": "pumpAppQuiet", "appChanged": "pumpAppChanged",
    "notPosting": "pumpAppQuiet", "pumpOutOfRange": "pumpOutOfRange", "notRecognised": "pumpAppChanged",
    "warmingUp": "warmingUp", "noReading": "late", "live": "live",
    # CareLink's (health.json) as status.json says them
    "connecting": "connecting", "late": "late", "noNewReadings": "noNewReadings", "offline": "offline",
    "unreachable": "unreachable", "signedOut": "signedOut", "rateLimited": "rateLimited", "notShared": "notShared",
    "stopped": "stopped",
}


def channel(f):
    """The notification channel's state from what the phone knows, first match."""
    if not f["access"]:
        return "accessNeeded"
    if not f["installed"]:
        return "appMissing"
    if f["check"] == "failed":
        return "appChanged"
    warm_up = f["lastPost"] == "MESSAGE" and f.get("messageKind") == "warmUp"
    quiet = NOTIFY["warmUpNotPosting_s" if warm_up else "notPosting_s"]
    if f["removed"] or f["lastPostAge_s"] is None or f["lastPostAge_s"] > quiet:
        return "notPosting"
    last = f["lastPost"]
    if last == "RECONNECTING":
        return "pumpOutOfRange"
    if f["refusedInARow"] >= 2:
        return "notRecognised"
    if warm_up:
        return "warmingUp"
    if last in ("UPDATING", "NO_VALUE", "MESSAGE", "NOT_RECOGNISED"):
        return "noReading"
    return "live"


def combine(n, c):
    """n = the notification channel's state (null: not in use: someone else's glucose, the Mac); c = CareLink's
    (health.json; null: not signed in). Returns the path that speaks, the source's state, the other channel's problem
    shown as a line, and the 'st' followers get."""
    if n == "live":
        path, state = "notification", "live"
        quiet = c if c is not None and c not in FLOWING and c != "connecting" else None
    elif c in FLOWING:
        path, state = "careLink", c
        quiet = n if n is not None else None
    else:
        path = "none"
        state = n if n is not None else (c if c is not None else "connecting")
        quiet = c if n is not None and c is not None and c != "connecting" else None
    return {"path": path, "state": state, "quiet": quiet, "st": ST[state]}


def F(access=True, installed=True, check="passed", removed=False, age=60, last="VALUE", refused=0, kind=None):
    return {"access": access, "installed": installed, "check": check, "removed": removed, "lastPostAge_s": age,
            "lastPost": last, "refusedInARow": refused, "messageKind": kind}


chan = []


def N(name, f, want):
    got = channel(f)
    assert got == want, (name, got)
    chan.append({"name": name, "facts": f, "state": got})


N("posting a value", F(), "live")
N("access never given (or revoked)", F(access=False, installed=False), "accessNeeded")
N("MiniMed Mobile isn't on this phone", F(installed=False, age=None, last=None), "appMissing")
N("MiniMed Mobile updated, the check failed", F(check="failed"), "appChanged")
N("the check found no resource names: the text path (reduced), still live", F(check="reduced", last="VALUE"), "live")
N("no post for 7 min", F(age=420), "notPosting")
N("the status notification removed", F(removed=True), "notPosting")
N("never posted since the listener connected", F(age=None, last=None), "notPosting")
N("reconnecting to the pump", F(last="RECONNECTING"), "pumpOutOfRange")
N("two posts in a row refused", F(last="NOT_RECOGNISED", refused=2), "notRecognised")
N("one post refused: no reading yet", F(last="NOT_RECOGNISED", refused=1), "noReading")
N("updating", F(last="UPDATING"), "noReading")
N("--- (no value)", F(last="NO_VALUE"), "noReading")
N("the sensor warming up (MiniMed's message)", F(last="MESSAGE", kind="warmUp"), "warmingUp")
N("warming up, the message posted once an hour ago and still up", F(age=3600, last="MESSAGE", kind="warmUp"), "warmingUp")
N("warming up, its notification removed", F(age=3600, removed=True, last="MESSAGE", kind="warmUp"), "notPosting")
N("a warm-up message of over 2 h 15 min ago", F(age=8101, last="MESSAGE", kind="warmUp"), "notPosting")
N("another sensor message of 7 min ago", F(age=420, last="MESSAGE", kind="noSignal"), "notPosting")
N("another sensor message", F(last="MESSAGE", kind="noSignal"), "noReading")
N("HIGH / LOW are glucose", F(last="HIGH"), "live")

comb = []


def B(name, n, c, path, state, quiet):
    got = combine(n, c)
    assert (got["path"], got["state"], got["quiet"]) == (path, state, quiet), (name, got)
    comb.append({"name": name, "notification": n, "careLink": c, **got})


B("the notification alone, live", "live", None, "notification", "live", None)
B("both live: the notification speaks", "live", "live", "notification", "live", None)
B("notification live, CareLink signed out: live, plus a quiet line", "live", "signedOut", "notification", "live", "signedOut")
B("notification live, CareLink with no internet: live, plus a quiet line", "live", "offline", "notification", "live", "offline")
B("notification live, CareLink connecting: nothing to say yet", "live", "connecting", "notification", "live", None)
B("access revoked, CareLink live: live through CareLink, plus a problem line", "accessNeeded", "live", "careLink", "live", "accessNeeded")
B("the pump out of range of the phone, CareLink late", "pumpOutOfRange", "late", "careLink", "late", "pumpOutOfRange")
B("MiniMed updated and unreadable, CareLink live", "appChanged", "live", "careLink", "live", "appChanged")
B("the pump out of range, CareLink blank (nothing new)", "pumpOutOfRange", "noNewReadings", "none", "pumpOutOfRange", "noNewReadings")
B("access revoked, no CareLink", "accessNeeded", None, "none", "accessNeeded", None)
B("MiniMed not posting, CareLink signed out", "notPosting", "signedOut", "none", "notPosting", "signedOut")
B("a new sensor warming up on both", "warmingUp", "warmingUp", "careLink", "warmingUp", "warmingUp")
B("CareLink only (the Mac, someone else's glucose): live", None, "live", "careLink", "live", None)
B("CareLink only: signed out", None, "signedOut", "none", "signedOut", None)
B("CareLink only: stopped (Medtronic changed it)", None, "stopped", "none", "stopped", None)
B("CareLink only: the first call on its way", None, "connecting", "none", "connecting", None)
B("nothing yet on either", None, None, "none", "connecting", None)

dump("health.json", {
    "_about": [
        "MiniMed's health (docs/51 D1, 'States and exits'): one source, two channels. 'notification' = the notification",
        "channel's state from what the phone knows (Android MiniMedHealth), first match: no notification access ->",
        "accessNeeded; MiniMed Mobile not installed -> appMissing; its self-check failed after an update -> appChanged",
        "('reduced', the text path only, still reads); the status notification removed, never seen or older than",
        "'notPosting_s' ('warmUpNotPosting_s' after a warm-up message, which nothing makes MiniMed post again, #344)",
        "-> notPosting; the last post RECONNECTING -> pumpOutOfRange; 'refusedInARow' >= 2 ->",
        "notRecognised; a sensor message of kind warmUp -> warmingUp; UPDATING / NO_VALUE / another MESSAGE / one refusal",
        "-> noReading; else live. 'combine' = both channels -> the source ('path' = which channel speaks, like LinkPath):",
        "the notification live -> it speaks, CareLink's problem (not connecting) as a quiet line; else CareLink flowing",
        "(live / late / warmingUp, contracts/sources/health.json) -> CareLink speaks, the notification's problem as the",
        "line; else nobody: the notification's state when it is in use (this phone, your glucose), else CareLink's",
        "(connecting when signed out of nothing), the other's problem as the line. 'notification' null = the channel isn't",
        "in use (the Mac, someone else's glucose); 'careLink' null = not signed in. 'st' = what followers get",
        "(contracts/sources/status.json). The Mac runs the CareLink-only cases."
    ],
    **NOTIFY,
    "channelStates": CHANNEL_STATES,
    "st": ST,
    "notification": chan,
    "combine": comb,
})



# ================================================================== alerts.json: an alerting post -> the pump's alarm
# #288. The reader takes MiniMed Mobile's own alert titles from the installed app by resource name, in every language
# it carries (as the status words above). 'names' (which resource is which alarm kind) is Sukrara's: the meanings come
# from the 780G / 770G system user guides' alarm tables (docs/50 "In Sukrara" #288). 'words' are the titles as MiniMed
# Mobile 3.3.0 carries them, English and Spanish: short factual strings, from the app's own resources, so the cases
# test the real words; none seen live in a notification yet (the first real alert's diagnostic line confirms them).

ALERT_HEADER = "notification_header"
ALERT_VIEWS = [ALERT_HEADER, "notification_detail", "notification_time", "notification_sg_value", "notification_sg_units"]
GLUCOSE = "glucose"  # a glucose alert or a low suspend's message: never a pump alarm (Sukrara rings its own)

ALERT_NAMES = {
    "BC_SID_INSULIN_FLOW_BLOCKED": "occlusion",
    "BC_TITLE_RESERVOIR_ESTIMATE_AT_0U": "insulin_empty",
    "BC_SID_NO_RESERVOIR_DETECTED": "insulin_empty",
    "BC_SID_LOW_RESERVOIR_TEXT": "insulin_low",
    "BC_SID_CRITICAL_PUMP_ERROR": "delivery_stopped",
    "BC_SID_PUMP_ERROR": "delivery_stopped",
    "BC_SID_PUMP_RESTARTED": "delivery_stopped",
    "BC_SID_DELIVERY_LIMIT_EXCEEDED": "delivery_stopped",
    "BC_SID_AUTO_SUSPEND": "delivery_stopped",
    "BC_SID_POWER_ERROR_DETECTED": "delivery_stopped",
    "BC_SID_MANAGE_SETTINGS_ERROR": "delivery_stopped",
    "BC_SID_REWIND_REQUIRED": "delivery_stopped",
    "BC_SID_INSERT_BATTERY": "battery_empty",
    "BC_SID_REPLACE_BATTERY_NOW": "battery_empty",
    "BC_SID_BATTERY_FAILED": "battery_empty",
    "BC_SID_LOW_BATTERY_PUMP": "battery_low",
    "BC_SID_REPLACE_BATTERY": "battery_low",
    "BC_SID_SMART_GUARD_EXIT": "automation_exit",
    "BC_SID_AUTO_MODE_EXIT": "automation_exit",
    "BC_SID_ENTER_BG_NOW": "bg_required",
    "BC_SID_CL_BG_REQUIRED": "bg_required",
    "BC_SID_CALIBRATE_NOW": "bg_required",
    "BC_SID_CAL_REQUIRED_FOR_AUTO_MODE": "bg_required",
    "BC_SID_LOST_SENSOR_SIGNAL": "sensor_signal",
    "BC_SID_SENSOR_SIGNAL_NOT_FOUND": "sensor_signal",
    "BC_SID_POSSIBLE_SIGNAL_INTERFERENCE": "sensor_signal",
    "BC_SID_ALERT_BEFORE_HIGH": GLUCOSE,
    "BC_SID_ALERT_BEFORE_LOW": GLUCOSE,
    "BC_TITLE_ALERT_ON_HIGH": GLUCOSE,
    "BC_TITLE_ALERT_ON_LOW": GLUCOSE,
    "BC_TITLE_LOW_SG": GLUCOSE,
    "BC_SID_HIGH_SG": GLUCOSE,
    "BC_SID_RISE_ALERT": GLUCOSE,
    "BC_SID_SUSPEND_BEFORE_LOW": GLUCOSE,
    "BC_SID_SUSPEND_ON_LOW": GLUCOSE,
    "BC_SID_BASAL_DELIVERY_RESUMED": GLUCOSE,
}

# from the app's own resources (MiniMed Mobile 3.3.0): the titles of ALERT_NAMES, default (English) and Spanish
ALERT_WORDS = {
    "en": {
        "BC_SID_INSULIN_FLOW_BLOCKED": "Insulin flow blocked",
        "BC_TITLE_RESERVOIR_ESTIMATE_AT_0U": "Reservoir estimate at 0 U",
        "BC_SID_NO_RESERVOIR_DETECTED": "No reservoir detected",
        "BC_SID_LOW_RESERVOIR_TEXT": "Low reservoir",
        "BC_SID_CRITICAL_PUMP_ERROR": "Critical pump error",
        "BC_SID_PUMP_ERROR": "Pump error",
        "BC_SID_PUMP_RESTARTED": "Pump restarted",
        "BC_SID_DELIVERY_LIMIT_EXCEEDED": "Delivery limit exceeded",
        "BC_SID_AUTO_SUSPEND": "Auto Suspend",
        "BC_SID_POWER_ERROR_DETECTED": "Power error detected",
        "BC_SID_MANAGE_SETTINGS_ERROR": "Manage Settings error",
        "BC_SID_REWIND_REQUIRED": "Rewind required",
        "BC_SID_INSERT_BATTERY": "Insert battery",
        "BC_SID_REPLACE_BATTERY_NOW": "Replace battery now",
        "BC_SID_BATTERY_FAILED": "Battery failed",
        "BC_SID_LOW_BATTERY_PUMP": "Low battery Pump",
        "BC_SID_REPLACE_BATTERY": "Replace battery",
        "BC_SID_SMART_GUARD_EXIT": "SmartGuard exit",
        "BC_SID_AUTO_MODE_EXIT": "Auto Mode exit",
        "BC_SID_ENTER_BG_NOW": "Enter BG Now",
        "BC_SID_CL_BG_REQUIRED": "BG required",
        "BC_SID_CALIBRATE_NOW": "Calibrate now",
        "BC_SID_CAL_REQUIRED_FOR_AUTO_MODE": "Cal required for Auto Mode",
        "BC_SID_LOST_SENSOR_SIGNAL": "Lost sensor signal",
        "BC_SID_SENSOR_SIGNAL_NOT_FOUND": "Sensor signal not found",
        "BC_SID_POSSIBLE_SIGNAL_INTERFERENCE": "Possible signal interference",
        "BC_SID_ALERT_BEFORE_HIGH": "Alert before high",
        "BC_SID_ALERT_BEFORE_LOW": "Alert before low",
        "BC_TITLE_ALERT_ON_HIGH": "Alert on high %s",
        "BC_TITLE_ALERT_ON_LOW": "Alert on low %s",
        "BC_TITLE_LOW_SG": "Low SG %s",
        "BC_SID_HIGH_SG": "High SG",
        "BC_SID_RISE_ALERT": "Rise Alert",
        "BC_SID_SUSPEND_BEFORE_LOW": "Suspend before low",
        "BC_SID_SUSPEND_ON_LOW": "Suspend on low",
        "BC_SID_BASAL_DELIVERY_RESUMED": "Basal delivery resumed",
    },
    "es": {
        "BC_SID_INSULIN_FLOW_BLOCKED": "Infusión bloqueada",
        "BC_TITLE_RESERVOIR_ESTIMATE_AT_0U": "Estimación reservorio 0\u00a0U",
        "BC_SID_NO_RESERVOIR_DETECTED": "Reservorio no detectado",
        "BC_SID_LOW_RESERVOIR_TEXT": "Reservorio bajo",
        "BC_SID_CRITICAL_PUMP_ERROR": "Error grave bomba",
        "BC_SID_PUMP_ERROR": "Error de la bomba",
        "BC_SID_PUMP_RESTARTED": "Bomba reiniciada",
        "BC_SID_DELIVERY_LIMIT_EXCEEDED": "Límite infusión superado",
        "BC_SID_AUTO_SUSPEND": "Autoapagado",
        "BC_SID_POWER_ERROR_DETECTED": "Error energía detectado",
        "BC_SID_MANAGE_SETTINGS_ERROR": "Error gestión config.",
        "BC_SID_REWIND_REQUIRED": "Es necesario rebobinar",
        "BC_SID_INSERT_BATTERY": "Introducir pila",
        "BC_SID_REPLACE_BATTERY_NOW": "Cambiar pila ahora",
        "BC_SID_BATTERY_FAILED": "Error de pila",
        "BC_SID_LOW_BATTERY_PUMP": "Pila baja bomba",
        "BC_SID_REPLACE_BATTERY": "Cambiar pila",
        "BC_SID_SMART_GUARD_EXIT": "Salida de SmartGuard",
        "BC_SID_AUTO_MODE_EXIT": "Salida del modo automático",
        "BC_SID_ENTER_BG_NOW": "Introducir GS ahora",
        "BC_SID_CL_BG_REQUIRED": "GS necesaria",
        "BC_SID_CALIBRATE_NOW": "Calibrar ahora",
        "BC_SID_CAL_REQUIRED_FOR_AUTO_MODE": "Cal. neces. para Modo autom.",
        "BC_SID_LOST_SENSOR_SIGNAL": "Señal perdida sensor",
        "BC_SID_SENSOR_SIGNAL_NOT_FOUND": "Señal sensor no encontrada",
        "BC_SID_POSSIBLE_SIGNAL_INTERFERENCE": "Posible interferencia señal",
        "BC_SID_ALERT_BEFORE_HIGH": "Alert. antes lím. alto",
        "BC_SID_ALERT_BEFORE_LOW": "Alert. antes lím. bajo",
        "BC_TITLE_ALERT_ON_HIGH": "Alerta en límite alto %s",
        "BC_TITLE_ALERT_ON_LOW": "Alerta en lím. bajo %s",
        "BC_TITLE_LOW_SG": "SG baja %s",
        "BC_SID_HIGH_SG": "SG alta",
        "BC_SID_RISE_ALERT": "Alerta de ascenso",
        "BC_SID_SUSPEND_BEFORE_LOW": "Susp. antes lím. bajo",
        "BC_SID_SUSPEND_ON_LOW": "Susp. en lím. bajo",
        "BC_SID_BASAL_DELIVERY_RESUMED": "Inf. basal reanudada",
    },
}
assert all(set(w) == set(ALERT_NAMES) for w in ALERT_WORDS.values())

PLACEHOLDER = re.compile(r"%(?:1\$)?s")


def alert_norm(s):
    """norm, and a no-break space as a space (MiniMed writes '0\u00a0U')."""
    return norm(s.replace("\u00a0", " "))


def alert_vocabulary(languages):
    """Every language's titles -> {titles: text -> kind, formats: text before the value -> kind}. A title ending in
    its value's placeholder ('Low SG %s') is a format; a placeholder anywhere else, or a text two kinds share, is left
    out (never a guess)."""
    titles, formats, clash = {}, {}, set()
    for words in languages:
        for name, text in words.items():
            kind = ALERT_NAMES[name]
            found = list(PLACEHOLDER.finditer(text))
            if not found:
                into, key = titles, alert_norm(text)
            elif len(found) == 1 and not text[found[0].end():].strip():
                into, key = formats, alert_norm(text[:found[0].start()])
            else:
                continue
            if into.get(key, kind) != kind:
                clash.add(key)
            into[key] = kind
    for c in clash:
        titles.pop(c, None)
        formats.pop(c, None)
    return {"titles": titles, "formats": formats}


ALERT_VOCAB = alert_vocabulary(ALERT_WORDS.values())

# the value a format title shows after its text: a number and at most one word (its unit)
VALUE_SUFFIX = re.compile(r"^(.*?) [0-9]+(?:[.,][0-9]+)?(?: [^ ]+)?$")


def decide_alert(snap, v=ALERT_VOCAB):
    if snap["ongoing"]:
        return {"state": "NOT_ALERT", "kind": None, "title": None}
    header = (snap["views"] or {}).get(ALERT_HEADER)
    if header is None:
        return {"state": "NOT_ALERT", "kind": None, "title": None}
    title = header.get("text")
    if title is not None and not title.strip():
        title = None
    kind = None
    if title is not None:
        n = alert_norm(title)
        kind = v["titles"].get(n)
        if kind is None:
            m = VALUE_SUFFIX.match(n)
            kind = v["formats"].get(m.group(1)) if m else None
    if kind == GLUCOSE:
        return {"state": "GLUCOSE", "kind": None, "title": title}
    if kind is not None:
        return {"state": "ALARM", "kind": kind, "title": title}
    return {"state": "NOT_RECOGNISED", "kind": "other", "title": title}


def alert_snap(header, ongoing=False, layout=True):
    views = None
    if layout:
        views = {ALERT_HEADER: {"shown": True, "text": header}, "notification_time": {"shown": True, "text": "10:42"}}
    return {"ongoing": ongoing, "channel": "PUMP_CHANNEL", "postTime": 1797120000, "title": None, "text": None,
            "views": views}


alert_cases = []


def A(name, header, expect, **kw):
    s = alert_snap(header, **kw)
    got = decide_alert(s)
    want = {"kind": None, "title": header if header is not None and header.strip() else None, **expect}
    assert got == want, (name, got, want)
    alert_cases.append({"name": name, "snapshot": s, "expect": got})


EN, ES = ALERT_WORDS["en"], ALERT_WORDS["es"]
for name, kind in ALERT_NAMES.items():
    for lang, words in (("en", EN), ("es", ES)):
        text = words[name]
        if PLACEHOLDER.search(text):
            text = PLACEHOLDER.sub("65 mg/dL", text)
        A(f"{name} in {lang}", text, {"state": "GLUCOSE"} if kind == GLUCOSE else {"state": "ALARM", "kind": kind})
A("the case and spaces don't matter", "  LOW   reservoir ", {"state": "ALARM", "kind": "insulin_low"})
A("a line break in the title is a space", "Replace battery\nnow", {"state": "ALARM", "kind": "battery_empty"})
A("a no-break space as a space", "Estimación reservorio 0 U", {"state": "ALARM", "kind": "insulin_empty"})
A("a format's value in mmol/L on its own line", "SG baja\n3,1 mmol/L", {"state": "GLUCOSE"})
A("a format's value without its unit", "Alert on high 250", {"state": "GLUCOSE"})
A("a plain title with a value after it: not a guess", "Low reservoir 20 U", {"state": "NOT_RECOGNISED", "kind": "other"})
A("a format's text alone, without its value: not a guess", "Low SG", {"state": "NOT_RECOGNISED", "kind": "other"})
A("words after a format's value: not a guess", "Low SG 54 mg/dL now", {"state": "NOT_RECOGNISED", "kind": "other"})
A("the user guide's wording where the app has its own: not a guess", "Salir de SmartGuard", {"state": "NOT_RECOGNISED", "kind": "other"})
A("a title the table lacks: a generic pump alarm", "Bolus not delivered", {"state": "NOT_RECOGNISED", "kind": "other"})
A("the header empty: a generic pump alarm", "  ", {"state": "NOT_RECOGNISED", "kind": "other"})
A("no alert layout (CareLink's, an update): not an alert", None, {"state": "NOT_ALERT"}, layout=False)
alert_cases[-1]["expect"]["title"] = None
A("the status notification is never an alert", "Insulin flow blocked", {"state": "NOT_ALERT", "title": None}, ongoing=True)

CLASH = {"en": {"BC_SID_LOW_RESERVOIR_TEXT": "Same words", "BC_SID_REPLACE_BATTERY": "Same words",
                "BC_SID_PUMP_ERROR": "Pump error %s and more"}}
CLASH_VOCAB = alert_vocabulary([CLASH["en"]])
assert CLASH_VOCAB == {"titles": {}, "formats": {}}, CLASH_VOCAB

dump("alerts.json", {
    "_about": [
        "THE MiniMed Mobile alert reader (#288; docs/49 'Its other notifications', docs/50 'In Sukrara' #288): one",
        "alerting post of MiniMed Mobile -> the pump's alarm. Run by Android MiniMedAlertsTest (:core:model, pure JVM).",
        "'names': MiniMed's string resources whose text is an alert title -> its alarm kind (contracts/pump/model.json)",
        "or 'glucose' (a glucose alert or a low suspend's message: never a pump alarm); the meanings from the 780G / 770G",
        "system user guides. The reader loads these names' texts from the installed app in every language it carries.",
        "'words': those texts from the app's own resources (MiniMed Mobile 3.3.0), English and Spanish, for the cases;",
        "not yet seen live in a notification. 'vocabulary' (generate.py 'alert_vocabulary'): every language's texts",
        "through 'norm' (a no-break space as a space): 'titles' text -> kind; 'formats' the text before a value",
        "placeholder that ends the title ('Low SG %s') -> kind; a placeholder elsewhere is left out, and a text two kinds",
        "share is dropped from both ('clash' shows it). The rule ('decide_alert'): an ongoing post, or one without the",
        "alert layout's 'header' view (MiniMed's resource name) -> NOT_ALERT. The header's text normalised equal to a",
        "title, or a format's text followed by ' <number>' and at most one word -> its kind: GLUCOSE, else ALARM. Anything",
        "else (no text, a title not in the app's words, words after a value) -> NOT_RECOGNISED, kind 'other': a generic",
        "pump alarm with MiniMed's words kept, never a guess at its kind. Known ambiguity: an empty reservoir's blocked",
        "flow has the occlusion's title (the guide's body text differs), so it reads as 'occlusion', the pump's words.",
        "'expect': state, kind (ALARM / NOT_RECOGNISED), title (the header's text as shown, null when blank)."
    ],
    "header": ALERT_HEADER,
    "views": ALERT_VIEWS,
    "names": ALERT_NAMES,
    "source": "from the app's own resources (MiniMed Mobile 3.3.0)",
    "words": ALERT_WORDS,
    "vocabulary": ALERT_VOCAB,
    "clash": {"words": CLASH["en"], "vocabulary": CLASH_VOCAB},
    "cases": alert_cases,
})
