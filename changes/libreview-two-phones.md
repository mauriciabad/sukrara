---
apps: [android]
kind: fix
features: [send.libreview]
not-iphone: the iPhone doesn't send to LibreView yet
---
- **A sensor that was on another phone, or in the Libre app, no longer puts the same hours twice into LibreView** when it comes back: this phone
  sends by itself what it read, and what the sensor kept for it while nobody else can have sent it. *Send earlier glucose* still sends the
  rest if you want it. And changing over from the Libre app no longer leaves a quarter of an hour out.
