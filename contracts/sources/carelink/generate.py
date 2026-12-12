# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# Writes the CareLink fixtures of the MiniMed source (python3 -I generate.py): discovery.json, auth.json, calls.json,
# display.json, poll.json. docs/51 "Contracts", docs/49 "CareLink".
# The answers are synthetic, shaped like CareLink's (field names from the spike cl216.py and the bridges docs/49
# cites; every id, name, token and client id here is made up). Field names not seen live yet are marked in the
# _about (docs/51 E5 confirms them with tools/carelink-probe). The rules below are THE reference both apps implement
# (Android :core:data carelink/CareLinkParse, CareLinkAuth; Mac SukraraCore CareLink); change a rule or a case here,
# run it, review the diff.
import base64
import hashlib
import json
import math
import os
import re
import uuid
from datetime import datetime, timezone
from urllib.parse import parse_qsl, urlsplit

HERE = os.path.dirname(os.path.abspath(__file__))
NOW = 1797106800  # 2026-12-12 20:20:00 UTC
NS = uuid.UUID(bytes=b"SukraraCareLink!")  # the v5 namespace of CareLink treatment ids


def dump(name, obj):
    with open(os.path.join(HERE, name), "w", encoding="utf-8") as f:
        json.dump(obj, f, ensure_ascii=False, indent=1)
        f.write("\n")


# ================================================================== discovery.json

DISCOVER = {"eu": "https://clcloud.minimed.eu/connect/carepartner/v13/discover/android/3.6",
            "us": "https://clcloud.minimed.com/connect/carepartner/v13/discover/android/3.6"}
HOSTS = ["minimed.eu", "minimed.com"]  # every host a discovery answer names is one of these or a subdomain


def cp(region, tld, sso="Auth0SSOConfiguration"):
    return {
        "region": region,
        "baseUrlCareLink": f"https://carelink.minimed.{tld}/api/carepartner/v2",
        "baseUrlCumulus": f"https://clcloud.minimed.{tld}/connect/carepartner/v13",
        "Auth0SSOConfiguration": f"https://clcloud.minimed.{tld}/connect/carepartner/v13/sso/auth0_sso_config_v1.json",
        "UseSSOConfiguration": sso,
    }


ANSWER = {
    "supportedCountries": [{"ES": {"region": "EU"}}, {"DE": {"region": "EU"}}, {"GB": {"region": "EU"}},
                           {"US": {"region": "US"}}, {"PR": {"region": "US"}}],
    "CP": [cp("EU", "eu"), cp("US", "com")],
}


def sso_config(tld, audience):
    return {
        "server": {"hostname": f"carelink-login.minimed.{tld}", "port": 443, "prefix": ""},
        "client": {"client_id": "SYNTHETIC-public-client-0001", "scope": "profile openid offline_access",
                   "audience": audience, "redirect_uri": "com.medtronic.carepartner:/sso"},
        "system_endpoints": {"authorization_endpoint_path": "/authorize", "token_endpoint_path": "/oauth/token",
                             "token_revocation_endpoint_path": "/oauth/revoke"},
    }


def host_ok(url):
    u = urlsplit(url or "")
    h = (u.hostname or "").lower()
    return u.scheme == "https" and any(h == d or h.endswith("." + d) for d in HOSTS)


def discover(answer, country):
    """The region for `country` (ISO, any case) and its endpoints; every URL https on an allowed host."""
    c = (country or "").upper()
    region = None
    for entry in answer.get("supportedCountries") or []:
        if c in entry:
            region = (entry[c] or {}).get("region")
    if region is None:
        return {"outcome": "unsupportedCountry"}
    found = [x for x in answer.get("CP") or [] if (x.get("region") or "").upper() == region.upper()]
    if not found:
        return {"outcome": "changed"}
    x = found[0]
    sso = x.get(x.get("UseSSOConfiguration") or "Auth0SSOConfiguration")
    urls = [x.get("baseUrlCareLink"), x.get("baseUrlCumulus"), sso]
    if any(u is None for u in urls):
        return {"outcome": "changed"}
    if not all(host_ok(u) for u in urls):
        return {"outcome": "badHost"}
    return {"outcome": "ok", "region": region, "careLink": urls[0], "cumulus": urls[1], "sso": urls[2]}


def sso(config):
    """The sign-in endpoints from the SSO config: https on an allowed host."""
    s, c, e = config.get("server") or {}, config.get("client") or {}, config.get("system_endpoints") or {}
    need = [s.get("hostname"), c.get("client_id"), c.get("redirect_uri"), e.get("authorization_endpoint_path"),
            e.get("token_endpoint_path")]
    if any(not x for x in need):
        return {"outcome": "changed"}
    base = "https://" + s["hostname"] + (s.get("prefix") or "")
    if not host_ok(base):
        return {"outcome": "badHost"}
    return {"outcome": "ok", "authorize": base + e["authorization_endpoint_path"],
            "token": base + e["token_endpoint_path"],
            "revoke": base + e["token_revocation_endpoint_path"] if e.get("token_revocation_endpoint_path") else None,
            "clientId": c["client_id"], "scope": c.get("scope") or "", "audience": c.get("audience") or "",
            "redirect": c["redirect_uri"]}


disc_cases = []


def D(name, answer, country, want):
    got = discover(answer, country)
    assert got["outcome"] == want, (name, got)
    disc_cases.append({"name": name, "answer": answer, "country": country, "expect": got})


