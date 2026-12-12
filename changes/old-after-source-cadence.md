---
apps: [android, mac]
kind: fix
---
- **No more "old" value just before a MiniMed reading**: a value turns old (struck through and grey) once the source's
  next reading is overdue, never before 5 min. A source that sends every 5 min and about a minute late (MiniMed's
  notification or CareLink, a Dexcom, a 5-minute Nightscout uploader) no longer shows its value as old for the last
  minute before each new one, also right after setup; a missed reading still shows as old about a minute after it was due. 1-minute sensors
  are unchanged (#216).
