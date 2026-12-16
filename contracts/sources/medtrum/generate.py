# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# Writes the Medtrum EasyView fixtures (python3 -I generate.py): calls.json, monitor.json, pump.json, poll.json.
# docs/54 I5, README.md here (every field and code with its source). The rules below are THE reference both apps
# implement (Android :core:data medtrum/EasyView + EasyViewPumpMap, Mac SukraraCore Medtrum/EasyView +
# EasyViewPumpMap); change a rule or a case here, run it, review the diff.
# The payloads start from the one real follower answer published (GlucoDataHandler's trace, README.md), names, ids,
# serials and the account made up; the codes are the Home Assistant integration's.
import copy
import json
import os

HERE = os.path.dirname(os.path.abspath(__file__))


def dump(name, obj):
    with open(os.path.join(HERE, name), "w", encoding="utf-8") as f:
        json.dump(obj, f, ensure_ascii=False, indent=1)
        f.write("\n")


# ================================================================== the rules

SOURCE_ID = "medtrum"
MODEL = "medtrum_nano"
PATCH_TYPE = "medtrum-nano"
PATCH_DAYS = 3
# a patch start said again within this of the one kept is the same patch (the answer's time and its whole minutes jitter)
SAME_PATCH_S = 3600

RUNNING = {6, 32, 33}
LOW = {64, 65}
PAUSE = {1, 2, 3, 4, 5, 69}
# the pump stopped itself: code -> the alarm it raises
STOPPED = {
    66: "delivery_stopped",
    67: "delivery_stopped",
    68: "delivery_stopped",
    96: "occlusion",
    97: "pod_expired",
    98: "insulin_empty",
    99: "delivery_stopped",
    100: "delivery_stopped",
    101: "delivery_stopped",
    102: "battery_empty",
    103: "delivery_stopped",
    128: "delivery_stopped",
}
# a patch is on the body: its remainingTime counts
PATCH_ON = RUNNING | LOW | {66, 67, 68, 69} | {96, 97, 98, 99, 100, 101, 102, 103}


def num(o, k):
    v = o.get(k)
    return v if isinstance(v, (int, float)) and not isinstance(v, bool) else None


def delivery(code):
    """[kind, why] for a status code, None = not said."""
    if code in RUNNING:
        return ["unknown", None]
    if code in LOW:
        return ["suspended", "low"]
    if code in PAUSE:
        return ["suspended", "person"]
    if code in STOPPED:
        return ["suspended", "fault"]
    return None


def mode_of(code):
    if code in PAUSE:
        return "pause", "person"
    if code in STOPPED:
        return "stopped", "pump"
    return None


