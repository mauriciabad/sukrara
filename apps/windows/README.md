# apps/windows — Sukrara for Windows

A tray app for Windows 10 and 11, the Mac app's twin: a C# file per Swift file, tested against
[`contracts/`](../../contracts/).

The windows, the tray and the alerts' delivery are C#; what reads the sources, keeps the readings and decides when something rings is
Android's Kotlin in a process beside them ([The logic](#the-logic)). What a release needs: [`RELEASE.md`](RELEASE.md); what the Mac has
and this app doesn't: [`PARITY.md`](PARITY.md). To see it with made-up data: [Look at it](PORTING.md#look-at-it).

- How it follows the Mac app, build and test: [`PORTING.md`](PORTING.md)
- Architecture: [`docs/ARCHITECTURE.md`](../../docs/ARCHITECTURE.md#windows-appswindows) (Windows)
- How people will get it and keep it up to date: [`docs/66`](../../docs/66-windows-distribution.md)
- Setting up a PC: [`docs/DEVELOPMENT.md`](../../docs/DEVELOPMENT.md#windows-vm)

| Project | What | The Mac's |
|---|---|---|
| `src/Sukrara.Core` | models, units, trend, pump, settings: no UI, no Windows API | `SukraraCore` |
| `src/Sukrara.Graph` | the one card renderer, over SkiaSharp | `SukraraGraph` |
| `src/Sukrara.Share` | what the windows know of the link: an invite's address, its texts (the rest is the logic's) | `SukraraShare` |
| `logic` | the logic: Android's own files without Android, and what makes a process of them (Gradle, Java 21; built on GitHub) | the Mac's own Swift, in `SukraraCore`, `SukraraShare`, `SukraraAlerts` |
| `src/Sukrara.Alerts` | the alert engine (pure, `contracts/alerts`) | `SukraraAlerts` |
| `src/Sukrara.App` | the app without its windows: launch gate, model, tray icon, alerts' delivery, what every page and setting says and does | `SukraraApp` |
| `src/Sukrara` | `Sukrara.exe`: the windows (WinUI 3) | `SukraraApp`, `Sukrara` |
| `src/Sukrara.Restart` | `Sukrara.Restart.exe`: opens the app again after a crash | `SukraraRestart` |
| `src/Sukrara.Widget` | `Sukrara.Widget.exe`: Windows' Widgets board, in the Store's package only; what it shows is in `Sukrara.App/Widget` | `SukraraWidget` |
| `package` | the Microsoft Store's version: manifest, texts, build ([docs/66](../../docs/66-windows-distribution.md#the-package-and-the-widgets-board)) | `SukraraAppStore` |
| `store` | what goes into the Store's form: [SUBMISSION.md](store/SUBMISSION.md) and the descriptions | `AppStore` |
| `tests/Sukrara.Testing` | the contracts locator, fixtures and fakes | `SukraraTesting` |
| `tests/Sukrara.LogicStandIn` | a program that stands in for the logic: it plays a script, or runs the C# alert rules over the timelines | |

## The logic

Where the readings come from, what keeps them, whom this PC follows and when something rings: **Android's Kotlin, in a small Java
process that this app starts and guards** (decided 2026-12-24; [docs/67](../../docs/67-windows-logic.md) is what crosses between the
two). This app's side of it is `src/Sukrara.App/Logic`, tested over a stand-in and, on GitHub, over the logic itself. So:

- The windows, the tray and the notifications know the logic only as `AppModel` (`src/Sukrara.App`): plain values and tasks. A
  debug build puts made-up data behind it (`FixtureModel`); with a logic installed beside Sukrara.exe (`logic\`) it is that one
  (`LogicModel`); without, the app says that this version can't read glucose yet (`UnconnectedModel`).
- The alert engine in C# (`Sukrara.Alerts`) stays, with its tests, as the way back until docs/67's conditions are met.
  **No more of it is ported.**
