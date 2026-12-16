---
apps: [android]
kind: fix
---
- **The glucose always stays in the status bar's Live Update**: with large text or a large display size Android could
  leave the number out and show only the arrow, sooner with *Active insulin beside the glucose*. Now what doesn't fit
  gives way (active insulin first), never the glucose (#315).
