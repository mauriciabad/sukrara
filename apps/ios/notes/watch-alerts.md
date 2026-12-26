# WATCH-ALERT: an alert answered on the wrist (step 3) · hand-over, 26 December
Branch `ios-watch-alert`, 87f38bf86, pushed; worktree `.claude/worktrees/ios-watch-alert`, stays for the next agent. Merged in: ios-watch-2 up to 0d7b3355c, ios-watch-log up to 459365be5. **Not merged into ios-watch-2.**

## State
**All of it is written. NOTHING of mine has been compiled, no test has run, none was seen red, there is no picture.** The Swift files of the watch only passed `swiftc -parse` (before the last merge), the repo's checks passed at each commit.

Open run: **https://github.com/mauriciabad/sukrara/actions/runs/51947779598** (87f38bf86, queued): builds the watch app and takes the pictures of every state. Nobody waits for it. Its answer:
`gh run download 51947779598 -R mauriciabad/sukrara -n watch -D ~/sukrara-backups/ios-foundation/quick/ios-watch-alert_watch`, then `result.txt` there.
The tests have no open run that counts (I stopped waiting for one asked at 5a78d1bc0, without the last merges; an answer to it says little).

## What is written (`apps/ios`)
| File | What |
|---|---|
| `WatchShared/WatchAct.swift` | the acts `mute(side, minutes)` (0 = until turned off, only for all), `unmute`, `repeatLess`, `repeatAsUsual`, `heard`; good for 600 s, `heard` 60 s. Answer `.alerts(WatchBell)` |
| `WatchShared/WatchBell.swift` | how the alerts stand; in the message (`bell`) and in each answer, the newer one holds |
| `WatchShared/WristAlert.swift` | what a notification carries (3 h of card, compressed, `userInfo["wrist"]`, kind in `wristKind`); `WristNote` reads it, has the 18 categories and the order of the buttons |
| `WatchOutbox`, `WatchPost` | a later answer to the same alerts takes the place of one that never left; `expire`; `answers` = not confirmed; `post.bell` |
| `App/WatchLink/WristAnswers.swift` | act → the iPhone's function; `WatchBell` from `AlertFacts`; `AppModel.answered`; `PhoneCenter.answeredOnWatch`; `WristNotes` = the payload, made once per reading |
| `App/WatchLink/WatchDesk.swift` | `answer`, and `undo` of an answer |
| `Live.swift`, `PhoneAlerts.swift`, the Mac's `Notifier.swift` (`carries`) | the wiring; the payload only in a build with `WATCH` |
| `Watch/AlertLook.swift` | the look (`AlertController`), its scenes, the wrist's own buttons |
| `Watch/WatchNotes.swift` | the watch's notification delegate |
| `Watch/Answers.swift`, `AnswerPage`, `BellPage` (with `MuteLengths`), `BellWords`, `Foot` | the pages; `Foot(card:data:)` has page B's shape |
| `Tests/PhoneModelTests/WristAlertTests.swift` | real hub, rules, notifier and center over the made-up iOS. `Evening` can have the real model (`hasModel`); every timeline of `HubDevice` now runs with the payload on |
Docs: FEATURES.md, surfaces.json, formats.json. features.json is untouched on purpose: nothing was seen.

