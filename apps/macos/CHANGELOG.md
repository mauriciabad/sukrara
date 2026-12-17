# Sukrara for Mac: changelog

Each release of Sukrara for Mac (GitHub tag `mac-v<version>`), newest first: `tools/release/release.py` writes each entry
from the [change files](../../changes/README.md) that name it. Up to 0.17.1 every Sukrara app shared one version and one
[changelog](../../CHANGELOG.md).

## 0.23.0 — 2026-12-17

- **Update every phone and Mac that shares glucose, today if you can.** They exchange more now, and an older version can't
  read it. Until the phone and this Mac are both updated, this Mac gives no low or high alert, only *No data* (#315).
- **With an insulin pump, answer what the panel asks after the update**: which pump you use, and where your alarms ring. If you
  had chosen your pump for that, Sukrara rings every alert again until you answer, and changing pump can't leave you without
  alerts any more (#315).
- **Settings, redesigned as on Android.** Graph, Metrics, Readings, Insulin Pump and Source show what they change, with an
  example or your own data, and Infusion Set has a pane of its own. What you can't use stays in sight and says why (#315).
- **Source shows your sensor and your pump as one thing**, with a small map of how they reach your Mac. A Medtrum Nano shows
  through its EasyView account once you say whose pump it is (#315, #328).
- **Choose what shows beside your glucose and on the graph**: which metrics, how many and in which order, active insulin, your
  pump's statuses and the time left of each part. The metrics you had chosen start again from the recommended ones (#315).
- **Log a set change beside your treatments**, with your infusion sets by name and picture. The Treatments window goes back
  31 days instead of 7 (#315).
- **Trend arrow**: the same as on your pump or your sensor's app, or your own choice. If no arrow arrives, Sukrara works it
  out itself (#315).
- **Your own name for a pump's mode shows beside your glucose**: *Gym* instead of *150* (#315).
- **Help › Graph and Metrics** explains everything beside your glucose and on the graph, one by one (#303).
- **See every reward before you earn it**: *Time in range ring* and the guide show a ring at 70, 90, 95 and 100 % (#315).
- **Plainer words in Alerts**: *Alert Level*, *Automatic Mute* and *Repeat Every*. Nothing about your alerts changes (#315).

## 0.22.1 — 2026-12-16

- **Update now if you follow a pump or read CareLink or Nightscout**: this version corrects missing, late and wrong
  readings, and what could stop Sukrara.
- **MiniMed through CareLink: below 40 and above 400 mg/dL are read.** Sukrara took them for no reading, so a very low alert
  stopped after 15 minutes. The card now shows *LO* or *HI*, and the alerts ring and repeat as with any sensor.
- **MiniMed: readings and boluses at their right time, each one once.** With the pump's clock a few minutes ahead,
  nothing came from CareLink; with it behind, everything came late.
- **A pump entry with a wrong date can't stop Sukrara any more**: one such entry could use up the memory at every start.
- **A Nightscout site's sensor error no longer rings as a very low**, and LibreLinkUp's low and high marks are read as *LO*
  and *HI*.
- **A low that replaces an old value rings at once**, also on this Mac when the person you follow has it.
- **One person's data no longer shows as another's.** A Medtrum pump could show its active insulin beside someone else's
  glucose: a pump now shows only beside its own person's, and Medtrum's isn't shown for now, because an EasyView account
  can't say whose it is. When you change the Nightscout site, Sukrara asks whether it's the same person's and keeps another
  person's history apart.
- **An old treatment keeps its day when you change its time.** It moved to today or yesterday before: check the day of
  older treatments whose time you changed.
- **Resetting the graph resets only the graph**: *Reset All Graph Settings…* also put your ranges, trend arrow and metrics
  back.
- **Easier to read**: active insulin and its rate ("0.57/h") fill their shape, the *Number of arrows* style has bigger
  arrows, and the active-insulin graph shows its first number after a gap.
- **Widget names that say what they show**: *Glucose and graph*, *Glucose only* and *Graph only*.

## 0.22.0 — 2026-12-14

- **Card guide**: every mark on the card and the graph, each drawn by Sukrara from a made-up example with one sentence: the value and its arrow, old readings, the rings, rewards, your last treatment, the graph's dots, bands, the % column, treatments and the sensor's days; with a pump, the active-insulin shape, the pump's states and its marks on the graph. On Android in Settings › Card guide, and home offers it a day after you install; on the Mac in Help › Card Guide and Settings, with the same offer in the menu bar panel. Also on the website: sukrara.mauri.app/guide/.
- **Everything Juggluco holds comes back by itself**: with Juggluco as the source (on the phone, or on your network for
  the Mac), Sukrara brings back Juggluco's whole history once, every sensor it kept, with no new setup. Settings ›
  Source shows how far back it got, with *Stop* and *Bring back your history*; if Sukrara closes half-way it goes on
  later. After Juggluco was away for hours or days, the readings it kept meanwhile come back too, up to 16 days (#299).
- **Your whole Nightscout history comes back by itself**: with your own site as the source, Sukrara brings back
  everything the site has once, from the newest days back to its first reading, right after it connects (and once
  after this update). If the app closes or the site stops answering half-way, it goes on later where it got to; a
  *Stop* stays stopped until you continue it. After that, only missing days come back by themselves (#299).
- **Your insulin pump on the card** (a MiniMed 780G through CareLink, on the phone and the Mac): active insulin as a drop that fills with it and the insulin going in now beside it (all automatic insulin over the last 30 minutes, 0 while the pump holds it back before a low), with your usual as its scale; SmartGuard, Safe Basal, a Temp Target, a suspend or a stopped pump in the header's slots and as bands on the chart; the active-insulin area and a floor line under the chart; the reservoir, the pump battery and the phone's battery stacked on the sensor badge; *Enter BG* and *Delivery stopped* only when you must act; the pump's marks on the treatment row. Boluses you gave stay read-only with their exact amounts and quiet highs as before; a bolus the pump can't say you gave shows as a small pile of balls with "?" and never counts; automatic doses never become treatments and never quiet an alert. Settings › Insulin pump changes the shape, the rate's window, the badges, mode names, the line's icons and the bands, and setup asks *Do you use an insulin pump?* (a linked 780G answers it for you).
- **Followers see the pump**: following someone with an insulin pump, your phone or Mac shows the same pump card they see (active insulin, what goes in now, their modes, the set and insulin left), struck by the pump's own age. Both people need this version: an older Sukrara says which one to update. *Share with someone* lists your pump among what they'll see.
- **Your pump in the Live Update and beside your glucose:** on Android 17 the Live Update shows active insulin with the insulin going in now, then the pump's state counting by itself (*Resumes in* a pause's end, *Paused for*, *Stopped for* in red, a Temp Target in blue); Android 16 adds active insulin after the glucose and a line for a pause, a stop, a mode or a bolus. *Active insulin beside the glucose* (Settings › Insulin pump) puts it in the chip, the root status bar text and the Mac's menu bar ("124 2.4u"), struck when old.
- **Where your alarms ring**: with a pump, setup, Settings › Alerts › *Alert sources* and a one-time tip on home ask whether the pump, its app or Sukrara should ring for your lows and highs. Beside the pump Sukrara never rings like an alarm; without Sukrara it shows them without a sound. Very low, extremely high and no data always ring as you set them, and your followers still get every alert. On Android a button opens the pump app's notification settings.
- **Set changed**: say when you put in a new infusion set, pod or patch (*Add treatment*, or *Changed now* on the new Pump page that opens from the card) and the set badge counts its days again on your phone and Mac; it goes to Nightscout as a site change.
- **Your pump from Nightscout**: with a Nightscout site as the source (phone and Mac), the pump card now also comes from what AAPS, Loop, Trio, OpenAPS, tconnectsync (Tandem) or Glooko (Omnipod 5) uploads to it: active insulin (a loop's below zero too) and what goes in now, the loop's mode (closed or open loop, low glucose suspend) where the uploader says it, temporary targets, overrides, profile switches, Sleep and Exercise with their own names and values, suspends and pauses, the loop's automatic boluses, insulin left (a pod above 50 U as "50+"), the pod's days and the pump's and phone's batteries. What the uploader doesn't send stays unknown, never guessed.
- **Followers hear the pump's alarms**: when the pump of someone you follow stops insulin (delivery stopped, flow blocked, no insulin left; also an empty battery, an expired pod or a set that came off), your phone or Mac rings once with what they need to do on the pump, and the notice goes when the pump clears it. Insulin low, pump battery low, automation off and fingerstick needed can be turned on in Settings › Alerts › *Their pump*. Their own phone never rings them again: the pump already does.
- **Set reminders** (Android): the evening your set is due, at 20:00, and once more the next evening, a reminder with *Changed now*, *Snooze 1 h* and *Turn off*; change the times or add more on the Pump page, which Settings › Insulin pump › *Sets and reminders* now opens.
- **New reservoir, new set?** (Android): when your pump shows a refilled reservoir and no set change, Sukrara asks once *Did you change the set too?* (*Yes, now* / *No, only insulin*); a reservoir alone keeps the set's days.
- **Your pump on the Garmin watch**: Sukrara sends your Garmin watch the pump's active insulin with its age and the pump's state, as the card shows them, and insulin amounts exactly as dosed (1.725u, no longer rounded: [#298](https://github.com/mauriciabad/sukrara/issues/298)). Sukrara's Garmin apps need their update with the same watch format (7); until then they keep the current glucose and say to update them, as the Garmin page does.
- **Treatments for pump users**: your pump's boluses are read-only everywhere, with a lock and *from your pump*; tap one to see what the pump says (delivered of programmed, an extended bolus's two parts). A bolus stopped short reads *2.1 of 4u*, an extended one *3u now + 3u over 2h*, an unconfirmed one *1.5u?* with the pile of balls. Automatic doses are one row per stretch (*Automatic: 9 doses, 2.4u*, 14:20–15:05) that opens to its doses, never a bolus you gave.
- ***Pen (pump off)***: while a pump is linked, *Add treatment* logs insulin you inject instead of *Rapid* (pump off or broken); it asks first when your pump gave a bolus around the same time, so nothing is counted twice. Insulin time left counts only what came from the pump.
- **Your Medtrum pump through EasyView**: sign in with an EasyView follower account (Settings › Insulin pump › *Medtrum EasyView*, phone and Mac) and a Medtrum patch pump shows on the card whatever your glucose source, read every 2 minutes: active insulin, insulin left, the patch's time on its badge, a pause, holding before a low, and a stop with its alarm (occlusion, patch expired, empty reservoir, battery). Its basal rate, automation and boluses aren't shown until a real account shows what EasyView means by them.
- **A high that won't come down** (phone and Mac): with a pump, a high of 250 mg/dL or more that isn't coming down 90 minutes after your bolus, on a set past its first day, asks you once to check the site, the tubing or pod, and ketones. Never a dose. *Set changed* logs a new set; *Turn off* on the notification, back on in Settings › Alerts.
- **Set and sensor due the same day** (Android): the Pump page says "Set and sensor both due Thursday: change them together?" when they fall on the same day, so you can plan one change; close it with ✕.
- **Your pump's clock after a trip** (Android, MiniMed through CareLink): when the pump's clock is 30 min or more off your phone's time (a new time zone, a daylight-saving change), a silent notification says *Your pump's clock is 6h behind*: set its time, since its basal follows its own clock. The Pump page says it too; it goes once the clocks match. Turn it off from the notification or in Settings › Insulin pump › *Pump's clock*.
- **The trend follows your pump**: with a MiniMed pump (MiniMed Mobile's notification or CareLink, or following someone who uses one), every arrow, spoken trend and the Falling fast / Rising fast alerts now show the pump's own arrows, as stacked arrows like on the pump, so Sukrara never says something else than your pump. When the pump sends no arrow, Sukrara's own trend fills in. *Trend arrow › From the pump* and *Arrow style › As on the pump* are the new defaults with a pump; Sukrara's trend and arrow styles stay one tap away. Nothing changes without a pump.
- **Automatic insulin never quiets high alerts**: with a Nightscout source, Loop's automatic boluses and Control-IQ's automatic boluses (uploaded by tconnectsync) arrived as boluses you gave, and each one quieted high alerts for an hour, so a loop could hold them all day. They're no longer treatments, and neither is a CareLink dose of a kind Sukrara doesn't know; boluses you give still quiet highs as before.
- **Faded parts of the card read as one even shade**: a dimmed ring's laurel and flowers, a dimmed GMI / average / CV ring, the alert mute lines, the chart's line between its dots and the Mac's menu bar sparkline no longer show darker spots where their pieces overlap, and the card's icons (no readings, sensor ended, the "Now" arrow, the mute bells) sit centred by what they show.
- **The Pump page names where a Nightscout pump comes from** as *From Nightscout*, not the site's internal id or the pump's model.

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
