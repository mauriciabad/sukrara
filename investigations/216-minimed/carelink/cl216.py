#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""CareLink spike (#216, docs/49): read a MiniMed user's live data from Medtronic's CareLink cloud.

The sign-in is the one every CareLink bridge uses: the public OAuth client that Medtronic's discovery file
publishes for its CarePartner app (Auth0, PKCE, no client secret). A person signs in once in a browser; the
redirect to `com.medtronic.carepartner:/sso?code=…` can't open, so its URL is copied back here.

  cl216.py start                 discovery + PKCE; prints the sign-in URL
  cl216.py finish '<url|code>'   swaps the code for tokens (state/login.json)
  cl216.py me                    who the token belongs to
  cl216.py data                  one fetch: summary + raw JSON (state/data-*.json)
  cl216.py watch [minutes]       fetch every minute; one line per new reading, with its delay
  cl216.py refresh               refreshes now (E2)
  cl216.py revoke                revokes the refresh token (ends this session) and deletes it

State (tokens, raw data: the person's health data) lives in $CL216_STATE, never in the repo. Refresh tokens rotate:
only one copy of the state may refresh, or Auth0 revokes the whole family.
Stdlib only.
"""

import base64
import hashlib
import json
import os
import secrets
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from datetime import datetime, timezone

DISCOVER = "https://clcloud.minimed.eu/connect/carepartner/v13/discover/android/3.6"
APP_VERSION = os.environ.get("CL216_APP_VERSION", "3.8.0")  # the server refuses < 3.7 ("Upgrade application")
UA = "Mozilla/5.0 (Linux; Android 17) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0 Mobile Safari/537.36"
STATE = os.environ.get("CL216_STATE") or sys.exit("set CL216_STATE to a folder outside the repo")


def path(name):
    os.makedirs(STATE, exist_ok=True)
    return os.path.join(STATE, name)


def load(name):
    with open(path(name)) as f:
        return json.load(f)


def save(name, obj):
    with open(path(name), "w") as f:
        json.dump(obj, f, indent=1)


def http(method, url, body=None, headers=None, form=False):
    h = {"User-Agent": UA, "Accept": "application/json"}
    h.update(headers or {})
    data = None
    if body is not None:
        if form:
            data = urllib.parse.urlencode(body).encode()
            h["Content-Type"] = "application/x-www-form-urlencoded"
        else:
            data = json.dumps(body).encode()
            h["Content-Type"] = "application/json"
    req = urllib.request.Request(url, data=data, headers=h, method=method)
    try:
        with urllib.request.urlopen(req, timeout=30) as r:
            raw = r.read()
            return r.status, (json.loads(raw) if raw.strip() else None)
    except urllib.error.HTTPError as e:
        raw = e.read()
        try:
            return e.code, json.loads(raw)
        except Exception:
            return e.code, raw.decode(errors="replace")[:500]


def config():
    _, disc = http("GET", DISCOVER)
    cp = next(c for c in disc["CP"] if c["region"].upper() == "EU")
    _, sso = http("GET", cp[cp.get("UseSSOConfiguration", "Auth0SSOConfiguration")])
    sso["server"].pop("server_certs", None)
    base = "https://" + sso["server"]["hostname"]
    return {"cp": cp, "sso": sso, "auth": base}


def b64url(b):
    return base64.urlsafe_b64encode(b).rstrip(b"=").decode()


def cmd_start(_):
    cfg = config()
    verifier = b64url(secrets.token_bytes(48))
    challenge = b64url(hashlib.sha256(verifier.encode()).digest())
    c = cfg["sso"]["client"]
    q = {
        "client_id": c["client_id"], "response_type": "code", "scope": c["scope"], "audience": c["audience"],
        "redirect_uri": c["redirect_uri"], "code_challenge": challenge, "code_challenge_method": "S256",
        "state": b64url(secrets.token_bytes(12)),
        # form_post: Auth0 answers with a page whose form carries the code to the app's scheme; on a desktop the
        # submit goes nowhere and the code stays readable in that page (no redirect to catch)
        "response_mode": os.environ.get("CL216_RESPONSE_MODE", "form_post"),
    }
    save("pkce.json", {"verifier": verifier, "cfg": cfg, "state": q["state"]})
    print(cfg["auth"] + cfg["sso"]["system_endpoints"]["authorization_endpoint_path"] + "?" + urllib.parse.urlencode(q))


def store_tokens(tok, cfg):
    tok["expires_at"] = int(time.time()) + int(tok.get("expires_in", 0))
    tok["cfg"] = cfg
    save("login.json", tok)


def cmd_finish(args):
    s = load("pkce.json")
    arg = args[0]
    code = urllib.parse.parse_qs(urllib.parse.urlparse(arg).query).get("code", [arg])[0]
    cfg = s["cfg"]
    c = cfg["sso"]["client"]
    status, tok = http("POST", cfg["auth"] + cfg["sso"]["system_endpoints"]["token_endpoint_path"], {
        "grant_type": "authorization_code", "client_id": c["client_id"], "code": code,
        "redirect_uri": c["redirect_uri"], "code_verifier": s["verifier"],
    }, form=True)
    if status != 200:
        sys.exit(f"token: {status} {tok}")
    store_tokens(tok, cfg)
    print("signed in; access token for", tok.get("expires_in"), "s; refresh token:", "yes" if tok.get("refresh_token") else "no")


def token():
    t = load("login.json")
    if time.time() < t["expires_at"] - 60:
        return t
    cfg = t["cfg"]
    c = cfg["sso"]["client"]
    status, new = http("POST", cfg["auth"] + cfg["sso"]["system_endpoints"]["token_endpoint_path"], {
        "grant_type": "refresh_token", "client_id": c["client_id"], "refresh_token": t["refresh_token"],
    }, form=True)
    if status != 200:
        sys.exit(f"refresh: {status} {new}")
    new.setdefault("refresh_token", t["refresh_token"])
    print(f"[refreshed: access {new.get('expires_in')} s, refresh token rotated: {new['refresh_token'] != t['refresh_token']}]",
          file=sys.stderr)
    store_tokens(new, cfg)
    return load("login.json")


def auth_headers():
    return {"Authorization": "Bearer " + token()["access_token"]}


def cmd_me(_):
    t = token()
    status, me = http("GET", t["cfg"]["cp"]["baseUrlCareLink"] + "/users/me", headers=auth_headers())
    print(status, json.dumps(me, indent=1) if isinstance(me, dict) else me)


def fetch():
    t = token()
    cp = t["cfg"]["cp"]
    status, me = http("GET", cp["baseUrlCareLink"] + "/users/me", headers=auth_headers())
    if status != 200:
        sys.exit(f"users/me: {status} {me}")
    role = "carepartner" if "PARTNER" in (me.get("role") or "").upper() else "patient"
    body = {"username": me["username"], "role": role, "appVersion": APP_VERSION, "os": "android"}
    if role == "carepartner":
        _, links = http("GET", cp["baseUrlCareLink"] + "/links/patients", headers=auth_headers())
        body["patientId"] = links[0]["username"]
    t0 = time.time()
    status, data = http("POST", cp["baseUrlCumulus"] + "/display/message", body, headers=auth_headers())
    return status, data, me, round(time.time() - t0, 2)


def ts(s):
    if not s:
        return None
    try:
        return datetime.fromisoformat(s.replace("Z", "+00:00"))
    except ValueError:
        return None


def summary(d):
    p = d.get("patientData", d) if isinstance(d, dict) else {}
    sgs = sorted([s for s in p.get("sgs", []) if s.get("sg")], key=lambda s: s.get("timestamp") or s.get("datetime") or "")
    last = p.get("lastSG") or {}
    keys = ["lastSGTrend", "activeInsulin", "reservoirRemainingUnits", "reservoirLevelPercent", "pumpBatteryLevelPercent",
            "conduitBatteryLevel", "sensorDurationHours", "sensorDurationMinutes", "timeToNextCalibHours", "sensorState",
            "systemStatusMessage", "therapyAlgorithmState", "pumpCommunicationState", "gstCommunicationState",
            "lastConduitDateTime", "lastConduitUpdateServerDateTime", "medicalDeviceTime", "lastMedicalDeviceDataUpdateServerTime",
            "clientTimeZoneName", "sgBelowLimit", "averageSG", "timeInRange", "lastAlarm", "conduitSerialNumber",
            "medicalDeviceFamily", "pumpModelNumber", "sensorType", "bgUnits", "kind", "version"]
    out = {"lastSG": last, "sgs": len(sgs)}
    if sgs:
        out["sgSpan"] = [sgs[0].get("timestamp") or sgs[0].get("datetime"), sgs[-1].get("timestamp") or sgs[-1].get("datetime")]
    for k in keys:
        if k in p:
            out[k] = p[k]
    out["otherKeys"] = sorted(k for k in p if k not in keys and k not in ("sgs", "lastSG"))
    return out


def cmd_data(_):
    status, data, me, secs = fetch()
    stamp = datetime.now().strftime("%Y%m%d-%H%M%S")
    save(f"data-{stamp}.json", {"status": status, "me": me, "data": data})
    print("display/message:", status, f"({secs} s)")
    print(json.dumps(summary(data), indent=1, default=str) if isinstance(data, dict) else data)


def cmd_watch(args):
    minutes = float(args[0]) if args else 30
    end = time.time() + minutes * 60
    seen = None
    while time.time() < end:
        try:
            status, data, _, secs = fetch()
            p = data.get("patientData", data) if isinstance(data, dict) else {}
            last = p.get("lastSG") or {}
            stamp = last.get("timestamp") or last.get("datetime")
            now = datetime.now(timezone.utc)
            if stamp != seen:
                seen = stamp
                t = ts(stamp)
                if t and not t.tzinfo:  # pump local time, no zone: read it as this computer's zone
                    t = t.astimezone()
                srv = p.get("lastConduitUpdateServerDateTime")
                upload = round(srv / 1000 - t.timestamp()) if t and srv else None
                delay = round((now - t).total_seconds()) if t else None
                print(now.astimezone().strftime("%H:%M:%S"), "status", status, "lastSG", last.get("sg"), stamp,
                      "trend", p.get("lastSGTrend"), "IOB", (p.get("activeInsulin") or {}).get("amount"),
                      "upload_s", upload, "seen_after_s", delay, flush=True)
                save(f"watch-{now.strftime('%H%M%S')}.json", data)
        except SystemExit as e:
            print("error", e, flush=True)
        time.sleep(60)


def cmd_refresh(_):
    """Refresh now, whatever the access token's age (E2: does an older session survive a newer sign-in?)."""
    t = load("login.json")
    cfg = t["cfg"]
    c = cfg["sso"]["client"]
    status, new = http("POST", cfg["auth"] + cfg["sso"]["system_endpoints"]["token_endpoint_path"], {
        "grant_type": "refresh_token", "client_id": c["client_id"], "refresh_token": t["refresh_token"],
    }, form=True)
    print("refresh:", status, (new.get("error"), new.get("error_description")) if isinstance(new, dict) and status != 200 else "ok")
    if status == 200:
        new.setdefault("refresh_token", t["refresh_token"])
        store_tokens(new, cfg)


def cmd_revoke(_):
    t = load("login.json")
    cfg = t["cfg"]
    status, body = http("POST", cfg["auth"] + cfg["sso"]["system_endpoints"]["token_revocation_endpoint_path"], {
        "client_id": cfg["sso"]["client"]["client_id"], "token": t["refresh_token"],
    }, form=True)
    print("revoke:", status, body or "")
    if status == 200:
        os.remove(path("login.json"))


if __name__ == "__main__":
    cmds = {"start": cmd_start, "finish": cmd_finish, "me": cmd_me, "data": cmd_data, "watch": cmd_watch,
            "revoke": cmd_revoke, "refresh": cmd_refresh}
    if len(sys.argv) < 2 or sys.argv[1] not in cmds:
        sys.exit(__doc__)
    cmds[sys.argv[1]](sys.argv[2:])
