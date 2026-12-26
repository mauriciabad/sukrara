#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""Tests of tools/ci/changes.py (which Checks jobs a run needs). No network, no git."""
import ast
import glob
import json
import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import changes  # noqa: E402

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..")

DIFFS = {
    "docs": ["docs/FEATURES.md", "CHANGELOG.md", "README.md"],
    "notes": ["apps/android/fastlane/metadata/android/en-US/changelogs/14004.txt",
              "apps/macos/AppStore/whats-new/es-ES/14004.txt"],
    "version": ["apps/android/VERSION", "apps/macos/VERSION", "apps/android/CHANGELOG.md", "apps/macos/CHANGELOG.md",
                "apps/garmin/sdk/CHANGELOG.md", "changes/x.md"],
    "android": ["apps/android/app/build.gradle.kts"],
    "contracts": ["contracts/alerts/SPEC.md"],
    "iphone": ["apps/ios/App/Home/HomeView.swift"],
    "mac": ["apps/macos/Sources/App.swift"],
    "windows": ["apps/windows/src/Sukrara.Graph/Chart.cs"],
    "website": ["website/src/content/docs/android.mdx", ".github/workflows/website.yml"],
    "garmin": ["apps/garmin/aura/source/AuraView.mc"],
}


class Groups(unittest.TestCase):
    def test_groups(self):
        none = {name: False for name in changes.GROUPS}
        logic = {"windows-logic": True}
        restarts = {"iphone-restarts": True}
        self.assertEqual(changes.groups(["CHANGELOG.md", "README.md"]), none)
        self.assertEqual(changes.groups(DIFFS["docs"]), dict(none, website=True))  # the site publishes docs/
        self.assertEqual(changes.groups(DIFFS["notes"]), none)  # the Play / App Store notes: no build reads them
        # Android's version is an :app input; the release gate bundles the Mac app; no build reads a CHANGELOG
        self.assertEqual(changes.groups(DIFFS["version"]), dict(none, android=True))
        self.assertEqual(changes.groups(["tools/check/check.py"]), dict(none, android=True))
        self.assertEqual(changes.groups(DIFFS["android"]), dict(none, android=True, website=True))
        self.assertEqual(changes.groups(DIFFS["contracts"]),
                         dict(none, android=True, mac=True, iphone=True, windows=True, website=True, garmin=True, **logic, **restarts))
        self.assertEqual(changes.groups(["apps/pebble/shared/sk_reading.c"]), dict(none, android=True, pebble=True, website=True))
        self.assertFalse(changes.groups(["apps/pebble/face/src/c/main.c"])["android"])
        self.assertTrue(changes.groups(["contracts/watchface/payload/schema.json"])["pebble"])
        self.assertEqual(changes.groups([".github/actions/pebble/action.yml"]), dict(none, pebble=True))
        # a new version: GitHub vouches for the files; a listing's words are in no build
        self.assertEqual(changes.groups(["apps/pebble/plugin/package.json", "apps/pebble/plugin/CHANGELOG.md"]),
                         dict(none, pebble=True, website=True, **{"pebble-release": True}))
        self.assertEqual(changes.groups(["apps/pebble/app/store/description.txt"]), dict(none, website=True))
        self.assertEqual(changes.groups(DIFFS["mac"]), dict(none, mac=True, website=True))
        self.assertEqual(changes.groups(DIFFS["iphone"]), dict(none, iphone=True, website=True))
        # the Mac's Swift that the iPhone app is built from, and nothing else of the Mac's
        self.assertEqual(changes.groups(["apps/macos/Sources/SukraraGraph/Ink.swift"]), dict(none, mac=True, iphone=True, website=True))
        self.assertEqual(changes.groups(["apps/macos/Sources/SukraraApp/Panel/PanelView.swift"]), dict(none, mac=True, website=True))
        self.assertEqual(changes.groups(["contracts/watchface/aura/cases.json"]),
                         dict(none, android=True, mac=True, windows=True, website=True, garmin=True, **logic))
        # what a restart could change
        self.assertEqual(changes.groups(["apps/ios/App/Live/LiveLogic.swift"]), dict(none, iphone=True, website=True, **restarts))
        self.assertEqual(changes.groups(["apps/ios/App/Sources/SourceDesk.swift", "apps/ios/Tests/PhoneModelTests/WordsTests.swift"]),
                         dict(none, iphone=True, website=True))
        self.assertEqual(changes.groups(["apps/ios/Config/Version.xcconfig", "apps/ios/CHANGELOG.md"]), none)
        self.assertEqual(changes.groups(DIFFS["windows"]), dict(none, windows=True, website=True, **logic))
        # its logic is Android's own files; what only Android's screens have isn't in it
        self.assertEqual(changes.groups(["apps/windows/logic/src/main/kotlin/Logic.kt"]), dict(none, website=True, **logic))
        self.assertEqual(changes.groups(["apps/android/monitor/src/main/kotlin/A.kt"]),
                         dict(none, android=True, website=True, **logic))
        self.assertEqual(changes.groups(["apps/android/feature/home/src/main/kotlin/A.kt"]), dict(none, android=True, website=True))
        # whom its walk of the sources asks (Android's group has all of tools/)
        self.assertEqual(changes.groups(["tools/dexcom-share-fake/fake.py"]), dict(none, android=True, **logic))
        # a new version of it is built by the release commit's own run
        self.assertEqual(changes.groups(["apps/windows/VERSION", "apps/windows/CHANGELOG.md"]),
                         dict(none, windows=True, **{"windows-release": True}, **logic))
        self.assertEqual(changes.groups(["apps/windows/twins.json"]), dict(none, website=True))  # the rules job reads it
        # the Mac's texts are the Windows app's too
        self.assertEqual(changes.groups(["apps/macos/Sources/SukraraApp/Windows/Localizable.xcstrings"]),
                         dict(none, mac=True, windows=True, website=True))
        self.assertEqual(changes.groups(DIFFS["notes"] + DIFFS["android"]), dict(none, android=True, website=True))
        self.assertEqual(changes.groups(DIFFS["website"]), dict(none, website=True))
        # App Links name the release key: the site checks it
        self.assertEqual(changes.groups(["tools/release/android-cert.sha256"]), dict(none, android=True, website=True))
        # the face (apps/: the site shows the apps), the reference renderer, its CI setup (tools/: android too); the
        # committed design pictures are the site's only (the tests draw their references, #254)
        self.assertEqual(changes.groups(DIFFS["garmin"]), dict(none, website=True, garmin=True))
        self.assertEqual(changes.groups(["docs/img/aura/ref/glucose-old.webp"]), dict(none, website=True))
        self.assertEqual(changes.groups(["docs/img/aura/store/hero.webp"]), dict(none, website=True))
        self.assertEqual(changes.groups(["tools/ci/garmin.lock"]), dict(none, android=True, garmin=True))
        # the reference renderer: the face's tests and the site's playground draw with it
        self.assertEqual(changes.groups(["tools/watchface/aura.js"]), dict(none, android=True, website=True, garmin=True))
        self.assertEqual(changes.groups([".github/actions/garmin/action.yml"]), dict(none, garmin=True))
        self.assertEqual(changes.groups([".github/actions/gradle/save/action.yml"]), dict(none, android=True, **logic))
        self.assertEqual(changes.groups(["VERSIONS.md", ""]), none)  # a file prefix matches only itself
        # the Connect IQ upload's test: its script, what that uses, its job's recipe; not the rest of the release tools
        self.assertEqual(changes.groups(["tools/release/garmin-upload.py.lock"]),
                         dict(none, android=True, **{"garmin-upload": True}))
        self.assertEqual(changes.groups(["apps/garmin/app/store/listing.json"]),
                         dict(none, website=True, garmin=True, **{"garmin-upload": True}))
        self.assertEqual(changes.groups([".github/workflows/checks.yml"]), dict(none, **{"garmin-upload": True}))
        self.assertEqual(changes.groups(["tools/release/mac-release.sh"]), dict(none, android=True))

    def test_the_iphone_group_has_all_the_app_is_built_from(self):
        with open(os.path.join(ROOT, "contracts/apps/apps.json"), encoding="utf-8") as f:
            iphone = next(a for a in json.load(f)["apps"] if a["id"] == "iphone")
        for path in iphone["build"]:
            self.assertTrue(changes.groups([path + ("x" if path.endswith("/") else "")])["iphone"], path)

    def test_every_file_the_iphone_groups_name_exists(self):
        for name in ("iphone", "iphone-restarts"):
            for path in changes.GROUPS[name][0]:
                self.assertTrue(os.path.exists(os.path.join(ROOT, path)), path)

    def test_the_garmin_upload_group_has_every_module_its_script_and_test_import(self):
        modules, seen = {}, set()
        for path in glob.glob(os.path.join(ROOT, "tools/*/*.py")):
            modules.setdefault(os.path.basename(path)[:-3], []).append(os.path.relpath(path, ROOT).replace(os.sep, "/"))
        todo = ["tools/release/garmin-upload.py", "tools/release/test_garmin_upload.py"]
        while todo:
            path = todo.pop()
            if path in seen:
                continue
            seen.add(path)
            with open(os.path.join(ROOT, path), encoding="utf-8") as f:
                for node in ast.walk(ast.parse(f.read())):
                    names = [a.name for a in node.names] if isinstance(node, ast.Import) else \
                        [node.module] if isinstance(node, ast.ImportFrom) else []
                    todo += [p for name in names for p in modules.get(name, [])]
        self.assertIn("tools/formats/release_check.py", seen)  # through release.py: the search follows imports
        self.assertEqual([p for p in sorted(seen) if not changes.groups([p])["garmin-upload"]], [])