D("Spain: the EU region", ANSWER, "ES", "ok")
D("a lower-case country", ANSWER, "de", "ok")
D("the US", ANSWER, "US", "ok")
D("a country CareLink doesn't serve", ANSWER, "AR", "unsupportedCountry")
D("no country (nothing picked yet)", ANSWER, "", "unsupportedCountry")
D("the region has no endpoints any more", {**ANSWER, "CP": [cp("US", "com")]}, "ES", "changed")
D("an endpoint on another host is refused", {**ANSWER, "CP": [{**cp("EU", "eu"), "baseUrlCumulus": "https://clcloud.minimed.eu.example.net/v13"}]}, "ES", "badHost")
D("plain http is refused", {**ANSWER, "CP": [{**cp("EU", "eu"), "baseUrlCareLink": "http://carelink.minimed.eu/api/carepartner/v2"}]}, "ES", "badHost")
D("a look-alike host is refused", {**ANSWER, "CP": [{**cp("EU", "eu"), "baseUrlCareLink": "https://evilminimed.eu/api"}]}, "ES", "badHost")
D("the SSO config named by UseSSOConfiguration", {**ANSWER, "CP": [{**cp("EU", "eu", "OtherSSO"), "OtherSSO": "https://clcloud.minimed.eu/connect/carepartner/v13/sso/other_v2.json"}]}, "ES", "ok")

sso_cases = []


def O(name, config, want):
    got = sso(config)
    assert got["outcome"] == want, (name, got)
    sso_cases.append({"name": name, "config": config, "expect": got})


EU_SSO = sso_config("eu", "carepartner.patient.ous")
O("the EU sign-in", EU_SSO, "ok")
O("the US sign-in", sso_config("com", "carepartner.patient.us"), "ok")
O("a sign-in host outside Medtronic's", {**EU_SSO, "server": {"hostname": "login.example.org", "port": 443, "prefix": ""}}, "badHost")
O("no client id: changed", {**EU_SSO, "client": {**EU_SSO["client"], "client_id": ""}}, "changed")

dump("discovery.json", {
    "_about": [
        "CareLink's discovery (docs/49 'CareLink' 1): GET 'discover' (public, no sign-in; the region by the person's",
        "country, schema source.careLinkCountry) -> the country's region in 'supportedCountries' (a list of one-key",
        "objects, the key an upper-case ISO code), that region's entry in 'CP' (region compared ignoring case): its",
        "'baseUrlCareLink' (users/me, links/patients), 'baseUrlCumulus' (display/message) and the SSO config named by its",
        "'UseSSOConfiguration' (default 'Auth0SSOConfiguration'). Every URL must be https on 'hosts' (the host itself or",
        "a subdomain; a look-alike is not); else 'badHost', never followed. Outcomes: ok, unsupportedCountry (not in the",
        "list: the person picks another country), changed (a field gone: Medtronic changed it, said like 'retired'),",
        "badHost. 'sso' = the SSO config (GET, public) -> the sign-in endpoints: https://<hostname><prefix><path>, the",
        "public client (no secret), scope, audience and redirect. The client id here is synthetic; the apps take the one",
        "the config gives. Paths and field names as measured on 2026-12-12 (EU); the US entry is shaped the same (E5)."
    ],
    "discover": DISCOVER,
    "hosts": HOSTS,
    "cases": disc_cases,
    "sso": sso_cases,
})


# ================================================================== auth.json

def b64url(b):
    return base64.urlsafe_b64encode(b).rstrip(b"=").decode()


def challenge(verifier):
    return b64url(hashlib.sha256(verifier.encode("ascii")).digest())


def authorize(s, verifier, state):
    """The sign-in page's URL: its base and query parameters (compared as parameters, not as a string)."""
    return {"base": s["authorize"], "params": {
        "client_id": s["clientId"], "response_type": "code", "scope": s["scope"], "audience": s["audience"],
        "redirect_uri": s["redirect"], "code_challenge": challenge(verifier), "code_challenge_method": "S256",
        "state": state, "response_mode": "query"}}


def redirect(url, redirect_uri, state):
    """What the browser came back with. Only the redirect URI's own scheme and path are ours ('notOurs': let the
    page load); then error= -> refused, the state must match (stateMismatch: a forged or stale answer), a code ->
    ok."""
    want = urlsplit(redirect_uri)
    u = urlsplit(url)
    if u.scheme.lower() != want.scheme.lower() or u.path != want.path:
        return {"outcome": "notOurs"}
    q = dict(parse_qsl(u.query, keep_blank_values=True))
    if "error" in q:
        return {"outcome": "refused", "error": q["error"], "description": q.get("error_description")}
    if q.get("state") != state:
        return {"outcome": "stateMismatch"}
    if not q.get("code"):
        return {"outcome": "noCode"}
    return {"outcome": "ok", "code": q["code"]}


def token(code, body, now, old_refresh=None, retry_after=None):
    """A token answer (the code's, or a refresh) -> what is stored, or the outcome. A refresh answer without a
    refresh_token keeps the old one; a rotated one replaces it (stored before the access token is used)."""
    if code == 200:
        if not isinstance(body, dict) or not body.get("access_token"):
            return {"outcome": "changed"}
        refresh = body.get("refresh_token") or old_refresh
        if not refresh:
            return {"outcome": "changed"}
        return {"outcome": "ok", "access": body["access_token"], "refresh": refresh,
                "rotated": old_refresh is not None and refresh != old_refresh,
                "expiresAt": now + int(body.get("expires_in") or 0)}
    if code in (400, 401, 403):
        return {"outcome": "signedOut"}
    if code == 429:
        return {"outcome": "rateLimited", "retryAfter": retry_after}
    if code >= 500:
        return {"outcome": "server"}
    return {"outcome": "changed"}


VERIFIER = "c3ludGhldGljLXZlcmlmaWVyLWZvci1zdWtyYXJhLWNhcmVsaW5rLXRlc3RzLTAx"  # 64 chars, unreserved
STATE = "c3ludGhldGljLXN0YXRl"
EU = sso(EU_SSO)
auth = {"authorize": [], "redirect": [], "token": [], "refresh": []}
auth["authorize"].append({"name": "the EU sign-in page", "sso": EU, "verifier": VERIFIER, "state": STATE,
                          "expect": authorize(EU, VERIFIER, STATE)})
