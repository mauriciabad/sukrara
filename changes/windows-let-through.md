---
apps: [windows]
kind: fix
features: [alerts.dnd]
not-android: Android asks for its Do Not Disturb access as the button is pressed
not-mac: macOS allows Time Sensitive notifications from the start
not-iphone: iOS allows Time Sensitive notifications from the start
---
- **Let Sukrara through asks at once.** Turn it on in Settings › Alerts and Windows asks right away whether Sukrara may show important
  notifications. Before, it asked at the first alert, which waited meanwhile. Until you allow it, the page says so.