class Plan(unittest.TestCase):
    def diff(self, files):
        seen = []

        def d(base):
            seen.append(base)
            return files
        return d, seen

    def test_compared_with_the_newest_green_ancestor(self):
        d, seen = self.diff(DIFFS["docs"])
        p = changes.plan("push", "c3", {"c1", "c0"}, ["c2", "c1", "c0"], d)
        self.assertEqual(seen, ["c1"])  # c2 (failed or still running) is in the diff
        self.assertEqual((p["base"], p["range"], p["rules"], p["android"]), ("c1", "c1..c3", True, False))

    def test_a_docs_commit_after_a_red_one_runs_what_that_one_changed(self):
        d, _ = self.diff(DIFFS["docs"] + DIFFS["android"])  # c1..c3 has c2's android change
        self.assertTrue(changes.plan("push", "c3", {"c1"}, ["c2", "c1"], d)["android"])

    def test_an_already_green_commit_needs_nothing(self):
        d, seen = self.diff(DIFFS["android"])
        p = changes.plan("push", "c3", {"c3"}, ["c2"], d)  # main fast-forwarded to next's green commit
        self.assertEqual(seen, [])
        self.assertEqual([p[k] for k in ["rules"] + list(changes.GROUPS)], [False] * (1 + len(changes.GROUPS)))

    def test_main_moved_to_a_green_commit_runs_android_for_its_caches(self):
        for files, android in [(DIFFS["android"], True), (DIFFS["docs"], False)]:
            d, seen = self.diff(files)
            p = changes.plan("push", "c3", {"c3"}, ["c2"], d, main_before="c0")
            self.assertEqual(seen, ["c0"])
            self.assertEqual([p[k] for k in ["rules", "android", "mac", "website"]], [False, android, False, False])

    def test_no_green_ancestor_or_full_runs_everything(self):
        d, _ = self.diff(DIFFS["docs"])
        for p in [changes.plan("push", "c3", set(), ["c2", "c1"], d),
                  changes.plan("workflow_dispatch", "c3", {"c3"}, ["c2"], d, full=True)]:
            self.assertEqual([p[k] for k in ["rules"] + list(changes.GROUPS)], [True] * (1 + len(changes.GROUPS)))
            self.assertEqual(p["range"], "origin/main..c3")

    def test_pull_request_against_its_base(self):
        d, seen = self.diff(DIFFS["mac"])
        p = changes.plan("pull_request", "h", {"h"}, [], d, pr_base="b")
        self.assertEqual(seen, ["b"])
        self.assertEqual((p["rules"], p["mac"], p["android"], p["range"]), (True, True, False, "b..h"))


if __name__ == "__main__":
    unittest.main()