REDIR = EU["redirect"]


def R(name, url, want):
    got = redirect(url, REDIR, STATE)
    assert got["outcome"] == want, (name, got)
    auth["redirect"].append({"name": name, "url": url, "state": STATE, "redirect": REDIR, "expect": got})


R("the code comes back", f"com.medtronic.carepartner:/sso?code=SYNTHETIC-code-1&state={STATE}", "ok")
R("the parameters in another order", f"com.medtronic.carepartner:/sso?state={STATE}&code=SYNTHETIC-code-2", "ok")
R("the person cancelled", "com.medtronic.carepartner:/sso?error=access_denied&error_description=User%20cancelled&state=" + STATE, "refused")
R("another state: refused", "com.medtronic.carepartner:/sso?code=SYNTHETIC-code-3&state=other", "stateMismatch")
R("no state", "com.medtronic.carepartner:/sso?code=SYNTHETIC-code-4", "stateMismatch")
R("no code", f"com.medtronic.carepartner:/sso?state={STATE}", "noCode")
R("the sign-in page itself loading: not ours", "https://carelink-login.minimed.eu/u/login?state=x", "notOurs")
R("another app's scheme: not ours", f"com.example.other:/sso?code=x&state={STATE}", "notOurs")


def K(kind, name, code, body, want, old=None, retry_after=None):
    got = token(code, body, NOW, old, retry_after)
    assert got["outcome"] == want, (name, got)
    auth[kind].append({"name": name, "code": code, "body": body, "oldRefresh": old, "retryAfter": retry_after,
                       "now": NOW, "expect": got})


TOK = {"access_token": "SYNTHETIC.access.1", "refresh_token": "SYNTHETIC-refresh-1", "id_token": "SYNTHETIC.id.1",
       "scope": "openid profile offline_access", "expires_in": 10800, "token_type": "Bearer"}
K("token", "the code swapped: 3 h access, a refresh token", 200, TOK, "ok")
K("token", "no refresh token (offline_access refused): can't stay signed in", 200, {**TOK, "refresh_token": None}, "changed")
K("token", "the code refused (used twice, or too old)", 403, {"error": "invalid_grant", "error_description": "Invalid authorization code"}, "signedOut")
K("token", "the sign-in service down", 503, None, "server")
K("refresh", "rotated: the new refresh token replaces the old one", 200, {**TOK, "access_token": "SYNTHETIC.access.2", "refresh_token": "SYNTHETIC-refresh-2"}, "ok", old="SYNTHETIC-refresh-1")
K("refresh", "not rotated: the old refresh token stays", 200, {"access_token": "SYNTHETIC.access.3", "expires_in": 10800, "token_type": "Bearer"}, "ok", old="SYNTHETIC-refresh-2")
K("refresh", "a reused or revoked refresh token: signed out", 403, {"error": "invalid_grant", "error_description": "Unknown or invalid refresh token."}, "signedOut", old="SYNTHETIC-refresh-1")
K("refresh", "too many refreshes: wait", 429, {"error": "too_many_requests"}, "rateLimited", old="SYNTHETIC-refresh-2", retry_after=120)
K("refresh", "the sign-in service down: try later, keep the token", 502, None, "server", old="SYNTHETIC-refresh-2")

dump("auth.json", {
    "_about": [
        "CareLink's sign-in (docs/51 D5, docs/49 'CareLink' 2-3): Auth0, authorization code + PKCE S256, the public",
        "client of the SSO config, in the system browser (Android Auth Tab / WebView, Mac ASWebAuthenticationSession /",
        "WKWebView), never a password in Sukrara. 'authorize' = the sign-in page: 'base' and 'params' (compare the",
        "parameters, not the string: encoders differ); code_challenge = base64url(SHA-256(verifier)), no padding;",
        "response_mode=query (form_post stops on a desktop, docs/49). 'redirect' = a URL the browser opens -> notOurs",
        "(another scheme or path: let it load), refused ('error': the person cancelled or Medtronic refused; nothing",
        "saved), stateMismatch, noCode, ok (the code). 'token' / 'refresh' = POST token -> what is stored: access, refresh",
        "(a refresh answer without one keeps the old; 'rotated' = a new one, written to the secret before the access",
        "token is used, every refresh through one lock: a reused refresh token revokes the session), expiresAt = now +",
        "expires_in; or the outcome: signedOut (400 / 401 / 403: sign in again), rateLimited (429, Retry-After),",
        "server (5xx: keep the token, try later), changed (an answer without what is needed). A lost refresh answer is",
        "retried once at once, else signedOut (docs/51 'Tokens')."
    ],
    **auth,
})


# ================================================================== calls.json

APP_VERSION = "3.8.0"
OS = "android"


def role(me):
    r = (me or {}).get("role") or ""
    up = r.upper()
    if "PARTNER" in up:
        return "carepartner"
    if "PATIENT" in up:
        return "patient"
    return None


def me_case(code, body):
    if code != 200:
        return call(code, body)
    rl = role(body)
    if rl is None or not body.get("username"):
        return {"outcome": "changed"}
    return {"outcome": "ok", "role": rl, "username": body["username"], "country": body.get("country")}


def pick(patients, saved):
    """A care partner's patient: the saved one while still linked (else gone), the only one, several = choose,
    none = notShared."""
    names = [p["username"] for p in patients if (p.get("status") or "ACTIVE").upper() == "ACTIVE"]
    if saved:
        return {"pick": saved} if saved in names else {"pick": None, "why": "gone"}
    if len(names) == 1:
        return {"pick": names[0]}
    if not names:
        return {"pick": None, "why": "none"}
    return {"pick": None, "why": "choose", "choices": names}


