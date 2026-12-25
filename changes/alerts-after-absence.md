---
apps: [android, mac]
kind: fix
features: [alerts.mute, alerts.kinds]
---
- **Alerts are right when Sukrara starts again after a while**, for example after an update or a restart. If *Mute all* ended meanwhile
  and you are still low, the low rings: before, it came back without a sound and rang only at its next repeat, or never with repeats off.
  And an old low no longer stays on the screen when its glucose is over 15 minutes old. An alert that already rang comes back without a
  sound, also with repeats off (#406).