def update(ps, memory):
    """One pump_status -> (update or None, memory). memory: modes {kind: [since, by]}, alarms {kind: [since, code]},
    low (since or None), patch (start or None)."""
    memory = copy.deepcopy(memory)
    t = num(ps, "updateTime")
    if t is None:
        return None, memory
    t = int(t)
    code = num(ps, "status")
    code = int(code) if code is not None else None
    d = delivery(code)

    # modes: open when first said, closed at the first answer that no longer says them
    want = {}
    m = mode_of(code)
    if m:
        want[m[0]] = m[1]
    modes = []
    for kind in ["stopped", "pause"]:
        had = memory["modes"].get(kind)
        if kind in want:
            since = had[0] if had else t
            memory["modes"][kind] = [since, want[kind]]
            modes.append(["medtrum-%s-%d" % (kind, since), kind, since, None, want[kind]])
        elif had:
            del memory["modes"][kind]
            modes.append(["medtrum-%s-%d" % (kind, had[0]), kind, had[0], t, had[1]])

    # alarms the same way, the pump's code beside
    want_a = {STOPPED[code]: str(code)} if code in STOPPED else {}
    alarms = []
    open_ = []
    for kind in sorted(set(want_a) | set(memory["alarms"])):
        had = memory["alarms"].get(kind)
        if kind in want_a:
            since = had[0] if had and had[1] == want_a[kind] else t
            memory["alarms"][kind] = [since, want_a[kind]]
            a = [kind, want_a[kind], since, None]
            alarms.append(a)
            open_.append(a)
        else:
            del memory["alarms"][kind]
            alarms.append([kind, had[1], had[0], t])

    # a suspend before / at a low: an interval, open until the pump delivers again
    intervals = []
    if code in LOW:
        since = memory["low"] if memory["low"] is not None else t
        memory["low"] = since
        intervals.append(["suspended", "low", since, None])
    elif memory["low"] is not None:
        intervals.append(["suspended", "low", memory["low"], t])
        memory["low"] = None

    # the patch: its start from the time it has left (a 3-day patch), kept while it says the same patch
    parts = []
    left = num(ps, "remainingTime")
    if code in PATCH_ON and left is not None and left > 0:
        start = t + int(left) * 60 - PATCH_DAYS * 86400
        kept = memory["patch"]
        if kept is not None and abs(start - kept) <= SAME_PATCH_S:
            start = kept
        memory["patch"] = start
        parts.append(["site", "pod", PATCH_TYPE, PATCH_DAYS, start, "pump"])

    iob = num(ps, "iob")
    dose = num(ps, "remainingDose")
    alarm = max(open_, key=lambda a: (a[2], a[0])) if open_ else None
    status = {
        "t": t,
        "model": MODEL,
        "delivery": (d + [t]) if d else None,
        "iob": [iob, "bolus", t] if iob is not None else None,
        "insulin": [dose, t] if dose is not None else None,
        "alarm": alarm[:3] if alarm else None,
    }
    u = {
        "status": status,
        "iob": [[t, iob]] if iob is not None else [],
        "modes": modes,
        "alarms": alarms,
        "intervals": intervals,
        "parts": parts,
    }
    return u, memory


def fresh_memory():
    return {"modes": {}, "alarms": {}, "low": None, "patch": None}


# ================================================================== payloads

T = 1752563491  # the trace's updateTime

# the trace's pump_status (GlucoDataHandler Trace/Medtrum/4_monitor.txt), the serial made up
TRACE_PUMP = {
    "AutoModeEnabledNew": 1,
    "AutoModeSGTarget": 100,
    "appName": "EasyPatch",
    "autobasalicon": 3,
    "autobasalstatus": 2,
    "bGTarget": 100,
    "basalDeliveried": 0,
    "basalDeliveriedTime": 1752562800,
    "basalDelivery": 0,
    "basalDuration": 0,
    "basalPatternTotal": 21.6,
    "basalPercent": 0,
    "basalRate": 0,
    "basalSum": 0,
    "basalType": 10,
    "bolusDeliveried": 2,
    "bolusDeliveriedTime": 1752525180,
    "bolusSet": 0,
    "bolusSum": 0,
    "bolusType": 0,
    "deviceType": 88,
    "exerciseDuration": 120,
    "exerciseRemainTime": 120,
    "exerciseStatus": 0,
    "extendBolusDeliveried": 0,
    "extendBolusDuration": 0,
    "extendBolusSet": 0,
    "iob": 0.5,
    "lastBolusType": 1,
    "platform": "google",
    "pumpId": 132,
    "remainingDose": 67.79999542236328,
    "remainingTime": 930,
    "runningMins": 3389,
    "serial": 100000001,
    "state": 32,
    "status": 32,
    "suspendRemainingTime": -6067255,
    "suspendTime": 1388527200,
    "updateTime": T,
}


def pump(dt=0, **kw):
    """The trace's pump_status [dt] seconds later, its remaining time going down with it, [kw] changed."""
    p = copy.deepcopy(TRACE_PUMP)
    p["updateTime"] = T + dt
    p["remainingTime"] = TRACE_PUMP["remainingTime"] - dt // 60
    for k, v in kw.items():
        if v is None:
            p.pop(k, None)
        else:
            p[k] = v
    if "status" in kw and kw["status"] is not None:
        p["state"] = kw["status"]
    return p


