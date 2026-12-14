---
apps: [android, mac]
kind: fix
---
- **Automatic insulin never quiets high alerts**: with a Nightscout source, Loop's automatic boluses and Control-IQ's automatic boluses (uploaded by tconnectsync) arrived as boluses you gave, and each one quieted high alerts for an hour, so a loop could hold them all day. They're no longer treatments, and neither is a CareLink dose of a kind Sukrara doesn't know; boluses you give still quiet highs as before.
