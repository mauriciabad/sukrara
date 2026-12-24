---
apps: [android]
kind: fix
---
- **A high that is already falling back into range no longer says *Take insulin*.** Its alert was rightly quiet, but the card, the
  widgets, the lock screen and the watch still asked for insulin, which could lead to a second dose on top of the first. Now they show
  the minutes the fall still needs, on a follower's phone too. This needs a sensor that sends a reading every minute: with one every
  5 minutes a fall isn't clear soon enough, and the alert and the pill stay as they were.
