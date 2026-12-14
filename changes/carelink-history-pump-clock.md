---
apps: [android]
kind: fix
---
- **CareLink history and the pump's clock**: when the readings couldn't line the pump's clock up, history brought back from CareLink was placed on the phone's time zone; with the pump's clock an hour off it (travel, summer time not changed on the pump) each bolus and meal showed twice, an hour apart. It now takes the pump's clock as CareLink's live data last saw it.
