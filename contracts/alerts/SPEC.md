# Glucose alerts — shared spec (investigation 15)

One rule set for **Sukrara for Android** (wearer + follower) and **Sukrara for Mac**. Report: [docs/15](../../../docs/15-alerts.md).

## 1. Alert kinds

| `k` | Fires when (reading ≤ 15 min old) | Default on | Default threshold | Default re-alert | Sound mood |
|---|---|---|---|---|---|
| `very_low` | `sgv ≤ mgdl` | on | 55 mg/dL | 5 min, alarm volume | *game over*: longer (~3–4 s), unmistakable, not harsh |
| `low` | `sgv < mgdl` (and not very low) | on | 70 mg/dL | 5 min | *lost a life*: short, descending |
| `high` | `sgv ≥ mgdl` (and not very high) | on | 180 mg/dL | 15 min | *final lap*: short "speed up" jingle (frequent → brief) |
| `very_high` | `sgv ≥ mgdl` (and not extremely high) | on | 250 mg/dL | 10 min | *boss incoming*: a bit longer than high |
| `extremely_high` | `sgv ≥ mgdl` | on | 300 mg/dL | 5 min, alarm volume | *final boss*: the most insistent high |
| `falling_fast` | `held ≤ −rate` (*Fast alerts read the trend*, below) | off | 2.0 mg/dL/min | 30 min | quick down sweep |
| `rising_fast` | `held ≥ +rate` | off | 2.0 mg/dL/min | 30 min | quick up sweep |
| `no_data` | no reading for `min` minutes since the last reading, or since the reading source started when that is newer (a source that never delivers a first reading alerts too), unless the sensor is past its end (from a source that must be asked, only while the source says so: below) or is warming up (contracts/sensor/life.json; a running one clears) | on | 20 min | 60 min | *connection lost* blip |

