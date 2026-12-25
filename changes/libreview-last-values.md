---
apps: [android]
kind: fix
features: [send.libreview]
not-iphone: the iPhone doesn't send to LibreView yet
---
- **A sensor's last glucose reaches LibreView when you change sensors without internet**: what hadn't gone up yet was lost the moment the
  next sensor began. Now it goes up first, once you're online again.
