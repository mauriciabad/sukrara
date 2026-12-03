# Sukrara data field: changelog

Each release of Sukrara data field (GitHub tag `garmin-field-v<version>`), newest first: `tools/release/release.py` writes each entry
from the [change files](../../../changes/README.md) that name it. Up to 0.17.1 every Sukrara app shared one version and one
[changelog](../../../CHANGELOG.md).

## 0.19.0 — 2026-12-03

- **Quicker messages from the phone**: the glucose history comes packed, a character per reading instead of a number, and the watch app's day of it as many points as its chart can show (every 5 minutes for the last 12 hours, every 10 before), so the watch app's message for a full day is a third smaller (3.8 → 2.6 KB) and reaches the watch seconds sooner; a face's is up to a fifth smaller (720 → 580 bytes), the data field's up to a third (460 → 320). Needs Sukrara for Android with the same watch format (6): until both are updated, the watch keeps the current glucose and says which one to update ([#255](https://github.com/mauriciabad/sukrara/issues/255)).
- **The field's alert page on every watch**: the alert page and the other screens of the data field now leave room to spare in the watch's call stack, which they came close to filling on every watch but the 390 px ones (the test's alert screens stopped with a Stack Overflow Error on the fēnix 7 and the Venu Sq 2, [#276](https://github.com/mauriciabad/sukrara/issues/276)).

## 0.18.1 — 2026-11-26

- **Less of the watch's memory**: the field's settings and its report to the phone are no longer kept in memory
  between updates, the change that ended Sukrara Aura's out-of-memory crashes
  ([#217](https://github.com/mauriciabad/sukrara/issues/217)). Nothing you see changes.

## 0.18.0 — 2026-11-24

- **When the phone and the watch speak different versions, Sukrara says which to update**: a watch app that can't
  read the phone's payload keeps showing the current glucose and names the app to update (Sukrara Aura under the
  value, the watch app with *Open on phone* to that update, the data field in its label), and the phone says it on
  home and on its Garmin page, with one button to that update (the Connect IQ listing, or Sukrara's own). Entries from the watch wait until both match.
- **A follower whose Sukrara and the wearer's differ says which to update**: on Android's home and the Mac's panel,
  the reason names it (*Update Sukrara*, with one button to this copy's update, or *Ana needs to update Sukrara*) over
  the last value, and clears itself once the readings come again. Its *No data* alarm says the same, with *Update*,
  and the wearer's Settings › Sharing says it on that follower's row. An invite, or a phone offering *Pair nearby*, from a
  Sukrara of another version says which one to update instead of failing. A wearer whose Sukrara is older than a follower's is told so on home, with
  *Update*.
