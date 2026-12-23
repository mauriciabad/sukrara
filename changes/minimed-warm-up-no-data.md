---
apps: [android]
kind: fix
---
- **MiniMed: No data stays quiet while a new sensor warms up**, for up to 2 h 15 min while MiniMed Mobile shows its warm-up message.
  It used to ring after 15 minutes, or sooner. A sensor that never starts still rings (#344).
