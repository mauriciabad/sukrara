# Developing Sukrara

The know-how for whoever works on Sukrara (the apps in `apps/`, shared `contracts/`, `tools/`). The
rules are in [`CLAUDE.md`](../CLAUDE.md); the architecture in [`ARCHITECTURE.md`](ARCHITECTURE.md); the frozen PoC's
own notes stay in [`poc/spikes/showcase-android/NEXT.md`](../poc/spikes/showcase-android/NEXT.md).

## Setup

- Clone, then `tools/hooks/install.sh` once (sets `core.hooksPath=tools/hooks`, relative, so worktrees share it).
- **JDK 21** for everything Android: `brew install openjdk@21`; Gradle's toolchain finds it (`JAVA_HOME` =
  `$(brew --prefix openjdk@21)/libexec/openjdk.jdk/Contents/Home` for keytool & co.). The build fails without it.
- Android SDK at `~/Library/Android/sdk`; emulator binary `~/Library/Android/sdk/emulator/emulator` (at most two
  emulators at once); the `android` CLI at `~/.local/bin/android` (create / start AVDs, screenshots, UI dumps).
- Xcode (Swift 6) for the Mac app; `swift build` / `swift test` in `apps/macos`. For the iPhone app Xcode 27 with its iOS platform
  (`xcodebuild -downloadPlatform iOS`): the project is in Xcode 27's JSON format.
- Node 24 (`website/.node-version`; `brew install node`) for the website: `npm ci` in `website/` once
  ([`website/README.md`](../website/README.md)).
