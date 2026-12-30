#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""Pebble's store (docs/20-publishing.md › Pebble's store): the listings, what the store shows, and a new version of an app
that is there already. release.py asks GitHub for the upload; .github/workflows/pebble-store.yml runs it.

    python3 tools/release/pebble_store.py check                   the listings (apps/pebble/<app>/store): texts, pictures
    python3 tools/release/pebble_store.py shows                   what the store shows of each app
    python3 tools/release/pebble_store.py first <app>             the first publication, by hand: what goes in each field
    python3 tools/release/pebble_store.py publish <tag> --file <file.pbw> [--root <checkout of the tag>] [--dry-run]

`publish` runs only on GitHub: the store takes GitHub's own word for which repository, workflow file and branch is asking
(an identity that lives some minutes), so there is no password to keep. It can't make a new listing, the store refuses that:
the first version is a person's decision. In order: the file is this app's and this version's, the listing is complete, the
store takes the identity and has the app under the id that pebble.json says, the version is new and the highest; then it sends the
file with its notes and pictures, and reads the store until it gives out this very file.
--dry-run does all of it but the sending; away from GitHub it also leaves the identity out.

Standard library only: it runs where that identity can be had, and nobody else's code may. Tests, against a stand-in for the store:
python3 tools/release/test_pebble_store.py
"""
import argparse
import hashlib
import json
import os
import re
import struct
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid
import zipfile

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import versions  # noqa: E402

ROOT = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))
STORE = "https://appstore-api.repebble.com"
PAGE = "https://apps.repebble.com/%s"
DASHBOARD = "https://developer.repebble.com/dashboard"
REGISTRY = "contracts/watchface/payload/pebble.json"
WORKFLOW = "pebble-store.yml"
REPO = "mauriciabad/sukrara"
AGENT = {"User-Agent": "release-script/1"}
SCREENS = {"aplite": (144, 168), "basalt": (144, 168), "chalk": (180, 180), "diorite": (144, 168), "emery": (200, 228),
           "flint": (144, 168), "gabbro": (260, 260)}
SCREENSHOTS_MAX = 5  # a watch
# What a screenshot may be, with the type it is sent as (the pebble tool's publish.py sends both so). A GIF keeps moving in the store
PICTURES = {".gif": "image/gif", ".png": "image/png"}
ICONS = {"icon-80.png": (80, 80), "icon-144.png": (144, 144)}
BANNER = (720, 320)
FORM_MAX = 4 * 1000 * 1000  # the store's server refuses a form over 4.5 MB (the pebble tool's own limit is 4 MB for the file)
FILE_ROOM = 600 * 1000  # of it, for the .pbw: a version sends its screenshots, all watches', in the same form
CATEGORIES = ("Daily", "Tools & Utilities", "Notifications", "Remotes", "Health & Fitness", "Games")
MUST_SAY = ("not a medical device", "Android", "iPhone", "Gravel", "https://sukrara.mauri.app/privacy/",
            "not affiliated with Pebble")


class Refused(Exception):
    """It can't go on; says why and what to do."""


# --- the listings ----------------------------------------------------------------------------------------------------

def read(root, path):
    with open(os.path.join(root, path), encoding="utf-8") as f:
        return f.read()


def entries(root=ROOT):
    """{app: its entry of pebble.json}: the app, the faces, the plugin."""
    return {e["app"]: e for e in json.loads(read(root, REGISTRY))["apps"]}


def kind_of(root, app):
    """app, face or plugin: what the store asks for differs by it."""
    return entries(root)[app]["type"]


def listing(root, app):
    out = json.loads(read(root, "apps/pebble/%s/store/listing.json" % app))
    out["description"] = read(root, "apps/pebble/%s/store/description.txt" % app).strip()
    return out


def picture_size(path):
    """(width, height) of a file that is what its name says, a PNG or a GIF; else None."""
    with open(path, "rb") as f:
        head = f.read(24)
    if path.endswith(".png") and head[:8] == b"\x89PNG\r\n\x1a\n":
        return struct.unpack(">II", head[16:24])
    if path.endswith(".gif") and head[:6] in (b"GIF87a", b"GIF89a"):
        return struct.unpack("<HH", head[6:10])
    return None


def names(l, watch):
    """The names of a watch's screenshots, in the order the store shows them."""
    return l.get("screenshotsOn", {}).get(watch, l["screenshots"])


