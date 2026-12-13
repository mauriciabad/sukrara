---
apps: [android]
kind: fix
---
- **Notification access when Android blocks it**: installed from the GitHub APK (a browser or a file manager), Android
  refuses MiniMed Mobile's notification access with *App was denied access*. Setup's MiniMed checklist now shows the way
  past it in three steps that tick as you go, in Android's own words: try it once, *App info › ⋮ › Allow restricted
  settings* (one button opens App info), then the access page opens again by itself. Settings › Source and home's
  *Allow* lead to the same steps; Google Play installs never see them (#216).
