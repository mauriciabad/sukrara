#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""Which jobs of .github/workflows/checks.yml a run needs (its `changes` job), as GITHUB_OUTPUT lines.

A push or a run started by hand is compared with the newest ancestor that already has a green Checks run of its own
(push or workflow_dispatch, any branch), not with the push's `before`: a docs-only commit on top of a failed or
still-running one still runs what that one changed, and a run of every commit in a row isn't needed for the next to be
trusted. A commit that already has a green run (main fast-forwarded to it; a second run of the same commit, which waits
for the first: checks.yml's `concurrency`) needs nothing again: same commit, same tree, same workflow. One exception:
main moved over Android changes still runs the Android jobs, because every branch reads main's caches
(.github/actions/gradle) and only a run on main can save them. A pull request is compared with its base. No green
ancestor among the last 300, or `full`: everything runs.

    tools/ci/changes.py            reads GITHUB_EVENT_NAME, GITHUB_REF, BEFORE, HEAD_SHA, PR_BASE, FULL, GITHUB_REPOSITORY, GITHUB_RUN_ID
Tests: python3 tools/ci/test_changes.py (CI's rules job).
"""
import json
import os
import subprocess
import sys

# A group runs when a changed path starts with one of its prefixes (a prefix without "/" is one file) and isn't under
# one of its exclusions.
# - android: its tests read tools/check/allow.json and tools/release/android-cert.sha256, `verifyGoldens` reads the
#   website's copies of the goldens (website/src/assets/android), its jobs run tools/release scripts, and
#   apps/android/VERSION is the versionCode (an :app input). The Play notes (fastlane
#   metadata) are text the release command checks and uploads; no build reads them. The same for the Mac's App Store
#   notes (apps/macos/AppStore/whats-new/) and every app's CHANGELOG.md (release.py writes them from changes/).
# - iphone: the iPhone app's own tests and its Release build, on the Mac machine the `mac` job needs too, so only for what
#   reaches the app: apps/ios, the Mac's packages and the files it links to (parity.json 'shared', apps.json 'build'),
#   the tests' fakes and the contracts its tests read. The rest of contracts/ is checked by the Mac's tests of the same code.
# - iphone-restarts: its slowest test, every alert timeline with the app ended after each moment: only when something changed
#   that this test goes through (Tests/PhoneModelTests/HubDevice.swift): the rules, their timelines, the hub and its files.
# - mac: no Mac build, test or bundle step reads tools/ (the settings generator's output is checked by the rules job,
#   the release scripts run on the release Mac). apps/macos/VERSION reaches only Bundle/bundle.sh's Info.plist, and
#   the release command's gate bundles, notarizes and launch-smokes the app with the new version before anything is
#   published, so the version commit doesn't run the Mac job again over an unchanged app.
# - windows: its tests read contracts/, its texts and drawings are the Mac's (Sukrara.App.csproj). The list of
#   twins (apps/windows/twins.json) is checked by the rules job.
# - windows-logic: the other half of the Windows app (docs/67) is Android's own files, compiled again without Android
#   (apps/windows/logic/build.gradle.kts), and the alert timelines run over it with the app's own driver.
# - windows-release: a new version of the Windows app. No Mac can build it, so the release commit's run does, and
#   release.py publishes the files of that very run. The job itself asks whether the commit is a release's.
# - website: it publishes docs/ (the reports and developer docs), shows copies of Android goldens and the brand,
#   reads the alert contracts (the sound test page), draws the watch face with tools/watchface (the playground), and
#   checks every site URL the apps' code opens and the release key App Links name (tools/release/android-cert.sha256).
# - pebble: the Pebble apps and the contracts their files are generated from.
# - pebble-release: a Pebble app's new version (or another change to its package.json): GitHub vouches for the files that the
#   job pebble built, which are the ones release.py publishes.
# - garmin: the Garmin apps (apps/garmin: the face, the watch app, the data field), the contracts their tests read (the watchface spec's cases and expect.json, the
#   words, settings), the brand assets (its icons), the reference renderer its screenshots are diffed against
#   (tools/watchface: the tests draw their references, #254) and the CI setup it runs (tools/ci/garmin*,
#   .github/actions/garmin).
# - garmin-upload: the Connect IQ upload against its stand-in (5 minutes of headless Chrome): the script, its test and
#   lock, the modules they import (test_changes.py checks that none is missing), the registries and listings the test
#   copies, and the workflow, which holds the job's own recipe (uv's version, bsdtar).
ANDROID_IN_WINDOWS = ["apps/android/" + m for m in (
    "core/", "share/", "monitor/", "integrations/", "sensor/", "feature/settings/", "feature/treatments/", "app/src/main/",
    "gradle/")]
# whom the walk of the sources asks (LogicSourceWalkTests), and the logic's own tests
MADE_UP_SERVERS = ["tools/" + d + "/" for d in ("librelinkup-probe", "dexcom-share-fake", "nightscout-fake", "carelink-probe",
                                                "easyview-fake", "juggluco-fake", "tidepool-fake", "relay")]
WINDOWS_TEXTS = ["apps/windows/" + f for f in ("CHANGELOG.md", "README.md", "PORTING.md", "PARITY.md", "RELEASE.md", "twins.json")]
MAC_IN_IPHONE = ["apps/macos/" + f for f in (
    "Package.swift", "Package.resolved", "Sources/SukraraCore/", "Sources/SukraraAlerts/", "Sources/SukraraGraph/",
    "Sources/SukraraShare/", "Sources/SukraraApp/Alerts/", "Sources/SukraraApp/CardAlertsMapping.swift",
    "Sources/SukraraApp/Panel/ChartEase.swift", "Sources/SukraraApp/Panel/ChartScroll.swift",
    "Sources/SukraraApp/System/Log.swift", "Tests/SukraraTesting/", "Tests/AppTests/AlertPost.swift",
    "Bundle/es.lproj/Assistants.strings", "Sources/SukraraApp/Identity/AvatarDrawing.swift",
    "Sources/SukraraApp/Resources/", "Sources/SukraraApp/Windows/Flow/FlowLine.swift",
    "Sources/SukraraApp/Windows/Flow/FlowTexts.swift", "Sources/SukraraApp/Windows/Guide/GuidePicture.swift",
    "Sources/SukraraApp/Windows/Guide/GuideText.swift", "Sources/SukraraApp/Windows/Pump/PumpPageText.swift",
    "Sources/SukraraApp/Windows/Sets/SetTypeLook.swift", "Sources/SukraraApp/Windows/Sets/SetWords.swift",
    "Sources/SukraraApp/Windows/Settings/AlertSourcesText.swift",
    "Sources/SukraraApp/Windows/Settings/ExamplePicture.swift",
    "Sources/SukraraApp/Windows/Settings/GraphSettings.swift",
    "Sources/SukraraApp/Windows/Settings/MetricChoices.swift", "Sources/SukraraApp/Windows/Settings/PumpSays.swift",
    "Sources/SukraraApp/Windows/Settings/PumpWords.swift", "Sources/SukraraApp/Windows/Settings/RingOrder.swift",
    "Sources/SukraraApp/Windows/Settings/TrendPreview.swift", "Sources/SukraraIntents/")]
PEBBLE_APPS = ("app", "hills", "tilt", "plugin")
IPHONE_NOT_BUILT = ["apps/ios/CHANGELOG.md", "apps/ios/Config/Version.xcconfig"]
GROUPS = {
    # the Pebble's C too: PebbleMeetsWatchTest runs it, with what this phone's code sends
    "android": (["apps/android/", "contracts/", "tools/", "assets/", "website/src/assets/android/",
                 ".github/actions/gradle/", "apps/pebble/gen/", "apps/pebble/shared/", "apps/pebble/test/"],
                ["apps/android/fastlane/", "apps/android/CHANGELOG.md", "contracts/apps/apps.json"]),
    "iphone": (["apps/ios/", "contracts/alerts/", "contracts/sensor/", "contracts/settings/", "contracts/sources/",
                "tools/release/iphone-release-build.sh", "tools/ci/iphone-restarts.sh"] + MAC_IN_IPHONE,
               ["contracts/alerts/sounds/android/"] + IPHONE_NOT_BUILT),
    "iphone-restarts": (["apps/ios/App/Live/", "apps/ios/App/Model/Facts.swift", "apps/ios/Package.swift"] +
                        ["apps/ios/Tests/PhoneModelTests/" + f for f in ("HubDevice.swift", "LiveWorld.swift", "TimelineTests.swift")] +
                        ["apps/macos/Sources/SukraraAlerts/", "apps/macos/Sources/SukraraApp/Alerts/",
                         "apps/macos/Tests/SukraraTesting/", "apps/macos/Tests/AppTests/AlertPost.swift",
                         "contracts/alerts/SPEC.md", "contracts/alerts/scenarios/", "tools/ci/iphone-restarts.sh"], []),
    "mac": (["apps/macos/", "contracts/", "assets/"], ["apps/macos/AppStore/whats-new/", "apps/macos/VERSION",
                                                        "apps/macos/CHANGELOG.md", "contracts/apps/apps.json"]),
    "windows": (["apps/windows/", "contracts/", "apps/macos/Sources/SukraraApp/Windows/Localizable.xcstrings",
                 "apps/macos/Sources/SukraraApp/Resources/", "tools/windows/test.sh"],
                WINDOWS_TEXTS + ["apps/windows/logic/", "contracts/apps/apps.json"]),
    "windows-logic": (["apps/windows/", "contracts/", ".github/actions/gradle/", "tools/release/windows-release.py"] + ANDROID_IN_WINDOWS + MADE_UP_SERVERS,
                      WINDOWS_TEXTS + ["apps/windows/package/", "contracts/apps/apps.json"]),
    "windows-release": (["apps/windows/VERSION"], []),
    "website": (["website/", "docs/", "assets/", "contracts/", "apps/", "tools/release/android-cert.sha256",
                 "tools/watchface/", ".github/workflows/website.yml"],
                ["apps/android/fastlane/", "apps/macos/AppStore/whats-new/", "apps/android/VERSION", "apps/macos/VERSION",
                 *IPHONE_NOT_BUILT,
                 "apps/android/CHANGELOG.md",
                 "apps/macos/CHANGELOG.md", "apps/garmin/aura/CHANGELOG.md", "apps/garmin/app/CHANGELOG.md",
                 "apps/garmin/field/CHANGELOG.md", "apps/garmin/sdk/CHANGELOG.md", "apps/windows/CHANGELOG.md",
                 "apps/windows/VERSION"]),
    "garmin": (["apps/garmin/", "contracts/", "assets/", "tools/watchface/", "tools/garmin/",
                "tools/ci/garmin-sdk.sh", "tools/ci/garmin.lock", ".github/actions/garmin/"],
               ["apps/garmin/aura/CHANGELOG.md", "apps/garmin/app/CHANGELOG.md", "apps/garmin/field/CHANGELOG.md",
                "apps/garmin/sdk/CHANGELOG.md", "contracts/apps/apps.json"]),
    "pebble": (["apps/pebble/", ".github/actions/pebble/", "contracts/watchface/payload/", "contracts/graph/freshness/", "contracts/settings/units.json",
                "contracts/treatments/amounts.json", "contracts/pump/cases/amounts.json", "contracts/apps/formats.json",
                "apps/android/integrations/src/main/kotlin/app/mauri/sukrara/integrations/pebble/PebblePlan.kt"],
               ["apps/pebble/README.md"] + ["apps/pebble/%s/%s" % (a, f) for a in PEBBLE_APPS for f in ("CHANGELOG.md", "store/")]),
    "pebble-release": (["apps/pebble/%s/package.json" % a for a in PEBBLE_APPS], []),
    "garmin-upload": (["tools/release/garmin-upload.py", "tools/release/garmin-upload.py.lock",
                       "tools/release/test_garmin_upload.py", "tools/release/release.py", "tools/release/stores.py",
                       "tools/release/versions.py", "tools/release/pebble_store.py", "tools/release/iphone_beta.py",
                       "tools/formats/release_check.py", "tools/check/car_display.py", "tools/brand/windows_icon.py",
                       "contracts/apps/apps.json",
                       "contracts/watchface/payload/apps.json", "apps/garmin/aura/store/listing.json",
                       "apps/garmin/app/store/listing.json", "apps/garmin/field/store/listing.json",
                       ".github/workflows/checks.yml"], []),
}
DEPTH = 300


def matches(path, prefixes):
    return any(path == p or (p.endswith("/") and path.startswith(p)) for p in prefixes)


def groups(files):
    """The groups the changed files need: {name: bool}."""
    return {name: any(matches(f, inc) and not matches(f, exc) for f in files) for name, (inc, exc) in GROUPS.items()}


def green_base(ancestors, green):
    """The newest ancestor (rev-list order, the commit itself excluded) with a green run, or None."""
    return next((sha for sha in ancestors if sha in green), None)


def plan(event, head, green, ancestors, diff, pr_base="", full=False, main_before=""):
    """{rules and each group: bool, base, range}. `diff(base)` lists the files changed from base to head.
    `main_before`: where main was before this push to it."""
    everything = dict({name: True for name in GROUPS}, rules=True, base="", range="origin/main..%s" % head)
    if full:
        return everything
    if event == "pull_request":
        # never a release's files: a fork's run would leave some that look like ours
        return dict(groups(diff(pr_base)), rules=True, base=pr_base, range="%s..%s" % (pr_base, head),
                    **{"windows-release": False, "pebble-release": False})
    if head in green:
        android = bool(main_before) and groups(diff(main_before))["android"]
        return dict({name: False for name in GROUPS}, android=android, rules=False, base=head, range="")
    base = green_base(ancestors, green)
    if base is None:
        return everything
    return dict(groups(diff(base)), rules=True, base=base, range="%s..%s" % (base, head))


def git(*args):
    return subprocess.run(["git"] + list(args), capture_output=True, text=True, check=True).stdout


def green_runs(repo, run_id):
    out = subprocess.run(["gh", "run", "list", "-R", repo, "--workflow", "checks.yml", "--status", "success",
                          "-L", "500", "--json", "headSha,event,databaseId"],
                         capture_output=True, text=True, check=True).stdout
    return {r["headSha"] for r in json.loads(out or "[]")
            if r.get("event") in ("push", "workflow_dispatch") and str(r.get("databaseId")) != str(run_id)}


def main():
    env = os.environ
    event, head = env["GITHUB_EVENT_NAME"], env["HEAD_SHA"]
    full = env.get("FULL", "") == "true"
    pr_base = env.get("PR_BASE", "")
    green = set() if full or event == "pull_request" else green_runs(env["GITHUB_REPOSITORY"], env["GITHUB_RUN_ID"])
    ancestors = [] if full or event == "pull_request" else git("rev-list", "--max-count=%d" % DEPTH, head + "^@").split()

    def diff(base):
        three = "..." if event == "pull_request" else ".."  # a PR: what it changes since it left its base
        return git("diff", "--name-only", "%s%s%s" % (base, three, head)).split("\n")

    before = env.get("BEFORE", "") if event == "push" and env.get("GITHUB_REF") == "refs/heads/main" else ""
    p = plan(event, head, green, ancestors, diff, pr_base, full, before)
    print("base: %s (%s)" % (p["base"] or "none: everything runs", "already green" if p["base"] == head else event),
          file=sys.stderr)
    for k in ["rules"] + list(GROUPS) + ["base", "range"]:
        v = p[k]
        print("%s=%s" % (k, ("true" if v else "false") if isinstance(v, bool) else v))


if __name__ == "__main__":
    main()
