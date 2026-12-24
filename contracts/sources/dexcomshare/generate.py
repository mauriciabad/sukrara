# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# Writes the Dexcom Share source fixtures (python3 -I generate.py): regions.json, signin.json, readings.json,
# rounds.json, poll.json.
# The answers are synthetic, shaped like Dexcom Share's (field names, codes and hosts from pydexcom, nightscout-connect
# and LoopKit's dexcom-share-client-swift: docs/56 "How Dexcom Share works"); every id, name and value here is made up.
# The rules below are THE reference both apps implement; change a rule or a case here, run it, review the diff. No app
# or test ever calls Dexcom's servers with these: tools/dexcom-share-fake answers instead.
import json
import os
import re

HERE = os.path.dirname(os.path.abspath(__file__))
NOW = 1797940800  # 2026-12-22 12:00:00 UTC
ACCOUNT = "0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0"
SESSION = "11111111-2222-4333-8444-555555555555"
SESSION2 = "66666666-7777-4888-9999-aaaaaaaaaaaa"
ZERO = "00000000-0000-0000-0000-000000000000"
UUID = re.compile(r"[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")

# Where an account lives: the person says it (the Dexcom app calls it their country of residence); the server can't be
# asked, a wrong region answers exactly like a wrong password. 'applicationId' names the Share service itself: every
# open client sends these same ids (docs/56 D9).
REGIONS = {
    "us": {"host": "share2.dexcom.com", "applicationId": "d89443d2-327c-4a6f-89e5-496bbb0317db"},
    "ous": {"host": "shareous1.dexcom.com", "applicationId": "d89443d2-327c-4a6f-89e5-496bbb0317db"},
    "jp": {"host": "share.dexcom.jp", "applicationId": "d8665ade-9673-4e27-9ff6-92db4ce13d13"},
}
US = ("US", "PR", "GU", "VI", "AS", "MP")

SERVICE = {
    "path": "/ShareWebServices/Services/",
    "authenticate": "General/AuthenticatePublisherAccount",
    "login": "General/LoginPublisherAccountById",
    "read": "Publisher/ReadPublisherLatestGlucoseValues",
    "method": "POST",
    "headers": {"Content-Type": "application/json", "Accept": "application/json", "User-Agent": "Sukrara/{version}"},
    "timeout_s": 30,
}

# Dexcom's arrow as a rate, the middle of its band (mg/dL/min), as MiniMed's arrows (docs/51 D3): older answers send
# the number, newer ones the name
TRENDS = ["none", "doubleup", "singleup", "fortyfiveup", "flat", "fortyfivedown", "singledown", "doubledown",
          "notcomputable", "rateoutofrange"]
RATE = {"doubleup": 3.5, "singleup": 2.5, "fortyfiveup": 1.5, "flat": 0.0, "fortyfivedown": -1.5, "singledown": -2.5,
        "doubledown": -3.5}

READ = {
    "minutes_max": 1440,   # 24 h: the most Share gives
    "count_max": 288,      # 24 h of a 5-minute sensor
    "full_every_s": 3600,  # the whole day once an hour: a phone or watch that was away uploads its past readings late
    "minutes_min": 60,     # else at least the last hour
    "minutes_slack": 10,
    "double_s": 30,        # one reading uploaded by a phone and a watch, up to a second apart, is one
    "lowest": 13,          # below it a sensor's error code, no glucose
}

POLL = {
    "cadence_s": 300,
    "margin_s": 20,
    "margin_down_s": 5,
    "margin_hold": 2,
    "margin_max_s": 150,
    "retry_s": [30, 60, 90],
    "min_s": 15,
    "backoff_s": [60, 120, 300, 600],
    "refused_s": [900],
    "locked_s": [1800, 3600],
    "rateLimited_min_s": 600,
    "retired_s": 1800,
    "renew_after": 3,       # odd answers to the readings call since the last good one, then one new sign-in
    "renew_every_s": 3600,  # at most one of those an hour
}


def dump(name, obj):
    with open(os.path.join(HERE, name), "w", encoding="utf-8") as f:
        json.dump(obj, f, ensure_ascii=False, indent=1)
        f.write("\n")


# ------------------------------------------------------------------ the rules (THE reference)

ABSURD = 1e15  # no time (ms), amount or glucose is this large: such a number is none, and an app must outlive it


def sane(v):
    """An answer without its absurd numbers: each is as if it weren't there."""
    if isinstance(v, dict):
        return {k: sane(x) for k, x in v.items()}
    if isinstance(v, list):
        return [sane(x) for x in v]
    return None if isinstance(v, (int, float)) and not isinstance(v, bool) and not abs(v) < ABSURD else v


def region_of(country):
    """The region offered first, from the device's own country (an ISO code; None = unknown)."""
    c = (country or "").upper()
    return "us" if c in US else "jp" if c == "JP" else "ous"


