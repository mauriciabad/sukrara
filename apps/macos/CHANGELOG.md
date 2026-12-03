# Sukrara for Mac: changelog

Each release of Sukrara for Mac (GitHub tag `mac-v<version>`), newest first: `tools/release/release.py` writes each entry
from the [change files](../../changes/README.md) that name it. Up to 0.17.1 every Sukrara app shared one version and one
[changelog](../../CHANGELOG.md).

## 0.19.1 — 2026-12-03

- **Published again**: this release replaces the previous version's GitHub release, which was removed when the repository's history was slimmed ([#254](https://github.com/mauriciabad/sukrara/issues/254)); nothing changed in it.

## 0.19.0 — 2026-12-03

- **Choices act on tap**: *Whose glucose*, *Where does your glucose come from?*, LibreLinkUp's *Whose glucose?* and the new sensor's *Which sensor?* go on as soon as you tap an option, no *Continue* ([#267](https://github.com/mauriciabad/sukrara/issues/267)); the source in use says *In use*, Back returns to the list, and a dialog asks only when a change takes something away. Switching to LibreLinkUp or Nightscout keeps your current source running until the new one connects, so backing out changes nothing.
- **Followers see where the readings stopped**: the phone you follow now says where its glucose comes from (its sensor, Juggluco, Nightscout or LibreLinkUp) and how that is going. When no readings come and that phone is still connected, Sukrara blames the right side, e.g. *No readings from LibreLinkUp · It answers, but has nothing new. Their phone is connected: last heard 10:12.*, and the no-data alert says *No data · nothing from LibreLinkUp*. *Their phone may be off, offline or out of battery* now shows only when the phone itself has gone quiet ([#265](https://github.com/mauriciabad/sukrara/issues/265)). The following rows in Settings › Source show their source and, when their phone reads it itself, the sensor (*FreeStyle Libre 3*). Both Sukrara apps need this version to keep following each other: an older one says which app to update.
- **Menu bar style**: Settings › General › *Menu bar*, each choice with a preview. *Value*: a solid pill with the value cut out of it, like the battery's percentage, when very low or very high (the default), always text, or always a pill ([#258](https://github.com/mauriciabad/sukrara/issues/258)); *Pill corners*: square, rounded or round. *Colour by range*, or off for the menu bar's own colour like its other icons. *Trend*: the arrow right beside the value and a sparkline of the last 3 hours (Sukrara Aura's, with your range in view) to its right (the default) or left, or either alone ([#219](https://github.com/mauriciabad/sukrara/issues/219)).
- **One sensor-end notice at a time** ([#226](https://github.com/mauriciabad/sukrara/issues/226)): while the end countdown shows, no reminder does; the countdowns are a title alone (*Sensor ends at 18:13*, *Sensor warming up until 19:13*); at the end *Sensor ended* rings and then leaves the glucose notification to say it. A countdown swiped away by mistake comes back with *Show countdown* under the card on home. Widgets (Android and Mac) now count a new sensor's warm-up down minute by minute with any source (they stayed on *1h*). On the card (the app, the widgets, the lock screen, the Mac) a warming-up sensor is drawn as its disc filling up, large with the words centred under it where there is room, or as tall as the words beside them.

## 0.18.0 — 2026-11-24

- **Hide the quiet-alerts warning**: when you turned alert sounds or banners down on purpose (the phone beside you
  already rings), *Hide warning* puts the warning away for exactly that. It comes back if anything else is turned down,
  or if you turn it back up and later down again. *Show warning* is in Settings › Alert reliability (Android) and
  Settings › Alerts (Mac).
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
- **An entry added while Nightscout or LibreLinkUp syncs is kept**: a treatment added on the Mac at the moment a round
  saved what it had read could be dropped; every change now reads and saves the source's log in one step.
- **Following no longer fills the memory** ([#263](https://github.com/mauriciabad/sukrara/issues/263)): a relay that
  answered and then closed every connection was reconnected every 2 s, and each connection stayed in memory (4.7 GB
  after a day and a half). Closed connections are now freed, and such a relay is retried less and less often.
