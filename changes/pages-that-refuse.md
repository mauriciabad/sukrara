---
apps: [android]
kind: fix
---
- **A button that opens another app's page never closes Sukrara**: on Android 17, *Open Health Connect* could crash it, because Android keeps that page for itself. Sukrara now opens Health Connect instead. Every button like it opens the next best page, or says *This phone can't open that screen*.
