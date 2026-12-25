#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""A fake Medtrum EasyView for the emulator, the Mac and the Windows logic: synthetic data only, never a real account, never
Medtrum's servers.

    python3 tools/easyview-fake/fake.py [--port 8768]
    logic\\bin\\java -jar lib\\logic.jar --easyview http://127.0.0.1:8768        # Sukrara for Windows' logic (its test build)
    adb -s emulator-5554 reverse tcp:8768 tcp:8768                            # Android's debug build
    adb -s emulator-5554 shell am broadcast -n app.mauri.sukrara/.debug.DebugReceiver \\
        -a app.mauri.sukrara.debug.MEDTRUM --es server http://127.0.0.1:8768

Listens on this computer's loopback only and answers EasyView's two calls (the follower login, the monitor list) in its shapes
(contracts/sources/medtrum: the people and the pump's answer are monitor.json's, its times moved to now): any email signs in with
any password but `wrong`. Lucía has 0.5 units of active insulin, Marc 1.25; Anna has no pump. Every request is logged (time, call,
the answer), never the email or the password.

Change what it answers while it runs, `curl 'http://127.0.0.1:8768/_fake?key=value&…'` (`/_fake` alone shows them, with the calls
counted):
  people     one (Anna and Lucía; default) | several (Marc too) | nopump (Lucía shares, without a pump) | anna (nobody with a
             pump) | none
  login      ok | refused (every password) | ratelimit | down | page (a page, not EasyView's answer) | nocookie
  status     ok | expired (once: every session so far ends) | ratelimit | down
  silent     1 = it hangs up without an answer, to every call; 0 (default)
  slow       seconds before each answer (default 0)
  code       the pump's status code (pump.json: 32 delivering, 64 suspended for a low, 69 a pause, 96 blocked…; default 32)
  iob        Lucía's active insulin instead of 0.5
  stopped    1 = the pump says nothing new from now on; 0 = it does again
Python 3.9+ standard library.
"""
from __future__ import annotations

import argparse
import copy
import json
import os
import time
import uuid
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

CONTRACT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "contracts", "sources", "medtrum", "monitor.json")
STATE = {"people": "one", "login": "ok", "status": "ok", "silent": 0, "slow": 0, "code": 32, "iob": 0.5, "stopped": 0}
KEEP = {"stoppedAt": None, "signIns": 0, "asked": 0}
SESSIONS: set[str] = set()


def someone(uid: int) -> dict:
    with open(CONTRACT, encoding="utf-8") as f:
        cases = json.load(f)["cases"]
    return next(copy.deepcopy(p) for c in cases for p in c["body"]["monitorlist"] if p.get("uid") == uid and "real_name" in p)


ANNA, LUCIA, MARC = 70001, 70002, 70003
SHOWN = {"one": [ANNA, LUCIA], "several": [ANNA, LUCIA, MARC], "nopump": [LUCIA], "anna": [ANNA], "none": []}


def monitor() -> dict:
    now = int(KEEP["stoppedAt"] if int(STATE["stopped"]) else time.time())
    people = [someone(uid) for uid in SHOWN[STATE["people"]]]
    for p in people:
        p["sensor_status"]["updateTime"] = now
        pump = p.get("pump_status")
        if pump is None:
            continue
        if STATE["people"] == "nopump":
            del p["pump_status"]
            continue
        pump["updateTime"] = now
        pump["status"] = pump["state"] = int(STATE["code"])
        if p["uid"] == LUCIA:
            pump["iob"] = float(STATE["iob"])
    return {"monitorlist": people, "res": "OK"}


class Handler(BaseHTTPRequestHandler):
    server_version = "fake-easyview"

    def log_message(self, fmt, *args):
        pass

    def answer(self, code: int, body, note: str, headers: dict[str, str] | None = None):
        raw = (body if isinstance(body, str) else json.dumps(body, ensure_ascii=False)).encode()
        self.send_response(code)
        self.send_header("Content-Type", "text/html" if isinstance(body, str) else "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(raw)))
        for k, v in (headers or {}).items():
            self.send_header(k, v)
        self.end_headers()
        self.wfile.write(raw)
        print(f"{time.strftime('%H:%M:%S')} {note} tag={self.headers.get('AppTag')} -> {code}", flush=True)

    def silent(self, note: str) -> bool:
        time.sleep(float(STATE["slow"]))
        if not int(STATE["silent"]):
            return False
        self.close_connection = True
        print(f"{time.strftime('%H:%M:%S')} {note} -> no answer", flush=True)
        return True

    def do_POST(self):
        form = parse_qs(self.rfile.read(int(self.headers.get("Content-Length") or 0)).decode(), keep_blank_values=True)
        if urlparse(self.path).path != "/mobile/ajax/login":
            return self.answer(404, {}, "POST ?")
        KEEP["signIns"] += 1
        note = f"sign-in {KEEP['signIns']}"
        if self.silent(note):
            return None
        mode = STATE["login"]
        if mode == "down":
            return self.answer(502, "", note)
        if mode == "ratelimit":
            return self.answer(429, "", note, {"Retry-After": "900"})
        if mode == "page":
            return self.answer(200, "<html><body>Maintenance</body></html>", note)
        password = form.get("password", [""])[0]
        if mode == "refused" or password in ("", "wrong") or not form.get("user_name", [""])[0] or form.get("apptype") != ["Follow"]:
            return self.answer(200, {"res": "ERR", "msg": "made-up message"}, note + " refused")
        session = uuid.uuid4().hex
        SESSIONS.add(session)
        cookie = {} if mode == "nocookie" else {"Set-Cookie": f"session={session}; Path=/; HttpOnly"}
        return self.answer(200, {"app_sid": "made-up", "device_option": "cgms,pump", "res": "OK", "uid": 80001, "usertype": "M"}, note, cookie)

    def do_GET(self):
        url = urlparse(self.path)
        if url.path == "/_fake":
            return self.change(parse_qs(url.query))
        if url.path != "/mobile/ajax/monitor":
            return self.answer(404, {}, "GET ?")
        KEEP["asked"] += 1
        note = f"monitor {KEEP['asked']}"
        if self.silent(note):
            return None
        mode = STATE["status"]
        if mode == "down":
            return self.answer(502, "", note)
        if mode == "ratelimit":
            return self.answer(429, "", note, {"Retry-After": "900"})
        if mode == "expired":
            STATE["status"] = "ok"
            SESSIONS.clear()
        cookies = dict(c.strip().split("=", 1) for c in (self.headers.get("Cookie") or "").split(";") if "=" in c)
        if cookies.get("session") not in SESSIONS:
            return self.answer(200, {"res": "ERR"}, note + " no session")
        return self.answer(200, monitor(), note)

    def change(self, query: dict):
        for key, values in query.items():
            if key not in STATE or key == "people" and values[0] not in SHOWN:
                return self.answer(400, {"error": f"no {key}={values[0]}"}, "_fake")
            if key == "stopped" and int(values[0]) and not int(STATE["stopped"]):
                KEEP["stoppedAt"] = time.time()
            STATE[key] = values[0]
        return self.answer(200, {**STATE, **KEEP}, "_fake")


def main():
    parser = argparse.ArgumentParser(description="A fake Medtrum EasyView on this computer's loopback")
    parser.add_argument("--port", type=int, default=8768)
    port = parser.parse_args().port
    print(f"fake EasyView on http://127.0.0.1:{port}", flush=True)
    try:
        ThreadingHTTPServer(("127.0.0.1", port), Handler).serve_forever()
    except KeyboardInterrupt:
        pass


if __name__ == "__main__":
    main()
