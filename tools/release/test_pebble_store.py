#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""Tests of Pebble's store (pebble_store.py), its release steps (release.py) and the test builds (pebble_test.py), against a
stand-in for the store and for GitHub on this computer: python3 tools/release/test_pebble_store.py. Nothing leaves it.

The stand-in answers as the store did in others' public runs (docs/20-publishing.md › Pebble's store): 401 for an identity it doesn't
know and for a new listing, {"success": true, "release": …} for a version, and what everybody sees by the app's UUID."""
import contextlib
import email.parser
import email.policy
import hashlib
import http.server
import io
import json
import os
import re
import shutil
import struct
import subprocess
import sys
import tempfile
import threading
import unittest
import zipfile

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import pebble_store as ps  # noqa: E402
import pebble_test  # noqa: E402
import release  # noqa: E402
import versions  # noqa: E402

APP_ID = "8605ab8b8d8043e6ace54155"
TAG = "pebble-app-v1.0.1"
GITHUB = "github's own word for this run"


def png(size):
    return b"\x89PNG\r\n\x1a\n" + struct.pack(">I4sII", 13, b"IHDR", *size) + b"\0" * 40


def gif(size, more=b""):
    return b"GIF89a" + struct.pack("<HH", *size) + b"\0" * 40 + more


def pbw(uuid, version, more=b""):
    out = io.BytesIO()
    with zipfile.ZipFile(out, "w") as z:
        z.writestr("appinfo.json", json.dumps({"uuid": uuid, "versionLabel": version}))
        z.writestr("more", more)
    return out.getvalue()


