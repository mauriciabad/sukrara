---
apps: [garmin-app]
kind: fix
features: [wrist.log, wrist.mute]
---
- **An old mute never silences an alert, and the watch says *muted* only once your phone did it.** *Mute* and *Remind less* wait 10 minutes at most for
  the phone, then your alerts go on; *Mute* on Garmin's notification said *muted* before the phone had answered. What you log or mute on the watch needs a
  Sukrara for Android that takes it. When this version of the watch app came out, none did yet: log and mute on your phone until one does.
- **The watch says when something wasn't logged.** *Waiting for the phone* just went away, also for a dose the phone never logged. Now the glance says
  *Not logged*, and the app what and when, until you have seen it. That happens to what you logged before your phone could take it, as you
  may have logged it on the phone meanwhile: the phone lists it, and a tap there logs it. *Already logged by your pen?* is asked when you open the app, if it
  came while you weren't looking ([#429](https://github.com/mauriciabad/sukrara/issues/429)).