def screenshots(root, app):
    """[(watch, path)] in the order the store shows them: <images>/<watch>_<name>.gif, or .png for one that stands still."""
    l, out = listing(root, app), []
    for watch in SCREENS:
        for name in names(l, watch):
            path = "%s/%s_%s" % (l["images"], watch, name)
            out.append((watch, next((path + e for e in PICTURES if os.path.exists(os.path.join(root, path + e))), path + ".png")))
    return out


def banners(l, kind):
    """[path]: one for each watch; a plugin has one."""
    return [l["images"] + "/" + b for b in (["banner.png"] if kind == "plugin" else ["%s_banner.png" % w for w in SCREENS])]


def text_problems(root, app):
    """Why the listing's words can't go to the store."""
    try:
        l = listing(root, app)
    except (OSError, ValueError) as e:
        return ["%s: no listing (%s)" % (app, e)]
    is_app = kind_of(root, app) == "app"
    need = ["title", "website", "source", "images"] + (["category"] if is_app else [])
    out = ["%s: listing.json has no %s" % (app, k) for k in need if not l.get(k)]
    if "pebble" in l.get("title", "").lower():
        out.append("%s: the title names Pebble (their agreement 4.2 wants permission for that)" % app)
    if is_app and l.get("category") not in CATEGORIES:
        out.append("%s: the store has no category %r" % (app, l.get("category")))
    out += ["%s: description.txt doesn't say %r" % (app, m) for m in MUST_SAY if m not in l["description"]]
    if re.search(r"^#|\*\*|\]\(|`", l["description"], re.M):
        out.append("%s: description.txt has Markdown (the store shows plain text)" % app)
    return out


