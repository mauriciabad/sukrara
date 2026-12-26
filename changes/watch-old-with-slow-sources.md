---
apps: [android, aura, garmin-app, garmin-field, face-sdk]
kind: fix
features: [wrist.fresh, wrist.alerts, wrist.complications, wrist.record, wrist.sdk]
---
- **A glucose from a source that sends every 5 minutes no longer goes old too soon on a Garmin watch**: with a Dexcom, a MiniMed pump or Nightscout the watch struck a good value through at 5 minutes, before the next one could arrive, and a low could leave your wrist and buzz again with the next reading. Now the phone tells the watch when its glucose turns old, so both strike it at the same moment, once the next reading is overdue (7 to 8 minutes). A Libre 3 sends every minute, and nothing changes with it. It needs the new version of Sukrara on the phone and on the watch; until you have both, the watch goes on as before ([#418](https://github.com/mauriciabad/sukrara/issues/418)).
