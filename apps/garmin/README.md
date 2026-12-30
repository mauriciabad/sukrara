# Sukrara on Garmin

Sukrara's Connect IQ apps (Monkey C), each its own app with its own id, store listing, phone push and 5-minute fetch
(the plan and the platform: [docs/47](../../docs/47-garmin-apps.md); the link: [docs/43](../../docs/43-garmin-link.md);
the ids, profiles and fetch paths: [`contracts/watchface/payload/apps.json`](../../contracts/watchface/payload/apps.json)).
Setup, keys, simulator and sideloading: [docs/DEVELOPMENT.md › Garmin](../../docs/DEVELOPMENT.md).

| Folder | What |
|---|---|
| [`aura/`](aura/README.md) | **Sukrara Aura**, the watch face (`watchface`, the round 390 × 390 AMOLED watches) |
| `app/` | **Sukrara**, the watch app (`watch-app`): the glance, the two pages, the one list, logging, mute, its own alert, the background, the four complications. The design's port ([`contracts/watchface/app/SPEC.md`](../../contracts/watchface/app/SPEC.md)), the 390 class so far |
| `field/` | **Sukrara data field** (`datafield`): the value with Aura's sparkline or its arrow in any data-field slot, its own alert, glucose in the activity's file, its own background (the design's port: `contracts/watchface/app/SPEC.md` §9, §14) |
| `sample/` | A sample watch face that reads Sukrara with the SukraraFace barrel, for other developers: the example of [docs/GARMIN-FACES.md](../../docs/GARMIN-FACES.md) (the website's check holds the two equal; CI builds it). Not one of Sukrara's apps: not in `apps.json`, never released. 0BSD, so other faces can copy it (its LICENSE) |
| `sdk/` | **SukraraFace**, the Monkey Barrel any watch face reads Sukrara with ([docs/GARMIN-FACES.md](../../docs/GARMIN-FACES.md)): `source/read` (the payload's rules: version, order, clock lead, `SukraraFace.Reading` at every draw; Sukrara's own apps compile it, below), `source/face` (a face's fetch, storage and reading), `test/` (the cases of `cases.json`, generated, and the barrel's tests). Version = the payload's `v` major; strictly type-checked; 0BSD (its LICENSE) |
| `shared/` | What more than one app needs, compiled into each app that names it (below) |
| `tools/` | The tools every app uses: `link-test.sh`, `link_cases.py`, `icons.py`, `launcher_icons.py`, `verify_prg.sh`, `sideload.py`, `simshot.py`, `fake_phone.py` |
| `fonts/` | Atkinson Hyperlegible Next (OFL), the source of the atlases (`aura/tools/fonts.py`, the big numbers); Roboto Condensed Bold / Roboto (OFL), the references' stand-ins for the watch's system fonts (`tools/watchface/app.js` TYPE) |
| `build.sh` | The one build entry: `build.sh <app> [<mode>]` |

The app and the field run on every watch with API 5 or newer (docs/47 §9: 73 products, every round AMOLED and MIP
size, the Venu Sq 2 and Venu X1), not yet the Instinct 3 Solar / Instinct E (1-bit screens, 32 KB glances and fields).

## Shared

`shared/` is one source tree, split by what an app uses, and each app's `monkey.jungle` names the folders it needs
(`base.sourcePath = source;../shared/link;…`): no barrel (docs/47 §2). The payload's rules are the SukraraFace
barrel's own source, `sdk/source/read`, which every app names the same way (its `sdk/source/face` part is for other
faces only, so no app carries it): one implementation for Sukrara's apps and everyone else's faces (+0.2 KB for the
face against its own copy, 2026-11-22). A folder an app doesn't name never lands in its
build (the face's 128 KB are nearly full, #217: it takes `link` only). Where the apps differ inside a shared file (the
fetch URL, the payload profile), the code carries an annotation per payload profile (`(:face)` for every watch face, `(:app)`, `(:field)`) and
each jungle excludes the others' (`base.excludeAnnotations`), so no app carries another's. The barrel's face-only
functions carry `(:sukraraFace)` (a name no face that uses the barrel has of its own), which the app and the data field
exclude too.

| Folder | What | Used by |
|---|---|---|
| `shared/link/` | **The phone link** (docs/43, `contracts/watchface/payload`): `LinkService` / `LinkBackground` (the background: Sukrara's push to the app's id through Garmin Connect, the 5-minute fetch of the app's path from `127.0.0.1:17582`, the storage hand-off) and `Link` (the newest payload of the app's own profile in storage, the phone's clock lead, the run report the fetch carries, `Link.inputs(now)`: the barrel's `SukraraFace.Reading`) | all |
| `sdk/source/read/` | **The payload's rules** (the SukraraFace barrel's): `SukraraFace.valid`, `replaces` (the order rule), `skewOf`, `text` (LO / HI, mmol/L), `freshness`, `treatment`, and `Reading`, everything a payload says at a watch time | all |
| `shared/input/` | **The input model** of the app's surfaces and the field: `ReadingInput`, filled by `Readings.input(now)` from the stored payload and the watch clock | field (and the app's link tests) |
| `shared/alert/` | `Ring`: what the phone rings, and which kinds are new | app, field |
| `shared/format/` | `Glucose`: the value in the person's unit and the freshness steps (`contracts/graph/freshness`: the age from 90 s, struck once Sukrara says it is old (`SukraraFace.oldAt`), *No readings* from 20 min, no chart from 3 h), on the barrel's `SukraraFace.text` and steps | app, field |
| `shared/plain/` | **The placeholder look**: `PlainModel` (what a surface's layout fills), `PlainLayout.fill` / `line`, `PlainDraw.draw` | the field's and the app's tests (InputTest); not the app itself (the glance's 64 KB load every line of its code) |
| `shared/test/` | The tests (`link/`: `LinkTest`, on the barrel's `sdk/test/cases` (`SukraraFaceCases`, generated by `tools/link_cases.py`) and `sdk/test/inputs`; `input/`: `InputTest`), built into an app by its `link-test.jungle` | |

## One seam

Every surface draws the same way, so the design's port replaces only the drawing:

1. **Input**: one model filled from the stored payload and the watch clock, nothing else (`ReadingInput`; the face's
   is `AuraInput`).
2. **Layout**: `layout(input, w, h, …) → model`, a pure function of the input and the slot (`GlanceLayout`,
   `AppLayout`, `FieldLayout` → `PlainModel`; the face's `AuraModel`).
3. **Draw**: `draw(dc, model)` (`PlainDraw.draw`; the face's `AuraDraw`).

The app follows the reference (`tools/watchface/app.js`) function by function: `AppInput.build` (`AppData.mc`: the
payload and the clock → app.js's input `d`) → a screen pushes its display list (`AppG`) → `AppDraw` paints it, every
text an atlas (`app/tools/fonts.py`: each screen class's in `app/classes/<class>`, each glance scale's in
`app/classes/<class>/g<scale>`, so a glance carries only its own sizes). The screens: `AppGlance.mc` / `AppParts.glance`, `AppView.mc` + `AppScreens.mc`
(page 1, page 2), `AppLists.mc` (the one list), `AppLog.mc` (logging), `AppMute.mc` (mute, Remind less),
`AppAlert.mc` (the app's alert, Aura's sparkline); `SukraraApp.mc` (`AppNav`: the routes in, the alert while open),
`AppService.mc` (the background: the shared link, the complications, Garmin's notification; it keeps the payload
itself and hands the foreground only what came), `GlanceCopy.mc` (the glance's small copy of the payload: the glance
never reads the full one, its 64 KB don't hold it twice), `Outbox.mc`. The widget page's % column is worked out once per
payload in steps, each in a callback of its own (`AppScreens.prepare`): the watchdog counts each callback (docs/47,
*The app on a Descent Mk3 43*).
The field: `field/source/FieldApp.mc` (the field, its alert, the activity's file),
`FieldLayout.mc` (app.js `S.dfSlot` / `S.dfAlert` → `FieldG`, the slot from its size and obscured sides), `FieldG.mc`
(the display list and its painter: Atkinson atlases tinted, the MIP watches' 64 colours and dithers). Each watch builds
its screen class's fonts and table (`field/classes/<class>`, `field/tools/fonts.py` from `field_sizes.js`: the sizes
app.js draws there); a watch without Garmin's enhanced graphics (the Forerunner 255 family, Venu Sq 2, vívoactive 5,
FR 165 / 70, Approach S50, Descent G2, Instinct 3 AMOLED: no tinted bitmap parts) takes `<class>f`, the same sizes as
font resources drawn with drawText. The field's stack is small: keep its call chains short and their locals few.

## Commands

```sh
apps/garmin/build.sh <app> [release]   # <app>: aura, app, field → apps/garmin/bin/{SukraraAura,Sukrara,SukraraField}.prg
apps/garmin/build.sh <app> debug       # with debug code → bin/<Name>-debug.prg
apps/garmin/build.sh sample            # the sample face for other developers → bin/SukraraSample.prg
apps/garmin/build.sh sdk               # the SukraraFace barrel → bin/SukraraFace.barrel (test: its tests' build)
apps/garmin/build.sh <app> export      # the store package (every product) → bin/<Name>.iq; export-beta: the beta id (apps.json)
apps/garmin/build.sh aura cases        # the face's debug case loader (app, field: theirs; CIQ_DEVICE picks the watch)
uv run apps/garmin/field/tools/fonts.py   # the field's fonts per screen class (--check: up to date)
uv run --with pillow --with pyobjc-framework-Quartz apps/garmin/field/tools/field_test.py run DIR   # the field's screens against app.js
uv run --with pillow --with pyobjc-framework-Quartz apps/garmin/app/tools/app_test.py run OUT
                                       # the app's screens in the simulator against the reference (app/tools/app_test.py)
apps/garmin/tools/link-test.sh <app>   # the link's (and the input's) tests in the simulator (build: build only; sdk: the barrel's)
python3 apps/garmin/tools/link_cases.py   # regenerate sdk/test/cases/SukraraFaceCases.mc after cases.json changes
uv run apps/garmin/tools/link_cases.py --check   # …up to date, cases.json against schema.json, the ids and paths
uv run apps/garmin/tools/launcher_icons.py   # the three apps' launcher icons, one per watch size (--check)
python3 apps/garmin/tools/fake_phone.py   # answers the simulator's fetches with a case of cases.json (--app-case N, …)
tools/install.sh watch                 # every app onto the owner's watch (USB)
tools/release/garmin-release.sh <app> <version>   # the store files, signed with the store key
```

In the simulator, `monkeydo bin/Sukrara-debug.prg <watch>` shows the app's glance; the background's first fetch comes
5 minutes after it registers (or Simulation › Background Events), from `fake_phone.py`. A data field runs on its own
(`monkeydo bin/SukraraField-debug.prg <watch>`: one field filling the screen).