def display_body(r, username, patient=None):
    b = {"username": username, "role": "carepartner" if r == "carepartner" else "patient", "appVersion": APP_VERSION,
         "os": OS}
    if r == "carepartner":
        b["patientId"] = patient
    return b


def call(code, body, refreshed=False, retry_after=None):
    """Any call's answer -> its outcome. 401 -> refresh once and ask again ('refresh'); 401 after a refresh ->
    signedOut. 403 'Upgrade application' -> retired; other 403 -> signedOut."""
    if code == 200:
        return {"outcome": "ok"}
    if code == 401:
        return {"outcome": "signedOut" if refreshed else "refresh"}
    if code == 403:
        text = json.dumps(body) if not isinstance(body, str) else body
        return {"outcome": "retired" if "upgrade application" in (text or "").lower() else "signedOut"}
    if code == 429:
        return {"outcome": "rateLimited", "retryAfter": retry_after}
    if code == 404:
        return {"outcome": "retired"}
    if code >= 500:
        return {"outcome": "server"}
    return {"outcome": "changed"}


calls = {"me": [], "patients": [], "body": [], "display": []}


def M(name, code, body, want):
    got = me_case(code, body)
    assert got["outcome"] == want, (name, got)
    calls["me"].append({"name": name, "code": code, "body": body, "expect": got})


M("the wearer's own login (outside the US)", 200, {"role": "PATIENT_OUS", "username": "wearer_a", "country": "ES", "firstName": "Alex", "lastName": "Example"}, "ok")
M("the wearer's own login (US)", 200, {"role": "PATIENT", "username": "wearer_b", "country": "US"}, "ok")
M("a care partner account (outside the US)", 200, {"role": "CARE_PARTNER_OUS", "username": "partner_c", "country": "ES"}, "ok")
M("a care partner account (US)", 200, {"role": "CARE_PARTNER", "username": "partner_d", "country": "US"}, "ok")
M("a role Sukrara doesn't know", 200, {"role": "CLINICIAN", "username": "x"}, "changed")
M("the token no longer valid", 401, None, "refresh")


def P(name, patients, saved):
    calls["patients"].append({"name": name, "answer": patients, "saved": saved, "expect": pick(patients, saved)})


PA = {"username": "wearer_a", "firstName": "Alex", "lastName": "Example", "status": "ACTIVE"}
PB = {"username": "wearer_e", "firstName": "Leo", "lastName": "Example", "status": "ACTIVE"}
P("one patient: it", [PA], None)
P("two patients: choose", [PA, PB], None)
P("the saved one still linked", [PA, PB], "wearer_e")
P("the saved one removed this care partner: gone (pick again)", [PA], "wearer_e")
P("no patient (the wearer hasn't accepted yet, or removed it): none", [], None)
P("a pending link doesn't count", [{**PB, "status": "PENDING"}], None)
calls["body"].append({"name": "the wearer's own", "role": "patient", "username": "wearer_a", "patient": None,
                      "expect": display_body("patient", "wearer_a")})
calls["body"].append({"name": "a care partner: the patient picked", "role": "carepartner", "username": "partner_c",
                      "patient": "wearer_e", "expect": display_body("carepartner", "partner_c", "wearer_e")})


def X(name, code, body, want, refreshed=False, retry_after=None):
    got = call(code, body, refreshed, retry_after)
    assert got["outcome"] == want, (name, got)
    calls["display"].append({"name": name, "code": code, "body": body, "refreshed": refreshed,
                             "retryAfter": retry_after, "expect": got})


X("the data", 200, {"metadata": {}, "patientData": {}}, "ok")
X("the access token expired: refresh once and ask again", 401, None, "refresh")
X("401 again after the refresh: signed out", 401, None, "signedOut", refreshed=True)
X("Medtronic refuses this app version", 403, {"message": "Upgrade application"}, "retired")
X("forbidden otherwise (the care partner link removed): signed out", 403, {"message": "Forbidden"}, "signedOut")
X("asked to wait", 429, None, "rateLimited", retry_after=600)
X("the endpoint gone", 404, None, "retired")
X("CareLink down (a release, an outage)", 503, None, "server")
X("an answer that isn't CareLink's", 302, None, "changed")

dump("calls.json", {
    "_about": [
        "CareLink's calls after the sign-in (docs/49 'CareLink' 4-5), each with 'Authorization: Bearer <access>'. 'me' =",
        "GET {careLink}/users/me -> the role (one containing PARTNER = carepartner, else one containing PATIENT =",
        "patient, else changed), the username and country. 'patients' = a care partner's GET {careLink}/links/patients",
        "-> whose glucose: the saved one (schema source.careLinkPatient) while still linked and ACTIVE (else gone: pick",
        "again), the only one, several = choose (Whose glucose?), none = notShared (the wearer accepts the care partner in",
        "MiniMed Mobile, docs/51 J5). 'body' = POST {cumulus}/display/message's JSON body ('appVersion' and 'os' from",
        "poll.json 'headers'; a care partner adds 'patientId'). 'display' = any call's answer -> its outcome: ok; 401 ->",
        "refresh (once, then ask again; 401 after it -> signedOut); 403 with 'Upgrade application' -> retired (health",
        "'stopped'); another 403 -> signedOut; 429 -> rateLimited; 404 -> retired; 5xx -> server (health",
        "'unreachable'); anything else -> changed. Redirects are never followed."
    ],
    **calls,
})


# ================================================================== display.json

