---
apps: [android]
kind: fix
features: [alerts.reliability]
not-mac: macOS plays the notification's sound, and Sukrara takes nothing else that plays for it
not-iphone: iOS plays the notification's sound, and Sukrara takes nothing else that plays for it
not-windows: Windows plays the notification's sound, and Sukrara takes nothing else that plays for it
---
- **An alert no longer stays silent because another app beeped.** While you dictate to an app or talk to an assistant, Android keeps every
  notification's sound back, and Sukrara sounds the alert itself. It could take the other app's beep for the alert and stay silent. That could
  happen to an alert at notification volume: the first one after Sukrara had started, or any whose sound you had picked in Android's settings (#431).
