# Sukrara's watch payload (version 7)

What the phone sends Sukrara's Connect IQ apps, and what they send back: everything a watch shows from Sukrara
(`../aura/SPEC.md` §3 for the face, `../app/SPEC.md` for the app once designed), decided by Sukrara exactly as the card
and the glucose notification decide it (SPEC ground rule 1). Why it travels the way it does:
[docs/43](../../../docs/43-garmin-link.md) (the face's link) and [docs/47](../../../docs/47-garmin-apps.md) §2, §4, §6
(the apps, their memory, the writes).

| File | What |
|---|---|
| `apps.json` | **the registry**: every Sukrara Connect IQ app, its app id and beta id, its profile, its fetch path, its Connect IQ store listing's id (`store`: the phone and the website link it); the port and the entries path |
| `cases.json` | phone state → exact payload, per profile (`cases` the face, `app`, `field`); what the app makes of it at a given watch time (the freshness step in every profile, with a source every minute and one every 5), the message order rule, versions it ignores; a payload as Garmin's own serializer writes it |
| `entries.json` | entries from the watch: request → the phone's answer → what it stores |
| `undos.json` | *Undo* of an entry the watch logged: request → the phone's answer → the entry its delete removes |
| `mutes.json` | mutes from the watch: request → the phone's answer → the alert runtime's action; `since` in it and in `entries.json` is when the phone made its key |
| `rings.json` | which of the payload's `ring` kinds a watch rings at an age, and which of them are new |
| `packed.json` | the same payload and writes as bytes (*The packed form*, Pebble): what `schema.json` can't say of them, its version, its limits, the requests and answers |
| `packed-cases.json` | the bytes of every case above, generated |
| `pebble.json`, `pebble-source.json` | **the registry** of Sukrara's Pebble apps, and where the plugin for other makers' faces reads: its signed questions and answers, with cases |
| `schema.json` | the payload's JSON Schema (2020-12), one branch per profile; published at its `$id`, [sukrara.mauri.app/schemas/watch-payload.json](https://sukrara.mauri.app/schemas/watch-payload.json) (the website mounts this file) |

Run by `WatchPayloadFixtureTest` (Android `:integrations`: phone → payload for every profile, through the wire format
and back, Garmin's bytes; every payload the phone builds and every case's against `schema.json`, and none of
`versions.ignored`), `GarminLinkTest` (every push and every fetch's answer against `schema.json`), `GarminAppsTest` (the registry against the phone's `GarminApp`), `WatchWritesTest` (the
entries, undo and mute endpoints) and `WatchEntryTest` (`:feature:treatments`: the phone's entry and delete paths), and `LinkTest` (the watch's
shared link, `apps/garmin/tools/link-test.sh <app>`: payload → the face's inputs, each app its own profile), the
SukraraFace barrel's tests (`apps/garmin/tools/link-test.sh sdk`: the same cases the way another face reads them;
`apps/garmin/sdk`, the one implementation of *On the watch* that Sukrara's apps compile too). The cases reach Monkey C
through `apps/garmin/tools/link_cases.py`, whose `--check` also validates them against `schema.json` and holds every
manifest's id and type and every fetch path to `apps.json`; `apps/garmin/build.sh` takes the beta ids from it. Parity group
`watchface-link`.

## The apps

| App | Connect IQ type | Profile | Fetch | Writes |
|---|---|---|---|---|
| **Every watch face**: Sukrara Aura, and any other face (below, *Other watch faces*) | watch face (128 KB, background 64 KB) | `face` | `GET /sukrara/face` | no |
| **Sukrara** | watch app: glance, app, background, complications (app 768 KB, glance and background 64 KB) | `app` | `GET /sukrara/app` | `POST /sukrara/entries`, `POST /sukrara/undo`, `POST /sukrara/mute` |
| **Sukrara data field** | data field (128–256 KB) | `field` | `GET /sukrara/field` | no (a data field has no input) |

Each app is its own Connect IQ app id, so each has its own storage and its own phone messages; a data field can't read
another app's storage or complications (docs/47 §2). So every app gets its own push and makes its own fetch, and
**each profile carries only what that app draws**: the face is nearly full (#217), and the app's glance and background
have 64 KB to decode a message in. **Every watch face gets the one face profile**: Sukrara Aura is one face in
`apps.json`, and a new Sukrara face is one more entry there with profile `face` (its jungle excludes `app` and
`field`); the phone pushes it to every face in the registry Garmin Connect says is installed. There is one watch app
and one data field.

Every app also has a **beta id** (a Connect IQ beta app is a separate id, docs/20-publishing.md). The phone treats the
beta like the public app: a push to whichever of the two Garmin Connect says is installed, the same profile, the same
fetch path.

## How it travels

The same dictionary, two ways (both carry it whole, so either alone keeps the app right):

1. **Push**: a Connect IQ phone-app message through Garmin Connect, on every change (each new reading, a status, a
   treatment, a setting, a ring), to each installed Sukrara app id on each connected watch, each with its own profile.
   Wire format: Garmin's Monkey C serialization (string block `0xABCDABCD`, data block `0xDA7ADA7A`, big-endian;
   Android writes it itself, `MonkeyC`). The app's background wakes on it (`registerForPhoneAppMessageEvent`) and
   hands it on (`Background.exit`, under its ~8 KB; the app profile stays under 5 KB with a full day and 64 entries, `theAppsDayFitsItsBackground`). Every background run
   (push or fetch) also leaves its result in the app's storage (`linkHandoff`, with a run id), picked up at
   the next draw when Garmin doesn't call `onBackgroundData` (#244); the id makes a run count once. Retries and the
   stuck rule (docs/43) hold **per app on each watch**: one app's failed message is sent again without sending the
   others' again.
2. **Fetch**: each app's background asks `GET http://127.0.0.1:17582/<its fetch path>` every 5 minutes (a temporal
   event; Garmin Connect makes the request, plain http only to loopback). The answer is the same profile as JSON,
   **never with `key`**. The port is open only while a watch is known to have any Sukrara app (Garmin Connect says it
   is installed, or a push reached it), loopback only, and the main switch closes it.

The fetch carries the app's own report back as its query, and the version it reads (`v=`, *Versions*) (`apps/garmin/shared/link/Link.mc` `saveReport`, Android `LinkReport.parse`):
`r=<run>_<run>…&d=<readingAt>.<since>`, a run being `<kind>.<at>.<sent>.<readingAt>` (kind `p` a push, `p<n>` a push that took n older waiting messages with it, `f` a fetch,
`e<code>` a failed fetch, `s` appended when it picked it up from storage (Garmin didn't hand it over), `x` appended when it kept the older payload; `at` the watch clock; the last 10, oldest
first) and `d` the reading it draws (its time on the watch clock) and since when. Times only, never a value. The
app adds `&w=<w>`, the watch's id from its last push: the phone answers with that watch's own display settings (a
fetch without `w`, before any push arrived: the one watch with the app, else the phone app's own values). The
phone shows it (*On the watch*) and logs it (`adb logcat -s Sukrara.Garmin`, with each push's app, `sent` and result).

## Profiles

| Key | `face` | `app` | `field` |
|---|---|---|---|
| `v`, `p`, `sent`, `unit`, `bands`, `g`, `st` | ✓ | ✓ | ✓ |
| `hist` | 36 (3 h) | 216 (24 h: every 5 min for 12 h, then every 10; the app zooms 3 / 6 / 12 / 24 h itself, 12 h by default) | 36 (3 h: its sparkline, up to 3 h as the slot's width allows) |
| `ring` | — (a face can't vibrate) | ✓ | ✓ |
| `last`, `pump`, `sensor` | ✓ | ✓ | — |
| `tir` (today) | ✓ | — | — |
| `tx`, `ranges`, `m`, `else`, `ro`, `log`, `ds`, `rep`, `repD` | — | ✓ | — |
| `key`, `w` | — | **push only** | — |

## The payload

Keys are short. Times are **absolute** epoch seconds (32-bit), so the watch keeps every age and countdown right
between messages. Decimals are floats; everything else whole numbers. Amounts are floats (units, or grams), exactly
as dosed (to 0.001 u, contracts/treatments/amounts.json: a MiniMed's 1.725 u stays 1.725; #298).

Every profile:

| Key | Value |
|---|---|
| `v` | `7`. An app of another version reads only what never moves (below, *Versions*); it ignores any other profile and anything that isn't a dictionary with a whole-number `v`, `p` and `sent` |
| `p` | the profile: `face` (every watch face) / `app` / `field` |
| `sent` | the phone's clock when it was built |
| `unit` | `mgdl` / `mmol` (the watch converts: mg/dL ÷ 18.0182, one decimal) |
| `bands` | the person's limits, mg/dL: `[veryLow, low, tight, high, veryHigh, extremelyHigh]` (Sukrara's `Bands`, in order) |
| `g` | the newest reading, or null (none, or not monitoring): `t` its time, `v` mg/dL (39 = LO, 401 = HI), `rate` mg/dL/min, `band` THE trend's band −3…3 (±3 = the doubled arrow), `deg` the arrow's rotation (negative = up); `rate` / `band` / `deg` null without a trend (and always for LO / HI); `old` = when it turns old: from this second it is struck through, without its trend, and rings nothing (`t` + the phone's own step + 1 s, `Freshness.oldAt`: 5 min with a source every minute, up to 8 with one every 5, once its next reading is overdue; `../../graph/freshness/freshness.json` `stale`) |
| `hist` | the profile's number of readings before `g` (above) as one string, oldest first (below, *hist*); `""` without `g` |
| `st` | the pill's status (Sukrara's alert runtime), null = none: `{k: needed, side}`, `{k: taken, side, until}` (quiet after a treatment), `{k: paused, side, until}` (a side muted, or a high falling back into range), `{k: muted, until}` (Mute all); `side` `low` / `high`; `until` −1 = no end |

### `hist`

**The slots.** Slot k, counted back from `g` (1 = the one before it), stands `5k` minutes before `g.t` for k ≤ 144
(12 h), then every 10 minutes: `5 × (144 + 2 × (k − 144))` (slot 216 = 24 h); each holds the reading nearest its time
within 150 s, else none (a gap). Never more points than a chart shows (#255): the app's chart is up to about 355 px
wide (the widest watch), so at each zoom a point is every 2–3 px there (24 h every 10 min, 12 h every 5) or as dense as
the readings come (6 h, 3 h); the face's and the field's sparklines take 3 h every 5 min.

**The string.** A character per slot, oldest first, each one of the 91 from `#` (0x23) to `~` (0x7E) without `\` (none
that JSON or Monkey C escapes), its index i the slot's reading:
- i 0…88: the reading before it (the slot's nearest older reading, across gaps) + (i − 44) mg/dL;
- i 89 (`}`): no reading in this slot;
- i 90 (`~`): the reading on its own in the next two characters, `91 × i₁ + i₂` mg/dL: the first reading always, and
  any more than 44 from the one before (LO 39 and HI 401 as everywhere).

A day of readings is 218 characters (a list of numbers was 1,440 bytes in Garmin's serialization, 5 each; a string
is its bytes plus 3, its reference 5). The phone writes it (Android `WatchHistory.pack`), every watch reads it with
`SukraraFace.readings` (the barrel; `slotMin(k)` its minutes); `cases.json` `hist` checks both ways.

The face and the app:

| Key | Value |
|---|---|
| `last` | the treatment field, null = none: `{t, items: [{k: rapid / carbs, a, t, m}], until, next}`, exactly the card's slot beside the value (Sukrara's one rule, `LastTreatment`: running insulin with the carbs riding along, the one covering the alert, or the newest rapid insulin (4 h) / carbs (3 min per gram, 30 min to 3 h); never long-acting or notes) at `sent`; `t` = its newest item's time; each item's own `t` and `m`, its mute's end (`LastTreatment.Info.until`; −1 = its kind mutes nothing with this phone's rules), so the watch draws the card's double ring at every draw: each kind's share left = `(m − now) / (m − t)`, 0 to 1 (`Info.left`); `until` = when that answer ends with nothing new logged (−1 = no end), `next` = the answer from then on, the same shape (null = none), so the watch moves on by itself with the phone out of reach. The app's follows the card's *Last treatment* as resolved for that watch (`graph.last`, its own value or the app's: off = null); the face's is its own field, always sent |
| `pump` | the insulin pump as the card's pump card has it (docs/54 P3), null = none (no pump source, nothing heard, or not monitoring): `{t, old, lost, iob, m}`: `t` its data's own time (struck apart from glucose); `old` = when it turns old (the card strikes it, "22m ago": `t` + the source's step, `PumpFresh.staleAfterS`), `lost` = when it is lost (the card's "no data": nothing of it on the watch); `iob` its active insulin in units, exact (null = its source sends none: the iLet); `m` its most important state while fresh, the card's first header slot (`PumpSlots`; a bolus going in left out: active insulin covers it), or null: `{k, w, until}`, `k` `stopped` / `pauseOver` / `paused` / `limited` / `manual` / `more` / `less` / `sleep`, `w` the slot's word or value in the phone's language (`Paused`, `Sleep`, `+35%`, a target in her unit, her own name for the mode), `until` its set end (−1 = none). With a pump `last` follows the pump card: never rapid insulin (the pump's active insulin covers it), the meal's carbs riding along take its place (`GlucoseCard.pumpLast`) |
| `sensor` | `{s: none}` (not monitoring: nothing paired) · `{s: warmup, start, ready, hold, end?}` · `{s: active, start?, end?, warn?}` (`warn` = the start of the person's countdown, *Sensor countdown*, default the last 8 h) · `{s: ended}`. `start` (active) and `end` (warm-up) are the sensor's life as the phone's sensor screen has it (the wearer's paired sensor; not on a follower): the face's sensor rail (`../aura/SPEC.md` §6.9b), the app's days left |

The face only:

| Key | Value |
|---|---|
| `tir` | today's time in range on the phone, `{pct, until}` (whole percent, 100 only when every reading was in range; `until` = the end of the phone's day), or null (not enough data: under a quarter of the day so far) |

The app and the data field:

| Key | Value |
|---|---|
| `ring` | what the watch says on the wrist now: what Sukrara's alert runtime rang on this phone **while it was locked** (screen off or the lock screen up) **and still has up there, unseen** (not swiped away, no unlock since; #248, contracts/alerts SPEC §1 "On the wrist": a ring with the phone in the person's hand stays on the phone; an unlock is pushed at once), `[{k, side, relaxed, less}]` in the kinds' order (`very_low`, `low`, `high`, `very_high`, `extremely_high`, `falling_fast`, `rising_fast`, `no_data`; at most one level, one rate and the no-data alert at once), `side` `low` / `high` / `none` (no data); `relaxed` = it reminds less often now (the person's *Remind less*: *Remind as usual* undoes it), `less` = *Remind less* would slow it down (contracts/alerts SPEC "Remind less": the watch offers the button only then); `[]` = nothing to say on the wrist (nothing rings, it rang in the person's hand or was seen since, or not monitoring); `g`, `st` and the colours still say the state. The value it rings about is `g`. A kind that appears is a new alert; one that goes was answered, muted, ended, swiped away or the phone was unlocked. An alert that nobody heard on the phone stays, and each time the phone rings it again it is a new alert here too: a push without its kind, then the whole one (below, *A ring tried again*) |

The app only:

| Key | Value |
|---|---|
| `tx` | the treatments of the 24 h before `sent`, oldest first, at most the newest 64, as four lists side by side (a dictionary per entry would be twice the bytes): `{t: [times], k: [rapid / long / carbs], a: [amounts], i: [ids]}`, `i` = the first 8 characters of the entry's id in the log (an entry from the watch has the watch's id: its outbox finds it by them); notes and deleted entries never |
| `ranges` | time in range over the last day and the last 7 days (rolling, as the card's rings count them), `[day, week]`, each `{w, pct, b}` or null with under a quarter of the window covered: `w` the window (s), `pct` the in-range share as a whole percent (100 only when every reading was in range), `b` the share per band in per mille, `[veryLow, low, tight, target, high, veryHigh]` (Sukrara's six time-in-range bands; `extremelyHigh` colours the line only and has no time-in-range share) |
| `m` | the card's metrics beside the value as the person set them (`graph.slots`, the main one first) without active insulin, which the watch has in `pump`, in a place of its own (so two or three of them); the watch keeps its own order, whatever the phone's *Metrics shown* and *Metrics order* say; each `{k, w, v, dim}`: `k` `tir` / `gmi` / `avg` / `cv`, `w` its window (s), `dim` = drawn dimmed where it isn't the main one, `v` its number or null under a quarter of the window covered (`tir` the share of its range as a whole percent, `gmi` % with one decimal, `avg` mg/dL (the watch converts), `cv` whole %); a `tir` one also has `r` (`in` = in range, `tight` = the very good range: the person's *ring range*), `b` (per mille per band as in `ranges`, null without data) and `mark` (`none` / `laurel` / `flowers` / `crown`: the card's reward, with 70 % of the window covered) |
| `else` | always null since #315: nothing takes the last treatment's place while there is none (the three metrics are always set). The key stays while the payload is version 7; the next version drops it |
| `ro` | the rings' band order clockwise from 12 o'clock, as band indexes into `b` (`graph.ringOrder`; default `[2, 3, 1, 0, 4, 5]`: very good, in range, low, very low, high, very high) |
| `log` | what logging offers, or null when this phone takes no entries now (not monitoring, setup not done, a follower the wearer doesn't let add entries): `{order, rapid, long, carbs}`: `order` = THE kinds' order at `sent` (`../../treatments/kind-order.json`, Sukrara's `KindOrder` over the same facts the phone's Add treatment focuses from: carbs first while low, the other insulin for 2 h after a pen's read, carbs while a pump is linked, else rapid), the log list's order, its first the one to offer first; each kind `{last, usual, q}`: `last` = that kind's newest amount of the last 30 days (null = none), `usual` = up to three amounts logged most often in the last 30 days (ties: the most recently logged), smallest first; `q` = what an entry of that kind logged now quiets, the phone's Add treatment's quiet line ("Highs quiet for 1 h"): `{side: high / low, min}` (rapid insulin: the highs for the *After insulin* minutes; carbs: the lows for *After carbs*), null for long-acting, a rule that's off, alerts off, or a follower that mirrors the wearer's alerts (the phone's dialog says nothing then either). The watch counts `min` from the entry's time |
| `ds` | the display settings the app follows, each the phone's own value resolved for the watch (one place, `GarminDisplay.resolve`: a watch's own values, docs/38's place overrides, resolve there): `hours` the chart's window (`graph.hours`; the app's own zoom starts there), `marks` per kind (`rapid`, `long`, `carbs`, `note`) the parts shown (`point`, `line` the mute line, `amount`, `time`; `graph.marks`), `side` the distribution and % column beside the chart (`graph.side`), `crown` its crown at 100 % (`graph.columnCrown`). No green-in-range setting on the phone: the value and line always take the band's colour there (the face's *green in range* is a watch setting, `garmin.aura.rangeColour`) |
| `rep` | the Numbers page for the phone's report periods up to 30 days (`reportPeriod` 1, 7, 14, 30, rolling; `WatchDisplay.REPORT_DAYS`: the phone's 90 days would be a new payload version), so the watch switches period without the phone: each `{d, cov, b, avg, gmi, cv, ok}` or null without a reading in it: `cov` the share of the period with data in per mille (under 700 the report says so), `b` per mille per band as in `ranges`, `avg` mg/dL, `gmi` % with one decimal (mmol/mol = (gmi − 2.152) × 10.929), `cv` % with one decimal, `ok` the goals met as the phone's report card decides them (`Goal`, the consensus targets), one bit each: bit 0 very high < 5 %, 1 above < 25 %, 2 in range > 70 %, 3 below < 4 %, 4 very low < 1 %, 5 average < 154 mg/dL, 6 GMI < 7 %, 7 CV ≤ 36 % (the watch keeps no goal of its own) |
| `repD` | the period the Numbers page opens on: 14 (the phone's report card starts there; the Mac's remembers its own, `report.days`), or the watch's own *Report period* |
| `key` | **push only**: the phone's signing key for entries and mutes, 64 hex characters (32 bytes). The fetch never carries it |
| `w` | **push only**: this watch's id on the phone (Garmin Connect's id for it, decimal digits), so the watch's fetch says which watch asks (`&w=`, above) and `m`, `else`, `ro`, `ds`, `repD` come resolved for that watch (its own values, `../app/SPEC.md` §11) |

## On the watch

Each app keeps its newest payload (by `sent`) in storage, so a restart shows it at once, aging. Every draw it works out
its inputs from the payload and the watch clock `now` (`cases.json` `watch` checks the face's). One implementation,
the SukraraFace barrel's `SukraraFace.Reading` (`apps/garmin/sdk/source/read`), which every Sukrara app compiles and
other faces use as the barrel:

- **Clock skew**: on receipt, `skew = max(0, sent − now)` (the watch clock behind the phone's; kept with the payload).
  `age = max(0, now + skew − g.t)`. A watch clock ahead only makes readings older, never younger.
- **Freshness** from `age` with Sukrara's steps (`../../graph/freshness/freshness.json`): late from 91 s, struck from
  `g.old` (`now + skew ≥ g.old`), no value from 20 min; a value is never shown as current from when it was *received*.
  Only the phone knows how often its source sends and how late, so no app decides the strike by an age of its own
  (`SukraraFace.oldAt`, #418). One without `old` is struck at 5 min: an older phone's of the same version, or a payload
  of another version, read for its `t` and `v` alone.
  Everything that takes a glucose as current asks the same: the trend, `ring`, the complications' value, the activity's
  record, an ended sensor's last value.
- `glucose`: `g.v`, or `LO` / `HI` under 40 / over 400; `trend` = a `rate` is there; `double` = `|band| = 3`.
- **Status**: `needed` → `auto`; `taken` → `quiet`; `paused` and `muted` → `muted` (`side` null for Mute all). `left` =
  `until − (now + skew)` seconds, `never` for −1. A countdown that has run out shows no pill: the phone's next
  message says what follows.
- **Sensor**: `none`; `warmup` while `now < hold` and no `g` newer than `start` (`warm` = `(now − start) / (ready −
  start)`, `almost` from `ready`), else `ok`; `active`: `ended` from `end`, `ending` from `warn` (`sensorLeft` =
  `(end − now)` hours), else `ok`; `ended`. "Ended but still sending" is `ended` with a fresh or late value. An
  active sensor with `start` and `end` also gives `sensorLife` = `(end − start)` in days and `sensorLeft` =
  `(end − now)` hours (never below 0) in every state: the sensor rail; without them the rail says `--`.
- `last`: the first of `last`, `last.next`, … whose `until` is still ahead of `now + skew` (−1 = never), else none;
  `lastAgo` = `(now + skew − its t)` minutes. `tir` until `tir.until`, then none.
- `pump`: none from `lost` on (`now + skew`); `iobOld` from `old`, the state (`mode`, `modeWord`) only before `old` and
  before its `until`; `iobAgo` = `(now + skew − t)` minutes. Active insulin as the card writes it (`SukraraFace.units`:
  two decimals under 1, one from 1, `"2.4"`; the watch's minus is `-`), amounts exactly as dosed
  (`SukraraFace.amount`).
- `ring` counts only until `g.old`, or when it says `no_data`: a payload whose glucose is old rings nothing else
  (the phone's next message says what rings; `rings.json`).
- **A ring tried again** (#377): the phone couldn't sound an alert and rings it again within a minute. Its kind is in `ring` all the
  while, and an app announces only a kind that wasn't in the payload before it. So at each try the phone pushes the payload
  **without that kind** (its `sent` one second older) and, once Garmin Connect says that it has arrived, the whole one. An app that finds
  both waiting keeps the newer, the whole one, and announces nothing: then the alert is there without another buzz. Nor does the fetch
  announce a try. Both need a count of the rings in `ring` itself, and apps that read it.
- **Order**: keep the stored payload when an incoming one has an older `sent`, unless the stored one is more than
  5 minutes ahead of the watch clock (the phone's clock was wrong, then fixed). The app keeps the newest `key` and `w` it
  was pushed (a fetch has neither and leaves them).

## The packed form

For a watch whose messages are flat (Pebble: numbered keys, no dictionary in a dictionary, docs/68). Everything above holds;
only the writing differs: one byte array instead of a dictionary, about 610 bytes for a full day where JSON takes 2,006. The phone's
packer walks `schema.json` (Android `PebblePacker`, its plan generated), the watch's decoder is generated from it
(`apps/pebble/gen`), and `packed-cases.json` has the bytes both must make and read. What the schema can't say is in
`packed.json`. `apps/pebble/tools/gen.py` writes all of it.

**The head**, 26 bytes, never moves and is read whatever the version; numbers little-endian:

| At | Bytes | What |
|---|---|---|
| 0 | 1 | the packed form's version |
| 1 | 1 | the profile: 0 `face`, 1 `app`, 2 `field` |
| 2 | 4 | `sent` |
| 6 | 1 | `unit`: 0 mg/dL, 1 mmol/L |
| 7 | 12 | `bands`, six of 2 bytes |
| 19 | 1 | 1 = there is a glucose, 0 = `g` is null (then its time and value are 0) |
| 20 | 4 | `g.t` |
| 24 | 2 | `g.v` |

**Then the profile's other keys**, in the order `schema.json` first names them (the face's branch, what the app adds, what
the field adds), an object's in its own order, without their names:

| In the schema | As bytes |
|---|---|
| a whole number | a *number*: `(n << 1) ^ (n >> 31)`, 7 bits a byte, lowest first, the top bit = more follow |
| a decimal | the same, of its thousandths, half away from zero (no float on the watch: 1.725 u is 1725) |
| a time | the same, of its seconds after `sent` |
| an `until` | a byte 0 = no end (−1), or 1 and the time |
| true / false; a word of a list | a byte; its place in the list |
| `^[0-9a-f]{2n}$` | n bytes |
| another fixed text | its characters |
| a text | its length in UTF-8 bytes, as an unsigned number, 7 bits a byte; the bytes |
| a list | its length in a byte (none when it has one length only); the items |
| one of several objects (`st`, `sensor`, a metric) | a byte: which, from 1, in the schema's order (0 = null); the keys that one has |
| `last` with its `next` | how many follow each other, in a byte; each without `next` |
| may be null, **or may be missing** | a byte before it: 0 = it isn't there, 1 = it follows. A missing key and a null one are the same to a watch |

The message ends with the last key: a byte more or less, a place past its list, a number out of the schema's range or a time
outside 32 bits is a damaged message, and the watch keeps the payload it has.

- **Its version is its own** (`contracts/apps/formats.json` `watch-packed`), because a new key moves every byte after it, while
  a JSON reader ignores it. THE VERSION RULE below holds with it: another version → the head's glucose alone, and which side to
  update. `gen.py` keeps the bytes' fingerprint (`layout`) and refuses other bytes under a version that is out (`released`).
- **`ring` and `tx` go to the face too** (`also`): a Pebble's face shows the alert, and marks the treatments on its chart: those of the 3 h
  before `sent`, without `i` (it writes nothing). The phone adds both to the face's payload before packing.
- **What vibrates is said apart** (key 4 `RING`, in the same message as the payload): byte 0 the kinds to announce now, a bit each in
  the order of `ring`'s `k`; byte 1 how: 1 again until a button is pressed or it is over, 2 with sound, 4 during Quiet Time too. A kind
  that is only in `ring` is shown and never announced: a notification may have said it (docs/68 "One ring, one way"). The watch
  announces in the callback that receives the message, before it answers, whatever `sent` the payload beside it has: that
  answer is what tells the phone that no notification is needed.
- **A key that may be missing** stays one here, by the rule above; one that must be there has no byte before it. When a
  glucose turns old (`g.old`) has none: whoever packs is a phone that knows. A payload of another version gives only the head,
  so its glucose is struck at 5 minutes.
- **Limits**: `packed.json` `limits` for what the schema leaves open. The phone cuts a longer pump word at a whole character, and `last`
  after four (what follows then comes with a later message). No message is over 2,048 bytes, and none for a face over 1,024 (`faceMessage`: the first Pebble
  has 24 KB for a face and its message box); a full day with 64 treatments takes about 1,500, a face about 200.

- **The glucose never depends on what comes after the head.** A key that the phone can't pack (a value this list doesn't have, too long
  a text) goes as if there were none of it, the rest as it is, and the phone's log names the key; with more than a message takes, every
  key after the head goes so. That is null where null may be, else empty: no history, no `ring`, a sensor without its dates, the phone's own
  settings. Of the glucose itself: no trend, and old at 5 minutes.

### The watch's requests

Under their own key each (`packed.json` `keys`: payload 1, request 2, answer 3, ring 4). Byte 0 is the version, byte 1 what it asks:

| | Bytes after them |
|---|---|
| 0 `ask`: send me the payload | the profile |
| 1 `entry` | `id` (16), `s` (4), `k`, `t` (4), `f`, `late`, `a` (its length, its characters), `mac` (32) |
| 2 `undo` | `id` (16), `s` (4), `mac` (32) |
| 3 `mute` | `id` (16), `s` (4), `do`, `side`, `min` (1), `c` (4), `mac` (32) |

**Every write keeps its signature**, over the same text as in JSON (`id|k|a|t|s|f` …). Pebble's link says which app on the
phone and which app on the watch is speaking, and the phone checks both; the signature is what still holds if that check is
ever wrong, for the one thing that changes a dose or silences an alert. And it is one rule for every watch: the phone turns the
bytes into the request Garmin's app makes and gives it to the same code (`WatchWrites`), so `entries.json`, `undos.json` and
`mutes.json` hold for both. What the watch apps for Garmin from before 26 December 2026 leave out (`late`, `c`) a Pebble always says:
those cases have no bytes. It costs the watch about 1.5 KB. The amount travels as its characters because they are signed.

**The answer**: the phone's version, `r` by its place in `packed.json` `answers.r` (0 = `v`, another version: never moves), the
`id` (16), then for `clock` the phone's `now` (4); for `stored` and `known` a byte whether the entry follows, its `t` (4), `k`,
`a` (4, thousandths); for `pen` its `t` (4) and `a` (4). A message that the watch delivered isn't an answer: a write leaves
the outbox only on the phone's own.

## Versions

THE VERSION RULE ([`../../apps/formats.json`](../../apps/formats.json) `watch-payload`, docs/48 "When versions
differ"; `cases.json` `versions`). Until 1.0.0 every app reads only the current version, and **these never move**: the
top-level `v` (a whole number), `p`, `sent`, `unit`, `bands` and the glucose `g`'s `t` and `v`; the port and the fetch
paths; the fetch's `v=`; a write's `v` and the answer's `r: v` with `v`.

- **A payload of another version** (a whole-number `v`, the app's profile, a `sent`): the watch keeps its glucose alone
  (`SukraraFace.glucoseOnly`: the frozen parts as a payload of its own version, no trend, history, status or anything
  else; the order rule as usual), so the current value stays on the wrist, ageing; and it says which app to update,
  the smaller version's: a newer payload → *this app*, an older one → *Sukrara on the phone* (`SukraraFace.toUpdate`,
  the barrel's `update()`, Sukrara's `Link.update()`). The first payload of its own version clears it.
- **The fetch** adds `&v=<the version the app reads>` (none = 5, the builds from before it said one): the phone shows
  which side to update (the Garmin page's notice and the app's lines, Android `LinkReport.update`).
- **Every write** (entries, undo, mute) carries `v`, outside the signature; the phone checks it before anything else
  and answers another version `{id, r: "v", v: <the phone's>}`, reading nothing else of it. The watch keeps the write
  (*Waiting: update Sukrara*) and sends it again after the first payload of its own version.

## Entries from the watch

The app logs rapid insulin, long-acting insulin and carbs with `POST http://127.0.0.1:17582/sukrara/entries`, through
Garmin Connect's proxy (`makeWebRequest`; before API 6.0.3 a POST can only send its params as a form or JSON body, so
both are taken). Another app on the phone can reach 127.0.0.1 too, so **every write is signed with `key`**, which only
Garmin Connect's push to the app's id carries, or the Pebble app's to ours (docs/47 §6, docs/68); a write needs one delivered push, and an app that never got
one has nothing to log against anyway. The phone makes the key once for each person whose glucose it shows, one for Garmin and one for Pebble, and keeps **when it made it** with it
(below, *What waited for a key*, *Another person's glucose*).

**Request** (`entries.json` `cases`): a JSON object (`Content-Type: application/json`) or a form
(`application/x-www-form-urlencoded`), at most 1 KB, **every value a string**:

| Field | Value |
|---|---|
| `v` | the payload version the watch app reads (*Versions*: another one is answered `r: v` first; none = 5) |
| `id` | the entry's id, a lowercase UUID v4 the watch makes when the person confirms (`Cryptography.randomBytes(16)`, version and variant bits set): it becomes the treatment's id in the log (contracts/treatments: created once by the device that creates it) |
| `k` | `rapid` / `long` / `carbs` |
| `a` | the amount as the phone stores it: insulin with at most one decimal (`4.5`, `14`), carbs in whole grams (`30`) |
| `t` | when it was taken, epoch s on the phone's clock (the watch clock + `lead`, below, as it is when the entry is sent: a wrong one of before never moves a dose) |
| `s` | when this try is sent, epoch s on the phone's clock, new on every try |
| `f` | `1` = log it although a pen entry is near (the person said *Log anyway* after `pen`), else `0` |
| `late` | `1` = it waited on the watch for the key that signs it (below), else `0`. The watch apps from before 26 December 2026 don't send it |
| `mac` | HMAC-SHA256 with the key (its 32 bytes) over `id|k|a|t|s|f|late` (the strings exactly as sent, joined by `|`), lowercase hex (without `late`: over the first six) |

**Answer**: HTTP 200 with a JSON object, `{id, r, …}` (Garmin Connect turns other statuses into error codes and may drop
the body, so every answer about an entry is a 200). The phone checks in this order and answers the first that fails:

| `r` | When | Stored? | The watch |
|---|---|---|---|
| `sig` | `mac` doesn't match | no | keeps it; sends it again once a push brought another key (another app on the phone can't sign), or at once when that key came while this answer was on its way (a Pebble) |
| `clock` | `s` more than 300 s from the phone's clock; the answer has `now` (the phone's clock) | no | sets `lead` from `now` and sends it again at once (a replay outside that window also ends here) |
| `id` | `id` isn't a lowercase UUID v4 | no | drops it (a bug) |
| `kind` | `k` isn't one of the three (notes stay the phone's) | no | drops it |
| `known` | an entry with this `id` is in the log (a retry whose answer was lost, a replay, or a different entry under a known id): `e` = the stored one `{t, k, a}`, or null when it was deleted on the phone | **never a second time**, never changed | removes it from the outbox |
| `amount` | not a number, zero, over 100 u / 500 g, or more decimals than the phone stores (the phone's Add treatment limits, `TreatmentForm`; never rounded behind the person's back) | no | drops it |
| `off` | this phone takes no entries now (as `log` null) | no | drops it, says *Not logged* and why |
| `when` | `late` is `1`; without `late`, `t` before this phone made its key (both below); taken for the person before (*Another person's glucose*); `t` more than 1439 min before the phone's clock (a day), or more than 300 s after it | no: the phone lists it as *Not logged from your watch* | drops it, says *Not logged* and to log what's missing on the phone |
| `pen` | rapid or long insulin a pen entry of the same insulin already logged near `t` (the phone's *Already logged by your pen?*), `f` 0: `pen: {t, a}` | no | asks the person, at once or, when nobody looks, when the app is next opened; *Log anyway* sends it again with `f` = 1 (a new `s` and `mac`), *Cancel* drops it |
| `stored` | everything else: stored exactly as the phone's own Add treatment stores it (the same log, sync, quiet rules and uploads); `e` = `{t, k, a}` (`t` no later than the phone's clock) | yes | removes it from the outbox, says *Logged* |

A request that isn't one (another path: 404; another method: 405; over 1 KB: 413; no parseable body or a field
missing: 400 with `{r: bad}`) stores nothing. What the phone couldn't do (its key can't be read for now, its storage failed, no
time) is a 503 without an answer: the watch keeps the write and sends it again. **So is every write to a phone that gives no key.** Never
`sig` for either: the watch would wait for another key, and this phone's stays the same.

**Closed for now**: Android gives no Garmin watch a key and answers none of its writes, until Connect IQ has the watch app that says what waited
for the key (#429; `GarminKeyTest`). *Old and new* below has what each side does meanwhile.

**Not logged** (the watch, `../app/SPEC.md` §6): an entry that leaves the outbox any other way than into the log (a drop above, or the
25th waiting pushes the oldest out) is said on the glance and when the app opens, until the person has seen it or a payload's `tx.i` has it
(logged after all, with a tap on the phone's list). Not by the watch apps
from before 26 December 2026: their *Waiting for the phone* just goes, and only the phone tells.

**The outbox** (the watch): an entry goes into storage when the person confirms it, with its id; it leaves only on
`stored` / `known` or a drop above, **or when a payload's `tx.i` has its id's first 8 characters** (an answer lost after the phone stored it).
The watch sends from the foreground at once and from the background every 5 minutes (callbacks there aren't
guaranteed: the outbox, not the callback, is the truth), and says that it waits while it's there (`../app/SPEC.md` §6.1), where the person can take it
back (below, *Taking back what waits*). `lead` =
the phone's clock minus the watch's, from the last payload's `sent` at receipt (signed: a watch clock ahead gives a
negative one), or from a `clock` answer's `now`.

**What follows**: the next payload (pushed at once: the entry changes it) has the entry in `tx` with its id, in `last`
when the card's rule picks it, in `log` (`last`, `usual`; `order` as the phone's facts now say), and the alert
runtime's quiet in `st` / `ring`.

### What waited for a key

The outbox sends all it holds as soon as a push brings a key. A phone near its watch had none (#429: from the
app's first version, 22 November 2026, to the phone version that gives it), another phone, or one restored, makes a new
one, and Garmin Connect can hold the push that brings it for hours. An entry that the watch **couldn't sign** didn't wait for the
phone to be near; it waited, perhaps with the phone in the person's hand, for something they can't see. They have seen *Waiting
for the phone* and may have logged it there. So nothing of it takes effect by itself.

**The watch says which** (`late`): `1` for every entry in its outbox when a push brings a key it didn't have, whether it had none or
another phone's (answered `sig`). One waiting for the person's answer to `pen` isn't: they answer it now. `0` for every other, which only waited for the phone
to be near, however long: the rule of 22 November (`../app/SPEC.md` §13) holds for it as ever. A watch app from before 26 December
2026 doesn't say, so of those the phone goes by the one thing it knows: **when it made the key** against `t`.

| Waiting on the watch | The phone's answer | What the person sees |
|---|---|---|
| an entry that waited for the key (`late` = `1`; without `late`: taken before the phone made it) | `when`, whatever its age | the watch: *Not logged*, until they have seen it. The phone keeps the entry and says so once, without a sound: *Not logged from your watch*, with a tap to log it at its own time |
| an entry in the log already (a phone whose history came from the one before) | `known` | nothing: it is there |
| an entry the watch could sign, while the phone was away | as ever: logged at its own time, up to a day | *Logged* |
| a mute or *Remind less*, pressed before the key or more than 10 min ago | `when` (*Mute from the watch*) | the watch: *Not sent* if they are looking; the alerts go on |
| *Undo* | as ever | it names one entry that this log has from the watch, and only takes that one back |

- **Why the phone asks instead of logging it**: twice in the log is active insulin that isn't there and highs that stay
  quiet; missing is a dose that the next one doesn't count with. Only the person knows which it is.
- **However short the wait for the key**: with a fresh install a dose confirmed in the minute before the first push is asked about
  too. That is when the phone is near and logging it there is quickest.
- **Not how long it waited**: nine hours without the phone and nine hours without the key look the same by the clock, and only
  after the second was the phone at hand all along. What else keeps a phone at hand from answering (its Bluetooth off, Garmin
  Connect stopped) looks to the watch like a phone away, and stays so.
- **By `t`, for the watch apps that don't say**: an entry confirmed after the phone made the key and before the push arrived is logged by itself, also
  when the person logged it on the phone meanwhile. Only the newer watch app closes that, so it goes out first. And someone who logs
  *30 min ago* in the first half hour of the key has it listed while looking at it.
- **A key damaged for good** is made anew, with a new moment; the next push brings it and what the watch signs with the old
  one is answered `sig`, sent again with the new one, and judged by the rows above.

Old and new, the watch app of 26 December 2026 and the phone version that gives the key:

| | A phone that gives no key (every release so far) | A phone that gives it |
|---|---|---|
| **The watch app before** (0.20.0) | nothing arrives: all it logs and mutes stays as *Waiting for the phone* | from the key on, logging works. What was taken before the key is listed on the phone, and on the watch its *Waiting for the phone* just goes; what was confirmed between the key and its arrival is logged by itself. No mute is done |
| **The new watch app** | nothing arrives. A mute leaves after 10 minutes; of more than 24 waiting the oldest leaves and is said as *Not logged*. Signed with a key of before (the phone gave one once), it gets no answer and is logged when the phone gives that key again, up to a day later | logging and muting work. What waited for the key is listed on the phone and said on the watch, also what the watch app before had left in the outbox; what only waited for the phone is logged |

### Another person's glucose

The phone can change to somebody else's glucose while a watch is away. Then it deletes the log of the person before, so it can't know what of
theirs was in it. What the watch still has of theirs, or takes from them before it hears of the change, **is never stored, never silences an
alert, and is never offered to log**.

**Each person has a key of their own.** The phone makes a new one when whose glucose it shows changes (also there and back again), by the very
write that makes the change (Android `SourceRecord.cameAt`, `WatchKey`): the app may end right after it. A follow in Sukrara that begins, or
ends without its history, is such a change too, before the log is deleted. It comes in one message with the new glucose, so a watch
without it still shows the person before.

| Waiting on the watch, or pressed before it has the new key | The phone's answer | What the person sees |
|---|---|---|
| an entry, also one whose answer got lost | `sig`; with the new key it comes with `late` = `1`: `when` | the watch: *Not logged*. **The phone doesn't list it**: a tap there would log it for the new person |
| an entry with the phone's question about the pen, answered *Log anyway* only now | `when`: it was taken before the change | the same |
| a mute or *Remind less*, pressed before the change | `sig`, then `when` | the watch: *Not sent* |
| one pressed after it, on a watch that hadn't heard | `sig`; the watch lets it go when a push brings a key it didn't have, whatever its age | the same |
| *Undo* | `sig`, then `unknown` | the watch: as done. It names an entry of the log that went |
| from a watch app that doesn't say `late` | `when`, always | the phone lists what was taken since the change, and the person decides; what was taken before it, nobody is told of |

- A write under way when the change is made is finished first, so what it stored goes with the log it went into.
- An entry of the new person's own with a time from before the change (*30 min ago*, in the first half hour) is *Not logged* too: log it on
  the phone.

## Undo from the watch

*Undo* (10 s after *Logged*, `../app/SPEC.md` §6) deletes the entry the watch just logged, by its id, with
`POST http://127.0.0.1:17582/sukrara/undo`: the same channel as entries (the same key, body encodings, send-time window
and answer shape; `undos.json`). The phone deletes it through **its own delete** (home's, `TreatmentLog.delete`): a
newer deleted version, synced to followers and the Mac, deleted from Nightscout, retracted from LibreView and Tidepool
by their uploads, and the alert runtime's quiet rules no longer count it. The watch keeps the undo in its outbox until
an answer below drops it (a lost answer: it sends it again, and `gone` says it is done), and sends it only after its
entry's `stored` or `known`.

| Field | Value |
|---|---|
| `id` | the entry's id, the UUID v4 the watch made for it (`Entries from the watch`) |
| `s` | when this try is sent, epoch s on the phone's clock, new on every try |
| `mac` | HMAC-SHA256 with the key over `id|s`, lowercase hex |

**Answer**: HTTP 200 with `{id, r, …}`, checked in this order:

| `r` | When | Changes | The watch |
|---|---|---|---|
| `sig`, `clock`, `id` | as for entries (`clock` has `now`) | nothing | as for entries |
| `unknown` | no entry with this id in the log (it never reached the phone, or waits in its *Not logged from your watch*) | the phone's list lets it go, and an entry with this id that comes later is answered `known` (`e` null), never logged | as `done` |
| `foreign` | the entry wasn't logged from the watch (the phone's own, a pen's, a follower's): the watch only takes back its own | nothing | drops it (a bug) |
| `gone` | it is deleted already (on the phone, or a retry whose answer was lost) | nothing | as `done` |
| `off` | this phone may not change it now (as `log` null, or it is no longer this phone's to change) | nothing | drops it, says *Not undone* |
| `done` | everything else: the phone's own delete ran | the entry is deleted | removes it from the outbox, says *Undone* |

An entry logged from the watch is one the phone stored from `POST /sukrara/entries` (it keeps that with the entry,
Android `TreatmentRecord.fromWatch`); an edit on another device (a follower's) makes it that device's, and it is
`foreign` from then on. A deleted id stays known: the same entry sent again is `known` with `e` null, never logged
again. The next payload no longer has it in `tx`, `last` or `log`.

### Taking back what waits

*Undo* on something the phone hasn't answered yet (`../app/SPEC.md` §6.1). What the person took back never takes effect afterwards:

- **Never sent**: it leaves the outbox and nothing goes to the phone. The watch marks an item before each first try and takes the mark off when Garmin
  says that it wasn't sent (no phone, a full queue) or the phone answers that it didn't take it (`sig`, `clock`, `v`, `pen`).
- **Sent without an answer**: the phone may have it. An entry's place in the outbox is taken by its *Undo*: `done` deletes it, `unknown` says that it never came, and the
  phone then remembers the id, so the entry itself, still on its way, is never logged. A mute's place is taken by *Unmute* (*Remind less*: by *Remind as usual*),
  and **the phone does no mute that was pressed before an *Unmute* of the same side that it did** (`when`; the same for *Remind less* and *Remind as usual*).
- **The watch sends from two processes** (the app and its background) that share the storage. The one that sends marks the item first and then looks among what was taken back; *Undo*
  writes there first and then looks for the mark. So whatever comes first, one sees the other. An answer about the entry that comes after *Undo* changes nothing. An undo that
  leaves the outbox without an answer of its own (the other process had just written it as it was) goes again.

## Mute from the watch

The app mutes, unmutes and changes how often a side reminds with `POST http://127.0.0.1:17582/sukrara/mute`, the same channel as entries (the same key,
body encodings, send-time window and answer shape; `mutes.json`). It runs **the alert runtime's own actions**, the ones
the alert notification and home offer (`AlertControls`), never a rule of its own; `st` in the next push shows the result.

| Field | Value |
|---|---|
| `id` | a lowercase UUID v4 per action (a retry of the same action keeps it) |
| `do` | `mute` / `unmute` / `less` (*Remind less*) / `usual` (*Remind as usual*) |
| `side` | `all` (*Mute all*), `low` or `high` (that side's alerts) |
| `min` | for `mute`: `15`, `30`, `60`, `120`, or `0` = until turned off (`all` only: a side's mute always ends, contracts/alerts SPEC); for `unmute`, `less`, `usual`: `0` (`less` and `usual` take `low` or `high` only) |
| `s` | when this try is sent, epoch s on the phone's clock |
| `c` | when the person pressed it, epoch s on the phone's clock (the watch clock then + `lead`). The watch apps from before 26 December 2026 don't send it |
| `mac` | HMAC-SHA256 with the key over `id|do|side|min|s|c`, lowercase hex (without `c`: over the first five) |

Answers (HTTP 200, `{id, r, …}`), checked in this order: `sig`, `clock` (with `now`), `id` as for entries; `action` = not
one of the combinations above (nothing changes; the watch drops it); `known` = this action id was done in the last
day (a retry, a replay: done once); `when` = **no alert is ever silenced by an old press** (nothing changes; the watch drops
it and says *Not sent*):

- `mute` and `less`, which silence, count for 10 minutes from `c`: a moment without the phone, one or two of the watch's
  own tries. The watch lets them go by itself after that, so it never says *Waiting for the phone* for a mute that won't come.
- `unmute` and `usual`, which bring alerts back, count for a day, as an entry does: who pressed *Unmute* wants to be woken,
  also when the phone was away meanwhile. But not over a later word: when that side (or all) was muted on the phone more than 300 s
  after the press (for `usual`: asked to remind less), nothing they muted since rings for it.
- None from before this phone made its key (*What waited for a key*), and none more than 300 s after the phone's clock.
- `mute` pressed before an `unmute` of the same side that came from the watch and is done, and `less` before such a `usual`: never (*Taking back what
  waits*).
- One without `c` is answered `when` always: it was pressed now or a month ago, and nothing in it says which. **Muting from the
  watch needs the watch app that says it**. An older one (0.20.0) shows *Not sent* on its own screens; its actions on Garmin's
  notification say *Lows muted for 30 min* before any answer, whatever it is, and the alerts go on: no answer can change that,
  only the newer app, so it goes out first. The phone's Garmin page says that muting needs the newer one.

`done` = the runtime ran it: *Mute all* for `min` minutes or until turned off,
the side's mute for `min` minutes, *Unmute* of the side (it also ends a quiet after a treatment, as the phone's button
does), the end of *Mute all*, or the side's *Remind less* / *Remind as usual* (its `relaxMin`).

## Other watch faces

The face profile is open: **any Connect IQ watch face can read it** with the same fetch Sukrara's faces make,
`GET http://127.0.0.1:17582/sukrara/face` from its background every 5 minutes (`Communications.makeWebRequest`,
`HTTP_RESPONSE_CONTENT_TYPE_JSON`; Garmin Connect makes the request on the phone, plain http only to loopback). The
answer is the face profile above as JSON, `sent` = now; the face reads it as *On the watch* says (the clock skew, the
freshness steps, never an old value as current, `LO` / `HI`, the countdowns): the SukraraFace barrel (`apps/garmin/sdk`,
0BSD) does all of that for it. The query is optional: `r` and `d` are
Sukrara's own report, and a face that sends none is simply not shown on the phone. Developer page:
[sukrara.mauri.app/developers/garmin-faces/](https://sukrara.mauri.app/developers/garmin-faces/).

What a face gets and when:
- **Only the fetch, no push**: Garmin Connect delivers a phone message only to an app id the phone sends to, and the
  phone sends only to `apps.json`'s ids (a third face's push needs its id: not built).
- **Only while the port is open**: while the Garmin switch is on and a watch is known to have a Sukrara app (Garmin
  Connect says one is installed, or a push reached it). A watch with only another face gets nothing: the person
  installs Sukrara's watch app or data field too.
- **Read only**: the fetch never carries `key`, so another face can't log entries, undo or mute (`POST` answers `sig`).
- **What it exposes**: the face profile (the reading, 3 h, the status, the last treatment, the sensor's dates, today's
  time in range) is what any app on the phone can already read on this port while it is open (the app profile has the
  24 h, the treatments and the numbers): the privacy policy says so (*Sukrara on your Garmin watch*), and the Garmin
  page's footer too. A face's fetch adds nothing to that.

## Changing it

A change lands with the phone and every app in the same change (parity group `watchface-link`), with `v` raised when
an older app would misread it (CLAUDE.md: the wire formats are versioned; every app speaks the same version). A key
an older app ignores needs no raise: `g.old` came to version 7 this way (#418: an app from before it strikes every glucose at
5 minutes, as it did), and so did a mute's `c` and an entry's `late` (#429). Version 4 (#199): the profiles and `p`, the app's and the data field's keys, the
entries, undo and mute endpoints; the face's keys as in version 3. Version 5 (#199): the face profile is `face` (was
`aura`) at `GET /sukrara/face` (was `/sukrara/aura`), the one profile of every watch face, Sukrara's or another's;
its keys as in version 4. Version 6 (#255): `hist` is one string, a character per slot (*hist*), and the app's is 216
slots, every 10 minutes past 12 h (it was 288 numbers, every 5 minutes: the app's message for a full day goes from 3.8
to 2.6 KB); everything else as in version 5. Version 7 (docs/54 P3, #298): `pump` in the face and the app (active
insulin with its age, the state), `last` without rapid insulin for a pump card, amounts exactly as dosed (they were
rounded to 2 decimals); everything else as in version 6. Another face reads `v` too: a raise is said on the developer page, and the
SukraraFace barrel's major version (`apps/garmin/sdk/manifest.xml`, `SukraraFace.VERSION`) is the new `v` (its release
sets it: `release.py face-sdk=<v>.0.0`; until then `link_cases.py --check` lets the major before stand while a change
file names `face-sdk`).