def naive(s):
    """A pump-local time with no zone ('2026-12-12T20:14:00', optional '.000' and a trailing Z ignored) read as if UTC:
    seconds."""
    if not s:
        return None
    s = s.rstrip("Z")
    if "." in s:
        s = s.split(".")[0]
    try:
        return int(datetime.strptime(s, "%Y-%m-%dT%H:%M:%S").replace(tzinfo=timezone.utc).timestamp())
    except ValueError:
        return None


def stamp(t):
    return datetime.fromtimestamp(t, timezone.utc).strftime("%Y-%m-%dT%H:%M:%S")


TREND = {"NONE": 0.0, "UP": 1.5, "DOWN": -1.5, "UP_DOUBLE": 2.5, "DOWN_DOUBLE": -2.5, "UP_TRIPLE": 3.5,
         "DOWN_TRIPLE": -3.5}
NEW_SENSOR_S = 3600
SENSOR = {"WARM_UP": "warming", "CHANGE_SENSOR": "ended", "SENSOR_END_OF_LIFE": "ended", "NO_ERROR_MESSAGE": "active",
          "UNKNOWN": None}


NUMBER = re.compile(r"-?[0-9]+(\.[0-9]+)?")


def num(v):
    """A marker's value: a JSON number or a decimal string ('0.2', '-1', '20.0'; nothing else: no exponent, no spaces),
    never a boolean -> float; anything else None."""
    if isinstance(v, bool):
        return None
    if isinstance(v, (int, float)):
        return float(v)
    if isinstance(v, str) and NUMBER.fullmatch(v):
        return float(v)
    return None


def tid(kind, pump_stamp):
    return str(uuid.uuid5(NS, f"carelink:{kind}:{pump_stamp}"))


def parse(payload, prev_sensor=None):
    """display/message's answer -> readings, treatments, the sensor, the pump snapshot."""
    p = payload.get("patientData") or {}
    server = p.get("lastConduitUpdateServerDateTime")
    conduit = naive(p.get("lastConduitDateTime"))
    if not server or conduit is None:
        return {"outcome": "noAnchor"}
    offset = int(math.floor((server / 1000 - conduit) / 60 + 0.5)) * 60
    last = p.get("lastSG") or {}
    last_t = naive(last.get("timestamp") or last.get("datetime"))
    blank = not last.get("sg") or last_t is None
    rate = TREND.get(p.get("lastSGTrend"))
    readings = []
    for s in p.get("sgs") or []:
        t = naive(s.get("timestamp") or s.get("datetime"))
        sg = s.get("sg")
        if t is None or not isinstance(sg, (int, float)) or sg <= 0:
            continue
        mgdl = int(sg)
        r = rate if (not blank and t == last_t and 40 <= mgdl <= 400) else None
        if mgdl < 40:
            mgdl, r = 39, None
        elif mgdl > 400:
            mgdl, r = 401, None
        readings.append([t + offset, mgdl, r])
    readings.sort()
    treatments = []
    for m in p.get("markers") or []:
        kind = m.get("type")
        ps = m.get("timestamp") or m.get("dateTime")
        t = naive(ps)
        if t is None:
            continue
        v = (m.get("data") or {}).get("dataValues") or {}
        if kind == "INSULIN":
            if v.get("activationType") in ("AUTOCORRECTION", "AUTO_BASAL"):
                continue  # D4: automatic doses are not imported (they would mute highs all day)
            units = num(v.get("deliveredFastAmount"))
            if units is None or units <= 0:
                continue
            programmed = num(v.get("programmedFastAmount"))
            treatments.append({"id": tid("INSULIN", ps), "t": t + offset, "kind": "rapid", "units": units,
                               "programmed": programmed if programmed != units else None})
        elif kind == "MEAL":
            grams = num(v.get("amount"))
            if grams is not None and grams > 0:
                treatments.append({"id": tid("MEAL", ps), "t": t + offset, "kind": "carbs", "grams": grams})
    treatments.sort(key=lambda x: (x["t"], x["kind"]))
    state = SENSOR.get(p.get("sensorState"), "message") if p.get("sensorState") else None
    left_min = p.get("sensorDurationMinutes")
    left_h = p.get("sensorDurationHours")
    sensor = None
    if not blank and (isinstance(left_min, int) and left_min >= 0 or isinstance(left_h, int) and left_h >= 0):
        left = left_min * 60 if isinstance(left_min, int) and left_min >= 0 else left_h * 3600
        end = server // 1000 + left
        if prev_sensor and abs(end - prev_sensor["end"]) <= NEW_SENSOR_S:
            sid = prev_sensor["id"]
        else:
            sid = f"carelink-{end}"
        sensor = {"id": sid, "end": end, "state": state}
    ai = p.get("activeInsulin") or {}
    pump = None if blank else {
        "iob": ai.get("amount") if isinstance(ai.get("amount"), (int, float)) and ai.get("amount") >= 0 else None,
        "smartGuard": (p.get("therapyAlgorithmState") or {}).get("autoModeShieldState"),
        "reservoir": p.get("reservoirRemainingUnits"),
        "pumpBattery": p.get("pumpBatteryLevelPercent"),
        "phoneBattery": p.get("conduitBatteryLevel"),
        "lastAlarm": (p.get("lastAlarm") or {}).get("type") if p.get("lastAlarm") else None,
    }
    return {"outcome": "ok", "offset_s": offset, "blank": blank, "lastUpload": server // 1000,
            "readings": readings, "treatments": treatments, "sensor": sensor, "sensorState": state, "pump": pump}


TZ = 3600  # the pump's clock: Spain in winter (UTC+1)
GRID = NOW - 360  # the newest sensor reading on the pump's grid (20:14:00 UTC)