class StandIn(http.server.BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def answer(self, status, body, kind="application/json"):
        data = body if isinstance(body, bytes) else json.dumps(body).encode()
        self.send_response(status)
        self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def allowed(self):
        ok = self.server.trusted and self.headers.get("Authorization") == "Bearer " + GITHUB
        if not ok:
            self.answer(401, {"error": "Unauthorized"})
        return ok

    def do_GET(self):
        s = self.server
        s.asked.append(self.path)
        if self.path.startswith("/identity?"):
            want = "audience=" + s.store.replace(":", "%3A").replace("/", "%2F")
            ok = self.headers.get("Authorization") == "Bearer the job's key" and want in self.path
            self.answer(200 if ok else 403, {"value": GITHUB})
        elif self.path == "/api/v1/developer/me":
            if s.elsewhere:
                self.send_response(307)
                self.send_header("Location", s.store + "/stolen")
                self.end_headers()
            elif self.allowed():
                self.answer(200, {"developer": {"id": "d"}, "apps": [
                    {"app_id": s.app_id, "app_uuid": s.uuid.upper(), "versions": list(s.releases)}]})
        elif self.path == "/api/v1/apps/uuid/" + s.uuid:
            if s.late > 0:
                s.late -= 1
            elif s.releases:
                s.shown = list(s.releases)[-1]
            if not s.shown:
                return self.answer(404, {"error": "App not found"})
            self.answer(200, {"data": [{"id": s.app_id, "description": s.description, "latest_release": {
                "version": s.shown, "pbw_file": "%s/file/%s" % (s.store, s.shown)}}]})
        elif self.path.startswith("/file/"):
            self.answer(200, s.releases[self.path[6:]], "application/octet-stream")
        else:
            self.answer(404, {"error": "App not found"})

    def do_POST(self):
        s = self.server
        body = self.rfile.read(int(self.headers["Content-Length"]))
        s.posted.append(self.path)
        if not self.allowed():
            return
        if self.path != "/api/dashboard/apps/%s/releases" % s.app_id:
            return self.answer(401, {"error": "Unauthorized"})  # what it says to a new listing
        form = email.parser.BytesParser(policy=email.policy.HTTP).parsebytes(
            b"Content-Type: " + self.headers["Content-Type"].encode() + b"\r\n\r\n" + body)
        s.form = [(p.get_param("name", header="content-disposition"), p.get_filename(), p.get_payload(decode=True))
                  for p in form.iter_parts()]
        s.kinds = {p.get_filename(): p.get_content_type() for p in form.iter_parts() if p.get_filename()}
        if s.refuses:
            return self.answer(400, {"error": s.refuses})
        if s.drops != "before":
            sent = {n: v for n, _, v in s.form}
            s.releases[sent["version"].decode()] = s.gives or sent["pbwFile"]
        if s.drops:
            return self.connection.close()
        self.answer(200, {"success": True, "release": {"version": "1.0.1", "is_published": True},
                          "screenshotResults": {"uploaded": [], "failed": s.failed}})


class World(unittest.TestCase):
    """A checkout of a release's tag, and the store beside it."""

    def setUp(self):
        self.root = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, self.root)
        self.entry = ps.entries()["app"]
        for rel in (versions.REGISTRY, ps.REGISTRY, "apps/pebble/app/store", "apps/pebble/plugin/store"):
            at = os.path.join(self.root, rel)
            os.makedirs(os.path.dirname(at), exist_ok=True)
            (shutil.copytree if os.path.isdir(os.path.join(ps.ROOT, rel)) else shutil.copy)(os.path.join(ps.ROOT, rel), at)
        self.edit(ps.REGISTRY, lambda d: next(a for a in d["apps"] if a["app"] == "app").update(store=APP_ID))
        self.edit("apps/pebble/app/store/listing.json", lambda d: d.update(
            screenshots=["tour", "night"], screenshotsOn={"aplite": ["tour"]}))
        self.write("apps/pebble/app/CHANGELOG.md", "# Changelog\n\n## 1.0.1 — 2027-01-02\n\n- **Old values**: struck through\n"
                                                   "  at once ([#1](https://x)). Ñandú.\n\n## 1.0.0 — 2027-01-01\n\n- First.\n")
        images = "assets/brand/sukrara/pebble/app/"
        for name, size in {**ps.ICONS, "companion-144.png": (144, 144)}.items():
            self.write(images + name, png(size))
        for watch, size in ps.SCREENS.items():
            self.write("%s%s_banner.png" % (images, watch), png((720, 320)))
            self.write("%s%s_tour.gif" % (images, watch), gif(size))
            if watch != "aplite":
                self.write("%s%s_night.png" % (images, watch), png(size))
        self.write("new.pbw", pbw(self.entry["id"], "1.0.1"))

        s = self.store = http.server.ThreadingHTTPServer(("127.0.0.1", 0), StandIn)
        s.store = "http://127.0.0.1:%d" % s.server_port
        s.uuid, s.app_id, s.trusted, s.late, s.shown = self.entry["id"], APP_ID, True, 0, "1.0.0"
        s.releases = {"1.0.0": pbw(self.entry["id"], "1.0.0")}
        s.description = ps.listing(self.root, "app")["description"].replace("\n", "\r\n")
        s.asked, s.posted, s.form, s.failed = [], [], [], []
        s.refuses = s.drops = s.gives = s.elsewhere = None
        threading.Thread(target=s.serve_forever, args=(0.01,), daemon=True).start()
        self.addCleanup(s.server_close)
        self.addCleanup(s.shutdown)
        self.env = {"ACTIONS_ID_TOKEN_REQUEST_URL": s.store + "/identity?api-version=2", "ACTIONS_ID_TOKEN_REQUEST_TOKEN": "the job's key"}

    def write(self, rel, text):
        at = os.path.join(self.root, rel)
        os.makedirs(os.path.dirname(at), exist_ok=True)
        with open(at, "wb") as f:
            f.write(text if isinstance(text, bytes) else text.encode("utf-8"))

    def edit(self, rel, change):
        d = json.loads(ps.read(self.root, rel))
        change(d)
        self.write(rel, json.dumps(d, ensure_ascii=False))

    def publish(self, tag=TAG, dry=False, env=None, wait_s=5):
        said = io.StringIO()
        with contextlib.redirect_stdout(said):
            ps.publish(self.root, tag, os.path.join(self.root, "new.pbw"), dry, self.store.store,
                       self.env if env is None else env, wait_s, 0.01)
        return said.getvalue()

    def refuses(self, why, **k):
        """Publishing stops with this reason; what was sent until then."""
        with self.assertRaisesRegex(ps.Refused, why):
            self.publish(**k)
        return self.store.posted


