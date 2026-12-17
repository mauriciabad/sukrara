---
apps: [android]
kind: fix
---
- **After this update, home asks which pump you use** if it was on before (#315): until you choose it, Sukrara doesn't read an
  Omnipod 5 and the insulin pump pages stay off. *Choose pump* has the one Sukrara read first; your infusion set's reminders go on
  meanwhile.
- **Where your alarms ring is asked again with another pump** (#315): *Your pump* keeps Sukrara quiet for lows and highs only for
  the pump you said it about, and only while its data arrives. If you had answered, Sukrara rings every alert as set until you
  answer again.
- **No *Take insulin* while your pump may be correcting by itself** (#315): also when its data is old or missing, or Sukrara
  doesn't know yet which pump you use. The high alert rings as always.
