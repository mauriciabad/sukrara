---
apps: [android]
kind: fix
---
- **No data doesn't ring for a moment when Android restarts Sukrara.** Past a sensor's end or while a new one warmed up, *No glucose
  data* could ring and go away again, also at night. Sukrara now gives the source up to 2 minutes to say which sensor is on (#386).
