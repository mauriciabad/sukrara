---
apps: [android]
kind: fix
features: [alerts.nodata]
not-iphone: it does the same from its first version; nobody has had it without
not-mac: it reads no sensor, so nobody scans one with it
not-windows: it reads no sensor, so nobody scans one with it
---
- **After you scan your sensor, No data counts from the scan.** If it had already rung and you scanned the sensor again, the next one
  could take up to an hour. Now the one on screen goes, and if no glucose comes it rings again 20 minutes after the scan, or after the
  minutes you set (a new sensor: once its warm-up is over). Nor does it ring any more at the scan of a sensor that already runs, when
  the one before it had ended. Whatever you had muted stays muted ([#416](https://github.com/mauriciabad/sukrara/issues/416)).
