---
apps: [android]
kind: fix
---
- **After your phone's clock is changed, a Libre 3 that reconnects no longer fills the gap with values an hour off.** What the
  sensor kept while it was out of reach was timed by the clock from when you scanned it. With that clock set back an hour, the
  last minutes showed your glucose from an hour before, and an old low could ring. Those values now land where they belong,
  and the sensor's end moves with the clock too (#358).
