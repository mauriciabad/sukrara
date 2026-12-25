# How the Windows app follows the Mac app

The Windows app does what the Mac app does, and the two are kept in step file by file. This page is the rules for
writing a Windows **twin** of a Mac file, and for changing one later.

## Twins

- Each Mac package has a project with the same job: `SukraraCore` → `Sukrara.Core`, `SukraraGraph` → `Sukrara.Graph`,
  `SukraraAlerts` → `Sukrara.Alerts`, `SukraraShare` → `Sukrara.Share`, `SukraraApp` → `Sukrara.App`, `sukrara-snap` →
  `Sukrara.Snap`, and the test targets the same. `SukraraWidget` is in `Sukrara.App/Widget`, and its program is `Sukrara.Widget`.
- `Chart.swift` → `Chart.cs`, in the same folder, with the same types, members and order. Swift's `yRange(…)` is
  `YRange(…)`. Someone who has just changed the Mac file must find the same place here at once.
- [`twins.json`](twins.json) lists every Mac source file: its twin, `pending` (not built yet: the feature it belongs to)
  or `none` (why: only the Mac needs it, or the logic has it); a twin that doesn't do everything yet says what is missing (`todo`). The check
  `twins` fails when a Mac file isn't listed, when a listed twin is missing, and when a Mac file changes without its twin
  (it only tells when a twin changes alone: that is often a bug of the port). After changing the list:
  `python3 tools/windows/twins.py` writes [`PARITY.md`](PARITY.md).
- The rules both follow are in [`contracts/`](../../contracts/README.md), and every twin runs the same cases. A
  disagreement is a bug on one side: never edit a fixture to make a test pass.

## Swift → C#

