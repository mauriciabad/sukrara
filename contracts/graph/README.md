# Graph fixtures (shared by Android and Mac)

"One graph everywhere" as data: each `*.json` here holds `cases` that both renderers must decide the same way.

- Android: `GraphFixtureTest` in `:core:graph` (`cd apps/android && ./gradlew :core:graph:test`)
- Mac: `GraphTests` (`cd apps/macos && swift test --filter GraphTests`)
- `status.json` also through each app's alert rules, as the wearer's device and as a follower's: `StatusFixtureTest`
  (`:core:alerts`), `StatusFixtureTests` (AppTests, `CardAlertsMapping`)
- CI runs both (`.github/workflows/checks.yml`); `tools/check` reminds you to add a case when the card code changes.

A case: `name`; optional `settings` (alert settings JSON, ../alerts/SPEC.md §3, missing keys = defaults);
`reading` `{t, sgv}`; `treatments` `[{id, k: rapid|long|carbs|note, a, t, n?}]`; all times are seconds relative to
"now" (negative = past). Optional `before` `[{t, sgv}]`: the readings before `reading`, oldest first, for what the pill says
while a trend keeps the alert quiet. `expect`:

| key | meaning |
|---|---|
| `paused` | optional: this device's Mute of a side in force, side (`low`, `high`) → its end in seconds from now; it covers every kind of the side, very low and extremely high included (round f30) |
| `allMuted` | optional: this device's *Mute all*, its end in seconds from now or `"never"` (until turned back on, AlertEngine.NEVER) |
| `status` | `none`, `needed:<kind>`, `taken:<kind>:<treatment id>`, `paused:<kind>` or `muted` (in range or no current reading while Mute all is on) (AlertStatus) |
| `until` | for `taken`, `paused` and `muted`: its end, seconds from now |
| `badge` | `null` or `{kind, text, short, tonal}` (StatusBadge.look, English words); `until` is `"never"` for Mute all without an end. A paused badge without an end reads "Muted"; the `muted` badge (kind `muted`: neutral colour, the "notifications off" bell) reads "Muted · 1h 20m" or "Muted" (until you turn it off), short "Muted" (../alerts/copy.json `pill`) |
| `last` | `null` or `{id, until, with?}` (LastTreatment.of; `until` null = its kind mutes nothing; `with` = the carbs drawn with running insulin, `{id, until}`, absent = none) |
| `amounts` | `{id: "4.5u" \| null}` (TreatmentMarks.amount, in English: an amount is written with the language's decimal separator, Spanish "4,5u", as the `es` label cases check) |

## Treatment label layout (`labels/*.json`)

The layout dump: which treatment labels are drawn, where and with what text (rules: docs/16-graph.md, "Treatment
labels"). Run by `GraphFixtureTest.labels` (Android) and `-graphselftest` (Mac), which also checks that SF Pro's real
width of each label fits the width model. A case: `name`; optional `locale` (`es`: the labels' times in Spanish, "1 h 35 min", "ahora", and their amounts with a decimal comma, "4,5u": the widths the Spanish card lays out, #77); `chart` `{w, h}` (the chart's area, dp); `hours` (window);
`pct` (time in range has data, so the % column shows where the chart is ≥ 240 dp wide); `treatments` as above
(`k`: rapid | long | carbs | note; times relative to "now"). Optional `marks` (Treatments on the graph): absent = the defaults (carbs: point
only), `"all"` = every part of every kind, or `{kind: [point, line, amount, time]}` (missing kinds = their default). Optional
`fontScale` (the system font size, absent = 1): the chart's text scale is it capped to 1…1.3 (`GlucoseGraph.textScale`):
the labels, their rows and the side columns' widest labels grow by it; the geometry (marker spacing, the gap between labels, the 90 dp second-row threshold) doesn't. A treatment's optional `look` (a pump entry, `MarkLook`: `unconfirmed` the ball pile, its amount with a ?; `meal-less|usual|more` a meal's level, its word) gives its own label words, shown whatever the kind's label settings (`pump/marks.json`). Optional `hourDent` (a pump card: `PumpDent.hourX`, dp): the axis row up to it is the badge stack's, so a label there slides clear of it instead of being cut. The file's `pctLabel` and `valueLabel` stand in for the widest
% label and the widest value on the right (dp; the real ones are measured with the drawing font): each side column is
it plus the gap of `layout/rules.json` on each side. `expect`:

| key | meaning |
|---|---|
| `plot` | `[left, right]` of the plot, dp from the chart's left (± 0.5) |
| `lanes` | label rows the chart allows (1, or 2 from 90 dp tall) |
| `labels` | every label left to right: `ids` (its entries in label order), `text`, `lane` (0 = the axis row, 1 = under it), `x` (its centre, dp, ± 0.5) |
| `dropped` | the groups left without a label (entry ids), in placing order |

Positions are rounded to 0.5 dp; Android computes in `Float`, the Mac in `Double`. To add a case, write it with an
empty `expect`, run `GraphFixtureTest` (`--rerun`: Gradle doesn't see the fixture files as inputs), check the dump in
the failure message against the rules, paste it, and run the Mac self-test.

## The card's words (`words/words.json`)

Every word the card draws, English and Spanish (#77): the pill (*Eat carbs* / *Come hidratos*, *45m left* / *quedan 45 min*), the short durations (`duration_*`), the slots' periods and names (`period_*`, `slot_*_short`), the value's place (`card_*`), the range words and the chart's *Now*. Keys are Android's `core/graph` string names; run by `CardWordsFixtureTest` (Android, the resources' raw text in each language) and `CardWordsFixtureTests` (Mac, `CardWords.drawn` filled with the file's sample arguments). The Mac keeps these words in code (`CardWords`, SukraraGraph/A11y.swift: the widget extension has no String Catalog), so this file is what keeps the two in step. `layout/rules.json` `warmup` lists the Spanish warm-up words too (`es`), and the Mac renders the whole layout matrix a second time in Spanish (`LayoutTests.spanishWordsLayOutTheSameOnEverySurface`).

## Where the sensor badge goes (`place/place.json`)

One decision for every surface (docs/FEATURES.md, "Sensor badge"): `GlucoseCard.sensorSpot` on both platforms, the
badge's box in the chart and the room it keeps free of treatment labels. Run by `GraphFixtureTest.place` (Android) and
`-graphselftest` (Mac). `rooms`: `{label, room}` = `GlucoseGraph.sensorWidth(label)` in the `TextModel` (dp, ± 0.05).
A case: `name`; `card` `{graph, value, axisLabels?, sensorTime?}` (the WHOLE card, also for surfaces drawn in parts);
`sensor` `live` (13 days left) | `warmup` | `ended` | `none`; `age` (the newest reading's, s); optional `chart`
`{w, h}`. `expect`: `spot` `graph` | `none` (no badge beside the number: the user, 2026-10-21), and with a chart `box` `[x, top, h]` (dp, ± 0.05; no second
label lane). `tools/check` (`graph-surface`) makes every surface go through this decision.

The badge takes no room in the label lanes: it is drawn last, over the time row, with its outline erased from what
passes under it, so it never moves a label or adds the second row (`layout/rules.json` `badge`, below).

On a pump card the badge stack (`pump/badges.json`, below) sits on it, and `dent` pins the dent: `PumpDent.of` takes
the chart's height (the band from `PumpArea.fits`), the sensor badge's `label` or none, `lane1`, `fontScale` and the
card's `parts`; `expect` `band`, `room` (the rows the bottom part holds: three with the band, one without; one more
without a sensor badge; four items at most), `rows` (`[text, top]` bottom up, dp ± 0.05) and `x` (`[band, marker lane,
hour row]`: where each dented layer starts again, the row's `TextModel` room + the erased outline + 3 dp; null = not
dented). The plot and its % column keep their left edge; a pump card's hour row is dented by the sensor badge too, so
its treatment labels slide clear (`labels/*.json` `hourDent`). Run by `PumpBadgesFixtureTest` (Android) and
`PumpBadgesFixtureTests` (Mac).

## Sensor life (`sensor/*.json`)

The sensor badge and the countdown ring (docs/FEATURES.md, "Sensor life"). Run by `GraphFixtureTest.sensor` (Android)
and `-graphselftest` (Mac). A case: `name`; `start`, `end` (the sensor's, seconds relative to "now"); `countdownHours`
(the window); `latest` (the newest reading's time, `null` = none); optional `warmup` (the warm-up's end; default
start + 60 min) and `said` (when the source said the sensor ended). `expect`:

| key | meaning |
|---|---|
| `label` | the badge text, English words: ≥ 24 h left → whole days (`13d`), ≥ 1 h → hours (`20h`), else minutes (`45m`); past the end the time since it, floored the same and negative (`−9m`, `−2h`, `−1d`; `0m` in its first minute) |
| `pastEnd` | past its end, its readings still come (#343; `../sensor/life.json` `phases`; absent = false): the value stays, with the `pill` |
| `ended` | its readings have stopped, or the source said it ended: "Sensor ended" once its last value is old (#3) |
| `life` | the disc's arc: share of the sensor's life left, 1 → 0 (± 0.001) |
| `warmup` | while warming up (no reading since the start, ≤ 15 min past the warm-up's end) the card's figure, minutes rounded up (`42m`), from 60 of them hours (`1h`: one rounding, so 59:15 left is `1h`), `Almost ready` from the warm-up's end until the first reading (never `0m` or less); `null` = not warming |
| `pill` | the sensor's pill for a reading at `latest` (`StatusBadge.sensor`, English words), `{kind: "sensor", text, short, tonal}`: past its end → "Replace sensor" beside the value; ended with a fresh or late reading → "Ended · Replace sensor" beside it; ended without one (none, or old) → "Replace sensor" under "Sensor ended"; else `null`. With `renew` (where a new sensor is started: `here`, the default, or `libreApp` / `dexcomApp` / `juggluco` / `itsApp` for LibreLinkUp, a Dexcom read through its app or Dexcom Share, Juggluco and a Nightscout site's uploader, `pump` for MiniMed: the pump reads its sensor) the words name that app: "Ended · Replace in Libre app", "Replace in Dexcom app", "Replace in Juggluco", "Replace on your pump" |
| `ring` | the ring over the main ring: warming → the warm-up done (fills 0 → 1); else the countdown, share of the window left; `null` = no ring (more than the window left, or ended) (± 0.001) |

## Clock (`clock/*.json`)

Clock times in the device's 12/24-hour setting rather than the locale's default, and the graph's hour labels
(docs/FEATURES.md, "Languages"). Run by `GraphFixtureTest.clock` (Android, `graph/ClockText.kt`) and `-graphselftest`
(Mac, `Clock`). A case: `name`; `locale` (BCP 47); `minute` (of the day, UTC); `hour24` (the setting). `expect`:
`time` (the clock time, e.g. `9:08 PM`) and `axis` (the hour label, `21:00` / `9 PM`). U+00A0 and U+202F compare as
plain spaces.

Not covered yet: mute-line endpoints.

## Time shares against a goal (`share/*.json`)

How a time-in-range share is written next to its goal (report card / Mac report rows, the coverage note; the rings'
number is whole, `mark/*.json`). Run by `GraphFixtureTest.share` (Android, `ShareText` in graph/GlucoseMetrics.kt) and `-graphselftest`
(Mac, `ShareText` in SukraraGraph.swift). A case: `name`; `x` (the share, 0..1); `goal` (`veryHigh`, `above`,
`inRange`, `below`, `veryLow`, `coverage` = at least 70 %, or `null`); `locale`; `expect` (the number without "%").
Rule: whole percent from 10 %, one decimal under 10 %, and more decimals (up to two) whenever the rounded number would
be on the other side of the goal than the value; a non-zero share that rounds to 0 is `<0.1`.


## Glucose report (`report/report.json`)

THE report's periods and window (Android `Report` in core:graph, run by `GraphFixtureTest.report`; Mac `GlucoseReport`,
`ReportFixtureTests`). The periods are the settings schema's `reportPeriod` (1, 7, 14, 30, 90 days; 90 = the longest,
what the history fill and Import history reach); `opens` the one a report starts on; a period ends at now rounded down to `stepS` (300: counted again
every 5 minutes) and covers the `days` before it. A case: `name`; `days`; `now` (seconds after the fixtures' now,
default 0); `readings`: runs of `[from, to, every, mg/dL]` in seconds relative to the fixtures' now. `expect`: `empty`,
or `coverage` (`ShareText.coverage`), `lowCoverage` (under `minCoverage`, 70 %: the report's note), `inRange` (its share
against its goal) and `mean` (mg/dL, rounded). Covers 90 days full, a 31-day store in a 90-day period, 64 / 62 of 90
days on either side of 70 %, readings older than the period, shorter periods inside a 90-day history, 129,600
one-minute readings, nothing in the period and the 5-minute step.

The coverage note's loudness (`notes`): none from 70 %, `quiet` from 50 %, `clear` from 25 %, `strong` under 25 %
(the reasons are in the file's `_about`); each case's `note`.

## Metrics over the stored history (`metrics/stored.json`)

Which readings a metric beside the value counts: the stored history's last 90 days, also the days before the 31 the
card holds (Android `MetricsCache(history, now, older)`, `GraphFixtureTest.storedMetrics`; Mac `SlotNumbers.of(chart,
all:)`, `StoredMetricsFixtureTests`). A case: `window`, `readings` (as in the report's), `expect` `inRange` (the
ring's whole number), `coverage`, `mean`; `held` splits the readings into the card's own and the older ones.

## Time-in-range marks (`mark/*.json`)

The ring's crown / laurel and the % column's crown (docs/FEATURES.md, "Time-in-range marks"). Run by
`GraphFixtureTest.mark` (Android) and `-graphselftest` (Mac). A case: `name`; `tir` (`veryLow`, `low`, `tight`, `target`,
`high`, `veryHigh` shares, missing = 0, and `coverage` of the window); `range` (`inRange` | `tight`). `expect`:

| key | meaning |
|---|---|
| `mark` | `none`, `laurel` (≥ 90 % as shown) or `flowers` (≥ 95 %), by the share alone, or `crown` (nothing outside the range); all only with ≥ 70 % coverage |
| `text` | the ring's number (`ShareText.whole`): whole percent only, `100` only for all of it and `0` only for none (else `99` / `1`; #297) |
| `column` | `[below, in range, above]` as the % column shows them (largest remainder; in range is 100 only when it is all) |
| `crown` | whether the column's 100 wears the crown |
| `flower` | the laurel's flower (`Bloom`): `none`, `lavender` (95), `forget_me_not` (96), `daisy` (97), `cherry` (98), `rosette` (99 and the crowned 100) |

## Range word (`range/range.json`)

The range in words under an out-of-range value, so no card says it by colour alone (#26, WCAG 1.4.1; docs/FEATURES.md,
"Range in words"): `RangeState.shown` on both platforms. A case: `name`; `sgv`; optional `age` (the reading's, s,
default 60), `bands` (the person's, missing = the defaults) and `pill` (`{kind, tonal}`, the status pill the card draws;
absent = none). `expect`: `range` (`very_low`, `low`, `high`, `very_high`, `extremely_high` or `null` = no word) and
`text` (the English word drawn). Where it goes on each surface is `layout/rules.json` `status` (`value.range`).

## Pills per surface

What the value's place says in pills (the status pill `value.status` / `value.pill`, the range word `value.range`),
decided by the renderer from two style inputs the place around the card sets, never from the surface's name
(`layout/rules.json` `status`, facts `ground` and `rangeSaid`):

| Place | Status pill | Range word |
|---|---|---|
| Widgets, lock-screen widget, app panel, *Sensor ready* | yes | yes (#26), unless the pill says the side |
| Android glucose notification, title naming a level alert (`rangeSaid`: "Low · Eat carbs", "Lows muted") | yes | no: the title says it in words |
| Android glucose notification, no alert in the title | yes | yes |

**Contrast on any ground** (`PillContrast`, both platforms; Android `PillContrastTest`, Mac `PillContrastTests`): a
pill sits on `CardStyle.ground` (a surface that paints the card itself: Android's colourised notification, its range
colour or the stale grey) or else on the palette's surface. A filled pill's fill reaches 3:1 against it (WCAG 1.4.11)
and its words 4.5:1 on the fill (WCAG 1.4.3); a tonal pill and the range word are faint tints whose words carry them,
so only their words count (4.5:1 on the tint over the ground). A pill that fails is drawn in the ground's ink (black
or white, whichever stands out more) with the other ink for its words: "Muted · 45m" on the red notification. Outlined
range words on a colourised card keep the ink the surface chose for its own colour.

## The value with a pill

A pill (the status pill or the range word) costs the number little (round 3 of #36; the owner, 2026-11-14: "when
there are pills under the glucose value, the value's text size is decreased … it's fine to decrease it a little";
Android `ValueFace.drawNumber`, Mac `GlucoseCard.drawValue`, tests `PillValueSizeTest` / `PillValueSizeTests`). The
number keeps at least **85 %** of its size without the pill (`PILL_KEEP` / `pillKeep`), the slots never change, and
the place is the first of:

1. **Under it, the number whole**: the pill row right under the number's baseline (the digits have no descent; a gap
   of 0.15 pill heights), the number and the row centred together in the box.
2. **Beside it, the number whole**: after the arrow, when the pill's short words (or the range word) fit there.
3. **Under it, the number down to 85 %.**
4. **Beside it with the pill's icon**, the number whole or down to 85 % to make room. In Android's notification the
   sensor's pill keeps a word there when 85 % makes room for it, and that word is the action (*Replace* / *Cambiar*,
   Android's `badge_replace_sensor_verb`), not *Sensor*: collapsed, nothing else there says what to do (#343).
5. **Under it, the number as large as the row allows**, while the number's box keeps 26 dp (the last resort: a
   110 × 48 value widget); else the pill is left out (`(no room)`).

The late reading's time shares the pill's row, else has its own row under the number. Where the pill goes is the
layout report's `[row]` / `[beside]` (stripped by the `status` rule: the same pill on every surface, wherever it
sits). The PoC gave the row its whole height (`widgets/poc.json` lists the number's box as a difference there).

## Ranges at their limits (`range/bands.json`)

Which range a value is in (#181; the owner, 2026-11-12: "the 70 is the threshold, but 70 itself is excluded from the
interval -> (70, 55) is low [55,-Infinity) is very low"): the low limit is the first value in range, every other
limit the first value of the range beyond it, very low ≤ 55 < low < 70 ≤ in range < 180 ≤ high < 250 ≤ very high,
very good from the low limit up to and including its own (140), extremely high's colour from its limit (300). `Bands.of`
on both platforms (Android `stats/Bands.kt`, Mac `Model.swift`), the one decision behind every colour, range word,
status bar / menu bar side, notification style, time in range and the report. Run by `GraphFixtureTest.bands`
(Android) and `BandsFixtureTests` (Mac). `cases`: `name`, `sgv`, optional `bands` (`{veryLow, low, tight, high,
veryHigh, extremelyHigh}`, missing = the defaults); `expect` `band` (`Bands.of`: `VERY_LOW` … `VERY_HIGH`) and `colour`
(the palette's colour of the value, `GraphPalette.at`: a band's, or `extremelyHigh`). `spans`: the whole values each
band holds (`Bands.span`, `[lowest, highest]`, `null` = open-ended), as the report and the ring order write them. `tir`:
readings 5 min apart (`sgv`), the last 5 min before now; `expect` each band's share of time in range. The alert rules
are separate settings with the same comparison (../alerts/SPEC.md §1: low below its threshold, very low at or below
its own, highs at or above theirs).

## Spoken sentence (`spoken/*.json`)

THE sentence TalkBack and VoiceOver say for the card on every surface (#25; docs/FEATURES.md, "Spoken sentence"): `A11y`
on both platforms. Run by `SpokenFixtureTest` (Android) and `SpokenFixtureTests` (Mac). Every case's `expect` is
`{en, es}`, the exact sentence; `{time}` stands for `Freshness.timeText` of the reading (the clock's own format).

`card.json` (`A11y.card`): optional `reading` `{age, sgv, rate?}` (absent = none yet), `history` `{sgv, hours}` (a reading
every 5 min before it at that value), `sensor` `{start, end}` (s from now; warm-up ends an hour after the start),
`status` (`needed:low|high`, `taken:carbs|rapid:<end>`, `paused:low|high:<end>`, `muted:<end>`; `<end>` = s from now or
`never`), `unit` (`mmol`; default mg/dL; ../settings/units.json) and `card` (the place's style:
`value` (default true), `graph` (the chart's hours; absent = no chart), `badge` (default true), `rings`
`[{kind, window, range?}]` (absent = by the pump: its active insulin alone), `side` (`left`), `temporary` (`before`), `sensorTime` (default false), `countdownHours`), and `pump` (a pump card's input, as `pump/slots.json`'s
`pump`: the active-insulin shape and the pump's states are said after the value, each its own sentence).

`slots.json` (`A11y.metric` / `A11y.last`): `slot` `{kind, range?, window, text}` (`text` = the number the slot draws,
`<0.1` / `>99.9` included) or `last` `{k, a, age}` with an optional `with` (the carbs drawn inside running insulin); `state` (a pump state's slot, `A11y.pumpState`) or `shape` (the active-insulin shape,
`A11y.pumpShape`: a pump input as `pump/slots.json`'s, `shown` = the states the slots beside it show, empty = the
shape alone; `iob` / `rate` null = none sent).

## Trend arrow

THE trend and its arrow are in [`../trend`](../trend/README.md) (#204): every surface draws the arrow of the reading's
trend (`bands.json`: the band's text, words and doubling; the drawn angle, continuous). Android `TrendFixtureTest` (plus
the glucose notification's title in `LiveNotificationContentTest`) and `TrendEverywhereTest`, Mac `TrendFixtureTests`
(plus the menu bar and alert titles in `MenubarTitleTests`) and `TrendEverywhereTests`.

## Freshness steps (`freshness/freshness.json`)

What every glucose surface shows as the latest reading ages (90 s time, struck + grey + "no trend" ring once old, 20
min "no readings" icon, 3 h no chart), through the one shared `Freshness.look` per platform. **Old** (`stale`, #216)
comes once the source's next reading is overdue, never before 5 min: `max(300, every + delay + 60)` s, `every` the
source's cadence seen in the readings (`ReadingCadence` on Android, `Freshness.every` on the Mac: the lower middle of the
newest 6 readings' gaps, within 1–5 min; before 6 readings the source's declared `start_every_s` when it has one,
MiniMed's 300) and `delay` its `delay_s` in [sources.json](../sources/sources.json) (Android
per reading id, the Mac by its one source). Each point carries it (`GlucosePoint.staleS`, `GraphReading.stale`); a case
with `stale_s` pins a 5-minute source's steps; a sensor past its end keeps
its value with the `past_end` flag while its readings come (#343); one that has ended keeps its last value with the `ended`
flag until it is old, then is "Sensor ended" (#3). The file also holds the
**surface registry** (`surfaces.android` / `surfaces.mac`: id → files): `FreshnessFixtureTest` (Android, Robolectric on
JDK 21) and `-graphselftest` (Mac) render every case through one adapter per surface id and fail when a listed surface
has none; `tools/check` `freshness-surface` scans the listed files (no value formatted outside the look, no own
thresholds). A new glucose surface: add it to the registry, write its adapter on its platform. `steps` pins the redraw
times (`Freshness.nextChangeAt`), which `FreshnessFixtureTest.night` replays with Android's alarm. `times` pins what the
reading's time says (`Freshness.timeKind`: `time` = the clock time, today's and at most 12 h old; `day` = the weekday
with it, from 12 h or on another day; `date` after 6 days), run by `FreshnessFixtureTest.times` and
`FreshnessFixtureTests.timeKinds` in UTC. `pump` pins a pump card's own freshness (docs/54 G7): its old and lost
ages from the source's cadence, the redraw steps a kept picture folds into the glucose's (`PumpCard.nextChangeAt`), and
the shape's face and the slots at each age; `FreshnessFixtureTest.pump` and the Mac's GraphTests.

## The mini graph (`mini/mini.json`)

The mini graph's rules, in shares of its box whatever its size (Android `MiniGraph`, on the song's cover; the Mac's
`Spark`, in the menu bar; Sukrara Aura's own check is `../watchface/aura`, SPEC.md §6.5). Run by `MiniGraphTest`
(Android) and `SparklineTests` (Mac). x 0 = the oldest age shown, 1 = now; y 0 = the box's top, 1 = its bottom.

`box`: the glucose its height holds (`span`, mg/dL: a slope always means the same speed), the oldest age (`maxAge`, min),
the series' `step` and how far a reading may be from it (`tolerance`, min), and the `band` past each edge that what runs
over is squeezed into (a share: `[4, 14]`). `axis`: `[age, x]`. `squeeze`: `[y, y squeezed, strength]`. A case: `name`;
`age` (the newest reading's, min) and `values` (mg/dL, newest first, one every `every` min, default 5; `null` = missed);
`low`, `high` (the person's range, default 70 and 180). `expect`: `null` = nothing is drawn, or `steps` (how many, back
from the newest reading), `missed` (the ages of those without a reading, as far back as the oldest one), `mid` (the
glucose at the box's middle) and `points` (`[age, mg/dL, x, y squeezed, strength]`; not every one). All ± 0.0002.

## The PoC's widgets (`widgets/poc.json`)

The owner (#181): "the widget was already looking good in the PoC … ensure all widgets look almost the same in many
many variations and scenarios … ensured deterministically, not with a rule for LLMs". `widgets/poc.json` is the PoC's
own answer for 350 widget cards: the three widget kinds at every Android and Mac widget size of
`surfaces/surfaces.json` (as card sizes, margins off), every scene of `layout/scenes.json`, with its default settings (no rings
at all and the last treatment at the end are no settings any more, #315). For each: the value (and struck), whether a
time shows in the value's place (the PoC: never while fresh, no "now"), the trend mark, the slots, what each
time-in-range ring writes in its centre (`rings`, the layout element `slot.text`: the number alone, no "%"), the chart's
window, the % column and the boxes of the number, the slots' row and the plot. The last-treatment ring's centre isn't part of it: the PoC
wrote the amount as the main number, Sukrara the time since the treatment with the amount under it (#206, the owner's
request), which `layout/rules.json` `last` (the time, shared by both platforms) and `lastSlot` (time over amount, both
inside the ring, at every font scale) pin instead.

- Android: `CardLayoutTest.widgetsLookLikeThePoc` draws each case with the widgets' real style (`widgetCardStyle`), native
  text measuring at 3×: every field equal and every box within `boxTolerance` (2 dp; the same Google Sans Flex).
- Mac: `LayoutTests.widgetsLookLikeThePoc` draws each case with the Mac widgets' style: every field equal (SF Pro Rounded
  is narrower, so the boxes are Android's to match).
- `differences`: what deliberately departs from the PoC, by field and scene, with the reason (today: a sensor past its
  end that keeps sending keeps its value, #3; time in range with a limit in the range beyond it, #181). With `numbers`
  the field is still compared, every number masked (`#`): only the numbers may differ. A change to the card that breaks a case either restores the PoC's look
  or adds a difference the owner agreed to; the file itself is never edited by hand.
- Made from the frozen PoC, never by running anything inside `poc/`: copy `poc/spikes/showcase-android` (and link its
  sibling spikes) to a scratch directory, set the copy's `jvmToolchain(21)` and Robolectric's `--add-opens` JVM
  arguments, put `tools/graph/poc-widgets/PocWidgetDump.kt` in its `app/src/test/kotlin/app/mauri/sukrara/graph/`, run
  `CONTRACTS=<repo>/contracts SIZES=<sizes.json> DUMP_OUT=<dump.json> ./gradlew :app:testDebugUnitTest --tests
  '*PocWidgetDump*'` (`sizes.json`: surface id → the Android and Mac widget sizes of `surfaces.json`), then
  `python3 tools/graph/poc-widgets/contract.py <dump.json> contracts/graph/widgets/poc.json`.

## Surfaces and layout across surfaces (`surfaces/surfaces.json`, `layout/*.json`)

"Things like this cannot happen again" (the user, 2026-10-21, after a badge move reached one surface only).

- `surfaces/surfaces.json` is THE registry of every place that shows the card or its value, per platform: `id` (the
  `CardSurface` enums list exactly these), `kind` (`card`: draws through `GlucoseCard.draw` / `image`; `glyph`: text and
  icons the system lays out, from `GlucoseCard.face`), `files`, `entry` (the real entry path the tests call), `parts`
  and `sizes` (card surfaces); plus the renderer's `owners`, the `api` a surface may use of the renderer's namespaces,
  and `value_text_ok` (files that write a glucose value as data or event text). `tools/check` (card-surface, card-api,
  card-text) holds the code to it.
- `layout/scenes.json`: the scenes (synthetic readings by integer maths, treatments, sensor states; `now` fixed, UTC)
  and settings variants every surface is rendered with. `pause` = the source waits for LibreView's maintenance
  (`CardPause`, docs/45): `until` s from now, none = no end known; once the value's place has no value it says
  *LibreView maintenance* / *until 23:00* (`value.pause.text`) and a graph-only card's pill the same (`graph.age`
  `pause`).
- The renderer reports what it laid out (`CardLayout`: element, box, what it shows; `(no room)` = decided but left out
  for room, `[...]` = how it was placed). `CardLayoutTest` (Android) and `LayoutSelfTest` (Mac, in `-graphselftest`)
  render every registered surface through its real entry path at each size, for every scene and settings variant.
- `layout/rules.json`: for each rule, the elements and the facts (`by`) they may depend on: all renders with the same
  facts must show the same elements (the surface is never a fact). `mode: subset`: the shown slots must be one priority
  order cut at different lengths. `box`: positions relative to the chart's bottom-left count too.
  `gaps`: a column whose margins are one constant: from the `column` element's box to the boxes of its `labels`
  elements (the text as drawn, measured with the drawing font) there are exactly `gap` dp on the `align` side (to
  each label) and on the other side (to the widest), whatever the surface, size, labels or platform.
- `layout/rules.json` `distribution`: the distribution's dot pitch, dot radius and the outline erased around the dots
  (`cut`, dp); both renderers' constants must equal them and every drawn distribution's erased box
  (`chart.distribution.cut`) is its dots' box (`chart.distribution.dots`) plus `cut` on the right and the top.
- `layout/rules.json` `badge` `covered`: an hour label the sensor badge's erased outline would cut into is left out and recorded as
  `chart.hour.covered` (compared as `time.text`, so the labels stay laid out as if the badge weren't there); no drawn hour
  label starts inside the badge as drawn (`chart.sensor.drawn`) plus its erased outline (#71).
- `layout/rules.json` `warmup`: a warming-up sensor's time left never passes for a value (#27): every render whose
  value's place shows the warm-up (`value.warmup`) draws it at most `maxText` dp tall and labelled
  (`value.warmup.text` starts with one of `words`: `Warming up · 40m`, `Almost ready`).
- `layout/scenes.json` `scroll`: scrolled charts (the app panel, the Mac dropdown), each case a scene and how far back
  (`back`, s) the window ends and, zoomed, how long it is (`span`, s), rendered through the scrollable surfaces' entry
  paths (Android `PanelScrollTest`: `PanelCard` with a `ChartScroll`; Mac `PanelScrollTests`: `PanelView`'s
  `ChartScroll` and `ChartEase`): the chart must equal the chart of the visible data alone (every reading and treatment
  outside the window removed, now = the window's end, the time shown = the window's length), its y range (`chart.y`)
  the visible readings', the Now pill (`chart.now`) only when scrolled or zoomed, treatment labels only up to
  `treatmentLabels`, and `expect` (font-independent: `chart`, `chart.pct`, `chart.y`, `chart.window`,
  `chart.markers`) on both platforms.
- `layout/expect.json`: the shared rules' answers, exactly the ones Android's card and glyph surfaces produce (but
  not those the song's cover alone gives: the Mac has none),
  written by `CardLayoutTest` with `-Dlayout.write=true` (review the diff: it is where Android and the Mac agree;
  without it the test fails on any answer that changed, is new or is no longer rendered); the Mac checks its own
  surfaces against it and fails on an answer that isn't there.
- Facts: `scene`, `settings`; `unit` (the glucose unit the card writes in: `mgdl` / `mmol`); `face` (the surface shows a value: a card with one, or a glyph surface), `value`
  (`true` / `false` for cards, `glyph`), `graph` (`true` / `false`; `bare` = one without treatments, the song's cover; `false` too where words took a low card's chart, `lowCard`), `labels`, `side`, `hours`, `sensorTime`, `badge` (the card style),
  `rings` (`KIND:window:RANGE:marks,…|by pump / own|last / -`), `chart` (`WxH` dp), `pctWide` (chart ≥ 240 dp), `lane2`,
  `sensorShown`, `part` and `box` (the part and box the slots were laid out in).

## The active-insulin shape (`pump/shape.json`)

A pump card's main slot (docs/50 "The active-insulin shape", docs/54 G1), run by Android `PumpShapeFixtureTest`
(`:core:graph`) and Mac `PumpShapeFixtureTests` (GraphTests). The card's pump input is `PumpCard` on both apps (built
from the pump hub's state by `PumpCard.of`); the renderer decides `PumpFace` (what it shows) and `PumpInks` (its colours).

- `tone`: for active insulin `v`, her typical `peak` and the card's ground (`grounds`), the log fill's `strength`, its
  `lstar`, the `fill`, the text picked by APCA (`ink`: `navy` / `white`, `inkHex`), the line under the
  number (`rate`, its unit too), and their WCAG `ratio` / APCA `lc` (`#RRGGBB` exact, ratios ± 0.006). Each app also sweeps 0–15u
  at three peaks in both themes and checks the floors: number ≥ 3:1, the line ≥ 4.5:1 or Lc 60.
- `border`: the low fill's border weight, 1 − smoothstep(v ÷ 0.45u).
- `fit`: *The words on the shape*, below.
- `faces`: a `card` (`iob` null = no data; `age` s; `rate` u/h, null = no live rate; `usual`; `flow` and `overrides`
  as contracts/pump/model.json ids; `bolus` `[delivered, programmed]`; `extended` `[seconds left, length]`;
  `sendsIob`), the shape `kind`, *Full at*'s `fixed` rate (else twice `usual`), the pump states a slot beside shows
  (`shown`) and the `locale` → `expect`: `outline` (`drop` / `cookie` / `octagon`), `level` (the point, 0–1), `body`
  (`insulin`, `ground`, `paused`, `stopped`, `old`, `missing`), `border` (`none`, `band`, `fade`, `dashed`, `ring`),
  `ring` (the outside ring's share), `main`, `under` and `underKind` (`rate` / `word` / `none`), `icon` (a state's on
  the shape alone), `strike`; `expect` null = no shape (iLet).

**The words on the shape** (`PumpWords`; the owner, #315: "the texts should be larger, and get way closer to the shape
edges", the rate "as much as possible", then "a slight bigger margin"). The words are rows centred in the outline's
*text circle* of radius R: the drop's round body, the octagon's inner circle, the cookie's valleys plus a quarter of the
ruffle; a border takes 1.15 of its width off R, a bolus's ring 1.95. Every row is as wide as its text with each digit as
wide as a 0 (so a size never moves with the digits) and as tall as its capitals; a row's corners are cut by 0.16 of its
height. All corners stay a margin inside the circle: 0.16 R from the fill's edge, 0.09 R from a band (0u, a low fill, no
data), 0.07 R from a bolus's ring. The line under the number is 0.44 R (0.56 R in a bolus's ring) and at most 1.5 R wide;
a state's icon over the number is 0.56 R; rows are 0.13 R apart. The number is then the largest that fits, up to 1.18 R
(1.35 R alone). The line gives way in steps of 3 % while it is over 0.62 of the number, down to 7 dp for a rate and 4 dp
for a word; there a rate (or a bolus's "of 6.5u") goes when the number isn't 1.2 times it, a state's word stays. The
`fit` cases give the radius, margin, gap and text measures (`width` and `cap` in em) and expect the sizes, the baselines
and the icon's centre from the circle's centre (± 0.02).

## The metrics beside the glucose (`pump/slots.json`)

Which metrics a card shows, in what order and where, and what a pump's statuses say (#315; docs/50 "Slots and their
priority", docs/54 G2 / G2b), run by Android `PumpSlotsFixtureTest` and Mac `PumpSlotsFixtureTests` through the
renderer's own decision (`MetricPlaces` on both, from Android `GlucoseCard.arranged`, Mac `GlucoseCard.arranged`), the one
every card, the Live Update and the spoken sentence take:

1. `n` = the smaller of the places that fit and the place's *Metrics shown*. A pill under the glucose (an alert's or the
   pump's, `StatusBadge.card`) takes a pump card's third place. None: the glucose alone, temporary ones included.
2. The person's three metrics by rank, without those that have nothing to show (no data for a quarter of their period;
   active insulin without a pump that sends it: nothing is made up). Not chosen = by the pump. The first `n` stand.
3. The temporary ones by priority: insulin stopped, suspended, a bolus, an extended bolus, automation limited, manual
   mode, more insulin, less insulin, the last treatment (with a pump never its own boluses), sleep. Only those switched on
   (*Pump status*; insulin stopped always shows) and fresh (none on old pump data).
4. Each takes a free place, else that of the lowest-ranked metric still there; never active insulin's, and a treatment
   never the first metric's (a status may, even the only place).
5. No place left: active insulin's shape wears the status (`PumpFace.of(shown:)`). A status switched off isn't worn, but
   the shape never shows insulin going in while it isn't.
6. The main one = the first metric still there, at full strength. From it outwards: main, temporary ones, the others by
   rank (*after*), or temporary ones, main, the others (*before*). The second and third are dimmed (0.55, 0.35 by their
   rank among the metrics other than active insulin) when they are set so.
7. *Right*: the main one at the right end; *left*: beside the glucose, the others to its right. The block of metrics stays
   at the row's right end either way, so neither it nor the glucose moves with a digit. Spoken main first, whatever the side.

- A case: `pump` (null = none; `age` s, default 60; `flow`; `states` [{`kind`, `since`, `end` (s from now), `name`,
  `target` mg/dL, `percent`}]; `bolus` `[delivered, programmed]`; `extended` `[s left, length s, units]`; `alarm`;
  `sendsIob`; `automation` (`automatic` / `limited` / `manual` / `off` / `unknown`, none = the source says none) and
  `automationAge` s, default `age`), `metrics`, `noData`, `count`, `side`, `temporary`, `status`, `last` (the last treatment
  the card decided: `k`, `a`, `age`, `until`, `carbs` riding along), `pill` (else the pump's own), `unit`, `lang`: the
  file's `about` says each.
- `expect` per number of places that fit ("2" the panel and the notification, "3" the 332×138 widget), as drawn from left
  to right: `shape` (`shape ring` when it draws a bolus's or an extended bolus's outside ring), a status as `kind ring
  <share>|square <main> · <sub>`, `treatment <k>`, a metric by its name, ` dimmed` under full strength.
- `grid`: active insulin main, second, third and not chosen × 0 to 2 statuses × a treatment or none × both sides × both
  places, for 0 to 3 places.
- How many fit, and *Make them smaller*: `layout/rules.json` `smaller` (Android `MetricRoom`, `MetricRoomTest`; Mac
  `MetricRoom`, `MetricRoomTests`).
- `status.json` cases with `pump` (the same input) expect `pill`: the card's one pill (`StatusBadge.card`): *Eat
  carbs*, then the pump's red pills (`pump-stop` *Insulin flow blocked* / *Delivery stopped*, `pump-over` *Insulin
  stopped*), then *Take insulin*, then the grey ones (`pump-bg` *Enter BG*, `pump-limited` *Automation limited*), then a
  mute's countdown. *Take insulin* never shows while the pump corrects by itself (`StatusBadge.shown`: automation
  `automatic`, insulin flowing or held; ../alerts/SPEC.md §2 "Automatic doses"), nor while nobody knows whether it does:
  its source doesn't say its automation (Medtrum through EasyView) or says `unknown`, the pump's data, or only its
  automation's, is old by the source's cadence, whatever it said last, or a pump is used that nothing is heard of (no pump
  card: the app takes the status off, Android `GlucoseHubImpl.setPumpUnheard`, Mac `AppModel.pumpUnheard`). Fresh data that
  says manual, limited, off, a pause or a stop keeps it; the alert's status stays `needed` (the alert still rings). `spoken/slots.json` cases with `state` say one state's slot.

## The pump's badge stack (`pump/badges.json`)

The parts she looks after (docs/50 "Badges and parts"): `PumpCard.parts` (built by `PumpCard.of` from the hub: the
site's whole days, insulin left and its time, a battery's level, time and charging, the pump's own level from its
alarms) → `PumpBadges.items` (bottom up: set D or Pod A, the drop, Battery A, the controller phone only when low) →
`PumpBadges.pick` (where `room` rows fit: the most urgent, ties set, insulin, battery, in their order). Each item's
`text` ("3d", "−1d", "112u · 2d", ">50u", "80% · 4d"; `es` "−1 d", "80 % · 4 d"), `level` (ok soft ink, warning, error:
Sukrara's thresholds, insulin ≤ 20 u or under a day, a battery ≤ 20 % or under a day and ≤ 5 % empty, the pump's own
alarm when worse; charging never warns), `charging` (the icon in calm cyan), `fill`, and `spoken` (en / es). Run by
`PumpBadgesFixtureTest` (Android) and `PumpBadgesFixtureTests` (Mac).

## The pump's band and floor line (`pump/floor.json`)

Under a pump card's plot (docs/50 "The chart", docs/54 G3), run by Android `PumpFloorFixtureTest` (and
`CardLayoutTest.pumpBandFollowsTheRoomRuleOnEverySurface`) and Mac `PumpFloorFixtureTests`. `PumpCard.chart`
(`PumpFloor.chart`: the hub's stored active insulin, intervals, modes, automatic doses and status) carries the area's
series, the floor line's segments and the extended bolus's stretch; `PumpArea` draws them.

- `segments`: the hub's data (`status`, a `pattern` of 5-min slots, `intervals`, `modes`) → `[kind, start, end, icon,
  percent?]` and `extended` `[start, end, running]`: what isn't normal, in priority order, only holds of 15 min or more,
  nothing where nothing is known, each icon once per state.
- `layout`: segments on a plot for a window → drawn `[kind, a, b, iconX]` (icons pushed past the one before, a short
  pause widened to 2.5 dp, a stretch cut by the window's start wears its icon there) and the extended stretches.
- `band` and `surfaces`: the band fits where the chart's area leaves the plot 56 dp beside it, from the size alone
  (`PumpArea.fits`); every registered card surface size's answer, per platform.
- `spoken`: what the screen reader adds after the chart's summary (en / es).

## The pump's mode bands (`pump/bands.json`)

The chart's background over a pump state's time (docs/50 "The chart", docs/54 G4), run by Android
`PumpBandsFixtureTest` and Mac `PumpBandsFixtureTests`. `PumpCard.chart.states` (from `PumpFloor.chart`) carries every
state's own spans; `PumpBands` resolves them with the switches (`GraphStyle.pumpBands`) and draws them.

- `rank` (highest first) and `defaults` (each band's switch); `grid`: the hour grid's opacity inside a fading band.
- `states`: the hub's data (as `floor.json` `segments`) → `[kind, start, end]`, overlapping, in rank order then time.
- `resolve`: states + `switches` (missing = default) → the bands drawn: at each moment the highest state switched on.
- `layout`: bands on a plot → `[kind, a, b]` (clipped, inner edges on whole pixels at `px` per unit, a band under
  2.5 dp widened, its neighbours trimmed).
- `blend`: `source` at `alpha` over an opaque `backdrop` by the W3C non-separable `hue` / `saturation` formula; each
  app's pixel test also draws them with its platform's blend mode (`CGBlendMode`, `android.graphics.BlendMode`) and
  allows 2/255 per channel. `looks`: each range row's colour inside a band per theme, `[colour, opacity factor]`.
