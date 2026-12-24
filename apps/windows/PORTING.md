# How the Windows app follows the Mac app

The Windows app does what the Mac app does, and the two are kept in step file by file. This page is the rules for
writing a Windows **twin** of a Mac file, and for changing one later.

## Twins

- Each Mac package has a project with the same job: `SukraraCore` → `Sukrara.Core`, `SukraraGraph` → `Sukrara.Graph`,
  `SukraraAlerts` → `Sukrara.Alerts`, `SukraraShare` → `Sukrara.Share`, `SukraraApp` → `Sukrara.App`, `sukrara-snap` →
  `Sukrara.Snap`, and the test targets the same.
- `Chart.swift` → `Chart.cs`, in the same folder, with the same types, members and order. Swift's `yRange(…)` is
  `YRange(…)`. Someone who has just changed the Mac file must find the same place here at once.
- [`twins.json`](twins.json) lists every Mac source file: its twin, `pending` (not built yet: the feature it belongs to)
  or `none` (only the Mac needs it: why); a twin that doesn't do everything yet says what is missing (`todo`). The check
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
| `protocol` | `interface` |
| `"\(double)"` | mind that Swift writes `1.0` where C# writes `1` |
| `String(format:locale:)` | `ToString("F1", culture)`; without a locale, `CultureInfo.InvariantCulture` |
| `max(by:)`, `min(by:)`, `sorted` | `MaxBy`, `MinBy` (the first of equals, as Swift), `OrderBy` (stable; `List.Sort` isn't) |
| a string's `count`, characters | text elements (`StringInfo`), not UTF-16 units |
| `CGContext`, `CGPath`, `CGRect`, `CTFont` | `Canvas`, `DrawPath`, `Rect`, `DrawFont` (`Sukrara.Graph/Drawing`), with CoreGraphics' names and rules |
| `static let` cache, `@MainActor` | a thread-safe cache (tests run in parallel); the app's UI thread |

- A string that is parsed, stored or sent never depends on the PC's language: invariant culture, ordinal comparisons.
- Comments say the same as the Mac's, shorter where the code says it already. A name only one platform has gets both.
- Nothing is left out quietly: what a twin doesn't do yet is a `pending` entry, not a comment.

## Build and test

```sh
cd apps/windows
dotnet build                                  # everything; warnings are errors
dotnet test                                   # over contracts/ (SUKRARA_CONTRACTS overrides the folder)
artifacts/bin/Sukrara.Graph.Tests/debug/Sukrara.Graph.Tests.exe -class "*LayoutTests"    # one class, without dotnet
```

Two builds at the same time need their own output folder: `ArtifactsPath=<folder> dotnet build`.
