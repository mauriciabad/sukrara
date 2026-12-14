#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""A fake Tandem Source for Import history's Tandem Source download (docs/54 I6): synthetic data only, never a real
account.

    python3 tools/tandem-probe/fake.py [--port 8771] [--zone Europe/Madrid] [--days 3] [--fail 401|403|503]
    Android: adb -s emulator-5554 reverse tcp:8771 tcp:8771
             adb -s emulator-5554 shell am broadcast -n app.mauri.sukrara/.debug.DebugReceiver \\
                 -a app.mauri.sukrara.debug.TANDEM --es server http://127.0.0.1:8771

Listens on this computer's loopback only. The paths are Tandem's own (tconnectsync tconnectsync/api/tandemsource.py):
the app swaps only the scheme, host and port of Tandem's URLs, so its redirect check runs as in a release build.

  GET  /accounts/api/connect/authorize?…&redirect_uri&state  a sign-in page with one button -> the redirect's path on
                                                             this host with ?code=fake-code&state=… (caught by the app)
  POST /accounts/api/connect/token                           code=fake-code -> access token + an id token (pumperId)
  GET  /api/reports/bff/pumper/{pumperId}                    Bearer: one Mobi with the synthetic days
  GET  /api/reports/bff/pump-logs/{id}?startDate&endDate     Bearer: {events, clockChanges}: the synthetic log of those
                                                             days (--fail answers that status instead)

