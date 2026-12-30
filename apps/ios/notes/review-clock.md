# Verdict: YES AFTER NAMED CURES (1 and 2 before any release, 3 to 5 with them; Mac and iPhone not before 1)

Commit c946f4598 (`clock-behind`, #396), 26 December 2026. Read as the clock's own change: `git diff 35f3b8924 c946f4598` (91 files).
The merge base with origin/next is 9534b00ee, so **merging this branch also brings all of ios-wave, 324 commits in all**: this review covers the clock only.
Everything here comes from reading the code. Nothing was built or run. "Sure" = the code path was followed to its end; "suspected" = one step is assumed.

The author's claim, "with a right clock no alert behaves differently", is **not true** (finding 2, and 3 and 4 on Mac and iPhone).
The claim "with the clock behind, a low rings" is **not true on a Mac or iPhone that has just begun to follow somebody** (finding 1).

## Findings

### 1. HIGH. Mac and iPhone: following somebody new isn't cured until Sukrara is started again
- How often: every follow begun with *Follow*, until the next start of the app. A Mac can run for weeks. It hurts only if the clock is or gets behind by over 5 min. **Sure.**
- Where: `apps/macos/Sources/SukraraShare/Follower/FollowerRuntime.swift:555` (`session = joined`). Only line 266, a session read from the Keychain, sets `session?.clock = clock`.
  `FollowerSession.join` (`FollowerSession.swift:127`) makes one without it, so `heard(_:)` returns nil and says nothing to the clock.
- What happens: the old fault is all there. New readings are refused as `reading-in-future`, a low doesn't ring, the last value looks new, nothing says that the clock is behind.
- Why no test saw it: `FollowingClockTests` (Mac and iPhone) put the follower into the Keychain first and start the app with it. Nobody joins. Android's test does join, and Android is right (`streamOf`).
- Smallest cure: `session?.clock = clock` after line 555. Better: make `clock` an argument without a default of `FollowerSession.init` and `join`, so it can't be forgotten.
- Test: `begin` / *Follow* with an invite in the same run, the clock set back 30 min, then a 62: it must ring.

### 2. HIGH, rare. A follower with a RIGHT clock, whose wearer's phone was ahead and is put right: new lows don't reach the rules
- How often: the wearer's phone is more than 5 min ahead and is then corrected. The default relays that run strfry refuse messages over 15 min ahead (PROTOCOL-v2, "Relay rules"),
  so usually 5 to 15 min; as much as the clock was ahead over Bluetooth or another relay. All three platforms. **Sure** by code.
- Where: `HeardClock.heard(live)` ignores the server's word (`HeardClock.kt`, `val server = if (live) null …`; the same in Swift), so the follower's time moves ahead with the wearer's and those readings are stored with their later times.
  After two right messages the time goes back, but the stored readings stay the newest by date:
  - Mac: `AppModel.apply(readings:)` gives the rules `readings.last`, with no filter.
  - iPhone: `LiveLogic`, where new readings are added: the rules are told only if `readings.newest` changed. `Readings.put` filters nothing for a followed person.
  - Android: `GlucoseHubImpl.applyWindow` leaves out only what is over 5 min after now, so one up to 5 min "in the future" is the newest.
- What happens: until the time gets to the last of those readings, the card shows an old value as one of now, and a new low is stored but never judged by this device's own rules.
  With *Settings from the wearer* (the default) the wearer's own low alert still arrives; I didn't follow whether the old value then ends it early.
- Before this change: such readings were refused and *No data* rang. That was loud and safe. **So this is worse than today.**
- Smallest cure: when the time goes back by the second right message, leave out for good the followed readings dated after the new now (what `EarlierClock` does for a device's own sensor), on all three.
  On Android alone it is enough to let `served` count for live messages too: a server that says this clock is right, then nothing moves, as today. A Mac or iPhone that follows has no server's time.
- Test: `FollowingClockTest(s)` with the wearer's clock 12 min ahead for 10 readings, then right, then a 62: it must be the value shown and ring in its minute. The case "The wearer's clock ahead, then right" in clock.json tests only the time, not the readings.

### 3. MEDIUM, rare. Mac and iPhone, RIGHT clock: one later-dated message moves the time ahead again
- Where: `FollowerSession.heard` lets every kind of message speak, not only live ones. The wearer's phone dates a replaced message `last + 1` (`Publishing.kt:197`, `PublishStatus.kt:177`, `SyncTreatments.kt:114`),
  so after its clock was ahead and is right again, the hour's readings, status and entries go on being dated ahead. Relays keep them, so a new connection hears them again. Android is safe: its relay connections bring a server's time, which counts for these.
- What happens: the time jumps ahead by the old error and comes back after two readings, again and again until the time gets there. Each jump ends a Mute early, and *No Readings* can ring falsely if the jump is over its 20 min. **Sure** that the time jumps; the false ring is suspected.
- Smallest cure: without a server's time, only a live message may move the time ahead.
- Test: a clock.json case: right clock, `heard: 10` with no `served`: now stays.

### 4. MEDIUM, rare. Mac and iPhone reading Juggluco over the network, RIGHT clock: one entry with a wrong date moves the time
- Where: `JugglucoLanSource.swift`, `heard(try JugglucoApi.entries(body, now: .distantFuture).last)`. It takes the newest entry up to a year ahead, and a Juggluco on the network brings no server's time to check it by.
- What happens: an entry left from when that phone's clock was ahead makes it hours later here at each connection, until two live readings came: Mutes end, *No Readings* can ring falsely, and the wrong entry, refused until now, is stored and stays the newest (as finding 2).
  **Sure** by code; that Juggluco keeps such an entry is suspected.
- Smallest cure: only a live value of Juggluco speaks of the time, never its list; or take the `Date` of Juggluco's answer if it sends one.
- Test: right clock, a list with one entry 2 h ahead, then a live 62: time unchanged, 62 is the newest.

### 5. MEDIUM. Mac with its clock behind: a dose logged as *Now* counts as older than it is
- Where: `TreatmentsWindow.swift:91` (`now: () -> Date = Date.init`; `WindowCoordinator` gives it no other), `WindowCoordinator.swift:335, 463`, `PumpPage.swift:101`. The rules' now is the corrected one.
- What happens: 40 min behind, insulin logged now is 40 min old for the rules (`KnownDose` takes it by its date). The quiet after insulin (60 min) ends after 20, and the high alert and *Take insulin* come back too soon: a push towards a second dose.
  Behind by over an hour, the dose quiets nothing. Until now both sides used the same wrong clock, so this mismatch is new. The hand-over lists "gets the device's time" as a limit, not what it does. **Sure.**
- Android uses the corrected clock. iPhone's *Now* does too as far as I followed it; its *Custom* time (`TreatmentEditor.swift`, `Date.now`) doesn't.
- Smallest cure: `HeardClock.shared.now` in those places. Test: Mac, 40 min behind, a high up, insulin *Now*: quiet for the whole 60 min.

### 6. LOW to MEDIUM. iPhone: the rule for a start with the clock behind is missing
- `clock.stored` is called by Android (`GlucoseHubImpl.applyWindow`) and the Mac (`AppModel.apply`), **never by the iPhone**, which only passes it on in `PhoneClock.swift`. SPEC §1 says "never a value of now". **Sure.**
- What happens: opened with the clock 30 min behind and the source silent or no internet, the last value looks new for up to 30 min. As today, not worse.
- Cure: `clock.stored(newest)` in `LiveLogic.open` before `now` is read, when the source isn't its own sensor. Test: the Android one of `GlucoseHubTest`, on the iPhone.

### 7. LOW to MEDIUM. All: started behind, and the last reading is about as old as the clock is behind
- `HeardClock.heard`: with server = 12:30, this clock = 12:00 and the newest reading from 12:00, `near(at, here)` says "this clock is right". A half-hour-old value is shown as one of now, and nobody is told, though the server said 12:30.
  A reading older than that gets an age too low by 30 min. **Sure**; needs a start (or a new source) during a gap. As today, not worse.
- Cure: for LibreLinkUp, Dexcom Share and CareLink, whose servers' time can be trusted, let the server's time alone count when it is over 5 min ahead. A person's own Nightscout server may be fast, so not there.
- Test: clock.json: `clock -30, served 0, heard -30` → now 0, behind 30.

### 8. LOW. Android: two places still go by the phone's own clock
- `TreatmentTileService.kt:71` (the Quick Settings tile) and `SystemUiHook.kt:942` (the value in the status bar, with root). With the clock behind, an old value isn't struck through there for as long. As today; but "readings keep their real age" isn't true there. Cure: hand them the time put right.

### 9. LOW. Words
- A Mac or iPhone that follows somebody whose phone is ahead says "This Mac's clock is behind" and sends the person to change a clock that is right (a limit the author names).
- PROTOCOL-v2 still says that a reading over 300 s ahead is refused. It must say that now is the time put right.

## Do the tests turn red without the cure?
- Yes, by reading: `clock.json` on both, both `GlucoseHubTest` cases, `AcceptanceRulesTest`, Android's `FollowingClockTest`, the Mac's `aLowRingsWithTheClockSetBack`. For Android's following the author has a red run; for the Mac's and iPhone's following there is none since.
- **iPhone, `noDataComesInTimeWithTheClockSetBack` proves less than the hand-over says.** It lets somebody else's word count while the sensor is its own. In the app, an own sensor switches that off (`SourceDesk.current` → `stamps(own: true)`), and *No Readings* is given to iOS ahead only for an own sensor (SPEC §1). So this pair never happens, and the *No Readings* alarm isn't proven for a real iPhone.
- Android's `FollowingClockTest` uses a made-up hub: the follower and the real hub together aren't tested.
- The Mac's CareLink cases were never compiled.
- **Windows' `MiniMedTest.theClockBehind`, the author's open question:** its made-up clock is a plain `Clock` (`MiniMedTest.kt:53`), not a `HeardClock`, so it tests the old way. It says nothing about the cure.

## Checked and found right
- `HeardClock` in Kotlin and Swift decide alike, line by line, with the same limits.
- A right clock with an account or a site: the server's `Date` says so at every answer, so nothing moves, also with an entry dated tomorrow and with small differences between clocks. Under a minute nothing changes; it doesn't flip back and forth at the limit.
- Summer time and time zones: only moments are compared.
- The steady clocks go on in sleep on Android (`elapsedRealtime`) and Apple (`CLOCK_MONOTONIC`). Android's alert wake-ups are set on it.
- Set back while running, then right again: the rules see no jump. A device's own sensor: nobody else's word counts, as before.
- A clock ahead: no change found, neither better nor worse.
- No alert timeline's expectation changed (`contracts/alerts/scenarios` untouched). No setting, no alert and no new repeat was added. What rings more are readings that were refused before, and the false rings of 3 and 4.
- One older test did change its expectation: Siri's reads the value, then says that the clock is behind. Right with this rule; the owner should know.

## What Windows must do the same
It runs Android's logic, so findings 2 and 7 come with it. The window must add `ClockPut` to its now everywhere, also where a dose is stamped (finding 5), and its CareLink test must use a `HeardClock`.

## Not looked at
Garmin and watches, the pump's data and history imports, uploads with the clock behind, the widgets' drawing, Windows' C# beyond the diff, MiniMed Mobile's notification beside CareLink in depth, a restart of the phone before its first unlock, and everything of ios-wave.