def account_name(typed):
    """The account name as it is sent: a username, an email, or a phone number with its + and country code. Spaces
    around it (a phone's keyboard adds one) go; in a phone number also the ones inside. The password is sent as typed."""
    t = typed.strip()
    return re.sub(r"[ ().-]", "", t) if re.fullmatch(r"\+[0-9 ().-]+", t) else t


def parsed(text):
    try:
        return json.loads(text)
    except ValueError:
        return None


def problem(code, text, signing_in, retry_after=None):
    """What an answer that isn't the one asked for says. Share answers a refusal as HTTP 500 with a 'Code'."""
    if code == 429:
        return {"answer": "rateLimited", "retryAfter_s": retry_after}
    if code in (404, 410):
        return {"answer": "retired"}
    body = parsed(text)
    # the readings call answered, but nothing known (a page, another status, a code nobody wrote down): it may be how a
    # session ends that no client has told of. A server that is down (5xx without a code) says nothing of the session
    odd = {"answer": "server"} if signing_in else {"answer": "odd"}
    if code == 200 or not isinstance(body, dict):
        return odd if code < 500 else {"answer": "server"}
    why, message = str(body.get("Code") or ""), str(body.get("Message") or "")
    if "MaxAttempts" in why or "Locked" in why:
        return {"answer": "locked"}
    if why in ("SessionIdNotFound", "SessionNotValid"):
        return {"answer": "expired"}
    if why in ("AccountPasswordInvalid", "SSO_AuthenticateAccountNotFound", "SSO_AuthenticatePasswordInvalid",
               "AccountNotFound"):
        return {"answer": "refused"}
    if why == "SSO_InternalError" and "Cannot Authenticate by Account" in message:
        return {"answer": "refused"}
    if why == "InvalidArgument":
        return {"answer": "refused" if signing_in else "expired"}
    return odd if why or code < 500 else {"answer": "server"}


def signed(code, text, retry_after=None):
    """One answer of either sign-in call: the account's id, then the session's."""
    if code == 200:
        body = parsed(text)
        if isinstance(body, dict):  # newer accounts: an object with the id
            body = body.get("accountId")
        if isinstance(body, str) and UUID.fullmatch(body):
            return {"answer": "refused"} if body == ZERO else {"answer": "ok", "id": body.lower()}
    return problem(code, text, True, retry_after)


def trend(v):
    if isinstance(v, bool):
        return None
    if isinstance(v, int):
        return TRENDS[v] if 0 <= v < len(TRENDS) else None
    return re.sub(r"\s", "", v).lower() if isinstance(v, str) else None


