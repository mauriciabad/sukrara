---
apps: [android]
kind: fix
---
- **Following somebody with *Their settings*, their alert has the glucose of now after a restart of Sukrara.** When Android ended Sukrara
  and started it again, their alert kept its old glucose, which looked current, or was missing from the glucose notification, until their
  phone rang again. Now it is there again without a sound, and turns old when no readings come. If its glucose is over 15 minutes old when
  Sukrara starts, it is gone (#399).
