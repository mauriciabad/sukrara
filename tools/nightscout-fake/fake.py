#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""A made-up Nightscout site for the simulators and the tests: synthetic data only, never a real site.

    python3 tools/nightscout-fake/fake.py [--port 8773]

Listens on this computer's loopback only and answers the calls Sukrara makes (API v1 entries, treatments, devicestatus,
profile/current; v2 the token exchange; what is uploaded to them) in Nightscout's shapes (contracts/sources/nightscout). Two sites:
http://127.0.0.1:8773 and http://127.0.0.1:8773/other, another person's. The glucose is the debug SYNTHETIC source's
curve (130 ± 85 mg/dL over 3 hours), a reading every 5 minutes; a closed loop on a Dana pump (AndroidAPS) with its
microboluses and basal, one meal in the last hours, and a sensor started 3 days ago.

Tokens: `sukrara-0123456789abcdef` reads and writes, `reader-0123456789abcdef` only reads; the API secret is
`made-up-secret`. Without one the site can be read as long as `open` is 1. Every request is logged, never a token.

Change what it answers while it runs, `curl 'http://127.0.0.1:8773/_fake?key=value&…'` (`/_fake` alone shows them, with
the requests counted and what was sent to it: `log` its treatments, `sent` how often each entry of glucose came):
  open       1 = anyone can read it (Nightscout's default); 0 = only with a token
  read       ok | refused (the token was taken away) | ratelimit | down | notfound (some other website)
  glucose    off = no readings at all; on (default)
  pump       off = no pump on the site; on (default)
  lag        seconds after a reading the site has it (default 20)
  stopped    1 = nothing new is uploaded from now on; 0 = it comes again, with what was missed
  value      a fixed mg/dL instead of the curve; `curve` = back
  delete     the `_id` of a treatment that someone deletes on the site
Python 3.9+ standard library.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import math
import time
import uuid
from datetime import datetime, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, unquote, urlparse

TOKENS = {"sukrara-0123456789abcdef": True, "reader-0123456789abcdef": False}  # -> may write
SECRET = hashlib.sha1(b"made-up-secret").hexdigest()
STATE = {"open": 1, "read": "ok", "glucose": "on", "pump": "on", "lag": 20, "stopped": 0, "value": "curve"}
KEEP = {"stoppedAt": None, "requests": 0}
JWTS: dict[str, bool] = {}
START = time.time()
DIRECTIONS = [(-3, "DoubleDown"), (-2, "SingleDown"), (-1, "FortyFiveDown"), (1, "Flat"), (2, "FortyFiveUp"),
              (3, "SingleUp")]


def iso(t: float) -> str:
    return datetime.fromtimestamp(t, timezone.utc).strftime("%Y-%m-%dT%H:%M:%S.") + f"{int(t * 1000) % 1000:03d}Z"


def epoch(text: str) -> float:
    return datetime.fromisoformat(text.replace("Z", "+00:00")).timestamp()


def curve(t: float, other: bool) -> tuple[int, float]:
    phase = 2 * math.pi * (t / 60.0 + (90 if other else 0)) / 180.0
    return round(130 + 85 * math.sin(phase)), 85 * 2 * math.pi / 180.0 * math.cos(phase)


def newest_uploaded() -> float:
    now = KEEP["stoppedAt"] if int(STATE["stopped"]) else time.time()
    return now - float(STATE["lag"])


def entries(other: bool, since: float, until: float, count: int) -> list[dict]:
    if STATE["glucose"] == "off":
        return []
    t, out = int(newest_uploaded()) // 300 * 300, []
    while t >= since and len(out) < count:
        if t < until:
            v, rate = curve(t, other)
            if STATE["value"] != "curve":
                v, rate = int(STATE["value"]), 0
            out.append({"_id": f"{t:024x}", "device": "xDrip-DexcomG6", "date": t * 1000, "dateString": iso(t),
                        "sgv": v, "direction": next((n for limit, n in DIRECTIONS if rate <= limit), "DoubleUp"),
                        "type": "sgv", "utcOffset": 0, "sysTime": iso(t)})
        t -= 300
    return out


def uploaded(other: bool, since: float, until: float) -> list[dict]:
    """What was sent to it, one for each identifier as Nightscout keeps them."""
    return [d for d in SENT[other].values() if since <= d["date"] / 1000 <= until]


def doc(kind: str, t: float, **more) -> dict:
    made = str(uuid.uuid5(uuid.NAMESPACE_URL, f"fake-nightscout:{kind}:{int(t)}"))
    return {"_id": made.replace("-", "")[:24], "identifier": made, "eventType": kind, "created_at": iso(t),
            "enteredBy": "openaps://AndroidAPS", "app": "AAPS", **more}


def the_loop(since: float, until: float) -> list[dict]:
    """A temporary basal every 30 minutes and a microbolus every 20: always the same for the same time."""
    out, t = [], int(since) // 600 * 600
    while t <= until:
        n = t // 600
        if n % 3 == 0:
            rate = [0.0, 0.6, 1.4, 1.0][n // 3 % 4]
            out.append(doc("Temp Basal", t, rate=rate, absolute=rate, duration=30, durationInMilliseconds=1_800_000,
                           type="NORMAL"))
        if n % 2 == 0:
            out.append(doc("Correction Bolus", t + 60, insulin=[0.1, 0.3, 0.2][n // 2 % 3], type="SMB", isSMB=True))
        t += 600
    return [d for d in out if since <= epoch(d["created_at"]) <= until]


# what people logged, per site
SENT: dict[bool, dict[str, dict]] = {False: {}, True: {}}
BATTERY: dict[bool, list[dict]] = {False: [], True: []}
LOGGED: dict[bool, list[dict]] = {
    other: [
        doc("Meal Bolus", START - (5400 if other else 4200), insulin=3.0 if other else 4.5, carbs=30 if other else 45,
            type="NORMAL"),
        doc("Sensor Start", START - 3 * 86400, notes="Dexcom G6"),
        doc("Site Change", START - 1.5 * 86400),
    ] for other in (False, True)
}


def status(other: bool) -> list[dict]:
    if STATE["pump"] == "off":
        return []
    t = newest_uploaded()
    units = round(1.4 + 0.8 * math.sin(t / 1800), 2)
    return [{"_id": f"{int(t) // 60:024x}", "created_at": iso(t), "device": "openaps://Google Pixel 8", "app": "AAPS",
             "date": int(t * 1000), "uploaderBattery": 74, "isCharging": False,
             "pump": {"clock": iso(t), "reservoir": 88 if other else 121, "battery": {"percent": 75},
                      "status": {"status": "Closed Loop", "timestamp": iso(t)},
                      "extended": {"Version": "4.0.1", "ActiveProfile": "Default", "BaseBasalRate": 0.8}},
             "openaps": {"iob": {"iob": units, "basaliob": round(units / 5, 2), "activity": 0.01, "time": iso(t)}},
             "configuration": {"pump": "DanaI", "version": "4.0.1"}}]


PROFILE = {"_id": "p", "defaultProfile": "Default", "startDate": iso(START - 90 * 86400), "store": {"Default": {
    "dia": 5, "timezone": "UTC", "units": "mg/dl", "basal": [{"time": "00:00", "timeAsSeconds": 0, "value": 0.8}],
    "target_low": [{"time": "00:00", "timeAsSeconds": 0, "value": 100}],
    "target_high": [{"time": "00:00", "timeAsSeconds": 0, "value": 110}],
    "carbratio": [{"time": "00:00", "timeAsSeconds": 0, "value": 10}],
    "sens": [{"time": "00:00", "timeAsSeconds": 0, "value": 45}]}}}


class Handler(BaseHTTPRequestHandler):
    server_version = "fake-nightscout"
    other = False

    def log_message(self, fmt, *args):
        pass

    def answer(self, code: int, value, retry: int | None = None):
        raw = (value if isinstance(value, str) else json.dumps(value)).encode()
        self.send_response(code)
        self.send_header("Content-Type", "text/html" if isinstance(value, str) else "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(raw)))
        if retry:
            self.send_header("Retry-After", str(retry))
        self.end_headers()
        self.wfile.write(raw)
        path = self.path.split("?")[0]
        path = "/api/v2/authorization/request/…" if "/authorization/" in path else path
        print(f"{time.strftime('%H:%M:%S')} {self.command} {path} -> {code} {len(raw)} bytes", flush=True)

    def may_write(self) -> bool | None:
        """None = it may not even read."""
        bearer = (self.headers.get("Authorization") or "").removeprefix("Bearer ")
        if bearer:
            return JWTS.get(bearer)
        if secret := self.headers.get("api-secret"):
            return True if secret.lower() == SECRET else None
        return False if int(STATE["open"]) else None

    def refused(self):
        return self.answer(401, {"status": 401, "message": "Unauthorized", "description": "Invalid/Missing"})

    def handle_call(self):
        KEEP["requests"] += 1
        url = urlparse(self.path)
        path = url.path
        self.other = path.startswith("/other/")
        path = path[len("/other"):] if self.other else path
        body = self.rfile.read(int(self.headers.get("Content-Length") or 0))
        mode = STATE["read"]
        if mode == "down":
            return self.answer(503, "")
        if mode == "notfound" or not path.startswith("/api/"):
            return self.answer(404, "<html>Not here</html>")
        if mode == "ratelimit":
            return self.answer(429, "", 120)
        exchange = "/api/v2/authorization/request/"
        if path.startswith(exchange):
            token = unquote(path[len(exchange):])
            if mode == "refused" or token not in TOKENS:
                return self.refused()
            jwt = uuid.uuid4().hex
            JWTS[jwt] = TOKENS[token]
            return self.answer(200, {"token": jwt, "sub": token.rsplit("-", 1)[0], "iat": int(time.time()),
                                     "exp": int(time.time()) + 28800})
        write = None if mode == "refused" else self.may_write()
        if write is None or (self.command != "GET" and not write):
            return self.refused()
        query = {k: v[0] for k, v in parse_qs(url.query).items()}
        count = int(query.get("count", "10"))
        if self.command == "POST" and path.rstrip("/") == "/api/v1/treatments":
            sent = json.loads(body)
            sent = sent if isinstance(sent, list) else [sent]
            for d in sent:
                d.setdefault("_id", uuid.uuid4().hex[:24])
                d["created_at"] = iso(epoch(d["created_at"]))
            known = {d.get("identifier") for d in sent} - {None}
            LOGGED[self.other] = [d for d in LOGGED[self.other] if d.get("identifier") not in known] + sent
            return self.answer(200, sent)
        if self.command == "POST" and path.rstrip("/") == "/api/v1/entries":
            for d in json.loads(body):
                times = SENT[self.other].get(d["identifier"], {}).get("times", 0)
                SENT[self.other][d["identifier"]] = {**d, "times": times + 1}
            return self.answer(200, [])
        if self.command == "POST" and path.rstrip("/") == "/api/v1/devicestatus":
            BATTERY[self.other] += json.loads(body)
            return self.answer(200, [])
        if self.command == "DELETE" and path.startswith("/api/v1/treatments/"):
            return self.answer(200, {"n": forget(path.rsplit("/", 1)[1]), "ok": 1})
        if self.command != "GET":
            return self.answer(405, "")
        if path == "/api/v1/entries/sgv.json":
            since = float(query.get("find[date][$gte]", "0")) / 1000
            until = float(query.get("find[date][$lt]", query.get("find[date][$lte]", "inf"))) / 1000
            mine = [{k: v for k, v in d.items() if k != "times"} for d in uploaded(self.other, since, until)]
            made = entries(self.other, max(since, time.time() - 14 * 86400), until, count)
            return self.answer(200, sorted(made + mine, key=lambda d: d["date"], reverse=True)[:count])
        if path == "/api/v1/treatments.json":
            now = time.time()
            # as Nightscout: four days back when the question has no time
            since = epoch(query["find[created_at][$gte]"]) if "find[created_at][$gte]" in query else now - 4 * 86400
            docs = list(LOGGED[self.other])
            if STATE["pump"] != "off":
                docs += the_loop(max(since, now - 2 * 86400), newest_uploaded())
            until = epoch(query["find[created_at][$lte]"]) if "find[created_at][$lte]" in query else math.inf
            docs = [d for d in docs if since <= epoch(d["created_at"]) <= until]
            for key in ("eventType", "identifier"):
                if f"find[{key}]" in query:
                    docs = [d for d in docs if d.get(key) == query[f"find[{key}]"]]
            return self.answer(200, sorted(docs, key=lambda d: d["created_at"], reverse=True)[:count])
        if path == "/api/v1/status.json":
            return self.answer(200, {"status": "ok", "name": "nightscout", "version": "15.0.3"})
        if path == "/api/v1/devicestatus.json":
            since = epoch(query.get("find[created_at][$gte]", iso(0)))
            return self.answer(200, [d for d in status(self.other) if epoch(d["created_at"]) >= since][:count])
        if path in ("/api/v1/profile/current", "/api/v1/profile/current.json"):
            return self.answer(200, PROFILE if STATE["pump"] != "off" else {})
        return self.answer(404, "")

    do_POST = do_DELETE = handle_call

    def do_GET(self):
        url = urlparse(self.path)
        if url.path != "/_fake":
            return self.handle_call()
        for k, v in parse_qs(url.query).items():
            if k == "delete":
                forget(v[0])
                continue
            if k not in STATE:
                return self.answer(400, f"no such knob: {k}; {', '.join(STATE)}, delete\n")
            if k == "stopped":
                KEEP["stoppedAt"] = time.time() if v[0] == "1" else None
            STATE[k] = v[0]
        return self.answer(200, {**STATE, "requests": KEEP["requests"], "log": LOGGED[False], "otherLog": LOGGED[True],
                                 "sent": {str(d["date"]): d["times"] for d in SENT[False].values()},
                                 "devices": sorted({d["device"] for d in SENT[False].values()}),
                                 "battery": [d["uploader"]["battery"] for d in BATTERY[False]]})


def forget(document: str) -> int:
    n = sum(len(x) for x in LOGGED.values())
    for other in LOGGED:
        LOGGED[other] = [d for d in LOGGED[other] if d["_id"] != document]
    return n - sum(len(x) for x in LOGGED.values())


def main():
    p = argparse.ArgumentParser(description="A made-up Nightscout site on this computer's loopback (synthetic data only)")
    p.add_argument("--port", type=int, default=8773)
    a = p.parse_args()
    print(f"made-up Nightscout: http://127.0.0.1:{a.port}  (knobs: /_fake)", flush=True)
    ThreadingHTTPServer(("127.0.0.1", a.port), Handler).serve_forever()


if __name__ == "__main__":
    main()
