# WATCH-LAST, 26 December: where the watch app stands
**ios-watch-all = 1f44590b4**: the iPhone version 712c9cec9, WATCH-CURE's cures, WATCH-PICS' corrections and mine. (96a7b4009 has another session's text as its message; 0ac171fbc says what it is.)

| | |
|---|---|
| Tests on 0ac171fbc (watch, answers, PhoneCenter, seats, evenings, timelines) | **green**: 241 of 241, all 389 timelines among them, 5:15 PM, this Mac |
| The same without my rules (1365a43d8, `packages/WATCH-LAST-red.py`) | **red**, 7 tests, by the rule each is about. Never seen red: `pressedAgainTheNewOneHolds`, `anAnswerNobodyHeardOfGoesWithCancel`; the guard in `remind()` has no test |
| The iPhone's app with the watch in it, Release, for real devices, unsigned (`sign-watch.sh … --without`) | **builds** on 0ac171fbc, 5:31 PM, arm64 and arm64_32; both parts have their ids and the iPhone's version, nothing made up in them. Since then only the card's drawing changed (3 files; types checked for arm64_32) |
| The Mac's tests of the card, 1f44590b4 | **green**, 48 of 48, 5:59 PM, this Mac. Before, all of GraphTests on 0ac171fbc: only the card's own were red (three tests of layout and floor since the look `watch-alert` of 34fe67502, one of mine); cured |
| `alone`, `embedded` | **not run**: GitHub's Macs are the releases'. Then: `WATCH_BRANCH=ios-watch-all python3 watch/quick-watch.py alone embedded`. Until then the debug build of the joined watch app is checked by its types only |
| Types of the watch app and its widget, simulator and the older watches' processor (arm64_32) | no error, 96a7b4009 |

**Changed since dd1762cd8**
- An answer on the wrist ends every alarm that rang for that alert, and none that nobody has heard (UNMUTE's `endRung`, `onlyIfHeard`).
- **The watch never takes a mute back by itself** (REVIEW-WATCH-CURES 1): one that the iPhone never confirmed is asked for again, the page says *No answer from your iPhone*, only *Cancel* takes it back, and not what was chosen on the iPhone since (2).
- The iPhone's note about a dose that still comes: *Not saved yet: 4u …*, *Don't log it here too* (3), and none for one that was saved meanwhile (4).
- Small watch at a low: *Eat carbs* (*Carbs*, *Hidratos*) before the metric; a mute shows its bell beside *Low*, without its time where that has no room. The low by its tests; at a high of three digits probably only the syringe fits (calculated). No picture of either. Number page: the words follow the arrow. VoiceOver still says the trend's band, there as everywhere.
- **A tap on the graph opens nothing** until its page rests (*The graph's page that never rests*, below); the iPhone's page no longer promises it.

**Later**: *Repeat as Usual* under an alert doesn't silence the iPhone's alarm that rings (the iPhone's own button does; it errs towards ringing) · reader's 5 (*Log Anyway* from the first page doesn't end on what became of it), Doses 8 (the same dose typed on both) before a watch whose log isn't on its own iPhone · pictures of `low:answer?answer=unknown` (new), `sure`, `sure-long`, `following:form`, `low:overview` on 42 mm: nobody has seen them · the build folder scratchpad/watch1/dd (1.1 GB) isn't mine and nobody needs it any more.

## The signed build
`ios-app/sign-watch.sh <commit> <profile app> <profile widget>` → `builds/Sukrara-<commit>-watch.app`. It installs nothing and changes nothing at Apple. It looks at both profiles first and says what is wrong with them. Give it `WATCH_ID=<the watch's id>` too.

What is missing at Apple (the coordinator's):
1. The watch as a device (its id: Xcode › Devices, with the watch paired and in Developer Mode; or `xcrun devicectl list devices`).
2. Two ids, both with App Groups, `group.app.mauri.sukrara` in them: `app.mauri.sukrara.watchkitapp` and `app.mauri.sukrara.watchkitapp.widget`. Nothing else: the app group is all that either asks for (`Config/Sukrara.entitlements`). No HealthKit, no push, no Time Sensitive: every alert is the iPhone's.
3. Two profiles, *iOS App Development*, one for each id, with this Mac's *Apple Development* certificate and the watch in them. A changed App Group on the iPhone's or the Mac's ids makes their profiles invalid (25 December): don't touch those.
4. The iPhone's own two profiles stay as they are; its iPhone must be in them, as now.

# First evening with the watch
For the owner. About 25 minutes, the watch on your wrist and unlocked, your glucose steady. **Your phone with the alarms you trust stays on beside you.** Sukrara's own test alert says *Test*; a made-up entry is 0.5u and is undone at once. Only if the iPhone shows your own glucose: if it follows somebody, leave out 6 and 7, for they go into that person's log.

1. **An alarm, Sukrara closed on the watch.** iPhone: Settings › Alerts › Alert Reliability › *Try an Alarm in 10 Seconds*, then lock it at once. → The iPhone sounds and your wrist taps, within a few seconds of each other. *Stop* on either ends both.
2. **The same with Sukrara open on the watch.** → It taps and shows just the same. If it stays silent, stop here and take the watch app off.
3. **A notification.** The same page, *Try It in 10 Seconds*, iPhone locked. → It comes to the wrist only. It looks like Apple's, for a test has no glucose.
4. **Mute.** On the watch: the bell › *Mute Alerts* › the shortest time. → *Alerts muted* with its end, within 5 seconds. The iPhone's bell says the same end.
5. **Unmute**, on the same page. → *Alerts on*, and on the iPhone too. Don't go on before you have seen it on both.
6. **A dose with Undo.** + › *Rapid* › the crown to 0.5u › *Log*. → *Logged*, once in the iPhone's log. Press *Undo* within 10 seconds. → *Undone*, and it is gone from the iPhone. Turning the crown alone never logs.
7. **The iPhone away, and back.** Leave the iPhone alone; on the watch turn on airplane mode, and Bluetooth off in its Settings. Log 0.5u. → *Saved on your watch*. Then both on again. → Within a minute it is in the iPhone's log once, with the time of your press. Delete it on the watch: tap it on the treatments' page. → It is gone from both.
8. **A mute that nobody confirms.** Watch away as in 7: *Mute Alerts*, the shortest time. → *Not muted yet*, never *muted*. Press *Cancel*. Both on again. → The iPhone isn't muted.
9. **Overview or number.** iPhone: Settings › Apple Watch › *Opens On* › *Number*. → The watch changes at once. Look which one you read faster at arm's length. Turn the crown: report, then treatments. A tap on the graph does nothing yet: that is known.
10. **On your watch face.** Hold the face › *Edit* › a complication › Sukrara. → Your glucose with its time. It may be some minutes behind the iPhone; an old one is struck through, and from 20 minutes on there is no number.

**At the next real low, nothing made up:** the alert has your glucose and graph. Touch *15g* under it. → It only asks, *15g carbs · Now* over *Log 15g*; nothing is logged before you press that. Under *Mute* you choose how long; the iPhone isn't muted before. **Careful:** *15g* on Sukrara's own first page logs with one tap (*Undo 15g* takes its place).

Tell us above all: did an alert ever come late, only on one of the two, or not at all? For the first nights the watch comes on top of what wakes you now, never in its place.

---
# WATCH-ALL: the Apple Watch app joined (branch `ios-watch-all`), 26 December
In it: ios-watch-2 fdb5285d2 · ios-watch-log 235884572 · ios-watch-alert 87f38bf86 · ios-watch-b 554a7f657. The four branches are history now: work goes on here. Not merged into ios-next. Worktree `.claude/worktrees/ios-watch-all`.

## State
**WATCH-CURE has the branch from here on (`ios-watch-cures`, this one is merged in at 1e6bb8cae).** WATCH-JOIN's last commit is 1e6bb8cae; what is newer on `ios-watch-all` is WATCH-CURE's, and the table below doesn't speak of it. The build folder watch1/dd stays: WATCH-CURE builds in it and deletes it. When WATCH-JOIN ended, it knew of no picture of the joined app, and nothing of it ran on a watch.

| | Green | Where |
|---|---|---|
| The watch app and its widget build | 177ccbdbf | this Mac, Xcode 27.3 (its log names the joined files) |
| **`alone`: the iPhone's app with SUKRARA_WATCH = NO builds and carries nothing of the watch** | 8d6ef026b | GitHub |
| `embedded`: the iPhone's app with YES, watch app and widget in it | 8d6ef026b | GitHub |
| `graph`: 60 + 2 of the Mac's tests of the card (`WatchCardTests`, `LayoutTests`, `floor.json`) | 8d6ef026b | GitHub |
| The iPhone's tests, 272 of 273 (log, form, feed, messages, alerts on the wrist, schema, settings file, formats, texts, PhoneCenter, timelines but for the one with restarts, Siri's alerts) | 177ccbdbf | land/run.sh |

The one red, `everySettingHasItsLine`, wanted the new setting `watch.opensOn` in its file: the test was corrected in 1e6bb8cae and **has not run since** (its run was taken out of the line for WATCH-CURE's). 8d6ef026b and 1e6bb8cae change nothing else that the iPhone's tests compile.

**Seen red** (`packages/WATCH-ALL-red.py 177ccbdbf 1|2|2b|3`, rules taken out together, each test looked for by name):
- Part 1, logging and page B: 28 of 30 red. **Not red: `deletedOnTheIPhoneItDoesNotComeBack`** (something else holds it too, so this test doesn't prove `WatchDesk.log`'s first guard) and **`theLaterOneOfTwoHolds`** (green without `own` in `WatchDesk`: both acts are done in the moment the second was pressed; let a minute pass in the test before the iPhone is near).
- Part 2, alerts: 8 of 16 red (`tooLateItMutes answeredOnTheIPhone theAlertsOfAnother repeatLessEnds heardItRings whatCantBe anOlderWord theNames`), then the run ended at `answers[0]` in the first of them.
- Part 2b, the same without that one, for the 8 that are left (`aLostAnswer iOSEnded aMuteEnds unmutedAtALow aFewMinutesLate takenBackAfterItWasDone theBellSays anAlertCarries`): **not seen red**. Its run (8a6f8a6a8) didn't compile, for another run changed the worktree under it. Again: `land/run.sh 8a6f8a6a8 --filter 'WristAlertTests/'`.
- **`land/run.sh` isn't safe beside itself**: mac-build.sh lets two Swift builds run at once when the Mac has room, and both use the one worktree `land-run`. It needs a lock of its own.
- Part 3, the renderer's (all of `WatchCardTests`): **not run**; it needs a branch and `graph` on GitHub, 35 min.
- No rule was taken out for: `withoutItTheWordsStand`, `anAlertIsPostedBeforeAnybodyElseHearsOfTheReading`, `anAnswerIsTheIPhonesOwn`.

## What the join decided
- **One foot** (`Watch/Foot.swift`), for page A and B, in watchOS's bottom bar: bell · at one's own low *15g* *20g* (then *Undo 15g*) · +. + is grey and says why when nothing can be logged. While the glucose is hidden there are no grams: they would tell of a low.
- **One `WatchSheet`** (`LogSheet.swift`): logging, *Mute*'s lengths, an answer's page. `openForm` / `logCarbs` are gone: everything goes through `WatchModel.sheet` and `WatchModel.oneTap`.
- **15g / 20g under an alert** are the first page's own (`LowCarbs`), only when the alert is about the log that the watch shows. With carbs of the last 15 min Sukrara opens and asks (`model.asked`). Carbs in one tap end the iPhone's alarm (`heard`), on the first page too; the alert goes on.
- ***Treatment*** opens the form at carbs (low, falling fast) or rapid insulin, logs nothing, ends the alarm. An alert about another log than the watch shows opens no form, only the first page.
- An answer to an alert is never in the log's troubles (`logTroubles`, `logWaiting`): the bell and its page have it.

## Found by the join (all corrected)
- `WatchWords.why` called itself for ever: **the app would have ended at the first refused dose** (not allowed, no source). Both compiler warnings said it.
- `WatchDesk.perform` handed back no answer; `oneTapMin` was a Double; two inferences in `PhoneLine`; `WristNote(…)` off the main actor.
- The bell, the grams, the bell's page and the alert's look began their `TimelineView` at `.now`: the fault that hung the graph's page. Now `PageClock.began`.
- `spoken` twice in the iPhone's app (its page draws the watch's own first page).
- The Mac's layout tests: `floor.json` had four guessed values (measured now); **LayoutTests: a look that only watch surfaces have needs no Android twin** (the reader of the card should agree).

## Pictures wanted, one list (49 and 42 mm; en, es, ax when none is named)
`WATCH_BRANCH=ios-watch-all python3 ~/sukrara-backups/ios-foundation/watch/quick-watch.py …`, in this order, a line a run:
1. The foot, first: does it leave the card its room, do bell, 15g, 20g and + fit on 42 mm? `overview low:overview tapped:overview:en 'low:overview?opensOn=number' 'overview?opensOn=number' muted:overview following:overview:en locked:overview:en kept:overview:en refused:overview:en`
2. What hung or was cut (page A): `'graph?back=60' graph:en graph-alone:en report large small value old:overview:ax none:overview:ax away:overview:es,ax high:overview:en waiting:overview:ax newer:overview:ax empty:overview:ax treatments:ax 'overview:en?dim=1' 'low:overview:en?dim=1' low:large:en old:small:en old:value:en`
3. Page B: `'high:overview?opensOn=number' 'old:overview?opensOn=number' 'none:overview?opensOn=number' 'muted:overview?opensOn=number' 'following:overview?opensOn=number' 'away:overview?opensOn=number' 'overview?opensOn=number&hidden=1' 'overview?opensOn=number&unit=mmol' 'overview?opensOn=number&dim=1' 'low:overview:en?opensOn=number&dim=1'`
4. Logging: `log form carbs first:form first:log:en 'form:en?picking=1' sure entry fixed:en locked:log:en refused:trouble pens:trouble kept:treatments:en 'after?after=saved' 'after?after=kept' 'after:en?after=sending' 'after:en?after=sent' 'after:en?after=gone'`
5. Alerts: `low:alert verylow:alert high:alert:en none:alert theirlow:alert:en tapped:alert:en 'low:alert:en?plain=1' 'low:alert?down=1' less:alert:en low:bell muted:bell lowmuted:bell high:bell:en less:bell:en away:bell:en empty:bell:en ordinary:bell:en low:mute muted:muteall 'low:answer?answer=waits' 'low:answer?answer=late' 'lowmuted:answer?answer=done' 'less:answer:en?answer=done&what=less' 'low:bell:en?answer=waits'`
6. The iPhone's page (quick.sh, light, dark, es, ax): `'appleWatch?watch=paired' 'appleWatch?watch=none' 'appleWatch:light,es?watch=without' 'appleWatch:light,es?watch=new' settings`

Against sheets 2 (first page, B too), 3 (graph), 4 (logging), 5 (alert), 6 (complications), 9 (wrist down), 10 (Spanish). Look at: *Log 3.5u* in the largest text, *Registrar 3,5u*, the close button of `AfterPage`, the graph's words in the alert's look (under 13 pt = it needs a surface of its own), `.containerBackground` of page B (does the colour go when the value turns old?). The owner's two sheets still to make: A beside B in every state; the choice on the iPhone.

## The reader of doses
1. `WatchDesk.log`, `undo`, `edit`, `delete`: any order of copies, restarts and lost answers: saved twice, or saved after it was taken back? `watch-acts.json` that can't be written? `notStored` / `offline` tried for ever: is there really no entry, or the same id?
2. `WatchPost.send`: as tried on the disk before it leaves; *Undo* pressed while an answer is on its way. `WatchOutbox.hear(clock:)` moves a dose's time with the clock.
3. `WatchLine.pressed`: acts that come before the hub is there wait in memory only.
4. **New by the join:** `WatchModel.oneTap` / `remember` from the first page and from an alert's look: the question after other carbs looks at the watch's last message (the notification carries no treatments); a second tap within 0.8 s; `whose` when the iPhone has changed the person since.
5. `WatchForm`: 0 without a known amount; the crown's quick turn (0.09 s, guessed).

## The reader of alerts
1. **An alert's way to iOS**: `Notifier.content` → `carries` → `WristNotes.bytes`, on the main thread before an alert is posted: slow, failing, stopping one? Is a planned ring given to iOS again because of it?
2. `WatchDesk.answer` and `undo`: can a mute hold that nobody wants, or about another person? `AppModel.answered` and `own` after a restart.
3. `WatchNotes.willPresent`: every alert comes through with the app open, also beside an alarm.
4. `heard`: it ends the alarm, never the repeats; now also with *Treatment* and carbs in one tap. Dismissing doesn't.
5. `AnswerPage` never says *muted* before the iPhone did; `WatchBell(…)` says what the iPhone's blocks say.
6. The iPhone's own `PhoneAlerts.answered` ends the side's alarm in a `defer`, after *Unmute* on a notification: is that ring lost? (WATCH-ALERT read it, nobody tried it; not changed.)

## Left, in order
1. The pictures above, corrections, then features.json `wrist.*` by what was seen.
2. The two readers; the reader of the card for `LayoutTests`.
3. iPhone's little pictures of the watch (page *Apple Watch*) have no bell and +: decide after the first pictures.
4. A real watch: WATCH-ALERT.md *Ten minutes with a real watch*, QA Q41. Profiles for both ids before a signed build.
5. The change files `iphone-watch-*` say that the watch app is there: they wait while the iPhone is released without `SUKRARA_WATCH`.

Traps: WATCH-ALERT.md and watch-2.md, both still right. A quick look without the queue: types only, one thread, 15 s (`swiftc -emit-sil -wmo` over the build's file list; `-typecheck` alone misses a missing `return`).

## Cures (WATCH-CURE, after REVIEW-WATCH-DOSES.md and REVIEW-WATCH-ALERTS.md)
**ios-watch-all = dd1762cd8** (ios-next 1f9f1e60f, ios-watch-look 34fe67502 and the black ground under a sheet are in it; WATCH-PICS' two *Temporary* commits aren't). Nearly all is commit 3f905d195; tests in `WatchLogTests.swift` (W, form F) and `WristAlertTests.swift` (A).
**Green on dd1762cd8** (folder `land/build`, compiled there): 179 tests of the watch, the alerts, seats and evenings, with all 389 timelines in a world with a watch; the 389 again without one (`SUKRARA_NO_WATCH=1`). The watch app builds (Debug, simulator). GitHub: `alone` (nothing of the watch in it) and `embedded` build. **Red without the cures** (f52046830): 17 tests, all those below but `whatRingsMoreIsNotTakenBackByItself` and `whatIsNewIsInSpanishToo`, which were never seen red. **Seen on a picture: nothing. On a watch: nothing.**
**Not in it**: ios-next after 1f9f1e60f, so not UNMUTE's cures of the iPhone's own notification (e57955060, 4e4fcc618: alerts 3).

| Finding | Cure | Test |
|---|---|---|
| Doses 1 | what the iPhone's card has is saved, whatever was said before | W `aSavedDoseIsNeverSaidToBeGone` (3) |
| 2a | the iPhone's clock only from an answer within 5 s of the question | W `aLateAnswerDoesNotMoveTheClock` |
| 2b | the copy goes to iOS's queue after the straight try; one with a wrong clock is taken out | W `iOSsCopyIsNeverSavedAtAWrongTime` (2) |
| 3 | *Not saved on your iPhone yet* 10 s after the press, iPhone near or not; on the iPhone silently after 10 min | W `whatIsNotSavedSaysSoWithTheIPhoneNear` |
| 4, 5 | last page: amount, kind, time, whose log (`WatchWords.sure`); *Ana's log* on the kinds, the form and an entry | F `theLastQuestionSaysAmountKindAndTime` |
| 6 | 0.8 s for *Log Anyway*, *Try Again*, and *Undo* after them; one press on the last page | F `whatJustCameUpWasNotMeant` (the rule; not the pages) |
| 7 | 20 min after the iPhone's last word no dose on *Log* and *Glucose*; *As of 2:09 PM* over the kinds | F `anOldCardKnowsNoLastDose` (the rule) |
| 9 | outbox read act by act, a copy kept aside, *Look at your log* until seen | W `anOutboxThatCantBeReadIsKeptAsideAndSaid` |
| Alerts 2 | 15g / 20g under an alert only ask, and *Undo* never stands there | F `underAnAlertCarbsAskFirst` (the rule) |
| 5 | *Mute* and *Try Again* for the alert's person; none after "another person" | A `muteUnderAnAlertIsForThePersonWhoseItWas` |
| 6a, 6b | carried only with Sukrara on a paired watch (kept in `watch.there`); refused = once more without (`PhoneCenter.hand`, 8 lines) | A `withoutAWatchAnAlertCarriesNothing`, `whatIOSRefusesRingsWithoutIt` |
| 7 | names of their own | A `theNamesAreTheIPhones` |
| 8 | *Mute* / *Repeat Less* tried and too late: taken back, page *No answer from your iPhone*; a repeated act gets the bell of now, and the page goes by it; the bell asks when opened, *As of …* when away | A `doneButNeverHeardOfItIsTakenBack`, `whatRingsMoreIsNotTakenBackByItself`, `aRepeatedAnswerSaysHowItStandsNow`, `anOldStateSaysSinceWhen` |
| 9 | an answer from over 90 s ahead is refused; all of `WCSession` on its queues, on the watch too | A `oneFromTheFutureIsRefused`; the queues: no test can (no `WCSession` on a Mac) |

**Changed test, no timeline**: `tooLateItMutesNothing` sends once more before it looks at the empty outbox (the iPhone hears of the undo now).

**A second look must read only**: `WatchPost.send` / `leave` / `hear(clock:)`; `WatchOutbox.init(from:)`, `expire`, `WatchOutboxFile.read`; `WatchDesk.outcome` (two lines), `tell`, `remind`; `PhoneCenter.hand`; `WristNotes.isThere` and `WatchLine.hasSukrara`; `WatchLine.init`, `PhoneLine.ready`; `AnswerPage`, `SurePage`, `TroublePage`.
Ask above all: an automatic *undo* of a mute (alerts 8) unmutes a low that was muted for two hours, and it may ring then. The watch had said that it isn't muted.

**Later**
- Doses 8 (late dose against one typed meanwhile), 10 (`watch-acts.json` unreadable), 11, 12, 13. Alerts 3 (UNMUTE), 4 (the owner), rest of 9.
- *Log* on the watch face doesn't say that its dose isn't on the iPhone yet. The note after 10 min needs Sukrara running on the iPhone.
- With a wrist lowered in the second of the press and an iPhone that doesn't answer, iOS's queue gets the copy only when the app wakes.
- Windows: the graph's layer 6 at the side (`Chart.cs:315`), as in 34fe67502.
- **The pushed graph page**: WATCH-PICS still looks for why it draws for ever. A tap on the overview's graph opens it.
- Pictures of the cures: `log following:log:en following:form:en sure sure-long following:sure-long:en low:alert old:log kept:overview away:bell 'low:answer?answer=late'`.
Reds: `python3 packages/WATCH-CURES-red.py <commit>` prints a commit without 18 rules.

# Pictures (WATCH-PICS, 26 December, 4:55 PM)
**ab749308a, pushed on `ios-watch-look` and `ios-watch-all`.** Since 18efed6e9: only the foot's 15g / 20g (34 high, text at most *large*), three lines of features.json, and `watch-shots.py`, which says HANGS for a page that uses over half a processor and samples it. Checked: the watch app's types on this Mac. Not built whole, no picture, no test.
Pictures: `watch/look/r1` (177ccbdbf, 10 pages) and `r2` (164fe6664, 36 sheets; the run was cancelled there: GitHub's Macs are the releases'). iPhone: `watch/look/phone` (18efed6e9). For the owner: `pictures/watch/A-beside-B.png`, `the-choice.png`, `whole-app.png`; made by `watch/look/owner.py`.

## The graph's page that never rests
Pushed from the first page, it draws without an end: the push never shows, the watch stands still. On both sizes, every time. The tap on the graph is off since e8d41dc90.

| Tried (164fe6664, `-without …`) | |
|---|---|
| pushed as it is | hangs |
| pushed without `digitalCrownRotation` | hangs |
| pushed without crown and `.focusable()` | hangs |
| pushed without its bottom bar | hangs (49 mm; the 42 left no measurement, its picture shows the first page) |
| a plain text pushed in its place | **rests** |
| the bell's page pushed (TimelineView around a List) | **rests** |
| GraphPage alone in a NavigationStack, with `-back 60` | **rests**, and looks right |

- So it is neither the crown, the focus, the bar, the push as such, nor going back. `PageClock.began` didn't cure it: the old explanation (`.now`) was wrong, or not all of it.
- The samples: one single layout pass (`layoutSubviews` → `GraphHost.flushTransactions`) that never ends; in it `GraphPage.body`, its TimelineView and its GeometryReader's picture, again and again. RootView and OverviewPage are in no sample. SwiftUI's log has *Changed Body Properties* every 10 to 20 ms, but not of what (`<compose failure>`): use `_printChanges()` and `simctl launch --console-pty`.
- **Not tried, so still suspected:** the GeometryReader under `scenePadding` as the pushed page's own content (its size against the page's insets), the TimelineView around it, `.task(id: back)`, the two `.onChange`, the environment (`isLuminanceReduced`, `displayScale`). My first guess is the GeometryReader; it is only a guess.
- Next: one run with a variant for each. If none is it: show the page as a case of `WatchSheet`. Not as a second `.sheet` beside `model.sheet`: an alert's answer couldn't open over it.
- Then put the tap back in `OverviewPage`, and look at `graph:en` (pushed), not only `graph-alone`.

## Corrected after pictures
The log form on one screen (*Log* was cut) and on black (its buttons were pale over the page behind) · + in the filled blue (white on light cyan was hard to read) · the newest dot whole where the graph has no numbers beside it (the Mac's renderer, as Android's) · an alert's graph with larger words (`watch-alert`) · the report's three numbers on one line · iPhone: the three states were one squeezed row with its note inside; *Example data* broke in the largest text; bell and + in the little watches.
**Seen after it:** +, the dot, the iPhone's page. **Not seen after it:** the form, the alert's graph, the report, the foot's 15g / 20g.

## Not corrected, most important first
1. **Page A, low, 42 mm: no *Eat carbs*, and with lows muted no *Lows muted*** (English and Spanish). The 49 mm has *Eat carbs*. For somebody followed only an amber ring without a word. `GlucoseCard.drawValue` picks no row for the pill; why wasn't measured. The lower foot may give it room: look first.
2. *High, steady* beside an arrow that points up (`rangeAndTrend`'s words and the arrow's angle have other limits). Also in the iPhone's little watch.
3. Page B with lows muted, in Spanish, says only *quedan 30 min* with a bell: of what?
4. The iPhone's page says a tap on the graph opens it large: untrue while the tap is off.
5. *No reading since* on page A is small on 42 mm. mmol/L on page B: the comma of 11,9 runs into *Ponte insulina*.
6. An old card's line and dot keep their colour (known, the renderer's rule).

## Never seen
Hidden glucose with the foot · report and treatments of the joined app in Spanish and the largest text · after the press, *Undo*, trouble, *When*, an entry · real alert scenes (low, very low, no data, followed), *Mute*'s lengths, answers · the bell with anything muted · complications of the joined app · any real watch.
**To take:** `WATCH_BRANCH=ios-watch-all python3 watch/quick-watch.py $(tail -n +5 watch/look/pages.txt)`, in two runs: a picture takes about 10 s, and over 400 don't fit in the job's 90 minutes.
features.json changed for `wrist.night`, `wrist.log`, `wrist.mute`; FEATURES.md and `send.watch` not touched.
Worktree `.claude/worktrees/ios-watch-look` can go (`tools/cleanup.sh`).
