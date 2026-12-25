#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""Made-up phones with Juggluco's web server, for *Juggluco on this network*: synthetic data only, never a real phone.

    python3 tools/juggluco-fake/fake.py [--port 8768]

Listens on this computer's loopback only, a port each:
  ana     --port      her second sensor, 9 days old; 40 days of history
  leo     --port + 1  another person's: another sensor, other values
  other   --port + 2  something that isn't Juggluco

Sukrara's logic for Windows, in its test build, sees them at addresses of a made-up home network (docs/67 "Juggluco on this network";
a phone's real address can't be this computer's), which is what to choose or type in the app:

    --juggluco 192.168.1.23=http://127.0.0.1:8768,192.168.1.77=http://127.0.0.1:8769,192.168.1.50=http://127.0.0.1:8770

It answers what Sukrara asks as Juggluco does (watchserver.cpp, exports.cpp): /api/v1/status.json, /api/v1/entries.json (count,
interval, find[date][$gte] and [$lt]; newest first, one sensor after the other), /sgv.json?count=1&sensor=Y, /x/stream (every value
of every sensor) and /x/live (Server-Sent Events). A reading a minute. Every request is logged: time, phone, path, whether it had a
secret, the answer.

Change a phone while it runs, `curl 'http://127.0.0.1:8768/_fake?key=value&…'` on its own port (`/_fake` alone shows it):
  secret    its API secret (401 without it); empty = none (at first)
  silent    1 = closes every connection without a word, the open ones too: the phone has gone; 0 = back
  stopped   1 = no new reading from now on, and it goes on answering; 0 = they come again
  empty     1 = no reading at all: a sensor that has only just been set up
  next      a second sensor beside the one it has, on since so many minutes (180: it has read for two hours); 0 = off again
  new       a new sensor in the place of the last one, on since so many minutes
  mgdl      every new reading from now on (60: a low); empty = its curve again
  names     0 = its history doesn't name the sensors (an older server)
  swap      1 = the two persons' phones change addresses: whoever has hers now is Leo
Python 3.9+ standard library.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import math
import sys
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, unquote, urlparse

DAY = 86_400


def now() -> int:
    return int(time.time())


class Sensor:
    def __init__(self, name: str, start: int, second: int, shift: int):
        self.name, self.start, self.second, self.shift = name, start, second, shift
        self.end: int | None = None


