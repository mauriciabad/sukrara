---
apps: [mac, iphone]
kind: fix
features: [source.juggluco]
not-android: The race was in the Swift LAN reader. Android uses its own Kotlin implementation.
not-windows: Windows uses the Kotlin reader, not the Swift history task.
---
- **Juggluco on the home network** discards a late history page after reconnecting, so readings from another phone at the same address stay out of the previous history.
