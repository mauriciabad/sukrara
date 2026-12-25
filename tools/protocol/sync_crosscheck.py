#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""Cross-checks the protocol fixtures against the independent Python reference (contracts/protocol/PROTOCOL-v2.md).

    python3 tools/protocol/sync_crosscheck.py                  # CI: exits 1 on any difference
    python3 tools/protocol/sync_crosscheck.py --write-vectors  # rewrites contracts/protocol/ogs/ogs-draft1.json

1. Every follower sequence in contracts/protocol/sync (the files with `steps`) is fed to the reference follower: each
   step's verdict, the `have` of every rekey request it sends and the final state must be the fixture's.
2. The OGS vectors (contracts/protocol/ogs/ogs-draft1.json) must be byte for byte what the reference's generator makes,
   and their scenario must give the same verdicts through the follower below.

The reference (poc/spec/reference, OGS draft 1, its own secp256k1 / NIP-44 code) is frozen with the PoC: it is imported
read-only (no bytecode written next to it) and the PROTOCOL-v2 rules it predates are added here, one method each:
`Follower` (rosters ranked by a newer epoch's key, rekey `have` = the newest held gk and only for events newer than
the latest key, revoked notice vs key delivery ordered by the rumor's `created_at`, a restart, events from an author
not yet in the roster not remembered, the settings rule, readings in the future (a live event rejected whole, its
sensor fields too), a roster without a profile keeping the last one, a payload of another version refused as `version`
and the wearer's newest message naming the app to update, the wearer's source status, the wearer's pump and the chunks' pump rows) and `aligned_vectors` (the rekey request's `have`). The
reference's payload `v` is the sharing format's current version (contracts/apps/formats.json: 4 since docs/54 P1), set
before anything runs, and the treatment payload's `v` the treatment format's (2 since S3, which adds the `site` kind); the
rules are unchanged by them. Both apps implement the same rules (Android `StreamFollower`, Mac `FollowerSession`). Standard
library only.
"""
from __future__ import annotations

import json
import os
import sys
import types

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
CONTRACTS = os.path.join(ROOT, "contracts", "protocol")
VECTORS = os.path.join(CONTRACTS, "ogs", "ogs-draft1.json")

sys.dont_write_bytecode = True  # poc/ is frozen: nothing is written next to the reference
sys.path.insert(0, os.path.join(ROOT, "poc", "spec", "reference"))
from ogs import crypto as c  # noqa: E402
from ogs import events as E  # noqa: E402
from ogs import follower as ref  # noqa: E402
from ogs import model as m  # noqa: E402
from ogs import vectors as V  # noqa: E402
from ogs.nostr import Keys, UnwrapError, decrypt, expired, tag, unwrap, verify  # noqa: E402

with open(os.path.join(ROOT, "contracts", "apps", "formats.json"), encoding="utf-8") as _fh:
    _formats = json.load(_fh)["formats"]
    m.WIRE_V = next(f["version"] for f in _formats if f["format"] == "sharing")
    # the treatment format's own version (2: the site kind, contracts/treatments SPEC §1); its rules are unchanged
    m.TREATMENT_V = next(f["version"] for f in _formats if f["format"] == "treatment")
    m.TREATMENT_KINDS = m.TREATMENT_KINDS + ("site",)

Result = ref.Result
FUTURE_TOLERANCE = 300
REKEY_THROTTLE = 300
VERSION_WINDOW = 2 * 3600
NOT_IN_ROSTER_YET = ("author-not-device", "author-not-in-roster")


class Follower(ref.Follower):
    """The reference follower with the PROTOCOL-v2 acceptance rules it predates."""

    def __init__(self, F: Keys, i_pub: str):
        super().__init__(F, i_pub)
        self.last_key_at = 0  # the newest key delivery's rumor created_at
        self.revoked_at = 0
        self.settings: dict | None = None
        self.source_status: dict | None = None  # the newest status, with its created_at as "at"
        self.pump: dict | None = None  # the newest pump event's summary, with its created_at as "at"
        self.pump_hours: dict[int, list[int]] = {}  # hour → its newest chunk's pump row counts
        self.update: str | None = None  # THE VERSION RULE: "this" or "wearer", None once a newer message was read
        self.spoke_at = -1  # when the wearer's phone sent the newest message that told its version
        self.live_at = -1  # the newest live event's created_at

    def restart(self):
        """An app restart: trust state and stored data kept; seen ids and the rekey throttle forgotten."""
        self._seen = set()
        self._rekey_at = {}
        self.update = None  # not persisted: a phone in use sends again within its upload interval
        self.spoke_at = max(self.live_at, self.source_status["at"] if self.source_status else -1)

    def _on_event(self, ev: dict, now: int) -> Result:
        r = self._judge(ev, now)
        if r.verdict == "accepted" and ev["kind"] != m.KIND_WRAP:
            self._spoke(None, ev["pubkey"], ev["created_at"], now)
            if ev["kind"] == m.KIND_LIVE:
                self.live_at = max(self.live_at, ev["created_at"])
        return r

    def _spoke(self, newer: bool | None, author: str, sent_at: int, now: int):
        """PROTOCOL-v2 "Another version": the message the wearer's phone sent last says who updates, whatever the order
        they came in; an older version's only when sent in the last 2 h. `newer` None: a message this app read."""
        if author != self.i_pub and author not in self.devices:
            return
        at = min(sent_at, now)
        if newer is None:
            if at >= self.spoke_at:
                self.spoke_at, self.update = at, None
        elif at > self.spoke_at and (newer or now - at <= VERSION_WINDOW):
            self.spoke_at, self.update = at, "this" if newer else "wearer"

    def _invalid(self, e: Exception, author: str, sent_at: int, now: int, want: int) -> Result:
        """THE VERSION RULE (docs/48): the reference's `unsupported v=<n>` is a payload of another version, refused as
        `version`; the smaller version (`want`: the one read here) is the app to update."""
        text = str(e)
        if text.startswith("unsupported v="):
            try:
                v = int(float(text.split("=", 1)[1]))
            except ValueError:
                v = None
            if v is not None:
                self._spoke(v > want, author, sent_at, now)
                return Result("rejected", "version", text)
        return Result("rejected", "invalid", text)

    def _judge(self, ev: dict, now: int) -> Result:
        eid = ev.get("id")
        if eid in self._seen:
            return Result("ignored", "duplicate")
        if not verify(ev):
            return Result("rejected", "bad-signature")
        self._seen.add(eid)
        if expired(ev, now):
            return Result("ignored", "expired")
        if ev["kind"] == m.KIND_WRAP:
            return self._on_wrap(ev, now)
        if self.status == "revoked":
            return Result("ignored", "revoked")
        g = tag(ev, "gk")
        if g is None:
            return Result("ignored", "no-gk")
        if g not in self.epochs:
            return self._unknown_epoch(ev, g, now)
        n, G = self.epochs[g]
        if self.sid is None:
            return Result("ignored", "no-sid")
        author = ev["pubkey"]
        try:
            if ev["kind"] == m.KIND_DATA:
                r = self._on_data(ev, n, G, author, now)
            elif ev["kind"] in (m.KIND_LIVE, m.KIND_ALERT):
                if author not in self.devices:
                    r = Result("rejected", "author-not-device")
                else:
                    body = json.loads(decrypt(G, author, ev["content"]))
                    r = self._on_live(ev, body, now) if ev["kind"] == m.KIND_LIVE else self._on_alert(body, now)
            else:
                r = Result("ignored", "unknown-kind")
        except (ValueError, KeyError, TypeError) as e:
            treatment = tag(ev, "c") == m.c_treatments(self.sid)
            r = self._invalid(e, author, ev["created_at"], now, m.TREATMENT_V if treatment else m.WIRE_V)
        if r.verdict == "rejected" and r.what in NOT_IN_ROSTER_YET:
            self._seen.discard(eid)  # the roster that adds the author may still be on its way: judged again then
        return r

    def _unknown_epoch(self, ev: dict, g: str, now: int) -> Result:
        """Readable once the key arrives, so not remembered. A rekey request only for an event signed by I or a roster
        device that is newer than the latest key (an older one is a backfill, not a missed rotation), at most one per
        gk per 5 min; its `have` names the newest epoch held."""
        self._seen.discard(ev["id"])
        trusted = ev["pubkey"] == self.i_pub or ev["pubkey"] in self.devices
        throttled = now - self._rekey_at.get(g, -10 ** 9) < REKEY_THROTTLE
        if self.status == "active" and trusted and ev["created_at"] > self.last_key_at and not throttled:
            self._rekey_at[g] = now
            have = max(self.epochs.items(), key=lambda kv: kv[1][0])[0]
            return Result("ignored", "unknown-epoch", g, [E.rekey_request(self.F, self.i_pub, have, now=now)])
        return Result("ignored", "unknown-epoch", g)

    def _on_data(self, ev, n, G, author, now) -> Result:
        d, cc = tag(ev, "d"), tag(ev, "c")
        if d == m.H(f"{m.NS}:settings:{self.sid}"):
            if author not in self.devices:
                return Result("rejected", "author-not-device")
            body = json.loads(decrypt(G, author, ev["content"]))
            if body.get("v") != m.WIRE_V or body.get("type") != "settings":
                raise m.Invalid("not a settings payload")
            u = m._int(body, "u")
            if self.settings is not None and u <= self.settings["u"]:
                return Result("ignored", "settings-older")
            self.settings = {"u": u, "graph": body.get("graph"), "alerts": body.get("alerts")}
            return Result("accepted", "settings")
        if d == m.H(f"{m.NS}:status:{self.sid}"):
            return self._on_status(ev, G, author, now)
        if d == m.H(f"{m.NS}:pump:{self.sid}"):
            return self._on_pump(ev, G, author, now)
        if d == m.d_roster(self.sid):
            # Profiles are replaced, never removed: a roster without a valid profile keeps the last one.
            kept = self.profile
            r = super()._on_data(ev, n, G, author, now)
            if r.verdict == "accepted" and self.profile is None:
                self.profile = kept
            return r
        if cc == m.c_glucose(self.sid) and author in self.devices:
            body = json.loads(decrypt(G, author, ev["content"]))
            h, rows = m.parse_chunk(body)
            p = body.get("p")
            if d == m.d_chunk(self.sid, h) and (h > now + FUTURE_TOLERANCE or
                                                  any(r.t > now + FUTURE_TOLERANCE for r in rows) or
                                                  any(t > now + FUTURE_TOLERANCE for t in pump_times(p))):
                return Result("rejected", "reading-in-future")
            r = super()._on_data(ev, n, G, author, now)
            if r.verdict == "accepted" and isinstance(p, dict):
                self.pump_hours[h] = [len(p.get(k) or []) for k in PUMP_ROWS]
            return r
        return super()._on_data(ev, n, G, author, now)

    def _on_pump(self, ev, G, author, now) -> Result:
        """PROTOCOL-v2 "Pump": as the status (a roster device, not from a clock ahead, the newest wins)."""
        if author not in self.devices:
            return Result("rejected", "author-not-device")
        body = json.loads(decrypt(G, author, ev["content"]))
        if body.get("v") != m.WIRE_V:
            raise m.Invalid(f"unsupported v={body.get('v')}")
        if body.get("type") != "pump":
            raise m.Invalid("not a pump payload")
        if ev["created_at"] > now + FUTURE_TOLERANCE:
            return Result("rejected", "pump-in-future")
        if self.pump is not None and ev["created_at"] <= self.pump["at"]:
            return Result("ignored", "pump-older")
        src, rows = body.get("src"), body.get("rows") or {}
        self.pump = {"at": ev["created_at"], "src": src.get("id") if isinstance(src, dict) else None,
                     "model": body.get("model"), "algo": body.get("algo"), "t": body.get("t"),
                     "iob": (body.get("iob") or {}).get("u"), "uh": (body.get("dlv") or {}).get("uh"),
                     "usual": body.get("usual"), "peak": body.get("peak"),
                     **{k: len(rows.get(k) or []) for k in ("dose", "ivl", "mode", "part")}}
        return Result("accepted", "pump")

    def _on_status(self, ev, G, author, now) -> Result:
        """PROTOCOL-v2 "Source status": from a roster device, not from a clock more than 5 min ahead, the newest wins."""
        if author not in self.devices:
            return Result("rejected", "author-not-device")
        body = json.loads(decrypt(G, author, ev["content"]))
        if body.get("v") != m.WIRE_V:
            raise m.Invalid(f"unsupported v={body.get('v')}")
        if body.get("type") != "status" or not isinstance(body.get("src"), str) or not isinstance(body.get("st"), str):
            raise m.Invalid("not a status payload")
        if ev["created_at"] > now + FUTURE_TOLERANCE:
            return Result("rejected", "status-in-future")
        if self.source_status is not None and ev["created_at"] <= self.source_status["at"]:
            return Result("ignored", "status-older")
        every = body.get("every")
        every = 300 if not isinstance(every, int) else min(max(every, 60), 3600)
        sensor = body.get("sensor") if isinstance(body.get("sensor"), str) else None
        until = body.get("until") if isinstance(body.get("until"), int) else None
        self.source_status = {"src": body["src"], "st": body["st"], "sensor": sensor, "until": until, "every": every,
                              "at": ev["created_at"]}
        return Result("accepted", "status")

    def _on_live(self, ev, body, now) -> Result:
        reading, _, _ = m.parse_live(body)
        if reading and reading.t > now + FUTURE_TOLERANCE:
            return Result("rejected", "reading-in-future")  # before it can touch the sensor
        return super()._on_live(ev, body, now)

    def _on_wrap(self, ev, now) -> Result:
        """Revoked notices and key deliveries come back in any order after a restart: ordered by the rumor's time."""
        if tag(ev, "p") != self.F.pub:
            return Result("ignored", "wrap-not-for-us")
        try:
            rum, sender = unwrap(self.F, ev)
        except (UnwrapError, ValueError) as e:
            return Result("rejected", "unwrap", str(e))
        if rum.get("kind") != m.KIND_TO_FOLLOWER or sender != self.i_pub:
            return Result("rejected", "wrap-not-from-identity")
        at = rum.get("created_at", 0)
        try:
            body = m.parse_rumor(json.loads(rum["content"]), m.KIND_TO_FOLLOWER)
            typ = body["type"]
            self._spoke(None, sender, at, now)  # the rumor's time: a wrap's own is made up (NIP-59)
            if typ == "key":
                return self._on_key_at(body, at)
        except (ValueError, KeyError, TypeError) as e:
            return self._invalid(e, sender, at, now, m.WIRE_V)
        if typ == "revoked":
            if at < self.last_key_at:
                return Result("ignored", "revoked-before-latest-key")
            if self.status == "revoked":
                return Result("ignored", "revoked-already")
            self.status, self.revoked_at = "revoked", at
            return Result("accepted", "revoked")
        if typ in ("invite-used", "declined"):
            if self.status != "requested":
                return Result("ignored", typ)
            self.status = "used" if typ == "invite-used" else "declined"
            return Result("accepted", typ)
        return Result("ignored", "unknown-type", typ)

    def _on_key_at(self, body: dict, at: int) -> Result:
        """A key newer than the revoked notice re-approves (even one already held); a newer epoch's key outranks every
        roster of the epochs before it (its devices apply until that epoch's roster arrives)."""
        sid, n = body.get("sid"), m._int(body, "epoch")
        if not isinstance(sid, str) or len(sid) != 64:
            raise m.Invalid("bad sid")
        if self.sid is not None and sid != self.sid:
            return Result("rejected", "sid-changed")
        G = Keys(c.nsec_decode(body["g"]))
        g = m.gk(G.pub)
        last = max(self.last_key_at, at)
        status = "revoked" if self.status == "revoked" and self.revoked_at >= last else "active"
        if g in self.epochs:
            if self.status != "revoked" or status == "revoked":
                return Result("ignored", "key-known")
            self.status, self.last_key_at = status, last
            return Result("accepted", "key", f"epoch {n}, approved again")
        newest = max((e[0] for e in self.epochs.values()), default=0)
        self.sid = sid
        self.epochs[g] = (n, G)
        if n >= newest:
            devs = body.get("devices") or []
            if devs:
                self.devices = devs
            relays = [r for r in body.get("relays") or [] if isinstance(r, str) and r.startswith("wss://")]
            if relays:
                self.relays = relays
        if n > self.roster_at[0]:
            self.roster_at = (n, -1)
        self.status, self.last_key_at = status, last
        return Result("accepted", "key", f"epoch {n}")


PUMP_ROWS = ("iob", "dose", "ivl", "mode", "part", "alarm")


def pump_times(p) -> list[int]:
    """A chunk's pump rows' own times (`t` of iob / dose rows and alarms, `start` of intervals, modes, parts)."""
    if not isinstance(p, dict):
        return []
    out = [row[0] for k in ("iob", "dose") for row in p.get(k) or [] if isinstance(row, list) and row]
    out += [row.get("start") for k in ("ivl", "mode", "part") for row in p.get(k) or [] if isinstance(row, dict)]
    out += [row.get("t") for row in p.get("alarm") or [] if isinstance(row, dict)]
    return [t for t in out if isinstance(t, int)]


def state_json(f: Follower) -> dict:
    """The follower's state as the sync fixtures' `expected` (contracts/protocol/sync/README.md)."""
    return {
        "status": {"used": "inviteused"}.get(f.status, f.status),
        "epochs": sorted(n for n, _ in f.epochs.values()),
        "devices": f.devices,
        "writers": f.writers,
        "wearer": f.profile,
        "readings": [[r.t, r.sgv, r.rate] for _, r in sorted(f.readings.items())],
        "sensor": f.sensor and {"ss": f.sensor.ss, "se": f.sensor.se, "sw": f.sensor.sw},
        "treatments": [{"id": t.id, "k": t.k, "a": t.a, "u": t.u, "o": t.o, "del": t.deleted}
                       for t in sorted(f.treatments.values(), key=lambda t: t.id)],
        "settings": f.settings,
        "alerts": len(f.alerts),
        "update": f.update,
        "sourceStatus": f.source_status,
        "pump": f.pump,
        "pumpHours": [[h, *counts] for h, counts in sorted(f.pump_hours.items())],
    }


def check_sequence(name: str, fx: dict) -> list[str]:
    keys = {k: Keys.from_hex(v["sec"]) for k, v in fx["keys"].items()}
    by_pub = {k.pub: k for k in keys.values()}
    f = Follower(keys[fx["follower"]], fx["identity"])
    now, fails = fx["now"], []
    for i, step in enumerate(fx["steps"]):
        if step.get("restart"):
            f.restart()
            continue
        r = f.on_event(fx["events"][step["event"]], now)
        label = f"{name} step {i} {step['event']}"
        if f"{r.verdict}:{r.what}" != step["expect"]:
            fails.append(f"{label}: expected {step['expect']}, the reference says {r}")
        have = [json.loads(unwrap(by_pub[fx["identity"]], w)[0]["content"])["have"] for w in r.out]
        want = [step["rekey"]] if "rekey" in step else []
        if have != want:
            fails.append(f"{label}: rekey have {want} expected, the reference sends {have}")
        if "update" in step and f.update != step["update"]:
            fails.append(f"{label}: update {step['update']} expected, the reference has {f.update}")
    got = state_json(f)
    for k, want in fx["expected"].items():
        if got.get(k) != want:
            fails.append(f"{name} final {k}: expected {json.dumps(want)}, the reference has {json.dumps(got.get(k))}")
    return fails


def aligned_vectors() -> str:
    """The reference's OGS vectors with one PROTOCOL-v2 alignment: the rekey request's `have` names the newest epoch the
    follower holds (G1, it saw G2 unknown), not the unknown one, and the sharing version as every payload's and HELLO's
    `v`. Everything else is the frozen generator's bytes."""
    g1 = m.gk(V.K("read key G epoch 1").pub)
    shim = types.SimpleNamespace(**vars(E))
    shim.rekey_request = lambda F, i_pub, _unknown, **kw: E.rekey_request(F, i_pub, g1, **kw)
    real_hello, real_info = V.ble.hello, V.ble.info

    def versioned(make):  # HELLO's and INFO's `v` is the sharing version (the reference wrote 2)
        def call(*args, **kw):
            out = make(*args, **kw)
            out[1]["v"] = m.WIRE_V
            return out
        return call

    real, V.E, V.ble.hello, V.ble.info = V.E, shim, versioned(real_hello), versioned(real_info)
    pen = V.PEN_ENTRY
    V.PEN_ENTRY = {**pen, "v": m.TREATMENT_V}  # the treatment format's version (the reference wrote 1)
    try:
        vec = V.generate()
    finally:
        V.E, V.ble.hello, V.ble.info, V.PEN_ENTRY = real, real_hello, real_info, pen
    vec["about"] = (f"OGS draft 1 (wire version {m.WIRE_V}) test vectors. Throwaway keys derived from public strings; synthetic "
                    "glucose. Generated by poc/spec/reference with PROTOCOL-v2's rekey `have` (the newest gk held): "
                    "python3 tools/protocol/sync_crosscheck.py --write-vectors.")
    return V.dumps(vec)


def check_vectors() -> list[str]:
    fails = []
    with open(VECTORS, encoding="utf-8") as fh:
        text = fh.read()
    if text != aligned_vectors():
        fails.append(f"{os.path.relpath(VECTORS, ROOT)} differs from the reference's generator "
                     "(python3 tools/protocol/sync_crosscheck.py --write-vectors)")
    vec = json.loads(text)
    sc = vec["scenario"]
    keys = {k: Keys.from_hex(v["sec"]) for k, v in vec["keys"].items()}
    f = Follower(keys[sc["follower"]], sc["i"])
    f.status = "requested"
    for i, step in enumerate(sc["steps"]):
        r = f.on_event(vec["events"][step["event"]], sc["now"])
        if f"{r.verdict}:{r.what}" != step["expect"]:
            fails.append(f"ogs scenario step {i} {step['event']}: expected {step['expect']}, got {r}")
    return fails


def main(argv: list[str]) -> int:
    if "--write-vectors" in argv:
        with open(VECTORS, "w", encoding="utf-8") as fh:
            fh.write(aligned_vectors())
    fails, checked = check_vectors(), []
    sync = os.path.join(CONTRACTS, "sync")
    for name in sorted(os.listdir(sync)):
        if not name.endswith(".json"):
            continue
        with open(os.path.join(sync, name), encoding="utf-8") as fh:
            fx = json.load(fh)
        if "steps" not in fx:
            continue  # the wearer's side (owner-conflict.json)
        checked.append(name)
        fails += check_sequence(name, fx)
    for f in fails:
        print("FAIL", f)
    print(f"{'FAIL' if fails else 'OK'}: the reference follower on {len(checked)} sync sequences "
          f"({', '.join(checked)}) and the OGS vectors")
    return 1 if fails else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
