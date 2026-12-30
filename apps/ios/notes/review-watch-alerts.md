**Verdict: not yet on a real wrist; yes after cures 1 to 6. With no watch paired: a build as it is set now (`SUKRARA_WATCH = NO`) alerts exactly as without the branch; a build with the watch app doesn't quite, each alert then carries the watch's card (cure 6).**

Read at 177ccbdbf, 26 December, by an independent reader. Read only: nothing built, run or tried. *Sure* = follows from the code; *suspected* = depends on what iOS or watchOS does, or on something I couldn't see. Paths are under `apps/ios` unless said otherwise.

# Findings, the worst first

## 1. Nothing of this revision is known to compile, and no alert test of it is known to have run
- **Sure** of what I found: the only run of `ios-watch-all` (51954054460, at 81ed4744f) failed: neither the watch app nor the iPhone's app built, with the switch on or off. Three commits came after it; I found no run of them. Both runs of `ios-watch-alert` were cancelled. I found no result of `WristAlertTests` anywhere.
- **Harm**: every "right" below is right on paper only.
- **Cure**: build with `SUKRARA_WATCH` YES and NO, then `WristAlertTests`, `WatchLogTests`, `WatchLinkTests`, `WatchMessageTests`, `WatchFeedTests`, `PhoneCenterTests`, `EveningTests`, the timelines and `HangingIOSTests`, green at the revision that is installed.

