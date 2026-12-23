---
apps: [android]
kind: fix
---
- **An alert can't get lost when the phone is slow**: right after a restart, or when the phone wakes up for an alert, Sukrara has a few
  seconds to check. If they ran out just before the sound, the alert counted as given: a low was silent for 5 minutes,
  *No data* for an hour. Now it always sounds (#361).
