---
apps: [android]
kind: fix
---
- **A new sensor put on while the last one still sends warms up as any other**: the last one's readings no longer count as
  the new one's, so the card says *Warming up*, and *No data* stays quiet until the warm-up is over.
