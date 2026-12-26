---
apps: [aura]
kind: fix
---
- **Sukrara Aura no longer runs short of room for its pictures**: when the face was shown and dimmed at once, or its look changed right after it appeared, it could stop and leave the watch's own face in its place. Its pictures now take less than half the memory they did, and the face looks the same. If a frame still can't be drawn, or the face gets data it doesn't expect, it shows the time and your glucose plainly for a moment and goes on ([#365](https://github.com/mauriciabad/sukrara/issues/365)).
