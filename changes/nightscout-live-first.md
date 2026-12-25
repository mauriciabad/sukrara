---
apps: [android, mac]
kind: fix
---
- **With Nightscout as the source, readings and alerts go on while your old history comes back.** Until now no new reading came in
  until the site's whole history was read, from minutes to half an hour, so a low that began meanwhile wasn't heard. Now each new
  reading is asked for on time, however slow the site, and the history comes back in between (#404).
- **Old Nightscout history comes back whole.** It no longer waits up to a day after each few failures on the way, and what a full
  disk refused is asked for again instead of left out (#404).
