<p align="center">
  <img src="assets/brand/sukrara/macos/AppIcon-1024.png" alt="Sukrara icon" width="120">
</p>

<h1 align="center">Sukrara — your sugar, now</h1>

<p align="center">
  <a href="https://github.com/mauriciabad/sukrara/releases"><b>Releases</b></a>
  &nbsp;·&nbsp;
  <a href="docs/FEATURES.md">What it does, in detail</a>
  &nbsp;·&nbsp;
  <a href="https://sukrara.mauri.app">sukrara.mauri.app</a>
</p>

Sukrara shows your continuous glucose monitor (CGM) readings live on your **Android phone**, at a glance: in the status
bar, home screen widgets, lock screen and notifications, so you rarely need to open the app, and on your **Garmin
watch**: watch faces (Sukrara Aura so far, and any Connect IQ face can read Sukrara's glucose), a watch app you log from and a data field for workouts. Or on your **Pebble**, any of them: two watch
faces, a watch app you log from and a plugin for other makers' faces. It reads a **FreeStyle Libre 3** straight from the sensor, [other
sensors](#compatible-cgm-sensors) directly or through Juggluco, and shows your **insulin pump**
beside it: a MiniMed 780G, any pump AAPS, Loop or Trio runs, or an Omnipod 5, not yet tried with a real one ([which pumps](#insulin-pumps)). It only
reads the pump, never controls it. It alerts you when glucose goes low or high or stops
arriving, with minimal alarm fatigue thanks to smart features and discreet sound packs, and lets you log insulin and
carbs in seconds. The people who look after you see your glucose live on their Android phone or in their **Mac menu
bar** or on the taskbar of a **Windows** PC (or your own), shared **end-to-end encrypted** over
public Nostr relays or Bluetooth nearby. There's no cloud account to create and no server to host. It's compatible with the DIY diabetes ecosystem (xDrip+, Nightscout...), and
its glucose charts are advanced, beautiful and easy to understand.
The name is Catalan-ish: *sucre* (sugar) + *ara* (now).

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="website/src/assets/showcase/en/pen-card-dark.webp">
    <img src="website/src/assets/showcase/en/pen-card-light.webp" width="380" alt="The glucose of someone with an insulin pen: the value, its trend arrow, the last treatment, the time in range and the graph of a made-up day">
  </picture>
  &nbsp;
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="website/src/assets/showcase/en/pump-card-dark.webp">
    <img src="website/src/assets/showcase/en/pump-card-light.webp" width="380" alt="The same day with an insulin pump: the active insulin beside the value and below the graph, and what is left in the pump">
  </picture>
</p>

> **Important disclaimer: a DIY project**
>
> I made Sukrara for myself and share it with everybody. I use it every day, at my own risk, and it works fine, but I
> can't guarantee it. Anyone else who uses it does so at their own risk too. The apps are still in development: all
> the core features are there, but many more improvements and cool features are coming. See also [Legal](#legal).

## What it does

Every behaviour, with every rule and number, is in [docs/FEATURES.md](docs/FEATURES.md).

### Interconnectivity

- Send to LibreView, Tidepool, Nightscout and Health Connect. LibreView gets glucose from a Libre 3 Sukrara reads itself
  or a Libre 1 / 2 read through Juggluco, earlier glucose when you ask; home warns when LibreView stops getting your
  glucose. Your insulin, carbs and notes go too, a note written on a dose included.
- Can act as an xDrip+ or Nightscout API, and broadcast glucose to apps like AAPS.
- Sukrara companion apps:
  - Family and friends see your glucose live on their devices.
  - Via Bluetooth when nearby, or Nostr (internet) when far away. Both sides see which: your header marks the
    followers nearby, the followers list who is paired nearby, and their phone, Mac or PC shows Nearby, Internet or Offline.
  - Platforms: Android, macOS and Windows.
  - End-to-end encrypted, no server to host.
  - Choose who can add treatments to your log when you invite them; change it any time from their sheet.
  - When someone stops following, your phone is told and lists them as a past follower, even if their phone was
    offline then; following again takes a new invite.
  - Followers see where your glucose comes from (your sensor, Juggluco, Nightscout, LibreLinkUp, Dexcom Share or MiniMed) and the
    sensor when your phone reads it. When readings stop, they see which side went quiet: your phone (off, offline, no
    battery) or its source (*No readings from LibreLinkUp*, Bluetooth off, the sensor out of range, the pump out of
    range of the phone, LibreView maintenance), and the no-data alert says it too. When the sensor has ended, their
    phone or Mac tells them once.
  - When the phones (or the phone and the watch) run different versions, the one you look at says which app to
    update, with one button to that update; the watch keeps showing your glucose meanwhile. The older phone is told
    too, even when nobody looks at the newer one.
- Can read glucose data from Juggluco, and brings back everything Juggluco holds (every sensor it kept) by itself, once.
- Can read your (or someone else's) Nightscout site as the source, on the phone and on a Mac without Sukrara on the
  phone: glucose a few minutes late, treatments both ways (the site's read-only), the sensor's life from its Sensor
  Start (or the start you set when it has none), and never uploaded back to the same site. Your own site's missing days
  come back by themselves (the last 90 days), never twice, and a stop sticks.
- Draws your sensor: each one where you choose which to start, and yours on top of Settings › Sensor with the days it has
  left. When the source doesn't say which you wear, choose it from 30, by brand, and Sukrara knows how long it lasts
  (Android).
- Can read LibreLinkUp as the source while the Libre app keeps the sensor (your own glucose, or someone else's with
  your LibreLinkUp account), on the phone and on a Mac without Sukrara on the phone: about 30 seconds late, 12
  hours back, the sensor's life; while the Libre app uploads your glucose to LibreView, Sukrara sends your treatments
  there beside it, as a second device (*FreeStyle LibreLink*), without touching the Libre app's upload (log each
  treatment in one app only); on the phone, take the sensor over in Sukrara with an NFC tap whenever you're ready (after three steady days with the Libre 3 app, home suggests it, and a sensor's end
  offers it; the LibreView upload follows by itself, so your clinic and LibreLinkUp followers keep seeing your glucose) and give it back to the Libre app any day
  (*Move to the Libre app*: Sukrara lets go at once and ticks off each step); when the Libre app and Sukrara both
  connect to the sensor and neither gets readings, Sukrara steps back and asks which app keeps it, and every way to pair
  or take over a sensor first checks that the Libre app, Juggluco or xDrip+ is force-stopped (*Open App info*, a tick
  as soon as it is); picking LibreLinkUp for your own Libre 3 first shows, drawn side by side, why reading the sensor
  directly is better (every minute, no internet, still uploaded to LibreView, back to the Libre app any day); on the Mac, your treatments stay on the Mac. Abbott may
  change or end LibreLinkUp any day: Sukrara says so when it stops. LibreLinkUp stops during LibreView's maintenance
  too: Sukrara says so and until when (Abbott's status page), warns before a planned window, and the no-data alert
  says why.
- Can read Dexcom Share as the source while the Dexcom app keeps the sensor and its alarms, on any phone, iPhone too (your own
  glucose, or someone else's with the account of their Dexcom app), on the phone and on a Mac without Sukrara on the phone:
  the glucose and its arrow every 5 minutes, once the Dexcom app has uploaded them, the last 24 hours at once, and what was missed
  when it comes back. Not yet tested: nobody has tried it with a real Dexcom. For a G6, G7, G7 15 Day or ONE+; a Stelo and a
  Dexcom ONE have no Share. It needs internet and, in the Dexcom app, Share on with at least one follower (you can invite
  yourself). It brings no treatments and doesn't say when the sensor started: you set it (on the phone, only for your own). On
  the Mac, your treatments stay on the Mac. One tap makes one sign-in, because Dexcom locks an account after a few wrong
  ones. Dexcom may change or end Share any day: Sukrara says so when it stops. Dexcom's terms don't allow other apps to
  sign in, and Dexcom could suspend the account: it's your account, so it's your decision.
- Can read a MiniMed 780G pump's glucose while the pump keeps its sensor and its alarms. On the phone, from MiniMed
  Mobile's notification: offline, every 5 minutes, about a minute after the pump, the pump's arrow kept with each
  reading (the trend follows it by default, shown as the pump's stacked arrows); Sukrara checks each MiniMed Mobile version on the phone before it
  shows a value from it, and says plainly when it can't read one. CareLink, set up together with it, adds the last 24
  hours, exact times, the sensor's end and the boluses and meals given on the pump (read-only, never the automatic
  doses). With MiniMed Mobile on an iPhone, on a Mac without Sukrara on the phone, or to follow someone's 780G with a
  care partner account: CareLink alone. If your phone runs
  Sukrara, your Mac follows the phone instead (a second CareLink sign-in with the same login ends the first). The
  sign-in is Medtronic's own page: Sukrara never sees the password, and it never uploads anything to CareLink.
- Shows a MiniMed 780G pump (both apps, through CareLink, asked every 5 minutes; on the phone active insulin
  also comes from MiniMed Mobile's notification, so it stays current offline): active insulin as a drop that fills with it and
  the insulin going in now beside it (all automatic insulin over 30 min, 0 while the pump holds it back before a low),
  on a scale from your last 7 days or your own; SmartGuard, Safe Basal, a Temp Target, a suspend or a stopped pump in the
  header's slots; under the graph, the active insulin graph and the pump status line, which also shades the graph; beside
  it, the time left of the infusion set, the reservoir, the pump battery and the phone battery; *Enter BG* and *Delivery stopped* pills only when you must act. Boluses you
  gave stay read-only treatments with their exact amounts (and quiet highs as a logged dose); a bolus the pump can't say
  you gave shows as a pile of balls with "?" and never counts; automatic doses never become treatments and never quiet
  an alert. Settings › Graph chooses what shows under and beside the graph, which statuses and how, with
  its own for the widgets; Active insulin shape has the shape and its scale; Insulin pump the mode names. The people who follow you (phone or Mac) see the same pump, struck by the pump's own age, and hear
  its alarms that stop insulin (delivery stopped, flow blocked, no insulin left), once each; insulin low, battery low,
  automation off and fingerstick needed if they turn them on. Your own phone never rings them again. On Android the
  pump's alerts also come from MiniMed Mobile's notifications (a blocked flow, low or empty reservoir, the battery,
  SmartGuard exit, *Enter BG*, a lost sensor signal), in MiniMed Mobile's own words in any language it speaks; an alert
  Sukrara doesn't know stays a generic pump alarm.
  Android 17's Live Update shows active insulin with its rate and the pump's state as a live countdown
  (*Resumes in*) or count-up (*Paused for*, *Stopped for* in red); Android 16's adds active insulin after the glucose
  and a line for a pause, a stop, a mode or a bolus. The chip, the root status bar text (after the glucose or first) and
  the Mac's menu bar can show it beside the glucose ("124 2.4u"), and the notification icon can be it.
- Lists a pump user's treatments as the pump gave them (both apps): her pump's boluses read-only with a lock (a tap
  shows delivered of programmed and an extended bolus's two parts: *2.1 of 4u*, *3u now + 3u over 2h*), unconfirmed
  boluses as *1.5u?* with the pile of balls, automatic doses as one row per stretch (*Automatic: 9 doses, 2.4u*) that
  opens to its doses; *Add treatment* starts in Carbs while a pump is linked and asks before
  logging a dose next to a pump bolus, so nothing counts twice.
- Shows a pump only beside its own person's glucose: the one that comes with the glucose (CareLink, Nightscout, a
  followed Sukrara), or your phone's own pump apps beside your own. Following your child never shows your pump; when your
  phone runs your child's, Sukrara asks whose it is (Android).
- Puts the sensor and the pump on one page, Settings › Source (Android and Mac), with a small map of how both reach it, and
  lets you choose the pump first: it decides how your glucose can arrive.
- Shows a Medtrum Nano (Android and Mac) through an EasyView follower account, once you say whose pump it is: the
  account follows someone, and Sukrara asks by name.
- Shows an Omnipod 5 (Android) from the Omnipod 5 app's notifications on the same phone (Settings ›
  Source › Choose pump), beside your own glucose, offline: its mode (Automated, Limited, Manual, Activity),
  active insulin and its alarms (blockage, pod error or expired, insulin low…), read with the app's own words in every
  language it ships. Built from Omnipod 5 4.1.0's texts and never tried with a real Omnipod 5: the
  Omnipod 5 app is the one to trust.
- Asks a pump user where her alerts should ring (the pump, its app, Sukrara, any mix: in setup, in Settings › Alerts ›
  Where alerts ring and once on home when a pump is linked) and adapts: beside the pump Sukrara never rings like an alarm;
  without Sukrara it shows lows and highs without a sound. Very low, extremely high and no data always ring as set, and
  followers get every alert. With another pump it asks again, and while the pump's data doesn't arrive every alert rings as set. On Android a button opens the pump app's notification settings.
- Logs a set change without opening Sukrara (both apps): the quick dialog from the widget, the notification, the tile or
  home has *Treatment* | *Set* for a pump user, *Set* with the days left; after a new reservoir it opens there. A change
  logged in the last 6 h is corrected or deleted in the same place. On the Mac, *Log Set Change* in the panel and the
  right-click menu logs it at once.
- Counts your infusion set's days (both apps): *Set* in that dialog, Settings › *Infusion set* (*Log change*, now or any day and time, with the day the next one is due, and
  the last one can be corrected) or the Mac's Pump page (*Changed now*, also 30 min / 1 h ago), all with *Undo*, resets the set badge on your phone and Mac. You pick the ones you use from a list of sets, pods and
  patches with drawings (your pump's first, a search, or a custom one with its name, days and look) and how many days each lasts you; setup on Android asks once. The Pump page, which opens from the
  active insulin or the times left beside the graph, also says where the pump data comes from, what active insulin counts and each
  part's time left. A set change goes to Nightscout as a site change; a reservoir alone never restarts the set.
- Can log a set change automatically on your Android phone when you have one set saved. After a MiniMed refill or
  loading signal, Sukrara checks your own CareLink reports for tubing and cannula fills. This can take a day.
  With Medtrum EasyView it looks for patch activation. Review or delete the entry under *Last change*, or turn off
  *Log set changes automatically* in Settings › Infusion set. With several sets you choose which one went in.
- Shows your insulin pump from a Nightscout site too (both apps, while it is the source) that AAPS, Loop,
  Trio, OpenAPS, tconnectsync (Tandem) or Glooko (Omnipod 5) fills: active insulin (a loop's below zero too) and what goes
  in now, the pump's modes with its own names and values, pauses and stops, insulin left, the set's or pod's days and
  the batteries. What the uploader doesn't send stays unknown, never guessed; the loop's own doses never quiet an alert.
- Reminds you to change the set (Android): the evening it's due at 20:00 and every evening until it's changed, with *Log
  change*, *Snooze 1 h* and *Turn off*; your own reminders on that page. A new reservoir with no set change asks
  once *Did you change the set too?* (*Yes, now* / *No, only insulin*). When the set and the sensor fall due the same
  day, the page says so ("Set and sensor both due Thursday: change them together?"), with a close. With a
  MiniMed through CareLink, a pump clock 30 min or more off the phone's (a trip, a daylight-saving change) gets one
  silent notification, *Your pump's clock is 6h behind*, and a line on the Pump page until you set it.
- Asks a pump user to check her set when a high won't come down (both apps): at 250 mg/dL or more, not coming down 90
  min to 4 h after a bolus she gave, on a set past its first day, once per high, at notification volume: the site, the
  tubing or pod, and ketones. Never a dose. *Log set change* (Mac: *Set changed*) and *Turn off* on the notification; Settings › Alerts turns it
  back on.
  On a Garmin watch: active insulin and the pump's mode in the watch app's glance and page, active insulin in Sukrara
  Aura's treatment field, struck through (or grey) once the pump's data is old; amounts exactly as dosed there too.
- Reads AAPS on the same phone too (Android, no internet needed, once its *External Companion Apps* plugin is on): active
  insulin, what goes in now and a bolus filling as it goes in, ahead of its Nightscout site, which still fills in the
  modes and the loop's doses.
- Everything stays on your phone by default.
- [Planned]: Define a formal open standard for sharing glucose over Nostr.

### Alarms and notifications

- Highly customizable alarms.
- Each alert type has its own sound and vibration.
- Sounds are discreet, with a different intensity for each alert type.
- Pick a sound pack for every alert, or a different one per alert. On Android, any sound on your phone too.
- Minimal alert fatigue: alerts go quiet when you've already acted, and wait while your glucose is clearly heading
  back into range.
- An alert on screen shows the current value, updated silently, and stays up while you're still out of range.
- One notification on Android: the glucose notification rings as the alert itself, no duplicate. Optionally, alerts
  also as their own notifications for your watch.
- Optionally, alarms can ring loud, even in Do Not Disturb.
- On Android an alarm opens over the lock screen, if you allow it: your glucose, *Treatment* and *Mute* in big buttons, no
  unlocking. The rest of Sukrara stays locked.
- Configure how alarms repeat while your glucose stays out of range.
- Falling fast / rising fast alerts on the readings' trend, once the fast move has lasted 5 minutes (with a MiniMed
  pump, on the pump's own arrows as it shows them).
- Unacknowledged very lows can alert the people who follow you.
- Quick actions in notifications: Treatment, Remind less, Mute (15 min to 2 h, or a length you type).
- On a Garmin watch with the Sukrara watch app: the alert on your wrist when it rings on your locked phone (never
  twice with the phone in your hand, nor again once you've seen it). Its actions and *Mute alerts* are [Planned]: no Sukrara for
  Android out so far takes them from
  the watch.
- On a Pebble: alerts that ring on your locked phone, from Sukrara's watch face or app where one is open (it vibrates and says why), else
  as a notification with *Mute 30 min* and *Mute 1 h*. If you want, the phone opens Sukrara on the watch for an alert, it keeps vibrating, or it
  vibrates in Quiet Time too: all off at first.
- [Planned]: Predictions, more and cooler sound packs...

### Ready in a few steps

- Setup asks only what alerts and monitoring need: whose glucose (yours or someone else's, two illustrated choices) and
  where it comes from (your sensor, Juggluco, a Nightscout site, LibreLinkUp, Dexcom Share, MiniMed Mobile or CareLink, or another
  Sukrara), then permissions, the sensor and alert levels;
  followers, insulin pens, updates and your old history come after, right away or later from Settings › Finish setup.
- Change whose glucose and its source any time in Settings › Source: the same app wears or follows, no reinstall. The
  Mac asks only where the glucose comes from: names come from the source.
- One person, one link: a device follows a Sukrara or reads another source, never both. Picking another source while
  following asks first; leaving asks which settings and history the device keeps, and the wearer is told.
- On the Mac, ChatGPT, Claude and other AI apps can ask for the glucose, a summary of the night or the last 90 days, and what was logged. They only read, and only once connected in Settings › Assistants. Shortcuts, and Spotlight from macOS 26, answer the same questions on the Mac itself.
- Sukrara for Mac and for Windows open again by themselves after a crash, and say when it stopped and whether alerts may have been missed.
- A feature you use that Android or macOS blocks (a missing permission, a login item waiting for you) never fails
  silently: home or the menu bar panel says so, with Allow and Turn off.

### Log effortlessly

- Supports smart insulin pens:
  - NovoPen Echo® Plus.
  - Tap it to the phone from any app: the dose shows big over what you were doing, with Undo, and you can add carbs
    or the other insulin right there.
  - With Sukrara open it reads the pen at once. Meanwhile the phone can't pay: leave Sukrara to pay.
  - Tells priming apart from injections.
  - Each pen has its picture, in the model and colour you choose, so you can tell the rapid one from the long-acting one.
- Quick actions in notifications.
- Quick log pop-up by tapping the widget, the notification, an alert's Treatment or the Quick Settings tile.
- Say it (Android, Mac): the form's microphone fills in what you took, in Spanish, Catalan or English, and you press Save.
- Set when it happened in the same pop-up: 5 to 30 min ago with one more tap, or any past day and its time.
- Add logs from the Sukrara companion apps.
- Your last 24 h of logs on the home screen, and a Treatments page with 31 days: each treatment with its chart marker,
  the glucose and trend when you logged it, and a mark only when it isn't in LibreView yet. Tap a treatment to
  edit it or add a note (pen doses too) in a sheet; swipe it away to delete, with Undo.
- [Planned]: From a Garmin watch with the Sukrara watch app: rapid or long insulin or carbs in a few presses, your usual
  amounts a tap away. No Sukrara for Android out so far takes them, so log on the phone. One that does gets each from the watch,
  with its own time, when the phone is back; until then the app says what waits and since when, to send now or undo.
- From a Pebble with the Sukrara watch app: rapid or long-acting insulin or carbs with the buttons, hold to log, Undo for 10 s. With the phone
  out of reach the watch keeps the entry, says it isn't logged yet, and sends it once the app is open near the phone.
- [Planned]: Logging through voice assistants and AI apps...

### Glucose always at a glance

- Your glucose in the status bar as a Live Update chip (Android 16+), as the notification icon (glucose and trend, glucose, trend,
  active insulin or just Sukrara's icon; some phones may show Sukrara's logo there instead) with the graph in the notification, or with root as text anywhere in the status bar (e.g. next
  to the signal icons), its notification optional: one choice in setup and in Settings › Status bar,
  root checked and picked for you when the phone has it. Or nothing at all: monitoring and every alert keep working.
- Home screen widget. You never need to open the app.
- Lock screen widget with root. No need to unlock or touch the phone. The glucose notification steps aside while it
  shows; alerts and anything that needs you stay.
- Root is never needed: Settings › Advanced › Root says what it is, whether your phone has it, and what it adds.
- Persistent notification with the widget.
- Open **Sukrara** in Android Auto to see glucose, trend and reading time without music. The centre display starts on.
  Passengers can see it. **Full area** puts the time and unit beside the button on compatible screens.
  The reading, metrics and graph use the width below them. If the drop fades, tap the card to show it again. **Compact** keeps the
  text and an optional image. Choose a layout or hide readings in Settings › Android Auto. The Google Play version uses
  Compact. The GitHub version also offers Full area. [Missing from the car?](docs/android-auto-setup.md)
  The optional music cover works separately on wide screens, needs notification access and
  keeps the music controls. Alerts stay on the phone. The car’s own music tile keeps the original song cover.
- macOS companion app with glucose in the menu bar (as text, or a pill when very low or very high, its corners square,
  rounded or round; the arrow and a sparkline of the last hours on the side you pick, or either alone), alarms and widgets.
- Windows companion app with glucose on the taskbar, with its arrow and a sparkline of the last hours, or floating over your
  other windows, or only as an icon. A click opens the graph and the treatments; a window has the rest. It does what the Mac app
  does: follows a phone by invite or Bluetooth nearby, or reads LibreLinkUp, Dexcom Share, Nightscout, MiniMed CareLink or Juggluco on the home
  network by itself; the same alarms and sounds, a very low until you answer; treatments, the glucose report, the pump. It opens again by itself
  after a crash or a hang, and says when it may have stopped. A PC that sleeps, is off or waits for you to sign in alerts nobody. No source has
  been tried with a real account on Windows yet. The version from the Microsoft Store also has widgets for Windows' Widgets board.
- Watch faces for Garmin: Sukrara Aura, for watches with a round 390 × 390 AMOLED screen (Venu 3S, vívoactive 6,
  Forerunner 570, Descent Mk3i 43 mm …), with four fields of your choice: time in range, your last treatment or anything the watch
  has (steps, heart rate, weather, sleep, training…).
- Sukrara, the watch app for Garmin: your glucose in the watch's glance list, a page with the value, rings and a chart
  of the last hours, a page with the glucose report (time in ranges, average, GMI, CV over 1 to 30 days), and
  four complications that put your glucose, its trend and history, or a Log shortcut on any watch face that takes
  them.
- Sukrara data field for Garmin: your glucose and its recent line on an activity's data screen, a full-page alert
  during the activity if you turn it on, and your glucose saved in the activity, charted in Garmin Connect.
- Other Garmin faces and data fields made for xDrip+ read Sukrara's xDrip+ server, and any Connect IQ watch face can
  read Sukrara's own watch-face data with the SukraraFace Monkey Barrel (`apps/garmin/sdk`, 0BSD: the fetch, the
  version, never an old value as current, the unit and LO / HI, typed fields; its own releases, `face-sdk-v<version>`
  with `SukraraFace-<version>.barrel`) and its JSON
  Schema (the developer page: sukrara.mauri.app/developers/garmin-faces/, with a sample face in `apps/garmin/sample`).
- Watch faces for Pebble, for every model, round ones and those without colour too: Sukrara Hills, your last three hours as a landscape with
  the sun at the latest reading, and Sukrara Tilt, your glucose in the largest digits with a line that leans with its trend. A range is
  said by its word, its shape and its colour. Dark in Quiet Time.
- Sukrara, the watch app for Pebble: your glucose with a graph of 3 to 24 hours, time in range, average glucose, GMI and variability over 1 to
  30 days, logging, alerts and mute; one page (glucose, trend, graph) on the first Pebble and Pebble Steel. The watch faces and the app can't go online: they talk only
  to Sukrara, through [Gravel](https://f-droid.org/packages/com.anopticlabs.gravel/) or Pebble's own app ([which does what](https://sukrara.mauri.app/pebble/#which-phone-app)).
- Sukrara's plugin for Pebble's own app: your glucose with its trend and its time on other makers' watch faces that show readings from plugins.
  Off until you connect it and Sukrara asks you.
- Getting the Garmin apps going from the phone: a setup step when Garmin Connect is on the phone (what each app gives,
  sending on or off, each one's Connect IQ store link), and a home tip with *Turn on* when a watch has
  one of Sukrara's apps but sending is off.
- A trend arrow you can trust: worked out from your readings (minutes sooner than the sensor's own arrow), turning
  smoothly with how fast glucose moves, and the same on every screen. Quick, Balanced, Smooth, or the sensor's own.
  With a MiniMed pump, the pump's own arrows by default, so Sukrara never says something else than the pump; with a
  sensor, *Same as your sensor's app* shows the arrow you already know. Or your own: a precise angle, the number of arrows
  like a MiniMed pump (one to three straight arrows by speed, none when steady), or 45° steps like a FreeStyle Libre.
- Graph and metrics: your glucose, and everything beside it and on the graph, one example each drawn by the app itself
  (Settings › Guides on Android, Help › Graph and Metrics on the Mac, and on the website). New people are offered it on
  home a day after installing.
- Help and feedback on Android: report a problem or suggest an idea by email, with what Sukrara did lately and the pictures
  you add (cover what you don't want to share). You see all of it before it goes, and it never holds a glucose value,
  an amount of insulin, a name or a serial number. If Sukrara ever can't open, a page says so, says not to rely on it,
  and keeps trying in the background.
- [Planned]: Home Assistant...

### Data analysis and reports

- Glucose report: time in ranges, average glucose, GMI (estimated HbA1c) and glucose variability (CV), over 1, 7,
  14, 30 or 90 days.
- Your whole history stays: every reading and treatment, with no time limit, on the phone, the Mac and the PC (a follower's
  too), and Sukrara stays as fast after years.
- Your doctor or clinic still gets your data through LibreView or Tidepool.
- Bring your history back: everything Tidepool, LibreView (you sign in on LibreView's own page inside Sukrara and tap
  its download: the whole file comes straight in, no Downloads folder or file picker) or a file holds, years of it,
  with progress and *Stop* (from Tidepool also your pump's basal, automatic doses, set changes and alarms, under the
  pump's live data); CareLink's last 90 days, all it keeps (downloaded with the MiniMed source's CareLink
  sign-in, or its export file: glucose, manual boluses and meals, and from the pump set changes, suspensions and alarms; CareLink keeps no active
  insulin); a t:slim X2 or Mobi pump's
  history from Tandem Source, after a note on what comes back, its upload delay and Tandem's terms, and a sign-in on
  Tandem's own page (the pump's sensor readings, boluses and carbs, basal, Control-IQ's automatic boluses, Sleep and
  Exercise, set changes and alarms; history only, never live) (Settings › Share with apps › Import history). A CSV you open with Sukrara (*Open* on your browser's download, *Open with* in Files) is imported at
  once. Your own Nightscout site brings back everything it has by itself once, at setup or its first connection (it goes
  on where it got to if the app closes), and its *Bring back your history* reads it all again. With your own CareLink
  signed in or your own Nightscout site, missing days of the last 90 come back by themselves: at setup, after a
  reinstall or a gap, never twice (a stop sticks). In a new source's first days, while the metrics lack readings, home
  offers it once: *Bring back 90 days from CareLink* or *Bring back your history from Nightscout* (when it couldn't
  fill by itself), from LibreView.
- Import/export your history and settings (Settings › Import and export).
- Gamification: cool visual effects from 90% time in range. (More TBD)
- The home screen widget shows a lot of useful data, cleanly:
  - Glucose value and trend.
  - Time in range over the last 7 days.
  - Time since your last insulin or carbs as the big number, its amount under it, or today's time in range.
  - 12 h glucose chart with range bands and colors.
  - Glucose distribution.
  - Markers for insulin and carb logs.
  - Handles edge cases: data gaps, a sensor about to end or past its end that still gives readings, muted alarms...
- [Planned]: Advanced charts, more gamification...

### More

- Battery optimized.
- Many settings, but organized and explained: Alerts, Readings (unit, ranges, trend arrow), Graph, Metrics (what
  stands beside the glucose: a pump's active insulin, time in range, GMI, average, variability, the pump's status, the last treatment; how many and in which order), Sensor end, your data; rare ones in Alerts › Fine-tuning; search finds every one, old names included. Trust the defaults.
  A setting that can differ in the notification or the widgets (time shown, the sensor's time left) is one row that
  says the app's value and only the places that differ; its page sets each place or keeps it the same as the app.
- A nice sensor end with a Live Update and subtle reminders. Past its end it says for how long, while readings still
  come, and *Sensor ended* only once they stop. Whatever the source: where it doesn't say how
  long a sensor lasts (LibreLinkUp's Libre 3 or 3 Plus, Dexcom Share, Nightscout, Juggluco) you pick the length, and where it doesn't
  say when it started you set the start.
- Real-time readings from almost any CGM.
- Multilingual, but English is the main language.
- No ads, no analytics, no tracking, no account.
- Free and open source (GPL-3.0). Code on GitHub: mauriciabad/sukrara.
- Actively developed: contact me to add or change features.
- [Planned]: Massive UI/UX improvements.

### Compatible CGM sensors

- **Directly:** Abbott's FreeStyle Libre 3 and 3 Plus. Not yet tested on a real sensor: Dexcom G6, G7 / ONE+ and
  G7 15 Day / Stelo; Accu-Chek SmartGuide; Aidex X / LinX.
- **Through [Juggluco](https://github.com/j-kaltes/Juggluco)** (Sukrara reads what Juggluco reads): FreeStyle Libre 2,
  2 Plus, 3 and 3 Plus; Sibionics GS1; Dexcom G7 / ONE+; Accu-Chek SmartGuide; CareSens Air; Aidex X.
- **Through Dexcom Share** (the Dexcom app on any phone, and internet), not yet tested: Dexcom G6, G7, G7 15 Day and ONE+.
- **Through a MiniMed 780G pump** (MiniMed Mobile's notification, CareLink): the sensor the pump reads (Instinct,
  Simplera Sync, Guardian 4; tested with the Instinct).

### Insulin pumps

Sukrara reads and shows a pump; it never controls one. What you'll see, pump by pump:
[sukrara.mauri.app/pumps](https://sukrara.mauri.app/pumps/).

| Pump | Through | On | Tried with a real pump |
|---|---|---|---|
| MiniMed 780G | CareLink | Android, Mac, Windows | Yes, on Android |
| Any pump AAPS runs | AAPS on the same phone | Android | Not yet |
| Any pump Loop, Trio, AAPS or OpenAPS runs | your Nightscout site, as the glucose source too | Android, Mac, Windows | Not yet |
| Medtrum TouchCare Nano | an EasyView follower account | Android, Mac, Windows | Not yet |
| Tandem t:slim X2, Mobi (history only) | Tandem Source (Android), or Nightscout with tconnectsync | Android, Mac, Windows | Not yet |
| Omnipod 5 | the Omnipod 5 app's notifications, on the same phone | Android | Not yet |
| Omnipod 5 (history only) | Nightscout with Glooko | Android, Mac, Windows | Not yet |

## Install

Downloads are on [GitHub releases](https://github.com/mauriciabad/sukrara/releases); Android also on
[Google Play](https://play.google.com/store/apps/details?id=app.mauri.sukrara). What Sukrara keeps and what it
sends where: the [privacy policy](https://sukrara.mauri.app/privacy).

### iPhone · TestFlight

**Testing by invitation only** on iOS 26.1 or later. Sukrara reads a FreeStyle Libre 3 directly, including while locked.
Allow alarms and choose *Ring Like an Alarm* for lows and turn on *High* in the silent mode settings. With your permission,
Sukrara sends readings and confirmed doses to LibreView. No Apple Watch app, Apple Health, NFC pen reader or glucose questions
for Siri in this build. A sensor started with Libre by Abbott 1.4 or later can't be taken over yet.

While Sukrara reads the sensor, the Libre app gets no readings and gives no alarms. A whole night with the iPhone locked
is unproven. Keep an independent second alarm. Turn off automatic updates in TestFlight and open Sukrara after every update
before expecting alarms. Each build expires 90 days after upload.

<div lang="es">

**Pruebas solo por invitación** en iOS 26.1 o posterior. Sukrara lee el FreeStyle Libre 3 directamente, incluso con el
iPhone bloqueado. Permite las alarmas y elige que las bajas y las altas suenen también en silencio. Con tu permiso envía
lecturas y dosis confirmadas a LibreView. Esta versión no incluye app para Apple Watch, Salud de Apple, lectura de plumas
por NFC ni consultas de glucosa a Siri. Aún no puede leer sensores iniciados con Libre by Abbott 1.4 o posterior.

Mientras Sukrara lee el sensor, la app de Libre no recibe lecturas ni emite alarmas. No se ha probado una noche entera
con el iPhone bloqueado. Mantén una segunda alarma independiente. Desactiva las actualizaciones automáticas en TestFlight.
Después de cada actualización, no sonará ninguna alarma hasta que abras Sukrara. Cada versión caduca a los 90 días de subirla.

</div>

### Android

Android comes in two versions, the same app with the same key (installs over each other, keeping the data): the
**GitHub version** (GitHub releases, Obtainium), which **can update itself once you turn it on** (opt-in, so the
same APK can go on F-Droid: setup's *Keep Sukrara up to date* step and a banner on home and in Settings suggest it, with
*Turn on* and *Not now* side by side; Settings › About › Updates keeps the switch): once a day it asks GitHub for a new
version, outside any app store, and says so in a quiet notification (*Update*, *Release notes*; never in the alerts), downloads it, checks that it is the
release's file and signed with Sukrara's key, and installs it, never while an alert is showing or a very low is on;
monitoring comes back by itself right after. Android asks you once to allow installs from Sukrara; with *Install
updates automatically* on (Settings › About › Updates, off by default) it updates without a tap where Android allows
it ([docs/FEATURES.md › Updates](docs/FEATURES.md#updates-android-github-version)). The [**Google Play
version**](https://play.google.com/store/apps/details?id=app.mauri.sukrara) is updated by Play and therefore has no updater of its own; Settings › About [compares both versions](https://sukrara.mauri.app/android/#versions). Settings' *About* row shows the version (or the update found); the page says which one is installed, that Sukrara isn't a medical device (setup's Welcome
too), links the privacy policy and links to the website's
[Versions](https://sukrara.mauri.app/android/#versions) ([docs/20-publishing.md › Flavors](docs/20-publishing.md#flavors)).

To find Sukrara on another device, open **About** on Android, Windows or the GitHub version for Mac.
Each link opens that platform’s page with setup instructions. On Android you can also search Settings by name.
The Mac App Store version links to the Android phone it can follow.

The Mac app likewise: the **GitHub version** (the dmg and the Homebrew cask), which **updates itself**: once a day it
looks for a new version (signed by Sukrara and checked before it installs) and offers it in the menu bar panel, with
*Install and Relaunch* in one click (Settings › General › Software Update: *Check for Updates…*, automatic checks, automatic
install; [docs/FEATURES.md › Updates](docs/FEATURES.md#updates-mac-github-version)); and the **App Store version** (in
preparation, TestFlight first), sandboxed and updated by the Mac App Store, so without an updater of its own. About Sukrara (app menu, right-click menu, Settings › General) says which one is installed, that Sukrara isn't a medical device,
and links to the privacy policy ([docs/FEATURES.md › Mac App Store version](docs/FEATURES.md#mac-app-store-version-mac)).

- **Android** (Android 13+, arm64): from [Google Play](https://play.google.com/store/apps/details?id=app.mauri.sukrara) (a new version gets there later than here: if it says that Sukrara isn't for your phone, take the file), or download `Sukrara-<version>.apk` on the phone and open it; allow installs from
  your browser when asked. Installed this way, Android blocks the notification access MiniMed Mobile and the optional music cover need until you
  allow restricted settings: setup walks you through it, or Settings › Android Auto. Updates install over the old version and keep your data. With
  [Obtainium](https://obtainium.imranr.dev/), add `https://github.com/mauriciabad/sukrara`.
- **Mac** (Apple Silicon, macOS 15+): download `Sukrara-<version>.dmg` and drag **Sukrara** onto **Applications**.
  It's signed with a Developer ID and notarized by Apple, so it opens like any other app. Sukrara lives in the menu
  bar (no Dock icon). Or with Homebrew: `brew install --cask mauriciabad/tap/sukrara`. Either way Sukrara then
  updates itself (the cask says `auto_updates`, so `brew upgrade` leaves it to the app; `brew upgrade --greedy` still
  works).
- **Windows** (Windows 10 1809+ and 11): from the [Microsoft Store](https://apps.microsoft.com/detail/9PN0TSV57CZR) on Windows 11 24H2 or newer, which also updates it; or, on any of them,
  from [its page](https://sukrara.mauri.app/windows/):
  `Sukrara-<version>-x64-Setup.exe`, or the `arm64` one for a PC with a Snapdragon. It needs no administrator. It has no certificate
  that Windows knows, so Windows asks first; the page says what to press, and what it does. Sukrara then updates itself: once a day it looks for
  a new version, signed by Sukrara and checked before it installs, and asks before it restarts for it
  ([docs/FEATURES.md › Updates](docs/FEATURES.md#updates-windows-github-version)). Tried so far on Windows 11 with an Intel or AMD processor.
- **Garmin**: from the Connect IQ store
  ([Sukrara Aura](https://apps.garmin.com/en-US/apps/2859fe48-7e9e-4e52-ae2a-a319fa76fcfc),
  [the watch app](https://apps.garmin.com/en-US/apps/c8c7b5e9-35e6-4941-b811-3bf7c9238c9a),
  [the data field](https://apps.garmin.com/en-US/apps/bae83264-c160-4498-8a4d-492b4ea7d630)), or without the store from
  the release: `<App>-<version>-sideload.zip` holds one `.prg` per watch model, to copy into the watch's `GARMIN/APPS`
  folder (it doesn't update itself; the store's copy replaces it). All need Sukrara for Android and Garmin Connect on
  the phone:
  - Watch faces: Sukrara Aura (round 390 × 390 AMOLED: Descent Mk3 / Mk3i 43 mm, Venu 3S, Venu 4 41 mm,
    vívoactive 6, Forerunner 570 42 mm, epix Pro (Gen 2) 42 mm, MARQ (Gen 2) and MARQ Aviator, Approach S70 42 mm).
  - Sukrara, the watch app, and Sukrara data field (every watch with Connect IQ 5 or newer: fēnix 7, 8, 9 and E,
    epix (Gen 2) and epix Pro, enduro 3 and 4, Forerunner 70, 165, 170, 255, 265, 570, 955, 965 and 970, Venu 2,
    3 and 4, Venu Sq 2, Venu X1, vívoactive 5 and 6, Instinct 3 AMOLED and Instinct Crossover AMOLED, MARQ (Gen 2)
    and MARQ 3, Descent Mk3 and G2, Approach S50, S70 and S72, D2 Air X10, Mach 1 and Mach 2; their Pro, Solar,
    S, X, Plus and Music editions too). Alerts on the wrist need Connect IQ 5.1: on the Venu 2 family, Venu Sq 2 and D2 Air
    X10 the phone's own alert notification, forwarded by Garmin Connect, stays the one you feel.
- **From this repo** (the owner's devices): `tools/install.sh phone|mac` builds the release, verifies it and installs
  it in place. It refuses a dirty tree, unmerged work or failing checks. On the Mac it makes Sukrara the `sukrara:`
  link handler. Such a build isn't a release and says so: About shows *Development build · 0.14.5 + 23 commits ·
  d744fd74 · 14 Nov*, and the updater offers only a newer release.

## Repository layout

```
apps/
  android/       Sukrara for Android (Kotlin, Compose; Gradle root)               → apps/android/README.md
  ios/           Sukrara for iPhone (Swift 6, SwiftUI), in private TestFlight testing
  macos/         Sukrara for Mac (Swift 6, SwiftPM; menu bar app + widget)         → apps/macos/README.md
  windows/       Sukrara for Windows (C#, WinUI 3, over Android's Kotlin in a process of its own) → apps/windows/README.md
  garmin/        Sukrara on Garmin (Monkey C, Connect IQ): the faces, the app, the field → apps/garmin/README.md
contracts/       what every app agrees on: alert rules + scenarios, card fixtures, settings schema, protocol,
                 treatments, export, sensor traces (every app's tests read it)      → contracts/README.md
assets/brand/    app icons and brand art
docs/            FEATURES.md (behaviour catalog), ARCHITECTURE.md, DEVELOPMENT.md, QA.md, the investigation
                 reports (NN-*.md); published as the website's developers and research pages
website/         sukrara.mauri.app (Astro + Starlight): the apps' pages in English and Spanish, privacy policy,
                 invite fallback, sound test, the Mac and Windows update feeds and App Links files → website/README.md
tools/           check/ (CLAUDE.md as checks), hooks/, install.sh, release/, settings/gen.py
poc/             the frozen research PoC: spikes/ and spec/ (Open Glucose Stream); reference only
third_party/     local only (gitignored): Juggluco, the Libre 3 native core's source
```

Each app is a folder in `apps/` with its own build and README; every app tests itself against the same `contracts/`
and the same `tools/check` rules, so a new app is one more folder.

## Build and test

Setup (JDK 21, Android SDK, Xcode, the Juggluco checkout, signing) is in [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md);
the rules in [CLAUDE.md](CLAUDE.md); the design in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

| What | Command |
|---|---|
| Repo rules (run before committing; the git hooks run it after `tools/hooks/install.sh`) | `tools/check/run.sh` |
| Android: one module's tests | `cd apps/android && ./gradlew :core:alerts:test` |
| Android: debug APK (GitHub build; `assemblePlayDebug` for the Google Play build) | `cd apps/android && ./gradlew :app:assembleFullDebug` |
| Android: everything CI runs | `cd apps/android && ./gradlew check` |
| iPhone: tests (no simulator) | `cd apps/ios && swift test` ([docs/DEVELOPMENT.md › iPhone](docs/DEVELOPMENT.md#iphone)) |
| Mac: build + tests | `cd apps/macos && swift build && swift test` |
| Website: live preview / what CI runs | `cd website && npm run dev` / `npm run build && npm run check` |
| Windows: build + tests (on a PC, in Git Bash) | `tools/windows/test.sh` ([PORTING.md](apps/windows/PORTING.md#build-and-test)) |
| Mac: app bundle with the widget | `cd apps/macos && Bundle/bundle.sh` (`--unsigned` without the signing identity; the provisioning profiles in `~/.apple-dev/profiles` are used when there, `--no-profile` skips them) |
| Settings code after a schema change | `python3 tools/settings/gen.py` |
| What waits for a release (each app has its own version) | `tools/release/release.py` (the change files in `changes/`) |
| Release apps to their channels (GitHub, Sparkle, Homebrew, Google Play, TestFlight / App Store, Connect IQ) | `tools/release/release.py android mac …` ([docs/DEVELOPMENT.md › Release](docs/DEVELOPMENT.md#release)) |
| Release builds | `tools/release/android-release.sh`, `tools/release/play-bundle.sh` (Google Play), `tools/release/mac-release.sh`, `tools/release/mac-appstore.sh` (Mac App Store), `tools/release/windows-release.py` (on GitHub) |

Manual checks per surface: [docs/QA.md](docs/QA.md). Release history: each app's own CHANGELOG
([Android](apps/android/CHANGELOG.md), [Mac](apps/macos/CHANGELOG.md), [Windows](apps/windows/CHANGELOG.md), [Sukrara Aura](apps/garmin/aura/CHANGELOG.md),
[watch app](apps/garmin/app/CHANGELOG.md), [data field](apps/garmin/field/CHANGELOG.md),
[SukraraFace](apps/garmin/sdk/CHANGELOG.md)), up to 0.17.1 [CHANGELOG.md](CHANGELOG.md). The investigations, one
report each: `docs/NN-*.md`.

## Legal

Sukrara is not a medical device and does not diagnose, treat, cure, or prevent any medical condition. Don't make
treatment decisions based on it. Use at your own risk. All product and company names mentioned are trademarks of their
respective owners. Sukrara is an independent project, not affiliated with them.

- Values may be wrong, late or missing, and alerts may not ring.
- The sensor is read for interoperability with the author's own glucose data. Per-sensor pairing data is a secret
  and is never committed here.
- The direct-sensor code also compiles [Juggluco](https://github.com/j-kaltes/Juggluco)'s GPLv3 sources, which are
  fetched separately and not included in this repo.
- The iPhone app reads the Libre 3 with [RoundWhiteDiscKit](https://github.com/airedev326/RoundWhiteDiscKit) (MIT).

## License

[GPL-3.0-or-later](LICENSE). Use it, change it, share it — but anything you build on it has to stay open source
under the same terms, and if you distribute a binary you have to offer its source too. The Windows app has
[an additional permission](apps/windows/LICENSE-EXCEPTION.md) for Microsoft's Windows App SDK, which ships with it.

```
Copyright (C) 2026 Maurici Abad

This program is free software: you can redistribute it and/or modify it under the terms of the
GNU General Public License as published by the Free Software Foundation, either version 3 of the
License, or (at your option) any later version. It is distributed WITHOUT ANY WARRANTY; without
even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU
General Public License for more details.
```
