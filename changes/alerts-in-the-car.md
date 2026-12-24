---
apps: [android]
kind: fix
---
- **Alerts are heard in the car and during a call.** While the phone is connected to Android Auto, or in a call, Android silences
  every notification, alerts too. Sukrara now notices when Android didn't play an alert and plays it itself, a few seconds later,
  on the phone's speaker, with its vibration and at the volume you chose; in a call quietly. What you silenced stays silent. Try it
  in your car: Settings › an alert › *Send a test alert* (#372).
- **Followers hear of an alert first**, before your phone shows it, also when Android hangs; and your phone rings then too (#367).
