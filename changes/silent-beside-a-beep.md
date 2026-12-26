---
apps: [android]
kind: fix
features: [alerts.reliability]
not-mac: macOS plays the notification's sound, and Sukrara takes nothing else that plays for it
not-iphone: iOS plays the notification's sound, and Sukrara takes nothing else that plays for it
not-windows: Windows plays the notification's sound, and Sukrara takes nothing else that plays for it
---
- **An alert no longer stays silent because another app beeped.** While you dictated to another app, or talked to an assistant, Android keeps every
  notification's sound back, and Sukrara then sounds the alert itself. It could take the other app's beep for the alert and stay silent: with the
  first alert after Sukrara had started, and with any alert whose sound you had chosen in Android's settings (#431).