def payload(n=12, blank_last=0, trend="UP", sensor_state="NO_ERROR_MESSAGE", left_min=14430, markers=(),
            upload_lag=84, skew=0, extra=None, server_dt=None):
    """A synthetic display/message answer: n readings 5 min apart up to GRID (pump-local = UTC+1 + skew), the last
    `blank_last` blank (sg 0, MiniMed Mobile offline), uploaded `upload_lag` s after the newest."""
    sgs = []
    for i in range(n):
        t = GRID - (n - 1 - i) * 300
        sg = 100 + 3 * i
        if i >= n - blank_last:
            sgs.append({"sg": 0, "timestamp": stamp(t + TZ + skew), "sensorState": "NO_ERROR_MESSAGE", "isBackfill": False})
        else:
            sgs.append({"sg": sg, "timestamp": stamp(t + TZ + skew), "sensorState": "NO_ERROR_MESSAGE", "isBackfill": False})
    good = [s for s in sgs if s["sg"]]
    upload = GRID - blank_last * 300 + upload_lag
    pd = {
        "lastConduitDateTime": stamp(upload + TZ + skew) + ".000",
        "lastConduitUpdateServerDateTime": (server_dt if server_dt is not None else upload) * 1000 + 412,
        "sgs": sgs,
        "lastSG": ({"sg": good[-1]["sg"], "timestamp": good[-1]["timestamp"]} if not blank_last else {"sg": 0}),
        "lastSGTrend": trend if not blank_last else "NONE",
        "activeInsulin": {"amount": 1.25 if not blank_last else -1, "datetime": stamp(upload + TZ + skew)},
        "sensorState": sensor_state if not blank_last else "UNKNOWN",
        "sensorDurationHours": left_min // 60 if left_min is not None else None,
        "sensorDurationMinutes": left_min,
        "conduitInRange": not blank_last, "conduitMedicalDeviceInRange": not blank_last,
        "conduitSensorInRange": not blank_last, "pumpCommunicationState": not blank_last,
        "reservoirRemainingUnits": 0 if blank_last else 142, "pumpBatteryLevelPercent": 0 if blank_last else 75,
        "conduitBatteryLevel": 0 if blank_last else 64,
        "therapyAlgorithmState": {"autoModeShieldState": "AUTO_BASAL" if not blank_last else "SAFE_BASAL"},
        "lastAlarm": None,
        "markers": list(markers),
    }
    if extra:
        pd.update(extra)
    return {"metadata": {"kind": "SYNTHETIC"}, "patientData": pd}


def mk(kind, t, resources=None, **values):
    """A marker as display/message v13 sends it (seen live 2026-12-13): its values under data.dataValues, most of them
    numeric strings, the app's display texts under data.resourceValues, then 'views'."""
    return {"type": kind, "timestamp": stamp(t + TZ), "displayTime": stamp(t + TZ),
            "data": {"dataValues": values, "resourceValues": resources or {}}, "views": []}


def meal_texts(g):
    return {"LS_Grams": [g], "LS_CarbsWithValue": [g], "LS_CarbsEnteredWithValue": [f"{float(g):.1f}"], "LS_Meal": []}


disp = []


def Y(name, body, prev=None, check=None):
    got = parse(body, prev)
    if check:
        check(got)
    disp.append({"name": name, "previousSensor": prev, "payload": body, "expect": got})


def ok_anchor(g):
    assert g["offset_s"] == -TZ and g["readings"][-1][0] == GRID and g["readings"][-1][2] == 1.5, g


Y("an hour of readings, the pump an hour ahead of UTC: times anchored, the trend on the newest", payload(), check=ok_anchor)
Y("the pump's clock 20 s fast: the anchor rounds to whole minutes (stable across polls)", payload(skew=20, upload_lag=70),
  check=lambda g: g["offset_s"] == -TZ and g["readings"][-1][0] == GRID + 20)
Y("the offline-blank payload: no new readings, the last upload's time, nothing read as 0 mg/dL",
  payload(blank_last=3), check=lambda g: g["blank"] and len(g["readings"]) == 9 and g["pump"] is None and g["sensor"] is None)
Y("a new sensor warming up", payload(sensor_state="WARM_UP", left_min=21570), check=lambda g: g["sensorState"] == "warming")
Y("the sensor's end moved by a minute: the same sensor", payload(left_min=14429),
  prev={"id": f"carelink-{GRID + 84 + 14430 * 60}", "end": GRID + 84 + 14430 * 60},
  check=lambda g: g["sensor"]["id"] == f"carelink-{GRID + 84 + 14430 * 60}")
Y("the sensor's end jumped by days: a new sensor, a new id", payload(left_min=21000),
  prev={"id": f"carelink-{GRID + 84 + 600 * 60}", "end": GRID + 84 + 600 * 60},
  check=lambda g: g["sensor"]["id"] == f"carelink-{GRID + 84 + 21000 * 60}")
Y("the sensor ended (CHANGE_SENSOR)", payload(sensor_state="CHANGE_SENSOR", left_min=0), check=lambda g: g["sensorState"] == "ended")
Y("a falling double arrow", payload(trend="DOWN_DOUBLE"), check=lambda g: g["readings"][-1][2] == -2.5)
Y("a trend Sukrara doesn't know: no rate", payload(trend="SIDEWAYS"), check=lambda g: g["readings"][-1][2] is None)
Y("LO and HI: below 40 and above 400", payload(n=2, extra={"sgs": [
    {"sg": 38, "timestamp": stamp(GRID - 300 + TZ), "sensorState": "NO_ERROR_MESSAGE", "isBackfill": False},
    {"sg": 402, "timestamp": stamp(GRID + TZ), "sensorState": "NO_ERROR_MESSAGE", "isBackfill": False}],
    "lastSG": {"sg": 402, "timestamp": stamp(GRID + TZ)}}),
  check=lambda g: [r[1] for r in g["readings"]] == [39, 401] and g["readings"][-1][2] is None)
