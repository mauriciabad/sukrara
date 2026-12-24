---
apps: [android]
kind: fix
---
- ***Close* on an alarm's page over the lock screen stops the sound and the vibration.** They went on before. It isn't an answer: the
  alert stays on the lock screen and rings again at its repeat, and your followers are still told that nobody answered (#377).
- **An alert is as loud as ever while the phone is still ringing with a call**, and goes down as soon as somebody picks up. It was quiet
  from the first ring on (#377).
