---
apps: [android, mac]
kind: fix
features: [alerts.night]
not-iphone: it does the same from its first version; nobody has had it without
not-windows: it does the same from its first version; nobody has had it without
not-garmin: the watch shows the phone's alerts, whose rules these are
---
- **Night alerts start as a copy of your alerts by day.** Turn them on for the first time and every alert is at night as you have it by
  day; then change what should be different. Before, they started from Sukrara's own levels, whatever you had chosen. Turned off and on
  again, or with the day changed later, they stay as you left them. What you have already set for the night doesn't change (#405).
- **If you follow somebody with *Their settings* and never set night alerts on your device, the night now goes by your day.** Have *Low*
  ring like an alarm by day and **from this version it rings like an alarm at night too**, also in *Do Not Disturb*; until now it was an
  ordinary notification while their night alerts were on. It works both ways: what you make quieter by day from now on is quieter at night
  too (#405).
- **Not if *Very low*, *Extremely high* or *No data* was quieter on your device by day when you updated.** So that no night gets quieter by
  the update, it then stores a night of your own: those three as loud as before, the rest as by day at that moment. That night stays as it
  is when you change the day: *Low* made to ring like an alarm later is still a notification at night, until you change it there too (#405).
- **Every alert's page says how it comes at night**, right under *Like an alarm* while night alerts are on: *At night too* while it goes by the day, or *At
  night: a notification*. From there you change the night (#405).