## Left, in this order
1. **Compile.** The watch: the run above. The iPhone's side: `quick.sh ios-watch-alert '(WristAlertTests|WatchLogTests|WatchMessageTests|WatchFeedTests|PhoneCenterTests|EveningTests|SiriAlertTests|TimelineTests)/'`.
2. **The look**: pictures against sheet 5. The graph's words are at scale 1 there (complication's surface): if under 13 pt, it needs a card surface of its own. Seen there first: does the bar at the foot leave the card enough room, do bell, 15g, 20g and + fit on 42 mm?
3. **The bell's page**, largest text and Spanish.
4. **Mute through WatchDesk**: tests green, then each rule seen red once: `lasts`; the ledger (`done[act.id]`); `answered` (changed on the iPhone since); `isTheirs`; `heard` before the answer; `opposite` in undo; a mute's end from `act.at`.
5. **+ and the grams** (WATCH-LOG-2): set `model.openForm` and `model.logCarbs`. Until then neither 15g / 20g nor *Treatment* shows anywhere, so no button does nothing. What stands after 15g (*Undo*, 15 min) is theirs, in the look too: `QuickGrams` has only the two buttons. After 15g in the look call `model.hears(.low, whose:)`, or the iPhone's alarm rings on.
6. Join with ios-watch-b: `OverviewPage` and `Foot.swift` conflict; take B's page and this `Foot`. B places it in the page as I do.
7. features.json `wrist.alerts`, `wrist.mute`; QA.md Q41; then merge into ios-watch-2.

## The independent reader must look at
1. **An alert's way to iOS**: `Notifier.content` → `carries` → `WristNotes.bytes`. It runs on the main thread before an alert is posted. Can it be slow, fail or stop one? Is a planned ring given to iOS again because of it (`PhoneCenter.look` doesn't read it)?
2. `WatchDesk.answer` and `undo`: any order of copies, restarts and lost answers. Can a mute hold that nobody wants, or about another person?
3. `AppModel.answered` reads the last day's list of alerts; `own` in WatchDesk keeps the watch's own answers from counting as newer. Is that safe after a restart?
4. `WatchNotes.willPresent`: every alert comes through with the app open, also beside an alarm.
5. `heard`: it ends the alarm, never the repeats. A tap on the look, *Treatment*, *Mute* and *Repeat Less* do it; dismissing doesn't.
6. `AnswerPage`: it never says *muted* before the iPhone did. *Try Again* after *too late*.
7. `WatchBell(…)`: is what it says of each side what the iPhone's blocks say?

## Traps
- **Without a notification delegate watchOS silences every alert while Sukrara is open on the watch** (Apple's doc, "Enabling and receiving notifications"), and the locked iPhone is silent too. ios-watch-2 has none: `WatchNotes` must come before anybody wears it.
- *Unmute* at a low rings at once. If the alarm is ended after it, that ring is lost: so `heard` comes first, and never with *Unmute*. **The iPhone's own path may have this fault**: `PhoneAlerts.answered` ends the side's alarm in a `defer`, after *Unmute* or *Repeat as Usual* on a notification. Read, not tried; not changed.
- The iPhone's notification has a text field in the place of *Treatment* (`QuickLog.withField`), so the wrist looks for either.
- Buttons that open an app run on the watch, the others on the iPhone (doc). The wrist's have the iPhone's own ids: brought to the iPhone after all, *Mute* mutes for the usual time as an empty field does.
- That `notificationActions` takes changed buttons is from Apple's reference (it speaks of disabling them): only a real watch or a pushed notification shows it.
- An `undo` of a mute gives the opposite only while that mute still holds.

## Ten minutes with a real watch
iPhone locked, watch on. Only the app's own test alert (Settings › Alerts › Alert Reliability); it says *Test* and mutes nothing. It has no kind, so it shows Apple's look, not ours.
1. *Try It in 10 Seconds* as an alarm: does the iPhone sound and the watch tap, for how long? Stop it on the watch.
2. The same, iPhone in another room; then with the watch's Bluetooth off, on Wi-Fi.
3. As a notification: which of the two rings, how many taps? Again in Sleep Focus.
4. Again **with Sukrara open on the watch**: it must tap and show.
5. A flick of the wrist while it is up: what goes?
6. Next real alert, nothing made up: is it our look, with value and graph, and how soon? Do *Repeat Less* and *Mute* open Sukrara, and do they say *Lows muted* within some seconds? Is the iPhone's alarm silent then? What does a double tap press?
7. At the bell: *Mute Alerts*, 30 min, then *Unmute*, once near the iPhone and once with it in airplane mode (*Not muted yet*, *Cancel*).
