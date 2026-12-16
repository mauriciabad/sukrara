# 54 — Pump users: the implementation plan

*2026-12-14 · plan for the design in [50](50-pump-users.md), with the data, storage and sharing research of
[53](53-more-pumps.md) · issues [#285](https://github.com/mauriciabad/sukrara/issues/285) (active insulin everywhere),
[#286](https://github.com/mauriciabad/sukrara/issues/286) (the insulin lane, automatic doses never quiet alerts),
[#287](https://github.com/mauriciabad/sukrara/issues/287) (pump status), [#288](https://github.com/mauriciabad/sukrara/issues/288)
(MiniMed's pump alerts), [#289](https://github.com/mauriciabad/sukrara/issues/289) (the pump's arrow first),
[#290](https://github.com/mauriciabad/sukrara/issues/290) (which app rings), [#292](https://github.com/mauriciabad/sukrara/issues/292)
(other apps' notifications), [#293](https://github.com/mauriciabad/sukrara/issues/293) (pump care),
[#298](https://github.com/mauriciabad/sukrara/issues/298) (Garmin amounts), [#303](https://github.com/mauriciabad/sukrara/issues/303)
(Help & guides) · written to be run by an orchestrator with one agent per milestone*

## How to run it

- **Order:** the shared model first (A), then the renderer (G), settings and app surfaces (S), alerts (L), the
  protocol (P), help (H), and **integrations last** (I), Nightscout first. Every UI milestone is reachable only
  through the debug synthetic pump (A2) until I1 lands, so nothing half-built reaches a release.
- **One agent per milestone**, 1–2 in parallel where the dependency column allows. Each agent gets: this file, the
  milestone's row, [50](50-pump-users.md)'s matching section, its own scratchpad subfolder, and the prototype files
  named below. A long milestone ends with a handoff file; a fresh agent continues.
- **Android and the Mac land together** in every G, S-graph, settings, treatments and protocol milestone (CLAUDE.md
  "One graph everywhere", parity groups `graph`, `settings`, `treatments`, `protocol-v2`, `alerts`; `fail` level).
- **Data:** synthetic only (the prototype's made-up 780G day, `PumpDay` in `PumpRender.swift`). Never the friend's
  export, names, serials or values; no health screenshots in the repo.

## The prototype: the drawing reference

`~/sukrara-backups/pump-users-design/proto/macos/` is a full copy of the Mac app (taken from `next` on 2026-12-12)
with a throwaway `pump-proto` target that rendered every picture of the design. **Port the logic; never copy the
files in.** The decided branch of every option is **THE PICK**: `PumpRender.pickChoices` and the `pick*` flags
(`pickShape = .drop3`, `pickIntensity`, `pickProgress = "outside"`, `pickModeSquare`, `pickAutoStop = "hollow"`,
`pickAutoIcon = "outspark"`, `pickShownOutline = "octagon"`, `pickModeAlone = "icon"`, `pickAloneIcon = 0.5`,
`pickStopWord`, `pickSportBlend = .hue`, `pickSuspendLook = .both`, `pickDent`, `pickModeSub = "value"`,
`muteLines = false`, `alertStyle = 2`). Code behind a flag that THE PICK doesn't set is a rejected option. **Where
[50](50-pump-users.md) and the prototype disagree, the design record wins:** the owner changed some picks after round 16 (more
insulin is amber, not `pickBoostColour = "teal"`; the manual band is on; smaller balls in the unconfirmed pile), and
round 17 settled the rest (in the prototype: `pickMealIcon = "level"`, `pickBoostColour = "amber"`, `slotStates` /
`overrides`, `PumpRound17Render.swift`). Build: `swift build --product pump-proto` in that
folder (it goes through the build gate; delete `.build` after). Pictures: `proto/out/`, `shapes/out/`; handoffs with
every number: `shapes/HANDOFF.md` (rounds 1–17), `rate/HANDOFF.md`, `liveupdate/HANDOFF.md`, `HANDOFF.md`.

Files in `proto/macos/Sources/SukraraGraph/`:

| Feature | Main files and functions |
|---|---|
| The shape | `PumpShapes3.swift`: `strength` (log fill), `borderWeight`, `tone` / `floorFade` / `apca` (text colour), `Band` / `band` / `piece` / `fillBand` / `fillRun` (the border region, progress, caps), `outline3`, `missingDash` / `missingGap`, `draw3` (alone vs beside, octagons, the mode icon alone), `symbolInk` / `symbolInBox`. `PumpShapes.swift`: `ShapeKind` (`drop3`, `cookie3`), the outlines, `rate`, `usual`. `PumpOptions.swift`: `noRate` (the neutral form) only |
| The style picker | `PumpStylePicker.swift` (tiles from the renderer, the "How to read it" grid) |
| Header slots | `PumpRound16.swift`: `SlotState`, `slotState` (the priority), `drawState` (ring / square), `stateColours`, `stateIcon`, `boostIcon` / `rocket`. `PumpHeader.swift`: `PumpNow`, `HeaderPlan`, `drawSlots`, `plan` |
| Pills | `PumpProto.swift`: `pillIcon`, `symbolCentred` (opaque tint in a layer), `pillProgress` (retired); the pill audit in `shapes/HANDOFF.md` round 16 |
| The area and the floor line | `PumpProto.swift`: `drawUnder` / `drawOver` (the padding band, the value in the right column), `drawLine` (segments), `stripH`, `bandsFloor` |
| Bands | `PumpBands6.swift`: `drawBackdrop` (hue blend, fade + hatching, rank of overlapping bands), `SportBlend`, `SuspendLook`, `drawAutoStop`, `autoGlyph`, `sleepColor`. `PumpRound16.swift`: `dotScreen`, `boostColor` |
| Icons | `PumpIcons.swift`: `autoIcon` (`outspark`: hollow ❙❙ + sparkle), Material paths; `PumpRound16.swift`: `rocket`; `PumpRender.swift`: `renderGlyphs`, `renderSetSheet` (set D, Pod A, drop, Battery A) |
| Badges and the dent | `PumpProto.swift`: `drawCare`, `careWidth`, `setIcon`, `prepareDent`, `eraseDent`, `clearOfLaneDent`; `PumpDent.swift` (pictures) |
| Treatment row and marks | `Chart.swift` and `TreatmentMarks.swift` are modified copies of the real files: diff them against `apps/macos/Sources/SukraraGraph/` at the copy's date to isolate `marker("unconfirmed")` (the ball pile), `markStyle "pile"`, meal words, `MarkShow.line` off, and `PumpProto.markerLane` (alert icons) |
| Synthetic data | `PumpRender.swift` `PumpDay` (the made-up day: auto basal, a hold before a low, a set change, sport with a pause, dinner) |
| Don't port | `PumpCombos`, `PumpPick`, `PumpPick4`, `PumpPick5`, `PumpRound8`, `PumpRound9`, `PumpShapes.draw` (rounds 1–3), the old disc in `PumpHeader.drawIOB` / `drawMode` / `drawChip` |

The Live Update prototype is `~/sukrara-backups/pump-users-design/liveupdate/app/` (Kotlin, `PostReceiver`), with its
screenshots in `liveupdate/out/`.

## Rules for every milestone

- Read CLAUDE.md. `tools/check/run.sh` before committing; never `--no-verify`; a skipped check gets its trailer with
  the reason.
- **Docs in the same commit:** `docs/FEATURES.md` (a new section *Insulin pump (both apps)*, grown per milestone, with
  its **States and exits** paragraph); `docs/QA.md` **Q34 Pump users** (new; map the paths in
  `tools/check/qa.json`); [50](50-pump-users.md) "In Sukrara" (what landed, what was dropped and why).
- **README and the website Features page** (`website/src/content/docs/features.mdx` + `es/features.mdx`) change when a
  person can reach the feature: from I1 on (before, the UI exists only behind the debug pump).
- **Change files:** UI milestones before I1 commit with `Changes-skip: no pump source yet, ships with I1`; I1 adds
  `changes/pump-users.md` (`apps: [android, mac]`, `feature`) covering everything reachable, and each later milestone
  adds its own.
- **Strings** en + es in the owning module (`StringsParityTest`); the Mac's card words in `CardWords` and
  `contracts/graph/words/words.json` (`CardWordsFixtureTest` / `CardWordsFixtureTests`).
- **Settings** only through `contracts/settings/settings.json` + `python3 tools/settings/gen.py`; number rows through
  `NumberDialog` / `NumberSettingRow`.
- **Renderer** code only in `:core:graph` / `SukraraGraph`; a new painter is found by `card-api` automatically; every
  new surface or slot through `contracts/graph/surfaces/surfaces.json`.
- **Debug data** only in Android `src/debug/` and Mac `#if DEBUG` / `sukrara-snap` (check `debug`); tests offline
  (`LaunchMode`); goldens are fingerprints recorded on CI (docs/DEVELOPMENT.md "Screenshot goldens").
- **Accessibility and feel:** TalkBack / VoiceOver words for every new element (`contracts/graph/spoken`), reduced
  motion honoured, colour never alone, contrast as in [50](50-pump-users.md) (number ≥ 3:1, digits ≥ 4.5:1, units
  ≥ 2.5:1).
- Formatting: Spotless (`./gradlew spotlessApply`), `swift format`. GPL header on new files.
- Clean up your emulators, background processes and temp files before reporting.

## Milestones

`Needs` = milestones that must be on `next` first. Acceptance always includes: `tools/check/run.sh` green, both apps'
unit tests green (`./gradlew check` in `apps/android`, `swift test` in `apps/macos`), FEATURES / QA updated.

### A · The shared model (no UI)

| # | Goal | Touches | Tests | Accept | Needs |
|---|---|---|---|---|---|
| **A1** | **The pump model and its pure logic**, the same on both apps: status with a time per part (`PumpStatus`), parts (site / insulin / battery / controller), delivery intervals, automatic doses per 5-min slot, the active-insulin series, modes (kind less / more / sleep / limited / manual / pause / stopped, vendor name, value, start, expected end), bolus state (delivering x of y, extended, unconfirmed), alarms; where the algorithm runs. Logic: the rate (reported basal + automatic boluses over the window; Control-IQ's auto-bolus over 1 h; dose-only sources over the window), holding (pump state or ≥ 15 min / three empty slots), her usual (7 days ÷ 168 h), her typical peak (median of 7 daily maxima, ≥ 2u, 5u before 7 days), set days (day 0, the day starts at `alerts.night.to`), part time left (the sooner of supply at the 7-day average and the part's own life), amounts (doses already exact through `AmountText`, `contracts/treatments/amounts.json`; new: active insulin and rates with 2 decimals under 1, 1 from 1) | new `contracts/pump/` (`README.md`, `model.json`: enums and fields; `cases/rate.json`, `holding.json`, `usual.json`, `days.json`, `timeleft.json`, `amounts.json`); Android `:core:model` `pump/`; Mac `SukraraCore/Pump/`; new parity group `pump` in `tools/check/parity.json` (fail) | Android `PumpContractTest` (`:core:model`), Mac `PumpTests` (CoreTests), both over the same cases | every case passes on both apps; the [53](53-more-pumps.md) §1.4 reading traps are cases (a `duration: 0` temp is a cancel, a 0 temp isn't a suspend, percent temps) | — |
| **A2** | **The data path, so integrations plug in later.** A `PumpSource` interface (id, model family, where the algorithm runs, capabilities: live rate, separates automatic boluses, sends active insulin, sends a minus, sends the maximum, live bolus) that emits status, series and intervals; a `PumpHub` (Android: a `pump` flow beside the glucose hub in `:monitor` `hub/`; Mac: an observable in `AppModel`), one source at a time ranked like readings; pump freshness by the source's cadence (its own time, struck separately from glucose). This is the `PumpState` and
`pump` hub flow [51](51-minimed-source.md) "Room for the pump round" left room for: the MiniMed source already parses
active insulin, SmartGuard, reservoir and batteries into a `PumpSnapshot` / `CareLinkPump` shown nowhere (Android
`CareLinkParse.kt`, `CareLinkChannel.kt`; Mac `CareLink.swift`, `CareLinkState.swift`); I2 moves it in. **The debug synthetic pump**: Android `app/src/debug` (`SyntheticPump` driven by `DebugReceiver` extras), Mac `#if DEBUG` + `sukrara-snap` scenes; every state of [53](53-more-pumps.md) §1.4, every mode, every part, the made-up day | `:core:model`, `:monitor` hub, Android `app/src/debug/`; Mac `SukraraCore`, `SukraraApp`, `sukrara-snap` | hub unit tests (ranking, freshness, capability flags); `debug` check; the release APK and app contain no synthetic pump (`verify-apk.sh` / `verify-app.sh`) | `adb shell am broadcast … pump <state>` drives every state on the emulator; the Mac's snap scenes list every state | A1 |
| **A3** | **Storage.** Six stores ([53](53-more-pumps.md) §4.3: `pump_status`, `iob`, `delivery`, `auto_dose`, `mode`, `pump_alarm`) plus treatment fields (`programmed`, `ext` {units, minutes}, `ended`, `unconfirmed`, the pump's record id hashed with the source); keys, merges, deletes, retention as readings. A Room database of its own (`pump.db`, no bump of the main one: below); Mac JSON stores of their own | `:core:data` `db/` (`Entities.kt`, DAOs, `DataModule.kt`); Mac `SukraraCore/Stores/`; `contracts/pump/cases/store.json` (keys, merge, delete) | `PumpStoreContractTest` / `PumpStoreTests` over the cases; DAO tests | a wiped install starts clean; the hub persists and replays a day of the synthetic pump on both apps | A1, A2 |

**A3: a database of its own (decided 2026-12-14, replacing "one destructive bump").** The plan said one Room version
bump that wipes history. But `sukrara.db` has stayed at version 3 since 2026-11-10 and Sukrara is in production on
Google Play since 2026-11-16: a bump now would wipe every user's glucose history and every treatment logged in
Sukrara, and no import brings back treatments that were never uploaded anywhere. So the pump stores live in
`databases/pump.db` (`PumpDatabase`, version 1, the same destructive-replace policy for its own changes) and, on the
Mac, in `pump/` (`PumpFileStore`); the main database and the Mac's existing files don't change. This isn't backwards
compatibility: it's a separate store for a separate domain with its own retention. The pump-only bolus details
(programmed, the extended part, how it ended, unconfirmed, the hashed record id) go there too (`pump_bolus`, keyed by
the treatment id), and so do parts (`pump_part`). The automatic doses of the past aren't in CareLink's history (daily
totals only, unless its report lists them one by one: docs/52 "The pump's history in a report"), so the area and floor line start from the first live day.

### G · The renderer (Android `:core:graph` + Mac `SukraraGraph`, one commit each)

New fixtures go in `contracts/graph/pump/` (README section in `contracts/graph/README.md`), run by `GraphFixtureTest`
(Android) and `GraphTests` / `-graphselftest` (Mac); layouts through `contracts/graph/layout/scenes.json` +
`expect.json` (`CardLayoutTest`, `LayoutTests`); Android goldens in `:core:graph` (recorded on CI).

| # | Goal | Proto reference | Fixtures, tests | Accept | Needs |
|---|---|---|---|---|---|
| **G0** | **Renderer hygiene the design relies on:** the double-opacity fixes found by the audit (`MetricGauge.draw`; `Slots.drawUnder` blooms; `Laurel.branch`; treatment mute lines; `Sparkline` faded runs; the chart's glucose line at 0.75: each drawn in one layer, opaque inside) and SF Symbols / vector icons centred by their ink, not their box (`SensorBadge.symbol`, `TreatmentMarks` glyphs), on both apps | `shapes/HANDOFF.md` round 4 ("Double opacity in the real renderer"), round 7 (`symbolInk`) | goldens change once (say which and why in the commit); a pixel test for one overlap per case | no visible double-opacity at the listed spots, light and dark | — |
| **G1** | **The active-insulin shape** in the main slot: drop and cookie outlines; the log fill and the border fade; text colour by APCA with the WCAG floors; number sizing by length and the shrink ladder; the rate line with quieter units; one band width for every border; the bolus progress "A · outside"; every state of [50](50-pump-users.md) "States" (0u, negative, old, no data, holding, octagons beside / alone, a mode's icon alone at 0.5 R, no live rate, no shape for iLet) | `PumpShapes3.swift`, `PumpShapes.swift`, `PumpOptions.noRate` | `contracts/graph/pump/shape.json` (strength and L\* per value, the text colour picked, contrast ratios, the face per state, the number's size per length); goldens per state × light / dark × drop / cookie | both apps decide every case the same; the 8-value intensity strip (0 … 12.6u) matches the prototype's `iob-intensity` picture by eye; contrast floors hold at every case | A1 |
| **G2** | **Header slots and pills:** the main slot = the shape on every card surface; slot 2 = the highest override, else the 7-day ring at full strength; slot 3 = the second override, else the displaced 7-day ring, else the 30-day ring (dimmed); ring for a state that ends (time left, value or word under it), filled rounded square with no border for one that doesn't (time since); colours and icons per [50](50-pump-users.md) (red octagon, ❙❙, half-shield, hand, amber rocket, violet runner, indigo moon); an alarm pill wins over slot 3; pills only for actions (*Delivery stopped*, *Insulin flow blocked*, *Insulin stopped*, *Enter BG*, *Automation limited* when an action restores it); *Take insulin*'s display is L1's | `PumpRound16.swift` (`slotState`, `drawState`, `stateColours`, `stateIcon`, `rocket`), `PumpHeader.swift` (`drawSlots`, `plan`), `PumpProto.pillIcon` | `contracts/graph/pump/slots.json` (states → slot 2 / slot 3 contents, ring or square, words); `contracts/graph/status.json` cases for the pump pills; `words.json` (new words, en / es); `spoken/slots.json`; layout scenes with 2 and 3 slots | every slot case decided the same on both apps; the 332×138 widget shows 3 slots, the panel and notification 2 | G1 |
| **G2b** | **The bolus and extended bolus in slot 2** ([50](50-pump-users.md) "Slots and their priority", priorities 4 and 5: a bolus as a ring filling to the dose, "3.0 · of 6.5u"; an extended bolus as a ring emptying with the time left, "1h 2m · +1.6u"; the shape keeps active insulin when a slot shows the bolus; alone, the extended bolus is the shape's outside ring; a floor-line stretch for the slow part, drawn like a treatment's mute line, chevron while it runs, tick where it ended) | `PumpRound16.swift` `slotStates` / `overrides`, `PumpHeader.swift` `drawSlots` / `shownKinds`, `PumpShapes3.draw3` (`bolusHere`, `extHere`), `PumpPick4.drawSegments` / `extendedSpans`, `PumpRound17Render.swift` | `slots.json` cases for a bolus, an extended bolus, a dual wave and each with another override | as G2 | G2, G3 |
| **G3** | **The chart: active-insulin area and the floor line.** The padding band at the panel's bottom from the stored series (gaps stay gaps), its value in the right column at the band's level; gives way where the plot would drop under 56 dp; the floor line's segments with their icons (the pump holding basal ≥ 15 min as the hollow capsule + `outspark`; paused; stopped / pause over; limited; manual with its %; less / more insulin; sleep's moon; insulin flowing off by default); automatic doses never markers | `PumpProto.drawUnder` / `drawOver` / `drawLine` / `stripH`, `PumpIcons.autoIcon`, `PumpBands6.drawAutoStop` / `autoGlyph` | `contracts/graph/pump/floor.json` (intervals → segments, icon x, the 15-min rule); layout cases for the band on every surface size; goldens of the made-up day | both apps produce the same segments; the band gives way exactly where the plot < 56 dp | A1, G1 |
| **G4** | **Bands with blend modes:** hue blend for less (violet + very faint violet outside the range areas) and more insulin (amber); fade + hatching in each area's colour for a pause, red when the pump stopped itself, grey → red for a pause over; the dot screen for limited and manual; sleep's faint indigo; the auto-stop's half fade; the overlap rank; only the background (range areas, grid), never readings or marks; plain tint where the background isn't solid (Mac tinted widgets) | `PumpBands6.drawBackdrop`, `PumpRound16.dotScreen`, `boostColor`, `sleepColor` | `contracts/graph/pump/bands.json` (intervals + switches → bands drawn, their rank); goldens light / dark; one pixel case per blend on both apps (Compose `BlendMode` vs `CGBlendMode`: the same hue result within a tolerance) | the blends match across apps within the tolerance; defaults as [50](50-pump-users.md)'s table | G3 |
| **G5** | **The treatment row and marks:** alert icons on the treatment row (the row appears when an icon falls in the window; pump stopping, lost signal, automation requests; no link-lost mark); the unconfirmed bolus as a 3-2-1 ball pile ("1.5u?", smaller balls) added to the treatment icon set; meal-size icons with their word (the level, the owner's pick: a ring in the carbs colour filled from the bottom a third / two thirds / full; `TreatmentMarks.marker("meal-less|usual|more")`, case `"level"`); carbs on the bolus ▼, ● only for carbs alone; the mute line off for pump users (the default comes from S1) | proto `Chart.swift`, `TreatmentMarks.swift` (diff), `PumpProto.markerLane` | `contracts/graph/mark/mark.json`, `labels/*.json` cases; goldens of the icon set | both apps lay out the row and labels the same; the icon set renders in light / dark at badge size | G3 |
| **G6** | **The badge stack and the dent:** set D, Pod A, the drop, Battery A (charging in calm cyan); up to 4 stacked on the sensor badge, the most urgent first where fewer fit (ties: set, insulin, battery); "3d … 0d … −1d", "112u · 2d", "80% · 4d" in the warning / error colours at the pump's thresholds; the dent (only the band, event row and hour row step in, stepped per row, the band fading in; nothing in the notch); hour-row labels slide clear of the sensor badge on pump cards | `PumpProto.drawCare` / `careWidth` / `setIcon` / `prepareDent` / `eraseDent` / `clearOfLaneDent`, `PumpRender.renderGlyphs` / `renderSetSheet`, `PumpDent.swift` | `contracts/graph/place/place.json` and `labels/*.json` cases (the notch, the sliding label); `contracts/graph/pump/badges.json` (parts → items, order, texts, colours) | the plot keeps its normal left edge on every surface; both apps decide every case the same | A1, G3 |
| **G7** | **Every surface, words and motion:** every card surface in `surfaces.json` renders a pump card in the cross-surface tests (panel, three widget sizes, notification card, lock widget, Mac menu card, Mac widgets); TalkBack / VoiceOver sentences for the shape, slots, badges, floor line (`contracts/graph/spoken`); motion: the number counts, the fill eases, ring ↔ square morphs, a slot entering / leaving (springs on the Mac, Material motion on Android), off under reduced motion | — | `CardLayoutTest`, `LayoutTests` (also in Spanish), `FreshnessFixtureTest` / `-graphselftest` with old pump data; spoken fixtures | every surface passes the layout rules with a pump; screen readers read one sentence per element | G1–G6 |

### S · Settings and app surfaces

| # | Goal | Touches | Tests | Accept | Needs |
|---|---|---|---|---|---|
| **S1** | **The settings schema and its plumbing:** `pump.shape` (drop / cookie, not mirrored), `pump.rateCorrections` (bool, on), `pump.rateWindow` (15 / 30 / 60, 30), `pump.rateFull` (usual / fixed) + `pump.rateFixed` (u/h, step 0.05, 0.05–30), the badge format, mode names, the floor line's icons (all + per kind), bands per state, insulin flowing, the mute-line default for pump users, time in automation as a metric kind, active insulin on the chip / status bar / menu bar; `mirror` per [50](50-pump-users.md) "Settings"; the renderer reads them through its config | `contracts/settings/settings.json` (a `pump` section), `tools/settings/gen.py` output on both apps; `GraphConfig` / `GraphSettings` (Android), the Mac's equivalent; the wire keys in `PROTOCOL-v2.md` for mirrored rows | `SettingsSchemaTest`, `SettingsSchemaTests` | both SettingsSpec files regenerate cleanly; changing each setting changes the card on both apps | G2–G6 |
| **S2** | **The settings pages and the setup question:** Settings › Pump (Shape tiles drawn by the renderer with the "How to read it" grid; *Automatic corrections* hidden where the source can't separate; *Time counted*; *Full at* with her usual and the pump's maximum or "the source doesn't send it", pre-filled with twice usual, each option previewing her shape); Chart rows; first-run *Do you use an insulin pump?* setting the pump defaults (mute line off, bands) | `:feature:settings` (SettingsLib SPA), `:feature:sharing` (setup), Mac `SukraraApp` settings and first run | settings golden tests (`*GoldenTest`); Mac snap scenes | every row reachable with TalkBack / VoiceOver; the previews come from the renderer | S1 |
| **S3** | **Parts flows:** *Sets I use* (one row from the pump's maker; types with lengths; *A new set is*); set reminders (the sensor's reminder list reused; default 20:00 the evening it's due, once more the next evening); *Changed now* (the reminder's action, the set's page with chips and undo, *Add treatment* › *Set changed*, the Mac menu, a writer follower); the reservoir-jump prompt; the *Set changed* treatment kind with its type and length (uploads to Nightscout as `Site Change`); the Pump page (tap a badge or the shape: parts, the source, what active insulin counts) | `contracts/treatments/SPEC.md` (the kind) + `formats.json` treatment version 2 (both apps), `:feature:treatments`, `:feature:home`, `:monitor` (reminders), Mac `SukraraApp`; strings | treatment format tests (`FormatsTest`, `FormatsTests`), reminder tests, `StringsParityTest` | a change logged on Android shows the same badge on the Mac and a follower; a reservoir-only change keeps the set's clock | A3, G6, S1 |
| **S4** | **Treatments for pump users:** pump boluses read-only (generalise MiniMed's *From your pump*), delivered of programmed, unconfirmed; automatic doses never rows (a grouped run per stretch); *Pen (pump off)* replaces *Rapid insulin* in *Add treatment* while a pump is linked (with its note); extended boluses as one entry with the slow part | `:feature:treatments`, `:core:data` treatments, Mac treatment window; `contracts/treatments` cases | treatment list goldens; contract cases | nothing is counted twice; read-only entries show a lock, never edit / delete | A3, S3 |
| **S5** | **Live Update and glance text:** Android 17 MetricStyle "A" (glucose; active insulin labelled with its rate; slot 2 as `TimeDifference.forTimer` / `forStopwatch` with phrase labels; `FORMAT_CHRONOMETER` from 1 h, Android's own timer only); semantic colours; Android 16's line ("124 → · 2.4u", a second line only for a special state); the chip / status bar / Mac menu bar with active insulin as a setting ("124 2.4u") | `:monitor` `LiveNotification.kt`, `notify/LiveNotificationContent.kt`, `notify/MetricRoom.kt`; `GlucoseCard.slotTexts`; Mac `StatusItem/MenubarTitle.swift`; surfaces `notification-text`, `menubar-title` | `MetricLabelFitTest` (every new label, en / es), `MetricRoomTest`, notification goldens; the menu bar title tests | on the Android 17 and 16 emulators every state of [50](50-pump-users.md) "Live Update" shows as specified (QA Q34); no app-side ticking | G2, S1 |

### L · Alerts (scenarios first; never change an existing scenario's expectations without the owner's OK)

| # | Goal | Touches | Tests | Accept | Needs |
|---|---|---|---|---|---|
| **L1** | **Automatic doses never quiet alerts; *Take insulin* hidden while the pump is automatic** (pump boluses she gave still quiet highs) | `contracts/alerts/SPEC.md`, new scenarios in `contracts/alerts/scenarios`, `contracts/graph/status.json`; Android `:core:alerts`, Mac `SukraraAlerts`, `CardAlertsMapping` | `AlertScenarioTest`, `AlertsTests`, `StatusFixtureTests` | new scenarios only; existing ones unchanged and green | A1 |
| **L2** | **Alert sources** ([#290](https://github.com/mauriciabad/sukrara/issues/290)): the setup wizard's pump step, Settings › Alerts › *Alert sources* (pump / official app / Sukrara / a mix), presets per mix, a one-time home banner when a pump is linked after setup, a button opening the other app's alert settings (Android) | `contracts/alerts/SPEC.md` (presets), settings schema, `:feature:settings`, `:feature:sharing`, `:feature:home` banners; Mac settings | scenarios per preset; banner tests | every preset's effect is a scenario; the banner shows once and has its exits | L1, S2 |
| **L3** | **Prompts** ([#293](https://github.com/mauriciabad/sukrara/issues/293)): the unexplained-high checklist (site, tubing, ketones; never a dose; can be turned off), the sensor-and-set-same-day hint (silent), the new-time-zone prompt | `contracts/alerts/SPEC.md` + scenarios; `:core:alerts`, `:monitor`; Mac `SukraraAlerts` | scenarios for the trigger (a high not falling after insulin, set past day 1) | the prompt never suggests a dose; it can be turned off from the notification and Settings | L1, S3 |

### P · The protocol

| # | Goal | Touches | Tests | Accept | Needs |
|---|---|---|---|---|---|
| **P1** | **Sharing version 4:** the replaceable `pump` event (model family, source, where the algorithm runs, time; active insulin {amount, time, counts}; automation and delivery; the temporary mode; parts with times; **the reported basal rate {u/h, t} and her usual**), delivery and active-insulin rows in the hour chunks (history requests, backfill, the Bluetooth backlog), mode and part entries; followers render the pump card; mirrored settings | `contracts/protocol/PROTOCOL-v2.md`, `contracts/apps/formats.json` (sharing 3 → 4), `:core:protocol`, Mac `SukraraShare/Protocol`; follower views | `FormatsTest`, `FormatsTests`, protocol vectors; a follower over a local relay (QA Q22) | a follower on either app shows the wearer's pump card, struck separately when old; an older app names the app to update | A3, G7 |
| **P2** | **Pump alarms for followers**: new alert kinds through the alert event (delivery stopped, occlusion, insulin low / empty, battery, automation exit…), fire and clear; only delivery stopped, flow blocked and no insulin sound by default; never re-rung on the wearer | `contracts/alerts/SPEC.md`, `copy.json`, scenarios; Following settings | `AlertScenarioTest`, `AlertsTests` | defaults as [50](50-pump-users.md); a follower can turn each kind on or off | P1, L1 |
| **P3** | **The Garmin watch payload:** active insulin with its age and the mode; amounts exactly as dosed ([#298](https://github.com/mauriciabad/sukrara/issues/298)); no phone paths on the watch | `contracts/watchface/payload` (version 6 → 7, the Connect IQ apps first), `formats.json`, `:integrations` garmin, `apps/garmin` | `GarminAppsTest`, `apps/garmin/tools/link_cases.py --check`, the simulator | the watch shows "2.4u" struck when stale | P1 |

The OGS draft's `x_pump` / `delivery` / `mode` / `part` records ([53](53-more-pumps.md) §5.3, [#196](https://github.com/mauriciabad/sukrara/issues/196))
follow P1 as their own round.

### H · Help and guides

| # | Goal | Touches | Accept | Needs |
|---|---|---|---|---|
| **H1** | **A guide to every mark** ([#303](https://github.com/mauriciabad/sukrara/issues/303)): the inventory in the issue, the rules (ring ends, square doesn't; the fill is active insulin; an octagon is not normal; pills only for actions; colours never alone), drawn by the renderer; a new-user banner like the existing suggestions | `:feature:home` (banner), a guide screen on both apps, the website's Features page | reachable from Settings and the banner; every picture from the renderer, light and dark | G7, S2 |

### I · Integrations (last, in this order)

Each adds its source to `contracts/sources` (what it declares, its capabilities for A2), fixtures from the uploaders'
own documented samples, a QA walk, and the README / website lines for what it reaches.

| # | Goal | Touches | Tests | Accept | Needs |
|---|---|---|---|---|---|
| **I1** | **Nightscout** (both apps): `devicestatus` (newest per device), the uploader told apart (AAPS, Trio, Loop, OpenAPS, tconnectsync, else generic), mapped per [53](53-more-pumps.md) §3.1 into status, with each part's own time; treatments: SMBs / automatic boluses → automatic doses, `Temp Basal` and suspends → delivery, `OpenAPS Offline`, `Temporary Target`, `Temporary Override`, `Profile Switch`, `Exercise` / `Sleep` → modes, `Site Change` / `Insulin Change` / `Pump Battery Change` → parts; Omnipod's reservoir rule; unknown is "unknown", never a guess | `contracts/sources/nightscout/` (new `devicestatus.json`, `treatments.json` cases), Android `:core:data` / `:integrations`, Mac `SukraraCore/Nightscout/`; README, website, `changes/pump-users.md` | fixtures: AAPS's documented sample, Loop's and Trio's models, a tconnectsync and a Glooko upload; QA against a throwaway test site | a Loop, an AAPS and a Trio fixture each draw the full pump card on both apps | all of A, G, S1, S2, L1 |
| **I2** | **MiniMed** (the existing source of [51](51-minimed-source.md): one `SourceKind.MiniMed`, MiniMed Mobile's notification + CareLink, read-only pump entries, the pump's clock anchoring with pins and ids by time in `contracts/sources/carelink/clock.json`, all built; reuse, don't rebuild): the parsed `PumpSnapshot` / `CareLinkPump` into the model; CareLink's `AUTO_BASAL_DELIVERY` and `AUTOCORRECTION` into automatic doses; SmartGuard / Safe Basal / suspends / temp target into modes (stamps through the same clock anchoring); reservoir, batteries, sensor; the pump's alerts from MiniMed Mobile's *Pump Notifications* channel ([#288](https://github.com/mauriciabad/sukrara/issues/288), the same listener); **the trend follows the pump** ([#289](https://github.com/mauriciabad/sukrara/issues/289), a `contracts/trend` change, both apps; the pump's arrow style already landed with #295) | `:integrations` `minimed/`, `:core:data` `carelink/`, Mac `SukraraCore/CareLink/`, `contracts/sources/minimed`, `contracts/sources/carelink`, `contracts/trend` | `MiniMedSourceTest`, CareLink parse tests, trend cases | the fake CareLink (`tools/carelink-probe/fake.py`) and the debug MiniMed notification draw the 780G card | I1 |
| **I3** | **AAPS's local broadcast** (Android): the manifest receiver, its extras, `progressPercent` for a live bolus, ranked above Nightscout for the same AAPS | `:integrations`; `tools/check/allow.json` if needed | broadcast parse tests | a live bolus fills in the shape | I1 |
| **I4** | **Official apps' notifications** ([#292](https://github.com/mauriciabad/sukrara/issues/292)): Omnipod 5, CamAPS FX / mylife Loop, read by view id in every language, the app version recorded, *the app changed* when it stops matching | `:integrations` (the MiniMed reader's pattern) | reader.json from Omnipod 5 4.1.0's resources | **Omnipod 5 built (Android, 2026-12-14, the owner's call), unverified until a real post**; CamAPS FX waits for a capture | I1 |
| **I5** | **Medtrum EasyView** (both): the follower login, status every 60–120 s with backoff, codes mapped, `remainingTime` as the patch badge | `:core:data`, Mac `SukraraShare`; `allow.json` `network_ok` | fixtures from the HA integration's codes | **built; not shown since 2026-12-16** until Sukrara asks whose pump the account follows ([44](44-external-sources.md#whose-pump)) | I1 |
| **I6** | **Tandem Source** (both): history only, opt-in, the terms and the delay said before linking, browser sign-in; feeds *Bring your history back*. **Built (Android); the owner chose to ship it with the warning (2026-12-14)** despite Tandem's terms and the borrowed client id (Risks) | as I5 | fixtures from tconnectsync's event models | never presented as live | I1 |
| **I7** | **Tidepool import**: `basal`, `bolus` subtypes, `deviceEvent`, `pumpStatus` in the existing import ([27](27-tidepool.md)) | `:integrations` history | import cases | — | A3 |

Glooko is not planned: only through a partnership, never a login that impersonates its app.

## Parallel lanes

- A1 → A2 → A3 in sequence; G0 can run beside A1.
- G1 after A1; then G2 and G3 in parallel; G4 after G3; G5 and G6 in parallel after G3; G7 last.
- S1 after G2–G6; S2, S5 and L1 in parallel after S1; S3 → S4; L2, L3 after their needs.
- P1 after A3 and G7; P2 and P3 after P1. H1 after G7 and S2.
- I1 after A, G, S1, S2, L1; I2 next; I3, I4 (Omnipod 5), I5, I6, I7 in any order; CamAPS FX waits for a capture.
- G2b after G2 and G3 (the floor stretch).

## Risks and unverified facts

| Risk or unverified | What to do |
|---|---|
| **Tandem Source's terms and sign-in** (I6): Tandem's [terms of use](https://www.tandemdiabetes.com/legal/terms-of-use) forbid "unauthorized third-party applications", bots and scraping; the sign-in borrows Tandem Source's own web client id and redirect, which is a login that presents itself as Tandem's site, the reason Glooko isn't planned | the owner chose to ship it with the warning (2026-12-14, [#309](https://github.com/mauriciabad/sukrara/issues/309)): the note before sign-in says Tandem's terms don't allow other apps and Tandem could block the account; a partnership or Tandem's own API would remove both problems |
| **Tandem `maxBasalRate`** (Tandem Source `LID_BASAL_RATE_CHANGE`): the user's setting or Control-IQ's computed cap | read tconnectsync / pumpX2 and a real log before showing it as "Pump maximum" in *Full at*; until then say the source doesn't send it |
| **Medtrum's automatic boluses**: whether EasyView marks them | hide *Automatic corrections* for Medtrum (capability off) until a real sample shows the flag |
| **Always-on display**: the Live Update on AOD is unproven (the emulator has none) | QA on a real Pixel; nothing in the design depends on it |
| **Android 17.1** draws metric values wider; the chronometer may be cut from 10 h | measure at run time (`MetricRoom`); insulin never gives way; QA on 17.1 when available |
| Samsung's Now Bar differs | QA on a Samsung when available |
| 780G active insulin includes auto corrections only by inference | the Pump page says "boluses (including automatic corrections)" only once CareLink confirms; otherwise "boluses" |
| CareLink's live feed may not carry set-change events | the reservoir-jump prompt and *Changed now* cover it |
| Omnipod 5's notification in other languages and states | I4 waits for captures |
| Loop's open loop in Nightscout; Control-IQ state through tconnectsync | "unknown" rather than a guess (I1) |
| Blend modes differ between Compose and Core Graphics | G4's pixel cases with a tolerance; a plain tint is the fallback |
| Amber (more insulin) sits near high glucose and carbs | the owner's pick; the rocket and words carry it; check colour-blind simulations in G4 |
| Negative active insulin on the area (loops only) | not designed: draw the area from 0 and keep the minus in the number; ask the owner with a picture if a loop user needs more |
| A Room bump would wipe history | none: the pump stores have a database of their own (A3) |
| Sharing v4 and treatment v2 need both apps released together | `tools/formats/release_check.py`; one release round |
| Follower pump alarms near the FDA's CGM secondary-alarm rules | only the three decided kinds sound by default |
