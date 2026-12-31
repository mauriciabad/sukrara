---
apps: [android]
kind: fix
features: [glance.notification]
not-iphone: The iPhone uses a Live Activity. This fixes an Android notification layout.
---
- **Glucose alerts fit inside the pop-up.** On some phones the rounded corners cut into the alert title and the
  bottom of the card could hide the reading time or pump details. The pop-up now uses the compact row with room
  around it. The expanded notification still shows the full card and graph ([#452](https://github.com/mauriciabad/sukrara/issues/452)).
