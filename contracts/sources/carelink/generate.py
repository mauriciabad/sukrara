# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# Writes the CareLink fixtures of the MiniMed source (python3 -I generate.py): discovery.json, auth.json, calls.json,
# display.json, pump.json, poll.json. docs/51 "Contracts", docs/49 "CareLink", docs/54 I2.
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


def dump(name, obj, indent=1):
    with open(os.path.join(HERE, name), "w", encoding="utf-8") as f:
        json.dump(obj, f, ensure_ascii=False, indent=indent)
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


AHEAD_S = 300  # an answer's reading or entry may be this far past the upload that brought it, never more
ZONE_STEP_S = 900  # the pump's clock and the phone's differ by whole quarter hours (time zones), plus drift
ZONE_SLACK_S = 180  # drift and upload delay left once that difference is rounded; more = set by hand, or unclear
SAME_CLOCK_S = 90  # an answer's clock this close to the last one's is the same clock (its rounding, its upload delay)
ZONE_MAX_S = 26 * 3600
PIN_KEEP_S = 26 * 3600  # CareLink's 24 hours, and some
SAME_ENTRY_S = 2  # a re-expressed stamp (a clock set to the second, 3601 s) lands within this of its first place
SLOT_S = 150  # a reading this close to a pinned one (another stamp) would take its 5-min slot: not its place
SINCE_SLACK_S = 600  # a stamp first seen now was written after the last answer's upload, give or take this
TWIN_MAX_S = 3 * 3600  # a stamp CareLink rewrote before the anchor shows the new clock: this far off its twin at most
ANCHORS_MAX = 4


def tid(kind, t):
    """A pump entry's id: UUID v5 of 'carelink:<type>:<its anchored epoch s>' (never its stamp text, which CareLink
    rewrites after a pump clock change)."""
    return str(uuid.uuid5(NS, f"carelink:{kind}:{t}"))


def record_id(kind, t):
    """A pump record's id as the hub stores it (contracts/pump/cases/store.json 'record'): SHA-256 of
    'minimed:<type>:<its anchored epoch s>', the first 16 bytes in hex."""
    return hashlib.sha256(f"minimed:{kind}:{t}".encode()).digest()[:16].hex()


def level(v, top):
    """A pump level (units, %): a number from 0 (up to `top`); CareLink's -1 and anything else = none."""
    if not isinstance(v, (int, float)) or isinstance(v, bool) or v < 0 or (top is not None and v > top):
        return None
    return v


def r1000(x):
    return int(math.floor(x * 1000 + 0.5))


LIMIT = re.compile(r"SG_(BELOW|ABOVE)_[0-9]+_MGDL")


def limit_of(state):
    """The sensor's LO (39) or HI (401) when that is what a sensorState says (SG_BELOW_40_MGDL, SG_ABOVE_400_MGDL; an
    older pump's SG_BELOW_50_MGDL), else None."""
    m = LIMIT.fullmatch(state) if isinstance(state, str) else None
    return (39 if m.group(1) == "BELOW" else 401) if m else None


def glucose_of(s):
    """An sgs entry's mg/dL (LO 39, HI 401), None = no reading: its number, else what its sensorState says. Below 40 and
    above 400 come without a number: sg 0 and the state."""
    sg = s.get("sg")
    if isinstance(sg, (int, float)) and not isinstance(sg, bool) and sg > 0:
        return 39 if sg < 40 else 401 if sg > 400 else int(sg)
    return limit_of(s.get("sensorState"))


def newest_of(p):
    """The pump's newest reading as (its stamp read as UTC, mg/dL), (None, None) = none: lastSG; where the answer's own
    sensorState says LO or HI, that at lastSG's time, or the last sgs entry that says so when it is newer."""
    last = p.get("lastSG") or {}
    t, v = naive(last.get("timestamp") or last.get("datetime")), glucose_of(last)
    now = limit_of(p.get("sensorState"))
    if now is not None:
        v = v if v is not None else now
        said = [x for x in (naive(s.get("timestamp") or s.get("datetime")) for s in p.get("sgs") or []
                            if glucose_of(s) == now) if x is not None]
        if said and (t is None or said[-1] > t):
            t, v = said[-1], now
    return (t, v) if t is not None and v is not None else (None, None)


def zone_diff(p, conduit_offset, server):
    """How far the pump's clock is from the phone's (s): the pump's own clock at its last status
    (medicalDeviceTime, ms of its local time read as UTC; else activeInsulin.datetime) against the server time that
    status came in (lastMedicalDeviceDataUpdateServerTime, else the conduit's), minus the phone's offset. Whole quarter
    hours (a time zone) when the rest is small (drift and delay). Else a pump ahead is ahead for sure, since a delay only
    makes it look behind: whole minutes of it (#315: 5 minutes ahead, its newest readings were in the future and the
    whole answer was left out). 0 when nothing tells, or a pump that looks behind by what may be the delay."""
    pump = None
    mdt = p.get("medicalDeviceTime")
    if isinstance(mdt, (int, float)) and not isinstance(mdt, bool) and mdt > 0:
        pump = mdt / 1000
    else:
        pump = naive((p.get("activeInsulin") or {}).get("datetime"))
    if pump is None:
        return 0
    srv = p.get("lastMedicalDeviceDataUpdateServerTime")
    if not isinstance(srv, (int, float)) or isinstance(srv, bool) or srv <= 0:
        srv = server
    raw = srv / 1000 - pump - conduit_offset
    step = int(math.floor(raw / ZONE_STEP_S + 0.5)) * ZONE_STEP_S
    if abs(raw) > ZONE_MAX_S + ZONE_SLACK_S:
        return 0
    if abs(raw - step) <= ZONE_SLACK_S:
        return step
    return int(math.floor(raw / 60 + 0.5)) * 60 if raw < 0 else 0