class PublishTest(World):
    def test_a_new_version(self):
        self.store.late = 3
        said = self.publish()
        self.assertEqual(self.store.posted, ["/api/dashboard/apps/%s/releases" % APP_ID])
        self.assertEqual([(n, v.decode("utf-8")) for n, file, v in self.store.form if not file], [
            ("version", "1.0.1"), ("releaseNotes", "- Old values: struck through at once (#1). Ñandú."), ("isPublished", "true"),
            ("replaceScreenshots", "true")])
        files = [(n, file) for n, file, _ in self.store.form if file]
        self.assertEqual(files[0], ("pbwFile", "new.pbw"))
        self.assertEqual(len(files), 1 + 1 + 6 * 2)  # no banner: a version can't change it
        self.assertEqual([f for f in files if f[0] in ("screenshots_aplite", "screenshots_emery")], [
            ("screenshots_aplite", "aplite_tour.gif"), ("screenshots_emery", "emery_tour.gif"), ("screenshots_emery", "emery_night.png")])
        self.assertEqual({file[-3:]: kind for file, kind in self.store.kinds.items()}, {
            "pbw": "application/octet-stream", "gif": "image/gif", "png": "image/png"})
        with open(os.path.join(self.root, "new.pbw"), "rb") as f:
            self.assertEqual(self.store.releases["1.0.1"], f.read())  # byte for byte
        self.assertIn("the store gives out 1.0.1, this very file", said)
        self.assertNotIn("::warning::", said)
        self.assertEqual([l for l in said.splitlines() if GITHUB in l], ["::add-mask::" + GITHUB])

    def test_a_dry_run_asks_everything_and_sends_nothing(self):
        said = self.publish(dry=True)
        self.assertEqual(self.store.posted, [])
        self.assertIn("/api/v1/developer/me", self.store.asked)
        self.assertIn("the store takes this workflow's identity", said)
        self.assertIn("nothing sent (the store shows 1.0.0)", said)
        self.store.asked.clear()
        self.assertIn("not on GitHub", self.publish(dry=True, env={}))
        self.assertNotIn("/api/v1/developer/me", self.store.asked)

    def test_only_github_publishes_and_only_when_trusted(self):
        self.assertEqual(self.refuses("only GitHub publishes", env={}), [])
        self.store.trusted = False
        for dry in (True, False):
            self.assertEqual(self.refuses(r"repository mauriciabad/sukrara, workflow .github/workflows/pebble-store.yml, branch main", dry=dry), [])

    def test_it_never_makes_a_listing(self):
        self.edit(ps.REGISTRY, lambda d: next(a for a in d["apps"] if a["app"] == "app").update(store=None))
        self.assertEqual(self.refuses("first publication is a person's"), [])
        self.assertIn("its first publication is by hand", self.publish(dry=True))
        self.assertEqual(self.store.posted, [])

    def test_only_the_listing_that_pebble_json_names(self):
        self.store.app_id = "another"
        self.assertEqual(self.refuses("under the id another, pebble.json says " + APP_ID), [])

    def test_again(self):
        self.publish()
        self.store.posted.clear()
        self.assertIn("nothing to do", self.publish())
        self.write("new.pbw", pbw(self.entry["id"], "1.0.1", b"built again"))
        self.assertEqual(self.refuses("has a 1.0.1 already, but doesn't give out this file"), [])

    def test_never_an_older_one(self):
        self.store.releases["1.1"] = b"newer"
        self.assertEqual(self.refuses("the store shows 1.1: an older version"), [])

    def test_the_store_says_no(self):
        self.store.refuses = "Version 1.0.1 already exists"
        self.refuses(r"refused the version \(400: Version 1.0.1 already exists\)")

    def test_the_answer_gets_lost(self):
        self.store.drops = "before"
        self.refuses("the upload failed")
        self.store.drops = "after"
        self.assertIn("this very file", self.publish())

    def test_what_the_store_gives_out_is_looked_at(self):
        self.store.late = 10 ** 6
        self.refuses("still doesn't give out this file", wait_s=0.05)
        self.store.late, self.store.releases = 0, {"1.0.0": b"old"}
        self.store.gives = b"another file"
        self.refuses("still doesn't give out this file", wait_s=0.05)

    def test_warnings(self):
        self.store.description = "Edited in the dashboard"
        self.store.failed = [{"filename": "emery_tour.gif", "error": "wrong size"}]
        said = self.publish()
        self.assertIn("::warning::the store's description", said)
        self.assertIn("::warning::the store didn't take the screenshot emery_tour.gif: wrong size", said)

    def test_an_identity_goes_nowhere_else(self):
        self.store.elsewhere = True
        self.refuses("the store answered 307")
        self.assertNotIn("/stolen", self.store.asked)

    def test_the_wrong_file(self):
        self.write("new.pbw", pbw(self.entry["test"], "1.0.1"))  # a test build
        self.assertEqual(self.refuses("has the id " + self.entry["test"]), [])
        self.write("new.pbw", pbw(self.entry["id"], "1.0.0"))
        self.assertEqual(self.refuses("is version 1.0.0, not 1.0.1"), [])
        self.write("new.pbw", b"no zip")
        self.assertEqual(self.refuses("isn't a Pebble app"), [])
        self.assertEqual(self.refuses("isn't the tag of a Pebble app's release", tag="v1.0.1"), [])

    def test_what_the_store_would_refuse(self):
        self.assertEqual(ps.version_problems("1.255.255"), [])
        self.assertEqual(ps.version_problems("0.256.0"), ["version 0.256.0: the store takes no number over 255"])
        self.write("new.pbw", pbw(self.entry["id"], "1.0.1", os.urandom(ps.FORM_MAX)))
        self.assertEqual(self.refuses("the form is over 4 MB"), [])