The defaults are the user's own settings (2026-10-18). Low alerts **strictly below** its threshold, very low **at or
below** its own, the highs at or above theirs (the owner, 2026-11-12: "the 70 is the threshold, but 70 itself is
excluded from the interval -> (70, 55) is low [55,-Infinity) is very low"). So at the defaults very low ≤ 55, low
56–69, in range 70–179, high 180–249, very high 250–299, extremely high ≥ 300, the same limits as the card's ranges
(contracts/graph `range/bands.json`): every alert fires exactly where the card names its range. One function decides
it on each platform (`AlertKind.reaches`).

**A reading corrected under its time.** A source may send its newest reading again with another value for the same time
(MiniMed Mobile after a reconnect: the value from before, then the new one). One that would alert more (a level kind where
there was none, a more severe one, the other side) counts at once, as a new reading would; its episode, repeats and Mutes
go on, and the same kind rings no second time. One that would alert less changes nothing by itself: the next reading
clears the alert, as for readings that arrive out of order (`librelinkup.txt`; `online.txt` has both).

**Imported readings.** A reading Import history brought back (rank `imported` in contracts/sources/dedup.json) is never the
source speaking again, however new. So an import while the source is silent neither clears a ringing no data nor puts it off,
on any device (#324; scenarios in `other.txt`):

- **The wearer's phone** gives its rules the source's own newest reading, never an imported one.
- **Followers**, Android and Mac: the sharing format doesn't say which readings are imported, so the wearer's phone keeps back those
  newer than the source's own last reading. They go out **with the source's next reading newer than them**, or **once they are
  5 h old** if none comes: no data comes after 240 min at most, so by then they change nothing. An imported reading older than
  the source's last one goes out at once.
- **An import Sukrara starts by itself counts the same**: CareLink's missing days of the last 90, for a MiniMed. It starts right after a
  new CareLink reading and leaves out the last 15 min, so it holds nothing newer than the source unless CareLink goes silent while
  it runs. Then no data rings on although the card may show a reading 15 min old or more. That is the safe side:
  such a reading says nothing about now.
- **A source filling its own gaps isn't an import** (a sensor's backfill, a Nightscout site's missing days): those readings are the
  source's own, and count.

**The source's start.** No data needs something to count from: the last reading, or the moment the reading source
started (a sensor paired and connecting, Juggluco chosen or reached, a follow the wearer allowed), whichever is newer,
until the source delivers its first reading; from then on its readings alone (a first reading that arrives already old
counts as it is, never postponed to the start). So a sensor paired but silent from the start alerts `min` minutes
after it started, and a new source never alerts at once because of an older source's last reading. The same start
given again changes nothing. Before any source starts nothing counts (scenarios `other.txt`).

**The same source started anew by hand** (#416: the sensor that a phone reads itself, each time a scan pairs it, the same one again or
another in its place; scenarios `other.txt`, `sensor scanned`). A new start as above, and one that is up belongs to the old one: it
ends at the scan, without a sound, never goes on in its rhythm, and rings `min` minutes after the scan if no reading taken since the
scan came. What the sensor hands over from before it (its last values, newer than what the phone had) is no first reading. The person's
Mute, Mute all and Remind less of no data stay until their time or the first reading: a scan is no sign that readings are back. No
other alert changes: a level alert that is up goes on until no data takes its place, and one that no data had taken the place of by
the scan doesn't come back. A scan that pairs nothing changes nothing. The scan's word comes before the sensor's own, for one that
runs already would ring for the silence before it. A Mac and a PC read no sensor, so nothing of this happens there.

**A source that must be asked** (#353; the owner, 2026-12-23). A Mac reads no sensor itself: it asks a service, a phone or
another Sukrara. An iPhone does the same with an account (LibreLinkUp, Dexcom Share), a site (Nightscout) or another Sukrara; only
the sensor it reads itself wakes it. Two rules of their own follow, not in the scenarios, whose sensor answers for itself
(`EngineTests`, `NoDataAlarmTests`, iPhone `LiveLogicTests`):
- *It asks first.* A Mac that wakes, or Sukrara opened after a long time, never rings no data for the time nobody could
  hear: it asks, and rings 2 minutes later if nothing newer came. This holds for the next ring of one that is up too. The
  minutes awake add up over short sleeps and openings until it rings or is answered, so they never put it off for good.
  Less than half a minute awake is too short to ask (macOS wakes by itself for some seconds, many times a night): it doesn't
  count, and every waking leaves the source at least that long.
- *A sensor's end must be said.* Past the end of the last sensor it knows, its source's word that it has ended (an answer that
  brings nothing newer, the followed phone's *ended* or *no sensor*) counts as a reading does: no data stays quiet while
  it keeps saying so, and rings `min` minutes after its last answer. After a wake or an opening the source has `min` minutes
  awake to say it. So a new sensor put on while the Mac was off, or while the service is down, never passes for "no sensor".

On such an iPhone the time in which Sukrara isn't open counts as a Mac's asleep: iOS lets it look only now and then, for some
seconds. So no data is never given to iOS to ring ahead (`RingsAhead`), as it is for the iPhone's own sensor, and rings only with
Sukrara open. The app says so where such a source is chosen, in Alert Reliability and at the alert.

**The clock.** A device clock set back (by more than a minute: NTP corrections are ignored) moves every time the rules
keep back with it: a repeat, a treatment or mute window, Mute all, the last reading's age and the source's start stay
as far away as they were, measured exactly on a clock that never jumps (Android `elapsedRealtime`, Mac
`CLOCK_MONOTONIC`; the first input after a restart has none, so what was due comes at most one input later). A reading
dated after now counts as taken now. A clock set forward moves none of these: what came due alerts at once (scenarios
`other.txt`).

**The clock behind, with readings from elsewhere** (#396; another Sukrara, an account, a site, whose readings bring their own
times). It can't be earlier than a reading was when it came, plus the time that has passed since on the clock that never jumps: over a
minute behind that, a device takes this for the time (`HeardClock`, `contracts/sources/clock.json`; the rules get it as their `now`, so
they see no jump). So the last reading is as old as it is, *No data* rings when it would have, and a low that comes rings. What says the
time: the wearer's phone, by when it sent something; an account or a site, by its newest reading together with the `Date` of its server
(a server that says this clock is right, or an entry dated later than the server's own time, changes nothing). A server that says this
clock is right settles it also against the wearer's phone: nothing moves, and what that one dates over 5 minutes ahead is refused, as ever.
A relay says it as it connects (its answer's `Date`, over TLS). With no server's time (Bluetooth alone, Juggluco) only what is said at that
very moment tells the time, never a stored message or an entry of a list. A wearer's clock that was ahead and is right again counts at once
if it was over 5 minutes ahead and then says the same as this device's, else from the second reading in a row. What was taken in only on its
word (dated over 5 minutes after this device's clock as it came) is then left out of the card, the chart and these rules (`TakenAhead`), so
that the next reading is the newest; nothing is deleted, and all of it is back if that word was right after all. With this device's clock
right no right reading can be left out: none is dated that far ahead. Over 5 minutes behind the person is told, with the way to the setting,
over the value too. Not known: how old a stored reading dated after now is when Sukrara starts; it counts as 10 minutes old until the
source is heard, so it is never a value of now. While a device's own clock stamps the readings in use (its own sensor, an app on the
phone, MiniMed Mobile's notification beside CareLink) it goes by that clock as above, and nobody else's word counts. What the system
rings or draws by the device's clock (an alarm, a widget) is given that clock's time, and given again when the clock is moved.
A time zone or summer time changes no moment.

**An alert never names a glucose other than the one it rings for**, whatever a clock did (#385): this device's, or the phone's that
stamps the readings, set back, ahead, or right again. It names the reading it was decided on, and a newer one only once one has
come since (*Its value is now's*, below): by its time alone, a reading from before the change passes for newer. (Android still goes
by the times where a follower mirrors a wearer whose clock was set back by less than the 10 min of §4.)

**Insulin and carbs when the clock changes** (#359). The log keeps its times, and so does everything shown, shared and
exported. The rules (the quiet windows and the headline of §2, an answer to a very low of §4, the checklist of §9) count each
dose as old as it is: **a change of the clock, back or ahead, moves a dose with it**, by exactly the change (seen on the
monotonic clock). So while Sukrara runs, one that comes as it is logged keeps its real age through any number of changes,
whoever logged it and on whichever device, also when the clock is ahead for some minutes and right again, or was ahead or
behind when it was logged. The start of an episode, a quiet the person lifted and the wait of §4 move with the doses.

Where the age isn't sure it has two answers, and then **insulin counts as the younger, carbs as the older**: the mistakes to avoid
are *Take insulin* on top of a dose just taken, and a low kept quiet. The cost is on the other side: a high can come later, a low
earlier.

**Insulin whose age nobody knows quiets the highs as a dose just taken does**: every high alert (high, very high, extremely high,
rising fast) for the window set for insulin (`muteAfterInsulin`, §2: 60 min unless changed), once.

- *Set back while Sukrara wasn't running* (nobody knows by how much): insulin from before counts as if no time had passed, carbs
  from before quiet nothing.
- *Dated more than 5 min after now* when it comes (CareLink's, Nightscout's or another device's, on a device whose clock is
  behind; a meal planned ahead in another app): insulin counts from when it came, and not again when the clock gets there; carbs
  quiet nothing. Up to 5 min, what two clocks differ by, a dose counts from its time on.
- *Put forward again*, by as much as the clock is known to have been behind: the insulin of these two goes by the log. The carbs
  never quiet anything: the clock may only be nearer to right.
- *Dated more than 2 min from when it came* (a pump's by CareLink, one typed in later, a follower's first log), *or Sukrara wasn't
  running for more than 5 min since*: its time may be another clock's, which this one agrees with once it is put right. Set back
  by no more than that, insulin counts by the log if that isn't ahead; put forward, carbs count by the log. Put forward while
  Sukrara wasn't running, by as much as the clock was behind: insulin by the log too.

What no device can tell (limits):
- *Every high alert, extremely high too, can stay quiet too long*, up to the window set for insulin: insulin from before the phone
  was off for long and started with a slow clock; a clock behind that was then put only partly right; insulin that came late
  (above) with a right clock set back by no more than that; a restart over 5 min with the clock still behind; *Alert me anyway*
  pressed before a restart over 5 min and a clock then set back by less; insulin deleted (Android) with the date then put a day or
  more ahead; insulin of about this time of day with the date set back by two days or more.
- *Insulin can look older than it is*, so a high rings early: the clock jumped ahead while Sukrara wasn't running (it looks like
  time passing, until it is right again); a dose with a time of its own that comes while the clock is ahead, until it is right;
  one logged on a clock behind that was put right while Sukrara wasn't running; a wearer's clock that is behind, on a follower
  with its own rules.
- *A low can be quiet for carbs eaten earlier*, up to the carbs' window: a phone that was off and starts with a clock that is
  slow, but later than when it went off; carbs with a time of their own that come as late as this clock is behind (within 2 min),
  so that they look just eaten; a follower that was offline and gets carbs stamped by a wearer's clock that was ahead when their
  time has come; on Android the date set back by two days or more: the log is asked for the last 25 h by the new clock and brings
  the entries of that day, so carbs from about this time of day look just eaten.
- *Up to a minute* a change is taken for a correction, and a new dose at the very second of one from before the change is taken
  for that one.

**Past the sensor's end** (#343). A sensor can go on sending after its end (a Libre 3 Plus for minutes, a Dexcom for 12 hours,
one with a wrong length for a day) and stop at any moment. Those readings are real, so every other alert goes on as before.
No data is quiet from the end on, whether readings still come (`past_end`) or have stopped (`ended`). One notice, *Sensor ended*,
says with a sound that they stopped, on every device: the Android phone that reads your own glucose has its own
(docs/FEATURES.md, sensor end), a phone that follows or reads someone else's glucose and every Mac have §10's. A sensor whose
readings stop before its end rings no data as any other, until the end (scenarios `other.txt`).

**A disproved end** (#343, #353; decided 23 December 2026). The end known can be an old sensor's: a Nightscout site whose *Sensor Start* nobody
updates, a wear length set too short, a start typed in wrong. Its readings show it, and from then on that end keeps nothing
quiet, whatever the source says: no data counts as for a sensor that runs, and §10's *Sensor ended* says nothing of it. Either:

- **readings still come an hour after the first one back**, once §10's *Sensor ended* has rung, gaps or not: a stop in between,
  and its ring, don't start the hour anew; or
- **a reading is more than a day past the end**: no sensor sends for longer than its 12 extra hours. This holds on every device, also
  one where nothing rang.

It lasts until the source tells of another sensor. So no data and *Sensor ended* are never both silent about a stop, but for what
§10 leaves so on purpose:

- a stop less than 15 min after the first reading back since the last ring, as this device saw them;
- an end more than 12 h ago of a sensor this device never read: on Android, none of whose readings came to this phone while it was
  new (history that a new follower gets doesn't count, nor does a sensor that ran only while the phone was off). A Mac counts that
  history too, so one that follows since today can ring once for a sensor that ended earlier: too much rather than too little;
- the one time an Android phone gets this version (it saves which sensor it has read) more than 12 h after the end of a sensor whose
  readings had stopped: it can't tell its own sensor from the history of a new follower;
- with *Sensor ended* off, every stop until a reading is more than a day past the end; with no data off by day and at night, it
  has no sound (off in one of them only, it rings when the other begins).

**A start of the app past the end, or in a warm-up** (Android, #386). Android ends Sukrara's process and starts it again when it
likes. The alerts run before the source is read, and until the source has read its pairing or was answered it says nothing of its
sensor. What was saved of the sensor holds meanwhile, so no data doesn't ring for that moment, for **2 minutes at most**: as long
as a Mac's source is asked. What the source says counts at once. If it still says nothing then, no sensor is known and no data
counts as always (`RestartNoDataTest`):

- **Starts in a row share the 2 minutes**, until the source has said its sensor. One that finds them over, by up to an hour, knows no
  sensor until the source says one, in a warm-up too: an app that Android ends again and again rings, also from the alarm alone. One
  that comes later has 2 minutes of its own. So an old sensor's end never keeps no data quiet for longer than that, unless more than an
  hour passes between the starts.
- **A warm-up can last longer than the 2 minutes with an online source that never answers.** It says *a sensor, no dates*, and that
  never ends a warm-up whose end is known: no data stays quiet until 15 min past it, as without a restart.

**A phone that restarts and stays locked** (Android, #362). A phone that can't monitor before its first unlock (a follower's, one that
reads another app) rings no data's alarm there as *No data · unlock your phone*, by what it saved before the restart. Past the sensor's
end it rings **once**, when no data would have (the last reading + its minutes, or *Mute all*'s end), if the stop hadn't been told before
the restart. A *Sensor ended* that no data off at night (or by day) held without sound (§10) hasn't told it: there it rings when that
night (or day) ends. It can't know whether readings still come, and says only that it has none and what to do. Silence would be worse: a
sensor can go on for 12 hours past its end, and until the unlock no low of it rings on that phone either.

Scenarios `sensor-ended.txt`; whole nights with every ring, `SensorEndedStopsTest(s)` in both apps.

**A warm-up without its end** (#344, the owner's decision of 23 December 2026). MiniMed Mobile's notification says that a sensor
warms up, not until when. No data is then quiet for **2 h 15 min from that message**: the longest warm-up, 2 h, and the usual
15 min (contracts/sensor/life.json `saidWarmupMin`, `warmupGraceS`).

- Only readings after the message are the new sensor's: one the last sensor gave just before it doesn't end the quiet.
- It lasts **as long as MiniMed keeps showing it**. When it stops, no data counts again a minute later: a glucose that ended it
  needs that long to get here.
- The message may come and go (the pump out of range, another of MiniMed's words): the time goes on from the first one since the
  last glucose, so no sensor that never starts keeps no data quiet for longer.
- MiniMed may post it only once, so it counts while its notification is up (contracts/sources/minimed/health.json
  `warmUpNotPosting_s`). Not up when Sukrara begins to read the notifications (the phone restarted), it has stopped.
- **It says nothing of the sensor's end**, so the rules have none until somebody gives it: no data never goes quiet for a sensor
  that only a default length would have ended. One that an earlier version worked out and saved goes too.

Only the Android phone that reads MiniMed Mobile has this message (scenarios `other.txt`).

**LO / HI.** A sensor that reads below / above what it can measure sends a flagged reading, LO (`sgv < 40`, sent as
39) or HI (`sgv > 400`, sent as 401), never a made-up number. Its real value is beyond every threshold: LO matches
every low kind and HI every high kind whatever their thresholds, so the most severe one turned on (very low /
extremely high) alerts at once. The card shows "LO" / "HI" (scenarios `levels.txt`).

- **Level alerts** (`very_low`, `low`, `high`, `very_high`, `extremely_high`): at most one is active, the most severe
  that matches. **Rate alerts** are independent of level alerts; they judge the reading's trend held for 5 min
  (`held`, mg/dL/min, *Fast alerts read the trend* below). No held rate → no rate alert, but a fresh reading without
  one is no sign the fast change stopped: an open rate episode stays (no new first alert, its repeat stays due, its
  hold doesn't run down) and a rate side's Mute / Remind less isn't back by it. A reading with a trend that isn't held
  yet (the first 5 min of readings after a gap or a LO / HI) changes nothing else either. A reading without any trend
  (a LO / HI has none) also takes **its notification away** (#127): at a LO the very low is the message, and a silent
  "60 mg/dL ↓ · falling 3 mg/dL/min" left up beside it misleads on a locked phone or a parent's screen (Dexcom G7
  gives one or the other at or below 55, not both); the same for a HI and rising fast. The first held reading that
  still matches alerts at once if its repeat came due meanwhile (scenarios `other.txt`, `rate.txt`). `no_data` is
  checked by a timer, cleared by the next reading.
- **Episodes.** Each group (level, rate, no data) has at most one episode: a stretch of time on one *side* (lows,
  highs, falling fast, rising fast, no data). It starts when a kind of that side matches and ends once nothing of that
  side has matched for the **hold time** = the kind's `repeatMin`, at least 5 min. A reading back in range for a
  moment clears the notification but keeps the episode: no new "first" alert, the repeat count goes on, and the
  treatments logged in the episode still count.
- **When it alerts**, within an episode:
  - the first match: at once;
  - a more severe kind of the same side: at once (low → very low, high → very high → extremely high); getting better
    (very low → low) doesn't alert, the next alert is the repeat;
  - then every `repeatMin` minutes counted from the last alert (0 = once per episode);
  - **a treatment restarts the count**: logging the treatment that answers it (§2) clears the alert, and when that
    treatment's mute window ends and it still matches, it alerts **at once**; the repeats count from that alert. With
    the mute off a treatment doesn't change the timing.
- **Waiting before the first alert** (#37, `persistence`; off by default): a value hovering at a threshold gave a
  stream of alerts, and alarm fatigue is the most common reason people stop using diabetes technology (Shivers et al.,
  J Diabetes Sci Technol 2013;7:789; a 2025 review in *Children* 12:1668: 26–50 % of users). So a level side may wait:
  its episode's **first** alert comes only once the side has been out of range for `lowMin` (lows) / `highMin`
  (highs) minutes **in a row**, counted from the reading that took it out; a reading back in range by the margin
  (below) starts the count again. Repeats and a more severe kind after the first alert don't wait (above). **Very low
  and extremely high never wait, nor does a LO or a HI**: the safety net is never delayed. What others do: Dexcom G7
  delays only its High alert ("Delay 1st Alert", 15 min–4 h), never a low; LoopFollow's "persistent minutes" (default
  0) want every reading in the window past the threshold; xDrip+'s persistent high waits 60 min; Libre and Nightscout
  have none. Limits: lows 0–15 min, highs 0–240 min, both 0 (= at once) by default, today's behaviour.
- **Back by the margin** (#37, `persistence.marginMgdl`, default 0 = today's behaviour): a level episode counts as back
  in range only once a fresh reading is at least the margin inside the threshold: the reading moved the margin further
  out still matches no enabled kind of its side (lows ≥ the low threshold + margin, or > very low's + margin when low
  is off; highs < the lowest enabled high threshold − margin; a LO / HI never). Between the threshold and
  the margin nothing alerts and the notification goes (the value isn't past the threshold), but the episode holds (its
  hold time doesn't run) and a waiting first alert keeps counting, so a value bouncing 68–73 around a low threshold of
  70 with a 5 mg/dL margin is **one** episode: no new first alert, the repeat count goes on. No product was found with
  such a band (the closest is xDrip+'s "heading in the right direction" check); a Libre reads within a few mg/dL, so
  5 (lows) to 10 (highs) is the sensible range to suggest.
- **Night alerts** (#38, `night`; off by default): a second set of every kind's rule (on, threshold, repeat, like an
  alarm) in force every day from `from` to `to`, local time of the device that runs the rules, where it is now: after a journey the
  hours are the new zone's, from the moment it changes (#385) (the window may cross
  midnight; `from` = `to` is never; 22:00–07:00 when first turned on). **Very low is always on at night** (its night
  switch isn't offered; a stored `off` reads as on); everything else (the quiet rules, the waits near a threshold, the
  notification actions, the sounds) is the same day and night. The rules switch at the window's edges: the timer wakes
  then and what matches under the new rules counts at once, as after a settings change (a high of 200 clears at 22:00
  when the night high is 250; at 07:00 it alerts again, at once or at its episode's repeat). They are rules: the
  wearer's run for the followers uses them (a follower in *Wearer* mode alerts as the wearer's phone does) and they are
  mirrored like the thresholds (no data's own night rule and *like an alarm* stay each device's). While they apply,
  every surface that shows alert states says so: "Night alerts until 7:00" (Android home under the card, Settings ›
  Alerts › Night alerts; the Mac panel and Settings › Alerts), with the way to change or leave them (the night page:
  its switch, its hours). What others do: Dexcom G7's Alert Profiles (one second profile, by hand or on a schedule;
  urgent low can't be turned off; signal loss is shared), G6's Alert Schedule, xDrip+'s per-alert active hours,
  LoopFollow's day / night (night from 22:00 to 06:00), Nightscout's DAY_START 7 / DAY_END 21, Medtronic Guardian
  Connect's day and night high alerts.
- **The first night** (#405; the owner, 2026-12-25; every case: `first-night.json`, which each app runs; scenarios `night.txt`).
  Night alerts turned on for the first time start as **a copy of the day's rules at that moment**, stored: from then on the
  night is its own, and neither the day changed later nor turning it off and on again touches it. Until then the night's page
  shows the day's rules, which are what it would start with; a first change there copies the day with that change in it. A
  very low is on at night also when it is off by day, and rings as it does by day. The hours alone (Sensor end sets them too)
  don't make a night.
  *A follower in the wearer's night* who never set one here: what stays each device's own (*like an alarm*, no data's rule)
  is **read from the day here**, for as long as that is so. It is never stored as a copy when the wearer's night comes on: a low
  set to ring like an alarm the week after would then be a plain notification every night.
  *What followers are told of it* is the night's switch, hours and each alert's *on*, level and repeat, never that it was set: a
  follower's device takes it as set when it is on, or its rules aren't the standard. Android and the iPhone send the same, step by step
  (`first-night.json` `sent`).
  *An update* from a version that didn't store `night.set` never makes a night quieter, and brings nothing back that somebody had
  turned off. A night that was set (it is on, or its rules aren't the standard) is only marked as set. Of a night never set here:
  whoever is in the wearer's night at that moment and has something quieter by day than the standard, which rang there until now,
  keeps the louder of the two at night (like an alarm if either is; no data on, after the shorter time, repeated the sooner),
  stored once with the rest of the day as a night made here. Everybody else's night was never set. A device that doesn't know yet
  whether it is in the wearer's night (their settings aren't here, the phone is locked after a restart) waits with it, and
  until then its rules run as if it was done.
  *The alert's page by day says it*, in a line under *like an alarm* while night alerts are on, which leads to the alert's page at
  night (`first-night.json` `says`): **At night too** while the night follows the day here, and **At night too: a notification** once the alarm
  is off (*too* alone, under a switch that is off, could be read as if it did ring then), so whoever takes it off by day sees
  that the night loses it as well; else what the night has of its own: **At night: like an alarm**, **a notification** or
  **off**. It is also how a follower whose night an update stored learns that it no longer follows the day. The iPhone says the
  same in the row that leads there, higher up on that page: how the alert comes at night, and whether that page goes for the night too.
- **Showing an alert** (#195; the owner, 2026-11-14: "after some minutes the glucose value is wrong, because it
  always fluctuates … when should the notification be removed? … multiple notifications remove the previous one or
  they stay on?"; scenarios `notifications.txt`). An alert's notification is the episode's, kept true while it is up;
  the sounds and their timing are the rules above, unchanged:
  - **Its value is now's.** While up, a level or rate alert shows the newest reading, posted again **without sound**
    whenever a reading that came since changes what it says, so it always matches the glucose notification and the card (the owner's choice): the
    value (any change; one constant per platform, `AlertLiveValue`), the arrow, LO / HI, or the card's freshness step:
    the reading's time follows once late (`69 mg/dL ↘ · 14:05`), from 5 min it is struck through with the ring for its
    trend (Android; a Mac notification can't strike text, it shows the ring and the time) and the fast kinds drop their
    rate. Never in the **10 s** after it rang (Android stops a sound or vibration still playing when its notification is
    updated without alerting; an update that comes due then is posted when the 10 s end); the device wakes for the
    freshness steps. The value's look is the card's (`GlucoseCard.face`, registered glyph surface `alert-notification`);
    the header's age is the reading's (Android `when`). No data's body says when the last reading came and its value
    (`Last reading 14:05 · 120 mg/dL`): a time never goes out of date.
  - **Between its alerts the episode's alert stays on screen.** A reading back in range (by the margin) removes it as
    before; if the side is out of range again before the episode ends, it is shown again **at once, without sound**
    (`show`), and rings at its repeat as before. The same when a trend quiet (falling or rising back into range, #193)
    ends while the side still matches and no ring is due (with the repeat set to once, it would never be up again). A
    milder kind of the same side replaces a worse one the same way (very low → low, extremely high → very high: shown
    silently at once; before, nothing was up until the repeat). Nothing is shown before an episode's first alert (a
    first alert that waits, §1, stays a wait).
  - **Seen = away until the next ring.** A swipe or a tap (Android) / a dismissal or a click (Mac) takes it away; an
    update or a silent show never brings it back; the next ring does (its repeat, a worse kind, a new episode). A swipe
    stays an answer to a very low (§4). Opening the app doesn't remove it. The dismissal is saved with the alert state
    (a restart's silent re-show doesn't bring it back) and names its own firing: the late dismissal of a notification a
    new ring already replaced changes nothing (Android: one delete intent per firing; a notification Android doesn't
    list in the 5 s after our own post isn't taken for swiped).
  - **After a start of the app** (#406; scenarios `absence.txt`), whatever ended it: a level or rate alert of this device's own rules
    that was up is up again **without sound** for as long as it would have stayed with Sukrara running, while its glucose is at most
    15 min old. It rings at its repeat, never because of the start. One that is over by then goes, also at the followers, whose wait
    for an answer to a very low (§4) ends with it: one that goes on is a new alert there, and "no response" follows after the
    wait. (The wearer's alerts on a follower: §4.)
    - **No data** is up again without sound only when Sukrara was gone for less than its repeat (5 min with repeats off). Gone for
      longer, it rings anew if there is still no reading, also with repeats off: readings may have come and stopped again meanwhile,
      which this device can't know, and a second failure must not pass unheard. One that asks its source first does so here too (§1 "A
      source that must be asked"): a Mac or an iPhone opened the next morning rings two minutes later, if nothing came.
    - **An iPhone** rings without Sukrara what iOS was given before. That has rung as if Sukrara had run meanwhile: it doesn't ring
      again as Sukrara is back, it counts for the repeats, and it stays on the Lock Screen no longer than any other alert.
  - **No data clears the level and rate alerts.** Once no data holds (its rule's minutes without a reading), the last
    reading is no longer now: the level and rate alerts go (no data's own alert carries the last value and its time),
    also when that is before the 15 min after which they'd go anyway.
  - **One slot per group**: a newer alert of the group replaces the older (low → very low rings, very low → low is
    silent, falling ↔ rising fast); across the groups they stay side by side (a low beside falling fast: two different
    messages; a LO hides falling fast, above).
  - **One notification on Android: the glucose notification IS the alert** (docs/36; the owner, 2026-11-14: "I'm very
    concerned about the 2 notifications issue … they basically show the same content duplicated"). While an alert is up,
    the ongoing glucose notification (the Live Update chip or the card with the graph) carries it: its title (the
    headline), its buttons, its swipe. A ring posts that same notification again **on the kind's own channel** without
    only-alert-once, so the kind's sound, vibration, alarm volume, Do Not Disturb override and the person's choices stay
    the channel's (one notification has one channel at a time, but the channel can change with every post). For the
    **10 s** after a ring (the value guard above) every post stays on that channel, only alerting once (a switch to the
    silent channel stops a sound still playing); then it is posted again on the silent channel, still showing the alert.
    A Mute, a clear or a swipe posts on the silent channel at once (the sound stops). **Full screen**: Android starts a
    full-screen intent only for a notification it adds (Android 16 QPR2 never for an update, measured), and the glucose
    notification is always there, so an alarm-level ring that may open full screen is the alert's own notification
    (its channel, sound, buttons, full-screen intent) for the 10 s, while the glucose notification shows the alert
    silently and carries it on once that one goes; a Mute, a clear or a swipe of either takes it at once. What opens is the
    alarm's own page over the lock screen, never the app (#368, docs/FEATURES.md "An alarm over the lock screen"): it shows
    and answers what is up; opening or closing it is no answer (§4), muting or logging on it is. Its *Close* stops the sound
    and the vibration of the alerts it can show, and nothing else (the owner, 24 December 2026, #377): each alert stays on its
    notification and rings again at its repeat, and one that nobody had heard yet, of which less than
    1.5 s of sound came out, rings within a minute (with the next reading, at the soonest 10 s after it rang, else after 60 s). While it
    is in front an alarm-level ring, its own notification on the kind's channel as ever, doesn't come down over it. **The swipe**
    answers the alert (§4) and hides it until its next ring: the glucose notification comes back at once on the silent
    channel without it (a re-post on the alert's channel would ring again). Two groups at once: the ring that is due is
    shown and takes the channel, the other is a line ("Also: Falling fast") and rings through the same notification on
    its turn; two rings of one reading (the ring order above puts the one that must be heard first) keep the first in
    front on its channel, the second a line (Android would mute it anyway: one sound per app per second). The line shares the first one's sound only if that was heard and
    nobody has stopped it. The person
    turned the glucose notification's channel off: Android drops every post on it, so the alerts are notifications of
    their own then, as with *Separate alert notifications* (below), what is up moved there at once, silently. With the monitoring service dead the alert's ring posts the same id itself (the service adopts it on its
    start). **Separate alert notifications** (Android setting `alerts.separate`, off by default, suggested when a watch's companion
    app is installed): Wear OS never bridges an ongoing notification, so then every alert is also a notification of its
    own (as before #36: one slot per group, these rules), and the glucose notification shows no alert. The plain alert
    and the *Monitoring problems* notice (§6) stay notifications of their own, the safety net. Android's Live Update
    guidance lists "alerts" as an inappropriate use; it is guidance, not enforced (docs/36 §8.4), and a monitoring Live
    Update whose state turns urgent is not a promotion to grab attention. The Mac has no ongoing notification (the
    menu bar shows the value): its alert is its only notification.
- **A ring that is decided sounds** (#361). The rules count a ring from the moment they decide it, so nothing after that may stop it.
  Android's checks have a time limit (6 s of the 10 a broadcast may take): it can cut off reading what was saved, and then nothing
  counts as rung, never a ring on its way, which may wait a second for its turn. The state is saved after the ring, and until then the
  alarm is a minute away: an app that Android ends in between rings again rather than not at all.
- **On the wrist** (#248; the owner, 2026-11-23: "I only want the garmin glucose alerts to show up if the phone is
  locked and at the same time i get the phone notification. otherwise it makes alarm fatigue"; scenarios `wrist.txt`).
  The owner again, the same day: "if the phone was unlocked when i got the notification, i already saw it, so no need
  to show it again. the goal of having alarms on the watch is only to see them if your phone is away, in the pocket, or
  not conveniently in reach (like while sleeping) […] i just expect the alerts in garmin to be simply a better styled
  notification that my phone sent to the garmin while the screen was locked."
  A phone's watches (Sukrara's Garmin app and data field, `contracts/watchface/payload` `ring`) say an alert when it
  **rings with the phone locked** (the screen off or the lock screen up; a phone without a lock screen counts with its
  screen off), for as long as its notification is **up on that phone** (its own or its stand-in, §6; not swiped or
  tapped away: *Seen* above) and the phone isn't **unlocked**. Each ring (the first, a repeat, a reminder, the ring
  after Mute all) is a new notification, judged by the lock at that moment: a ring with the phone in the person's hand
  stays off the wrist, also once the phone is locked again. An unlock is the person seeing it: off the wrist, and a
  lock brings back nothing until the next ring. A silent show (§1 "Showing an alert") puts nothing on the wrist; a
  swipe, a Mute, a treatment that ends it or a clear takes it off. **A ring that nobody heard on the phone** (a phone that
  couldn't sound, #372) stays on the wrist as any other, and each time the phone rings it again, within a minute or at its
  repeat, it is a new alert there and buzzes (the owner, 24 December 2026, #377: the watch may be all there is). A restart is no ring: what the wrist said stays (the
  record keeps it; an unlock while the process was dead counts at the start). Accepted gap: a locked phone in view on a
  table rings the wrist too (nothing tells it from a pocket). An unlock, a swipe, a Mute or a clear reaches the watch
  within seconds (the phone sends again at once), and an alert that comes back on the wrist (its next ring) is a new
  alert there. Decided on the phone in one place (Android: the runtime's `AlertUiState.wristKinds`, the lock read at
  every ring; `wristAgain` counts these rings, which no scenario has: every ring of theirs is heard); the watch still shows the value, its colour and the pill. A follower's phone follows the same rule with
  its own rings and its own lock. The Mac has no watch link; its scenario driver holds the same rule.
- **Headline** (the notification title, the same on every platform, generated by the receiver from `k` and `tr`):
  `Very low`, `Low`, `High`, `Very high`, `Extremely high`, `Falling fast`, `Rising fast`, `No data` (es `Muy baja`, `Baja`,
  `Alta`, `Muy alta`, `Extremadamente alta`, `Bajada rápida`, `Subida rápida`, `Sin datos`): never "glucose" (the owner,
  2026-11-14: "it's obvious it's glucose; just 'Very low' is enough"). Level alerts acknowledge the treatments logged in the episode (or within the
  mute length before it started), whether or not they muted anything: lows `· eat more` (1 carbs entry), `· eat more
  again` (2 or more); highs `· still after insulin` / `· still after more insulin` (no second "high" beside `High`). Highs never suggest more
  insulin (stacking rapid doses is dangerous). Body: the value and arrow only (`69 mg/dL ↘`); fast changes add the rate
  (`120 mg/dL ↓ · falling 2.4 mg/dL/min`); no threshold, no "from the wearer's phone" (user, 2026-10-18).

## 2. Mute rules

No data is never muted by a treatment. Rapid insulin quiets **every** high, extremely high too (the owner, 2026-11-23,
after one rang 8 min after a 6.5 U dose at 300: "why would i want to get a notification of high glucose a few minutes
after injecting insulin?! it is pointless, i already know i'm high and done something about it"; until then extremely
high was never quieted by a treatment). Nothing is lost by it: a dose that doesn't work still alerts the moment its
window ends (§1 "a treatment restarts the count"), and more insulin within the hour is what a high must never suggest
(stacking, §1 "Headline"). Very low is muted by carbs **on the wearer's own phone only** (2026-10-18: you ate, give it time; #2, the
owner's choice E: carbs can be logged from the lock screen by anyone holding the phone, so the wearer's run for the
followers, every follower — mirroring or with its own rules — and the Mac keep alerting on a very low until the value
is really above it; the person who ate keeps the 15-min recheck window ADA / ISPAD describe; neither Dexcom nor Libre
ever quiets urgent low because of carbs). The user's own Mute / Mute all (below) cover them too (round f30).

| Option | Default | Applies to | Rule |
|---|---|---|---|
| `muteAfterInsulin` | on, 60 min | `high`, `very_high`, `extremely_high`, `rising_fast` | A `rapid` treatment with `now − min < t ≤ now` (not deleted) mutes them; an automatic dose is never one (*Automatic doses*, below). |
| `muteAfterCarbs` | on, 15 min | `very_low` (the wearer's own phone only, #2), `low`, `falling_fast` | A `carbs` treatment with `now − min < t ≤ now` (not deleted) mutes them. |
| `muteFallingHigh` | on, 20 min | `high`, `very_high` | The readings show a clear fall (*Clear move in the readings*, below) and `sgv + slope × min < high.mgdl`: back below the high threshold within `min` minutes at that slope. Any alert of the side, the first too. Re-evaluated on every reading and when the newest reading gets too old for a trend (the timer wakes then). It only postpones: when it ends (the fall stalls, the readings stop, or it no longer gets back in time), an alert that came due meanwhile fires at once; it doesn't restart the count. |
| `muteRisingLow` | on, 20 min | `low`; `very_low` (the wearer's own phone only, and never its first alert nor the escalation to it) | The low-side mirror (#193): a clear rise and `sgv + slope × min` back in range (it matches no enabled low kind: at least `low.mgdl`, or above `very_low.mgdl` when low is off) within `min` minutes. Low: any alert, the first too (a dip that is already rebounding). Very low: only once a very low has alerted in the episode, so the first very low and low → very low alert at once; it holds its repeats and the alert at the end of a mute or treatment window. Never depends on treatments. Re-evaluated and ended like the falling one: the moment the rise stalls (flat or falling), the readings stop or it no longer gets back in time, a low that came due meanwhile alerts at once; it doesn't restart the count. Off → every low repeats as without it. |

**Automatic doses** (docs/50 "Alerts and prompts", docs/54 L1): a dose the pump or the loop gave by itself (auto
basal, SmartGuard's auto corrections, AndroidAPS / Trio SMBs, Loop's automatic boluses, Control-IQ's automatic boluses)
**never quiets any alert**: on a 780G about 26 auto corrections and 150 micro-boluses a day would hold every high for
good (docs/51 D4). A **bolus she gave** (on the pump, through its app, or logged in Sukrara) quiets as `muteAfterInsulin`
says, and counts in "· still high after insulin". The rule is kept where every path meets, **the automatic-dose guard**
(`AutomaticDose`: Android `:core:model` `pump/`, Mac `SukraraCore/Pump/`; cases
[`contracts/pump/cases/automatic.json`](../pump/cases/automatic.json)): every source that reads insulin from a pump or a
loop (CareLink's markers and CSV, Nightscout's treatments, Tidepool's boluses, every pump source to come) asks it
before an insulin record becomes a treatment; an automatic dose goes to the pump hub's automatic doses, which no alert
rule reads. Only treatments quiet (the table above), so no path lets an automatic dose quiet. Unknown is automatic:
where a source names its delivery types (CareLink `activationType`, the CSV's *Bolus Source*, Tidepool's `subType`),
only the types she gives are boluses, so an unknown or missing type never quiets by a guess (a bolus missing from the
chart costs her less than a high silenced by a dose she never gave). Nightscout flags only the loop's doses (`isSMB`,
`type: SMB`, an `SMB` / `Temp Basal` / `Temporary Basal` event, `automatic: true`, tconnectsync's *Automatic Bolus*
words), so a dose without a flag is hers. The alerts themselves don't change with a pump: a high still rings while the
pump corrects (the card hides *Take insulin* then, and while a pump is used that may correct: its data is missing or old,
or doesn't say whether it corrects by itself: contracts/graph/status.json; the alert is the same). Timelines:
`scenarios/pump.txt`.

**Alert sources** (#290, docs/50 "Alerts and prompts", docs/54 L2; timelines `scenarios/sources.txt`). A pump user
often has three things ringing for the same low: the pump, its official app (MiniMed Mobile mirrors every pump alert
and repeats it each minute) and Sukrara; 37 % of automated-delivery users often ignore alarms (docs/50), and alarm
fatigue is why people turn alarms off (§1 "Waiting before the first alert"). So she says **where her alarms ring**
(`rings`: the pump, the official app, Sukrara, any mix of them) and Sukrara adapts how **her own device** rings:

| Her answer | Preset | very low, extremely high, no data | low, high, very high, falling fast, rising fast |
|---|---|---|---|
| not answered, or Sukrara alone | as set | as set | as set |
| Sukrara with the pump or its app | beside | as set | never like an alarm (notification volume) |
| the pump or its app, not Sukrara | quiet | as set | shown without sound or vibration, never on the wrist |

- **The safety net is never softened by a preset**: very low, extremely high and no data ring exactly as she set them,
  *like an alarm* included, in every preset (the kinds that never wait either, §1). An urgent low is silenced only by
  her own explicit choice on very low's own switch (Settings › Alerts; Android asks first and says what it costs). Why: the pump's own
  urgent-low alarm can't be turned off or silenced (MiniMed 780G: *Low SG* below 54 / 64 mg/dL; its *Alert Silence*
  covers the optional high and low alerts only, [Medtronic](https://www.minimed.com/en-us/support/product-support/780g/silencing-alerts),
  [780G technical guide](https://www.medtronicdiabetes.com/sites/default/files/library/download-library/user-guides/MiniMed-780G-system-technical-guide.pdf)),
  nor can Dexcom G7's urgent low except by a timed *Silence All* (≤ 6 h, [G7 user guide](https://dexcompdf.s3.us-west-2.amazonaws.com/en-us/G7-CGM-Users-Guide.pdf)),
  Guardian Connect's *Mute All* still vibrates for it ([Medtronic FAQ](https://www.minimed.com/en-us/support/product-support/guardian-connect/faq))
  and Loop keeps urgent low unchanged when it reworks its alarms ([Loop #2591](https://github.com/LoopKit/Loop/pull/2591));
  a second ring at the most dangerous moment costs less than a missed one, and a silent very low would send the
  followers a false "no response" (§4: she answers the pump, not Sukrara). Extremely high: a pump's high alerts are
  optional (often off) and a failed set at night is the risk. **No data** stays: when the pump rings, Sukrara losing
  its data still matters (her followers, her watch and the Mac lose her glucose; the link to the pump's app or cloud
  broke) and nobody else says it.
- **Only the sound changes, never the rules**: episodes, repeats, the quiet rules, the headline, the pill, the history
  and *Alerts lately* are the same; a quiet ring is a new alert (it comes back after a swipe, as a ring does) shown on
  the glucose notification / the Mac's notification without sound, never on the wrist (§1 "On the wrist").
- **Her own glucose only**: the wearer's own phone (its own run) and a Mac that shows her own glucose (each its own
  answer, never mirrored). A device that follows someone else never reads it and never asks it: a follower phone, and
  a Mac that follows another Sukrara (mirroring or on its own rules) or reads a MiniMed through a care partner's
  CareLink account (Settings › Alerts and the panel's tip don't show *Where should your alerts ring?* then; an answer
  given before is gone, as with another pump). Why: a parent's Mac with *Your pump* ticked
  would show the child's low, high and fast alerts without sound. The wearer's run for the followers, its `alert`
  events and the escalation (§4) never read it either, so a follower hears what the rules decide (followers' pump
  alarms: docs/50, P2). Every other Mac source may be her own (the Mac doesn't ask whose glucose), so it reads it.
- **What AAPS's docs say** for its CGM app: use one app's alarms, not two
  ([AAPS preferences](https://androidaps.readthedocs.io/en/3.1/Configuration/Preferences.html)); Sukrara can't turn
  another app's alarms off, so beside each source she unticked the page says how (Android: a button opens that app's
  notification settings; the pump: its own menu), never more.
- **About one pump** (`ringsPump`): she said what *this* pump does. Whenever the pump in use for her own glucose is another
  one, none, not listed or another person's (chosen in Source, brought or taken by the glucose's source, with a change of
  whose glucose, an EasyView account that follows someone else, an earlier version's answer that names no pump, a settings
  file), the answer is gone: every alert rings as set, and home's tip (the Mac's panel) asks again, also when it was closed
  for the pump before.
- **Only a pump that gets this glucose** (`PumpRings.hears` on Android, `PumpCare.alarmPump` on the iPhone): a sensor the phone reads
  itself belongs to that phone, and one a pump reads to that pump for its whole life (docs/28), so no pump can ring for its lows. The
  choice isn't offered then (greyed: "Your pump doesn't get this sensor's glucose"), home doesn't ask, and an answer given before is
  gone, as with another pump. AAPS is the one that does: on Android it gets its glucose from Sukrara. The Mac and Windows read no
  sensor.
- **Only while that pump is heard** (`PumpRings`, both apps): with its data old (struck where it shows) or missing, also right
  after a start or before the first unlock, nobody knows that it rings, so every alert rings as set; the answer stays and
  counts again with the next data. A pump Sukrara can't read (Tandem, not listed) has no data to stop: her word holds. When in
  doubt, Sukrara rings.
- **Leaving it**: change the answer (Settings › Alerts › *Alert sources*), or choose another pump or none. Not answered = as
  set: an answer is never assumed (docs/51 D6).

**Clear move in the readings** (#193; one function per platform, `TrendRate.clear` on Android and the Mac, both quiet
rules; it reads the readings themselves, never the trend setting): the sensor's own rate lags by many minutes. On the owner's evening (#193, scenario `user.txt`) the values climbed 1–3
mg/dL a minute from 20:27 while the sensor's rate stayed negative until 20:35 and turned positive only at 20:38; a fall
lags the same way, so a rate-based falling-high quiet started minutes late and, worse, held a high for minutes after it
stopped falling. So the direction comes from the readings this device has, and a move is **clear** at `now` when:

1. the window, the readings taken in the 5 min up to the newest one (`newest.t − 5 min < t ≤ newest.t`), has a newest
   reading at most 2.5 min old at `now` (a held alert comes at most 2.5 min after the readings stop);
2. it has at least 4 readings spanning at least 3 min, none more than 2.5 min after the one before (one missed reading
   of a 1-minute sensor is fine, two are a gap), and no LO / HI;
3. no reading is more than 1 mg/dL against the direction from the one before it (a Libre's reading noise; noisy
   up-and-down readings are no trend);
4. the newest reading and the one before it are each beyond every window reading taken more than 1.5 min before them
   (still moving: a rise that stalls alerts by its second flat reading; a single jump is no trend);
5. the least-squares slope over the window is at least 0.5 mg/dL/min that way (time in seconds from the newest
   reading, sums taken oldest first, `Σ(dt·dv) × 60 / Σdt²`: both platforms get the same number).

Why these numbers: 5 min is the issue's "last ~5 min", the last five readings of a 1-minute sensor; with ±1 mg/dL of
noise the least-squares slope of five readings wanders ±0.3 mg/dL/min, so 0.5 is beyond noise; 20 min (both rules'
default) is the falling rule's. On the owner's evening the 20:26 alert stays (since the 20:19–20:23 gap only 3
readings: no trend; and flat), from 20:27:24 the slopes are 0.8, 1.1, 1.0, 0.9, 0.6 (59 + 0.6 × 20 = 71 at 20:31:25),
0.9, 1.2, 1.8, 2.5 mg/dL/min, so the 20:31 repeat is held and at 20:36:26 (72) it is back in range: nothing more. A
sensor that reads every 5 min never has 4 readings in 5 min: neither quiet ever holds there (alerts as without them).
Readings arriving late (older than 2.5 min when they come), a clock set forward (the newest reading looks old) and the
first minutes after a gap are no trend either: the alert comes as without the rule. A reading that arrives out of order
(backfill) still fills the window. The readings are kept with the episodes (Android `AlertMemory.recent`, Mac
`Snapshot.recent`), so a restart or the alarm with the service dead judges the same trend; a clock set back moves them
with everything else. The function's cases, edges included, are [`contracts/trend/clear.json`](../trend/clear.json)
(written by `tools/trend/cases.py`, run by Android `TrendRateTest` and Mac `TrendRateTests`); the timelines are
`trend.txt`, the falling ones in `other.txt` and the owner's evening in `user.txt`. Why the quiets keep this rule rather
than the arrow's trend (docs/34 §7): its 5-min slope is the quickest smooth-enough one (±1 in 2 min), and its guards
answer "is it clearly still moving?": a weighted slope notices a stall 1–2 min later, the wrong side for a rule that
holds an alert.

**Fast alerts read the trend** (#204; [`contracts/trend`](../trend/README.md), docs/34): `falling_fast` / `rising_fast`
judge THE trend every arrow shows (the settings of *Trend arrow*: *Same as your pump* / *Same as your sensor's
app*, or the person's own: Quick / Balanced / Smooth from the readings, or the rate that comes with each reading;
mirrored from the wearer like the thresholds), **held**: from the readings, the rate must be past the threshold
at every reading of the last 5 min (back to the first reading at or before 5 min earlier, none more than 12.5 min after
the one before, each with a trend); `held` is the rate nearest zero among them (0 when they disagree in sign, none
when they don't reach back 5 min). By the sensor, the sensor's rate counts at once, as before: it is already
smoothed and lags about 7 min, holding it would add 5 more. Why: on the owner's 4.6 days of 1-min Libre 3 readings the
readings' trend (Balanced) passes 2 mg/dL/min about 17 times a day (episodes 30 min apart; ~25 counting every swing),
mostly short swings around a 5–10 mg/dL Libre step. Held 5 min, at the default 2.0 the alerts come about 9.4 times a
day: about as often as the readings truly move that fast for 5 min (8.4 a day by a hindsight slope), 0.4 a day without
such a move, a median 9 min after the move began (p90 10) and missing 1 of 39 such moves; Abbott's own rate (today's
alerts): 1.9 a day, 11 min (p90 19), missing 32 of 39. Held 2 or 3 min: 16 / 14 a day; 10 min: misses almost all; a
5-min average or a 15-min delta: no better. At 3.0: 3.2 a day (`investigations/204-trend/holds.py`). `held` is worked out with the trend for every reading
(`TrendRate`, contracts/trend/rate.json), so a restart, a follower with the same readings or a backfill judge the same.
**The pump's own arrow** (the default with a pump that sends it, #289; the owner, 2026-12-14: "Sukrara never contradicts what the pump shows"): with
readings from a pump that sends its own arrow (MiniMed's 0–3 arrows as ±1.5 / 2.5 / 3.5, docs/51 D3), each reading's
arrow counts at once, as the pump shows it, like the sensor's rate above: two arrows (2–3 mg/dL/min) reach the default
2.0, one arrow never does. A reading without the pump's arrow has the person's own calculation, Balanced until they
choose; so has every reading of a source that sends no rate while *Same as your sensor's app* is on (#315: the fast
alerts never lose their trend to that switch). Without a pump the default is Balanced (scenarios `rate.txt`). A change of the setting counts from the next reading. The alert's text (its arrow and "falling 3 mg/dL/min") is the
trend now, as on the card. The #193 quiets keep their own rule (above).

**Notification actions** (round f30; the user, 2026-10-21: "two kinds of buttons … Mute 30 min doesn't conceptually
belong there"). Android's guidance: "A notification can offer up to three action buttons … these action buttons must
not duplicate the action performed when the user taps the notification"
([build-notification#Actions](https://developer.android.com/develop/ui/views/notifications/build-notification#Actions));
lengths to pick from are a direct reply's choices
([RemoteInput.Builder#setChoices](https://developer.android.com/reference/android/app/RemoteInput.Builder#setChoices)).
So every alert, every kind, has the two quiet actions, the same on Android and Mac, and a third first that does
something about the glucose. **Order**: *Treatment*, *Remind less* / *Remind as usual*, *Mute* (the owner, 2026-11-14).
**No ellipsis** in any notification action (the owner: *Treatment* opens a dialog without one, so it no longer meant
anything): Android's notification actions are short verbs ("Reply", "Snooze"), and Apple's HIG asks for "a short,
title-case name that clearly describes the result"; *Mute* says the result, the lengths follow it. Before #36 the low
side had *Log carbs* (#194; the user, 2026-11-14: "Low glucose notifications have too
many options to mute, but none to log carbs (or carbs & insulin if user eats more than needed)"), first:

| Button | Effect |
|---|---|
| *Treatment* (es *Tratamiento*; the owner, 2026-11-14, replacing *Log carbs*) | First, on every kind but no data, and on that side's muted note, only where the device can add treatments now (the wearer's phone; a follower or a Mac with *Can add treatments*): elsewhere it could only open the app, which the tap already does. It opens the device's Add treatment (Android the quick treatment dialog, Mac Add Treatment) with **Carbs** focused on the low side (very low, low, falling fast) and **Rapid insulin** on the high side (high, very high, extremely high, rising fast); every kind is there for a meal that needs both. A neutral word: it names the place, never a dose, so a high still never advises more insulin (§1 "Headline"). It changes no rule: the saved treatment quiets the side through `muteAfterCarbs` / `muteAfterInsulin` like any treatment (very low on the wearer's own phone only, §1), a follower's treatment goes to the wearer, and nothing is saved until *Save*. Opening it is an answer on the wearer's phone (§4). The alert stays up meanwhile (Android leaves it; the Mac posts it again silently, below) until the treatment quiets it or it ends. Not on no data (nothing logged answers it), the plain fallback (built to never fail) or the test alert. |
| *Mute* (es *Silenciar*; no ellipsis, below) | One action whose choices are the lengths: Android a direct reply with the choices `muteMin` first, then 15m / 30m / 1h / 2h in the card's compact words (`Durations.compact`; TalkBack hears each in full words, "Low alerts: mute for 30 min") and free typing; in a Live Update, which drops a direct reply, a plain button that opens the length dialog over the lock screen (the same lengths as radio rows, and *Custom*); Mac a text-input action (empty = `muteMin`). Typed text is read by the shared duration parser (`45`, `1 h 30`, `1:30`, `2h`; spikes/durations/durations.json), 1–720 min; anything else changes nothing. |
| *Remind less* (Mac *Remind Less*; es *Avisar menos*) | The side's repeats come every `max(repeatMin, relaxMin)` minutes, counted from the last alert. Shown when it would slow anything (the kind repeats faster than `relaxMin`); once relaxed the same slot is *Remind as usual*. The interval is said in the secondary text (Android: the notification's subtext "Reminders every 30 min"), never in the button. |

**Copy** (round f31, #42): the alert notification's words and every mute / remind-less state line are in
[`copy.json`](copy.json), en + es: the title (headline and treatment context), the body (value and arrow in the
person's unit, the fast kinds' rate, LO / HI, no data's time and last value, *No reading yet* for a source that never
delivered one), the actions (the Mac's in HIG title case, never with an ellipsis), the test alert's
title and what Mute all covers (*Very low and no data included, on this phone only* / *on this Mac only*). Each line is
built by one function per platform (Android `AlertCopy` / `MuteText`, Mac `AlertText` / `MuteCopy`), and both check
every case in both languages (Android `AlertCopyTest`, Mac `MuteCopyTests` and `AlertCopyTests`). Every muted state
counts down (Android notification chronometer, app and Mac rows / pill tick each minute); Mac notifications say
"Until 10:42".

**Scope and end** (the user, 2026-10-21: "if the user is high, mutes for 2 h, injects insulin and then goes low, the
low would be muted, and we don't want that … I don't want muting to stop when merely back in normal range"):

- Mute and Remind less act on **one side**: lows (low and very low), highs (high, very high, extremely high), falling fast,
  rising fast, no data. A high's Mute can never quiet a low, and vice versa.
- They cover **every kind of the side**, very low and extremely high included (the user's explicit decision, round
  f30; before, the notification never muted those two).
- They don't end with the episode. A Mute ends at its time; Mute and Remind less both end once the side is **back by the
  margin**: the reading moved `backMgdl` further out still matches no enabled kind of the side (§1 "Back by the
  margin": lows from the low threshold + `backMgdl`, 80 at the defaults, or more than very low's + `backMgdl` when low
  is off; highs below the lowest enabled high threshold minus `backMgdl`), a rate side while its held rate doesn't match, no data while
  readings come — for `backMin` minutes in a row (fresh readings; the engine reports `back <side>`). A reading that
  crosses back out before that restarts the count, so glucose that oscillates at the edge stays quiet. Defaults:
  **10 mg/dL for 10 min** (a Libre's reading noise is a few mg/dL; 10 minutes is two of the shortest repeats).
- A Mute quiets like a treatment mute: the alert clears; when it ends and the side still matches it alerts **at once**
  and the repeats count from there. Together with a treatment mute, the later end wins.

**Mute all** (round f30; the user: "a global mute button with a time option for when alerts turn back on
automatically (Never is also an option)"; round f31: "the Never option makes no sense, it should be always"): from the Android home screen and the Mac's dropdown, on that device only.
Lengths *For 30 min* / *For 1 h* / *For 2 h* / *For 4 h* / *For 8 h* / **Until you turn it off** (round f31, after AOSP Do Not Disturb's "Until you turn off"; es *Hasta que lo desactives*) / custom (5 min–24 h, schema `muteAll`). It
quiets every kind, no data included; when it ends whatever still matches alerts at once. **One that ended while Sukrara wasn't
running** (#406) rings what it held back, once, with the first glucose of at most 15 min that says it lasts: on an Android phone, the
wearer's own too, the last one from before if it is that young, else the next that comes, as on a follower (§4). So does one side's
Mute. **Whose glucose the device
watches changed → a fresh alert state** (#6, both apps): a role change, following someone new, *Stop following* (and
on the Mac a move between a wearer and Juggluco) end Mute all and every side's Mute / Remind less on that device — a
Mute all "until you turn it off" set for one person must not silence the next person's very lows (Dexcom and Libre cap
silence at 6 h and keep urgent low on). A *Settings from* change is the same person: they carry over. It is visible wherever alerts
show: the home control / dropdown row ("Alerts muted · 1 h 12 min left", counting down; "Alerts muted until you turn it off"), the card's pill on
every surface (`muted`, "Muted · 1h 20m" in range; the paused badge out of range), the Mac menu bar.

After *Mute* the alert becomes the side's silent muted note: Android's glucose notification says "Low alerts
muted" with the count-down to the end (the Live Update a timer metric *Time left*, the card its tonal pill "29m left"),
with *Unmute* as the one way out after *Treatment* on its side (the owner, 2026-11-14: no *Change time*: unmute and mute
again); a separate notification (*Separate alert notifications*) a chronometer. It goes when the mute ends (or the alert comes
back). Android asks an app to update a notification after a direct reply. macOS removes a notification once any of its
actions is used, so the Mac posts an alert that is still up again without sound after *Remind less* / *Remind as usual*
(with the other button), after *Treatment* and after a *Mute* reply that isn't a length (nothing changes): an action
never makes an active alert vanish. The history records "Low muted for 1 h (notification)", never "Low cleared": the episode goes on.

**The actions act on the device they're tapped on only** (user, 2026-10-21: "Mac notifications should work on their
own. Mac and Android don't have to be from the same person, so if someone wants to mute, it shouldn't mute the
other"): its notifications, its badge / pill and its history. Nothing about them is sent:
- On the **wearer** they change only the phone's own notifications. What goes to the followers (§4) is what the rules
  decide **without** them: the wearer runs the rules twice on the same readings and treatments, once for its own
  notifications (with its Mute / Remind less / Mute all) and once for the followers (without).
- On a **follower that mirrors the wearer** (`source` "wearer"; a phone or the Mac) they quiet the wearer's alerts on
  that device (dropped while muted; while relaxed, a repeat shows only if `relaxMin`, less a minute, has passed since the last one
  shown came here, a more severe kind always shows: one alert is longer on its way than another, and the repeat that is due isn't
  left for the next). They end by the same time and margin rules on the readings that device
  gets (not with the wearer's episode), and count by its own clock, whatever the wearer's says (#385; scenario `devices.txt`). What
  that device says of them, everywhere, is what holds the wearer's alerts back, never what its own rules would do. The wearer's `clear` removes the alert shown there even when a repeat in
  between was skipped.
- On a follower with its **own** rules (`source` "own") they act on its engine, like on the wearer.

**States and exits** (round f29, f30). Every quiet state has a visible place and a way out on every device, all acting
on that device only:

| State | Shown | Ways out |
|---|---|---|
| Normal (alerting) | Android the glucose notification carrying the alert (with *Separate alert notifications* a notification of its own too), the Mac its notification; the "Eat carbs" / "Take insulin" pill | *Treatment* (where this device can add entries), *Remind less*, *Mute* (notification; the app's sheet / Active now / Mac panel); swipe / dismiss = seen |
| Logging a treatment from the alert | Android the quick treatment dialog with Carbs (low side) or Rapid (high side) focused and its quiet line ("Lows quiet for 15 min"); Mac Add Treatment | *Save* (→ quiet after carbs, below; Android's snackbar *Undo*, the Mac's Treatments *Undo*) · *Cancel* / back / tap outside / Escape (nothing saved; the alert stays and repeats as before) · the dialog's own lock-screen rules |
| Side muted (N left) | Android: the glucose notification's "Lows muted" with its count-down (*Treatment*, *Unmute*); the tonal pill "Nm left"; the line "Lows muted · 12 min left" (ticks; side names short: Lows, Highs, Falling fast, Rising fast, No data, the owner 2026-11-14); sheet, Active now; Mac panel rows, pill menu, Settings › Alerts | *Unmute* · *Change…* / Change to 15 min / 30 min / 1 h / 2 h · ends at its time or back by the margin |
| Quiet after carbs / rapid insulin (shared data) | the tonal pill, the last-treatment ring; the line "Lows muted after carbs · 12 min left" (ticks, round f33); Active now | *Alert me anyway* (this device only, the treatment stays) · ends at `t + min` · deleting the treatment |
| Muted and quiet after a treatment | the one that ends later: its line and its ways out (a 30 min Mute after carbs: "Lows muted · 29 min left"; a 5 min Mute: "… muted after carbs · 14 min left") | that one's ways out; both end the Mute and lift the treatment (*Unmute* below) |
| Quiet: falling back into range | the tonal pill with the minutes the fall still needs, "8m left" (#388); "Highs muted while falling back into range"; Active now | *Alert me anyway* · ends when the prediction no longer holds |
| Quiet: rising back into range (#193) | "Lows muted while rising back into range"; the pill: below; Active now | *Alert me anyway* · ends when the prediction no longer holds (the rise stalls, the readings stop): it alerts at once if a low came due |
| Side relaxed | Android: a "Lows: remind every 30 min" chip under the card; the notification's *Remind as usual*; Mac panel row; Active now | *Remind as usual* · ends back by the margin |
| Muted + relaxed | both of the above | each exit on its own; the margin ends both |
| All alerts muted (for a time / until you turn it off) | home control (Android) / dropdown row (Mac): "Alerts muted · 1 h 12 min left" (ticks) / "Alerts muted until you turn it off"; the `muted` pill on every card surface; the Mac menu bar; Active now | *Unmute* · *Change time* (a new length) · ends at its time (never with Never) |
| Mute ending | — | the alert comes at once if it still matches |
| Back by the margin | history "Low back in range: mute and relax ended" | — (nothing stays) |

- **Unmute / Alert me anyway** (`unmute`): the side's Mute ends and whatever quiets its episode now is lifted: the
  treatments logged so far and the falling-high / rising-low quiet, for the rest of the episode (a treatment logged later mutes
  again). Still matching → it alerts **at once** and the repeats count from there; back in range → nothing, and it
  alerts at once if it matches again within the episode. Nothing quiet → nothing happens.
- **Change** = a new *Mute* on a muted side: the end becomes now + the new length (shorter or longer).
- **Remind as usual** (`unrelax`): the kind's own interval again; a repeat already due under it alerts at once.
- **Unmute** (`unmute all`): Mute all ends; whatever matches and isn't muted otherwise alerts at once, however recent
  its last alert (as when Mute all ends at its time).
- On a **follower that mirrors the wearer** Unmute / Remind as usual / Unmute (Mute all) show the wearer's newest
  alert at once if it lasts (it was dropped or skipped here; §4 "How long theirs lasts here"). A treatment mute can't be lifted there:
  the wearer's phone decides (the sheet says so and links to the alert settings, where *Settings from* Default /
  Custom runs the rules on this device).
- **Accessibility**: every way out is reachable without the notification: Android as buttons on the home control,
  sheet and Active now and as TalkBack actions on the card; Mac as panel rows, the pill's menu and Settings buttons.

Treatment mutes are different: carbs and rapid insulin are shared data (the treatment log syncs), so a treatment
quiets the wearer, its followers and the Mac alike.

A muted alert is not "fired": no notification here. A treatment-muted one isn't sent to the followers either (they
have the same treatments); a notification-muted one is (above). A treatment mute ends at exactly `t + min`,
and the timer wakes then (Android: an exact alarm; Mac: a one-shot timer), so it alerts on time even between
readings. The UI shows why it's quiet ("High, muted: insulin 12 min ago"). Once *Alert me anyway* lifts a treatment's
quiet, every card drops it at once: no after-treatment pill, and the mute line and ring of the entries logged up to then
end at that moment.

**The pill under the value** (#388; Android `AlertStatus`, Mac `CardAlertsMapping`; cases `contracts/graph/status.json`).
Out of range it says the first of these that holds:

1. a logged treatment quiets the alert: that quiet's time left;
2. this device's *Mute* or *Mute all*: its time left;
3. a high is falling back into range (`muteFallingHigh`): the whole minutes the fall still needs to `high.mgdl` at that
   slope, counted from the newest reading. **Never *Take insulin***: when that time is over and no reading has come, there is
   no pill. A fall is known by fresh readings alone: 2 min 31 s after the last one it is over and 4 holds, by a timer, also on a
   follower that mirrors the wearer's alerts;
4. otherwise what to do: *Eat carbs* or *Take insulin*. Also while the alert only waits (before the first one, between two
   repeats, *Remind less*) or was swiped away, and once *Alert me anyway* lifted the quiet.

Every surface takes this one answer: app, widgets, lock screen, notification, Mac, watch. A follower's too, also one that
mirrors the wearer's alerts: it judges the fall itself, by the wearer's settings and the readings it has.

Why a falling high never asks for insulin: it usually has insulin at work, and more on top of it "can result in hypoglycemia"
([Aleppo 2017](https://doi.org/10.1210/js.2017-00388)); waiting costs some minutes of a high.

**A low that rises back into range** (its alert is quiet, `muteRisingLow`) isn't decided yet (#388): Android says *Eat carbs*, a Mac
with its own rules the minutes the rise needs. A very low says *Eat carbs* on both.

## 3. Settings (JSON, same keys on both platforms)

```json
{
  "v": 1,
  "on": true,
  "alerts": {
    "very_low":     {"on": true,  "mgdl": 55,  "repeatMin": 5,  "alarm": true},
    "low":          {"on": true,  "mgdl": 70,  "repeatMin": 5,  "alarm": false},
    "high":         {"on": true,  "mgdl": 180, "repeatMin": 15, "alarm": false},
    "very_high":    {"on": true,  "mgdl": 250, "repeatMin": 10, "alarm": false},
    "extremely_high": {"on": true, "mgdl": 300, "repeatMin": 5, "alarm": true},
    "falling_fast": {"on": false, "rate": 2.0, "repeatMin": 30, "alarm": false},
    "rising_fast":  {"on": false, "rate": 2.0, "repeatMin": 30, "alarm": false},
    "no_data":      {"on": true,  "min": 20,   "repeatMin": 60, "alarm": false}
  },
  "muteAfterInsulin": {"on": true, "min": 60},
  "muteFallingHigh":  {"on": true, "min": 20},
  "muteRisingLow":    {"on": true, "min": 20},
  "muteAfterCarbs":   {"on": true, "min": 15},
  "sounds": {"pack": "quest", "kinds": {}, "shuffle": true},
  "notificationActions": {"muteMin": 30, "relaxMin": 30, "backMgdl": 10, "backMin": 10},
  "persistence": {"lowMin": 0, "highMin": 0, "marginMgdl": 0},
  "escalation": {"on": true, "min": 5, "follow": true},
  "pump": "pump_stopped,pump_blocked,pump_empty",
  "sensorEnded": true,
  "night": {"on": false, "from": 1320, "to": 420, "set": false,
    "alerts": {
      "very_low":     {"on": true,  "mgdl": 55,  "repeatMin": 5,  "alarm": true},
      "low":          {"on": true,  "mgdl": 70,  "repeatMin": 5,  "alarm": false},
      "high":         {"on": true,  "mgdl": 180, "repeatMin": 15, "alarm": false},
      "very_high":    {"on": true,  "mgdl": 250, "repeatMin": 10, "alarm": false},
      "extremely_high": {"on": true, "mgdl": 300, "repeatMin": 5, "alarm": true},
      "falling_fast": {"on": false, "rate": 2.0, "repeatMin": 30, "alarm": false},
      "rising_fast":  {"on": false, "rate": 2.0, "repeatMin": 30, "alarm": false},
      "no_data":      {"on": true,  "min": 20,   "repeatMin": 60, "alarm": false}
    }},
  "source": "wearer",
  "rings": "",
  "ringsPump": "",
  "highCheck": true
}
```

- `night` (#38, §1 "Night alerts"): `on`, `from` / `to` in minutes after local midnight (0–1439; 1320 = 22:00, 420 =
  07:00), `set` = the night was made on this device, by turning it on or changing one of its alerts (§1 "The first night"; missing =
  stored by a version that didn't say), `alerts` = every kind's night rule in the `alerts` shape (the standard, and not in use,
  while the night was never set; `very_low.on` is always read as on). Mirrored like the day rules (`on`, `from`, `to`, each kind's
  `on` / threshold / `repeatMin` but no data's); `set`, `alarm` and no data's are each device's.
- `escalation` (#39, §4 "No answer to a very low"; each device's, never mirrored): `on` and `min` (5–30, default 5)
  are the wearer's (tell the followers when nobody answers a very low on this phone, after `min` minutes), `follow` a
  follower's (show those escalations here; default on).
- `pump` (docs/54 P2, §8; a follower's, each device's own, never mirrored): the wearer's pump alarms this device sounds,
  comma-separated kinds of §8; the three that stop insulin by default.
- `sensorEnded` (#343, §10; each device's own, never mirrored, unused on the phone that reads your own glucose): *Sensor ended*
  on this device, on by default.
- `persistence` (#37, §1 "Waiting before the first alert", "Back by the margin"; rules like the thresholds, so the
  wearer's run for the followers uses them and a follower in *Wearer* mode shows them): `lowMin` (0–15) for low,
  `highMin` (0–240) for high and very high, `marginMgdl` (0–20, both sides).

- `alarm` (per kind, local like the sound, also on a follower that mirrors the wearer): ring **like an alarm** instead
  of as a notification. Android: alarm volume (`USAGE_ALARM`, through "Alarms" in Do Not Disturb);
  Mac: Time Sensitive (breaks through Focus) when the build is entitled to it, else a normal notification.
- `sounds.pack`: the pack every kind uses; `sounds.kinds[k]` overrides one kind (mix and match); `"system"` = the
  platform's default notification sound, `"none"` = silent. `shuffle`: pick a random variant of the pack each time
  (off = always variant 1).
- `notificationActions` (per device, also on a follower that mirrors the wearer): `muteMin` = the first length
  *Mute* offers (1–720, default 30; presets 15 / 30 / 60 / 120 min, shown as 15m / 30m / 1h / 2h on the chips); `relaxMin`
  = the interval *Remind less* sets (5–120, default 30: slower than every level alert's default repeat, so the button shows
  on all of them; the settings offer only presets slower than every enabled level alert's repeat); `backMgdl` (0–50,
  default 10) and `backMin` (0–60, default 10) = the margin that ends Mute and Remind less (§2). Mute all's state is not a
  setting: the engine keeps it (snapshot) on that device.
- `rings` (§2 "Alert sources"; each device's own, never mirrored, read only on her own glucose): where her alarms ring, the words `pump`, `app`,
  `sukrara` comma-separated; `""` = not answered (every alert as set).
- `ringsPump` (§2 "Alert sources"; beside `rings`, each device's own): the pump the answer is about, a `source.pump` id, stored with
  every change of `rings`; `""` = none, or an answer from before it was stored (it counts for nothing). Never in a settings
  file: an imported one brings no answer.
- `highCheck` (§9; each device's own, never mirrored, read only on her own glucose): the unexplained-high checklist, on
  by default.
- `source` (followers only): `"wearer"` (default) = alert exactly when the wearer's app does (mirror its `alert`
  events, §4); `"own"` = run these rules locally on the followed readings and treatments. **Not chosen on its own**
  (round f28): it is derived from the follower's *Settings from* (`follower.settingsFrom`, spikes/settings/settings.json):
  *Wearer* → `"wearer"`, *Default* / *Custom* → `"own"`. The settings file is per device; in *Wearer* mode the follower
  also shows the wearer's own values of each kind's `on` / threshold / `repeatMin` (not `no_data`) and the four quiet
  rules, from the wearer's settings event (PROTOCOL-v2 "Settings"); *Default* runs the defaults, *Custom* this file.
- In `"wearer"` mode a follower still checks **`no_data` locally** (it's about *its* link to the wearer, which the
  wearer can't report), with its own `no_data` settings.

## 4. `alert` event (wearer → followers)

New ephemeral event, same envelope as **live** (PROTOCOL-v2): kind **21079**, signed by `D`, `["gk", gk_n]`,
expiration now + 1 h, content NIP-44 `D → G_n`:

```json
{"v": 2, "type": "alert", "id": "<16 hex>", "k": "high", "state": "fire", "at": 1760650000,
 "t": 1760649990, "sgv": 192, "r": -0.4, "th": 180, "n": 2, "tr": 1}
{"v": 2, "type": "alert", "id": "<16 hex>", "k": "very_low", "state": "fire", "at": 1760650300,
 "t": 1760650290, "sgv": 52, "th": 55, "n": 2, "tr": 0, "esc": 5}
```

| Field | Meaning |
|---|---|
| `id` | random per firing; a `clear` repeats the `id` of the firing it ends |
| `k` | alert kind (§1) |
| `state` | `fire` (the rules alert, including re-alerts; the wearer's own notification actions don't change it, §2), `show` (#195: the episode's alert on screen again without sound between its alerts, §1 "Showing an alert"; a new `id`, the fields of `fire`), `clear` (condition left: remove it) or `answered` (#39: the very low `id` escalated with `esc` was answered on the wearer's phone) |
| `at` | when the wearer fired/cleared (unix s) |
| `t`, `sgv`, `r` | the reading that triggered it (`no_data`: the last reading, may be null); `r` = its trend's rate (contracts/trend, the wearer's setting), null without one |
| `th` | the threshold that matched (mg/dL, mg/dL/min, or minutes for `no_data`) |
| `n` | 1 for the first firing of the episode, 2… for the next ones |
| `tr` | treatments acknowledged in the headline (§1): 0, 1, or 2 for two or more; 0 for rate and no-data alerts |
| `esc` | (#39, `fire` of `very_low` only; absent = not escalated) nobody has answered this very low on the wearer's phone for `esc` minutes |

- Published on **relays** (Lane LIVE, follows the "Nostr" switch, ignores the batching interval: alerts are always
  sent at once) and over **BLE** to subscribed followers (backlog key `alert`, so a follower that connects within
  minutes still gets the newest one).
- Followers accept it with the **same checks as live** (author ∈ `roster.devices`, known `gk`, decrypts, `v == 3`),
  dedupe by event id (it can arrive over BLE and several relays), and **ignore `at` older than 10 min** by their own clock. (A known
  limit: a follower whose clock is that far ahead of the wearer's shows none of their alerts, while the readings go on.)
- In `"wearer"` mode the follower posts the same kind with its **own** sound choice (unless its own notification
  actions quiet it, §2); `show` posts it without sound (unless its own Mute or Mute all quiets the side; Remind less
  doesn't space it: it isn't a ring); `clear` removes it. The value shown follows the follower's own readings (§1
  "Showing an alert").
  In `"own"` mode `alert` events are ignored.
- **How long theirs lasts here** (#395; scenarios `missed.txt`). The word that an alert is over can be missed: the follower had no
  connection, slept, or wasn't running. So on a follower an alert of the wearer's lasts until the wearer's phone says that it is over, or
  until a glucose here says so. **An alert that is over never rings and doesn't stay, and one that lasts is never lost.** After
  everything that the device hears or does, for the wearer's newest alert of each group:
  - **It is over** once a reading that came after the alert, newer than its glucose and at most 15 min old, no longer has its side out
    of range, by the rules in force here and by the alert's own `th` (settings may still be on their way); a fast change once such
    a reading's held rate no longer matches. It goes, and counts as cleared. *In range* is the threshold, as for the wearer's
    own `clear`, not the margin that ends a Mute. A low that is up also goes once the wearer's phone says high, and the other way
    round, also when that side is muted here.
  - **It lasts** while such a reading has it out of range, or while its own glucose is at most 15 min old and none came after it.
  - **Else nobody knows here** (the glucose is too old, or that reading has no held rate for a fast change). It rings nothing. What is
    up stays, looking old.
  - **What this device held back** (*Mute all*, alerts turned off here, a side's Mute that *Unmute* ended, a repeat that *Remind as usual*
    lets through) rings once nothing holds it, if it lasts: with the glucose of now and as the level that is now, because the word that it got
    worse may have been missed too. While nobody knows, it waits, over a restart as well, for the first glucose that says so.
    While a treatment logged after the alert quiets it (§2) it waits too, and a minute longer, as the wearer's phone rings when that is
    over and its ring would come second. What a side's own Mute still holds then is left to the wearer's next ring, as at the end of that Mute.
  - **With alerts turned off here nothing of the wearer's shows or rings**, not at the end of a *Mute all* nor escalated. It is still
    heard, so that an alert that lasts rings when they are turned on again, as this device's own do.

  So with *Mute all* until 7:30 and her low over at 23:20, unheard: at 7:30 nothing rings with a glucose in range, *Low* (or *Very low*) rings
  if she is still low, and without a glucose the low waits for the first one that has it: up to the wearer's sending interval, when it is
  only sent every so often. Meanwhile the follower's own *No data* rings if it is on here and due.
- **After a start of the app** (#385, #399) the wearer's alerts that were up on the follower and aren't over are shown again without sound, as
  its own are, with its newest glucose. One whose newest glucose is over 15 min old (no reading alerts then, §1) goes instead, as nobody
  knows whether it lasts. It is there again, still without sound, with the first glucose that says so.
- Followers subscribe with `{"kinds":[21078,21079], "authors": roster.devices, "since": now − 120}`.

**No answer to a very low** (#39, `escalation`; scenarios `escalation.txt`). The followers already get every very low at
once. When the wearer's phone shows a very low and **nobody answers it there for `escalation.min` minutes (default 5)**,
the wearer escalates it: its `fire` events for that very low carry `esc` (the minutes without an answer) — the repeat
due then, or the newest firing sent again with the same `id` when no repeat is due. A follower that opted in
(`escalation.follow`, default on) shows it as **"Very low · no response"** at alarm volume (Android the
alarm channel; Mac Time Sensitive when entitled), **through its own Mute, Remind less and Mute all, once**; that
follower's own quiet states apply to the escalated repeats after it (still worded as escalated while shown). The
default is the safest reasonable one: a very low repeats every 5 min (Libre's re-alarm interval too); Nightscout's
Pushover retries urgent alarms every 2 min; Medtronic CareLink Connect texts the care partner after a low isn't cleared
within 0–30 min (0 by default); xDrip+'s experimental emergency SMS waits 60 min; Dexcom Follow only teased "missed
alert" labels.
- **An answer on the wearer's phone**: tapping or swiping the alert, opening the app, any of its notification actions
  (*Mute*, *Remind less*, *Unmute*, *Treatment* when it opens the dialog), *Mute all*, or logging carbs, after the
  very low first fired. Not an answer: *Close* on the alarm's page, which only stops the sound (§1; the followers are told
  all the same); a
  Mute or Mute all set before it (nobody heard this alert, so it escalates all the same). The wait counts from the
  first very-low firing of the stretch (what the followers got, §2), checked on the timer.
- **Opening the app is something a person does** (#372; wherever this document says that it answers): the icon, a tap on a
  notification, a widget, a tile or a link; or, when Sukrara comes to the front without one (the recent apps, an unlock), the first touch
  in it, a key or a click of TalkBack or a switch included. Coming to the front by itself answers nothing, neither the sound nor
  the followers' wait: an alarm or a charger that lights the screen of a phone without a screen lock, the alarm's page that opens
  or closes over the app, the phone turned or unfolded, the app restored, a sensor the phone lies against. In doubt it rings on.
- **The iPhone's exception**: on the iPhone, opening Sukrara by its icon doesn't answer a very low; the first touch in Sukrara does. Of
  the icon iOS only says that Sukrara came to the front, the same as for an unlock or a call that ended, and in doubt the followers are
  told. So whoever opens it there, looks and touches nothing has not answered: the wait goes on. It is only the icon: a tap on a
  notification, the Live Activity, a widget or a link, and *Open* on the alarm, answer as everywhere. VoiceOver keeps
  the touches to itself, and moves by itself too when Sukrara comes to the front or shows something new. So it answers once it has moved
  twice, between 1 and 15 s apart, with no new reading or alert meanwhile or in the 2 s before (#411).
- **The car's screen is not the phone** (#366): nothing in a car answers. Sukrara's card in Android Auto is the music's, so its
  buttons, the wheel's and the headphones' keys that reach it, and whatever the car starts, plays, shows or opens by itself neither
  answer an alert nor stop its sound. A tap on that card opens Sukrara on the phone, and nothing tells it from a tap on the phone's icon.
  So **while Android Auto is connected, opening Sukrara never answers an alert; the first touch, key or click on the phone does**. The same
  for 30 s after it has gone, and while nobody knows yet whether a car is there: once there is known to be none, that opening counts,
  if Sukrara is still in front and no alert has begun since. A tap on a notification, a widget, a tile or a button of Sukrara's own
  answers in a car too: it says so itself, and a car can't send one.
- **Answered after the escalation**: the wearer sends `answered` with the escalated `id`; followers show that very low
  again without the escalation and without sound ("follower answered very_low").
- It ends with the very low: the wearer's `clear` of it, or a less severe kind (the stretch is over). One escalation
  per stretch; a later very low starts a new wait.
- The wearer can turn sending off (`escalation.on`) or wait longer (`min`, 5–30); followers with their own rules
  (*Settings from* Default / Custom) ignore `alert` events, escalations included (their own very low alerts run).

## 5. Sound packs

`spikes/alerts/sounds/` generates every pack from code (`gen.py`, original melodies, no samples). Files:
`<pack>_<kind>_<n>.ogg` (Android, `res/raw`) and `.caf` (Mac, IMA4, in `Sukrara.app/Contents/Resources`; before a
notification the app copies the one it rings to `~/Library/Sounds/Sukrara <pack> <kind> <n>.caf` and names that copy,
because Notification Center didn't find the bundled file and played the default sound; `NotificationSounds.swift`). Every pack has the 7 kinds × 3 variants. Packs:
`arcade` (8-bit), `kart` (racing), `quest` (adventure / RPG, the default), `soft` (calm, non-game).

## 6. Platform notes (details and sources: docs/15)

| | Android | Mac |
|---|---|---|
| Per-kind sound | two notification channels per kind (`alert_n_<kind>` notification volume, `alert_a_<kind>` alarm volume; `alarm` picks one); its sound is `content://<pkg>.alertsound/<kind>`, an exported provider that picks the pack + variant **each time SystemUI opens it** | `UNNotificationSound(named:)` per notification |
| User override | channel settings (sound, vibration, DND) win over the app | none (macOS only has "Play sound for notification" on/off) |
| Category | `alarm`: `USAGE_ALARM` (alarm volume, "Alarms only" DND); otherwise `USAGE_NOTIFICATION_EVENT` (DND "Reminders"). Every alert posts `CATEGORY_ALARM` (exempt from the per-app and post-unlock notification cooldowns, so two alerts in one reading both ring in full) except a notification-volume alert while DND would filter an alarm and a reminder differently: then `CATEGORY_REMINDER` | `alarm`: `.timeSensitive` only with the entitlement, else `.active` |
| A post that fails | never silent: the alert is shown plain (headline, value with unit and arrow, *Open Sukrara*; only resources named in code) on its own channel, else as a *Monitoring problems* notice; the full alert is tried again with the next reading (silently once a stand-in rang). Settings › Alert reliability and home: *An alert couldn't be shown* with *Copy report* (step + exception class) until an alert of that group shows | macOS's refusal (`add` error): posted again plain (no actions, the default sound, same urgency); the panel: *An alert couldn't be shown* with *Copy Report* until an alert of that group is posted |
| A post without sound (#195: a value update, a silent show, a re-post) | the glucose notification on its silent channel with only-alert-once (no heads-up, no sound, no full-screen intent), on the ring's channel while the 10 s after the ring last; never a value update within those 10 s; an alert the person swiped away is never shown again silently (the glucose notification's delete intent names the firing, or found gone). With *Separate alert notifications* the separate alert: the same channel and id, a child that defers alerting to the group's summary | the same identifier, `.passive` (no banner again; while Sukrara is in front, `willPresent` lists it only); categories with `.customDismissAction`, so a dismissal or click keeps it away until the next ring |
| Haptics | a primitives-only `VibrationEffect` per channel (falls for lows, speeding-up clicks for high…); an on/off waveform where primitives aren't supported. Haptic channels inside the sound file are muted for notifications | — |

## 7. Scenarios (the regression guard)

The rules are pinned down as **timelines** in [`scenarios/*.txt`](scenarios/), the one source of truth every
implementation runs twice: over its rules alone (Android `AlertScenarioTest`, Mac `ScenarioTests`), and **through everything the
app puts around them** (Android `AlertRuntimeTest`, Mac `AlertTimelineTests`, #385): what is posted and taken away, the answers on
a notification, a restart over what was saved. The Mac runs them once more with a restart after every moment
(`timelineWithARestartAfterEveryMoment`): the same rings. Another app does all of it: a fault around the rules is one no rule shows.
**Every change to the alert rules adds or updates a scenario**, and every suite must pass:

```sh
cd apps/android && ./gradlew :core:alerts:test :monitor:testDebugUnitTest --tests '*AlertRuntimeTest*'
cd apps/macos && swift test --filter AlertsTests && swift test --filter AlertTimelineTests
```

Format (one scenario per `scenario` line; `#` starts a comment):

```
scenario The user's timeline: carbs during a low
settings low.repeat=5 carbs.mute=5          # on top of the defaults (§3)
 0  glucose 69   => Low glucose
 3  carbs 5      => clear low
 8               => Low glucose · eat more
15  glucose 70   => nothing
25                                          # the last line's minute is where the run ends (or `end N`)
```

- A line is `<minute>[:<ss>] [events, …] [=> expectations; …]`. Events: `glucose <mg/dL> [moving <mg/dL/min>]
  [rate <mg/dL/min>] [age <min>]` (what the sensor reads from now on: `moving` = the readings change that much a
  minute from this line on, `⌊mg/dL + moving × minutes since + 0.5⌋`, else they stay; `rate` = the sensor's own rate
  on every reading, without it the readings have none; #204), `readings every <n>` (default 1 min), `sensor off|on`,
  `sensor ended` (the sensor reaches its end now; readings stop), `sensor started` (a new sensor starts now, 60 min
  warm-up; readings stay off until `sensor on`), `sensor warming` (the source says now that a sensor warms up, not until when,
  §1 "A warm-up without its end"; readings stay off until `sensor on`), `sensor scanned` (the wearer scans the sensor again, or another
  one, with the phone that reads it, and it pairs: the same source, started anew, §1; whether readings come is `sensor on|off`'s. A
  driver of an app that reads no sensor may leave these timelines out), `source started` (the reading source starts now: no data counts from
  it, §1), `clock back <length>` / `clock forward <length>` (the wearer's clock is changed: from then on it gets the
  scenario's time minus / plus the length and stamps readings and treatments with it, and it is ticked at once, as the
  system's clock-change notice
  does; expectations stay on the scenario's minutes, which are also the monotonic clock the driver passes),
  `zone <±HH:MM>` (the wearer's device is in that time zone from now on, from UTC; ticked at once, as at the system's notice),
  `carbs <g>`, `insulin <u>` (rapid, logged now), `pump <u> <source> [<field>=<value> …]` (an insulin record from a
  pump or a loop, in the source's own marks, `_` for a space: `pump 0.6 carelink activationType=AUTOCORRECTION`,
  `pump 0.3 nightscout isSMB=true`, `pump 0.075 hub`; the driver asks the automatic-dose guard, §2: a bolus she gave is
  `insulin <u>`, an automatic dose reaches no alert input), `delete carbs|insulin` (the newest one), `set <key>=<value> …`,
  `mute <kind> [<length>]` (the notification's Mute with `muteMin` or a picked / typed length, read by the shared
  duration parser: `10`, `2h`, `1 h 30`; on a muted side: Change), `relax <kind>` (Remind less), `unmute <kind>` (Unmute /
  Alert me anyway), `unrelax <kind>` (Remind as usual), `mute all <length>|never` (Mute all), `unmute all` (Turn alerts
  back on), `follower clock back|forward <length>` (`mirror`: the follower's own clock is changed; what comes from the wearer keeps
  the times her phone gave it), `follower offline` / `follower online` (`mirror`: nothing of the wearer's comes between the two: no alert, no
  reading, no treatment), `follower asleep` / `follower awake` (the same, and the device wakes for nothing; ticked once awake),
  `follower alerts off|on` (alerts turned off on that device only), `follower mute|relax|unmute|unrelax <kind> [<length>]` and `follower mute all …` / `follower unmute all`
  (the same on the mirroring follower, `mirror` only),
  `ack <kind>` (#39: the wearer taps, swipes or opens the alert of that kind: an answer on the wearer's phone),
  `restart` (the app process restarts: a new engine, seeded with the last reading, restores the old one's snapshot),
  `closed` (the wearer's app ends without a word and has no process until the next `restart`: it hears no reading, its timer isn't
  heard, and nothing of it reaches a follower).
- `shows` (a line of its own, like `settings`; #195): also compare the silent shows, `show <headline>` (and
  `follower show <headline>`), and the clears and resumes of what they showed. Without it a timeline is the ringing
  alerts and their clears only, as it always was (`notifications.txt` has the shows).
- `wrist` (a line of its own, like `settings`; #248): also compare what each phone's watches say (§1 "On the wrist"):
  `wrist <kind>[+<kind>…]` (in the kinds' order) or `wrist none` whenever it changes, `follower wrist …` for the
  follower's. Every phone starts locked; events `lock` / `unlock` (the wearer's phone), `swipe <kind>` (the person swipes
  or taps that alert away: it stays away until its next ring, a restart too), and `follower lock|unlock|swipe …`. A
  driver works it out from the alerts each device shows and its lock (a ring puts it up, on the wrist only with the
  phone locked; a silent show puts it up unless swiped, never on the wrist; an unlock takes every one off the wrist; a
  clear, a mute or a swipe takes it away; a restart changes nothing); the Android runtime answers with its own
  (`wristKinds`).
- `sound` (a line of its own, like `settings`; §2 "Alert sources"): also compare how each of the wearer's rings
  sounds on her own phone: `<headline> (alarm)` like an alarm, `<headline> (silent)` shown without sound, the bare
  headline at notification volume. The follower's rings stay bare.
- `ended` (a line of its own, like `settings`; §10): also compare *Sensor ended* on a follower's phone or any Mac, with or without
  `mirror`: `follower Sensor ended`, `follower clear sensor_ended`, `follower resume sensor_ended` (a `follower restart` shows it
  again without sound). `sensor ended|started` is what its source says of the sensor's end, `sensor said` that it
  says now that it has ended; events `follower swipe sensor_ended`,
  `follower restart` (its source starts again too) and `follower mute all …`; settings key `sensor.ended=on|off`.
- `at HH:MM` (a line of its own, like `settings`): the wearer's local time at minute 0 (the drivers run in UTC on the
  same day; without it minute 0 is 08:54), for the night window.
- `import <mg/dL> age <min>` (an event): Import history brings back a reading taken that long ago on the wearer's phone (§1
  "Imported readings"). The Android runtime gets it as the hub's newest reading; a follower gets it when the wearer's phone sends it.
  With `mirror own` (below) that follower's own no data runs too, and it gets the sensor and treatments the wearer's phone shares.
- `mirror` (a line of its own, like `settings`): also run a follower (a phone or the Mac) that mirrors the wearer:
  the wearer's second engine, which gets everything but the wearer's `mute` / `relax` / `mute all` (what it publishes,
  §2), feeds the platform's `AlertMirror`, which also gets every reading (its Mute / Remind less end by the margin). Its
  actions are expected as `follower <headline>` / `follower clear <kind>` / `follower back <side>`, compared
  apart from the wearer's (the order between the two within a minute is free); the follower's own `no_data` isn't run.
  `mirror own`: that follower runs its own rules instead (the wearer's settings), on the same readings.
- The readings' trend: the driver keeps every reading it delivered and gives the engine the newest with THE trend
  of contracts/trend (`TrendRate.annotate` over them, as the app does: its rate and `held`); `trend=quick|balanced|
  smooth|sensor` is the person's own choice with *Same as…* off, `trend=pump` is *Same as your pump* on (without either,
  nothing chosen: the pump's arrow with a pump, else Balanced), from the next reading on; `source=pump|sensor` says whether the readings come from a pump that sends its own arrow as their
  `rate` (MiniMed, #289; default `sensor`). A follower (`mirror`) gets the same readings.
- Settings keys: `trend=…`, `source=…`, `alerts=on|off`, `<kind>=on|off|<threshold>`, `<kind>.repeat=<min>`,
  `carbs.mute|insulin.mute|falling.mute|rising.mute=off|<min>`, `mute.min=<min>`, `relax.min=<min>`, `back.mgdl=<mg/dL>`,
  `back.min=<min>`, `persist.low=<min>`, `persist.high=<min>`, `persist.margin=<mg/dL>`, `night=on|off` (as Settings turns it on:
  the first time a copy of the day so far, §1 "The first night"),
  `night.from=HH:MM`, `night.to=HH:MM`, `night.<kind>=on|off|<threshold>`, `night.<kind>.repeat=<min>`,
  `escalate=off|<min>` (the wearer's), `follower.escalate=on|off` (the follower's opt-in), `<kind>.alarm=on|off`
  (like an alarm) and `night.<kind>.alarm=on|off` (the same in the night's hours, #385), `rings=<words joined by +>|none` (§2 "Alert sources": `rings=pump+sukrara`).
- Expectations: the fired headline (§1; a follower's escalated very low is `Very low glucose · no response`, #39; the timelines keep their own words,
  `Low glucose`, `No glucose data`, apart from the notification's copy),
  `clear <kind>`, `back <side>` (the side's Mute / Remind less ended: back by the margin), `follower answered <kind>`
  (the escalation answered on the wearer's phone: shown again plain, without sound), or `resume <kind>` (a `restart` shows that alert again without sound), in the order they happen; `nothing` (or none) = no
  action. **Strict**: every minute without a line must have no action, and every action must be listed.
- Driver (same on both platforms): time starts on a whole minute. At each instant, first the line's events in order
  (a treatment, a deletion or a `set` re-evaluates at once, like the apps do when the log or the settings change),
  then a reading if one is due (the first at the first `glucose`, then every `readings every` minutes while the sensor
  is on), otherwise the engine's timer if it is due, otherwise (`mirror`) the follower's own timer (its Mute or Mute
  all ending). The next instant is the earliest of the next line, the next reading and both devices' `nextCheckAt`.
  Actions are compared per minute.
- A follower's Mute all that ends at its time shows the wearer's newest alert at once if it lasts (§4), on its timer or on the
  first input at or after its end, whichever comes first (scenarios `devices.txt`, `missed.txt`).
- `follower restart` with `mirror` starts the follower again over what it saved, the wearer's alerts too: `follower resume <kind>` is
  one that is up again without sound (§4 "After a start of the app").
- **The unexplained-high checklist** (§9; scenarios `prompts.txt`): events `set day <n>` (she uses a pump whose set went
  in `n` days ago at this time; day 0 = the day it went in), `set changed` (a new set now), `set unknown` (a pump user
  whose set Sukrara doesn't know; without any `set day|changed|unknown` line she uses no pump), `swipe check` (she
  swipes it away); settings key `highcheck=on|off`. Expectations `Set check` (it asks; with `sound`, `Set check
  (silent)` when her Alert sources quiet highs), `clear set_check`, `resume set_check` (a `restart` shows it again
  without sound). The driver runs it after each instant's events and reading, with the wearer's Mute all.
- **Pump alarms for followers** (§8; scenarios `pump-followers.txt`): events `alarm <alarm> [started <min>]` (the
  wearer's pump raises an alarm, a contracts/pump `alarm` id, that began `<min>` minutes ago; default now) and `alarm
  <alarm> cleared`; `pump on` (the wearer's pump event reaches the follower now and every minute after, its `t` the
  minute it was sent; an `alarm` before any `pump` line turns it on too), `pump stops` (no more events: the follower
  keeps the last one, old 5 min after its `t`: the driver's source sends every 60 s, `PumpFresh.staleAfterS`), `pump
  late <min>` (the events flow, each arriving `<min>` minutes after its `t`, with the alarms the pump had by then),
  `pump none` (`{"v":5,"type":"pump"}`: the wearer has no pump
  any more); `follower restart` (the follower's process restarts: it resumes from what it saved), `follower swipe
  <pump kind>`, and `follower mute all …` / `follower unmute all` (also without `mirror`) reach the follower's pump
  alerts. Settings keys `<pump kind>=on|off` (`pump_insulin_low=on`); `alerts=off` turns them off too. Expectations:
  `follower <headline>` (a ring: `follower Insulin flow blocked`), `follower clear <pump kind>`, `follower resume <pump
  kind>` (a restart shows it again without sound) and, with `shows`, `follower show <headline>` (another cause of the
  kind, without sound). The wearer never shows one: any pump alert of the wearer's fails the strict comparison. The
  follower's pump alerts run in every scenario with an `alarm` or `pump` line, after the minute's other events.

## 8. Pump alarms for followers (docs/54 P2)

The wearer's pump already rings its alarms, and its app repeats them; the people who follow her hear nothing (docs/50
"The person's life": CareLink Connect logs out at night, Omnipod 5 has no follower). So a follower's device rings the
wearer's pump alarms that mean **insulin isn't going in**, and keeps the rest as choices that start off (docs/50 E7).
The wearer's own phone never rings them again (her pump and its app do).

| `k` | The pump's alarms ([model.json](../pump/model.json) `alarm`) | Default | Headline (en / es) |
|---|---|---|---|
| `pump_stopped` | `delivery_stopped`, `battery_empty`, `pod_expired`, `site_detached` | on | Insulin stopped / Insulina detenida |
| `pump_blocked` | `occlusion` | on | Insulin flow blocked / Flujo de insulina bloqueado |
| `pump_empty` | `insulin_empty` | on | No insulin left / Sin insulina |
| `pump_insulin_low` | `insulin_low` | off | Insulin low / Queda poca insulina |
| `pump_battery_low` | `battery_low` | off | Pump battery low / Batería de la bomba baja |
| `pump_automation` | `automation_exit` | off | Automation off / Modo automático desactivado |
| `pump_bg` | `bg_required` | off | Fingerstick needed / Hace falta una glucemia capilar |

- **Why these defaults.** E7 (docs/50 "Alerts and prompts"): only delivery stopped, flow blocked and no insulin sound
  for followers; device status and reminders stay off. The FDA's CGM rules treat a secondary display's alarms as a
  notice beside the device's own, never a replacement ([Federal Register 2021-07860](https://public-inspection.federalregister.gov/2021-07860.pdf),
  docs/53), so a follower is told what needs a person now and nothing that only adds noise (alarm fatigue: §1
  "Waiting before the first alert"). An empty battery, an expired pod and a set that came off stop insulin too, so they
  ring as *Insulin stopped* with their cause in the body (the chart's red alarm icon groups the same alarms, docs/50
  G5). Not followed: `pump_link_lost` and `sensor_signal` (the follower's own no data and the card's old pump data say
  it already) and `other` (it names nothing a follower can act on).
- **What it reads**: the wearer's newest pump event (PROTOCOL-v2 "Pump"): its alarms open now (`rows.alarm` and the
  status's `alarm` without `clr`), its `t` and the source's cadence (`src.every`, `src.delay`: old from
  `PumpFresh.staleAfterS`, the moment the card strikes the pump). The newest event is the whole truth of now: an alarm
  it doesn't list as open is over. Only a device that follows someone runs these (either *Settings from*: they are no
  glucose rules, so a follower with its own rules gets them too); the wearer's phone and every other source never do.
- **Ring**: a kind that is on, whose alarm is open in fresh pump data and isn't up yet, rings once, on this device's
  sound. No repeats: the pump repeats its own alarm, and the notice stays on screen until the alarm ends. An alarm
  that began long ago and is still open when the follower first hears of it (a reconnect, a new follower) rings: insulin
  still isn't going in.
- **A ring that the phone couldn't sound** (Android, #372) isn't that one ring yet: it is tried again every minute while the pump data is
  fresh, and for 15 min from its first ring also when the data turned old meanwhile (it was true when it rang, and a wearer out of reach
  is when a follower needs it), until it sounds, the alarm ends, or the person swipes it away or opens the app. After that old data holds
  it, also after a restart; fresh data that still has the alarm rings it as it arrives.
- **The same alarm never rings twice**: an alarm is its pump kind and start `t`; the same alarm in every event, after
  a restart or a reconnect stays as it is. A new alarm of the kind after the earlier ones ended (none of the alarms that
  rang is still open) rings again, also when the follower never saw the end. Another cause of a kind already up (an
  empty battery after delivery stopped) shows its words without sound.
- **Clear**: fresh pump data without an open alarm of the kind takes its notification away. So does turning the kind
  off, turning the alerts off, the wearer's pump going away (`{"v":5,"type":"pump"}`), and this device no longer
  following that person (*Stop following*, another person).
- **Old pump data never rings and never clears.** While the pump data is old (the card strikes it), nothing changes:
  an alarm first seen in old data doesn't ring (it rings once fresh data still has it), one that rang in fresh data is only tried
  again as above, and one that is up stays up
  as it was, without sound, however long the data stays old. The safe side: insulin may still not be going in, and a
  notice that went away would read as fixed. The card says the data's age, and the follower's own no data says when
  nothing arrives at all. Fresh data decides: the alarm still open, nothing new; ended, it goes.
- **Mute all** quiets them as every alert on that device (§2): nothing rings while it lasts; when it ends (at its time
  or *Unmute*), what is still up and hasn't rung rings at once. An alarm that started and ended inside it never rings.
  A side's Mute, *Remind less*, the night rules and the escalation are glucose rules: they don't apply.
- **Seen**: a swipe or a click takes it away until the alarm's next ring (a new alarm, or Mute all ending). A restart
  shows what is still up again without sound, unless it was swiped away.
- **Settings**: `pump` (§3), on each device, never mirrored (docs/50 Settings, "Following"): Android Settings ›
  Alerts › *Their pump*, the Mac Settings › Alerts › *Their Pump*, one switch per kind, shown while following someone. A
  kind turned on while its alarm is up rings at once (a settings change counts at once, §1); turned off, it goes.
- **Where it shows**: Android a notification of its own per kind on the channel *Pump alarms* (`alert.pump`: heads-up,
  notification volume, the sound pack's no-data sound and vibration; Do Not Disturb as the person set it), never
  through the glucose notification (it is about the pump, not the glucose value); the Mac a notification per kind
  (`.active`, the pack's no-data sound). Both show when the alarm began; the tap opens the app, whose card shows the
  pump's state. No actions: nothing on this device answers a pump alarm (the wearer acts on the pump).
- **Copy**: `copy.json` `pump_headline` (the table) and `pump_body` (what the wearer does on the pump, per alarm),
  en + es; checked by Android `AlertCopyTest` and the Mac `AlertCopyTests`.
- **One place each**: Android `:core:alerts` `PumpAlerts` (the rules, run by the alert runtime and the scenario
  driver), Mac `SukraraAlerts` `PumpAlerts`. The wearer's phone shares its alarms in the pump event and never runs it.

## 9. The unexplained-high checklist (docs/54 L3, docs/50 "Alerts and prompts")

A failed infusion set (the cannula kinked or out, a leak, air, a blocked line, a tired site) stops insulin while the
pump still says it delivers it: a 780G alarms only on a full blockage, and with no long-acting insulin ketones follow
in 2–4 h (docs/50 "The person's life"). What pump makers and clinics teach for it is one rule: **a high that hasn't come
down 1–2 h after a correction, with no clear reason, means check the set and ketones** ([Tandem](https://www.tandemdiabetes.com/docs/default-source/training/ml-1005717_b-collateral-diabetes-resource-sheet-hyperglycemia9123879775426a79a519ff1000a9fd39.pdf),
[UW Medicine](https://healthonline.washington.edu/sites/default/files/record_pdfs/Insulin-Pumps-Diabetic-Ketoacidosis-(DKA).pdf),
[Mercy](https://www.mercy.net/content/dam/mercy/en/pdf/insulin-pump-trouble-shooting-guide.pdf): "unexplained 250 mg/dL
or higher"; ISPAD sick-day rules check ketones from 14 mmol/L). Detectors that watch glucose and insulin catch 73–88 %
of set failures at about 0.25 false alarms a day ([PMC6154252](https://pmc.ncbi.nlm.nih.gov/articles/PMC6154252),
[PMC5298734](https://www.ncbi.nlm.nih.gov/pmc/articles/PMC5298734/)). Sukrara asks the simple, teachable version, so
she knows why it asked.

- **When it asks** (all of them, at a reading): she uses a pump (one chosen, `source.pump`, or linked); it is **her own
  glucose** (Android: the wearer's own phone; the Mac: on its own rules, never while it follows someone else, §2 "Alert
  sources": a parent would be asked about "your bolus, your set"; Settings › Alerts shows its switch only then); the alerts and the checklist are on; the newest reading is fresh
  (§1) and **at or above 250 mg/dL** (or a HI); her **newest bolus** was **90 min to 4 h ago** (a bolus she gave: a rapid
  treatment, never an automatic dose, §2 "Automatic doses"; rapid insulin starts lowering within 1–2 h and is spent by
  4 h); the readings **aren't coming down**: the newest isn't at least 10 mg/dL below the reading nearest 15 min before
  it (one taken 10–20 min before; none = a gap, it can't tell and waits); the **set is on day 2 or later** (day 0 = the
  day it went in, a day starting at THE night's end, contracts/pump "Set days"), or Sukrara doesn't know the set (it
  can't be ruled out); and Mute all isn't on (it asks when Mute all ends, if all still holds).
- **Once per high**: it asks again only after a fresh reading under the high alert's threshold (180 by default, or 250
  if that is higher) ended the high. A second bolus in the same high doesn't ask again.
- **What it says**: *Still high after your bolus* · *Check your site and tubing (or pod), and test for ketones.* Its
  lines: the site (wet, sore, red, the cannula out?), the tubing (air, a kink, a leak?), ketones (test them; follow your
  care team's plan). **Never a dose**, never "take insulin": the person's own plan says what to inject and how
  (stacking rapid doses is dangerous, §1 "Headline").
- **How it sounds**: a notification, never an alarm: notification volume on her own device's pump-care channel (Android
  `pump.care`, the Mac `.active`), shown without sound when her *Alert sources* quiet highs (§2: the pump rings), never
  on the wrist. Not sent to followers (it is about her set; her followers get her highs as ever).
- **Its ways out**: *Set changed* (logs a new set now: the checklist goes), *Turn off* (`highCheck` off; on again in
  Settings › Alerts › *High that won't come down*), a swipe / dismissal (away for the rest of the high, a restart too), the high
  ending, a set change logged anywhere, the alerts turned off, no longer a pump user. A restart shows it again without
  sound while it is up.
- **One place each**: Android `:core:alerts` `HighCheck` (run by the alert runtime on the wearer's own phone and by the
  scenario driver), Mac `SukraraAlerts` `HighCheck`. Timelines: `scenarios/prompts.txt`.

## 10. *Sensor ended* for who doesn't read the sensor (#343)

No data is quiet from a sensor's end on (§1 "Past the sensor's end"), so something else has to say that the readings stopped. The
Android phone that reads your own glucose has its sensor notices for that. This section is every other device: a phone that
follows someone or reads someone else's glucose, and every Mac, also one used alone (the owner's decision of 23 December 2026).
Scenarios `sensor-ended.txt`.

- **When**: the sensor has ended (contracts/sensor/life.json `phases`: at its end or after it, or when the source or the wearer's
  phone says so, also before the planned end) **and its newest reading is over 15 min old, whoever says so**: Sukrara 0.26.0 on the
  wearer's phone says *ended* at the planned end, the sensor still sending. After a start of the app or the source the readings
  get those 15 min to come first.
- **Once per stop.** It rings one time and never repeats: whoever follows can't start the new sensor, and the wearer's own
  phone repeats it there. A sensor past its end with a poor signal, or a site whose start nobody updated, stops many times:
  - **readings back for less than 15 min**, from the first one back since the last ring to the newest, gaps or not: the notice comes
    back **without sound**, also after a restart;
  - **for 15 min or more**: that stop is told too, it rings again. Readings that came while this device was closed or cut off
    count from the ring;
  - **missed ones that arrive when they are old already** (a Bluetooth backlog, oldest hour first; a slow upload) aren't *back*, but more may
    be right behind them: while the notice is up, each newer one gives the readings their 15 min again before it rings;
  - **after an hour** the end is disproved (§1): no data's own rules count from there, so the rings have a limit. A new sensor that
    nobody logged, with a reading every 18 min for 12 h: three rings, then no data 20 min after the last reading.
- **A ring that the phone couldn't sound** (Android, #372) is tried again every minute for 15 min from it, the age at which a reading ends
  its alert (§1), until it sounds, the notice goes, or the person swipes it away or opens the app. Then the notice stays without sound.
- **Whose end.** The sensor is known by its id or, without one, its end. Another sensor, seen running, starts anew. A device that has
  read nothing of that sensor says it at most 12 h after it ended, so who follows since today hears nothing of last week's. One
  that has read it says it whenever it learns of the end: a Mac can sleep through it for days, a phone can be off or have ended the
  app, and no data is quiet by then. Android counts a reading that came while it was new (saved with the alerts' state). A source that
  says *ended* without a date means the last sensor known, also after it said that there is none and after a restart: a disproved
  end stays so.
- **A ring taken back at once doesn't count.** A reading within 10 s of the ring came with the same answer of the source: nothing had
  stopped, so the next stop rings. Only once per sensor. The apps hear an answer's readings before its word on the sensor's end, so
  it shouldn't happen.
- **Who says so.** The end known may be an old sensor's: a new one was put on while this device was cut off, or nobody typed its
  start in on the site. *Sensor ended* is said only while **the source itself** stands behind it: it answered after the
  readings had stopped and knows no other sensor, or the followed phone says *ended* or *no sensor*. A disproved end (§1) says nothing
  on any device: no data rings. When the source doesn't:
  - *A Mac* says nothing here: its no data rings (§1 "A source that must be asked"). One of the two always tells.
  - *Android*, whose no data is quiet from the end known on, rings all the same, with words that claim nothing: `copy.json`
    `sensor_ended_unsure`. Once the source says it, the words change without a sound. The glucose notification beside it follows
    the same decision (#369): *No readings since 14:05* there, never *Sensor ended*, also with this notice off.
  - *A start that someone typed in* (a Nightscout site's, one set by hand) always has those words, on both.
- **Clear**: a reading of the last 15 min, whatever the source says of its sensor then (it still sends), another sensor, another person's
  readings or none, the switch or the alerts turned off. A source that says nothing of its sensor for a while changes nothing.
- **Mute all** holds it: it rings at its end if the sensor is still over. A side's Mute, *Remind less* and the glucose alerts' night rules
  don't apply.
- **No data off only at night, or only by day, holds it too** (#362), but it shows meanwhile, without sound: it rings when the night ends
  (or begins) if the sensor is still over, as no data would then. After a start the readings get their 15 min first.
- **Seen**: a swipe or a click takes it away until the readings come back and stop again; one that was only shown doesn't ring any more.
  A restart shows it again without sound unless it was seen.
- **Setting**: `sensorEnded` (§3), each device's own: Settings › Alerts, under *No data*. Turning it off asks first, because
  nothing else tells that readings stopped past the end. The phone that reads your own glucose
  doesn't show it: Settings › Sensor end is there.
- **How it sounds**: as **no data** does on this device at that moment (its night rule too), because it takes no data's place and a
  parent asleep has to know that the alerts have stopped: its sound, its vibration, *like an alarm* and the Do Not Disturb or Focus
  choice. With no data off by day and at night it shows without sound. It doesn't repeat every hour.
- **Where it shows**: a notification of its own, with the followed person's name and without *Replace sensor*, until it is dismissed
  or a reading comes, also beside Android's glucose notification. Android on no data's channel (like an alarm: full screen), on
  *Sensor* with no data off; the Mac `.timeSensitive` like an alarm where the person lets Sukrara through a Focus, else
  `.active`, `.passive` without sound. The tap or click opens the app or the panel.
- **Copy**: `copy.json` `sensor_ended`, `sensor_ended_body`; `sensor_ended_unsure`, `sensor_ended_unsure_body`.
- **One place each**: Android `:core:alerts` `SensorEndedNotice`, Mac `SukraraAlerts` `SensorEndedNotice`.
