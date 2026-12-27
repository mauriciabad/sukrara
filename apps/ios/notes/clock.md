# CLOCK-4 (26 Dec, 4:20 PM), handed over. Branch `clock-behind`, **3be293f68**, pushed (ios-next 1f9f1e60f with the seats is in it)
**Not on ios-next, not on next.** It comes in the version after the next one (coordinator). Nothing of mine waits in either line; the worktree is clean, no build output.

**`TakenAhead` now:** a reading dated over 5 min after this device's own clock, taken in only because the wearer's phone said it is that late, is left out
of view (never deleted) once that clock proves right, and is back at once if it didn't.
Why narrower: CLOCK-3's form deleted up to 1,500 right readings from the store after ONE message 3 min late with this clock 3 min behind.
- With a right clock no right reading is dated that far ahead, so none can be left out: argued, and 4,000 made-up days in both languages.
- History, imports, an own sensor are never noted; another person or source starts empty. Judged by the clock that never jumps, so a clock put right by hand changes nothing.
- "Right again at once" only if their clock was over 5 min ahead; else the second reading in a row, as before.

## State
| | Green | Seen red |
|---|---|---|
| Android | 27a3997d4: near suites, every timeline (core:alerts), app compiles (kt-5b, kt-6). 2aacf712d changed one collection so that it compiles for Apple: core:model, ClockedReadings again, Apple's Kotlin (kt-7, kt-apple) | kt-red: server's rule, stored messages, what was dated ahead. kt-late-red: CLOCK-3's form |
| iPhone | **258249c38, joined with the seats** (GitHub, ios-7): 177 tests: PhoneCenter, LockedPhone, Seats, HangingIOS, FollowingClock, Siri, SourceDesk, HistoryOlder, every timeline | ios-red-2: the low never rings without `TakenAhead`; *No data* 30 and 70 min late without `put`; the start with the clock behind |
| Mac | bf51dd565 (GitHub, mac-8): every timeline, NoDataAlarm with CareLink, FollowerRuntime, AcceptanceRules, sockets, HeardClock | mac-late-red-2: CLOCK-3's form |

**Not proven**
1. Mac: 4 tests were red on bf51dd565, in FollowingClock (2) and JugglucoLan (2). I hold them for faults of the tests: a made-up clock without the one that never
   jumps (so nothing is left out), a comparison of 1800.0, a wait of 3 s, and *why* there is no data (the iPhone's twin had that too). Corrected in
   3be293f68, **never compiled or run**; for `ahead 40, no relay` the cause is a guess, the log didn't say what differed.
2. Mac, seen red: `theSameHourForSomebodyJustFollowed`, Juggluco's three, the wearer ahead, `aDoseLoggedNow…`: **not yet**. Branch `clock-red-mac` (b054822cb) is ready.
3. `timelineWithARestartAfterEveryMoment` was skipped, as always. No whole suite on any platform. Windows: nothing compiled or run. Never run in the app itself.
4. iPhone's *Custom* time, set change, Siri's question and *Mute until* with the clock behind (finding 5): compile only, no test.

**No expectation of an alert timeline changed.** clock.json, the two cases that changed against c946f4598:
1. *The wearer's clock ahead, and a server says that this one is right*: said now = theirs (30, 34, 39 min); says this clock's (0, 4, 9). From finding 2: with a right
   clock nothing moves, as before #396.
2. *The wearer's clock ahead, then right*: said two readings until it is right here; says one. Also finding 2 ("worse than today": before #396 the first right one
   counted). The review doesn't ask for it by name. The old case stays, with this clock 10 min behind.
New: 3 min behind and a word 3 min late: nothing moves.

## Left, in this order
1. `clock-logs/ask.sh mac-9.txt clock-behind 'mac:FollowingClock|JugglucoLan'`; correct what is still red.
2. `clock-logs/ask.sh mac-red-3.txt clock-red-mac 'mac:HeardClock|FollowingClock|JugglucoLan'`, then delete that branch. (`red.py mac` makes a new one.)
3. The second reader.
4. Merge ios-next. **say-2 (308aa7b70) gives two conflicts:**
   - `SpokenGlucose.swift`: take say-2's line with `words: words`, and the clock's comment ("the value is right all the same"), not say-2's "no value then".
     Look that no code of say-2 drops the value when the clock is behind: `withTheClockBehind…` in Siri's tests must say the value, then the clock.
   - `docs/FEATURES.md`: the clock's sentence ("behind it says the value, and then that"), then say-2's about the name and the numbers.
5. Near tests and timelines on that commit, then onto ios-next. The branch also holds Android's and Windows' part: a merge brings all of it. Only
   `apps/ios apps/macos contracts docs changes` as a commit of its own works too and merges cleanly later. Never a merge with the rest thrown away.