| Swift | C# |
|---|---|
| `CGFloat`, `Double`, `TimeInterval` | `double` (seconds; epoch seconds for a moment) |
| `Int` · `Int64` | `int` · `long` |
| `Date` | `DateTimeOffset` |
| `x.rounded()` · `Int(x.rounded())` | `Num.Rounded(x)` · `Num.Int(x)`. **Never `Math.Round(x)`**: it takes halves to the even number |
| `Int(x)` · `x.rounded(.down)` | `(int)x` · `Math.Floor(x)` |
| `struct` with `var`s | `sealed record` (a small one: `readonly record struct`) with `init` properties and the same defaults; `var p = self; p.x = 1` → `this with { X = 1 }` |
| an array inside a record | `ValueList<T>`: a record compares its members, and a plain list compares by reference |
| `enum` · with raw strings | `enum` · plus a static class with the stored name both ways |
| `enum` with associated values | `abstract record` with a private constructor and nested `sealed record` cases, read with `switch` |
| `guard let` · `nil` | pattern matching (`is not { } x`) · `null` |
| `protocol` | `interface`, with the Swift name (`SettingsStoring`) |
| `actor` | a class on `Actor` (`Sukrara.Core/Actor.cs`): one piece at a time, others may come in at an `await`. Inside, never `ConfigureAwait(false)` |
| `@MainActor` | used on the UI thread, with no locks; it goes back there through what it was given, so tests run it inline |
| `AsyncStream` | `IAsyncEnumerable<T>` over a `Channel` |
| `Date()`, `Task.sleep` | an injected `TimeProvider`: a test never waits, and sleep and clock changes can be tried |
| `"\(double)"` | mind that Swift writes `1.0` where C# writes `1` |
| `String(format: "%.1f", …)` | `Num.Fixed(x, 1, culture)`: an exact half goes to the even digit, as on the Mac (.NET's `F1` takes 0.25 to 0.3) |
| `max(by:)`, `min(by:)`, `sorted` | `MaxBy`, `MinBy` (the first of equals, as Swift), `OrderBy` (stable; `List.Sort` isn't) |
| a string's `count`, characters | text elements (`StringInfo`), not UTF-16 units |
| `CGContext`, `CGPath`, `CGRect`, `CTFont` | `Canvas`, `DrawPath`, `Rect`, `DrawFont` (`Sukrara.Graph/Drawing`), with CoreGraphics' names and rules |
| `static let` cache, `@MainActor` | a thread-safe cache (tests run in parallel); the app's UI thread |

- A string that is parsed, stored or sent never depends on the PC's language: invariant culture, ordinal comparisons.
- Comments say the same as the Mac's, shorter where the code says it already. A name only one platform has gets both.
- Nothing is left out quietly: what a twin doesn't do yet is a `pending` entry, not a comment.

## Where things go

- Logic, texts and decisions: `Sukrara.Core`, `.Alerts`, `.Share` or `.App`, with tests. `Sukrara` (the exe) has only views,
  which ask the model and show its answer.
- What only Windows has (the taskbar, notifications, start-up, sleep) sits behind the Mac's own interface for that job, in one
  file each, so every rule around it runs in a test with a fake.
- A service that reaches outside (network, Bluetooth, notifications, sounds) is made only in `AppServices`, and only when the
  launch plan allows it. Tests and dev runs get none.
- A text the Mac has comes from the Mac's String Catalog. What only Windows says is in `Sukrara.App/Resources/Strings*`.
- Made-up data and debug commands: inside `#if DEBUG`.

## Build and test

```sh
cd apps/windows
dotnet build                                  # everything; warnings are errors
../../tools/windows/test.sh --no-build        # every test over contracts/ (SUKRARA_CONTRACTS overrides the folder), the suites at once
artifacts/bin/Sukrara.Graph.Tests/debug/Sukrara.Graph.Tests.exe -class "*LayoutTests"    # one class, without dotnet
```

Two builds at the same time need their own output folder (`ArtifactsPath=<folder> dotnet build`). Several people in one tree
can leave out files that aren't finished: `dotnet build -p:SkipFiles="Lan/**"` (several: `%3B` between them).

## Look at it

A debug build with made-up data, offline, its settings in a folder of its own:

```powershell
$env:SUKRARA_DEV = '1'; $env:SUKRARA_FIXTURE = '1'; artifacts\bin\Sukrara\debug_win-x64\Sukrara.exe
```

`SUKRARA_OPEN` opens a place at once: `panel`, `add`, `setup`, `home`, `treatments`, `report`, `pump`, `guides`, or a settings page
(`settings/alerts/very_low`). `SUKRARA_THEME=dark|light` shows the other theme and `SUKRARA_LANGUAGE=en|es` the other language without changing the PC's. `SUKRARA_LINK` starts following in a state (`none`, `waiting`,
`pairing`, `declined`…, `FixtureModel.Follow.cs`, which also says which made-up links fail how). The icon's right-click has every
scene, every reason for no value, and real alerts of made-up readings. Debug builds only.

`$env:SUKRARA_LOGIC='<path>'` in place of `SUKRARA_FIXTURE` runs the app over a logic's program, with real notifications and sounds:
`artifacts\bin\Sukrara.LogicStandIn\debug\Sukrara.LogicStandIn.exe` says a made-up person's readings and rings nothing.
Such a run registers itself with Windows as the app that notifies: a click on a notification of an installed Sukrara opens this build until
that Sukrara is started again.

`tools/windows/ui.ps1` does it by itself: it opens the app, presses what it is told, types, and pictures the app's own windows
(never the rest of the screen). **Tests can't open a WinUI window, so what a person types is only proven here**: a dose that
vanished, one key too few and a digit in the wrong place all passed the tests (2026-12-24). Whoever changes a field, a form or a
dialog walks [docs/QA.md](../../docs/QA.md) Q39.

**Two traps of C#**: equal lists, sets and maps compare by value with `==` here (`ValueList`, `ValueSet`, `ValueMap`); a new
type with an `Equals` of its own needs the operators too, or `==` compares objects without a word. And a value that only its type
sets (`{ get; private init; }`) is saved by `Coding`; anything it should leave out has no setter.
