---
apps: [android]
kind: fix
---
- **A change of Nightscout site cut short goes on with the site before.** If Sukrara was closed at the wrong moment, it read the
  old address with the new token, and readings stopped until you connected again (#323).