class ListingTest(World):
    def test_the_real_listings(self):
        """The words are always ready; the pictures from the first release on."""
        apps = [a for a in versions.load_apps(ps.read(ps.ROOT, versions.REGISTRY)) if a.get("pebble")]
        self.assertEqual([a["pebble"] for a in apps], list(ps.entries()))
        for a in apps:
            self.assertEqual(ps.text_problems(ps.ROOT, a["pebble"]), [])
            self.assertIn("pebble", a["channels"])
            if not a.get("unreleased"):
                self.assertEqual(ps.picture_problems(ps.ROOT, a["pebble"]), [])

    def test_what_is_wrong_is_said(self):
        self.assertEqual(ps.listing_problems(self.root, "app"), [])
        images = "assets/brand/sukrara/pebble/app/"
        self.edit("apps/pebble/app/store/listing.json", lambda d: d.update(title="Sukrara for Pebble", category="Diabetes"))
        self.write("apps/pebble/app/store/description.txt", "**Glucose** on Android")
        self.write(images + "icon-80.png", png((81, 80)))
        os.unlink(os.path.join(self.root, images + "chalk_tour.gif"))
        self.write(images + "chalk_old.png", png((180, 180)))
        found = "\n".join(ps.listing_problems(self.root, "app"))
        for part in ("the title names Pebble", "no category 'Diabetes'", "doesn't say 'not a medical device'", "has Markdown",
                     "icon-80.png isn't a PNG of 80 × 80", "no screenshot chalk_tour (.gif or .png)", "nobody sees it: chalk_old.png"):
            self.assertIn(part, found)
        self.assertRegex(ps.text_problems(self.root, "hills")[0], "hills: no listing")

    def pictures_say(self, *parts):
        """Each part is said once, and nothing else."""
        found = ps.picture_problems(self.root, "app")
        self.assertEqual(len(found), len(parts), found)
        for part in parts:
            self.assertEqual(len([f for f in found if part in f]), 1, (part, found))

    def test_pictures_that_move(self):
        images = "assets/brand/sukrara/pebble/app/"
        self.write(images + "emery_tour.gif", gif((228, 200)))
        self.write(images + "flint_tour.gif", png(ps.SCREENS["flint"]))  # not what its name says
        self.write(images + "basalt_night.gif", gif(ps.SCREENS["basalt"]))  # beside basalt_night.png: only one of them is sent
        self.pictures_say("emery_tour.gif isn't a GIF of 200 × 228", "flint_tour.gif isn't a GIF of 144 × 168", "nobody sees it: basalt_night.png")

    def test_what_a_form_can_carry(self):
        """All watches' GIFs go in one form with the file: said when they are committed, not at the release."""
        self.write("assets/brand/sukrara/pebble/app/emery_tour.gif", gif(ps.SCREENS["emery"], b"\0" * (ps.FORM_MAX - ps.FILE_ROOM)))
        self.pictures_say("KB, a version can send 3400")

    def test_a_watch_with_a_list_of_its_own(self):
        change = lambda **x: self.edit("apps/pebble/app/store/listing.json", lambda d: d.update(x))  # noqa: E731
        change(screenshotsOn={})
        self.pictures_say("no screenshot aplite_night (.gif or .png)")
        change(screenshotsOn={"aplite": []})
        self.pictures_say("0 screenshots on aplite (the store takes 1 to 5)", "nobody sees it: aplite_tour.gif")
        change(screenshotsOn={"aplite": ["tour"], "steel": ["tour"]})
        self.pictures_say('"screenshotsOn" names no watch: steel')
        change(screenshotsOn={"aplite": ["tour"] * 6})
        self.pictures_say("6 screenshots on aplite")

    def test_a_banner_for_each_watch_and_one_for_the_plugin(self):
        images = "assets/brand/sukrara/pebble/"
        os.unlink(os.path.join(self.root, images + "app/gabbro_banner.png"))
        self.write(images + "app/chalk_banner.png", png((640, 320)))
        self.pictures_say("gabbro_banner.png is missing", "chalk_banner.png isn't a PNG of 720 × 320")
        for name, size in ps.ICONS.items():
            self.write(images + "plugin/" + name, png(size))
        self.assertEqual(ps.picture_problems(self.root, "plugin"), ["plugin: %splugin/banner.png is missing" % images])
        self.write(images + "plugin/banner.png", png(ps.BANNER))
        self.assertEqual(ps.picture_problems(self.root, "plugin"), [])

    def test_the_first_time_is_by_hand(self):
        self.edit(ps.REGISTRY, lambda d: next(a for a in d["apps"] if a["app"] == "plugin").update(store=None))
        form = ps.first(self.root, "plugin")
        self.assertIn("dashboard › New", form)
        self.assertIn("App visibility: Unlisted", form)
        self.assertNotIn("Screenshots", form)
        self.assertIn("Banner Image: \nassets/brand/sukrara/pebble/plugin/banner.png\n", form)
        with self.assertRaisesRegex(ps.Refused, "in the store already"):
            ps.first(self.root, "app")