## 2. One touch on an alert's look makes lows quiet, very low too
- **Where**: `Watch/AlertLook.swift:104-112` (15g, 20g), `Watch/Foot.swift:79`, `Watch/WatchModel.swift:139-153`; the rule: contracts/alerts/SPEC.md:421 (*quiet after carbs*: on, 15 min, `low`, `falling_fast` and one's own `very_low`). *Repeat Less*: `Watch/Answers.swift:28`; every 30 min instead of 5, for the whole side, so very low too (`AlertEngine.due`).
- **Sure** that one touch is enough. How often one happens unmeant (asleep on the wrist, water, a sleeve): **suspected**, rare, but it is the night's case.
- **What happens**: a low taps the wrist of somebody asleep; something touches 15g. Carbs nobody ate are in the log, the iPhone's alarm stops (`heard`), and for 15 minutes neither low nor very low rings. *Repeat Less* touched: the next ring is 30 minutes away. On a locked iPhone the same takes a long press and typing, or a long press and a button.
- **Smallest cure**: in the alert's look only, 15g and 20g open Sukrara with the question that exists already: `model.asked = .sure(grams); open()`, always, not only when carbs were logged just before. One touch more, for a person who is awake. *Repeat Less*: its page already says what holds with *Repeat as Usual*; enough by day. At night I would ask too. **The owner's decision**, for one tap was wanted; recommended: ask in the look, keep one tap on the app's own page.
- **Test**: a press in the look leaves no act of kind `log` in the outbox before the second press.

## 3. *Unmute* or *Repeat as Usual* on the iPhone's notification can end the alarm it starts: the author is right
- **Where**: `App/Outside/PhoneAlerts.swift:264-280`. **Sure**, by reading; also in **35f3b8924** (`PhoneAlerts.swift:243-260`, and the same order in its `PhoneCenter`; the rules themselves are identical in both).
- **How**: *Unmute* → the rules ring in that very turn (`liftPending`; `WristAlertTests.unmutedAtALowItRings` expects just that) → `PhoneCenter.alarmToRing` writes the new alarm in the book, due in 2 s → the `defer` calls `alarmAnswered(of: side)`, which finds that alarm, of that side, and ends it. The notification beside it was made silent because an alarm was to sound (`quietBeside`). So **nothing sounds**. *Repeat as Usual*: the same whenever a repeat is already due.
- **When**: only an alert that rings like an alarm (very low as set at first; low only if the person chose it), still up, with a fresh reading, answered on a notification. Not from Sukrara's own pages, and not from the watch: there `heard` comes first.
- **Harm**: the person unmutes at a very low and hears nothing; the next ring comes after the repeat, 5 minutes as set at first, longer if they chose so. They have the iPhone in their hand, so it is a late ring, not a lost night.
- **Smallest cure**: for those two answers end the old alarm *before* the rules act, and not after: `tell { center?.answeredOnWatch(side, by: $0) }`, then `perform`, and leave `alarmAnswered` out of the `defer` for them. That function already ticks the rules first. It belongs in `ios`, not only here.
- **Test**: very low as an alarm, mute 30, a reading of 50, *Unmute* through `PhoneAlerts`' own way: one alarm rings after 3 s. Red today. The same with *Repeat as Usual* when 6 minutes have passed since the last ring.

## 4. Dismissing on the wrist probably ends the iPhone's alarm
- **Where**: `PhoneAlerts.swift:243-246` and `264-272`: a dismissal counts as seen, and the `defer` ends the side's alarm. `Watch/Answers.swift:18` says that a dismissal answers nothing, and PLAN.md that a flick is never an answer: true of the watch's code, not of the iPhone's.
- **Suspected**: Apple says that *Dismiss* or a swipe down on watchOS gives `UNNotificationDismissActionIdentifier` when the category asks for it (ours do), and that what isn't a foreground action runs on the device the notification was for, the iPhone. It doesn't say so of a dismissal by name, nor whether a flick counts. (UNNotificationDismissActionIdentifier; *Adding actions to notifications on watchOS*.)
- **Harm**: asleep, a flick or a sleeve takes the notification away and the very low's alarm falls silent on the iPhone too, until the next repeat (5 min). The repeats go on. **It is so today with any Apple Watch, without this branch.**
- **Smallest cure**: a dismissal is noted (`dismissed`) and doesn't end the alarm; opening it does. On the iPhone somebody who swipes the notification away then still has to press *Stop*: also a change for people without a watch, so the owner should know.
- **Test**: an alarm rings, the dismiss action comes: the alarm still rings. On a real watch: step 6 below.

## 5. *Mute* under an alert forgets whose alert it was
- **Where**: `Watch/Answers.swift:21,30`: `whose` is worked out from the notification and not handed on; `Watch/BellPage.swift:180` takes `model.alertsOf`, whoever the iPhone shows now. `Watch/AnswerPage.swift:43-46`: *Try Again* after "Your iPhone shows another person's glucose now" does it for that other person.
- **Sure**. **Rare**: the iPhone must have changed whose glucose it shows between the alert and the press.
- **Harm**: an alert of the child is answered with *Mute*, 2 h, and one's own lows are muted for 2 h, or the other way round. The iPhone's check can't catch it, for the act names the wrong person. The page says *Lows muted*, not whose.
- And before the first message has reached the watch `alertsOf` is nil: *Mute* is refused with words about another person.
- **Smallest cure**: `.lengths(side, whose:)` with the note's own; no *Try Again* after `otherLog`.
- **Test**: a note of A, the bell of B, *Mute* 30: the act's `whose` is A, and the iPhone refuses it.

## 6. What an alert carries: no way back if iOS refuses it, and it goes along without a watch
- **Where**: `Live.swift:177-183`, Mac `Notifier.content` (`carries`), `PhoneCenter.give` (710-730).
- **Suspected**, unlikely: neither Apple's pages nor a search gave me a limit for a local notification's `userInfo` (4 KB is the limit for remote ones). The test allows 3,500 bytes for the card alone; words, names and the quick-log field come on top. Whether the way to the watch has a limit isn't said either.
- **Harm if there is one**: an alert that rings now is safe: refused, it comes again plain (`postPlain`). **A planned one isn't**: `give` drops it from the book, and the next plan gives iOS the same bytes again. With the app stopped, the repeats and *No Readings* that ring only by notification would be missing.
- **Without a watch** `carries` is set in every build with `WATCH`, paired or not. When and how it rings is unchanged; the size and the work before each plan aren't.
- **Smallest cure**: (a) `carries` answers only while iOS last said that Sukrara is on a paired watch (kept from `WatchState`; not known = no); (b) in `give`, what iOS refuses is handed over once more without `wrist`.
- **Test**: a made-up iOS that refuses anything with `wrist`: every planned ring is there all the same. And without a watch no request has the key.

## 7. The wrist's *Mute* has the iPhone's own name
- **Where**: `Watch/AlertLook.swift:35-49`. **Suspected**: Apple says that a foreground action runs on the watch, but not what counts when the watch changes the buttons of a notification that the iPhone registered as background ones.
- **Harm**: should the press go to the iPhone, lows are muted for the usual 30 min in the moment the person only wanted to see the lengths, and nothing on the wrist says so.
- **Smallest cure**: names of their own for the wrist's *Repeat Less*, *Repeat as Usual* and *Mute*. The iPhone knows none of them and then mutes nothing (its `answered` would still end the alarm, as for one that was heard).
- **Test**: `WristAlertTests.theNamesAreTheIPhones` turned round for these three; on a watch: step 7 below.

## 8. The watch can say the wrong thing about a mute: rare, all **sure** by reading
- **"Not muted" though it is**: the iPhone did it, every answer was lost, the watch stayed away for 10 min (`WatchOutbox.expire`). Cure: an act that was tried and is too late sends its `undo`, which makes the words true. Test: do the act, lose both answers, 11 minutes.
- **An old answer as if it were new**: the same act again gets the bell of back then (`WatchDesk.swift:132-136`), and the page says *Lows muted* or *Unmuted* by what was pressed, not by the bell (`AnswerPage.swift:119-137`). Muted anew on the iPhone in between, the page says *Unmuted* for 4 s. Cure: answer such an act with `app.bell()`, and let the page say what the bell says.
- **The bell's page doesn't say how old it is** (`BellPage.swift`): with the iPhone out of reach it shows *Alerts on* from an hour ago as if it were now. Cure: "As of 10:42" when `phone` isn't fine.

## 9. Small
- An act from the future is never too late (`WatchDesk.swift:138`): by iOS's queue, from a watch whose clock is ahead, a mute could hold hours later. The two clocks nearly always agree. Cure: ahead of now by more than `sameClock` = refused.
- Taking back *Repeat as Usual* has no last moment and makes alerts rarer again (`WristAnswer.holds` is true with nothing up). It ends by itself after 10 min in range.
- `WatchLine.init` touches `WCSession` on the main thread at the launch of a build with the watch app (`WatchLink.swift:111-124`); only `activate` is on the queue. The rules are connected before it, so what is planned stands. Cure: all of it on the queue.
- *Alert Reliability* has no *Update Your Apple Watch*, which PLAN.md decided for a watch on older software (iPhones whose alarms make no sound).

# The questions asked

**The way to iOS.** `carries` runs on the main thread, compresses once per reading, asks nobody and waits for nothing; what fails gives no card, not no alert; the alert's own keys win. `PhoneCenter.look` doesn't read it, so no planned ring is given again for it. The watch is told in `OutsideTheApp.tell`: with the app in the background after what must ring is with iOS, or after a few seconds; in front it doesn't wait for that, but the alert was handed over in an earlier turn. `WCSession` works on a queue of its own, and what holds the app awake ends after 20 s whoever still has it. I found no way for `WCSession` or a file to stop an alert.

**Sukrara open on the watch.** Every alert, repeat, *No Readings*, pump alarm, set or sensor reminder and a followed person's alert that rings is posted as active or time sensitive, so `willPresent` answers banner, sound, list. Only what is silent by intent is `passive`, and that goes to the list. The delegate is set before anything can come and answers without the main thread. **Wrist down with the app in front**: Apple calls the same method for the frontmost app; whether a sleeping one answers in time isn't said. Only a real watch shows it: step 5.

**iPhone locked, watch worn.** What doesn't ring like an alarm comes only to the wrist. As set at first that is every alert but very low: **a low at night is a tap on the wrist and no sound on the iPhone.** So with any Apple Watch today, without this branch. *Alert Reliability* says which alerts these are and how to have one ring on both; nothing leads the person there. I would say it once when a watch is first seen.

**Answers from the wrist.** They go through the iPhone's own functions. Twice, both ways at once, or after a restart: done once, or ending at the same time. Late: refused after 10 min, and a mute ends when it would have ended (at most a minute later). Answered on the iPhone since: that holds. Taken back before it came: never done. For another person: refused, but for finding 5.

**Flick, double tap, water.** A flick mutes nothing (but finding 4). A double tap takes the first button: *Treatment*, which opens the form and ends the alarm; without *Treatment*, *Repeat Less*, one tap and done; else *Mute*, which only opens the lengths. Water: a mute takes two touches, 15g, 20g and *Repeat Less* one (finding 2).

**Treatment, 15g, 20g.** 15g and 20g show only at one's own low, in the log the watch knows. They end the alarm at once and make lows quiet for 15 min by the usual rule. *Treatment* only ends the alarm; the alert repeats.

# Not looked at
Logging (another reader), the seats and the rework in `Outside/PhoneCenter` (SEATS), the complications and the graph, words and Spanish, how anything looks, the battery, whether the iPhone's app starts for each act in practice.

# On a real watch, fifteen minutes
After cures 1 to 6. Very low rings like an alarm. iPhone locked, watch on and unlocked. Use *Settings › Alerts › Alert Reliability › Try It in 10 Seconds*: it says *Test* and mutes nothing. It has no kind, so it shows Apple's look, not ours.
1. As an alarm, iPhone locked beside you: does the iPhone **sound**, and does the watch tap? *Stop* on the watch: is the iPhone silent?
2. As a notification, iPhone locked: only the watch taps. How many taps, and would they wake you?
3. The same in Sleep Focus.
4. As a notification with **Sukrara open on the watch**: it must tap and show.
5. The same, wrist down for 30 s with Sukrara still in front. **If it doesn't tap, stop here: not at night.**
6. As an alarm: flick the wrist, or press *Dismiss*. Does the iPhone go on? (The test alert has no side, so this shows only what watchOS does by itself; finding 4 needs a real alert.)
7. At the next real alert, nothing made up: is it our look, with value and graph? Press *Mute* and choose nothing: the bell on the iPhone must say that nothing is muted. Dismiss one that rings like an alarm: does the iPhone ring on?
8. At the bell on the watch: *Mute Alerts*, 30 min. Compare the time with the iPhone's. *Unmute*, and look at both.
9. iPhone in airplane mode with Bluetooth off: *Mute Alerts* must say *Not muted yet*. *Cancel*, turn it on again: the iPhone isn't muted.
10. At the end look at the iPhone's bell once more: nothing muted.

# Apple's pages this rests on
- https://developer.apple.com/documentation/watchOS-Apps/taking-advantage-of-notification-forwarding
- https://developer.apple.com/documentation/watchOS-Apps/enabling-and-receiving-notifications
- https://developer.apple.com/documentation/watchOS-Apps/adding-actions-to-notifications-on-watchos
- https://developer.apple.com/documentation/UserNotifications/UNNotificationDismissActionIdentifier
- https://developer.apple.com/documentation/watchOS-Apps/presenting-notifications-on-apple-watch
