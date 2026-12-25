---
apps: [mac]
kind: fix
---
- **A Mac that shows someone else's alerts no longer says *Take insulin* while their high is already falling back into range.** It shows
  the minutes the fall still needs, as their phone does. Those minutes now count down between two readings and end when the readings
  stop, and the widgets no longer use up their daily updates on them. This needs a sensor that sends a reading every minute: with one
  every 5 minutes a fall isn't clear soon enough, and the alert and the pill stay as they were.