6. Windows' part (below), the issue text (below), the whole suites once.

## The second reader reads
`TakenAhead` and `HeardClock.set` / `heard`, both languages · Android `EarlierClock.theirs`, `loaded` · `FollowerRuntime.receive`, `shown`, `load` ·
`LiveLogic.leaveOutWrong`, `open`; `Readings.leaveOut`, `add` · `JugglucoLanSource.heard`, `merge` · PhoneCenter's diff to ios-next (20 lines, as reviewed at c946f4598).
Asks: no server's time and this clock over 5 min behind: a message exactly as late hides readings until the next one. Bearable? Up to 5 min ahead their last times
hold until they come, as ever: right? After a restart Mac and iPhone note anew only what is still over 5 min ahead (Android keeps its list).

---
# OLD, for Windows and the issue text: CLOCK-3 (26 Dec, 1:20 PM): findings 1 to 6 are written, NOT finished. Branch `clock-behind`, 54e346895, pushed. **Nothing of it on ios-next yet.**
ios-next 258ed033f is in it (362b24724). Conflicts in PhoneCenter solved: SEATS's alarms by id, and `put` / `byIOS` / `isMoved` for iOS's own clock. SEATS changes that file again: merge ios-next once more before landing.

## State
| Finding | Cure | State |
|---|---|---|
| 1 just followed | `clock` is an argument without default of `FollowerSession.init` and `join` | written, Swift **never compiled**; test `theSameHourForSomebodyJustFollowed` (Mac), not run, not seen red |
| 2 wearer ahead, then right | (a) a server that says this clock is right: nothing moves, also against a live message; Mac and iPhone now get that time from the relay's answer (`RelayWebSocket.served`, `RelayInbound.served`; seen on the real nos.lol by a small program, its `Date` is there). (b) no server's time (Bluetooth alone): believed as before, and `TakenAhead` takes out again what only that let in: Swift stores `remove(_:)`, Android `EarlierReadings.theirs`. (c) their first right reading counts at once if it says what this clock says | Android: compiles; `HeardClockTest`, `ClockedReadingsTest`, `FollowingClockTest.the same hour…` had no failure in a run before the commit (its log is overwritten, **run again**). `the wearer's phone ahead for a while…` failed on its first case, 3 min with a relay: that is as today (under 5 min is taken as right), so the case was taken out; the others weren't reached. `ClockSetBackTest.a low rings in its minute after…` (real hub, store, rules) had a type error, cured, not compiled since. Swift: never compiled |
| 3 stored message | without a server's time only a live message tells the time | Kotlin run once as above (clock.json has the case); Swift never compiled |
| 4 Juggluco's list | only a live value tells the time; if it moves the time, the list is read again | written, never compiled; three tests in JugglucoLanTests |
| 5 dose *Now* | `HeardClock.rightNow` in the Mac's treatment, pump and set windows; iPhone: *Custom*, the set's time, Siri's question, *Mute until* | written, never compiled; test `aDoseLoggedNowIsOfTheTimePutRight` |
| 6 iPhone's start | `clock.stored` in `LiveLogic.open`, not for its own sensor | written, never compiled; test in FollowingClockTests (iPhone) |
| *No Readings* alarm | `noDataComesInTimeWithTheClockSetBack(own:)`, own sensor and not; 0, 30, 90 min | written, never compiled |
| Mac's CareLink cases | unchanged | in the run below |

**Expectations changed, none of an alert timeline:** clock.json: "wearer 30 min ahead with a server" (now nothing moves, as before #396) and "ahead, then right" (one reading instead of two). `GlucoseHubTest`'s site now also says its server's time, as the app's HTTP client does.

## Which run answers where
- GitHub's Mac, asked 1:20 PM: `packages/clock-logs/mac-3a-54e346895.txt` (HeardClock, FollowingClock, NoDataAlarm with CareLink, Juggluco, sockets, FollowerRuntime, Timeline). If the file is empty after an hour, ask again.
- One question per branch: a newer `quick.sh clock-behind …` replaces the open one. So the iPhone's only after it.

## Left, in this order
1. Read that answer; cure what doesn't compile (expect some: `swift format` ran, the compiler didn't).
2. `quick.sh clock-behind 'FollowingClock|PhoneCenter|LockedPhone|HangingIOS|Seats|Siri|SourceDesk|Timeline|HistoryOlder'` for the iPhone.
3. Android once HOLD is gone: `clock-logs/kt3.sh <log> spotlessApply :core:model:test :core:data:testDebugUnitTest --tests '*ClockedReadings*' :monitor:testDebugUnitTest --tests '*ClockSetBack*' --tests '*GlucoseHubTest*' :share:testDebugUnitTest --tests '*FollowingClock*'`, then `clock-logs/kt.sh <log>` (every timeline, the near suites) and `:app:compilePlayDebugKotlin`. EarlierReadings has a new field: check that nothing else lists its fields.
4. See each test red once: 1 `clock: nil` in `begin`; 2 `TakenAhead.wrong` returns nil, and the server's rule off; 3 the line `guard live || said != nil` off; 4 `live: false` for the list put back; 5 `Date.init`; 6 the line in `open` off; the alarm: `put` 0 in PhoneCenter and the machine's shift off.
5. Then every timeline unchanged on all three, the author's tests, `features.json` / change file (changes/clock-behind.md covers it), merge ios-next, `land/run.sh`, land on ios-next.
6. Clean up: the worktree has no build folder of mine but Gradle's.

