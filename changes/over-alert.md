---
apps: [android, mac]
kind: fix
---
- **An alert that is over no longer rings when *Mute all* ends, if you follow someone with *Their settings*.** When this device had no
  connection or was asleep as their low ended, it could ring hours later with a glucose in range, or stay on screen. It could also ring with
  alerts turned off here. Now it goes with the first glucose back in range. If they are still low when *Mute all* ends, it rings, and
  without a recent glucose it waits for the next one (#395).