SETTING = {
    "enable": True,
    "high_limit": {"enable": True, "value": 153},
    "low_limit": {"enable": True, "value": 90},
    "no_data_received": {"enable": True, "time": 60},
    "no_pump_data_received": {"enable": True, "time": 15},
    "no_sensor_data_received": {"enable": True, "time": 15},
    "snoose": {"enable": False, "time": 30},
}


def sensor(t, glucose):
    return {
        "appName": "EasyPatch",
        "batteryPercent": 0.85,
        "current": 1761,
        "deviceType": "TG158",
        "glucose": glucose,
        "glucoseRate": 8,
        "nextSequenceNeedCalibrate": 22061,
        "platform": "google",
        "rssi": 0,
        "sensorId": 23,
        "sensorLifetimeTotalCount": 10079,
        "sequence": 727,
        "serial": 100000002,
        "status": 3,
        "updateTime": t,
    }


def person(uid, name, email, pump_status=None, option="cgms,pump"):
    p = {
        "birth_date": "",
        "create_time": 1752430287,
        "data_limit": None,
        "device_option": option,
        "gender": "GDRNF",
        "monitor_setting": SETTING,
        "real_name": name,
        "sensor_status": sensor(T - 103, 7.1),
        "uid": uid,
        "username": email,
    }
    if pump_status is not None:
        p["pump_status"] = pump_status
    return p


ANNA = person(70001, "Anna", "anna@example.com", option="cgms")
LUCIA = person(70002, "Lucía", "lucia@example.com", TRACE_PUMP)
MARC = person(70003, "Marc", "marc@example.com", pump(0, remainingDose=150.0, iob=1.25))

# ================================================================== calls.json

LOGIN_OK = {
    "app_sid": "made-up",
    "auto_mode_enable": False,
    "auto_mode_gestational": False,
    "created_by": "register",
    "device_option": "cgms,pump",
    "patch_enable": False,
    "res": "OK",
    "smart_run_enable": False,
    "smart_run_gestational": False,
    "uid": 80001,
    "usertype": "M",
}

