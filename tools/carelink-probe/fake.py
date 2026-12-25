#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""A fake CareLink (Medtronic's care partner cloud) for dev runs (docs/51 "Debug-only fakes"): synthetic data only,
never a real account.

    python3 tools/carelink-probe/fake.py [--port 8767] [--tz 1]
    Mac:     SUKRARA_DEV_CARELINK=http://127.0.0.1:8767 (a dev run of Sukrara for Mac)
    Android: adb -s emulator-5554 reverse tcp:8767 tcp:8767
             adb -s emulator-5554 shell am broadcast -n app.mauri.sukrara/.debug.DebugReceiver \\
                 -a app.mauri.sukrara.debug.CARELINK --es server http://127.0.0.1:8767

Listens on this computer's loopback only. The paths are Medtronic's own (contracts/sources/carelink): a client uses
the fake by replacing only the scheme, host and port of every https://*.minimed.eu|com URL with the fake's base, and
the URLs the fake hands out (discovery, SSO config) are the real-looking Medtronic ones, so host checks pass.

  GET  /connect/carepartner/v13/discover/android/3.6        discovery (EU + US)
  GET  /connect/carepartner/v13/sso/auth0_sso_config_v1.json the SSO config (region: knob `region`)
  GET  /authorize?client_id&…&code_challenge&state          an Auth0-like sign-in page (any user, password `wrong`
  POST /u/login  GET /u/cancel                                fails) -> 302 com.medtronic.carepartner:/sso?code=…
  POST /oauth/token  POST /oauth/revoke                      code + PKCE S256, rotating refresh tokens (a reused one
                                                             revokes the sign-in's whole family), revocation
  GET  /api/carepartner/v2/users/me, /links/patients         Bearer: the role, a care partner's patients
  POST /connect/carepartner/v13/display/message              Bearer: 24 h of readings every 5 min, markers, pump
  GET  /patient/users/me                                     Bearer: the patient id (the report API, docs/52 H2)
  GET  /patient/reports/snapshotTimelinesRange               Bearer: {start, end} (knob `history`)
  POST /patient/reports/generateReport                       Bearer: {uuid} for startDate..endDate
  GET  /patient/reports/reportStatus?uuid                    Bearer: NOT_READY, then READY (knob `status`)
  GET  /patient/reports/reportCsv?uuid&dMInFileName=false    Bearer: the window's synthetic CSV (contracts/history's
                                                             synthetic_report: the same curve, meals and boluses as
                                                             display/message, the pump clock UTC + `tz`)

The glucose is a smooth curve (130 ± 70 mg/dL over 3 hours; the second patient an hour behind) on the pump's 5-min
grid, each reading online ~85 s after its time, so a polling client sees a new one every 5 min. Pump times are local
with no zone (UTC + `tz`), lastConduitDateTime on the phone's clock (`phone`), medicalDeviceTime and activeInsulin's
time on the pump's. Every request is logged (time, method, path, answer).

