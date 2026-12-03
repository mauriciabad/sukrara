---
apps: [garmin-field]
kind: fix
---
- **The field's alert page on every watch**: the alert page and the other screens of the data field now leave room to spare in the watch's call stack, which they came close to filling on every watch but the 390 px ones (the test's alert screens stopped with a Stack Overflow Error on the fēnix 7 and the Venu Sq 2, [#276](https://github.com/mauriciabad/sukrara/issues/276)).
