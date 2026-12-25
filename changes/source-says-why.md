---
apps: [android]
kind: fix
features: [source.librelinkup, source.dexcom_share]
not-mac: its sources take the state and publish it without waiting in between (checked at every publish of the two)
not-iphone: it runs the Mac's own two sources
not-windows: part of its first release
---
- **With LibreLinkUp or Dexcom Share, Sukrara goes on saying what's wrong.** When the person no longer shares with you, or the service
  is down, it could go back to *Connecting* right after saying so, until the next try, up to an hour later. *No data* could then ring
  though the sensor had ended, where it stays quiet. No alert was ever missed by it.
