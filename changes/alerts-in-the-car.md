---
apps: [android]
kind: fix
---
- **Alerts also ring while Android silences notifications**, as it does while the phone is connected to Android Auto, in a call, or when
  another app asks for quiet, such as a watch's. Sukrara now notices when Android didn't play an alert and rings by itself a few
  seconds later, from the phone's speaker, never louder than your alarm volume; in a call quietly,
  but as loud as ever while the phone is still ringing with it. What you silenced yourself stays
  silent. Cars and phones differ, so try it in yours, parked: Settings › Alerts › an alert › *Send a test alert* (#372).
- **With Android's *Vibrate only when unlocked* on, alerts ring too.** While you use the phone an alert buzzes, and about 3 seconds
  later it rings aloud. For an alert that should only buzz, choose *No sound* in its settings (#372).
- **A Garmin watch buzzes again** each time the phone tries an alert that it couldn't sound, and keeps showing it in between. It says
  alerts while your phone is locked, as before (#377).
- **Followers hear of an alert first**, before your phone shows it, also when Android hangs; and your phone rings then too (#367).
