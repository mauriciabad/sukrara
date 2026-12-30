# Sukrara on Apple Watch: the plan

*2026-12-26. Nothing of it is built. Written from the code on `next` (7cdf58e7b), the installed watchOS 27 SDK, Apple's documentation, the source
of three open glucose apps and about 2,360 App Store reviews. Nothing ran on a watch.*
Marks: **[doc]** Apple says so · **[sdk]** read in the SDK · **[ran]** somebody saw it on a device · **[rep]** reported · **[calc]** calculated · **[?]** assumed.
Pictures: `1-the-day.png` to `10-espanol.png`, here. Drawn after the renderer's rules (`src/card.js`), not by it: the first build makes them again with the real one.

## In short

1. **The iPhone reads, decides and rings; the watch shows, answers and logs.** No alert rule runs on the watch in the first version, so nothing can come twice.
2. **The watch already changes how the iPhone rings, without any app of ours**: with a watch on the wrist and the iPhone locked, a notification
   goes to the wrist only and the iPhone stays silent [doc]. Only *Ring Like an Alarm* sounds on both [ran]. The iPhone app doesn't say so yet.
3. **The most current place needs no watch app**: the iPhone's Live Activity in the Smart Stack. It gets our own small layout first.
4. **A complication is old most of the time**, for every app that feeds it from the iPhone: 50 sure updates a day. It says its time, turns old by itself, and the graph beside it still helps.
5. **One gap stays**: iPhone off or empty = nothing rings anywhere. Question 3.

## What people say

