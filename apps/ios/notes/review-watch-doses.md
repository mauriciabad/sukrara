**VERDICT: YES, AFTER CURES 1 TO 6. Not onto a wrist that logs real doses before that. All six are small; the way a dose travels is sound.**

Read at 177ccbdbf (`ios-watch-all`), 26 December. By reading only: nothing built, no test run, nothing seen on a screen. "Sure" = it follows from the code; "suspected" = it also needs something that only a run shows. Paths are under `apps/ios/`.

I found no order of copies, answers and restarts that saves one press twice under one id. What is wrong is mostly what the watch SAYS, and one way to a wrong time.

# Before it goes onto a wrist

## 1. A saved dose is called *It isn't in the log any more*
- **Where**: `WatchShared/WatchPost.swift:218` `said[id] = said[id] ?? .done`, then `WatchForm.swift:125-129`: everything but `.saved` and `.done` becomes `.gone`.
- **How**: the iPhone first said `later`, `pens` or `refused`. The person presses *Log Anyway* or *Try Again*, or it goes again by itself. The iPhone saves it, and its card reaches the watch before its answer, or the answer is lost. The act leaves the outbox, but the old word stays. The late answer can't mend it: line 191 only takes words on acts that are still there.
- **To the person**: a grey bin and *4u rapid insulin. It isn't in the log any more*, for a dose that is saved. They log it again or, worse, inject it again. It hits hardest after *Log Anyway*, where a double was in question already.
- **How often**: seldom; certain whenever the answer is lost, otherwise a race between two messages. **Sure** (the code), suspected (how often).
- **Cure**: `said[id] = .done` there, unless it is `.saved`.
- **Test**: press beside a pen's dose → `pens` → `logAnyway`, answer lost → `hear(message([id]))` → `WatchAfter.of` must be `.saved`. The same after `later` and after `refused` + `again`.

## 2. A dose can be saved at a wrong time
Two gaps that meet:
- **(a) A late answer sets the watch's clock wrong.** `WatchPost.swift:188, 214` and `WatchOutbox.swift:141-155` take `answer.now` / `message.sent` as "now", however long it was on its way. The wrist drops, watchOS stops the app, the answer is handled when it wakes: 5 minutes later the watch believes that its own clock is 5 minutes ahead. This is kept on the disk. Doses that wait move back by 5 minutes, and the next *Now* is 5 minutes ago.
- **(b) The copy in iOS's queue is never checked for its clock.** `App/WatchLink/WatchDesk.swift:114` checks only `atOnce`. `WatchPost.send` leaves that copy before it asks. If it arrives first, it is saved at the wrong time; the corrected one then only gets the answer *saved*. With the iPhone away the queue's copy may well be first.
- **To the person**: insulin stands earlier than it was, so less seems to be active. The form said *Now* and the page after it shows no time: nobody notices. Usually minutes. Hours if the app slept for hours and the iPhone is away at the next press.
- **How often**: (b) **sure**. (a) sure in the code, **suspected** on a watch: does watchOS hand over an answer after a sleep? Real clocks hardly differ, so (a) is the likelier source of a wrong clock than a wrong clock itself.
- **Cure**: take the iPhone's clock only from an answer that came within some 5 s of the question, by the watch's own clock. Never from a message that nobody asked for. And leave the copy with iOS only after the straight try has ended (heard, or not near), so that a clock that is known to be wrong is corrected first.
- **Test**: (a) `Air.during` moves the clock by 300 s before the answer → `lead` must stay 0, and the next dose's time be right. (b) `aWatchWhoseClockGoesOtherwise`, with `deliver()` of the copy BEFORE the straight answer: today it is saved 15 minutes off. The present test never delivers it, so it is green.

## 3. A dose that isn't saved looks saved while the iPhone is near
- **Where**: `Watch/Foot.swift` (`WaitsHere`) and `Watch/TreatmentsPage.swift` (`row`): *Not on your iPhone yet* stands only when `model.phone != .fine`. And `phone` is set only by `look()` and by any message, also one from the queue (`WatchModel.swift:172, 190`), never by a send that nobody answered. The desk says nothing either: `later` makes no notification (`WatchDesk.tell`).
- **When**: Nightscout or the phone that keeps the log can't be reached; the iPhone's disk is full; Sukrara there has not begun; the iPhone was left behind while the watch app was open. The first can last for hours.
- **To the person**: after 10 s the page closes. The dose stands in the list, on the card and in *Log* on the watch face like any other. It is in no log, no alert counts it, no follower sees it, and nobody says so. FEATURES says: "One that is still only on the watch says so."
- **How often**: each time a follower's or Nightscout's log is away; never for one's own sensor with the iPhone near. **Sure.**
- **Cure**: show it for every act of the log that has waited over 10 s, whatever `phone` is; words that are also true with the iPhone near (*Not saved on your iPhone yet*). On the iPhone: the silent note also for `later` once a dose is some 10 minutes old; it goes by itself when saved.
- **Test**: `desk.takes = .failure(.offline)`, 30 s later: a pure `WatchOutbox.late(now:)` has the dose, though the iPhone answers.

