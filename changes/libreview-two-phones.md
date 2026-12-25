---
apps: [android]
kind: fix
features: [send.libreview]
not-iphone: the iPhone doesn't send to LibreView yet
---
- **A sensor that was on another phone, or in the Libre app, no longer puts the same hours twice into LibreView** when it comes back: only what
  nobody else can have sent goes up by itself. The rest waits, also over a restart and the next sensor, and *Send earlier glucose* sends the
  rest if you want it. And changing over from the Libre app no longer leaves a quarter of an hour out.
