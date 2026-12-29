# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""Private iPhone TestFlight builds. No public release, App Store version or automatic provisioning."""
import hashlib
import json
import os
from pathlib import Path
import plistlib
import subprocess
import tempfile
import time

import stores

ROOT = Path(__file__).resolve().parents[2]
IOS = ROOT / "apps/ios"
BUNDLE = stores.BUNDLE_ID
PROFILES = {BUNDLE: "Sukrara iPhone App Store", BUNDLE + ".widget": "Sukrara iPhone Widget App Store"}
FLAGS = ["SUKRARA_LIBREVIEW=YES", "SUKRARA_PENS=NO", "SUKRARA_HEALTHKIT=NO", "SUKRARA_WATCH=NO", "SUKRARA_ASKS=NO"]
NOTES = IOS / "TestFlight"


def require(ok, why):
    if not ok:
        raise SystemExit(why)


def read(*cmd):
    return subprocess.check_output(cmd, cwd=ROOT, text=True).strip()


def run(*cmd, **kwargs):
    subprocess.run(cmd, check=True, cwd=ROOT, **kwargs)


def clean_head():
    require(not read("git", "status", "--porcelain"), "Build from a clean checkout")
    return read("git", "rev-parse", "HEAD")


def check_info(info, widget, build):
    require(info["CFBundleIdentifier"] == BUNDLE and widget["CFBundleIdentifier"] == BUNDLE + ".widget",
            "Wrong app or widget")
    require(info["CFBundleVersion"] == widget["CFBundleVersion"] == build and
            info["CFBundleShortVersionString"] == widget["CFBundleShortVersionString"], "Version mismatch")
    require(info.get("SukraraHealthKit") == "NO" and info.get("SukraraLibreView") == "YES"
            and info.get("ITSAppUsesNonExemptEncryption") is False and int(info.get("SukraraBetaBuilt", 0)) > 0,
            "Unexpected beta settings")
    require("bluetooth-central" in info.get("UIBackgroundModes", []) and info.get("NSAlarmKitUsageDescription")
            and info.get("NFCReaderUsageDescription"), "Missing Bluetooth, NFC or alarm configuration")


def check_metadata(package, binary):
    # The upload processor checks linked frameworks and the extracted App Intent descriptions.
    # Both errors can pass local altool validation.
    require(b"/HealthKit.framework/" not in binary and b"HKHealthStore" not in binary,
            "The iPhone beta still links HealthKit")
    actions = package / "Metadata.appintents/extract.actionsdata"
    if actions.is_file():
        for name, action in json.loads(actions.read_bytes())["actions"].items():
            description = action.get("descriptionMetadata", {}).get("descriptionText", {}).get("key", "")
            require("siri" not in description.lower(), "Reserved assistant name in description of " + name)


def inspect(app, build, device):
    widget, = (app / "PlugIns").glob("*.appex")
    info, ext = (plistlib.loads((f / "Info.plist").read_bytes()) for f in (app, widget))
    check_info(info, ext, build)
    require(not (app / "Watch").exists(), "Unexpected watch app")
    for package, props in [(app, info), (widget, ext)]:
        binary = (package / props["CFBundleExecutable"]).read_bytes()
        check_metadata(package, binary)
        for marker in (b"ScriptedLogic", b"SimulatedSensor", b"DebugScene", b"fakeServers", b"sukrara.pen.opennov"):
            require(marker not in binary, "Debug or pen code in " + package.name)
        if package == app:
            require(b"LibreViewSending" in binary and b"WearerSharing" in binary, "Missing Kotlin engine")
        if device:
            run("codesign", "--verify", "--deep", "--strict", package)
            e = plistlib.loads(subprocess.check_output(["codesign", "-d", "--entitlements", "-", "--xml", package],
                                                      stderr=subprocess.DEVNULL))
            require(not e.get("get-task-allow") and e.get("beta-reports-active") and
                    not e.get("com.apple.developer.healthkit") and
                    "group.app.mauri.sukrara" in e.get("com.apple.security.application-groups", []),
                    "Unexpected signed entitlements")
            if package == app:
                require("TAG" in e.get("com.apple.developer.nfc.readersession.formats", []) and
                        e.get("com.apple.developer.usernotifications.time-sensitive"), "Missing sensor or alert access")
    return info["CFBundleShortVersionString"]


