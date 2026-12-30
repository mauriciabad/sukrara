# 64 · Feature parity: no feature forgotten on one app

2026-12-24. A working draft: the registry, the check and its self-tests are in the tree; the check only **notes** until
`tools/check/features-strict` exists (*Turning it on*).

## The answer

- **One registry**, [`contracts/features/features.json`](../contracts/features/features.json): one line per feature a person would ask
  "does it do X?" about (123 today), and what each platform says: `yes`, `as: <its form there>`, `part: <what is missing> #issue`,
  `todo #issue`, `no: <why, on purpose>` or `ask: <what nobody has decided>`. How a feature behaves stays in `docs/FEATURES.md`.
- **One check**, `parity-features`, asks at the two moments a feature gets lost: when something new appears (a FEATURES.md section, a
  Features page tile, a setting, surface, source or pump that no feature has) and when one app changes a feature another app has too
  (the change file names its `features`; the app left out is answered in one line).
- **A platform far behind makes no noise.** `"stage": "building"` (iPhone, Apple Watch, Windows): a feature that says nothing is
  *not there yet*. It is counted, never an error. From `"stage": "out"` every line has to say it, so an app can't be released with
  silent gaps.
- A new feature costs **one line in the registry and one in its change file**. Adding a platform costs one line.
- Replayed over the last 100 commits: 2 questions about new things, both right; 5 about the other app, 3 fair and 2 pointless.

```
$ python3 tools/features/features.py        # 2026-12-25
              has  finish  build  decide  on purpose
Android       100       0      2       0           0   of 102
Mac            61       1      2       6          32   of 102
iPhone         32      22     39       2           7   of 102, being built
Windows        60       1      3       6          32   of 102, being built
Garmin         18       2      2       0           0   of 22
Apple Watch     0       0     20       0           2   of 22, being built
```

*To decide* on a platform being built = the one it is measured against (`like`: iPhone ↔ Android, Windows ↔ Mac, Apple Watch ↔ Garmin)
hasn't got it either. `features.py gaps iphone` lists them, `matrix [text]` shows the table, `issues` finds values whose issue is closed.

## How features drifted so far

