---
apps: [android]
kind: fix
---
- **Pen reads never cover the screen**: a pen tapped to the phone from any app now shows its result as a heads-up notification with *Undo* and *Add treatment*, and you can keep scrolling the app behind it ([#235](https://github.com/mauriciabad/sukrara/issues/235)); the card stays only when the read asks you something (*Turn on*, *Log 1.5u*, *Same injection*, *Review*). The *Pen reads* notification channel is new, so any change you made to the old *Pen doses* channel starts over, and *Notification after each read* is gone from Settings.
