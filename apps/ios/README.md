# apps/ios — Sukrara for iPhone

Private TestFlight testing by invitation. Keep a second independent alarm. Swift 6, SwiftUI, iOS 26.1 and later, with an extension for the
widgets and the Live Activity.

**Where it stands and who works on what: [#425](https://github.com/mauriciabad/sukrara/issues/425).** That changes daily, so it isn't repeated here.

| To know | Where |
|---|---|
| What is left to do, in which order, on which branch | [`NEXT.md`](NEXT.md) |
| What it lacks beside Android and the Mac | `python3 tools/features/features.py gaps iphone` |
| What it does, and the ways out of every state | [`docs/FEATURES.md`](../../docs/FEATURES.md) |
| How it is made: the one door between screens and logic, the sources, the sensor, alerts | [`docs/ARCHITECTURE.md` › iPhone](../../docs/ARCHITECTURE.md#iphone-appsios) |
| How to build and test it, and the launch arguments of a debug build | [`docs/DEVELOPMENT.md` › iPhone](../../docs/DEVELOPMENT.md#iphone) |
| What Apple allows: sensors, places on the screen, the background | [`docs/60`](../../docs/60-apple-sensors.md), [`61`](../../docs/61-apple-surfaces.md), [`62`](../../docs/62-apple-background.md) |
| Whose code decides, and why | [`docs/63`](../../docs/63-shared-code.md) |

## Folders

| Folder | What |
|---|---|
| `App/` | The app: screens (`Home`, `Settings`, `Start`, …), the hub (`Live`), sources, the way out to iOS (`Outside`), debug scenes (`Debug`) |
| `App/Places/`, `App/Texts/` | What each part of the app has on Settings, home and the first start, and its words: one file a part ([how](../../docs/ARCHITECTURE.md#iphone-appsios)) |
| `App/Mac/` | Links to files of the Mac app that decide something. Never copies |
| `Sensor/` | A package of its own: the Libre 3, from the scan to the readings |
| `Kotlin/` | Android's engine for sharing one's own glucose, compiled for Apple |
| `Widget/`, `Shared/` | Widgets and Live Activity, and what they have in common with the app |
| `Tests/` | Run on a Mac without a simulator: `swift test` |

## Rules of its own

- **An alert goes to iOS before anything else.** With the iPhone locked, iOS gives some seconds and little time to compute: whatever stands in front of an alert can
  cost it.
- Rules about alerts are never written here: they are the Mac's Swift, or a change of the [shared timelines](../../contracts/alerts) for every app.
- Made-up glucose only in debug builds, always under *Example data*. **A simulator that tries alerts must be silent**, or somebody takes it for a real low.
- Apple's own components and words ([Human Interface Guidelines](https://developer.apple.com/design/human-interface-guidelines)), not Android's carried over.

## Private iPhone beta

From a clean checkout with Xcode 27, a JDK 21, the iOS 27.0 simulator and the two installed App Store distribution profiles
(`Sukrara iPhone App Store` and `Sukrara iPhone Widget App Store`), use a fresh directory outside the checkout.
The beta path never creates a public version or tag, submits to the public store, changes capabilities or invites anyone.
The external iPhone group must be empty and private. Set the TestFlight review contact in App Store Connect first.

```sh
out="$HOME/Library/Developer/Sukrara/$(git rev-parse --short HEAD)"
python3 tools/release/release.py iphone --testflight "$out" --until gate
# Once the same revision has green Checks on next
python3 tools/release/release.py iphone --testflight "$out" --from testflight
```

The gate runs the Kotlin-backed phone and sensor tests plus every restart timeline. It launches an optimized Release on a fresh silent
simulator with the device build's revision, version and flags. The iPhone archive itself requires a device and cannot run in Simulator.
The exported IPA is checked, validated and hashed. The second command reuses those bytes, waits for processing and submits for
TestFlight beta review only. If transfer is interrupted, reconcile the build in App Store Connect before retrying.
Tester text is in `TestFlight/`. Before the first locked night use a separate alarm. Reopen after every update.
