# Decided by the coordinator, 26 Dec 5:12 AM (the owner sleeps; told in the morning)

1. **iCloud Keychain (P10): no key leaves the iPhone without a yes.** The first invite asks, with the switch on. An iPhone that already shares is NOT changed at its next start: the switch stays off there until the person turns it on; the sharing page offers it once, quietly. The privacy page says so.
2. **`alerts.ringsHold` and *Pump without Sukrara* (P2): a low or very low is never made silent by the pump alone.** Whatever makes lows silent asks the same question as every other quieter choice. In doubt (pump not known, old, another person's) = Sukrara rings.
3. **A followed person's pump alarms (P1): the same default as Android**, no louder and no more often; if Android has them off, off.
4. **Pens (P8): a read is shown before it is logged** (Android logs at once with Undo). Stays: no dose without a yes. ✓ on the read's page, with the doses in sight, is that yes.
5. **Siri (P5): `Log Carbs` with *Save Carbs* saves at once** (the button is the yes); insulin always asks. What a locked iPhone may say: as the Lock Screen widgets and notifications already do, by the same setting. The `audio` background mode stays only if a test shows that reading aloud needs it; note it for the store.
6. **Medtronic/other makers' logos: none** in the iPhone app (App Store).
7. **HealthKit (P7): off until the app id has it** (coordinator does it after Mac 0.24.2 is out).
8. **Fine-Tuning (P12): a longer wait before a low** asks first, as every quieter choice.
9. *Data Not Collected* and what Apple's reviewer sees: later, before the store, the owner's.
10. **Spoken or written sentences log nothing on the iPhone yet** (5:25 AM): the review of assist-words found ten blocking faults (a long-acting correction read as rapid). One flag, off in every build, with a test; explicit fields stay. On only with the reviewed commit and the dose reviewer.
11. **Share over Bluetooth is off on every iPhone until the person turns it on** (its cost over a night isn't measured), also where sharing is on already.
12. **Pens: on in our own installs, out of TestFlight and store builds** (the reader is a port of xDrip+, GPL-3).
13. **LibreView upload on the iPhone: `SUKRARA_LIBREVIEW` stays NO** in every build until the owner has answered question E (TestFlight only at first, recommended); greyed with its reason.
14. **P13's iPhone test ends Sukrara for up to 5 minutes:** only by day, with the owner told and awake, never with a low now or in the last half hour. TRAIN doesn't run it by itself.
10b. (6:00 AM) assist-words failed its second review too (192 of 2,090 new sentences "clear" and wrong); it's being built differently. When sentences come back one day: **a sentence never saves by a spoken or tapped yes alone. It fills in the form (kind and amount in sight, changeable there), and the form saves.** Also with "clear". `QuickLog.swift`'s yes/no without the form for a sentence goes away with the flag's next change.
    Not for ever: the owner wishes (said in the assistants session, #200) that treatments are saved as they are said, without the form, some day. That is theirs to decide, once real voices have been measured with the rebuilt rules.
11. ***Share over Bluetooth* is OFF on every iPhone until the person turns it on** (P9), also where sharing is on already: what it costs the battery, and the sensor's own link, in a night isn't measured (docs/62 row 13: a night each way). `KeptSharing.nearby` nil = off. After that night: Android's default (on), one line in `LiveShare` and the test `overBluetoothIsOffUntilItIsAskedFor`.

- **26 Dec, 12:30 PM, the owner on what the watch app opens on:** "i like A, but i also see B valuable to users that dont want much data. can we have both and let the user pick? Default A". So: both, a choice with a picture of each, A by default.

- **26 Dec, 2:40 PM, alerts beside a pump (*Your Pump*), iPhone:** the rule "Sukrara rings itself while it reads the sensor itself, for the pump doesn't hear it" stays on the iPhone (Libre 3 only), as in the version on the test iPhone; on Android it is taken out until the right rule (by the flow map, asks nobody's answer away) is made and the owner has said yes. Told at 2:40 PM.

- **26 Dec, 7:28 PM, the owner on 15g / 20g inside an alert on the watch:** "i dont care, use recommended": they ask once more before anything is logged. On the app's own page one tap with *Undo*.

- **27 December 2026, the owner:** TestFlight first, for one tester whose sensor is a Libre 3 and who needs LibreView: so **LibreView upload is on in TestFlight builds**. Uploading the iPhone and watch app there and sending the build to Apple's beta check: yes. The App Store: not yet. The watch's tap during an alarm is tried another day and blocks nothing.