Change what it answers while it runs, `curl 'http://127.0.0.1:8767/_fake?key=value&…'` (`/_fake` alone shows the
state and every token family):
  offline   1 = MiniMed Mobile can't upload: the newest readings stay, newer slots sg 0, the blank payload; 0 = back
            (what was missed is backfilled, isBackfill true)
  rotate    on (default) | off (a refresh answers without a refresh_token) | reuse (the next refresh answers as a
            reused token: 403 invalid_grant, the family revoked)
  signedout 1 = every token issued so far revoked (another device signed in with the login)
  upgrade   1 = display/message answers 403 "Upgrade application" whatever the appVersion (below 3.7 always does)
  down      1 = every CareLink path answers 503; 0 = back
  ratelimit 1 = data and token calls answer 429, Retry-After 600; 0 = back
  role      patient (default) | carepartner: the role of sign-ins from now on
  region    eu (default) | us: the SSO config served (its audience; a US sign-in gets the US roles and country)
  patients  two (default: wearer_a, wearer_e) | one | none | pending (wearer_e's link not accepted yet)
  sensor    ok | warmup (a new sensor: an hour without readings, ~15 d left) | ended (CHANGE_SENSOR) | <days left>
  ttl       seconds a new access token lasts (default 10800)
  slow      seconds a refresh waits for its answer (default 0; the token is rotated as it answers): what is asked
            meanwhile, or a client that ends. `renewals` in the state counts the refreshes asked, waiting ones too
  display   ok (default) | empty (204) | page (a 200 maintenance page): what display/message answers a good call
  tz        the pump's clock set by hand to this offset from UTC in hours (default 1), from now on: what it wrote
            before keeps its stamps
  phone     the phone's offset from UTC in hours (travel: lastConduitDateTime), or `pump` (default: the pump's)
  rewrite   1 = every stamp on the pump's clock now (CareLink rewriting them after a clock change); 0 = as written
  historyLag hours the report API's history lags behind now (MiniMed Mobile uploads history later than readings)
  lo        1 = one reading below 40 and one above 400 in the last hour
  pump      the pump now (docs/54 I2): auto (default: SmartGuard) | safe (Safe Basal) | bg (Safe Basal asking for a
            fingerstick, BG_REQUIRED) | temp (Temp Target, 2 h left) | low (suspended before a low) | suspend (a
            manual suspend) | stopped (NO_DELIVERY) | manual (SmartGuard off); the reservoir and pump battery follow
            `reservoir` (units, default 142) and `battery` (%, default 75)
  reports   ok (default) | refused (403) | gone (404) | down (500) | page (a 200 maintenance page): the report API
  status    ready (default: NOT_READY once, then READY) | slow (NOT_READY 4 times) | failed | never
  history   days of data CareLink has (default 40: Import history's 90 days start there)
Python 3.9+ standard library.
"""
from __future__ import annotations

import argparse
import base64
import hashlib
import html
import json
import math
import sys
import threading
import time
import uuid
from datetime import datetime, timedelta, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, quote, urlencode, urlparse

CLIENT_ID = "SYNTHETIC-public-client-0001"
REDIRECT = "com.medtronic.carepartner:/sso"
AUDIENCES = {"eu": "carepartner.patient.ous", "us": "carepartner.patient.us"}
SCOPE = "profile openid offline_access"
CUMULUS = "/connect/carepartner/v13"
CARELINK = "/api/carepartner/v2"
PATIENTS = {"wearer_a": ("Alex", "Example", 0), "wearer_e": ("Leo", "Example", 3600)}  # name, curve lag (s)
LINKS = {"one": [("wearer_a", "ACTIVE")], "two": [("wearer_a", "ACTIVE"), ("wearer_e", "ACTIVE")], "none": [],
         "pending": [("wearer_a", "ACTIVE"), ("wearer_e", "PENDING")]}
PHASE = 240  # the pump's grid: UTC minutes :04, :09, …
LAG = 85  # a reading is online this long after its grid time; the conduit's upload 80 s after it
LIFE = 15 * 86400
NOW0 = int(time.time())

STATE = {"offline": 0, "offlineAt": None, "backfilled": [], "rotate": "on", "upgrade": 0, "down": 0, "ratelimit": 0,
         "role": "patient", "region": "eu", "patients": "two", "sensorStart": NOW0 - 3 * 86400,
         "sensorEnd": NOW0 - 3 * 86400 + LIFE, "ttl": 10800, "tz": 1.0, "lo": None, "limit": None, "reports": "ok", "status": "ready",
         "history": 40, "clocks": [(0, 1.0)], "phone": None, "rewrite": 0,
         "historyLag": 0, "pump": "auto", "reservoir": 142, "battery": 75, "slow": 0.0, "renewals": 0, "display": "ok"}
REPORTS: dict[str, dict] = {}  # uuid -> {first, last, polls}
CODES: dict[str, dict] = {}  # code -> {challenge, username, audience, redirect, expires}
FAMILIES: list[dict] = []  # one per sign-in: username, role, region, refresh, old, access {token: expires}, revoked
LOCK = threading.Lock()


def b64url(b: bytes) -> str:
    return base64.urlsafe_b64encode(b).rstrip(b"=").decode()


def cp(region: str, tld: str) -> dict:
    base = f"https://clcloud.minimed.{tld}{CUMULUS}"
    return {"region": region, "baseUrlCareLink": f"https://carelink.minimed.{tld}{CARELINK}", "baseUrlCumulus": base,
            "Auth0SSOConfiguration": base + "/sso/auth0_sso_config_v1.json", "UseSSOConfiguration": "Auth0SSOConfiguration"}


DISCOVERY = {"supportedCountries": [{"ES": {"region": "EU"}}, {"DE": {"region": "EU"}}, {"GB": {"region": "EU"}},
                                    {"US": {"region": "US"}}, {"PR": {"region": "US"}}],
             "CP": [cp("EU", "eu"), cp("US", "com")]}


def sso_config(region: str) -> dict:
    tld = "com" if region == "us" else "eu"
    return {"server": {"hostname": f"carelink-login.minimed.{tld}", "port": 443, "prefix": ""},
            "client": {"client_id": CLIENT_ID, "scope": SCOPE, "audience": AUDIENCES[region], "redirect_uri": REDIRECT},
            "system_endpoints": {"authorization_endpoint_path": "/authorize", "token_endpoint_path": "/oauth/token",
                                 "token_revocation_endpoint_path": "/oauth/revoke"}}


# ------------------------------------------------------------------ the glucose and the payload

def value(t: int, lag: int) -> int:
    lo = STATE["lo"]
    if lo and t == lo:
        return 38
    if lo and t == lo + 1200:
        return 412
    if STATE["limit"] and t >= STATE["limit"][1]:
        return STATE["limit"][0]
    return max(40, min(400, round(130 + 70 * math.sin(2 * math.pi * (t - lag) / 10800))))


def rate(t: int, lag: int) -> float:
    """mg/dL per minute at t."""
    return 70 * 2 * math.pi / 180 * math.cos(2 * math.pi * (t - lag) / 10800)


def trend(r: float) -> str:
    a = abs(r)
    word = "NONE" if a < 1 else "{}" if a < 2 else "{}_DOUBLE" if a < 3 else "{}_TRIPLE"
    return word.format("UP" if r > 0 else "DOWN")


def slot(at: float) -> int:
    """The newest grid time whose reading is online at `at`."""
    g = int(at) - LAG
    return g - (g - PHASE) % 300


def pump_tz(t: float) -> float:
    """The pump's clock (hours from UTC) at real time t: set by hand, each `tz` from its moment on."""
    tz = STATE["clocks"][0][1]
    for at, h in STATE["clocks"]:
        if t >= at:
            tz = h
    return tz


def stamp(t: float, hours: float) -> str:
    return datetime.fromtimestamp(t + round(hours * 3600), timezone.utc).strftime("%Y-%m-%dT%H:%M:%S")


def local(t: int) -> str:
    """What the pump wrote for real time t: on its clock then, or (`rewrite` 1) every stamp on its clock now."""
    return stamp(t, pump_tz(time.time() if STATE["rewrite"] else t))


def phone_tz() -> float:
    return STATE["tz"] if STATE["phone"] is None else STATE["phone"]


def marker(kind: str, t: int, values: dict, resources: dict | None = None) -> dict:
    """A marker as display/message v13 sends it: values under data.dataValues (most of them numeric strings)."""
    return {"type": kind, "timestamp": local(t), "displayTime": local(t),
            "data": {"dataValues": values, "resourceValues": resources or {}}, "views": []}


def bolus(t: int, how: str, programmed: float, delivered: float) -> dict:
    return marker("INSULIN", t, {"insulinType": "UNKNOWN", "activationType": how, "programmedFastAmount": str(programmed),
                                 "deliveredFastAmount": str(delivered), "completed": delivered >= programmed})


# the pump's state per `pump` knob (docs/54 I2; names: xDrip+ PumpBannerState / TherapyAlgorithmState)
SHIELD = {"auto": "AUTO_BASAL", "safe": "SAFE_BASAL", "bg": "SAFE_BASAL", "temp": "AUTO_BASAL", "low": "AUTO_BASAL",
          "suspend": "AUTO_BASAL", "stopped": "AUTO_BASAL", "manual": "FEATURE_OFF"}
BANNERS = {"auto": [], "safe": [], "bg": [{"type": "BG_REQUIRED", "timeRemaining": 0}],
           "temp": [{"type": "TEMP_TARGET", "timeRemaining": 120}], "low": [{"type": "SUSPENDED_BEFORE_LOW"}],
           "suspend": [{"type": "DELIVERY_SUSPEND"}], "stopped": [{"type": "NO_DELIVERY"}], "manual": []}


def markers(slots: list[int]) -> list[dict]:
    out = []
    for i, t in enumerate(slots):
        k = t // 300
        if i == 0:
            out.append(marker("AUTO_MODE_STATUS", t, {"autoModeOn": True}))
        if k % 72 == 30:  # every 6 h: a meal and its recommended bolus (grams a number, or a string every other meal)
            g = (40, 55, 70, 25)[k // 72 % 4]
            out.append(bolus(t + 120, "RECOMMENDED", 6.5, 6.5))
            out.append(marker("MEAL", t + 120, {"amount": float(g) if k // 72 % 2 else str(g)},
                              {"LS_Grams": [str(g)], "LS_CarbsWithValue": [str(g)],
                               "LS_CarbsEnteredWithValue": [f"{g}.0"], "LS_Meal": []}))
        if k % 288 == 150:  # once a day: a manual bolus stopped part way
            out.append(bolus(t + 150, "MANUAL", 4.0, 2.1))
        if k % 288 == 230:  # once a day: an extended bolus (3u now + 3u over 2 h, pizza)
            out.append(marker("INSULIN", t + 60, {
                "insulinType": "UNKNOWN", "activationType": "MANUAL", "programmedFastAmount": "3.0",
                "deliveredFastAmount": "3.0", "programmedExtendedAmount": "3.0", "deliveredExtendedAmount": "3.0",
                "programmedDuration": "120", "completed": True}))
        if k % 24 == 7:  # every 2 h: an auto correction
            out.append(bolus(t + 30, "AUTOCORRECTION", 0.6, 0.6))
        if k % 96 == 50:  # every 8 h: a suspend that didn't happen
            out.append(marker("LOW_GLUCOSE_SUSPENDED", t, {"deliverySuspended": False}))
        if k % 72 == 50:  # every 6 h: a bolus the pump doesn't say she gave (the ball pile, never a treatment)
            out.append(bolus(t + 90, "UNDETERMINED", 1.5, 1.5))
        if k % 96 == 80:  # every 8 h: the pump suspends before a low for 20 min (holding)
            out.append(marker("LOW_GLUCOSE_SUSPENDED", t, {"deliverySuspended": True}))
        if k % 96 == 84:
            out.append(marker("LOW_GLUCOSE_SUSPENDED", t, {"deliverySuspended": False}))
        held = 80 <= k % 96 < 84 or (STATE["pump"] in ("low", "suspend", "stopped") and t >= slots[-1] - 900)
        amount = "0" if held else ("0.05" if k % 12 < 4 else "0.075" if k % 12 < 8 else "0.1")
        out.append(marker("AUTO_BASAL_DELIVERY", t, {"bolusAmount": amount, "maxAutoBasalRate": "0.7204"}))
    return out


def iob(slots: list[int], upload: int) -> float:
    total = 0.0
    for t in slots:
        k, age = t // 300, upload - t
        units = (6.5 if k % 72 == 30 else 0) + (2.1 if k % 288 == 150 else 0) + (0.6 if k % 24 == 7 else 0)
        if 0 <= age < 3 * 3600:
            total += units * (1 - age / (3 * 3600))
    return round(total, 2)


def payload(patient: str) -> dict:
    """display/message's answer for `patient`, shaped as contracts/sources/carelink/generate.py's payload()."""
    now = time.time()
    lag = PATIENTS[patient][2]
    newest = slot(now)
    offline = bool(STATE["offline"])
    seen = slot(STATE["offlineAt"]) if offline else newest  # the newest reading MiniMed Mobile uploaded
    start, end = STATE["sensorStart"], STATE["sensorEnd"]
    grid = [newest - i * 300 for i in range(287, -1, -1)]
    sgs, good = [], None
    for t in grid:
        state, sg = "NO_ERROR_MESSAGE", value(t, lag)
        if t >= end:
            state, sg = "CHANGE_SENSOR", 0
        elif start <= t < start + 3600:
            state, sg = "WARM_UP", 0
        if t > seen:
            state, sg = "NO_ERROR_MESSAGE", 0
        if sg and not 40 <= sg <= 400:
            # as the real one: beyond what the sensor measures there is no number, only the state
            state, sg = "SG_BELOW_40_MGDL" if sg < 40 else "SG_ABOVE_400_MGDL", 0
        back = any(a <= t + LAG <= b for a, b in STATE["backfilled"])
        sgs.append({"sg": sg, "timestamp": local(t), "sensorState": state, "isBackfill": back})
        if sg or state.startswith("SG_"):
            good = t
    upload = (seen if offline else newest) + 80
    if offline:
        sensor_state = "UNKNOWN"
    elif now >= end:
        sensor_state = "CHANGE_SENSOR"
    elif now < start + 3600:
        sensor_state = "WARM_UP"
    else:
        sensor_state = "NO_ERROR_MESSAGE"
    blank = offline or good is None
    last = {"sg": 0}
    if not blank:
        last = next({k: s[k] for k in ("sg", "timestamp", "sensorState")} for s in sgs if s["timestamp"] == local(good))
        if last["sg"] == 0 and good == seen:
            sensor_state = last["sensorState"]
    left = max(0, (end - upload) // 60)
    lr = rate(good, lag) if good is not None else 0
    ok_range = good is not None and 40 <= value(good, lag) <= 400
    pd = {
        "lastConduitDateTime": stamp(upload - 2, phone_tz()) + ".000",
        "medicalDeviceTime": (upload - 5 + round(pump_tz(upload) * 3600)) * 1000 + 55,
        "lastMedicalDeviceDataUpdateServerTime": upload * 1000 + 412,
        "lastConduitUpdateServerDateTime": upload * 1000 + 412,
        "sgs": sgs,
        "lastSG": last,
        "lastSGTrend": trend(lr) if not blank and good == seen and ok_range else "NONE",
        "activeInsulin": {"amount": -1 if offline else iob([t for t in grid if t <= seen], upload),
                          "datetime": stamp(upload - 5, pump_tz(upload))},
        "sensorState": sensor_state,
        "sensorDurationHours": left // 60,
        "sensorDurationMinutes": left,
        "conduitInRange": not offline, "conduitMedicalDeviceInRange": not offline,
        "conduitSensorInRange": not offline, "pumpCommunicationState": not offline,
        "reservoirRemainingUnits": 0 if offline else STATE["reservoir"],
        "pumpBatteryLevelPercent": 0 if offline else STATE["battery"],
        "conduitBatteryLevel": 0 if offline else 64,
        "therapyAlgorithmState": {"autoModeShieldState": "SAFE_BASAL" if offline else SHIELD[STATE["pump"]]},
        "pumpBannerState": [] if offline else BANNERS[STATE["pump"]],
        "pumpSuspended": not offline and STATE["pump"] in ("low", "suspend", "stopped"),
        "lastAlarm": None if offline else {"type": "SYNTHETIC_ALERT", "datetime": local(seen - 7200)},
        "markers": markers([t for t in grid if t <= seen]),
    }
    return {"metadata": {"kind": "SYNTHETIC"}, "patientData": pd}


# ------------------------------------------------------------------ the report API (docs/52 H2)

def history_module():
    """contracts/history/generate.py (its synthetic exports), loaded once from this checkout."""
    import importlib.util
    import os
    path = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "contracts", "history", "generate.py")
    spec = importlib.util.spec_from_file_location("history_generate", path)
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


HISTORY = None


def report_csv(first: str, last: str) -> str:
    """The window's CSV: wearer_a's curve on the pump's grid, its meals and boluses, nothing before the history start."""
    global HISTORY
    if HISTORY is None:
        HISTORY = history_module()
    now = datetime.now(timezone.utc)
    start = datetime.fromtimestamp(NOW0 - STATE["history"] * 86400, timezone.utc).date()
    first = max(first, start.isoformat())
    if first > last:
        return HISTORY.EMPTY_REPORT
    changes = [(datetime.fromtimestamp(at, timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"), round((h - prev) * 3600))
               for (_, prev), (at, h) in zip(STATE["clocks"], STATE["clocks"][1:]) if h != prev]
    upto = now - timedelta(hours=STATE["historyLag"])  # what MiniMed Mobile has uploaded as history
    x = HISTORY.synthetic_report(first, last, round(STATE["tz"] * 3600), lambda t: value(t, 0), upto, changes=changes)
    return x.text().removeprefix("\ufeff")  # the API's CSV has no BOM (X1)


def reports_refused(handler) -> bool:
    """The `reports` knob's answer, if not ok (True = answered)."""
    r = STATE["reports"]
    if r == "refused":
        handler.send(403, {"message": "Forbidden"})
    elif r == "gone":
        handler.send(404, {"message": "Not Found"})
    elif r == "down":
        handler.send(500, {"message": "Internal Server Error"})
    elif r == "page":
        handler.html(200, "<!DOCTYPE html><html><body><h1>CareLink is under maintenance</h1></body></html>")
    else:
        return False
    return True


# ------------------------------------------------------------------ sign-in and tokens

def page(params: dict, error: str = "") -> str:
    hidden = "".join(f'<input type="hidden" name="{html.escape(k)}" value="{html.escape(v)}">' for k, v in params.items())
    cancel = "/u/cancel?" + urlencode({"state": params.get("state", "")})
    err = f'<p class="err">{html.escape(error)}</p>' if error else ""
    return f"""<!DOCTYPE html><html><head><meta charset="utf-8"><title>Sign in to CareLink (fake)</title>
<meta name="viewport" content="width=device-width, initial-scale=1"><style>body{{font-family:sans-serif;background:#eef1f5;
display:flex;justify-content:center;padding-top:8vh}}form{{background:#fff;padding:32px;border-radius:6px;width:320px;
box-shadow:0 2px 12px #0002}}input[type=text],input[type=password]{{width:100%;padding:10px;margin:6px 0 14px;
box-sizing:border-box}}button{{width:100%;padding:12px;background:#0057b8;color:#fff;border:0;border-radius:4px}}
.err{{color:#c00}}</style></head><body><form method="post" action="/u/login"><h2>Sign in to CareLink (fake)</h2>
<p>Synthetic test server: any username; the password <code>wrong</code> fails.</p>{err}{hidden}
<label>Username<input type="text" name="username" autocomplete="username" required></label>
<label>Password<input type="password" name="password" autocomplete="current-password" required></label>
<button type="submit" name="action" value="default">Continue</button>
<p><a href="{html.escape(cancel)}">Cancel</a></p></form></body></html>"""


def error_page(error: str, description: str) -> str:
    return (f"<!DOCTYPE html><html><head><meta charset='utf-8'><title>Error</title></head><body><h2>Oops!, something "
            f"went wrong</h2><p>{html.escape(error)}: {html.escape(description)}</p></body></html>")


def bad_authorize(q: dict) -> str | None:
    """Why these authorize parameters are refused (None = fine), as Auth0 would."""
    if q.get("client_id") != CLIENT_ID:
        return "Unknown client: " + q.get("client_id", "")
    if q.get("response_type") != "code":
        return "Unsupported response type: " + q.get("response_type", "")
    if q.get("redirect_uri") != REDIRECT:
        return "Callback URL mismatch. " + q.get("redirect_uri", "") + " is not in the list of allowed callback URLs"
    if q.get("code_challenge_method") != "S256" or len(q.get("code_challenge", "")) < 43:
        return "code_challenge and code_challenge_method=S256 are required"
    if q.get("audience") not in AUDIENCES.values():
        return "Service not found: " + q.get("audience", "")
    if q.get("response_mode", "query") != "query":
        return "Unsupported response_mode: " + q.get("response_mode", "")
    return None


def id_token(f: dict) -> str:
    now = int(time.time())
    host = "carelink-login.minimed." + ("com" if f["region"] == "us" else "eu")
    claims = {"iss": f"https://{host}/", "sub": "auth0|synthetic-" + f["username"], "aud": CLIENT_ID,
              "nickname": f["username"], "iat": now, "exp": now + 36000}
    head = {"alg": "none", "typ": "JWT"}
    return ".".join([b64url(json.dumps(head).encode()), b64url(json.dumps(claims).encode()), "SYNTHETIC"])


def issue(f: dict, rotate: bool) -> dict:
    access = "SYNTHETIC.access." + uuid.uuid4().hex
    f["access"][access] = int(time.time()) + int(STATE["ttl"])
    tok = {"access_token": access, "id_token": id_token(f), "scope": SCOPE, "expires_in": int(STATE["ttl"]),
           "token_type": "Bearer"}
    if rotate:
        if f["refresh"]:
            f["old"].append(f["refresh"])
        f["refresh"] = "SYNTHETIC-refresh-" + uuid.uuid4().hex
        tok["refresh_token"] = f["refresh"]
    return tok


INVALID_REFRESH = {"error": "invalid_grant", "error_description": "Unknown or invalid refresh token."}


def token(form: dict) -> tuple[int, dict]:
    if form.get("client_id") != CLIENT_ID:
        return 401, {"error": "access_denied", "error_description": "Unauthorized"}
    grant = form.get("grant_type")
    if grant == "authorization_code":
        c = CODES.pop(form.get("code", ""), None)
        if not c or c["expires"] < time.time():
            return 403, {"error": "invalid_grant", "error_description": "Invalid authorization code"}
        if form.get("redirect_uri") != c["redirect"]:
            return 403, {"error": "invalid_grant", "error_description": "Invalid redirect_uri"}
        if b64url(hashlib.sha256(form.get("code_verifier", "").encode()).digest()) != c["challenge"]:
            return 403, {"error": "invalid_grant", "error_description": "Failed to verify code verifier"}
        f = {"id": len(FAMILIES) + 1, "username": c["username"], "role": STATE["role"], "region": c["region"],
             "refresh": None, "old": [], "access": {}, "revoked": None}
        FAMILIES.append(f)
        return 200, issue(f, True)
    if grant == "refresh_token":
        rt = form.get("refresh_token", "")
        f = next((x for x in FAMILIES if rt == x["refresh"] or rt in x["old"]), None)
        if not f or f["revoked"]:
            return 403, INVALID_REFRESH
        if rt != f["refresh"] or STATE["rotate"] == "reuse":
            f["revoked"] = "refresh token reused"
            if STATE["rotate"] == "reuse":
                STATE["rotate"] = "on"
            return 403, INVALID_REFRESH
        return 200, issue(f, STATE["rotate"] != "off")
    if not grant:
        return 400, {"error": "invalid_request", "error_description": "Missing required parameter: grant_type"}
    return 403, {"error": "unsupported_grant_type", "error_description": "Unsupported grant type: " + grant}


def bearer(header: str | None) -> dict | None:
    t = (header or "").removeprefix("Bearer ").strip()
    for f in FAMILIES:
        if t in f["access"] and not f["revoked"] and f["access"][t] > time.time():
            return f
    return None


def version(v) -> tuple:
    try:
        return tuple(int(x) for x in str(v).split("."))
    except ValueError:
        return (0,)


# ------------------------------------------------------------------ HTTP

class Handler(BaseHTTPRequestHandler):
    server_version = "fake-carelink"

    def log_message(self, fmt, *args):
        pass

    def answer(self, code: int, body: bytes, ctype: str, headers: dict | None = None):
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body)))
        for k, v in (headers or {}).items():
            self.send_header(k, str(v))
        self.end_headers()
        self.wfile.write(body)
        where = (headers or {}).get("Location", "")
        print(f"{time.strftime('%H:%M:%S')} {self.command} {urlparse(self.path).path} -> {code} "
              f"{where or body[:90].decode(errors='replace')}".replace("\n", " "), flush=True)

    def send(self, code: int, body, headers: dict | None = None):
        self.answer(code, json.dumps(body).encode() if body is not None else b"", "application/json", headers)

    def html(self, code: int, text: str):
        self.answer(code, text.encode(), "text/html; charset=utf-8")

    def redirect(self, location: str):
        self.answer(302, b"", "text/html", {"Location": location})

    def body(self) -> tuple[dict, dict]:
        """(the form or JSON body as a flat dict, the raw JSON)."""
        raw = self.rfile.read(int(self.headers.get("Content-Length") or 0))
        if "json" in (self.headers.get("Content-Type") or ""):
            try:
                j = json.loads(raw or b"{}")
                return ({k: str(v) for k, v in j.items()}, j) if isinstance(j, dict) else ({}, {})
            except ValueError:
                return {}, {}
        return {k: v[0] for k, v in parse_qs(raw.decode(errors="replace")).items()}, {}

    def do_GET(self):
        url = urlparse(self.path)
        q = {k: v[0] for k, v in parse_qs(url.query).items()}
        with LOCK:
            self.get(url.path, q)

    def do_POST(self):
        path = urlparse(self.path).path
        form, raw = self.body()
        if path == "/oauth/token" and form.get("grant_type") == "refresh_token":
            with LOCK:
                STATE["renewals"] += 1
                wait = STATE["slow"]
            time.sleep(wait)
        with LOCK:
            self.post(path, form, raw)

    def get(self, path: str, q: dict):
        if path == "/_fake":
            return self.control(q)
        if STATE["down"]:
            return self.send(503, {"message": "Service Unavailable"})
        if path == CUMULUS + "/discover/android/3.6":
            return self.send(200, DISCOVERY)
        if path == CUMULUS + "/sso/auth0_sso_config_v1.json":
            return self.send(200, sso_config(STATE["region"]))
        if path == "/authorize":
            why = bad_authorize(q)
            return self.html(400, error_page("invalid_request", why)) if why else self.html(200, page(q))
        if path == "/u/cancel":
            return self.redirect(REDIRECT + "?error=access_denied&error_description=User%20cancelled&state="
                                 + quote(q.get("state", ""), safe=""))
        if path in (CARELINK + "/users/me", CARELINK + "/links/patients"):
            if STATE["ratelimit"]:
                return self.send(429, {"message": "Too Many Requests"}, {"Retry-After": 600})
            f = bearer(self.headers.get("Authorization"))
            if not f:
                return self.send(401, {"message": "Unauthorized"})
            us = f["region"] == "us"
            if path.endswith("/users/me"):
                partner = f["role"] == "carepartner"
                role = ("CARE_PARTNER" if partner else "PATIENT") + ("" if us else "_OUS")
                first = "Sam" if partner else "Alex"
                return self.send(200, {"role": role, "username": f["username"], "country": "US" if us else "ES",
                                       "firstName": first, "lastName": "Example"})
            links = LINKS[STATE["patients"]] if f["role"] == "carepartner" else []
            return self.send(200, [{"username": u, "firstName": PATIENTS[u][0], "lastName": PATIENTS[u][1],
                                    "status": s} for u, s in links])
        if path.startswith("/patient/"):
            return self.report_get(path, q)
        return self.send(404, {"message": "Not Found"})

    def report_get(self, path: str, q: dict):
        if STATE["ratelimit"]:
            return self.send(429, {"message": "Too Many Requests"}, {"Retry-After": 600})
        f = bearer(self.headers.get("Authorization"))
        if not f:
            return self.send(401, {"message": "Unauthorized"})
        if reports_refused(self):
            return None
        if path == "/patient/users/me":
            return self.send(200, {"id": "SYNTHETIC-patient-" + f["username"], "accountId": 99, "role": "PATIENT_OUS",
                                   "firstName": "Alex", "lastName": "Example"})
        if path == "/patient/reports/snapshotTimelinesRange":
            start = datetime.fromtimestamp(NOW0 - STATE["history"] * 86400, timezone.utc)
            return self.send(200, {"start": start.strftime("%Y-%m-%dT00:00:00.000Z"),
                                   "end": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%S.000Z")})
        r = REPORTS.get(q.get("uuid", ""))
        if path == "/patient/reports/reportStatus":
            if not r:
                return self.send(404, {"message": "Not Found"})
            r["polls"] += 1
            word = {"failed": "FAILED", "never": "NOT_READY"}.get(STATE["status"])
            if word is None:
                word = "READY" if r["polls"] > (4 if STATE["status"] == "slow" else 1) else "NOT_READY"
            return self.send(200, {"status": word})
        if path == "/patient/reports/reportCsv":
            if not r:
                return self.send(404, {"message": "Not Found"})
            return self.answer(200, report_csv(r["first"], r["last"]).encode(), "application/csv")
        return self.send(404, {"message": "Not Found"})

    def post(self, path: str, form: dict, raw: dict):
        if STATE["down"] and path != "/_fake":
            return self.send(503, {"message": "Service Unavailable"})
        if path == "/u/login":
            params = {k: v for k, v in form.items() if k not in ("username", "password", "action")}
            why = bad_authorize(params)
            if why:
                return self.html(400, error_page("invalid_request", why))
            if form.get("password") == "wrong" or not form.get("username"):
                return self.html(400, page(params, "Wrong username or password."))
            code = "SYNTHETIC-code-" + uuid.uuid4().hex
            CODES[code] = {"challenge": params["code_challenge"], "username": form["username"],
                           "redirect": params["redirect_uri"], "expires": time.time() + 60,
                           "region": "us" if params["audience"].endswith(".us") else "eu"}
            return self.redirect(REDIRECT + "?" + urlencode({"code": code, "state": params.get("state", "")}))
        if path == "/oauth/token":
            if STATE["ratelimit"]:
                return self.send(429, {"error": "too_many_requests"}, {"Retry-After": 600})
            return self.send(*token(form))
        if path == "/oauth/revoke":
            for f in FAMILIES:
                if form.get("token") == f["refresh"] or form.get("token") in f["old"]:
                    f["revoked"] = f["revoked"] or "revoked by the client"
            return self.send(200, None)
        if path == "/patient/reports/generateReport":
            if STATE["ratelimit"]:
                return self.send(429, {"message": "Too Many Requests"}, {"Retry-After": 600})
            if not bearer(self.headers.get("Authorization")):
                return self.send(401, {"message": "Unauthorized"})
            if reports_refused(self):
                return None
            if not raw.get("patientId", "").startswith("SYNTHETIC-patient-") or raw.get("reportFileFormat") != "CSV":
                return self.send(400, {"message": "Bad Request"})
            u = str(uuid.uuid4())
            REPORTS[u] = {"first": raw.get("startDate", ""), "last": raw.get("endDate", ""), "polls": 0}
            return self.send(200, {"uuid": u})
        if path == CUMULUS + "/display/message":
            if STATE["ratelimit"]:
                return self.send(429, {"message": "Too Many Requests"}, {"Retry-After": 600})
            f = bearer(self.headers.get("Authorization"))
            if not f:
                return self.send(401, {"message": "Unauthorized"})
            if STATE["upgrade"] or version(raw.get("appVersion", "0")) < (3, 7):
                return self.send(403, {"message": "Upgrade application"})
            if raw.get("username") != f["username"]:
                return self.send(403, {"message": "Forbidden"})
            if STATE["display"] == "empty":
                return self.send(204, None)
            if STATE["display"] == "page":
                return self.html(200, "<!DOCTYPE html><html><body><h1>CareLink is under maintenance</h1></body></html>")
            if f["role"] == "carepartner":
                active = [u for u, s in LINKS[STATE["patients"]] if s == "ACTIVE"]
                if raw.get("patientId") not in active:
                    return self.send(403, {"message": "Forbidden"})
                return self.send(200, payload(raw["patientId"]))
            return self.send(200, payload("wearer_a"))
        return self.send(404, {"message": "Not Found"})

    def control(self, q: dict):
        try:
            return self.knobs(q)
        except ValueError as e:
            return self.send(400, {"bad value": str(e)})

    def knobs(self, q: dict):
        now = int(time.time())
        for k, v in q.items():
            if k == "offline":
                if int(v) and not STATE["offline"]:
                    STATE["offlineAt"] = now
                elif not int(v) and STATE["offline"]:
                    STATE["backfilled"].append((STATE["offlineAt"], now))
                    STATE["offlineAt"] = None
                STATE["offline"] = int(v)
            elif k == "signedout" and int(v):
                for f in FAMILIES:
                    f["revoked"] = f["revoked"] or "signed in elsewhere"
            elif k == "sensor":
                if v == "ok":
                    STATE["sensorStart"], STATE["sensorEnd"] = now - 3 * 86400, now - 3 * 86400 + LIFE
                elif v == "warmup":
                    STATE["sensorStart"], STATE["sensorEnd"] = now, now + LIFE
                elif v == "ended":  # from the newest reading on: none left
                    STATE["sensorEnd"] = slot(now)
                else:
                    STATE["sensorEnd"] = now + round(float(v) * 86400)
                    STATE["sensorStart"] = min(STATE["sensorEnd"] - LIFE, now - 7200)
            elif k == "limit":  # beyond what the sensor measures from the newest reading on: lo, hi, none
                STATE["limit"] = {"lo": [38, slot(now)], "hi": [412, slot(now)]}.get(v)
            elif k == "lo":
                STATE["lo"] = slot(now) - 2700 if int(v) else None
            elif k == "reports" and v in ("ok", "refused", "gone", "down", "page"):
                STATE[k] = v
            elif k == "status" and v in ("ready", "slow", "failed", "never"):
                STATE[k] = v
            elif k in ("upgrade", "down", "ratelimit", "ttl", "history"):
                STATE[k] = int(v)
            elif k == "tz":  # the pump's clock set by hand now: what it wrote before keeps its stamps
                STATE[k] = float(v)
                STATE["clocks"].append((now, float(v)))
            elif k == "phone":  # the phone's zone (travel); "pump" = the same as the pump's clock
                STATE[k] = None if v == "pump" else float(v)
            elif k == "rewrite":
                STATE[k] = int(v)
            elif k == "pump" and v in SHIELD:
                STATE["pump"] = v
            elif k == "display" and v in ("ok", "empty", "page"):
                STATE[k] = v
            elif k in ("reservoir", "battery", "slow"):
                STATE[k] = float(v)
            elif k == "historyLag":
                STATE[k] = float(v)
            elif (k, v) in {("rotate", "on"), ("rotate", "off"), ("rotate", "reuse"), ("role", "patient"),
                            ("role", "carepartner"), ("region", "eu"), ("region", "us")} or \
                    (k == "patients" and v in LINKS):
                STATE[k] = v
            else:
                return self.send(400, {"unknown": f"{k}={v}"})
        families = [{**{x: f[x] for x in ("id", "username", "role", "region", "refresh", "revoked")},
                     "rotatedOut": len(f["old"]), "access": {t: datetime.fromtimestamp(e).isoformat()
                                                             for t, e in f["access"].items()}} for f in FAMILIES]
        return self.send(200, {**STATE, "newest": local(slot(now)), "families": families, "codes": len(CODES)})


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("--port", type=int, default=8767)
    ap.add_argument("--tz", type=float, default=1.0, help="the pump's clock from the start (hours from UTC)")
    args = ap.parse_args()
    STATE["tz"], STATE["clocks"] = args.tz, [(0, args.tz)]
    httpd = ThreadingHTTPServer(("127.0.0.1", args.port), Handler)
    print(f"fake CareLink on http://127.0.0.1:{args.port} (synthetic; Ctrl-C stops it)", flush=True)
    try:
        httpd.serve_forever()
    except KeyboardInterrupt:
        pass
    return 0


if __name__ == "__main__":
    sys.exit(main())