class Phone:
    """One phone: its sensors, oldest first, and what `/_fake` made of it."""

    def __init__(self, name: str, middle: int):
        self.name, self.middle = name, middle
        t = now()
        first = Sensor(f"{name.upper()}00MADE1", t - 40 * DAY, 5, 0)
        first.end = t - 9 * DAY
        self.sensors = [first, Sensor(f"{name.upper()}00MADE2", t - 9 * DAY, 5, 0)]
        self.secret, self.silent, self.empty, self.names = "", 0, 0, 1
        self.until: int | None = None
        self.fixed: list[tuple[int, int | None]] = []  # (from when on, the value; None = the curve)

    def value(self, s: Sensor, t: int) -> int:
        for since, mgdl in reversed(self.fixed):
            if t >= since:
                if mgdl is not None:
                    return mgdl
                break
        return round(self.middle + s.shift + 45 * math.sin(2 * math.pi * t / 60 / 180))

    def taken(self, s: Sensor, before: int, to: int):
        """The times it read at before [before], newest first, back to [to]."""
        last = min(now(), before - 1, *[x for x in (self.until, s.end) if x is not None])
        first = -(-(s.start + 3600) // 60) * 60 + s.second
        t = first + (last - first) // 60 * 60
        while t >= first and t >= to:
            yield t
            t -= 60

    def latest(self) -> tuple[int, int] | None:
        """The sensor that read last, and when."""
        if self.empty:
            return None
        times = [(next(self.taken(s, now() + 1, 0), None), i) for i, s in enumerate(self.sensors)]
        times = [(t, i) for t, i in times if t is not None]
        return max(times)[::-1] if times else None

    def entries(self, count: int, every: int, since: int, before: int, status: bool = False) -> list[dict]:
        out: list[dict] = []
        latest = self.latest()
        if latest is None:
            return out
        nxt = before
        for i in range(latest[0], -1, -1):
            s = self.sensors[i]
            for t in self.taken(s, nxt, since):
                if out and nxt - t < every:
                    continue
                if len(out) >= count:
                    return out
                e = {"_id": f"{s.name}#{(t - s.start) // 60}", "device": "Juggluco", "date": t * 1000,
                     "dateString": time.strftime("%Y-%m-%dT%H:%M:%S.000Z", time.gmtime(t)), "sgv": self.value(s, t),
                     "delta": round((self.value(s, t) - self.value(s, t - 300)), 3), "direction": "Flat", "noise": 1, "type": "sgv"}
                if not self.names:
                    del e["_id"]
                if status and not out:
                    on = now() - s.start
                    e["sensor_status"] = time.strftime("%d-%m-%y %H:%M", time.localtime(s.start)) + f" ({on // DAY}d {on % DAY // 3600}h)"
                out.append(e)
                nxt = t
        return out

    def stream(self, since: int, to: int) -> str:
        rows = [] if self.empty else [(t, s) for s in self.sensors for t in self.taken(s, to + 1, since)]
        rows.sort(key=lambda r: r[0])
        head = "Sensorid\tnr\tUnixTime\tYYYY-mm-ddTHH:MM:SS\tTZ\tMin\tmg/dL\tRate\tChangeLabel\n"
        return head + "".join(
            f"{s.name}\t1\t{t}\t{time.strftime('%Y-%m-%dT%H:%M:%S', time.localtime(t))}\t0\t{(t - s.start) // 60}\t{self.value(s, t)}"
            f"\t+0.00\tStable\n" for t, s in rows)

    def set(self, key: str, value: str) -> None:
        t = now()
        if key == "secret":
            self.secret = value
        elif key in ("silent", "empty", "names"):
            setattr(self, key, int(value))
        elif key == "stopped":
            self.until = t if int(value) else None
        elif key == "mgdl":
            self.fixed.append((t, int(value) if value else None))
        elif key == "next":
            if int(value):
                self.sensors.append(Sensor(f"{self.name.upper()}00MADE{len(self.sensors) + 1}", t - int(value) * 60, 35, 25))
            elif len(self.sensors) > 2:
                self.sensors.pop()
        elif key == "new":
            start = t - int(value) * 60
            self.sensors[-1].end = start
            self.sensors.append(Sensor(f"{self.name.upper()}00MADE{len(self.sensors) + 1}", start, 5, 0))
        else:
            raise ValueError(key)

    def shown(self) -> dict:
        latest = self.latest()
        return {"phone": self.name, "sensors": [s.name for s in self.sensors], "last": latest and latest[1], "secret": self.secret,
                "silent": self.silent, "empty": self.empty, "names": self.names, "stopped": int(self.until is not None)}


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    server: "Place"

    def log_message(self, *_):
        pass

    def say(self, body, code: int = 200, kind: str = "application/json") -> None:
        raw = (body if isinstance(body, str) else json.dumps(body)).encode()
        self.send_response(code)
        self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(raw)))
        self.end_headers()
        self.wfile.write(raw)
        self.told(code)

    def told(self, code) -> None:
        phone = self.server.phone
        secret = "secret" if self.headers.get("api-secret") else "-"
        print(f"{time.strftime('%H:%M:%S')} {phone.name if phone else 'other'} {unquote(self.path)} {secret} -> {code}", flush=True)

    def do_GET(self) -> None:
        u = urlparse(self.path)
        query = parse_qs(u.query, keep_blank_values=True)
        phone = self.server.phone
        if u.path == "/_fake" and phone:
            return self.change(phone, query)
        if phone is None:
            return self.say("a printer", kind="text/plain")
        if phone.silent:
            self.close_connection = True
            return self.told("closed")
        if phone.secret and self.headers.get("api-secret") != hashlib.sha1(phone.secret.encode()).hexdigest():
            return self.say("", 401)

        def number(name: str, other: int) -> int:
            return int(query[name][0]) if name in query else other

        if u.path == "/api/v1/status.json":
            return self.say({"status": "ok", "name": "juggluco", "version": "12.0.5", "apiEnabled": True})
        if u.path == "/api/v1/entries.json":
            before = number("find[date][$lt]", (now() + 1) * 1000) // 1000
            return self.say(phone.entries(number("count", 10), number("interval", 270), number("find[date][$gte]", 0) // 1000, before))
        if u.path == "/sgv.json":
            return self.say(phone.entries(1, 0, 0, now() + 1, status=True))
        if u.path == "/x/stream":
            return self.say(phone.stream(number("starttime", 0), number("endtime", now())), kind="text/plain")
        if u.path == "/x/live":
            return self.live(phone)
        return self.say("", 404)

    def change(self, phone: Phone, query: dict) -> None:
        try:
            for key, values in query.items():
                if key == "swap":
                    a, b = Place.persons
                    a.phone, b.phone = b.phone, a.phone
                else:
                    phone.set(key, values[0])
        except ValueError as e:
            return self.say({"unknown": str(e)}, 400)
        self.say((self.server.phone or phone).shown())

    def live(self, phone: Phone) -> None:
        """The newest value when it is another one, else a line every 20 s."""
        self.close_connection = True
        self.send_response(200)
        self.send_header("Content-Type", "text/event-stream")
        self.send_header("Connection", "close")
        self.end_headers()
        self.told("open")
        sent, quiet = None, time.time()
        try:
            while self.server.phone is phone and not phone.silent:
                latest = phone.latest()
                if latest and latest != sent:
                    i, t = latest
                    s = phone.sensors[i]
                    life = (t - s.start) // 60
                    data = {"schemaVersion": 1, "timestamp": t, "sensorId": i, "recordId": life, "glucoseMgDl": phone.value(s, t),
                            "rateMgDlPerMinute": 0.0}
                    self.wfile.write(f"id: {i}:{life}\nevent: glucose\ndata: {json.dumps(data)}\n\n".encode())
                    self.wfile.flush()
                    sent, quiet = latest, time.time()
                elif time.time() - quiet >= 20:
                    self.wfile.write(b": keep-alive\n\n")
                    self.wfile.flush()
                    quiet = time.time()
                time.sleep(0.25)
        except OSError:
            pass
        self.told("ended")


class Place(ThreadingHTTPServer):
    """An address of the made-up home: the phone that is there now."""

    daemon_threads = True
    persons: "list[Place]" = []

    def __init__(self, port: int, phone: Phone | None):
        super().__init__(("127.0.0.1", port), Handler)
        self.phone = phone


def main() -> int:
    p = argparse.ArgumentParser(description=__doc__.split("\n", 1)[0])
    p.add_argument("--port", type=int, default=8768)
    port = p.parse_args().port
    Place.persons = [Place(port, Phone("ana", 130)), Place(port + 1, Phone("leo", 200))]
    all_places = Place.persons + [Place(port + 2, None)]
    for place in all_places:
        threading.Thread(target=place.serve_forever, daemon=True).start()
    at = ",".join(f"192.168.1.{n}=http://127.0.0.1:{port + i}" for i, n in enumerate((23, 77, 50)))
    print(f"--juggluco {at}", flush=True)
    try:
        while True:
            time.sleep(3600)
    except KeyboardInterrupt:
        return 0


if __name__ == "__main__":
    sys.exit(main())
