# apps/windows — Sukrara for Windows

A tray app for Windows 10 and 11, the Mac app's twin: a C# file per Swift file, tested against
[`contracts/`](../../contracts/).

**It is being built and can't be used yet**: it has no way to receive readings and it doesn't alert. What there is: the
card's renderer, the alert engine and the settings' formats, all run over the shared contracts, and a tray icon with its
panel, which only a debug build fills, with made-up readings. What is still missing: [`PARITY.md`](PARITY.md).

- How it follows the Mac app, build and test: [`PORTING.md`](PORTING.md)
- Architecture: [`docs/ARCHITECTURE.md`](../../docs/ARCHITECTURE.md#windows-appswindows) (Windows)
- Setting up a PC: [`docs/DEVELOPMENT.md`](../../docs/DEVELOPMENT.md#windows-vm)

| Project | What | The Mac's |
|---|---|---|
| `src/Sukrara.Core` | models, units, trend, pump, settings: no UI, no Windows API | `SukraraCore` |
| `src/Sukrara.Graph` | the one card renderer, over SkiaSharp | `SukraraGraph` |
| `src/Sukrara.Alerts` | the alert engine (pure, `contracts/alerts`) | `SukraraAlerts` |
| `src/Sukrara.App` | the app without its windows: launch gate, model, tray icon, texts | `SukraraApp` |
| `src/Sukrara` | `Sukrara.exe`: the windows (WinUI 3) | `SukraraApp`, `Sukrara` |
| `tests/Sukrara.Testing` | the contracts locator, fixtures and fakes | `SukraraTesting` |
