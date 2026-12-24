---
apps: [android, mac]
kind: fix
---
- **When the clock changes, the insulin and carbs you logged still count from when you took them.** After it was set back, a
  high could ring as if you had taken no insulin, and an hour later a low could stay quiet for carbs you had eaten long before.
  After it jumped ahead, Sukrara could say *Take insulin* right after a dose. When nobody knows how old an entry is, insulin counts
  as just taken and quiets every high alert, extremely high too, for the time you set (60 minutes unless you changed it), and carbs
  quiet nothing. A pump's or Nightscout's dose that arrives while the clock is ahead still looks old until the clock is right. Your
  log keeps its times (#359).
