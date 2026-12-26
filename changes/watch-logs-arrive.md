---
apps: [android]
kind: fix
features: [wrist.log, wrist.mute]
not-iphone: Garmin watches pair with the Android app only
not-mac: a watch pairs with a phone, not with a Mac
not-garmin: the watch app's side has its own file, watch-mutes-arrive.md
not-windows: a watch pairs with a phone, not with a PC
---
- **What you log on your Garmin watch now reaches the phone.** Until now it never did: insulin and carbs logged in Sukrara on the watch, and
  what you muted there, stayed on it as *Waiting for the phone*. After this update they arrive within seconds. **What was already waiting isn't
  logged by itself**, as you may have logged it again on the phone, and an old mute never silences an alert. The phone tells you once, without a
  sound, *Not logged from your watch*, and in Settings › Share with apps › Garmin you can log each of the last day with a tap. What you undo on the watch while it waits never gets into the log. Muting from the watch
  also needs the watch app's next version; until then nothing you mute there is muted, also where the watch says it is
  ([#429](https://github.com/mauriciabad/sukrara/issues/429)).
