# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""The store APIs the release uses (#187): Google Play (Android Publisher v3) and App Store Connect, Python 3.9 stdlib
plus `openssl` for the JWT signatures. The keys stay where they are (never printed, never copied into the repo):

- Play: the service account `~/.android/sukrara-play.json` (SUKRARA_PLAY_KEY), testing-track rights only.
- App Store Connect: `~/.apple-dev/release-AuthKey_<id>.p8`, the App Manager key (ASC_KEY) and `~/.apple-dev/asc-issuer-id` (ASC_ISSUER_ID).

Read-only checks (nothing is changed; the Play edit is deleted, never committed):

    python3 tools/release/stores.py play-tracks    # edits.insert → tracks.list → edits.delete
    python3 tools/release/stores.py asc-builds     # the app's latest builds and their processing / compliance state
"""
import base64
import glob
import json
import os
import re
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request

PACKAGE = "app.mauri.sukrara"
BUNDLE_ID = "app.mauri.sukrara"
PLAY_API = "https://androidpublisher.googleapis.com/androidpublisher/v3/applications/" + PACKAGE
PLAY_UPLOAD = "https://androidpublisher.googleapis.com/upload/androidpublisher/v3/applications/" + PACKAGE
PLAY_SCOPE = "https://www.googleapis.com/auth/androidpublisher"
ASC_API = "https://api.appstoreconnect.apple.com"
PLAY_NOTES_MAX = 500  # Play's limit per language


class ApiError(Exception):
    def __init__(self, status, message):
        Exception.__init__(self, "HTTP %s: %s" % (status, message))
        self.status = status
        self.message = message


def b64url(data):
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode()


def jwt_signing_input(header, claims):
    return "%s.%s" % (b64url(json.dumps(header, separators=(",", ":")).encode()),
                      b64url(json.dumps(claims, separators=(",", ":")).encode()))


def openssl_sign(data, key_pem=None, key_file=None):
    """SHA-256 signature of `data` by openssl (RSA: PKCS#1 v1.5; EC: DER ECDSA). The key goes in on stdin (key_pem) or
    stays in its own file (key_file): never on a command line, never in a temporary file."""
    with tempfile.TemporaryDirectory() as tmp:
        path = os.path.join(tmp, "in")
        with open(path, "wb") as f:
            f.write(data)
        cmd = ["openssl", "dgst", "-sha256", "-sign", key_file or "/dev/stdin", path]
        r = subprocess.run(cmd, input=key_pem.encode() if key_pem else None, capture_output=True)
    if r.returncode != 0 or not r.stdout:
        raise RuntimeError("openssl couldn't sign (exit %d)" % r.returncode)  # stderr could quote the key: not shown
    return r.stdout


def der_to_raw(der, size=32):
    """A DER ECDSA signature (SEQUENCE of two INTEGERs) → r ‖ s, each `size` bytes, as JWS ES256 wants it."""
    def read_len(i):
        n = der[i]
        if n < 0x80:
            return n, i + 1
        k = n & 0x7F
        return int.from_bytes(der[i + 1:i + 1 + k], "big"), i + 1 + k
    if der[0] != 0x30:
        raise ValueError("not a DER sequence")
    _, i = read_len(1)
    out = b""
    for _ in range(2):
        if der[i] != 0x02:
            raise ValueError("not a DER integer")
        n, i = read_len(i + 1)
        v = der[i:i + n].lstrip(b"\0")
        if len(v) > size:
            raise ValueError("integer longer than %d bytes" % size)
        out += v.rjust(size, b"\0")
        i += n
    return out


def google_claims(email, now, token_uri="https://oauth2.googleapis.com/token"):
    return {"iss": email, "scope": PLAY_SCOPE, "aud": token_uri, "iat": now, "exp": now + 3600}


def asc_claims(issuer, now):
    return {"iss": issuer, "iat": now, "exp": now + 1200, "aud": "appstoreconnect-v1"}  # 20 minutes at most


def http(method, url, headers=None, body=None, data=None, timeout=600):
    """JSON in, JSON out. `body` is sent as JSON, `data` as raw bytes (headers name the type)."""
    headers = dict(headers or {})
    if body is not None:
        data = json.dumps(body).encode()
        headers["Content-Type"] = "application/json"
    req = urllib.request.Request(url, data=data, method=method, headers=headers)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            raw = r.read()
    except urllib.error.HTTPError as e:
        raw = e.read()
        try:
            err = json.loads(raw)
            msg = err.get("error", {}).get("message") if isinstance(err.get("error"), dict) else None
            if not msg and err.get("errors"):
                msg = "; ".join("%s: %s" % (x.get("title", ""), x.get("detail", "")) for x in err["errors"])
            msg = msg or err.get("error_description") or raw.decode(errors="replace")[:500]
        except ValueError:
            msg = raw.decode(errors="replace")[:500]
        raise ApiError(e.code, msg)
    return json.loads(raw) if raw.strip() else {}


# --- Google Play -----------------------------------------------------------------------------------------------------

def play_track_body(track, version, code, notes, status="completed"):
    """The tracks.update body: one release of one version code on `track`, with its notes per language."""
    for lang, text in notes.items():
        if not text.strip():
            raise ValueError("empty Play notes for %s" % lang)
        if len(text) > PLAY_NOTES_MAX:
            raise ValueError("Play notes for %s are %d characters (at most %d)" % (lang, len(text), PLAY_NOTES_MAX))
    return {
        "track": track,
        "releases": [{
            "name": version,
            "versionCodes": [str(code)],
            "status": status,
            "releaseNotes": [{"language": lang, "text": notes[lang]} for lang in sorted(notes)],
        }],
    }


def track_has(track, code):
    """The release of `track` (a tracks.get / tracks.list item) that carries version code `code`, or None."""
    for rel in track.get("releases", []):
        if str(code) in [str(c) for c in rel.get("versionCodes", [])]:
            return rel
    return None


class Play:
    def __init__(self, key_path=None):
        self.key_path = key_path or os.environ.get("SUKRARA_PLAY_KEY") or os.path.expanduser("~/.android/sukrara-play.json")
        self._token = None

    def token(self):
        if self._token and self._token[1] > time.time() + 60:
            return self._token[0]
        with open(self.key_path) as f:
            sa = json.load(f)
        now = int(time.time())
        token_uri = sa.get("token_uri", "https://oauth2.googleapis.com/token")
        signing = jwt_signing_input({"alg": "RS256", "typ": "JWT"}, google_claims(sa["client_email"], now, token_uri))
        jwt = signing + "." + b64url(openssl_sign(signing.encode(), key_pem=sa["private_key"]))
        del sa
        form = urllib.parse.urlencode({"grant_type": "urn:ietf:params:oauth:grant-type:jwt-bearer", "assertion": jwt})
        r = http("POST", token_uri, {"Content-Type": "application/x-www-form-urlencoded"}, data=form.encode())
        self._token = (r["access_token"], now + int(r.get("expires_in", 3600)))
        return self._token[0]

    def call(self, method, path, body=None, data=None, upload=False, query=None):
        url = (PLAY_UPLOAD if upload else PLAY_API) + path
        if query:
            url += "?" + urllib.parse.urlencode(query)
        headers = {"Authorization": "Bearer " + self.token()}
        if data is not None:
            headers["Content-Type"] = "application/octet-stream"
        return http(method, url, headers, body=body, data=data)

    def insert_edit(self):
        return self.call("POST", "/edits", body={})["id"]

    def delete_edit(self, edit):
        self.call("DELETE", "/edits/%s" % edit)

    def tracks(self, edit):
        return self.call("GET", "/edits/%s/tracks" % edit).get("tracks", [])

    def track(self, edit, name):
        return self.call("GET", "/edits/%s/tracks/%s" % (edit, name))

    def bundles(self, edit):
        return self.call("GET", "/edits/%s/bundles" % edit).get("bundles", [])

    def upload_bundle(self, edit, path):
        with open(path, "rb") as f:
            data = f.read()
        return self.call("POST", "/edits/%s/bundles" % edit, data=data, upload=True, query={"uploadType": "media"})

    def update_track(self, edit, body):
        return self.call("PUT", "/edits/%s/tracks/%s" % (edit, body["track"]), body=body)

    def commit(self, edit, not_for_review=False):
        return self.call("POST", "/edits/%s:commit" % edit,
                         query={"changesNotSentForReview": "true"} if not_for_review else None)


# --- App Store Connect -----------------------------------------------------------------------------------------------

def asc_key_paths():
    key = os.environ.get("ASC_KEY") or next(iter(sorted(glob.glob(os.path.expanduser("~/.apple-dev/release-AuthKey_*.p8")))), "")
    issuer = os.environ.get("ASC_ISSUER_ID", "")
    if not issuer:
        try:
            with open(os.path.expanduser("~/.apple-dev/asc-issuer-id")) as f:
                issuer = f.read().strip()
        except OSError:
            pass
    return key, issuer


def asc_key_id(path):
    """The Key ID in a key file's name (`[<prefix>-]AuthKey_<id>.p8`, Apple's name with an optional prefix)."""
    m = re.search(r"AuthKey_([A-Z0-9]+)\.p8$", os.path.basename(path))
    if not m:
        raise RuntimeError("%s isn't named [<prefix>-]AuthKey_<KEY ID>.p8" % path)
    return m.group(1)


def asc_submission_bodies(app_id, version_id, platform="MAC_OS"):
    """The App Review submission: a review submission for the platform, its one item (the App Store version), then the
    PATCH that submits it."""
    return (
        {"data": {"type": "reviewSubmissions", "attributes": {"platform": platform},
                  "relationships": {"app": {"data": {"type": "apps", "id": app_id}}}}},
        lambda submission_id: {"data": {"type": "reviewSubmissionItems", "relationships": {
            "reviewSubmission": {"data": {"type": "reviewSubmissions", "id": submission_id}},
            "appStoreVersion": {"data": {"type": "appStoreVersions", "id": version_id}}}}},
        lambda submission_id: {"data": {"type": "reviewSubmissions", "id": submission_id,
                                        "attributes": {"submitted": True}}},
    )


ASC_WHATS_NEW_MAX = 4000
# App Store version states (appVersionState, else the older appStoreState).
ASC_EDITABLE = {"PREPARE_FOR_SUBMISSION", "READY_FOR_REVIEW", "DEVELOPER_REJECTED", "REJECTED", "METADATA_REJECTED",
                "INVALID_BINARY"}
ASC_IN_FLIGHT = {"WAITING_FOR_REVIEW", "IN_REVIEW", "ACCEPTED", "PENDING_APPLE_RELEASE", "PENDING_DEVELOPER_RELEASE",
                 "PROCESSING_FOR_DISTRIBUTION", "PROCESSING_FOR_APP_STORE", "WAITING_FOR_EXPORT_COMPLIANCE"}
ASC_LIVE = {"READY_FOR_DISTRIBUTION", "READY_FOR_SALE"}


def asc_version_plan(versions, version):
    """What the release does with the App Store, given the app's versions for the platform ([{id, version, state}],
    any order) and the version being released:
      ("done", id, why)    this version is already submitted, in review or live (re-running is safe)
      ("wait", id, why)    another version is in review or waiting to release: Apple allows one at a time, so this
                           release stays on TestFlight and the next release after that review submits the newest
      ("reuse", id, why)   the one editable version (never submitted, rejected or removed from review) becomes this one
      ("create", None, why) a new version (every earlier one is live or replaced)
    (submit_for_review sets "What's New" only when a version is live: the first version has none.)"""
    for v in versions:
        if v["version"] == version and (v["state"] in ASC_IN_FLIGHT or v["state"] in ASC_LIVE):
            return ("done", v["id"], "%s is %s" % (version, v["state"]))
    for v in versions:
        if v["state"] in ASC_IN_FLIGHT:
            return ("wait", v["id"], "%s is %s (one version in review at a time)" % (v["version"], v["state"]))
    for v in versions:
        if v["state"] in ASC_EDITABLE:
            return ("reuse", v["id"], "%s (%s) becomes %s" % (v["version"], v["state"], version))
    return ("create", None, "a new App Store version %s" % version)


class AppStoreConnect:
    def __init__(self, key_path=None, issuer=None):
        k, i = asc_key_paths()
        self.key_path = key_path or k
        self.issuer = issuer or i
        if not self.key_path or not self.issuer:
            raise RuntimeError("no App Store Connect API key or issuer (ASC_KEY, ASC_ISSUER_ID or ~/.apple-dev)")
        self.key_id = asc_key_id(self.key_path)

    def token(self):
        signing = jwt_signing_input({"alg": "ES256", "kid": self.key_id, "typ": "JWT"},
                                    asc_claims(self.issuer, int(time.time())))
        return signing + "." + b64url(der_to_raw(openssl_sign(signing.encode(), key_file=self.key_path)))

    def call(self, method, path, params=None, body=None):
        url = ASC_API + path + ("?" + urllib.parse.urlencode(params) if params else "")
        return http(method, url, {"Authorization": "Bearer " + self.token()}, body=body)

    def app_id(self, bundle_id=BUNDLE_ID):
        apps = self.call("GET", "/v1/apps", {"filter[bundleId]": bundle_id, "fields[apps]": "bundleId,name"})["data"]
        if not apps:
            raise RuntimeError("App Store Connect has no app %s" % bundle_id)
        return apps[0]["id"]

    def builds(self, app_id, version=None, build=None, limit=10, platform="MAC_OS"):
        """The app's builds, newest upload first: [{id, version (CFBundleVersion), marketing version, processingState,
        usesNonExemptEncryption, uploadedDate, expired}]."""
        params = {"filter[app]": app_id, "filter[preReleaseVersion.platform]": platform, "sort": "-uploadedDate", "limit": str(limit), "include": "preReleaseVersion",
                  "fields[builds]": "version,processingState,usesNonExemptEncryption,uploadedDate,expired,preReleaseVersion",
                  "fields[preReleaseVersions]": "version,platform"}
        if version:
            params["filter[preReleaseVersion.version]"] = version
        if build:
            params["filter[version]"] = build
        r = self.call("GET", "/v1/builds", params)
        pre = {x["id"]: x["attributes"].get("version") for x in r.get("included", []) if x["type"] == "preReleaseVersions"}
        out = []
        for b in r["data"]:
            a = b["attributes"]
            rel = ((b.get("relationships") or {}).get("preReleaseVersion") or {}).get("data") or {}
            out.append({"id": b["id"], "build": a.get("version"), "version": pre.get(rel.get("id")),
                        "state": a.get("processingState"), "encryption": a.get("usesNonExemptEncryption"),
                        "uploaded": a.get("uploadedDate"), "expired": a.get("expired")})
        return out

    def versions(self, app_id, platform="MAC_OS"):
        """The app's App Store versions for the platform: [{id, version, state, release}]."""
        data = self.call("GET", "/v1/apps/%s/appStoreVersions" % app_id, {
            "filter[platform]": platform, "limit": "20",
            "fields[appStoreVersions]": "versionString,appVersionState,appStoreState,releaseType"})["data"]
        return [{"id": d["id"], "version": d["attributes"].get("versionString"),
                 "state": d["attributes"].get("appVersionState") or d["attributes"].get("appStoreState"),
                 "release": d["attributes"].get("releaseType")} for d in data]

    def submit_for_review(self, app_id, version, build_id, whats_new, platform="MAC_OS"):
        """The App Store version `version` with build `build_id`, released automatically after approval, its "What's New"
        ({locale: text}) set when an earlier version is live, submitted for App Review. Needs a key with App Manager
        or Admin access (the Developer key gets 403). Returns (action, why) from asc_version_plan."""
        versions = self.versions(app_id, platform)
        action, version_id, why = asc_version_plan(versions, version)
        if action in ("done", "wait"):
            return action, why
        attrs = {"versionString": version, "releaseType": "AFTER_APPROVAL"}
        if action == "reuse":
            self.call("PATCH", "/v1/appStoreVersions/%s" % version_id,
                      body={"data": {"type": "appStoreVersions", "id": version_id, "attributes": attrs}})
        else:
            attrs["platform"] = platform
            version_id = self.call("POST", "/v1/appStoreVersions", body={"data": {
                "type": "appStoreVersions", "attributes": attrs,
                "relationships": {"app": {"data": {"type": "apps", "id": app_id}}}}})["data"]["id"]
        self.call("PATCH", "/v1/appStoreVersions/%s/relationships/build" % version_id,
                  body={"data": {"type": "builds", "id": build_id}})
        if any(v["state"] in ASC_LIVE for v in versions):
            locs = self.call("GET", "/v1/appStoreVersions/%s/appStoreVersionLocalizations" % version_id,
                             {"fields[appStoreVersionLocalizations]": "locale"})["data"]
            for loc in locs:
                text = whats_new.get(loc["attributes"]["locale"]) or whats_new.get("en-US")
                self.call("PATCH", "/v1/appStoreVersionLocalizations/%s" % loc["id"], body={"data": {
                    "type": "appStoreVersionLocalizations", "id": loc["id"], "attributes": {"whatsNew": text}}})
        held = self.call("GET", "/v1/reviewSubmissions", {
            "filter[app]": app_id, "filter[platform]": platform, "filter[state]": "UNRESOLVED_ISSUES,READY_FOR_REVIEW",
            "include": "items", "fields[reviewSubmissionItems]": "state"})
        rejected = {i["id"] for i in held.get("included", [])
                    if i["type"] == "reviewSubmissionItems" and i["attributes"].get("state") == "REJECTED"}
        by_state = {}
        for s in held["data"]:
            by_state.setdefault(s["attributes"]["state"], []).append(s)
        create, item, submit = asc_submission_bodies(app_id, version_id, platform)
        if by_state.get("UNRESOLVED_ISSUES"):
            # App Review rejected it (docs/20-publishing.md › rejected 2026-11-30): it can't take a new item and no
            # other submission can start, so its rejected item (this version, edited above) is marked resolved and
            # the same submission goes back to review.
            sub = by_state["UNRESOLVED_ISSUES"][0]
            submission_id = sub["id"]
            for ref in ((sub.get("relationships") or {}).get("items") or {}).get("data") or []:
                if ref["id"] in rejected:
                    self.call("PATCH", "/v1/reviewSubmissionItems/%s" % ref["id"], body={"data": {
                        "type": "reviewSubmissionItems", "id": ref["id"], "attributes": {"resolved": True}}})
        elif by_state.get("READY_FOR_REVIEW"):
            # a draft submission already holds this version (added for review by hand, never submitted)
            submission_id = by_state["READY_FOR_REVIEW"][0]["id"]
        else:
            submission_id = self.call("POST", "/v1/reviewSubmissions", body=create)["data"]["id"]
            self.call("POST", "/v1/reviewSubmissionItems", body=item(submission_id))
        self.call("PATCH", "/v1/reviewSubmissions/%s" % submission_id, body=submit(submission_id))
        return "submitted", why


