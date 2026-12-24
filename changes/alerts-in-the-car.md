---
apps: [android]
kind: fix
---
- **Alerts also ring while Android silences notifications**, as it does while the phone is connected to Android Auto, in a call, or when
  another app asks for quiet, such as a watch's. Sukrara now notices when Android didn't play an alert and rings by itself a few
  seconds later, never louder than your alarm volume; in a call quietly. What you silenced yourself stays silent. In the car the sound
  comes from the phone's own speaker, not the car's. With Do Not Disturb on, it has to allow alarms for that: where it lets only
  reminders through, an alert can only vibrate in the car, up to three times a minute apart and then at its next repeat. Cars and
  phones differ, so try it in yours, parked: Settings › Alerts › an alert › *Send a test alert* (#372).
- **With Android's *Vibrate only when unlocked* on, alerts ring too.** While you use the phone an alert buzzes, and about 3 seconds
  later it rings aloud. For an alert that should only buzz, choose *No sound* in its settings (#372).
- **Followers hear of an alert first**, before your phone shows it, also when Android hangs; and your phone rings then too (#367).
