---
apps: [android]
kind: fix
features: [pump.rings]
not-mac: it reads no sensor itself
not-iphone: nobody has its pump yet
not-windows: it reads no sensor itself
---
- **With a sensor that Sukrara reads itself, *Your Pump* no longer keeps lows silent.** That pump never gets this sensor's glucose, so it
  couldn't ring for them. *Where alerts ring* says so. AAPS gets it from Sukrara, so with AAPS nothing changes.
