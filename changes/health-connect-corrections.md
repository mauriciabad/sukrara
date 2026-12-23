---
apps: [android]
kind: fix
---
- **Health Connect gets every corrected reading.** A second correction of the same reading was ignored, and one that failed
  wasn't tried again, so the first value could stay there (#324).