def parse(payload, prev_sensor=None, clocks=None):
    """display/message's answer -> readings, treatments, the sensor, the pump snapshot, and the clocks to keep:
    'pins' (each stamp's key -> the time it was first given) and 'anchors' ([offset, the last upload it held for])."""
    clocks = clocks or {}
    pins = clocks.get("pins") or {}
    anchors = clocks.get("anchors") or []
    p = payload.get("patientData") or {}
    server = p.get("lastConduitUpdateServerDateTime")
    conduit = naive(p.get("lastConduitDateTime"))
    if not server or conduit is None:
        return {"outcome": "noAnchor"}
    conduit_offset = int(math.floor((server / 1000 - conduit) / 60 + 0.5)) * 60
    zone = zone_diff(p, conduit_offset, server)
    offset = conduit_offset + zone
    if anchors and abs(anchors[-1][0] - offset) <= SAME_CLOCK_S:
        offset = anchors[-1][0]
        zone = offset - conduit_offset
    last_upload = server // 1000
    limit = last_upload + AHEAD_S
    # a stamp not seen before: on the clock now, else on an earlier one (written before a clock change, first seen
    # after it), tried newest first
    offsets = [offset] + [o for o, _ in reversed(anchors) if o != offset]
    offsets = [o for i, o in enumerate(offsets) if o not in offsets[:i]]
    last_t, _ = newest_of(p)
    blank = last_t is None
    # no reading is newer than lastSG (the pump's newest, on its clock now)
    newest = limit if blank else min(limit, last_t + offset + SAME_ENTRY_S)
    since = anchors[-1][1] - SINCE_SLACK_S if anchors else None
    pinned_sg = []
    pinned_mk = []
    for k, v in pins.items():
        f = k.split("|")
        (pinned_sg if f[0] == "SG" else pinned_mk).append((f[0], int(f[2]), v))

    def fits(t, top):
        return t <= top and (since is None or t >= since)

    def place(key, t0, typ, value, pinned, taken, top):
        """The time for a stamp, and whether to pin it: pinned; or where it lands on a pinned twin (CareLink rewrote
        its stamp); or the first clock that puts it after the last answer and not on another reading's slot; or the
        clock now when it is free (an entry older than the last answer: its nearest twin a whole number of quarter
        hours off, else unpinned, and the answer speaks for no span); None = nowhere (never in the future)."""
        if key in pins:
            return pins[key], True
        cs = [t0 + o for o in offsets]
        for t in cs:
            if any(ty == typ and v == value and abs(t - pt) <= SAME_ENTRY_S for ty, v, pt in pinned):
                return t, True

        def free(t):
            return not taken or not any(abs(t - pt) < SLOT_S for _, _, pt in pinned)
        for t in cs:
            if fits(t, top) and free(t):
                return t, True
        t = cs[0]
        if t > top or not free(t):
            return None
        if since is not None and t < since and not taken:
            # an entry first seen now that says it is older than the last answer: a stamp CareLink rewrote on a clock
            # this answer's anchor doesn't show yet lands a whole number of quarter hours off its pinned twin
            twins = sorted((abs(t - pt), pt) for ty, v, pt in pinned if ty == typ and v == value and
                           0 < abs(t - pt) <= TWIN_MAX_S and
                           min(abs(t - pt) % ZONE_STEP_S, ZONE_STEP_S - abs(t - pt) % ZONE_STEP_S) <= SAME_ENTRY_S)
            if twins:
                return twins[0][1], True
            return t, False
        return t, True

    rate = TREND.get(p.get("lastSGTrend"))
    new_pins = {}
    window = []
    late = False
    cut = clocks.get("ambiguousUntil") or 0
    placed = []
    for s in p.get("sgs") or []:
        t0 = naive(s.get("timestamp") or s.get("datetime"))
        if t0 is None:
            continue
        window.append(t0 + offset)
        mgdl = glucose_of(s)
        if mgdl is None:
            continue
        key = f"SG|{t0}|{mgdl}"
        got = place(key, t0, "SG", mgdl, pinned_sg, True, newest)
        if got is None:
            if all(t0 + o > newest for o in offsets):
                cut = max(cut, limit)  # newer than the newest on every clock known: a clock this answer can't tell
            continue
        placed.append((got[0], key, key in pins, t0, mgdl))
    # one answer on two clocks (set back: an hour twice; forward, when nothing earlier is pinned: an hour missing)
    # shows as two readings on one slot, or a gap of whole quarter hours: nothing not pinned up to there is placed
    placed.sort()
    for (a, ka, _, _, va), (b, kb, _, _, vb) in zip(placed, placed[1:]):
        if ka != kb and b - a < SLOT_S and not (va == vb and b - a <= SAME_ENTRY_S):
            # up to the newest reading: the hour twice reaches now, and so does the doubt
            cut = max(cut, limit if b >= placed[-1][0] - 300 else b)
        gap = b - a - 300
        steps = int(math.floor(gap / ZONE_STEP_S + 0.5)) * ZONE_STEP_S
        if not pinned_sg and steps > 0 and abs(gap - steps) <= SLOT_S:
            cut = max(cut, a)
    readings = {}
    for t, key, was, t0, mgdl in placed:
        if not was and t <= cut:
            continue
        new_pins[key] = t
        r = rate if (not blank and t0 == last_t and 40 <= mgdl <= 400) else None
        if t not in readings:
            readings[t] = [t, mgdl, r]
    readings = [readings[t] for t in sorted(readings)]
    treatments = {}
    doses = {}
    boluses = {}
    suspends = []
    max_basal = None
    pump_late = False
    seen = 0
    for m in p.get("markers") or []:
        kind = m.get("type")
        ps = m.get("timestamp") or m.get("dateTime")
        t0 = naive(ps)
        if t0 is None or not kind:
            continue
        seen += 1
        window.append(t0 + offset)
        v = (m.get("data") or {}).get("dataValues") or {}
        pump_row = None  # (what, row maker) for the pump hub: never a treatment
        entry = None
        if kind == "INSULIN":
            fast = num(v.get("deliveredFastAmount"))
            ext = num(v.get("deliveredExtendedAmount"))
            units = None if fast is None and ext is None else round((fast or 0) + (ext or 0), 6)
            pf = num(v.get("programmedFastAmount"))
            pe = num(v.get("programmedExtendedAmount"))
            programmed = None if pf is None and pe is None else round((pf or 0) + (pe or 0), 6)
            minutes = num(v.get("programmedDuration"))
            extp = [pe if pe is not None else ext, int(minutes)] if minutes and minutes > 0 and (pe or ext) else None
            done = v.get("completed") if isinstance(v.get("completed"), bool) else None
            how = v.get("activationType")
            if how in ("RECOMMENDED", "MANUAL"):
                # D4: only boluses she gave (contracts/pump/cases/automatic.json) are treatments
                if units is None or units <= 0:
                    continue
                value = r1000(programmed if programmed is not None else units)
                entry = {"kind": "rapid", "units": units, "programmed": programmed if programmed != units else None}
                ended = None if done is None or not done else ("completed" if programmed is None or units >= programmed else "cancelled")
                pump_row = ("bolus", lambda t, u=units, pr=programmed, e=extp, en=ended: {
                    "t": t, "treatment": tid("INSULIN", t), "delivered": u, "programmed": pr, "ext": e, "ended": en,
                    "unconfirmed": False})
            elif how == "AUTOCORRECTION":
                # SmartGuard's auto correction: an automatic dose for the hub, never a treatment
                if units is None or units <= 0:
                    continue
                value = r1000(units)
                pump_row = ("dose", lambda t, u=units: [t, u, True])
            else:
                # a type the pump doesn't say she gave (UNDETERMINED, missing, unknown): an unconfirmed bolus for the
                # hub (the ball pile), never a treatment, never an automatic dose (contracts/pump/README.md)
                if (units or 0) <= 0 and (programmed or 0) <= 0:
                    continue
                value = r1000(programmed if programmed is not None else units)
                pump_row = ("bolus", lambda t, u=units, pr=programmed, e=extp: {
                    "t": t, "treatment": None, "delivered": u, "programmed": pr, "ext": e, "ended": None,
                    "unconfirmed": True})
        elif kind == "MEAL":
            grams = num(v.get("amount"))
            if grams is None or grams <= 0:
                continue
            value = r1000(grams)
            entry = {"kind": "carbs", "grams": grams}
        elif kind == "AUTO_BASAL_DELIVERY":
            units = num(v.get("bolusAmount"))
            if units is None or units < 0:
                continue
            value = r1000(units)
            pump_row = ("dose", lambda t, u=units: [t, u, False])
            mb = num(v.get("maxAutoBasalRate"))
        elif kind == "LOW_GLUCOSE_SUSPENDED":
            on = v.get("deliverySuspended")
            if not isinstance(on, bool):
                continue
            value = 1 if on else 0
            pump_row = ("suspend", lambda t, o=on: [t, o])
        else:
            continue
        key = f"{kind}|{t0}|{value}"
        got = place(key, t0, kind, value, pinned_mk, False, limit)
        if got is not None and key not in pins and got[0] <= cut:
            got = None  # on a span whose clock this answer can't tell
        if got is None or not got[1]:
            # an entry after the upload that brought it, or older than the last answer: doubtful clock
            if entry is not None:
                late = True
            else:
                pump_late = True
        if got is None:
            continue
        t = got[0]
        if got[1]:
            new_pins[key] = t
        if pump_row is not None:
            what, make = pump_row
            row = make(t)
            if what == "dose":
                k = (row[0], row[2])
                doses[k] = [row[0], round(doses[k][1] + row[1], 6) if k in doses else row[1], row[2]]
                if kind == "AUTO_BASAL_DELIVERY" and mb is not None and (max_basal is None or t >= max_basal[0]):
                    max_basal = (t, mb)
            elif what == "bolus":
                rec = record_id("INSULIN", t)
                had = boluses.get(rec)
                if had is None or (row["delivered"] or 0) > (had["delivered"] or 0):
                    boluses[rec] = {"record": rec, **row}
            else:
                suspends.append(row)
        if entry is None:
            continue
        x = {"id": tid(kind, t), "t": t, **entry}
        had = treatments.get(x["id"])
        if had is None or (x.get("units") or x.get("grams")) > (had.get("units") or had.get("grams")):
            treatments[x["id"]] = x  # the same entry twice (an old stamp and a rewritten one): one, the larger
    treatments = sorted(treatments.values(), key=lambda x: (x["t"], x["kind"]))
    kept_pins = {k: v for k, v in pins.items() if v >= last_upload - PIN_KEEP_S}
    kept_pins.update(new_pins)
    kept_anchors = [a for a in anchors if a[1] >= last_upload - PIN_KEEP_S]
    if kept_anchors and kept_anchors[-1][0] == offset:
        kept_anchors[-1] = [offset, max(kept_anchors[-1][1], last_upload)]
    else:
        kept_anchors.append([offset, last_upload])
    kept_anchors = kept_anchors[-ANCHORS_MAX:]
    state = SENSOR.get(p.get("sensorState"), "message") if p.get("sensorState") else None
    if limit_of(p.get("sensorState")) is not None:
        state = "active"  # the sensor reads, beyond what it can measure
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
    pump = None
    if not blank:
        iob = ai.get("amount") if isinstance(ai.get("amount"), (int, float)) and not isinstance(ai.get("amount"), bool) \
            and ai.get("amount") >= 0 else None
        it = naive(ai.get("datetime"))
        lmd = p.get("lastMedicalDeviceDataUpdateServerTime")
        tas = p.get("therapyAlgorithmState") or {}
        pump = {
            # the pump's last status, on the server's clock (no anchoring needed)
            "t": int(lmd // 1000) if isinstance(lmd, (int, float)) and not isinstance(lmd, bool) and lmd > 0 else last_upload,
            "iob": iob,
            "iobT": min(it + offset, limit) if iob is not None and it is not None else None,
            "shield": tas.get("autoModeShieldState") if isinstance(tas.get("autoModeShieldState"), str) else None,
            "banners": [[b["type"], b["timeRemaining"] if isinstance(b.get("timeRemaining"), int) and not
                         isinstance(b.get("timeRemaining"), bool) and b["timeRemaining"] > 0 else None]
                        for b in (p.get("pumpBannerState") or []) if isinstance(b, dict) and isinstance(b.get("type"), str)],
            "suspended": p.get("pumpSuspended") if isinstance(p.get("pumpSuspended"), bool) else None,
            "reservoir": level(p.get("reservoirRemainingUnits"), None),
            "pumpBattery": level(p.get("pumpBatteryLevelPercent"), 100),
            "phoneBattery": level(p.get("conduitBatteryLevel"), 100),
        }
    # the span this answer speaks for: its pump entries there mirror it (reconcile), never before CareLink's 24 h
    covers = None
    pump_covers = None
    start = max(min(window) if window else limit + 1, last_upload - 86400)
    if not blank and seen and not late and start <= limit:
        covers = [start, limit]
        if not pump_late:
            pump_covers = [start, limit]
    return {"outcome": "ok", "offset_s": offset, "zone_s": zone, "blank": blank, "lastUpload": last_upload,
            "readings": readings, "treatments": treatments, "covers": covers, "sensor": sensor,
            "sensorState": state, "pump": pump,
            "doses": [doses[k] for k in sorted(doses)],
            "boluses": [[b["record"], b["t"], b["treatment"], b["delivered"], b["programmed"], b["ext"], b["ended"],
                         b["unconfirmed"]] for b in sorted(boluses.values(), key=lambda b: (b["t"], b["record"]))],
            "suspends": sorted(suspends),
            "maxBasal": max_basal[1] if max_basal else None,
            "pumpCovers": pump_covers,
            "clocks": {"pins": kept_pins, "anchors": kept_anchors, "ambiguousUntil": cut}}


def reconcile(kept, got, keep_from):
    """The pump entries kept (id -> entry) after an answer: each of its entries by its id, or by a kept one of the same
    kind within SAME_ENTRY_S (that one's id and time stay); a kept entry inside the answer's 'covers' that it no longer
    lists is gone (CareLink rewrote its stamp, or a copy an older build kept). Entries before keep_from are dropped.
    -> (kept, fresh = new or changed, gone = ids)."""
    used = set()
    out = []
    for c in got["treatments"]:
        c = dict(c)
        if c["id"] not in kept:
            for k in sorted(kept.values(), key=lambda k: (abs(k["t"] - c["t"]), k["id"])):
                if k["id"] not in used and k["kind"] == c["kind"] and abs(k["t"] - c["t"]) <= SAME_ENTRY_S:
                    c["id"], c["t"] = k["id"], k["t"]
                    break
        used.add(c["id"])
        out.append(c)
    gone = []
    if got.get("covers"):
        a, b = got["covers"]
        gone = sorted(i for i, k in kept.items() if i not in used and a <= k["t"] <= b)
    nxt = {i: k for i, k in kept.items() if i not in gone and k["t"] >= keep_from}
    fresh = [c for c in out if c["t"] >= keep_from and kept.get(c["id"]) != c]
    for c in out:
        if c["t"] >= keep_from:
            nxt[c["id"]] = c
    return nxt, fresh, gone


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


def Y(name, body, prev=None, check=None, pins=None):
    got = parse(body, prev, {"pins": pins} if pins else None)
    if check:
        assert check(got) is not False, (name, got)
    case = {"name": name, "previousSensor": prev, "payload": body,
            "expect": {k: v for k, v in got.items() if k != "clocks"}}
    if pins:
        case["clocks"] = {"pins": pins, "anchors": []}
    disp.append(case)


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


def beyond(state, n, last=None):
    """payload() whose newest `n` readings are beyond what the sensor measures, as CareLink sends them (a public 780G
    answer, 2025-08: five entries of sg 0 and SG_BELOW_40_MGDL between 50 and 53); `last` = another lastSG."""
    body = payload(markers=BOLUS_EARLY)
    pd = body["patientData"]
    for s in pd["sgs"][len(pd["sgs"]) - n:]:
        s.update(sg=0, sensorState=state)
    pd["lastSG"] = last or dict(pd["sgs"][-1])
    pd["sensorState"] = state
    return body


BOLUS_EARLY = [mk("INSULIN", GRID - 3000, activationType="MANUAL", programmedFastAmount="1.0", deliveredFastAmount="1.0",
                  completed=True)]


def last4(g):
    return [r[1:] for r in g["readings"][-4:]]


Y("below 40: CareLink sends no number, sg 0 and the state: LO, each of them, the newest too; the pump's data stays",
  beyond("SG_BELOW_40_MGDL", 3),
  check=lambda g: last4(g) == [[124, None], [39, None], [39, None], [39, None]] and g["readings"][-1][0] == GRID
  and not g["blank"] and g["sensorState"] == "active" and g["pump"]["iob"] == 1.25 and len(g["treatments"]) == 1)
Y("above 400: HI the same way", beyond("SG_ABOVE_400_MGDL", 2),
  check=lambda g: last4(g)[-2:] == [[401, None], [401, None]] and not g["blank"])
Y("an older pump's limit, below 50: LO too, never a number", beyond("SG_BELOW_50_MGDL", 1),
  check=lambda g: last4(g)[-1] == [39, None])
Y("below 40, lastSG without a state or a time: the answer's own state and the last entry that says it",
  beyond("SG_BELOW_40_MGDL", 2, last={"sg": 0}),
  check=lambda g: g["readings"][-1] == [GRID, 39, None] and not g["blank"])
Y("below 40, lastSG still the last number before: the newer entries are read", beyond(
    "SG_BELOW_40_MGDL", 2, last={"sg": 127, "timestamp": stamp(GRID - 600 + TZ), "sensorState": "NO_ERROR_MESSAGE"}),
  check=lambda g: last4(g) == [[124, None], [127, None], [39, None], [39, None]])
Y("no number for another reason (no signal, calibration, an update…): no reading, never LO", beyond("NO_SENSOR_SIGNAL", 2),
  check=lambda g: g["blank"] and g["readings"][-1][1] == 127)
Y("back above 40: the number, with the pump's arrow", payload(extra={"sgs": [
    {"sg": 50, "timestamp": stamp(GRID - 600 + TZ), "sensorState": "NO_ERROR_MESSAGE"},
    {"sg": 0, "timestamp": stamp(GRID - 300 + TZ), "sensorState": "SG_BELOW_40_MGDL"},
    {"sg": 53, "timestamp": stamp(GRID + TZ), "sensorState": "NO_ERROR_MESSAGE"}],
    "lastSG": {"sg": 53, "timestamp": stamp(GRID + TZ)}}),
  check=lambda g: [r[1:] for r in g["readings"]] == [[50, None], [39, None], [53, 1.5]])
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
Y("an activationType Sukrara doesn't know, or none: not a treatment (never quiets highs by a guess)", payload(markers=[
    mk("INSULIN", GRID - 2400, insulinType="UNKNOWN", activationType="UNDETERMINED", programmedFastAmount="1.2",
       deliveredFastAmount="1.2", completed=True),
    mk("INSULIN", GRID - 1800, insulinType="UNKNOWN", programmedFastAmount="0.8", deliveredFastAmount="0.8",
       completed=True),
    mk("INSULIN", GRID - 1200, insulinType="UNKNOWN", activationType="MANUAL", programmedFastAmount="2.0",
       deliveredFastAmount="2.0", completed=True),
]), check=lambda g: [(x["kind"], x.get("units")) for x in g["treatments"]] == [("rapid", 2.0)])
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



# ---- the pump's clock and the phone's (docs/51 "Clocks"): travel, a clock set by hand, stamps CareLink rewrites

def travel(pump_tz, phone_tz, markers=(), extra=None):
    """payload() with the phone (lastConduitDateTime) on `phone_tz` and the pump (stamps, activeInsulin) on `pump_tz`."""
    body = payload(markers=[json.loads(json.dumps(m)) for m in markers], extra=extra)
    pd = body["patientData"]
    for s in pd["sgs"]:
        s["timestamp"] = stamp(naive(s["timestamp"]) - TZ + pump_tz)
    pd["lastSG"]["timestamp"] = stamp(naive(pd["lastSG"]["timestamp"]) - TZ + pump_tz)
    upload = pd["lastConduitUpdateServerDateTime"] // 1000
    pd["lastConduitDateTime"] = stamp(upload - 2 + phone_tz) + ".000"
    pd["activeInsulin"]["datetime"] = stamp(upload - 5 + pump_tz)
    for m in pd["markers"]:
        for k in ("timestamp", "displayTime"):
            m[k] = stamp(naive(m[k]) - TZ + pump_tz)
    return body


BOLUS = [mk("INSULIN", GRID - 1800, insulinType="UNKNOWN", activationType="RECOMMENDED", programmedFastAmount="2.0",
            deliveredFastAmount="2.0", completed=True),
         mk("MEAL", GRID - 1800, resources=meal_texts("13"), amount=13.0),
         mk("AUTO_BASAL_DELIVERY", GRID, bolusAmount="0.075", maxAutoBasalRate="0.7204")]


def at_real(g):
    assert g["readings"][-1][0] == GRID and [x["t"] for x in g["treatments"]] == [GRID - 1800] * 2, g


Y("travelling: the phone an hour behind the pump (its clock not changed yet): the pump's own clock (activeInsulin's "
  "time) places everything", travel(7200, 3600, BOLUS), check=lambda g: g["zone_s"] == -3600 and at_real(g) is None)
Y("the pump's clock set an hour back by hand before the phone's zone changed: the pump's clock still wins",
  travel(3600, 7200, BOLUS), check=lambda g: g["zone_s"] == 3600 and at_real(g) is None)
Y("medicalDeviceTime and its own server time win over activeInsulin's time", travel(7200, 3600, BOLUS, extra={
    "medicalDeviceTime": (GRID + 84 - 5 + 7200) * 1000 + 55, "lastMedicalDeviceDataUpdateServerTime": (GRID + 84) * 1000 + 412,
    "activeInsulin": {"amount": 1.25, "datetime": stamp(GRID + 84 + 3600)}}),
  check=lambda g: g["zone_s"] == -3600)
Y("the pump's clock 2 min off the phone's: drift, the same zone", travel(3600 + 120, 3600, BOLUS),
  check=lambda g: g["zone_s"] == 0 and g["offset_s"] == -3600)
Y("the pump's clock 22 min ahead, set by hand: ahead for sure (a delay only makes it look behind), its own minutes",
  travel(3600 + 900 + 420, 3600, BOLUS), check=lambda g: g["zone_s"] == -1320 and at_real(g) is None)
Y("the pump's clock 7 min ahead: the newest reading isn't in the future, nothing is left out", travel(3600 + 420, 3600, BOLUS),
  check=lambda g: g["zone_s"] == -420 and at_real(g) is None)
Y("the pump's clock 7 min behind, or its status that late: unclear, the phone's offset alone", travel(3600 - 420, 3600, BOLUS),
  check=lambda g: g["zone_s"] == 0 and g["readings"][-1][0] == GRID - 420)
Y("a bolus stamped after the upload that brought it (a clock nothing explains): dropped, and the answer speaks for no "
  "span (nothing it lacks is removed)", payload(markers=[
    mk("INSULIN", GRID + 1200, activationType="MANUAL", programmedFastAmount="1.0", deliveredFastAmount="1.0"),
    mk("AUTO_BASAL_DELIVERY", GRID, bolusAmount="0.075")]),
  check=lambda g: g["treatments"] == [] and g["covers"] is None)
OLD = [dict(m, timestamp=stamp(GRID - 1800 + 7200), displayTime=stamp(GRID - 1800 + 7200)) for m in BOLUS[:2]]
Y("a bolus listed twice, its stamp seen before a clock change pinned, the rewritten one anchored now: one entry, one id",
  travel(3600, 3600, BOLUS + OLD),
  pins={f"INSULIN|{GRID - 1800 + 7200}|2000": GRID - 1800, f"MEAL|{GRID - 1800 + 7200}|13000": GRID - 1800},
  check=lambda g: [x["t"] for x in g["treatments"]] == [GRID - 1800] * 2)

dump("display.json", {
    "_about": [
        "CareLink's display/message answer -> what Sukrara keeps (docs/49 'What patientData held'). Times in it are the",
        "pump's local clock with no zone, set by hand: each is read as if UTC ('naive', '.000' and a 'Z' ignored), then",
        "anchored with offset = the phone's (lastConduitUpdateServerDateTime / 1000 - naive(lastConduitDateTime),",
        "rounded to whole minutes, half up: a poll's upload delay never moves a reading) + 'zone_s', how far the pump's",
        "clock is from the phone's: the pump's own clock at its last status (medicalDeviceTime, ms of its local time read",
        "as UTC; else activeInsulin.datetime) against that status's server time (lastMedicalDeviceDataUpdateServerTime,",
        "else the conduit's) minus the phone's offset, rounded to whole quarter hours when within 180 s of one; else whole",
        "minutes when the pump is ahead (a delay only makes it look behind), else 0 (unclear). An answer's offset within",
        "90 s of the last anchor's is that anchor's. Never the zone name. 'clocks' in (docs/51 'Clocks'): 'pins' (a stamp's key 'SG|<naive>|",
        "<mg/dL>' / '<type>|<naive>|<amount x 1000>' -> the time it was first given: kept), 'anchors' ([offset, the last",
        "upload it held for]: a new stamp goes on the clock now, else an earlier one if that puts it after the last",
        "answer, 600 s slack), 'ambiguousUntil' (nothing not pinned is placed up to it). No reading after lastSG, no",
        "entry more than 300 s after the upload. 'readings' = [t, mg/dL, rate] from 'sgs' (< 40 -> LO 39, > 400 -> HI",
        "401, no rate; CareLink sends those as sg 0 and a 'sensorState' SG_BELOW_40_MGDL / SG_ABOVE_400_MGDL (any limit), so",
        "the state is read where there is no number; any other sg 0 or missing = no reading, never 0 mg/dL), sorted; the rate (mg/dL/min, D3) only on the reading at",
        "lastSG's time, from 'lastSGTrend' ('trends'; unknown = none). 'blank' = no newest reading: lastSG has neither number nor limit, and",
        "the answer's own 'sensorState' is no limit (with one, the last sgs entry that says it is the newest) (MiniMed",
        "Mobile can't upload: the phone offline, the pump or sensor out of range): health noNewReadings since",
        "'lastUpload' (the server time of the conduit's last upload, s); no sensor and no pump snapshot from it (its",
        "zeros mean nothing). 'sensor': the time left = sensorDurationMinutes, else sensorDurationHours (E5: confirm",
        "live), end = lastUpload + it; the id is 'carelink-<end>' unless 'previousSensor''s end is within 'newSensor_s'",
        "(then its id: the same sensor); 'sensorState' = 'sensorStates' (another value = 'message'). 'treatments' (D4)",
        "from 'markers', each one's values under data.dataValues (nowhere else), an amount a JSON number or a decimal",
        "string ('0.2'; no exponent, no spaces; anything else is no amount): INSULIN with deliveredFastAmount > 0 ->",
        "rapid ('programmed' when programmedFastAmount differs: a stopped bolus; 'completed' not read: a running bolus",
        "updates on the next read), only activationType RECOMMENDED / MANUAL (automatic or unknown: none, contracts/pump/cases/automatic.json); MEAL with amount > 0 -> carbs",
        "(grams); every other type (AUTO_BASAL_DELIVERY, AUTO_MODE_STATUS, LOW_GLUCOSE_SUSPENDED, ...) skipped. id =",
        "UUID v5 (namespace bytes 'SukraraCareLink!') of 'carelink:<type>:<its anchored epoch s>' (never the stamp's",
        "text: CareLink rewrites stamps after a clock change). 'covers' = the span the answer speaks for (clock.json's",
        "reconcile: kept entries there it no longer lists go), none when blank, without markers, or an entry's clock is",
        "doubtful. 'pump' = the pump's state now (pump.json maps it into the pump hub): t (the pump's last status,",
        "lastMedicalDeviceDataUpdateServerTime / 1000, else lastUpload), iob (activeInsulin.amount, -1 = none) and iobT",
        "(its datetime anchored, never past the limit), SmartGuard's shield (therapyAlgorithmState.autoModeShieldState),",
        "banners (pumpBannerState [type, timeRemaining min or null]), suspended (pumpSuspended), reservoir, pump and",
        "phone battery (a negative or out-of-range level = none). The pump's own rows, through the same anchoring and pins",
        "(never treatments): 'doses' [t, units, bolus] = AUTO_BASAL_DELIVERY bolusAmount (>= 0, basal) and INSULIN",
        "AUTOCORRECTION (bolus); 'boluses' [record, t, treatment, delivered, programmed, ext [units, minutes] | null,",
        "ended, unconfirmed] = every INSULIN she gave (beside its treatment; ended from 'completed': delivered short of",
        "programmed = cancelled) and every INSULIN of another or no activationType as an unconfirmed bolus (no treatment,",
        "no dose: the ball pile); amounts add deliveredExtendedAmount / programmedExtendedAmount, programmedDuration =",
        "the extended minutes; record = SHA-256('minimed:INSULIN:<t>')[:16] hex; 'suspends' [t, on] =",
        "LOW_GLUCOSE_SUSPENDED deliverySuspended; 'maxBasal' = the newest auto basal's maxAutoBasalRate; 'pumpCovers' =",
        "'covers' unless a pump row's clock is doubtful. 'noAnchor' = no conduit time: nothing is placed. Sensor field names: E5; the markers' shape",
        "was seen live on 2026-12-13 (a 780G, MiniMed Mobile; whether MEAL's amount comes as a number or a string isn't",
        "sure: both read); medicalDeviceTime and its server time are in public samples (docs/49 'Clocks'), not yet seen",
        "in her answer."
    ],
    "trends": TREND,
    "sensorStates": SENSOR,
    "newSensor_s": NEW_SENSOR_S,
    "namespace": "SukraraCareLink!",
    "cases": disp,
})


# ================================================================== clock.json

H = 3600
DAY0 = 1797120000  # 2026-12-13 00:00:00 UTC
REAL_BOLUS = DAY0 + 7 * H + 7 * 60 + 30  # 07:07:30 UTC: 08:07:30 in Italy, 09:07:30 in Cyprus


def clock_at(clocks, t):
    """The offset (s) of a clock [(from, offset), ...] at real time t."""
    off = clocks[0][1]
    for a, o in clocks:
        if t >= a:
            off = o
    return off


def grid_value(t):
    return 90 + (t // 300) * 7 % 80


def answer(now, pump, phone, rewritten, events=((REAL_BOLUS, 2.0, 13),), first=DAY0 + 5 * H):
    """display/message at `now` (the upload's server time): an hour of readings (real 5-min grid at :00/:05, each
    online 80 s after), the pump's entries, one automatic basal; every stamp on the pump's clock when it was written,
    or (rewritten) on its clock now; lastConduitDateTime on the phone's clock, activeInsulin's time on the pump's."""
    pump_now = clock_at(pump, now)

    def st(t):
        return stamp(t + (pump_now if rewritten else clock_at(pump, t)))

    newest = (now - 80) // 300 * 300
    sgs = [{"sg": grid_value(t), "timestamp": st(t), "sensorState": "NO_ERROR_MESSAGE", "isBackfill": False}
           for t in range(newest - 8 * 300, newest + 1, 300) if t >= first]
    markers = []
    for (t, units, grams) in events:
        if t <= now - 80:
            markers.append({"type": "INSULIN", "timestamp": st(t), "displayTime": st(t),
                            "data": {"dataValues": {"insulinType": "UNKNOWN", "activationType": "RECOMMENDED",
                                                    "programmedFastAmount": str(units),
                                                    "deliveredFastAmount": str(units), "completed": True},
                                     "resourceValues": {}}, "views": []})
            markers.append({"type": "MEAL", "timestamp": st(t), "displayTime": st(t),
                            "data": {"dataValues": {"amount": float(grams)}, "resourceValues": {}}, "views": []})
    markers.append({"type": "AUTO_BASAL_DELIVERY", "timestamp": st(newest), "displayTime": st(newest),
                    "data": {"dataValues": {"bolusAmount": "0.075", "maxAutoBasalRate": "0.7204"},
                             "resourceValues": {}}, "views": []})
    return {"metadata": {"kind": "SYNTHETIC"}, "patientData": {
        "lastConduitDateTime": stamp(now - 2 + clock_at(phone, now)) + ".000",
        "lastConduitUpdateServerDateTime": now * 1000 + 412,
        "sgs": sgs,
        "lastSG": {"sg": sgs[-1]["sg"], "timestamp": sgs[-1]["timestamp"]},
        "lastSGTrend": "NONE",
        "activeInsulin": {"amount": 1.1, "datetime": stamp(now - 5 + pump_now)},
        "sensorState": "NO_ERROR_MESSAGE", "sensorDurationHours": 100, "sensorDurationMinutes": 6000,
        "conduitInRange": True, "conduitMedicalDeviceInRange": True, "conduitSensorInRange": True,
        "pumpCommunicationState": True, "reservoirRemainingUnits": 120, "pumpBatteryLevelPercent": 80,
        "conduitBatteryLevel": 70, "therapyAlgorithmState": {"autoModeShieldState": "AUTO_BASAL"}, "lastAlarm": None,
        "markers": markers}}


def entries(kept):
    return [[k["id"], k["t"], k["kind"], k.get("units") or k.get("grams"), k.get("programmed")]
            for k in sorted(kept.values(), key=lambda k: (k["t"], k["kind"], k["id"]))]


clock_cases = []


def T(name, pump, phone, rewritten, polls, kept=None, events=((REAL_BOLUS, 2.0, 13),), may_drop=False,
      off=SAME_ENTRY_S):
    """A timeline: each poll's answer through parse (the pins carried) and reconcile (the kept entries carried). The
    reference checks the promise: every reading within 2 s of its real time, every real entry exactly once, at its
    real time (within 2 s; `off`: a change of minutes can't always be told from the entry's own), after its first poll."""
    kept = dict(kept or {})
    clocks, sensor, steps = None, None, []
    for now in polls:
        body = answer(now, pump, phone, rewritten, events)
        got = parse(body, sensor, clocks)
        kept, fresh, gone = reconcile(kept, got, got["lastUpload"] - 7 * 86400)
        clocks, sensor = got["clocks"], got["sensor"] or sensor
        for t, mgdl, _ in got["readings"]:
            real = (t + 2) // 300 * 300
            assert abs(t - real) <= 2 and grid_value(real) == mgdl, (name, now, t, mgdl)
        for (rt, units, grams) in events:
            if rt <= now - 80:
                mine = [k for k in kept.values() if abs(k["t"] - rt) <= off]
                assert all(abs(k["t"] - rt) <= off for k in kept.values()), (name, now, entries(kept))
                assert sorted(k["kind"] for k in mine) == ["carbs", "rapid"] or (may_drop and not mine), \
                    (name, now, entries(kept))
        steps.append({"payload": body, "expect": {
            "offset_s": got["offset_s"], "readings": [[t, mgdl] for t, mgdl, _ in got["readings"]],
            "fresh": sorted(c["id"] for c in fresh), "gone": gone, "kept": entries(kept)}})
    clock_cases.append({"name": name, "kept": entries(dict(kept and {})) if False else None, "steps": steps})


POLLS = [DAY0 + 6 * H + 35 * 60 + 15 * 60 * i for i in range(8)]  # 06:35 .. 08:20 UTC, every 15 min
for rw, how in ((False, "CareLink keeps each stamp on the clock it was written"),
                (True, "CareLink rewrites every stamp on the pump's clock now")):
    T(f"her trip: the phone on Italy's time on landing (06:20), the bolus (07:07:30), the pump set an hour back by "
      f"hand at 07:40 (to the second: 1 s off); {how}",
      pump=[(0, 2 * H), (DAY0 + 7 * H + 40 * 60, H - 1)], phone=[(0, 2 * H), (DAY0 + 6 * H + 20 * 60, H)],
      rewritten=rw, polls=POLLS)
    T(f"the pump set an hour back first (06:45), the bolus (07:07:30), the phone on the new zone later (07:50); {how}",
      pump=[(0, 2 * H), (DAY0 + 6 * H + 45 * 60, H - 1)], phone=[(0, 2 * H), (DAY0 + 7 * H + 50 * 60, H)],
      rewritten=rw, polls=POLLS)
    T(f"the bolus 2 min before the pump is set an hour back (07:05:30, set at 07:07:30), first seen after; {how}",
      pump=[(0, 2 * H), (REAL_BOLUS, H - 1)], phone=[(0, H)], rewritten=rw, polls=POLLS,
      events=((REAL_BOLUS - 120, 2.0, 13),))
    T(f"the bolus 2 min before the pump is set an hour forward, first seen after; {how}",
      pump=[(0, H), (REAL_BOLUS, 2 * H + 1)], phone=[(0, 2 * H)], rewritten=rw, polls=POLLS,
      events=((REAL_BOLUS - 120, 2.0, 13),))
    T(f"no state yet (a new sign-in) after the pump was set back: what can't be told is left out; {how}",
      pump=[(0, 2 * H), (DAY0 + 7 * H + 40 * 60, H - 1)], phone=[(0, H)], rewritten=rw,
      polls=[t for t in POLLS if t > DAY0 + 7 * H + 40 * 60], may_drop=True)
    T(f"flying east (the Dec 5 way): the phone an hour ahead on landing (06:20), the bolus, the pump set forward at "
      f"07:40 (3601 s, as the CSV's 'New Device Time' showed); {how}",
      pump=[(0, H), (DAY0 + 7 * H + 40 * 60, 2 * H + 1)], phone=[(0, H), (DAY0 + 6 * H + 20 * 60, 2 * H)],
      rewritten=rw, polls=POLLS)
    T(f"the pump set 7 minutes ahead by hand (07:05), the bolus, then set right (07:40): the "
      f"minutes around each change may be left out, the bolus is there once; {how}",
      pump=[(0, H), (DAY0 + 7 * H + 5 * 60, H + 420), (DAY0 + 7 * H + 40 * 60, H)], phone=[(0, H)], rewritten=rw,
      polls=POLLS, may_drop=True, off=420 + SAME_ENTRY_S)


def old_tid(kind, pump_stamp):
    return str(uuid.uuid5(NS, f"carelink:{kind}:{pump_stamp}"))


# what an older build kept on her phone: the bolus and meal twice, an hour apart, under its stamp-text ids
STALE = {}
for kind, typ, amount, t, txt in (("rapid", "INSULIN", 2.0, REAL_BOLUS, REAL_BOLUS + H),
                                  ("carbs", "MEAL", 13.0, REAL_BOLUS, REAL_BOLUS + H),
                                  ("rapid", "INSULIN", 2.0, REAL_BOLUS + H, REAL_BOLUS + 2 * H),
                                  ("carbs", "MEAL", 13.0, REAL_BOLUS + H, REAL_BOLUS + 2 * H)):
    i = old_tid(typ, stamp(txt))
    STALE[i] = {"id": i, "t": t, "kind": kind, ("units" if kind == "rapid" else "grams"): amount, "programmed": None}
    if kind == "carbs":
        del STALE[i]["programmed"]
start = entries(STALE)
T("an older build kept the bolus twice, an hour apart (her phone): the first answer keeps the right one (its id) and "
  "removes the copy", pump=[(0, H - 1)], phone=[(0, H)], rewritten=True, polls=[DAY0 + 8 * H + 20 * 60], kept=STALE)
clock_cases[-1]["kept"] = start
for c in clock_cases:
    if c["kept"] is None:
        del c["kept"]

dump("clock.json", {
    "_about": [
        "Timelines through display.json's rules: each step's 'payload' goes through the parse with the pins the step",
        "before kept, then 'reconcile' with the pump entries the step before kept ('kept' at the start: [id, t, kind,",
        "amount, programmed]; none = empty), keepFrom = lastUpload - 7 days. 'expect' after each step: 'offset_s',",
        "'readings' ([t, mg/dL] the answer gives), 'fresh' (ids stored new or changed), 'gone' (ids removed),",
        "'kept'. The pump's clock is set by hand (travel, an hour back or forward, to the second); the phone's follows",
        "the zone; CareLink keeps each stamp on the clock it was written, or rewrites them on the pump's clock now",
        "(the CareLink CSV showed both kinds of rows around a clock change; which one display/message does isn't",
        "known yet, docs/51 'Clocks'). The reference checks every reading lands within 2 s of its real time and every",
        "bolus and meal at most once, at its real time (exactly once, but where no state existed before the change and",
        "CareLink keeps the old stamps: then what can't be told is left out), whatever the order of the changes."
    ],
    "cases": clock_cases,
}, indent=None)


# ================================================================== pump.json

SHIELD = {"AUTO_BASAL": ["automatic", "SmartGuard"], "SAFE_BASAL": ["limited", "Safe Basal"], "FEATURE_OFF": ["manual", None]}
LOW_BANNERS = ("SUSPENDED_BEFORE_LOW", "SUSPENDED_ON_LOW")
PAUSE_BANNERS = ("DELIVERY_SUSPEND", "LOAD_RESERVOIR")
TEMP_TARGET_MGDL = 150  # the 780G's Temp Target (docs/53 §1.2)
SUSPEND_OLDEST_S = 2 * 86400  # a suspend marker stamped further before the status isn't this answer's (it lists 24 h)
BATTERY_NEW_PCT = 20  # the pump battery rising this much at once: a new AA (a battery part starts)


def pump_update(g, mem):
    """One parsed answer `g` -> the MiniMed source's PumpUpdate for the hub, and the memory the next answer needs
    (`mem`: the modes and alarms seen running, kind -> [since, name, target, expectedEnd, by]; the pump battery)."""
    mem = json.loads(json.dumps(mem or {"modes": {}, "alarms": {}, "battery": None}))
    if g.get("outcome") != "ok" or g["blank"] or g["pump"] is None:
        return None, mem
    p = g["pump"]
    t = p["t"]
    banners = {b[0]: b[1] for b in p["banners"]}
    shield = p["shield"]
    low = any(b in banners for b in LOW_BANNERS)
    stop = "NO_DELIVERY" in banners
    pause = any(b in banners for b in PAUSE_BANNERS) or (p["suspended"] is True and not low and not stop)
    if stop:
        delivery = ["suspended", "fault"]
    elif low:
        delivery = ["suspended", "low"]
    elif pause:
        delivery = ["suspended", "person"]
    elif shield in ("AUTO_BASAL", "SAFE_BASAL"):
        delivery = ["automated", None]
    elif shield == "FEATURE_OFF":
        delivery = ["temp" if "TEMP_BASAL" in banners else "scheduled", None]
    else:
        delivery = None
    want = {}
    if shield == "SAFE_BASAL":
        want["limited"] = ["Safe Basal", None, None, "automation"]
    if shield == "FEATURE_OFF":
        want["manual"] = [None, None, None, "person"]
    if "TEMP_TARGET" in banners:
        left = banners["TEMP_TARGET"]
        want["less"] = ["Temp Target", TEMP_TARGET_MGDL, t + left * 60 if left else None, "person"]
    if pause:
        want["pause"] = [None, None, None, "person"]
    if stop:
        want["stopped"] = [None, None, None, "pump"]
    modes = []
    for kind in ("stopped", "pause", "limited", "manual", "less"):
        had = mem["modes"].get(kind)
        if kind in want:
            since = had[0] if had else t
            name, target, end, by = want[kind]
            mem["modes"][kind] = [since, name, target, end, by]
            modes.append([f"minimed-{kind}-{since}", kind, name, target, since, end, None, by])
        elif had:
            since, name, target, end, by = had
            del mem["modes"][kind]
            modes.append([f"minimed-{kind}-{since}", kind, name, target, since, end, t, by])
    alarms = []
    open_alarms = []
    for kind, on in (("bg_required", "BG_REQUIRED" in banners), ("delivery_stopped", stop)):
        had = mem["alarms"].get(kind)
        if on:
            since = had if had is not None else t
            mem["alarms"][kind] = since
            alarms.append([kind, since, None])
            open_alarms.append([kind, since])
        elif had is not None:
            del mem["alarms"][kind]
            alarms.append([kind, had, t])
    parts = []
    b = p["pumpBattery"]
    if b is not None:
        if mem["battery"] is not None and b - mem["battery"] >= BATTERY_NEW_PCT:
            parts.append(["battery", t])
        mem["battery"] = b
    intervals = []
    run = None
    for st, on in g["suspends"]:
        if st < t - SUSPEND_OLDEST_S:
            continue
        if on and run is None:
            run = st
        elif not on and run is not None:
            intervals.append(["suspended", run, st, "low"])
            run = None
    if run is not None:
        intervals.append(["suspended", run, None, "low"])
    auto = SHIELD.get(shield, ["unknown", None]) if shield else None
    status = {
        "t": t,
        "automation": [auto[0], auto[1], t] if auto else None,
        "delivery": [delivery[0], delivery[1], t] if delivery else None,
        "iob": [p["iob"], p["iobT"] if p["iobT"] is not None else t] if p["iob"] is not None else None,
        "insulin": [p["reservoir"], t] if p["reservoir"] is not None else None,
        "battery": [b, t] if b is not None else None,
        "controller": [p["phoneBattery"], t] if p["phoneBattery"] is not None else None,
        "alarm": max(open_alarms, key=lambda a: (a[1], a[0])) if open_alarms else None,
    }
    update = {
        "status": status,
        "iob": [status["iob"][::-1]] if status["iob"] else [],
        "doses": g["doses"], "intervals": intervals, "modes": modes, "parts": parts, "alarms": alarms,
        "boluses": g["boluses"], "maxBasal": g["maxBasal"], "covers": g["pumpCovers"],
    }
    return update, mem


pumpcases = []


def PU(name, steps, check=None):
    """A timeline: each step's answer through the parse (pins carried) and pump_update (memory carried)."""
    clocks, mem, out = None, None, []
    for body in steps:
        got = parse(body, None, clocks)
        clocks = got.get("clocks") or clocks
        u, mem = pump_update(got, mem)
        out.append({"payload": body, "expect": u})
    if check:
        check([s["expect"] for s in out])
    pumpcases.append({"name": name, "steps": out})


def at(body, upload=0, **extra):
    """`body` uploaded `upload` s later than payload()'s (the conduit, the pump's status), with `extra` fields."""
    b = json.loads(json.dumps(body))
    pd = b["patientData"]
    pd["lastConduitUpdateServerDateTime"] += upload * 1000
    pd["lastConduitDateTime"] = stamp(naive(pd["lastConduitDateTime"]) + upload) + ".000"
    pd["activeInsulin"]["datetime"] = stamp(naive(pd["activeInsulin"]["datetime"]) + upload)
    pd.update(extra)
    return b


def auto_basal(n, every=300, units="0.075", end=GRID):
    return [mk("AUTO_BASAL_DELIVERY", end - (n - 1 - i) * every, bolusAmount=units, maxAutoBasalRate="0.7204")
            for i in range(n)]


DAY = auto_basal(12) + [
    mk("INSULIN", GRID - 3000, insulinType="UNKNOWN", activationType="RECOMMENDED", programmedFastAmount="6.5",
       deliveredFastAmount="6.5", completed=True),
    mk("MEAL", GRID - 3000, resources=meal_texts("55"), amount=55.0),
    mk("INSULIN", GRID - 2400, insulinType="UNKNOWN", activationType="AUTOCORRECTION", programmedFastAmount="0.6",
       deliveredFastAmount="0.6", completed=True),
    mk("INSULIN", GRID - 1500, insulinType="UNKNOWN", activationType="UNDETERMINED", programmedFastAmount="1.5",
       deliveredFastAmount="1.5", completed=True),
    mk("INSULIN", GRID - 1200, insulinType="UNKNOWN", activationType="MANUAL", programmedFastAmount="4.0",
       deliveredFastAmount="2.1", completed=True),
]
PU("a SmartGuard hour: auto basal and an auto correction as automatic doses, her boluses beside their treatments, an "
   "UNDETERMINED bolus unconfirmed, active insulin with its own time, the reservoir and both batteries",
   [payload(markers=DAY)],
   check=lambda us: us[0]["status"]["automation"][0] == "automatic" and len(us[0]["doses"]) == 13 and
   [b[7] for b in us[0]["boluses"]] == [False, True, False] and us[0]["covers"] is not None)
PU("the blank answer (MiniMed Mobile offline): no update, the hub's data turns old by itself",
   [payload(blank_last=3, markers=auto_basal(9, end=GRID - 900))], check=lambda us: us[0] is None)
SAFE = {"therapyAlgorithmState": {"autoModeShieldState": "SAFE_BASAL"}}
PU("Safe Basal asking for a fingerstick, then SmartGuard back: automation limited with BG required, both closed at "
   "the answer that no longer says them",
   [payload(markers=auto_basal(12), extra={**SAFE, "pumpBannerState": [{"type": "BG_REQUIRED", "timeRemaining": 0}]}),
    at(payload(markers=auto_basal(12)), 300),
    at(payload(markers=auto_basal(12)), 600)],
   check=lambda us: us[0]["status"]["alarm"][0] == "bg_required" and us[1]["alarms"][0][2] is not None and
   us[1]["modes"][0][6] is not None and us[2]["modes"] == [])
PU("a Temp Target with 2 h left: less insulin, its end from the time left; the same mode on the next answer",
   [payload(markers=auto_basal(12), extra={"pumpBannerState": [{"type": "TEMP_TARGET", "timeRemaining": 120}]}),
    at(payload(markers=auto_basal(12), extra={"pumpBannerState": [{"type": "TEMP_TARGET", "timeRemaining": 115}]}), 300)],
   check=lambda us: us[0]["modes"][0][0] == us[1]["modes"][0][0])
PU("suspended before a low: the pump holding, its suspend and resume from the markers as an interval",
   [payload(markers=auto_basal(6, end=GRID - 1800) + [
       mk("LOW_GLUCOSE_SUSPENDED", GRID - 1500, deliverySuspended=True),
       mk("LOW_GLUCOSE_SUSPENDED", GRID - 300, deliverySuspended=False)] + auto_basal(1),
       extra={"pumpBannerState": [{"type": "SUSPENDED_BEFORE_LOW", "timeRemaining": 0}], "pumpSuspended": True})],
   check=lambda us: us[0]["status"]["delivery"][:2] == ["suspended", "low"] and len(us[0]["intervals"]) == 1)
PU("a suspend marker on a wrong clock (the year 2000): left out, never a suspend that began long ago and never ended",
   [payload(markers=[mk("LOW_GLUCOSE_SUSPENDED", 946684800, deliverySuspended=True)] + auto_basal(12))],
   check=lambda us: us[0]["intervals"] == [])
PU("a manual suspend (DELIVERY_SUSPEND): paused by her until she resumes",
   [payload(markers=auto_basal(10, end=GRID - 600), extra={"pumpBannerState": [{"type": "DELIVERY_SUSPEND"}],
                                                          "pumpSuspended": True})],
   check=lambda us: us[0]["status"]["delivery"][:2] == ["suspended", "person"] and us[0]["modes"][0][1] == "pause")
PU("the pump stopped delivering (NO_DELIVERY): stopped by the pump, delivery stopped, then delivering again",
   [payload(markers=auto_basal(10, end=GRID - 600), extra={"pumpBannerState": [{"type": "NO_DELIVERY"}],
                                                          "pumpSuspended": True}),
    at(payload(markers=auto_basal(12)), 300)],
   check=lambda us: us[0]["status"]["delivery"][1] == "fault" and us[1]["alarms"][0][2] is not None)
PU("manual mode (SmartGuard off) with a dual-wave bolus: manual, a scheduled basal, the extended part kept",
   [payload(markers=[mk("INSULIN", GRID - 1800, insulinType="UNKNOWN", activationType="MANUAL",
                        programmedFastAmount="2.0", deliveredFastAmount="2.0", programmedExtendedAmount="3.0",
                        deliveredExtendedAmount="1.0", programmedDuration=120, completed=False)],
            extra={"therapyAlgorithmState": {"autoModeShieldState": "FEATURE_OFF"}})],
   check=lambda us: us[0]["status"]["automation"][0] == "manual" and us[0]["boluses"][0][5] == [3.0, 120])
PU("a new pump battery: its level jumps, a battery part starts", [
    payload(markers=auto_basal(12), extra={"pumpBatteryLevelPercent": 5}),
    at(payload(markers=auto_basal(12), extra={"pumpBatteryLevelPercent": 100}), 300)],
   check=lambda us: us[0]["parts"] == [] and us[1]["parts"] == [["battery", us[1]["status"]["t"]]])

dump("pump.json", {
    "_about": [
        "CareLink's answer -> the MiniMed source's PumpUpdate for the pump hub (contracts/pump; docs/54 I2): each",
        "step's payload goes through display.json's parse (the pins carried, as clock.json) and then this mapping, with",
        "the memory of the step before. Android MiniMedPumpTest (:core:data), Mac CareLinkPumpTests. No update for a",
        "blank answer. status: t = the pump's last status; model minimed_780g, the algorithm on the pump; automation",
        "from the shield [state, word, t]: AUTO_BASAL = automatic 'SmartGuard', SAFE_BASAL = limited 'Safe Basal',",
        "FEATURE_OFF = manual, another = unknown; delivery [kind, why, t]: NO_DELIVERY = suspended by a fault (stopped",
        "by the pump), SUSPENDED_BEFORE_LOW / _ON_LOW = suspended for a low (holding), DELIVERY_SUSPEND / LOAD_RESERVOIR or",
        "pumpSuspended alone = suspended by her, else automated (SmartGuard, Safe Basal), temp (TEMP_BASAL) or scheduled",
        "(manual); never a rate (dose-only: its insulin is in the doses); iob [units, its time] counting boluses (auto",
        "corrections too); insulin, battery, controller [level, t]; alarm = the newest open one. modes [id, kind, name,",
        "target, start, expectedEnd, end, by] from what each answer says now, started when first said, ended at the first",
        "answer that no longer says it: Safe Basal = limited, manual, TEMP_TARGET = less ('Temp Target', 150 mg/dL, its",
        "end from timeRemaining), a suspend by her = pause, NO_DELIVERY = stopped (by the pump); id 'minimed-<kind>-<start>'.",
        "alarms [kind, t, cleared]: BG_REQUIRED = bg_required, NO_DELIVERY = delivery_stopped, cleared when no longer said.",
        "parts: the pump battery rising 20 points at once = a new battery. intervals [kind, start, end, why] from the",
        "LOW_GLUCOSE_SUSPENDED markers (suspended for a low, open until resumed; one stamped more than 2 days before the",
        "status is left out: an answer lists 24 h, so its clock is wrong, #315). doses, boluses, maxBasal and covers",
        "(the span whose doses, intervals and bolus details the answer lists in full) as the parse gives them. Banner",
        "and shield names: xDrip+ PumpBannerState / TherapyAlgorithmState (NightscoutFoundation/xDrip e02fd01),",
        "paul1956/CareLink UserMessageConstants (1d48c0e); the 780G's answers in docs/49 'What patientData held'.",
    ],
    "cases": pumpcases,
})


# ================================================================== poll.json

POLL = {"cadence_s": 300, "margin_s": 90, "margin_up_s": 10, "margin_max_s": 150, "min_s": 120,
        "renewBefore_s": 300, "backoff_s": [60, 120, 300, 600], "rateLimited_min_s": 600, "retired_s": 3600}
HEADERS = {"appVersion": APP_VERSION, "os": OS, "discoverVersion": "3.6"}


def after(outcome, now, newest=None, fresh=False, margin=POLL["margin_s"], failures=0, retry_after=None):
    """When to ask next (s, absolute; null = not until the person signs in again) and the margin to use.
    `fresh` = this answer brought a reading newer than the last one."""
    P_ = POLL
    if outcome == "ok":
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


def Q(name, outcome, newest=None, fresh=True, margin=POLL["margin_s"], failures=0, retry_after=None):
    now = NOW
    got = after(outcome, now, None if newest is None else now + newest, fresh, margin, failures, retry_after)
    pc.append({"name": name, "outcome": outcome, "now": now, "newest": None if newest is None else now + newest,
               "fresh": fresh, "margin": margin, "failures": failures,
               "retryAfter": retry_after, "expect": got})


Q("a new reading 84 s old: the next one is due 5 min after it, plus the margin", "ok", newest=-84)
Q("an answer right after the last one's upload: at least min_s from now", "ok", newest=-280)
Q("nothing new this time: the margin grows by 10 s", "ok", newest=-200, fresh=False)
Q("the margin stops at its maximum", "ok", newest=-200, fresh=False, margin=150)
Q("the newest 20 min old (MiniMed Mobile offline): every cadence", "ok", newest=-1200, fresh=False)
Q("no glucose at all yet: every cadence", "ok", newest=None, fresh=False)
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

# MiniMed Mobile's notification on the same phone brings a call forward (Android, #315)
NEWS = {"delay_s": 15, "gap_s": 45, "again_s": 75, "changes_h": 6}


def news(seen, last, planned):
    return min(planned, max(seen + NEWS["delay_s"], last + NEWS["gap_s"]))


def again(seen, heard, now, planned):
    if heard is not None and heard >= seen:
        return planned
    return min(planned, max(now + NEWS["gap_s"], seen + NEWS["again_s"]))


def W(name, seen, last, planned):
    return {"name": name, "seen": seen, "last": last, "planned": planned, "next": news(seen, last, planned)}


def G(name, seen, heard, now, planned):
    return {"name": name, "seen": seen, "heard": heard, "now": now, "planned": planned,
            "next": again(seen, heard, now, planned)}


nc = [W("a new reading's post: 15 s later, before the timed call", 1000, 700, 1090),
      W("the timed call comes first", 1000, 700, 1005),
      W("a pause 20 s after a call: 45 s between two", 1000, 980, 1285),
      W("never asked before", 1000, 0, 1300)]
ng = [G("the answer knows the change: the timed call", 1000, 1009, 1015, 1285),
      G("not yet in CareLink: once more, 75 s after the change", 1000, 900, 1015, 1285),
      G("a late answer: 45 s after it", 1000, 900, 1040, 1285),
      G("the timed call comes first", 1000, 900, 1015, 1050),
      G("no pump in the answer: once more", 1000, None, 1015, 1285)]

dump("poll.json", {
    "_about": [
        "When the CareLink channel asks (docs/51 'CareLink on Android', Mac CareLinkPoll). MiniMed Mobile uploads each",
        "reading about 80 s after the sensor's (docs/49), every 'cadence_s'. After an answer ('ok'), with MiniMed",
        "Mobile's notification live or not (the pump's doses and states come only from CareLink, docs/54 I2): a timed poll: when the answer brought",
        "nothing newer ('fresh' false) the margin grows by margin_up_s up to margin_max_s (it starts at margin_s at",
        "sign-in and app start); next = max(now + min_s, newest + cadence_s + margin) while that is ahead, else now +",
        "cadence_s ('newest' = the newest reading's anchored time). Failures: network / server -> backoff_s by the",
        "failures in a row (the last step repeats); rateLimited -> max(rateLimited_min_s, Retry-After); retired ->",
        "retired_s; signedOut -> null (nothing until the person signs in again). 'renew' = the access token is refreshed",
        "before a call when it expires within renewBefore_s. 'headers' = what Sukrara says it is: display/message's",
        "'appVersion' (the server refuses < 3.7: 'Upgrade application') and 'os', and the discovery path's version",
        "(discovery.json 'discover').",
        "'news' (Android only: MiniMed Mobile's notification on the same phone says when asking is worth it, #315): a new",
        "reading, or a 'change' (another picture, message or pump alert), seen at 'seen' while the next call is planned at",
        "'planned' -> next = min(planned, max(seen + delay_s, last + gap_s)); 'last' = the last call. A change the answer",
        "doesn't know yet ('heard', the pump's last status in it, before 'seen') is asked for once more, never a third time:",
        "'again' -> min(planned, max(now + gap_s, seen + again_s)). At most 'changes_h' changes an hour move a call, so a",
        "picture that flickers never asks more than that. Planned by a 429, a refusal or CareLink being down: nothing moves.",
        "The calls wait by the wall clock and by an exact alarm on Android: a sleeping phone stops a coroutine's clock."
    ],
    **POLL,
    "news": {**NEWS, "cases": nc, "again": ng},
    "headers": HEADERS,
    "cases": pc,
    "renew": rc,
})
