---
apps: [aura, garmin-app, garmin-field, face-sdk]
kind: feature
---
- **Quicker messages from the phone**: the glucose history comes packed, a character per reading instead of a number, and the watch app's day of it as many points as its chart can show (every 5 minutes for the last 12 hours, every 10 before), so the watch app's message for a full day is a third smaller (3.8 → 2.6 KB) and reaches the watch seconds sooner; a face's is up to a fifth smaller (720 → 580 bytes), the data field's up to a third (460 → 320). Needs Sukrara for Android with the same watch format (6): until both are updated, the watch keeps the current glucose and says which one to update ([#255](https://github.com/mauriciabad/sukrara/issues/255)).
