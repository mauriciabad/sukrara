---
apps: [android]
kind: fix
---
- **Omnipod 5 with Sukrara installed from a file**: allowing notification access now walks you through the steps Android
  asks for, in the order that works. Before, it opened App info too early, where *Allow restricted settings* isn't there yet.
