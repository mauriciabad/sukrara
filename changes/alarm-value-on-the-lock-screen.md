---
apps: [android]
kind: fix
---
- **The notification keeps your glucose to itself on a locked phone when you turned it off there** (Settings › Status bar,
  *On the lock screen*). The number was still in the status bar's icon over an alarm or a call and on the always-on display, in
  an alarm's notification for the ten seconds it rings, and everywhere if Android shows sensitive notifications. Now the
  notification says only that Sukrara is monitoring, or which alert it is, until you unlock. With *Separate alert notifications*
  the alerts still give the value, unless Android hides sensitive notifications. The status bar text and the lock screen widget
  show it as before (#370).
