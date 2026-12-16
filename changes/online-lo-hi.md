---
apps: [android, mac]
kind: fix
---
- **A Nightscout site's sensor error is no longer a very low.** Dexcom's error codes (1 to 12, on some sites) read as
  below 40 and rang; they are no reading now.
- **LibreLinkUp's low and high marks are read** where the number is missing or at the sensor's limit: *LO* or *HI*.
