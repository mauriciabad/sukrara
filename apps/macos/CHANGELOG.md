# Sukrara for Mac: changelog

Each release of Sukrara for Mac (GitHub tag `mac-v<version>`), newest first: `tools/release/release.py` writes each entry
from the [change files](../../changes/README.md) that name it. Up to 0.17.1 every Sukrara app shared one version and one
[changelog](../../CHANGELOG.md).

## 0.21.0 — 2026-12-14

- **Bring Back Your History** reads every reading your Nightscout site has, years of it, with how far back it got and
  *Stop*; missing days of the last 90 still come back by themselves.
- **Your Nightscout history comes back by itself**: with your own site as the source, the days that miss readings
  come back from the site without a tap (the last 90 days): at setup, after a reinstall, after
  the device was off for more than a day. Only the missing days, never twice. Settings › Source says what it does, a
  tap (Android) or *Stop* (Mac) stops it and it stays stopped until you ask again; if the site doesn't answer it tries
  again later (#299).
- **Glucose report over 90 days**: the report on home and the Mac's Glucose Report window add *90d*, what Sukrara
  brings back, next to 1, 7, 14 and 30 days. Time in ranges, average, GMI and variability over the
  quarter. With less than 70 % of the period covered the report says so, louder the less data there is: under a
  quarter it says *Too little data* and marks no goal. A metric beside your glucose set over more than 31 days (a
  90-day ring or GMI) now counts all 90 days. The Mac's Nightscout history fill brings back 90 days too.
- **Your whole history stays**: readings are no longer deleted after 90 days, on your phone, a follower's phone or the
  Mac, and Sukrara stays just as fast after years. An export of everything holds all of it.

## 0.20.0 — 2026-12-13

- **Arrow style: the number of arrows like a MiniMed pump, or 45° steps like a FreeStyle Libre**: Settings ›
  Readings › *Arrow style* offers *Number of arrows* (one, two or three straight arrows up or down by how fast glucose
  moves, none when steady) and *45° steps* (the arrow flat, at 45° or straight, doubled when very fast) besides
  *Precise angle* (Sukrara's arrow turning at any angle), for every source. Each style shows a live preview of a rise and a fall; the card, widgets, notification, status bar and menu bar
  all draw it, and the words and alerts stay the same (#295).
- **Metrics show the week and the month**: unless you changed them, the main metric beside the value is now time in
  range over 7 days and the second over 30 days (were 1 and 7 days); without a recent treatment, the last
  treatment's place shows today's time in range (was 30 days) ([#282](https://github.com/mauriciabad/sukrara/issues/282)).
- **MiniMed CareLink as a source**: a MiniMed 780G's glucose through CareLink, with the boluses and meals given on the pump (read-only) and the sensor's end. Sign in on Medtronic's own page (Sukrara never sees the password); a care partner account reads the person it follows. If your phone runs Sukrara, follow the phone instead ([docs/51](../../docs/51-minimed-source.md)). Readings and boluses keep their real times when you travel or set the pump's clock by hand, and a bolus is never listed twice.
- **Your first days: today's metric at full strength, and your history one tap away**: while your metrics don't have
  enough readings yet (the 7-day one needs 42 h), *No recent treatment*'s 1-day time in range is the card's only metric
  and is drawn at full strength instead of dimmed. On Android, home also offers *Bring back 90 days from CareLink*
  (LibreView, Nightscout) once, so your metrics, graph and reports fill in at once.
- **Insulin amounts exactly as dosed**: a pump's bolus shows every decimal it was given (1.95u, 1.725u, 0.025u;
  Spanish 1,95u) on the chart, the last-treatment slot, widgets, the notification, the treatments list and the Mac's
  panel and Treatments window, and TalkBack / VoiceOver say it the same; it was rounded to one decimal (1.95u showed
  as 2u). The CSV export keeps every decimal too (#216).
- **LibreLinkUp's delay, said one way**: the source list, the setup and the direct-vs-LibreLinkUp explainer now all say
  *about 30 s late*, from the measured delay (it used to say 10 seconds, 30 seconds or a minute, depending on the page).
- **Settings › Source keeps its layout while a new source connects**: picking Nightscout, LibreLinkUp or MiniMed
  CareLink no longer pulls the window's sections to its edge; the sign-in shows as rows of its own section, like the
  rest of the window (#216).
- **Widgets during a warm-up**: the Mac widgets show the sensor's warm-up countdown again instead of staying blank
  until the first reading.
- **No more "old" value just before a MiniMed reading**: a value turns old (struck through and grey) once the source's
  next reading is overdue, never before 5 min. A source that sends every 5 min and about a minute late (MiniMed's
  notification or CareLink, a Dexcom, a 5-minute Nightscout uploader) no longer shows its value as old for the last
  minute before each new one, also right after setup; a missed reading still shows as old about a minute after it was due. 1-minute sensors
  are unchanged (#216).
- **Time in range in whole numbers**: the rings beside the value (card, widgets, lock screen, notification, Live Update,
  Mac menu bar dropdown and widgets) show whole percentages only, never decimals like *70,3*; 100 is still only for all
  of the time in range (#297).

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