def smoke(app):
    # A fresh simulator has no account, pending alert or notification approval. Only start the real first page.
    sim = read("xcrun", "simctl", "create", "Sukrara Release smoke",
               "com.apple.CoreSimulator.SimDeviceType.iPhone-17e", "com.apple.CoreSimulator.SimRuntime.iOS-27-0")
    try:
        run("xcrun", "simctl", "boot", sim, "--disabledJob=com.apple.audio.systemsoundserver-simd",
            "--disabledJob=com.apple.audio.coreaudiod")
        run("xcrun", "simctl", "bootstatus", sim, stdout=subprocess.DEVNULL, timeout=300)
        run("apps/ios/notes/tools/quiet-app.sh", app, sim)
        pid = read("xcrun", "simctl", "launch", sim, BUNDLE).split()[-1]
        require(pid.isdigit(), "Launch failed")
        for _ in range(6):
            time.sleep(10)
            require(Path(read("ps", "-p", pid, "-o", "comm=")).name == "Sukrara", "Release quit during launch")
        run("xcrun", "simctl", "io", sim, "screenshot", app.parents[3] / "first-start.png")
        print("Release started and stayed open for 60 seconds")
    finally:
        subprocess.run(["xcrun", "simctl", "shutdown", sim])
        run("xcrun", "simctl", "delete", sim)


def gate(out, revision):
    out.mkdir(parents=True, exist_ok=True)
    require(not (out / "verified.json").exists(), "Use a fresh folder for each beta")
    env = dict(os.environ, SUKRARA_KOTLIN="1")
    run("apps/ios/Tests/sharing.sh", "--build", env=env)
    run("swift", "test", "--package-path", IOS, "--skip", "timelineWithARestartAfterEveryMoment", env=env)
    run("tools/ci/iphone-restarts.sh", env=env)
    built = int(time.time())
    build = time.strftime("%y%m%d.%H%M.%S", time.gmtime(built))
    args = ["xcodebuild", "-quiet", "-project", IOS / "Sukrara.xcodeproj", "-scheme", "iPhone",
            "-configuration", "Release", "-derivedDataPath", out / "dd", "COMPILER_INDEX_STORE_ENABLE=NO",
            *FLAGS, "SUKRARA_BETA_BUILT=" + str(built), "CURRENT_PROJECT_VERSION=" + build]
    run(*args, "-destination", "generic/platform=iOS Simulator", "ARCHS=arm64", "CODE_SIGN_IDENTITY=-", "build")
    sim = out / "dd/Build/Products/Release-iphonesimulator/Sukrara.app"
    version = inspect(sim, build, False)
    smoke(sim)
    archive = out / "Sukrara.xcarchive"
    # Swift package resource bundles do not inherit the app target's team in a manual archive.
    team, = (line.split("=", 1)[1].strip() for line in (IOS / "Config/Shared.xcconfig").read_text().splitlines()
             if line.startswith("DEVELOPMENT_TEAM ="))
    run(*args, "-destination", "generic/platform=iOS", "DEVELOPMENT_TEAM=" + team, "CODE_SIGN_STYLE=Manual",
        "CODE_SIGN_IDENTITY=Apple Distribution", "SUKRARA_APP_PROFILE=" + PROFILES[BUNDLE],
        "SUKRARA_WIDGET_PROFILE=" + PROFILES[BUNDLE + ".widget"], "-archivePath", archive, "archive")
    export = out / "ExportOptions.plist"
    export.write_bytes(plistlib.dumps(dict(method="app-store-connect", teamID=team, signingStyle="manual",
                                           manageAppVersionAndBuildNumber=False, provisioningProfiles=PROFILES,
                                           signingCertificate="Apple Distribution", destination="export")))
    run("xcodebuild", "-exportArchive", "-archivePath", archive, "-exportPath", out / "export",
        "-exportOptionsPlist", export)
    ipa = out / "export/Sukrara.ipa"
    with tempfile.TemporaryDirectory() as tmp:
        run("ditto", "-x", "-k", ipa, tmp)
        require(inspect(Path(tmp) / "Payload/Sukrara.app", build, True) == version, "Different Release versions")
    altool(ipa, "--validate-app")
    require(clean_head() == revision, "Source changed while building")
    (out / "verified.json").write_text(json.dumps(dict(revision=revision, version=version, build=build,
                                                         sha256=hashlib.sha256(ipa.read_bytes()).hexdigest())))


