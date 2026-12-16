---
apps: [android, mac]
kind: fix
---
- **Each reading once, whatever its clock says**: with a pump whose clock is a few minutes off the phone's, the same MiniMed reading came twice, from MiniMed Mobile's notification and from CareLink, as two lines a few minutes apart. Now every 5 minutes of the pump's sensor is one reading, and a copy between two better readings never draws a second line, from any source. The last day puts itself right at the first CareLink read. The newest reading is never taken for a copy of an older one.