calls = {
    "_about": [
        "EasyView's calls and what each answer means (README.md 'The calls'). 'request': what every call sends. The",
        "login: POST https://<host>/mobile/ajax/login, form-encoded 'login.form' in that order (the user name and",
        "password URL-encoded), the 'headers'; its answer's cookies (every Set-Cookie header's name=value, joined",
        "with '; ', attributes dropped) are sent as 'Cookie' with each later call. The status: GET",
        "https://<host>/mobile/ajax/monitor?flag=monitor_list with that cookie. Outcomes: 'ok'; 'refused' (the",
        "login said no: the password is forgotten, nothing asks again until the person signs in); 'expired' (the",
        "status call refused the cookie: sign in once with the saved password, then ask again); 'rateLimited' (429);",
        "'server' (5xx, another status, or an answer that isn't EasyView's: HTML, no JSON, no 'res', a login without",
        "a cookie); 'network' (no answer: thrown by the client, not a case here). 'cookie' = the Cookie a login",
        "answer gives. Never a redirect followed.",
    ],
    "request": {
        "login": {
            "method": "POST",
            "path": "/mobile/ajax/login",
            "contentType": "application/x-www-form-urlencoded",
            "form": [["apptype", "Follow"], ["user_type", "M"], ["platform", "google"], ["user_name", None],
                     ["password", None]],
        },
        "status": {"method": "GET", "path": "/mobile/ajax/monitor?flag=monitor_list"},
        "headers": {"AppTag": "v=1.2.70(112);n=eyfo;p=android", "Accept": "application/json"},
        "encodedExample": {
            "user": "ana+pump@example.com",
            "password": "p&ss w=rd",
            "body": "apptype=Follow&user_type=M&platform=google&user_name=ana%2Bpump%40example.com"
                    "&password=p%26ss+w%3Drd",
        },
    },
    "login": [
        {"name": "signed in: one cookie", "http": 200, "body": LOGIN_OK,
         "cookies": ["session=abc123; Path=/; HttpOnly"], "outcome": "ok", "cookie": "session=abc123"},
        {"name": "two cookies, attributes dropped", "http": 200, "body": LOGIN_OK,
         "cookies": ["session=abc123; Path=/; HttpOnly", "route=eu1; Secure"], "outcome": "ok",
         "cookie": "session=abc123; route=eu1"},
        {"name": "OK but no cookie: nothing to call with", "http": 200, "body": LOGIN_OK, "cookies": [],
         "outcome": "server", "cookie": None},
        {"name": "the password refused", "http": 200, "body": {"res": "ERR", "msg": "made-up message"},
         "cookies": [], "outcome": "refused", "cookie": None},
        {"name": "401", "http": 401, "body": None, "cookies": [], "outcome": "refused", "cookie": None},
        {"name": "403", "http": 403, "body": None, "cookies": [], "outcome": "refused", "cookie": None},
        {"name": "asked to wait", "http": 429, "body": None, "cookies": [], "outcome": "rateLimited", "cookie": None},
        {"name": "down", "http": 502, "body": None, "cookies": [], "outcome": "server", "cookie": None},
        {"name": "a page, not EasyView's answer", "http": 200, "body": "<html><body>Maintenance</body></html>",
         "cookies": [], "outcome": "server", "cookie": None},
        {"name": "JSON without res", "http": 200, "body": {"error": 0}, "cookies": ["session=abc123"],
         "outcome": "server", "cookie": None},
    ],
    "status": [
        {"name": "the list", "http": 200, "body": {"monitorlist": [LUCIA], "res": "OK"}, "outcome": "ok"},
        {"name": "the cookie refused", "http": 200, "body": {"res": "ERR", "msg": "made-up message"},
         "outcome": "expired"},
        {"name": "401", "http": 401, "body": None, "outcome": "expired"},
        {"name": "403", "http": 403, "body": None, "outcome": "expired"},
        {"name": "asked to wait", "http": 429, "body": None, "outcome": "rateLimited"},
        {"name": "down", "http": 503, "body": None, "outcome": "server"},
        {"name": "a page", "http": 200, "body": "<html></html>", "outcome": "server"},
    ],
}
dump("calls.json", calls)

# ================================================================== monitor.json


def people(body):
    out = []
    for p in body.get("monitorlist") or []:
        uid = num(p, "uid")
        if uid is None:
            continue
        out.append([str(int(uid)), (p.get("real_name") or "").strip(), isinstance(p.get("pump_status"), dict)])
    return out


def pick(ps, saved):
    """Whose pump: the saved one while the list has it, else the only one with a pump, else None (ask)."""
    if saved is not None and any(p[0] == saved for p in ps):
        return saved
    pumps = [p for p in ps if p[2]]
    return pumps[0][0] if len(pumps) == 1 else None


monitor_cases = []


def mcase(name, body, saved, note=None):
    ps = people(body)
    who = pick(ps, saved)
    picked = next((p for p in body["monitorlist"] if str(p.get("uid")) == who), None) if who else None
    st = picked.get("pump_status") if picked else None
    monitor_cases.append({
        "name": name,
        "body": body,
        "saved": saved,
        "people": ps,
        "pick": who,
        # the picked person's pump_status is what pump.json maps (null: no pump in it, nothing for the hub)
        "pumpUpdateTime": num(st, "updateTime") if st else None,
    })


