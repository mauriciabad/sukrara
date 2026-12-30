---
apps: [face-sdk]
kind: fix
features: [wrist.sdk]
---
- **A glucose turns old when Sukrara on the phone says so**: `Reading.freshness` is `STRUCK` from the payload's new `g.old`, 5 minutes after a reading of a source that sends every minute and 7 to 8 minutes after one of a source that sends every 5, where it was always 5. A face that uses `Reading` needs no change. `SukraraFace.oldAt(g)` is that second. A face that calls `SukraraFace.freshness` itself: it takes the payload's `g` and the phone's time now, no longer an age ([#418](https://github.com/mauriciabad/sukrara/issues/418)).
