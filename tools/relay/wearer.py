#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""A made-up person who shares their glucose, over the local test relay (relay.py): for walking *Following* in a debug
build of the iPhone's app without a second phone. Synthetic data only, throwaway keys, never a public relay.

    python3 tools/relay/relay.py &
    python3 tools/relay/wearer.py [--name Ana] [--relay 7447] [--port 7448] [--writes] [--ask]

Prints its invite. It allows whoever asks at once (`--ask`: only when told to) and then sends 6 hours of readings, one
each minute, a treatment and its roster. Change it while it runs, `curl 'http://127.0.0.1:7448/_fake?key=value&…'`
(`/_fake` alone shows the invite and who asked):
  answer     allow | deny | used | revoke (whoever asked or follows)
  stopped    1 = nothing new from now on; 120 = nothing for 120 minutes already; 0 = it goes on, and what was missed is
             sent at once, as a phone that is back online does
  value      a fixed mg/dL instead of the curve; `curve` = back
  alert      very_low | low | high | … : fires now; `clear` = it is over
  carbs      grams, logged by them now
  invite     new = another invite of theirs; old = one that is over; 4, 2, … = one of that version of the format
Python 3.9+ standard library, with the protocol's reference (poc/spec/reference, as tools/protocol).
"""
from __future__ import annotations

import argparse
import asyncio
import base64
import json
import math
import os
import secrets
import struct
import sys
import time
import uuid
from urllib.parse import parse_qs, urlparse

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
sys.dont_write_bytecode = True  # poc/ is frozen: nothing is written next to the reference
sys.path.insert(0, os.path.join(ROOT, "poc", "spec", "reference"))
from ogs import events as E  # noqa: E402
from ogs import model as m  # noqa: E402
from ogs.nostr import Keys, UnwrapError, unwrap  # noqa: E402

with open(os.path.join(ROOT, "contracts", "apps", "formats.json"), encoding="utf-8") as _fh:
    _formats = {f["format"]: f["version"] for f in json.load(_fh)["formats"]}
m.WIRE_V, m.TREATMENT_V = _formats["sharing"], _formats["treatment"]

RELAYS = ["wss://nos.lol", "wss://relay.primal.net"]  # named in the events only: the apps call the local one


class Wearer:
    def __init__(self, name: str, writes: bool, ask: bool, port: int):
        self.I, self.D, self.G = Keys.generate(), Keys.generate(), Keys.generate()
        self.sid = secrets.token_hex(32)
        self.new_link()
        self.profile = {"name": name, "avatar": None}
        self.writes, self.ask, self.port = writes, ask, port
        self.followers: dict[str, str] = {}  # key -> asked | allowed
        self.stopped, self.value, self.firing = False, None, None
        now = int(time.time())
        self.sensor = {"ss": now - 4 * 86400, "se": now + 11 * 86400, "sw": now - 4 * 86400 + 3600}
        self.phase = secrets.randbelow(10800)
        self.writer: asyncio.StreamWriter | None = None
        self.stopped_at = None

    def reading(self, t: int) -> m.Reading:
        a = 2 * math.pi * (t + self.phase) / 10800
        if self.value is not None:
            return m.Reading(t, self.value, 0.0, "")
        return m.Reading(t, round(130 + 60 * math.sin(a)), round(60 * 2 * math.pi / 180 * math.cos(a), 2), "")

    # the relay

    async def send(self, *events: dict):
        for ev in events:
            data = json.dumps(["EVENT", ev]).encode()
            await self.frame(data)

    async def frame(self, data: bytes, op: int = 1):
        mask = secrets.token_bytes(4)
        n = len(data)
        head = bytes([0x80 | op]) + (bytes([0x80 | n]) if n < 126 else bytes([0xFE]) + struct.pack(">H", n)
                                     if n < 65536 else bytes([0xFF]) + struct.pack(">Q", n))
        self.writer.write(head + mask + bytes(b ^ mask[i % 4] for i, b in enumerate(data)))
        await self.writer.drain()

    async def connect(self):
        reader, self.writer = await asyncio.open_connection("127.0.0.1", self.port)
        key = base64.b64encode(secrets.token_bytes(16)).decode()
        self.writer.write((f"GET / HTTP/1.1\r\nHost: 127.0.0.1:{self.port}\r\nUpgrade: websocket\r\n"
                           f"Connection: Upgrade\r\nSec-WebSocket-Key: {key}\r\nSec-WebSocket-Version: 13\r\n\r\n").encode())
        await reader.readuntil(b"\r\n\r\n")
        await self.frame(json.dumps(["REQ", "mine", {"kinds": [m.KIND_WRAP], "#p": [self.I.pub]}]).encode())
        await self.invite()
        while True:
            b0, b1 = await reader.readexactly(2)
            n = b1 & 0x7F
            if n == 126:
                n = struct.unpack(">H", await reader.readexactly(2))[0]
            elif n == 127:
                n = struct.unpack(">Q", await reader.readexactly(8))[0]
            data = await reader.readexactly(n)
            if b0 & 15 == 9:
                await self.frame(data, 10)
            elif b0 & 15 == 1:
                msg = json.loads(data)
                if msg[0] == "EVENT":
                    await self.heard(msg[2])

    async def heard(self, wrap: dict):
        try:
            rumor, who = unwrap(self.I, wrap)
        except (UnwrapError, ValueError):
            return
        body = json.loads(rumor["content"])
        kind = body.get("type")
        print(f"{time.strftime('%H:%M:%S')} {kind} from {who[:8]}", flush=True)
        if kind == "request" and body.get("token") == self.token and who not in self.followers:
            self.followers[who] = "asked"
            if not self.ask:
                await self.answer("allow")
        elif kind == "leave":
            self.followers.pop(who, None)

    # the wearer

    def new_link(self):
        self.secret = secrets.token_bytes(16)
        self.link = "https://sukrara.mauri.app/join#" + m.invite_payload(self.I.pub, self.secret)
        self.token = m.parse_invite(self.link).token

    async def invite(self, kind: str = "new"):
        ours = m.INVITE_V
        m.INVITE_V = int(kind) if kind.isdigit() else ours
        expiry = int(time.time()) + (-60 if kind == "old" else 86400)
        await self.send(E.invite(self.I, self.secret, expiry=expiry, relays=RELAYS, profile=self.profile))
        m.INVITE_V = ours

    def roster(self) -> dict:
        allowed = [k for k, v in self.followers.items() if v == "allowed"]
        return E.roster(self.I, self.G.pub, self.sid, epoch=1, devices=[self.D.pub],
                        writers=allowed if self.writes else [], relays=RELAYS, profile=self.profile)

    async def answer(self, how: str):
        for who, was in list(self.followers.items()):
            if how == "allow" and was == "asked":
                self.followers[who] = "allowed"
                await self.send(E.key_delivery(self.I, who, sid=self.sid, epoch=1, g=self.G, devices=[self.D.pub],
                                               relays=RELAYS), self.roster(), *self.history(), self.live())
                await self.log("carbs", 25, int(time.time()) - 900)
            elif how in ("deny", "used", "revoke"):
                await self.send(E.owner_notice(self.I, who, {"deny": "declined", "used": "invite-used",
                                                             "revoke": "revoked"}[how]))
                self.followers.pop(who)

    def history(self) -> list[dict]:
        now = int(time.time()) if self.stopped_at is None else self.stopped_at
        hours = range(m.hour_start(now) - 5 * 3600, now, 3600)
        return [E.chunk(self.D, self.G.pub, self.sid, h, [self.reading(t) for t in range(h, min(h + 3600, now), 60)])
                for h in hours]

    def live(self) -> dict:
        r = self.reading(self.stopped_at or int(time.time()))
        return E.live(self.D, self.G.pub, t=r.t, sgv=r.sgv, r=r.rate, sensor=self.sensor)

    async def log(self, kind: str, amount: float, t: int):
        now = int(time.time())
        await self.send(E.treatment(self.D, self.G.pub, self.sid, {
            "id": str(uuid.uuid4()), "k": kind, "a": amount, "t": t, "n": "", "u": now * 1000, "del": False,
            "o": "phone"}))

    async def alert(self, kind: str):
        now = int(time.time())
        r = self.reading(now)
        if kind == "clear" and self.firing:
            body = {**self.firing, "state": "clear", "at": now}
            self.firing = None
        elif kind != "clear":
            body = {"id": secrets.token_hex(8), "k": kind, "state": "fire", "at": now, "t": r.t, "sgv": r.sgv,
                    "r": r.rate, "th": 70, "n": 1, "tr": 0}
            self.firing = body
        else:
            return
        await self.send(E.alert(self.D, self.G.pub, body))

    async def beat(self):
        while True:
            await asyncio.sleep(60)
            if not self.stopped and "allowed" in self.followers.values():
                await self.send(self.live(), self.history()[-1])

    async def control(self, reader: asyncio.StreamReader, writer: asyncio.StreamWriter):
        line = (await reader.readline()).decode().split()
        q = parse_qs(urlparse(line[1]).query) if len(line) > 1 else {}
        for key, (value, *_) in q.items():
            if key == "answer":
                await self.answer(value)
            elif key == "stopped":
                self.stopped = value != "0"
                self.stopped_at = int(time.time()) - (int(value) - 1) * 60 if self.stopped else None
                if not self.stopped and "allowed" in self.followers.values():
                    await self.send(*self.history(), self.live())
            elif key == "value":
                self.value = None if value == "curve" else int(value)
                await self.send(self.live())
            elif key == "alert":
                await self.alert(value)
            elif key == "carbs":
                await self.log("carbs", float(value), int(time.time()))
            elif key == "invite":
                self.new_link()
                await self.invite(value)
        body = json.dumps({"invite": self.link, "followers": self.followers, "stopped": self.stopped}).encode()
        writer.write(b"HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nConnection: close\r\n"
                     + f"Content-Length: {len(body)}\r\n\r\n".encode() + body)
        await writer.drain()
        writer.close()


async def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("--name", default="Ana")
    ap.add_argument("--relay", type=int, default=7447)
    ap.add_argument("--port", type=int, default=7448)
    ap.add_argument("--writes", action="store_true", help="followers may add treatments")
    ap.add_argument("--ask", action="store_true", help="allow nobody until told to")
    args = ap.parse_args()
    wearer = Wearer(args.name, args.writes, args.ask, args.relay)
    await asyncio.start_server(wearer.control, "127.0.0.1", args.port)
    print(wearer.link, flush=True)
    await asyncio.gather(wearer.connect(), wearer.beat())


if __name__ == "__main__":
    try:
        asyncio.run(main())
    except KeyboardInterrupt:
        pass
