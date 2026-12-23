---
apps: [android]
kind: fix
---
- **Insulin pens are read at once with Sukrara open**: every page now reads the pen as Add treatment did, instead of
  waiting for a check of Android's that these pens fail. With another app open, a pen that moved too soon gets a second try
  of a few seconds. While you read pens, the phone can't pay with Sukrara on the screen: leave Sukrara to pay. If you
  don't read pens, nothing changes.