| # | What happened | What catches it now |
|---|---|---|
| 1 | Garmin: a value turns old after 5 min whatever the source; the phone and the Mac changed on 12-13, [#296](https://github.com/mauriciabad/sukrara/issues/296); Garmin since 12-26, [#418](https://github.com/mauriciabad/sukrara/issues/418) | question to Garmin (`wrist` link) |
| 2 | Report over 90 days on Android and the Mac 12-13, Garmin still 30, #301 open | the same |
| 3 | CareLink's 90 days by themselves: Android 12-13, Mac open (#305) | question to the Mac |
| 4 | Help and feedback: Android 12-17, Mac open (#335) | a new section and tile need a line; the Mac has to say `todo #335` |
| 5 | Clock set back: fixed on Android 12-23, a Mac case left (#382) | question to the Mac |
| 6 | Another person's history: fixed on the Mac 12-23, Android's half open (#323) | question to Android |
| 7 | *No data* for a source that never answers: the Mac (#353) and Android (#354) found apart | question to the other app |
| 8 | Mac reopens after a crash only since 12-23 (#321); Android always came back | only the first filling of the registry |
| 9 | Mac: no reason for "No readings yet" (#72), setup without the No data row (#107), panes not built (#64), for two weeks in autumn | `part: … #issue`, counted |
| 10 | Which sensor you wear, drawn: Android 12-16; the Mac has the code, "its pages don't show them yet", no issue | found by filling the registry |
| 11 | Mac Import history: FEATURES.md says a follower needs none, `contracts/README.md` says "not yet" | the same (`ask`) |
| 12 | Followers on Android never got set changes, 12-14 to 12-23 | **not caught**: everybody believed `yes`. A shared case did (`treatments/received.json`) |
| 13 | Android's cards never showed treatment quiet times, as the Mac's did (#151) | **not caught**, same reason |
| 14 | The Mac wrote decimals its own way, unlike Android (#342) | **not caught** before; the fix would have asked |

So there are two kinds: *nobody asked* (1–11) and *believed done, wasn't* (12–14). This registry is for the first. Shared fixtures
are for the second, and stay.

## What others do

| Who | How | Works / rots |
|---|---|---|
| [MDN browser-compat-data](https://github.com/mdn/browser-compat-data/blob/main/schemas/compat-data-schema.md) | one entry per feature × browser; `partial_implementation` requires a note; `impl_url` links the bug | the model for the values here. An absent browser means "no information": here it means "not there" |
| [rackoon PR 18](https://github.com/bgallagher/rackoon/pull/18) (small, 2026) | `spec/features.json`, `done` / `planned` / `na` with a reason; CI fails if a test named by a `done` didn't pass | the nearest design. Tests prove logic, not that a person can reach the feature |
| [Rust's tidy](https://github.com/rust-lang/rust/blob/main/src/tools/tidy/src/features.rs) | an unstable language feature without a tracking issue or a gate test fails | the model for "`todo` / `part` needs its issue" |
| [Chromium flags](https://chromium.googlesource.com/chromium/src/+/HEAD/docs/flag_ownership.md) | every flag has an owner and expires; never expiring needs a written reason | time limits suit flags; a gap that expires only blocks unrelated work |
| [Matrix spec, feature profiles](https://spec.matrix.org/latest/client-server-api/#feature-profiles) | module × kind of client, Required / Optional | says what is owed, not who has it |
| [Home Assistant](https://companion.home-assistant.io/docs/core/) | a table and logos by hand in the docs | useful to people; the page still says "eventually most features will be supported" beside a long table |
| [Element X](https://github.com/element-hq/element-x-ios/blob/develop/CONTRIBUTING.md) | a policy ("need to have feature parity"), requests in one shared repository | nothing checks it |
| [Bitwarden](https://contributing.bitwarden.com/architecture/sdk/) | shared Rust SDK under thin apps | prevents different logic, not a missing screen |
| Signal | no public matrix found; users ask in the [forum](https://community.signalusers.org/t/notification-profiles-on-all-platforms/57878) | gaps are found by users |

For agents, a check beats a document: OpenAI's team writes [lint messages as repair instructions](https://openai.com/index/harness-engineering/)
because a large instruction file "rots instantly". So every message here is the text to paste, with the choices.
(Read through summaries of these pages, not every source file.)

## Designs compared

| | A. Status lines in FEATURES.md | B. Registry alone | C. Answers in the change file alone | **B + C (built)** |
|---|---|---|---|---|
| New feature | only if it gets a section; sections hold 1 to 30 features | yes | yes, then forgotten once released | yes |
| Changed feature | no | no | yes | yes |
| Count of what is missing | rough | yes | no | yes |
| Cost | edits in 6,700 lines of prose, conflicts | one line | one line | two lines |

An issue per platform was dropped: it can't be checked offline, and 100 iPhone issues are noise. Issues are only for what an app
people use lacks.

## Using it

| Case | Do |
|---|---|
| **New feature on one app** | A line in `features.json`: every platform that is `out` says something. `features: [its.id]` in the change file |
| **Change to a feature** | `features: [log.list]` in the change file. If another app has it and isn't in `apps`, one of: change it there too · `"mac": "part: <what> #123"` in the registry · `not-mac: <why>` in the change file |
| **On purpose on one app** | `"mac": "no: a Mac has no NFC"`. Never asked again |
| **Another form there** | `"iphone": "as: a Live Activity in the Dynamic Island"`. Asked about new things, not about fixes: a chip's bug isn't a menu bar's |
| **Planned, not built** | `"todo: Android Auto #366"`: blocks nothing, stays in the count. In an app being built, say nothing, or `"todo: as <its form>"` to keep the idea |
| **Nobody knows** | `"ask: <the question>"`: counted under *to decide*, for the owner |
| **Built on the iPhone** | Its value becomes `yes` / `as:` / `part:` in the same change. A change file that names an app whose value says it hasn't got the feature fails, so the registry can't lag; a value that turns to `yes` without a file of that app fails too (`Registry-fix: <reason>` when only correcting) |
| **Watches** | A family of their own: Garmin ↔ Apple Watch ↔ Wear OS. A phone feature whose rule or numbers a watch repeats names it in `wrist` (three do: old values, mute, the report) |
| **Wearer and follower** | `who`. A feature that differs by role is two (`share.invite`, `follow.join`) |
| **A new platform** | One line in `platforms` with `building` and `like`. When people use it: `out`, and the check lists every line that still says nothing |
| **Release of one app** | Nothing blocks. Proposed: `release.py` prints that app's *finish* and *decide* lists |

The other registries stay the only place for their facts. A feature claims them by pattern (`"settings": ["pens.*"]`, the most exact
claim wins), so a new `pens.x` needs no edit and a new family of settings asks where it belongs. It also compares: a setting, surface
or source that exists on a platform whose feature says `no` fails. Alerts stay with their scenarios.

**Website and store texts.** Checked: every tile of the Features page belongs to a feature. Not built: `FeatureTile` could take
`feature="log.pens"` and draw the platforms from this file (as the page already imports `guide.json`), which replaces the "On Android."
written by hand. Store texts stay a release check by hand: before an app's text claims something, its value is `yes` or `as:`.

## Numbers

**Filling it.** Statuses came from FEATURES.md, README and the settings' own reasons. I checked 42 against the code (30 Mac, 7 Garmin,
5 Android): 41 were as written. The other (`sensor.drawn` on the Mac) was my guess from a heading; the text under it was right. The
documents contradict each other once (row 11). The reasons after `no:` are mostly my wording: **the 31 on the Mac deserve one read by
the owner.** The two iPhone `no` and eight `todo: as …` are proposals until docs/61.

**Replay**, today's registry over history. The change files had no `features`, so I assigned them by title and commit message.

| | Last 100 commits | Since change files exist (11-23) |
|---|---|---|
| New section, tile, setting, surface, source, pump without a feature | 2 commits, both right (Dexcom Share) | 56 commits since 11-18 in the last 400 that touched those files; about 5 were only renames |
| Change files added | in 18 commits | 202 files in 178 commits |
| Questions, a day's changes judged together as a push is | 5 | 38 |
| · something really was missing there | 0 | 8 |
| · fair, one line answers it ("Android already does") | 3 | 16 |
| · pointless | 2 | 12 (6 % of the files) |
| · an effect of using today's registry on the past | 0 | 2 |

The first version asked 84 times, counted per commit; now 51. What went: asking a watch about every new thing on the phone (18, of which
2 mattered) and asking about fixes to forms of their own. It was tuned on the same history it is measured on, and I judged the
answers, so expect somewhat worse.

## What it can't catch

- **A `yes` that isn't true** (12–14 above). Shared fixtures and QA do. For the iPhone: `yes` only after its FEATURES.md section was walked on it.
- A change nobody wrote a change file for, while the check is off: `changes` only notes that. With the switch on it fails (or needs `Changes-skip: <reason>`), since without the file
  nobody is asked about the other apps.
- The wrong feature named, or a new one hidden in an old id. `features: []` is allowed, and visible in review.
- Something new inside an old section or under an old settings pattern, without a tile or a `kind: feature` file.
- Whether the reason after `no:` or `not-mac:` is good.
- What Android changes while the iPhone's part is being built on another branch: read the section again before setting `yes`.

## Beside the Windows port's `twins`

`twins` (each Mac Swift file → its C# port) and this registry catch different mistakes, so keep both. Twins sees "this Mac file changed
and its port didn't", also in a refactor no person notices; it can't see what began on Android or what a person can't reach. The
registry is the reverse. To avoid saying things twice: Windows' status and "on purpose" reasons live here, and a pending twin names
a feature id instead of a FEATURES.md section. A twins map is only worth it for ports made file by file. Android ↔ Mac isn't one
(parity.json groups do it), an iPhone that shares the Mac's Swift packages needs none, and each file that becomes shared code leaves it.

## Edits to the existing rules (not applied)

With the registry:

1. The waiting change files (48) get their `features` and 12 answers, and the switch goes on:
   `python3 ~/sukrara-backups/ios-foundation/parity/land.py <clone>` (tried on a throwaway commit: no failure left).
2. `CLAUDE.md`: a rule after *`docs/FEATURES.md` is the behaviour catalog*: "**Every feature says which app has it**
   (`contracts/features/features.json`, docs/64) … *(check `parity-features`)*"; in *Releases*, the change file's `features`; in the first paragraph,
   the trailer `Registry-fix`.
3. `changes/README.md` and `docs/DEVELOPMENT.md` › *Change files*: `features` and `not-<platform>`. `contracts/README.md`: a row for the registry.

With the first iPhone code (platform ids as in the registry: `iphone`, `applewatch`, `windows`). **4 to 10 are done for the iPhone**
(2026-12-25), and differ in three things: an `iphone` place in `settings.json` means that a person can set it there, and what has none
needs no reason of its own (its feature says it), so `only` stays between Android and the Mac; platforms in `surfaces.json` may share one
renderer; `parity.json` › `shared` names the Mac files that the iPhone app is built from too, and nothing was renamed to `swift`. 11 is
the owner's. The Apple Watch has none of it yet.

4. `apps.json`: entries with `paths`; then their ids in the registry's `apps`. Until then nothing can say the iPhone has a feature.
5. `settings.json`: a place per platform (`"iphone": {"store", "key"}`). `check_settings` and `gen.py` know only `android`, `mac`, `garmin`, and "on
   one platform" means `len(on) == 1`: make both read the platforms, and **drop `only` where the feature that has the setting already says
   `no:`** (84 rows have an `only` today). `options` › `only` likewise.
6. `surfaces.json`: sections `iphone` and `applewatch` (Live Activity, Dynamic Island, widgets, Lock Screen, complications, watch app). In
   `check_card` the loop `(("android", False), ("mac", True))` becomes a list of platform and language; the Windows session has that edit.
7. `sources.json`: `iphone` in `platforms` and in the miniMed `channels`; a keying table where it differs from Android's.
8. `parity.json`: an iPhone side only where code is **not** shared (docs/63). With the Mac's Swift packages shared, `graph`, `trend`, `alerts`, `alert-spec`,
   `protocol-v2`, `identity`, `treatments`, `export`, `sources`, `pump`, `pump-store`, `nightscout-pump`, `medtrum-pump`, `units`, `durations`, `history-fill`, `settings`
   keep two sides and rename `mac` to `swift`, with the new path if the packages move. `features.code` gets the iPhone's sources. `watchface-link` stays
   Garmin's; an Apple Watch payload gets its own group.
9. `check.py`: `MAC_SOURCES` checks (`cleartext`, `clock`, `trend`, `durations`, `greyed`, `debug`, `format`, `words`, `reused`) over the iPhone's and watch's
   Swift folders. `formats.json`: who speaks each format.
10. `qa.json` and `docs/QA.md`: iPhone and watch sections. `checks.yml` and `tools/ci/changes.py`: their job.
11. `CLAUDE.md`, rules that name only Android and Mac: *formatted code*, *Nothing is greyed*, *Strings*, *Test runs*, *Debug code*, *One graph*, *Settings*.

## Decisions for the owner

1. **Does an unanswered question block, or only remind?** Block (**recommended**: a note is what we had, and rows 1–6 went past it;
   the answer is one line) · remind only.
2. **The Mac's six `ask`**: the day's alerts listed, import history, settings file, sensor drawn, the pump's clock, search in Settings.
   For each: build it (an issue), or on purpose (a reason). Recommended: `sensor.drawn` and `app.search` get issues, since the first is half
   built and the Mac's settings have grown; the other four wait for someone to miss them.

## Not tried

A real branch with several agents adding lines at once: one line per feature keeps conflicts small, but two new lines at the same
place will conflict.
