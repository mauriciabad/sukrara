---
apps: [android, mac]
kind: fix
---
- **No *Take insulin* when Sukrara can't tell whether your pump corrects by itself**: with a pump that never says it, like
  the Medtrum Nano through EasyView, a high now shows no pill asking for insulin, since a dose on top of the pump's own
  would be a double one. The high alert rings as always, and *Take insulin* still shows while the pump says it is in manual,
  limited or off, or insulin is paused.