def picture_problems(root, app):
    """What is missing or wrong of the listing's pictures. A plugin has no screen; a face needs no icon."""
    try:
        l = listing(root, app)
    except (OSError, ValueError):
        return []  # text_problems says it
    out, want, kind = [], {}, kind_of(root, app)
    if kind != "face":
        want.update({"%s/%s" % (l["images"], name): size for name, size in ICONS.items()})
    if "companion" in l:
        want[l["companion"]["icon"]] = (144, 144)
    want.update({b: BANNER for b in banners(l, kind)})
    if kind != "plugin":
        shots, without = screenshots(root, app), []
        for watch, path in shots:
            if os.path.exists(os.path.join(root, path)):
                want[path] = SCREENS[watch]
            else:
                without.append(os.path.basename(path)[:-len(".png")])
        if without:
            out.append("%s: no screenshot %s (.gif or .png)" % (app, ", ".join(without)))
        unknown = sorted(set(l.get("screenshotsOn", {})) - set(SCREENS))
        if unknown:
            out.append("%s: \"screenshotsOn\" names no watch: %s" % (app, ", ".join(unknown)))
        out += ["%s: %d screenshots on %s (the store takes 1 to %d)" % (app, len(names(l, w)), w, SCREENSHOTS_MAX)
                for w in SCREENS if not 1 <= len(names(l, w)) <= SCREENSHOTS_MAX]
        weight = sum(os.path.getsize(os.path.join(root, p)) for _, p in shots if p in want)
        if weight > FORM_MAX - FILE_ROOM:
            out.append("%s: the screenshots of all watches are %d KB, a version can send %d: smaller or fewer GIFs" % (
                app, weight // 1000, (FORM_MAX - FILE_ROOM) // 1000))
    folder = os.path.join(root, l["images"])
    extra = [f for f in sorted(os.listdir(folder)) if f[0] != "." and "%s/%s" % (l["images"], f) not in want] if os.path.isdir(folder) else []
    if extra:
        out.append("%s: not in the listing, so nobody sees it: %s" % (app, ", ".join(extra)))
    for path, size in want.items():
        at = os.path.join(root, path)
        if not os.path.exists(at):
            out.append("%s: %s is missing" % (app, path))
        elif picture_size(at) != size:
            out.append("%s: %s isn't a %s of %d × %d" % ((app, path, path[-3:].upper()) + size))
    return out


def listing_problems(root, app):
    return text_problems(root, app) + picture_problems(root, app)


def version_problems(version):
    """The store takes numbers of at most 255."""
    return ["version %s: the store takes no number over 255" % version] if max(versions.parse_version(version)) > 255 else []


def notes(root, tag):
    """The version's notes: its CHANGELOG entry as plain text."""
    app, version = of_tag(root, tag)
    entry = versions.changelog_entry(read(root, app["changelog"]), version)
    if not entry:
        raise Refused("%s has no entry for %s" % (app["changelog"], version))
    return versions.plain_text(versions.unwrap(entry[1])).strip()


def of_tag(root, tag):
    """(the registry's app, the version) that a release's tag names."""
    for a in versions.load_apps(read(root, versions.REGISTRY)):
        version = versions.tag_version(a, tag) if a.get("pebble") else None
        if version:
            return a, version
    raise Refused("%s isn't the tag of a Pebble app's release" % tag)


def file_problems(entry, path, version):
    """Why this .pbw isn't the app's version ([] when it is). What is in it: apps/pebble/tools/verify_pbw.py."""
    try:
        with zipfile.ZipFile(path) as z:
            info = json.loads(z.read("appinfo.json"))
    except (OSError, KeyError, ValueError, zipfile.BadZipFile) as e:
        return ["%s isn't a Pebble app (%s)" % (path, e)]
    out = []
    if info.get("uuid", "").lower() != entry["id"]:
        out.append("%s has the id %s, pebble.json says %s" % (path, info.get("uuid"), entry["id"]))
    if info.get("versionLabel") != version:
        out.append("%s is version %s, not %s" % (path, info.get("versionLabel"), version))
    return out


def sha256(data):
    return hashlib.sha256(data).hexdigest()


# --- the store -------------------------------------------------------------------------------------------------------

class NoRedirect(urllib.request.HTTPRedirectHandler):
    """An identity is for the store alone: a redirect would take it along."""

    def redirect_request(self, *args):
        return None


def request(url, token=None, data=None, headers=None, timeout=60):
    """(status, body). An answer that says no is an answer; no answer at all raises OSError."""
    heads = dict(AGENT, **(headers or {}))
    if token:
        heads["Authorization"] = "Bearer " + token
    opener = urllib.request.build_opener(NoRedirect) if token else urllib.request.build_opener()
    try:
        with opener.open(urllib.request.Request(url, data=data, headers=heads), timeout=timeout) as r:
            return r.status, r.read()
    except urllib.error.HTTPError as e:
        return e.code, e.read()


def said(body):
    """What the store says is wrong, short."""
    try:
        return json.loads(body).get("error") or body.decode("utf-8", "replace")[:300]
    except (ValueError, AttributeError):
        return body.decode("utf-8", "replace")[:300]


def shown(entry, store=STORE):
    """What everybody sees of the app: {id, version, file, description}, or None when the store doesn't show it. By its UUID,
    which the store answers without a cache."""
    status, body = request("%s/api/v1/apps/uuid/%s" % (store, entry["id"]))
    if status == 404:
        return None
    if status != 200:
        raise OSError("the store answered %d: %s" % (status, said(body)))
    a = json.loads(body)["data"][0]
    last = a.get("latest_release") or {}
    return {"id": a["id"], "version": last.get("version"), "file": last.get("pbw_file"),
            "description": (a.get("description") or "").replace("\r", "").strip()}


def gives_out(entry, version, digest, store=STORE):
    """True when the store hands out this very file as the app's newest version."""
    now = shown(entry, store)
    if not now or now["version"] != version:
        return False
    status, body = request(now["file"])
    return status == 200 and sha256(body) == digest


def github_identity(store, env):
    """GitHub's word for this run (its repository, workflow file and branch), made out to the store. None away from GitHub."""
    url, key = env.get("ACTIONS_ID_TOKEN_REQUEST_URL"), env.get("ACTIONS_ID_TOKEN_REQUEST_TOKEN")
    if not url or not key:
        return None
    status, body = request("%s&audience=%s" % (url, urllib.parse.quote(store, safe="")), token=key)
    if status != 200:
        raise Refused("GitHub gave no identity (%d): the job needs `id-token: write`" % status)
    token = json.loads(body)["value"]
    print("::add-mask::" + token)
    return token


def mine(store, token):
    """What the store says of whoever the identity speaks for: {uuid: {app_id, versions}}."""
    status, body = request(store + "/api/v1/developer/me", token=token)
    if status in (401, 403):
        raise Refused("the store doesn't take this workflow's identity (%d: %s). %s › Settings › Publish from GitHub Actions has "
                      "to name: repository %s, workflow .github/workflows/%s, branch main" % (
                          status, said(body), DASHBOARD, REPO, WORKFLOW))
    if status != 200:
        raise Refused("the store answered %d: %s" % (status, said(body)))
    return {(a.get("app_uuid") or "").lower(): a for a in json.loads(body).get("apps", [])}


def multipart(fields, files):
    """(content type, body) of a form; files: [(field, file name, type, bytes)]."""
    mark = uuid.uuid4().hex
    out = []
    for name, value in fields:
        out.append(('--%s\r\nContent-Disposition: form-data; name="%s"\r\n\r\n%s\r\n' % (mark, name, value)).encode("utf-8"))
    for name, file, kind, data in files:
        out.append(('--%s\r\nContent-Disposition: form-data; name="%s"; filename="%s"\r\nContent-Type: %s\r\n\r\n' % (
            mark, name, file, kind)).encode("utf-8") + data + b"\r\n")
    return "multipart/form-data; boundary=" + mark, b"".join(out + [("--%s--\r\n" % mark).encode("ascii")])


def publish(root, tag, path, dry=False, store=STORE, env=None, wait_s=600, every_s=15):
    app, version = of_tag(root, tag)
    entry = entries(root)[app["pebble"]]
    problems = version_problems(version) + file_problems(entry, path, version) + listing_problems(root, app["pebble"])
    if problems:
        raise Refused("\n".join(problems))
    with open(path, "rb") as f:
        pbw = f.read()
    digest = sha256(pbw)
    text = notes(root, tag)
    fields = [("version", version), ("releaseNotes", text), ("isPublished", "true")]
    files = [("pbwFile", os.path.basename(path), "application/octet-stream", pbw)]
    pictures = screenshots(root, app["pebble"]) if entry["type"] != "plugin" else []
    if pictures:
        fields.append(("replaceScreenshots", "true"))  # the listing shows this version, never two mixed
    for watch, rel in pictures:
        with open(os.path.join(root, rel), "rb") as f:
            files.append(("screenshots_" + watch, os.path.basename(rel), PICTURES[os.path.splitext(rel)[1]], f.read()))
    kind, body = multipart(fields, files)
    print("%s %s\n  %s, SHA-256 %s\n  %d screenshots, the form is %d KB\n  notes:\n%s" % (
        app["name"], version, os.path.basename(path), digest, len(pictures), len(body) // 1000,
        "\n".join("    " + line for line in text.splitlines())))
    if len(body) > FORM_MAX:
        raise Refused("the form is over %d MB, the store refuses it: smaller pictures" % (FORM_MAX // 1000000))

    token = github_identity(store, os.environ if env is None else env)
    if token is None:
        if not dry:
            raise Refused("only GitHub publishes (%s): this isn't one of its runs" % WORKFLOW)
        print("  not on GitHub: whether the store takes the identity isn't tried")
    else:
        apps = mine(store, token)
        print("  the store takes this workflow's identity")
        there = apps.get(entry["id"])
    if not entry["store"]:
        if dry:
            print("  dry run: nothing sent. The store has no %s yet: its first publication is by hand (pebble_store.py first %s)" % (
                app["name"], app["pebble"]))
            return
        raise Refused("%s isn't in the store yet: its first publication is a person's (pebble_store.py first %s)" % (
            app["name"], app["pebble"]))
    if token:
        if not there or there["app_id"] != entry["store"]:
            raise Refused("this developer has %s under the id %s, pebble.json says %s" % (
                app["name"], there and there["app_id"], entry["store"]))
        if version in there.get("versions", []):
            if gives_out(entry, version, digest, store):
                print("  the store gives out this very file already: nothing to do")
                return
            raise Refused("the store has a %s already, but doesn't give out this file: look in %s (a draft? another file?). A version "
                          "can be sent once: a change is the next version" % (version, DASHBOARD))
    now = shown(entry, store)
    if now and now["version"] and versions.parse_version(three(now["version"])) > versions.parse_version(version):
        raise Refused("the store shows %s: an older version would take its place" % now["version"])
    if now and now["description"] != listing(root, app["pebble"])["description"]:
        print("::warning::the store's description of %s isn't description.txt's: a listing's words are changed by hand (%s)" % (
            app["name"], DASHBOARD))
    if dry:
        print("  dry run: nothing sent (the store shows %s)" % (now and now["version"]))
        return

    try:
        status, answer = request("%s/api/dashboard/apps/%s/releases" % (store, entry["store"]), token=token, data=body,
                                 headers={"Content-Type": kind}, timeout=300)
    except OSError as e:  # the answer got lost: whether the version arrived, the store knows
        if version not in mine(store, token).get(entry["id"], {}).get("versions", []):
            raise Refused("the upload failed (%s): run it again" % e)
        status, answer = 200, b"{}"
    if status >= 300:
        raise Refused("the store refused the version (%d: %s)" % (status, said(answer)))
    print("  sent; waiting until the store gives it out")
    failed = (json.loads(answer).get("screenshotResults") or {}).get("failed") or []
    for f in failed:
        print("::warning::the store didn't take the screenshot %s: %s" % (f.get("filename"), f.get("error")))
    end = time.time() + wait_s
    while not works(lambda: gives_out(entry, version, digest, store)):
        if time.time() > end:
            raise Refused("the store took %s but after %d min still doesn't give out this file: look at %s" % (
                version, wait_s // 60, PAGE % entry["store"]))
        time.sleep(every_s)
    print("  the store gives out %s, this very file: %s" % (version, PAGE % entry["store"]))


def three(version):
    """Another's version with three numbers: the store also takes 1.0."""
    return ".".join((version.split(".") + ["0", "0"])[:3])


def works(question):
    try:
        return question()
    except (OSError, ValueError):  # no answer now is no answer yet
        return False


# --- by hand ---------------------------------------------------------------------------------------------------------

def first(root, app):
    """The dashboard's form for the first publication, field by field in its order."""
    entry, l = entries(root)[app], listing(root, app)
    kind = entry["type"]
    if entry["store"]:
        raise Refused("%s is in the store already: %s" % (l["title"], PAGE % entry["store"]))
    rows = [("The .pbw", "the one of its GitHub release, never one built here"),
            ("Version Number", "as the form reads it from the file"),
            ("Release Notes", "the CHANGELOG entry of the GitHub release"),
            ("App Name", l["title"]), ("Description", "\n" + l["description"])]
    if kind == "app":
        rows.append(("Category", l["category"]))
    if kind != "face":
        rows += [("Small Icon", l["images"] + "/icon-80.png"), ("Large Icon", l["images"] + "/icon-144.png")]
    if kind != "plugin":
        rows.append(("Screenshots, each watch's in this order", "\n" + "\n".join(p for _, p in screenshots(root, app))))
    rows.append(("Banner Image", "\n" + "\n".join(banners(l, kind))))
    rows += [("Website URL", l["website"]), ("Source Code URL", l["source"])]
    if kind == "app":
        rows.append(("Companion app, Android", "%(name)s · %(url)s · %(icon)s" % l["companion"]))
    rows.append(("App visibility", "Unlisted: only who has the link finds it. Listed once it was installed from there and works"))
    return "%s › %s\n\n%s\n\nThen: its id (the end of its address, apps.repebble.com/<id>) into %s \"store\"." % (
        DASHBOARD, "New", "\n".join("%s: %s" % r for r in rows), REGISTRY)


def main(argv):
    p = argparse.ArgumentParser(description="Pebble's store (docs/20-publishing.md › Pebble's store).")
    sub = p.add_subparsers(dest="do", required=True)
    sub.add_parser("check")
    sub.add_parser("shows")
    sub.add_parser("first").add_argument("app", choices=list(entries()))
    up = sub.add_parser("publish")
    up.add_argument("tag")
    up.add_argument("--file", required=True)
    up.add_argument("--root", default=ROOT, help="a checkout of the tag: its listing, pictures and CHANGELOG are sent")
    up.add_argument("--dry-run", action="store_true")
    a = p.parse_args(argv)
    try:
        if a.do == "check":
            found = [x for app in entries() for x in listing_problems(ROOT, app)]
            print("\n".join(found) or "the listings are complete")
            return 1 if found else 0
        if a.do == "shows":
            for e in entries().values():
                now = shown(e)
                print("%-8s %s" % (e["app"], "%s, %s" % (now["version"], PAGE % now["id"]) if now else "not in the store"))
        elif a.do == "first":
            print(first(ROOT, a.app))
        else:
            publish(a.root, a.tag, a.file, a.dry_run)
    except (Refused, OSError) as e:
        sys.exit("".join("::error::%s\n" % line for line in str(e).splitlines()).rstrip() if os.getenv("GITHUB_ACTIONS") else str(e))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
