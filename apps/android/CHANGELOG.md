# Sukrara for Android: changelog

Each release of Sukrara for Android (GitHub tag `v<version>`), newest first: `tools/release/release.py` writes each entry
from the [change files](../../changes/README.md) that name it. Up to 0.17.1 every Sukrara app shared one version and one
[changelog](../../CHANGELOG.md).

## 0.33.1 — 2027-01-02

- **Android Auto** uses Compact on Google Play. The GitHub version keeps Full area and remembers your layout when you switch editions. Both show a loading indicator while waiting for the first reading.

## 0.33.0 — 2027-01-01

- **Full area in Android Auto** uses the available pane for your glucose and graph on compatible displays. Choose Compact in Settings › Android Auto. The car colours have stronger contrast and secondary metrics stay bright. A stalled display can fall back to Compact. The time and unit fit beside the drop so the metrics use the full row below. Tap the card to bring back the drop if it fades. The app shows a loading indicator while checking for the first reading. The GitHub version links to setup help if the icon is missing.

## 0.32.0 — 2026-12-31

- **Log set changes automatically** is on by default in Settings › Infusion set. With one saved set, Android can log a change when CareLink reports both fills or Medtrum EasyView reports a new patch. CareLink can take a day. You can still answer the reservoir question right away and correct the entry under Last change.
- **About** links to the other devices that run Sukrara, including Garmin and Pebble watches. On Android, search Settings for a device by name. The Mac App Store version still links only to Android.
- **Glucose alerts fit inside the pop-up.** On some phones the rounded corners cut into the alert title and the
  bottom of the card could hide the reading time or pump details. The pop-up now uses the compact row with room
  around it. The expanded notification still shows the full card and graph ([#452](https://github.com/mauriciabad/sukrara/issues/452)).

## 0.31.0 — 2026-12-31

- **Full area in Android Auto** fills Sukrara’s part of the screen with your glucose and graph on compatible cars. The GitHub version starts with this layout. Choose **Compact** in Settings › Android Auto to use the standard view included in Google Play. Android Auto can hide apps installed from a file.

## 0.30.0 — 2026-12-30

- **Open Sukrara in Android Auto** to see your glucose, trend and reading time without music or notification access. Settings › Android Auto lets you choose a larger number or hide your readings. Android Auto can hide apps installed from a file.
- **Compare versions** in Settings › About to see how updates work in the GitHub and Google Play versions.

## 0.29.2 — 2026-12-26

- **The widgets show the infusion set you wear, as the app does.** A day after you logged a set change, the widgets, the notification, the
  lock screen and the car went back to the set before (*−5d* in red beside *5d* in the app) or showed none. If your pump doesn't send its
  boluses, the reservoir's time left was too long there too.

## 0.29.1 — 2026-12-26

- **Your glucose on your Pebble**: two watch faces, Hills and Tilt, a watch app with a graph, logging and alerts, and a plugin for other
  makers' watch faces. Turn it on in Settings › Share with apps › Pebble; how to get them: sukrara.mauri.app/pebble (#423).
- **Add by voice** (#200): the treatment form has a microphone. Say *6 rapid and 18 long-acting*: the form fills in, and you press
  *Save*. In Spanish, Catalan or English. The first tap asks which speech recognition to use before Android asks for the microphone: the phone itself, without the internet,
  or the phone's own speech service, such as Google's. Catalan needs Google's.
  - It works over the lock screen too, and touch and hold Sukrara's icon › *Add by voice* opens the form already listening.
  - Two treatments with two times stay together, each with its own: *Long · 1 h ago*.
  - What it doesn't understand fills in nothing: you see what was heard and what to say. An amount to look at, such as one that isn't usual for you or one that may have been cut off, is marked.
  - Paused before the second one? The form asks *Anything else?*, and what you say next goes in beside the first.
  - An alert comes first: the microphone stops as an alert is about to sound, and a moment later you can say what you ate for it.
- **A damaged history comes back, also when the phone is busy just then.** When your saved readings are damaged, Sukrara begins a new history
  and brings back everything it can still read. If the phone couldn't open the damaged one at that very moment, Sukrara gave up: an empty graph,
  though the readings were still there. Now it tries again until it is done, also after a restart. If Sukrara gave up on yours since 0.25, or
  brought back only a part, it tries again by itself with this version, also if you follow somebody. What you deleted since stays deleted.
- **With root, Sukrara asks once to restart System UI after this update**, for the status bar and the lock screen.
- **A glucose from a source that sends every 5 minutes no longer goes old too soon on a Garmin watch**: with a Dexcom, a MiniMed pump or Nightscout the watch struck a good value through at 5 minutes, before the next one could arrive, and a low could leave your wrist and buzz again with the next reading. Now the phone tells the watch when its glucose turns old, so both strike it at the same moment, once the next reading is overdue (7 to 8 minutes). On other watch faces, where nothing says how old a glucose is, it leaves within a minute of going old even when Garmin Connect loses Sukrara's messages; until now it could stay there until it was 10 minutes old, or be gone for hours. A Libre 3 sends every minute, and nothing changes with it. It needs the new version of Sukrara on the phone and on the watch; until you have both, the watch goes on as before ([#418](https://github.com/mauriciabad/sukrara/issues/418)).

## 0.28.6 — 2026-12-26

- **Alerts reach a Pebble.** With Pebble's app, Gravel, microPebble or Gadgetbridge on the phone, Settings › Alerts now suggests *Separate alert
  notifications*, without which a watch gets hardly any of Sukrara's alerts. With it on, the watch buzzes once for each ring and not every time the
  glucose moves, a repeat always buzzes, and you can mute with one press: *Mute 30 min* or *Mute 1 h* (#417).
- **An alert no longer stays silent because another app beeped.** While you dictate to an app or talk to an assistant, Android keeps every
  notification's sound back, and Sukrara sounds the alert itself. It could take the other app's beep for the alert and stay silent. That could
  happen to an alert at notification volume: the first one after Sukrara had started, or any whose sound you had picked in Android's settings (#431).

## 0.28.5 — 2026-12-26

- **A very low after a gap no longer leaves the phone dark.** When a very low was the first reading after a gap (*No data*), or came in the same moment as
  another alert, now and then the phone only rang for a few seconds and its screen stayed dark, without the page that shows the alarm. That came
  only when it rang again, 5 minutes later. With *Separate alert notifications* on, any
  alert could go this way, and nothing of it was left on the phone until it rang again. Now an alert stays up, whatever else comes or ends in that
  moment (#427).
- **No false *No data* for someone you have just let in.** Their device got the oldest of your last 24 hours first, so *No data* could ring
  there for a moment, until your glucose of now came. Your phone now sends the newest first, so it helps them with the Sukrara they have.
- **After you scan your sensor, No data counts from the scan.** If it had already rung and you scanned the sensor again, the next one
  could take up to an hour. Now the one on screen goes, and if no glucose comes it rings again 20 minutes after the scan, or after the
  minutes you set (a new sensor: once its warm-up is over). Nor does it ring any more at the scan of a sensor that already runs, when
  the one before it had ended. Whatever you had muted stays muted ([#416](https://github.com/mauriciabad/sukrara/issues/416)).
- **Someone you allow without internet, and remove again before there is any, gets nothing.** Their access still went out hours later,
  before the message that it ended. And **Replace this identity** without internet: cancelled, it no longer tells your followers later
  that you stopped sharing; carried out, nothing but that still goes out of the old one.
- **What you log during hours without internet reaches your followers.** A treatment logged, changed or deleted while your phone was offline for
  over an hour didn't get to them until Sukrara was started again, nor did giving someone access, removing them or letting them add
  treatments. Now it goes out as soon as there is internet.
- **Alerts with *System sound* are heard.** If you had chosen *System sound* for your alerts, they showed and vibrated but made no sound, though
  *Play sound* in the settings did. Now they play your phone's notification sound, or Sukrara's own if your phone has none (#433).

## 0.28.4 — 2026-12-25

- **Night alerts start as a copy of your alerts by day.** Turn them on for the first time and every alert is at night as you have it by
  day; then change what should be different. Before, they started from Sukrara's own levels, whatever you had chosen. Turned off and on
  again, or with the day changed later, they stay as you left them. What you have already set for the night doesn't change (#405).
- **If you follow somebody with *Their settings* and never set night alerts on your device, the night now goes by your day.** Have *Low*
  ring like an alarm by day and **from this version it rings like an alarm at night too**, also in *Do Not Disturb*; until now it was an
  ordinary notification while their night alerts were on. It works both ways: what you make quieter by day from now on is quieter at night
  too (#405).
- **Not if *Very low*, *Extremely high* or *No data* was quieter on your device by day when you updated.** So that no night gets quieter by
  the update, it then stores a night of your own: those three as loud as before, the rest as by day at that moment. That night stays as it
  is when you change the day: *Low* made to ring like an alarm later is still a notification at night, until you change it there too (#405).
- **Every alert's page says how it comes at night**, right under *Like an alarm* while night alerts are on: *At night too* while it goes by the day, or *At
  night: a notification*. From there you change the night (#405).
- **A Libre's last glucose reaches LibreView when you change to the next Libre without internet**: what hadn't gone up yet was lost the
  moment the next one began. Now it goes up first, once you're online again.
- **A sensor that was on another phone, or in the Libre app, no longer puts the same hours twice into LibreView** when it comes back: only
  what nobody else can have sent goes up by itself. The rest waits, home says so once, and it goes when you tap *Send earlier glucose*.
  And changing over from the Libre app no longer leaves a quarter of an hour out.
- **With LibreLinkUp or Dexcom Share, Sukrara goes on saying what's wrong.** When the person no longer shares with you, or the service
  is down, it could go back to *Connecting* right after saying so, until the next try, up to an hour later. *No data* could then ring
  though the sensor had ended, where it stays quiet. No alert was ever missed by it.

## 0.28.3 — 2026-12-25

- **Alerts are right when Sukrara starts again after a while**, for example after an update or a restart. If *Mute all*, or a mute of
  low alerts alone, ended meanwhile and you are still low, the low rings: before, it could come back without a sound and ring only at
  its next repeat, or never with repeats off. And an old low no longer stays on the screen when its glucose is over 15 minutes old. A
  low or a high that already rang comes back without a sound, also with repeats off (#406).
- **Android Auto: your glucose comes to the front also when the car connects before the music plays.** Until now the music app's own card
  stayed in front for the whole drive, and Sukrara's was a swipe away (#403).
- **Android Auto: previous and next on Sukrara's card with Spotify**, and with other apps whose own buttons can't be shown there. It had 10 seconds
  back and forward instead, which are gone there (#403).
- **Android Auto: a song whose cover comes a moment later waits for it**, up to 4 seconds. A dark picture went out first, and a car can keep that on
  the screen behind the wheel for the whole song (#403).
- **A widget one row tall always has its graph**: at its smallest, or once something was logged, the graph's place stayed empty.
  In a narrow one the glucose is a little larger, and *No reading since…*, *Warming up* and *Sensor ended* have the whole widget:
  they stood small under a ring, or cut by the graph.
- **Following: the person you follow is no longer said to need an update of Sukrara when they have it.** After Sukrara started, treatments
  from before their update could still arrive and bring the notice back, for a minute or for as long as their phone was silent, also in the
  title of a *No data* alert. Now only what their phone sent last counts (#408).

## 0.28.2 — 2026-12-25

- ***Close* on an alarm's page over the lock screen stops the sound and the vibration.** They went on until then, for 10 seconds with some of
  Android's own tones. It isn't an answer: the alert stays on the lock screen and rings again at its repeat, and your followers are still
  told that nobody answered. Closed before anybody could hear it, it rings again within a minute (#377).
- **An alert is as loud as ever while the phone is still ringing with a call**, and goes down as soon as somebody picks up. It was quiet
  from the first ring on (#377).
- **A Garmin watch buzzes again** each time the phone rings an alert again that it couldn't sound, as in the car with Do Not Disturb on
  and alarms not allowed. It says alerts while your phone is locked, as before (#377).
- **A milder alert right after a louder one can't get lost.** *Falling fast* or *No data* within 10 seconds of a *Very low* or *Low* shared
  its sound even if you had just stopped that, or nobody could hear it, and then stayed silent for up to an hour. It rings by itself now (#377).
- **Medtrum EasyView: another person's pump starts with a clean page.** After you change *The account follows*, the page no
  longer shows when the pump of the one before last sent data as if it were theirs, nor asks you again to pick someone (#300).
- **Following somebody with *Their settings*, their alert has the glucose of now after a restart of Sukrara.** When Android ended Sukrara
  and started it again, their alert kept its old glucose, which looked current, or was missing from the glucose notification, until their
  phone rang again. Now it is there again without a sound, and turns old when no readings come. If its glucose is over 15 minutes old when
  Sukrara starts, it is gone (#399).
- **Pair nearby works without internet for your first follower too**: their phone now shows the code to compare as soon as they ask. Before, while nobody followed you yet, it came over Bluetooth only after you had allowed them, and a *Deny* didn't reach them.
- **With Nightscout as the source, readings and alerts go on while your old history comes back.** Until now no new reading came in
  until the site's whole history was read, from minutes to half an hour, so a low that began meanwhile wasn't heard. Now each new
  reading is asked for on time, however slow the site, and the history comes back in between (#404).
- **Old Nightscout history comes back whole.** It no longer waits up to a day after each few failures on the way, and what a full
  disk refused is asked for again instead of left out (#404).
- **No data no longer rings at night when Sukrara reads nobody.** With night alerts on, it could ring at the start of the night, and again
  every hour, after you had signed out of the source or the person you followed had stopped sharing.
- **An alert that is over no longer rings when *Mute all* ends, if you follow someone with *Their settings*.** When this device had no
  connection or was asleep as their low ended, it could ring hours later with a glucose in range, or stay on screen. It could also ring with
  alerts turned off here. Now it goes with the first glucose back in range. If they are still low when *Mute all* ends, it rings, and
  without a recent glucose it waits for the next one (#395).
- **After *Undo* on a pen's dose, carbs you typed beside it are saved only with *Save***. They were also saved when you just left, and then
  kept low alerts quiet for a while (#234).

## 0.28.1 — 2026-12-25

- **Only your insulin and carbs go to your followers**: when a phone went from someone else's glucose to your own, that person's treatments of the last 30 days could reach your followers as yours, and could go up to LibreView, Nightscout or Tidepool. Now nothing is shared, uploaded or exported until the earlier history is deleted; your glucose and alerts go on meanwhile. If it can't be deleted, because the phone is full, Sukrara keeps trying and says so on the home screen. What you log for someone else is never sent as yours either ([#402](https://github.com/mauriciabad/sukrara/issues/402)).

## 0.28.0 — 2026-12-25

- **See your glucose in the car, with Android Auto**: the number, its arrow and a mini graph, on the cover of the music or podcast that
  plays. The title, play, pause and next stay the music's. Turn it on in Settings › Android Auto, and choose there how it looks. It needs
  notification access, because without it Android doesn't let an app see what plays; for the music, Sukrara reads no notification. If you
  want, Sukrara also has a small card of its own when no music app is open. A screen that the car draws itself, as some have behind the
  wheel, keeps the song's own cover, and on a screen taller than wide Android Auto's card has too little height for your glucose. It doesn't
  replace your alerts. Nobody has tried it in a real car yet, so tell us how it goes (#366).
- **A high that is already falling back into range no longer says *Take insulin*.** Its alert was rightly quiet, but the card, the
  widgets, the lock screen and the watch still asked for insulin, which could lead to a second dose on top of the first. Now they show
  the minutes the fall still needs, on a follower's phone too. This needs a sensor that sends a reading every minute: with one every
  5 minutes a fall isn't clear soon enough, and the alert and the pill stay as they were.
- **Muting the alerts of someone you follow lasts as long as it says.** With this phone's clock set differently from theirs, their alerts
  could ring through it, or stay quiet after it (#385).
- **Following somebody at night, a restart of Sukrara keeps No data as you set it for the night.** Off at night, it could ring
  when Android started Sukrara again; on only at night, it could stay silent (#390).
- **Following somebody, No data always rings when it is due.** With *Their settings* it could stay silent until the next reading:
  when the followed phone's own *No data* came in the very second it was due on yours, and when yours comes on only as their night
  starts or ends (#394).
- **TalkBack says why a greyed picture can't be chosen** on Settings › Lock screen and Insulin pump › Shape: it read only the name (#366).
- **Long-acting insulin has one name**: your treatments, *Edit long-acting insulin*, the message after *Save* and the pen's page said
  *long insulin*.
- **Nightscout: a dose given another day's time on your site stays in Sukrara.** It disappeared at the next reading. One put back
  on its right day there is right in Sukrara too (#356).
- **A dose with a long note from your Nightscout site reaches your followers.** Sukrara keeps the first 100 bytes of the note, as for
  yours; the site's stays whole (#384).
- **Your Nightscout site has a new address: what you corrected or deleted there stays so.** After *Same person* (or *It's mine* on
  Android), a dose Sukrara had sent in the last 24 hours could come back on your Nightscout site as it was before you corrected
  or deleted it (#356). When Sukrara can't be sure that a dose was deleted there, it stays. A wrong clock on your phone or Mac
  loses none of the doses in Sukrara, and brings none back that you deleted there.
- ***Already logged by your pen?* names every dose that yours could be**, one a line, each with its insulin: two injections close
  together, both insulins, and your pump's boluses. It named one, so the other could be logged twice. *Log anyway* asks again when
  another dose was logged meanwhile, and your pen held to the phone while it asks fills in its dose.
- **No data doesn't ring for a moment when Android restarts Sukrara.** Past a sensor's end or while a new one warmed up, *No glucose
  data* could ring and go away again, also at night. Sukrara now gives the source up to 2 minutes to say which sensor is on (#386).
- **An answer Sukrara can't read no longer looks like *no one shares* or *nothing new*.** With LibreLinkUp, Nightscout and
  CareLink, Sukrara now says that there is no answer, keeps the person you picked and tries again by itself (#384).

## 0.27.0 — 2026-12-24

- **Sukrara runs on Android 13 and newer.** Until now it needed Android 16. Before Android 16 the status bar shows your glucose in the
  notification's icon instead of the chip (some phones may show Sukrara's logo there). Health Connect and what uses root need Android 14,
  and Sukrara says so there. On Android 13 the glucose notification can't be swiped away: answer an alert on it with a tap or its buttons
  ([#371](https://github.com/mauriciabad/sukrara/issues/371)).
- **See your Dexcom's glucose from the Dexcom app on any phone, iPhone too**: choose *Dexcom Share* in Settings › Source, on Android
  or on a Mac without Sukrara on the phone. It reads a G6, G7, G7 15 Day or ONE+, yours or someone else's, while the Dexcom app
  keeps the sensor and its alarms. Nobody has tested it with a real Dexcom yet, so tell us how it goes. It brings only glucose, needs
  internet, and stops when Dexcom changes something. Dexcom's terms don't allow other apps to sign in, as
  the form says: it's your account, so you decide (#230).
- **Your insulin pens have their picture**: choose each pen's model and colour in Settings › Insulin pens, and you see it in
  the list, on its page and while it is read, so you can tell the rapid one from the long-acting one. The pen's page is
  now like Sensor's and Insulin pump's, with its last injection on top.
- **Followers hear that the sensor ended**: a phone that shows someone else's glucose, and every Mac, now say *Sensor ended* when the
  readings stop after the sensor's end, with *No data*'s sound, also like an alarm, and however late a phone that was off
  or a Mac that slept learns it. *No data* is quiet by then, so only the card said it. If the readings come back for 15 minutes or
  more, the next stop rings too; after an hour of them a new sensor must be on that nobody logged, and *No data* rings again
  as always. While your night alerts have *No data* off, it shows without sound and rings when the night ends, unless you
  dismissed it or readings came back. Turn it off in Settings › Alerts, under *No data* (#343, #362).
- **A sensor that goes on after its end says so**: while readings still come, the card counts on below zero (*−9m*) with
  *Replace sensor* beside the value, and *Sensor ended* waits until they really stop, also when
  the app, the phone or the Mac has just started. On Android the end countdown goes on
  too: *Sensor past its end since 20:16 · Readings can stop at any moment*; Settings › Sensor says it as well. In Spanish it is *en tiempo extra*.
- **An alarm can't answer itself any more.** When a very low woke the phone and Sukrara came to the front with it, that counted as you
  opening the app, so your followers weren't told that nobody answered. Now only you count: opening Sukrara, touching it, or a button or a
  swipe of the alert (#372).
- **An alarm opens over the lock screen**, as *Like an alarm* says: it woke the phone, but only the lock screen showed. Now
  you see which alert it is, your glucose and its graph, and two big buttons, *Treatment* and *Mute*, without unlocking.
  *Close* goes back to the lock screen; *Open Sukrara* asks for the unlock, and nothing else of the app can be reached
  without it. If Android doesn't let alarms open there, the alert's page in Settings now says so, with *Allow* (#368).
- **The notification keeps your glucose to itself on a locked phone when you turned it off there** (Settings › Status bar,
  *On the lock screen*). The number was still in the status bar's icon over an alarm or a call and on the always-on display, in
  an alarm's notification for the ten seconds it rings, and everywhere if Android shows sensitive notifications. Now the
  notification says only that Sukrara is monitoring, or which alert it is, until you unlock. With *Separate alert notifications*
  the alerts still give the value, unless Android hides sensitive notifications. The status bar text and the lock screen widget
  show it as before (#370).
- **Alerts also ring while Android silences notifications**, as it does while the phone is connected to Android Auto, in a call, or when
  another app asks for quiet, such as a watch's. Sukrara now notices when Android didn't play an alert and rings by itself a few
  seconds later, never louder than your alarm volume; in a call quietly. What you silenced yourself stays silent. In the car the sound
  comes from the phone's own speaker, not the car's. With Do Not Disturb on, it has to allow alarms for that: where it lets only
  reminders through, an alert can only vibrate in the car, up to three times a minute apart and then at its next repeat. Cars and
  phones differ, so try it in yours, parked: Settings › Alerts › an alert › *Send a test alert* (#372).
- **With Android's *Vibrate only when unlocked* on, alerts ring too.** While you use the phone an alert buzzes, and about 3 seconds
  later it rings aloud. For an alert that should only buzz, choose *No sound* in its settings (#372).
- **Followers hear of an alert first**, before your phone shows it, also when Android hangs; and your phone rings then too (#367).
- **The back gesture moves every page**: *Choose pump*, *Choose source*, *Whose glucose* and the other steps Settings
  opens now follow your finger and show the page under them, as the other pages did. The arrow at the top and the
  gesture always do the same: on Source or Sensor opened twice, the arrow closed the wrong one and nothing seemed to
  happen. A page opened from a notification or a link now goes back through the pages it belongs to.
- **Settings › Status bar shows the chip as Android draws it**: its arrow always first, also for *Active insulin and
  glucose*, and an old reading's time instead of its number.
- **A low rings at once also after your phone's clock is set back.** When the clock went back (you changed it, or a wrong
  network time was put right), new readings from a sensor or app on this phone didn't reach the alerts, the card, the
  widgets or your followers until the clock had caught up: an hour, if it went back an hour. Only *No data* rang. Now the
  next reading counts right away. The readings from before stay saved, out of the graph while their times come round again.
  Changing time zone or the clocks changing in spring and autumn were never affected (#355).
- **A sensor countdown no longer runs below zero**: the end's and the warm-up's drop their timer in the last minute, so they
  can't show *−00:02* while the next text is on its way.
- **When the clock changes, the insulin and carbs you logged still count from when you took them.** After it was set back, a
  high could ring as if you had taken no insulin, and an hour later a low could stay quiet for carbs you had eaten long before.
  After it jumped ahead, Sukrara could say *Take insulin* right after a dose. When nobody knows how old an entry is, insulin counts
  as just taken and quiets every high alert, extremely high too, for the time you set (60 minutes unless you changed it), and carbs
  quiet nothing. A pump's or Nightscout's dose that arrives while the clock is ahead still looks old until the clock is right. Your
  log keeps its times (#359).
- **The example in Settings mutes as long as you set**: the example graph's rapid insulin always drew a 2 h mute. Now
  insulin and carbs draw your own times, and none where you turned it off.
- **Followers on Android see set changes.** They never arrived, so a follower didn't know when the set was changed; on the Mac
  they did. Those of the last 30 days come in once both phones have opened Sukrara again (#324).
- **A follower's full phone no longer keeps an old dose.** A treatment you corrected or deleted while an Android follower's
  phone had no room stayed as it was there until you changed it again. Now it comes in once there is room (#324).
- **Health Connect gets every corrected reading.** A second correction of the same reading was ignored, and one that failed
  wasn't tried again, so the first value could stay there (#324).
- **Health Connect gets readings it refused for more than a day.** New readings it couldn't take for longer were never written (#324).
- **Import history no longer quiets No data.** Importing readings of the last hours while your sensor's had stopped could end
  *No data* or delay it once. It now goes by your sensor's own readings alone, on your phone and your followers'. They see what
  you imported once your sensor's next reading comes, or after 5 hours. The days Sukrara brings back from CareLink by itself
  count as an import too (#324).
- **Two sensors in Juggluco no longer mix in one line.** With the next sensor already on, Juggluco reads both, and Sukrara took the values of either: the line and the arrow jumped, and alerts acted on the mix. Now Sukrara stays with the sensor it reads while that one gives readings, and changes to the other 14 minutes after it stops. Settings › Sensor (Android) and Settings › Source (Mac) say which one it uses, with *Use the other now* ([#374](https://github.com/mauriciabad/sukrara/issues/374)).
- **After you change to another source, Sukrara no longer says that the old source's last reading came from the new one**, on home and
  in Settings › Source. Until the new one brings its first reading, it says that none has come.
- **Sukrara always asks before it replaces a source that works.** In the first minutes after a change of source, before a reading of
  its own, a tap on another one could replace it at once, and nothing was read until you signed in.
- **Signed out of LibreLinkUp, Nightscout or CareLink, home asks you to sign in again** instead of pairing a sensor, and Settings ›
  Source no longer looks as if glucose arrived.
- **Settings › Source says why an online source stopped**, such as no internet, not only when its last glucose came.
- When you tap *Sign in*, the keyboard goes, so you see the answer.
- **After your phone's clock is changed, a Libre 3 that reconnects no longer fills the gap with values an hour off.** What the
  sensor kept while it was out of reach was timed by the clock from when you scanned it. With that clock set back an hour, the
  last minutes showed your glucose from an hour before, and an old low could ring. Those values now land where they belong,
  and the sensor's end moves with the clock too (#358).
- **MiniMed: No data never goes quiet because of a sensor's end nobody gave.** 15 days after a warm-up message Sukrara took the sensor
  as ended, and *No data* stayed silent until the next one. Its reminders of that end are gone too (#344).
- **MiniMed: No data stays quiet while a new sensor warms up**, for up to 2 h 15 min while MiniMed Mobile shows its warm-up message.
  It used to ring after 15 minutes, or sooner. A sensor that never starts still rings (#344).
- **A new language reaches every notification at once**: the sensor's live update, reminders and the other notices on screen
  stayed in the old one until their text changed.
- **A new sensor put on while the last one still sends warms up as any other**: the last one's readings no longer count as
  the new one's, so the card says *Warming up*, and *No data* stays quiet until the warm-up is over.
- **Your Nightscout site moved: the pump's earlier days stay.** After *It's mine* or *Same person* the pump's active insulin,
  automatic doses and modes from before the move were missing from the graph. If the phone is full or the app closes on the way, they follow later. The glucose and treatments were always there (#324).
- **A change of Nightscout site cut short goes on with the site before.** If Sukrara was closed at the wrong moment, it read the
  old address with the new token, and readings stopped until you connected again (#323).
- **One notification while a new sensor warms up**: the countdown is now the glucose notification itself, with its bar and
  timer, instead of a second one that said the same. The LibreView maintenance notice also leaves once the glucose
  notification says it.
- A sensor countdown goes away when you forget the sensor or choose another glucose source.
- **MiniMed**: a sensor warming up shows *Warming up* until its first reading. Some places gave a wrong time, and a sensor's
  end that nobody had said followed from it.
- **Pairing the next sensor asks first when yours still gives readings.** Pairing it ended the working one at once, and an hour without glucose or low alerts followed, unannounced. Now a page says so, and when your sensor ends, with *Wait* and *Pair now* ([#375](https://github.com/mauriciabad/sukrara/issues/375)).
- **Insulin pens are read at once with Sukrara open**: every page now reads the pen as Add treatment did, instead of
  waiting for a check of Android's that these pens fail. With another app open, a pen that moved too soon gets a second try
  of a few seconds. While you read pens, the phone can't pay with Sukrara on the screen: leave Sukrara to pay. If you
  don't read pens, nothing changes.
- **With a pump, the pill under the glucose does what it says**: tapping *Replace sensor* or *Enter BG* during a high no
  longer opens *Add treatment*, and TalkBack no longer reads *Take insulin* there. When a pause ran past its end, the high
  alert's notification says *insulin stopped*, as the card does, instead of asking for insulin; so does the watch.
- **Someone else's pump leaves nothing behind.** When you said that a pump is someone else's, or changed whose glucose shows,
  something the pump said in that very moment could still be stored with the history (#300).
- **The glucose notification says what to do past a sensor's end**: beside two rings its button read only *Sensor*; now it
  reads *Replace*.
- **An alert can't get lost when the phone is slow**: right after a restart, or when the phone wakes up for an alert, Sukrara has a few
  seconds to check. If they ran out just before the sound, the alert counted as given: a low was silent for 5 minutes,
  *No data* for an hour. Now it always sounds (#361).
- **A phone that restarts in the night and stays locked no longer keeps quiet about a sensor's end**: where Sukrara can't read before
  the first unlock, it rings once as *No data · unlock your phone* also when the sensor's end has passed. If *No data* is off for the
  night and *Sensor ended* already showed without sound, that waits for the morning (#362).
- **The glucose notification no longer says *Sensor ended* when nobody knows it**: while your phone can't reach the source of someone
  else's glucose and their sensor's end has passed, it says that there are no readings (#369).
- **Accu-Chek SmartGuide and Aidex X readings keep coming after your phone's clock is changed.** When the clock was set back
  (by you, or a wrong time put right), Sukrara dropped every new reading of these sensors: a SmartGuide's until it
  connected again, an Aidex X's until the clock had caught up. Only *No data* rang. Set forward, they looked old and didn't
  reach the alerts. Now the next reading counts right away, at the right time, and the sensor's end moves with the clock.
  Changing time zone was never affected (#357).
- **A settings file says what it brought and what it couldn't**: importing one from an older version left out the options
  that have changed since without a word. Now it says how many. With alerts in it, it says how many settings came in after
  you have checked their levels, and no longer that nothing is saved yet. And the answer to
  *Sound while the phone is unlocked* and a hidden warning about quiet alerts no longer travel to another phone, which has
  to be checked itself.
- **Settings › Sharing says what sharing is to who never shared**, on *How you appear* and *Backup* too, instead of telling
  everybody to restore their followers.
- **The map on Source keeps moving**: the dots that show how the glucose reaches Sukrara now set off again every few
  seconds, with a rest in between, instead of only once when the page opens. Each
  goes the whole way through every device, slowest over the internet and fastest inside your phone. With animations off they stay still.
- **An alert shows Sukrara's drop in the status bar**, as the other notices do, instead of a plain disc. So do a pen read and a treatment
  kept for later.
- **A changed or deleted treatment that can't be saved says so.** On a full phone or Mac, Sukrara said it was changed when
  it wasn't. Now it says *Treatment not saved. Try again.* and keeps what you typed; a delete and an *Undo* do the same (#324).
- **No *Take insulin* when Sukrara can't tell whether your pump corrects by itself**: with a pump that never says it, like
  the Medtrum Nano through EasyView, a high now shows no pill asking for insulin, since a dose on top of the pump's own
  would be a double one. The high alert rings as always, and *Take insulin* still shows while the pump says it is in manual,
  limited or off, or insulin is paused.
- **Sukrara notices when you unlock the phone.** Android never told it, so an alert on your Garmin watch stayed there after you had
  unlocked the phone and seen it, a morning reminder of the sensor's end waited for its time instead of your first unlock, and adding a
  treatment over the lock screen could still close by itself after a fingerprint. When you turn an alert
  off from its own notification, *Alert reliability* now shows it at once.
- **Vertical lines says why they can be further apart**: with *Every hour* chosen, a graph without room for a line every
  hour draws fewer, and the setting now says so.

## 0.26.1 — 2026-12-23

- **The *No data* alert rings again after you change whose glucose Sukrara reads.** If no new reading came after the
  change, it could stay silent for good, and nothing said so. For example: you set up your child's LibreLinkUp while their
  phone was off, no reading came, and nothing warned you. It could also happen after changing to another person's site or
  account, after signing out and in again, and with *Keep following*. Now it counts from the moment Sukrara starts to read
  them. A phone left like that gets its alert back by updating (#354).
- **After you change to another source, *No data* counts from when the new one starts**, not from the last reading of the
  one before, so it no longer comes too early (#354).

## 0.26.0 — 2026-12-17

- **Update every phone and Mac that shares glucose, today if you can.** They exchange more now, and an older version can't
  read it. Until both sides are updated, a follower gets no low or high alert, only its own *No data*. The alerts of the
  phone with the sensor go on as always (#315).
- **With an insulin pump, answer what home asks after the update.** First, which pump you use, with the one you had already
  there: until then Sukrara doesn't read an Omnipod 5. Then, where your alarms ring: if you had chosen your pump, Sukrara
  rings every alert again until you answer. That answer now belongs to one pump and counts only while its data arrives, so
  changing pump can't leave you without alerts (#315).
- **Settings, redesigned.** Each page shows what it changes, with an example or your own data. What you can't use stays in
  sight, greyed, and says what it needs (#315).
- **Your pump, your infusion set and your sensor have their own pages**, with their drawing, their name, the time they have
  left and what to do next. Pick your infusion sets from a list with pictures, say how many days each lasts you, and get a
  reminder every day until you change it. Add your sets after updating (#315).
- **Source shows your sensor and your pump as one thing**: a small map of how they reach your phone, and how old the data is.
  When Sukrara can't tell whose pump it is, it asks, and shows nothing of it until you answer (#315, #328).
- **Choose what shows beside your glucose and how many**: active insulin, time in range, GMI, average, variability, your
  pump's status and your last treatment. The metrics you had chosen start again from the recommended ones (#315).
- **Choose what shows on the graph**: active insulin, your pump's statuses, each with its own look, and the time left of your
  sensor, set, reservoir and battery (#315).
- **Trend arrow**: the same as on your pump or your sensor's app, or your own choice. If no arrow arrives, Sukrara works it
  out itself (#315).
- **Status bar in one page**, as it will look. The glucose always stays in the chip, also with large text, and nothing beside
  it moves with a new reading. Active insulin in the chip has to be chosen again (#315).
- **Log a set change from the widget or the notification**, beside your treatments, for any day and time. The time is chosen
  in the same panel, and a change can be corrected (#315).
- **Help and feedback**: report a problem or suggest an idea by email or another app. You see everything before it goes, and it
  never holds a glucose value, an amount of insulin, a name or a serial number. If Sukrara can't open, a page helps you
  meanwhile and Sukrara keeps trying by itself (#312).
- **Guides**: *Graph and metrics* explains everything beside your glucose and on the graph, one by one (#303).
- **One person's pump never shows beside another's glucose**, also when you change the person you follow before any reading
  arrived (#328).
- **Root has a page of its own** (Settings › Advanced › Root): what root is, whether your phone has it, what uses it, and one
  switch over all of it. Without root, what needs it is greyed, and a tap takes you there (#315).
- **See every reward before you earn it**: *Time in range ring* and the guide show a ring at 70, 90, 95 and 100 % (#315).
- **See each lock screen look before you pick it**, as pictures of the widget. The sensor's countdown ring now starts when you
  chose in *Countdown starts*, not always 8 h before the end. With root, Sukrara asks once to restart System UI after this
  update (#315).
- **Icons you know**: Garmin, Tandem Source, GitHub, LibreView and your pump's app show their own, and each thing in Settings
  keeps one icon everywhere (#315).
- **Plainer words in Alerts**: *Where alerts ring*, *Alert level*, *Automatic mute* and *Repeat every*. Nothing about your alerts
  changes, and the search in Settings finds the old names (#315).
- **The diagnostic log holds nothing private** (#330). It could keep a pen's serial number, some sensor values and a private
  site's address, only on your phone. Now none of them go in, and the old log is deleted.

## 0.25.0 — 2026-12-16

- **Update now if you have 0.24.0, above all with an insulin pump.** 0.24.0 could crash at every start, and while it
  does no alert rings. One saved pump entry with a wrong date (a pump or a service whose clock was off) was enough, and
  restarting didn't help. Sukrara now leaves such an entry out.
- **Your alerts ring with the phone's storage full or damaged**: Sukrara crashed at every start then too. Now it goes on
  with your live glucose, says *Your phone's storage is full* on home with a way to free space, and saves what waited
  once there's room. After damage, what can still be read comes back by itself.
- **Alerts on time while the phone sleeps**: with LibreLinkUp or Nightscout as the source, a sleeping phone could get
  new glucose 10 minutes to hours late, and a low rang that late. Sukrara now asks every 5 minutes, and every 2 near a
  low. A sensor's dropped Bluetooth connection comes back within seconds, and a follower's lost connection within
  minutes instead of hours.
- **MiniMed through CareLink: below 40 and above 400 mg/dL are read.** Sukrara took them for no reading, so with CareLink
  alone a very low alert stopped after 15 minutes. The card now shows *LO* or *HI*, and the alerts ring and repeat as
  with any sensor.
- **MiniMed: readings and boluses at their right time, each one once.** With the pump's clock a few minutes ahead of the
  phone's, nothing came from CareLink; with it behind, everything came late, and a reading could show twice. And when the
  pump reconnects and a low follows an old value, the alert rings at once.
- **MiniMed: active insulin and the pump's state on time.** They could be 20 minutes old while the glucose was 2 minutes
  old. Sukrara now asks CareLink every 5 minutes with the phone asleep too, and active insulin comes from MiniMed Mobile
  without internet.
- **One person's data no longer shows as another's.** A Medtrum pump could show its active insulin beside someone else's
  glucose: a pump now shows only beside its own person's, and Medtrum's isn't shown for now, because an EasyView account
  can't say whose it is. After you change whose glucose you see, or the Nightscout site, Sukrara asks whose the account or
  site is before it reads it, and the earlier person's data is deleted.
- **Import history no longer doubles a bolus or a meal, or drops one.** Importing from CareLink, LibreView or
  Nightscout could store them twice, minutes or hours apart. **If your history has doubles, open Import history and
  download from CareLink once more**: it corrects them and says how many.
- **An old treatment keeps its day when you change its time.** It moved to today or yesterday before: check the day of
  older treatments whose time you changed. A treatment the phone couldn't save is offered again instead of disappearing.
- **A Nightscout site's sensor error no longer rings as a very low**, and LibreLinkUp's low and high marks are read as *LO*
  and *HI*.
- **Sukrara says when it isn't monitoring**: what your readings, alerts and followers need starts again by itself after a
  failure, and *Alerts may not ring* says so if it keeps failing. Opening Sukrara starts a stopped monitoring at once.
- **New: Omnipod 5 on the same phone.** Turn it on in Settings › Insulin pump › *Omnipod 5*: its mode, active insulin and
  alarms come from the Omnipod 5 app's notifications, without internet. Nobody has tried it with a real Omnipod 5 yet:
  the Omnipod 5 app is the one to trust.
- **New: Import history brings your MiniMed's own history from CareLink**: set and reservoir changes, suspensions, alarms
  and automatic doses. CareLink keeps no past active insulin, so that only comes live.
- **New: when the sensor ends, a button opens the app that starts the next one**: MiniMed Mobile, the Libre app or Juggluco.
- **Easier to read**: active insulin and its rate ("0.57/h") fill their shape, the *Number of arrows* style has bigger
  arrows, and the active-insulin graph shows its first number after a gap.
- **Widgets**: they have names that say what they show (*Glucose and graph*, *Glucose only*, *Graph only*), and the widget list
  shows how each one looks. No more white circle over one after an update, and a tap on a blank one opens Sukrara.
- **The Live Update keeps its look**: it could turn into a plain notification until the next reading.
- **Your history is there right after a restart**: home could show only the last hours for up to an hour.
- **Buttons and boxes do what they say**: *Open Health Connect* no longer crashes Sukrara on Android 17, and a tap in *Sets I
  use* changes the set you touch.
- **Garmin**: your watch no longer shows as *No watch* while Garmin Connect is slow, and the page says when Garmin Connect
  can't use Bluetooth.
- **Password managers** fill in more sign-ins: your followers' recovery code, LibreView, LibreLinkUp, and CareLink once
  Chrome allows it (Sukrara shows you where).

## 0.24.0 — 2026-12-14

- **AAPS on the same phone**: turn on AAPS's *External Companion Apps* plugin and your pump comes to the card straight from AAPS, with no internet and no Nightscout delay: active insulin (below zero too), what goes in now, insulin left, the pump's and phone's batteries, and a bolus filling the shape's ring as it goes in ("40%"). With your Nightscout site as the source too, AAPS's own data comes first and the site still adds your temporary targets, profile switches, the loop's SMBs and set changes, never counting anything twice; when AAPS goes quiet the site takes over. Settings › Insulin pump says how to turn it on.
- **Card guide**: every mark on the card and the graph, each drawn by Sukrara from a made-up example with one sentence: the value and its arrow, old readings, the rings, rewards, your last treatment, the graph's dots, bands, the % column, treatments and the sensor's days; with a pump, the active-insulin shape, the pump's states and its marks on the graph. On Android in Settings › Card guide, and home offers it a day after you install; on the Mac in Help › Card Guide and Settings, with the same offer in the menu bar panel. Also on the website: sukrara.mauri.app/guide/.
- **Everything Juggluco holds comes back by itself**: with Juggluco as the source (on the phone, or on your network for
  the Mac), Sukrara brings back Juggluco's whole history once, every sensor it kept, with no new setup. Settings ›
  Source shows how far back it got, with *Stop* and *Bring back your history*; if Sukrara closes half-way it goes on
  later. After Juggluco was away for hours or days, the readings it kept meanwhile come back too, up to 16 days (#299).
- **MiniMed pump alerts from MiniMed Mobile**: with MiniMed Mobile + CareLink, the pump's alerts on your phone (a blocked flow, low or empty reservoir, the battery, SmartGuard exit, *Enter BG*, a lost sensor signal) now reach your card and your followers, read in MiniMed Mobile's own words in any language it speaks. An alert Sukrara doesn't know stays a generic pump alarm, and its words go to the diagnostic log (digits hidden) so it can be recognised next time.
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
- **Import history from Tandem Source**: a t:slim X2 or Mobi pump's history comes back after you sign in on Tandem's own page: the pump's sensor readings, your boluses and carbs, basal, Control-IQ's automatic boluses (never counted as yours), Sleep and Exercise, set changes and alarms. History only, never live: the pump uploads a few times a day. Tandem's terms of use don't allow other apps to read Tandem Source, so Tandem could block your account; the note before sign-in says so.
- **Import history from Tidepool brings back the pump's data**: basal and suspends, automatic doses, extended boluses, set and reservoir changes, alarms and a loop's active insulin fill the chart's floor line, area and marks before your pump's live data, never counted twice.
- **The trend follows your pump**: with a MiniMed pump (MiniMed Mobile's notification or CareLink, or following someone who uses one), every arrow, spoken trend and the Falling fast / Rising fast alerts now show the pump's own arrows, as stacked arrows like on the pump, so Sukrara never says something else than your pump. When the pump sends no arrow, Sukrara's own trend fills in. *Trend arrow › From the pump* and *Arrow style › As on the pump* are the new defaults with a pump; Sukrara's trend and arrow styles stay one tap away. Nothing changes without a pump.
- **Automatic insulin never quiets high alerts**: with a Nightscout source, Loop's automatic boluses and Control-IQ's automatic boluses (uploaded by tconnectsync) arrived as boluses you gave, and each one quieted high alerts for an hour, so a loop could hold them all day. They're no longer treatments, and neither is a CareLink dose of a kind Sukrara doesn't know; boluses you give still quiet highs as before.
- **CareLink history and the pump's clock**: when the readings couldn't line the pump's clock up, history brought back from CareLink was placed on the phone's time zone; with the pump's clock an hour off it (travel, summer time not changed on the pump) each bolus and meal showed twice, an hour apart. It now takes the pump's clock as CareLink's live data last saw it.
- **Faded parts of the card read as one even shade**: a dimmed ring's laurel and flowers, a dimmed GMI / average / CV ring, the alert mute lines, the chart's line between its dots and the Mac's menu bar sparkline no longer show darker spots where their pieces overlap, and the card's icons (no readings, sensor ended, the "Now" arrow, the mute bells) sit centred by what they show.
- **The Pump page names where a Nightscout pump comes from** as *From Nightscout*, not the site's internal id or the pump's model.
- **Importing from Tidepool leaves out automatic boluses**: a loop's or Control-IQ's automatic boluses no longer come in as boluses you gave (they filled the chart and could quiet high alerts).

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
