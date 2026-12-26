---
apps: [android]
kind: fix
features: [pump.set, glance.widgets, glance.notification]
not-mac: the panel, the menu bar and the widgets are drawn from one card, with every entry of the log
not-iphone: home, the widgets and the Live Activity are drawn from the same log, whole
not-windows: the panel and the widgets are drawn from one card, with 90 days of the log
---
- **The widgets show the infusion set you wear, as the app does.** A day after you logged a set change, the widgets, the notification, the
  lock screen and the car went back to the set before (*−5d* in red beside *5d* in the app) or showed none. If your pump doesn't send its
  boluses, the reservoir's time left was too long there too.
