---
apps: [android]
kind: fix
---
- **A phone that restarts in the night and stays locked no longer keeps quiet about a sensor's end**: where Sukrara can't read before
  the first unlock, it rings once as *No data · unlock your phone* also when the sensor's end has passed. If *No data* is off for the
  night and *Sensor ended* already showed without sound, that waits for the morning (#362).
