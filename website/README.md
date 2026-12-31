<!-- Sukrara — https://github.com/mauriciabad/sukrara · Copyright (C) 2026 Maurici Abad · SPDX-License-Identifier: GPL-3.0-or-later -->
# sukrara.mauri.app

The website: [Astro](https://astro.build) with [Starlight](https://starlight.astro.build), a static site published on
GitHub Pages by `.github/workflows/website.yml` from `main` (and again when a release is published). Starlight brings
the docs machinery (sidebar, search, English + Spanish routing with fallbacks, dark mode, SEO tags, sitemap, 404); the
site adds only its pages and a few components.

`sukrara.com` and `www.sukrara.com` only redirect here, path and query kept (302, since it may become the main address):
the redirect rule *sukrara.com to sukrara.mauri.app* and two proxied placeholder `A` records (`@`, `www` → `192.0.2.1`)
in that domain's Cloudflare zone. To undo it, delete the rule and both records; links and apps keep `sukrara.mauri.app`.

```sh
cd website
npm ci            # once (Node 24: .node-version)
npm run dev       # http://localhost:4321, live reload, docs/ included
npm run build     # → dist/  (SUKRARA_RELEASE=offline: no GitHub API lookup)
npm run check     # what CI checks on dist/ (below); `node scripts/check.mjs --external` also fetches outside links
```

## Where things are

| Path | What |
|---|---|
| `src/content/docs/*.md(x)` | The pages, English, at their path: `android.mdx` → `/android/`. Spanish: the same file in `es/` → `/es/android/` |
| `../docs/*.md` | The repository's docs, read where they live (`src/lib/repo-docs.ts`): `FEATURES.md` → `/developers/features/`, `09-brand.md` → `/research/09-brand/`, `docs/img` → `/img/`. Written for GitHub; their links are rewritten at build time (other docs → their page, the rest of the repo → GitHub at this commit). A new report appears by itself, in the sidebar and in `/developers/` |
| `src/content/i18n/{en,es}.json` | The components' words (`site.*`): every English key must exist in Spanish, or the build fails |
| `src/components/` | `Download` (the newest release's button, then one row of store-style badges: Google Play / Mac App Store as the stores give them, F-Droid, Obtainium, Homebrew and GitHub drawn to match; Homebrew's copies `brew install …` and shows it to paste into Terminal, as no link can install; *Check it's the real Sukrara*; `app="garmin"`: the face's way to the Garmin page's Get it, Garmin's Connect IQ store badge and the steps; `app="windows"`: an installer per kind of processor, each one's checksum in that same section, *Coming to Windows* until there is a release), `OnWindows` / `WindowsSources` / `VersionBefore` ([Windows](#windows) below), `ConnectIqBadge` (Garmin's store badge, linking the listing), `Screenshot` / `Gallery` (a row of pictures, or an app's pages, small and whole, with their names, each opening large in a dialog that scrolls a long page and goes through them all; it closes with `src/lib/close-dialog.ts`, so with the same motion in every browser), `PictureGrid` (all the ways something can look, each picture with its name and a line: beside it in rows, or under it in a grid; `tall` draws strips of one height at the same size), `Scene` (one picture as wide as the text, with its name and a line; with `narrow`, a phone shows only its side with the glucose, as large as it is), `Logo` / `AppIcon` (brands' marks, apps' icons), `DsIcon` (the Android app's own icons), `Invite` (`/join`), `SoundBoard`, `landing/*` (home page: `Sharing` is the drawing of how a reading travels), `features/*` (the Features page, for people deciding to install and for links shared in communities: every feature worth knowing as a tile, icon, name and one line, grouped; a tile with an app picture shows it in a dialog, so nobody leaves the page; each group a `##` heading the home page's sections link, `/features/#alerts`), `overrides/*` (Starlight's hero, header links, banner, footer, and the sidebar: `SidebarList` is Starlight's list plus pages that are also groups, a group whose first item has `data-group-page`, as Sukrara for Garmin over Sukrara Aura) |
| `src/components/PumpList.astro` | The insulin pumps page's cards (`/pumps/`): each pump, through what, where, how recent, and whether it was tried with a real one. Only what a release has, in the pages' own words; a pump source that changes updates `pumps.mdx`, `es/pumps.mdx` and the repository README's table together |
| `src/components/face-playground/` | Sukrara Aura drawn live by its reference implementation (`tools/watchface/aura.js` and `contracts/watchface/aura/cases.json`, read through `@repo`, never copied). The pages know a face only through `FaceAdapter` (`types.ts`); `aura/` is the only code that knows Aura (its inputs, its parts read from aura.js's markup template, its examples, which are reference cases with words in both languages). `FacePlayground` (the end of `/garmin/aura/`), `FaceTour` (the face living through the made-up day at a fixed 600× in the middle, every part named around it with its icon and a leader line to where it is now, `FaceAdapter.places()` from aura.js's `layout()`; pointing at one shows it alone; narrow, numbers on the screen's ring and the list under the face; its settings to try: each dial alone as a preview, the two sides and the last hours as cards with drawings, switches, the fields; a side's label names what its setting puts there; one ticker drives every face), `PlayBar` + `choices.ts` + `face-ui.css` (the play button and timeline, the setting cards, switches and lists, shared by the tour and the playground), `FaceGallery` (one group of examples, drawn as they come into view; the moving ones share one ticker), `FaceExample` (one example, for a features tile's dialog). Pure and tested (`npm test`): `clock.ts`, `ticker.ts`, `scenarios.ts`, `day/`, `tour-model.ts`, `svg-ids.ts`, `lines.ts`, `aura/places.ts` |
| `src/components/garmin/` | The watch app's and the data field's screens, drawn at build time by their reference renderer (`tools/watchface/app.js`, through `@repo`) as inline SVG in the site's Atkinson: `screens.ts` (each screen: app.js's cfg, or one of a face's examples, with its name and one line in both languages), `WatchScreens` (a row of them, for the Garmin page), `render.ts` (one screen, also for a features tile's dialog: `<FeatureTile watch="glance">`). app.js draws English only, so the Spanish pages show its English words |
| `src/components/pebble/`, `src/lib/pebble.ts` | The Pebble page: `PebbleStage` (both watch faces on the watch a person picks: a whole day, moving, or a moment), `PebbleWatches` (the watch alone, for the app's screens), `PebbleBanners` (what there is for a Pebble, a picture each: the page's opening, and the home page's), `PebbleStory` (a few presses on the watch app, moving, with their steps beside it), `PebbleScreens` (a row of still ones), `PebbleScreen` (also for a features tile: `<FeatureTile pebble={['emery', 'hills-in']}>`), `PebbleStore` and `OnPebble` (what is true once `contracts/watchface/payload/pebble.json` has the store's ids, or the Pebble app's certificate: the pages change by themselves). `screens.json` names each screen, with its words in both languages. Only pictures: nothing here draws a watch ([Pebble](#pebble)) |
| `src/components/face-playground/day/day.json` | The made-up day: 24 hours that loop, made by `node scripts/showcase-day.mjs <Sukrara or LibreView CSV>` from real episodes of the owner's export (a night low, meals, a high and its correction, calm hours; carbs made up where they weren't logged), around a written story (the sensor running out fast and a new one warming up, the phone left behind, a mute, Do Not Disturb for a short night, 23:00–23:45, so the tour shows it without spending a third of its loop on it). Only the JSON is committed, never the export |
| `src/lib/screens.ts` | Every app picture by name, with its alt text in both languages (below) |
| `src/lib/logos.ts`, `src/lib/apps.ts`, `src/assets/logos/` | Other brands' one-colour marks (Android, Apple, GitHub, Nostr…: Simple Icons, CC0) and the icons of the apps and services Sukrara works with (the Android app's own, plus AAPS's); sources in `src/assets/logos/README.md` |
| `src/lib/ds-icons.ts` | The Android app's icons (`apps/android/core/designsystem/src/main/res/drawable/ds_ic_*.xml`: Material Symbols and Sukrara's diabetes icons) as SVG at build time, so the site shows a thing with the icon the app gives it: `<DsIcon name="dia_sensor" />` |
| `src/lib/image-service.ts` | Astro's image service with JPEG XL: every picture is served as JPEG XL, then AVIF, then PNG (never WebP). Sharp resizes; libjxl (WebAssembly, `@jsquash/jxl`) encodes the JPEG XL |
| `src/lib/release.ts`, `src/lib/releases.ts` | Each app's newest GitHub release (each app has its own: the newest carrying the APK / the dmg / the Windows installer), looked up at build time: the download buttons download the file directly and show its version, size and the SHA-256 GitHub recorded; the hero names the versions (the deploy fails without Android's and the Mac's: `SUKRARA_RELEASE=required`; Windows may have none). `releases.ts` is the pure part, tested |
| `src/lib/windows.ts` | Which sources Sukrara for Windows reads so far ([Windows](#windows) below) |
| `src/site.ts` | Domain (from `assets/brand/sukrara/brand.json`), repository, the store listings (`CONNECT_IQ_APP_ID`: Sukrara Aura's Connect IQ listing, a placeholder until its id is known), what a download is checked against (the APK certificate from `tools/release/android-cert.sha256`, the Mac's Developer ID) |
| `src/assets/badges/` | The stores' official badges, black, en / es (Google Play: Google's PNG with its transparent margin trimmed; Mac App Store: Apple's SVG; Connect IQ: Garmin's *Available on the Connect IQ Store* SVG from its [brand assets](https://developer.garmin.com/brand-guidelines/connect-iq/), English only as Garmin gives it). Otherwise unmodified, as their guidelines ask; the trademark lines are in the footer. Not Garmin Connect's *works with* / *download the app* badges: those are for apps that connect to the Garmin Connect APIs |
| `src/styles/theme.css` | The brand on Starlight: the icon's cyan-to-navy gradient, navy greys, the lime "now" dot; Nunito (self-hosted) for headings |
| `src/pages/og/` | Each page's link preview (`/og/<page>.png`), rendered at build time; `src/route-data.ts` sets `og:image` |
| `public/` | Served as is: `appcast.xml` (the Mac update feed, written by `tools/release/mac-release.sh`), `appcast-windows.xml` (Windows', by `tools/release/windows-release.py sign`; empty until its first release), `.well-known/` (App Links, universal links), `sounds/` (the alert sounds as m4a), `robots.txt` |
| `scripts/check.mjs` | The post-build check (below) |

## URLs

`contracts/apps/pages.json` supplies the platform names and order for the Apps sidebar, home page downloads
and footer. Android, Windows and the GitHub version for Mac link from About to each other platform's page.
The Mac App Store build links only to Android. See [Adding a public platform](../docs/DEVELOPMENT.md#adding-a-public-platform).

Keep the URLs the apps and other systems open: `/android/#versions` (Android: Settings › About ›
*About the versions*), `/android/` and `/mac/` (About), `/windows/` (the Windows app, when an update
can't go in place) and `/windows/#back` (*What to do*, on its notice after an update that doesn't watch), `/garmin/` (the face's store
listing), `/pebble/` (the QR code on the watch, the listings) and `/pebble/connect/#<key>` (the plugin), `/privacy` (both apps and the
store listings), `/join#<invite>` (every invite link; App Links and universal links claim `/join`), `/.well-known/*`,
`/appcast.xml` (the SUFeedURL of every installed Mac app), `/appcast-windows.xml` (every installed Windows app). `npm run check` fails when a URL written in the apps' code
doesn't exist on the site.

## Windows

Sukrara for Windows is public. `release.ts` finds the newest release carrying `Sukrara-<version>-x64-Setup.exe`.
Offline checks also exercise the fallback for a build without release information.

- `<OnWindows>` shows the release wording when that installer exists (`slot="before"` otherwise). In a sentence, a space goes before the tag
  and one inside at its end, so it reads well with and without. Never a heading in it: the table of contents would link it.
- **What it doesn't do yet is never named.** A source goes on every page, in both languages, once its line in
  `src/lib/windows.ts` says `true`.
- `SUKRARA_RELEASE=example npm run build` builds the site as it is once every app is out, from made-up releases: look at it and
  run `npm run check` on it before the first release. Never deploy it.

## Pictures

The Android screenshot goldens the site shows, in `src/assets/android` (light + dark, drawn by the app's code from
synthetic data; the card isn't one of them: see the example day below): the goldens
themselves keep only a fingerprint, and recording them (the Goldens workflow, `recordGoldens`) refreshes these copies.
To show another golden, encode its picture from the module's `build/goldens` here once (docs/DEVELOPMENT.md ›
Screenshot goldens).
From where they're already kept: report pictures in `docs/img`, the
Mac renders in `src/assets/mac/{en,es}` (`sukrara-snap`, synthetic data) and the Garmin face's in `src/assets/garmin`. A picture drawn edge to edge on a plain
ground gets a margin of that ground (`ground` in `screens.ts`), so nothing looks cut. The files are lossless WebP
(docs/DEVELOPMENT.md › Pictures; `cwebp`: `brew install webp`). 

**The example day** (`src/assets/showcase` and `src/assets/mac`): one made-up day, told by someone with a pen and by someone
with a pump, for the website, the repository's README and the App Store's screenshots, so every picture tells the same story.
The cards have a clear background (`ground` in `screens.ts` fills it). `sukrara-snap showcase` draws it
(`ShowcaseSnapshots.swift` says what happens in it). Render it again when the card, the panel, the report, Add Treatment or
the widget change visibly, from the repository root:

```sh
cd apps/macos && swift build --product sukrara-snap && SNAP="$(swift build --product sukrara-snap --show-bin-path)/sukrara-snap"
R=$(mktemp -d); "$SNAP" showcase $R/en; "$SNAP" showcase-es $R/es; cd ../..
for l in en es; do for t in light dark; do
  for p in pen-card:showcase/$l/pen-card pump-card:showcase/$l/pump-card pen-panel:mac/$l/panel report:mac/$l/report \
    pen-treatment-add:mac/$l/treatment-add pen-widget:mac/$l/widget; do
    cwebp -quiet -lossless -z 9 $R/$l/${p%%:*}-$t.png -o website/src/assets/${p##*:}-$t.webp
done; done; done; rm -rf $R
```

**Windows** (`src/assets/windows/{en,es}`): the app's own windows living the same example day, as `tools/windows/ui.ps1` pictures
them (`-Open panel`, `home`, `report`, `add`, `settings/taskbar`…, `-Theme light|dark`), cropped to the window. The app has no
twin of `ShowcaseSnapshots.swift` yet, so they came from a throwaway debug build whose made-up person (`FixtureModel`) was given
that day, at 19:00, with plain window backgrounds: Windows' see-through ones let the PC's own desktop shine in. `panel` has the
floating glucose under it. The language is Windows' own; a .NET startup hook that sets the culture gave the other one.

The glucose on the taskbar (`src/assets/windows/bar`; `winBar…`, `winDesktop` and `winAlert` in `screens.ts`) came from a throwaway
program named `Sukrara.App.Tests`, so that it sees the app's own drawing code: `MenubarTitle.Sample` or the example day through
`MenubarPicture`, `GlancePicture`, `TrayPicture` and `GlancePlace` (which decides the side and how much of it fits, as on a PC), at 1.5
to 4 pixels a point, to lossless WebP with SkiaSharp. The desktop, the other app's window, the taskbar, its apps and Start are plain
shapes and Segoe Fluent Icons: nobody's logo, never a real screen. Draw them again when the value, its arrow, its mini graph or the
icon changes visibly.

- `desktop` has the app's real panel in it: `panel-*.webp`, cut to the panel, where `PanelPlace` opens it. New panel pictures need a new
  one.
- `alert` has the app's own words, buttons and list (`ToastXml`, `AlertText`, `Notifier.Categories`) and its own picture
  (`AlertPicture`). The notification's card around them is drawn: Windows draws the real one.
- The words that show while the mouse rests on the glucose have no picture: Windows draws all of them.

**Android Auto's card** (`src/assets/car/{en,es}`, by day and by night): cut out of the test head unit's screen, made-up glucose, only the card
([docs/58](../docs/58-android-auto.md#the-websites-pictures) says how).

**The settings gallery** (`/gallery/`, a few of its pages on `/android/#settings` and `/mac/#settings`; names, captions
and alt texts in `src/lib/settings-screens.ts`): each page of the apps' settings as one picture from top to bottom,
never cut, synthetic data, in `src/assets/settings/{en,es}` and, the Mac's and Windows' windows,
`src/assets/{mac,windows}/{en,es}/settings-*`.
English pages show English light pictures, Spanish pages Spanish dark ones, in both themes. A page goes in once it has
both. They were cut from the review sheets of the settings redesign (2026-12-17), so most are 300 px wide; draw a page
again when it changes visibly, or to have it sharper (822 px): the gallery tests (`OtherPagesGallery`, `GraphGallery`,
`MetricsGallery`, `PumpGallery`, `SourceGallery`… in `apps/android`) write `*-en-light.png` and `*-es-dark.png` to each
module's `build/outputs/roborazzi`, `sukrara-snap windows` / `windows-es` the Mac's. Cut only the empty foot and encode
with `tools/img/webp.py`; the overview and the large view take the sizes they need from the one file.

Sukrara Aura's pictures (`src/assets/garmin/{en,es}`, synthetic data) are renders of its reference implementation at
640 px without the bezel: the bezel drawing prints Garmin's name, which Garmin allows only with its written
permission, so `Screenshot` puts each screen in a plain dark ring (`round` in `screens.ts`). Render them again when the
face changes visibly (from the repository root):

```sh
for l in en es; do for p in hero:hero grain-high:high glow-low:low lasers-very-high:very-high sparkline:sparkline \
  modes-private-held:private glucose-old:old always-on:always-on night:night; do
  node tools/watchface/build.mjs --case ${p%%:*} --size 640 --cfg "{\"lang\":\"$l\"}" --out website/src/assets/garmin/$l/${p##*:}.webp
done; done
```

<a id="pebble"></a>**Pebble** (`src/assets/pebble/<watch>/<name>.webp`, one pixel a pixel): pictures of the watches' own software, in the colours it draws
(a display is softer, but imitated on a page it only looks tired). The names are in `src/components/pebble/screens.json`, the pictures
come from the folder that the [test of the screens](../apps/pebble/README.md) fills in the emulator:

```sh
uv run apps/pebble/tools/pictures.py <folder>
```

A `<name>-es.png` beside a name shows on the Spanish pages; without it they show the English one. The page gets each as a PNG of three pixels
for one (`src/pages/pebble/shots/`), so that they stay sharp at any size.

<a id="pebble-films"></a>**Pebble, moving, and the banners**: from the screens of one made-up day, which the emulator draws once
([docs/20 › The listings](../docs/20-publishing.md); `<folder>/<app>/<watch>/<name>.png`), one script makes both, in each language:

```sh
uv run website/scripts/pebble-art.py <folder> [films|banners]
```

- *Films* (`src/assets/pebble-moving/<watch>/<name>.webp`, lossless; what is in one, in what order and for how long: `moving` in `screens.json`). The page
  gets each packed (`src/components/pebble/pack.ts`: every pixel exact, smaller than a video) and plays it on a canvas (`film.ts`): only
  while it is in sight, one at a time, with a button that stops it; with *reduce motion* or *save data* only when asked. Without it stands its first frame.
- *Banners* (`src/assets/pebble-banners/<en|es>/`): the store's, without their words, which are the page's own text (`banners` in
  `screens.json`). `preview.webp` keeps them: it is the Pebble page's link preview (`src/pages/og/`).

Never a person's data or a real phone's screenshot (CLAUDE.md). A picture is shown by name: `<Screenshot name="card"
width={360} />` shows the light or dark one with the viewer's theme, as JPEG XL (Chrome 155+, Firefox 158+, Safari
17+), else AVIF, else PNG.

## Languages

English and Spanish (Spain, *tú*, the apps' own words: *hidratos*, *Ajustes*, *seguidores*). Every page for people
using the apps has both; the developers' pages and reports are English only, and their Spanish URLs show the English
with Starlight's notice. The apps open the English pages; a browser that prefers Spanish gets a one-line hint to the
Spanish page (the × hides it for good). An anchor the apps open (`#versions`) exists on both languages' pages.

A link to another site opens that site in the page's language when it has one: Google Play (`&hl=es`), the App
Store (`/es/`), F-Droid (`/es/`), Homebrew (`brew.sh/es/`), the Connect IQ store (`/es-ES/`). `src/site.ts` builds those links from the page's language;
`npm run check` fails on a Spanish page that links one of them in English, or the other way round (`LOCALIZED` in
`scripts/check.mjs`: add a site there when a page starts linking one that has pages per language).

## What `npm run check` fails on

Every internal link and picture of every page leads to a file of the build, with its `#anchor` on the target page;
every `https://sukrara.mauri.app/…` the apps' code opens exists; `assetlinks.json` names the release key
(`tools/release/android-cert.sha256`); `apple-app-site-association` gives `/join` to the Mac app; the Mac's appcast has a
release, and every item of Windows' (none until its first release) its version, processor, package and signature; the sitemap, `robots.txt`, favicon and 404 exist; every link to a site with pages per language opens the
page's language (above). CI (`checks.yml`, job `website`) builds, checks and runs `npm test` on every change to
`website/`, `docs/`, `assets/`, `contracts/`, `apps/` or `tools/watchface/`; the deploy runs the same check before
publishing.

## Privacy

The site loads nothing from another host: fonts, search (Pagefind), pictures, logos and badges are its own; no
analytics, no cookies. The download buttons link GitHub. The privacy policy says so (*This website*): keep it true.

## Trust

Windows' installers have no certificate ([docs/66](../docs/66-windows-distribution.md)): their checksums are in *Check it's the real
Sukrara* under the button, closed as everywhere, and `/windows/` says to open it, with what Windows warns about and how to compare
them. The home page's button leads there, not to the file.

Under each download, *Check it's the real Sukrara*: the APK's signing certificate in AppVerifier's format (the same for
the GitHub and the Google Play version; Android refuses an update with another one) and the `apksigner` command, or the
Mac's Developer ID and notarization with the `spctl` command; the file's SHA-256 as GitHub recorded it on upload, with
the commands to compare; `gh release verify-asset` (releases are immutable since 2026-11-15, so GitHub keeps a signed
record of each release's files); the same file on GitHub and the source at its tag.
