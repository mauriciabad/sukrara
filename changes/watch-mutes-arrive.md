---
apps: [garmin-app]
kind: fix
features: [wrist.log, wrist.mute]
---
- **Muting from the watch works**, with the Sukrara for Android that takes it. *Mute* and *Remind less* wait 10 minutes at most for a phone out of
  reach, then your alerts go on: an old press never silences one. *Mute* on Garmin's notification says *muted* only once the phone did it. What you log still waits as long as it takes for a phone out of reach,
  and *Already logged by your pen?* is asked when you open the app, if it came while you weren't looking.
- **The watch says when something wasn't logged.** *Waiting for the phone* just went away, also for a dose the phone never logged. Now the glance says
  *Not logged*, and the app what and when, until you have seen it. That happens to what you logged before your phone had sent the watch its key, as you
  may have logged it on the phone meanwhile: the phone lists it, and a tap there logs it
  ([#429](https://github.com/mauriciabad/sukrara/issues/429)).
