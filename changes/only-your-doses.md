---
apps: [android]
kind: fix
---
- **Only your insulin and carbs go to your followers**: when a phone went from someone else's glucose to your own, that person's treatments of the last 30 days could reach your followers as yours, and could go up to LibreView, Nightscout or Tidepool. Now nothing is shared, uploaded or exported until the earlier history is deleted; your glucose and alerts go on meanwhile. If it can't be deleted, because the phone is full, Sukrara keeps trying and says so on the home screen. What you log for someone else is never sent as yours either ([#402](https://github.com/mauriciabad/sukrara/issues/402)).
