# 63 — Shared code: iPhone, Apple Watch, Mac, Android, Windows and Garmin without drifting apart

*2026-12-24 · investigation with a spike · Xcode 27.3, Swift 6.4.4, Kotlin 2.4.21, JDK 21 · branch `ios-spike` (local, two
commits on top of `next` 670673308; `next` has moved on since: rebase before use)*

Marks: **[ran]** run here · **[doc]** the maker's documentation · **[rep]** one person's or project's report · **[?]** assumed.
Every number of the JVM parts is a **Mac number**: no Windows machine was available.

> **Superseded on two points, 24 December, later the same day**: the iPhone's logic is Android's Kotlin ([59](59-ios-plan.md#whose-logic)), and so is that of Windows. This report argued from
> other people's numbers for Kotlin; they were measured since. What it says about the Swift packages, the card, the folders and where drift comes from still holds.

> **In Sukrara, 2026-12-25**: built as sections 1, 5 and 7 recommend, and not as the note above says: the iPhone app links the Mac's four packages where they
> are, in `apps/macos` (they weren't moved to `packages/swift`; the Mac's `Package.swift` names iOS now), and compiles 12 single files of
> `SukraraApp` through links in `apps/ios/App/Mac` instead of a common `SukraraRuntime`. Both can still be done; `tools/check/parity.json` `shared` lists what
> is common to both. Section 6's contract for the code around the engine is the alert timelines, which the iPhone plays through its whole alert path, also with
> the app ended after every moment. Windows runs Android's Kotlin beside its own windows ([67](https://github.com/mauriciabad/sukrara/tree/windows-app)).

## The answer

1. **Apple stays Swift.** `SukraraCore`, `Graph`, `Alerts` and `Share` build for iPhone and Apple Watch after small edits, and 733
   of their 735 tests pass unchanged on an iOS simulator **[ran]**. The iPhone starts with 44,000 tested lines.
2. **Kotlin should not replace that Swift.** It would swap working code for a Beta bridge, slower builds, and a
   garbage-collected runtime inside extensions that get about 24–30 MB.
3. **Two engines never disagreed on a case a fixture had, as far as I found.** The differences came from the code *around* the
   engines (what feeds them after a restart, a clock change, a new source), from texts, and from rules before they had a fixture.
4. **So the main work is not a shared core, it is one shared runtime per language family, and contracts for it**: a Swift
   `SukraraRuntime` that Mac and iPhone both use, tested by the same timelines Android's runtime already runs.
5. **Windows: keep the C# card, don't write a third runtime.** Recommended: C# / WinUI windows and card, with Android's Kotlin as
   a small process for everything not started (protocol, sharing, sources, stores) and the alert engine beside it. The engine
   runs unchanged on a plain JVM: 308 scenarios, 0 failures, 71 MB **[ran]**. One probe comes first (section 4).
6. **Rust, Swift on Android and a C core: no.** Each means writing the safety-relevant part again.
7. **#182 (Kotlin Multiplatform): close as "no" for Apple.** Its useful half is reusing the Kotlin on a JVM, for Windows.
8. **Before many agents start: move the four packages to `packages/swift`.** The Mac's package can't run its tests on iOS.

## 1. What Swift already has

### Building for iOS and watchOS [ran]

| Target | iOS device + simulator | watchOS arm64_32 and arm64 | What stood in the way |
|---|---|---|---|
| `SukraraCore` | yes | yes | 3 places: `homeDirectoryForCurrentUser`, `SecTask…` (own entitlements), the App Group name (`group.` on iOS) |
| `SukraraAlerts` | yes | yes | nothing |
| `SukraraGraph` | yes | yes | AppKit in 7 of 42 files, but only for the system font and SF Symbols. Now one file, `Platform.swift` |
| `SukraraShare` | yes | yes, **without NostrSDK** | its xcframework has slices for iOS, simulator, Catalyst and macOS, none for watchOS |

- The edits: 13 source files, one new. The `-application-extension` flags work as they are for `Core` and `Graph`.
- One Swift expression (`FlowLayout.swift`) was too slow for the type checker on 64-bit watchOS only. Split in two.
- On the watch, `NostrCrypto` (already a protocol) needs another implementation **only if the watch follows someone by itself**:
  rust-nostr built for watchOS, or [swift-secp256k1](https://github.com/21-DOT-DEV/swift-secp256k1) with CryptoKit. Not for a first version.
- Compiling is not working: Bluetooth, sockets and memory on a real watch are untested.

### Tests [ran]

| Where | Result |
|---|---|
| Mac, everything, after the edits | 1,371 tests pass |
| iPhone 18 Pro simulator, iOS 27.0: Core, Graph, Alerts, Share | 735 run, 733 pass. The 2 others check the Mac's App Group and keychain; adapted, not run again on iOS |

The card's layout answers (`expect.json`) hold on iOS with iOS's own fonts. Times on the simulator: Alerts 13 s, Graph 42 s, Core
47 s, Share 373 s (it waits on real timers; 312 s on the Mac).

### The iPhone starting point [ran]

`apps/ios`: an app that draws the real card with made-up readings (debug builds only), a widget extension (Home Screen card, Lock
Screen value) and a Live Activity, seen working in the Dynamic Island. The Home and Lock Screen widgets compile but were not looked at.
Release build for a device: 32 MB, unsigned and not thinned. Screenshots, outside the repo:
`~/sukrara-backups/ios-foundation/shared-code/iphone-card.png` and `iphone-island.png`.

### `SukraraApp` (35,994 lines): what the iPhone can use

| Part | Lines | For the iPhone |
|---|---|---|
| Files with neither SwiftUI nor AppKit | 10,868 | Mostly yes. `AppModel` 2,828, `AlertController` 865, `SettingsModel` 624, `Notifier` 567, `TreatmentsModel` 382, `FollowController` 293, `SetupFlow` 101… |
| SwiftUI without AppKit | 6,888 | Candidates: settings sections 4,590, setup 610. Same models, layouts to be redone for a phone |
| AppKit | 18,238 | No |

The online sources (CareLink, LibreLinkUp, Dexcom Share, Nightscout, Medtrum) are already in `Share` and `Core`, not in the app.
**`AppModel` and `AlertController` are the trap**: if the iPhone writes its own, it is a second runtime in the same language.

## 2. What Android has and Swift has nowhere

Lines of main code; "pure" = in files without an Android import (an upper limit: they can still call files that have one).

| Area | Lines | Pure | Pinned by `contracts/`? | iPhone |
|---|---|---|---|---|
| Sensor drivers (`:sensor`) | 7,324 | 6,373 | Traces of 5 families; not the Libre 3 handshake | Swift port (docs/60) |
| Insulin pens (`:pen`) | 7,387 | 3,694 | `pens/scenarios.json` (dose rules), not the NFC exchange | Port |
| Wearer's side of sharing (`share/owner`) | 3,210 | 2,984 | Wire vectors yes; the owner's decisions no | Port |
| Glucose hub (`monitor/hub`) | 1,048 | 1,048 | No | `SukraraRuntime` |
| LibreView upload | 2,990 | 2,503 | Treatments and sign-in; not readings, queue, retry | Port |
| Nightscout upload and site | 5,235 with the source | 4,645 | The source side only | Port the upload |
| Tidepool upload | 1,613 | 1,249 | No | Port |
| Import history | 7,178 | 5,029 | CareLink CSV only | Later |
| Treatment form (`:feature:treatments`) | 5,254 | 807 | `treatment-form.json`, `kind-order.json` | SwiftUI over the Mac's model |
| Health Connect | 700 | 380 | `outputs.json` | HealthKit, own code |
| Local servers, broadcasts, AAPS, Omnipod notifications, root, LSPosed | about 9,000 | | | Android only |
| Garmin link | 3,696 | 2,350 | `watchface/payload` | Connect IQ has an iOS SDK: another question |

## 3. The options, for six platforms

| Option | State today | What it would save here | Risk and cost | Windows gets | Verdict |
|---|---|---|---|---|---|
| **a. Swift packages for Apple + contracts** | Builds [ran] | The whole iPhone core | Two or more implementations to keep | Nothing by itself | **Yes** |
| **b. Kotlin Multiplatform on Apple** | [Swift export is Beta](https://kotlinlang.org/docs/native-swift-export.html) since [Kotlin 2.5.0, 2 Dec 2026](https://kotlinlang.org/docs/whatsnew25.html). [watchOS](https://kotlinlang.org/docs/native-target-support.html): `arm64_32` Tier 2, `arm64` Tier 3 | One language for the rules | See below | `mingwX64` Tier 3, no Windows ARM64 target [doc] | **No** |
| **b2. Android's Kotlin on a JVM** | Runs unchanged [ran] | Protocol, sharing, sources, stores never written again | A runtime to ship, a process to guard | Everything behind the windows | **Yes, for Windows** |
| **c. Rust + UniFFI** | Swift and Kotlin official; [C# by NordSecurity](https://github.com/NordSecurity/uniffi-bindgen-cs/releases), months behind. Rust: [watchOS arm64 Tier 2, `arm64_32` Tier 3](https://doc.rust-lang.org/nightly/rustc/platform-support.html) | The best reach of all | A third writing of the alert engine; Swift 6 needs [the bindings in a Swift 5 target](https://dev.to/daniboybye/i-built-the-same-ios-android-app-five-times-to-measure-what-sharing-code-really-costs-4dkl) [rep] | Good | **No** (rust-nostr already is this, for the crypto) |
| **d. Swift on Android / Windows** | [Official on Android](https://www.swift.org/documentation/articles/swift-sdk-for-android-getting-started.html); on Windows with a hand-made C interface | One language for the rules | Android: about 6 MB more download, no debugging from Android Studio [rep, same measurement]; replaces 20,000 pure Kotlin lines | See section 4, option C | **No** |
| **e. C / C++ for sensor crypto** | — | About 150 lines of Swift do it (docs/60) | GPL code by others must stay out of the iPhone app | — | **No** |
| **f. Rules as data** | Already: settings, sources, catalogues, words | Every table and text | None | Same files | **Yes, more of it** |

**Why not Kotlin on Apple:**
- *Nothing to save.* The Swift exists, passes the same fixtures, and the Mac ships it.
- *Memory.* The notification extension that decrypts and rings gets [about 24 MB](https://github.com/NaKoCorp/Barking/issues/12) [rep], a widget
  [30 MB](https://developer.apple.com/forums/thread/733347) [rep]. Kotlin/Native aims for a 100 MB heap by default, whatever the extension
  gets ([KT-62217, from a talk's summary](https://daily.dev/posts/code-once-pin-everywhere-multiplatform-widgets-for-android-ios---andrea-della-porta-69g72tdxl)) [rep].
- *Build time.* An incremental change in a 200-file public module: Swift 2.2 s, Kotlin's Objective-C framework 7.7 s, Swift export
  21 s ([measured, October 2026](https://johnoreilly.dev/posts/kmp-ios-build-times/)) [rep]. Every parallel agent pays that.
- *The watch*, the owner's device, sits on the weakest tier.

I did not build a KMP module: no result on build time would change the first two points.

**Diabetes apps do the same as us.** AAPS (Kotlin) and Trio (Swift) keep separate ports of one dosing algorithm and compare them by
replaying cases ([OpenAPSSwift](https://github.com/loopkitdev/OpenAPSSwift), [30,000 cases in one port](https://github.com/Artificial-Pancreas/iAPS/pull/2189)) [rep].
I found no core shared between them.

**What would reverse this:** Swift export stable *and* a Kotlin notification extension measured under 15 MB on a real iPhone *and* a
large new pure module that exists in neither language. Then try that one module, never the alert engine first.

## 4. Windows: the C# port against the Kotlin

### What is known

- The C# port of Core, Graph and Alerts **passes the contracts**: 404 alert tests, 203 card, 150 core (that session's report, not
  checked here). Porting a *pinned* area with agents is cheap.
- That says nothing about the parts without fixtures, and those change most. Commits on `next` since 28 October:

| Area | Both apps | Android only | Mac only | Kotlin / Swift lines added |
|---|---|---|---|---|
| Alert engine | 33 | 12 | 18 | 2,138 / 2,301 |
| Pump model | 30 | 8 | 3 | 3,388 / 3,123 |
| Card | 76 | 54 | 32 | 29,416 / 10,430 |
| Protocol and sharing | 24 | 43 | 20 | 5,291 / 2,020 |
| **Code around the engines** (`:monitor`; `AppModel`, `Alerts/`) | 56 | **189** | **92** | 20,895 / 5,188 |

In the engines a rule change costs about the same lines in each language, so a third language adds half again to every change.

### Measured on this Mac [ran]

| | A: all in one Compose Desktop window | B: Kotlin core as a process |
|---|---|---|
| What ran | Card in a window, all scenarios, one rust-nostr key | All scenarios, one rust-nostr key |
| Memory (footprint) after a collection | **280 MB** (330 MB resident) | **71 MB** (92 MB resident) with a small heap; 122 MB with default flags |
| Start | window with the card after 0.95 s (first run 1.9 s) | first code after 0.09 s, 308 scenarios in 1.9 s |
| Request and answer over a pipe | — | 0.2 ms |
| Bundled runtime (`jlink`) | 45 MB | 34 MB, 22 MB zipped |

- The stores, sources and sharing were not running: the real process will use more. B also needs its C# window process, **not measured**.
- `nostr-sdk-jvm` 0.45.2 carries natives for **Windows x64 and ARM64** (6.8 and 6.5 MB). The jar is 70 MB with all 17 systems: strip it.
- Compose Desktop supports [Windows x64 and ARM64](https://kotlinlang.org/docs/multiplatform/compose-compatibility-and-versioning.html) [doc].

**Android's card on a JVM works too.** 53 of the renderer's 63 files compiled *unchanged* against a 349-line stand-in for
`android.graphics` over Skiko, and drew complete cards (pens and pump, light and dark) in 10 ms each: `skiko-pen.png`, `skiko-pump.png`.
They look right; they were **not** checked against `expect.json`. A seam inside `:core:graph` isn't needed: the stand-in is the seam.
For Android's own sake it isn't worth having today.

### The four ways

| | For | Against |
|---|---|---|
| **A. All Kotlin, Compose Desktop** | One language with Android, card included; no pipe | 280 MB always on, on an 8 GB PC (B's total isn't known). Doesn't look or behave like a Windows app without work. Drops the C# that already passes |
| **B. C# windows and card + Kotlin process** | Reuses the least pinned, most changed code; native windows, tray, notifications | A local interface to define and test, a process to guard, two toolchains |
| **C. Swift with a C interface** | Shares with the Mac | Runtime of [about 60 MB](https://github.com/mutle/swift-windowsappsdk/pull/2) [rep], hand-made C layer. `Alerts` imports only Foundation; `Core` also CryptoKit (4 files) and Security (2); `Share` also Network, os, CoreBluetooth and an Apple-only NostrSDK. Not compiled off Apple: no Linux toolchain here |
| **D. Go on in C#** | One process; [Nostr.Sdk for C#](https://www.nuget.org/packages/Nostr.Sdk) 0.45.2 exists for Windows x64 and ARM64 (calls itself alpha) | Up to about 19,000 Swift lines to port (`Share` 13,000; stores and source readers in `Core`, unless already done), then a third version of the code that drifts most |

**Recommended: B, after a probe of about two days.** Run Android's follower engine, one online source (LibreLinkUp) and the store in
the JVM process, over their contracts. Database, settings and secrets need desktop versions, and that is the unknown.
**Choose D instead** if it takes more than about 1,500 lines of new or changed Kotlin, or if the process needs more than 150 MB on that PC.

With B, the C# alert engine is retired: the engine must sit beside the hub that feeds it, and one app can't have two. C# keeps the
card and the models the card needs.

### If the Kotlin process dies

1. It is a child of the C# app in a job object: neither outlives the other unseen.
2. It sends a heartbeat every 5 s. After 15 s without one, or when it exits, the app starts it again (about 2 s).
3. Alert state is on disk after every change, as on Android and the Mac, so a restart neither repeats nor loses a ring.
4. After three failures in 10 min the app itself rings *Sukrara stopped watching*, with its own sound.
5. The app keeps one notification scheduled in Windows for the moment *No data* would ring, and moves it with each reading, so it
   rings even with both processes dead. The same idea as the iPhone's (docs/62). **[?]** To be tried on Windows.

## 5. One or several implementations, per area

| Area | Kotlin (Android, Windows with B) | Swift (Mac, iPhone, watch) | C# | Garmin | Why |
|---|---|---|---|---|---|
| Alert engine | one | one | retire with B | no rules, plays what the phone sends | Pinned by 308 scenarios; two hold |
| Trend, units, pump model, sensor life | one | one | keep what the card needs | — | Small and pinned |
| **Runtime: hub, clocks, restarts, source changes** | one | **one, shared by Mac and iPhone** | none | — | Unpinned and drifting: as few as possible |
| Protocol, sharing | one | one | none with B | — | Crypto already shared (rust-nostr) |
| Online sources, uploads | one | one | none with B | — | Pinned by recorded answers |
| Stores | one (SQL) | one (files) | none with B | — | Platform choice; only the merge rules are shared |
| Card | one | one | one | own faces | Pinned by layout; must draw at the screen's speed in its own process |
| Sensor drivers, pens | one | one | none | — | Radio and NFC are the platform's; traces pin the rest |
| Settings, texts, catalogues, sounds | — | — | — | — | **Data, generated for all** |

## 6. How not to drift

### Where the differences came from

I searched 1,544 commits since 27 October and the 364 issues for "one app did X, the other Y", and sorted by hand the clear cases.
Missing features are not counted (docs/64 has them). 23 cases, probably not all:

| Kind | Cases | What would have caught them |
|---|---|---|
| **Around the engine** | 9: #45, #151, #353, #354, #355, #343, #382, `a5e420693`, `2b16c82e0` | Timelines run through each app's *runtime* |
| Texts and number formats | 6: #42, #77, #274, #337, `1cc341446`, the rounding below | One source of texts; format cases |
| Protocol rules before their fixture | 5: #10, #115, `13aa42ddc`, `7daa5f1c5`, `edc2448fd` | The fixtures that exist now |
| Card and setup choices | 3: #257, #107, `da8a5517a` | Layout fixtures (now there); parity registry for setup |

- **Android runs the alert scenarios through its real runtime** (`AlertRuntimeTest`); **the Mac runs them only through the engine.**
  That is the most valuable missing test, and the iPhone would inherit the gap.
- **A live one, confirmed [ran]:** exact halves round differently. For 0.25 and 2.25, Java's `%.1f` writes `0.3 2.3`, Swift's `0.2 2.2`. Both
  apps use it for the units a bolus has delivered so far. No fixture has the case.

### What must become a contract before the iPhone's work starts

| # | Contract | Why first |
|---|---|---|
| 1 | **Runtime timelines**: add source change, late batch and first reading after a restart to the scenario language (it has restart and clock steps); every app runs them through its runtime | 9 of the 23 |
| 2 | **The engine's plan**: which rings are due, and when, if nothing new arrives (docs/62 §1) | The iPhone rings with the app dead only from this. Useful to Android's exact alarms and Windows too. New expectations need the owner's OK |
| 3 | **Texts**: one source (below) | 6 of the 23, and thousands of texts to come |
| 4 | **Uploads**: recorded requests for LibreView readings, Tidepool, Nightscout | Two writers to somebody's medical record |
| 5 | **Libre 3 pairing frames**, with made-up keys | The port needs a spec that isn't GPL code |
| 6 | Rounding cases: 0.25, 2.25 | One line |
| 7 | The owner's side of sharing: decisions, not only bytes | The iPhone will be a wearer |

### Texts: one source for Android and iPhone

Measured [ran]: Android has 4,679 texts, the Mac 1,729. 1,046 of the Mac's have the same English on Android, and **50 of those have
different Spanish** (*móvil* / *teléfono*, *Leer en voz alta* / *En voz alta*).

**Android's `strings.xml` is the source, and a generator writes the iPhone's String Catalog.** They are already split per module, in
both languages and checked. No 4,700-text migration, no new format. `apps/ios/words.json` holds what only an iPhone says, and
overrides. The generator turns `%1$s` into `%1$@` and plurals into variations, and `--check` runs in CI. The Mac's catalogue moves
later, starting with the 50. The [ready-made tools](https://github.com/bitsfabrik-opensource/bitsstrings) want their own source format.

## 7. Repo and targets

### Folders

```
packages/swift/            SukraraKit: macOS, iOS, watchOS. Nothing of one platform's UI
  Sources/SukraraCore  SukraraGraph  SukraraAlerts  SukraraShare  SukraraRuntime (new)
  Tests/               CoreTests GraphTests AlertsTests ShareTests RuntimeTests SukraraTesting
apps/macos/              SukraraApp, widget, updater, crash helper; depends on ../../packages/swift
apps/ios/                Sukrara.xcodeproj  Config/*.xcconfig
  App/  Widget/  Notifications/  Watch/  WatchWidget/  Shared/
apps/android/  apps/garmin/  apps/windows/  contracts/  tools/
```

**Why move them now.** The Mac's package holds Mac-only targets, so Xcode can't run its tests on iOS, and its products `Sukrara` and
`SukraraWidget` collide with the iPhone's scheme names. Both met in the spike; I ran the iOS tests through a package of links with only
the four targets. The move is one mechanical commit: paths in 18 tool files, about 80 lines of the registries, and the Windows
session's `twins.json`. After agents start, it conflicts with everyone.

### Who may import what

```
SukraraCore  <- SukraraGraph
             <- SukraraAlerts
             <- SukraraShare (+ NostrSDK, not on watchOS)
Core + Graph + Alerts + Share <- SukraraRuntime
iPhone app        : all
Widget, WatchWidget: Core + Graph          (memory)
Notifications     : Core + Alerts + Share  (memory; no Graph, no Runtime)
Watch app         : Core + Graph + Alerts, Share when the watch reads or follows by itself
```

- No SwiftUI, UIKit, AppKit or WidgetKit in the packages, except `SukraraGraph/Platform.swift`. A check of ten lines enforces it.
- `SukraraRuntime` = the parts of `AppModel` and `AlertController` that decide, behind protocols for clock, notifications and stores.
  **Extract it from the Mac first, with the Mac's tests green, before the iPhone's alerts are written.**
- `Alerts` and `Share` also need the extension-safe flag, since the notification extension links them. Not tried.

### Project file, settings, signing

- **Xcode's JSON project** (`project.xcproj`), readable from [Xcode 27](https://developer.apple.com/documentation/xcode-release-notes/xcode-27_2-release-notes),
  with **folders Xcode follows by itself**. The spike's is 113 lines, and a new file changes nothing in it [ran]. No generator
  to install or run in every worktree. XcodeGen 2.46 made the first version, once.
- **Every build setting in `Config/*.xcconfig`**, none in the project.
- App and extensions: Swift 6, main actor by default. Packages: nonisolated, as today. A type handed to ActivityKit or WidgetKit
  must be `nonisolated`: the spike met that error.
- Signing: automatic for development; bundle ids `app.mauri.sukrara` and `.widget`, App Group `group.app.mauri.sukrara`. The App
  Group needs a provisioning profile. Not tried on a device.
- Minimum system: packages iOS 18 / watchOS 11 (the APIs macOS 15 has); app iOS 26 (AlarmKit, docs/62).

### CI and speed, with one Mac runner

| Job | When | Time here |
|---|---|---|
| `swift test` on the Mac | as today | 11 min with the build, on this busy Mac |
| Build the iPhone app and extensions | `packages/swift` or `apps/ios` changed | 1–2 min |
| Core, Graph, Alerts tests on a simulator | the same | under 2 min of tests |
| Share tests on a simulator | before a release | 6 min |

Pictures on iOS: fingerprints, as on Android, on one fixed simulator. The CI runner has Xcode 27.1; it should open the JSON project, not tried.

### Registries that need more columns

`settings.json` (221 settings: 137 on Android and Mac, 54 Android only, 13 Mac only, 17 Garmin's), `surfaces.json`, `apps.json`, `formats.json`, `parity.json`, `allow.json`,
`tools/ci/changes.py`. Make platforms a **list** in each, as the Windows session did in `check.py`. For settings: `ios` inherits `mac`'s
key unless it says otherwise, and the iPhone reads the same generated `SettingsSpec.swift`. The spike's app draws as surface `.test`
until the iPhone's places are registered.

## 8. Order for the next session

1. Move the packages. 2. Platforms as a list in the registries (docs/64). 3. Extract `SukraraRuntime`, and run the timelines through
it on the Mac. 4. Contracts 1, 2, 3 and 6. **Then in parallel**: sensor drivers · alerts and notification extension · Live Activity and
widgets · settings and setup · sharing as wearer · uploads · watch. Each has its own folder and its own contract, so agents meet only
in `SukraraRuntime` and the registries: one agent owns those.

## Decisions for the owner

1. **Windows, behind the windows.** (a) **C# windows and card + the Kotlin process, after the two-day probe: recommended**, because it
   avoids a third copy of the code that drifts most. (b) Everything in C#: simpler to run, three copies for good. (c) Everything in
   Kotlin: one language with Android, no process to guard, but not a native Windows look.
2. **Oldest iPhone system.** (a) **iOS 26: recommended**, because alarms through silent mode need it. (b) iOS 18: more phones,
   weaker alarms. An iPhone X (iOS 16) is out either way.
3. **Issue #182.** (a) **Close it with this report: recommended.** (b) Keep it open until Swift export is stable.

## Untested, and how to test it

| What | How |
|---|---|
| Memory of the notification extension with `Alerts` + `Share` + NostrSDK | On a borrowed iPhone: decrypt one event, run the engine, read `os_proc_available_memory` |
| Anything on a real iPhone or watch; signing; App Group | Install the spike with the developer account |
| The packages running on watchOS | Install the watch simulator (not on this Mac), then the owner's watches |
| Kotlin process and Compose window on Windows: memory, start | The same small programs on that PC (`jvm/` in the throwaway folder) |
| `:share`, `:core:data`, `:integrations` on a JVM | The probe of section 4 |
| Skiko's card against `expect.json` | Run `CardLayoutTest` over the stand-in |
| `SukraraCore` and `Alerts` off Apple | A Linux Swift toolchain; [swift-crypto](https://github.com/apple/swift-crypto) in place of CryptoKit |

## For others

- **Parity:** `python3 tools/settings/gen.py --help` ignores the flag and writes the files. Give it a usage text.
- **Parity:** the card surfaces and the parity groups should name `packages/swift`, not `apps/macos/Sources`.
- **Windows:** `twins.json` changes its paths with the move.

Throwaway files: `~/sukrara-backups/ios-foundation/shared-code/` (screenshots, logs, `jvm/` = the Kotlin proofs, `kit/` = the package
of links).