## 4. The last question hides the kind and the time
- **Where**: `Watch/LogSheet.swift:232-262`, `SurePage`: *Already logged: 3.5u, 6m ago* · *Log Another 3.5u*. No kind, no title, no time.
- **To the person**: rapid or long-acting can't be told apart, and *30 min ago*, picked one page before, is saved without being shown. This is the page whose press saves, so it breaks the project's own rule: amount, kind and time, then one press.
- **How often**: every second dose of a kind within 15 minutes. **Sure.**
- **Cure**: `WatchWords.whole(new)` and the time (*Now* or the clock time) over the button.
- **Test**: a picture of `sure` with long-acting 30 minutes ago, in both languages; make its words a pure function and test that.

## 5. The form doesn't say whose log it is
- **Where**: `KindsPage`, `FormPage`, `SurePage`. Only the first page has the name; *Log* on the watch face and *Treatment* under an alert open the form over it.
- **To the person**: a parent who follows a child, and may log, puts their own dose into the child's log or the reverse. The desk can't see it: the log is the one the watch showed. Siri's and the notification's door says *Ana's log* with every question (`App/Live/QuickLog.swift`, `owner`), so the watch asks for less than the app's other quick door.
- **How often**: only who follows somebody and may log. **Sure** that it is missing.
- **Cure**: the followed person's name in the form's title or over the button, and on `SurePage`. Nothing for one's own.
- **Test**: pictures of `log`, `form` and `sure` with a name.

## 6. *Log Anyway* can come under a finger that wants *Undo*
- **Where**: `Watch/AfterPage.swift:30-31`, `TroublePage`. The iPhone's question replaces the page 0.5 to 3 s after the press, just when somebody taps *Undo*. *Log Another* and *Undo* have the 0.8 s guard, *Log Anyway* and *Try Again* don't.
- **To the person**: the pen's dose and the typed one both stand in the log, from a tap that meant the opposite. Then *Undo* is offered again.
- **How often**: seldom. **Suspected**: whether the buttons lie on each other needs a picture.
- **Cure**: the same guard (`shown`, `WatchForm.secondTap`) on `TroublePage`'s buttons. While there: after a press that was kept, `SurePage` takes no second one.
- **Test**: the guard as a pure function; the place in a picture on 42 and 49 mm.

# Soon after, not a reason to wait

7. **Old doses on the watch face look new.** `FaceView.swift`, `DoseRound`: *3.5u · 6h* stands with nothing that says the data is old, when a newer dose is on the iPhone, from a pen or from the other parent. The *Glucose* face hides the dose once its reading is gone; *Log* doesn't. `KindsPage` has the same fault. Somebody may correct on top of a dose they aren't shown. Sure; how often is suspected. Cure: once the reading is gone (20 min), *Log* alone on the face, and in the list *Until 2:09 PM* over the kinds. Test: `Dose` with a card 30 min old. **If only one more is done before the wrist, take this one.**
8. **A dose that comes late isn't compared with what was typed meanwhile.** `WatchDesk.log` asks only about pens. Pressed on the watch with the iPhone away; the person looks at the iPhone, misses it, types it there; then the watch's arrives: two. The watch asks for such a case, the desk doesn't, nor does the iPhone's form. Sure; now and then. Cure: for an act over a minute old, an entry of the same kind within 15 minutes answers as `pens` does, with neutral words. Test: `press` away, `model.add` the same, near again → one entry and a question.
9. **An unreadable outbox is emptied without a word** (`WatchOutbox.swift:249-255`). It is copied aside, but what waited is off every page. A write is atomic, so damage is unlikely. The real way there is **an update that adds a field** to anything in it: no version, all or nothing. Suspected, once per such update and only with something waiting. Cure: read act by act, and say *Something you logged on this watch couldn't be read. Look at your log*. Test: an outbox of two acts, one of them unknown → the other is still there, and the note stands. **Must be in before the first change of these types.**
10. **`watch-acts.json` unreadable = begun anew and written over** (`WatchDesk.swift:85`), without even a copy. Saved doses are safe: the log knows their ids. Lost is only what was undone before it came; its copy, if one still lies in the queue, would then be saved. Very rare. Cure: read entry by entry, keep a copy. Test: undo first, damage the file, restart, deliver the copy.
11. **A correction can leave both.** `WatchOutbox.replace` sends *undo the old* and *log the new* as two acts that don't know of each other. If the old one was saved, its answer lost and it was edited on the iPhone, the undo is refused (*changed*) and the new one is saved all the same: two doses, with *Not undone* on the watch. Very rare, sure. Cure: the new act names the one it replaces, and waits for that. Test: `losesAnswer`, `model.edit`, `post.edit`, send → one entry.
12. **The person followed changes in the same moment.** `WatchDesk` checks `whose` against the screen's model; `LiveLogic.log` then takes whatever log is open when its turn comes. For a parcel's second act, while the first waits for a site and the source is changed on the iPhone, that can be another one's. Suspected, practically never; the other doors have it too. Cure: give `log` the history it is meant for and compare it inside the turn.
13. **Small ones**: editing an entry's time to *now* is refused as *can't be logged* when the watch is a second ahead (`WatchDesk.edit` wants `possible(to) == to.t`: take the smaller, as `log` does). Changing only the time of a pen's 1.725u, or of 12.5g, is refused for the amount: check the amount only if it changed. An iPhone message of another version hides what waits until the update. After *Undo* of a deletion that was already done, with the iPhone away, the dose is missing from the list until it is back.

