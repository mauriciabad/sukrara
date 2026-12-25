# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""tools/formats/release_check.py: a format change releases every app that speaks it; the watch payload's Connect IQ
apps first. python3 tools/formats/test_release_check.py"""
import json
import pathlib
import sys
import tempfile
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).parent))
import release_check  # noqa: E402

ROOT = pathlib.Path(__file__).resolve().parents[2]
GARMIN = ["aura", "garmin-app", "garmin-field", "face-sdk"]


def registry(**changed):
    f = json.loads((ROOT / release_check.FORMATS).read_text(encoding="utf-8"))
    for x in f["formats"]:
        x["version"] = changed.get(x["format"].replace("-", "_"), x["version"])
    return f


def current(name):
    return next(x["version"] for x in registry()["formats"] if x["format"] == name)


def spoken(sharing=None, payload=None, garmin_payload=None):
    """What the apps speak: by default the registry's current versions."""
    sharing = sharing or current("sharing")
    payload = payload or current("watch-payload")
    s = {a: {"sharing": sharing, "treatment": current("treatment"), "invite": current("invite"),
             "avatar": current("avatar"), "watch-payload": payload}
         for a in ["android", "mac", "windows"]}
    for a in GARMIN:
        s[a] = {"watch-payload": garmin_payload or payload}
    return s


class ReleaseCheckTest(unittest.TestCase):
    def test_the_registry_names_the_apps_and_the_watch_apps_first(self):
        f = registry()
        apps = {a["id"] for a in json.loads((ROOT / release_check.APPS).read_text(encoding="utf-8"))["apps"]}
        for x in f["formats"]:
            self.assertLessEqual(set(x["apps"]), apps, x["format"])
            self.assertLessEqual(set(x.get("first", [])), set(x["apps"]), x["format"])
        payload = next(x for x in f["formats"] if x["format"] == "watch-payload")
        self.assertEqual(GARMIN, payload["first"])

    def test_no_change_releases_any_app_alone(self):
        self.assertEqual([], release_check.check(registry(), spoken(), {"mac": "0.17.2"}))

    def test_a_sharing_change_takes_every_speaker(self):
        old = current("sharing")
        f = registry(sharing=old + 1)
        left = release_check.check(f, spoken(), {"android": "0.18.0"})
        self.assertEqual(2, len(left))
        for problem, app in zip(left, ("mac", "windows")):
            self.assertIn("%s speaks %d" % (app, old), problem)
        self.assertEqual([], release_check.check(f, spoken(), {"android": "0.18.0", "mac": "0.18.0", "windows": "0.2.0"}))
        # a PC that follows a phone would lose its glucose
        self.assertIn("windows speaks", release_check.check(f, spoken(), {"android": "0.18.0", "mac": "0.18.0"})[0])

    def test_an_app_nobody_has_is_never_left_behind(self):
        f = registry(sharing=current("sharing") + 1)
        self.assertEqual([], release_check.check(f, dict(spoken(), windows={}), {"android": "0.18.0", "mac": "0.18.0"}))
        apps = {a["id"]: a for a in json.loads((ROOT / release_check.APPS).read_text(encoding="utf-8"))["apps"]}
        self.assertTrue(release_check.released(str(ROOT), apps["mac"]))
        with tempfile.TemporaryDirectory() as home:
            for text, was in ((None, False), ("# Changes\n\nEach release\n", False), ("# Changes\n\n## 0.1.0 — 2026-12-30\n", True)):
                if text:
                    (pathlib.Path(home) / "CHANGELOG.md").write_text(text, encoding="utf-8")
                self.assertEqual(was, release_check.released(home, {"changelog": "CHANGELOG.md"}))

    def test_a_payload_change_releases_the_watch_apps_first_then_the_phone(self):
        new = current("watch-payload") + 1
        f = registry(watch_payload=new)
        everyone = {a: "1.0.0" for a in GARMIN + ["android"]}
        # all at once: the phone would ask for watch updates Connect IQ hasn't approved
        self.assertTrue(release_check.check(f, spoken(), everyone))
        # the phone alone first: refused
        self.assertTrue(release_check.check(f, spoken(), {"android": "0.18.0"}))
        # one watch app alone: the others must come with it
        self.assertTrue(release_check.check(f, spoken(), {"aura": "0.18.0"}))
        # the watch apps together: fine, the phone comes next
        self.assertEqual([], release_check.check(f, spoken(), {a: "0.18.0" for a in GARMIN}))
        # once they are out at the new version, the phone
        self.assertEqual([], release_check.check(f, spoken(garmin_payload=new), {"android": "0.18.0"}))

    def test_an_apps_last_release_is_its_newest_tag_else_the_shared_one(self):
        tags = ["v0.17.1", "v0.9.0", "aura-v0.17.2", "aura-v0.17.10", "android-v9.9.9"]
        self.assertEqual("aura-v0.17.10", release_check.last_tag(tags, "aura-v"))
        self.assertEqual("v0.17.1", release_check.last_tag(tags, "mac-v"))
        self.assertEqual("v0.17.1", release_check.last_tag(tags, "v"))

    def test_this_repository_has_nothing_behind(self):
        self.assertEqual([], release_check.problems(str(ROOT), {}))


if __name__ == "__main__":
    unittest.main()
