# Sukrara for Android: changelog

Each release of Sukrara for Android (GitHub tag `v<version>`), newest first: `tools/release/release.py` writes each entry
from the [change files](../../changes/README.md) that name it. Up to 0.17.1 every Sukrara app shared one version and one
[changelog](../../CHANGELOG.md).

## 0.20.0 — 2026-12-04

- **Quicker messages to the Garmin watch**: Sukrara sends the glucose history packed, a character per reading instead of a number, and the watch app's day of it as many points as its chart can show (every 5 minutes for the last 12 hours, every 10 before): the watch app's message for a full day is a third smaller (3.8 → 2.6 KB) and reaches the watch seconds sooner. Sukrara's Garmin apps need their update with the same watch format (6); until then they keep the current glucose and say to update them, as the Garmin page does ([#255](https://github.com/mauriciabad/sukrara/issues/255)).

## 0.19.1 — 2026-12-03

- **Reading directly still reaches LibreView, drawn**: *Read your sensor directly?* now draws Sukrara's path as sensor → Sukrara → LibreView, the reading going on up to LibreView after it lands in Sukrara, as Sukrara uploads it there.

## 0.19.0 — 2026-12-03

- **Choices act on tap**: *Whose glucose*, *Where does your glucose come from?*, LibreLinkUp's *Whose glucose?* and the new sensor's *Which sensor?* go on as soon as you tap an option, no *Continue* ([#267](https://github.com/mauriciabad/sukrara/issues/267)); the source in use says *In use*, Back returns to the list, and a dialog asks only when a change takes something away. Switching to LibreLinkUp or Nightscout keeps your current source running until the new one connects, so backing out changes nothing.
- **Followers see where the readings stopped**: the phone you follow now says where its glucose comes from (its sensor, Juggluco, Nightscout or LibreLinkUp) and how that is going. When no readings come and that phone is still connected, Sukrara blames the right side, e.g. *No readings from LibreLinkUp · It answers, but has nothing new. Their phone is connected: last heard 10:12.*, and the no-data alert says *No data · nothing from LibreLinkUp*. *Their phone may be off, offline or out of battery* now shows only when the phone itself has gone quiet ([#265](https://github.com/mauriciabad/sukrara/issues/265)). The following rows in Settings › Source show their source and, when their phone reads it itself, the sensor (*FreeStyle Libre 3*). Both Sukrara apps need this version to keep following each other: an older one says which app to update.
- **Read your sensor in Sukrara**: when LibreLinkUp has brought your glucose from the FreeStyle Libre 3 app steadily for three days, home suggests reading the sensor in Sukrara directly (live every minute, offline, one app instead of two), and a Libre app sensor that ends offers to start the new one in Sukrara ([#268](https://github.com/mauriciabad/sukrara/issues/268)). Close the tip like any other; it never shows at night, during an alert or during LibreView maintenance.
- **Back to the Libre app, and two apps on one sensor** (#272, #271): *Settings › Sensor › Move to the Libre app* gives a Libre 3 back to the Libre app any day of its life: Sukrara lets go at once (LibreLinkUp keeps showing your glucose when its account is saved) and ticks off each step as the Libre app scans the sensor and signs in again. When another app on the phone connects to your sensor too and neither gets readings, Sukrara steps back and says *Your sensor is in two apps*, on home, in Settings › Sensor, in the no-data alert and the glucose notification, with *Keep it in Sukrara* or *Move to the Libre app*. Taking the sensor from the Libre app now hands its LibreView upload over by itself at the first reading, so your clinic and LibreLinkUp followers keep seeing your glucose. The new *Libre* app is recognised too.
- **A pen read shows big, full screen** ([#235](https://github.com/mauriciabad/sukrara/issues/235)): tap your pen to the phone from any app and the dose settles in large over what you were doing (blurred behind it), with your current glucose at the top, the time and priming as small pills, and *Undo*. It's always one injection: two injections show as the newest large and the earlier one as its own row, never added up; a top-up inside one injection shows its doses. Type carbs or the other insulin right there (*Also took*) and *Save*, or just *Done*; it closes by itself after a few seconds unless you're typing, never under TalkBack, and dissolves back into the app you were in. The small card at the bottom, which kept the app behind from scrolling, is gone.
- **Sensor reminders: 3 days before by default, any days or hours before** ([#226](https://github.com/mauriciabad/sukrara/issues/226)): a new reminder 3 days before the end (time to get a sensor) joins the day before and the end day. A reminder can be any number of days before (up to 14) at a time, or a number of hours before the end (up to 72), and its dialog says when it comes for this sensor.
- **No fight for the sensor, and direct reading explained**: every way to pair or take over a sensor (setup, *Pair new sensor*, the takeover from LibreLinkUp, *Keep it in Sukrara*) first checks that the Libre app, Juggluco or xDrip+ is force-stopped: each app in a row with *Open App info* that ticks by itself as soon as it can't run, never shown when none is installed. Picking LibreLinkUp for your own Libre 3 now asks *Read your sensor directly?* first, with both paths drawn side by side (every minute and no internet, against up to a minute late through the Libre app, LibreView and LibreLinkUp), that Sukrara still uploads to LibreView, and that you can go back to the Libre app any day or move in mid-sensor without losing it; *Read it directly* or *Use LibreLinkUp*. The same explainer is on the sensor's setup step and under the source list (*Compare with LibreLinkUp*).
- **A treatment's note reaches LibreView**: a note written on insulin or carbs now goes to LibreView next to it, as the Libre app sends it, so your clinic sees it; editing or deleting the treatment updates it there too ([#228](https://github.com/mauriciabad/sukrara/issues/228)). *Import history* from a LibreView file puts a note logged with a dose back on that dose instead of a separate note.
- **A pen dose goes straight into its field**: reading your pen into Add treatment puts the dose in Rapid or Long-acting at once instead of counting up inside the field, and the pen entry's amounts now roll from the old number to the new one (digits lined up, no width jump, no decimal popping in and out) instead of counting in 0.5u steps.
- **Colour by range with the system icons**: with root and the LSPosed module, the status bar's number and its arrow
  take the range colour again in every placement beside the system icons (*Before the mobile signal* and the others),
  like they do beside the clock, and at once when you turn *Colour by range* on or change your ranges
  ([#237](https://github.com/mauriciabad/sukrara/issues/237)).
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
- **Fewer reconnects to a relay that keeps closing**
  ([#263](https://github.com/mauriciabad/sukrara/issues/263)): a relay that answers and then closes every connection
  is retried less and less often, not every 2 s (less traffic and battery).