def reading(m):
    """One of Share's readings as [t, mg/dL, rate]: 'WT' (UTC) is its time, 39 is below the sensor's range and 401
    above it (they travel as their numbers, the hub flags them). None = it can't be read."""
    if not isinstance(m, dict):
        return None
    at = re.fullmatch(r"/?Date\((\d+)([+-]\d{4})?\)/?", str(m.get("WT") or ""))
    v = m.get("Value")
    if not at or isinstance(v, bool) or not isinstance(v, (int, float)):
        return None
    return [int(at.group(1)) // 1000, int(v + 0.5), RATE.get(trend(m.get("Trend")))]


def read(code, text, retry_after=None):
    """One answer of the readings call: oldest first, a reading uploaded twice once."""
    if code == 200:
        if not text.strip():
            return {"answer": "expired"}  # a session that is no session answers nothing at all
        body = sane(parsed(text))
        got = [m for m in body if reading(m)] if isinstance(body, list) else []
        if got or body == []:  # rows and none that can be read: no answer anyone knows, never "no readings"
            out = []
            for r in sorted((reading(m) for m in got if m["Value"] >= READ["lowest"]), key=lambda r: r[0]):
                if not (out and r[0] - out[-1][0] <= READ["double_s"] and r[1] == out[-1][1]):
                    out.append(r)
            return {"answer": "ok", "readings": out}
    return problem(code, text, False, retry_after)


def ask(now, newest, last_full):
    """How much the next call asks for."""
    if newest is None or last_full is None or now - last_full >= READ["full_every_s"]:
        return {"minutes": READ["minutes_max"], "maxCount": READ["count_max"]}
    behind = max(0, now - newest + 59) // 60 + READ["minutes_slack"]
    minutes = min(READ["minutes_max"], max(READ["minutes_min"], behind))
    return {"minutes": minutes, "maxCount": min(READ["count_max"], -(-minutes // 5) * 2)}


def round_(account, session, answers, may_sign_in=True, renew=False):
    """One round: the calls it makes, in order, and how it ended. Whatever happens, at most one sign-in a round: a lock
    is counted in sign-ins, and it locks the person's own Dexcom app too. The session kept is used until it is refused.
    'account' and 'session' = the ids kept (None = none). 'answers' = what each call gets, in order. 'signedIn' = Dexcom gave
    a new session in it. 'may_sign_in' False = a sign-in would come before its time ('sign_in_wait'): a session that ends
    then ends the round, with no try. 'renew' = the kept session brings odd answers ('renews'): a new one is asked for
    first, and the old one stays unless Dexcom gives another or refuses the account."""
    calls, left, signed_in, given = [], list(answers), False, False

    def call(name):
        calls.append(name)
        a = left.pop(0)
        return (read if name == "read" else signed)(a["code"], a["text"], a.get("retryAfter"))

    def end(outcome, **more):
        return {"calls": calls, "outcome": outcome, "signedIn": given, "account": account, "session": session, **more}

    def failed(a):
        if a["answer"] == "odd":
            return end("server", odd=True)
        if a["answer"] == "rateLimited":
            return end("rateLimited", retryAfter_s=a["retryAfter_s"])
        return end({"locked": "locked", "refused": "refused", "retired": "retired"}.get(a["answer"], "server"))

    if renew:
        signed_in = True
        a = call("login")
        if a["answer"] in ("refused", "locked"):
            session = None
        if a["answer"] != "ok":
            return failed(a)
        session, given = a["id"], True
    while True:
        if session is None:
            if not may_sign_in:
                return end("rateLimited", retryAfter_s=None)
            if signed_in:
                return end("server")
            signed_in = True
            if account is None:
                a = call("authenticate")
                if a["answer"] != "ok":
                    return failed(a)
                account = a["id"]
            a = call("login")
            if a["answer"] != "ok":
                return failed(a)
            session, given = a["id"], True
        a = call("read")
        if a["answer"] == "ok":
            return end("ok", readings=len(a["readings"]))
        if a["answer"] != "expired":
            return failed(a)
        session = None


def due(newest, now, m):
    """When the next reading should be there: a cadence after the newest, plus the margin."""
    return min(newest, now) + POLL["cadence_s"] + m


def learned(m, streak, misses, now, before, found):
    """The margin, the in-time streak and the misses after an answer at `now` whose newest reading is `found` (None =
    none), `before` the newest known before it (None = none). A reading that wasn't there at its call and was at a later
    one says how late Share has it: the margin goes half the way there (all the way would hold back the quick ones
    after it). In time 'margin_hold' times in a row: a little sooner again. How late Share is isn't written anywhere, so
    the margin goes on looking: about 14 calls an hour, a reading here some seconds after Share has it ('simulated').
    A reading more than a cadence old says nothing (a phone that was away caught up)."""
    if found is None or before is None or found <= before:
        late = before is not None and now >= due(before, now, m)
        return m, streak, misses + 1 if late else misses
    age = now - found
    if misses > 0:
        return (min(m + max(0, age - m + 1) // 2, POLL["margin_max_s"]) if age <= POLL["cadence_s"] else m), 0, 0
    streak += 1
    if streak >= POLL["margin_hold"]:
        return max(m - POLL["margin_down_s"], POLL["margin_s"]), 0, 0
    return m, streak, 0


def timed(now, newest, m, misses=0):
    """Seconds to the next call after an answer. The reading due isn't there: again after each of 'retry_s', then once
    for each reading due. A reading stamped ahead of this clock counts as now. No reading at all: a cadence."""
    c = POLL["cadence_s"]
    if newest is None:
        return c
    at = due(newest, now, m)
    if at > now:
        return max(at - now, POLL["min_s"])
    if misses <= len(POLL["retry_s"]):
        return POLL["retry_s"][max(misses, 1) - 1]
    while at - now < POLL["min_s"]:
        at += c
    return at - now


def after(outcome, failures=1, now=0, newest=None, m=POLL["margin_s"], misses=0, retry_after=None):
    """Seconds to the next call after a round that ended in outcome; None = only when the person acts. 'failures' = how
    many rounds in a row ended in it. A refused password is tried once more by itself (a server in trouble has refused
    good ones), and never again: the person signs in. A locked account: long waits, a try during the lock makes it
    longer."""
    if outcome is None:
        return None
    if outcome == "ok":
        return timed(now, newest, m, misses)
    if outcome == "refused":
        return POLL["refused_s"][failures - 1] if failures <= len(POLL["refused_s"]) else None
    if outcome == "retired":
        return POLL["retired_s"]
    if outcome == "rateLimited":
        return max(POLL["rateLimited_min_s"], retry_after or 0)
    b = POLL["locked_s"] if outcome == "locked" else POLL["backoff_s"]
    return b[min(max(failures, 1) - 1, len(b) - 1)]


NO_TRIES = {"refusals": 0, "refused_at": 0, "locks": 0, "locked_at": 0}


def tried(t, outcome, now):
    """What the sign-ins of one account left behind, after one more round or *Sign in* that ended in outcome. Refusals and
    locks are counted apart, and only a sign-in Dexcom took ('signedIn', whatever the readings call said then) clears them:
    a lock, no network or a server in trouble between two refusals never makes the next one the first again, and readings
    that still come with the kept session ('ok') say nothing of the next sign-in."""
    if outcome == "signedIn":
        return dict(NO_TRIES)
    if outcome == "refused":
        return {**t, "refusals": t["refusals"] + 1, "refused_at": now}
    if outcome == "locked":
        return {**t, "locks": t["locks"] + 1, "locked_at": now}
    return t


def sign_in_wait(t, now):
    """Seconds until the source may sign in by itself: both waits count, the longer one holds. 0 = now, None = never, only
    the person. A clock set back never makes a wait longer than it was."""
    waits = [0]
    for outcome, count, at in (("refused", t["refusals"], t["refused_at"]), ("locked", t["locks"], t["locked_at"])):
        if count:
            w = after(outcome, count)
            if w is None:
                return None
            waits.append(min(w, at + w - now))
    return max(waits)


def renews(odd, now, renewed):
    """Whether the next round asks for a new session although nobody said the kept one is over: 'odd' = the odd answers since
    the last good one, 'renewed' = when the last such try was (None = never)."""
    return odd >= POLL["renew_after"] and (renewed is None or now - renewed >= POLL["renew_every_s"])


# How the source's health (contracts/sources/health.json) takes a round's outcome
HEALTH = {"ok": "ok", "network": "network", "server": "server", "refused": "refused", "locked": "rateLimited",
          "rateLimited": "rateLimited", "retired": "retired"}

# ------------------------------------------------------------------ regions.json

countries = [{"country": c, "region": region_of(c)} for c in ["US", "PR", "ES", "GB", "CA", "AU", "BR", "JP", None]]
names = [{"typed": t, "sent": account_name(t)} for t in
         ["ana_example", " ana_example ", "ana@example.com ", "+34 600 000 000", "+1 (555) 010-0000", "600 000 000",
          "ana.example-2"]]

# ------------------------------------------------------------------ signin.json


def fault(why, message="", sub=None):
    return json.dumps({"Code": why, "Message": message, "SubCode": sub, "TypeName": "FaultException"})


def said(v):
    return json.dumps(v)


signins = []
L = signins.append
L({"name": "the account's id", "code": 200, "text": said(ACCOUNT)})
L({"name": "the id inside an object (newer accounts)", "code": 200, "text": said({"accountId": ACCOUNT})})
L({"name": "capital letters: the same id", "code": 200, "text": said(ACCOUNT.upper())})
L({"name": "an id of zeros is a refusal", "code": 200, "text": said(ZERO)})
L({"name": "wrong password, unknown name or the wrong region: one answer for all three", "code": 500,
   "text": fault("AccountPasswordInvalid", "Publisher account password failed")})
L({"name": "no such account", "code": 500, "text": fault("SSO_AuthenticateAccountNotFound")})
L({"name": "wrong password", "code": 500, "text": fault("SSO_AuthenticatePasswordInvalid")})
L({"name": "refused under the server's own trouble code", "code": 500,
   "text": fault("SSO_InternalError", "Cannot Authenticate by AccountName")})
L({"name": "refused by the account's id", "code": 500,
   "text": fault("SSO_InternalError", "Cannot Authenticate by AccountId")})
L({"name": "the server's own trouble is no refusal", "code": 500, "text": fault("SSO_InternalError", "Timeout")})
L({"name": "an empty name or password", "code": 500, "text": fault("InvalidArgument", "accountName")})
L({"name": "too many tries: locked for a while", "code": 500, "text": fault("SSO_AuthenticateMaxAttemptsExceeded")})
L({"name": "the same as another client spells it", "code": 500, "text": fault("SSO_AuthenticateMaxAttemptsExceeed")})
L({"name": "asked to wait", "code": 429, "retryAfter": 120, "text": ""})
L({"name": "asked to wait without a time", "code": 429, "text": ""})
L({"name": "the service is gone", "code": 404, "text": ""})
L({"name": "stopped at the door (a page, no code): trouble, never a refusal", "code": 403, "text": "<html></html>"})
L({"name": "down", "code": 503, "text": "<html></html>"})
L({"name": "a code nobody knows", "code": 500, "text": fault("SomethingNew")})
L({"name": "an answer that is no id", "code": 200, "text": said("hello")})
L({"name": "an empty answer", "code": 200, "text": ""})
for c in signins:
    c["expect"] = signed(c["code"], c["text"], c.get("retryAfter"))

# ------------------------------------------------------------------ readings.json


def r(t, v, tr="Flat", ms=817, zone="+0100", slashes=False):
    a, b = ("/", "/") if slashes else ("", "")
    d = f"{a}Date({t}{ms:03d}){b}"
    return {"WT": d, "ST": d, "DT": f"{a}Date({t}{ms:03d}{zone}){b}", "Value": v, "Trend": tr}


reads = []
R = reads.append
R({"name": "newest first from Share, oldest first here", "code": 200,
   "text": said([r(NOW - 60, 112), r(NOW - 360, 110), r(NOW - 660, 104, "FortyFiveUp")])})
R({"name": "every arrow by its name", "code": 200, "text": said(
    [r(NOW - 60 - 300 * i, 150, t) for i, t in enumerate(["DoubleUp", "SingleUp", "FortyFiveUp", "Flat", "FortyFiveDown",
                                                          "SingleDown", "DoubleDown", "NotComputable", "RateOutOfRange",
                                                          "None", ""])])})
R({"name": "every arrow by its number, the time between slashes (older servers)", "code": 200,
   "text": said([r(NOW - 60 - 300 * i, 150, i, slashes=True) for i in range(11)])})
R({"name": "an arrow written another way", "code": 200, "text": said([r(NOW - 60, 150, "Forty Five Up"),
                                                                    r(NOW - 360, 150, "flat")])})
R({"name": "no arrow: no rate", "code": 200, "text": said([{"WT": f"Date({NOW - 60}000)", "Value": 99}])})
R({"name": "39 is below the sensor's range, 401 above it", "code": 200,
   "text": said([r(NOW - 60, 39, "SingleDown"), r(NOW - 360, 401, "None"), r(NOW - 660, 40), r(NOW - 960, 400)])})
R({"name": "a sensor's error code is no glucose", "code": 200,
   "text": said([r(NOW - 60, 5, "None"), r(NOW - 360, 0, "None"), r(NOW - 660, 12, "None"), r(NOW - 960, 101)])})
R({"name": "a phone and a watch uploaded the same readings, under a second apart: each once", "code": 200,
   "text": said([r(NOW - 59, 112, ms=104), r(NOW - 60, 112), r(NOW - 360, 110, ms=900), r(NOW - 360, 110, ms=310)])})
R({"name": "two values close together are two readings", "code": 200, "text": said([r(NOW - 60, 112), r(NOW - 80, 118)])})
R({"name": "a reading without a time or a number is skipped", "code": 200,
   "text": said([{"WT": "soon", "Value": 120, "Trend": "Flat"}, {"Value": 120}, {"WT": f"Date({NOW})", "Value": "120"},
                 None, r(NOW - 360, 101)])})
R({"name": "readings without a time: none can be read, which isn't that there are none", "code": 200,
   "text": said([{"Value": 120, "Trend": "Flat"}, {"Value": 118, "Trend": "Flat"}])})
R({"name": "a list of something else", "code": 200, "text": said(["hello", None])})
R({"name": "only a sensor's error codes: read, and no glucose", "code": 200, "text": said([r(NOW - 60, 5, "None")])})
R({"name": "a glucose no number can be is skipped, an arrow is none", "code": 200,
   "text": said([r(NOW - 60, 1e300), r(NOW - 360, 101, 1e300)])})
R({"name": "signed in and nothing there: Share off, no follower, another account, or no sensor running", "code": 200,
   "text": "[]"})
R({"name": "the session is over", "code": 500, "text": fault("SessionIdNotFound", "Session ID not found")})
R({"name": "the session is over, as another server says it", "code": 500, "text": fault("SessionNotValid")})
R({"name": "a session that is no id", "code": 500, "text": fault("InvalidArgument", "sessionId: UUID has to be ...")})
R({"name": "a session of zeros: an answer with nothing in it", "code": 200, "text": ""})
R({"name": "asked to wait", "code": 429, "retryAfter": 900, "text": ""})
R({"name": "the service is gone", "code": 410, "text": ""})
R({"name": "down", "code": 502, "text": "<html></html>"})
R({"name": "trouble with a code", "code": 500, "text": fault("InternalError")})
R({"name": "an answer that isn't Share's", "code": 200, "text": said({"hello": "world"})})
R({"name": "a page instead of an answer", "code": 200, "text": "<html></html>"})
R({"name": "not let in, no code", "code": 401, "text": ""})
R({"name": "stopped at the door (a page)", "code": 403, "text": "<html></html>"})
R({"name": "sent elsewhere", "code": 302, "text": ""})
R({"name": "down, said without a code", "code": 503, "text": said({"Message": "Service Unavailable"})})
for c in reads:
    c["expect"] = read(c["code"], c["text"], c.get("retryAfter"))

asks = [
    {"name": "nothing here yet: the whole day", "newest": None, "lastFull": None},
    {"name": "the newest 6 min old: the last hour", "newest": NOW - 360, "lastFull": NOW - 900},
    {"name": "3 h without internet: since then", "newest": NOW - 10800, "lastFull": NOW - 3000},
    {"name": "an hour since the whole day was asked for: again", "newest": NOW - 360, "lastFull": NOW - 3600},
    {"name": "stamped ahead of this clock", "newest": NOW + 90, "lastFull": NOW - 900},
]
for c in asks:
    c["expect"] = ask(NOW, c["newest"], c["lastFull"])

# ------------------------------------------------------------------ rounds.json

A_ID = {"code": 200, "text": said(ACCOUNT)}
S_ID = {"code": 200, "text": said(SESSION)}
S2_ID = {"code": 200, "text": said(SESSION2)}
DATA = {"code": 200, "text": said([r(NOW - 60, 112), r(NOW - 360, 110)])}
EMPTY = {"code": 200, "text": "[]"}
OVER = {"code": 500, "text": fault("SessionIdNotFound")}
NO = {"code": 500, "text": fault("AccountPasswordInvalid")}
LOCK = {"code": 500, "text": fault("SSO_AuthenticateMaxAttemptsExceeded")}
DOWN = {"code": 503, "text": ""}
ODD = {"code": 401, "text": ""}
rounds = []
D = rounds.append
D({"name": "signing in: the account, a session, the readings", "account": None, "session": None,
   "answers": [A_ID, S_ID, DATA]})
D({"name": "signing in, and Share has no glucose: signed in, nothing to show", "account": None, "session": None,
   "answers": [A_ID, S_ID, EMPTY]})
D({"name": "signing in with a wrong password, name or region: one try, no other region is tried", "account": None,
   "session": None, "answers": [NO]})
D({"name": "signing in to a locked account", "account": None, "session": None, "answers": [LOCK]})
D({"name": "signing in while Dexcom is down", "account": None, "session": None, "answers": [DOWN]})
D({"name": "the account answers, the session doesn't", "account": None, "session": None, "answers": [A_ID, DOWN]})
D({"name": "an ordinary round: one call", "account": ACCOUNT, "session": SESSION, "answers": [DATA]})
D({"name": "the session is over: a new one, and the readings in the same round", "account": ACCOUNT, "session": SESSION,
   "answers": [OVER, S2_ID, DATA]})
D({"name": "nothing at all in the answer: the same", "account": ACCOUNT, "session": SESSION,
   "answers": [{"code": 200, "text": ""}, S2_ID, DATA]})
D({"name": "the new session is refused too: trouble, no second sign-in this round", "account": ACCOUNT,
   "session": SESSION, "answers": [OVER, S2_ID, OVER]})
D({"name": "the password was changed: refused at the new session", "account": ACCOUNT, "session": SESSION,
   "answers": [OVER, NO]})
D({"name": "locked at the new session", "account": ACCOUNT, "session": SESSION, "answers": [OVER, LOCK]})
D({"name": "Dexcom is down: the session stays", "account": ACCOUNT, "session": SESSION, "answers": [DOWN]})
D({"name": "asked to wait: the session stays", "account": ACCOUNT, "session": SESSION,
   "answers": [{"code": 429, "retryAfter": 900, "text": ""}]})
D({"name": "started again with no session kept: the account's id is known", "account": ACCOUNT, "session": None,
   "answers": [S_ID, DATA]})
D({"name": "an odd answer: trouble, and the session stays", "account": ACCOUNT, "session": SESSION, "answers": [ODD]})
D({"name": "too many odd ones: a new session first, though nobody said the old one is over", "account": ACCOUNT,
   "session": SESSION, "renew": True, "answers": [S2_ID, DATA]})
D({"name": "the new session brings an odd answer too: it stays, no second sign-in", "account": ACCOUNT, "session": SESSION,
   "renew": True, "answers": [S2_ID, ODD]})
D({"name": "a new session asked for while Dexcom is down: the old one stays", "account": ACCOUNT, "session": SESSION,
   "renew": True, "answers": [DOWN]})
D({"name": "a new session refused: the password was changed", "account": ACCOUNT, "session": SESSION, "renew": True,
   "answers": [NO]})
D({"name": "the session is over before a sign-in may be tried (locked in the form a moment ago): none is", "account": ACCOUNT,
   "session": SESSION, "maySignIn": False, "answers": [OVER]})
for c in rounds:
    c["expect"] = round_(c["account"], c["session"], c["answers"], c.get("maySignIn", True), c.get("renew", False))
    assert len(c["expect"]["calls"]) == len(c["answers"]), c["name"]
    assert c["expect"]["calls"].count("login") <= 1 and c["expect"]["calls"].count("authenticate") <= 1

# ------------------------------------------------------------------ poll.json

afters = []
W = afters.append
W({"name": "in time: a cadence after the reading, plus the margin", "outcome": "ok", "newest": NOW - 20})
W({"name": "a reading 4 min old", "outcome": "ok", "newest": NOW - 240})
W({"name": "the one due isn't there: soon again", "outcome": "ok", "newest": NOW - 320, "misses": 1})
W({"name": "still not there", "outcome": "ok", "newest": NOW - 350, "misses": 2})
W({"name": "a third time", "outcome": "ok", "newest": NOW - 410, "misses": 3})
W({"name": "after that, once for each reading due", "outcome": "ok", "newest": NOW - 500, "misses": 4})
W({"name": "nothing new for an hour: still once for each", "outcome": "ok", "newest": NOW - 3700, "misses": 15})
W({"name": "no glucose at all yet: a cadence", "outcome": "ok", "newest": None})
W({"name": "a reading stamped ahead of this clock counts as now", "outcome": "ok", "newest": NOW + 200})
W({"name": "a learned margin", "outcome": "ok", "newest": NOW - 75, "margin": 75})
W({"name": "a failure", "outcome": "server"})
W({"name": "the second", "outcome": "server", "failures": 2})
W({"name": "many: at most 10 min apart", "outcome": "network", "failures": 9})
W({"name": "the password refused: once more, in 15 min", "outcome": "refused"})
W({"name": "refused twice: never again by itself", "outcome": "refused", "failures": 2})
W({"name": "locked: half an hour", "outcome": "locked"})
W({"name": "still locked: an hour", "outcome": "locked", "failures": 2})
W({"name": "asked to wait, no time said", "outcome": "rateLimited"})
W({"name": "asked to wait 15 min", "outcome": "rateLimited", "retryAfter": 900})
W({"name": "the service is gone", "outcome": "retired"})
W({"name": "not set up", "outcome": None})
for c in afters:
    c["wait_s"] = after(c["outcome"], c.get("failures", 1), NOW, c.get("newest"), c.get("margin", POLL["margin_s"]),
                        c.get("misses", 0), c.get("retryAfter"))

margins = []
M = margins.append
M({"name": "the first answer says nothing", "margin": 20, "streak": 0, "misses": 0, "before": None, "found": NOW - 200})
M({"name": "in time", "margin": 50, "streak": 0, "misses": 0, "before": NOW - 350, "found": NOW - 50})
M({"name": "not there yet", "margin": 20, "streak": 1, "misses": 0, "before": NOW - 320, "found": NOW - 320})
M({"name": "found 30 s later: half the way there", "margin": 20, "streak": 1, "misses": 1, "before": NOW - 350,
   "found": NOW - 50})
M({"name": "very late: at most the longest margin", "margin": 120, "streak": 0, "misses": 3, "before": NOW - 520,
   "found": NOW - 220})
M({"name": "in time twice in a row: a little sooner", "margin": 50, "streak": 1, "misses": 0, "before": NOW - 350,
   "found": NOW - 50})
M({"name": "never sooner than the first margin", "margin": 20, "streak": 1, "misses": 0, "before": NOW - 320,
   "found": NOW - 20})
M({"name": "a phone that was away caught up with old readings: nothing learned", "margin": 20, "streak": 1, "misses": 8,
   "before": NOW - 3600, "found": NOW - 700})
for c in margins:
    m_, s_, x_ = learned(c["margin"], c["streak"], c["misses"], NOW, c["before"], c["found"])
    c["expect"] = {"margin": m_, "streak": s_, "misses": x_}


# One account's sign-ins over time: after each step, how long the source waits before it signs in by itself ('wait_s': 0 =
# it may now, null = only the person). 'outcome' null = nothing happened, time passed. *Sign in* in the form counts here
# only when it met a lock (docs/56 D5).
tries = []
T = tries.append
T({"name": "refused: once more in 15 min, then only the person", "steps": [
    {"at_s": 0, "outcome": "refused"}, {"at_s": 300, "outcome": None}, {"at_s": 900, "outcome": None},
    {"at_s": 900, "outcome": "refused"}, {"at_s": 90000, "outcome": None}]})
T({"name": "refused, locked, refused: the second refusal, whatever was between", "steps": [
    {"at_s": 0, "outcome": "refused"}, {"at_s": 900, "outcome": "locked"}, {"at_s": 1800, "outcome": None},
    {"at_s": 2700, "outcome": "refused"}, {"at_s": 90000, "outcome": None}]})
T({"name": "no network, a server in trouble or being asked to wait between two refusals grant no try", "steps": [
    {"at_s": 0, "outcome": "refused"}, {"at_s": 900, "outcome": "network"}, {"at_s": 960, "outcome": "server"},
    {"at_s": 1080, "outcome": "rateLimited"}, {"at_s": 1680, "outcome": "refused"}]})
T({"name": "locked again and again: longer waits", "steps": [
    {"at_s": 0, "outcome": "locked"}, {"at_s": 1800, "outcome": "locked"}, {"at_s": 5400, "outcome": "locked"}]})
T({"name": "refused, and the person met the lock in the form: the lock's wait is the longer one", "steps": [
    {"at_s": 0, "outcome": "refused"}, {"at_s": 600, "outcome": "locked"}, {"at_s": 900, "outcome": None},
    {"at_s": 2400, "outcome": None}]})
T({"name": "locked in the form while the kept session still reads: the readings end no lock", "steps": [
    {"at_s": 0, "outcome": "locked"}, {"at_s": 200, "outcome": "ok"}, {"at_s": 500, "outcome": "ok"},
    {"at_s": 1800, "outcome": "ok"}]})
T({"name": "an accepted sign-in clears both", "steps": [
    {"at_s": 0, "outcome": "refused"}, {"at_s": 900, "outcome": "locked"}, {"at_s": 2700, "outcome": "signedIn"},
    {"at_s": 90000, "outcome": "refused"}]})
T({"name": "the clock set back an hour: never longer than the wait was", "steps": [
    {"at_s": 0, "outcome": "locked"}, {"at_s": -3600, "outcome": None}]})
for c in tries:
    t_ = dict(NO_TRIES)
    for s in c["steps"]:
        t_ = tried(t_, s["outcome"], NOW + s["at_s"])
        s["wait_s"] = sign_in_wait(t_, NOW + s["at_s"])

renewals = [
    {"name": "two odd answers", "odd": 2, "renewed": None},
    {"name": "three: a new session", "odd": 3, "renewed": None},
    {"name": "still odd with it: not again so soon", "odd": 9, "renewed": NOW - 3599},
    {"name": "an hour later: once more", "odd": 20, "renewed": NOW - 3600},
]
for c in renewals:
    c["renew"] = renews(c["odd"], NOW, c["renewed"])


def simulate(lags, hours, gap=None):
    """A sensor every 5 min whose reading i Share has lags[i % len] seconds later ('gap' = (from, to) minutes in which
    nothing uploads; all of it comes at its end). Returns the calls an hour and how long after Share had them readings
    arrived."""
    end = hours * 3600
    has = []
    for i in range(end // 300):
        t = i * 300
        up = t + lags[i % len(lags)]
        if gap and gap[0] * 60 <= up < gap[1] * 60:
            up = gap[1] * 60
        has.append((t, up))
    now, m, streak, misses, newest, calls, waits_ = 7, POLL["margin_s"], 0, 0, None, 0, []
    here = set()
    while now < end:
        calls += 1
        there = [(t, up) for t, up in has if up <= now]
        found = max((t for t, _ in there), default=None)
        waits_ += [now - up for t, up in there if t not in here and newest is not None]
        here |= {t for t, _ in there}
        m, streak, misses = learned(m, streak, misses, now, newest, found)
        newest = found if newest is None or (found is not None and found > newest) else newest
        now += timed(now, newest, m, misses)
    waits_.sort()
    return {"callsPerHour": round(calls / hours, 1), "lateMedian_s": waits_[len(waits_) // 2], "lateMax_s": waits_[-1],
            "margin": m}


SIMS = [
    {"name": "Share has it after 10 s", "lags": [10], "hours": 6},
    {"name": "after 45 s", "lags": [45], "hours": 6},
    {"name": "between 15 and 90 s", "lags": [15, 40, 90, 25, 60, 20, 75], "hours": 6},
    {"name": "the phone away for an hour", "lags": [30], "hours": 6, "gap": [120, 180]},
]
for c in SIMS:
    c["expect"] = simulate(c["lags"], c["hours"], c.get("gap"))

ABOUT = "Written by generate.py: the rules are there. Synthetic, never a real account's."
dump("regions.json", {"_about": [ABOUT, "Where Dexcom Share is asked, by the account's region (what the person says their "
                                 "country of residence is); the region offered first by the device's country; the name as sent."],
                      "service": SERVICE, "regions": REGIONS, "countries": countries, "names": names})
dump("signin.json", {"_about": [ABOUT, "One answer of AuthenticatePublisherAccount or LoginPublisherAccountById ('code' + "
                                "'text', the body as it came) -> what it means."], "cases": signins})
dump("readings.json", {"_about": [ABOUT, "One answer of ReadPublisherLatestGlucoseValues -> the readings [t, mg/dL, rate], "
                                  "oldest first (source id dexcom-share). 'asks' = how much a call asks for at 'now'. Rows and none "
                                  "with a time and a number = 'odd', never an answer without readings; a number of 1e15 or more "
                                  "is none."],
                       "now": NOW, "read": READ, "rates": RATE, "cases": reads, "asks": asks})
dump("rounds.json", {"_about": [ABOUT, "One round of calls: from the ids kept, the answers it gets -> the calls it makes, "
                                "its outcome and the ids to keep. 'health' = the outcome in contracts/sources/health.json. "
                                "'maySignIn' false = its time hasn't come (poll.json 'tries'); 'renew' = a new session is "
                                "asked for first (poll.json 'renewals'); 'signedIn' = Dexcom gave a "
                                "session in it; 'odd' = the answer was one nobody knows."],
                     "health": HEALTH, "cases": rounds})
dump("poll.json", {"_about": [ABOUT, "When the next call goes: 'after' (at 'now'), what each answer teaches the margin "
                              "('learned', at 'now'), and what that gives over hours ('simulated', no case to run).",
                              "'tries' = one account's sign-ins over time ('at_s' from 'now'): how long the source waits "
                              "before it signs in by itself (0 = it may, null = only the person); 'signedIn' = Dexcom took one. 'renewals' = whether odd "
                              "answers ask for a new session (at 'now')."],
                   "now": NOW, "poll": POLL, "after": afters, "tries": tries, "renewals": renewals, "learned": margins,
                   "simulated": SIMS})
