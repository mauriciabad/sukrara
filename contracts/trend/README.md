<!-- Sukrara — https://github.com/mauriciabad/sukrara -->
<!-- Copyright (C) 2026 Maurici Abad -->
<!-- SPDX-License-Identifier: GPL-3.0-or-later -->
# THE trend

Where glucose is heading, one rule for every app (#204; the math and its numbers: [docs/34](../../docs/34-trend.md)).
One module per platform works it out (Android `:core:model` `TrendRate`, Mac `SukraraCore` `TrendRate`), at **one
place** per platform (Android: the readings repository's reads, `TrendReadings`; Mac: `AppModel`), for every reading at
its own time from the readings at or before it. Every arrow, spoken word, alert text, output and the fast alerts read
that; the sensor's own rate (`sensorRate`) is only stored, sent on the wire and written to LibreView / Tidepool / the
CSV (device records), and is the fallback. A pump that sends its own arrow is the exception (#289, below): until the
person chooses, its arrow is THE trend.

## The rate

*How the trend is calculated* (`glucose.trend`, mirrored from the wearer as `graph.trend`), the person's own choice:

| Choice | What | ±1 mg/dL/min reached (owner's readings) | Band changes / h |
|---|---|---|---|
| `quick` | from the readings, τ = 2 min | 3 min after the hindsight slope | 10.2 |
| `balanced` (default) | from the readings, τ = 3 min | 4 min | 6.5 |
| `smooth` | from the readings, τ = 5 min | 6 min | 2.8 |
| `sensor` | the rate that comes with each reading: *By your sensor*, or *By your pump* with one that sends its arrow | the sensor's: 7 min (p90 17), half the turns missed | 1.0 |

From the readings, at each reading: walk back while readings are less than 5τ older, stopping at a LO / HI or at a
step over 12.5 min between two readings; at least 2 readings spanning at least 3 min; a least-squares slope with
weights `exp(−age / τ)` (time in s from the newest reading, sums oldest first, `Σw·(dt − t̄)·(v − v̄) × 60 /
Σw·(dt − t̄)²`). **Fallback**: no rate from the readings → the reading's own sensor rate → no trend (the ring). A LO /
HI has no trend. 5-min sources use the same numbers.

**The parent** (`glucose.trendSame`, mirrored, #315): *Same as your pump* / *Same as your sensor's app*, over how the
trend is calculated and how the arrow looks. `on` / `off` = what the person chose; `auto` (the default) = not chosen: on
with a pump that sends its arrow, else off. `TrendSame.use` is the one place that says what that comes to:

| Parent | Readings | The trend | A reading without a rate of its own |
|---|---|---|---|
| on | a pump's that sends its arrow | the pump's arrow, `from` `pump` | the person's own calculation |
| on | any other's | the sensor's rate, `from` `sensor` | the person's own calculation |
| off | a pump's, own choice `sensor` | the pump's arrow | Balanced |
| off | any | the person's own choice | quick / balanced / smooth: as above; `sensor`: no trend |

**Never no trend for want of an arrow:** while the parent is on, a source that sends none leaves the person's own
calculation from the readings (Balanced when that choice is `sensor` too), so the arrow and the fast alerts keep working.

**The pump's own arrow** (#289; the owner: Sukrara never contradicts what the pump shows). The readings come from a pump
that sends its own arrow (`PumpArrows`: this device reads a MiniMed, Android `SourceKind.MiniMed` / the Mac's CareLink, or
follows a Sukrara whose source status `src` is `miniMed`); its 0–3 arrows reach Sukrara as the reading's sensor rate,
±1.5 / 2.5 / 3.5 (docs/51 D3). Such a reading's band is the plain band (the arrows the pump shows: no hysteresis, no 2-min
hold, ⇈ with its first 3 arrows) and the fast alerts judge it as it is (`held` = the rate, like *By your sensor*).
Followers get the settings mirrored as they are and each works out `PumpArrows` from what it follows.

## The arrow

- **Text band** (text arrows, spoken words, Nightscout direction): Nightscout's ±1 / 2 / 3 (a boundary belongs to the
  steeper band) with **hysteresis 0.2**: a band is left only once the rate is 0.2 past its edge (→ to ↗ at 1.2, back
  below 0.8). The band before is remembered while the next reading follows within 12.5 min with a trend.
- **Doubled** (band ±3, ⇈ / ⇊, "rising very fast"): entered only when the rate was at least 3 that way at **every
  reading of the last 2 min** (back to the first reading at or before 2 min earlier: 3 readings of a 1-min sensor, 2
  of a 5-min one), left with the 0.2. On the owner's readings (Balanced) this takes a third of the doubled arrows away (11.4 →
  7.5 a day, half of those with no fast move behind them) and misses no more of the real ones (1 of 20) for 2 min
  more delay; a third minute buys little (6.7 a day for another minute at p90). `investigations/204-trend/holds.py`.
- **Drawn angle**: continuous, `deg = −clamp(rate / 3, −1, 1) × 90°` (y-down: negative = up), doubled with the band,
  animated with a ~300 ms spring between readings (none with reduced motion). Places that can't rotate draw the band.
- **How the arrow looks** (schema `graph.arrowStyle`, #295): only the look. While the parent is on it is the pump's
  (`stacked`) or the sensor's app's (`stepped`); off, the person's own. *Precise angle* (`turning`, the default) is the
  drawn angle above; *Number of arrows* (`stacked`, MiniMed's look) draws the band as straight arrows side by side
  (`bands.json` `stack`: how many, + up / − down, none at 0), each Sukrara's own arrow at its size and always as close as
  their tips touch (#315, the owner's pick). Lengths in units of the arrow's size: `length` 0.88, the head `headWidth`
  0.60 wide and `headLength` 0.40 long with a notch at `notch` 0.75 of it, `shaft` 0.14; `pitch` 0.76 of the head's width
  from arrow to arrow; neighbouring heads meet in the middle between them (one outline, nothing drawn twice). In a room
  narrower than the group the heads narrow to fill it and the arrows keep their length: with `lost` the share of its
  width a head lost, its length is `headLength − narrowLength × lost` and the shaft `shaft − narrowShaft × lost`
  (`stackFits`). *45° steps* (`stepped`, the Libre's look) draws Sukrara's arrow at its band's angle
  (`bands.json` `step`: 0 / ±45 / ±90°, doubled at ±3 like the turning arrow, so "very fast" stays in the picture),
  turning only when the band changes. The text arrows, words and directions don't change.
- **Fast alerts** (`held`): the rate past the threshold at every reading of the last 5 min, the one nearest zero
  (contracts/alerts/SPEC.md §2 *Fast alerts read the trend*); a rate that came with the reading: as it is.

## Files (written by `python3 tools/trend/cases.py`)

| File | Cases | Run by |
|---|---|---|
| `rate.json` | readings + sensor rates + the person's choice, the parent (`same`) and `pump` (the readings are a pump's) → at every reading: rate, from, band, held | Android `TrendRateTest`, Mac `TrendRateTests` |
| `bands.json` | the arrow per band (text, doubled, stacked, stepped angle, words en / es, Nightscout), plain bands, angles, the stacked arrows' geometry, band sequences | Android `TrendRateTest` + `TrendFixtureTest`, Mac `TrendRateTests` + `TrendFixtureTests` |
| `clear.json` | the #193 quiets' clear-move rule (SPEC §2), unchanged | Android `TrendRateTest`, Mac `TrendRateTests` |

Rates compare within 1e-9 (`exp` may differ in the last bit). The cross-surface tests (Android `TrendEverywhereTest`,
Mac `TrendEverywhereTests`) feed readings through the real annotate point and check every place shows the same arrow.