# The 11 points
| | |
|---|---|
| 1 `log`, `undo` | Hold in every order I tried: both copies, answer lost, iPhone ended before it wrote, undo first, undo between. Undo of an unseen dose is only confirmed once on the disk; disk full = `later`. Except 10 |
| 2 `edit`, `delete` | Only as it was seen; done twice = once. Except 13 |
| 3 tried for ever | `notStored` and `offline` come again with the same id, so it is one entry. But nobody is told: 3 |
| 4 `send` | On the disk as tried before it leaves: right. *Undo* during an answer: right |
| 5 `hear(clock:)` | No: 2 |
| 6 `early` | Fine: the watch still has them |
| 7 `settled` | Bounded once the iPhone writes again. With it away, a dose deleted there meanwhile stays; unavoidable |
| 8 waiting ones | Right, tried or not. Except 11 |
| 9 `FormPage.press` | Button and act are the same value; *Now* is the press; a turning crown changes both together |
| 10 second tap | Right where it stands; missing on `TroublePage`: 6 |
| 11 `near` | Right, and *Not saved* stands above the kinds. `SurePage` says too little: 4 |

# What is right
- The door is the app's own (`AppModel.add / edit / delete / undo`): limits, pens, a follower's permission, locks of single entries, rules, uploads, followers. Another person's log refuses by hash, and the refusal stays on the watch until it is answered.
- *Logged* never comes before the iPhone said so. On a linked log it says *Sent to the phone that keeps this log*.
- 15g / 20g twice: *Undo* takes their place, a second tap within 0.8 s does nothing, other carbs within 15 min are asked about. Only one's own log.
- iPhone away for a day: the time of the press is kept. Over 7 days: refused and shown. iPhone set up anew: what waits is saved once, under one's own log.
- Time zones: only epoch seconds travel. Decimal comma: amounts travel as numbers, shown by the locale. mmol doesn't touch a dose. No Spanish text is missing.
- The watch's disk full: *Not saved*, and nothing is pressed.

# Not looked at
Alerts and mute (the other reader). Whether it builds and which tests are green. The pictures, VoiceOver, Always On. How Nightscout or another Sukrara gives an id back. The iPhone's own form. The Garmin app. `WATCH-LOG-red.py`.

# Only a real watch can show: ten minutes
**With a test build: made-up glucose, a log of its own, no account, no followers, no uploads. Not with the Sukrara that has your log.** Every dose below is made up; inject nothing.
1. iPhone near. Log 0.5u. *Logged* within 4 s? Exactly one entry on the iPhone, same minute?
2. Log 1u and drop the wrist at once. Wait 3 minutes, raise it. Then log 1.5u and look at its time on the iPhone: it must be the minute of the press. (Cure 2)
3. iPhone in flight mode, Bluetooth and Wi-Fi off too. Log 2u. Does the first page still say after a minute that it isn't on the iPhone? Swipe Sukrara away on the watch, open it: still there?
4. Correct it to 2.5u, then *Undo*, then delete it, then *Undo*. The list shows one dose of 2u.
5. iPhone on again, watch app closed, wait 2 minutes. One dose of 2u, with the time of step 3.
6. Double-tap *Log* fast with 3u: one entry, not undone. Then log 3u again and double-tap *Log Another*: one more, not two.
7. Turn the crown while you press *Log*: is what the page after it says the same as on the iPhone?
8. Turn slowly, then fast, with carbs: 1g and 5g steps as you meant? (0.09 s is a guess.)
9. Pinch twice (double tap) on the form: nothing may be logged.
10. Watch in Spanish: *Registrar 3,5u*, comma, whole button readable on the smallest size.
