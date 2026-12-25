---
apps: [android, mac]
kind: fix
features: [alerts.mute, alerts.kinds]
not-iphone: it does the same; nobody has had it without
not-windows: it does the same; nobody has had it without
not-garmin: a mute set on the watch is the phone's, whose rules these are
---
- **Alerts are right when Sukrara starts again after a while**, for example after an update or a restart. If *Mute all*, or a mute of
  low alerts alone, ended meanwhile and you are still low, the low rings: before, it could come back without a sound and ring only at
  its next repeat, or never with repeats off. And an old low no longer stays on the screen when its glucose is over 15 minutes old. A
  low or a high that already rang comes back without a sound, also with repeats off (#406).
