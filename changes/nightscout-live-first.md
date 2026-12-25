---
apps: [android, mac]
kind: fix
---
- **With Nightscout as the source, readings and alerts go on while your old history comes back.** Until now no new reading came in
  until the site's whole history was read, from minutes to half an hour, so a low that began meanwhile wasn't heard. Now each new
  reading is asked for on time, and the history comes back in between (#404).
