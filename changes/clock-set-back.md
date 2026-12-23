---
apps: [android]
kind: fix
---
- **A low rings at once also after your phone's clock is set back.** When the clock went back (you changed it, or a wrong
  network time was put right), new readings from a sensor or app on this phone didn't reach the alerts, the card, the
  widgets or your followers until the clock had caught up: an hour, if it went back an hour. Only *No data* rang. Now the
  next reading counts right away. The readings from before stay saved, out of the graph while their times come round again.
  Changing time zone or the clocks changing in spring and autumn were never affected (#355).