mcase("the trace: one CGM user, one pump user: the pump user", {"monitorlist": [ANNA, LUCIA], "res": "OK"}, None)
mcase("two pump users, none picked yet: ask", {"monitorlist": [ANNA, LUCIA, MARC], "res": "OK"}, None)
mcase("two pump users, one picked", {"monitorlist": [ANNA, LUCIA, MARC], "res": "OK"}, "70003")
mcase("the one picked stopped sharing: the only pump left", {"monitorlist": [ANNA, LUCIA], "res": "OK"}, "70003")
mcase("a CGM user only: nobody to read", {"monitorlist": [ANNA], "res": "OK"}, None)
mcase("the CGM user picked: read, no pump in it", {"monitorlist": [ANNA], "res": "OK"}, "70001")
mcase("nobody shares", {"monitorlist": [], "res": "OK"}, None)
mcase("a person without a uid is skipped", {"monitorlist": [{"real_name": "X", "pump_status": TRACE_PUMP}, LUCIA],
                                             "res": "OK"}, None)

dump("monitor.json", {
    "_about": [
        "The status call's answer -> whose pump (README.md 'Whose pump'). 'people' = [uid as text, real_name trimmed,",
        "has a pump_status] for each monitorlist entry with a numeric uid, in order. 'pick' = the saved uid while the",
        "list has it, else the only person with a pump_status, else null (several: the person picks; none: 'no pump",
        "shared'). The picked person's pump_status goes to pump.json's mapping ('pumpUpdateTime' its updateTime;",
        "null = none). sensor_status is not read (glucose comes from the glucose source).",
    ],
    "cases": monitor_cases,
})

# ================================================================== pump.json

pump_cases = []


def pcase(name, steps):
    mem = fresh_memory()
    out = []
    for ps in steps:
        u, mem = update(ps, mem)
        out.append({"pump_status": ps, "expect": u})
    pump_cases.append({"name": name, "steps": out})


pcase("the trace: delivering basal, active insulin, insulin left, the patch's start from its time left", [TRACE_PUMP])
pcase("suspended by her, then delivering again: a pause that ends", [
    pump(0), pump(120, status=69), pump(600, status=32)])
pcase("an occlusion: stopped by the pump, its alarm, both closed when it delivers again", [
    pump(0), pump(120, status=96), pump(240, status=96), pump(1800, status=32)])
pcase("a predictive low suspend, then at the low, then delivering: one holding interval", [
    pump(0), pump(120, status=65), pump(600, status=64), pump(1500, status=32)])
pcase("a new patch: the old one near its end, filling and priming (a pause, no patch said), then the new one", [
    pump(0, remainingTime=30), pump(600, status=1, remainingTime=0), pump(900, status=3, remainingTime=0),
    pump(1200, status=6, remainingTime=4320), pump(1320, status=32, remainingTime=4318)])
pcase("the patch's start said a minute apart: the same patch; three hours apart: a new one", [
    pump(0), pump(120, remainingTime=929), pump(240, remainingTime=1100)])
pcase("the occlusion changes to an empty reservoir: one alarm cleared, the other raised, the stop runs on", [
    pump(0, status=96), pump(300, status=98)])
pcase("expired: no time left, no patch said", [pump(0, status=97, remainingTime=0)])
pcase("no time: nothing for the hub", [pump(0, updateTime=None)])
pcase("only a time: the pump said nothing else", [{"updateTime": T}])

codes = []
for c in [0, 1, 2, 3, 4, 5, 6, 32, 33, 64, 65, 66, 67, 68, 69, 96, 97, 98, 99, 100, 101, 102, 103, 128, 255]:
    u, _ = update(pump(0, status=c), fresh_memory())
    codes.append({
        "code": c,
        "delivery": u["status"]["delivery"][:2] if u["status"]["delivery"] else None,
        "mode": [m[1] for m in u["modes"]],
        "alarm": u["status"]["alarm"][:2] if u["status"]["alarm"] else None,
        "interval": bool(u["intervals"]),
        "patch": bool(u["parts"]),
    })

