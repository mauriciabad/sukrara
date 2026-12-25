#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""Many made-up Nightscout sites at once, by their names, for Sukrara for Windows' test build (one site, for the simulators: fake.py):
synthetic data only, never a real site.

    python3 tools/nightscout-fake/sites.py [--port 8773]
    logic … --nightscout http://127.0.0.1:8773

Listens on this computer's loopback only. The logic asks every site here, whatever `https://` address was typed, and says which one in
`Host`: each name is a site of its own, in Nightscout's shapes (contracts/sources/nightscout, API v1). By its name:
  other…     another person's glucose; every other name has the debug SYNTHETIC source's curve (130 ± 85 mg/dL over 3 hours)
  loop…      a loop uploads its pump there
  empty…     no glucose at all
Any token of Nightscout's form (`name-0123456789abcdef`) counts, but for those that begin with `wrong`, and any API secret but `wrong`
itself (a site gets only its fingerprint); a token that begins with `readable` can only read. A reading every 5 minutes. Every request is logged (time, site, what it asked, the answer), never
a token.

Change what a site does while it runs, `curl 'http://127.0.0.1:8773/_fake?site=<name>&key=value&…'` (without `site`: all of them;
`/_fake` alone shows them, with their treatments):
  state      ok | down (503) | ratelimit (429) | refused (no token counts any more) | page (another app's page at that address)
  delay      seconds each answer takes
  stopped    1 = nothing new is uploaded from now on; 0 = it comes again, with what was missed
  value      a fixed mg/dL instead of the curve; `curve` = back
  days       how many days of readings it has (default 3)
  iob        units of active insulin of its loop; `none` = no pump
  carbs, insulin   another app logs so much there, now
  delete     the entry with this `_id` or `identifier` is deleted there
  same       the name of another site: from now on both are one, as a site that moved
Python 3.9+ standard library.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import math
import threading
import time
import uuid
from datetime import datetime, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, unquote, urlparse

TOKENS = "/api/v2/authorization/request/"
KNOBS = ("state", "delay", "stopped", "value", "days", "iob")
SITES: dict[str, dict] = {}
LOCK = threading.Lock()


def iso(t: float) -> str:
    return datetime.fromtimestamp(t, timezone.utc).strftime("%Y-%m-%dT%H:%M:%S.000Z")


def site(name: str) -> dict:
    return SITES.setdefault(name, {
        "state": "ok", "delay": 0, "stopped": 0, "value": "curve", "days": 0 if name.startswith("empty") else 3,
        "iob": 2.5 if name.startswith("loop") else "none", "stoppedAt": None, "other": name.startswith("other"), "treatments": []})


def entries(s: dict, since: float, until: float, count: int) -> list[dict]:
    now = time.time()
    last = min(until, s["stoppedAt"] if int(s["stopped"]) else now)
    t, out = int(last) - int(last) % 300, []
    while t >= max(since, now - float(s["days"]) * 86400) and len(out) < count:
        phase = 2 * math.pi * (t / 60 + (90 if s["other"] else 0)) / 180
        v = round(130 + 85 * math.sin(phase)) if s["value"] == "curve" else int(s["value"])
        if t < until:
            out.append({"_id": f"{t:08x}{0:016x}", "type": "sgv", "sgv": v, "date": t * 1000, "dateString": iso(t), "device": "xDrip"})
        t -= 300
    return out


def loop(s: dict) -> list[dict]:
    if s["iob"] == "none":
        return []
    now, units = iso(time.time()), float(s["iob"])
    return [{"_id": f"{int(time.time()):08x}{1:016x}", "device": "Trio", "created_at": now,
             "openaps": {"iob": {"iob": units, "activity": 0.01, "basaliob": 0.1, "bolusiob": units, "time": now}, "version": "1.0.2",
                         "dosingMode": "open"},
             "pump": {"clock": now, "status": {"status": "normal", "bolusing": False, "suspended": False, "timestamp": now}}}]


def log_there(s: dict, field: str, amount: float):
    s["treatments"].append({
        "_id": uuid.uuid4().hex[:24], "eventType": "Carb Correction" if field == "carbs" else "Correction Bolus", field: amount,
        "enteredBy": "xDrip", "created_at": iso(time.time())})


def change(name: str, asked: dict):
    s = site(name)
    for key, value in asked.items():
        if key in KNOBS:
            if key == "stopped" and int(value) and not int(s["stopped"]):
                s["stoppedAt"] = time.time()
            s[key] = value
        elif key in ("carbs", "insulin"):
            log_there(s, key, float(value))
        elif key == "delete":
            s["treatments"][:] = [d for d in s["treatments"] if value not in (d["_id"], d.get("identifier"))]
        elif key == "same":
            SITES[name] = site(value)


class Handler(BaseHTTPRequestHandler):
    server_version = "fake-nightscout"

    def log_message(self, fmt, *args):
        pass

    def answer(self, code: int, body, note: str = ""):
        text = body if isinstance(body, str) else json.dumps(body)
        raw = text.encode()
        self.send_response(code)
        self.send_header("Content-Type", "text/html" if text.startswith("<") else "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(raw)))
        if code == 429:
            self.send_header("Retry-After", "60")
        self.end_headers()
        self.wfile.write(raw)
        path = TOKENS + "***" if self.path.startswith(TOKENS) else unquote(self.path)
        print(f"{time.strftime('%H:%M:%S')} {self.headers.get('Host')} {self.command} {path[:140]} {note} -> {code} {len(raw)} B", flush=True)

    def may(self) -> str:
        """What its token lets it do: `write`, `read` or nothing."""
        bearer, secret = self.headers.get("Authorization") or "", self.headers.get("api-secret")
        if bearer.startswith("Bearer "):
            return "read" if bearer[7:].startswith("readable") else "write"
        return "write" if secret and secret != hashlib.sha1(b"wrong").hexdigest() else ""

    def ask(self):
        url = urlparse(self.path)
        q = {k: v[0] for k, v in parse_qs(url.query).items()}
        length = int(self.headers.get("Content-Length") or 0)
        sent = json.loads(self.rfile.read(length)) if length else None
        if url.path == "/_fake":
            with LOCK:
                name = q.pop("site", None)
                for n in [name] if name else list(SITES):
                    change(n, q)
                return self.answer(200, SITES)
        with LOCK:
            s = site(str(self.headers.get("Host")))
        time.sleep(float(s["delay"]))
        if s["state"] in ("down", "ratelimit"):
            return self.answer(503 if s["state"] == "down" else 429, "")
        if s["state"] == "page":
            return self.answer(200, "<html>Another app</html>")
        if url.path.startswith(TOKENS):
            token = unquote(url.path[len(TOKENS):])
            if s["state"] == "refused" or token.startswith("wrong") or "-" not in token:
                return self.answer(401, {"status": 401})
            return self.answer(200, {"token": token.rsplit("-", 1)[0], "exp": int(time.time()) + 3600})
        may = "" if s["state"] == "refused" else self.may()
        if not may or self.command != "GET" and may != "write":
            return self.answer(401, {"status": 401, "message": "Unauthorized"})
        with LOCK:
            return self.api(url.path, q, sent, s)

    def api(self, path: str, q: dict, sent, s: dict):
        count = int(q.get("count", 10))
        if path == "/api/v1/entries/sgv.json":
            since = float(q.get("find[date][$gte]", (time.time() - 2 * 86400) * 1000)) / 1000
            until = float(q.get("find[date][$lt]", (time.time() + 1) * 1000)) / 1000
            return self.answer(200, entries(s, since, until, count))
        if path == "/api/v1/devicestatus.json":
            return self.answer(200, loop(s))
        if path == "/api/v1/status.json":
            return self.answer(200, {"status": "ok", "name": "nightscout", "version": "15.0.0"})
        there = s["treatments"]
        if path == "/api/v1/treatments.json" and self.command == "GET":
            # a question without a date gets the last four days, as a real site's
            since = q.get("find[created_at][$gte]", iso(time.time() - 4 * 86400))
            found = [d for d in there if d["created_at"] >= since and
                     all(q.get(f"find[{k}]") in (None, d.get(k)) for k in ("identifier", "eventType"))]
            return self.answer(200, sorted(found, key=lambda d: d["created_at"], reverse=True)[:count])
        if path in ("/api/v1/treatments", "/api/v1/treatments.json") and self.command == "POST":
            for d in sent if isinstance(sent, list) else [sent]:
                had = next((x for x in there if d.get("identifier") and x.get("identifier") == d["identifier"]), None)
                if had:
                    there.remove(had)
                there.append({**d, "_id": had["_id"] if had else uuid.uuid4().hex[:24]})
            return self.answer(200, sent, "logged here")
        if path.startswith("/api/v1/treatments/") and self.command == "DELETE":
            there[:] = [d for d in there if d["_id"] != unquote(path.rsplit("/", 1)[-1])]
            return self.answer(200, {}, "deleted here")
        return self.answer(404, {"status": 404})

    do_GET = do_POST = do_DELETE = ask


def main():
    p = argparse.ArgumentParser(description="Fake Nightscout sites on this computer")
    p.add_argument("--port", type=int, default=8773)
    port = p.parse_args().port
    print(f"fake Nightscout on http://127.0.0.1:{port} (every name is a site)", flush=True)
    ThreadingHTTPServer(("127.0.0.1", port), Handler).serve_forever()


if __name__ == "__main__":
    main()