class ReleaseTest(World):
    """release.py's part: the file from the Checks run, the workflow started, what is left to a person."""

    def setUp(self):
        super().setUp()
        self.addCleanup(setattr, release, "ROOT", release.ROOT)
        release.ROOT = self.root
        self.addCleanup(setattr, ps, "gives_out", ps.gives_out)
        self.apps = [dict(a) for a in versions.load_apps(ps.read(ps.ROOT, versions.REGISTRY))]
        for a in self.apps:
            a.pop("unreleased", None)

    def release(self, runs=(), has=True):
        """`runs`: the runs of pebble-store.yml that GitHub lists, each time it is asked."""
        test, self.ran, listed = self, [], iter(runs)

        class Fake(release.Release):
            def sh(self, cmd, mutate=True, capture=True, cwd=None, check=True, env=None):
                test.ran.append(" ".join(cmd))
                return "b" * 40 if cmd[:2] == ["git", "log"] else ""

            def gh_json(self, args):
                return [{"databaseId": 7, "event": "push", "conclusion": "success"}] if "checks.yml" in args else next(listed, [])

            def did(self, cmd):
                if has:
                    shutil.copy(os.path.join(test.root, "new.pbw"), os.path.join(cmd[-1], "sukrara-app.pbw"))
                return has

            def wait(self, what, probe, timeout_s, every_s=30):
                self.waited = what
                state = probe()
                if state != "success":
                    raise release.Stop(state)
        return Fake({"pebble-app": "1.0.1"}, False, apps=self.apps)

    def test_the_file_of_the_run_that_tested_it(self):
        r = self.release()
        r.pebble_files("a" * 40)
        self.assertTrue(os.path.exists(os.path.join(self.root, "apps/pebble/dist/sukrara-app-1.0.1.pbw")))
        self.assertIn("python3 apps/pebble/tools/verify_pbw.py app apps/pebble/dist/sukrara-app-1.0.1.pbw", self.ran)
        self.write("apps/pebble/dist/sukrara-app-1.0.1.pbw", pbw(self.entry["id"], "1.0.0"))
        with self.assertRaisesRegex(release.Stop, "is version 1.0.0"):
            self.release().pebble_files("a" * 40)
        os.unlink(os.path.join(self.root, "apps/pebble/dist/sukrara-app-1.0.1.pbw"))
        with self.assertRaisesRegex(release.Stop, "no green Checks run of aaaaaaaa or bbbbbbbb"):
            self.release(has=False).pebble_files("a" * 40)

    def step(self, there, **k):
        """Runs the step; `there`: whether the store gives out the file, each time it is asked."""
        self.write("apps/pebble/dist/sukrara-app-1.0.1.pbw", b"x")
        answers = iter(there)
        ps.gives_out = lambda *a, **b: next(answers)
        r = self.release(**k)
        with contextlib.redirect_stdout(io.StringIO()):
            r.pebble()
        return r

    START = "gh workflow run pebble-store.yml -R mauriciabad/sukrara --ref main -f tag=pebble-app-v1.0.1 -f dry-run=false"

    def test_starts_github_on_main_and_waits_for_the_store(self):
        self.step([False, True])
        self.assertEqual(self.ran, [self.START])
        self.step([True])
        self.assertEqual(self.ran, [])  # there already

    def test_a_failed_run_stops_it_but_not_the_one_before(self):
        def failed(number):
            return {"databaseId": number, "displayTitle": "Pebble store: pebble-app-v1.0.1", "status": "completed",
                    "conclusion": "failure", "url": "run %d" % number}
        with self.assertRaisesRegex(release.Stop, "^pending$"):  # the new one isn't listed yet
            self.step([False, False], runs=[[failed(1)], [failed(1)]])
        with self.assertRaisesRegex(release.Stop, r"^failure \(run 2\)$"):
            self.step([False, False], runs=[[failed(1)], [failed(2), failed(1)]])

    def test_the_first_publication_is_left_to_a_person(self):
        self.edit(ps.REGISTRY, lambda d: next(a for a in d["apps"] if a["app"] == "app").update(store=None))
        r = self.step([])
        self.assertEqual(self.ran, [])
        self.assertIn("is a person's: tools/release/pebble_store.py first app", r.notes_state[0])

    def test_the_github_release(self):
        app = next(a for a in self.apps if a["id"] == "pebble-app")
        text = release.github_notes(app, ps.read(self.root, app["changelog"]), "1.0.1")
        self.assertIn("**Not a medical device.**", text)
        self.assertIn("`sukrara-app-1.0.1.pbw`: Sukrara Pebble app, for every Pebble", text)
        self.assertEqual(release.STEPS.index("pebble"), release.STEPS.index("github") + 2)
        self.assertIn("pebble", release.SKIPPABLE)


