---
apps: [android]
kind: fix
---
- **Health Connect gets every corrected reading.** A second correction of the same reading was ignored, and one that failed
  wasn't tried again, so the first value could stay there (#324).
- **Health Connect gets readings it refused for more than a day.** New readings it couldn't take for longer were never written (#324).