Y("manual boluses and meals: read-only treatments; automatic doses and other markers skipped (D4)", payload(markers=[
    mk("INSULIN", GRID - 3000, insulinType="UNKNOWN", activationType="RECOMMENDED", programmedFastAmount="6.5",
       deliveredFastAmount="6.5", completed=True),
    mk("MEAL", GRID - 3000, resources=meal_texts("55"), amount=55.0),
    mk("INSULIN", GRID - 2400, insulinType="UNKNOWN", activationType="AUTOCORRECTION", programmedFastAmount="0.6",
       deliveredFastAmount="0.6", completed=True),
    mk("AUTO_BASAL_DELIVERY", GRID - 2100, bolusAmount="0.075", maxAutoBasalRate="0.7204"),
    mk("INSULIN", GRID - 1200, insulinType="UNKNOWN", activationType="MANUAL", programmedFastAmount="4.0",
       deliveredFastAmount="2.1", completed=False),
    mk("AUTO_MODE_STATUS", GRID - 900, autoModeOn=True),
    mk("LOW_GLUCOSE_SUSPENDED", GRID - 600, deliverySuspended=False),
    mk("A_TYPE_SUKRARA_DOESNT_KNOW", GRID - 300, amount="12"),
]), check=lambda g: [(x["kind"], x.get("units") or x.get("grams"), x.get("programmed")) for x in g["treatments"]]
  == [("carbs", 55, None), ("rapid", 6.5, None), ("rapid", 2.1, 4.0)])
Y("a meal's grams as a string and a bolus's units as numbers: read the same", payload(markers=[
    mk("INSULIN", GRID - 1800, insulinType="UNKNOWN", activationType="MANUAL", programmedFastAmount=3,
       deliveredFastAmount=3, completed=True),
    mk("MEAL", GRID - 1800, resources=meal_texts("20"), amount="20"),
]), check=lambda g: [(x["kind"], x.get("units") or x.get("grams"), x.get("programmed")) for x in g["treatments"]]
  == [("carbs", 20, None), ("rapid", 3, None)])
Y("values that aren't amounts: skipped (empty, words, a boolean, zero, an exponent, values outside data.dataValues)",
  payload(markers=[
      mk("INSULIN", GRID - 3300, activationType="MANUAL", programmedFastAmount="1.0", deliveredFastAmount=""),
      mk("INSULIN", GRID - 3000, activationType="MANUAL", programmedFastAmount="1.0", deliveredFastAmount="one"),
      mk("INSULIN", GRID - 2700, activationType="MANUAL", programmedFastAmount="1.0", deliveredFastAmount=True),
      mk("INSULIN", GRID - 2400, activationType="MANUAL", programmedFastAmount="1.0", deliveredFastAmount="0.0"),
      mk("MEAL", GRID - 2100, amount="1e2"),
      mk("MEAL", GRID - 1800, amount=0),
      {"type": "INSULIN", "timestamp": stamp(GRID - 1500 + TZ), "activationType": "MANUAL",
       "programmedFastAmount": 2.0, "deliveredFastAmount": 2.0, "completed": True},
      {"type": "MEAL", "timestamp": stamp(GRID - 1500 + TZ), "amount": 30},
  ]), check=lambda g: g["treatments"] == [])
Y("no anchor (no conduit time): nothing is placed", payload(extra={"lastConduitDateTime": None}),
  check=lambda g: g["outcome"] == "noAnchor")

dump("display.json", {
    "_about": [
        "CareLink's display/message answer -> what Sukrara keeps (docs/49 'What patientData held'). Times in it are the",
        "pump's local clock with no zone: each is read as if UTC ('naive', '.000' and a 'Z' ignored), then anchored with",
        "offset = (lastConduitUpdateServerDateTime / 1000 - naive(lastConduitDateTime)) rounded to whole minutes (half",
        "up), so a poll's upload delay never moves a reading (one source never merges with itself, dedup.json). Never",
        "the zone name. 'readings' = [t, mg/dL, rate] from 'sgs' (sg 0 or missing = no reading, never 0 mg/dL; < 40 ->",
        "LO 39, > 400 -> HI 401, no rate), sorted; the rate (mg/dL/min, D3) only on the reading at lastSG's time, from",
        "'lastSGTrend' ('trends'; unknown = none). 'blank' = lastSG has no sg or no time (MiniMed Mobile can't upload:",
        "the phone offline, the pump or sensor out of range): health noNewReadings since 'lastUpload' (the server time of",
        "the conduit's last upload, s); no sensor and no pump snapshot from it (its zeros mean nothing). 'sensor': the time",
        "left = sensorDurationMinutes, else sensorDurationHours (E5: confirm live), end = lastUpload + it; the id is",
        "'carelink-<end>' unless 'previousSensor''s end is within 'newSensor_s' (then its id: the same sensor);",
        "'sensorState' = 'sensorStates' (another value = 'message'). 'treatments' (D4) from 'markers', each one's values",
        "under data.dataValues (nowhere else), an amount a JSON number or a decimal string ('0.2'; no exponent, no",
        "spaces; anything else is no amount): INSULIN with deliveredFastAmount > 0 -> rapid ('programmed' when",
        "programmedFastAmount differs: a stopped bolus; 'completed' not read: a running bolus updates on the next read),",
        "except activationType AUTOCORRECTION / AUTO_BASAL; MEAL with amount > 0 -> carbs (grams); every other type",
        "(AUTO_BASAL_DELIVERY, AUTO_MODE_STATUS, LOW_GLUCOSE_SUSPENDED, ...) skipped. id = UUID v5 (namespace bytes",
        "'SukraraCareLink!') of 'carelink:<type>:<the marker's own timestamp text>', so a re-read never duplicates it.",
        "'pump' = the pump snapshot kept in the source's state, shown nowhere this round (docs/51 'Room for the pump",
        "round'): iob (activeInsulin.amount, -1 = none), SmartGuard's shield state, reservoir, batteries, the last alarm's",
        "type. 'noAnchor' = no conduit time: nothing is placed. Sensor field names: E5; the markers' shape was seen live",
        "on 2026-12-13 (a 780G, MiniMed Mobile; whether MEAL's amount comes as a number or a string isn't sure: both read)."
    ],
    "trends": TREND,
    "sensorStates": SENSOR,
    "newSensor_s": NEW_SENSOR_S,
    "namespace": "SukraraCareLink!",
    "cases": disp,
})