def altool(ipa, action):
    key, issuer = stores.asc_key_paths()
    require(key and issuer, "App Store Connect credentials missing")
    # Never echo the invocation or a CalledProcessError containing signing arguments.
    # The bundle is shared with the Mac. Before the first iOS upload, altool cannot find
    # a platform-specific Apple ID, so resolve the universal app record explicitly.
    app = stores.AppStoreConnect().app_id()
    result = subprocess.run(["xcrun", "altool", action, ipa, "--platform", "ios", "--apple-id", app,
                             "--api-key", stores.asc_key_id(key), "--api-issuer", issuer, "--p8-file-path", key],
                            capture_output=True, text=True)
    if result.returncode:
        message = (result.stdout + result.stderr).replace(key, "[key]").replace(stores.asc_key_id(key), "[id]")
        raise SystemExit(message.replace(issuer, "[issuer]")[-3000:])
    print(action, "succeeded")


def ref(kind, identifier):
    return {"type": kind, "id": identifier}


def put(asc, kind, attrs, existing=None, parent=None):
    if existing:
        if all(existing["attributes"].get(k) == v for k, v in attrs.items()):
            return
        data = dict(ref(kind, existing["id"]), attributes=attrs)
        asc.call("PATCH", "/v1/" + kind + "/" + existing["id"], body={"data": data})
    else:
        asc.call("POST", "/v1/" + kind, body={"data": dict(type=kind, attributes=attrs, relationships=parent)})


def private_group(asc, app):
    groups = asc.call("GET", f"/v1/apps/{app}/betaGroups")["data"]
    group, = (g for g in groups if g["attributes"]["name"] == "iPhone")
    require(not any(group["attributes"].get(k) for k in ("isInternalGroup", "publicLinkEnabled", "hasAccessToAllBuilds")),
            "Expected the private external iPhone group")
    require(not group["attributes"].get("iosBuildsAvailableForAppleSiliconMac") and
            not group["attributes"].get("iosBuildsAvailableForAppleVision"), "Turn off Mac and Vision for iPhone testing")
    require(not asc.call("GET", f"/v1/betaGroups/{group['id']}/betaTesters")["data"],
            "This first beta expects an empty external group")
    return group


def beta_details(asc, app):
    # TestFlight-specific information is shared across platforms. Leave existing descriptions intact.
    review = asc.call("GET", f"/v1/apps/{app}/betaAppReviewDetail")["data"]
    require(all(review["attributes"].get(k) for k in ("contactEmail", "contactPhone", "contactFirstName",
                                                    "contactLastName")), "Set the TestFlight beta contact first")
    group = private_group(asc, app)
    require(not review["attributes"].get("demoAccountRequired") and
            review["attributes"].get("notes") in (None, "", (NOTES / "review.txt").read_text()),
            "Existing TestFlight review information needs a manual check")
    locales = asc.call("GET", f"/v1/apps/{app}/betaAppLocalizations")["data"]
    for locale, description in [
        ("en-US", "Sukrara shows glucose readings and alerts. This private iPhone test covers FreeStyle Libre 3 and optional uploads to LibreView. Keep an independent second alarm."),
        ("es-ES", "Sukrara muestra lecturas de glucosa y alertas. Esta prueba privada para iPhone incluye FreeStyle Libre 3 y la subida opcional a LibreView. Mantén una segunda alarma independiente."),
    ]:
        if not any(loc["attributes"]["locale"] == locale for loc in locales):
            put(asc, "betaAppLocalizations", dict(locale=locale, description=description,
                feedbackEmail="hello@mauriciabad.com",
                privacyPolicyUrl="https://sukrara.mauri.app/" + ("es/" if locale == "es-ES" else "") + "privacy/"),
                parent={"app": {"data": ref("apps", app)}})
    put(asc, "betaAppReviewDetails", dict(demoAccountRequired=False, notes=(NOTES / "review.txt").read_text()), review)
    return group["id"]


