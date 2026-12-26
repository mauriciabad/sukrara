---
apps: [android]
kind: fix
features: [alerts.sounds]
not-mac: its System sound is macOS's own, which macOS plays by itself
not-iphone: its System sound is iOS's own, which iOS plays by itself
not-windows: its System sound is Windows's own, which Windows plays by itself
---
- **Alerts with *System sound* are heard.** If you had chosen *System sound* for your alerts, they showed and vibrated but made no sound, though
  *Play sound* in the settings did. Now they play your phone's notification sound, or Sukrara's own if your phone has none (#433).
