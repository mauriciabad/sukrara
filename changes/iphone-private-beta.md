---
apps: [iphone]
kind: feature
not-android: TestFlight warnings and AlarmKit permissions are iPhone only. The shared Android LibreView uploader is unchanged.
not-mac: The desktop widget keeps the opaque image needed for dimmed desktops. No iPhone handover or AlarmKit.
not-windows: Widgets board uses its own renderer and has no iPhone sensor setup or TestFlight.
features: [app.setup, glance.widgets, send.libreview]
---
- **Private iPhone testing** for FreeStyle Libre 3. Choose silent-mode alarms for highs as well as lows, review sensor handover before scanning, and choose what to send to LibreView. Home Screen widgets use the iOS background unless you pick Sukrara's.