## A second look reads only
`HeardClock.heard` / `served` / `set` and `TakenAhead` (both languages) · `FollowerRuntime.receive` · `EarlierClock.theirs` and `LeftOut.has` · `FollowerEngine.receive`'s first lines · `JugglucoLanSource.heard` and `isLater` · `LiveLogic.forgetWrong`, `open`, `take` · `RelayWebSocket.init`, `served` · PhoneCenter's `isMoved`.
Questions: can `TakenAhead` ever take a right reading out (this clock behind, then put right by hand)? With no server's time and this clock behind, a late live message exactly as old as the clock is behind passes for *right*: accepted, rare, the next one mends it.

## Windows must do (its session, not me)
1. Finding 2 comes with Android's logic: compile it, and run `FollowingClockTest`'s and `ClockSetBackTest`'s twins if it has any. Its `TheirReadings by to` hands `clockChanged` on already; check that `data.hubReadings()` is a `ClockedReadings`.
2. **Doses:** wherever the window dates an entry by itself (*Now*, *15 min ago*, *Pick a time*'s latest, a set change, the quiet line's now), now = the PC's time + `ClockPut` (seconds, `Why.clockPut`; absent = 0), and the same for *Mute until* and every "… ago". Else insulin logged now is as much older for the rules as the PC is behind: its quiet ends too soon and *Take insulin* comes back. Test: ClockPut 2400, insulin *Now* → its `t` is PC + 2400 s.
3. `MiniMedTest.theClockBehind`: its made-up clock is a plain `Clock` (MiniMedTest.kt:53), so it tests the old way. Wrap it: `HeardClock(clock) { ms }`, have the fake CareLink say its server's `Date` (`clock.served`), set the PC back an hour: the readings are taken in, a low rings, `clockBehind` says 60, `clockPut` 3600. Until it is green FEATURES.md goes on saying *on Windows not proven yet*.

## Issue text (not published): what is left of the clock behind
> 🤖 **A clock that is behind: what #396 leaves.** 1. Started with the clock behind, and the last reading about as old as it is behind: that value counts as one of now, though LibreLinkUp's, Dexcom Share's or CareLink's server said the time (clock.json: `clock -30, served 0, heard -30` should give now 0; not for somebody's own Nightscout, whose clock may be fast). 2. Android's Quick Settings tile (TreatmentTileService) and the value in the status bar with root (SystemUiHook) go by the phone's own clock, so an old value isn't struck through for as long. 3. Bluetooth alone, the wearer's clock ahead: this device says that *its* clock is behind. 4. A wearer's phone up to 5 minutes ahead that is put right: its last readings stay the newest until their time comes, as ever, so a low can be up to 5 minutes late. None of them is worse than before #396.


# The clock behind (#396): branch `clock-behind`, c946f4598, pushed, ios-wave 35f3b8924 in it. Not reviewed, no full check yet.

**Rule:** it can't be earlier than a reading was when it came, plus the time passed since on the clock that never jumps.
`HeardClock` (Kotlin core/model, Swift SukraraCore) wraps the device's clock. Cases: `contracts/sources/clock.json`. Text: SPEC §1 "The clock behind".
Logs: `packages/clock-logs/` (the first agent's note: `clock-1.md`; to run again: `kt.sh <log>`, `win.sh <log>`, `quick.sh clock-behind [mac:]<filter>`).

## What CLOCK-2 found and changed
1. **The Mac's and the iPhone's accounts were cured in the tests only**: `….files()` made them with the plain clock. `clock` has no default there any more.
2. `AppModel.apply`'s filter dropped a new very high: taken out (the Mac's first red one). On Android the hub still leaves out *stored* ones dated after now.
3. Dexcom Share spoke of the time before its account was the source: nobody listened. That was the old value and the second notification (*No data* beside the low).
4. Android's LibreLinkUp, Dexcom Share, CareLink dropped new readings before the hub heard them, with the clock behind from the start.
5. `stamps(own:)`: while a device's own sensor (or an app on the phone) is read, nobody else's word on the time counts.
6. One entry with a wrong date no longer hides that the clock is behind (`heard(answer)`); a time over a year ahead counts for nothing.
7. iPhone: the card's now, the bell, *No Readings* by AlarmKit (it rings by iOS's clock: given that clock's time, and again when the clock moves; `Planned.put`), following says
   that the clock is behind, taking over from another source kept no time. Its line no longer claims that all is right.
