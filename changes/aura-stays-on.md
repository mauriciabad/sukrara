---
apps: [aura]
kind: fix
---
- **Sukrara Aura keeps going when the watch runs short of room for its pictures**: when the face was shown and dimmed at once, or its look changed right after it appeared, it could stop and leave the watch's own face in its place. Now it shows the time and your glucose plainly for a moment and goes on. The same if it ever gets data it doesn't expect ([#365](https://github.com/mauriciabad/sukrara/issues/365)).
