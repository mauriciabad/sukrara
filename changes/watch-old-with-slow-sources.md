---
apps: [android, aura, garmin-app, garmin-field]
kind: fix
features: [wrist.fresh, wrist.alerts, wrist.complications, wrist.record]
---
- **A glucose from a source that sends every 5 minutes no longer goes old too soon on a Garmin watch**: with a Dexcom, a MiniMed pump or Nightscout the watch struck a good value through at 5 minutes, before the next one could arrive, and a low could leave your wrist and buzz again with the next reading. Now the phone tells the watch when its glucose turns old, so both strike it at the same moment, once the next reading is overdue (7 to 8 minutes). On other watch faces, where nothing says how old a glucose is, it leaves within a minute of going old even when Garmin Connect loses Sukrara's messages; until now it could stay there until it was 10 minutes old, or be gone for hours. A Libre 3 sends every minute, and nothing changes with it. It needs the new version of Sukrara on the phone and on the watch; until you have both, the watch goes on as before ([#418](https://github.com/mauriciabad/sukrara/issues/418)).
