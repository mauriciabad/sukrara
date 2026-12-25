#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""A fake Dexcom Share for the emulator and the Mac: synthetic data only, never a real account, never Dexcom's servers.

    python3 tools/dexcom-share-fake/fake.py [--port 8772]
    adb -s emulator-5554 reverse tcp:8772 tcp:8772      # then the app's debug command, docs/56 "For the builders"

Listens on this computer's loopback only and answers Dexcom Share's three calls (AuthenticatePublisherAccount,
LoginPublisherAccountById, ReadPublisherLatestGlucoseValues) in its shapes (contracts/sources/dexcomshare): any account
name signs in with any password but `wrong`; each name is an account of its own, `other…` names another person's glucose.
The glucose is the debug SYNTHETIC source's curve (130 ± 85 mg/dL over 3 hours), a reading every 5 minutes. Every
request is logged (time, call, what it asked, the answer), never the password.

Change what it answers while it runs, `curl 'http://127.0.0.1:8772/_fake?key=value&…'` (`/_fake` alone shows them, with
the sign-ins counted):
  login      ok | refused (every password) | locked | ratelimit | down | retired
  region     the region the accounts live in (us | ous | jp; default ous). A debug build asks for a region's server at
             http://127.0.0.1:8772/<region>: another one refuses exactly like a wrong password
  lockafter  refused sign-ins in a row that lock the account for `lockmin` minutes (default 5; a sign-in while it is
             locked starts the wait again); lockmin default 10
  wrap       1 = the account's id comes inside an object, as newer accounts' does (default 0)
  read       ok | expired (once: every session so far ends) | empty (an empty answer) | ratelimit | down | retired |
             odd (every session so far answers 401 without a code from now on, a new sign-in's works: a session that
             ends as no client has told of)
  share      off = signed in and no readings at all (Share off, no follower, no sensor); on (default)
  lag        seconds after a reading Share has it (default 30)
  stopped    1 = nothing new is uploaded from now on; 0 = it comes again, with what was missed
  twice      1 = every reading twice, under a second apart (a phone and a watch upload)
  delay      seconds each answer takes (default 0)
  value      a fixed mg/dL instead of the curve (39 = LOW, 401 = HIGH, 5 = a sensor's error code); `curve` = back
  other      the same for the accounts named `other…`
Python 3.9+ standard library.
"""
from __future__ import annotations

import argparse
import json
import math
import time
import uuid
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

SERVICES = "/ShareWebServices/Services/"
APPLICATIONS = {"us": "d89443d2-327c-4a6f-89e5-496bbb0317db", "ous": "d89443d2-327c-4a6f-89e5-496bbb0317db",
                "jp": "d8665ade-9673-4e27-9ff6-92db4ce13d13"}
STATE = {"login": "ok", "region": "ous", "lockafter": 5, "lockmin": 10, "wrap": 0, "read": "ok", "share": "on",
         "lag": 30, "stopped": 0, "twice": 0, "delay": 0, "value": "curve",
         "other": "curve"}
KEEP = {"stoppedAt": None, "refused": 0, "lockedUntil": 0.0, "signIns": 0, "reads": 0}
SESSIONS: dict[str, str] = {}  # session -> account name
ODD: dict[str, str] = {}  # the ones that answer 401 now (`read=odd`)
NAMES: dict[str, str] = {}  # account id -> account name
TRENDS = [(-3, "DoubleDown"), (-2, "SingleDown"), (-1, "FortyFiveDown"), (1, "Flat"), (2, "FortyFiveUp"), (3, "SingleUp")]


def curve(t: float, other: bool) -> tuple[int, float]:
    phase = 2 * math.pi * (t / 60.0 + (90 if other else 0)) / 180.0
    return round(130 + 85 * math.sin(phase)), 85 * 2 * math.pi / 180.0 * math.cos(phase)


def readings(name: str, minutes: int, count: int) -> list[dict]:
    if STATE["share"] == "off":
        return []
    now = time.time()
    seen = (KEEP["stoppedAt"] if int(STATE["stopped"]) else now) - float(STATE["lag"])
    t, out = int(seen) - int(seen) % 300, []
    while t > now - minutes * 60 and len(out) < count:
        v, rate = curve(t, name.startswith("other"))
        fixed = STATE["other" if name.startswith("other") else "value"]
        if fixed != "curve":
            v, rate = int(fixed), 0
        arrow = next((n for limit, n in TRENDS if rate <= limit), "DoubleUp")
        for ms in ((640, 120) if int(STATE["twice"]) else (120,)):
            d = f"Date({t}{ms:03d})"
            out.append({"WT": d, "ST": d, "DT": f"Date({t}{ms:03d}+0000)", "Value": v, "Trend": arrow})
        t -= 300
    return out[:count]


def fault(code: str, message: str = "") -> tuple[int, str]:
    return 500, json.dumps({"Code": code, "Message": message, "SubCode": None, "TypeName": "FaultException"})


class Handler(BaseHTTPRequestHandler):
    server_version = "fake-dexcom-share"
    region = ""

    def log_message(self, fmt, *args):
        pass

    def answer(self, code: int, text: str, note: str = "", retry: int | None = None):
        raw = text.encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(raw)))
        if retry:
            self.send_header("Retry-After", str(retry))
        self.end_headers()
        self.wfile.write(raw)
        print(f"{time.strftime('%H:%M:%S')} {self.path.split('?')[0].rsplit('/', 1)[-1]} {note} "
              f"ua={self.headers.get('User-Agent')} -> {code} {text[:80]}", flush=True)

    def sign_in(self, body: dict, by_id: bool):
        KEEP["signIns"] += 1
        mode, now = STATE["login"], time.time()
        region = self.region
        name = NAMES.get(str(body.get("accountId")), "") if by_id else str(body.get("accountName") or "")
        note = f"region={region} name={name!r} sign-in {KEEP['signIns']}"
        if mode == "down":
            return self.answer(503, "", note)
        if mode == "retired":
            return self.answer(404, "", note)
        if mode == "ratelimit":
            return self.answer(429, "", note, 120)
        if mode == "locked" or now < KEEP["lockedUntil"]:
            KEEP["lockedUntil"] = now + float(STATE["lockmin"]) * 60
            return self.answer(*fault("SSO_AuthenticateMaxAttemptsExceeded"), note)
        if not name.strip() or not body.get("password"):
            return self.answer(*fault("InvalidArgument", "accountName" if not name.strip() else "password"), note)
        if name != name.strip() or mode == "refused" or body["password"] == "wrong" or region != STATE["region"] or \
                body.get("applicationId") != APPLICATIONS.get(region):
            KEEP["refused"] += 1
            if KEEP["refused"] >= int(STATE["lockafter"]):
                KEEP["refused"], KEEP["lockedUntil"] = 0, now + float(STATE["lockmin"]) * 60
            return self.answer(*fault("AccountPasswordInvalid", "Publisher account password failed"), note)
        KEEP["refused"] = 0
        if by_id:
            session = str(uuid.uuid4())
            SESSIONS[session] = name
            return self.answer(200, json.dumps(session), note)
        account = str(uuid.uuid5(uuid.NAMESPACE_URL, "fake-dexcom-share:" + name.lower()))
        NAMES[account] = name
        return self.answer(200, json.dumps({"accountId": account} if int(STATE["wrap"]) else account), note)

    def read(self, query: dict):
        KEEP["reads"] += 1
        mode = STATE["read"]
        try:
            minutes, count = int(query.get("minutes", ["0"])[0]), int(query.get("maxCount", ["0"])[0])
        except ValueError:
            minutes = count = 0
        note = f"minutes={minutes} maxCount={count}"
        if mode == "expired":
            SESSIONS.clear()
            STATE["read"] = "ok"
        if mode == "odd":
            ODD.update(SESSIONS)
            SESSIONS.clear()
            STATE["read"] = "ok"
        if query.get("sessionId", [""])[0] in ODD:
            return self.answer(401, "", note)
        if mode == "down":
            return self.answer(503, "", note)
        if mode == "retired":
            return self.answer(404, "", note)
        if mode == "ratelimit":
            return self.answer(429, "", note, 120)
        if mode == "empty":
            STATE["read"] = "ok"
            return self.answer(200, "", note)
        name = SESSIONS.get(query.get("sessionId", [""])[0])
        if name is None:
            return self.answer(*fault("SessionIdNotFound", "Session ID not found"), note)
        if not 1 <= minutes <= 1440 or not 1 <= count <= 288:
            return self.answer(*fault("InvalidArgument", "minutes 1 to 1440, maxCount 1 to 288"), note)
        out = readings(name, minutes, count)
        return self.answer(200, json.dumps(out), f"{note} {len(out)} readings")

    def do_POST(self):
        url = urlparse(self.path)
        first = url.path.split("/")[1]
        self.region = first if first in APPLICATIONS else STATE["region"]
        path = url.path[len(first) + 1:] if first in APPLICATIONS else url.path
        try:
            body = json.loads(self.rfile.read(int(self.headers.get("Content-Length") or 0)) or b"{}")
        except ValueError:
            body = {}
        call = path[len(SERVICES):] if path.startswith(SERVICES) else ""
        time.sleep(float(STATE["delay"]))
        if call == "General/AuthenticatePublisherAccount":
            return self.sign_in(body, False)
        if call == "General/LoginPublisherAccountById":
            return self.sign_in(body, True)
        if call == "Publisher/ReadPublisherLatestGlucoseValues":
            return self.read(parse_qs(url.query))
        return self.answer(404, "")

    def do_GET(self):
        url = urlparse(self.path)
        if url.path != "/_fake":
            return self.answer(405, "")
        for k, v in parse_qs(url.query).items():
            if k not in STATE:
                return self.answer(400, f"no such knob: {k}; {', '.join(STATE)}\n")
            if k == "stopped":
                KEEP["stoppedAt"] = time.time() if v[0] == "1" else None
            if k == "login" and v[0] == "ok":
                KEEP["refused"], KEEP["lockedUntil"] = 0, 0.0
            STATE[k] = v[0]
        locked = max(0, round(KEEP["lockedUntil"] - time.time()))
        return self.answer(200, json.dumps({**STATE, "signIns": KEEP["signIns"], "reads": KEEP["reads"],
                                            "refusedInARow": KEEP["refused"], "lockedFor_s": locked}, indent=1) + "\n")


def main():
    p = argparse.ArgumentParser(description="A fake Dexcom Share on this computer's loopback (synthetic data only)")
    p.add_argument("--port", type=int, default=8772)
    a = p.parse_args()
    print(f"fake Dexcom Share: http://127.0.0.1:{a.port}  (knobs: /_fake)", flush=True)
    ThreadingHTTPServer(("127.0.0.1", a.port), Handler).serve_forever()


if __name__ == "__main__":
    main()
