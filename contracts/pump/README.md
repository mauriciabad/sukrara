<!-- Sukrara — https://github.com/mauriciabad/sukrara -->
<!-- Copyright (C) 2026 Maurici Abad -->
<!-- SPDX-License-Identifier: GPL-3.0-or-later -->
# THE pump model

What every app knows about an insulin pump and the pure rules on it, one model for every pump and source
([docs/50](../../docs/50-pump-users.md) the design, [docs/53](../../docs/53-more-pumps.md) §1.4 and §4.3 the states and
stores, [docs/54](../../docs/54-pump-implementation-plan.md) A1–A3). Android `:core:model` `pump/` and Mac
`SukraraCore/Pump/` implement it; both run every case here (`PumpContractTest`, `PumpTests`). Sukrara stays a viewer:
the pump's own numbers, never an active insulin or a dose of its own.

| File | What |
|---|---|
| `model.json` | the enums (by id) and the fields of each type: status with a time per part, parts, delivery intervals, automatic doses per 5-min slot, the active-insulin series, modes, the bolus state, alarms, where the algorithm runs |
| `cases/rate.json` | the rate the shape's point shows |
| `cases/holding.json` | holding and the flow now (flowing · holding · paused · pause over · stopped) |
| `cases/usual.json` | her usual, the average daily dose |
| `cases/peak.json` | her typical peak |
| `cases/scale.json` | the scale: the darkest colour, the longest tip |
| `cases/days.json` | a set's days left and its badge text and level |
| `cases/timeleft.json` | insulin and battery time left and its text |
| `cases/amounts.json` | active insulin and rates as written; doses exact |
| `cases/overrides.json` | the states that take a header slot, in priority order |
| `cases/delivery.json` | temp basal records → delivery intervals: the reading traps |
| `cases/hub.json` | the hub: pump freshness, which source is read, what each capability keeps |
| `cases/store.json` | the stores: keys, merges, deletes, what replays, the record id |
| `cases/automatic.json` | the automatic-dose guard: which insulin records are the pump's or the loop's own (never a treatment, never a quiet) and which are boluses she gave |
| `synthetic.json` | the debug builds' made-up pump: its day and every state it drives, with what the hub must say |

The MiniMed source (I2) maps each CareLink answer into one update (`../sources/carelink/pump.json`): active insulin
→ `PumpIob` counting `bolus` with its own time, SmartGuard's shield → `PumpAutomation` with its word, the banners →
delivery, modes and alarms, the reservoir → `PumpInsulin`, the pump battery → `battery`, the phone's → `controller`, the
auto basal pulses and auto corrections → `AutoDose`s, every bolus → a `PumpBolusDetail` (hers beside her read-only
treatment, an unknown type unconfirmed and never a treatment).

## The rate

What the point says is going in now, in u/h (`PumpRate`):

