---
apps: [android]
kind: fix
features: [data.keep]
not-iphone: its history is in files of another kind, with nothing to bring back this way
---
- **A damaged history comes back, also when the phone is busy just then.** When your saved readings are damaged, Sukrara begins a new history
  and brings back everything it can still read. If the phone couldn't open the damaged one at that very moment, Sukrara gave up: an empty graph,
  though the readings were still there. Now it tries again until it is done, also after a restart. If this happened to you before, your history
  comes back by itself with this version, and nothing you deleted since does.
