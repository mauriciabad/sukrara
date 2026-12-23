---
apps: [android]
kind: fix
---
- **A sensor countdown no longer runs below zero**: the end's and the warm-up's drop their timer in the last minute, so they
  can't show *−00:02* while the next text is on its way.