The log (in the shape tconnectsync documents, contracts/history/tandem-source.json): the last --days days up to 30
minutes ago on the pump's clock in --zone (the phone's zone: the app reads the pump's clock in it): a G7 reading and a
Control-IQ basal record every 5 minutes, three boluses of hers a day (one extended) with carbs, Control-IQ's automatic
boluses, Sleep every night, an Exercise, a cartridge and set change, a stop of hers and an occlusion.
"""

import argparse
import base64
import datetime as dt
import html
import json
import math
import urllib.parse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from zoneinfo import ZoneInfo

EPOCH = dt.datetime(2008, 1, 1)
TOKEN = "fake-access-token"
PUMPER = "fake-pumper"
PUMP = "fake-pump"


def b64(s):
    return base64.urlsafe_b64encode(s.encode()).decode().rstrip("=")


def log(days, zone):
    """The synthetic log: (local time, code, properties), oldest first."""
    now = dt.datetime.now(ZoneInfo(zone)).replace(tzinfo=None) - dt.timedelta(minutes=30)
    start = (now - dt.timedelta(days=days)).replace(hour=0, minute=0, second=0, microsecond=0)
    out = []
    t = start
    while t <= now:
        h = t.hour + t.minute / 60
        mgdl = int(140 + 60 * math.sin((t - start).total_seconds() / 3600 / 4) + 15 * math.sin(h))
        out.append((t + dt.timedelta(seconds=31), 399, {
            "glucoseValueStatus": 0, "cgmDataType": [0], "rate": 0, "algorithmState": 32, "rssi": -70,
            "currentGlucoseDisplayValue": mgdl, "egvTimeStamp": int((t + dt.timedelta(seconds=28) - EPOCH).total_seconds()),
            "egvInfoBitmask": [0, 5], "interval": 0, "reservedD15": 0}))
        rate = max(0, int(800 + (mgdl - 140) * 6))
        out.append((t, 279, {"commandedRateSource": 3, "reservedA2": 3, "spareA3": 0, "commandedRate": rate,
                             "profileBasalRate": 800, "algorithmRate": rate, "tempRate": 65535}))
        t += dt.timedelta(minutes=5)
    bolus = [1000]

    def at(day, hh, mm):
        return (start + dt.timedelta(days=day)).replace(hour=hh, minute=mm)

    def give(when, options, units, carbs=0, ext=0.0, minutes=0):
        bolus[0] += 1
        b = bolus[0]
        out.append((when, 64, {"bolusId": b, "bolusType": 0, "correctionBolusIncluded": 0, "carbAmount": carbs, "bg": 0, "iob": 0, "carbRatio": 0}))
        out.append((when, 65, {"bolusId": b, "options": options, "standardPercent": 100 if not ext else 50, "duration": minutes,
                               "spareB6": 0, "isf": 0, "targetBg": 0, "userOverride": 0, "declinedCorrection": 0, "selectedIob": 1}))
        out.append((when + dt.timedelta(seconds=60), 20, {"completionStatus": 3, "bolusId": b, "iob": units, "insulinDelivered": units, "insulinRequested": units}))
        if ext:
            out.append((when + dt.timedelta(minutes=minutes), 21, {"completionStatus": 3, "bolusId": b, "iob": ext, "insulinDelivered": ext, "insulinRequested": ext}))

    def mode(when, cur, prev, action, minutes=0):
        out.append((when, 229, {"currentUserMode": cur, "previousUserMode": prev, "requestedAction": action, "spareA3": 0,
                                "sleepStartedByGui": 1, "activeSleepSchedule": [0], "spareB6": 0, "exerciseStoppedByTimer": 0,
                                "exerciseChoice": 1 if minutes else 0, "exerciseTime": minutes, "eatingSoonStoppedByTimer": 0}))

    for d in range(days + 1):
        give(at(d, 8, 0), 4, 4.5, carbs=45)
        give(at(d, 13, 0), 0, 6.0, carbs=60)
        give(at(d, 19, 30), 1, 3.0, carbs=70, ext=3.0, minutes=120)
        for hh, mm, u in ((2, 30, 0.4), (10, 15, 0.6), (15, 40, 0.3), (21, 10, 0.8)):
            give(at(d, hh, mm), 3, u)
        mode(at(d, 0, 0) - dt.timedelta(hours=1), 1, 0, 1)
        mode(at(d, 7, 0), 0, 1, 2)
    mode(at(1, 17, 0), 2, 0, 3, minutes=60)
    mode(at(1, 17, 50), 0, 2, 4)
    out.append((at(0, 9, 30), 33, {"insulinVolume": 180, "v2Volume": 0}))
    out.append((at(0, 9, 32), 63, {"primeSize": -1, "completionStatus": 3, "position": 500000}))
    out.append((at(0, 9, 35), 61, {"primeSize": 0.3, "completionStatus": 3, "infusionSetType": 0}))
    out.append((at(0, 16, 0), 11, {"preSuspendState": 0, "insulinAmount": 170, "suspendReason": 0, "rpaTimeout": 0}))
    out.append((at(0, 16, 0) + dt.timedelta(seconds=1), 279, {"commandedRateSource": 0, "reservedA2": 3, "spareA3": 0, "commandedRate": 0,
                                                               "profileBasalRate": 800, "algorithmRate": 0, "tempRate": 65535}))
    out.append((at(0, 16, 20), 12, {"preResumeState": 0, "insulinAmount": 170}))
    out.append((at(1, 14, 10), 5, {"alarmId": 2, "faultLocatorData": 0, "param1": 0, "param2": 0}))
    out.append((at(1, 14, 14), 28, {"alarmId": 2}))
    return sorted((e for e in out if e[0] <= now), key=lambda e: e[0])


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--port", type=int, default=8771)
    ap.add_argument("--zone", default="Europe/Madrid")
    ap.add_argument("--days", type=int, default=3)
    ap.add_argument("--fail", type=int, default=0)
    a = ap.parse_args()
    events = log(a.days, a.zone)

    class H(BaseHTTPRequestHandler):
        def send(self, code, body, kind="application/json"):
            b = body.encode()
            self.send_response(code)
            self.send_header("Content-Type", kind)
            self.send_header("Content-Length", str(len(b)))
            self.end_headers()
            self.wfile.write(b)

        def do_GET(self):
            u = urllib.parse.urlparse(self.path)
            q = dict(urllib.parse.parse_qsl(u.query))
            if u.path == "/accounts/api/connect/authorize":
                back = urllib.parse.urlparse(q.get("redirect_uri", "")).path or "/auth/callback"
                link = back + "?" + urllib.parse.urlencode({"code": "fake-code", "state": q.get("state", "")})
                page = (f'<!doctype html><meta name="viewport" content="width=device-width"><title>Tandem (fake)</title>'
                        f'<h1>Tandem (fake)</h1><p>Synthetic sign-in: no account.</p>'
                        f'<p><a id="signin" href="{html.escape(link)}" style="font-size:24px">Sign in</a></p>')
                return self.send(200, page, "text/html")
            if self.headers.get("Authorization") != f"Bearer {TOKEN}":
                return self.send(401, "{}")
            if u.path == f"/api/reports/bff/pumper/{PUMPER}":
                first, last = events[0][0], events[-1][0]
                return self.send(200, json.dumps({"pumps": [{
                    "assignmentId": PUMP, "serialNumber": "1111111", "modelNumber": "0", "modelName": "Tandem Mobi",
                    "softwareVersion": "1.0", "maxDateOfEvents": last.isoformat(timespec="seconds"),
                    "availableDataRange": {"start": first.isoformat(timespec="seconds"), "end": last.isoformat(timespec="seconds")}}]}))
            if u.path == f"/api/reports/bff/pump-logs/{PUMP}":
                if a.fail:
                    return self.send(a.fail, "{}")
                lo, hi = q.get("startDate", "")[:10], q.get("endDate", "")[:10]
                out = [{"deviceAssignmentId": PUMP, "eventCode": c, "sequenceGroup": 0, "sequenceNumber": i,
                        "pumpDateTime": t.isoformat(timespec="seconds"), "eventProperties": p,
                        "estimatedDateTime": t.isoformat(timespec="seconds") + "Z"}
                       for i, (t, c, p) in enumerate(events) if lo <= t.date().isoformat() <= hi]
                return self.send(200, json.dumps({"events": out, "clockChanges": []}))
            return self.send(404, "{}")

        def do_POST(self):
            u = urllib.parse.urlparse(self.path)
            n = int(self.headers.get("Content-Length") or 0)
            form = dict(urllib.parse.parse_qsl(self.rfile.read(n).decode()))
            if u.path == "/accounts/api/connect/token" and form.get("code") == "fake-code" and form.get("code_verifier"):
                idt = b64('{"alg":"RS256","kid":"fake"}') + "." + b64(json.dumps({"sub": "fake", "pumperId": PUMPER})) + ".fake"
                return self.send(200, json.dumps({"access_token": TOKEN, "id_token": idt, "expires_in": 3600}))
            return self.send(400, '{"error":"invalid_grant"}')

        def log_message(self, fmt, *args):
            print(self.command, urllib.parse.urlparse(self.path).path, args[1] if len(args) > 1 else "", flush=True)

    print(f"fake Tandem Source on 127.0.0.1:{a.port}: {len(events)} events, {a.days} days in {a.zone}", flush=True)
    ThreadingHTTPServer(("127.0.0.1", a.port), H).serve_forever()


if __name__ == "__main__":
    main()