# --- read-only checks ------------------------------------------------------------------------------------------------

def play_tracks():
    play = Play()
    edit = play.insert_edit()
    print("edits.insert: edit opened")
    try:
        for t in play.tracks(edit):
            rels = ["%s %s %s" % (r.get("name", "?"), "/".join(r.get("versionCodes", [])), r.get("status"))
                    for r in t.get("releases", [])]
            print("  %-12s %s" % (t["track"], "; ".join(rels) or "(no release)"))
        print("  bundles: %s" % ", ".join(sorted(str(b["versionCode"]) for b in play.bundles(edit))))
    finally:
        play.delete_edit(edit)
        print("edits.delete: edit discarded, nothing committed")


def asc_builds():
    asc = AppStoreConnect()
    app = asc.app_id()
    print("app %s (%s)" % (app, BUNDLE_ID))
    for b in asc.builds(app, limit=5):
        print("  %-8s %-24s %-10s encryption=%s uploaded=%s" % (b["version"], b["build"], b["state"], b["encryption"],
                                                                b["uploaded"]))
    for v in asc.versions(app):
        print("  App Store %-8s %-28s release=%s" % (v["version"], v["state"], v["release"]))


if __name__ == "__main__":
    cmds = {"play-tracks": play_tracks, "asc-builds": asc_builds}
    if len(sys.argv) != 2 or sys.argv[1] not in cmds:
        sys.exit(__doc__)
    try:
        cmds[sys.argv[1]]()
    except (ApiError, RuntimeError, OSError) as e:
        sys.exit("%s: %s" % (sys.argv[1], e))
