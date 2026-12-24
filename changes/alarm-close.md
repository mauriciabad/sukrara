---
apps: [android]
kind: fix
---
- ***Close* on an alarm's page over the lock screen stops the sound and the vibration.** They went on until then, for 10 seconds with some of
  Android's own tones. It isn't an answer: the alert stays on the lock screen and rings again at its repeat, and your followers are still
  told that nobody answered. Closed before anybody could hear it, it rings again within a minute (#377).
- **An alert is as loud as ever while the phone is still ringing with a call**, and goes down as soon as somebody picks up. It was quiet
  from the first ring on (#377).
- **A Garmin watch buzzes again** each time the phone rings an alert again that it couldn't sound, as in the car with Do Not Disturb on
  and alarms not allowed. It says alerts while your phone is locked, as before (#377).
- **A milder alert right after a louder one can't get lost.** *Falling fast* or *No data* within 10 seconds of a *Very low* or *Low* shared
  its sound even if you had just stopped that, or nobody could hear it, and then stayed silent for up to an hour. It rings by itself now (#377).