dump("pump.json", {
    "_about": [
        "EasyView's pump_status -> the Medtrum source's PumpUpdate for the pump hub (README.md 'The mapping'; contracts/",
        "pump). Each case's steps run in order with the memory of the step before (modes, alarms, the low suspend,",
        "the patch's start); null = no update (no updateTime). status: t = updateTime; model medtrum_nano; delivery",
        "[kind, why, t] from the status code; iob [units, counts, t] (EasyView's iob, said to count boluses);",
        "insulin [remainingDose, t]; alarm [kind, the pump's code, since] = the newest open one. iob rows [t, units].",
        "modes [id, kind, start, end, by]: a pause (codes 1-5 changing the patch, 69 suspend) by her, stopped by the",
        "pump (codes 66-68, 96-103, 128), id 'medtrum-<kind>-<start>', open while said, ended at the first answer",
        "that no longer says it. alarms [kind, code, t, cleared] the same way (an alarm whose code changes is a new",
        "one). intervals [kind, why, start, end]: a suspend before / at a low (64, 65), open until another code.",
        "parts [kind, look, type, lifeDays, start, by]: the patch (a 3-day pod-like patch) while one is on (6, 32,",
        "33, 64-69, 96-103) and remainingTime > 0: start = t + remainingTime min - 3 days, kept while a new one is",
        "within 3600 s of it. Never a rate (basalRate isn't read), automation (not sent in a way any source",
        "explains), battery level, bolus, dose or treatment. 'codes': each status code alone, from a fresh memory.",
    ],
    "info": {
        "id": SOURCE_ID, "model": MODEL, "algorithm": "unknown", "rank": "online", "everyS": 120, "delayS": 120,
        "caps": {"liveRate": False, "separatesAutoBoluses": False, "sendsIob": True, "sendsMinus": False,
                 "sendsMax": False, "liveBolus": False},
    },
    "cases": pump_cases,
    "codes": codes,
})

# ================================================================== poll.json

dump("poll.json", {
    "_about": [
        "When the Medtrum source asks EasyView (README.md 'Polling'). After an answer: 'every_s' (EasyFollow's own",
        "cadence, about 2 min). Failures in a row ('network', 'server'): 'backoff_s' by their count (the last step",
        "repeats). Asked to wait (429): at least 'rateLimited_min_s', or Retry-After when longer. 'expired' signs in",
        "once with the saved password and asks again in the same round; a refused password ('refused') or no",
        "account: nothing until the person signs in. Nobody with a pump shares with the account: 'notShared_s'.",
        "'hosts': the server the person picks (EasyView's two: Medtrum's global and France's); https only.",
    ],
    "every_s": 120,
    "backoff_s": [120, 300, 600, 900],
    "rateLimited_min_s": 600,
    "notShared_s": 900,
    "hosts": {"eu": "easyview.medtrum.eu", "fr": "easyview.medtrum.fr"},
    "cases": [
        {"name": "an answer", "outcome": "ok", "failures": 0, "retryAfter_s": None, "wait_s": 120},
        {"name": "one failure", "outcome": "network", "failures": 1, "retryAfter_s": None, "wait_s": 120},
        {"name": "two", "outcome": "server", "failures": 2, "retryAfter_s": None, "wait_s": 300},
        {"name": "four", "outcome": "network", "failures": 4, "retryAfter_s": None, "wait_s": 900},
        {"name": "nine: the last step", "outcome": "server", "failures": 9, "retryAfter_s": None, "wait_s": 900},
        {"name": "asked to wait", "outcome": "rateLimited", "failures": 1, "retryAfter_s": None, "wait_s": 600},
        {"name": "asked to wait longer", "outcome": "rateLimited", "failures": 1, "retryAfter_s": 1800,
         "wait_s": 1800},
        {"name": "nobody with a pump", "outcome": "notShared", "failures": 0, "retryAfter_s": None, "wait_s": 900},
        {"name": "refused", "outcome": "refused", "failures": 0, "retryAfter_s": None, "wait_s": None},
    ],
})
