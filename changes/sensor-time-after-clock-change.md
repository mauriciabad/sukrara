---
apps: [android]
kind: fix
---
- **Accu-Chek SmartGuide and Aidex X readings keep coming after your phone's clock is changed.** When the clock was set back
  (by you, or a wrong time put right), Sukrara dropped every new reading of these sensors: a SmartGuide's until it
  connected again, an Aidex X's until the clock had caught up. Only *No data* rang. Set forward, they looked old and didn't
  reach the alerts. Now the next reading counts right away, at the right time, and the sensor's end moves with the clock.
  Changing time zone was never affected (#357).
