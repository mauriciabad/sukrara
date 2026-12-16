---
apps: [android]
kind: fix
---
- **MiniMed: active insulin and the pump's state arrive on time**: your pump's data could be 20 minutes or more old while the glucose was 2 minutes old, because Sukrara asked CareLink late whenever the phone slept. It now asks every 5 minutes, right after MiniMed Mobile's reading, and again when MiniMed Mobile's picture changes (insulin suspended, a Temp Target).
- **Active insulin without internet**: the number and its graph come from MiniMed Mobile's notification, about a minute after the pump. When CareLink is behind, the number stays up to date and only what CareLink says (the rate, the modes) waits for it.