| | Said | So |
|---|---|---|
| Wakes | "my phone did not alert me to a low, but I was luckily wearing my Apple Watch so it vibrated enough that it woke me up" ([Dexcom Follow][r-fol], Nov 2025) | The wrist is a second chance |
| Doesn't | "She sleeps deeply so her iwatch isn't able to wake her" ([LibreLinkUp][r-llu], Apr 2023) | Never the wrist alone, unless chosen |
| Quiet | "not everyone wants to be alerted with the loud sounds during the night - hence the use of the vibrate alert on the watch" ([G7][r-g7], Nov 2024); a critical alert "super loud, embarrassing, while attending a show" (Dec 2026) | *Wrist first*, question 4 |
| Hearing | "I can't hear an alarm at night without my hearing aids, however a vibrating watch will wake me up" (LibreLinkUp, Sep 2026) | The same |
| Two minds | "the watch has a mind of its own now sending out alerts … and no way to turn them off" (G7); *Okay* on the watch doesn't stop the phone's | One brain. An answer counts everywhere |
| Silent iPhone | xDrip4iOS's manual: "you could feel the vibration on your wrist and hear nothing on the iPhone. Check this with a test alarm before you go to sleep" ([docs][xd]) | Say it in Alert Reliability |
| Old values | "The value on your watch face is often several minutes older than the one on your iPhone. This is a limit from Apple" (same page); "the app on the watch doesn't always update" ([Zukka][r-zuk]) | Time always there; one tap = now |
| Faces | "Please add the complications for the photos watch face and corner"; "Please create an Apple Watch widget" (G7, Sep and Dec 2026); a value cut on Photos ([FLwatch #30][fl30]) | Every shape, value first |
| Reading the sensor | loved, but "my watch required recharge after 12 hours" and it stops after updates (G7) | Only when asked for, later |

Reddit couldn't be read from here; forums gave little. The reviews and issue trackers carry this table.

## First version, and later

**First**: overview, graph with the crown, report and last treatments; logging with *Undo*; alerts answered and muted; complications in all four shapes and *Log*; Smart Stack (Live Activity and
widget); a ready face, controls, the Action button, Siri; always-on; English and Spanish; wearer and follower alike. That is steps 1 to 5. **Second**: a workout. **To explore**: the watch reads the sensor. **Later, own design round**: Aura as a page.

| Garmin (`features.json`) | Apple Watch |
|---|---|
| `wrist.face` Aura | Not possible, only Apple makes faces. Ready *Modular Ultra* / *Infograph Modular* with ours (first, step 5); Aura as a page (later) |
| `wrist.glance` | First: Live Activity and widget in the Smart Stack |
| `wrist.app` | First: page A (sheet 2) |
| `wrist.complications` | First: rectangular ×3, circular, corner, inline, *Log* (sheet 6) |
| `wrist.fresh` | First: `Freshness` itself, with the source's own limit (better than Garmin, #296) |
| `wrist.sensor`, `wrist.countdown` | First: the card's badge, warm-up and end; mutes count down in the pill |
| `wrist.log` | First: crown, one press, *Undo* 10 s, kept while the iPhone is away |
| `wrist.alerts` | First: iOS brings them, our look inside Apple's frame |
| `wrist.mute` | First: from the alert and the bell |
| `wrist.pump` | First: active insulin and mode as the card draws them |
| `wrist.report` | First: 1, 7, 14, 90 days, counted on the iPhone |
| `wrist.private`, `wrist.night` | First: Apple's own Always On switches, app by app [[doc][aod]]; we only mark what is private. Night Mode's red comes by itself |
| `wrist.setup` | First: nothing to set up. *Waiting for your iPhone* until the first message; no paths to iPhone pages |
| `wrist.versions` | First: watch and iPhone come in one build; for the minutes between, an unknown version says *Update Sukrara on your iPhone / watch* |
| `wrist.languages` | First |
| `wrist.workout`, `wrist.record` | Second: a workout started in Sukrara; glucose beside it in Apple Health. Apple's Workout app takes no app's field |
| `wrist.direct` | To explore: below |
| `wrist.pens`, `wrist.sdk` | No: no NFC on a watch; others read Apple Health |

## How the glucose gets there

One message, `watch` in `formats.json` (version 1): **`WidgetSnapshot` with the last day** (thinned to 5 min as `GlucoseActivity.thinned` does, compressed), the alerts up and their answers, what logging
needs (kinds' order, last and usual amounts, may this person log), the report's numbers, a counter and the time sent. The iPhone counts, the watch draws.

| Way | When | Limit |
|---|---|---|
| `sendMessage` | Watch app in front: each reading. The watch asks on opening, **which starts Sukrara on the iPhone in the background** [doc]; also after a swipe [rep, one old report] | Both reachable |
| `transferCurrentComplicationUserInfo` | Limit crossed, alert begins or ends, dose, mute; else an even pace | **50 a day**, only with ours on the face in use [doc] |
| `transferUserInfo`, only the newest one waiting | Every 5 min | iOS decides when |
| The watch's own background refresh | About 4 an hour with a complication on the face, throttled [doc] | Reads what has arrived, moves the timeline on |
| Live Activity | iOS passes on the iPhone's | 8 h; speed unknown |

**Not `updateApplicationContext`**: it blocked the main thread until iOS ended the app, in Trio ([#1945][t1945], 25 December) and xDrip4iOS. All of `WCSession` off the main actor, and never in front of an alert.
The pace is one pure type (`WatchPace`, tested): `max(10 min, waking time left / transfers left)`, 8 kept for the night.

| | App in front | Smart Stack | Face | What the person is told |
|---|---|---|---|---|
| **iPhone near, or same Wi-Fi** | The reading's own age | As the iPhone's **[?]** | Up to 19 min in the day **[calc]**; 26 % of the time under 5 min | Time always; struck from 5 min; no number from 20 min |
| **iPhone away** | What was kept | Ages | Ages | *iPhone not near · last reading 1:44 PM* |
| **Sukrara closed there** | Opening ours may start it again **[?]** (test 6) | Ages | Ages | The iPhone's *No Readings* rings, on the wrist too |
| **iPhone restarted, not unlocked** | Nothing | Ages | Ages | *Unlock your iPhone once* (`iOSDeviceNeedsUnlockAfterRebootForReachability` [sdk]) |
| **iPhone off** | What was kept | Ages | Ages | Question 3 |

**Push** isn't in the first version. It comes with the iPhone's relay (docs/62) and can reach the watch directly (`UNNotificationServiceExtension` is on watchOS [sdk]): then a follower's watch lives without the iPhone.

## Where alarms ring

| | Fact |
|---|---|
| Notification | iPhone unlocked → iPhone. Else watch on and unlocked → **watch only**. Else iPhone [[doc][fwd]]. Third-party ones reach a distant watch only while the iPhone is on and has a network [[doc][s108300]] |
| Alarm (AlarmKit) | iPhone keeps ringing and the watch keeps tapping until stopped ([Loop #2689][l2689] [ran]); *Stop* on the watch stops the iPhone's ([ran][ryan]). No AlarmKit on watchOS [sdk] |
| Danger | iOS 27 with **a watch on older software**: iPhone alarms without sound, over 100 people, AlarmKit apps too ([rep][tbtl]) |
| Answers | An action that runs in the background runs **on the iPhone**; one that opens an app opens **the watch app** [[doc][act]] |
| Sound | A watch app can't bring its own sounds, only the default and the critical one [sdk]. Taps of our own only while it runs |
| Wrist flick | Since watchOS 26 it dismisses notifications and alarms (Series 9 and later) [[doc][flick]]. Asleep, perhaps by accident **[?]**: our repeats go on, a *Stop* is never "answered" |

**Decided**
- **The iPhone alone rings.** The watch schedules no copy of an alert. (Apple's way to merge copies, one identifier on both, delays the watch by about 13 s and is reported as unreliable [[rep][dup]].)
- **Alert Reliability** gets a row as soon as a watch is paired: which alerts only tap the wrist, and *Update Your Apple Watch* when its system is older than the iPhone's.
- **On the wrist** the alert's look replaces the typed *Mute* by a button that opens the lengths (`notificationActions` can be changed there [sdk]). Order: *Treatment*, *Repeat Less*, *Mute*:
  a double tap takes the first [doc], and that one only opens the form. 15g and 20g stand inside the look, only for one's own low.
- **When the watch reads the sensor itself** (later) it runs `AlertEngine` on its own readings, and the iPhone's are quiet for that time. One device rings at a time, known by the epoch of docs/60 §4.2.

**Two options, both off until chosen**
- *Wrist first* (question 4): the notification now, the alarm given to iOS for one minute later in the same turn, taken back on any answer. If Sukrara ends in between, it rings. Needs its own timelines and the owner's yes to them.
- *Tell me if my iPhone is gone* (question 3): a notification the watch keeps for one hour after the last word and pushes forward with every word. **First two weeks as a silent count**: how often would it have come for nothing?

## Which of our code runs there

| | On watchOS | Work |
|---|---|---|
| **SukraraCore** | As it is. `Package.swift` names watchOS 11, `Paths` and `Identifiers` have their branch | Never run on a watch |
| **SukraraGraph** | As it is (`Platform.swift` takes UIKit) | New `CardSurface` cases; text at the renderer's largest scale (1.3: 13 pt, dose labels 12); the value beside a low chart exists (`low` layout) |
| **SukraraAlerts** | Builds for it, says the commit that did it (6363235fe); **not linked** in the first version | — |
| **SukraraShare** | No: NostrSDK has no watchOS part | Not needed: the iPhone follows |
| From `apps/ios` | `WidgetTimeline`, `CardWidget`'s idea, `HomeBlock`, `KindOrder`, `TreatmentForm`, `L10n` | What decides moves to a shared folder as links, never copies |
| New | `Watch/` (screens), `WatchWidget/`, `App/Watch/` (`WatchLink`, `WatchPace`), `Shared/WatchMessage.swift`, outbox | |

**Targets** in `Sukrara.xcodeproj`: `SukraraWatch` (app, embedded in the iPhone's, needs it) and `SukraraWatchWidget`. **Ids** under the one app id: `app.mauri.sukrara.watchkitapp`,
`app.mauri.sukrara.watchkitapp.widget`. **Entitlements**: App Group `group.app.mauri.sukrara` (the watch has its own container); HealthKit with `workout-processing` only from the workout on; nothing else.
**System**: watchOS 26 as the lowest, as planned. Series 6 to 8, SE 2 and the first Ultra count in 32 bits there: `Int(seconds * 1000)` ends the app ([LoopFollow #869][lf869]), and **no simulator shows it**.
A search of Core, Graph and Alerts found no such conversion today; a check keeps it so in what the watch links.

## Steps

| | What | Usable | Done when | What can go wrong |
|---|---|---|---|---|
| **0** | **An evening with a real watch and the iPhone app as it is** (tests 1 to 7). No code | — | The table *Where alarms ring* has no **[?]** left, with a photograph of the alarm on the watch | Pairing erases the watch. Needs the owner |
| **1** | iPhone only: the Live Activity's small layout (`supplementalActivityFamilies([.small])`), opaque; the rows in Alert Reliability | **Glucose on the wrist, and the truth about alarms** | Seen on Ultra 3 and Series 10; how late it is, over a day | CarPlay shows the same layout: no buttons |
| **2** | Target, message, page A, old / none / waiting, complications in all shapes, a log of each age | Glucose on any face, one tap to now | A week: ages measured, never an old value as current, an alert is never later than without a watch | Watch installs from Xcode drop out ([xDrip #760][xd760]): try TestFlight early |
| **3** | The alert's look, 15g / 20g, *Mute* lengths, the bell, the states after | A low answered without the iPhone | Every answer from the wrist lands once; a night with it | The look must need no network and little time, else Apple's plain one shows |
| **4** | Logging with outbox and *Undo*, *Log* complication, last treatments, the graph with the crown, report | The whole Garmin app but its data field | 50 entries with the iPhone away and back: none lost, none twice | Two outboxes: ours is the truth, iOS's queue only carries |
| **5** | Widget with relevance, controls, Action button, Siri, ready faces, the two options, website and README | First public version | An independent agent walked Q19 on both watches | Faces need TestFlight or the store [doc] |
| **6** | Workout | Runs | A 90 min run, current with the wrist down | Reviewers want a real workout |
| **7** | Reads the sensor (docs/60 §4) | Swims | Its own report | Everything in docs/60 |

**With step 2, in the same change**: `features.json` (`applewatch` values, `apps`), `surfaces.json` (`applewatch`), `formats.json` (`watch`), `settings.json`, `apps.json`, FEATURES.md with *States and exits*, QA.md, and a compile of the watch target in the
`iphone` job. Creating the two ids changes the Apple account: ask first, and never let Xcode do it alone (it once voided the Mac's profiles).

## Tests

**Without a watch**: message and outbox as pure types, with the cases of `contracts/watchface/payload` (`entries`, `undos`, `mutes`) as models: lost answer, same entry twice, wrong clock, another version · `WatchPace` over
recorded days: transfers used, longest age, 8 left at night · `WidgetTimeline` on a watch face over 24 h · pictures of every page, shape and state (both sizes, tinted, always-on, largest text, Spanish) from GraphTests on the Mac ·
the hub's timelines with a watch attached: the alert reaches iOS first, always · the simulator for crown, VoiceOver and the look; **it has no complication transfers** [doc] and no budgets.

**On a real watch**, watch worn and asleep mode as at night:

| | |
|---|---|
| 1 | *Try an Alarm in 10 Seconds*, iPhone locked: does it sound **and** tap, how strongly, for how long? Stop on the wrist, then on the iPhone |
| 2 | The same with the iPhone in another room, on Wi-Fi without Bluetooth, with none of both |
| 3 | A test alert as a notification, in each: where does it ring, how often does it tap? In Sleep Focus, silent mode, on the charger |
| 4 | Alarm and silent notification together: one thing or two on the wrist? |
| 5 | Swipe Sukrara away, wait for *No Readings*: does the wrist get it? |
| 6 | Sukrara swiped away: does opening the watch app bring its sensor back? If yes, that cures the iPhone's worst gap (step 2) |
| 7 | iPhone switched off: what does the watch say by itself? |

## Kept open for the watch that reads the sensor

- The screens take a message and never ask who made it: `readBy` (iPhone, watch) and `epoch` are in version 1, always *iPhone* and 0.
- Readings are known by sensor and life count, so both devices' merge.
- `Sensor/` compiles for watchOS in CI from step 2: its one UIKit import (`BluetoothRadio.swift`) goes behind a condition, NFC is in the app already.
- The watch app is built as one that may own alerts one day: `AlertEngine` stays without anything of the iPhone's.
- Nothing else: no Bluetooth permission, no text about it in the app.

## Questions for the owner

1. **What does the watch app open on?** **A, the overview** (*recommended*: it says why, the face already said how much) · B, the number. *Sheet 2*
2. **May one watch be paired with the test iPhone for an evening, and two ids be made under `app.mauri.sukrara`?** **Yes, the Series 10** (*recommended*: it is erased and set up anew; the Ultra stays as it is) · the Ultra 3 · not yet: then only step 1 can go on.
3. **iPhone off at night: should the watch say it?** **A switch, off, offered when night alerts are set** (*recommended*: nobody else can say it, but it can come for nothing) · on for everybody · never. *Sheets 1 and 5*
4. **An option *Wrist first*: one minute on the wrist, then the alarm?** **Yes, off by default, after step 3** (*recommended*: people ask for it, and iOS holds the alarm from the start) · no. *Sheet 5*
5. **Which comes after the first version?** **The workout** (*recommended*: it also makes the ground the sensor needs) · straight to reading the sensor · Aura as a page.

Decided here without asking: the crown pages on the first page and moves time on the graph's own page; all three large complications; the time instead of a gauge in the round one; no private switch of our own.

## Not certain

- How the alarm looks on the watch, and whether the iPhone sounds as loudly with the watch on: Clock's own sleep alarm is silent on the iPhone then, unless *Always Play on iPhone* is on [rep].
- How quickly iOS passes on the Live Activity; how much comes beyond the 50; how much battery either takes.
- *Siri Modular* and Apple's faces are drawn from descriptions and pictures. Screen corners are approximate.
- Text sizes on the Series 10 46 mm are taken as those of 45 and 49 mm: Apple's table doesn't name it.

[r-g7]: https://apps.apple.com/us/app/dexcom-g7/id1569432518?see-all=reviews
[r-fol]: https://apps.apple.com/us/app/dexcom-follow-enhanced/id6746294350?see-all=reviews
[r-llu]: https://apps.apple.com/us/app/librelinkup/id1234323923?see-all=reviews
[r-zuk]: https://apps.apple.com/gb/app/zukka/id6743448282?see-all=reviews
[xd]: https://xdrip4ios.readthedocs.io/en/latest/display/appleWatch/
[fl30]: https://github.com/poml88/FLwatch/issues/30
[t1945]: https://github.com/nightscout/Trio/issues/1945
[xd760]: https://github.com/JohanDegraeve/xdripswift/issues/760
[lf869]: https://github.com/loopandlearn/LoopFollow/issues/869
[l2689]: https://github.com/LoopKit/Loop/pull/2689
[ryan]: https://github.com/sc0ttr0berts0n/ryan-alarm-groups/issues/1
[tbtl]: https://www.techbetweenthelines.com/iphone-alarm-no-sound-ios-27/
[fwd]: https://developer.apple.com/documentation/watchos-apps/taking-advantage-of-notification-forwarding
[act]: https://developer.apple.com/documentation/watchos-apps/adding-actions-to-notifications-on-watchos
[s108300]: https://support.apple.com/en-us/108300
[aod]: https://support.apple.com/en-us/105074
[dup]: https://developer.apple.com/forums/thread/765669
[flick]: https://www.apple.com/newsroom/2025/06/watchos-26-delivers-more-personalized-ways-to-stay-active-and-connected/

Apple's other pages behind this: [complications](https://developer.apple.com/design/human-interface-guidelines/complications) · [widgets](https://developer.apple.com/design/human-interface-guidelines/widgets) ·
[Digital Crown](https://developer.apple.com/design/human-interface-guidelines/digital-crown) · [notifications](https://developer.apple.com/design/human-interface-guidelines/notifications) · [Live Activities](https://developer.apple.com/design/human-interface-guidelines/live-activities) ·
[background tasks](https://developer.apple.com/documentation/watchkit/using-background-tasks) · [WCSession](https://developer.apple.com/documentation/watchconnectivity/wcsession) · [double tap](https://developer.apple.com/documentation/watchos-apps/enabling-double-tap) ·
[sharing a face](https://developer.apple.com/documentation/clockkit/sharing-an-apple-watch-face) · [always-on](https://developer.apple.com/documentation/watchos-apps/designing-your-app-for-the-always-on-state).