class WorkflowTest(unittest.TestCase):
    def test_who_can_have_an_identity(self):
        """The store trusts the file by its name on main; only that job can speak for us, and it runs our own two scripts."""
        text = ps.read(ps.ROOT, ".github/workflows/" + ps.WORKFLOW)
        self.assertIn('run-name: "Pebble store: ${{ inputs.tag }}', text)  # release.py finds the run by it
        code = "\n".join(l for l in text.splitlines() if not l.lstrip().startswith("#"))
        self.assertEqual(re.findall(r"^on:\n  (\w+):\n", code, re.M), ["workflow_dispatch"])
        self.assertNotIn("environment:", code)
        self.assertNotIn("secrets.", code)
        self.assertEqual(set(re.findall(r"uses: ([\w./-]+)@", code)), {"actions/checkout"})
        self.assertEqual(set(re.findall(r"python3 (\S+)", code)), {"release/apps/pebble/tools/verify_pbw.py", "tools/release/pebble_store.py"})
        for word in ("npm", "pip", "uv ", "curl", "pebble build"):
            self.assertNotIn(word, code)


class TestBuildTest(unittest.TestCase):
    def test_the_next_number(self):
        self.assertEqual(pebble_test.next_number(""), 1)
        self.assertEqual(pebble_test.next_number("a\trefs/tags/pebble-test-2\nb\trefs/tags/pebble-test-10\nb\trefs/tags/pebble-test-10^{}\n"
                                                 "c\trefs/tags/pebble-test-x\n"), 11)

    def test_the_text_beside_it(self):
        with tempfile.TemporaryDirectory() as d:
            for app in pebble_test.WHAT:
                with open(os.path.join(d, "sukrara-%s-test-3.pbw" % app), "wb") as f:
                    f.write(app.encode())
            text = pebble_test.notes(3, d)
        self.assertIn("releases/download/pebble-test-3/sukrara-hills-test-3.pbw", text)
        self.assertIn(hashlib.sha256(b"hills").hexdigest(), text)
        self.assertIn("**3**, says which one", text)

    def test_its_own_id_and_number(self):
        with tempfile.TemporaryDirectory() as d:
            at = os.path.join(d, "package.json")
            shutil.copy(os.path.join(ps.ROOT, "apps/pebble/app/package.json"), at)
            subprocess.run([sys.executable, os.path.join(ps.ROOT, "apps/pebble/tools/verify_pbw.py"), "--use-test-id", "app", at, "3"], check=True)
            with open(at, encoding="utf-8") as f:
                p = json.load(f)
        self.assertEqual(p["pebble"]["uuid"], ps.entries()["app"]["test"])
        self.assertRegex(p["version"], r"^\d+\.\d+\.3$")


if __name__ == "__main__":
    unittest.main()
