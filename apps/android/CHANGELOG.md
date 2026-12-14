# Sukrara for Android: changelog

Each release of Sukrara for Android (GitHub tag `v<version>`), newest first: `tools/release/release.py` writes each entry
from the [change files](../../changes/README.md) that name it. Up to 0.17.1 every Sukrara app shared one version and one
[changelog](../../CHANGELOG.md).

## 0.23.0 — 2026-12-14

- **Your whole history comes back**: Import history brings back everything LibreView's file, a Sukrara export,
  CareLink's file or your Tidepool account holds, years of it, with a progress bar and *Stop*; *Bring back your
  history* reads everything your Nightscout site has. CareLink's download stays at its 90 days, all CareLink keeps.
- **Import history keeps its last import**: what the last import added, and when, stays on Import history after *OK*
  and after a restart. LibreView's file holds your whole history (tens of MB): Sukrara reads it without holding it whole,
  shows how far it got, and the screen no longer freezes (#299).
- **Your LibreView history comes straight in**: *Bring back your history from LibreView* (setup, home's tip, Import history)
  now opens LibreView's own site inside Sukrara. You sign in, type LibreView's code if it asks, tick its captcha and
  tap *Download glucose data*; the file comes straight into Sukrara and is imported at once: no Downloads folder, no
  file picker. Sukrara never fills, clicks or keeps anything on LibreView's page, and clears its session when the page
  closes; *Open in your browser* is always there (#299).
- **Your Nightscout history comes back by itself**: with your own site as the source, the days that miss readings
  come back from the site without a tap (the last 90 days): at setup, after a reinstall, after
  the device was off for more than a day. Only the missing days, never twice. Settings › Source says what it does, a
  tap (Android) or *Stop* (Mac) stops it and it stays stopped until you ask again; if the site doesn't answer it tries
  again later (#299).
- **Open a CSV with Sukrara**: a LibreView, CareLink or Sukrara CSV you open with Sukrara (*Open* on your browser's
  download, *Open with* in Files) is imported at once on Import history. A phone that follows someone else, or one
  that isn't set up yet, says so and imports nothing (#299).
- **Glucose report over 90 days**: the report on home and the Mac's Glucose Report window add *90d*, what Sukrara
  brings back, next to 1, 7, 14 and 30 days. Time in ranges, average, GMI and variability over the
  quarter. With less than 70 % of the period covered the report says so, louder the less data there is: under a
  quarter it says *Too little data* and marks no goal. A metric beside your glucose set over more than 31 days (a
  90-day ring or GMI) now counts all 90 days. The Mac's Nightscout history fill brings back 90 days too.
- **MiniMed CareLink**: after you set your pump's clock by hand, the hours Sukrara couldn't place right away come back by
  themselves from CareLink's history, at their real times, instead of staying empty.
- **Your whole history stays**: readings are no longer deleted after 90 days, on your phone, a follower's phone or the
  Mac, and Sukrara stays just as fast after years. An export of everything holds all of it.
- **Notification access when Android blocks it**: installed from the GitHub APK (a browser or a file manager), Android
  refuses MiniMed Mobile's notification access with *App was denied access*. Setup's MiniMed checklist now shows the way
  past it in three steps that tick as you go, in Android's own words: try it once, *App info › ⋮ › Allow restricted
  settings* (one button opens App info), then the access page opens again by itself. Settings › Source and home's
  *Allow* lead to the same steps; Google Play installs never see them (#216).

## 0.22.0 — 2026-12-13

- **Your CareLink history comes back by itself**: with MiniMed as your source and your own CareLink signed in, the days
  of the last 90 that miss readings come back without a tap: at setup, after a reinstall, after the phone was off longer
  than CareLink's 24 hours. Only the missing days, never twice, with the sign-in you already have. *Stop* in Import
  history sticks until you bring it back yourself; if CareLink doesn't answer, it tries again later, and home's *Bring
  back 90 days from CareLink* stays for that case (#299). Home's *Bring back 90 days from LibreView* now opens
  LibreView's download steps directly.

## 0.21.0 — 2026-12-13

- **Arrow style: the number of arrows like a MiniMed pump, or 45° steps like a FreeStyle Libre**: Settings ›
  Readings › *Arrow style* offers *Number of arrows* (one, two or three straight arrows up or down by how fast glucose
  moves, none when steady) and *45° steps* (the arrow flat, at 45° or straight, doubled when very fast) besides
  *Precise angle* (Sukrara's arrow turning at any angle), for every source. Each style shows a live preview of a rise and a fall; the card, widgets, notification, status bar and menu bar
  all draw it, and the words and alerts stay the same (#295).
- **CareLink history in one tap**: with MiniMed as the source and its CareLink signed in, *Import history* downloads
  your last 90 days from CareLink (glucose, manual boluses and the wizard's carbs; never an automatic dose) with the
  sign-in you already have, two weeks at a time, showing the days done. *Stop* or a lost connection keeps what was
  added, and *Continue* asks only for the days left. Also *Bring back 90 days* on the CareLink page and in setup.
- **History from CareLink**: *Import history* (and setup's *Bring your history back* for MiniMed) reads CareLink's
  *Data export (CSV)*: the sensor's glucose, the pump's manual boluses and the bolus wizard's carbs, as read-only
  *From your pump* entries; never an automatic dose. Several files at once, each pump on its own clock, never twice
  with what CareLink already brought.
- **Metrics show the week and the month**: unless you changed them, the main metric beside the value is now time in
  range over 7 days and the second over 30 days (were 1 and 7 days); without a recent treatment, the last
  treatment's place shows today's time in range (was 30 days) ([#282](https://github.com/mauriciabad/sukrara/issues/282)).
- **MiniMed CareLink**: set up together with MiniMed Mobile's notification, CareLink adds the last 24 hours, exact
  times, the boluses and meals given on the pump (read-only, never the automatic doses) and the sensor's end. With
  MiniMed Mobile on an iPhone, *MiniMed CareLink* (under *Online*) reads your glucose from CareLink alone; Settings ›
  Source turns the notification reading on or off at any time. Or follow
  someone's MiniMed 780G through CareLink with a care partner account. Sign in on Medtronic's own page: Sukrara never sees the password
  ([docs/51](../../docs/51-minimed-source.md)). Readings and boluses keep their real times when you travel or set the pump's
  clock by hand, and a bolus is never listed twice.
- **MiniMed 780G as a source**: Sukrara reads your glucose from MiniMed Mobile's notification on this phone, offline,
  about a minute after your pump: pick *MiniMed Mobile* as the source and allow notification access. Sukrara checks each
  MiniMed Mobile version on your phone before it shows a value from it, and says plainly when it can't read one
  ([docs/51](../../docs/51-minimed-source.md)).
- **Your first days: today's metric at full strength, and your history one tap away**: while your metrics don't have
  enough readings yet (the 7-day one needs 42 h), *No recent treatment*'s 1-day time in range is the card's only metric
  and is drawn at full strength instead of dimmed. On Android, home also offers *Bring back 90 days from CareLink*
  (LibreView, Nightscout) once, so your metrics, graph and reports fill in at once.
- **Imported history shows at once**: after *Import history* adds readings, home's graph and glucose report show them
  right away (they used to wait up to an hour, or for the app to start again).
- **Insulin amounts exactly as dosed**: a pump's bolus shows every decimal it was given (1.95u, 1.725u, 0.025u;
  Spanish 1,95u) on the chart, the last-treatment slot, widgets, the notification, the treatments list and the Mac's
  panel and Treatments window, and TalkBack / VoiceOver say it the same; it was rounded to one decimal (1.95u showed
  as 2u). The CSV export keeps every decimal too (#216).
- **LibreLinkUp's delay, said one way**: the source list, the setup and the direct-vs-LibreLinkUp explainer now all say
  *about 30 s late*, from the measured delay (it used to say 10 seconds, 30 seconds or a minute, depending on the page).
- **No Live Update chip you didn't choose after a restart**: with *Status bar text* (or another choice than the chip),
  the glucose notification no longer turns into the Live Update chip after the phone restarts, until Sukrara was
  force-stopped ([#280](https://github.com/mauriciabad/sukrara/issues/280)).
- **No more "old" value just before a MiniMed reading**: a value turns old (struck through and grey) once the source's
  next reading is overdue, never before 5 min. A source that sends every 5 min and about a minute late (MiniMed's
  notification or CareLink, a Dexcom, a 5-minute Nightscout uploader) no longer shows its value as old for the last
  minute before each new one, also right after setup; a missed reading still shows as old about a minute after it was due. 1-minute sensors
  are unchanged (#216).
- **Time in range in whole numbers**: the rings beside the value (card, widgets, lock screen, notification, Live Update,
  Mac menu bar dropdown and widgets) show whole percentages only, never decimals like *70,3*; 100 is still only for all
  of the time in range (#297).
- **Back from Android's settings returns to Sukrara**: allowing an alert permission (the battery exemption, notifications,
  Bluetooth…) no longer leaves you on a Settings page another app had open.
- **Status bar value readable on every wallpaper**: with root, the value's range colour now follows whether the status
  bar's icons are white or black (not the light or dark theme), as light tints beside white icons and deep shades beside
  black ones, so a low stays readable on a coloured wallpaper or app bar
  ([#284](https://github.com/mauriciabad/sukrara/issues/284)).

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
