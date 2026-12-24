---
apps: [android, mac]
kind: fix
---
- **Two sensors in Juggluco no longer mix in one line.** With the next sensor already on, Juggluco reads both, and Sukrara took the values of either: the line and the arrow jumped, and alerts acted on the mix. Now Sukrara stays with the sensor it reads while that one gives readings, and changes to the other 14 minutes after it stops. Settings › Sensor (Android) and Settings › Source (Mac) say which one it uses, with *Use the other now* ([#374](https://github.com/mauriciabad/sukrara/issues/374)).