- **A source that reports its own basal rate** (`PumpDeliveryNow.rate`: Loop, AAPS, Trio, Tandem; not Medtrum's EasyView until its
  `basalRate` is understood, contracts/sources/medtrum) shows that
  rate, never windowed, plus every automatic bolus (`AutoSlot.bolus`) of the window spread over it. Control-IQ's
  auto-bolus counts over 1 h whatever the setting (the source's `bolusWindowMin`, at most one an hour).
- **A source that sends only doses** (780G) counts all automatic insulin of the window (`basal` + `bolus`).
- **The window** is *Time counted* (15 / 30 / 60 min, 30 by default): a slot counts when its start is in
  `(now − window, now]`. Why 30 min: Loop turns a dose into a rate over 30 min, an oref1 SMB is at most 30 min of
  basal; shorter windows show the pump's rounding (docs/50, the rate handoff).
- *Automatic corrections* off: the reported rate alone, or a dose-only source's `basal` alone.
- **No live rate** (null, the neutral form): a dose-only source in manual or off (its scheduled basal isn't sent), a
  source with neither a rate nor any automatic dose in the last 24 h, or a source that reports its rate but doesn't
  know it now (Nightscout without a profile: its slots hold only SMBs, never its basal).
- **Holding, paused, pause over and stopped show 0 at once**, whatever the window, even from a source with no live
  rate (the pump's state says nothing goes in).

## Holding and the flow

`PumpRate.flow`, in this order:

1. **Stopped**: a running `stopped` mode, or delivery suspended for a fault.
2. **Pause over**: a running `pause` mode past its set end, or delivery suspended by her past its `until`.
3. **Paused**: a running `pause` mode, or delivery suspended by her (or with no why).
4. **Holding**: delivery suspended before a low or by the controller (the pump's own state); or, while automation is
   automatic and the source's current rate is unknown or 0, no automatic insulin (a slot with units, an interval with
   a rate above 0) in the 15 min before the last contact (three whole empty 5-min slots: a slot `[s, s + 300)` overlaps
   that span when `s + 300 > cover − 900`), with something known before them. Never from the windowed rate or one
   empty slot: at 0.025 u steps any rate under 0.3 u/h skips slots.
5. Otherwise **flowing**.

A mode runs from its `start` (≤ now) until its `end`; a non-pause mode also stops at its set end.

## Her usual, the daily dose

- **Her usual** = the automatic insulin of the last 7 days (or the days her scale counts) ÷ the hours it covers: 168 once 7 days exist, from the first
  slot (with its 5 min) or interval inside the 7 days otherwise; **none under 24 h**. It counts what the rate counts:
  slots (`basal`, plus `bolus` unless corrections are off) and the intervals of kind scheduled, temp or automated
  (their delivered `units`, prorated to the part inside the 7 days, else `rate` × time).
- **The average daily dose** (insulin time left) = her boluses + all automatic insulin of the last 7 days, per covered
  day; none under a day.

## Her typical peak

The median (the 4th of 7) of the highest active insulin of each of her last 7 whole days with data (days before today,
within the last 14), at least 2 u; **5 u** until 7 such days exist. Days start at the end of THE night window, as set
days do. With other days counted (1 to 14, her scale's): the median of those, the mean of the two in the middle when they
are even; 5 u until that many exist, or 7.

## The scale

What the shape's darkest colour and its longest tip (the cookie's deepest waves) mean (`PumpScale`, schema `pump.scaleAuto`
and its six values): **multiplier × typical + extra**, the typical being her typical peak for the colour and her usual for
the tip, each over the days counted.

- **Automatic**: 2.5 × her typical peak and 2 × her usual, over 7 days. Turning it on puts the six values back to these.
- With the multiplier at 0 only the extra counts: a fixed maximum, also before there is any data.
- Never under 0.5 u and 0.05 u/h. No tip's scale while her usual isn't known and the multiplier needs it (the renderer
  draws the neutral form).
- The fill's log curve works from a peak: the darkest colour ÷ 2.5 (a = peak ÷ 10, top = 2.5 × peak: G1).

## Set days

Day 0 is the day it went in; a day starts when THE night window ends (`alerts.night.to`, local wall time, so summer time
changes nothing). Days left = the type's days − the days since: "3d" … "0d" (warning) on the due day, then "−1d",
"−2d" (error). The minus is U+2212. The due day (its next change) = day 0 + the type's days, a local date.

## The log a card is given

The set she wears (`cases/sets.json` `site`) was logged days ago and insulin's time left counts a week of her boluses, so every
place that shows them (the app, widgets, notifications, the lock screen, the car, a watch) gets **the last 31 days** of the log at
least, however few hours its chart shows. A shorter one isn't a detail left out but another answer: with a day of it, Android's
widgets went back to the set before ("−5d" beside the app's "5d", #443) and the reservoir seemed to last longer.

## Time left

- **Insulin** = the sooner of units ÷ her average daily dose and the reservoir's or cartridge's own life (`ownEnd`);
  either alone when the other is missing; never below 0.
- **Battery** = from its recent drop: the readings of the last 72 h after its last rise (a reading more than 1 point
  above the one before: charged or changed), first to newest, spanning at least 6 h and falling; the level ÷ that
  slope. Else the pump's typical life × the level. Either minus the newest reading's age; none while charging.
- **Text**: `Durations.whole` of the minutes (contracts/settings/durations.json, the sensor badge's): rounded down,
  whole days from a day, hours under a day, minutes under an hour ("2d", "5h", "30m"; Spanish "2 d").

## Amounts

Doses exactly as the pump gives them (`AmountText`, [treatments/amounts.json](../treatments/amounts.json)). Active
insulin and rates: 2 decimals under 1, 1 from 1 (0.25, 2.4, 12.6, 0.57u/h), half away from zero after a stored float's
noise goes, trailing zeros dropped (0.5, 2, 0: a number that counts never says "2.0"), the language's separator, the
source's minus as "−" and never on 0 (`PumpAmount`).

## Overrides (the header slots)

`PumpOverrides.active` lists what takes a slot, most important first: stopped, pause over, paused, a bolus going in
(the status's bolus starting or delivering), an extended bolus's slow part (with its end), automation limited, manual,
more insulin, less insulin, a treatment logged in Sukrara (the caller passes its times), sleep. A stop or a pause
cancels any bolus, so a bolus shows only beside insulin that flows or holds. A dual wave (a bolus going in with `extUnits` and
`extMinutes`) lists both: the bolus, then its slow part (`end` = the slow part's end when the source says it). One flow
override at most (the flow above); limited and manual also come from the status's automation (Safe Basal; off counts
as manual), a running mode of the same kind giving the times. Each has `since` and `end` (its set end: a ring; none: a
square). Holding takes no slot.

## Reading traps

`PumpDelivery.fromTemps` turns temp basal records (Nightscout's `Temp Basal` shape) into intervals:

- `duration: 0` is a **cancel**: back to scheduled, not 0 u/h (Loop's "fake cancel").
- A 0 temp is a **temp at 0 u/h**, not a suspend; only a record that says suspend is one (Loop's suspend). The
  holding rule then decides from 15 min with no insulin.
- `absolute` wins over `percent` (AAPS sends both); a percent alone is Nightscout's change from the scheduled basal,
  `basal × (100 + percent) / 100`
  ([profilefunctions.js](https://github.com/nightscout/cgm-remote-monitor/blob/92d0834219aa771b5837dbcbf1baeb839a200cf6/lib/profilefunctions.js)),
  so −30 is 70 %; unknown when the scheduled basal isn't.
- A new record ends the running one; a temp that ran out goes back to scheduled.

## Automatic doses

**The automatic-dose guard** (`AutomaticDose`, cases `cases/automatic.json`; the rule is
[`../alerts/SPEC.md`](../alerts/SPEC.md) §2 "Automatic doses"): every source that reads insulin from a pump or a loop
asks it before an insulin record becomes a treatment. Automatic doses (auto basal, auto corrections, SMBs, automatic
boluses) are never treatments: a pump source sends them as `AutoDose`s to the hub, and no alert rule reads the hub, so
they never quiet an alert. A bolus she gave becomes a read-only treatment (*From your pump*) and quiets highs as rapid
insulin she logs. Per source: CareLink's `activationType` `RECOMMENDED` / `MANUAL`, the CSV's *Bolus Source* in
`contracts/history/carelink-csv.json` `manualSources`, Tidepool's `subType` `normal` / `square` / `dual/square`, Tandem Source's bolus `options` (`LID_BOLUS_REQUESTED_MSG2`)
standard, extended, quick, from the phone and late (0, 1, 2, 4, 5, 7, 8) are hers,
anything else (an unknown or missing type too) is automatic; Nightscout's dose is automatic when flagged (`isSMB`,
`type: SMB`, an `SMB` / `Temp Basal` / `Temporary Basal` event, Loop's `automatic: true`, tconnectsync's *Automatic
Bolus* notes), else hers; `hub` (a pump source's `AutoDose`) and a source the guard doesn't know are automatic.

## The treatment list

**For pump users** (`PumpList`, cases `cases/list.json`; docs/50 "Treatments"): a treatment a bolus detail names is her
pump's bolus, read-only wherever it came from (CareLink, an import, Nightscout), and reads as the pump says it
(`bolus`: plain, *2.1 of 4u* stopped short or still going in, an extended bolus's part now and slow part, an
unconfirmed bolus's programmed dose with "?"). Beside her entries a list adds (`rows`) the pump's unconfirmed boluses
(the ball pile; never treatments) and its automatic boluses grouped in runs (auto basal pulses never): a run ends after
an hour without a dose (`run_gap_s`), at any listed row between two doses, and at local midnight. A dose she logs
within 30 min (`near_s`) of pump boluses asks first and names each (`near`). The reservoir's daily use takes the
pump's boluses when it sends details, else the rapid insulin she logged (`given`): each unit once.

## The hub

Every pump source (`PumpSource`: MiniMed, Nightscout, AAPS's broadcast…) says who it is (`PumpSourceInfo`: id, model
family, where the algorithm runs, rank, its cadence and delay, Control-IQ's bolus window) and what it can say
(`PumpCaps`), and emits `PumpUpdate`s: the status (replaced whole) and rows upserted by their keys (`model.json`
`PumpUpdate`); `covers` clears the doses, intervals and bolus details of the span an answer mirrors (CareLink's). The hub (`PumpHub`: Android `:monitor`
`PumpHubImpl`, a `pump` flow beside the glucose hub; Mac `AppModel.pump`) keeps a `PumpFeed` per attached source,
15 days of it, and reads one:

- **Only the person's own pump** (`PumpPerson`; the rule, its cases and why: `../sources/sources.json` `pumps`,
  `pumpKeying`, docs/44 "Whose pump"): a source is read, stored and picked only while it is known to be the person's
  whose glucose shows. Another's, or one nobody can tell whose it is (EasyView), gives nothing, whatever its rank, and
  fills nothing of the read one (kin, imports); Android's `PumpState.withheld` names it for the settings. A followed
  wearer's source that says another pump model starts clean.
- **Only what the source can say:** a dose-only source's rates go (its insulin is in the slots), a rate source's auto
  basal pulses go (they are in its rates: never both); without the split every automatic dose is basal (and a rate
  source then keeps none); no minus unless sent; no active insulin, live bolus or maximum unless sent.
- **Fresh by its own cadence,** struck apart from glucose: old from `max(300, every + delay + 60)` s (glucose's rule,
  contracts/graph/freshness), lost from `max(3600, 2 × old)` (Nightscout's urgent "Last Clock" at 1 h).
- **The number now is the newest one** (`cases/hub.json` `iob`): an active-insulin point newer than the status's own
  wins, with its own time; the status's `t` stays. MiniMed Mobile's notification says the number every 5 min, offline,
  while the rest comes from CareLink. The card judges the number by its own time and the rate, modes and bolus by the
  status's; last heard paused or stopped, the number ages with the pause (contracts/graph/pump/shape.json `iobAge`).
- **One source at a time:** the highest-ranked fresh one (ties: the newer); none fresh: the one heard last; none
  heard: the highest rank. Re-picked every minute, so an old source hands over without a new update. An imported
  history (rank `imported`) is never read on its own (below).
- **What the renderer reads** (`PumpState.now(now, params)` → `PumpNow`): the link and its age, the rate and the flow
  (the rate's window at the last contact: old data shows the last rate known, struck; the flow by the clock), her
  usual, the scale, her typical peak, the overrides, the running modes, the bolus, active insulin, the alarm. A status
  that carries `usual` / `peak` (a follower's `sukrara` source: the wearer's Sukrara worked them out from a week the
  follower may not have, PROTOCOL-v2 "Pump") gives them as sent (`cases/hub.json` `said`). The
  settings this needs (`PumpParams`: window 30 min, corrections on, the scale automatic, the day from 07:00)
  are defaults until S1 makes them settings.

## One pump, two sources

Two sources can read one pump: AAPS's broadcast on the phone (Android, docs/54 I3: rank `phone_app`, offline) and the
Nightscout site that AAPS uploads to (`online`). Each says the loop system it reads (`PumpSourceInfo.system`, `aaps`;
null = its own), and two attached sources of one system are kin (`PumpKin`; `cases/hub.json` `kin`). The hub still
reads one of them (the pick above: the broadcast while fresh, the site once it is old); the kin only fills what the read
one doesn't say, so nothing counts twice:

- its rows from before the read source's first insulin row (as an imported history: the days before the broadcast
  started), an interval crossing that moment ending there;
- a series the read source has no row of at all, whole (AAPS's broadcast sends no automatic dose, mode, part or alarm:
  the site's SMBs, temporary targets, profile switches, running modes and parts show while the broadcast is read);
- the read status's empty parts (model, insulin left, batteries, the alarm) and the automation said last (a known one
  over unknown: the site's running mode, the broadcast's evidence of a closed loop).

A Mac never holds two sources of one system today; the rule is the same on both apps.

## Imported history

Import history's pump rows (Android's Tidepool download: `contracts/history/tidepool-pump.json`) are a source of rank
`imported`, stored and replayed like an attached source (`PumpHubImpl.imported`), never picked. They fill the time
before the read source's data (`PumpHistory.under`; `cases/hub.json` `history`): its rows before the read source's
first insulin row (active insulin, automatic doses, intervals, bolus details) go under it, an interval or mode crossing
that moment ends there, nothing after it. So the same insulin never counts twice (one source per moment), and a
second import upserts the same keys. A read source with no insulin rows yet takes the whole history. Two histories of one
pump (Tidepool's and Tandem Source's) never both speak for a moment: the one whose insulin rows reach later goes
first, the other only before it (a tie: by id). With no live
pump source nothing is drawn: the card's pump part needs a status (a renderer matter for later).

## The stores

What the hub merges is what the stores keep (`PumpStore`: Android `:core:data` `RoomPumpStore` in `pump.db`, Mac
`PumpFileStore` in `pump/`; both pass `cases/store.json`). A database and files of their own, beside the history and
treatments people already have, so a pump schema change never replaces those (docs/54 "A3: a database of its own").

| Store | One row | Key |
|---|---|---|
| `pump_status` | per source: who it is (`PumpSourceInfo`), attached or not, its maximum, its status with a time per part | source |
| `iob` | active insulin at every arrival | source, t |
| `auto_dose` | one automatic dose | source, t, bolus |
| `delivery` | a basal interval | source, start |
| `mode` | what ran | source, id |
| `pump_alarm` | an alarm, its code, when cleared | source, kind, t |
| `pump_part` | a part's session | source, kind, start |
| `pump_bolus` | a bolus's pump details (`PumpBolusDetail`): its time, delivered and programmed, the extended part {units, minutes}, how it ended, unconfirmed, the treatment it is (none for an unconfirmed bolus) | source, record |

- **Merges are the hub's** (`PumpFeed.accept` then `merge`): only what the source can say (its capabilities), a
  batch's doses of one kind at one time added up, the status replaced whole, the maximum kept until another is said,
  rows upserted by their key; `covers` drops the span's doses, intervals and bolus details the batch lacks (what a
  source lists in full there: CareLink's markers); active insulin, modes, alarms and parts are said as seen, never
  cleared by a span, except an imported history's (rank `imported`): its report lists everything there, so importing
  again leaves no row an earlier import placed at another time.
- **Doses by dose, not by slot** ([docs/53](../../docs/53-more-pumps.md) §4.3 said per 5-min slot): a source sends a
  dose again, and a slot's sum can't tell a repeat from a new dose; the slots are grouped when read (`PumpRate.slots`).
  Intervals by start and alarms by kind and time are the hub's keys: no source sends a record id for them yet.
- **Retention as readings:** nothing is deleted for its age. The hub reads 15 days (`replay` = `PumpFeed.window`:
  rows from now − 15 days, intervals, modes and alarms still running or ending inside it, each part's newest session).
- **Replay:** the sources attached when the app last ran come back at start, before they speak; a source that
  attaches starts from its stored rows. A source removed (or turned off) leaves the hub but keeps its rows as history.
- **Delete:** a change of whose glucose empties every store (Android: the person-change paths beside the readings and
  treatments).
- **The record id:** lowercase hex of the first 16 bytes of SHA-256(`<source>:<record>`), never the pump's own id or a
  serial.

## The synthetic pump (debug builds only)

`synthetic.json`: nine made-up days ending at now (the design prototype's day), as a dose-only pump-run 780G-like
source or a phone-run loop that reports rates, with any of 32 states on top (every delivery, automation, mode, bolus,
link and part state of [docs/53](../../docs/53-more-pumps.md) §1.4). Android `DebugReceiver PUMP`, Mac `sukrara-snap
pump` and `SUKRARA_PUMP` (docs/DEVELOPMENT.md "The synthetic pump"). Both apps run every state through the hub
against its `expect`.