# ================================================================== poll.json

POLL = {"cadence_s": 300, "margin_s": 90, "margin_up_s": 10, "margin_max_s": 150, "min_s": 120, "slow_s": 900,
        "renewBefore_s": 300, "backoff_s": [60, 120, 300, 600], "rateLimited_min_s": 600, "retired_s": 3600}
HEADERS = {"appVersion": APP_VERSION, "os": OS, "discoverVersion": "3.6"}


def after(outcome, now, newest=None, fresh=False, margin=POLL["margin_s"], failures=0, notification_live=False,
          retry_after=None):
    """When to ask next (s, absolute; null = not until the person signs in again) and the margin to use.
    `fresh` = this answer brought a reading newer than the last one."""
    P_ = POLL
    if outcome == "ok":
        if notification_live:
            return {"next": now + P_["slow_s"], "margin": margin}
        if not fresh:
            margin = min(P_["margin_max_s"], margin + P_["margin_up_s"])
        if newest is not None and newest + P_["cadence_s"] + margin > now:
            return {"next": max(now + P_["min_s"], newest + P_["cadence_s"] + margin), "margin": margin}
        return {"next": now + P_["cadence_s"], "margin": margin}
    if outcome == "signedOut":
        return {"next": None, "margin": margin}
    if outcome == "retired":
        return {"next": now + P_["retired_s"], "margin": margin}
    if outcome == "rateLimited":
        return {"next": now + max(P_["rateLimited_min_s"], retry_after or 0), "margin": margin}
    b = P_["backoff_s"]
    return {"next": now + b[min(max(failures, 1), len(b)) - 1], "margin": margin}


def renew(expires_at, now):
    return expires_at - POLL["renewBefore_s"] <= now


pc = []


def Q(name, outcome, newest=None, fresh=True, margin=POLL["margin_s"], failures=0, live=False, retry_after=None):
    now = NOW
    got = after(outcome, now, None if newest is None else now + newest, fresh, margin, failures, live, retry_after)
    pc.append({"name": name, "outcome": outcome, "now": now, "newest": None if newest is None else now + newest,
               "fresh": fresh, "margin": margin, "failures": failures, "notificationLive": live,
               "retryAfter": retry_after, "expect": got})


Q("a new reading 84 s old: the next one is due 5 min after it, plus the margin", "ok", newest=-84)
Q("an answer right after the last one's upload: at least min_s from now", "ok", newest=-280)
Q("nothing new this time: the margin grows by 10 s", "ok", newest=-200, fresh=False)
Q("the margin stops at its maximum", "ok", newest=-200, fresh=False, margin=150)
Q("the newest 20 min old (MiniMed Mobile offline): every cadence", "ok", newest=-1200, fresh=False)
Q("no glucose at all yet: every cadence", "ok", newest=None, fresh=False)
Q("the notification is live: CareLink slows to slow_s (it only fills gaps)", "ok", newest=-84, live=True)
Q("no network, the first failure", "network", failures=1)
Q("CareLink down, the third failure", "server", failures=3)
Q("down for long: backoff stops at its last step", "server", failures=9)
Q("asked to wait, Retry-After shorter than the minimum", "rateLimited", retry_after=60)
Q("asked to wait, Retry-After longer", "rateLimited", retry_after=1800)
Q("Medtronic refuses this app version: try again in an hour", "retired")
Q("signed out: nothing until the person signs in again", "signedOut")
rc = [{"name": "the access token valid for 10 min: keep it", "expiresAt": NOW + 600, "now": NOW, "renew": renew(NOW + 600, NOW)},
      {"name": "5 min left: refresh first", "expiresAt": NOW + 300, "now": NOW, "renew": renew(NOW + 300, NOW)},
      {"name": "expired: refresh first", "expiresAt": NOW - 10, "now": NOW, "renew": renew(NOW - 10, NOW)}]

dump("poll.json", {
    "_about": [
        "When the CareLink channel asks (docs/51 'CareLink on Android', Mac CareLinkPoll). MiniMed Mobile uploads each",
        "reading about 80 s after the sensor's (docs/49), every 'cadence_s'. After an answer ('ok'): with the",
        "notification live, CareLink only fills gaps: next = now + slow_s. Else a timed poll: when the answer brought",
        "nothing newer ('fresh' false) the margin grows by margin_up_s up to margin_max_s (it starts at margin_s at",
        "sign-in and app start); next = max(now + min_s, newest + cadence_s + margin) while that is ahead, else now +",
        "cadence_s ('newest' = the newest reading's anchored time). Failures: network / server -> backoff_s by the",
        "failures in a row (the last step repeats); rateLimited -> max(rateLimited_min_s, Retry-After); retired ->",
        "retired_s; signedOut -> null (nothing until the person signs in again). 'renew' = the access token is refreshed",
        "before a call when it expires within renewBefore_s. 'headers' = what Sukrara says it is: display/message's",
        "'appVersion' (the server refuses < 3.7: 'Upgrade application') and 'os', and the discovery path's version",
        "(discovery.json 'discover')."
    ],
    **POLL,
    "headers": HEADERS,
    "cases": pc,
    "renew": rc,
})
