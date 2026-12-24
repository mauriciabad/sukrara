---
apps: [mac]
kind: fix
---
- **A save that a crash or a full disk cuts off takes no other reading or pump entry with it.** The next one could be lost too, and
  pump entries that came while the disk was full (#385).
