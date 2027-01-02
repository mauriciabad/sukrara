---
apps: [android]
kind: fix
features: [glance.car, glance.metrics]
not-mac: The Android Auto callers now use the existing treatment selection. The Mac card already receives the treatment from CardAlertsMapping.swift.
not-windows: The Windows card already receives the treatment from CardAlertsMapping.cs. There is no Android Auto cover.
not-iphone: Android Auto shares the Android card renderer with the phone's widgets and notification.
---
- **Android Auto** now shows recent rapid insulin or carbs in place of a lower-priority metric just like the widget and notification. This also applies to the music cover when it has room.