def submit(asc, app, build):
    path = "/v1/builds/" + build
    detail = asc.call("GET", path + "/buildBetaDetail")["data"]
    state = detail["attributes"]["externalBuildState"]
    if state in ("IN_BETA_REVIEW", "WAITING_FOR_BETA_REVIEW", "BETA_APPROVED", "IN_BETA_TESTING",
                 "READY_FOR_BETA_TESTING"):
        group = private_group(asc, app)["id"]
        require(any(b["id"] == build for b in asc.call("GET", f"/v1/betaGroups/{group}/builds")["data"]),
                "Existing review is not for the private group")
        print("TestFlight:", state)
        return
    require(state == "READY_FOR_BETA_SUBMISSION", "Check iPhone beta state: " + str(state))
    group = beta_details(asc, app)
    put(asc, "buildBetaDetails", {"autoNotifyEnabled": False}, detail)
    require(not asc.call("GET", path + "/buildBetaDetail")["data"]["attributes"]["autoNotifyEnabled"],
            "Could not disable automatic tester notifications")
    locales = asc.call("GET", path + "/betaBuildLocalizations")["data"]
    for locale in ("en-US", "es-ES"):
        was = next((x for x in locales if x["attributes"]["locale"] == locale), None)
        attrs = dict(whatsNew=(NOTES / (locale + ".txt")).read_text().strip())
        if not was:
            attrs["locale"] = locale
        put(asc, "betaBuildLocalizations", attrs, was, {"build": {"data": ref("builds", build)}})
    if not any(b["id"] == build for b in asc.call("GET", f"/v1/betaGroups/{group}/builds")["data"]):
        asc.call("POST", path + "/relationships/betaGroups", body={"data": [ref("betaGroups", group)]})
    if asc.call("GET", path + "/buildBetaDetail")["data"]["attributes"]["externalBuildState"] == state:
        asc.call("POST", "/v1/betaAppReviewSubmissions", body={"data": {"type": "betaAppReviewSubmissions",
                 "relationships": {"build": {"data": ref("builds", build)}}}})
    print("Beta review:", asc.call("GET", path + "/betaAppReviewSubmission")["data"]["attributes"]["betaReviewState"])


def upload(out, revision):
    checked = json.loads((out / "verified.json").read_text())
    ipa = out / "export/Sukrara.ipa"
    require(checked["revision"] == revision and checked["sha256"] == hashlib.sha256(ipa.read_bytes()).hexdigest(),
            "Version or IPA changed after validation")
    require(read("git", "ls-remote", "origin", "refs/heads/next").split()[0] == revision, "HEAD must match origin/next")
    runs = json.loads(read("gh", "run", "list", "--workflow", "checks.yml", "--commit", revision,
                           "--branch", "next", "--json", "conclusion"))
    require(runs and runs[0]["conclusion"] == "success", "Wait for green Checks on next")
    asc = stores.AppStoreConnect()
    app = asc.app_id()

    def find():
        return asc.builds(app, version=checked["version"], build=checked["build"], platform="IOS")

    private_group(asc, app)
    receipt = out / "uploaded"
    if receipt.exists():
        require(receipt.read_text() == checked["sha256"], "Upload receipt mismatch")
    else:
        require(not find(), "Build number already exists. Never submit an unrelated build.")
        require(not (out / "uploading").exists(), "Upload already attempted. Check processing before retrying.")
        (out / "uploading").touch()
        altool(ipa, "--upload-package")
        receipt.write_text(checked["sha256"])
    for _ in range(90):
        rows = find()
        if rows and rows[0]["state"] != "PROCESSING":
            b, = rows
            require(b["state"] == "VALID" and not b["expired"] and b["encryption"] is False,
                    "Check iPhone build processing or compliance")
            require(clean_head() == revision, "Source changed while processing")
            submit(asc, app, b["id"])
            return
        if not rows:
            # Failed processing never produces a /builds record. Check only the matching iOS transfer.
            transfers = asc.call("GET", f"/v1/apps/{app}/buildUploads", {"filter[platform]": "IOS"})["data"]
            for transfer in transfers:
                attrs = transfer["attributes"]
                if (attrs["cfBundleShortVersionString"], attrs["cfBundleVersion"]) != (checked["version"], checked["build"]):
                    continue
                if attrs["state"]["state"] == "FAILED":
                    raise SystemExit("Apple processing failed: " + str(attrs["state"]["errors"]))
        time.sleep(60)
    raise SystemExit("Still processing. Resume with --from testflight")


def release(folder, start, until, dry):
    out = Path(folder).resolve()
    require(ROOT not in [out, *out.parents], "Use a beta folder outside the repo")
    print("Private iPhone TestFlight only.", *FLAGS)
    if dry:
        print("Would", "build and validate" if start != "testflight" else "reuse verified IPA",
              "then upload to TestFlight and submit for beta review" if not until else "without uploading")
        return 0
    revision = clean_head()
    if start != "testflight":
        gate(out, revision)
    if not until:
        upload(out, clean_head())
    return 0
