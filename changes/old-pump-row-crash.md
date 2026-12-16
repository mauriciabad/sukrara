---
apps: [android, mac]
kind: fix
---
- **A pump entry with a wrong date can't stop Sukrara any more**: one saved suspend dated many years ago (a pump or a cloud with a wrong clock) used up the app's memory every time it started, so it crashed again and again and restarting it didn't help. Sukrara now leaves such an entry out, and never works through more than the 15 days it shows.
