# Sukrara for iPhone and Apple Watch: what is left

*29 December 2026.* For whoever goes on: what to do, in which order, and on which branch it lies. The overview for everybody is
[#425](https://github.com/mauriciabad/sukrara/issues/425), the working notes and scripts behind each step in [`notes/`](notes/README.md). Take a line out when it is done; delete this file when it is empty.

## Where it stands

| Branch | Holds | State |
|---|---|---|
| `next` | iPhone integration with the stricter treatment-history checks | see #425 for release status |
| `ios-next` | the version after: *Unmute* rings, safer clearing of alerts (`Outside/Seats.swift`), the pump's pages, CareLink's last 90 days, Siri's answers (asking off) | tested, tried on a real iPhone; integrated at 781602692 |
| `ios-watch-all` | that version and the Apple Watch app (1f44590b4, build 12262032) | on a real iPhone and a Series 10: opens, shows the card. Lacks the last two commits of `ios-next` |
| `clock-behind` | the device's own clock is wrong (#396): Android, Mac, iPhone | alert timelines green; four Mac tests corrected, not run |
| `sensors-next` | Dexcom G7 / ONE+ / Stelo beside the Dexcom app | tested with packets; never built as an app, no pictures |
| `answers-next` | one commit, e466144aa: Siri may be asked | waits for `clock-behind` and a reader |
| `assist-voice-iphone` | the microphone (#438) | written, off |

Tried on a real iPhone (26 December): an alarm through silent mode, a high that rings, repeats while locked and stops, *Mute* from the Lock Screen.
**Not seen yet:** a whole night with a sensor of its own, the watch's tap at an alarm with Sukrara open on the watch.

## 1. Private iPhone beta for one Libre 3 wearer

- [Build and review steps](README.md#private-iphone-beta). LibreView is on for TestFlight only by explicit build setting.
  Pens, HealthKit, Apple Watch and asking Siri are off. Do not change capabilities shared with the Mac.
- The intermittent LibreView test failure was a frozen test timestamp before the uploader's consent cutoff. Forced a three-second gap
  and observed zero insulin entries, then one after aligning the clock. Covered direct-sensor doses, stopping and retraction on the
  local fake. **Real LibreView delivery and a new sensor start are unverified**. The tester should check the first readings and
  confirmed dose in her own account. Do not log it twice.
- Apple accepted build 0.0.1 (261229.231.22 in TestFlight, from `add9020d2`) for beta review. The previous upload
  failed processing and cannot be installed. The private iPhone group has one tester and automatic notification on.
  Check the invitation status in App Store Connect after approval before sending anything manually. No public link.
  [#425](https://github.com/mauriciabad/sukrara/issues/425) tracks the current status.
- The unknown Libre app test now waits for the uploader's asynchronous status update. The upload rules are unchanged.
- Before relying on it, test a whole night with an independent backup alarm, the iPhone locked and receiving a Libre 3 directly.
  Check the real Home Screen in light, dark, clear and tinted modes, plus StandBy. Simulator previews cannot prove placement.
- CareLink is outside this test. Recheck automatic history and token renewal under load before broader use.

## 2. The Apple Watch app

- **The graph's own page never comes to rest** when it is opened from the first page, so the tap is off. Not the crown, focus, the bar or the push; opened by itself it works.
- *Repeat as Usual* under an alert doesn't silence the alarm that rings on the iPhone.
- A second look at `WatchOutbox.expire` and `hear`, `WatchDesk.undo`, `PhoneCenter.answeredOnWatch`.
- Never seen: what follows a press (*Logged*, *Undo*), muting and answering an alert, a low's alert, the complications, *Carbs* on 42 mm.
- 15g and 20g inside an alert ask once more; on the app's own page one tap with *Undo* (decided).
- To find out on a real watch: does dismissing an alert on the wrist end the iPhone's alarm? If so, the owner decides.
- In a development install the watch app doesn't come over from the iPhone by itself: `xcrun devicectl device install app --device <watch> …/Sukrara.app/Watch/SukraraWatch.app`.
  *Developer Mode* shows on the watch only after pairing was begun in Xcode's Device Hub.

## 3. Then

- **The clock** (`clock-behind`): its four Mac tests, a second reader (can a right reading ever be hidden?), the join, every timeline.
  Windows (C#): doses are stamped with the corrected time, a reading dated ahead by the wearer's phone is hidden once that phone is put right, and
  `MiniMedTest.theClockBehind` runs over `HeardClock` instead of a plain clock: until then it proves nothing.
- **Asking Siri** (`answers-next`): after the clock. A reader first: are two relays enough to say that nothing was logged?
- **Dexcom G7** (`sensors-next`): join `ios-next`; every timeline and the Libre 3's tests with it; three rules never seen red (a choice broken off
  halfway, missing readings after a restart, an early end); the app built, pictures; a reader for `SensorCentral` (no test reaches it), what crosses from Kotlin's
  thread to the main actor, and switching sensors when the app ends halfway. A G7 is heard by some pumps:
  *Your Pump* counts beside it, as beside no Libre 3 (SPEC §2). Accu-Chek SmartGuide, the G6 and AiDEX X aren't written.
- **Apple Health**: HealthKit on the app's id. It voids the Mac's two profiles: make them again at once.
- **Followers whose iPhone is locked**: iOS puts Sukrara to sleep, so it rings only while it is open. Needs the push relay ([docs/62](../../docs/62-apple-background.md)).
- The App Store: what a reviewer needs to see (reading aloud in the background, Bluetooth sharing with two iPhones), texts that say *Android*.