- The Libre 3 native core builds from `third_party/Juggluco` (gitignored, pinned by `apps/android/sensor/juggluco.lock`;
  from a worktree the main checkout's copy is found). A release build fails without it.

## Adding a public platform

Each app in `contracts/apps/apps.json` belongs to one platform in `contracts/features/features.json`.
When its first app can be released publicly (no `unreleased` reason), add the platform id and name to
`contracts/apps/pages.json`. Feature parity (`stage`) is separate. A second watch face needs no second page here.

- The website uses these names and ids for its Apps sidebar, footer and downloads. Add the English and Spanish
  pages, download instructions and mark. Keep previously published URLs working.
- Add a localized About link to the page in each public app. Android search reads the same rows. The Mac App Store
  build lists only the phone it follows (docs/20, App Review 2.3.10). Refresh the settings gallery.
- Update both Play descriptions in docs/20 and verify the live copy after publication. Review the other listings
  for their own dependencies. Watch listings explain the phone they need. The Mac App Store description deliberately
  says “phone” without naming its platform.

The `platforms` check compares the registries, pages and Play drafts. Each native suite checks the actual About
list against `pages.json`. Previously, tests repeated a fixed list and the website only checked URLs already linked,
so an omitted link passed both (#451).

## Everyday commands

| What | Command |
|---|---|
| All repo rules (CLAUDE.md as checks) | `tools/check/run.sh` (`--staged`, `--range A..B`, `--pending`, `--help`) |
| The checks' own tests | `tools/check/run.sh --selftest` (on every core; `SELFTEST_JOBS=1`: one by one) |
| Cross-surface card tests | `tools/check/run.sh --layout` |
| Settings code after a schema change | `python3 tools/settings/gen.py` (commit both SettingsSpec files) |
| Sensor and infusion set drawings and their lists | `python3 tools/looks/gen.py` after a change in `contracts/sensor/sensors.json` or `contracts/pump/sets.json`; `gen.py draw` after one in `tools/looks/sensor.py` or `set.py` |
| The spoken commands | `python3 tools/assistants/gen.py` after a change in `contracts/assistants/sentences/*.json` (the cases need none) |
| Play Store icon + apple-touch-icon | `python3 -I tools/brand/store_icons.py` (from the frozen `poc/spikes/brand/brand.py` shapes) |
| Android: everything CI runs | `cd apps/android && ./gradlew check` |
| iPhone: tests, no simulator | `cd apps/ios && swift test` (`TIMELINE=<words>` plays only those timelines): [iPhone](#iphone) |
| Mac: build + tests | `cd apps/macos && swift build && swift test` |
| Website: live preview | `cd website && npm run dev` (http://localhost:4321) |
| Website: what CI runs | `cd website && npm run build && npm run check` (links, the apps' URLs, App Links, the feed) |
| What waits for a release, per app | `tools/release/release.py` (the change files in `changes/`) |
| Release apps | `tools/release/release.py android mac` (`--dry-run`, `--from <step>`): [Release](#release) |
| An app's version | `tools/release/version.sh android` → `<version> <versionCode>` (from `apps/android/VERSION`; `mac`: `apps/macos/VERSION`) |

CI (`.github/workflows/checks.yml`) runs on every push to a branch, each commit its own run at once (commits never queue
behind or cancel each other; a pull request's newer push cancels its older run). One commit is checked once at a time: a
second run of it (pushed to `next` and to `main`, started by hand) waits for the first, then finds it green and runs
nothing; a third takes the waiting one's place, which shows as cancelled. Its `changes` job (`tools/ci/changes.py`)
compares the commit with the newest ancestor that has a green run of its own, not with the push before: the rules
run over that range, the Android jobs when `apps/android/` (but its `fastlane/` Play notes and CHANGELOG.md),
`contracts/`, `tools/` or `assets/` changed in it, the Mac job when `apps/macos/` (but `VERSION`, CHANGELOG.md and the
App Store notes), `contracts/` or `assets/` did, the `iphone` job when something the iPhone app is built from did ([iPhone](#iphone)) (no Mac step reads `tools/`; `apps/macos/VERSION` reaches only the
bundle, which the release gate builds and smokes), the `website` job (build + `website/scripts/check.mjs`) when
`website/`, `docs/`, `assets/`, `contracts/` or `apps/` (but the VERSION files and CHANGELOGs) did (it publishes docs/,
shows the Android pictures and checks every site URL the apps open); a CHANGELOG or a change file alone runs only the rules. The
`garmin-upload` job (the Connect IQ upload against its stand-in, 5 minutes of headless Chrome) runs when the script, its
test, its lock or something they use changed. The PoC has no build jobs: it is frozen. A commit
that already has a green run (main fast-forwarded to next's commit) runs nothing again, except the Android jobs
on main when it moved over Android changes (they fill the caches every branch reads). `gate` is the only
required check. Android is four jobs side by side: `android` (`./gradlew check -x lint`, with the [screenshot goldens](#screenshot-goldens-android)),
`android-lint` (`lint`; the two together are exactly `check`), `android-release` (the shrunk release APK keeps the
alert sounds) and `android-play`; each keeps what it downloaded and Gradle's build cache between runs
(`.github/actions/gradle`: one set of downloads for the four, a build cache each), so a run downloads only new libraries and runs only the tasks a change
touches. A branch reads its own caches and main's, never next's (GitHub's rule); the `caches` job
(`tools/ci/caches.py`) removes superseded ones and, when it gets crowded, other branches' before main's, so they stay inside
the repository's 10 GB. Reusing a task is only right while every file a task reads is one of its declared inputs: a
test that reads a file directly (not through the classpath or `Contracts`) gets it from its module's `src/`
(QualityConventionPlugin) or declares it in its build file (app, monitor, designsystem). `gh workflow run checks.yml
--ref next -f full=true` runs every job whatever changed, at once. Every `uses:` is pinned to a
commit SHA with its release tag in a comment (`actions/checkout@<sha> # v7.0.1`); Dependabot
(`.github/dependabot.yml`) moves both weekly, the composite actions' too, and opens a monthly PR per app for its
libraries and build tools, all against `next`. Look a tag's SHA up with `gh api repos/<owner>/<action>/commits/<tag>
--jq .sha`.

## Devices

- **Phone** Pixel 10 Pro `62240DLCH0005W`. The owner relies on it daily: only in-place updates (`adb -s … install -r`
  keeps data), read-only adb otherwise. **Never** take the sensor from the running app without the owner's OK, never
  post to LibreView (real doctor-facing account), never uninstall / clear data (identity + followers), no reboots, no
  global Wi-Fi / Bluetooth toggles. Always `adb -s <serial>`.
- **Mac**: the owner's copy is `/Applications/Sukrara.app` (the notarized release since 0.12.0, with the widget; only
  `tools/install.sh mac` replaces it). Never overwrite it with a test build; test builds run from another path, offline
  (`LaunchMode`: snapshot / test runs start no Bluetooth, relays or alerts). After replacing the app, `pkill -f
  SukraraWidget.appex` and keep `pluginkit -mAv | grep sukrara` pointing only at the installed copy. `Bundle/bundle.sh` signs with the provisioning profiles in
  `~/.apple-dev/profiles` when they're there (Developer ID, Time Sensitive, data-protection keychain, universal links:
  docs/20-publishing.md); such a test build also claims `https://sukrara.mauri.app/join`, so unregister it after
  testing (`lsregister -u <app>`, `pluginkit -r <appex>`). A blank widget whose chronod log says `Bundle version did
  not match; LaunchServices DB may need to be rebuilt` means LaunchServices still holds a copy with a higher
  CFBundleVersion, often of a deleted path that `pluginkit` no longer lists (`lsregister -dump | awk '/^path:/ { p =
  $0 } /^identifier: *app\.mauri\.sukrara\.widget$/ { print p }'`): `lsregister -u` it and `pkill -f
  SukraraWidget.appex`. `mac-appstore.sh` unregisters its own build for this reason.
- **Windows**: the VM `sukrara-win11` on the Mac ([Windows VM](#windows-vm)); shut down when not in use (6 GB RAM).

## Install (one build line)

Every install must contain all merged work, or features silently vanish from the owner's devices:
`tools/install.sh phone|mac|watch [--dry-run]`. It refuses a dirty tree, a HEAD without `origin/main`, the branches in
`tools/check/integration.txt` or the commit installed last time, and failing checks; then it builds the release variant
as a development build (signed like a release; About says *Development build · …*, see [Development and release
builds](#development-and-release-builds)), verifies it (`tools/release/verify-apk.sh` / `verify-app.sh`), installs in place and records the commit in
`<git common dir>/sukrara-installed-<target>`. Phone and watch must speak the same Garmin payload version: `phone` /
`watch` refuses a build whose version the other device's last install doesn't speak (the face would show nothing),
unless `--watch-later` / `--phone-later` says the other follows right after.

On the Mac it replaces the installed copy wherever it is: `/Applications/Sukrara.app` (the notarized release from the
dmg or the cask) when it's there, else `~/Applications/Sukrara.app`. It refuses, before anything changes, when a
`Sukrara.app` in either folder has another bundle id than `app.mauri.sukrara` or can't be replaced: macOS App
Management guards a notarized copy that has run, so the terminal app it runs in needs that permission (System Settings
› Privacy & Security › App Management, then restart the terminal). It copies the verified build next to the target
first, quits Sukrara the way its menu does (then `pkill` after 10 s), removes and unregisters the other folder's copy
(`pluginkit -r` its widget, `lsregister -u`), swaps the new bundle in, makes it the `sukrara:` link handler,
unregisters every other registered copy (worktree and test builds, a mounted dmg: `lsregister -u`, `pluginkit -r`) so
Spotlight, Launchpad and the widget gallery show one Sukrara, deletes the build copy in `apps/macos/build` (Spotlight
lists every app on disk, registered or not), and opens it again (also when a later step fails).
`--dry-run` prints where it would install and what it would remove; `SUKRARA_MAC_APP_DIRS="<dir> <dir>"` points it at
scratch folders for such a dry run.

## Signing

- **Android release key**: `~/.android/sukrara-release.jks` (alias `sukrara`), made once by
  `tools/release/make-keystore.sh`; its password lives in the Keychain item `sukrara-android-release`. The release
  build reads `SUKRARA_KEYSTORE` (default that path) and the env `SUKRARA_KEYSTORE_PASSWORD` only; `tools/install.sh` and
  the release scripts export it from the Keychain item.
  Its public SHA-256 is `tools/release/android-cert.sha256`. Backup procedure: [docs/20](20-publishing.md#the-android-release-key).
  Debug builds use `~/.android/debug.keystore` (`tools/release/android-debug-cert.sha256`, also in assetlinks).
- **Mac**: the *Developer ID Application* identity of team `QWUV9H4A3G` with the Developer ID provisioning profiles in
  `~/.apple-dev/profiles`; `tools/release/mac-release.sh` notarizes and staples the app and the dmg with the notarytool
  keychain profile `sukrara` (since 0.12.0; docs/20-publishing.md › Mac release: Developer ID and notarization).
  App Group `QWUV9H4A3G.app.mauri.sukrara`.
- **Mac updates (Sparkle)**: the EdDSA private key that signs every update is in the login keychain (Sparkle's
  `generate_keys`: service `https://sparkle-project.org`, account `ed25519`), with a backup at `~/.apple-dev/sparkle-eddsa-private.key` (chmod 600) for the
  password manager; its public key is `SUPublicEDKey` in `apps/macos/Bundle/sparkle.plist`. `mac-release.sh` signs the
  notarized dmg with it and writes `website/public/appcast.xml` (docs/20-publishing.md › Sparkle: the update feed).

## Development and release builds

Every build says what it is wherever the version shows, so nobody takes a build of `next` for the release
(`tools/release/build-info.sh`, one line both apps carry: Android the manifest's `app.mauri.sukrara.build` meta-data,
the Mac Info.plist `SukraraBuild`):

- **Release** (`release`): only with `SUKRARA_RELEASE_BUILD=1`, which only the release scripts set
  (`android-release.sh`, `play-bundle.sh`, `mac-release.sh`, `mac-appstore.sh`), and only while what the app is
  built from is its release commit's (`build-info.sh android | mac`; the release commit is the last commit that changed
  its `VERSION` file): its files (`contracts/apps/apps.json` `paths` minus `exclude`) and `build` (what its build
  takes from outside them: the alert sounds, the Mac's icons), nothing changed or untracked there; anything else stops
  the build. Other apps' commits since, the docs, the tools and `website/public/appcast.xml` (`mac-release.sh` writes
  it in the gate, `release.py` commits it before `testflight`) don't make it another build, so an app waits for its
  release while the others go out (Android and the Mac 0.18.0 after the Garmin apps'). About and Settings keep the
  version with *GitHub version* / *Google Play version* / *App Store version*.
- **Development** (`development <commits> <commit> <date>`): every other build: `tools/install.sh` (which unsets the
  flag), CI, Android debug builds (`development` alone, so the build cache keeps them), `swift build` / `swift test`
  (no Info.plist). About and Settings say *Development build · 0.14.5 + 23 commits · d744fd74 · 14 Nov* (Spanish
  *Versión de desarrollo · 0.14.5 + 23 cambios · …*): the commits since that app's release commit (those that change
  more than `website/public/appcast.xml`), HEAD's hash and its commit date; what git can't tell (a shallow clone) is
  left out. Reports (*Copy report*, sensor feedback, the import's issue, the Mac's *Copy Report*) say *0.14.5
  development build +23 d744fd74 2026-11-14*.
- **Checks**: `verify-apk.sh` / `verify-app.sh` expect a development build unless given `--release` (the release
  scripts pass it): a release can't carry the development wording, an install.sh build can't carry the release's.
  `test_release.py` (`BuildInfoTest`), `AppBuildTest` / `VersionSummaryTest` / `ManifestTest` (Android),
  `AppBuildTests` (Mac).
- **Updates**: versionName / CFBundleShortVersionString and versionCode / CFBundleVersion stay the base release's
  (the app's `VERSION`), so `adb install -r` and the Mac install over a release keep working, and the updaters
  (Android's `Releases.newer` + `ApkCheck`, Sparkle's CFBundleVersion) never offer the base release or an older one
  over a development build, only a newer release (a `VERSION` moves only at its app's release, so a newer release has
  everything the development build has). The Google Play and App Store builds are always releases.

## Release

Each app (`contracts/apps/apps.json`, one per store listing) has its own version and is released only when it changed
(docs/48-release-versioning.md):

| App | Version | Tag / GitHub release | Channels |
|---|---|---|---|
| `android` | `apps/android/VERSION` | `v<version>`, GitHub's **Latest** | APK (the updater, Obtainium, IzzyOnDroid), Google Play |
| `mac` | `apps/macos/VERSION` | `mac-v<version>` | dmg + zip, Sparkle, Homebrew, TestFlight, App Store |
| `aura`, `garmin-app`, `garmin-field` | the app's `manifest.xml` | `aura-v…`, `garmin-app-v…`, `garmin-field-v…` | `.iq` + sideload zip, Connect IQ store |
| `face-sdk` | `apps/garmin/sdk/manifest.xml` | `face-sdk-v<version>` | `SukraraFace-<version>.barrel` |
| `pebble-app`, `pebble-hills`, `pebble-tilt`, `pebble-plugin` (none released yet) | the app's `package.json` | `pebble-app-v…`, `pebble-hills-v…`, `pebble-tilt-v…`, `pebble-plugin-v…` | `.pbw`, Pebble's store |

Each has its own `CHANGELOG.md` next to its version source (CHANGELOG.md at the root keeps the shared history up to
0.17.1).

**Change files.** Every change a person would notice adds `changes/<slug>.md` in the same commit
([changes/README.md](../changes/README.md)): front matter `apps: [android, mac]` and `kind: fix | feature`, then the
CHANGELOG bullet. Check `changes` notes an app's change without one (`Changes-skip: <reason>` for internal work). A
release takes each file naming the app: its bullet goes into the app's CHANGELOG entry (`## <version> — <date>`), the
highest kind sets the version (fix → patch, feature → minor; versionCode / CFBundleVersion = major·1 000 000 +
minor·1 000 + patch), and the app leaves the file (it goes once it names none). No change file, no release.

`tools/release/release.py` alone lists each app's version, its change files and its next version. `release.py
<app>[=<version>] …` releases those apps, from the release Mac (the keys never leave it), in a clean checkout whose
HEAD is `origin/next` (its Checks run green): the main checkout or a worktree, on any branch or a detached HEAD (every
push names its refspec, `HEAD:next` / `HEAD:main`; no local `next` or `main` is needed). Before it, for `android`: the
Google Play notes, `apps/android/fastlane/metadata/android/en-US/changelogs/<versionCode>.txt` and `es-ES/…` (what's
new on Android, at most 500 characters each; Fastlane's layout, which F-Droid and IzzyOnDroid read too); for `mac`:
the App Store notes, `apps/macos/AppStore/whats-new/en-US/<versionCode>.txt` and `es-ES/…` (at most 4000 characters
each; no build reads either); for a Garmin app: its Spanish Connect IQ *What's New*,
`apps/garmin/<aura|app|field>/store/whats-new/es/<versionCode>.txt` (the CHANGELOG entry's bullets translated, plain
text, at most 4000 characters, no `<`, `>` or emoji; the English one is the CHANGELOG entry itself). Then the steps, in order, each only for the apps released; each checks its result and
stops with what's done, what's left and the `--from <step>` that resumes (every step from `gate` on can run again: it
skips what's already there; `--from` takes the checked-out commit's versions: the release commit or a later one, such
as `next` after other apps' releases, as long as what each app is built from is still its release commit's, else
that's its next version, released with a change file):

1. `preconditions`: a clean tree at `origin/next`, its Checks run green or still running (not awaited: a failed one
   stops the release); per app a change file, the version above its current one and no tag yet; the Play notes
   (`android`), the App Store notes (`mac`), each Garmin app's Connect IQ listing (`apps/garmin/<app>/store`), its
   What's New in both languages and the store key; `tools/check/strict`, the keys, `gh`; then every check in `RELEASE_CHECKS` (#262: the formats the apps
   share). A Checks run counts on any branch (the same commit is the same tree): the commit's push run or one started
   by hand (when the push run is stuck, e.g. in a GitHub Actions incident: `gh run cancel <its id>`, since a second run
   of the same commit waits for the first, then `gh workflow run checks.yml --ref next`); one green run is enough, a
   pull_request run doesn't count.
2. `version`: per app its version source, its CHANGELOG entry, the change files consumed, and the files that link its
   release (`mentions` in apps.json: GARMIN-FACES.md's barrel link); one commit (*Release Sukrara for Android 0.18.0,
   …*), pushed to `next`. Its Checks run starts at once (it never queues behind the run before it), goes on while the
   gate runs, and covers every change since the newest green commit, the previous HEAD's included; it is the
   release's one wait for CI, in `github`.
3. `gate`: `android`: `android-release.sh` (signed APK, `verify-apk.sh`, the mapping), `android-smoke.sh --final
   --no-build` on the emulator, `play-bundle.sh`; `mac`: `mac-release.sh` (notarized, Sparkle-signed, `verify-app.sh
   --notarized`, writes `website/public/appcast.xml`), `Bundle/smoke.sh`, `mac-appstore.sh` (build + `altool
   --validate-app`: the pkg `testflight` uploads); a Garmin app: `garmin-release.sh <app> <version>` (its store
   package and a zip of sideload builds, signed with the store key after checking it is the pinned one, debug code
   compiled out, every `.iq` verified); `face-sdk`: `garmin-release.sh sdk` (the barrel). `./gradlew check` and `swift
   test` aren't run again: the release commit's green Checks run ran them (the Mac job ran on the newest green commit
   with the same Mac sources: `apps/macos/VERSION` reaches only the bundle, which this gate builds, notarizes and
   smokes). `windows`: nothing here, no Mac builds it: the release commit's own Checks run does
   ([docs/66](66-windows-distribution.md#a-release)). A Pebble app: the same, its jobs `pebble` and `pebble-release`.
4. `github`: the release commit's Checks run green (a release without `windows` neither waits for the Windows jobs nor minds a red one);
   `windows`: that run's files fetched and signed; a Pebble app: that run's `.pbw`; `main` fast-forwarded once, then per app a tag `<tag><version>` and
   a normal GitHub release named after the app (*Sukrara for Mac 0.17.2*) with only its files (their sha256 checked
   against the release's), notes from its CHANGELOG entry with the disclaimer and the files. Android's is GitHub's **Latest** (`--latest`: Obtainium
   and IzzyOnDroid take its APK); every other one `--latest=false`. `main`'s own run isn't awaited: it finds the
   commit's green run and runs nothing again.
5. `garmin` (a Garmin app; first of the channels: Connect IQ's review is the slowest): the Connect IQ store has no
   upload API, so `tools/release/garmin-upload.py <app>…` drives Garmin's developer site in a Chrome window: the gate's
   `.iq`, the version and What's New, nothing else. Someone has to be at the Mac in case Garmin asks to sign in (it
   waits 15 minutes). An app already there is left alone; a version whose file went in but whose What's New didn't is
   completed with `garmin-upload.py <app> --finish`. Alone, `garmin-upload.py <app>… --dry-run` checks the form and
   sends nothing. Garmin reviews each version before the store shows it. How it works and what it refuses:
   [docs/20 › the upload script](20-publishing.md#connect-iq-store-the-upload-script). Needs `uv` and Google Chrome;
   Playwright is pinned in the script's header and, with hashes, in `garmin-upload.py.lock` (after changing the pin there
   and in `test_garmin_upload.py`: `uv lock --script tools/release/garmin-upload.py`).
6. `pebble` (a Pebble app): starts `pebble-store.yml` on `main`, where GitHub sends the release's `.pbw` to Pebble's store without a
   password, then waits until the store gives out that very file. An app that isn't in the store yet (`store` in `pebble.json` is
   null) is left to a person, and the summary says so. How, and the first time:
   [docs/20 › Pebble's store](20-publishing.md#pebbles-store). Alone: *Actions › Pebble store › Run workflow*, a dry run by default.
7. `sparkle` (`mac`): the dmg on the release is the one `website/public/appcast.xml` signs → the appcast committed and
   pushed to `main` and `next` (if `next` moved meanwhile, the commit is merged into it; HEAD stays on the appcast
   commit, so a re-run never brings `next`'s other work to `main`), Pages deployed, and
   https://sukrara.mauri.app/appcast.xml serves the item.
8. `homebrew` (`mac`): the tap's cask (bumped by `homebrew-tap.yml` from a `mac-v…` release) at the version, with the
   dmg's sha256 and `auto_updates true`.
9. `play` (`android`): the play bundle on the **internal and production** tracks with the en-US / es-ES notes,
   through the Android Publisher API (edits.insert → bundles.upload → tracks.update → edits.commit) with the service
   account `~/.android/sukrara-play.json`; a track that already has the version code is left alone. Managed publishing
   is off: production goes live once Google approves it.
10. `testflight` (`mac`): unless App Store Connect has a build of the version already, the gate's pkg
   (`build/Sukrara-<version>-appstore.pkg`; missing, e.g. `--from testflight` in a fresh checkout, `mac-appstore.sh`
   builds and validates it once), its version and build number checked, uploaded with `mac-appstore.sh --upload`
   (which never builds); then waits until App Store Connect has processed it. A new build shows *Missing Compliance*
   until its export question is answered (since 0.14.6 the App Store build's Info.plist answers it).
11. `appstore` (`mac`): the App Store version of the release (a new one, or the editable one reused: never submitted,
   rejected or removed from review), its VALID build attached, *What's New* from the App Store notes (once a version is
   live), released automatically after approval, submitted for App Review. Apple reviews one version at a time: while
   another is in review, this release stays on TestFlight (the summary says so) and a later release submits the
   newest. Needs the App Store Connect key with **App Manager** access (`~/.apple-dev/release-AuthKey_<id>.p8`; the
   *Developer* notary key is `notary-AuthKey_<id>.p8`, notarization reads it from the keychain profile).
12. `summary`: each release's state and its channels' (`--from summary` alone shows it any time).

`--dry-run` runs the read-only checks and prints every command, the notes and the Play request bodies; it changes
nothing, and exits 1 with the list when a check would stop the release. Read-only store checks: `python3
tools/release/stores.py play-tracks` (opens an edit, lists the tracks, deletes the edit) and `asc-builds`.
Every Android and Mac release goes to both stores' review: Play production and the App Store. Tests: `python3
tools/release/test_release.py` and `uv run tools/release/test_garmin_upload.py` (CI).

## iPhone

The app is in development (`apps/ios`, [ARCHITECTURE.md › iPhone](ARCHITECTURE.md#iphone-appsios)): no release, no channel, and
`release.py` refuses it (`unreleased` in `contracts/apps/apps.json`).

| What | Command |
|---|---|
| Tests: screens' words and states, sources, the sensor (Libre 3: scan, link, gaps) on made-up ones, alerts up to the notification, every alert timeline | `cd apps/ios && swift test --skip timelineWithARestartAfterEveryMoment` |
| Every timeline with the app ended after each moment (minutes), in as many parts at the same time as the Mac has cores | `cd apps/ios && swift build --build-tests && ../../tools/ci/iphone-restarts.sh` |
| One timeline, as it is and with restarts | `cd apps/ios && TIMELINE="words of its title" swift test --filter TimelineTests` |
| Only the sensor's | `cd apps/ios/Sensor && swift test` |
| The Release build, unsigned, for the simulator, without debug code | `tools/release/iphone-release-build.sh <folder>` (delete the folder) |
| Debug build | scheme *iPhone* in `apps/ios/Sukrara.xcodeproj`, any simulator from iOS 26.1 |
| Swift format | `swift format --in-place --configuration apps/macos/.swift-format --recursive apps/ios` |

- **The screens' files compile twice**: in Xcode for the app, and in `apps/ios/Package.swift` as `PhoneModel` for the tests. A new file
  under `App/Model`, `App/Live` or `App/Sources` is in both by itself; one elsewhere that a test needs is added to the package's list.
- **A file of the Mac app** that the iPhone needs is linked, never copied: `ln -s` in `apps/ios/App/Mac`, then `shared` in
  `tools/check/parity.json`, `build` in `contracts/apps/apps.json` and `MAC_IN_IPHONE` in `tools/ci/changes.py` (checks `paths` and
  `test_changes.py` say so when one is forgotten).
- **Launch arguments of a debug build**: `-example live`, `-scene <name>`, `-page <name>` (all under *Example data*), `-fakeServers
  127.0.0.1` (below, [Debug and test code](#debug-and-test-code)); on a simulator `-relay <port>`, the only relay it ever shares over.
  For pictures: `-at 0.4`, a page between its top (0) and its end (1); `-page careLinkFile|tandemImport -import ready`, what they do after
  their first page with a made-up pump (*United States* is back at once, *Elsewhere* finds no page); `-page importing -file <path>`, a
  made-up file of this Mac's, read by the app's own readers.
  After an install over a Sukrara with a Live Activity iOS starts it by itself, without them, to tell it that the activity ended;
  `simctl launch` then only brings that one to the front: the real app without a source, so no Live Activity, and widgets that say
  *Open Sukrara*. Use `simctl launch --terminate-running-process`.
- **LibreView in a debug build or on a simulator** is only ever a made-up one on this Mac (`LibreViewPlace`): `python3 tools/librelinkup-probe/fake.py`,
  then `SIMCTL_CHILD_LIBREVIEW_URL=http://127.0.0.1:8766 xcrun simctl launch …`; any password but `wrong` signs in, and `/_fake` shows what
  went up and how often. Without that address the page is greyed. Its states without a server: `-page libreView -libreview <state>`
  (`LibreViewScene`).
- **Android's Kotlin on the iPhone** (sharing your own glucose, sending it to LibreView): a build phase of the app (`apps/ios/Kotlin/for-xcode.sh`) links it, with a
  JDK 21 (`brew install openjdk@21`; Android Studio's own is found too). **Without one a Debug build goes on without sharing** (a warning,
  the row in Settings greyed) **and a Release build stops**, saying what to install. The first build takes 4 minutes (it fetches Kotlin/Native, 1.8 GB
  in `~/.konan`), one after a change of the Kotlin 40 s, one without any change 7 s.
  `apps/ios/Kotlin` compiles the very files of `apps/android` (`:core:model`, `:core:protocol`, `share/owner`) for Apple's systems and gives
  Swift two small entries (`WearerSharing`, `LibreViewSending`); `apps/ios/Kotlin/build.sh <Gradle task>` runs it with Android's wrapper and versions.
  `apps/ios/Tests/sharing.sh` links it for this Mac and tries it in the app's hub over `tools/relay`, against the Mac's follower; the job
  `iphone` does the same. By hand: `python3 tools/relay/relay.py --port 7447`, and the app on a simulator with `-example live -relay 7447`.
  **When it doesn't compile after a change in Android** (workflow *Kotlin for Apple*, on Linux): a name of the JDK that is new there gets its place in
  `Kotlin/jdk`, with the JDK's answer in `JdkTest`; a call that only Kotlin on the JVM has gives way to one that Kotlin has everywhere;
  what only Android has stays out in `Kotlin/core/build.gradle.kts`.
- **On an iPhone**: with the owner's Apple account and the bundle id `app.mauri.sukrara`, from Xcode, Release. It needs the capabilities of
  `Config/App.entitlements` (NFC, the app group, …). **HealthKit** isn't among them yet: `SUKRARA_HEALTHKIT` in `Config/App.xcconfig` is `NO`
  on an iPhone (*Apple Health* is greyed there, *Not in this version yet*) and `YES` on a simulator; the day the app's id has it in the Apple
  account, set it to `YES`. A new capability makes the Mac's profiles of the same id invalid: renew them too. `tools/install.sh` doesn't know the iPhone yet.
  **Insulin pens** are in a Release build only with `SUKRARA_PENS=YES` (the owner's own iPhone, never TestFlight or the store: `Config/Shared.xcconfig`).
- **CI** (`iphone` in `checks.yml`) runs only when the app's files, the Mac files it is built from (`MAC_IN_IPHONE`), `contracts/alerts`,
  `sensor`, `settings` or `sources` changed, and once the `rules` job has passed (a free machine; the Swift format is among its rules),
  because GitHub has few Macs with Xcode 27 for the repository (often one at a time, sometimes two) and the `mac` job (about 25
  minutes) needs one too. **Measured, 2026-12-25 with Xcode 27.1: 16½ minutes**: 2½ building the tests, 2½ running them, 6 the
  timelines with restarts, 5 the Release build. The timelines with restarts run only when something changed that they go through
  (`iphone-restarts` in `tools/ci/changes.py`): **without them about 10½**. They play in as many processes as the machine has
  cores, three there (`tools/ci/iphone-restarts.sh`); in one they took 11½.

## Garmin face on CI

Checks' `garmin` job (when `apps/garmin`, `contracts/`, `assets/`, `tools/watchface` or its
setup change) checks the face's words (`garmin_test.py words`, no SDK needed) and builds it on Linux (`ubuntu:22.04`:
the SDK's simulator needs WebKitGTK 4.0) with `apps/garmin/build.sh aura`. The simulator runs there headless under Xvfb
(`xvfb-run`; tried 2026-11-16 in that image: unit tests `PASSED`, the face drawn), and with no window manager its
screen sits at `simulator.json`'s display location plus the 26 px menu bar (`import -window root -crop
390x390+131+237` for the `descentmk343mm`).

**Two sets of cases.** `garmin_test.py run` over every case (about 130) takes 1–2 h: heavy dial cases make monkeydo
lose the simulator, and the harness restarts it. So the `garmin` job, which `gate` needs (30-minute timeout), runs a
fixed set of 22 (`AURA_CASES` in checks.yml; 2026-11-17: 3.5 min in the simulator, 5 min for the job): the safety states (LO, HI, no readings, not old yet with a source every 5 minutes, old, very low, extremely high,
muted, sensor ended, phone lost), one case per dial, always-on, private and Spanish. It checks their numbers against
`expect.json`, the battery label against every row, and each case's picture; it also builds the store package, which
compiles every watch of the manifest, and holds the face's peak memory to its budget (`face_memory.py`, ~2 min)
and two looks of it to every watch's graphics memory (`face_pool.py`, ~2 min). `garmin-all` runs only on `gh workflow run checks.yml --ref next -f full=true`,
after `garmin` and outside `gate` (180-minute timeout): a matrix with one job per watch of `apps/garmin/aura/manifest.xml`
(`garmin-sdk.sh plan`'s `devices-json`), every case on the Descent, the fixed set (`AURA_GATE_CASES`) on the others
(artifacts `garmin-test-all-<watch>`). Both jobs start from `.github/actions/garmin` (packages, SDK, device files, cache,
Google Chrome for the reference pictures).

`tools/ci/garmin-sdk.sh` gets what it needs, pinned in `tools/ci/garmin.lock`: the Connect IQ
SDK (public download, sha256 checked) and the manifest's device files with their simulator fonts, which need a Garmin
sign-in. It signs in only when the Actions cache lacks a device (a new device, or the cache unused for 7 days), with
the headless SDK Manager [`connect-iq-sdk-manager-cli`](https://github.com/lindell/connect-iq-sdk-manager-cli)
(version and sha256 pinned), deletes the token right after, and caches `Sdks/`, `Devices/` and `Fonts/` (never the
token) before any of the project's code runs. Builds are signed with a key made for the run. Without the files and a
credential (until the owner adds it, forks, pull requests from outside) the job says so in a notice and skips its
steps: `gate` passes. `tools/ci/test_garmin_sdk.sh` (the rules job) proves that path offline.

**One `.Garmin` for every tool.** The runner sets `HOME=/github/home` in the container, and the CLI and the cache put
`~/.Garmin` there. But monkeyc finds the devices under Java's `user.home` + `/.Garmin/ConnectIQ/Devices` (Linux;
`APPDATA` on Windows, `~/Library/Application Support` on macOS), and the JDK takes `user.home` from `/etc/passwd`
(`/root`), not `$HOME`. Without a link it fails with `ERROR: Invalid device id specified: 'descentmk343mm'` while
`compiler.json` is in place (2026-11-17). `.github/actions/garmin` links `/root/.Garmin` → `$HOME/.Garmin`. A local
`ubuntu:22.04` container doesn't show this: there `$HOME` is `/root`. The CLI's download has the same layout as the
SDK Manager's. Its "Font is contains spaces and can't be downloaded" lines (three `bitstreamVeraSans` sizes) are
harmless: the SDK Manager on the Mac doesn't install those fonts either.

**The credential is a Garmin account made for CI only**, never the owner's own (that one holds the watch, health and
dive data and the store's developer identity, and has two-step verification, which a scripted sign-in can't answer).
The owner, once:

1. Create a Garmin account at https://connect.garmin.com (Create one) with an address only for this (e.g. a
   `+garmin-ci` alias), a new password from the password manager (item *Sukrara Garmin CI*), no watch paired, no
   two-step verification. Confirm the e-mail.
2. Add two repository secrets (GitHub › the repo › Settings › Secrets and variables › Actions › New repository secret,
   or `gh secret set GARMIN_CI_USERNAME -R mauriciabad/sukrara`, which asks for the value): `GARMIN_CI_USERNAME`
   (the e-mail) and `GARMIN_CI_PASSWORD`.
3. Start a run: `gh workflow run checks.yml --ref next -f full=true`. The `garmin` job signs in once ("device files:
   descentmk343mm (signing in as the CI account)"), keeps the files and builds.

If that sign-in fails because Garmin refuses scripted sign-ins (it did for Garmin Connect tools in 2026, see
[docs/20](20-publishing.md#garmin)), use a token from a browser sign-in of the same account instead:
`brew install lindell/connect-iq-sdk-manager-cli/connect-iq-sdk-manager`, then `connect-iq-sdk-manager agreement
accept` and `connect-iq-sdk-manager login` (the browser opens; sign in as the CI account), then
`base64 -i ~/.Garmin/ConnectIQ/token.json | gh secret set GARMIN_CI_TOKEN -R mauriciabad/sukrara` and
`rm ~/.Garmin/ConnectIQ/token.json`. The token wins over the password; when the job says it expired (Garmin doesn't
say after how long), do it again.

Rotate: a new password at Garmin (account › security), then `gh secret set GARMIN_CI_PASSWORD`. Revoke: `gh secret
delete GARMIN_CI_USERNAME` / `GARMIN_CI_PASSWORD` / `GARMIN_CI_TOKEN`, then delete the Garmin account (Garmin account
› data management). Either way the cached files keep the job working until a device is missing. When Garmin changes
the SDK agreement the download stops with a message: read it (`connect-iq-sdk-manager agreement view`) and put its
hash in `tools/ci/garmin.lock`, with the SDK's new version and sha256 when the SDK moves.

## Screenshot goldens (Android)

The modules with `sukrara.screenshots.goldens` (`:core:graph`, `:widgets`, `:monitor`, `:pen`, and in
`:core:designsystem` / `:feature:sharing` / `:feature:treatments` / `:feature:home` the `*GoldenTest` classes) capture their goldens with
`RoborazziOptions(taskType = Record)` into `build/goldens/<name>.png` on every test run. Git keeps no picture (#11,
#254): `<module>/goldens/<name>.txt` holds the machine that recorded it, a SHA-256 of its pixels and the mean colour
of every 8 × 8 px cell (`GoldenFingerprint` in build-logic). `verifyGoldens` (in `check`) compares: on the recording
machine (CI's `linux-amd64`) pixel by pixel through the hash, elsewhere by the cells (a channel moved ≥ 4 levels).

| Fingerprint, measured on the 309 goldens | CI vs CI (2 runners) | Committed PNGs (recorded over 3 weeks) vs CI | Mac vs CI | 1,133 synthetic small changes (1–2 px move, 10 px erased, glyph swapped, 16 px recoloured) | Size |
|---|---|---|---|---|---|
| Pixel hash (CI's verdict) | 0 differ | 0 differ | 242 differ (±1–2 levels) | 100 % | 64 chars |
| Garmin's (8 px cells, 16 steps) | 0 | 0 | 0 | 63 % | |
| **8 px cells, ≥ 4 levels (other machines)** | 0 | 0 | 0 | 95 % (a 1 px line moving inside its cell: hash only) | 4.7 MB in all, pen's 27 KB each |
| 4 px cells, ≥ 4 levels | 0 | 0 | 0 | 98 % | 11 MB |

- **A golden differs:** the failure lists them and leaves `build/goldens-report/` (`<name>.png` drawn now,
  `<name>-reference.png` as its cells keep it, `<name>-diff.png` with the changed cells in red); on CI that is the
  run's `goldens-report` artifact. Full-size references: the `goldens` artifact of the Goldens run named in the last
  commit of `goldens/` (`git log -1 -- apps/android/<module>/goldens`), kept 90 days.
- **App icons:** the app loads them off the main thread. A test that takes a picture of a page with one gives it
  `LocalInspectionMode provides true`: the icon is there from the first frame, not only when the machine is fast.
- **The moment:** a picture is drawn for a fixed `now`, never today's. Code it draws takes `now` as an argument without a
  default (`= Instant.now()` lets a test forget it, and then one line of the page speaks of another day than the rest).
- **Record on CI** (the usual way): `gh workflow run goldens.yml --ref <branch>` runs `./gradlew recordGoldens`, commits
  the changed `goldens/*.txt` and website copies to the branch, uploads every picture as its `goldens` artifact
  (look at them before merging) and runs Checks again.
- **Record locally:** `./gradlew recordGoldens` (one module: `./gradlew :pen:recordGoldens`; only some, keeping the
  rest: `./gradlew :pen:testDebugUnitTest --tests '*PenShotsTest' :pen:recordGoldens`). A golden this machine draws the
  same as far as the cells see keeps CI's hash; one that changed gets this machine's. Committing that is fine: CI
  compares those by their cells (it says how many) until the Goldens workflow records them on CI and pins the pixels.
- **Look at the pictures:** any test run writes them, `./gradlew :pen:testDebugUnitTest` → `pen/build/goldens/`.
- **The website** shows copies of 12 goldens in `website/src/assets/android` (lossless WebP): recording refreshes the
  copy of a golden whose cells changed (`cwebp`: `brew install webp`). To show another golden, encode its picture
  from `build/goldens` there once (`python3 -I tools/img/webp.py --keep <png>`, then move the `.webp`).
- **A new golden module:** apply `sukrara.screenshots.goldens` and capture into `build/goldens/<name>.png` with the
  Record task type; both workflows pick it up (`recordGoldens` / `check` run in every module that has them).

## Older Android versions

Sukrara installs from Android 13 on (`Sdk.MIN` in `build-logic`, docs/FEATURES.md › *Older Android versions*). A call that is newer needs
a second form: lint fails on it (`NewApi`). What lint doesn't see:
- Java that is newer than the phone in a module without Android (`:core:model`, `:core:alerts`, `:core:protocol`), where a test runs on the
  JDK's own (`LocalDate.ofInstant` is Android 14's; `tools/android/oldest-android.py`, in CI's `android` job);
- behaviour that changed without a new call, as a swipe on an ongoing notification (14);
- SQL that the phone's own SQLite is too old for (3.32 on Android 13: no `RETURNING`, for one; Robolectric brings its own).

Android 16's minor versions: ask `PhoneVersion`. `Build.VERSION.SDK_INT_FULL` is itself a field of Android 16; D8 makes it safe in the
built app, not in a unit test on 13.

Tests of alerts, notifications, monitoring, MiniMed and the car's media session run on both ends: `@Config(sdk = [33, 36])`. A new one of
those does too.

**A receiver registered in code** (`registerReceiver`): with `RECEIVER_NOT_EXPORTED` it hears only the system's own process (uid 1000) and
Sukrara. What another part of Android sends never comes, on 13 as on 16: the unlock (`ACTION_USER_PRESENT`, System UI), a notification
channel turned off from its notification (sent in System UI's name), Bluetooth's bonds and links, NFC. Those need `RECEIVER_EXPORTED`, with
nothing in the filter that another app may send (Android's `core/res/AndroidManifest.xml` lists the `protected-broadcast`s). Bluetooth on and
off, the screen, Do Not Disturb, the ringer and app updates come from the system's process. Robolectric gives every receiver everything, so a
test asks for the flag (`PhoneLockTest`).

## Strings (Android, English + Spain Spanish)

Every user-visible text goes in the owning module's `src/main/res/values/strings.xml` and the same key in
`values-es/strings.xml` (snake_case keys grouped by screen, a `<!-- what it is [CHAR LIMIT=…] -->` comment, `%1$s`
positional arguments, `<plurals>` for counts, `translatable="false"` for brand names and units; the words, in both
languages, are [GLOSSARY.md](../GLOSSARY.md)'s, which the check `words` reads; texts older than it change with #315 and
#319). Compose reads `stringResource`; `StringsParityTest` and the `strings` check fail on a missing key.

A setting shown in a second place (another page, setup, a widget's settings, the other app's pane) gets words for
where it is: its own title, or a group / section header (or a footer) that says what it is there. Android
`SameWordsTest` fails on a row title that is on two kinds of settings page in the same group; the Mac `reused` check
fails on a control label written in two settings / setup files without an `allow.json` `reused_ok` entry. Row icons
tell rows apart: none repeats on a page, a list of one kind of thing has none (`SettingsIndexTest`, the galleries).

How a settings page must be (descriptions, greyed rows, previews, switches, icons, button words) is in
[SETTINGS.md](SETTINGS.md), with the checklist to run before showing one.

## Pictures (docs and website)

Report and docs pictures go in `docs/img/<report or topic>/`, the website's own in `website/src/assets/`, as **WebP**
(synthetic data only, cropped: CLAUDE.md). Take the PNG (emulator, `sukrara-snap`, Roborazzi gallery), then

```sh
brew install webp                          # once: cwebp
python3 -I tools/img/webp.py shot.png …    # → shot.webp, the PNG removed, every reference in the repo pointed at it
```

It encodes **lossless** (screenshots, renders and diagrams stay pixel-exact: text crisp; on the docs pictures −60 %
against PNG), and only a picture still over the budget **near-lossless** (`-near_lossless 60`: each pixel within a few
levels, no blocks or ringing around text); a JPEG photo goes to lossy q85. Measured on 486 pictures: PNG 50.2 MB,
lossless 20.3 MB, near-lossless 18.2 MB, lossy q90 18.5 MB: lossy buys little over lossless and blurs small text.

The `images` check fails on a new or changed picture that isn't WebP where `allow.json` `img_webp` says so, or over
**300 KB** (`IMG_BUDGET` in `tools/check/check.py`) where `img_budget` says so (docs/img, website/src/assets,
assets/brand); both messages give the command. Over the budget even near-lossless: crop it or scale it down (a phone
screenshot at 1080 px wide is plenty). Exceptions are `img_webp_ok` / `img_budget_ok` entries with the reason: the
Connect IQ store's uploads (`docs/img/*/store/ciq`: PNG / JPEG as the store asks), the GIFs of Pebble's store
(`assets/brand/sukrara/pebble`: a whole day on a face), the stores' badges and other projects' logos as their owners give them. The generated pictures (`tools/watchface/build.mjs`, `app-build.mjs`) are
written as lossless WebP by the generators themselves (`tools/watchface/webp.mjs`).

## Debug and test code

Debug commands that replace the sensor or make up data live only in `src/debug` (Android) or `#if DEBUG` / the
`sukrara-snap` and test targets (Mac): a release build cannot contain them (`debug` check, `verify-apk.sh`,
`verify-app.sh`). Test with synthetic data on the emulator, never the owner's devices or real relays.

The Android commands are `DebugFakes`' actions, `adb shell am broadcast -n app.mauri.sukrara/.debug.DebugReceiver -a
app.mauri.sukrara.debug.<NAME> …`: `SYNTHETIC`, `ALERTS`, `PEN_READ`, `PEN_TAGS`, `PEN_JUGGLUCO`, `RELAYS`, `FAULT` (a fault planted in the app's start, for *Sukrara can't open*: `--es at start|later|native|none [--ei times 1]`, every start until `none` without `times`), `UPDATES`, `GARMIN_SIM`, `GARMIN_FAKE` (a made-up Garmin Connect: `--es apps aura,app,field|none|off`), `LIBRELINKUP`, `MINIMED` (the MiniMed source also reads [`tools/minimed-fake`](../tools/minimed-fake/README.md)'s notification, without Medtronic's pin: `--es package app.mauri.sukrara.fake.minimed|off`) and `CARELINK` (the MiniMed source's CareLink channel goes to [`tools/carelink-probe/fake.py`](../tools/carelink-probe/README.md): `--es server http://127.0.0.1:8767|off [--ez webview true]` after `adb reverse tcp:8767 tcp:8767`; `10.0.2.2` works only up to Android 16, Android 17 needs local network access for it; `webview` walks the sign-in's WebView where Chrome has an Auth Tab; `adb shell am start -n app.mauri.sukrara/.debug.DebugCareLinkActivity --es country ES` signs in from no page, the outcome in logcat `SukraraDebug`) and `CARELINK_REPORT` (docs/52 X1: `--es from 2026-12-10 --es to 2026-12-12`, the pump's days, `YYYY-MM-DD`; asks CareLink's report API with the MiniMed source's existing CareLink session, never a sign-in, and logs only each call's HTTP status, content type, sizes and the CSV's section kinds under `Sukrara.CareLinkProbe`; `adb logcat -s Sukrara.CareLinkProbe`), `DEXCOMSHARE` (Dexcom Share goes to [`tools/dexcom-share-fake/fake.py`](../tools/dexcom-share-fake/fake.py): `--es server http://127.0.0.1:8772|off` after `adb reverse tcp:8772 tcp:8772`; any name signs in with any password but `wrong`, a name that begins with `other` is somebody else's glucose, and its `/_fake` switches lock, refuse, empty or stop it), `TANDEM` (Import history's Tandem Source goes to [`tools/tandem-probe/fake.py`](../tools/tandem-probe/fake.py): `--es server http://127.0.0.1:8771|off` after `adb reverse tcp:8771 tcp:8771`; its sign-in page has a *Sign in* button, its pump log synthetic days in the phone's zone), `LIBREVIEW_WEB` (Import history's LibreView page opens the fake's synthetic download step: `--es page http://127.0.0.1:8766/web/|off` after `adb reverse tcp:8766 tcp:8766`) and `HISTORY_BENCH` (times every
read of the stored history under `SukraraBench`; `--ei treatmentsPerDay N --ei days D` first stores made-up treatments;
fill the readings with `SYNTHETIC --ei history 1095`: docs/ARCHITECTURE.md "A history with no time limit") (their
extras: docs/FEATURES.md "Sensor reminders and countdowns", "Insulin pens", "Sukrara Aura"; docs/QA.md "Emulator", Q27), `MEDTRUM --es server
http://127.0.0.1:8768|off` (the Medtrum EasyView pump source signs in to and reads `tools/easyview-fake/fake.py`, synthetic
answers, through `adb reverse`; contracts/sources/medtrum), `PUMP` (the synthetic pump, below), and `AAPS` (AAPS's broadcast, docs/54 I3: its own extras as AAPS puts them, times in
ms as longs, amounts as doubles, percents and batteries as ints, docs/53 §3.2, handed to the receiver's read without
the AAPS-installed check; it logs `AAPS hub: …`), and `OMNIPOD` (docs/54 I4: posts an Omnipod 5-like notification from
the debug build itself on its stand-in channel `omnipod5-fake`, which the Omnipod 5 reader takes as Omnipod 5's; the
words are the build's own stand-in resources under Omnipod 5's resource names, `app/src/debug/res/values*/omnipod5_fake.xml`,
loaded by name like Omnipod 5's: `--es post status|alarm`, `--es mode auto|limited|manual|nopod`, `--es iob 0.85|-`,
`--ez activity true`, `--es alarm occlusion|expired|expired-advisory|low|exit|start|glucose|info|unknown`, `--es title`
/ `--es text` to replace the words, `--es lang en|es`, `--ei id N`, `--ez cancel true` takes post `id` down, `--ez reader true|false` turns the reader on or off (nothing posted); it logs
`OMNIPOD hub: …`; choose Omnipod 5 in Settings › Source › *Choose pump* first), and `CAR` (docs/58, the bench: what a
release build takes for known of Android Auto and the car, kept over a restart of the app: `--ez on true|false` the
*Glucose in the car* switch, `--es way apart|together` whether the card's picture and the car's own screens' go apart,
`--es wheel unchecked|works|stays|nocover` the parked check's answer, `--es shape any|cropped|tall|whole` the form of the card's
picture, `--ez replace true|false` whether a card that holds an old number out of sight is replaced, `--es letter A|off` the parked check's letter; it logs `CAR: …`, what counts and what the car shows). The Mac's:
`sukrara-snap card|windows|shell|pump|flow|showcase|showcase-low <dir>` (`-es` for Spanish; `showcase` = the website's and stores' example day) and `SUKRARA_DEV=1 SUKRARA_FIXTURE=1` (a debug dev run's
QR scanner reads the made-up `SyntheticCamera` feed, never the Mac's camera; its *Stop Following* with *Keep it* writes
the made-up week as a kept history). A debug dev run walks the online sources against servers on this Mac (docs/44
Appendix G finding 17, `DevOnline`): `SUKRARA_DEV_LIBRELINKUP=http://127.0.0.1:8766` sends LibreLinkUp's calls to
`tools/librelinkup-probe/fake.py`, `SUKRARA_DEV_DEXCOMSHARE=http://127.0.0.1:8772` Dexcom Share's to
`tools/dexcom-share-fake/fake.py`, `SUKRARA_DEV_CARELINK=http://127.0.0.1:8767` sends MiniMed's CareLink calls and its sign-in page to
`tools/carelink-probe/fake.py` (any username, password `wrong` refused; knobs in its README), `SUKRARA_DEV_NIGHTSCOUT=1` runs the Nightscout source for a site on this Mac's
loopback (`tools/nightscout-fake/fake.py`: glucose, log and a pump); such a run keeps its accounts in memory, never the login Keychain.
An iPhone debug build does the same with `-fakeServers 127.0.0.1` (LibreLinkUp 8766, Dexcom Share 8772, Juggluco 8780 (`fake.py --port 8780`) as 192.168.1.23, a relay 7447 with
`tools/relay/wearer.py` as the person followed; a Nightscout site is typed, `http://127.0.0.1:8773`; the uploads go to made-up places with `NIGHTSCOUT_URL=http://127.0.0.1:8773` and `TIDEPOOL_URL=http://127.0.0.1:8774`, `tools/tidepool-fake/fake.py`, both in the environment): files and secrets of
its own, *Example data* over every page, and no alert, widget or Live Activity.

**The synthetic pump** (docs/54 A2, [`contracts/pump/synthetic.json`](../contracts/pump/synthetic.json)): nine
made-up days ending now, as a dose-only pump-run 780G-like source (`pump`) or a phone-run loop reporting rates
(`loop`), with any of its 39 states on top (comma-separated; every delivery, automation, mode, bolus, link and part
state). It feeds the pump hub; every card surface draws it on both apps (G7: Android's panel, widgets, notification card and lock-screen widget; every Mac card). Android: `PUMP --es state bolus,set-late [--es kind
loop]` attaches it until `PUMP --ez on false` or the process ends, and every `PUMP` logs the hub's state (`PUMP --ez
dump true` only logs it): `adb logcat -s SukraraDebug`. The hub stores what it sends (`pump.db`): after a restart
`PUMP --ez dump true` shows the same day replayed, until `PUMP --ez on false` detaches it. Mac: `sukrara-snap pump <dir>` writes every state of both
kinds as the hub reads it (`pump.txt`), and `SUKRARA_DEV=1 SUKRARA_FIXTURE=1 SUKRARA_PUMP=pause@loop` feeds a fixture
run (stored in the run's own `pump/`, replayed at its next start).

The `debug-docs` check fails when
docs/FEATURES.md, docs/QA.md or this file name a command or extra the code doesn't have: add the command to the code
first, or fix the docs.

**Relays in debug builds.** A debug build connects to no relay at all (`LaunchPlan`: release builds always use the
public relays) until the `RELAYS` debug command points it somewhere. For sharing tests run the local test relay
(`tools/relay/relay.py`, standard-library Python, in memory, listens on this computer's loopback only) and point every
emulator at it; the emulator reaches the computer's `127.0.0.1` as `10.0.2.2`:

```sh
python3 tools/relay/relay.py --port 7447            # logs every connection, REQ and EVENT
adb -s emulator-5554 shell am broadcast -n app.mauri.sukrara/.debug.DebugReceiver \
    -a app.mauri.sukrara.debug.RELAYS --es urls ws://10.0.2.2:7447
```

The command saves the choice and ends the app process, so every relay connection is made again from it (open the
app). `--es urls off` goes back to no relay; `--es urls public` uses the public relays on purpose (only when a test
needs them). Check with `adb shell cat /proc/net/tcp6` that the app's uid (`dumpsys package app.mauri.sukrara | grep
uid=`) has no socket other than `…0202000A:1D17` (10.0.2.2:7447). The relay's own tests: `python3
tools/relay/test_relay.py` (CI runs them).

**Updates in debug builds.** A debug build of the GitHub version reads the GitHub releases and trusts only the release
key, like a release build, so it never installs anything. To test the updater (#188) on an emulator, serve a local test
release (`tools/updates/serve.py`, standard-library Python, loopback only) with a newer debug build of your own (the
same code with a higher `VERSION`, never committed) and point the app at it; it then trusts the debug key and checks
once at every start (docs/QA.md Q25):

```sh
python3 tools/updates/serve.py new.apk --port 8765
adb -s emulator-5584 shell pm grant app.mauri.sukrara android.permission.ACCESS_LOCAL_NETWORK
adb -s emulator-5584 shell am broadcast -n app.mauri.sukrara/.debug.DebugReceiver \
    -a app.mauri.sukrara.debug.UPDATES --es server http://10.0.2.2:8765/
```

`--es server off` goes back to GitHub; `--es cert <sha256>` trusts another certificate. Android 17 treats 10.0.2.2 as
the local network, hence the grant.

**LibreLinkUp in debug builds.** A debug build signs in to Abbott's LibreLinkUp like a release build. To test the
LibreLinkUp source and the LibreView sign-in on an emulator, run the fake (`tools/librelinkup-probe/fake.py`,
standard-library Python, loopback only, synthetic people and the `SYNTHETIC` curve) and point the app at it; every
region goes there (docs/QA.md Q30):

```sh
python3 tools/librelinkup-probe/fake.py --port 8766
adb -s emulator-5554 reverse tcp:8766 tcp:8766
adb -s emulator-5554 shell am broadcast -n app.mauri.sukrara/.debug.DebugReceiver \
    -a app.mauri.sukrara.debug.LIBRELINKUP --es server http://127.0.0.1:8766
curl 'http://127.0.0.1:8766/_fake?login=terms'      # what it answers: login, calls, people, lag, stopped, sensor…
```

The command saves the choice and ends the app process (open the app); `--es server off` goes back to Abbott's hosts.
`LIBREVIEW_WEB --es page http://127.0.0.1:8766/web/` points Import history's LibreView page at the fake's `/web/`, a
synthetic stand-in for LibreView's download step (its `web` and `webfile` knobs; docs/QA.md Q23); `--es page off` goes
back to www.libreview.com.
The fake also serves LibreView's app API (`/lv/`), so the LibreView upload goes there too (with `adb reverse` on
`127.0.0.1` only: through 10.0.2.2 the upload refuses the plain-http address and only fails): one session per app identity as
LibreView keeps them, `dtid`, `lvother`, `lvexpire` and `lvmerge` to reach every state of *Beside the Libre app*
(docs/QA.md Q30).

## After a crash

Sukrara keeps what stopped it on the phone (`CrashRecord`, docs/ARCHITECTURE.md "Nothing stored ends the process"): the
last 3 crashes with their stack, what failed in the background and was survived, and Android's own reasons for the last
ends. Nothing sends it. It is lost with *Clear storage* and with an uninstall, so **read it before either**.

```sh
D=<serial>                                                  # adb devices; never a phone you weren't asked to read
adb -s $D logcat -d -b crash,main,system > crash-log.txt    # works with any build, no root; hours back at most
adb -s $D shell dumpsys activity exit-info app.mauri.sukrara > exit-info.txt   # why Android says it ended, days back
adb -s $D shell dumpsys dropbox --print data_app_crash > dropbox.txt           # the stacks of the last days' crashes
adb -s $D shell dumpsys dropbox --print data_app_anr >> dropbox.txt
adb -s $D shell df -h /data                                 # a full phone?
adb -s $D shell dumpsys meminfo app.mauri.sukrara
adb -s $D bugreport                                         # all of it in one file (it holds other apps' data too)
# the record itself: root, or a debug build (run-as)
adb -s $D shell su -c 'cat /data/user_de/0/app.mauri.sukrara/files/crash/*.txt'
```

A release build's stack is obfuscated: `retrace` (`$ANDROID_HOME/cmdline-tools/latest/bin/retrace`) with the release's
`Sukrara-<version>-android-mapping.txt.gz`. Without a computer: Settings › System › Developer options › *Bug report*.

On the Mac (#321, `StopFiles`): `crash/` in Sukrara's data folder (`~/Library/Application Support/app.mauri.sukrara/`, the
App Store version's inside its container) has `crashes.json` (the last 3 different crashes, newest first), `stop.json`
(how the last run ended, until the next start) and `news.json` (what the panel says). `swift demangle` reads the
functions. macOS's own full report is in `~/Library/Logs/DiagnosticReports/Sukrara-*.ips`. The helper that starts
Sukrara again logs nothing; `log show --predicate 'category == "restart"'` has the app's side.

**Try the restart** only with a build under another bundle id and name, in a copy of the sources outside any
checkout, never with the installed app (docs/QA.md Q37).

## Garmin (Sukrara Aura)

The watch face is `apps/garmin/aura` (Monkey C, Connect IQ; how the code is laid out and the data seam:
[apps/garmin/aura/README.md](../apps/garmin/aura/README.md); the design: `contracts/watchface/aura/SPEC.md`). It shares
`apps/garmin/shared` (the phone link) and the build with Sukrara's other Garmin apps:
[apps/garmin/README.md](../apps/garmin/README.md). Those are **Sukrara** (`apps/garmin/app`, a watch app with a glance)
and **Sukrara data field** (`apps/garmin/field`), with a placeholder look until the design (docs/47); everything below
works for them with `app` / `field` in place of `aura` (`build.sh app`, `link-test.sh field`, …), except the face's
case loader and pictures. `apps/garmin/tools/fake_phone.py` answers the simulator's fetches with a case of
`contracts/watchface/payload/cases.json`.

**Setup.** `brew install --cask connectiq-sdk-manager`; in the SDK Manager sign in with a Garmin account, install the
newest SDK (9.3.0 when written) and the *Descent Mk3 43mm / Mk3i 43mm* device (`descentmk343mm`): everything lands in
`~/Library/Application Support/Garmin/ConnectIQ/` (`current-sdk.cfg` names the SDK). The compiler needs a JDK 17+
(`brew install openjdk@17`; `build.sh` finds it). `brew install libmtp` for the watch on USB. Screenshots of the
simulator need Screen Recording permission for the terminal app.

**The developer key** signs every build: `~/.connectiq/sukrara-developer-key.der` (4096-bit RSA, PKCS#8 DER; the `.pem`
beside it), outside the repo like the Android release key. Made once with `openssl genrsa -out k.pem 4096 && openssl
pkcs8 -topk8 -inform PEM -outform DER -in k.pem -out k.der -nocrypt`. Keep it (back it up): the watch only updates a
face signed with the same key, and the store app is tied to it. `CIQ_KEY` points `build.sh` elsewhere.

| What | Command |
|---|---|
| Release `.prg` (no debug code) | `apps/garmin/build.sh aura` → `apps/garmin/bin/SukraraAura.prg` (`aura debug`, `aura cases` for the others) |
| Store packages (`.iq`, signed with the store key, verified) and sideload zips | `tools/release/garmin-release.sh <aura\|app\|field> <version>` (public) or `<app> --beta` (the beta app id); `garmin-release.sh sdk` the SukraraFace barrel → `apps/garmin/bin/dist/`; the listings: `apps/garmin/<app>/store`, images `node assets/brand/sukrara/connectiq/render.mjs`; uploading: [docs/20 › the owner's steps](20-publishing.md#connect-iq-store-the-owners-steps) |
| The face's words against `words.json` | `python3 apps/garmin/aura/tools/garmin_test.py words` |
| The phone link's tests (simulator) | `apps/garmin/tools/link-test.sh aura` |
| The face's peak memory against its budget (simulator, its 128 KB) | `python3 apps/garmin/aura/tools/face_memory.py` ([apps/garmin/aura/README.md › Memory](../apps/garmin/aura/README.md#memory)) |
| Two looks of the face in each watch's graphics memory (simulator, every watch) | `python3 apps/garmin/aura/tools/face_pool.py` |
| The face on data it doesn't expect (simulator) | `python3 apps/garmin/aura/tools/face_odd.py` |
| Numbers and pictures of every case (simulator) | `uv run --with pillow --with pyobjc-framework-Quartz apps/garmin/aura/tools/garmin_test.py run <dir> [<core refs>]` |
| References without the dial, halo, sweep | `node apps/garmin/aura/tools/core_refs.mjs <dir>` (Chrome, like `tools/watchface/build.mjs`) |
| Fonts and icons | `uv run apps/garmin/aura/tools/fonts.py` (`--check`) |
| One screenshot of the simulator | `uv run apps/garmin/tools/simshot.py out.png` |
| Onto the owner's watch | `tools/install.sh watch` (every app; then the owner picks the face, adds the glance and the field) |

**Simulator.** `"$SDK/bin/connectiq"` opens it, `"$SDK/bin/monkeydo" <prg> descentmk343mm` runs a build in it (the
simulator must be running). It is one app for every session: don't quit one you didn't start; agents take turns.
The debug case loader (`build.sh aura cases`, `aura/manifest-cases.xml` with its own app id) shows a calibration frame, then
every case of `cases.json` for 6 s each at the reference's clock, printing each case's layout; `garmin_test.py run`
reads the prints (numbers against `expect.json`: positions ±0.5 px, angles ±0.1°, opacities ±0.01, strings and
colours exact) and screenshots each case (`simshot.py`: `screencapture` of the simulator's window, cropped where the
calibration marks are) to diff with each case's reference, drawn from `aura.js` in the same run (`<dir>/ref`, headless
Chrome) (`compare -fuzz 15%` equivalent; diff images in `<dir>/diff`
and, against the dial-less references, `<dir>/diff-core`). The loader is debug only: `source-cases/` (every symbol
`(:debug)`) is built by `cases.jungle` alone; the `debug` check fails if the face's `source/` names it or
`monkey.jungle` builds it, and `verify_prg.sh` refuses a `.prg` that carries it.
The loader is a *watch-app* (its frames from a 1 s timer): the face and the layout dump together don't fit a face's
128 KB, the face alone does (its memory is in the run's "cost" lines). It also shows always-on variants of the
brightest states (`aod-*`, `tools/cases.py`), measured against Garmin's 10 % luminance rule. `AURA_CASES=id,id…`
runs only those cases, and leaves out the battery label against every row (4 to 15 min) unless `AURA_COMBOS=1`, as on CI; `CIQ_DEVICE=<product>` another watch of the manifest (their pictures are the
Descent's: same screen, same references). monkeydo sometimes loses the simulator mid-run (it exits 0 while the app goes on; a new
monkeydo can't reach that simulator): the run then quits the simulator and goes on with the cases left.
A filled anti-aliased circle under 1 px drawn into a `BufferedBitmap` crashes the simulated firmware (the blue
triangle): the dial draws such dots as single pixels.

**Which watches** (SPEC.md §1): the round 390 × 390 AMOLED products with `enhancedGraphicSupport` in their
`compiler.json`; the face needs `Dc.setFill` / `setStroke` and PNG-packed atlases (monkeyc warns "Packing format 'png'
is not supported" on the others, and they crash at the first `setFill`), and a graphics pool of 3 MB or more
(`graphicsResourcePoolSize` in its `simulator.json`; the font atlases go there: the Forerunner 170 / 170 Music's 2 MB
runs out at the first draw). `build.sh aura export` builds every product,
`CIQ_DEVICE=<product> build.sh aura` one; the SDK Manager installs a watch's device files.

**On the watch.** `tools/install.sh watch` builds every app's release, verifies each and copies them over MTP to
`GARMIN/Apps/SUKAURA.PRG`, `SUKRARA.PRG` (the app), `SUKFIELD.PRG` (the field) (`apps/garmin/tools/sideload.py`, libmtp with the storage set: `mtp-sendfile` fails on this watch; only those files are written; an older copy of each is
replaced; close Garmin Express / OpenMTP first). The watch installs it when unplugged; select it on the watch (hold
MENU › Watch face). A sideloaded face has no settings page in the Connect IQ phone app (that needs the store package):
use the watch's Customize menu.

**CI**: [Garmin face on CI](#garmin-face-on-ci) (the SDK, a CI account's device files, a key made for the run).
`fonts.py --check`, `gen.py --check` (settings) and `garmin_test.py words` need only Python; `garmin_test.py run`
runs there under Xvfb (`xvfb-run`, Pillow 9+, ImageMagick's `import` for the screen, Google Chrome for the references).

**Reference pictures** (#254): the Garmin tests draw their references from `tools/watchface` on every run, into their
output folder (`apps/garmin/tools/refs.py`: headless Chrome, `CHROME` = its binary); none is committed. The watch app's
and the data field's `expect.json` keep each case's input, budget and a fingerprint of its reference (mean colour per
8 × 8 px cell): a new fingerprint is a NOTE, *the design changed*, never a failure (the budget is checked against the
picture drawn now). `docs/img/app/ref` and `docs/img/aura/ref` hold only what the SPECs show (`app-build.mjs`,
`build.mjs`); every picture on demand, into a folder outside the repo: `node tools/watchface/app-build.mjs --all <dir>`
(or `--sheets <dir>`), `node tools/watchface/build.mjs --refs <dir>`.

**Platform decisions** (research with sources in the round's notes; the Garmin facts in
[docs/evidence/42-watch-faces/garmin.md](evidence/42-watch-faces/garmin.md)):
- *Fonts*: Atkinson Hyperlegible Next rendered by FreeType (unhinted, like the reference's browser) into one atlas per
  size of SPEC §2 (white glyphs, 8-bit alpha PNG bitmaps, `packingFormat="png"`), every glyph drawn by the face with
  `Dc.drawBitmap2` (`:bitmapX…`, `:tintColor`) at its pen position. Not Connect IQ font resources: `antialias="true"`
  is the only anti-aliasing they offer and it keeps about 8 grey levels on the edges (measured on the simulator's time),
  where a tinted PNG keeps all 256 ([Resources › Fonts](https://developer.garmin.com/connect-iq/core-topics/resources/)).
  Bitmaps load into the graphics pool (3 MB on this watch), not the 128 KB heap
  ([Graphics](https://developer.garmin.com/connect-iq/core-topics/graphics/)). The always-on time is a stroked
  variant (FreeType's stroker), not drawn twice; the halo has grown variants of the time and value (`t*h`, `v*h`), which
  are Connect IQ fonts: black over a dim dial, an eighth of an atlas's graphics memory (#365). A font takes its edges from
  the picture's brightness, in 4 levels, and ignores its transparency: grey on black for the halo; the small straight
  texts' pictures are white with alpha, so their edges have no levels at all (simulator, 2026-12-24).
- *Dials and alpha*: API 4's ARGB colours (`Graphics.createColor`, `setFill` / `setStroke`) and anti-aliasing work on
  this AMOLED (`alphaBlendingSupport` in the device's `compiler.json`), but Connect IQ has no gradients and blending is
  per primitive. So the dial is painted once into a 390 × 390 `BufferedBitmap` (graphics pool) and copied on every
  frame; it is painted again only when its inputs change (a new reading, the mode, a setting). In that cache each
  mark is drawn opaque in its colour pre-multiplied by its opacity over black (the cache holds only the dial and no two
  marks overlap), and each gradient becomes one opacity per mark: a contour ring the fade at its radius, a wave at its
  depth, a laser per 10 px piece, the glow 3 px rings (SPEC §13). The halo is drawn in black over the copy (the grown
  glyphs, the arrow's polygons grown 6.5 px, boxes and arc bands for the small texts), then the sweep (ARGB arcs: 6° ×
  10 px pieces of the tail, the leading line through the radial ramp), then the content.
- *Motion*: watch faces may run a `Timer` only in high power, the ~10 s after a wrist raise
  ([Watch faces](https://developer.garmin.com/connect-iq/user-experience-guidelines/watch-faces/)): the glide on a new
  reading runs at 25 fps for 0.9 s then; a reading in low power is drawn in place. `Timer.start` in low power crashes
  the face ([Timer](https://developer.garmin.com/connect-iq/api-docs/Toybox/Timer/Timer.html); the watch puts its
  default face back), and `onShow` can come in low power (back from a notification), so only `onExitSleep` opens the
  glide, with the display mode high power, and a refused timer draws the reading in place (#223). The sweep steps at
  the face's 1 Hz (a smooth sweep would redraw the screen 10–25 times a second for the whole wrist raise). Connect IQ
  exposes no reduced-motion setting (`DeviceSettings` has none), so the glide can't follow one.
- *Always-on luminance*: Garmin's rule since the Venu 2 is under 10 % of the screen's luminance
  ([AMOLED FAQ](https://developer.garmin.com/connect-iq/connect-iq-faq/how-do-i-make-a-watch-face-for-amoled-products/));
  `garmin_test.py run` measures every always-on screenshot (the `aod-*` variants `cases.py` adds: very low, LO, a
  filled pill…) and fails at 10 %.
- *Text along the arcs*: `drawRadialText` takes only system vector fonts, so each glyph of the arc fonts is a
  sub-rectangle of its atlas drawn with `Dc.drawBitmap2` (API 4.2.1: `:bitmapX…`, `:tintColor`, `:transform`) at its
  angle; tinting needs `packingFormat="png"` ([Dc](https://developer.garmin.com/connect-iq/api-docs/Toybox/Graphics/Dc.html),
  [tint exception](https://forums.garmin.com/developer/connect-iq/f/discussion/359101/how-to-resolve-exception-source-must-not-use-a-color-palette)).
  The icons are drawn the same way, tinted and rotated, from a sheet per size.
- *Settings*: properties + `settings.xml` (generated from the schema) for the Connect IQ app, and `getSettingsView()`
  (Menu2) on the watch, which sideloaded faces need
  ([Properties](https://developer.garmin.com/connect-iq/core-topics/properties-and-app-settings/),
  [sideloaded settings](https://forums.garmin.com/developer/connect-iq/f/discussion/429848/solved-settings-connect-iq-app-for-sideloaded-app---is-this-possible)).
- *Touch and hold*: `WatchFaceDelegate.onPress` (4.2.0, the Descent Mk3 has hold but no tap on faces); it returns false
  unless Private is on, so the watch's own hold still works
  ([WatchFaceDelegate](https://developer.garmin.com/connect-iq/api-docs/Toybox/WatchUi/WatchFaceDelegate.html)).
- *Always-on*: `System.getDisplayMode()` / `onDisplayModeChanged` (5.0) with `onEnterSleep` as the fallback; the whole
  face shifts ±2 px a minute ([System](https://developer.garmin.com/connect-iq/api-docs/Toybox/System.html)). The
  watch calls `onDisplayModeChanged` in the background process too, where only `(:background)` code is loaded: the app
  acts on it (and on `onSettingsChanged`) only in the face's process, else "Illegal Access (Out of Bounds)" (#223).
- *Night*: the sleep window from `UserProfile.getProfile().sleepTime / wakeTime`, wrapping past midnight
  ([Profile](https://developer.garmin.com/connect-iq/api-docs/Toybox/UserProfile/Profile.html)).
- *Battery*: `Stats.batteryInDays` (3.3.0), percent / 10 when it reads 0
  ([Stats](https://developer.garmin.com/connect-iq/api-docs/Toybox/System/Stats.html)).
- *Fields*: weather `Weather.getCurrentConditions()` (°F with the watch's statute units), sunset `Weather.getSunset`
  at the weather's place, heart rate `Activity.Info` then `ActivityMonitor.getHeartRateHistory`, Body Battery
  `SensorHistory.getBodyBatteryHistory`, altitude `Activity.Info.altitude`, steps / floors `ActivityMonitor.Info`,
  notifications `DeviceSettings.notificationCount`; unknown → `--`.
- *Second time zone*: the watch's own alternate zones aren't open to Connect IQ, so a city list (the setting) and
  `Gregorian.localMoment(location, now)` (3.3.0), which applies the place's zone and daylight saving
  ([Gregorian](https://developer.garmin.com/connect-iq/api-docs/Toybox/Time/Gregorian.html),
  [forum](https://forums.garmin.com/developer/connect-iq/f/discussion/260362/how-can-i-get-the-user-s-configured-alternate-timezone-s-from-the-sdk)).
- *Screenshots*: the SDK has no command for them; `screencapture -l` of the window, as
  [garmin-simulator-crossplatform-mcp](https://github.com/wroblisko/garmin-simulator-crossplatform-mcp) does.

## Pebble

The apps are in [`apps/pebble`](../apps/pebble/README.md) (what is where, the generator, the tests: its README).

- **The tests need no Pebble**: `apps/pebble/test/run.sh` (a C compiler, Node).
- **The SDK**: `uv tool install --python 3.13 pebble-tool==5.5.1`, then `pebble sdk install 4.44` (about 700 MB in
  `~/Library/Application Support/Pebble SDK`; installing it accepts Pebble's terms and developer licence). No account, no
  `pebble login`. To remove it: `uv tool uninstall pebble-tool`, then that folder and `/var/tmp/pebble-sdk`.
- **Build**: `apps/pebble/build.sh app | hills | tilt | plugin [--test]` → `apps/pebble/dist/*.pbw`, for all seven watches, checked.
- **In the emulator**: `apps/pebble/tools/emulator.sh app | hills | tilt <watch> <folder>` installs it, sends the contract's cases and
  takes the pictures. Always through `tools/qemu-quiet.sh`: by itself Pebble's emulator plays sounds on the Mac and opens its
  ports to the network. Its pictures are the same at every start, so they can be compared exactly.
- **On CI**: the job `pebble` runs the tests, then the four builds with the SDK from the cache
  (`.github/actions/pebble`), and keeps the files for 90 days.

### A test build

For somebody who tries the apps before the store has them. `python3 tools/release/pebble_test.py` (`--dry-run` first) takes the commit that is
checked out, pushes the tag `pebble-test-<n>`, and `pebble-test.yml` does the rest in about 5 minutes: the rules' tests, the four files under **ids of
their own** (so the store's apps never take their place, nor they the store's), their version ending in the number, GitHub's word for where they come
from, and a GitHub **pre-release** with their SHA-256, how to install them with the Pebble app or Gravel, and how to get the next one.
Send its link, together with a test build of Sukrara for Android: the published one has no Pebble page until the listings exist (`PebbleOffer`).

- It makes the commit public, and the number is used up: GitHub keeps a release's tag for good.
- Other apps' updates don't notice it: Android's updater reads only `v…` tags, and a pre-release is never GitHub's Latest.
- The person needs no account. They get no message about a new one: send the link again, or they keep the one of every test build that the text has.

## Windows VM

A Windows 11 VM on the Mac for testing Windows apps (first used for Sugar Sense's tray app,
[docs/46](46-sugar-sense.md)) and, later, building one. Set up on 2026-11-21 (Apple silicon, 10 cores, 16 GB).

**Why UTM.** [UTM](https://docs.getutm.app/guides/windows/) 5 (QEMU on Apple's Hypervisor.framework): free, open
source, no account, a Homebrew cask, scriptable (`utmctl`, and AppleScript with screen capture and keyboard / mouse
input). VMware Fusion, free for any use since November 2024, was the first choice: Broadcom's portal holds a new
account's download at "Screening Required" (export-compliance screening; with the profile completed the button stayed
disabled and the terms box couldn't be ticked), and Homebrew removed its cask. Once screening clears it's My Downloads ›
Free Software Downloads › VMware Fusion
([KB 315638](https://knowledge.broadcom.com/external/article/315638/download-and-install-vmware-fusion.html)).
Parallels Desktop is the paid step up if UTM is too slow for daily work: the only hypervisor Microsoft names for
Windows 11 Arm on Apple silicon
([Microsoft](https://support.microsoft.com/en-us/windows/options-for-using-windows-11-with-mac-computers-with-apple-m1-m2-and-m3-chips-cd15fd62-9b34-4b78-b0bc-121baa3c568c)),
with DirectX 11 graphics, clipboard and drag and drop, and Coherence; the CPU is as fast (the same Hypervisor.framework,
the same Prism emulation for x64 apps).

| | |
|---|---|
| UTM | 5.0.9 (`brew install --cask utm`); CLI `/Applications/UTM.app/Contents/MacOS/utmctl` |
| VM | `sukrara-win11`: QEMU, Apple Hypervisor, machine `virt`, 4 vCPU, 6 GB RAM (+ balloon); lives in `~/Library/Containers/com.utmapp.UTM/Data/Documents/sukrara-win11.utm` (a terminal needs Full Disk Access to list it) |
| Firmware | UEFI, TPM 2.0 (UTM's software TPM), Secure Boot on: Windows 11 installed without bypasses |
| Disk | NVMe, 80 GB thin qcow2 (~20.5 GB used): it grows into the Mac's free space, 80 GB is only the ceiling |
| Network, display | virtio-net, Shared (NAT): `utmctl ip-address sukrara-win11` prints the guest's address; virtio-ramfb at 1440×900, no 3D |
| Windows | 11 Pro ARM64 26H2 (build 26300), en-US, computer name `SUKRARA-WIN11`; ISO from [Microsoft](https://www.microsoft.com/en-us/software-download/windows11arm64) (SHA-256 checked, deleted after the install) |
| Guest tools | UTM Guest Tools: VirtIO drivers, SPICE agent, `spice-webdavd` (the shared folder), QEMU guest agent (`utmctl exec / file / ip-address`) |
| Extras | OpenSSH Server (key login, PowerShell as the shell), Developer Mode on, never sleeps or blanks, hibernation off |

**Account.** Local administrator `dev`, no Microsoft account, automatic logon (so automation finds a desktop). The
password is in the login Keychain, item `sukrara-win11 VM (Windows local account dev)`
(`security find-generic-password -s "sukrara-win11 VM (Windows local account dev)" -w`), and in no file. Since 26H2
Windows setup offers no local account (`bypassnro` and `ms-cxh:localonly` are gone); Microsoft's supported way is an
answer file, `autounattend.xml` with `LocalAccounts` and `HideOnlineAccountScreens`, used here. The Store and winget's
`msstore` source work without a Microsoft account; only rating an app asks for one. Not activated (installed with
Microsoft's generic Pro key, which never activates): a watermark and no personalisation, everything else works; a
Windows 11 Pro licence activates the Arm edition.

**How it was installed** (unattended, about 20 min): a setup CD built with `hdiutil makehybrid -iso -joliet` holding
`autounattend.xml` (the password filled in from the Keychain at build time; it wipes disk 0, installs Pro, hides the
EULA / online-account / Wi-Fi screens, creates `dev` with auto-logon), `firstlogon.ps1` (Developer Mode, power
settings, deletes Windows' copies of the answer file in `C:\Windows\Panther`, installs the guest tools silently, then
OpenSSH Server with the Mac's public key in `administrators_authorized_keys` and a firewall rule), the guest tools and
the Mac's SSH public key; the VM made by AppleScript (two CD drives, the 80 GB disk, WebDAV sharing), started, and a few
keystrokes for "press any key". Afterwards the CDs became one empty removable drive and the ISOs were deleted. The
answer-file template, the scripts and the helpers below aren't in the repo yet (they're with the docs/46 notes on the
owner's Mac, `~/Documents/sugar-sense-241/findings/windows-vm-files/`): they move to `tools/windows/` with the first
Windows work.

**Daily use.**
- Start: `open -a UTM && /Applications/UTM.app/Contents/MacOS/utmctl start sukrara-win11`; Windows logs in by itself in
  about a minute.
- Stop cleanly: `utmctl stop --request sukrara-win11`, or `Stop-Computer -Force` over SSH. A plain `utmctl stop` is a
  **power-off** (its default is `--force`). Stop it whenever Android emulators need the RAM: it holds 6 GB while
  running.
- Shell: `ssh -i ~/.ssh/sukrara-win11_ed25519 dev@<guest address>` (key only, PowerShell; the host key is in
  `~/.ssh/known_hosts`); files with `scp -i …` (paths relative to `C:\Users\dev`). Without network or SSH:
  `utmctl exec sukrara-win11 --cmd powershell.exe -NoProfile -Command "…"` (the guest agent, as SYSTEM, ~2 s, outside
  the desktop session).
- Shared folder: Mac `~/WindowsShare` ↔ guest `Z:` (SPICE WebDAV from `spice-webdavd` at `http://localhost:9843/` in
  the guest, mapped at every logon by `map-mac-share.cmd` in the Startup folder), while the VM runs from UTM. Slow for
  large trees: build on `C:\` and copy results out (or `scp`). VirtFS would be faster (WinFsp + VirtIO-FS; not set
  up).
- Snapshots: `utmctl snapshot` works for QEMU VMs; none taken (disk space).

**Developing for Windows there.** Everything below runs natively on Windows 11 Arm64, and the Arm64 tools build x64
and arm64; x64 builds run in the VM under Prism, drivers don't
([Windows on Arm](https://learn.microsoft.com/en-us/windows/arm/overview),
[Visual Studio on Arm](https://learn.microsoft.com/en-us/visualstudio/install/visual-studio-on-arm-devices)).

| Stack | Needs | Notes |
|---|---|---|
| WinUI 3 / Windows App SDK 2.x (C#) | .NET 10 SDK + the [winapp CLI](https://learn.microsoft.com/en-us/windows/apps/dev-tools/winapp-cli/) (`winapp new / run / pack`), or Visual Studio 2026 with "WinUI application development" | Microsoft's [quick start](https://learn.microsoft.com/en-us/windows/apps/get-started/start-here) offers the CLI path "for agentic coding" |
| .NET 10 (WinForms, WPF, console) | .NET 10 SDK (`-r win-x64`, `-r win-arm64`) | self-contained output ≈ 200 MB (Sugar Sense's: 209 MB), framework-dependent a few MB |
| C++ / Win32 | Visual Studio 2026 "Desktop development with C++" | the Arm64-hosted MSVC targets arm64 / x64 / x86 |
| MSIX | `winapp pack`, or the Windows SDK's MakeAppx / SignTool | one `.msix` per architecture ([single-project MSIX](https://learn.microsoft.com/en-us/windows/apps/windows-app-sdk/single-project-msix)); a bundle is a separate step (`winapp pack` since [0.3.2](https://devblogs.microsoft.com/ifdef-windows/windows-app-development-cli-v0-3-2-bundling-support-smarter-initialization-and-more/), or MakeAppx) |
| Microsoft Store | a Partner Center account, [free for individuals](https://blogs.windows.com/windowsdeveloper/2025/09/10/free-developer-registration-for-individual-developers-on-microsoft-store/) | the Store re-signs (no code-signing certificate for Store builds) and serves Arm64 to Arm PCs when the package has it |
| CI | GitHub's `windows-11-arm` and `windows-latest` (x64) runners | the VM stays for UI work and debugging |

Installed later, not now (disk): start with the .NET 10 SDK, the winapp CLI and Git (about 2–3 GB); Visual Studio only
for the XAML designer or the debugger.

| What | Command | Disk (approx.) |
|---|---|---|
| .NET 10 SDK (arm64) | `winget install --id Microsoft.DotNet.SDK.10 -e` | ~0.8 GB |
| winapp CLI | `winget install --id Microsoft.WinAppCli -e` | ~50 MB, plus the SDK packages it restores per project (~1–2 GB) |
| Git for Windows | `winget install --id Git.Git -e` | ~0.4 GB |
| VS Code (Arm64) | `winget install --id Microsoft.VisualStudioCode -e` | ~0.4 GB |
| Visual Studio 2026 Community + WinUI workload | `winget configure -f https://aka.ms/winui-config` | Microsoft: 20–50 GB typical ([requirements](https://learn.microsoft.com/en-us/visualstudio/releases/2026/vs-system-requirements)); WinUI alone roughly 10–20 GB |
| Claude Code (native Arm64) | `winget install Anthropic.ClaudeCode` | ~0.2 GB |

**The Windows app** (`apps/windows`, [ARCHITECTURE](ARCHITECTURE.md#windows-appswindows)) needs only Git, the .NET 10 SDK
and Python 3 (for `tools/check/run.sh`); no Visual Studio. On a PC without admin rights: Microsoft's
[install script](https://learn.microsoft.com/en-us/dotnet/core/tools/dotnet-install-script) puts the SDK in a folder
(`dotnet-install.ps1 -Channel 10.0 -InstallDir $HOME\.dotnet`), and winget installs Python for one person
(`winget install --id Python.Python.3.14 -e --scope user`; it has no `python3` command, which the scripts call: copy
`python.exe` to `python3.exe` beside it). The clone is LF on Windows too (`.gitattributes`).

```sh
tools/windows/test.sh          # builds, and runs every test, the suites at once; one that hangs is named
cd apps/windows
SUKRARA_DEV=1 SUKRARA_FIXTURE=1 artifacts/bin/Sukrara/debug/Sukrara.exe   # the tray app with made-up readings, offline
```

**Over the real logic** (docs/67), its sources read from servers on this PC only: `SUKRARA_LOGIC` = the folder that has a test build's `logic` in it
(GitHub's `logic-windows-x64`), and `SUKRARA_DEV=1` with a `SUKRARA_DEV_HOME` of its own, without `SUKRARA_FIXTURE` (`DevOnline`). Each source
asks the made-up server that is named for it, or nobody: `SUKRARA_DEV_RELAY=ws://127.0.0.1:7447` (`tools/relay/relay.py`), and with http
`SUKRARA_DEV_LIBRELINKUP` (`tools/librelinkup-probe/fake.py`), `_EASYVIEW` (`tools/easyview-fake`), `_CARELINK` (`tools/carelink-probe/fake.py`),
`_NIGHTSCOUT`, `_DEXCOM` (`tools/dexcom-share-fake`) and `_JUGGLUCO=192.168.1.23=http://127.0.0.1:8769`, a phone of a made-up home network
(`tools/juggluco-fake`). An address of another machine is not used, and a release build of the logic is refused.
Its alerts are only written to the terminal (`DevAlerts`): no sound, no notification, no notice left with Windows. `SUKRARA_DEV_ALERTS=1` lets them
out, to try Windows' own; end such a run with *Quit*, or its *Sukrara may have stopped* still comes.

**Driving the VM from Claude Code** (what the docs/46 study used):

| Need | How | Worked |
|---|---|---|
| Commands, files | SSH + PowerShell (key login) | very well: the main channel |
| Commands without network / SSH | `utmctl exec` (guest agent, as SYSTEM) | well; slow, not in the desktop session |
| Screenshots | AppleScript `tell application "UTM" to capture screen (virtual machine id …) to POSIX file "….png"` (`cap.sh`) | very well: full-resolution PNG in ~0.3 s, no host window or focus needed |
| Clicks and keys | AppleScript `input mouse click … at {x, y}` (`with mouse button right`), `input keystroke … text "…" with modifiers {…}`, `input scan code … codes {…}` (`in.sh`); coordinates are the screenshot's pixels | well; no hover or wheel (submenus by click, PageDown by scan code) |
| Drag, hover, exact cursor | a PowerShell `SetCursorPos` / `mouse_event` script run in the desktop session (`drag.ps1`) | well |
| Anything in the logged-in desktop (UI Automation, launching apps, the resolution) | a scheduled task `uirun` (interactive, as `dev`) that runs `C:\Users\dev\auto\job.ps1`; `ui.ps.sh` copies a script over, runs the task, waits and prints the output | well: SSH sessions are session 0 and can't see the desktop |
| Reading the UI | a .NET `System.Windows.Automation` tree dump (`uia-lib.ps1`, `dump-app.ps1`) | good for standard controls, poor for hand-painted UI and WebView2 (nameless panes); it takes focus, which closes flyouts |

Not set up, and what would make it easier:
- **Claude Code inside the VM** (`winget install Anthropic.ClaudeCode`, its own sign-in there,
  [overview](https://code.claude.com/docs/en/overview)): it works on the files where they build, with no SSH round
  trips; the Mac session keeps screenshots and the overall view.
- **[Windows-MCP](https://github.com/CursorTouch/Windows-MCP)** (MIT, Python 3.12+, `uvx windows-mcp serve`): UI-tree,
  click, type, scroll, screenshot and shell tools in the user session; served over HTTP (`--transport streamable-http
  --host 0.0.0.0`) the Mac's Claude Code can add it as a remote MCP server at `http://<guest address>:<port>`, replacing
  `uirun` and `in.sh`. Its app tool needs Windows' display language in English.
- **UI tests for a Sukrara Windows app**: [FlaUI](https://github.com/FlaUI/FlaUI) (.NET, MIT) in xUnit / NUnit, or
  [FlaUI.WebDriver](https://github.com/FlaUI/FlaUI.WebDriver). WinAppDriver is unmaintained (last release 2020) and
  Appium's Windows driver was [archived](https://github.com/appium/appium-windows-driver) on 2026-11-07. Real UI
  Automation names (`AutomationProperties`) make these tools, Narrator and agents work; Sugar Sense's hand-painted panel
  is the counter-example. A `--render` mode like theirs (every state × language × theme to PNG) lets agents check the
  UI without driving it; the winapp CLI also has `winapp ui` and Windows Sandbox runs
  ([announcement](https://blogs.windows.com/windowsdeveloper/2026/01/22/announcing-winapp-the-windows-app-development-cli/)).
- `utmctl` covers start / stop / exec / file / ip-address / snapshot but not screenshots or input: those stay on
  AppleScript ([UTM scripting](https://docs.getutm.app/scripting/scripting/)).

**State (2026-11-21).** The VM is shut down, with Sugar Sense 1.2.1 installed and signed in to the owner's account
(signing out is local; reconnecting is one click). In the guest: the `uirun` task, `C:\Users\dev\auto\` (the job
runner, `uia-lib.ps1`), `map-mac-share.cmd`. On the Mac: the SSH key `~/.ssh/sukrara-win11_ed25519` (+ `.pub`), the
Keychain item, `~/WindowsShare` (empty), UTM. Nothing from VMware or Broadcom is installed.

## Reading another app's texts (its APK's strings)

To match another app's notifications or screens (MiniMed Mobile's alerts, #288; Omnipod 5, #292), read the texts the
app itself ships instead of guessing them from user guides, which word things differently (Spanish especially), or
waiting for live captures. The owner downloads the app's full bundle (`.xapk` / `.apkm` with every language split;
a plain `.apk` may be English only) from APKMirror, APKPure or apkfab; copies of the ones read so far, with the
extraction script, are kept outside the repo in `~/sukrara-backups/apks/`.

- Treat the bundle as untrusted data: copy it into a new empty folder, unzip it, and read only its string tables
  with `aapt2 dump strings` / `aapt2 dump resources` (Android SDK build-tools) on the base and each
  `config.<lang>.apk`. Never install, run or decompile it.
- Only the short strings a reader needs go into the repo, as contract cases marked with their source ("from
  MiniMed Mobile 3.3.0's resources"); never the APK or a dump. The app's own words are read at run time from the
  installed app where possible (by resource name), so every language it carries works.
- Pair it with a diagnostics line for what the reader doesn't recognise (digits masked), so the next real
  notification confirms or corrects the mapping.

## Orchestration that worked

One worktree per agent from the integration branch (`next`), a shared interface committed before dispatch,
protocol notes committed early, scaffolds (`NNa`) merged before the wave that builds on them, phone ownership handed
over explicitly between sessions.

GitHub rulesets: `main` and `next` can't be force-pushed or deleted, and release tags `v*` can't be moved or deleted
(nobody bypasses, the owner included). A push `next` refuses as non-fast-forward: fetch, rebase onto `origin/next`,
push again.

### Cleanup

`tools/cleanup.sh [--dry-run] [--fetch] [--idle MINUTES]` removes every worktree and local branch whose commits are
all on origin/next or origin/main (the same commit or a rebased copy). It keeps main, next, the current worktree,
locked worktrees, any with changes or untracked files, and any used in the last 4 hours (an agent waiting on CI).
A squash-merged branch stays and is listed: delete it by hand once checked. Whoever creates a leftover removes it
(CLAUDE.md): an agent cleans up its own emulators, processes and temp files; the session that started it removes
its worktree and branch once the work is on `next`, with this script or `git worktree remove`.
