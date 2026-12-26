---
apps: [android]
kind: fix
features: [alerts.separate, alerts.lock_page]
---
- **A very low after a gap no longer leaves the phone dark.** When a very low was the first reading after a gap (*No data*), or came in the same moment as
  another alert, now and then the phone only rang for a few seconds and its screen stayed dark, without the page that shows the alarm. That came
  only when it rang again, 5 minutes later. With *Separate alert notifications* on, any
  alert could go this way, and nothing of it was left on the phone until it rang again. Now an alert stays up, whatever else comes or ends in that
  moment (#427).