8. CareLink (Mac, iPhone, Android without MiniMed Mobile's notification) and Juggluco on the network (Mac, iPhone): cured the same way.
9. "… ago" and countdowns written by Android or macOS themselves get the device's own time.

## Proven
| What | Run | Result |
|---|---|---|
| Android | kt-4: core model, protocol, alerts whole (every timeline), near suites of monitor, share, integrations; app compiles; format | green |
| Android, following the whole way (`FollowingClockTest`: both engines, a relay, the rules; 4, 30, 90 min) | kt-2-red with the rule off, kt-4 | red, then green |
| iPhone (`FollowingClockTests`: relay, follower, desk, hub, rules, rings ahead; 4, 30 min), PhoneCenter with *No data*'s alarm, Siri, SourceDesk | ios-quick-3 on GitHub | green, 81 tests |
| iPhone app, widget, tests: types | here, before e0760df5a | 0 errors |
| Mac: the three red ones, following the whole way (4, 30, 90 min) | sw-2-near | green but for a wrong count in the new test, since corrected |
| Mac, whole `swift test` | sw-2-all, a build before the last changes | 3 tests red: that count; `HeardClockTests` (a case newer than the build); `anAbsurdNumberNeverEndsTheFollow` (3 s waits, load 150) |
| Mac, those again, and NoDataAlarm, SourceRestart, CareLink, Juggluco, the timelines of the app (0f3e3604c) | mac-quick-2 on GitHub | green, 133 tests |
| Mac, CareLink with the clock set back (new in c946f4598, arguments of the two tests in NoDataAlarmTests) | mac-quick-3, stopped before its answer | **not known, not even compiled** |
| Windows' logic | win-2: 52 tests | 2 red: `CardLayoutTest.widgetsLookLikeThePoc`, `PumpSettingsTest.eachLookSettingChangesTheCard` |

No expectation of an alert timeline changed. One older test did: Siri's `withTheClockBehind…` (it now reads the value, then says that the clock is behind).

**Windows' eight:** `MessagesTest` was ours, cured (`clockPut` in contracts/windows/logic.json, docs/67). `LanRulesTest`, `ProcessTest.twoPeopleApart`: green when run again here.
Two `ProcessTest`s need PowerShell. The two drawing ones: the branch changes nothing they draw, and CI has them green on ios-wave (run 51923238613); the base was not run on this Mac.

## Left
1. `quick.sh clock-behind 'mac:NoDataAlarm|FollowingClock|SourceRestart'` for the new CareLink cases (some 10 min).
2. Never run: Windows' C# (not even compiled), the iPhone's PhoneSharing tests, the Mac's and iPhone's following with the rule off (red before), the old commit itself.
3. `MiniMedTest.theClockBehind` (Windows) still expects no readings from CareLink with the clock an hour behind, and is green: find out why (its made-up clock may bypass `HeardClock`)
   before FEATURES.md may count Windows' CareLink as cured. Without a test: CareLink with the clock set back on Android and the iPhone, Juggluco on any app.
4. Independent review, then the full check.

## What holds, per app
- **Android:** following proven the whole way; Nightscout in the hub's test; LibreLinkUp, Dexcom Share and CareLink by their code only (their suites are green, none sets the clock back).
- **Mac:** following, LibreLinkUp, Nightscout, Dexcom Share proven; Juggluco by its code only, CareLink's test open.
- **iPhone:** following and the *No Readings* alarm proven; the accounts are the Mac's code, their way through the iPhone's desk with the clock back has no test.
- **Windows:** Android's logic; nothing of the window compiled or run.

**A reviewer must read:** `HeardClock.heard` / `heard(answer)` / `stamps` (both), `GlucoseHubImpl.hears / stamps / applyWindow / noteClock`, `StreamFollower.onStreamEvent`,
`FollowerSession.heard`, `SourceDesk.current` and `takeOverIfReady`, `PhoneCenter.byIOS` and `handOver`, `DexcomShareSource.set / add`, `JugglucoLanSource.heard`.
**Known limits:** an iPhone asleep as its clock is set back sets the alarm again only once Sukrara runs; an account chosen while an iPhone reads its own sensor waits for the right clock;
MiniMed Mobile's notification beside CareLink; Garmin; without a server's time a phone that is ahead passes for this one behind. A treatment logged *now* gets the device's time.
The worktree is clean, its build folders are gone.
