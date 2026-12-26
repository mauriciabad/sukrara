#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""A made-up Tidepool for the simulators and the tests: one account, synthetic data only, never the real one.

    python3 tools/tidepool-fake/fake.py [--port 8774]

Listens on this computer's loopback only and answers the calls of the upload (Android's TidepoolClient): sign in with
`alex@example.org` / `correct-horse-7`, the session and its renewal, upload records, their data (one for each origin id,
as its deduplicator keeps them) and notes. A password or a token is never logged nor shown.

`curl 'http://127.0.0.1:8774/_fake?key=value&…'` changes what it answers (`/_fake` alone shows what was sent to it):
  mode       ok | down (503) | ended (no session is taken any more; ok = the next sign-in works)
Python 3.9+ standard library.
"""
from __future__ import annotations

import argparse
import base64
import json
import uuid
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

EMAIL, PASSWORD, USER = "alex@example.org", "correct-horse-7", "u1"
STATE = {"mode": "ok"}
KEEP = {"requests": 0, "signins": 0}
TOKENS: set[str] = set()
RECORDS: dict[str, str] = {}  # upload record -> the device it is of
DATA: dict[tuple[str, str], dict] = {}  # (record, origin id) -> the datum
TIMES: dict[str, int] = {}  # record and origin id -> how often it came: a followed person's of the same minute is another one
NOTES: dict[str, str] = {}


class Handler(BaseHTTPRequestHandler):
    server_version = "fake-tidepool"

    def log_message(self, fmt, *args):
        pass

    def answer(self, code: int, value=None, token: str | None = None):
        raw = json.dumps({} if value is None else value).encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(raw)))
        if token:
            self.send_header("x-tidepool-session-token", token)
        self.end_headers()
        self.wfile.write(raw)
        print(f"{self.command} {self.path.split('?')[0]} -> {code}", flush=True)

    def signed_in(self) -> str:
        token = uuid.uuid4().hex
        TOKENS.add(token)
        return token

    def handle_call(self):
        KEEP["requests"] += 1
        path = urlparse(self.path).path
        body = self.rfile.read(int(self.headers.get("Content-Length") or 0))
        token = self.headers.get("X-Tidepool-Session-Token")
        if STATE["mode"] == "down":
            return self.answer(503)
        if path == "/auth/login" and self.command == "POST":
            basic = (self.headers.get("Authorization") or "").removeprefix("Basic ")
            if base64.b64decode(basic).decode() != f"{EMAIL}:{PASSWORD}":
                return self.answer(401)
            KEEP["signins"] += 1
            return self.answer(200, {"userid": USER}, self.signed_in())
        if STATE["mode"] == "ended" or token not in TOKENS:
            return self.answer(401)
        if path == "/auth/login":
            return self.answer(200, {"userid": USER}, self.signed_in())
        if path == "/auth/logout":
            TOKENS.discard(token)
            return self.answer(200)
        if path == f"/v1/users/{USER}/data_sets":
            if self.command == "GET":
                return self.answer(200, [{"uploadId": i, "deviceId": d} for i, d in RECORDS.items()])
            record = f"record-{len(RECORDS) + 1}"
            RECORDS[record] = json.loads(body)["deviceId"]
            return self.answer(201, {"data": {"uploadId": record}})
        if path.startswith("/v1/data_sets/") and path.endswith("/data"):
            record = path.split("/")[3]
            if record not in RECORDS:
                return self.answer(404)
            for d in json.loads(body):
                origin = d["origin"]["id"]
                if self.command == "DELETE":
                    DATA.pop((record, origin), None)
                else:
                    DATA[record, origin] = d
                    one = f"{record}/{origin}"
                    TIMES[one] = TIMES.get(one, 0) + 1
            return self.answer(200)
        if path == f"/message/send/{USER}":
            note = f"note-{len(NOTES) + 1}"
            NOTES[note] = json.loads(body)["message"]["messagetext"]
            return self.answer(201, {"id": note})
        if path.startswith("/message/"):
            note = path.rsplit("/", 1)[1]
            if note not in NOTES:
                return self.answer(404)
            if self.command == "DELETE":
                del NOTES[note]
            else:
                NOTES[note] = json.loads(body)["message"]["messagetext"]
            return self.answer(200)
        return self.answer(404)

    do_POST = do_PUT = do_DELETE = handle_call

    def do_GET(self):
        url = urlparse(self.path)
        if url.path != "/_fake":
            return self.handle_call()
        for k, v in parse_qs(url.query).items():
            if k not in STATE:
                return self.answer(400, f"no such knob: {k}; {', '.join(STATE)}")
            STATE[k] = v[0]
            if v[0] == "ended":
                TOKENS.clear()
        return self.answer(200, {
            **STATE, **KEEP, "records": sorted(RECORDS.values()), "notes": list(NOTES.values()), "times": TIMES,
            "data": [{"record": RECORDS[r], "origin": o, "type": d["type"], "time": d.get("time")}
                     for (r, o), d in DATA.items()]})


def main():
    p = argparse.ArgumentParser(description="A made-up Tidepool on this computer's loopback (synthetic data only)")
    p.add_argument("--port", type=int, default=8774)
    a = p.parse_args()
    print(f"made-up Tidepool: http://127.0.0.1:{a.port}  (knobs: /_fake)", flush=True)
    ThreadingHTTPServer(("127.0.0.1", a.port), Handler).serve_forever()


if __name__ == "__main__":
    main()
