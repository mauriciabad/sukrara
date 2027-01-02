# Sukrara manual QA

What automated checks can't see: how each surface looks and behaves. `tools/check/run.sh` prints the sections a change
touches (map: `tools/check/qa.json`); go through them before saying a change works, and attach the before/after
pictures to the report. Cheapest way first in every section.

**Data rules for every picture:** synthetic or emulator data only. Never commit the user's real glucose, crop phone
screenshots so no other apps' notifications show, and keep phone checks read-only (NEXT.md §5).

Automated already (don't repeat by hand): `tools/check/run.sh` (repo rules, `--layout` for the cross-surface card
tests), Android unit tests (`cd apps/android && ./gradlew check`: alert scenarios, graph fixtures, strings parity,
screenshot goldens: fingerprints in each module's `goldens/`, re-recorded by `gh workflow run goldens.yml --ref <branch>`, docs/DEVELOPMENT.md "Screenshot goldens"), Mac tests (`cd apps/macos && swift test`). CI runs all of them (`.github/workflows/checks.yml`).

- **Emulator**: `medium_phone` (wearer, debug build = synthetic glucose) and `small_phone` (follower); at most two at
  once. DebugReceiver: `adb shell am broadcast -n app.mauri.sukrara/.debug.DebugReceiver -a
  app.mauri.sukrara.debug.<NAME> …`, written below as `<NAME> …`. The only commands: `SYNTHETIC --ez on true|false
  [--ez frozen true] [--ei cycle M] [--ei endsInMin N] [--ei warmupMin W] [--ei lateMin L] [--ei every 5] [--ei hours 40] [--ei history
  90] [--ei level 280]` (the synthetic sensor: a 3-hour curve from 45 to 215 mg/dL; `cycle 135` = its lowest point now, `cycle 45` its
  highest, `cycle 0` 130 and rising; a sensor that ends in N min; a new one warming up for W min, its first reading L min later; a reading every 5 min
  like MiniMed's, 40 h of backfill instead of three days: a new source's first days; 90 days of the curve stored
  straight into the history before the backfill, in seconds: the 90-day report; `level`: a flat value instead of the
  curve, a high that stays for Q34's unexplained-high checklist), `ALERTS [--es kinds low,falling_fast] [--el gapMs 0] [--el slowMs
  3400] [--ez reminder true]` (made-up alerts through the real notifier, outside the alert rules; `slowMs`: Android takes that
  long to show each), `PEN_READ …`, `PEN_TAGS --ez blocked
  true|false` and `PEN_JUGGLUCO --ez installed true|false` (docs/FEATURES.md "Sensor reminders and countdowns",
  "Insulin pens"), `FAULT --es at start|later|native|none [--ei times 1]` (Q36), `RELAYS --es urls ws://10.0.2.2:7447|public|off` (where the debug build's relays go; nothing chosen
  = no relay: Q22), `UPDATES --es server http://10.0.2.2:8765/|off [--es cert <sha256>]` (the updater reads a local
  test release and trusts the debug key: Q25), `GARMIN_SIM --ez on true|false` (Sukrara Aura's push goes to the
  Connect IQ simulator instead of Garmin Connect: Q27), `GARMIN_FAKE --es apps aura,app,field|none|off` (a
  made-up Garmin Connect with one connected watch that has those Sukrara apps: home's Garmin tip, setup's Garmin step,
  the store links, #199), `LIBRELINKUP --es server http://127.0.0.1:8766|off` (LibreLinkUp,
  the LibreView sign-in and the LibreView upload go to the local fake `tools/librelinkup-probe/fake.py`: Q30), `MINIMED --es package app.mauri.sukrara.fake.minimed|off` (the MiniMed source also reads `tools/minimed-fake`'s notification: Q33), `CARELINK --es server http://127.0.0.1:8767|off [--ez webview true]` (the CareLink channel goes to `tools/carelink-probe/fake.py` through `adb reverse tcp:8767 tcp:8767`; `webview` = the sign-in's WebView fallback: Q33), `MEDTRUM --es server http://127.0.0.1:8768|off` (the Medtrum EasyView pump source goes to a local fake EasyView through `adb reverse`: Q34), `DEXCOMSHARE --es server http://127.0.0.1:8772|off` (Dexcom Share's sign-in and readings go to `tools/dexcom-share-fake/fake.py` through `adb reverse tcp:8772 tcp:8772`: Q38), `TANDEM --es server http://127.0.0.1:8771|off` (Import history's Tandem Source sign-in page and download go to `tools/tandem-probe/fake.py` through `adb reverse tcp:8771 tcp:8771`: Q23), `LIBREVIEW_WEB --es page http://127.0.0.1:8766/web/|off` (Import history's LibreView page opens the synthetic download step of `tools/librelinkup-probe/fake.py` instead of www.libreview.com: Q23), `CARELINK_REPORT --es from 2026-12-10 --es to 2026-12-12` (docs/52 X1: the report API with the MiniMed source's own CareLink session, logs statuses and sizes only under `Sukrara.CareLinkProbe`; run once on the phone the experiment is agreed for), `HISTORY_BENCH --ei treatmentsPerDay 10 --ei days 1095` (after `SYNTHETIC --ei history 1095`: times every read of three years of history under `SukraraBench`; emulator only), `PUMP --es state bolus,set-late [--es kind loop] [--ez on false] [--ez dump true]` (the synthetic pump feeds the pump hub, every state of `contracts/pump/synthetic.json`; the hub's state in logcat `SukraraDebug`; stored in `pump.db`, so `--ez dump true` after a restart shows the same day; every card surface draws it), `AAPS …` (AAPS's broadcast: its own extras, typed as AAPS puts them, docs/53 §3.2, to the receiver's read without the AAPS-installed check: Q34), `OMNIPOD …` (Omnipod 5-like posts from the debug build's own stand-in channel, its own words under Omnipod 5's resource names, read by the Omnipod 5 reader; `--ez reader true|false` turns the reader on or off: Q34), `CAR …` (what a release build takes as unknown about Android Auto and the car, for the bench: docs/58 "Before it ships"). No other commands or extras (`tools/check` rule `debug-docs`). Treatments are added in the app; a
  stage, sensor family or pen model is reached through the app's own flows.
  **These fake commands exist only in the emulator's debug build**: the release app never shows a glucose value, an
  alert, a treatment or a sensor state that isn't real (a release build has no DebugReceiver).
- **Phone** (`62240DLCH0005W`): only after `tools/install.sh phone`; read-only adb, `adb exec-out screencap -p`
  while unlocked. No fake commands (a release build has none); root/LSPosed checks that need a value use the real one.

## Q1 App home and screens

- [ ] Emulator, light and dark: home shows value + arrow + card + graph; scroll; open every screen touched.
- [ ] Spanish: switch the per-app language (Settings → Apps → Sukrara → Language) and repeat for the changed screens;
      no clipped or English-only text outside the settings pages.
- [ ] Rotation / small window (`small_phone`) keeps the layout usable.
- [ ] Read glucose aloud (#159; emulator with synthetic glucose, sound on): long-press the Sukrara icon → *Read glucose
      aloud* says the value, trend, range and age (Spanish per-app language: in Spanish) and nothing opens; again while
      it speaks stops it; drag it to the home screen and tap it there; with TalkBack, the icon's *Actions* menu offers
      it. Without a voice for the language (emulator without the Spanish voice): the toast says where to add one.
- [ ] Screen transitions (a change to `ScreenHost` / `ScreenMotion.kt` / `screenMotion`, a page's scaffold or a
      vendored SPA widget; FEATURES.md "Screen motion"): set Animator duration scale to 5×, `screenrecord` home ↔
      settings, a settings page push / pop, Settings › Source › *Choose pump* › a pump and back (each list a page), setup opening over home (fade through, no slide), and a predictive back
      swipe held, cancelled and released (the page shrinks to 90 % with rounded corners over the scrimmed page under
      it, follows the finger up / down, springs back; released, it leaves to the end), and step the frames: no page
      drawn from scratch at the start or end of a move (empty chart, rows in another layout for one frame). Then
      *Remove animations* on: every screen change is instant and the back gesture shows no preview. Compare with the
      PoC (`poc/spikes/showcase-android`) on the same emulator when in doubt. `ScreenHostTest` / `ScreenMovesTest`
      (`:core:designsystem`) and `ScreenMotionTest` (`:app`) check the same in JVM tests.

## Q2 Graph and value card

- [ ] JVM gallery before/after: marks, mute lines, badge, slots, bands; light and dark; small and large sizes.
- [ ] Mac `sukrara-snap card <dir>` before/after shows the same decisions (same labels, same badge text, same slot order).
- [ ] A new source's first days (emulator `SYNTHETIC --ez on true --ei every 5 --ei hours 40`, then reopen the app;
      Mac `*-newsource-*`): the default 7- and 30-day metrics are missing and the third one's 1-day ring is the
      only one, in the main ring's place, at full strength (never dimmed); with 43 h the 7-day ring comes and the 1-day
      one beside it is dimmed.
- [ ] Units mg/dL and mmol/L both read right (setting in the app).
- [ ] Scrolling (app panel, Mac dropdown): `screenrecord` a slow drag, a fling, a fling against now (stretch) and a tap
      on *Now*; step the frames: the % column, distribution, y range (eased, no jump), hour labels and treatment marks
      follow the window; the plot doesn't jump when a treatment scrolls in or out; the pill fades in and out. Mac: the
      same with two-finger swipes (momentum after lifting) and a mouse wheel; `sukrara-snap shell <dir>` writes `panel-chart-scrolled-*.png`.
- [ ] Zoom (app panel pinch, Mac pinch / ⌘-scroll): the moment under the fingers / cursor stays put; 2 h to the whole
      history; the line steps and labels change (hours → dates); the line turns into columns far out without a jump;
      *Now* returns to now and the place's time shown. JVM gallery `zoom`; Mac by hand (`ChartScrollTests` cover the rules).
- [ ] Sensor life (JVM gallery `sensorLife`, Mac `sukrara-snap card` → `*-ended-*`, `*-warmup-*`; emulator: `SYNTHETIC --ei
  endsInMin <min>`, `--ei warmupMin <min>`): badge `13d` / `20h` (no ring with an 8 h window) / `5h` with the countdown ring over the main ring,
  legible over every band colour, light and dark; warm-up `42m` + filling ring; ended `Sensor ended` + `Replace sensor` pill on every widget size (3×1 and 2×1 too, also while the last value is fresh; pill/tap opens the Sensor screen on the wearer's phone), checkered flag in the status bar (notification icon, root slots, hook) and the Mac menubar + no-data alert
  quiet. Follower and Mac show the same from the live events. Evidence 2026-10-18:
  `poc/spikes/showcase-android/evidence/sensor-life-emulator-{13d,20h,5h}.png` (emulator app panel),
  `sensor-life-gallery-*.png`, `poc/spikes/widgets-macos/evidence/mac-sensor-*.png`.

## Q3 Android widgets

- [ ] Emulator: add value, graph and combined widgets (2x1, 4x2, larger); light and dark wallpapers.
- [ ] The combined widget one row tall, at its narrowest and as wide as the screen: value and graph side by side, also with a treatment
  logged just now; with no readings for 20 min and with an ended sensor the narrow one shows only those words, no ring.
- [ ] They update on a new reading (synthetic source) within a minute and after `adb shell am force-stop` + reopen.
- [ ] Release build (R8) once per round: widgets still render (proguard rules).
- [ ] Share-with-your-clinic banner (emulator, wearer, nothing uploading): home and Settings show *Share your data with
  your clinic* with *LibreView* and *Tidepool* pills (real icons); each opens its page; setting either up hides it on
  both; close hides it for good. Spanish wording fits.
- [ ] Add-the-widget banner (emulator, Pixel Launcher): with no graph widget, home shows the card under the glucose
  panel; *Add widget* opens the launcher's dialog with the preview; *Add to home screen* places it and the card is gone
  on return; remove the widget → the card is back; close → gone after a force-stop too (Settings › *Show closed tips*
  brings it back). Spanish wording fits.
- [ ] In a car (Android 17; once Android Auto shows widgets): the steps in docs/12 "In a car" › *Only a device can say*.

- [ ] *Use root* (Settings › Advanced › Root; also from a search for *root*): after an update it is on on a phone that had the
      text or the module, off on one without root. Off with the text on and the widget showing: the text leaves the status
      bar, the glucose notification comes back, the widget leaves the lock screen; on: both are back as they were. Without
      root: Lock screen's switch, looks and *Hide the glucose notification*, and Status bar's text, placement and colour are
      greyed, and a tap on each opens Root; an alert still rings.

## Q4 Lock screen widget

The widget around the fingerprint icon needs a phone with root, LSPosed and the Sukrara module for System UI (System UI
restarted after the install): the emulators have no LSPosed. Synthetic data or cropped captures only.

- [ ] Settings › Lock screen: *Lock screen widget* on (the default), *Frosted glass*, *Automatic*; lock the phone with
      the screen on: the value and its arrow left of the fingerprint icon, the slots right of it, the chart below; the
      fingerprint icon, the shortcuts, the indication text and the notifications draw over it; the rings are round
      (nothing stretched).
- [ ] A finger on the sensor unlocks and never opens the dialog (also resting on it, and beside it); swipe up to unlock,
      pull down the shade, long press to customise and the shortcuts work over it.
- [ ] Pull the shade down, open the bouncer, unlock: it fades with them and is back on the lock screen; screen off
      (always-on display): not shown; screen on: shown with the newest reading.
- [ ] Tap the value: *Add treatment* over the lock screen, still locked (the countdown on *Cancel*); *Cancel* is back on
      the lock screen. Without a value (no reading for 20 min, or none yet): the tap asks to unlock, then opens the app.
- [ ] Screen on and locked: a new reading shows within a minute; at 5 min struck, at 20 min *No reading since …*.
- [ ] Many notifications: the shelf (the pill with the overflow icons) stays above the fingerprint icon, never over the
      value.
- [ ] Each *Background* (none, shadow, dim, card, frosted glass) on a busy wallpaper and each *Appearance*: the lock
      screen looks as its picture on the page; switch the
      system's dark theme while locked: the tint and the picture follow at once.
- [ ] Turn the widget off: gone from the lock screen at once; on again: back. Disable the module in LSPosed + restart
      System UI: gone, the switch says *On. Shows once the Sukrara LSPosed module runs in System UI*.
- [ ] After an update that changes System UI's code: Settings › Lock screen shows *Restart System UI* (the widget keeps
      showing meanwhile); *Restart* → the card goes.
- [ ] TalkBack on the lock screen: the widget reads the card's sentence and *Add treatment*.
- [ ] *Hide the glucose notification* on (the default): locked with the screen on, the glucose notification isn't in
      the lock screen's list (other apps' notifications are); waking from the always-on display it never shows and then
      jumps away; on the always-on display it shows; pull the shade over the lock screen: still hidden; unlock and pull
      the shade: there. `adb shell dumpsys activity service com.android.systemui/.SystemUIService ShadeListBuilder` lists
      `0|app.mauri.sukrara|1|…` only while unlocked or the screen is off; LSPosed's log says *glucose notification:
      hidden on the lock screen*.
- [ ] An alert while locked (Settings › Alerts › test alert, or a real low): it rings in the glucose notification on the
      lock screen with its buttons, stays after the ring, stays muted (*Lows muted*, *Unmute*); swipe or *Unmute* → it
      steps aside again within a second. *Separate alert notifications* on: the separate alert shows, the glucose one
      stays hidden. *Bluetooth is off*, *Replace sensor*: it stays.
- [ ] Turn the switch off: the notification is back on the lock screen with the next post; turn the widget off: back at
      once, the hide row greyed (*Unavailable while the widget is off*). Disable the module + restart System UI: the
      notification shows as before.
- [ ] Settings › Lock screen in Spanish at 360 dp (the footer, the dialogs' lines); a phone or emulator without LSPosed:
      the switch says what it waits for, no card, nothing on the lock screen.
- [ ] A device whose lock screen hosts widgets (tablet hub): the home widgets are offered there (not the lock-screen
      widget); a tap opens the treatment dialog over the lock screen; the value updates while locked.
- [ ] Lock-screen countdown (emulator: `adb shell locksettings set-pin 1234`, keyevent 26 then 224, open the quick
      dialog from the glucose notification on the lock screen): the ring with the seconds on *Cancel* counts from 20;
      typing doesn't add time; one tick at 5 s with input; at 0 it closes and toasts *Treatment not saved* (only with
      input); screen off closes it at once; *Unlock* → PIN → the same dialog with amounts, note, *16 min ago* and the
      keyboard, *Open Sukrara* back, no ring; cancelling the bouncer resumes with ≥ 5 s; the time
      unfolded keeps the ring on *Cancel*; Spanish at 360 dp wraps *Desbloquear* above Cancel / Save. TalkBack on: ≥ 60 s, Cancel says
      *Closes in N seconds*, one announcement at 10 s. *Remove animations*: the ring steps per second.
- [ ] No other app's notifications in the screenshots.

## Q5 Status bar

- [ ] Emulator: pull down the shade; collapsed (value + slots) and expanded (card) in light and dark.
- [ ] Floating glucose alert (#452, also on a Redmi): choose Settings › Status bar › *Notification icon*. With a
      late reading and pump data, let a high alert appear over another app. Check the title, reading time and both
      slots clear the rounded corners, including with larger text. Expand it in the shade and check the graph and
      alert buttons are still there.
- [ ] Lock screen version (public/redacted) shows what the settings say.
- [ ] *Glucose on the lock screen* (#94; real phone): on, the value and arrow show locked with the phone's *Hide silent
  notifications* on and off and with *Sensitive notifications* off, and on the always-on display; off, only *Sukrara ·
  Monitoring* shows locked, with *Sensitive notifications* on and off, with Sukrara's icon in the status bar over an alarm's page or a
  call, on the always-on display and with *Notification icon* as well as *Chip*; the value is back within two seconds of unlocking (PIN,
  fingerprint, screen lock *None*, and a PIN that locks 5 s after the screen goes off: on again before that, the value). Off, with no
  readings for 20 min, a sensor that ended or none set up, a locked phone says that, never *Monitoring*.
- [ ] A sensor past its end that keeps sending (#343; emulator, `SYNTHETIC --ez on true --ei endsInMin 2`, wait 4 min): the
  value with *Sensor past its end · Replace sensor* under it, `−2m` in red on the card's hour row, *Replace sensor* beside
  the value, no *Sensor ended* anywhere; once the readings stop, *Sensor ended* with *Replace sensor* 15 min later. Mac:
  `sukrara-snap card` → `*-pastend*`, `shell` → `panel-past-end*`, `panel-ended`, `windows` →
  `settings-source-librelinkup-pastend`, each also `-es`: the menu bar keeps the value, no flag until it has ended.
- [ ] Live Update chip / status bar value if the change touched them (phone).
- [ ] The glucose stays in the chip (#315; Android 17 emulator, *Chip* and *Glucose and active insulin*, `SYNTHETIC
  --ei level 124` and an `AAPS` with 12.5 units of active insulin, home screen): with `settings put system font_scale` 1.0, 1.15, 1.3, 1.5
  and 2.0 the chip says *124 12.5u* at 1.0 and *124* from then on, within seconds of the change, without a new reading;
  with `wm density 540` too at 2.0 the icon is the number with its arrow. Never the arrow alone.
- [ ] After a restart (#280; emulator with a PIN, `adb reboot`): with *Status bar text* (or *Notification icon*) the
  glucose notification is never promoted, before the first unlock and after it (`dumpsys notification --noredact`:
  no `PROMOTED_ONGOING` on id 1; logcat may say `notification inputs failed: LockedStorageException` until the unlock);
  with *Chip* it is.
- [ ] After a restart, the history (#315; emulator with a PIN, `SYNTHETIC --ei history 60` then `SYNTHETIC`, `adb reboot`):
  right after the unlock home has its 7-day slots and scrolls back past yesterday, as before the restart.
- [ ] The health check keeps the notification (#315; Android 17 emulator, chip on, `SYNTHETIC --ei every 5 --ei cycle 0`,
      home screen, wait 2 min; `adb root`, then `am broadcast -n
      app.mauri.sukrara/.monitor.HealthCheckReceiver -a app.mauri.sukrara.monitor.HEALTH_CHECK`): the Live Update and its
      chip stay, never *130 ↑* / *Reading at …* as plain text. While an alert rings, the sound goes on and doesn't start again.
- [ ] The widget picker (#315; uninstall, install, don't open Sukrara): *Glucose and graph* first on Android 17, three
      pictures that can't be confused, light and dark. With a widget placed, update from the last release: a spinner at
      most, then the card; no white circle. Tap and hold the card: the ripple covers it.
- [ ] One notification (docs/36; Android 16 and 17 emulators, `SYNTHETIC --ei cycle 170` then `--ei cycle 116`, chip and
      graph, light and dark): exactly one Sukrara notification while a low rings (`dumpsys notification --noredact`: id 1
      on `alert.low` without `ONLY_ALERT_ONCE`, `category=alarm`, `PROMOTED_ONGOING` with the chip; 10 s later on
      `glucose.live` with the alert still on it); buttons *Treatment · Remind less · Mute*, none with "…"; in the Live
      Update *Mute* opens the length dialog over the lock screen (*Mute lows*: For 15 min … For 2 h, Custom; radio rows
      TalkBack reads); on the card the chips 15m 30m 1h 2h; muted: *Lows muted* with *Time left* (17) / *· 29m left*
      (the card), only *Treatment* and *Unmute*; the value's label is the trend in words, never *Now*; no "glucose" in
      any title (*Very low*, *Low · eat carbs*); swipe it
      during a ring: it comes straight back on `glucose.live` without the alert and doesn't ring again; an alarm-level kind
      (very low) locked, screen off, on Android 16 and 17: its page over the lock screen (Q8) on the first ring (its own notification on
      `alert_alarm.very_low`, ids 1000+, gone 10 s later with the glucose notification carrying the alert); a very low and
      falling fast on one reading: *Very low glucose* in front on its channel, *Also: Falling fast*; the glucose channel
      turned off in Android's settings during an alert: the alert shows as a notification of its own. Graph: the value smaller than the
      rings, two rings expanded and collapsed, no *Low* word beside a level alert's title, *Coloured background*
      keeps every pill legible (white / black on red).
- [ ] Settings › Status bar (#315; its start page icon the status bar with the shade pulled down): the phone's top follows every
      choice and never moves the page; its chip, text, icon and notification look like the real ones next to them (Android
      16 and 17, light and dark: the chip's shape is Android's); *Your data* shows your own. Every group is always there:
      with *Chip* the icons are greyed with *Trend* picked, with *Notification icon* the text, with *Nothing* all but the
      first. A tap on a greyed row says why. *Alerts in the notification* flips Alerts › *Separate alert notifications*.
      Searching "chip", "notification", "placement" or "active insulin" finds its row. Spanish, largest text.
- [ ] *What the text shows* (a pump that sends active insulin; text on a phone with root and the module, after a System UI
      restart): *212 ↗ 6.2u* and *6.2u 212 ↗*, tight together, no gap. Watch it over some readings (*98 → 101*, *9.9u →
      10.0u*): the clock and the icons beside it never move, after the clock and before the mobile signal. The pump's data
      lost: *–*. The chip: *212 6.2u*; at a larger text size *212* alone, and the choice says *Not at your text size*.
- [ ] Each icon (emulator, synthetic sensor): *Glucose and trend*, *Glucose*, *Trend*, *Active insulin* (with a pump; without
      its data the glucose), *Sukrara icon* each show in the status bar as their picture on the page; with the text and the
      module (phone) *None* hides it while the value shows; without the module *None* says so and the icon stays the value.
- [ ] *Nothing* (Android 16 and 17): *Turn off the glucose notification* opens Android's *Glucose* switch; off and back →
      the row is gone, nothing of Sukrara's in the bar or the shade, the footer says alerts stand alone; monitoring keeps
      running (Quick Settings › *Active apps* lists Sukrara; readings keep arriving in the app and widgets); a low rings as
      a notification of its own (`dumpsys notification`: an `alert.low` record, ids 1000+, no id 1); reboot → monitoring
      starts, still no glucose notification, an alert still rings. Then *Chip* → *Turn on the glucose notification* until
      Android's switch is back on. The same with *Status bar text* and its *Glucose notification* row (phone with root).
- [ ] Live Update value (phone, Android 17.1+, three metrics, steady arrow `→`, mg/dL and mmol/L): the value shows whole
      with its arrow, never *138 …*; a decimal that can't fit a third drops a ring instead.
- [ ] Settings › Alerts › *Separate alert notifications* (its icon a bell with a plus): on →
      a separate alert beside the glucose notification (ids 1000+), which carries no alert; its summary suggests it with
      a watch app installed (Pebble: Q8b). Real watch (when one is paired): the separate alert buzzes the watch.

## Q5b Root status bar in a full row

Phone with root + the LSPosed module (System UI restarted after the install), *Status bar text* chosen with a
system-icon placement. Read-only checks; screenshots stay off the repo (health data).

- [ ] Root for Sukrara (#178), fresh install, another choice: nothing asks for root until *Status bar text* is chosen
      (Settings › Status bar) or setup's *Yes, it's rooted*. Chosen with Sukrara not allowed in
      KernelSU: *Allow root for Sukrara* (Magisk: its prompt; Deny → *Root refused*). Allow it in the root manager's
      Superuser list and come back: the card goes by itself, the value shows, a confirm haptic. TalkBack reads the card.
- [ ] `adb logcat -s LSPosedFramework Sukrara` after the System UI start: `icon fit hooks: 1`, no `icon fit … failed`.
- [ ] *Before the mobile signal* (the default on a fresh install): glucose right of vibrate / VPN / speakerphone, right
      before the mobile signal, never between mobile and Wi-Fi; Wi-Fi only (mobile hidden): still left of Wi-Fi.
      Lock screen: the same order.
- [ ] Without the module (module off in LSPosed, or emulator with root only): *Placement*
      reads "Before the mobile signal needs the LSPosed module. For now, it shows first among the system icons."; the
      icons show leftmost; on the Placement page the system-icon placements are selectable with that line, the clock ones are
      disabled; choosing *With the system icons* clears the note. Spanish too.
- [ ] Fill the row (vibrate, Do Not Disturb, hotspot, alarm, Bluetooth on): other icons fold into the overflow dot from
      the left; number and arrow stay, at their placement.
- [ ] Keep filling until even the pair can't fit (larger font / display size): number and arrow become the one dot
      together, never the arrow alone; removing icons brings both back.
- [ ] No readings (> 20 min) / sensor ended: the single icon keeps the same priority.
- [ ] Range colour (#118, #237): out of range with *Colour by range* on, the number and its arrow are in the range
      colour while Wi-Fi, battery, mobile and every other icon keep the bar's tint, in every system-icon placement
      (*Before the mobile signal*, *After the Wi-Fi icon*…) as after the clock; *Colour by range* off / on and a ranges
      change recolour them within a second (a short blink); still so after the value goes back in range (number in the
      bar's tint), after a light / dark bar change (an app with a light status bar, the shade) and on the lock screen.
      `logcat -s LSPosedFramework Sukrara`: `icon tint hook: ok (platform filter)` (or `(Compose's own)`), no `icon tint
      failed`.
- [ ] Range colour by the bar's ink (#284): a low (`SYNTHETIC --ei cycle 135`) on the home screen with a mid-tone
      coloured wallpaper (white icons; the owner's was green) reads as a light red, at least half as clear as the clock;
      an app with a light status bar (black icons) turns it deep red in the same theme; the same in the text placements
      after / before the clock and on the lock screen. Light and dark theme, both inks each.
- [ ] Placement *After the Bluetooth icon* with Bluetooth off: the value sits where Bluetooth would be (not far left);
      turning Bluetooth on puts it right after the icon.
- [ ] Restart System UI (home's *Restart System UI* card, or the Settings action): number then arrow from the first
      frame, no swap and no blink a few seconds later; `adb logcat -s Sukrara.slots`: `orders our icons itself (module):
      no re-add`. Same with the plain *With the system icons* placement.
- [ ] A row that is just full (an icon in the dot): if that icon would fit with the pair 8 px closer, it shows
      instead of the dot; the row never runs into the clock / cut-out and number + arrow still go into the dot
      together when there's no room.
- [ ] Number and arrow about 3 dp apart (as on the app's card), closer than the other icons; the gap to the icons
      beside them unchanged (6 dp); still close after a reading, after a no-readings / ended spell and with the row
      full. `logcat`: `icon fit hooks: 1, gap hooks: 1`.
- [ ] Without the module (or `settings put global sukrara_hook_disabled 1` + System UI restart): leftmost, SystemUI's
      own fit (the arrow alone can show in a full row; documented).
- [ ] TalkBack in the person's language (#159), phone in English, then Sukrara in Spanish (Settings › System ›
      Languages › App languages): explore the status bar. The number says *Sukrara: 120 milligrams per decilitre,
      rising, high* (*Sukrara: 120 miligramos por decilitro, subiendo, alta*), the arrow *Sukrara, rising* (*subiendo*);
      struck: *…, old reading, …* and *Sukrara, old reading*; no readings: *Sukrara. Glucose: no reading since 9:50*;
      ended: *Sukrara. Sensor ended. Replace sensor*. The module still orders, colours and fits the pair in Spanish
      (same checks as above), and an out-of-range number keeps its colour.
- [ ] The module's text (a clock placement, or a `slot:` one in mmol/L): TalkBack says *Sukrara: 6,2 milimoles por
      litro, bajando, en rango*; force-stop Sukrara (`adb shell am force-stop app.mauri.sukrara` is not read-only: only
      on a test phone) and wait 6 min, then 21 min: TalkBack follows the struck value and *Sukrara. Glucosa: sin lecturas
      desde …* in Spanish, never the earlier words.

## Q6 Mac menubar panel

- [ ] Test build at another path (never over the installed `/Applications/Sukrara.app`): menubar number + colour; click → panel
      (card in its module, Return opens *Add Treatment*: Tab rapid → long → carbs → note, `4.5u` keeps `4.5`,
      quiet line, limits line at 600g, time chip popover, Return saves all, Escape cancels; Escape / click outside
      closes the panel); right-click menu; Treatments… (7 days, delete with ⌫ / context menu, ⌘W; a pen treatment from the phone: total as title, *From the pen · 1.5u primed*, the triangle opens the doses with *primed* on air shots, tooltip *Read from the pen on …'s phone* (no serial); Add Treatment with rapid within 45 min of a pen treatment → *Already logged by the pen?*, Cancel, Return and Escape save nothing and leave everything typed (rapid, long-acting and carbs typed after two pens logged both insulins: the question names both, and Cancel adds nothing to Treatments…; two rapid injections within 45 min: it names both), Log Anyway saves, and with a pen read on the phone while the question is open it asks once more, *Another dose was just logged*, before it saves; VoiceOver reads the row as one sentence and each dose as *12:37, 1 unit, primed*; a correction on the phone shows here within seconds; chart mark = the total; synthetic: `sukrara-snap windows <dir>` → `treatments-*.png`, `treatment-add-*.png`); Glucose Report (report only, period, Export CSV…); Settings (each pane; ⌘, ⌘W, paste in
      the invite field); light and dark, over a bright and a dark window/wallpaper, Increase Contrast and Reduce
      Transparency (System Settings → Accessibility → Display).
- [ ] Add Treatment placement and inputs (#181), in the running test build: from the panel (row, Return, a pill) it
      opens centred under the status item, whole, its top 6 pt under the menu bar; a click on the desktop widget and
      the Treatments window's + open it centred on the pointer, whole on that screen (try the widget near the top edge
      and on a second display). No placeholder in any field of the app (Add / Edit Treatment, the
      panel's Mute all Custom…, How You Appear, Juggluco, the invite link, Custom numbers). Amounts and
      Custom numbers: field + stepper + unit, ↑ ↓ step (rapid 0.5u, long 1u, carbs 5g); Cancel and Save at
      the regular height, Escape / Return; the alert sheets' Done closes with Escape. Synthetic: `sukrara-snap windows` → `treatment-*.png`.
- [ ] Add Treatment, type *1*, click another Sukrara window (Settings), back, type *2*: the amount says 12 (#315).
- [ ] How the readings come (2026-11-15), following on a test build: the end of the *Mute All Alerts* row (and of Mute
      all's *Unmute* / *Change Time*) says *Internet* with the globe; with the wearer's phone in Bluetooth range
      *Nearby* with the Bluetooth mark within a minute; Wi-Fi off and the phone out of range: *Offline* in red; back:
      *Internet*. The tooltip and VoiceOver say it in words; a click opens Settings › Source. Synthetic:
      `sukrara-snap shell` → `panel-nearby-*.png`, `panel-offline-*.png`, `panel-muted-all-nearby-*.png`.
- [ ] Card overflow (#181): `sukrara-snap shell` → `panel-flowers-*.png`: the flowers and laurel at the card's right
      and top edges and the value's first digit at its left edge are whole, drawn over the panel's margin (compare
      docs/img/mac-ux/panel-overflow-*.webp); the same on the real panel with a ring at 95 % or more.
- [ ] Synthetic renders (the only snapshot path; offline, scratch data, debug builds): `cd apps/macos && swift build &&
      .build/debug/sukrara-snap shell|windows|card <dir>` (`shell-es` / `windows-es` for Spanish): the menu bar title
      + panel in each state, every window state (light, dark, large text) and every card surface. Never into the repo.
- [ ] The running app offline: `FIXTURE=1 Bundle/smoke.sh .build/debug/Sukrara` (a made-up wearer, fresh data, no
      socket); by hand `SUKRARA_DEV=1 SUKRARA_FIXTURE=1 SUKRARA_DEV_HOME=<scratch dir> .build/debug/Sukrara`. A dev
      build refuses to start without `SUKRARA_DEV=1` and takes no arguments (`LaunchPlan`, `LaunchModeTests`).
- [ ] Settings (round f28): `sukrara-snap windows <dir>` renders the panes with synthetic data
      (`settings-*.png`: General with Custom and the login states, Alerts own and mirrored, Graph and Metrics own and
      from the wearer, Following); check the toolbar (five
      panes, title = pane), Settings from in General (Their settings / This Mac's own, *In use* line; This Mac's own: *Copy the
      Wearer's Settings…* disabled until an event arrived, *Reset to Defaults…* asks first), Their settings shows the
      read-only summary and *Change…* opens General; every number: presets + *Custom…*, the field takes a value in range
      on Return / leaving it, out-of-range text turns the range note red and changes nothing, the stepper and
      Shift-click stay in range; a custom value (7 h, 45 days, 183 mg/dL) survives a relaunch and shows in the panel /
      widgets; the per-place windows; ring order: drag a range onto another (insertion line), Control-click Move Up /
      Down, VoiceOver actions; Details… of an alert in Custom vs Wearer; *Send Test Alert*. Snapshots: `sukrara-snap windows` → `settings-*.png`.
- [ ] Settings window and About (#181), in the running test build and in `settings-*.png` / `about-*.png`: the
      pane buttons sit in the title bar with the traffic lights (one bar, no tab view, no frame inside the window),
      the active one highlighted, minimize and zoom dimmed, the title = the pane; switching panes resizes the window
      from its top edge (animated; instant with Reduce Motion) and each form starts at its top; section footers align
      left; ⌘, opens it on the last pane, ⌘W closes it; Tab reaches the pane buttons with full keyboard access and
      VoiceOver reads them by name. About Sukrara from the app menu, the right-click menu and Settings › General: icon,
      name, *Version x.y.z (build)* (selectable), *GitHub version* / *App Store version*, the medical reminder, the
      links open the browser, ⌘W closes it; light, dark, large text, Spanish. The GitHub version links to every
      other public platform, the App Store version only to the phone the Mac follows. Check the watch rows on
      Mac and Windows say they require Android.
- [ ] Menu bar style (#258, #219): Settings › General › *Menu bar* — each *Value* / *Trend* choice's preview matches
      what the status item shows once picked; *Pill when very low or very high*: a very low / very high value is a
      pill with the digits cut out (the bar shows through, like the battery's percentage), low / high stay text; a
      stale value is struck text in every style; *Colour by range* off: everything in the bar's ink, the item highlights
      with the panel open and dims on the inactive display like the other icons; each *Trend* layout (the arrow right after the value in all of them, the line on the side picked; with the line on the left of a text value the arrow is the title's attachment: check its colour follows the bar, the highlight and an inactive display): the line, its range band
      and the end dot, no shift of the neighbouring items as readings come; light and dark bar, the transparent bar
      over a bright and a dark wallpaper, *Show menu bar background*, Increase Contrast, Reduce Transparency, a second
      display; VoiceOver reads the same sentence in every style. Synthetic: `sukrara-snap shell <dir>` →
      `menubar-style-*.png`.
- [ ] Assistants (docs/69), on an installed build: Settings › Assistants names whose glucose it is; off, *Connect…* is greyed and says why. On:
      Claude › *Connect…* → *Install* in Claude → "how is my glucose?" gives the menu bar's value, its age and whose it is; ChatGPT › *Connect…* (App Store version: *Allow* works with nothing chosen in the folder panel) → quit and open
      it → the same in a Work or Codex task on this Mac (note whether a plain chat has it too), and "how was my night?" matches the Glucose Report's kind of numbers. The row says *Last asked*. *Disconnect* → the next question fails, without a glucose; *Undo* → it works again. Choose another source → the switch is off and says whose glucose it is now. Quit Sukrara and ask: it
      says Sukrara isn't open. ⌘ Space, "Glucose now", also in Spanish ("Glucosa ahora"); the Shortcuts app lists the three. Locked: with a shortcut that asks *Glucose now*, `sleep 20; shortcuts run "<its name>"` in Terminal and lock the screen at once: no glucose is said, shown or in Terminal until the Mac is unlocked. The App Store version the same (TestFlight).
- [ ] Read Glucose Aloud (#159): ⌃⇧⌘G in another app says the menu bar value's sentence in the Mac's language (also
      in Spanish); again while it speaks stops it; with VoiceOver on, VoiceOver says it in its own voice; the status
      item's right-click menu has *Read Glucose Aloud ⌃⇧⌘G* first; VoiceOver on the value → VO-Command-Space → *Read
      Glucose Aloud*. Settings › General › *Read glucose aloud with ⌃⇧⌘G* off: the keys do nothing (and reach other
      apps), the menu item stays without the keys; on again: they work at once.
- [ ] Provisioning profile (#19, #34; installed with `tools/install.sh mac`): the first launch after a build without
      the profile moves the follower key into the data-protection keychain (at most one Keychain prompt for the old
      item, *Always Allow*); it keeps following after a relaunch, and Keychain Access no longer lists `app.mauri.sukrara`
      in the login keychain. *Stop following* → relaunch → still not following. The web invite link clicked in Safari,
      Mail or Messages (once the site serves `/.well-known/apple-app-site-association`) opens the Follow step with
      *Follow* / *Cancel*, never following by itself; while launching, it waits for the launch.
- [ ] Say a treatment (#200; only a build installed with `tools/install.sh mac` opens the microphone): *Add Treatment* → the microphone. First time → macOS asks (in
      Spanish with the Mac in Spanish); *Don't Allow* → *Sukrara can't use the microphone* → *Open System Settings…*. *Registra 18 de insulina lenta y 4 de rápida* →
      18 long, 4 rapid, tinted, and nothing in the log until *Save*. Then: *ay perdón, 9 de rápida*; *no, 18 de lenta* over 18 rapid; *6 de rápida hace 20 minutos*; *18 de lenta,
      guárdalo* says that nothing is saved yet; *me pongo 6?* and *6 de rápida y 18* fill in nothing and say why; a brand name; *cuatro y media*; the same in Catalan (its download first) and English; a kitchen with the radio on. Return while still speaking saves
      nothing that wasn't on screen. macOS's orange mark goes out 3 s after the last word, with Escape, a typed digit, the window closed, minimized or covered. Earphones taken out
      while it listens. AirPods connected and chosen as the microphone: music goes on in full quality while it listens (the Mac's own microphone hears), and a test alert (Settings › Alerts) that
      begins meanwhile sounds as loud as without it and ends the listening; the same with the lid closed, where the AirPods' microphone is used. VoiceOver is silent while it listens and then reads the amounts. macOS 15: the button is dimmed and says
      why. Synthetic: `sukrara-snap windows` → `treatment-voice-*.png`.
- [ ] Say *lenta veintidós* slowly, with the radio on and without: with the radio it may take 6 s to end, and the amount is marked (*… may have been cut off*); in a quiet room it ends 3 s after the
      last word, without a mark.
- [ ] QR scanner (#172; only a build installed with `tools/install.sh mac` may open the camera, a dev run shows the
      made-up feed): the Follow step's *Scan QR Code…* and Settings › Source › *Scan QR Code…*. First time →
      *Allow Camera* → macOS asks (in Spanish with the Mac in Spanish) → the live picture, mirrored; the phone's Share ›
      Invite QR → green check and a tap, then who is inviting (*Cancel* sends nothing); a menu / Wi-Fi QR → the orange
      *That QR code isn't a Sukrara invite*, scanning goes on, the warning leaves once the code does; an iPhone near the
      Mac (Continuity Camera) is in the camera picker and takes over when placed on a mount; *Cancel*, Escape, closing
      the window and *Skip* turn the camera light off at once, minimizing or covering the window too (on again when it
      shows); Privacy & Security › Camera off → *Camera access is off…* → *Open System Settings…* → turn it on → back
      in Sukrara it scans; with no camera (lid closed, no iPhone) *No camera found…*, then it starts when one connects;
      VoiceOver reads *Camera view for the QR code* and the announcements. Synthetic: `sukrara-snap windows` →
      `follow-scan-*.png`, `settings-following-none-*.png`.
- [ ] App Store version (#186): offline, `Bundle/bundle.sh --app-store && Bundle/smoke.sh` (sandboxed, *offline,
      sandboxed* in its last line); `tools/release/verify-app.sh build/Sukrara.app --app-store`. Online only from
      TestFlight (docs/20-publishing.md › Mac App Store: signing): Settings › General › Version says *… · App Store
      version* without *Check for Updates…* or the update switches, About Sukrara says *App Store version*, the right-click menu has no *Check for
      Updates…*; following over the relays, the
      phone nearby, Juggluco on this network, an alert with its sound and through a Focus, the widgets, open at login,
      *Export CSV…* to a folder you pick, the QR scanner, a web invite link; both versions show the medical reminder and
      *Privacy Policy* in About. Then `tools/install.sh mac` back to the GitHub version.
- [ ] Development and release builds: after `tools/install.sh mac`, About Sukrara shows *Version x.y.z (build)* and
      *Development build · x.y.z + n commits · <commit> · <date>* (selectable), Settings › General › Version the same
      line, and *Check for Updates…* doesn't offer x.y.z itself; the notarized dmg of the release says *GitHub version*
      / *x.y.z · GitHub version* there instead.
- [ ] Updates (Sparkle, #91), after a release that added an item to `website/public/appcast.xml`: on a Mac with the previous
      GitHub version installed from its dmg or the cask (not a dev build), right-click › *Check for Updates…* →
      Sparkle's window with the new version and its notes → *Install Update* → the download → *Install and Relaunch*
      → Sukrara quits and comes back as the new version (About), still following, alerts and the widgets as before,
      no Keychain prompt. *Check for Updates…* again → *You're up to date!*. Settings › General › Software Update: *Last checked
      …* moved; turn *Check for updates automatically* off → the download switch dims; on again. A scheduled find
      while you work shows the panel row (*Sukrara x.y.z is available*, *Later* / *Install…*), not a window over your
      app. Offline *Check for Updates…* → Sparkle's error → *OK*, nothing installed. VoiceOver reads the windows, the
      row and its hint. Never test on the owner's `/Applications/Sukrara.app`: the local end-to-end check is in
      docs/20-publishing.md › Sparkle: the update feed.
- [ ] Relaunch the user's copy afterwards.

## Q7 Mac widgets

- [ ] `sukrara-snap card <dir>` before/after: `widget-*` for every family and state, light, dark and `-dimmed` (the
  dimmed desktop's greyscale, `DimmedDesktop`).
- [ ] Dimmed (#189): dark appearance, a bright wallpaper, then a dark one; click another window so the desktop widgets
  dim (System Settings › Desktop & Dock › *Dim widgets on desktop* *Automatically*): on both, the widget is a dark
  card like Apple's Calendar next to it, the value, arrow and ring numbers light and clearly the strongest, the grid
  and band faint. Same in light appearance (a light card, dark inks). `screencapture -l <window id>` of the widget's
  window (NotificationCenter) shows it without the wallpaper; compare with `-dimmed` from `sukrara-snap`.
- [ ] Real widgets only via `tools/install.sh mac` (restarts the widget extension); they update within a minute.

## Q8 Alerts on a device

- [ ] New/changed rule: a scenario in `contracts/alerts/scenarios` covers it (the checks enforce this).
- [ ] An alarm over the lock screen (#368), Android 16 and 17, with a PIN (`adb shell locksettings set-pin 1234`), screen
      off, `SYNTHETIC --ei cycle 135` (*Very low*; `ALERTS` posts a notification without an alert behind it, so the page
      closes after 5 s): the phone wakes on the alarm's page, still locked. *Treatment*: the dialog without unlocking;
      *Cancel* is back on the page. *Mute* → a length: *Lows muted*, *Until …*, then the lock screen. *Close*
      while it rings: silent at once, the vibration too, and the lock screen with the alert; it rings again 5 min later, and with a follower
      *Very low · no response* comes there all the same. *Close* within a second of the first sound: it rings again within a minute, with the next reading or by itself. With a tone
      picked in Android's settings that starts over by itself (*Argon*), 3 s into it: silent at once. Back: the lock screen with the alert, and the sound goes on. The same with *Separate alert
      notifications* on. *Open Sukrara*: the PIN, then the app; back from the PIN: the page. Screen off
      and on: the page. The curve back in range (`--ei cycle 0`): *The alert has ended*, then the lock screen. During a call
      (`adb emu gsm call 5551234`) and a clock alarm on the lock screen: the notification on top, the call can be answered.
      With the page up for a low, a very low (`--ei level 62`, then `45`; *Low* set to *Like an alarm*): the page turns to it
      and nothing comes down over it, with the same sound and vibration as without the page. *Open Sukrara* with the app left in Settings:
      the glucose; left on Settings › Sharing › *How you appear* with the name changed: the glucose, and Back is that page with
      the name as it was typed.
      *Glucose on the lock screen* off (Settings › Status
      bar): the alert's name and the buttons, no value, none in the status bar over it, and none on the notifications behind it
      (*Close* within 10 s and after), with Android's own *Sensitive notifications* on and off. *Treatment* saved with carbs: *Lows muted after carbs*, never *The
      alert has ended* over a low value. *Mute* left alone: its lengths go after *Time to save*. With the screen lock *None*,
      and with a PIN that locks 5 s after the screen goes off: the page opens and stays. *Full-screen alerts* off (`appops set app.mauri.sukrara
      USE_FULL_SCREEN_INTENT deny`): the ring as a heads-up, Settings › Alerts › Very low says so with *Allow*. The sound and
      the vibration are the same in each (`logcat -b events -s notification_alert`). Turned, largest text, TalkBack (it says
      the alert, then the card, and of *Close* that a double tap stops the sound and leaves the alert up), Spanish, light and dark.
- [ ] The unlock is heard (a phone or emulator with a PIN; Android 13 and 16): lock, unlock, and `logcat -d | grep 'Exported Denial'` names
      no `app.mauri.sukrara`. A *Low* that rang on the locked phone leaves the Garmin watch a few seconds after the unlock; locked again,
      only its next ring brings it back. *Add treatment* from the lock screen loses its countdown when a fingerprint unlocks the phone.
      With screen lock *None*, 7 to 9 am on the day before the sensor's end and no unlock since 5 am: a *Very low* that lights the screen sounds to
      its end, and the sensor's reminder comes at the next unlock without an alert.
- [ ] The oldest Android (#371; an emulator with Android 13, then a phone): install and start; setup with the MiniMed fake as the
      source; the value in the status bar as the notification's icon (a Xiaomi may show Sukrara's logo there) and the card
      in the shade; each home screen widget; *Very low* (`SYNTHETIC --ei cycle 135`) with the screen off opens the alarm's page and
      sounds once (`logcat -s SukraraDebug`: `ANDROID`), and on *Silent* or with Do Not Disturb without alarms never; a restart brings the
      glucose back. *Clear all* with a sensor countdown up: it goes, and home's *Show countdown* brings it back. Settings › Alert
      reliability has no *Sound while the phone is unlocked*; Advanced › Root, Lock screen and Status bar say *Needs Android 14 or newer*
      / *16*.
- [ ] Another app listens (#431; a real phone, a text dictated to a note): `ALERTS --es kinds low` as the first alert after Sukrara started,
      a second one, and one with a sound for the low picked in Android's settings: `logcat -s SukraraDebug` says `SUKRARA` 3 to 5 s later,
      heard once. Nobody listens: `ANDROID` and heard once each time, also with a picked sound shorter than a second, *Default notification
      sound* (Android's settings) and *System sound* (Sukrara's). Once on a Samsung and once on a Xiaomi. With Android's *Vibrate only when
      unlocked* on and the phone in use, dictating: `SUKRARA`, heard once (the emulator's Android 16 and 17 sound all the same).
- [ ] *System sound* (#433): chosen for all alerts, then for one: *Play sound* and *Send a test alert* play the phone's notification sound,
      and an alert does, once. The same after another phone notification sound was chosen in Android's settings, and with that one at *None*: Sukrara's own.
- [ ] Alerts in the car (#372; Android Auto's Desktop Head Unit on an emulator, then a real car, parked): connected, `ALERTS --es
      kinds very_low`, `low`, `no_data`, one at a time: Android's own log says mute reason 256 (`logcat -b events -s
      notification_alert`) and `logcat -s SukraraDebug` says `SUKRARA` 1 to 3 s later, once; not connected: `ANDROID` at once.
      The same from the rules (`SYNTHETIC --ei cycle 135`), *Send a test alert*, while a call rings (`adb emu gsm call 5551234`: as
      loud and as long as without it, connected or not), as somebody picks up (`adb emu gsm accept 5551234` a second into the sound: down at
      once, over within 2.5 s), during the call (quiet and short; hung up meanwhile it stays quiet), as a call rings
      while somebody is on an internet call (quiet and short), and with a sound chosen in Android's
      settings. Music in the car stops for an alarm and comes back. Do Not
      Disturb without alarms, *Silent* on the channel, notification volume 0, silent mode at notification volume: nothing sounds. Do Not
      Disturb with alarms and reminders on: every alert rings and vibrates; with reminders off, `falling_fast` neither (`QUIET`), unless its
      channel overrides Do Not Disturb. The same connected as not (`dumpsys vibrator_manager` for the vibration).
      Reminders on, alarms off, by the rules with the phone locked: it vibrates three times, a minute apart, then at its repeat, and a
      Garmin watch keeps the alert and buzzes at each of them. A
      swipe, a tap, each button, a watch's *Mute* and opening the app stop the sound at once, and within the first second it never
      starts. So does *Close* on the alarm's page, but one closed before 1.5 s of it sounded rings within a minute; the same with
      *Argon*, which would go on for 10 s, connected or not. A slow post (`ALERTS --es kinds low --el slowMs
      3400`, not connected): one whole ring, `SUKRARA`. Android Auto's process stopped (`kill -STOP`): `SUKRARA` all the same.
      The emulator under heavy load: each alert sounds once, to its end, however late (`logcat -s Sukrara.alerts`: *own ring … heard*).
      An alert said to be not out yet, and *heard* a little later, is right; two *own ring* numbers *heard* for one alert aren't.
      *Low* and *Falling fast* of one reading: one sound, *Low*'s, and nothing a minute later; with *Close* on the *Low*'s page before the
      *Falling fast* comes, less than 10 s after the *Low*: that one sounds too (`own ring`, also without the car); a *Very low* right after has its own.
      *Recent activity* says who sounded it.
- [ ] An alarm never answers itself (#372; screen lock *None*, Sukrara left in front, the screen off): *Very low* rings to its end ten
      times of ten, and *Recent activity* never says *answered before it sounded*. The same with the lock's delay at 30 min, with the
      screensaver on while charging, and with the phone turned or a charger plugged in while it rings. With a follower: *Very low · no
      response* comes there after 5 min. The icon, a tap on the alert, and the recent apps plus one touch each stop the sound; with
      TalkBack a double tap in the app does.
- [ ] Quiet while heading back into range (#193): emulator `SYNTHETIC --ei cycle 135` (the trough now): *Very low
      glucose* rings; about 10 min later, rising, its repeat doesn't come and Active now / the home sheet say *Low
      alerts muted while rising back into range* with **Alert me anyway** (es *… mientras sube hacia el rango*);
      `SYNTHETIC --ez frozen true`: within 2.5 min of the last reading the low that came due rings at once. Settings ›
      Alerts: *Mute highs falling back into range* and *Mute lows rising back into range* side by side, each with *Back
      in range within*; off → the repeats come every 5 min. Mac Settings › Alerts › Automatic Mute shows the same pair.
- [ ] The pill of a high falling back into range (#388): emulator `SYNTHETIC --ei cycle 45`, then wait until it falls below about
      200 with nothing logged: the card, the widget, the lock screen, the notification's card and the watch say *8m left* (or so) with
      the bell, never *Take insulin*, and count down. Pressed: *Highs muted while falling back into range* with **Alert me anyway**; on
      a phone that follows and mirrors the wearer's alerts the line alone, not *You muted them on this phone*. That phone without
      a connection: *Take insulin* again 2.5 min after the last reading, as on the wearer's; a Mac that mirrors them too, in the
      panel and in the widget.
- [ ] Emulator: `SYNTHETIC --ei cycle 135` (45 mg/dL now) and `--ei cycle 45` (215 mg/dL): real alerts through the
      rules; notification text, channel, sound, repeat.
- [ ] Grouping (Android 16 / 17 emulators, chip on and off): `SYNTHETIC --ez on true --ei warmupMin 10` + `ALERTS --es
      kinds high`, then the warm-up's end (*Sensor ready* with the first reading), then `ALERTS --es kinds
      rising_fast`. `dumpsys notification --noredact`: alerts only in `g:app.mauri.sukrara.ALERTS` (summary
      id 1000; the alerts 1001 and up, one per group: 1001 level, 1002 rate, 1003 no data; `NotificationIds` in
      `monitor/notify/Channels.kt`), *Sensor ready* and the end countdown (`SYNTHETIC --ei
      endsInMin 300`, chip on and off) in `g:app.mauri.sukrara.INFO` (summary 1100), the glucose
      card the one ungrouped notification, nothing in `g:Aggregate_…` (#156); an alert is the one that sounded
      (`mSoundNotificationKey` = an alert's id, 1001 or up; never *Sensor ready*'s). In
      the shade *High glucose* never inside a bundle with *Sensor ready*; a real alert (`SYNTHETIC --ei cycle 135`) is
      removed with its group's summary once the curve is back in range (`--ei cycle 0`).
- [ ] Two alerts in one moment (#427; emulator, the phone locked, its screen off): *No data* up (`SYNTHETIC --ei level 110 --ez frozen true`,
      then the clock 40 min on), then `SYNTHETIC --ei level 45`: the page opens, and `dumpsys notification` lists 1001 beside the summary
      1000 for the ring's 10 s. The same with *Separate alert notifications* on: 1001 stays up. Back in range (`--ei level 110`): neither
      1000 nor any alert is left. `logcat -b events -s notification_cancel` never gives an alert the reason 12 (its group's summary was removed).
- [ ] What stays on screen (#195, emulator, `SYNTHETIC --ei cycle 135`, a slow low): the alert's value follows the
      card without sound with every change of the value (`dumpsys notification --noredact`: the level alert's
      `android.text` matches the glucose notification's value, no new `mSoundNotificationKey`); stop the readings (`SYNTHETIC
      --ez on false`): at 90 s its time follows, at 5 min the value is struck through. Swipe it: it stays away until
      its 5-min repeat rings. Back in range then low again within 5 min: shown at once, silent. A watch paired (or
      a notification-forwarding app) gets the alert (note whether it buzzes on the silent updates too); the glucose
      notification stays its own (never merged). Mac following the emulator: the same value updates, no second
      banner, a dismissed alert stays away until its repeat.
- [ ] The phone's clock set back (#355, emulator only, never the owner's phone: a wrong clock also puts wrong times on what is
      shared): readings coming for an hour, then Android's Settings › System › Date & time › automatic time off and the
      time an hour back. At once no value, or an older one struck; the next reading shows on home, a widget and the glucose
      notification, and one low then (`SYNTHETIC --ei cycle 135`) rings once. The graph ends at now and has one line in the hour
      that comes again. A follower with its own clock right gets no reading twice. Automatic time on again: the next reading shows at
      once, and 40 min later the readings that were ahead are back on the graph. Insulin logged before the change keeps a high
      quiet for the rest of its hour, and the pill counts down to that; carbs logged before it quiet no low an hour later. The clock an
      hour ahead for some minutes right after a bolus, then right: the pill never says *Take insulin*. Another time zone instead: nothing changes
      but the times shown.
- [ ] The same with a sensor read directly (#357; a real sensor on a spare phone, never the only phone someone is alerted
      by): the clock an hour back, then an hour forward, with Sukrara running, and once with it closed. A Libre 3: leave the
      phone out of its reach for 20 min an hour later (#358): the gap fills with values that join the line before and after it. The next value
      (an Aidex X: the second, when closed) shows at the time it is now, home says *Live*, and the sensor's end moves by as much
      as the clock.
- [ ] Mac: no fake-reading hook yet; follow the emulator wearer (or `swift test --filter AlertTimelineTests`: the scenarios) and compare the
      headline and timing with Android.
- [ ] Android following with *Their settings*, a low up there and here (#399): *Force stop*, then open Sukrara: the alert is on
      the glucose notification again without a sound, and takes each new reading. The followed phone in airplane mode: it turns old;
      stopped and opened again over 15 min after the last reading, it is gone. Swiped away, it stays away.
- [ ] Following with *Their settings*, on Android and on the Mac, a low up there and here (#395): *Mute all* for 30 min, then this device
      without a connection (the Mac: asleep). Bring the emulator back in range, and after the Mute's end connect again: nothing rings,
      and no low is on screen. The same with the low still on: it rings within a minute or so of the first reading. The same with alerts
      turned off here before the Mute ends: nothing rings; turned on again with the low still on, it rings.
- [ ] Mac following the emulator, a low up there (#385): *Mute* 10 min on the Mac's notification, then the Mac's clock an hour back
      (*Set time automatically* off). *Lows muted* in Notification Center says the new end, the panel counts the same minutes down, no
      low rings until then; at the end the note is gone and the next one rings, with the emulator's value. Clock right again: the
      same. *Settings from* to *This Mac's own* and back during a Mute: it goes on, and *Unmute* ends it.
- [ ] Mac, *Night Alerts* on, System Settings › General › Date & Time, another time zone by hand so that it is night there: the panel says
      *Night alerts until 7:00* at once; the old zone again: the line goes (#385). Neither needs Sukrara opened again.
- [ ] The first night, on Android and on the Mac, a fresh install (#405): *Low* to 80 and *Like an alarm*, *High* off. *Night alerts* shows
      just that, greyed, and says it starts as a copy; on: the same levels, now to change. *Low* at night to 90, the switch off, *Low* by day
      to 65, the switch on: still 90. Following somebody whose night alerts are on, *Their settings*, nothing set for the night here:
      *Low* with *Like an alarm* by day rings like one at night too, and its page says *At night too*; the alarm off for the night (tap that
      line): the page by day says *At night: a notification*, also after a restart.
- [ ] Android Do Not Disturb (#184, emulator, fresh install): setup's *Do Not Disturb* shows a moon, *Sukrara doesn't
      alert in Do Not Disturb* and *Let Sukrara through*, no tick, no *Allow*, no red; home has no banner for it. Turn on
      Bedtime / a mode without alarms: home says *Do Not Disturb is on: alerts make no sound* with *Change*; *Send a
      test alert* stays in the shade without sound or vibration. *Let Sukrara through* → Android's Do Not Disturb access
      list → Sukrara on → back: *Sukrara alerts in Do Not Disturb* (TalkBack hears it), `dumpsys notification`: every
      `alert_alarm.*` `mBypassDnd=true` (an edited one moved to `.2` with its choices); the test alert now shows and
      vibrates through the mode (silent while it mutes alarms). *Don't let Sukrara through* → at once *Sukrara doesn't
      alert…*, every `alert_alarm.*` `mBypassDnd=false`. Mode off: the home line goes. Spanish too.
- [ ] Android sound while unlocked (#183, emulator, phone unlocked, ringer normal): *Sound while the phone is unlocked*
      → *Test the sound*: the test alert rings once (`logcat -b events -s notification_alert`: one beep) and *I heard
      it* / *It only vibrated* appear; with Do Not Disturb on or the ringer on vibrate the button is off and says why.
      `adb shell settings put system notification_cooldown_vibrate_unlocked 1` (emulator only), test again: it only
      vibrates (beep=0), Sukrara plays nothing during the test. Not answered, or *I heard it*: a real alert buzzes, and 3 s later rings
      aloud once and buzzes again (`SUKRARA`). *It only vibrated* → *Open Android's setting* shows; a
      real alert (`ALERTS --es kinds low`) then rings exactly once (Sukrara's player, beep=0 from Android). Back to 0,
      test, *I heard it*: a real alert rings exactly once (Android's). On the phone (owner): with the switch on and off,
      an alert sounds exactly once while unlocked.
- [ ] Mac Focus (#184, a build with the provisioning profile: `bundle.sh` prints *profile "…"*): Settings › Alerts and
      setup's notification step say *Sukrara doesn't alert during a Focus* with *Let Sukrara Through*; turn on Do Not
      Disturb, *Send Test Alert* on an alert set *Like an alarm* is held back. *Let Sukrara Through* → *Sukrara alerts
      during a Focus*; the same test alert shows and plays. System Settings › Notifications › Sukrara › *Time Sensitive
      Notifications* off → *Time Sensitive notifications are off…* with *Open Notification Settings* (it opens
      Sukrara's page) and *Don't Let Sukrara Through*. A build without the profile (`--no-profile`): *This build of
      Sukrara can't send Time Sensitive alerts…* with *Open Focus Settings*. The panel says nothing about a Focus.
      VoiceOver reads statement, meaning, button. In Spanish too.
- [ ] Mac, the same build (#385): *Night Alerts* on with hours that include now, *Low* there *Like an alarm* and by day not; Sukrara let
      through a Focus, Do Not Disturb on, and a low on the emulator followed: it shows and plays. The other way round, *Like an alarm* only by
      day: the Focus holds it back.
- [ ] Mac test alert (#364; Settings › Alerts › Details… › *Send Test Alert*): *Sent*. *Play sound* off in System Settings
      → nothing new until it is pressed; then *Alert sounds are off…* with *Open Notification Settings* in place of *Sent*,
      also with the panel's warning hidden; back on → *Sent*. *No sound* chosen → *No sound is chosen*. Mac muted → *This
      Mac's sound is off…* with *Open Sound Settings*. In Spanish too.
- [ ] Quiet alerts on purpose (`alerts.quietHidden`). Mac: System Settings › Notifications › Sukrara › *Play sound*
      off → the panel says *Alert sounds are off…* with *Hide Warning*; Hide → the row goes (spring; a fade with Reduce
      Motion), Settings › Alerts › Sounds shows the line with *Show Warning*; relaunch: still hidden. Alert style *None*
      too → the panel warns again (*banners and sounds*). Sound back on, then off again → it warns again. *Show
      Warning* → back in the panel. Android (emulator): long-press a Sukrara alert → *Silent* → home's banner *An alert
      category is silenced…* with *Hide warning* and *Fix*; Hide → snackbar *Undo* (brings it back); hide again →
      Settings › Alert reliability › *Alert sound* says *Silenced, warning hidden* with *Show warning*; raise the
      channel again, then silence it again → the banner is back. TalkBack / VoiceOver read each button by name.
- [ ] Never on the user's phone with real alarms unless the user asked.

### Before the first unlock (emulator; docs/30, #160)

An emulator of your own with file-based encryption (`adb shell getprop ro.crypto.type` = `file`), never the phone.
Before the unlock `run-as` can't reach the app (its data dir is locked): `adb root` reads `/data/user_de/0/…`.
- [ ] Debug build, `SYNTHETIC --ei cycle 108` (wearer monitoring; a low about 5 min later). `adb shell run-as
      app.mauri.sukrara ls -R /data/user_de/0/app.mauri.sukrara`: `datastore/alerts.preferences_pb`,
      `files/recent-readings.json`, `files/state/{role,role-backup,monitor-record,alert_state,sensor_end}.json`,
      `files/locked-boot.json`, `shared_prefs/debug-fakes.xml`; nothing else of the app's.
- [ ] `adb shell locksettings set-pin 1234`, `adb reboot`, wait for `sys.boot_completed`; `dumpsys user` says
      `RUNNING_LOCKED`. Within a minute `logcat`: `Sukrara.monitor: start (LockedBoot): Started`; lock screen: the
      glucose notification with the value and *Monitoring before unlock* (public, silent; `dumpsys notification
      --noredact`: id 3 on `status`); a new reading every minute; no `FATAL`.
- [ ] Still locked, when the curve reaches 69: *Low glucose* rings (`alert.low`, `RingtonePlayer` plays
      `content://app.mauri.sukrara.alertsound/low`); its buttons and the swipe work on the lock screen.
- [ ] `adb root`: `/data/user_de/0/app.mauri.sukrara/files/locked-readings.csv` grows a line a minute.
- [ ] Unlock (`input keyevent 82`, swipe up, `input text 1234`, Enter): id 3 goes at once, the same process and service
      go on (`dumpsys activity services`: the service's `createTime` from before the unlock), `locked-readings.csv` is
      gone, `start (Boot): Started` after the boot broadcast. Pull `databases/sukrara.db` (`adb root`): one reading a
      minute across the restart and the locked minutes, no gap, nothing twice.
- [ ] A follower's phone (or `source.source` Juggluco): the old path. Lock screen: *Unlock to resume monitoring*;
      `dumpsys alarm`: `lockedboot.RING` at the last reading + *No data*'s minutes. Ring it now: `adb root`, `adb shell
      am broadcast -n app.mauri.sukrara/.monitor.lockedboot.LockedBootReceiver -a app.mauri.sukrara.lockedboot.RING`:
      id 3 moves to `alert_alarm.no_data` and plays; unlocking clears it and monitoring starts. With a sensor that ends 10 min
      after the restart (#362): the alarm is there all the same, rings once, and `dumpsys alarm` has no next one.
- [ ] Phone (the owner): after a restart without unlocking (an OS update at night, or restart by hand and leave it
      locked), the lock screen shows the value and *Monitoring before unlock*, a Libre 3 reading arrives each minute,
      alerts ring; after unlocking the history has those minutes and followers catch up. The Bluetooth link to a Libre 3
      before the first unlock is verified only on a real phone.

### A phone in trouble (Android, #315; emulator with root, the debug build, a source running and a widget placed)

Each: `adb logcat -b crash -c`, do it, open the app twice. No crash, home shows the glucose, the service runs
(`dumpsys activity services app.mauri.sukrara`: `isForeground=true`), a low still rings, the widget shows the value and
a tap on it opens its dialog.
- [ ] A full phone: `dd if=/dev/zero of=/data/local/fill bs=1048576` until it fails, force stop, open: *Your phone's storage
      is full* → *Free up space* opens Android's page. Delete the file: the banner goes within half a minute, without a
      restart, and the readings since then are in the history.
- [ ] The same full phone, with LibreLinkUp's fake reading someone else, months of history, sharing set up and a follower (#402;
      leave about 100 KB free, so that settings are saved and the delete fails): Settings › Source → your own sensor, *Delete and
      continue* → home says *The earlier history is still on this phone* within half a minute, your glucose shows and rings, the
      follower gets nothing. Log a treatment, restart the app: the same. Delete the file: within 2 minutes the banner goes, the
      follower gets your glucose and that treatment, and none of the other person's.
- [ ] The same full phone: open a treatment from home's list, change it, *Save* → *Treatment not saved. Try again.* with the
      change still in the sheet; its bin → *Treatment not deleted. Try again.*; swipe a row → the same words below, the row
      is still there. Delete the file, *Save* → *Changed: …*.
- [ ] A damaged history: force stop, write random bytes over some pages in the middle of `databases/sukrara.db` (its `-wal`
      deleted), open: *Some saved data was damaged* → Review says how many entries came back; the older days are there.
- [ ] The same with the copy shut: after the damage is found, force stop, `chmod 000 databases/sukrara.db.corrupt-*-owed`, open: the
      older days are missing; `chmod 600` it → they are back within 5 minutes, or at once at the next start.
- [ ] The same on a phone that follows, *Stop following* with *Keep it* while the copy is shut, then `chmod 600`: the days they had sent are
      back, and their entries can be neither edited nor deleted.
- [ ] A damaged version number: force stop, `printf '\x5a' | dd of=databases/sukrara.db bs=1 seek=63 conv=notrunc`, open: *Some saved data
      was damaged*, and every day and entry is there.
- [ ] The same, then Settings › Source → someone else's right after opening: nothing of the first person comes back, also after a
      restart; `databases/` has no `.corrupt-` file.
- [ ] Stop the service (`am stopservice`, root) with Sukrara in the background, open it from Recents: the service runs at once.
- [ ] Damaged settings, state files (`files/state/`, `datastore/`), `pump.db`, `no_backup/androidx.work.workdb` and Glance's
      `files/datastore/GlanceAppWidgetManager-*`, one at a time, then with the phone full too.
- [ ] Both `source.json` and `source-backup.json` damaged (device-protected `files/state/`), MiniMed or Nightscout the source, the
      phone restarted and the app not opened: *Sukrara isn't monitoring* comes; a tap opens setup, which says why; choose the
      source again → the notification goes, the glucose is back, the history was never gone.
- [ ] A pump row from the year 2000: `sqlite3 pump.db "insert into delivery(source,start,kind,why)
      values('minimed',946684800,'suspended','low')"`: opens at once, memory stays low.
- [ ] `adb shell am crash app.mauri.sukrara`: monitoring is back by itself within a minute; `files/crash/crash-*.txt`
      (device-protected) has the crash.

## Q8b Alerts on a Pebble

A Pebble paired with Pebble's own app or Gravel, that app with *notification access* and its default settings; no Wear OS or Samsung watch app on
the phone. A follower or synthetic data, never a made-up low on a phone somebody relies on.

- [ ] Settings › Alerts: *Separate alert notifications* says "A watch app is on this phone: turn this on so your watch gets the alerts"; turned on, a
      test alert reaches the watch.
- [ ] A low of 20 minutes that moves (*Low* repeats every 5 min): the watch buzzes once for each ring of the phone and has one *Low* only; in
      between, the phone's notification follows the glucose and the watch doesn't buzz. Count both. The same on a flat low.
- [ ] On the watch: *Mute 30 min*, *Mute 1 h* and *Remind less*, none of which offers "Ok, Yes, No". *Mute 30 min*: the watch says "Muted", the alert
      leaves it without another buzz, and *Lows muted* with **Unmute** is on the phone. *Dismiss*: gone on the phone too, back at the next ring.
- [ ] Back in range, muted on the phone, swiped away on the phone: each takes it off the watch.
- [ ] Out of reach over a ring, then back: the next ring arrives.
- [ ] The same with Gadgetbridge (any watch), the phone's screen off (with it on Gadgetbridge sends nothing, unless told to): one buzz for each ring.
- [ ] Two alerts on one reading (*Low* and *Falling fast*), a few times: both are up on the phone and on the watch.
- [ ] A Wear OS watch, when one is paired: does an alert posted again with `FLAG_LOCAL_ONLY` stay on it? (docs/36 §15.3)

## Q9 Translations

- [ ] Every new key in `values/strings.xml` and `values-es/strings.xml` (the checks and StringsParityTest enforce
      the keys; a person checks the wording: Spain Spanish, hidratos, insulina rápida / lenta).
- [ ] Spanish UI on the emulator for each changed screen; long Spanish strings don't clip in widgets or the card.

## Q10 Release build

### Release smoke (emulator)

`tools/release/android-smoke.sh` (`--final` for the release gate: every WARN becomes a FAIL) does the cheap part on
its own AVD `release_smoke` (API 37, port 5600; it refuses anything that isn't an emulator): signed release build →
`verify-apk.sh` → fresh install → the app launches, renders,
survives an activity recreation (saved state) → 3 min watch + a 3 h clock jump with no alert (no sensor) → a walk
of every screen up to two taps from home (`tools/release/ui-walk.py`: taps each labelled control, the app must
survive it; the app's data is cleared before each path, so every path starts from the same fresh home) → the app's logcat has no crash and no R8 / JNA / UniFFI / serialization / Room error. Output in
`$TMPDIR/sukrara-smoke.*` (the walk's screenshots in `walk/`).

- [ ] The smoke exits 0 (`--final` before a release). Look at its screenshots, the walk's too.
- [ ] `verify-apk.sh` FAILs on the debug APK (signer, debuggable, debug receiver, no R8 marker): the checks bite.
- [ ] A release build without Juggluco (`-Psukrara.juggluco=/nonexistent`) or without the key
  (`SUKRARA_KEYSTORE=/nonexistent`) stops in `verifyJuggluco` / `verifyReleaseSigning`.
- [ ] By hand on the emulator release build: the screens deeper than the walk's two taps that the change touched
  (a settings page's own pages, setup's later steps, a sensor's pairing) — R8 breaks screens nothing opens.
- [ ] Not checkable on an emulator (phone, by the owner): the Live Update chip on the status bar with a real sensor,
  the NFC tag chooser and the `https://sukrara.mauri.app/join` App Link.
- [ ] The version in `apps/android/VERSION` matches what the release notes say (`apps/android/CHANGELOG.md`).
- [ ] The release notes list every pre-release library `android-release.sh` printed (`tools/check/allow.json`
  `prerelease_ok`), each with its reason.

### Google Play build (emulator)

`tools/release/play-bundle.sh` builds and checks the bundle (docs/20-publishing.md › Flavors). Then, on an emulator
(never the owner's phone: the Play build would replace the GitHub one), install bundletool's universal APK
(`bundletool build-apks --mode=universal`, or `apps/android/app/build/outputs/apk/play/release/app-play-release.apk`)
over nothing:

- [ ] `play-bundle.sh` exits 0 with bundletool (`$BUNDLETOOL`), and `verify-apk.sh --play` FAILs on the full flavor's
  APK (the updater's classes, receiver and `REQUEST_INSTALL_PACKAGES`): the Play check bites.
- [ ] Settings › About: *<version> · Google Play version* (`apps/android/VERSION`), *About the versions* (opens
  sukrara.mauri.app/android/#versions, the *Versions* section), *Sukrara on other devices*, *Report a problem*, *Source code*,
  *Privacy policy* (opens sukrara.mauri.app/privacy); no update rows, no *Updates* switches, no disabled row,
  nothing that says to install another version. Searching "check again" or "install updates" finds nothing;
  "versions" finds *About the versions*. Android's Settings › Apps › Sukrara › Notifications has no *App updates*
  channel, and *Install unknown apps* doesn't list Sukrara.
- [ ] The same app as the GitHub build otherwise: Settings › Status bar has *Status bar text* (searching "root" finds its
  rows) and setup has the *Root* step; a fresh install's alert checklist has no *Alarms and reminders* item (`USE_EXACT_ALARM` is granted at
  install).
- [ ] The GitHub build's About says *<version> · GitHub version* with the same *About the versions* link and its update
  rows.
- [ ] In both builds and languages, search Settings for each other platform on the website. Each result opens
  About at the matching row. One row per platform, including one each for Garmin and Pebble. Tap it, check the
  browser opens that platform’s page without starting a download, then go Back. Repeat with an offline update check.
- [ ] TalkBack reads the About rows with their summaries.
- [ ] Development and release builds (docs/FEATURES.md › Development and release builds): after `tools/install.sh
  phone`, About says *Development build · <version> + <n> commits · <commit> · <date>* (the commit install.sh printed),
  in Spanish *Versión de desarrollo · …*; the update check offers no release with the same version (*Up to date*).
  The GitHub release's APK and the Google Play build say *<version> · GitHub version* / *· Google Play version*.

## Q11 Sensor reminders and countdowns

- [ ] Emulator (wearer): `SYNTHETIC --ez on true --ei endsInMin 300` → the end countdown in the shade (bar, timer);
      with Settings › Status bar › *Notification icon* chosen the status bar chip shows the timer. A reminder set in
      Settings › Sensor end for a minute ahead → it shows then ("Sensor ends today at …"). `--ei endsInMin 2`, the
      shade open over the end → from a minute before it no timer and the chip `1m`, never a time below zero (the same
      with `--ei warmupMin 2`); then the countdown is *Sensor past its end since …*, its bar indeterminate, no timer, the
      chip `−1m` (#343); no *Sensor ended* while readings come. Swiped: it stays away, and home's *Show countdown* brings it back. Settings ›
      Sensor says *1 min past its end* in the card's red and *Since …*, Settings › Sensor end *Past its end since …*; the
      quick tile and the root status bar show the value alone. *Forget this sensor* or another source: the live update
      goes at once and no *Sensor ended* follows.
- [ ] Readings that stop past the end (#343; emulator): `SYNTHETIC --ez on true --ez frozen true --ei endsInMin 1` → a
      minute later past its end; 15 min after its last reading *Sensor ended* (also asleep, `cmd deviceidle force-idle`; home then
      no longer says *Sensor … past its end* lower down, #362), on
      the card, in the notification and in Settings › Sensor at the same time.
- [ ] *Sensor ended* where another device reads the sensor (#343; two emulators over a local relay, and a Mac): the wearer's
      sensor stops past its end → 15 min after its last reading the follower's phone and the Mac say *Sensor ended* with
      *No data*'s sound (*Like an alarm* on: at alarm volume, full screen on a locked Android phone, through a Focus the Mac may
      pass; *No data* off: without sound), *No data* stays quiet, nothing repeats, it stays until it is swiped away. Readings back
      for 5 min and gone again: it comes back without sound. Back for 20 min and gone again: it rings again. Back for more than an
      hour and gone again: *No data* rings after 20 min, with no *Sensor ended*. The follower's phone off from before the end until
      13 h after it: it rings 15 min after Sukrara opens. The follower offline instead: *No readings · The last sensor
      known reached its end…* on the phone, the glucose notification beside it *No readings since …* (#369), *No data* on the Mac.
      *Night alerts* on with *No data* off in them, the night's end in 20 min, and the readings stopped (#362): *Sensor ended* without
      sound, and it rings when the night ends; swiped away before, it doesn't.
      Shown without sound, then `adb reboot` and the phone left locked: *No data · unlock your phone* when the night ends.
      Settings › Alerts › *Sensor ended* off → it asks first; *Turn off* → nothing. The wearer's own phone has no such row.
- [ ] A start past the end never says *Sensor ended* (#343; emulator, a sensor past its end that sends): force-stop and open
      Sukrara, `adb reboot`, Settings › Source to another source and back after 20 min: no *Sensor ended* on the card, in a
      notice or on a follower before the first reading; without one, 15 min later. Mac: the same after quitting and
      opening, and after waking it.
- [ ] `SYNTHETIC --ez on true --ei warmupMin 20` → the warm-up countdown (bar filling, chip timer) in the glucose
      notification: **one** Sukrara notification (#344, `dumpsys notification`: id 1 alone), with every *Glucose in the
      status bar*; at its end the first reading → the glucose and "Sensor ready". `--ei warmupMin 2 --ei lateMin 20` →
      *Waiting for the first reading* without a timer, then, 15 min later, no countdown and the same words. Swiped, and with
      *Warm-up countdown* off: the words, no bar; home's *Show countdown* brings it back. The *Glucose* channel off in
      Android: the countdown is its own notification, and moves back when it is on again.
      *Forget this sensor* during it, and another source chosen during it: no countdown is left, also a minute later.
- [ ] Swipe the countdown away: it doesn't come back for that sensor (also after the app restarts).
- [ ] Settings → Sensor → Sensor end: add / edit / delete a reminder (the sheet: *Days before* with − and + and the time, *Hours before* with one wheel and its keyboard; the bin, then *Undo*), countdown hours,
      both switches; the card's countdown ring follows the hours. Spanish texts.
- [ ] Follower role: none of these notifications.

## Q12 Sensor scan

- [ ] Unit tests first: `Libre3NfcTest` (commands, answers, receiver ID, `chipGate`), `PatchStateTest`.
- [ ] Unit tests: `NewSensorFlowTest` (steps after the tap, home button). Every stage: `SensorGallery` (JVM, light
      and dark, font 1× and 2×, some in Spanish; no debug command forces a stage). Emulator: home's button filled
      after `SYNTHETIC --ei endsInMin 0`, tonal with `--ei endsInMin 600`, gone otherwise.
- [ ] Your sensor still works (#375; emulator with a sensor that gives readings, or `SensorGallery` *still-working*): *Pair new
      sensor* → a family → *Your sensor still gives readings*, when it ends, *Wait* (leaves, readings go on) and *Pair
      now* (goes on, not asked again on coming back from settings). After it ended or *Forget this sensor*: not asked.
- [ ] Two sensors in Juggluco (#374; a real change with both on, Android and Mac): the line keeps to one sensor, no jump
      of the arrow; Settings › Sensor (Mac: Source) names both, *Use the other now* changes within a minute and offers the
      way back. When the first stops, the other's readings come 14 min later: no *No data*, no *Sensor ended*, no jump.
- [ ] Drawings (#315): *Which sensor?* shows each family's own; Settings › Sensor's top the one Sukrara reads, with the
      time left, the name, the end and *Pair new sensor*. With a Nightscout site (or Juggluco, MiniMed) it is the plain
      one, *Your sensor*; *Choose sensor* › Dexcom G7 shows its drawing and name and *Lasts* says 10 days; *Another
      sensor* goes back to the plain one. Its search opens over the page in its round box (as Settings' own and *Add infusion
      set*'s), and a choice there puts it back. The same drawing on the start's sheet, Sensor end and *Sensor ready*. Light and dark: the white discs stand out from the row. *Hold your phone to
      the sensor*: the disc's round window is near its edge, as a Libre 3's.
- [ ] Settings → Glucose source (one page): header with the sensor (family, red *Untested* tag when unverified, serial,
      dates, status) and *Pair new sensor*; *Read glucose from*: *This phone* (named family) / *Juggluco* (from
      Juggluco to *This phone* asks first, then the New sensor screen); *Sensor*: open on scan, *Forget this sensor*.
      Settings search finds *Pair new sensor*, *This phone*, *Juggluco*, *Forget this sensor*.
- [ ] Phone, the user does the tap, home → *Pair new sensor* (or Settings → Glucose source → *Pair new
      sensor*): the circle sits on the phone's real NFC spot; the tap vibrates, then *Pairing* ticks its steps and
      ends in the warm-up countdown (new) or *Sensor ready* (taken over). With Sukrara closed, a tap opens the New
      sensor screen and uses that tap. Libre 3 / 3 Plus: starts or takes over;
      `adb logcat -s Sukrara.nfc Sukrara.direct` shows the patch info and the pairing. A Libre 1 / 2 / 2 Plus (or any
      other NfcV tag) shows *Libre 2 sensors aren't supported* / *Not supported*, and logcat shows
      `Libre 1/2 chip: not supported, nothing sent` with no command lines.
- [ ] The sensor scanned again after *No data* rang (#416; by hand only if it happens, the rule itself is `NoDataAfterChangeTest`): it goes from
      the shade at the scan without a sound, and comes 20 min after the scan if the sensor stays silent, not at its hour. Muted before
      the scan it stays muted.
- [ ] A new Libre 3 without a known LibreView receiver ID: *Sign in to LibreView*, nothing sent; after the
      sign-in the next tap starts it (logcat `patch info … state=1`, then the pairing).
- [ ] Issue #177, one LibreView account (emulator, a throwaway LibreView account, never the owner's): sign in once
      in setup's sensor step; Settings › Sensor shows *Signed in as* with the email and opens the same screen; Share
      with apps › LibreView shows the email under *Account*, turning the upload on asks nothing and the status moves
      on by itself (or says another device uploads: *Take over* / *Cancel*). *Sign out* on the account screen asks
      first, then Settings › Sensor says *Sign in to LibreView*, the upload says *Sign in to LibreView first*, and the
      next new sensor asks to sign in. `adb logcat | grep -i <the password>` finds nothing.
- [ ] One sensor, two phones (only with the owner, their own account; the rule itself is `LibreViewTwoPhonesTest`): a Libre 3
      goes to another phone that uploads, and back; the page says that another device uploads → *Take over* → what waits is offered
      right there as *Send earlier glucose*. The day after, LibreView's *Download glucose data*: each 5 minutes once.
- [ ] **Libre 3 unchanged by the brand step** (investigation 23): the screen opens on *Which sensor are you
      starting?* with *FreeStyle Libre 3 / 3 Plus* selected; tapping the sensor right there starts the scan (no
      *Continue* needed); *Continue* → the same NFC flow as before; no *Untested* tag, no confirmation, no banner on
      home. After the install, `adb logcat -s Sukrara.direct Sukrara.scan` shows the usual Libre 3 connection by
      address and **no `Sukrara.scan` line at all**; readings keep arriving every minute.
- [ ] Untested families (emulator, no sensor needed; no debug command forces a stage: home → *Pair new sensor* →
      *Which sensor are you starting?*): every brand but the Libre 3 has the *Untested* tag (a red label, no icon;
      TalkBack "untested with real sensors"); *Continue* with an untested family goes to the flow's next page,
      *Untested with real sensors* (red, `NewSensorStep.ConfirmUntested`), whose *Continue anyway (10)* … *(1)* counts
      down with the button disabled, then *Continue anyway* → the family's setup; *Cancel* and back go back to the
      brand step; opening the page again restarts the count; the Libre 3 never asks. *Pair* is disabled until a typed
      id is valid. Light and dark, English and Spanish. Unit tests: `NewSensorMachineTest` (the untested page and its
      wait), the driver tests (`G7DriverTest`, `G6DriverTest`, `SmartGuideDriverTest`, `AidexXDriverTest`, `CrcTest`).
- [ ] Untested banner (after pairing an untested family through the New sensor flow above, no sensor needed; no
      debug command fakes a family) → home shows *Dexcom G7 / ONE+
      support is untested. Tell us how it works.* directly under the graph, no close button, not red; *Send feedback*
      opens github.com/…/issues/new with the sensor-feedback form pre-filled with the sensor, the Sukrara and Android
      versions and the phone model only (`SensorFeedbackTest`); back on a Libre 3 → gone; a follower never shows it.
- [ ] Untested family, outputs: with that sensor, Settings → Share with apps → *Apps on this phone*
      starts with *Paused: Dexcom G7 / ONE+ support is untested* and `adb logcat -s Sukrara.broadcast` stays silent for
      readings tagged with an untested family; a Libre 3 → the line is gone and the allowed apps get readings again.
      Unit tests: `BroadcastPayloadsTest` (no broadcast without a verified label), `SensorOutputsTest` (Health
      Connect, Tidepool, Nightscout, phone APIs, CSV), `LibreViewUploaderTest`.
- [ ] Other reader apps (emulator; install a stand-in APK under a reader's package, e.g. `tk.glucodata`): *Pair new
      sensor* → Libre 3 → *Stop the other app first* with *Force-stop <its name>*; *Open App info* → Force stop → Back:
      the row ticks in place (haptic, TalkBack announces it) and *Continue* turns filled; not stopped: *Continue anyway*
      quiet and outlined, it goes on. Uninstalled / nothing installed: no page. Dexcom G6: only Juggluco / xDrip+ rows;
      G7: none. *Keep it in Sukrara*: one row per installed reader, the same rows.

## Q13 Sensor end in calendar

- [ ] Phone with a real sensor (the synthetic sensor has no serial, so it gets no event; `SensorCalendarPlanTest`
      covers the plan): Settings → Sensor end → "Sensor end in calendar" on: the
      permission dialog; Allow → "On · Sukrara (this phone only)"; Don't allow → stays off with the reason.
- [ ] `adb shell content query --uri content://com.android.calendar/events --projection title:dtstart` lists one
      "Sensor ends" event at the sensor's end; a new sensor moves the future event to it (the old future one is removed); restart the app → still one event per sensor.
- [ ] A calendar app on the device shows the "Sukrara" calendar in the brand colour (if the image has one).
- [ ] Off → the Sukrara calendar is gone (`content query --uri content://com.android.calendar/calendars`).
- [ ] Picking a Google calendar (needs a signed-in account): the event appears on another device after sync and goes
      away again when the setting is turned off.

## Q14 Apps on this phone and Health Connect

- [ ] Emulator (wearer, debug = synthetic glucose) with GlucoDataHandler installed: Settings → Share with apps lists
      it under *Apps on this phone* with its own icon, switch **off**; `adb logcat -s Sukrara.broadcast` stays silent.
- [ ] Switch on → each minute `→ de.michelinside.glucodatahandler 3`; GDH (`logcat | grep GDH`) logs
      `XDripBroadcastReceiver … SourceInfo => Libre3` and `Glucodata received from XDRIP`, and shows the value.
- [ ] A new real sensor (phone; the synthetic one has no serial): the next minute sends 4 (SENSOR_ACTIVATE), GDH
      `setSensorStartTime`.
- [ ] Source → Juggluco: the app switches are greyed with "Only while Sukrara reads the sensor itself"; nothing sent.
- [ ] Follower role: the page has neither group.
- [ ] Health Connect on → Health Connect's own sheet; Don't allow → stays off with "needs access in Health Connect";
      Allow → `Sukrara.health backfill N`, Health Connect → Blood glucose lists Sukrara entries, one per minute.
- [ ] Off → On again: the `wrote …` ids repeat the first run's ids; still one entry per minute in Health Connect.
- [ ] Spanish: the two groups and summaries are translated.
- [ ] Icons: open Settings → Apps → All apps beside Share with apps. GlucoDataHandler (adaptive), xDrip+ (legacy) and
      Health Connect have the same size, shape and shadow in both; LibreView, Nightscout (switch and upload row) and
      Juggluco (Glucose source, with Juggluco not installed) show their logos at that size; Tidepool shows the
      cloud symbol. Same in dark theme.
- [ ] Garmin Connect (or a stub app with package `com.garmin.android.apps.connectmobile`) installed: it appears under
      *Apps on this phone* with "Reads your glucose through the xDrip+ server"; its switch turns the xDrip+ server
      on/off, and the server row says "read by Garmin Connect". Without any receiver or Garmin app the group says
      "… Garmin watches read the xDrip+ server below."

## Q15 Data export

- [ ] Glucose report, 90 days (emulator wearer, debug: `SYNTHETIC --ez on true --ei history 90` fills 90 days, then
      reopen the app; `--ei history 40` after *Clear storage* for 40): home's report card *1d* *7d* *14d* *30d* *90d* fit on one row (also
      with the largest font), *90d* counts the quarter (the numbers fade for a moment while it counts, never a frozen
      frame: scroll home meanwhile), 40 days in 90 show *Readings cover only 44 % of this period…*; TalkBack reads
      *90 days*. Back to *14d*: the 14 days' numbers. Rotate: the period stays; leave home and come back: 14 days again.
- [ ] The coverage note at each loudness (emulator: `SYNTHETIC --ez on true --ei history 14|40|58|81` after *Clear
      storage*; Mac: `report-90-cover14|40|58|81-*.png`): 81 of 90 days no note; 58 (64 %) the quiet grey *Readings
      cover 64 % of this period*; 40 (44 %) *Only 44 % of this period has readings* in the text's colour with the
      mark; 14 (16 %) *Too little data* / *16 % has readings · goals not marked* on its own background (Android's
      notice card, the Mac's notice surface) and the goals grey without a check. Each note one short line (Spanish too). Dark mode readable; TalkBack / VoiceOver read the note once, then each goal without *met*
      on the strongest. A 90-day ring (Settings › Metrics, main metric 90 days) shows the quarter's share, not the
      month's, on home, a widget and the notification (Mac: menu bar, panel, widget).
- [ ] Mac Glucose Report (`sukrara-snap windows <dir>` → `report-90-*.png`, `report-90-month-*.png`; or a Nightscout
      site with *Bring Back 90 Days*): *90 days* in the segmented control (Spanish *90 días* fits), the period is
      remembered across launches, a month of data in 90 days shows the 70 % notice, *Export CSV…* on 90 days starts on
      *All time*. The panel's chart still zooms out to 31 days at most.
- [ ] Emulator (wearer, debug = synthetic glucose): Settings → Export data; the count updates when the period changes;
      This sensor shows only when the current sensor is known (`Exporter.currentSensor`).
- [ ] *Save file*: the system picker suggests `sukrara-glucose-<from>-to-<to>.csv`; saving shows "File saved";
      `adb shell cat` the file (or open it in Files): line 1 `Glucose Data,…`, 5-minute rows, treatments with
      `Entered By`; a pen treatment has its priming in `Primed Insulin (units)` (`1.5`, `0.0` without), typed treatments leave it empty.
- [ ] *Share*: the share sheet shows the CSV (a preview line with the file name, no person's name); sending it to an
      app (Drive, Gmail, Files) attaches the file.
- [ ] Follower (`small_phone`): the same page reads "already on this phone" and exports what it received.
- [ ] Mac: Glucose Report › Report › *Export CSV…*: the save panel suggests the same name for the report's period; the
      file opens in Numbers.
- [ ] Import check (optional): `poc/spikes/export-fixtures/tidepool-check` runs Tidepool Uploader's LibreView driver on a
      file and prints the records it would upload.
- [ ] Damaged database (emulator wearer, debug build; never a phone; `DatabaseSchemaTest` covers the same on the JVM):
      with some history, `adb shell am force-stop app.mauri.sukrara`, then `adb shell run-as app.mauri.sukrara sh -c
      'head -c 8192 /dev/urandom > databases/sukrara.db; rm -f databases/sukrara.db-wal databases/sukrara.db-shm'`.
      Open the app: no crash, an empty history that `SYNTHETIC` readings fill again, home's *Some saved data was
      damaged* banner → *Damaged data* lists the database, and `adb shell run-as app.mauri.sukrara ls databases/` shows
      the kept `sukrara.db.corrupt-<time>` beside the new file.

## Q16 Tidepool upload

Use a test Tidepool account (or a real one only with synthetic emulator data you delete afterwards: Tidepool web →
the data set's device → delete, or the end-to-end test below). Never switch it on on the user's phone for a test.

- [ ] No device first: `TIDEPOOL_E2E_EMAIL=… TIDEPOOL_E2E_PASSWORD_FILE=<gitignored file> TIDEPOOL_E2E_LEDGER=<gitignored
      file> ./gradlew :app:testFullDebugUnitTest --tests '*TidepoolLiveTest*'` passes: it uploads a synthetic night across
      a DST change into its own data set, checks dedupe / edit / delete / notes, deletes everything and checks that
      nothing is left (`[tidepool-e2e] left: data=0 … e2e data sets=0 notes=0` in the test's output). Each run leaves one
      empty deleted upload record (Tidepool's tombstone; the API can't remove it), so run it only when needed.
- [ ] Emulator (wearer, debug = synthetic glucose): Settings → Share with apps → Tidepool: account *Not signed in*,
      main switch greyed. Wrong password → "Tidepool didn't accept this email and password", dialog stays.
- [ ] Sign in → the account row shows the email; nothing uploads until *Upload to Tidepool* is on. On → `adb logcat -s
      Sukrara.tidepool` shows `uploaded N readings …`; status "Up to date · last upload …"; Tidepool web shows the
      readings (one per 5 minutes) under a *Sukrara* device.
- [ ] Add carbs and rapid insulin in the app, then edit and delete one in the app: Tidepool web follows within a
      cycle (one food / insulin each, the deleted one gone); a note on its own shows as a Tidepool note.
- [ ] Airplane mode for 15 min → status "Will retry · …"; back online → the gap is filled (no missing 5-minute slots).
- [ ] Follower (`small_phone`): the page has *Upload the person you follow*, off; status "Waiting for your choice
      below" and no upload in the log until it's on.
- [ ] Sign out → account *Not signed in*, main switch off; the data stays on Tidepool.
- [ ] Spanish: every row, summary, dialog and status is translated.

## Q17 Nightscout upload

Only a local, throwaway Nightscout with synthetic data (`poc/spikes/nightscout-upload/verify/nightscout.sh up`; `down`
afterwards). Never a hosted site, never the user's phone.

- [ ] No device first: with the site up, `NS_E2E_URL=http://localhost:1337 NS_E2E_SECRET=… NS_E2E_TOKEN=…
      NS_E2E_READ_TOKEN=… ./gradlew :app:testFullDebugUnitTest --tests '*NightscoutLiveTest*'` passes (30 days in, a late
      gap filled, 0 gaps / 0 duplicates, treatments, both sensor events, battery, v3 edit + move + delete), then
      `poc/spikes/nightscout-upload` `cli check` (24/24) and `followers/run.sh` pass against the same site.
- [ ] Emulator (wearer, debug = synthetic glucose; `adb reverse tcp:1337 tcp:1337`): Settings → Share with apps →
      Nightscout → *Nightscout upload*: *Not set up*, main switch greyed. A follower has no such row.
- [ ] Site dialog: `http://my.ns.example` and `http://192.168.1.20:1337` (https only, the home network too) → "Use
      https:// … Let's Encrypt and Tailscale give one free", *Save* disabled; a self-signed site on the Mac
      (`openssl req -x509 -newkey rsa:2048 -nodes -subj /CN=localhost -days 1 -keyout k.pem -out c.pem`, `openssl
      s_server -accept 8443 -cert c.pem -key k.pem -www`, `adb reverse tcp:8443 tcp:8443`) → `https://localhost:8443`
      *Test* → "Couldn't connect. The site's certificate isn't trusted: … Let's Encrypt, Tailscale … reverse proxy …"
      (Spanish too); `http://localhost:1337` + the access token → *Test* shows "Connected · Nightscout 15.0.8"; a wrong
      token → "The site refused the token or secret". *Save*.
- [ ] Main switch on → `adb logcat -s Sukrara.nightscout` shows `sent N`; status "Up to date · last upload …"; the site
      shows the last 30 days, the treatments, SAGE and the phone battery. A new reading is on the site within seconds.
- [ ] Add carbs, edit the amount, move it, delete it: the site follows (1 → 1 → 0 documents). Long-acting 14u: the
      site's IOB doesn't change.
- [ ] Stop the container for a few minutes → "Will retry · …"; start it → the gap fills, no duplicates.
- [ ] Post an entry from another device (see `verify/roles-and-conflict.sh`) → status "Paused: another app (…) is
      uploading to this site" with *Upload anyway*; tap it → uploads resume.
- [ ] Wrong token saved → "The site refused the token or secret: change it", nothing more is sent until it is changed.
- [ ] `adb logcat` while uploading: no token, secret or JWT in clear. Spanish: every row, dialog and status translated.

## Q26 Trend arrow

- Android (emulator, debug synthetic source): Settings › Readings › *Trend arrow*: *Your data* shows the home card's value
  and arrow, with the rate and where it comes from; pick each calculation and look: the arrow on top follows, the Readings
  row's summary too. *Same as your sensor's app* on: both groups greyed with *By your sensor* and *45° steps* picked, a tap
  says why; off: the earlier choices are back. With a MiniMed (`tools/minimed-fake`) it is *Same as your pump*, already
  on, and the arrows are the pump's. A source without a rate: the parent is greyed with its reason; turned on before, the
  arrow stays (the last readings') and it can be turned off. With the
  synthetic source rising and falling, the home card's arrow turns smoothly between readings (not in 45° steps), the
  glucose notification's title arrow, the alert text and the status bar agree with it.
- *By your sensor*: every arrow goes back to the sensor's own rate at once; *Balanced* again: back.
- *Number of arrows* with the source rising and falling fast: one, two and three arrows as big as *Precise
  angle*'s, tips touching, on the home card (three beside two slots: narrower tips, same length, the number doesn't
  shrink), the widgets, the notification, the status bar icon and the Mac's menu bar.
- A follower mirroring the wearer: the page is read-only with the *Settings from* note; the wearer's change reaches it.
- TalkBack / VoiceOver: the preview reads as one sentence (value, trend word, where it came from); the choices as radio
  buttons with their lines.
- Mac: Settings › General › *Trend arrow*: the same choices and preview; the menu bar arrow follows the choice.

## Q18 Settings: numbers, Settings from, metrics

Emulator (`medium_phone` wearer, `small_phone` follower; debug = synthetic glucose) and a Mac test build with
throwaway data. Schema: `contracts/settings/settings.json`; `tools/check/run.sh` covers the rest.

- [ ] Settings › Import and export › *Import settings*, a file with other alert levels: *Review alert levels* says that changes
      are saved when you confirm; after *Confirm levels*, and after *Cancel*, *N settings imported*, once. *Reset all settings*: *Settings
      reset* the same way.
- [ ] Settings search (Android, #181), light and dark, English and Spanish: the pill opens the full-screen search with
      the recent searches; *night* lists *Night alerts* once (Alerts), opening it shows Alerts › Night alerts and Back
      walks up through Alerts to Settings; *battery*, *vary*, *garmin* open Alert reliability, Alerts, Share with apps
      scrolled to the row, which flashes; each result has its section's icon and where it is in the accent colour.
- [ ] Settings sections (#205, docs/35 §7), light and dark, English and Spanish, wearer and follower: the start page
      reads [Alerts · Alert reliability] [Settings from · Readings (drop) · Graph · Metrics] [Status bar · Lock screen]
      [Sensor · Insulin pens · Insulin pump · Infusion set] [Sharing · Share with apps · Backup · Import and export]
      [Advanced · Guides (open book) · Help and feedback · About]; without NFC, and following someone, *Insulin pens* is greyed
      with why and still opens. Source, Insulin pump and Infusion set say what is in use now, the pump with its data's age.
      Sensor › *Sensor end* (chequered flag) opens its page, also with no sensor paired; Back returns to Sensor, also from the
      search (*sensor end*, *reminder*, *countdown*). *Guides* shows one big card, its cover from edge to edge, in light and dark (TalkBack reads only the title and what it teaches); it opens
      *Graph and metrics*, Back returns to Guides. Each page's title is its row's. Search *ranges*, *mmol*, *rings*, *gmi*, *export*, *settings
      file*, *margin*: each finds the page the row moved to and flashes the row. Alerts › *Fine-tuning* holds the waits
      and the notification buttons (*Reset fine-tuning* asks first). Falling fast's *Trend arrow* row and Readings ›
      Trend arrow show the same choice and change each other. Change *Bedtime* in Sensor end: Night alerts › *Starts*
      shows it (and back). Sensor end's *Sensor time left* rows and Graph's change each other. Every *See also*
      row opens its page and Back returns: Alerts ↔ Alert reliability, Alerts ↔ Readings, Time in range ring → Readings, Graph's
      *Ranges* → Readings, Sensor end → Sensor, Night alerts → Sensor end (wearer), and Sharing / Share with apps /
      Backup / Import and export link the other three (no Backup on a follower). TalkBack reads every link row.
- [ ] What is greyed says why (#315, docs/SETTINGS.md §2), both apps, light and dark, English and Spanish, font size 1× and
      2×, TalkBack and VoiceOver on once each. Turn off in turn: all alerts, one alert, night alerts, the last treatment, the
      lock screen widget, the daily update check; open Nightscout and LibreView signed out; follow someone. On each page every
      greyed thing has one written reason at most, above it or on it; a tap says it (Android a snackbar, in a dialog a toast;
      Mac a popover, and the help tag on hover); a row with a page opens it. TalkBack: name, reason, *disabled*, and a double
      tap says it too. Then *Save* with nothing typed (a treatment, a name, the site's address, a custom set) or a later
      time (a set change, a sensor's start), and setup's *Continue* without a set: the tap says what is missing.
- [ ] A switch with its own options (owner 2026-11-14), light and dark, English and Spanish, wearer and follower: no
      row anywhere appears or disappears under a switch. Alerts › *Automatic mute*: four two-target rows (switch + summary
      *For 1 h* / *Back in range within 20 min* / *Off*); the switch toggles without opening, the row opens the rule's
      page (*Use this automatic mute*, its length greyed while off, what it does); search *how long* / *back in range
      within* opens the rule's page with the row flashed, Back walks up through Alerts. Sharing › *Over Bluetooth
      nearby*: the same row (a warning row while Bluetooth is off or the permission is missing); its page has *Share over
      Bluetooth nearby*, the fix row, *Pair nearby* (greyed while off, an open pairing keeps its switch) and the devices
      nearby (a device opens its follower). Share with apps › Nightscout API: *Share with apps on this phone* is the
      main switch; *Also on this Wi-Fi* stays visible, greyed with *Turn on … first* while it is off. Mac Alerts › Quiet
      times: each rule is a row with its summary, *Details…* and its switch; the sheet has the switch, the length (greyed
      while off) and what it does; Done and Esc close it; VoiceOver reads *… details* on the button. TalkBack reads the
      row and its switch as two nodes.
- [ ] Metrics (#315; docs/39), light and dark, English and Spanish, font size 1× and 2×, wearer and follower, a pump
      that sends active insulin, one that doesn't, and pens, TalkBack / VoiceOver. Android: Settings › *Metrics* has *Your
      metrics*, *Temporary metrics* and *All metrics*, each row with its picture. On every page *Example* and *Your data*
      swap the preview without moving the page; the choice holds on the next page, and Settings opened again starts on the
      example. Nothing chosen: with the pump active insulin, 7 and 30 days; without, 7, 30 and 1 day. *Active insulin* on the
      second metric's page swaps it with the main one; without a pump it is greyed with *Needs an insulin pump*, and a tap
      offers *Choose pump*. Choose GMI on a 1-day metric: its period becomes 14 days and *Period* offers 7 / 14 / 30 days; a
      period another time in range has is greyed with *Your … metric shows this already*, typed under *Custom…* too. *How it
      looks* names the metrics that share the ring. *Metrics shown*: none to three on home, the notification's and the
      widgets' own; *Make them smaller* shows three on the phone; with 1, the second's page says it doesn't show. *Metrics
      order*: both choices on home and in their pictures. *Pump status*: a status off doesn't show on home while it lasts;
      *Insulin stopped* can't be turned off; a 780G has *SmartGuard* and *Temp Target*, and *On other pumps* greyed; without a
      pump everything is, under *Insulin pump*. *Last treatment*: 1 h of carbs: the metric goes an hour after a meal; off: it
      never shows. *Time in range ring*: *Very good* changes every ring's number, *Rewards* off drops the laurel, the colour
      order drags and resets. *Reset metrics* asks first. A follower in Wearer: the wearer's values, read-only. A widget's own
      *Metrics: None* shows the glucose alone, *Up to 1* the main metric. Mac: the Metrics pane does the same, each
      row opening its page in the pane (the back button, ⌘[ and Esc go back; a click on a pane closes them); a period another
      metric has isn't taken and the row says so; outside Custom the pages open and what is mirrored is greyed.
- [ ] The metrics beside the glucose (#315), a phone with a pump, the app, a 2×1 and a wide widget, the notification, the lock
      screen: suspend the pump: its square stands next to the main metric, active insulin stays; with active insulin as the
      second metric it stays too and the main one gives way. Wide widget: a third one shows. *Insulin stopped* shows whatever is
      switched off. TalkBack says the main metric first.
- [ ] A setting the app sets, that a place can change (#209, docs/38), light and dark, English and Spanish, font size
      1× and 2×, wearer and follower, TalkBack / VoiceOver. Android: Graph › *Time shown* says *12 h*; its page has the
      live card, the *App* radios and *Notification and widgets* (both *Same as the app*). Notification → 3 h (the
      dialog starts with *Same as the app (12 h)*): the row says *12 h · 3 h in the notification* on one line and the
      notification's chart shows 3 h. Widgets → 6 h: three lines, *12 h in the app* / *3 h in the notification* / *6 h
      on widgets*, never a break inside one. Widgets → 3 h too: *3 h in the notification and on widgets*. At font size
      2× one differing place takes the per-line form. Change the app's value: places on *Same as the app* follow.
      Sensor end / Graph › *Sensor time left*: the switch turns the app's off; its page's Widgets → *Off*: the row says
      *Off on widgets* and the widgets lose the badge. A follower in Wearer sees the app's value read-only and still
      edits the places. Search *notification*: the page opens with the row flashed. A home widget's *Widget settings*
      rows say *Same as in Settings*. Mac Graph: each setting is one row (value + chevron; *6 h on widgets* under the
      title only when widgets differ); it opens its page inside the pane, the back button, ⌘[ and Esc return; the
      Widgets pop-up is grey and borderless while it follows, a normal pop-up with its own value; its menu starts with
      *Same as the menu bar (12 h)*. VoiceOver reads *Widgets, 12 hours, same as the menu bar*.
- [ ] Mac panes (#205): the toolbar shows General, Following, Alerts, Readings (drop), Graph, Metrics (gauge) in that order, each
      tooltip names what it holds and the window resizes per pane (no animation with Reduce Motion). Readings: change a
      range → Graph's *Ranges* row and the menu bar colour follow; *Alert Levels…* opens Alerts; in Wearer / Default the
      ranges and the trend are read-only with their source, the unit stays editable. Graph *Edit in Readings…*, Metrics
      *Ranges…*, Alerts *Ranges…* land on Readings; the panel's Juggluco no-data button lands on Following with the
      Juggluco rows under the follow link. Falling fast *Details…* › *How the trend is calculated* and Readings › Trend arrow change each
      other; *Fine-tuning…* opens the sheet, Done and Esc close it, VoiceOver reads every row.
- [ ] Every number row (Readings: the six ranges; Graph: time shown and the widgets' own, lines, vertical lines; Metrics: each metric's
      period (a GMI from 7 days); Alerts: levels, repeat, automatic mute, Mute all custom; Fine-tuning: Mute…, Relax, the margin; Sensor countdown; Nostr / LibreView intervals) opens the
      number dialog: specials + presets, *Custom* with the unit as suffix and "From … to …" under it; `0`, a value
      above the range and (rates) `1.55` are refused with that text in red; a valid typed value saves with OK and with
      the keyboard's Done (the dialog closes, the row shows it); a custom value shows as *Custom* + value.
- [ ] The six ranges and every level alert's threshold (day and night, the threshold review / setup step's number dialog; Mac
      Settings › Readings › Ranges, an alert's Details…, its night rule), mg/dL and mmol/L, English and
      Spanish: under the number a line says the values it covers (*Low: 56–69 mg/dL*, *In range: 70–179 mg/dL* under
      low and high, *Very low: up to 55*, *Extremely high: from 300*); typing a custom value (Android dialog, Mac field
      or stepper) changes it as you type; turning very high off makes high's line reach extremely high (*180–299*).
- [ ] Glucose unit mmol/L (Android Settings › Readings › *Glucose unit*; Mac Settings › Readings › *Unit*), in English and
      Spanish: the card, the chart's range labels, the average slot, the glucose notification's title and Live Update,
      an alert (*Send a test alert* and a real low), widgets, the System UI text, the Quick Settings tile, the report,
      TalkBack / VoiceOver and the Mac menu bar all write mmol/L with one decimal (`3,9` in Spanish); every glucose
      number dialog offers mmol/L presets (3.9, 10.0 …) and 0.1 steps, typing `3,9` stores 70; switching back shows the
      same thresholds as before in mg/dL; LO / HI say *below 2.2* / *above 22.2 mmol/L*.
- [ ] Ring order (Android): touch-down on a handle and drag: the row lifts and the others slide live; scrolling the page
      by swiping over the rows still scrolls; long press a row then drag also works; dragging to the screen edge scrolls
      the page; the drop settles with a spring and a haptic tick per slot. TalkBack offers Move up / down / to top / to
      bottom. Mac: drag a row: the image is the row, a gap opens and the others slide; Escape returns it unchanged;
      Control-click → Move Up / Move Down. No position numbers on either.
- [ ] Follower: start page *Settings from* = Wearer; Graph's mirrored rows are read-only and the places on its Time shown / Sensor time left pages stay editable; Alerts rows say
      "Set by the wearer's app" and quiet times are hidden. Change a range on the wearer's emulator: the follower's
      graph follows within a minute. *Custom* → the rows appear; *Copy their settings* asks first, then copies.
- [ ] Mac: the same choices per number (pop-up + *Custom…* field and stepper), Settings from in General, drag to
      reorder the rings. Spanish on Android: every new row and dialog translated.

## Q19 Complete flows (states and exits)

Every app change (CLAUDE.md *Complete flows*; user, 2026-10-21: "There's no way to unmute! On any platform"). The
`states` check only sees that FEATURES.md has the paragraph; this is the walk-through behind it.

- [ ] List the states the change lets a user enter (muted, slowed, scrolled, dismissed, disabled, paired, custom…).
      Each one is in the feature's **States and exits** paragraph in `docs/FEATURES.md`.
- [ ] Each state is visible where the user looks for it, on every platform and surface that shows the feature (Android
      app / widget / notification / lock screen, Mac panel / widget / notification / Settings).
- [ ] Each state has a way to change it and to leave it (undo, cancel, turn off, unmute, go back), without needing a
      notification, and with TalkBack / VoiceOver (a button or an accessibility action).
- [ ] Leaving it updates everything that showed it at once (history, badge, widgets, ring, notification).
- [ ] **What's left behind** (docs/44 Appendix G §8: earlier reviews compared screens and never asked what a hidden
      state keeps doing). For a state that ends or is replaced, check what it leaves running or stored, not only what
      shows: open sockets (Mac `lsof -nP -i -a -p $(pgrep -x Sukrara)`; Android the relay's log or
      `adb shell cat /proc/net/tcp6` by the app's uid), stored accounts and keys, the settings in use, the alert role, the
      treatment log entries go to, and what the other side (the wearer's list) believes. Leaving a Sukrara link: Q30's
      table.
- [ ] *Status bar text* placement without the LSPosed module: the rows say the placement needs the module and what shows
      meanwhile; the dialog lets you leave a clock placement (system-icon placements selectable).
- [ ] Alerts: emulator `SYNTHETIC --ei cycle 135` (a low) → Mute 30 min → the muted notification's *Unmute* brings *Low glucose*
      back at once; Mute… → the pill opens the sheet → *Change to 15 min*; Remind less → the chip → *Remind as usual*; home
      *Mute alerts* → 1 h → the muted pill on the card and widgets → the line counts down → *Unmute*; *Until you turn it off* stays after a restart; the muted notification's header counts down;
      a high muted, then a low: the low alerts; muted low back at ≥ 80 for 10 min → the muted notification goes;
      durations everywhere read *1 h* / *2 h*;
      log carbs → *Alert me anyway* in Settings → Alerts › Active now. Mac (`sukrara-snap shell`: `panel-low-muted-*`, `panel-muted-all-*`): the rows under
      the card and the pill's menu.
- [ ] Log carbs (#194): emulator wearer, `SYNTHETIC --ei cycle 125` (a very low): the alert's buttons read *Log carbs*,
      *Mute…*, *Remind less* (`dumpsys notification`: `actions=3`) → *Log carbs* opens the quick dialog over the app
      with Carbs focused and, once typed, *Lows quiet for 15 min* → *Save* → the alert goes, the card says *Low alerts
      muted after carbs*; again with *Cancel*: nothing saved, the alert stays and repeats. `ALERTS --es kinds high`: no
      *Log carbs*. Mute a low → the muted notification has *Log carbs*, *Unmute*, *Change time*. Lock the phone (a
      PIN): *Log carbs* asks for the unlock, then the dialog; *Mute…* still works locked. A follower without *Can add
      treatments*: no *Log carbs*; with it: the treatment reaches the wearer and the wearer's *clear* removes the follower's low
      (its very low keeps repeating, #2). TalkBack reads *Log carbs*. Spanish: *Registrar hidratos*. Mac following
      with *Can add treatments*: a low's *Options* list *Log Carbs…* first → Add Treatment on Carbs, the low comes back
      silently; without it (or Juggluco) no *Log Carbs…*.
- [ ] First-run setup (emulator, fresh install, #175): on every step a rotation, home → back from recents and a process
      death (home, then `adb shell run-as app.mauri.sukrara kill -9 <pid>`, reopen) return to the same step, also on a
      step reached with Back. Back on *Let alerts reach you* (the step after the role) goes home with *Finish setup ·
      Next: Let alerts reach you*; *Continue* resumes the walk there. *Set up sensor* and *Export CSV first* → their
      Back → the step that opened them. After the walk, the banner's skipped steps come one by one, also after a
      rotation (*Later* → the next, Back → home, still on the card). Settings › Sharing › *Set up sharing* → Back →
      Settings › Sharing. Once a role exists nothing of setup opens by itself, except *Bring your history back* at
      launch when it is the only step left. Mac (`swift test --filter SetupFlowTests`): close the setup window
      half-way, *Finish Setup…* reopens the same step.
- [ ] Setup in two parts (#181, emulator, `pm clear`): *Step N of 5* over the essentials only; after the thresholds
      *The essentials are done* lists the optional steps (with *Later* on Permissions / Sensor: *Some essentials are
      left for later* and what is still to do). *Later* → home (no banner for the optional steps) → Settings' first row
      *Finish setup* with their titles (and no updates suggestion beside it) → *Optional step 1 of N*; *Later* on
      *Your followers* keeps it on the row, *Not now* / *Start empty* don't. `PEN_TAGS --ez blocked false` (made-up NFC):
      *Insulin pens* → *Read my pens* turns Settings › Insulin pens' reading On; *I don't use a smart pen* leaves *Ask*.
      Under NovoPen 6's picture: *Untested: check it once against its display before Sukrara logs it*; nothing under the
      other. Largest text and Spanish: whole.
      Dark mode and Spanish (*Paso opcional 1 de 3*, *Termina la configuración*); TalkBack reads each step's counter.
- [ ] Setup's *Root* and *Status bar* (docs/36 §11; GitHub build): *Root* asks *Is this phone rooted?*; *Yes,
      it's rooted* asks for root at once (Magisk's prompt; KernelSU not allowed → *Allow root for Sukrara* with *Check
      again*); allowed and back → the walk goes on by itself to *Status bar* with *Status bar text* picked
      and a confirm haptic; *It isn't rooted* → the chip stays picked. On a rooted phone with LSPosed the question is
      skipped and the check runs by itself. Google Play build: no *Root* step, two choices. Spanish, TalkBack.

- [ ] Add treatment (#181, emulator): the note is empty while empty (no example), no pen reminder under the fields;
      Home's quiet sheet *Change to* and the report's *1d* … *90d* use the same short lengths. The sheet with the keyboard: opening, both come up together;
      drag the sheet down slowly: the keyboard follows under the finger and leaves with it, a short drag springs back
      with the keyboard; again with Remove animations on. `screenrecord` the two and step the frames.
- [ ] The time inside the dialog (#315, emulator, from the Quick Settings tile; goldens `quick-time-*`): type carbs, put the
      cursor in the middle of the number, tap *Now*: the number pad leaves, the days and *min ago* unfold under the title
      line, the arrow turns, the top edge doesn't move. *20*: folded, *20 min ago*, the cursor and the pad back where they
      were. *Today*: the wheels under a finger (a tick per value, the dialog doesn't scroll with them). The calendar takes
      the fields' place, any day of last month saves there. The keyboard button: the time typed over the number pad, in
      sight at 360 × 640, where the days go. A field, the arrow and back fold it with its time. A time later than now:
      *Can't be in the future*, *Save* off, the folded button red (on the Mac with a red mark), until the clock gets there. The same on *Set*, for a pen
      user, as home's + sheet, over the lock screen (the ring runs on) and turned on its side. TalkBack: *When: Now,
      collapsed*, *20 minutes ago*, the order title line → time → fields. *Remove animations*.
- [ ] The time inside the Mac's window (#315, running test build; `sukrara-snap windows` → `treatment-time-*`,
      `quick-*-time`, `treatment-edit-time`): type carbs, click *Now*: the days and *min ago* unfold, the window grows down
      without a jump, its top edge still (opened near the screen's end: up, whole); *20*: folded, *20 min ago*, the cursor
      back in the carbs. *Today*: the time's field has the cursor: type the hour, Tab, the minutes, or ↑ ↓; Return saves. *Other day*: type a day,
      pick one on the calendar (a click on the field), Tab day → time → Rapid, which folds it. Escape folds, then cancels;
      *Cancel* and the close button close at once. A time later than now: *Can't be in the future*, *Save* off, the folded
      button red. The same on *Set*, for a pen user and in *Edit Treatment*; the Pump page's *Pick a Time…*. With
      *Keyboard navigation* on (System Settings › Keyboard): Tab also stops at the buttons and the days, ← → move between
      them. VoiceOver: *When: Now, collapsed*, *20 minutes ago*. Reduce Motion: no steps. Spanish.
- [ ] Edit an old treatment (both apps: Android *See all*, the Mac's Treatments window; one from days ago, one from
      yesterday): the *When* chip names its real day; opened and closed untouched, *Save* moves nothing; another clock time
      stays on that day in the list after *Save*, also one later than now; *Now* moves it to today. Another day
      moves it there.

## Q21 Insulin pens

Emulator only (debug build, synthetic data: `PEN_READ …`, docs/FEATURES.md "Insulin pens"); a real pen
only on the user's phone, by the user. The full checklist is `poc/spikes/novopen-android/PRODUCT.md` §9 (59 rows).

- [ ] Fresh install (*Ask*): the first tap shows *Log this pen in Sukrara?*, and that with it on
      you can't pay with the phone while Sukrara is on the screen; nothing logged; *Turn on* → *New pen
      added · … · 412 earlier doses left out* with *Log 8.5u* + *Set up* (opens the pen's page: Name, Insulin, *Log it*; no separate setup screen); *No* → later taps do nothing, Settings off.
- [ ] `1, 0.5, 8, 0.5` (#235) → the full-screen moment over the app (blurred behind it; with battery saver the
      near-solid surface): *Rapid insulin logged* · *8.5u* settling in (one haptic), pills *13:12 · 2 min ago* and
      *1.5u primed before (not counted)*, the glucose chip top right (struck when late), *Also took* Long + Carbs,
      *Undo* + *Done* filling back over 8 s, then it dissolves back into the app (blur and tint melt, the content sinks);
      a slow back swipe shrinks it toward the edge first, cancelling brings it back. Touch the screen: the countdown
      restarts. Home row `8.5u rapid · from the pen`. With *Notification after each read* on, the low-importance
      notification has the read's words. TalkBack: the headline reads *8.5 units, Rapid insulin logged*, each pill one
      node, it never closes by itself.
- [ ] One injection, never a sum (#235): `PEN_READ --es doses "-190:6,-2:4"` → *Latest of 2 injections logged* ·
      *4u*, the 6u as its own row (*Earlier injection*, its time, *3 h 10 min ago*), never 10u; a top-up (`-12:8.5`
      read, then `-5:1`) → *9.5u* with *2 doses · one injection (7 min apart)*, the 1u marked *since the last read*.
- [ ] *Also took*: tap Carbs → number pad, the countdown stops (also with nothing typed yet), the number shrinks; type
      45 → *Save 45g carbs*; *Save* (or the keyboard's Done) → it closes, home's list has 45g carbs at the injection's
      time. Again with Back after typing → saved too. Type 45, *Undo*, then Back or Home, also as fast as a hand can → nothing saved, and lows aren't quiet; the keyboard's
      Done only closes the keyboard; *Save 45g carbs* saves it. 600 g → red field and the limits line, *Save* disabled. After a
      long pen the fields are Rapid + Carbs; while low, Carbs comes first.
- [ ] *Undo* on the moment → *Undone · Nothing from this read is logged.*, then it closes; a merged typed treatment is
      back with its note; Doses read *Not logged* → *Log this injection*. A read that asks (`1, 1.5` 40 min ago; *Ask*)
      stays until answered: big answers, *Decide later* (*Close* for *Check it*), no countdown.
- [ ] Rescan → *Nothing new* with *Last injection* as a row; `1, 1.5` 40 min ago → *Priming or injected?* on the
      moment + home card + notification, *Log 1.5u* clears all three.
- [ ] Pen treatment sheet: flip a dose → header updates, *Save* → snackbar *Treatment changed · Undo*; all priming → *Remove from
      log*; TalkBack reads one node per dose with *Mark as injected / priming*.
- [ ] Type 8u rapid within 45 min of a pen treatment → *Already logged by your pen?*; *Log anyway* saves carbs of the same save too, *Cancel*
      saves nothing and keeps all of it typed. Both insulins typed after two pens logged both, or two injections of one
      insulin within 45 min: the question names both. The pen held to the phone while it asks: back to the form with
      that dose filled in, *Save* logs only the rest.
      Rotate with the question open: it is asked again. Over the lock screen the countdown ring stands still while it is
      open; *Cancel* → the form, the ring runs again.
- [ ] Light and dark (`adb shell cmd uimode night yes|no`, #181): the read's moment over home and over another app
      (Android's Settings), *Already logged by your pen?* and Add treatment follow the phone's theme; switching the
      theme or rotating while the moment is up redraws it with what was typed kept.
- [ ] On Android 17 a pen tap from another app opens the moment (no `does not have DISPATCH_NFC_MESSAGE permission` in
      logcat `NfcDispatcher`); a Libre tap with Sukrara closed opens the New sensor screen (0.11.47).
- [ ] Taps blocked (the debug `PEN_TAGS --ez blocked true` command on the emulator, with *Open Sukrara when you scan
      a sensor* on for the sensor part; on a phone, Android's own tag-intent screen): home banner names what's blocked (pen / sensor / both) with *Turn off* and *Allow*; the
      pens and Glucose source pages show the card on top (the sensor page also turns its *Open Sukrara when you scan a
      sensor* row into a warning row); *Allow* opens Android's screen; back allowed → everything gone. Ask state: no
      home banner, pens page card only. Light and dark.
- [ ] Big read (`PEN_READ --ez first true --el firstAgo 7200 --es doses "-6000:6,-3000:5,-30:4"`): the moment says *Latest
      of 3 injections logged* · *4u* with the 5u and 6u as rows (their days), *Review* first and *Undo*; the doses are on the graph. *Review* →
      *Review read* with *3 injections logged on <today>*, only that read's rows; a row opens its sheet. *Undo this
      read* → dialog → *Undo read* → snackbar *Read undone*, the rows stay as *Not logged*, the graph loses them. Again
      with a row's treatment deleted first (sheet *Delete*) → *Couldn't undo: some of these treatments changed since…*,
      nothing else changes. The pen page shows *Review the last read* until undone. An everyday read (`-30:4` alone)
      has no *Review*. With *Notification after each read* on, the notification has *Review* and *Undo*. Spanish.
- [ ] Pens page intro: the phone's back with the circle on this phone's NFC antenna (the same spot as the new-sensor
      scan) and *Touch the back of the phone with the end of your pen…*; TalkBack reads the drawing's description and
      the sentence. `PEN_JUGGLUCO --ez installed true` with reading On → footer *A pen tapped while Juggluco is open on screen…*
      (text only); `false` + resume → gone. Main switch: fresh install *Off · asks when you tap a pen*; on → the
      settings and pens show; off → only *Your pens* (if any) and the footers; no row icon twice on the page.
- [ ] **How a pen is found** (#234; a real pen, on the phone, by the user, held still up to 5 s, lifted well away, 20 s
      between taps: sooner, the same pen with nothing new says nothing): Android Settings › Apps › Special app access › Launch via NFC has Sukrara on. 3 taps from the phone's home
      screen, 3 on Sukrara's home, 3 with Add treatment open, 1 from the phone's home screen again. Then Settings ›
      Advanced › Recent activity: one *pen tap* line per tap. *Sukrara open* must be as quick as *Add treatment open*.
      A tap from outside without a line = Android dropped it in its own check (or blocks taps: the log's *Sukrara's pages
      look for pens; from other apps Android …* line says which); *through Android, … lost before it answered* = the pen
      moved after the check, *second try, read* = it came back.
- [ ] Reader mode's owner (a phone with NFC): with reading On and Sukrara on the screen, a payment terminal gets nothing
      and paying works again once Sukrara is left; with reading Off or *Ask* paying works with Sukrara on the screen. NFC switched off and on from
      the quick settings with Sukrara's home open: a pen is read there without leaving Sukrara. Home
      → New sensor → back to home: a pen is still read at once. *Open Sukrara when you scan a sensor* on: a sensor tapped
      on Sukrara's home opens New sensor and is read there. The pen left on the phone after its read, until
      well after the result closed: the result stays its 8 s, then nothing more comes up or vibrates (never *Nothing new*). A bank card pulled away fast from another app: nothing shows, and the first touch works again.
- [ ] *Model and colour* (`PEN_READ --ez first true`, then the pen's page): *Choose model and colour* → a tap goes back with
      the pen's picture in the header, *Your pens* and the next read's moment; *Plain pen* takes the button away too;
      *Forget this pen* and another read → the plain pen, not chosen. Light, dark, Spanish, largest font, TalkBack (*NovoPen
      6, blue*).
- [ ] A bank / transit card or a passport held to the phone (reading on): nothing at all (no moment, no vibration, no
      notification); only a pen tap shows the moment (the filter is IsoDep + NfcA since 0.11.46).
- [ ] Failed read (`PEN_READ --ez fail true`) → red moment, REJECT haptic, nothing logged; a second one within 2 min
      adds the tips; the mark shakes once. While reading the wavy ring fills with a tick per segment; a logged dose
      settles in (its final number from the first frame, never 0.5 → 1 → 1.5). *Remove animations* on: none of it, a
      still ring, final numbers, the close a short cross-fade without movement.
- [ ] Home question card (`PEN_READ` with `1, 1.5` 40 min ago, and a typed 8u near an 8.5u read twice for *Same
      injection?*): under the glucose card, never above it; *Log 1.5u* / *All priming* answer it and the next one fades
      in; several typed treatments → *Choose* → the sheet (radio rows, *None of these*, *Save* disabled until a choice);
      the same sheet from Doses read; TalkBack reads amounts as units. Light, dark, largest font.
- [ ] Add treatment with a pen (a real pen, on the phone, by the user): *Injected? Hold your pen to the phone.* under
      the fields; holding the pen → *Reading your pen…*, the dose is in Rapid at once (Long-acting for a long pen; no count inside the field) and
      *When* moves to its time, *Logged from your pen · 1.5u primed* + *Undo*; type carbs, *Save* → only the carbs are
      new; change the dose by hand → *Already logged by your pen?*. The notification's *Add treatment* → the dialog at
      the injection's time with the other insulin focused. Rapid typed by hand with a pen known → toast *… · Next time,
      just tap your pen* (once a day, 3 times). A day without a read → *Pen read 1d ago* on the treatments' title opens
      the pen. Carbs typed alone → *Injected? Hold your pen to the phone.* under the treatments for an hour.
- [ ] Uploads (LibreView / Nightscout / Tidepool on): a pen dose goes up only 10 min after its last dose; a top-up
      within those 10 min goes up as one treatment.
- [ ] *Notification after each read* off (default): a read posts no *Pen reads* notification (*Pen doses to check*
      still posts). On: the read's notification, silent, no heads-up; `dumpsys notification --noredact` shows it in
      Sukrara's info group (`g:app.mauri.sukrara.INFO`), never in `g:Aggregate_…` with the glucose card or an alert
      (`ALERTS --es kinds high`), chip on and off. Switching it off removes the shown one. Notifications blocked: the row
      says *Blocked in Android settings* and opens the channel page.
- [ ] Treatment dialog with pen reading on: no pen icon in the title row; a pen with nothing new → *Nothing new* under
      the fields for 3 s; a failed read → red *Couldn't read the pen* for 3 s.
- [ ] Untested NovoPen 6 (a new pen whose doses are all whole units: `PEN_READ --es serial NP6000001 --es doses
      "-30:4"`) → *Untested pen added*; *Set up* → the pen's page: red 10 s confirmation → display
      check; *It doesn't* → *Sukrara doesn't log this pen*.
- [ ] *Your pens*: one row per pen (its picture: the chosen model and colour, else the plain pen), *· Revisa sus ajustes* until its page was opened; no extra setup row.
- [ ] Which pens work = the page's footer (always, also with reading off and no pen; no rows, no red tag): *Sukrara
      reads NovoPen Echo Plus and NovoPen 6 (untested). Other NFC pens, and Bluetooth pens or caps like Tempo, InPen or
      Mallya, aren't supported.* / *Sukrara lee NovoPen Echo Plus y NovoPen 6 (sin probar). …*; TalkBack reads it as
      one paragraph. Settings search *NovoPen 6*, *novopen*, *pen*, Spanish *pluma* → *Insulin pens*. Light and dark,
      largest font.
- [ ] *Automatic detection* (pens page row *Priming under 2u · one injection within 10 min*, reading Ask / On; its own
      page): intro (applies from now on), groups *Priming* (priming size, priming ahead of time), *Injections* (one
      injection, small doses on their own, last injection on a new pen), *Doses you type* (time apart, amount apart,
      amount apart, big doses), a footer under each group; each row shows its value, no row icons but Reset's;
      each opens the one number input; *Reset to defaults* disabled at the defaults, else a dialog (*Cancel* keeps the
      values, *Reset* restores them). Changing *One injection* to 15 min and reading `4` then `4` 12 min later logs one 8u
      treatment; treatments already logged keep their split. Search finds every row.
- [ ] A new pen whose last injection matches a hand-typed treatment: the pen page's card says *Matches your 8u treatment at …*
      and the button *Replace your treatment* (*Reemplazar tu tratamiento*); tapping it replaces the typed treatment (pen time and amount) and the card goes; the moment's *Replace with
      8.5u*; Doses read → the session's sheet *Replace your treatment*. Without a match: *Log it* / *Log 8.5u* / *Log this
      injection* as before.
- [ ] Follower: no Insulin pens row; pen treatments open read-only.
- [ ] LibreView / Nightscout / Tidepool / CSV / graph / insulin mute: `a` only; CSV column 23 *Primed Insulin*.
- [ ] Spanish: *pluma*, *purgado*, amounts `8.5u`.

## Q42 Say a treatment (Android)

FEATURES.md *Say a treatment (Android)*. So far it was only measured on an emulator with synthetic voices. On a real phone, with real people. **End each try with *Cancel***: a
made-up dose saved on somebody's phone quiets real alerts. Write down the phone, its Android, and the name the options give the speech service. No picture of a real log goes in the
repository; the numbers go into [the evidence](evidence/69-assistants/google-android.md#the-microphone-on-android-measured).

- [ ] **Real voices** (docs/69, proof 1): three people, 60 sentences each in Spanish and in Catalan, half in a quiet room, half in a kitchen with the extractor on; Spanish on the
      phone and through Google, Catalan through Google. Count the wrong **amounts** and the wrong **kinds** apart, and how many of those the form marked. *Rápida* and *lenta*, *dos* and
      *doce*, *seis* and *dieciséis*, *cuatro y media*.
- [ ] **A pause**: *6 de rápida*, two seconds, *y 18 de lenta*. If only the 6 is there the form asks *¿Algo más?*; tap, say the rest: both stand. In Catalan, in the kitchen with the extractor on and plates about: right
      sentences end in 3 to 4 s and without a mark. With the radio on it may take 6 s and mark the last amount.
- [ ] The first time: a tap opens the options and Android asks nothing; *Back*, and the form is as it was. *Speak*: Android asks. Refuse: *Sukrara isn't allowed to use the
      microphone*. *Android settings* ends the form; allow it, open the form again: what was typed is there as a kept draft, and a tap listens. Take the permission away in Android's settings: the next tap opens the options.
- [ ] *Download*: a phone without the language. Android's dialog: its size; refuse it, then accept it. On mobile data: *only on Wi-Fi*. On Wi-Fi *Download* turns into *Speak*
      with the options open.
- [ ] The label while it listens says who really hears: choose the other one in the options and leave with *Back*, then listen. The same with the language.
- [ ] **Over the lock screen** (notification, widget, tile): permission already given: it listens; the ring on *Cancel* is away, starts anew once the form is filled in, and
      goes on where it was after a silence. Permission not given: *Speak* asks to unlock first. Leave a filled form until the time is over: nothing in the log, and the notification
      offers the draft.
- [ ] **TalkBack**, without headphones: silent while it listens, the haptic says when to speak, then one sentence with what was filled in, what was heard and what needs a look. With headphones:
      does its voice get into the sentence? Back, *Stop listening*, the options and the greyed reasons all by touch exploration. Where its focus is once
      the microphone has moved into the box, and back.
- [ ] **Aeroplane mode**: with Google, *No connection to Google*, and the form as it was. On this phone: it hears as always. The network lost in the middle of a sentence: nothing filled in.
- [ ] **Android's own microphone switch off** (Quick Settings › *Mic access*): what the person sees, Android's question or *Nothing was heard*. Write it down.
- [ ] **Earphones**, wired and Bluetooth: which microphone hears; a sentence comes in whole from the first word, after the haptic.
- [ ] A call, a voice recorder or music at the same time: the call isn't disturbed, the words come or the form says why not.
- [ ] **A low while it listens** (docs/15, *Has it rung?*; measured on emulators with Android 14 and 16, nobody has heard it on a phone yet). Set *Low* above
      your glucose, open the form, tap the microphone, talk until the next reading. The alert sounds as loud and as soon as without the microphone, the form
      says *An alert stopped the microphone…*, the microphone is back after about 5 s. The diagnostic log says `low: rang`; *rang with Sukrara's own player: Android played nothing* means
      that the microphone didn't give way in time. What only a phone can show:
  - [ ] A phone whose speech service isn't Google's (a Samsung): `adb shell dumpsys audio` while it listens: who has the audio focus, and whether it is
        `GAIN_TRANSIENT_EXCLUSIVE`.
  - [ ] Bluetooth headphones on: whether they change to call mode, and that the alert comes out of the phone too.
  - [ ] Whether the alert is as loud as ever, and whether speaking again then, with the alert still sounding, turns it down or gets it into the words.
  - [ ] Over the lock screen, with the phone in the hand: the sound, then the alarm's page; then *Treatment not saved*, without the words.
  - [ ] TalkBack on: the reason is read after the alert's sound, not under it.
  - [ ] A low at notification volume as the first alert after Sukrara was started again (*Force stop*, open it), while the form listens through Google: it sounds. The
        same with a sound for *Low* chosen in Android's settings, and with *Vibrate only when unlocked* on (then it may only vibrate). The recogniser's own beep
        must not pass for the alert (#431).
- [ ] When the microphone is back, with the alert still up: say what you ate. Whether the rest of the alert's sound goes down as it starts to listen, and what of it gets into the words.
- [ ] Home button, screen off, another app over it, turning the phone: the green dot goes at once, nothing is filled in afterwards.
- [ ] **A phone without Google** (GrapheneOS): the microphone is greyed and says why. With another recogniser installed and chosen in Android's settings: its own name, and whether
      it may use the internet.
- [ ] A phone whose speech service isn't Google's (a Samsung): its name in the options; Spanish; Catalan: *Couldn't listen* or the options, never a wrong amount.
- [ ] The icon's *Add by voice*: the first time the options, later it listens; dragged to the home screen; from TalkBack's *Actions* on the icon.
- [ ] Spanish and English, dark, the largest text, a small phone, *Remove animations*.
- [ ] *6 de rápida, guárdalo*: *Aún no está guardado. Pulsa Guardar.*, and nothing in the log. *He cenado 60 gramos a las 9* before 9 in the morning: *Ayer 21:00*.

## Q22 Follower over a local relay

Two emulators with fresh debug installs (`medium_phone` wearer, `small_phone` follower; never a physical device) and
the local test relay; no public relay is involved (docs/DEVELOPMENT.md "Relays in debug builds").

1. `python3 tools/relay/relay.py --port 7447` on the computer (its log shows every connection, REQ and EVENT).
2. Before pointing anywhere: wearer `SYNTHETIC --ez on true`, open the app, Settings › Sharing › *Set up sharing* →
   *Start fresh*. The app's uid has **no** socket in `/proc/net/tcp` / `tcp6` (a debug build reaches no relay).
3. `RELAYS --es urls ws://10.0.2.2:7447` on both emulators (the app process ends; open it again). The wearer's log
   lines appear in the relay (`REQ inbox`, kind 30078 / 21078 events) and its uid's only socket is
   `…0202000A:1D17` (10.0.2.2:7447). `RELAYS --es urls http://x` is refused in logcat (`SukraraDebug`) and changes
   nothing.
4. Wearer: *Share with someone* → *Create invite*. Follower: `adb shell am start -a android.intent.action.VIEW -d
   '<link>' -p app.mauri.sukrara` → *Someone else's* → *Their Sukrara* → *Join*: the relay logs the invite lookup (`REQ q-…`, 1
   stored) and the request (kind 1059); the follower shows *Waiting for <name> to allow you* with *If <name> asks for a
   code: NNNN* as one quiet line.
5. Wearer (left on the share screen with the QR): within seconds the screen turns into *<name> asked to follow you*
   and the approve dialog shows over it, with the whole label under *Your invite for* and **no code** (an ordinary
   link) → *Allow*. Without touching either phone: the share screen says *<name> follows you now* (*Done* → Settings ›
   Sharing lists them) and the follower's card turns into *You follow <name>* (#174), then
   home shows the wearer's value and graph; the next minute's reading arrives on both. Both uids still have only the
   10.0.2.2 socket.
6. Optional on the same pair: Deny instead of Allow (wearer: *You didn't allow <name>*; follower: *<name> didn't allow
   you…* by itself), a third emulator opening the same link first or second (the second shows *Another device used
   this invite…* by itself; the wearer's dialog asks to type the code the first one's screen shows), an invite left
   unused until it expires (*This invite expired*), a writer's treatment, Mute mirroring, Remove follower.
   Allow / Deny after Android stopped the app (#167): a new request showing, end the wearer's process
   (`adb shell run-as app.mauri.sukrara kill <pid>`; the notification stays), then the notification's *Allow*: the
   follower is let in within seconds, the notification leaves, and the wearer keeps sharing (Settings › Sharing still
   *Sharing*, the relay keeps logging its events, the follower's next minute's reading arrives).
7. Can add treatments and Nearby devices (docs/40): on the wearer, before step 4, revoke *Nearby devices*
   (`adb shell pm revoke app.mauri.sukrara android.permission.BLUETOOTH_ADVERTISE`) and turn *Let them add treatments*
   on in *Share with someone*. The approve dialog shows *Let <name> add treatments* already on; *Allow* asks *Nearby
   devices* right then (deny it). Home shows *Bluetooth sharing is blocked* (*Allow* / *Turn off*), Settings › Sharing
   says it in red, and the follower's row carries the *Can add treatments* mark; its sheet has the switch on. *Allow* →
   the banner leaves. On the follower, setup's permission step lists *Nearby devices*; revoked while following, home
   shows *Bluetooth is blocked* with its close.
8. Who is nearby (2026-11-15; needs real Bluetooth: two physical test phones or a phone and a test Mac, never the
   owner's): the wearer's header reads *1 follower* until the follower's device connects nearby, then *1 follower ·
   ᛒ 1* (TalkBack: *1 follower, 1 nearby over Bluetooth*); Settings › Sharing marks that follower with the
   Bluetooth-connected mark, and *Over Bluetooth nearby* › *Nearby devices* lists it *Connected*. Out of range
   (Bluetooth off on the follower): the header loses the mark, the follower's mark turns plain and dimmed, *Nearby
   devices* still lists it *Disconnected* (also after a restart of both apps) until *Remove*. The follower's header
   shows the Bluetooth mark, then the globe, and with airplane mode the crossed globe in red. At the largest font and
   in Spanish the header line stays whole on one line (the people icon replaces the words where they don't fit).
9. Optional, Replace this identity (#161): wearer Settings › Sharing › Backup › *Replace this identity* › *Start
   fresh*, confirmed. *Telling your followers…* fills (*1 of 1 told*) and ends on *Started fresh*; the relay logs the
   kind 1059 notice before the new identity's events. Follower: *<name> stopped sharing with you* (notification and
   home), no No data alarm afterwards. Again with the relay stopped: *Telling your followers…* waits 15 s with
   *Cancel*; *Cancel* says *Cancelled. Nothing changed…* and the follower keeps following once the relay is back.
10. Leave (PROTOCOL-v2 "Leave"): follower *Stop following* (the leave questions say *<name>'s phone is told.*). The relay logs one kind 1059 event `p`-tagged to the wearer's identity, on the follower's own connection that closes within a second of it (`+ … connected`, `EVENT kind 1059 … ok`, `- … gone`; with the follower's Bluetooth off, so the relay alone tells): the leave counts as told and sent. The same event again every minute or so (`… duplicate: already have this event`) means the relay's answers aren't counted (PROTOCOL-v2 "Relay answers"). The wearer shows *<name>
    stopped following you* within seconds, Settings › Sharing counts one follower less, and *Past followers* lists them
    with *Left <today>*. Again with the wearer's emulator off: start it a few minutes later and the same happens
    (the date is still when they left). Again with the follower offline (airplane mode) at *Stop following*: after
    about 20 s the follower shows *<name> hasn't been told yet*. Back online, it goes within seconds (or with the app
    closed, from the WorkManager job) and the notification leaves. A Mac follower: *Not following anyone* says *<name>
    hasn't been told yet…* while offline. The wearer's escalation line (Lately) with no follower left reads *no
    follower to tell*.
11. The pump (P1, sharing format 4): wearer `PUMP --es state auto` (and later `pause`): the relay logs a kind 30078
    event at once (the pump) and the next hour chunk carries pump rows; the follower's home shows the wearer's pump
    card (Q34 *Followers*). A follower of another sharing version (an older build) says which app to update instead.
12. Pump alarms (P2, SPEC §8): wearer `PUMP --es state stopped`: the follower rings *Insulin flow blocked* once
    within seconds (a notification of its own; the wearer's phone rings nothing), `PUMP --es state auto` takes it
    away (Q34 *Pump alarms for followers*).

- [ ] **Where the readings stopped** (#265, PROTOCOL-v2 "Source status", `contracts/sources/status.json`; the pair of
      Q22 or a test Mac following the emulator wearer): the relay logs a kind 30078 status event at the wearer's start and
      none while readings flow. Wearer `SYNTHETIC --ez on false` (no readings): a status every 5 min. At 20 min the
      follower's home / the Mac's panel names the wearer's source, e.g. *No readings from their sensor* · *The sensor may be
      out of range of their phone. Their phone is connected: last heard <time>.*, home's link line *Last heard …* (not
      red), Settings › Source's following rows *Their source: …* with the sentence in red (and *Sensor: …* when the
      wearer's phone reads it); the No data alarm is titled *No data · nothing from …* naming the same source. Then stop the wearer's emulator: 12 min later it
      reads *No readings from their phone* · *Last heard … Their phone may be off, offline or out of battery.* and the
      next No data repeat *No data · nothing from their phone*. Start it again: back to the source's words within 5 min,
      the value once readings flow. Spanish, the largest font, TalkBack / VoiceOver read title and sentence as one.

- [ ] **Another version** (THE VERSION RULE; home's gallery `follower-update` / `follower-update-wearer`, the Mac's
      `AppModelFollowerTests`; `contracts/protocol/sync/other-version.json`): a follower that gets the wearer's events
      of a newer version shows *Update Sukrara* over the last value with *Update* (the GitHub version: About; Google
      Play: its listing; the Mac: *Check for Updates…* or the App Store page); of an older version, *<name> needs to
      update Sukrara* with nothing to tap; the first readable event clears it. Updated and opened again, the follower
      says nothing of it although the relays still have the wearer's treatments of the old version (#408). Light, dark, largest font, Spanish.
      Leave it 20 min: the No data alarm rings on time, titled *No data · update Sukrara* with **Update** first (it
      opens About / the Play listing / Sparkle's check / the App Store page), or *No data · their Sukrara needs an
      update* without it; Spanish *Sin datos · actualiza Sukrara* / *Actualizar*.
      On the wearer (the gallery's `followers-update`): a follower on another version that changes its profile or
      asks for history shows *Has a newer Sukrara* (and the page's *Update Sukrara* notice, its *Update* opening About
      / the Play listing) or *Needs to update Sukrara* on its row; the same over Bluetooth with the relay stopped; the
      row says *Following since* again at that follower's first readable message. With the wearer's build older:
      within a minute of the follower's first refused event home shows *Update Sukrara* · "Until then, <name> can't
      see your new readings." (no close; *Update* opens About / the Play listing), still there after force-stopping
      and reopening the wearer's app; an invite opened by a newer phone shows "… someone with a newer Sukrara can't
      follow you." while the invite is open; the relay log shows one `version` wrap per run, not more.
      An invite link from a wearer on another version (debug: `Wire.INVITE_V` changed on one side): the join step /
      the Mac's Follow says *Update Sukrara* with *Update* (newer invite) or *They need to update Sukrara* (older),
      nothing is saved; the Mac's pictures `follow-error-update` / `follow-error-inviter-update`.
      *Pair nearby* with one phone's `Wire.V` changed (the sharing gallery's `setup-join-find-nearby-update`,
      `nearby-pair-update`, `followers-update-joining`): the other's *Find phones nearby* (and the Mac's Follow, the
      pictures `follow-nearby-update` / `follow-nearby-wearer-update`) lists the wearer with *Has a newer Sukrara* and
      the *Update Sukrara* notice, or *Needs to update Sukrara*; tapping it asks nothing. With the wearer older, its
      *Pair nearby* page shows *Update Sukrara* · "… someone with a newer Sukrara can't follow you." within a minute.

## Q23 Import history

Synthetic data only: a throwaway Tidepool account and files written from the emulator, never the owner's.

- [ ] Fresh install (emulator, wearer): setup's last step *Bring your history back*; *Start empty* goes home and the
      step never comes back; reinstall, *Bring it back* opens Settings › Import and export › Import history and Back
      lands on home.
- [ ] Home's *Bring back 90 days from CareLink* (emulator: MiniMed CareLink alone against `tools/carelink-probe/fake.py`,
      its 24 h; Finish setup and the update tip answered): the tip shows while the 7-day metric lacks readings;
      *Bring back* starts the import and opens Import history on its card; Back after it: the 7-day ring, no tip. Close
      → *Undo* puts it back; closed → Settings › *Show closed tips* brings it back. With CareLink's automatic fill working
      it never shows: only after a *Stop*, a failure (knob `reports=down`) or a sign-out. LibreLinkUp (yours): *Bring
      back your history from LibreView* opens LibreView's page in Sukrara (Import history beneath it); your Nightscout site:
      *Bring back your history from Nightscout*: the read-back of everything starts and Settings › Source opens on
      *Bringing back readings: back to …*, the day moving back page by page. A sensor read here or someone else's glucose: never.
- [ ] An update that bumps the database version over an install with history (debug build): the history is empty, no
      crash, and the next launch opens *Bring your history back* on its own; Back counts as *Start empty*.
- [ ] *Choose a file* with an export from Export data › Everything on this phone (and one from the earlier app's
      Export data › All time): the card shows progress and the counts; the graph and the report have the history;
      choosing the same file again adds 0 ("… were already here").
- [ ] Doubles (#315; emulator, `tools/carelink-probe/fake.py` with the MiniMed source signed in to it): *CareLink* ›
      download: the live day's boluses and meals are there once (treatments list and graph). Put doubles in (`--tz`
      one hour off, *Data export (CSV)* by *Choose a file* before signing in, then the right `tz` and sign in): the last
      day is once again after the first read; download from CareLink: "N corrected: at the wrong time, or twice", every
      bolus once; again: 0 added, no correction. Two equal boluses 4 minutes apart stay two.
- [ ] A LibreView-layout file in mmol/L with day-first dates (`integrations/src/test/resources/history/`): the values
      read in mg/dL as expected; a random CSV says "This isn't a glucose file…".
- [ ] Issue #176: `libreview-us-12h.csv` and `libreview-es-12h.csv` (one-digit 12-hour times, `p. m.`) import with the
      right times; the same file with one date changed to `noon` says "Sukrara can't read the dates in this file (the
      first one it couldn't read: …)" with *Choose another file*, *Report the problem* (the issue form shows only
      `00-00-0000 noon`-style layouts, no values) and *OK*; the owner's own LibreView download imports on their phone.
- [ ] LibreView's page and the password manager (#315; the same fake): a tap on *Email* offers the saved sign-in over
      the keyboard, or as a list right under the field for a password manager that shows one (upright, the line above
      the page stays while the keyboard is up; in landscape it steps aside); picking it fills both fields.
- [ ] LibreView's page (emulator; `python3 tools/librelinkup-probe/fake.py`, `adb reverse tcp:8766 tcp:8766`,
      `LIBREVIEW_WEB --es page http://127.0.0.1:8766/web/`; never a real LibreView account): Import history › *LibreView*
      opens the page with its line ("Sign in as <email>" with the LibreView upload signed in); the fake's sign-in, code,
      *Download glucose data*, the stand-in checkbox, *Download*: "Bringing your file in…", the page closes, Import
      history counts up and ends *Imported LibreView's file* (`webfile=synthetic`: 90 days, a dose and a meal a day);
      again: "… were already here". The fake's default `web=libreview` is LibreView's own chain (docs/52 "LibreView's
      real download": export job, file into a Blob, `a[download]` on a `blob:`, LibreView's `Permissions-Policy` with
      `sync-xhr=()`); `adb logcat -s Sukrara.LibreViewWeb` shows one line per download (`scheme=blob host=127.0.0.1
      type=text/csv outcome=caught chars=…`, never a path or the file). Knobs: `web=revoked` (the URL revoked at once)
      says "The file didn't come through…" with *Open in your browser* (`outcome=unread TypeError`); `web=pdf` says
      "That isn't your glucose data…"; `websteps=20`: "LibreView is preparing your file…" for
      about 8 s after *Download*, then the bar; `webyears=11` (a whole history, 36 MB like the owner's 34 MB): the strip
      counts "… MB of 36 MB" with no freeze (no `Choreographer: Skipped` line while it reads), the log says `chars=`,
      then `import outcome=done …`; the card's bar moves through the file twice (its dates, then its rows), the readings
      count up for about a minute, the page scrolls meanwhile, and all eleven years come in (the graph scrolled back,
      the report's 90 days full); *Stop* half way: "Import stopped", what was added stays (the entries read so far
      too), importing again adds the rest; walk it
      from Import history's row, setup's *Bring back your history from LibreView* (a fresh LibreLinkUp setup on the fake)
      and home's tip: each closes onto Import history's card; *OK*, and a force stop: *Last import* shows the same; airplane mode before opening: "LibreView didn't open…" + *Try again*. Close (X)
      and Back on the first page return to Import history unchanged; *Open in your browser* opens the browser and Import
      history shows the file's steps (*Open LibreView* / *Choose the file* / *Cancel*). Rotate on the sign-in: the page
      and what was typed stay. Setup's LibreLinkUp step *Bring back your history from LibreView* opens the page at once.
      `LIBREVIEW_WEB --es page off`: LibreView's public country page renders as in Chrome (signed out only).
- [ ] The owner's own LibreView download on their phone (release build): the page takes it and imports.
- [ ] Open with Sukrara (#299; emulator `medium_phone`, wearer): the fake's synthetic file pushed to Downloads (`python3
      -c` with `tools/librelinkup-probe/fake.py`'s `web_csv()`, `adb push` to `/sdcard/Download/`) → Files › Downloads ›
      the file › *Open with* › Sukrara: Import history opens over Files on its card, counts up and ends with the counts;
      Back returns to Files. Chrome at `http://127.0.0.1:8766/web/` (`adb reverse tcp:8766 tcp:8766`): sign in, code,
      *Download glucose data*, tick, *Download* → *Open* on Chrome's message → Sukrara (with Sukrara in the background
      and closed): the same card, "… were already here" the second time. Sukrara is offered for a `.csv` only (not for
      a `.txt`, `.xlsx` or an unknown file). A random CSV → "This isn't a glucose file…". A follower (`small_phone`) →
      *Didn't import the file* with the follower's note, nothing imported; during a running import → "Sukrara is already
      importing…"; before setup (fresh install) → the card over setup, Back returns to setup. LibreView's page's *Open
      in your browser* steps say "Tap Open on the download and pick Sukrara…"; opening the file puts them away onto the
      card.
- [ ] Tidepool (a test account with data): *Sign in to Tidepool first* opens the Tidepool page; signed in, the row
      ("Download everything from …") imports everything the account has, newest first: a moving bar and "Back to …"
      moving back 4 weeks a request, ending a year past the account's oldest data; *Stop* half way keeps what was added
      and a second run completes it with no duplicates; the Tidepool upload (if on) never sends the imported data back.
- [ ] The sensor's own backfill after an import (emulator `SYNTHETIC` over imported readings): no two points within 2
      minutes on the graph.
- [ ] CareLink (docs/52 H1): the *CareLink* row opens the steps dialog with the date 90 days ago; *Open CareLink*
      opens carelink.minimed.eu (Back returns), *Cancel* closes. *Choose the file* with the synthetic exports of
      `contracts/history/carelink-csv.json` (written to the emulator's Downloads with `python3 -I`, one `csv` each): the
      readings show on the graph, the boluses and wizard carbs in the treatment list as *From your pump* (read-only, no
      swipe), the card says how many automatic doses and pump events Sukrara doesn't keep; the same file again adds 0;
      two files at once are one import. With MiniMed as the source and *Boluses and meals from the pump* off: "Boluses
      and meals from the pump are off: N left out", on again brings nothing twice. Setup with MiniMed: *Bring back 90
      days from CareLink* (24 hours came with CareLink / the notification only). The owner-allowed real export is
      checked once, locally (never committed, the emulator copy deleted after).
- [ ] CareLink online (docs/52 H2; `tools/carelink-probe/fake.py`, `adb reverse tcp:8767 tcp:8767`, the debug
      `CARELINK --es server http://127.0.0.1:8767`, MiniMed the source, CareLink signed in as a patient): the row says
      *Download the last 90 days from <username>*; tap → the card counts days ("14 of 40 days"), says *CareLink has your
      data from …* (knob `history=40`), *Asking CareLink for …* / *CareLink is preparing …*, the bar moves per window,
      the counts roll up; done → the counts + *OK*; the graph and the treatment list (*From your pump*) have the days,
      nothing twice next to the live channel's readings and entries; *Download* again adds 0. *Stop* half way → the
      days done, *Continue* / *OK*; *OK* → the row says *Continue: N of M days done*; *Continue* asks only the rest.
      Kill the app mid-import (`adb shell am kill`… or force-stop) → on the next launch it goes on by itself once.
      Knobs: `reports=refused` → *CareLink doesn't let Sukrara download your history…* with *Open CareLink* / *Choose
      the file*, and the row turns into the file's steps until the next app version; `reports=down` / `page` → *CareLink
      isn't answering…* + *Try again*; `status=never` → after 90 s *CareLink took too long…*; `ratelimit=1` → *CareLink
      is busy…* then *isn't answering* after three waits (never more requests than that); `signedout=1` → *CareLink
      signed Sukrara out…* + *Sign in again* (the CareLink page; Back returns), the CareLink page itself signed out the
      same way; airplane mode mid-import → *Waiting for the internet…*, back on → it goes on. A care partner account or
      no CareLink → the file's steps; signed out → *Sign in to CareLink first* (the CareLink page). Settings › Source ›
      MiniMed › CareLink › *Bring back 90 days* opens Import history with it running; setup's *Bring back 90 days from
      CareLink* (CareLink signed in) too.
- [ ] CareLink by itself (#299; the same fake, a fresh install or `pm clear`, the debug `CARELINK` sent before launch):
      set up MiniMed CareLink with your own login: about 20 s after *Reading received* the fake logs `patient/users/me`
      and the report calls with nobody asking (knob `history=40`: only CareLink's days); setup's last step says *Your
      history is coming back* with *Continue* only; home shows the 7- and 30-day metrics and no *Bring back* tip; the
      CareLink page's row says *Missing days come back by themselves*; Import history shows *Imported from CareLink*.
      Knob `status=slow`: Import history shows *Importing from CareLink…* with its days; *Stop* → the row says *Stopped:
      tap to continue*, no report call by itself after the next reads (5 min); tapping it continues the days left.
      `reports=down` before the sign-in: the import fails, the row says *CareLink didn't finish: it tries again later*,
      home's tip shows (no alert ringing); `reports=ok` then the tip's *Bring back* imports. A care partner's account
      or someone else's glucose: nothing by itself. The diagnostic log says `import carelink: by itself, N days`.
- [ ] Tandem Source (docs/54 I6; emulator, wearer; `python3 tools/tandem-probe/fake.py --zone <the emulator's zone>`,
      `adb reverse tcp:8771 tcp:8771`, the debug `TANDEM --es server http://127.0.0.1:8771`; never a real Tandem
      account): the *Tandem Source* row opens its note (what comes back, history only and the upload delay, Tandem's
      terms, the region: the phone's country chosen); *Cancel* and Back change nothing. *Sign in to Tandem* opens the
      fake's page in Sukrara with a close (X); close it → Import history as it was, nothing asked (the fake logs no
      token call). *Sign in* → the page closes onto *Importing from Tandem Source…* with "Back to …" and *Stop* → *Imported
      from Tandem Source* with the readings and treatments added; home's graph shows the readings, her boluses and
      carbs; the pump hub's imported rows (`PUMP --ez dump true` lists source `tandem-source`); importing again adds
      nothing. `--fail 401` → *Couldn't import* "The Tandem sign-in didn't finish…" with *Sign in to Tandem* (the note
      again); `--fail 403` → "doesn't let Sukrara download…" with *OK* only; `--fail 503` → three waits, then "isn't
      answering…". The diagnostic log has counts only (never the token). Spanish, largest font, TalkBack (the region's
      radio buttons, *Sign in to Tandem*).
- [ ] TalkBack: the progress card reads the added counts as they change; *Stop*, *Continue*, *Try again* and *OK* are
      buttons. Largest font, dark theme, Spanish.

## Q24 Backup to a password manager

Emulator wearer with a throwaway identity (setup's *Start fresh*); KeePassDX (F-Droid / its GitHub release) as the
test password manager: create a vault, turn its *Educational hints* off, lock it once so the save flow unlocks it
(a vault just created refuses user verification), and set a screen-lock PIN. Never the owner's identity.

- [ ] No password manager (a Google APIs image without an account answers *no create options*): Settings › Sharing ›
      Backup › *Save to password manager* → the red card *No password manager can save it* with *Open settings* and
      *Make a recovery code instead*; `run-as app.mauri.sukrara cat files/diag/activity.log` has `password manager: none
      takes passwords (TYPE_NO_CREATE_OPTIONS)`.
- [ ] *Open settings* opens *Passwords & passkeys*; Back without changes asks again (same card); turn KeePassDX on,
      Back → the system's sheet *Save password to sign in to Sukrara?* opens by itself.
- [ ] Close the sheet → *Not saved: you closed the password manager.*; tap the row again → *Continue* → unlock the
      vault → add the entry → *Saved to your password manager…*, the row reads *Save to password manager again* ·
      *Saved <date>*, the intro says it's saved, home's *Not backed up* is gone.
- [ ] *Save to password manager again* (pick the existing entry or a new one) → saved again, no error. Turn the phone
      while the sheet is open and close it → the card still says *Not saved…*.
- [ ] *Make a recovery code instead* from a card → the recovery dialog → *Copy and close* → *Recovery code copied.
      Paste it now…*.
- [ ] A new phone (#315): with the identity saved, `pm clear app.mauri.sukrara` and setup again up to *Your followers*
      with your glucose arriving: the password manager's sheet comes up by itself; picking *Sukrara · npub1…* fills the
      code and restores nothing until *Restore*. Close it instead: no message, the button and the field work; a tap in
      *Recovery code* offers the same entry over the keyboard. Password managers that always have something to open
      (KeePassDX) show the sheet with nothing saved too; the others show nothing.
- [ ] The restore side finds it: Backup › *Replace this identity* › *Restore another identity* (needs a live reading
      from this phone's own sensor) › *Restore from password manager* → the sheet lists *Sukrara · npub1…* → *That code
      is for the identity this phone already shares as. Nothing changed.* On a second emulator with the same password
      manager vault, setup's *Restore from password manager* takes it.
- [ ] Owner's phone (TEST identity, after `tools/install.sh phone`): the same with the real password manager; if it
      fails, Settings › Advanced › *Recent activity* shows the `password manager:` line with the error's type and number.
- [ ] TalkBack reads the row as a button (SPA's stock *double-tap to activate*), each card when it appears, its title
      as a heading; largest font and Spanish wrap the full-width buttons.

## Q25 Updates (Android, GitHub version)

docs/FEATURES.md › Updates (Android, GitHub version), #188. On an emulator only (never the owner's phone), a debug
build of the GitHub version (`:app:assembleFullDebug`) as the running version and a newer one (the same code with a
higher `apps/android/VERSION`, never committed) as the "release", both signed with the debug key; a third copy re-signed with
another key (`apksigner sign --ks other.jks`) for the refusal:

```sh
python3 tools/updates/serve.py new.apk --port 8765     # [--digest <64 hex>] lists another SHA-256
adb -s emulator-5584 shell pm grant app.mauri.sukrara android.permission.ACCESS_LOCAL_NETWORK   # 10.0.2.2 is local
adb -s emulator-5584 shell am broadcast -n app.mauri.sukrara/.debug.DebugReceiver \
    -a app.mauri.sukrara.debug.UPDATES --es server http://10.0.2.2:8765/
```

The command ends the app; open it again: with a test server it checks once at start (otherwise an hour after start,
then daily), but only once *Check for updates automatically* is on (opt-in: off as installed). `SYNTHETIC --ez on true`
for monitoring; `--ei cycle 135` brings a low (an alert), `--ei cycle 0` ends it.

- [ ] Opt-in, on a fresh install (`pm clear`): setup shows *Keep Sukrara up to date* right after the alert checklist
  (Step 4 of 8 for a wearer), its two buttons equal in size and style; *Not now* → the sensor step, About's switch off,
  and home never shows the banner (Settings › *Show closed tips* shows it again, then *Turn on* there). Again with
  *Turn on* → About's switch on. Back from the sensor step shows *Keep it on* / *Turn off*.
- [ ] An install from before (setup finished, the switch never stored; or `pm clear` + finish setup with the step
  answered, then clear only the `settings` DataStore's `updateChecks` and the `home-banners` file): no setup walk for
  it; home shows *Keep Sukrara up to date* after any *Finish setup* banner, *Turn on* → the snackbar *Sukrara checks
  for updates once a day…*, the banner leaves and About's switch is on; turning it off in About doesn't bring the
  banner back. *Not now* → *Tip closed* with *Undo* (brings it back). The Settings start page shows the same card at
  its top, before the clinic's.
- [ ] The Google Play build (`:app:assemblePlayDebug`): no updates step (Step N of 7), no banner on home or Settings.

- [ ] *Sukrara 0.x is available* arrives once, silent, under *Silent* in the shade, never in the *Glucose alerts*
  group; *Update* and *Release notes* (opens the test page); tapping it opens Settings › About. A second check of the
  same version posts nothing.
- [ ] *Update* while a low alert is showing: *Downloading…* with progress, then *… is ready to install* · *It installs
  once no alert is showing* (*Cancel*); nothing installs. Once the alert is gone, within the next retry (5 min, then
  longer) Android asks (*Install unknown apps* for Sukrara the first time, then *Update this app?*) → *Update*.
- [ ] The new version is running (About's version) and the glucose notification is back within a minute without
  opening the app (`adb shell dumpsys activity services app.mauri.sukrara`: MonitoringService in the foreground).
- [ ] The re-signed APK (serve it instead): *The update to 0.x didn't install* · *It isn't signed by Sukrara…
  keeps running; nothing changed.*; the running version is unchanged; nothing left in `files/no_backup/update` once
  refused. `--digest` with another hash: the same with *The file isn't the release's*.
- [ ] Android's own *Cancel* in its prompt: *Android didn't install it… keeps running* with *Try again*.
- [ ] Settings › About shows each state with its way out (Q19), *Release notes*, *Check again*; the *Updates* group's
  two switches (the second dimmed with *Needs the automatic check* while the first is off); search finds both.
- [ ] *Install updates automatically* on (Wi-Fi): after the check the update installs without a tap once allowed
  (or says *Android asks you to confirm this update* and offers *Install*); the new version posts *Sukrara updated to
  0.x* with *Release notes*.
- [ ] TalkBack reads every update row, the setup step's lines and both buttons, the banner and its two pills, and the
  notification's buttons; Spanish strings fit (the step and the banner at the largest font too).
- [ ] The release (not emulator): after publishing, the GitHub version on the owner's phone shows the update within a
  day, the asset is `Sukrara-<version>.apk` with GitHub's digest, and it installs and comes back monitoring.

## Q27 Garmin link (phone → Sukrara Aura) and the xDrip+ server page

Cheapest first: the simulator, then the owner's phone and watch (only after `tools/install.sh phone` and the face on the
watch; the watch shows the real value: check it against the phone, never photograph it).

- [ ] **Simulator** (debug build on `medium_phone`, `SYNTHETIC --ez on true`, `GARMIN_SIM --ez on true`, open the app):
      `adb forward tcp:7381 tcp:7381` and `adb forward tcp:17582 tcp:17582`; run the face in the Connect IQ simulator
      (`descentmk343mm`), *adb Connection › Start* (and *Settings › Use Device HTTPS Requirements* off for the fetch; put
      it back after). Within a minute the face shows the emulator's value and trend;
      *Simulation › Background Events › Temporal* makes it fetch (Share with apps › Garmin › *Watch faces*: *Sukrara Aura*
      "in use, asked this phone at <now>"). Stop the emulator's app: the face's value goes late, struck, then *No reading since*,
      counting from the reading's time.
- [ ] **Phone + watch**: Share with apps › *Garmin* says "<watch> has the <time> reading" within a minute of a reading,
      the time matching the phone's newest reading; the page's watch line says the same, with Garmin Connect's name for
      the watch;
      the face's value and arrow match the phone's card within seconds of the phone's notification changing.
- [ ] Force-stop and reopen Sukrara with the watch near: the page names the watch within seconds, never *No watch*
      (#315). Garmin Connect's *Nearby devices* permission off: "Garmin Connect can't use Bluetooth …" and *App info*
      opens its page; allowed again, the line goes within a minute or two.
- [ ] Walk away with the phone (or Bluetooth off on the phone): the row says "<watch> isn't connected"; the face goes
      late → struck → *No reading since* and Garmin's *No phone*; the page's line "Not connected · has the <time>
      reading"; back in reach, the face is current within a minute
      without touching anything.
- [ ] Watch restart, phone restart, Garmin Connect swiped away: the face shows the last reading aging right away, and
      is current again by itself (push on reconnect, or its 5-minute fetch).
- [ ] The main switch off: the row says "Off", the page's note "Your watch gets no readings from this phone", nothing
      more reaches the face (it ages out); on again: current within a minute. *Send* (an action button, a haptic)
      sends at once. *Garmin Connect* opens it. Pick another face on the watch: within 11 minutes *Sukrara Aura*
      says "not in use"; back, "in use" after its next fetch.
- [ ] *Other watch faces and data fields › xDrip+ server* opens the xDrip+ server page (also from Share with apps ›
      *Apps on this phone*): *Use xDrip+ server* on shows "Listening on 127.0.0.1:17580 · not asked yet", *Apps that
      read it* lists Garmin Connect with its icon and no switch; a face made for xDrip+ asking it updates "last asked
      at"; off again from either way in. Light, dark, largest font, Spanish: the action buttons' labels readable,
      nothing clipped.
- [ ] A low with the pill, a mute, a treatment: the face's pill and treatment field change within seconds of the
      phone's card.
- [ ] *Sukrara on your watch* has two rows (Sukrara, Sukrara data field) and *Watch faces* one per face (Sukrara
      Aura), each "not installed" until
      its app is on a watch; with an app on the watch (once built), its row says "asked this phone at <time>" after its
      fetch, and an entry or a mute it sends shows on the phone's home (the entry in the list, editable and deletable;
      the pill) as one the phone made. An entry sent twice is in the list once.
- [ ] TalkBack: the row and every page row read their text; each action button reads as a button with its label; the
      main switch reads as a switch with its note.
- [ ] **Another version** (docs/48 "When versions differ"; the gallery pages `garmin-update-watch` /
      `garmin-update-phone`, home's `garmin-update-banner*`, setup's `setup-garmin-update`, and the watch's `update-*`
      cases in the simulator): a watch app on a payload version this phone doesn't send shows its glucose and names the
      app to update; the phone's Garmin page, home's banner and setup's Garmin step show one notice, its *Update* opens
      the watch app's Connect IQ listing (or Sukrara's own update when the watch app is newer); updating clears every
      one of them without a tap. TalkBack reads the notice's title, text and button.
## Q28 Garmin watch face (Sukrara Aura)

- [ ] `uv run --with pillow --with pyobjc-framework-Quartz apps/garmin/aura/tools/garmin_test.py run <dir> [<core refs>]`
      (simulator, ~8 min): numbers for every case, 0 differences; open the worst `diff-core/` images: every red pixel is a
      glyph's edge (fonts rasterise differently) or a dial's anti-aliasing / its 16-bit colour, never a moved, missing or
      wrong-coloured element. `core_refs.mjs` makes the dial-less references.
- [ ] A pump user's face (docs/54 P3): `fields-pump` and `fields-pump-old` in `sim/` beside `ref/`: the treatment
      field starts with the drop and "12.6u" in rapid's colour, then ● 45g 35m (no ▼: the meal's insulin is the pump's);
      old: the drop and "0.25u" grey, nothing after it. `face_memory.py` (CI) counts a payload with a pump.
- [ ] The `dial-*` matrix and `halo-*` in `sim/` beside `ref/` (the run's references): each dial gathers at the bead's height,
      spreads with how far out of range, grey and dashed when old; no dial line touches a digit (never a strike-through)
      with the halo on outline or box.
- [ ] Look at `sim/` for the safety states side by side with `ref/`: old (struck, grey, hollow bead, no
      arrow), no reading since (no figure anywhere), LO / HI (no number, a ring), very low (white on red), warm-up,
      sensor ended, nothing paired. The time is readable in every one, always-on and night included.
- [ ] The run's "always-on" lines: every `aod-*` case under 10 % luminance (very low and LO the brightest). Simulator ›
      Settings › Display Mode › Always On on the very low and LO cases: no luminance warning.
- [ ] On the watch, a new reading while awake: the bead, trail and arrow glide (0.9 s); the sweep steps once a second.
- [ ] On the watch, always-on on: a notification while the screen is dim, left untouched until the watch goes back to
      the face; then a menu left the same way. The face stays (#223: no new Sukrara Aura entry in
      `GARMIN/Apps/LOGS/CIQ_LOG.YML` / `.BAK` over USB).
- [ ] On the watch, a few times: open a menu, go back to the face and lower the wrist at once. The face stays (#365), at
      most one plain frame (the time and the value in the watch's font).
- [ ] The sides (`sides-*`, `sensor-rail-*` in `sim/` beside the references): the glucose rail mirrored on the left (up
      still higher, the dial's focus on its side), the battery and sensor labels right-aligned on the right, both marks
      only with both labels, the warm-up bar, `--` without dates; the run's "combinations" line 0 overlapping. On the
      watch: Customize › Left side / Right side change the face at once; with a sensor rail in the sensor's countdown
      the bottom field stays the person's own (the rail is amber), and the sensor rail's days match the phone's sensor
      page.
- [ ] On the watch (`tools/install.sh watch`, then the owner selects the face): it draws, Customize opens and every
      setting changes the face; Private hides the value and touch and hold shows it for 5 s; Spanish with the watch in
      Spanish.
- [ ] On the watch, the fields (#240): Top field 2 set beside Top field 1 sits side by side, alone it's centred; every
      field in a slot shows the watch's value (the same number as Garmin's own face or widget: steps, heart rate, Body
      Battery, stress, pulse ox, sleep score, weather and forecast, sunrise, pressure, altitude, calendar event, training
      status, race predictions) or `--` where the watch has none; a value changes on the face within a minute or two
      of the watch's own.
- [ ] On the watch, raise the wrist a few times with Do Not Disturb off: the full face at the panel's brightness,
      never the always-on look. After the next fetch, `adb logcat -s Sukrara.Garmin` shows each `X@<t>` followed by
      `Dw@<t>` within a second (docs/43 "The screen").

## Q31 Garmin data field

- [ ] `uv run --with pillow --with pyobjc-framework-Quartz apps/garmin/field/tools/field_test.py run <dir>` with
      `CIQ_DEVICE` = `descentmk343mm`, `fenix7`, `fr255s` (simulator, ~4 min each): OK, no case over its budget. Open
      `pairs/` (simulator | app.js): every form (whole, half, band, quarter, cap) the same as the reference, the value
      and arrow where the reference has them, the sparkline only where it has it; every red pixel in `diff/` a glyph's
      or a line's edge, never a moved, missing or wrong-coloured element. A NOTE (the design changed), a new or changed case: look at every pair, then
      `--update` and commit `expect.json`.
- [ ] The safety states in `pairs/`: low and very low a block in the band's colour (white on AMOLED, black on the MIP
      reds), late with the reading's time, old grey and struck with a hollow end and no arrow, "---" from 20 min,
      *Waiting for phone* before the first message, LO / HI without an arrow.
- [ ] `apps/garmin/tools/link-test.sh field`: every test passes (the place from the obscured sides, the activity's
      file, the forms).
- [ ] On the watch (`tools/install.sh watch`): add the field to an activity's data screen in a 1-, 2-, 3- and 4-field
      layout; each slot shows the form the reference has for that room, the value the phone's, the sparkline moving
      with each reading. Start the activity with the phone away for 6 minutes: the value turns grey and struck, never
      current.
- [ ] Alerts › Connect IQ on for that activity, then a low on the phone: the field's alert page (red, the bell, *LOW*,
      the value) and a vibration, once per new kind; it dismisses as Garmin's do. Off: only the vibration.
- [ ] *Record glucose* on (Connect IQ app): after the activity, Garmin Connect charts *Glucose* in the person's unit,
      with a gap where the reading was older than 5 minutes. Off: no glucose chart.

## Q32 Garmin watch app (Sukrara)

- [ ] `uv run --with pillow --with pyobjc-framework-Quartz apps/garmin/app/tools/app_test.py run <dir>` (simulator,
      ~5 min a watch) with `CIQ_DEVICE=` each watch of its `DEVICES` (one per screen class family: descentmk343mm,
      fr265s, fenix843mm, fenix847mm, fenix9pro51mm, fr255s, fenix7, venusq2, venux1): no FAIL (every case's input as
      `contracts/watchface/app/expect.json[<watch>]` says, every picture within its budget against
      app.js's, drawn in the run into `ref/`). Open `pairs/` for the cases you changed: simulator | app.js on that class, the same
      elements in the same places and colours (fonts edge differently; MIP: the 64 colours and the dithers; the %
      column is app.js's approximation, SPEC §4.1). A NOTE means app.js draws differently now: look, then
      `app_test.py update <dir>`. A build with a size the class lacks prints `FONT|missing|<key>` in the log.
- [ ] Each screen against SPEC §12 in the simulator (`monkeydo apps/garmin/bin/Sukrara-debug.prg descentmk343mm`, the
      phone faked by `apps/garmin/tools/fake_phone.py`): glance → page 1 ↔ page 2; START → the list → a kind → amount →
      hold to log (let go: back) → Logged with Undo; Mute alerts → a length → Alerts muted with Undo → page 1 with the
      muted pill; Muted → Unmute / Change time (BACK returns to Muted); every BACK as SPEC §12 says.
- [ ] A pump user (docs/54 P3, SPEC §8b): the `pump-*` cases in `pairs/` on each class: active insulin first ("12.6u"
      under a blue drop), the state beside it ("+35%" amber, "Temp Target" on two lines, "Stopped" red), the meal's carbs
      and not its insulin; `pump-old-*` the amount struck grey with its age, no state; on the glance each place as wide
      as its words, the value never overlapped (a place that doesn't fit is left out). `fake_phone.py --app-case 6`
      shows it live; at its `lost` the pump places go and the metric's ring comes back.
- [ ] Waiting for your phone: a fresh install with no payload (Simulation › Delete app storage, no fake phone): the
      glance and the app say *Waiting for your phone*, START opens nothing but *Open on phone* (→ *Look at your phone*,
      5 s), the Log complication opens the same page; start `fake_phone.py`: page 1 replaces it within seconds.
- [ ] **Closed: no Garmin watch gets a key** (#429; every phone version until the one that opens it). With the new watch app log 5 g of carbs, the phone near and unlocked:
      *5g not logged yet* stays, its page says *Log it on your phone: can't be sent yet* with *Send now* greyed, and the phone has nothing of it after two readings, nor *Not
      logged from your watch*. *Mute alerts*: *Not muted yet*, gone 10 minutes later, and the phone's alerts never went quiet. *Undo* takes the 5 g away.
- [ ] **What you log and mute reaches the phone** (#429; a phone version that gives the watch its key: none is out yet; a real phone and watch, `adb logcat -s
      Sukrara.Garmin` beside them). Only a real pair shows it:
      - before the update, on the watch: log 1 g of carbs and press *Mute alerts › Until I unmute*; both say *Waiting for the phone*.
      - **5 g logged on the watch before the update** (the owner's own, 26 December, about 11 am; both apps from before): install the new watch app first. Page 1 says *5g not logged
        yet* over the glucose; the tap opens *5g carbs · 11:…*, how long it has waited, *Log it on your phone: can't be sent yet*, *Send now* greyed (so it stays with every phone version that gives no key yet). Leave it there and update the phone to the version that gives it. Within a minute of
        the next reading page 1's line is gone, the watch says *Not logged*, and the phone *Not logged from your watch* with the 5 g at that time. **They must be listed, not logged**: home's list and
        its graph have none at that time, and active insulin and the quiet after carbs don't change. *Log* there: once, at its own time. (After a day it can only be removed.)
      - Update the phone alone, and don't touch the watch: within a minute of the next reading the log says *watch entry: When* and
        *watch mute all: doesn't say when it was pressed, not done*; the watch's *Waiting for the phone* goes; **no alert is muted**
        (home, the watch's pill); *Not logged from your watch* is up without a sound, and its tap opens the Garmin page with the carbs
        and their time. *Log* → in home's list at that time, once.
      - With the new watch app the same, but its *Waiting for the phone* turns into *Not logged* on the glance (high colour, beside the value or instead of
        the pill), and opening the app says *Not logged*, the carbs with their time and *Log what's missing on your phone*. It stays until a press; then
        it is gone from the glance too. In Spanish: *No registrado*, *Registra en tu móvil lo que falte*.
      - A key on its way: remove the new watch app and install it again, open it the moment it is there and log 1 g of carbs: *Logged*, or, when
        that came before the first message with the key, *Not logged* on the watch and in the phone's list. Never logged and listed both.
      - Log 1 g of carbs on the watch: *Logged*, and in home's list within seconds; *Undo* takes it away on both. With the phone's
        Bluetooth off for 15 minutes: *Not logged yet*, then logged at its own time.
      - **What waits** (SPEC §6.1), the phone's Bluetooth off: log 5 g of carbs. *Not logged yet* with *Send now* and *Undo*; leave it alone for 10 s: page 1, *5g not logged yet* over
        the value. START: the same words over the list, the first kind selected. UP and START: its page. *Send now*: *Sending*, and back. BACK, Bluetooth on, open it again: it turns into *Logged* by itself,
        and home has it once, at its own time.
      - The same with *Undo* instead: *Undone*, no line any more. Bluetooth on: nothing arrives, also 10 minutes later.
      - On its way: Bluetooth on, Sukrara on the phone force-stopped, log 5 g: *No answer: open Sukrara on your phone*. *Undo*: *Not undone yet* or *Undone*. Open Sukrara: the line goes within 5 minutes, at
        once with *Send now*, and home has no 5 g (or has had it for a moment; never after the line went).
      - Two entries and *Mute lows › 30 min* with Bluetooth off: *3 not sent yet*; the list has three rows with their times. The mute's page: *Lows still ring until your phone is near*, *Waits … to …* 10
        minutes later. *Undo* it: the other two stay. In Spanish: *3 sin enviar*, *Aún sin silenciar*, *Las bajas aún suenan: falta tu móvil*; no word cut.
      - *Mute alerts* with the watch app from before: *Not sent*. With the new one: *Alerts muted*, the phone's pill too; *Unmute*
        ends it. With the phone's Bluetooth off: *Not muted yet*; 15 minutes later on again: nothing is muted.
      - On Garmin's notification of a low, *Mute lows 30m* (the new app): *Lows muted for 30 min* only after the phone did it, with a short
        buzz, long enough to read before the app closes; with the phone's Bluetooth off, *Waiting for the phone* after 8 s.
      - Restart the phone, unlock it, log again: *Logged* (the same key).
      - With the phone's Bluetooth off, *Unmute* on the watch, mute the same alerts on the phone 6 minutes later, Bluetooth on: they stay
        muted.
      - With a pen's dose in the log and the phone's Bluetooth off, log the same insulin on the watch and leave the app; Bluetooth on: the
        glance says *The phone has a question*, and the app asks *Already logged by your pen?* when it opens. *Cancel*: the glance's line
        goes and nothing is logged.
- [ ] The app's alert: with the app open, a payload whose `ring` gains a kind (`fake_phone.py --app-case 1`): the
      alert screen comes up with the backlight and a vibration (Simulation shows it), no Garmin notification as well;
      *Treatment* opens the amount on carbs (lows) / rapid (highs); *Remind less* → done with Undo, the button turns to
      *Remind as usual* on the next payload; *Mute* → that side's lengths; BACK leaves it; a payload with no ring closes it.
      With *Sparkline on alerts* off (Connect IQ app settings): the value and arrow, bigger.
- [ ] An alert that the phone can't sound (#377; a watch with the app, the phone locked and connected to Android Auto, its player stopped with
      `kill -STOP $(pidof mediaserver)`): the watch buzzes when it comes and again each minute, and has the alert all the time, but for the
      moment between the two messages of a try (`Sukrara.Garmin`: two *push app* a try). Its *Mute*, or `kill -CONT` and the phone's sound, end it.
- [ ] On the watch (`tools/install.sh watch`; the 9.3 simulator crashes showing one): a real low from the phone with
      the app closed and the phone locked → Garmin's notification (one buzz) sooner after the phone's ring than the
      30 s of 2026-11-23 (`Sukrara.Garmin` in logcat: *push app* before *push aura*), its icon the bell in the alert's
      colour, *Low 62* and
      *Falling · 20:41*; opening it shows the app's alert, an action does what it says once (not twice); with the app
      open → only the app's alert. Spanish with the watch in
      Spanish: no text cut, the alert words in capitals with their accents.

## Q20 The person and the feel

Every app change (CLAUDE.md *Design from the person's life first*, *Make it juicy*; user, 2026-10-23).

- [ ] The feature's spec (PRODUCT.md or the round's notes) answers: why the person wants it, the contexts they'll use
      it in, what it takes off their mind, what triggers the action and whether that can be detected or prompted, how
      it's discovered, what people say online and what other apps do (judged).
- [ ] Nothing blocks the person unless a confirmation already existed there or safety demands it.
- [ ] Every action answers within ~100 ms: a visible change, and a haptic where the platform uses one (confirm /
      reject); motion shows where things came from and went; numbers that change animate; no jank on a mid-range phone.
- [ ] With reduced motion / remove animations on, and with TalkBack / VoiceOver, everything still works and reads well.


## Q30 Source: whose glucose and where it comes from

docs/44 Person × Source; FEATURES.md *Source*. Emulator / a dev Mac with synthetic data only.

- [ ] Android, from someone else's glucose to yours with a follower (#402; two emulators and the local relay, Q22): LibreLinkUp's
      fake on the first, treatments logged there for them; Settings › Source → *yours* → your sensor, *Delete and continue* → the
      follower's list and graph never show one of those treatments or readings; log one of yours: it comes. The same in the other
      direction, then a treatment logged for them, and back to yours within the hour: the follower never gets it.
- [ ] Mac, *No data* of a source that gives nothing (#353; a dev Mac with a fake LibreLinkUp / CareLink on loopback, or
      `NoDataAlarmTests`): with readings on the card, stop the fake, quit and open Sukrara: the panel says *No answer from
      LibreLinkUp* and *No data* rings within 20 min. The same after going to another source and back, and for another
      person (20 min from the change). Open it with the fake running after an hour closed: nothing rings. *Sign Out*:
      nothing rings.
- [ ] Mac, a high quieted by insulin, quit and open Sukrara with the fake stopped: no high rings; *No data* does, and names
      the last reading.
- [ ] Mac, the Keychain locked at the start (lock the login keychain): the panel and Settings › Source say *Can't read your
      LibreLinkUp account from the Keychain. Retrying…*, no sign-in form; unlock it: glucose comes by itself, or at once
      with *Try Again*. English and Spanish.
- [ ] Mac, a low up (the fake at 62), quit, stop the fake and open Sukrara within a few minutes: the low is still shown, no
      sound; start the fake at 110: it goes at the first reading.
- [ ] Mac, the update from 0.23.0 (#323, once, before the first release with it): a Mac account with 0.23.0 that has read two
      LibreLinkUp people (or Nightscout sites) with treatments entered on it, then the new version over it: the person read
      has their whole graph and treatments, the other is in *Also saved on this Mac* with their name and date, and
      `~/Library/Application Support/app.mauri.sukrara/librelinkup` holds only `reads.json`. Then 0.23.0 over it for a day,
      with a treatment entered, and the new version once more: everything of all three is there, once.
- [ ] Mac, another Juggluco on the network (#323), address blank, a phone with Juggluco read before: turn its web server off
      and another phone's on → the panel says *Another Juggluco answers on this network*, *Answer…* opens Settings › Source
      with *Is it the same person?*; Return and Escape both cancel, and the graph has nothing of the other phone. Turn the first one's on again →
      it is read with no question. Both on, the first without a sensor for 20 min → the question about the other one; *Cancel* → the first
      stays the source. A new sensor started in the first phone while the Mac sleeps → no question.
- [ ] Mac, asleep for an hour or more with Wi-Fi off at the waking (#353): no sound for 2 min, then *No data*; with Wi-Fi on:
      no sound. The same on a Mac that follows a phone.
- [ ] Mac, *Also saved on this Mac* never offers whoever is read (#323): open Sukrara with the fake stopped, the password
      refused, or the Keychain locked → Settings › Source doesn't list them. Read another person → the first one is listed;
      *Delete…*, pick them again → their glucose comes at once, with nothing from before.
- [ ] Mac, Nightscout with *Treatments both ways* and a test site with insulin and carbs of today (#323): type another
      address → *Someone Else*; type the first one again → *Same Person*. The site's treatments page has each entry once.
- [ ] Android and Mac, a Nightscout test site reachable at two addresses, the first of which you can switch off (#356), *Treatments
      both ways* on, connected to the first: log three doses in Sukrara, a minute between them, and wait for the next reading. Switch
      the first address off and leave it off: Sukrara must not read what comes now before the move. At the second address, Reports ›
      Treatments, correct the first dose and delete the second; Sukrara still shows all three as they were. *Connect* with the second
      address → *Same Person* (Android: *It's mine*). The site and Sukrara show the corrected dose and the third, and the deleted one
      nowhere, also after two more readings.
- [ ] Android and Mac, two Nightscout test sites (#356), *Treatments both ways* on, doses of the last hours on the first, one of
      them deleted in Sukrara and gone from the site: *Set time automatically* off and the clock 30 h ahead, wait for a reading of
      the first site, change to the second → *It's mine* (Mac: *Same Person*), wait for a reading, *Set time automatically* on. At
      the next reading every dose but the deleted one is in Sukrara and on the second site, once. Again with the clock 40 days
      ahead (a site whose certificate has expired by then doesn't answer: nothing changes until the clock is right).
- [ ] Android and Mac, two Nightscout test sites (#356), *Treatments both ways* on: log two doses with the first, change to the
      second one's address → *Same Person* (Android: *It's mine*), delete both doses on the second site and wait for Sukrara to
      lose them. Back to the first address, the same answer: both doses are on the first site, once, and in Sukrara. Android: once
      more, with *Force stop* right after the answer, then Sukrara opened again.
- [ ] Mac, *Deny* on macOS's question about the Keychain (a build signed another way asks): one question, then *Sukrara
      isn't allowed to read your LibreLinkUp account*; sleep and wake the Mac, turn Wi-Fi off and on: no question comes
      back; *Try Again* asks, *Always Allow*: glucose comes.
- [ ] Mac, the clock set 10 min back with *Set time automatically* off: *This Mac's clock is behind* under the card, *Date &
      Time Settings…* opens that page; set it right: the line goes at once, also without a network.
- [ ] Fresh install: setup's *Whose glucose* shows two illustrated cards (light and dark), nothing preselected; a pick
      lifts its card, the ring breathes once, a tick; with *Remove animations* it snaps. TalkBack reads "radio button".
- [ ] The maps' dots (both apps): they leave as the page opens and again every 9 s, all maps of a page together, slowest
      over the internet (dashed) and fastest from app to app on the phone; still
      with reduced motion, and starting from the devices when a map scrolled away or a covered window comes back (#363).
- [ ] *Yours* → *Do you use an insulin pump?* (*No* first; each group has its map) → Source, the Libre 3 *Recommended*;
      *Someone else's* → Source at once, *Their Sukrara* first. Back from Source returns to the pumps, then to the cards;
      nothing stored but the pump's answer. *MiniMed 780G* goes straight to its own step, *Omnipod 5* opens its page over the
      source step, which then starts with *With your Omnipod 5*.
- [ ] No data after a change of person (#354, Android, *No data* at 5 min): the phone reads yours; Settings › Source → someone
      else's → LibreLinkUp (the fake), signed in two minutes later, its newest reading 2 h old and nothing newer: the graph
      shows, and *No data* rings at once. The same with a Nightscout site that has no readings: it rings 5 min after
      connecting. The same without signing in, for 30 min: it never rings.
- [ ] Settings › Source, each of: a pen user, a 780G (also with MiniMed Mobile out of the pump's reach, and beside a Libre 3),
      an Omnipod 5 (also without the notification access), AAPS, a Nightscout site with a pump, Tandem, *Pump not listed*, a
      followed Sukrara, nothing yet: the map and the rows say the same thing, nothing that isn't shown looks in use,
      TalkBack reads the map as one sentence and each row with its state, 2x text turns the map. *Choose pump* › *No pump*
      with an Omnipod 5: at once, *Undo*; with a 780G: *Choose source* says why, Back keeps the pump. The search finds
      *Choose pump*, *Choose source* and *Whose pump* (try "omnipod", "bomba").
- [ ] Updated from 0.25.0 with a pump (Android; install 0.25.0, finish setup, turn on *I use an insulin pump* and Omnipod 5's
      reading, log a set change, then install the new build over it): home says *Choose your pump* within half a minute and has no
      close; *Choose pump* has Omnipod 5 first, ticked, nothing chosen until *Use Omnipod 5*; the set's reminder still comes; *No
      pump* ends the notice and the reminders. Until the answer a high shows no *Take insulin* (home, the widget, the
      notification, the watch). *Use Omnipod 5*: its next notification is read (active insulin within a minute), without
      restarting Sukrara; the same after choosing another pump for 10 s and Omnipod 5 again. The same with a Tandem (only the switch on): the notice says the pages stay off.
- [ ] The Mac's Settings › Source, each of: CareLink with a 780G, a Nightscout site with a pump, LibreLinkUp without one, a followed
      Sukrara, Juggluco on the network, nothing yet: the map and the rows say the same, a row opens its page, ⌘[ and Esc go
      back. *Choose Pump…* from Graph, Metrics, Infusion Set and Source opens the same sheet; *No pump* with CareLink goes on to *Choose
      Source*, *Cancel* leaves everything. An online source not set up: its page, back, nothing changed; signed in: both change at once.
- [ ] The Mac's EasyView (a synthetic account): signed in from *Choose Pump…* › *Medtrum Nano*, *Is this Ana's pump?* comes by itself
      and Return, Escape and *Cancel* leave it hidden; the yes shows it in the panel; *Someone Else's* hides it; another LibreLinkUp
      person, another account or *No pump* takes it off at once; with Juggluco on the network nothing is asked. VoiceOver reads the
      map as one sentence, the rows with their state, the question whole.
- [ ] Settings › Source: *Whose glucose* and *Choose source* open the steps alone (no *Step N of M*); *Whose
      glucose* → *Continue* → the source, Back → the cards again (the pick kept), Back → Settings › Source unchanged; a
      change says what changes (*Switch to …?*; from their Sukrara to Juggluco nothing about a sensor), a change of
      person with history asks *Delete the earlier history?* (*Export CSV first*, *Cancel*). The source's row reads *just
      now* / *2 min ago* / *None yet*. Juggluco not installed: *Connect Juggluco* says so. Press a person card: the
      ripple stays inside its rounded corners.
- [ ] Their Sukrara: the follow rows and *Settings from* are on its page under Settings › Source; Settings › Sharing says sharing is for
      your own glucose and leads there. *Stop following* → setup.
- [ ] Juggluco's history (#299; emulator: a fake Juggluco on the phone's loopback serving synthetic months with
      `count` / `interval` / `find[date][$lt]` honoured, e.g. `adb reverse tcp:17580 tcp:<port>`; never a real phone):
      setup with Juggluco says *Your history is coming back* (*Continue* only); right after the first reading the fake
      logs pages `count=5000&interval=270&find[date][$lt]=…` about one a second, each below the last, to its first
      reading; Settings › Source › *Juggluco* › *Bring back your history* says *Bringing back readings: back to …*, the day moving
      back, then *Juggluco's history comes back by itself*; the graph scrolls back months, the report has them. A tap
      while it runs → *Stopped: tap to continue*, nothing by itself on the next connection; a tap goes on where it
      stopped. The fake answering 500 → *Juggluco didn't answer: it tries again later*, the glucose stays live.
      Force-stop mid-way: the glucose comes at once, the read-back goes on 30 minutes after it started, from about
      where it got to. Juggluco stopped for 5 hours, then back: the gap fills (the reconnect asks ~310 minutes). Mac
      (Juggluco on this network, the same fake on the LAN; or the snapshots `settings-source-juggluco-history-*`): the
      *History* row with *Stop* / *Bring Back Your History*, the same states; VoiceOver reads each change.
- [ ] An install updated from a version before #213 (wearer, Juggluco, follower): monitoring and alerts keep running;
      setup opens on *Whose glucose* preselected; answering the same deletes nothing; Back → home's *Finish setup*. A
      wearer with history but no pairing (emulator: `run-as app.mauri.sukrara rm files/state/source*.json` under
      `/data/user_de/0/app.mauri.sukrara` after `SYNTHETIC`): *Yours* preselected, *Someone else's* asks *Delete the
      earlier history?* (never keeps your readings as theirs).
- [ ] Mac: setup's *Whose glucose* (two cards side by side, someone else's in purple) and *Source* (radio rows), neither
      with *Skip*; Settings › Source pane; Juggluco on the network chosen while following someone shows Juggluco only;
      back to *Their Sukrara* shows the wearer at once; *Changing the source keeps the person…* only while following; an
      unanswered Mac's banner has *Answer…* (setup's two steps).
- [ ] Nightscout (FEATURES.md *Nightscout as a source*): against a local fake site with synthetic data (`adb reverse`
      to `http://127.0.0.1:<port>` on the emulator; never a real site). Source → *Nightscout* (Online group) → Connect:
      a wrong token says so under its field, plain `http://` to another host says *Use https://*, a pasted
      `…/?token=…` connects without typing; connected → *Reading received*; *Later* → home's *Finish setup*.
- [ ] Stop the fake site: home (once the value hides) and Settings › Source say *No answer from …* with *Try again*;
      airplane mode: *No internet*; a refused token: *Sign in again* opens Connect with the address filled in.
- [ ] Treatments both ways: an entry logged in Sukrara appears on the site; one added on the site appears read-only
      (*from Nightscout, change it there*, no edit or swipe); deleted on either side, it goes on the other. A
      read-only token says so on Settings › Source. Upload to the same site says *Your source…*; Tidepool shows its
      *Glucose and treatments from Nightscout* switch off.
- [ ] Sensor life: a *Sensor Start* on the site 30 min ago → warming up; 16 days ago → *Sensor ended*, no no-data alarm.
- [ ] Everything, then missing days, by themselves (#299; a local synthetic site serving 3 years with
      `find[date][$gte]` / `$lt` / `count` honoured, `adb reverse`): a fresh install connects your own site → right
      after *Reading received* the site logs read-back pages (`$lt`) about one a second, from the live day back to its
      first reading; setup's last step says *Your history is coming back* ("Everything your Nightscout site has…",
      *Continue* only); Settings › Source › *Bring back your history* says *Bringing back readings: back to …*, the day
      moving back; home shows the 7- and 30-day metrics without a tip; the graph scrolls back years; then *Missing days
      come back by themselves*, and later reads ask nothing older than 90 days by themselves. Force-stop mid-way and
      open again: the glucose comes at once, the read-back waits until 30 minutes after it started, then goes on from
      about where it got to (the site logs the last page or two again, never from the live day). A tap while it runs →
      *Stopped: tap to continue*, what came stays, nothing by itself on the next reads; a tap goes on where it stopped;
      once everything came, a tap reads everything again (nothing twice). Pages answering 500: *Your site didn't answer:
      it tries again later*, the glucose stays live, the next try goes on where it got to. Someone else's site: no
      read-back by itself. Mac (a site on this Mac or the snapshots `settings-source-nightscout-fill-*`): the same on
      *History* with *Stop* / *Bring Back Your History*; quitting mid-way and opening again goes on from the last 10,000
      readings stored; *Add Treatment* during a read-back lets it go on (never *Stopped*); the panel's metrics and the
      Glucose Report include the days read back once it ends.
- [ ] Sensor start and length (decision 10): a site without a *Sensor Start* → Settings › Sensor says *Start not known*
  with *Set start*; the sheet refuses a time later than now and a start whose length is over; *Save* → warming up /
  running, the reminders follow; a start whose length has just passed while readings come (*Lasts* made shorter) → *… past
  its end* and *Applied a new one?* with *Set start*; a *Sensor Start* posted on the site later replaces it; the bin → not known again, *Undo* → back;
  switching the source and back → gone. LibreLinkUp: *Lasts* 14 → the card's time left and the end move a day at once;
  Mac: the same in Settings › Source › *Sensor*. *Sensor ended* notification's *Replace sensor* with an online source
  opens Settings › Sensor.
- [ ] Mac: *Do you have Sukrara on your phone?* → *No · Read it online* → Nightscout → Connect; the panel's states;
      Add Treatment works on this Mac's log, the site's entries are read-only.
- [ ] LibreLinkUp (FEATURES.md *LibreLinkUp as a source*), on the emulator against the fake only (never a real account:
      `tools/librelinkup-probe/fake.py` + the `LIBRELINKUP` debug command, docs/DEVELOPMENT.md): Source → *LibreLinkUp*
      → Connect: with a LibreView account signed in, *Sign in as …* in one tap (refused, `wrong` as the LibreView
      password: the form with the email filled in, the refusal under the password); *Use another account* → the form; a
      wrong password says so under the field; `login=terms`, `login=ratelimit`, `login=redirect`, `login=version` (signs
      in, every call names 4.18.0); several people → *Whose glucose?*; no one → the invite instructions and *Try
      again*; connected → *Reading received*. History step: *Your last 12 hours came with LibreLinkUp* → Import history;
      a LibreView file over the same hours adds only the older readings (`run-as … sqlite3`: no two readings of two
      sources within 2 min).
- [ ] LibreLinkUp's states (the fake's `_fake` switches): `stopped=1` → home *Late* (the age), after 15 min *No readings
      from LibreLinkUp* with the Libre app as the place to look; `stopped=0` → back by itself, the gap filled with the
      graph's points; `calls=expired` → one new login, no state shown; `calls=version` → the next call names the version
      asked for, no *Stopped*; `calls=terms` / `ratelimit` / `retired` / `down` → their words and exit on home and
      Settings › Source; `people=none` → *Pick again*; the fake stopped with the network off → *No internet*;
      `sensor=new` → a new sensor on the card (warm-up while it has no readings); Settings › Source and Connect say
      *Sensor warming up · ready at …* (not *Nothing new*), and Connect's *Continue* goes on (Mac: no *Reading received*
      for the old sensor's reading).
- [ ] LibreView maintenance (docs/45; signed in after `login=redirect`, so the account's region is `eu`):
      `maintenance=1` → Settings › Source *LibreView maintenance until …* (clock mark, no error colour, no *Try again*);
      after 20 min home's reason *LibreView maintenance until …* with *Change source* (and *Read the sensor in Sukrara*
      only for your glucose with `pt=4` and no loop or pump app installed), the card and widgets *LibreView maintenance* /
      *until …*, the glucose notification's line, the no-data alert on time with *No data · LibreView maintenance*;
      `until=none` → the same without a time; `maintenance=0` → back by itself within 5 min. `ahead=600` → Settings ›
      Source *Next maintenance · … today, …*, home's quiet line under the card (tap → Settings › Source); `ahead=50` →
      one silent notification (*LibreView maintenance at …*), not again after a restart. A sign-in during it → the
      neutral *LibreView is down for maintenance…* notice. TalkBack reads the card's maintenance.
- [ ] Settings › Source › LibreLinkUp: account, whose glucose, sensor, status with its exit (*Sign in again*, *Try
      again*, *Pick again*); *Sign out* is confirmed. Tidepool shows *Glucose from LibreLinkUp* (on).
- [ ] LibreView beside the Libre app (FEATURES.md *LibreView upload* "Beside the Libre app", docs/45), emulator and the
      fake only (it serves LibreView's app API under `/lv/` too and acts as LibreView does: one session per app
      identity, a sign-in on the Libre app's identity stops its readings and prints `!!!`): the LibreView account and
      Share with apps › LibreView on → *Beside the Libre app* says *FreeStyle LibreLink* and *log in one app only*,
      *Glucose* says the Libre app sends it; log a dose → the fake prints `LibreView upload as librelink: 1 entries,
      0 glucose` and never a `libre3` sign-in (`/_fake` lists the sign-ins); `dtid=40067` → uploads as `libre3`, never
      `librelink`; `dtid=40069` → *Paused: LibreLinkUp doesn't say which Libre app…*, nothing sent, home's rows
      *Waiting for LibreView…*; `lvother=1` + `lvexpire=1` → *Another device sends as FreeStyle LibreLink* → *Take
      over* (the dialog says the Libre app isn't affected). Watchdog: `lvmerge=1` + `lvexpire=1`, log a dose (a new
      sign-in stops the fake's readings) → after 10 min the status *Stopped since …* and home's *The Libre app stopped
      uploading* (*Fix* → the page); `stopped=0`, the status row → *Send again* → the next dose goes up.
- [ ] The move (the owner's phone, with the Libre app holding a running Libre 3 and LibreLinkUp as the source): *Read the
      sensor in Sukrara* → *Take the sensor from the Libre app* (what the Libre app loses, *Open the Libre app's info*)
      → force-stop the Libre app → *Take over* → tap: the source becomes *Sukrara reads your sensor* by itself, the
      graph keeps one line through the switch (no doubles), the sensor's start is unchanged, LibreView offers *Take
      over*. Way back: *Where it comes from* → *LibreLinkUp*, scan the sensor with the Libre app.
- [ ] Mac with LibreLinkUp (a debug build against a fake LibreLinkUp, or `sukrara-snap windows|shell` with
      `SUKRARA_SNAP_ONLY=setup-connect-librelinkup,settings-source-librelinkup,panel-librelinkup`; never a real
      account on a test run): *No · Read it online* → whose glucose → *LibreLinkUp* → *Sign in to LibreLinkUp*: Return
      signs in, AutoFill offers a saved sign-in, a wrong password says so under the field (reject tap), too many
      attempts / no answer / no internet / stopped as a notice; several people → *Whose glucose?* → *Choose*; no one →
      the invite instructions, *Try Again*, *Change Account*; connected → *Signed in as …*, *Reading Ana Example's
      glucose.*, *Reading received* (tap, VoiceOver hears it) → *Continue*. Settings › Source › LibreLinkUp: status
      with its exit, *Account* + *Change Account…* (*Keep This Account* back), *Whose glucose* menu (another person
      with readings here asks first), *Sensor*, *Sign Out of LibreLinkUp…* confirmed. The panel: *LibreLinkUp* path
      badge; a refused password → *LibreLinkUp refused the password* + *Sign In Again…*; not signed in → *Sign In…*.
      Add Treatment writes this Mac's own log (nothing uploaded); Spanish and VoiceOver on every step.

- [ ] **One person, one link** (docs/44 Appendix G, `contracts/sources/link.json`; FEATURES.md *Source*): two emulators
      (wearer + follower) over the local relay, and a Mac dev run; fakes only (the local relay, the fake LibreLinkUp, a
      Nightscout stub). On a linked device every other source is still in the picker; picking one asks *Keep following
      <name>?* naming the picked source (LibreLinkUp, Nightscout, Juggluco, your sensor: each reads right); *Keep
      Following* (Return / the default) changes nothing. *Stop following* asks only what `link.json` says (settings only
      with *Their settings* that differ from the defaults; history only when something was received; Android's person
      change asks the deletion with *Export CSV first*); *Cancel* changes nothing. After each transition, what's left
      behind:

      | Transition | Sockets / Bluetooth | Stored accounts | Settings in use | Alert role | Treatment log | Wearer's list |
      |---|---|---|---|---|---|---|
      | Linked → other source → *Keep Following* | relay (and Bluetooth) open, as before | as before | as before | mirror or own, as before | the wearer's | following |
      | Linked → other source → *Stop Following* (keep settings, keep history) | no relay socket, no Bluetooth to the phone | the new source's; the follow key gone | the wearer's values, now this device's own; *Settings from* not shown, panes editable | own engine on the new source | the new source's own log; the kept wearer entries read-only, never uploaded | told (`leave`): the device leaves the list |
      | Linked → *Stop following* (Sukrara's defaults, delete history) | none | none for the link | the mirrored rows at their defaults | none until a source is picked | empty | told |
      | Linked with *This device's own* → leave | none | the follow key gone | this device's own, unchanged (no settings question) | own engine | the new source's | told |
      | Follow ended (the wearer removed the device) → other source | none (already closed) | the follow key gone after the leave questions; no *Keep following?* | as answered | own engine | the new source's | (already removed) |
      | Android: someone else's glucose (link) → yours | none | the follow key gone | as answered | wearer (your glucose) | your log, the earlier history deleted (asked) | told |
      | Online source → *Their Sukrara* (join) | relay (and Bluetooth) open | the online account kept, listed under *Also on this device* with *Sign out* / *Forget* | *Their settings* (default) | mirror | the wearer's | following |
      | Updated with a live follow kept behind another source → *Keep following* | relay (and Bluetooth) open | the other source's account kept (*Also saved on this …*) | *Their settings* | mirror | the wearer's | following |
      | Updated with a live follow kept behind another source → *Stop following* | none | the follow key gone | unchanged (the source's own) | own engine | the source's own | told |
      | Updated with an ended follow kept behind another source | none after the start | the follow key gone, no question | unchanged (the source's own) | own engine | the source's own | (already ended) |

      Offline (the wearer's phone or the relay unreachable) at *Stop following*: where the person lands (Android setup's
      source step and Settings › Source; Mac under *Not following anyone* and at the top of Settings › Source) says
      *<name> hasn't been told yet* until the leave is delivered, then it goes by itself (bring the relay back).
- [ ] *Read your sensor directly?* (Android, emulator with a stand-in APK under `com.freestylelibre3.app.es`): Source
      (yours) shows *Compare with LibreLinkUp*; tap *LibreLinkUp* → the sheet: both lanes with real icons, the drop runs
      the direct path at once and waits in each app on LibreLinkUp's (light and dark; *Remove animations*: still, the
      arrows only); swipe down → the picker, nothing stored; *Use LibreLinkUp* → its Connect, not asked again; *Read it
      directly* → *Connect your sensor* with the same explainer. Someone else's glucose, a loop app (stand-in
      `info.nightscout.androidaps`) or no Libre 3 app: no sheet, no compare button. TalkBack reads each lane and point.
      Also: the name, picture, path badge and blocked-feature warning of the link appear nowhere on a non-link source
      (card, alerts, notification, widgets, Settings); the no-data reason is the source's; rings and reports count over
      the shown person's history (Mac: the kept history continues with the next source after *Keep it*); a hidden ring
      says why in Settings › Metrics. TalkBack / VoiceOver read both questions and their choices; Spanish.

## Q33 MiniMed source

docs/51; FEATURES.md *MiniMed as a source*. Synthetic data only: `tools/carelink-probe/fake.py` (never a real account
in a test run; the owner's one real sign-in is separate).

### Mac (CareLink)

`python3 tools/carelink-probe/fake.py`, then a debug dev run with `SUKRARA_DEV=1 SUKRARA_DEV_CARELINK=http://127.0.0.1:8767`
(never the installed app).

- [ ] Setup (*No · Read it online*) and Settings › Source list *MiniMed CareLink* with CareLink Connect's icon in
      *Online · needs internet*; picking it in Settings while another source runs waits under the picker
      (*Nothing changes until this connects*).
- [ ] *Sign In to CareLink…* opens the fake's page in the browser sheet; any username signs in; password `wrong`
      refused on the page; *Cancel* / closing the sheet / Escape: nothing saved, no message; *Signing In…* while open.
- [ ] Signed in → *Waiting for the first reading from CareLink…* → *Reading received* with the count of the last 24
      hours, a trackpad tap, VoiceOver announces it; with Reduce Motion it fades. The chart fills 24 h, the arrow is
      the pump's, the panel's badge says *CareLink*.
- [ ] Treatments: the pump's boluses and meals show *From your pump · read-only* with a lock, a stopped bolus *2.1 of
      4u*, no edit / delete / swipe; no auto corrections or auto basal; an entry added on the Mac sits beside them.
- [ ] Settings › Sensor: *Started … from MiniMed*, *Ends* = CareLink's time left; `/_fake?sensor=warmup` → warming
      up; `sensor=ended` → *Sensor ended* names the pump.
- [ ] `/_fake?offline=1` → after a few minutes *Nothing new from CareLink since HH:MM: MiniMed Mobile hasn't
      uploaded…* (never a 0 mg/dL), `offline=0` → the gap backfills, no duplicate on the chart.
- [ ] `/_fake?tz=1.06` (the pump 3.6 min ahead of the phone), 30 min with readings on: one reading every 5 min, the
      newest always the fake's, a bolus added shows; `tz=1` (corrected) and 20 min more: still no gap, no double.
- [ ] `/_fake?limit=lo` (below 40 from now on, sent as the real one: no number, only the state) → *LO* on the card and
      the very low alert at the next read, its repeats while it lasts; `limit=hi` → *HI* and extremely high; `limit=none`
      → numbers again. Never *Nothing new from CareLink*.
- [ ] `/_fake?signedout=1` → *CareLink signed Sukrara out…* (panel *Sign In Again…*, Settings *Sign In Again*) →
      signing in reads on; `rotate=reuse` the same; `upgrade=1` → *CareLink stopped answering Sukrara…*; `down=1` →
      *No answer from CareLink*, back by itself; Wi-Fi off → *No internet*, catches up.
- [ ] `/_fake?role=carepartner` + a new sign-in → *Whose glucose?* (two people) → *Choose* → *Reading Leo
      Example's glucose*; Settings' *Person* menu asks *Read …'s glucose?* before switching; `patients=none` → *No one
      shares glucose with this care partner account yet…* (*Try Again*).
- [ ] *Sign Out of CareLink…* (confirmed) → the fake's `/_fake` shows the family revoked; panel *Not signed in to
      CareLink*. Another source picked while signed in → *Also saved on this Mac* lists the login with *Sign Out…*.
- [ ] Light, dark, Spanish (`-AppleLanguages (es)`), VoiceOver through the sign-in and the status line.


### Android (MiniMed Mobile's notification)

On an emulator with [`tools/minimed-fake`](../tools/minimed-fake/README.md) (its debug and `renamed` builds) and the
debug build after `MINIMED --es package app.mauri.sukrara.fake.minimed`; then on a phone with MiniMed Mobile, without
adb (a sideloaded APK: Developer options stay off, MiniMed's blocker can't fire).

- [ ] Setup from scratch: Yours → *MiniMed Mobile* → *Read MiniMed Mobile and CareLink*: the drop runs the path (still with
      Remove animations); *Allow* opens Sukrara's own access page; back, the line ticks (confirm haptic); the check's
      ring fills with the count, then *Checked with MiniMed Mobile 1.0 · N checks*; a fake post ticks *Reading
      received*; *Continue*. TalkBack reads each line with *Done* / *To do* / *Working*.
- [ ] Restricted settings (#216): uninstall, push the debug APK to `/sdcard/Download`, install it from the Files app
      (`dumpsys package app.mauri.sukrara` → `packageSource=3`), set a PIN (`locksettings set-pin 1234`). The step shows
      *Try it once*, *Allow restricted settings*, *Notification access* in place of the one line; *Allow* → the
      switch → *App was denied access* → *Close* → back: step 1 ticks (haptic) and *Open App info* shows → ⋮ › *Allow
      restricted settings* → the PIN → back: step 2 ticks, the access page opens by itself → the switch → *Allow* →
      back: all ticked, the check runs. Back from the reopened page without the switch: step 2 to do again. Access
      revoked (`cmd notification disallow_listener …`) and the op reset (`cmd appops set app.mauri.sukrara
      ACCESS_RESTRICTED_SETTINGS default`): Settings › Source › *Notification access* says *Off: Android blocks it…* and
      opens the steps, home's *Allow* too. Spanish (`setprop persist.sys.locale es-ES` as root, then `stop; start`):
      the steps quote Android's words (*Se ha denegado el acceso a la aplicación*, *Cerrar*, *Permitir ajustes
      restringidos*). An `adb install`: the one line until a return without access.
- [ ] Every fake state reads right on home (once the value hides), Settings › Source and the checklist: value with each
      arrow (0, ±1..3), `high` / `low` (HI / LO), `novalue`, `updating`, `reconnecting` (*Pump out of range of the
      phone · since …*), `message` (MiniMed's words quoted), `warmup` (*Warming up* alone, no time and no sensor's end, on home, the
      widgets, the notification, the quick tile, the root status bar and Settings › Sensor end, also after 15 min
      without another post; *No data* quiet for 2 h 15 min, and back a minute after `reconnecting`), the fake's double post (one
      reading), its mmol/L (the unit question once; *Show mmol/L* switches Sukrara), its Spanish and German.
- [ ] The fake's notification cancelled, then 6 min: *No notification from MiniMed Mobile since …* with *Open MiniMed Mobile* and
      *Its notifications*; a post clears it.
- [ ] Access revoked in Android's settings: *Sukrara can't read notifications* with *Allow* everywhere; granted again:
      readings at the next post (the listener's filter: *Notifications* and *Real-time* ticked, docs/51 E7).
- [ ] The `renamed` build installed over the fake (MiniMed "updated"): the check runs again and fails: *MiniMed Mobile
      1.0-renamed changed its notification…*, *Send report* (the share sheet: versions and failed checks only), *Check
      for updates*, *Check again*; the debug build back: passed, readings again.
- [ ] Process death (`run-as app.mauri.sukrara kill -9 <pid>`) and a Sukrara update (`adb install -r`): the listener is
      bound again by itself and the next post is read; Developer options on → the warning and *Turn off*.
- [ ] MiniMed Mobile still the source: Settings › Android Auto, *Notification access* says that your glucose from MiniMed Mobile needs it too.
- [ ] Another source picked: *Also saved on this phone › Notification access · Turn off* (no such row while *Glucose in the car* is on); the listener unbinds (no
      reading from the fake). MiniMed picked again: reading at the next post.
- [ ] *Pair new sensor* (home's no-sensor reason or a shortcut) while MiniMed is the source → *Is this sensor on your
      pump?*; *No, pair it here* opens the source picker, never the scan.
- [ ] A steady value (the fake posting the same value every 5 min, active-insulin re-posts 10 s and 68 s after each):
      one reading a slot from the first reading on, the value never stale; the re-posts add nothing.
- [ ] No value: the glucose notification's line says why (*Sukrara can't read notifications*, *Pump out of range of
      the phone*, *No notification from MiniMed Mobile*); the alerts step has the line *Your pump and MiniMed Mobile
      alert too…*; with MiniMed Mobile installed the picker marks it *Recommended*; the permissions step has no Bluetooth.
- [ ] TalkBack: each checklist line read with its state (*Done* / *To do* / *Working* / *Failed*), the Settings rows
      read with their state, changes announced politely; the fake's message in German (its README's
      language and state extras) is read in German inside the English sentence.
- [ ] The pump's alerts (#288; with CareLink signed in to the fake, so the MiniMed pump is attached; the fake's alert
      command is in its README › *Pump alerts*): the header *Flow stuck* → an occlusion on the card (the `PUMP` dump,
      the chart's alarm icon) and a follower's *Insulin flow blocked* rings once; cancelling that post clears it.
      *Sensor low 65 mg/dL* → no alarm. *Something new* as a second post → a generic pump alarm (no icon, no ring), and
      a report's *Recent activity* holds one line `minimed post not recognised (alert NotRecognised)` with the channel id, the title
      and the layout's texts, every digit as `#`; posting it again adds no line. *Flujo atascado* (the fake's Spanish
      title) reads the same: the titles load in every language.
- [ ] Spanish, dark theme, the largest font: no text cut on the checklist and the rows.

- [ ] Pump data on a sleeping phone (#315; CareLink signed in to the fake, the fake's log open): screen off,
      `dumpsys deviceidle force-idle` (with and without `deviceidle whitelist +app.mauri.sukrara`): `display/message`
      still comes every 5 min, about 15 s after each MiniMed fake reading. A post with the same glucose and
      the fake's `mark square` → a call 15 s later (and one more about 75 s after the post while the answer is older than it),
      and `minimed shows:` in a report's *Recent activity*. CareLink `down=1` for 10 min with readings going on: active insulin and its graph follow the
      posts (`--es iob`), no rate and no mode beside it, never struck; `pump=suspend` before `down=1`: struck with the pause's age.
- [ ] Any internet source on a phone that really sleeps (#315; docs/44 "On a sleeping phone"): a rooted emulator, the source signed
      in to its fake at `10.0.2.2` (a suspended guest drops adb and `adb reverse`), then on the device: screen off,
      `dumpsys battery unplug`, `dumpsys deviceidle force-idle`, `echo emulator_wake_lock > /sys/power/wake_unlock`. The
      fake's log on the computer shows a call every 5 min (LibreLinkUp, Nightscout, EasyView, CareLink), every 2 near the
      low alert's limit, a tenth of them once the fake is down for an hour; the screen on → a call within a second.
- [ ] Sensor ended (`/_fake?sensor=ended`): *Open MiniMed Mobile* under the card opens the fake's page, from the card's pill and
      from *Replace sensor* on the notification too; without the fake (`MINIMED --es package off`) all three open Settings › Source or Sensor.

### Android (CareLink)

On an emulator with `tools/carelink-probe/fake.py` (`adb reverse tcp:8767 tcp:8767`, then `CARELINK --es server
http://127.0.0.1:8767`; `--ez webview true` walks the WebView fallback, an API 37 emulator with Chrome 137+ the Auth
Tab), together with `tools/minimed-fake` for your glucose; a poll comes every 5 min (Airplane mode off and on asks at
once).

- [ ] Your glucose: *Read MiniMed Mobile and CareLink* has *MiniMed CareLink* under the checklist at once (no fold):
      the two lanes (the drops on one clock, still with Remove animations) and the sign-in as the second button: *Region*, the one-login note, *Sign in to CareLink* →
      *Signing in…* → the fake's page (any username; `wrong` refused on the page; the page's *Cancel* or ✕: nothing
      saved, no message) → *Signed in as …* → *Reading received · 288 readings from the last 24 hours* (confirm haptic,
      TalkBack hears it); *Continue* works with access off once CareLink reads. With the fake's notification live the
      chart has no doubled points; Settings › Source › *CareLink* says *Signed in as …*.
- [ ] The password manager (#315; Chrome 137+, KeePassDX or another password manager on as Android's autofill service):
      Chrome's *Autofill services* at *Autofill with Google* → *Chrome doesn't ask your password manager yet…* over *Sign
      in to CareLink*; *Open Chrome settings* opens that page; *Autofill using another service* › *Restart Chrome*, back
      → the note is gone, and a tap on the fake page's *Username* offers the saved sign-in. No note with Google as the
      service, with none, or with `--ez webview true`.
- [ ] Your MiniMed's two rows, with and without MiniMed Mobile (`MINIMED --es package off` / the fake's package): the
      picker always lists *MiniMed Mobile + CareLink* (*On this phone*, *Recommended* only with the fake) and *MiniMed
      CareLink* (*Online*). Each row walked both ways:
      *MiniMed Mobile + CareLink* with the fake → the checklist; without → *MiniMed Mobile isn't on this phone…* with *Use
      CareLink alone* (→ the sign-in alone) and CareLink's sign-in below; the fake back + resume → the checklist.
      *MiniMed CareLink* (with or without the fake) → *Switch to MiniMed CareLink?* (*…from CareLink, about 2 min late…*)
      → the sign-in alone; home has the value and never *Sukrara can't read notifications*, nor does the glucose
      notification; the alerts step says *about 2 min*.
- [ ] One page: Settings › Source is the same for both rows: *MiniMed Mobile* (*Read MiniMed Mobile's notification* on /
      off, its rows only while on), *Sensor*, then *MiniMed CareLink*. Off → *In use* moves to *MiniMed CareLink* in the
      picker, *Where it comes from* says so; on → the checklist when the access or check is to do, *In use* back on
      *MiniMed Mobile + CareLink*. The other picker row from *Where it comes from* does the same. The CareLink sign-in
      stays through every switch. TalkBack reads the switch with its state.
- [ ] CareLink alone with the fake installed: home's tip *Read MiniMed Mobile here too* (below fixing tips); *Set up* →
      the setting on and the checklist; close → gone after restarts, Undo brings it back, Settings › *Show closed tips*
      too; it never shows without the fake or with the notification read. TalkBack reads its title, text and buttons.
- [ ] Someone else's: *Someone else's* → *MiniMed CareLink* (under *Online · needs internet*) → the sign-in alone;
      `/_fake?role=carepartner` → *Whose glucose?* (two people) → a tap → *Reading Leo Example's glucose*; *Continue*;
      home shows the value and the pump's entries. Settings › Source is the CareLink page itself.
- [ ] The pump's entries: *6.5u · 55g* (the meal in its bolus's row), *2.1 of 4u rapid insulin*, the pump mark and
      *from your pump · read-only*, no edit, no swipe, no auto corrections; *Boluses and meals from the pump* off hides
      them, on brings them back.
- [ ] *Person* → another → *Read …'s glucose?* → *Read* (the readings are that person's now) / *Cancel*; a new sign-in
      of another person (*Account* → *Sign in to CareLink*, `role=patient`, another username) → the same question,
      *Cancel* ends that sign-in and keeps the readings.
- [ ] `/_fake?signedout=1` (or `rotate=reuse`) → *CareLink signed Sukrara out…* with the sign-in in place;
      `offline=1` → after a few minutes *Nothing new from CareLink since HH:MM…* (never 0 mg/dL), `offline=0` → the gap
      backfills; `upgrade=1` → *CareLink stopped answering Sukrara…* with *Try again*; `down=1` → *No answer from
      CareLink…*; `sensor=warmup` → the sensor warming up; `patients=none` → *No one shares glucose…* with *Try again*.
- [ ] *Sign out of CareLink* (confirmed) → the fake's family revoked, the readings stay; another source picked while
      signed in → *Also saved on this phone › Sign out of CareLink*.
- [ ] Spanish, dark theme, TalkBack: the sign-in, *Whose glucose?*, the status line (a polite live region) and the
      treatment rows.

## Q34 Pump users

docs/50, docs/54; FEATURES.md *Insulin pump (both apps)*. Synthetic data only: the debug synthetic pump (Android
`PUMP --es state …`, Mac `SUKRARA_PUMP=…` on a fixture run; docs/DEVELOPMENT.md "The synthetic pump"), the fake
CareLink (`tools/carelink-probe/fake.py`) or a fake Nightscout site serving the uploaders' own samples
(contracts/sources/nightscout).

- [ ] The goldens `apps/android/core/graph` `pump-states-<drop|cookie>-<theme>`, `pump-intensity-<theme>`,
      `pump-card-<theme>` (`./gradlew :core:graph:testDebugUnitTest --tests '*PumpShapeShotsTest'` →
      `build/goldens/`) and the Mac's (`PUMP_SHAPE_OUT=<dir> swift test --filter PumpShapeRenders`): every state of
      docs/50's table, light and dark, drop and cookie, next to the prototype's `shape-drop3`, `shape-cookie3`,
      `iob-intensity`, `shape-alone-rule`, `opt-q12-1` pictures; the drop's tip stays sharp, the bolus ring starts on the
      apex with a round cap, no double opacity anywhere.
- [ ] The synthetic pump's states (`auto`, `holding`, `pause`, `pause-over`, `stopped`, `less`, `more`, `bolus`,
      `extended`, `old`, `lost`, both kinds): Android's app panel and the Mac's panel and widgets show the shape as the
      main slot, rightmost, each as docs/50's table says; `PUMP --ez on false` / no pump: the card as before. The rate
      shortens ("0.57/h") then goes on the smallest slot; old pump data strikes on its own clock, not glucose's.
- [ ] The slots' goldens `pump-slots-<theme>` (`./gradlew :core:graph:testDebugUnitTest --tests '*PumpSlotsShotsTest'`)
      and the Mac's (`PUMP_SHAPE_OUT=<dir> swift test --filter PumpSlotsFixtureTests`): each state on the panel (two
      slots) and the 332×138 widget (three), light and dark, next to the prototype's `slot-overrides`, `model-states`,
      `slot-rule`, `slot-pause-square` pictures: rings for states that end, filled squares for those that don't, the
      icons centred, the amber words readable on white.
- [ ] On the emulator, the synthetic pump's `pause`, `pause-open`, `pause-over`, `stopped`, `limited`, `enter-bg`,
      `manual`, `more`, `less`, `sleep`, `bolus`, `extended`, `dual` and two at once (`less,limited`,
      `extended,less`): slot 2 (and slot 3 on a wide card) as docs/50 says; the pills (*Insulin flow blocked*,
      *Insulin stopped*, *Enter BG*) and their exits on the pump: switching the state back to `auto` removes them; a
      dual wave on the panel puts the slow part on the shape's outside ring. TalkBack / VoiceOver reads each slot.
- [ ] The chart's band: the goldens `pump-day-panel-<theme>`, `pump-day-widgets-<theme>`, `pump-floor-states-<theme>`
      (`./gradlew :core:graph:testDebugUnitTest --tests '*PumpChartShotsTest'`) and the Mac's (`PUMP_CHART_OUT=<dir>
      swift test --filter PumpChartRenders`), light and dark, next to the prototype's `autostop-icon-outspark`,
      `bolus-extended`, `iobpad-mm`, `mode-*` pictures: the area under the plot with its value in the values column at
      the band's level, the floor line's stretches and icons (the hollow capsule with the sparkle ❙❙ for a hold of 15
      min or more, grey ❙❙, red octagon, dots with the half-shield, the hand with "50%", amber rocket, violet runner,
      indigo moon, the extended bolus's stretch with its chevron), every icon centred and opaque; the 332×138
      combined widget (and the 320×170 one on Android) without the band, its plot not squeezed.
- [ ] On the emulator, the synthetic pump's `holding`, `pause`, `stopped`, `less`, `more`, `limited`, `temp`, `sleep`
      and `extended` on Android's app panel: each draws its floor stretch and icon at its start; a pump card's treatments
      draw no mute line; scrolling the chart back keeps the band and its value follows the window's end; TalkBack reads
      "Active insulin … units" and the state after the chart's summary.
- [ ] The mode bands: the goldens `pump-bands-<theme>` (each band alone, sleep and holding switched on) and
      `pump-day-panel-<theme>` (the defaults: sport with a pause) and the Mac's (`PUMP_CHART_OUT=<dir> swift test
      --filter PumpChartRenders` → `mac-bands-*`, `mac-bands-day-*`, `mac-bands-tinted`), light and dark, next to the
      prototype's `mode-boost`, `mode-limited`, `mode-stopped`, `mode-sleep`, `bandsblend-sport-hue`,
      `bandsblend-suspend-both` pictures: violet / amber range areas with the faint tint above them, the pause's fade and
      hatching (red for a stop, grey then red for a pause past its end), the dot screen, the readings, marks, area and
      floor line untouched; on the Mac's tinted widget the plain tint; no hairline seam at a band's edges.
- [ ] On the emulator, the synthetic pump's `less`, `more`, `pause`, `stopped`, `pause-over`, `limited`, `manual` and
      `sleep` on Android's app panel: each band as above (sleep none: off by default), a pause inside sport shows the
      pause; switching back to `auto` ends the band where the state ended.
- [ ] The badge stack and the dent: the goldens `pump-badges-panel-<theme>`, `pump-badges-widget-<theme>`
      (`./gradlew :core:graph:testDebugUnitTest --tests '*PumpBadgesShotsTest'`) and the Mac's (`PUMP_BADGE_OUT=<dir>
      PUMP_CHART_OUT=<dir> swift test --filter PumpBadgeRenders`), light and dark, next to the prototype's `dent-counts`,
      `dent-w138`, `glyphs-parts`, `set-*` pictures: 1–4 items over the sensor badge, set D / Pod A / the drop /
      Battery A drawn opaque and centred, "−1d" red, "0d" and "18u · 9h" amber, the charging bolt cyan; the band fades in
      at the dent, nothing drawn in the notch, the plot's left edge and % column where they are without a pump, the
      lowest % inside the plot; one row (the most urgent) on the 332×138 / 320×170 widget.
- [ ] On the emulator, the synthetic pump's `set-late`, `set-due`, `insulin-low`, `insulin-floor`, `battery-low`,
      `charging`, `controller-low` and `--es kind loop` (a pod) on Android's app panel: each badge's text and colour as
      docs/50 says; a treatment label near the left edge slides clear of the sensor badge; TalkBack reads one sentence
      per badge after the sensor's.
- [ ] *Take insulin* and automatic doses (L1): with the glucose high (a fake source above 180) and the synthetic pump
      `auto`, the high alert rings and the card shows no *Take insulin* (TalkBack / VoiceOver don't say it either);
      `old` shows none either, nor does a pump that never says its automation (the fake EasyView, below: only its pause
      brings the pill back); `manual`, `limited`, `pause` and no pump (`--ez on false`) bring it back; `enter-bg` shows
      *Enter BG*. On each, the pill's button is the pill drawn: *Take insulin* opens Add treatment (the Mac's panel too),
      *Enter BG* and *Insulin stopped* are no button, *Replace sensor* pairs one, and TalkBack / VoiceOver say the same.
      A rapid dose logged meanwhile shows its countdown pill on every state. The timelines `scenarios/pump.txt` pass
      on both apps (automatic doses ring, a pump bolus quiets 60 min).
- [ ] The treatment row's pump marks (G5): the goldens `pump-marks-<theme>` and `treatment-icons-<theme>`
      (`./gradlew :core:graph:testDebugUnitTest --tests '*PumpChartShotsTest'`) and the Mac's (`PUMP_CHART_OUT=<dir>
      swift test --filter PumpChartRenders` → `mac-marks-*`, `mac-icons-*`), light and dark, next to the prototype's
      `bolus-unconfirmed`, `meal-icons` (option 3, the level), `alerts-lane-real-*` pictures: the ball pile labelled
      "1.5u? 50m", the level icon with "usual" under it, carbs with their bolus showing no dot of their own, the three
      alarm icons on the row (red octagon, struck waves, struck shield) each with a clear ring around it and never on
      a marker; the badges (the list's 36 dp circle) and the chart markers readable in both themes.
- [ ] On the emulator, the synthetic pump's `bolus-uncertain`, `meal-less`, `meal-usual`, `meal-more`,
      `signal-lost`, `stopped` and `enter-bg` on Android's app panel: the pile, the level icons and their words, the
      icons on the treatment row (the row is there with no treatment in the window); no mute line, no last-treatment
      slot, the high alert unchanged; TalkBack reads "bolus not confirmed, 1.5 units" and the alarm after the band's
      words; back to `auto` removes them (the debug pump sends its whole day again).
- [ ] Every surface (G7): with the synthetic pump `auto`, then `pause`, `stopped`, `bolus`, `extended` and `old`, look
      at Android's app panel, each home-screen widget (value, graph and combined, small and large), the notification's
      card (collapsed and expanded; the chip choice off) and the lock-screen widget, and the Mac's menu-bar card and
      its three widgets: each a pump card with the same state (the shape, the states where a slot fits, the band and
      the badges where the chart has room); a high with `auto` shows no *Take insulin* anywhere (the glucose alert's
      notification included). Then `PUMP --ez on false` / no pump: every surface the glucose card again.
- [ ] A widget and the notification strike old pump data by themselves: leave the pump at `auto`, stop sending (the
      debug pump's `old` or no update) with the screen on and the app in the background: after the source's stale step
      (about 7 min) every widget and the notification show the shape grey and struck ("8m ago") without opening the
      app, the states gone; after an hour "--". No extra wake-ups: the redraw rides the glucose's step alarm.
- [ ] Motion on the panel (Android's app panel, the Mac's menu-bar card): switching the synthetic pump `auto` → `bolus`
      → `auto`, `pause` → `pause-over`, `auto` → `less`: the number counts to its new value with the fill easing, a
      slot grows in or fades out while the others slide, the pause's ring turns into the red square; with *Remove
      animations* (Android) / *Reduce motion* (Mac) every change is immediate. No haptic. TalkBack / VoiceOver read the
      card in order: the value, the shape ("Active insulin 2.4 units, 0.8 units per hour"), each state, the parts, the
      chart's summary and its pump words, also in Spanish.
- [ ] Settings › Insulin pump (#315): the goldens `apps/android/feature/settings` `pump-page-off-light`, `pump-page-light`,
      `pump-page-dark`, `heads-pump-light`, `heads-set-dark`, `heads-sensor-light` (every state of the three tops), `pump-mode-names-light`. By hand: the whole top card opens Source and TalkBack reads it as
      one button; its name is the large line and a state has the status line's picture; a pump out of range 10 min says *No new data*, never its last state; *Temp Target* named *Gym* shows
      *Gym* beside the glucose on the phone, the widgets and the Mac; *Difference allowed* 60 min takes a 30-min reminder
      away. Without a pump: every row is there, greyed, and only *Infusion set* doesn't open.
- [ ] The pump's settings (#315): the goldens `apps/android/feature/settings` the graph's pages
      (`GraphPagesGoldenTest`), the Mac's `settings-pump-off`, `settings-pump` (`sukrara-snap windows <dir>`); every page
      whole, with and without a pump, light and dark, English, Spanish and the largest text, into
      `build/outputs/roborazzi/graph` (`./gradlew :feature:settings:testDebugUnitTest --tests '*GraphGallery'`): the
      status line's pictures tell apart in grey too, the shape's tiles have the card's number.
- [ ] On the emulator (debug build) with the synthetic pump: Settings › Graph, every switch under *Under the graph* and
      *Time left* changes the card at once (*Your data*), also from its own page; each place's own (*Widgets* off with the
      app's on, and back to *Same as the app*); the notification's row of what goes under the graph is greyed and says why.
      *Pump status line*: a status off leaves the line and its shading; a tap chooses *Only the line*; *Basal at 0* on shows
      it. *Reservoir*: each of the four texts. *Reset graph settings* puts them all back and leaves the mute lines off.
      Mac: the same rows; a status's pop-up has *Line and Shading*, *Only the Line* and *Off*; VoiceOver reads a row's name,
      value and description, and why a greyed one can't be used.
- [ ] *Active insulin shape* (from the main metric and from Insulin pump): the shape (the card's changes at once), *Time
      averaged* and *Automatic corrections* (the rate under the number changes), *Scale* off: each number changes the value
      above it and *How to read it*; a multiplier of 0 with no extra for the colour is refused (*At least 0.5u*); Automatic
      on again puts its numbers back. A mode name (`less`: the slot shows it; *Use the pump's word* puts the system's back).
      Detach the pump (`PUMP --ez on false`): the row stays while a pump is chosen (Settings › Source); *No pump* hides the
      page's rows, and the graph's and the shape's pages are greyed with the way to choose a pump. TalkBack reads every row,
      the tiles as radio buttons and the grid as one sentence. Light and dark.
- [ ] First run (debug build, a fresh install with your own sensor): after the sensor step *Do you use an insulin
      pump?*; *Yes, I use one* shows Settings › Insulin pump and takes the mute lines off *Treatments*, *No*
      changes nothing; both go on to the alerts; *Skip* leaves no banner. An install that finished setup before isn't
      asked. The Mac: the same step after Follow / Connect (`sukrara-snap windows` → `setup-pump`), the Pump pane in
      the toolbar with its switch.
- [ ] Pump alarms for followers (P2; SPEC §8): the timelines `scenarios/pump-followers.txt` pass on both apps
      (`AlertScenarioTest`, `AlertsTests`). On the Q22 pair (wearer + follower over the local relay), the wearer's
      synthetic pump `PUMP --es state stopped` (flow blocked): within seconds the follower rings *Insulin flow blocked*
      once (its own notification on *Pump alarms*, *Check glucose and change the set or pod*, the start time, the
      wearer's name), the wearer's phone rings nothing; it stays without repeats; `PUMP --es state auto` takes it away.
      `old` while it is up: it stays (no sound, no clear); `PUMP --ez on false`: it goes. Settings › Alerts › *Their
      pump* on the follower (not on the wearer): the switches, *Insulin flow blocked* off → the next `stopped` stays
      quiet; on again while it is open → it rings at once. Mute all on the follower holds it until it ends. A swipe keeps
      it away (also after `am force-stop` and reopening). TalkBack reads the notification and the switches. Spanish.
      The Mac (fixture run following the same wearer, or `AlertControllerTests`): the same notification and *Their
      Pump* section.
- [ ] MiniMed through the fake CareLink (I2; `tools/carelink-probe/fake.py`, synthetic data only, never a real
      account): Android emulator (`adb reverse tcp:8767 tcp:8767`, `CARELINK --es server http://127.0.0.1:8767`) and the
      Mac (`SUKRARA_DEV_CARELINK=http://127.0.0.1:8767`), MiniMed as the source and signed in: the 780G card on the panel
      (the drop with active insulin and the rate, the reservoir, battery and phone badges over the sensor badge, the
      area and floor line under the chart, a 20-min hold before a low every 8 h, a ball pile labelled "1.5u?" every 6 h,
      her boluses as ▼ *From your pump*). Then `curl '…/_fake?pump=safe'` (automation limited), `bg` (*Enter BG*),
      `temp` (less insulin, its ring with 2 h), `low` (holding), `suspend` (paused), `stopped` (*Delivery stopped*, red),
      `manual`, back to `auto`: each appears within one answer and leaves at the next; `offline=1`: the pump data turns
      old by its own clock. A fresh install that never answered the pump question takes the pump as chosen
      once it speaks. TalkBack / VoiceOver read the shape and each state.
- [ ] Followers (P1, sharing format 4, PROTOCOL-v2 "Pump"; Q22's pair or a test Mac following the emulator wearer,
      the local relay only): the wearer's synthetic pump `auto`: the relay logs a kind 30078 pump event within seconds
      and the hour chunks grow pump rows; the follower's app panel / the Mac's menu-bar card and widgets show the same
      pump card as the wearer (the shape's number, the rate, the badges, the chart's area and floor line), TalkBack /
      VoiceOver read the same words. `pause`, `less`, `bolus`, `set-late` on the wearer reach the follower within
      seconds. The wearer's emulator stopped: the follower's shape goes grey and struck by the pump's own age (≈ 7 min
      for a 5-min source) while its glucose strikes on its own clock; started again, both come back. `PUMP --ez on
      false` on the wearer: the follower's pump card leaves, the glucose card stays. A follower that joins later gets
      the card at once (the event is kept by the relay) with the same shape (her usual and peak are sent). Following
      someone else empties the pump card and its history.
- [ ] The Live Update (S5), on the Android 17 emulator (chip on, Live Updates allowed) with the synthetic pump `auto`,
      `pause`, `pause-open`, `stopped`, `bolus`, `extended`, `less`, `more` and `old`: the expanded card shows the
      glucose, active insulin over its rate (`0u/h` paused / stopped, "4.0 of 6.5u" for a bolus, "22m ago" old, "--" /
      *No pump data* lost), then the state counting by itself: down for one that ends (*Resumes in*, *Boost ends in*),
      up for one that doesn't (*Suspended*, *Stopped for* in red, sport in blue, more insulin in yellow); a mode name
      too long for its third says *Ends in* and the title names it; past an hour the timer is `1:12:03`. Mute an alert:
      its countdown sits after the insulin (after a stop). TalkBack reads each label and value. In Spanish every label
      shows whole (*Se reanuda en*, *En pausa*, *Parada hace*). The chip shows the glucose alone.
- [ ] Android 16 (QPR2 emulator, chip on): the title "124 → · 2.4u" (struck when `old`, none when `lost`); a second line
      only for `pause` ("Paused until …" / "since …"), `stopped` ("Pump stopped since …"), `bolus`, `extended` and the
      modes; nothing for `auto` and `holding`.
- [ ] The Mac's Insulin Pump and Infusion Set panes (#315; `sukrara-snap windows` with `SUKRARA_SNAP_ONLY=settings-pump,settings-mode,settings-set,sets`,
      light, dark, `windows-es`), then the test build with `SUKRARA_PUMP=auto`, `pause`, `stopped`, `lost`, `set-late`: the pump's name in
      large, its state under it with its icon in its own colour (no ground, no line), never the other way round and never in red; *Source…*, *Check Source…* open Source; *Choose
      Pump…* opens the list. Reservoir and Pump Battery open their pages and Back (⌘[, Esc) returns. *Mode Names*: type *Gym*, start a
      mode: the card says it; empty it: the pump's name. Infusion Set: + adds and takes out, the search finds *mio* and says when
      nothing matches, a custom set with a name; select a set and press −, ⌫, then ⌘Z; a double-click opens it and *Days it lasts* moves
      the day it is due; *Log Change…* opens the window on *Set*, *Edit…* on that change. *Choose Pump…* › *No pump*: every pane still
      opens, greyed, and a click says what it needs. VoiceOver: each header as one sentence, the list's rows with *In Use*.
- [ ] Settings › Insulin pump › *Active insulin beside the glucose* on (the Mac: General › Menu bar › *Active insulin*; each its own): the chip "124 2.4u" (glucose alone again when the pump data is old), the System UI module's text "124 ↗ 2.4u"
      (struck when old, gone when lost; TalkBack adds the active insulin), the Mac's menu bar "124 ↗ ⌇ 2.4u" in every
      layout (text, pill, sparkline left / right), struck when old, gone when lost, VoiceOver adds the sentence; off:
      glucose alone everywhere.
- [ ] Tidepool's pump history (I7, Android): with a test Tidepool account holding only made-up pump data (Tidepool's
      own examples: automated / temp / suspend basal, an automated bolus, a dual wave, a reservoir change and primes, an
      alarm), *Import history* › Tidepool, then the synthetic pump attached: the imported days before the pump's own
      data show their floor line (temp, suspend, automated), the dual wave's slow part, the alarm icon; nothing after
      the pump's first data; importing again changes nothing; the automated bolus is no treatment.
- [ ] Where alerts ring (L2): the timelines `scenarios/sources.txt` pass on both apps (`./gradlew :core:alerts:test`,
      `swift test --filter ScenarioTests`): each preset's effect on every kind. On the emulator with the synthetic
      pump: setup's pump step (*Yes, I use one* → *Where should your alerts ring?*: three boxes, the note beside an
      unticked source, the line under them changing with each tick, *Continue*); Settings › Alerts › *Where alerts ring*
      (its row's summary, the page, *…'s notifications* with MiniMed Mobile installed, unticking all = *Not
      chosen*; a quieted alert's row says *Without sound (Where alerts ring)*); home's tip after `PUMP` attaches with no
      answer (*Choose* opens the page and the tip goes once answered; close, *Undo*, *Show closed tips*). With *the
      pump* only and a fake low: the low shows on the notification without sound or vibration, very low rings at
      alarm volume, a follower rings both; *Choose pump* › *No pump* clears the answer. Answer *Your pump*, close nothing, choose
      another pump, none and *Pump not listed*: the boxes are empty each time, a fake low rings, home asks again (also when its
      tip was closed before). Stop the synthetic pump's data and wait until its number is struck: the low rings. TalkBack reads each
      check box with its note; the Mac's Settings › Alerts section and the panel's tip (`SUKRARA_PUMP=auto`) the same
      with VoiceOver, in Spanish too.

- [ ] The set (S3) on the emulator with the debug pump (`PUMP --es state set-late`, then `auto`): tap the card's shape
      and the badge stack: the Pump page opens (TalkBack: the card's *Pump* action and the two buttons); the source line,
      *Infusion set* with its days late in red, the parts as the badges say them. Its row (Android) opens Settings › Infusion set, also from the first
      page (greyed there and shut without a pump; from a link the page is greyed under *Insulin pump*). *My infusion sets* › +: the pump's sets, *Other brands*, the search ("mio", "zzz", its arrow,
      Back, ×), *Custom set* with a name, 4 days and a drawing; a second tap takes a set out, *Undo*. *Log change*: the sheet on *Now* with the
      set used last, the + in it and back and *Next change*; *Save*: the confirmation "Set changed 20:14 · …" with *Change* and *Undo*, back home the
      site badge says the type's days; *Undo* brings the late badge back. *Yesterday* and the calendar unfold in place, the wheel
      turns under a finger without dragging the sheet down (and the sheet still drags from its title), a later time says why
      and *Save* is off, the keyboard button's fields stay over the keyboard; *Last change* opens *Edit set change* with
      the bin, then *Undo*. *On the graph* › *Set on the graph*: its switch and the one on Graph change each other. TalkBack: each wheel up and down, the cards as radio buttons, the new *Next change* said. The
      Mac's Pump page: *Changed now*, its earlier times, *Undo*, the two buttons to its settings panes. With two sets the quick actions dialog's *Set* starts with the one used last. One due day everywhere: *Days it lasts* of the worn set
      to 2 (its page says the new day), then the set removed: the page, the badge, the reminder's time and a follower's card keep the same day. The quick actions dialog's *Set* (with a note) logs it; the treatment list shows "Set changed ·
      …" with the set icon, its edit sheet *Edit set change* changes the type and time, a swipe deletes it. The Mac
      (synced, with its synthetic pump) shows the same site badge; Nightscout upload (if on) has a `Site Change`.
      A reservoir refill alone (`PUMP --es state insulin-low` then a full one) keeps the set's days.
- [ ] A Nightscout site's pump (I1; a throwaway local fake site, never a real person's: the AAPS, Loop and Trio
      fixtures of contracts/sources/nightscout `devicestatus.json` / `treatments.json` served with their times moved to
      now, `adb reverse` for the emulator, `SUKRARA_DEV=1 SUKRARA_DEV_NIGHTSCOUT=1` on the Mac, or its answers saved per
      site under `NS_PUMP_IN=<dir>` with `PUMP_CHART_OUT=<dir> swift test --filter NightscoutPumpRenders`): each draws
      the full pump card on Android's app panel and the Mac's card: the shape with the loop's net active insulin and its rate, the
      state slots (an AAPS temporary target "140", Loop's "Running" override "70%", Trio's preset), the band and floor
      line from the temp basals and SMBs, the mode bands, the badges (a pod's 3 days, "≥50u" above 50 U, the phone's
      battery when low). Settings › Insulin pump appears with it; on an install that never answered the pump question
      the mute lines go once. The site's loop stops uploading: the card strikes "22m ago", then *no data*. Another source
      picked (or another site): the pump leaves the card; the first site back: its own day returns. A Loop site
      without its profile and a tconnectsync site: automation unknown (a high shows no *Take insulin*, no automatic slot).
- [ ] The set's reminders and the reservoir prompt (S3, Android) on the emulator: the goldens `apps/android/feature/home`
      `pump-page-<light|dark>` and `feature/settings` `pump-page-*` and `infusion-set-*`. Log a set due today (*Days it lasts* at 1 day,
      *Log change* › *Yesterday*), set a reminder a minute ahead: the *Pump care* notification "Set change due today" with
      *Log change* (logs it, the badge restarts, the reminder goes), *Snooze 1 h* (back an hour later; after 21:00
      the next morning), *Turn off* (the page's *Remind me to change it* is off; on again plans the next one). With
      the phone's date moved on a day, then three: one reminder at the time each day, "1 day late" … (*Every day until it's
      changed*), none after a change is logged, also with its process ended in between (`am kill`) and started by its alarm. A row's
      sheet: − and + for the day, the bin with *Undo*, a duplicate disables *Save*. `PUMP --es state refill`: *New reservoir at …* · *Did you change the
      set too?* once (not again on the next minutes' data); *No, only insulin* keeps the badge; again with a fresh
      refill an hour later: *Yes, now* logs the set at the refill's time; the Infusion set page shows the same question until
      answered. TalkBack reads the prompt and each button, in Spanish too. A follower sees *Reminders* greyed, *Comes from their phone*. Setup with a pump: the
      infusion sets are the first optional step; *Later* leaves it on Settings' *Finish setup*.
- [ ] Automatic set changes (#455, Android, synthetic data). With one compatible set, turn *Log set changes
      automatically* off and on independently of reminders. With two sets, *Choose set* opens the question and then
      the sheet at the refill time. Cancel, then pick the other set and save. With no set, *No, only insulin* still
      works. Repeat in Spanish with TalkBack. In `SetDetectionTest` and `CareLinkOnlineTest`, exercise the late
      report, a change of account, a patch activation, each fill missing, and a clock mismatch. In `SetCareNotifierTest`
      and `SetCareTest`, check a stale answer, deletion, a follower, one shared entry and no dose.
- [ ] Treatments for pump users (S4): the goldens `treatment-list-pump-<theme>` (`:feature:home`, `*TreatmentListGoldenTest`)
      and `treatment-pump-question-light` (`:feature:treatments`): the lock on every pump
      row, *2.1 of 4u rapid insulin*, *3u now + 3u over 2h*, *1.5u?* with the ball pile, *Automatic: 9 doses, …* on the
      neutral badge.
- [ ] The quick actions dialog (#315): the goldens `quick-*` (`:feature:treatments`, `*TreatmentDialogGoldenTest`) and the
      Mac's `quick-*` windows and `panel-pump-set-due` (`sukrara-snap windows|shell`). On the emulator with `SYNTHETIC --ez
      on true --ei level 120` and `PUMP --es state set-due`, from the Quick Settings tile: *Treatment* | *Set 0d* in
      orange, the cursor in Carbs; *Set*: the number pad leaves, the dialog doesn't move and is as tall; *Save* → *Set
      changed …* with *Undo*, and again → *Logged · next …* with the bin, *Save* off until something changes; a second
      set added: the box opens as cards with their drawings, the one used last outlined; a pick, the time, the note and back fold them; the +
      opens *Add infusion set* over the dialog (from the lock screen after the unlock), a set added there is the chosen one on the way back, with what was typed still there. Type carbs, go to *Set*, *Save*: the carbs show,
      *Save* again: one snackbar says both and its *Undo* takes both back. `PUMP --es state refill` with no set change:
      it opens on *Set*, *With the new reservoir*, not with `level 60` or `level 260` ringing nor from home's *Eat
      carbs*. The notification on the lock screen: the countdown runs over both sides, *Unlock* never turns into
      *Delete*, 15g typed and left on *Set* is kept as a draft. Home's + opens the same as a sheet. Spanish at 360 dp,
      text 1.3× and 2×, 360 × 640 with the number pad up (the title and *Save* stay in sight), dark, TalkBack (*Set
      change, due today*; the dialog's name changes), *Remove animations*. No pump (`PUMP --ez on false`, no set logged,
      none chosen in Source): the title, no switch, the cursor in Rapid. Mac: *Log Set Change* in the panel and
      the right-click menu logs and opens on the change; ⌘Z in Treatments takes a delete back; VoiceOver.
- [ ] On the emulator with the fake CareLink (MiniMed source): home's last 24 h and the Treatments page show her pump
      boluses with the lock, the extended bolus as one row, the unconfirmed piles and the automatic runs between her
      rows; a tap on each opens its sheet (*Done*, swipe down, back close it), a pump row never swipes or edits; 3u now right after a pump bolus asks *Already given by your pump?* (*Cancel*
      keeps the form, *Log anyway* saves). TalkBack: the row's action *details*, the lock *read-only*. The Mac (CareLink
      dev run): the same rows in the Treatments window, the run's *Doses* disclosure, the context menu's
      *From your pump: Sukrara can't change or delete it*.
- [ ] AAPS on the phone (I3, Android; no AAPS on an emulator: the debug `AAPS` command hands AAPS's own extras to the
      receiver's read, typed as AAPS puts them, docs/DEVELOPMENT.md): a status with a temp basal, the reservoir and a
      recent loop act draws the panel's shape with its active insulin and rate, *Closed loop* hides *Take insulin*;
      `progressPercent` steps fill the ring with "40%" in the middle (TalkBack: *Bolus going in, 40%*), 100 ends it.
      Settings › Insulin pump says the pump comes from AAPS on this phone. Stop sending: struck after 6 min, then *no
      data*; with a Nightscout source of the same AAPS (a fake site) the site takes over, and while the broadcast is fresh
      the site's temporary target and SMBs still show, never twice. On a phone with AAPS: its plugin off → the page's
      line says to turn on *External Companion Apps*; on → the real broadcast does the same.
- [ ] **Another person under the same source** (docs/44 "Whose pump", the table; the emulator with the fakes, a history
      present). Nightscout: a new token, or `/api/v1` added to the address, asks nothing. Another address → *Is it the same
      person?* (*Is this your site too?* for your own): *Cancel* and Back change nothing; *Same person* keeps every reading and
      treatment; *Someone else* → *Delete the earlier history?* → only the new site's show, and over your own the card says
      someone else's. CareLink signed in, *Whose glucose* changed and MiniMed picked: no reading comes, *Whose glucose?*
      lists the account (also after force-stopping the app); a tap reads it, *Change account* signs in anew. LibreLinkUp
      following one person: the same. Someone else's LibreLinkUp → CareLink: *Is it the same person?*. The Mac: another site
      → *Same Person* keeps the graph, *Someone Else* empties it and *Also saved on this Mac* lists the first. TalkBack /
      VoiceOver read the question and both answers.
- [ ] **Another person on a full Mac disk** (#323; a dev run whose data folder is on a small disk image filled to the end,
      the fake LibreLinkUp with two people): pick the other person → their glucose shows and a low one rings at once, nothing of
      the first one's on the card, the chart, the report or the export. Quit and open: the same. Pick the first one: everything
      is there. Make room → at the next reading the second one's are saved (quit and open: still there).
- [ ] **Whose pump** (docs/44, #328; the emulator, synthetic data; the fake EasyView below): your own glucose, Settings ›
      Source › *Choose pump* › *Medtrum Nano* → sign in → *Is this your pump?* names the person the account follows. *Cancel*:
      no pump on the card, a widget, the notification, the pump page or the watch (the log's hub line says no source), the
      page and Source say why, and opening either asks again; force-stop and reopen: the same. *It's mine* → it shows.
      Then *Whose glucose* → someone else's: gone at once, and asked again by that person's name; *Someone else's* → hidden,
      not asked again, *Whose pump* on its page changes it; back to yours: asked again, never shown by the first answer. The
      fake lists another person instead: the pump leaves and the question names the new one. A new sign-in with another
      email: asked. Someone else's LibreLinkUp → CareLink, *Same person*: the answer holds; *Someone else*: asked.
- [ ] **A child's pump on the parent's phone**: someone else's glucose (a followed Sukrara or the fake LibreLinkUp), then
      *Choose pump* (*MiniMed*, *Loop*, *Tandem* greyed: *Only with your own glucose*) › *Omnipod 5* → *Is this Ana's pump?*
      → *It's Ana's*: `OMNIPOD` shows beside Ana's glucose. *Whose glucose* → yours: gone at once and asked. *It's mine*
      instead: hidden beside Ana's, by itself on the card beside your own. `AAPS …` the same. (A removed and installed
      Omnipod 5 app asks again: `WhosePumpTest`, `Omnipod5SourceTest`.) A followed wearer's own pump
      stays the one shown while nothing is said. The Mac: an EasyView account signed in, any source: no pump, the pane says why.
- [ ] A Medtrum patch pump through EasyView (I5; `python3 tools/easyview-fake/fake.py`, which answers the follower login and
      `/mobile/ajax/monitor?flag=monitor_list` with contracts/sources/medtrum's synthetic `pump_status`, times moved to
      now, never a real account; Android `MEDTRUM --es server http://127.0.0.1:8768` + `adb reverse`; the Mac's
      pictures `EASYVIEW_PUMP=1 PUMP_CHART_OUT=<dir> swift test --filter EasyViewPumpRenders`). Its page: a wrong
      password says "EasyView refused the email or password" and saves nothing; the right one closes the dialog and asks
      whose pump it is; said to be yours, "Last pump data just now"; the card's shape shows the active insulin without a
      rate line, the pod badge and insulin left (no *Automatic corrections* row on the pump page). The fake's `code` 69:
      a pause slot; 96: the red octagon, "stopped" and *Insulin flow blocked*; 64: holding; back to 32: each closes. The
      fake stopped: "EasyView doesn't answer" with *Try again* (and by itself within 2 min once it's back). A second
      person with a pump: *The account follows* to pick, then whose it is. *Sign out* (confirmed): the pump leaves the card,
      the page asks to sign in. TalkBack / VoiceOver read the status line once as it changes.
- [ ] Omnipod 5 on the phone (I4, Android; the debug `OMNIPOD` command, words of its own under Omnipod 5's resource
      names; a real Omnipod 5 only on a tester's US phone): Settings › Source › *Choose pump* › *Omnipod 5*: the
      map follows *Where your glucose comes from*; *Allow notification access* opens Android's page (App info first for an
      install from a file) and Source has its row; without the access the row is red. Its page: with the access, *Waiting for Omnipod 5's status notification*. `OMNIPOD`: "Auto
      (stand-in) · 0.85 U active · just now" on the page, the card's shape with 0.85 u and no rate line, *Take insulin*
      hidden; `--es mode limited`: the half-shield slot, back to auto ends it; `--ez activity true`: the less-insulin
      slot; `--es mode nopod`: active insulin without a mode. `--es post alarm`: *Alarm showing · Pod blocked
      (stand-in)*, the red octagon and *Insulin flow blocked*; `--ez cancel true` on its id clears it;
      `--es alarm expired-advisory` and `unknown`: a generic alarm only (no icon, no pill), and `unknown` writes its
      diagnostic line (digits masked); `glucose` and `info`: nothing on the card. `--es lang es`: the Spanish
      stand-in words read the same. *Choose pump* › *No pump*: the pump leaves the card, *Undo* brings it back (MiniMed's reading, if any, keeps the
      listener). TalkBack reads the status line once as it changes. `unknown` again adds no line. On a tester's
      phone: a report's *Recent activity* carries any `omnipod5 post not read whole` line; compare it with reader.json.
- [ ] The unexplained-high checklist (L3, contracts/alerts/SPEC.md §9; timelines `contracts/alerts/scenarios/prompts.txt`)
      on the emulator with the debug pump: a pump chosen in Source, a set logged 3 days ago (Pump page › *Pick a
      time…*), `SYNTHETIC --ei level 280` (a high that stays), *Add treatment* › rapid insulin 90 min ago: within a
      reading the *Pump care* notification *Still high after your bolus* (notification volume, never an alarm sound;
      silent with *Where alerts ring* = the pump only) with the site / tubing or pod / ketones lines expanded and nothing about
      a dose; *Set changed* logs a set (it goes); again with *Turn off*: Settings › Alerts › *High that won't come down*
      is off, on again from there; a swipe keeps it away for that high. A set logged yesterday (day 1), a falling 280
      or a high with only automatic doses never asks. The Mac (its own rules) asks the same
      with *Set Changed* / *Turn Off*; mirroring her phone it doesn't. Spanish, TalkBack and VoiceOver read the switch
      and the notification.
- [ ] The set-and-sensor hint (L3, Android): `SYNTHETIC --ei endsInMin N` so the sensor ends on the set's due day
      (a 3-day set logged 2 days ago, the sensor ending tomorrow evening): the Pump page shows "Set and sensor both due
      tomorrow: change them together?" under the set; ✕ closes it (gone after leaving and reopening the page); a set
      logged now (another due day) takes it away. Spanish ("El equipo y el sensor tocan mañana…") and TalkBack.
- [ ] The new-time-zone prompt (L3, Android; `PumpClockPrompt`): CareLink on `tools/carelink-probe/fake.py` (Q33's
      `CARELINK` command), the emulator's zone UTC+1 and the fake's `tz=1`: nothing. `curl '…/_fake?tz=-5'` (the pump
      6 h behind): within a poll a silent *Pump care* notification *Your pump's clock is 6h behind* with *Turn off*
      (no sound, no heads-up), its tap opens the Pump page, whose line under the source says the same. A swipe: no new notification while the pair stays, the page's line stays. `tz=1` again:
      the line goes. `tz=3`: *2h ahead*. *Turn off*: both go; Settings › Insulin pump › *Pump's clock* (only with
      CareLink) turns it back on. Changing the emulator's zone (Settings › System › Date & time) asks too. Spanish
      (*El reloj de tu bomba va 6 h atrasado*) and TalkBack.

## Q35 Graph and metrics

The guide (#303, docs/FEATURES.md "Graph and metrics (both apps)"); THE content is `contracts/guide/guide.json`. Automated
already: `GuideContractTest` / `GuideShotsTest` (`:core:graph`: every picture, light / dark, en / es), `GuideStringsTest`,
`GuidePageGoldenTest` (`:feature:settings`), the tip's rule in `HomeViewModelTest`, the Mac's `GuideContractTests`.

- [ ] Android: Settings › *Guides* › its card (also *Help and feedback* › *Guides*, and search "guide",
      "symbols", "legend", "icons") opens the page:
      the intro, *How to read it* first, every picture sharp at its size and none cut; light and dark (each picture
      follows the theme); a 2× font wraps the sentences and keeps the pictures whole; TalkBack reads each item as its
      words and each section title as a heading. Each symbol is a row with the picture, name and words of its row in
      Settings › Graph or Metrics; the pump's appear with a pump (debug build, `PUMP
      --es state auto`), none without. Back returns where it came from.
- [ ] Android tip: on a phone where Sukrara was installed over a day ago, with setup done and no higher tip, home shows
      *Graph and metrics*; *See examples* opens the page and the tip is gone after Back; close → snackbar
      *Undo* brings it back; closed → Settings › *Show closed tips* brings it back. Not while an alert is under way.
- [ ] Mac: Help › *Graph and Metrics* (and Help's search), the menu bar value's right-click *Graph and Metrics…*, Settings › General
      and the panel's tip open the *Graph and Metrics* window (`sukrara-snap windows` → `guide`, `guide-pump`; `sukrara-snap
      shell` → `panel-guide-tip`); light and dark, VoiceOver reads each item as its words; the tip's *Not Now* and
      *See Examples* close it for good.
- [ ] Website: `/guide/` and `/es/guide/` (Q29's widths and themes); the Features tile links there.
- [ ] The pump on the Garmin watch (P3): the synthetic pump (`PUMP --es state more`) on a debug build with the watch
      app in the simulator (Connect IQ simulator link, docs/DEVELOPMENT.md): the glance and page 1 show the active insulin
      and "+35%" as the card's slot says it, and Aura's treatment field the drop and the amount; `PUMP --es state old`:
      struck with its age (Aura: grey); `lost` / `PUMP --ez on false`: the pump places go, the card's metric comes back.
      `adb logcat -s Sukrara.Garmin` shows the payload's `"pump"`.

## Q37 Sukrara for Mac stops and comes back

docs/FEATURES.md "When Sukrara for Mac stops". Only the installed app restarts itself, so this needs a throwaway build:
copy `apps/macos` (with `contracts`, `assets`, `tools`) outside any checkout, give it a bundle id and a name of its own
(`SukraraIDs`, `Info.plist.in`), leave only `restart` on in `ServicesPlan.all`, and build it without the widget. Never
crash the owner's Sukrara. Remove afterwards: the app, its data folder, its defaults, its `.ips` reports, its
LaunchServices entry (`lsregister -u`).

- [ ] `kill -TRAP <pid>`: back in about a second, the app in front keeps the keyboard; the panel says when it stopped and since
      when it works again; *OK* closes it for good, also after a restart of the app.
- [ ] *Quit*, `osascript … to quit`, *Force Quit*, `kill`: it stays closed and no `SukraraRestart` process is left.
- [ ] Crash it 5 times in a row: back after 1 s, 10 s, 1 min and 5 min, then the alert *Sukrara keeps stopping*. *Open Sukrara*
      opens it; crash it 5 more times and open it from Finder: the alert goes by itself. Again, and log out with the alert
      open: after logging in no alert and no `SukraraRestart` process is left.
- [ ] Crash it twice, open it by hand during the 10 s wait and *Quit*: it stays closed.
- [ ] Closed by `kill -9` for over a minute: *Alerts may have been missed in between*.
- [ ] `crash/crashes.json`: the functions have names; no glucose value, no name.
- [ ] The App Store version (TestFlight): the first three again, from Activity Monitor (*Force Quit*) and a crash.
- [ ] Synthetic: `sukrara-snap shell` → `panel-stopped-*.png`, `panel-stopped-missed-*.png`; `shell-es` for Spanish.

## Q40 Android Auto in a real car

**Before releasing a Full area change**, build the edition offering Full area from the sources under review. Check both APKs against their renderer selections in `contracts/apps/android/editions.json`. When Play is Compact-only, capture Full area on GitHub and verify Compact separately on Play.
Use a private directory outside the repo. Use synthetic data with a fresh in-range reading and a full history.
Run the Android Auto Desktop Head Unit at 1920 × 1080 with Maps on the left and Sukrara on the right.

1. Run `python3 -B tools/check/car_display.py --source-id > "$DIR/source-id.txt"` before capturing.
2. Launch from the app list. Save the complete display as `card-day.png`, `card-night.png`, `large-day.png`
   and `large-night.png` in that directory. Use the actual car app, including the surrounding host controls.
3. Run `python3 -B tools/check/car_display.py --review "$DIR"`. It checks digit size, graph coverage,
   theme and host context. Compare all four with the approved reference. Check for movement, unreadable labels,
   overlap, wasted space, cropped units and clipping when the host controls appear or disappear. Compare Compact
   with the Full area view at the same scale. Check the phone previews. Verify both surface permissions against the selected renderer in both APKs. The Play build must still exclude the updater and its permissions.
4. Show the owner the complete captures and report limitations. Obtain explicit approval of these images before
   publishing. Record only an actual approval against the returned review ID as described in the checker's help.
   Set `SUKRARA_CAR_REVIEW="$DIR"` for the release. A changed image or renderer needs a fresh review.

**Check metric priority on the emulator.** Use two time-in-range metrics without a pump. Log synthetic rapid insulin.
Compare the amount and age on the phone, Full area, the Compact picture and the optional music cover. Check that the
main metric remains, that the age advances without another reading, and that hiding the last treatment restores the
second metric. Try temporary metrics before the main one. Large number should keep its three-hour trace and no metrics.

**Exercise the live display on the emulator.** Start cold and check the first frames. Loading should give way to a reading without a false missing-reading warning. Also try no source and a disconnected host. Check the timestamps and units beside the button. In each layout wait for the button to fade, tap the card to reveal it, then tap the drop to switch once. Check that the time, reading and graph stay put during hide and reveal, including through a reading update. On wide screens, verify that three metrics can extend to the right margin with no empty column. On narrow or short screens, make sure the row and its arrow stay below the button. Check both layouts, the phone preview and an offset host overlay. Switch between views, change the reading and disable the display.
Re-enable it and reconnect. Freeze the synthetic source across the freshness deadline. Check that the time remains
visible while current and the number disappears when stale. Simulate an empty visible area and verify fallback.
Keep all health data, test frames containing Maps and review files out of the repo.

For the integrated display, stay parked. Check the phone’s test alerts before testing the car. Open Sukrara in Android Auto
without music or notification access. Compare the number, unit, trend, time and both layouts with the phone. Check that phone
alerts remain independent, including while locked. Turn off *Glucose in the Android Auto app* and verify the number clears.
Check reconnection and compare Play and GitHub availability with Settings › About. Distinguish an included service from
a launcher the host accepts. Never use a real reading for a deliberate disconnection or freeze experiment.

The following checks cover the independent music option.

FEATURES.md *Android Auto*, [docs/58](58-android-auto.md). First the emulator with Android Auto's Desktop Head Unit: docs/58 *Before it
ships*, in its order. Then here: **parked**, a second person to hold the phone if there is one, in this order. Write down the car and its
year, cable or wireless, Android Auto's version, and whether the music's card is the older one (the cover grey under the title) or the
redesign (the cover whole and bright). No picture goes in the repository. Each answer goes into docs/58's table *What it does and doesn't*;
*Tried in one real car so far* stays on the website and in the README until this list has been walked in a second one. What the first one showed: docs/58 *In a real car*.

- [ ] **An alert first.** Connected, *Glucose in the car* off, music at driving volume: Settings › Alerts › Very low › *Send a test alert*,
      then *Low*. Each is heard from the driver's seat, within a few seconds: from the phone's own speaker, not the car's. Once more with Do
      Not Disturb on, alarms allowed. Write down where it sounds and what the music does. Not heard: stop here, that is #372 and goes before
      everything below.
- [ ] The car as it is without Sukrara: does the screen behind the wheel show the song's cover? Keep a photo to compare.
- [ ] Set up on the phone: the switch → the question → *Not now*: the switch stays off. Again → *Continue* → Android's page → back: on, and
      *Allowed*. Music on: within seconds the card has the phone's value, arrow and time; the title, the artist, play, pause and next are the
      music's. The music app's own buttons are there from some apps; Spotify's like isn't.
- [ ] **Behind the wheel**: the song's own cover, or none. Never a number or a graph. Else switch it off and report it.
- [ ] Three readings within one song: the card follows each one, and its time is the phone's. The car announces and scrolls nothing.
- [ ] The card's buttons and the wheel's keys: pause, play, next, previous, next twice quickly; during a new song; after changing to
      another music app. The music obeys every one, and the card says what the music does.
- [ ] Swipe on to Android Auto's own page (*For you*) and back within 4 minutes: the number you left for a moment at most, with its time, then the
      current one. Again for 7 minutes: once, Android Auto goes to the music's own card by itself; swipe to the glucose: the current value at once,
      never an old one, and the wheel's keys worked all the time. Does the screen go to the glucose by itself after that, with a call or another app's
      player? Write down how long an old number stood. Once more with the car's own screen
      (its radio, the camera) in front of Android Auto for 7 minutes: which card is there afterwards?
- [ ] A test alert while the glucose is on the card: next, pause and a tap on the card don't stop it. The tap opens Sukrara on the phone, and the
      first touch there stops it. So does a tap on its notification. Out of the car for a minute, opening Sukrara by its icon stops one.
- [ ] A call and a spoken direction: the call has the screen; afterwards the music's card with the glucose, playing or paused as the music is.
- [ ] No music app open: no card of Sukrara's. With *Sukrara's card* on: one swipe away, still there after a minute (or its row says that it
      waits for music from an app that headphones can start). *Play* on it: write down what starts.
- [ ] **The headphones after an alert** (docs/58, check 12): music paused, a test alert, the phone out of the car, *play* on the headphones: the
      music app starts. Once more with no music app open and *Sukrara's card* on: write down what happens.
- [ ] Each *Look* in both sizes, by day and at night: what is cut, what the car writes over, what is read at one look from the driver's seat.
- [ ] Readings stopped (by cable, with the phone's Bluetooth off if it reads the sensor; the no-data alert will ring): from 5 minutes struck
      through and grey, from 20 *no readings since*. Never a value that looks current.
- [ ] **Taking it away.** The switch off: the song's cover, then the music's own card, within a few seconds: write down after how many the glucose was
      gone. On again at once: the glucose is back, the buttons work. Off for 5 s and on: back within 10 s. Then the access removed on Android's page: the music's card within a
      minute. The cable out, or the phone carried away: no glucose on any screen, and none when the car is started again without it.
- [ ] Sukrara ended (App info › *Force stop*; open it right after, until then nothing alerts): the music's card is back and its keys work.

## Q41 Sukrara for iPhone

docs/FEATURES.md, the sections that end in *(iPhone)*. In development. On an iPhone beside another phone that keeps the alarm; made-up data
only in a debug build. ☐ = nobody has seen it on an iPhone yet.

- [ ] First start: each page can be left and come back to; refusing notifications, alarms or Bluetooth is said, with the way to iPhone's
      Settings.
- [ ] A Libre 3 taken over from another phone: the other phone's app stops, the first value comes, the minutes before are filled.
- [ ] Locked for 20 minutes: every minute's value is there on opening, and in the Live Activity meanwhile.
- [ ] A very low with the iPhone locked and in silent mode: it rings until answered; *Mute* on the Lock Screen quiets it and the app lives on.
- [ ] *Try an Alarm in 10 Seconds* (Settings › Alerts › Alert Reliability), silent mode on, locked.
- [ ] Bluetooth off, out of reach, the iPhone restarted and not unlocked: *No data* rings on time; readings come back by themselves.
- [ ] With an account, a site or another Sukrara as the source and Sukrara closed: the app says that nothing rings then.
- [ ] Low Power Mode and Background App Refresh off: Alert Reliability says what no longer works.
- [ ] Night Alerts, looked at in the evening: what rings that night is what the page lists; a low set to ring like an alarm by day does so
      at night too; the bell says *Night alerts until 7:00*. The same following somebody whose night alerts are on; an alert's page by day
      then says that it *goes for the night too*, until something is changed on its page for the night.
- [ ] Settings › Alerts › Sounds: each pack played; *Try It in 10 Seconds*, locked: the chosen sound comes, an alarm until it is stopped, a
      notification once, and with silent mode on not at all; *No Sound* only shows.
- [ ] An invite's link tapped in Messages and read by iPhone's Camera, with Sukrara closed, in the background, in front with a page open
      and while somebody else is followed: *Follow Ana?* each time; without internet it says so.
- [ ] After an update of the app: opened once, the Live Activity is back and the alarms are planned again.
- [ ] Sensor End: a reminder at its time; *Sensor ended* once, again after the chosen hours, never in the night.
- [ ] Settings › Readings, Graph, Metrics: a change shows on the page's own card at once and on home; while their settings apply all
      but the unit is grey and says why. Live Activity says *Off* after turning it off in iPhone's Settings and coming back.
- [ ] Settings › Apple Health: turned on, Apple's sheet comes; with all three allowed, Health shows Sukrara's glucose once a minute for 30
      days, the insulin as bolus or basal and the carbs. A treatment changed and one deleted in Sukrara follow there. Off and on again:
      nothing twice. Locked for ten minutes, unlocked: the minutes are there. Only carbs allowed: the page says what isn't. Nothing
      allowed: it stays off, and *Open Health* opens Health.
- [ ] The Live Activity after 8 hours says how to bring it back; the widgets follow; both strike an old value.
- [ ] The Dynamic Island, closed and opened: in range, low, with an old value (-- and its age), light and dark; beside another app's. The
      Lock Screen's round and rectangular widget, by day, over a light and a dark wallpaper, and with Always On.
- [ ] The three widgets in every size, over nearly a whole page too, with the Home Screen light, dark, tinted and clear; *Edit Widget*: each choice
      changes that one alone, and *Same as the App* brings it back. None stays empty overnight (iOS gives them 30 MB).
- [ ] The Lock Screen's line over the clock and the three wide ones; after 5 minutes without a reading the line says *Was*, the others strike it.
- [ ] StandBy: the small widgets by day and red in the dark, the Live Activity over the whole screen. In a car or Apple's CarPlay Simulator: the
      Live Activity on the Dashboard, the small widgets, by day and by night; an old value struck there too; *Live Activities* turned off in the car's
      Settings hides it.
- [ ] Settings › Live Activity: each choice shows on the page's card at once, and on the Lock Screen.
- [ ] Home's graph with one hand: a swipe to yesterday and back, a finger that rests and slides, a tap, two taps, two fingers, the day's
      name and its calendar, *Now*. The phone is felt at a reading, at a limit and, stronger, at a treatment. The page still scrolls from
      the graph and Notification Center still comes down over it. The same while following somebody.
- [ ] An alert that begins while yesterday shows: the graph is back at now.
- [ ] A low with the iPhone locked: touch and hold it, *Log Carbs*, 15, *Save Carbs*, without unlocking: *Saved: 15g carbs*, the low goes, and
      *Undo* there brings it back. At a high *Log Rapid Insulin*, 4: *Save 4u rapid insulin?* first; swiped away, nothing is in the log. The same
      with Sukrara ended by iOS, and from an Apple Watch that shows the iPhone's notification.
- [ ] *"Log carbs in Sukrara"*, *"Apunta hidratos en Sukrara"*, locked and not: Siri asks how many grams, says kind and amount back, and saves only after
      *Yes*; *No* and silence save nothing. *"Log rapid insulin"*, *4.5* the same. *"Undo in Sukrara"* asks for the unlock and says what it took back;
      corrected in Sukrara before that, it stays, and Siri offers to open it.
- [ ] Siri, Shortcuts and Spotlight have no *Glucose now*, *Glucose over a period* or *Last treatments* while `SUKRARA_ASKS` is `NO`. Once it is `YES`:
      *"What's my glucose in Sukrara"*, *"Cuál es mi glucosa en Sukrara"*, locked and with Sukrara ended by iOS: value, trend, age. *"Glucose last night in
      Sukrara"* and *"Last treatments in Sukrara"* ask for the unlock first.
- [ ] The controls in Control Center, on the Lock Screen and on the Action button. *Read Glucose Aloud*, locked, in silent mode, with music playing and with
      Sukrara ended by iOS: it speaks, with the age; a second press stops it. Silent there but not in the open app: iOS wants the `audio` background
      mode, which was left out until this is seen (docs/62; Apple asks what it is for). *Add Treatment*: Face ID, then the form.
- [ ] Turning off *Alerts*, a very low, no readings or their *Ring Like an Alarm*, and *No Sound*: the question says what happens; a tap
      beside it changes nothing.
- [ ] A sensor that another phone holds (its Bluetooth on), scanned here: *Looking for the sensor*, after 2½ min *What to Do*; the
  other's Bluetooth off → the first reading by itself, and the page goes. The iPhone doesn't lock itself meanwhile. Locked by hand
  before it is found: the Lock Screen says to open Sukrara; opened, it is found. The Sensor Log then says what the locked iPhone
  did: *asking the sensor without a name for it*, then *found it* or *it is ours*, and a value within three or four minutes. *its
  certificate names the scanned sensor: yes* there tells whose a sensor is before any key. *CBErrorDomain 1* there: iOS refused a pause.
- [ ] A sensor forgotten here and scanned again an hour later, its other phone still holding it: nothing rings in the second of the
  scan, and No Readings 20 min after it, also with Sukrara asleep.
- [ ] The same without *Forget*: No Readings has rung, then *Scan Again*. It goes from the Lock Screen at the scan, and the next one comes
  20 min after the scan, not at its hour. Muted for 2 hours before the scan it stays muted.
- [ ] Sukrara used and then swiped away in the app switcher: within some seconds a banner without a sound, *Sukrara is closed*; opened again
  it is gone. Swiped away after an hour in a pocket: nothing at once, No Readings 20 min after the last reading, which says to open it.
- [ ] Swiped away in the evening and the iPhone left on its charger: does the Sensor Log say in the morning *the iPhone lies idle: iOS gives
  Sukrara a moment*, and *a reading came in it*? Did readings go on afterwards?
- [ ] The sensor scanned back with the other phone: within minutes *Another phone or app may have the sensor*; No Readings says it
  too, also with Sukrara asleep: its title fits, *Mute* is the first button, and *Forget This Sensor* opens Sukrara, which asks. After
  the yes a silent note says that nothing here warns of a low; it goes with the next scan. Bluetooth off and on instead: the sensor is
  tried again within two minutes, not at the end of the hour.
- [ ] The same with Bluetooth off on this iPhone while the other phone scans: after an hour home and the next No Readings ask whether
  another phone reads it now. Closed for hours and opened again, home asks that only after 2½ min.
- [ ] A new sensor: the Live Activity goes on through its warm-up, says when it is ready, and has the first value by itself.
- [ ] Add, change, delete and undo a treatment, also by shaking; VoiceOver reads the card and its actions, and goes through the graph's
      readings (up and down), its hours (three fingers) and its audio graph.
- [ ] LibreView's own file, saved from Safari and opened with Sukrara from Files, Mail and AirDrop, with Sukrara closed and with a treatment
      half typed: what is new, *Add*, the graph days back, *Undo*. The same file again: nothing new. A low on its way meanwhile rings on time.
- [ ] A file opened while a low rings: the alert stays in sight, *A file is waiting* under it; *Show* and *Don't Import*.
- [ ] Settings exported on Android and used on the iPhone, and back: the alert levels shown are the ones that ring; *Put Back* a day later.
- [ ] The same with somebody following by your settings: the sheet and *Put Back* say that your followers get these alerts too, and their phone
      alerts by them; what was imported before never shows on their phone.
- [ ] Used on the iPhone of somebody who follows, *Settings From* the followed person: the sheet says what gets quieter now, and under *Quieter
      Later* what does once they turn on Night Alerts; they do, and it is so. A file whose own level alerts at once: no *A file is waiting*.
- [ ] The report printed and sent as PDF; *Everything on This iPhone* saved to Files and opened in Numbers.
- [ ] Sharing one's own glucose: invite with the QR code and with the link, the same four digits on both, *Allow*; the readings, a dose
      and an alert there; locked for 20 minutes with one's own sensor: every reading there within 15 seconds; *Off* and on; end for one
      and for all: their Sukrara says so. Then follow somebody else: nothing of theirs reaches one's own followers. *Night Alerts* on for the
      first time, then a low of its own: with *Their settings* the other phone has the same night within seconds, and that low rings there
      too; off again: it goes there at once.
- [ ] A second iPhone with the same Apple Account, its own glucose there: Sharing offers the followers from iCloud Keychain; *Bring Them Here*, and
      they get its readings without doing anything; the first iPhone says *Another phone shares as you*. The same with a recovery code from an Android
      phone, and an iPhone's there. With *iCloud Keychain* off in Backup nothing is offered.
- [ ] An iPhone that shared with the version before: after the update *Backup* says *None*, its iCloud Keychain has nothing of Sukrara, and
      Sharing offers it once; *Not Now*, and it doesn't come back.
- [ ] An iPhone put back from its backup of before somebody was removed and somebody else allowed (#410): only the second gets the glucose.
- [ ] With VoiceOver, a very low, the iPhone opened by the icon: touch nothing for 6 min → the follower's phone says *no response*. The same, moving
      through home with some swipes → it doesn't (#411).
- [ ] LibreView (test versions; only with the owner's word, their own account): Settings › Share with Apps › LibreView on, the account, *Take
      Over*, *Send Earlier Glucose* right there; an hour locked: *Last sent* moves on, no reading and no alert is late. Airplane Mode for 20
      minutes: it says so and goes on by itself. *Sign Out*: off. The day after, LibreView's *Download glucose data*: each 5 minutes once.
      A dose, carbs with a note, a change and a deletion: LibreView shows each once, as it is in the log now.
- [ ] LibreView beside the Libre app (the same; LibreLinkUp is the source): on, the account. LibreLinkUp's readings go on for a quarter of an
      hour, a dose shows in LibreView under the device that the page names, and *Glucose* is greyed.
      Without an account: a debug build on a simulator, `python3 tools/librelinkup-probe/fake.py`, `LIBREVIEW_URL=http://127.0.0.1:8766`
      ([DEVELOPMENT.md](DEVELOPMENT.md#iphone)); every state of the page with `-page libreView -libreview <state>`.
- [ ] Nightscout and Tidepool on an iPhone (a site and an account of one's own): connect, and each has the last 30 days once and one arrow a
      reading; a dose, a change and a deletion follow; another uploader turned on for the site makes Sukrara wait; with another
      source chosen what waited goes too; the iPhone locked for an hour, and nothing is missing.
- [ ] Largest text size, Spanish, dark, 12- and 24-hour clock.
- [ ] With an Apple Watch on, no app of ours on it: the Smart Stack has the glucose, with its time; how many minutes it is behind the iPhone,
      over a day; the iPhone out of reach for 10 minutes: the value is struck through; after its 8 hours it says to open Sukrara. In a car
      (or Xcode's CarPlay simulator) the Dashboard has the same, wide and tall.
- [ ] Alert Reliability with a watch paired lists the alerts that only the watch gets, and without one says nothing of it. Then, iPhone
      locked, the watch on: *Try It in 10 Seconds* comes only to the wrist; *Try an Alarm in 10 Seconds* sounds on the iPhone and taps the
      wrist, and *Stop* on either ends both.

## Q29 Website

sukrara.mauri.app (`website/`, [`website/README.md`](../website/README.md)). Automated already: `npm run check`
(links, anchors, the apps' URLs, App Links, the feed). Locally: `cd website && npm run build && npx astro preview`.

- [ ] Home, features, Android, Mac, privacy, join (`/join/#` + 32 letters, and without), sounds, developers, one report and a
      wrong URL (the 404), each in light and dark, at desktop width and at ~400 px: nothing scrolls sideways, every
      app picture matches the theme (the settings' galleries don't: light in English, dark in Spanish), the hero's card
      and Mac panel don't hide each other.
- [ ] `/gallery/`, `/android/#settings` and `/mac/#settings`: every page whole to its last row, its name over it; a
      picture opens large, readable, and scrolls up and down to its end (wheel, finger, ↑ ↓, Page Up / Down, Home, End);
      its arrows, ← → and a swipe go through all of the web page's; Esc, the × and a click beside it close it, back
      where you were. In Chrome, Safari and Firefox it fades out as it faded in, the dim ground with it; with reduced
      motion, a short fade and nothing moves.
- [ ] Spanish: the same pages under `/es/`; the language menu switches both ways; with the browser in Spanish an
      English page shows the hint, which keeps the `#section` and whose × hides it for good.
- [ ] The download buttons show the newest release's version, size and date (a build that reached GitHub); *What's
      new* opens it; on a phone the APK downloads and installs. The badges under it (Google Play, F-Droid / Mac App
      Store, Obtainium / Homebrew, GitHub) are one row of the same height and open their place; *Get Obtainium* / *Get
      Homebrew* sit under theirs. Homebrew's copies the command and shows it with "Copied. Paste it into Terminal…";
      pasted into Terminal, it installs Sukrara.
- [ ] Pictures arrive as JPEG XL in Chrome 155+, Firefox 158+ and Safari (DevTools › Network › Type `jxl`), as AVIF
      in a browser without it, never WebP but for the Pebble banners; no card, crown or widget is cut at its edge.
- [ ] `/pebble/`, also with a round and a black and white watch picked: the day runs on both faces while it is in sight, its button
      stops it and the slider moves it; a dose and a low play with their steps, never two things at once; with reduced motion
      nothing moves until its button is pressed. At ~360 px the words over the three banners are easy to read. In Safari and Firefox too.
- [ ] Features: every tile visible, four across on a wide window, icon beside the words at ~400 px; a tile with the
      picture mark opens its picture centred (Escape, × or a click outside closes it, focus back on the tile); each
      home section's *See all* lands on its group; every tile still matches the README's "What it does".
- [ ] The sharing drawing: side by side on a wide window, top to bottom at ~400 px, every word inside its box; a dot
      leaves the phone on each route at once and the Bluetooth one arrives first.
- [ ] Sounds: a number plays with its progress ring, a second click stops it, *Play a random high…* plays one per
      pack.
- [ ] Keyboard and screen reader: the skip link, the header links, search (⌘K / Ctrl+K), every sound button says its
      pack, alert and number; with reduced motion the hero, the live dot and the sharing diagram stand still.
- [ ] After a deploy: `/.well-known/assetlinks.json` and `/.well-known/apple-app-site-association` answer 200 with
      the files, `/appcast.xml` is the feed, an invite link opens the app on a phone with Sukrara, and a page's link
      pasted in a chat app shows its own preview.

## Q36 Help and feedback (Android)

docs/FEATURES.md "Help and feedback (Android)". On an emulator, never on the owner's phone: the `FAULT` command makes the
debug build crash at every start until `FAULT --es at none` (sent while it crashes too: the receiver runs before the fault
only if the process is up, so `adb shell run-as app.mauri.sukrara rm /data/user_de/0/app.mauri.sukrara/files/debug-fault`
always works).

- [ ] Report: write, add a screenshot, cover a name, open each part, switch one off, *Send by email*: the address, subject,
      words and files are in the email app, the part switched off isn't, and the covered name is nowhere in the picture.
      Come back: *Check that it was sent*. *Open again*, then *Done*: `files/support/` holds no file but `facts.json`.
- [ ] Share a screenshot to Sukrara from Android's screenshot preview: the cover page, then the report.
- [ ] Type 15 lines with the keyboard open, then go up with the cursor: the line always shows, below the title bar and above
      the keyboard, also on a small phone with 200 % text (`wm size 720x1280`, `wm density 320`, `font_scale 2.0`). Open a
      part and go back: the report is where it was scrolled.
- [ ] Leave halfway, kill the app: the row says the draft's time; open it, bin, *Undo*, bin again.
- [ ] Without an email app (a fresh emulator): the note, *Other app*, *Copy address*.
- [ ] One crash: `FAULT --es at start --ei times 1`, open Sukrara: Android's dialog, Sukrara opens the next time with the card
      under the graph; × then *Undo*; *Report problem* has *Last crash* on.
- [ ] A loop: `FAULT --es at start`. Open Sukrara twice: the page. *Try again*: the page again. Lock the phone: the notification
      after the third crash, once, and starts going on (`adb logcat -s Sukrara.start`: after 1, 2, 4, then every 8 minutes).
      `FAULT --es at none`: within the next try the glucose notification is back without touching the phone, and the notice
      is gone 90 s later. From the page with the fault gone, *Try again* opens home.
- [ ] The loop, then install the same build again (`adb install -r`): Sukrara is back by itself.
- [ ] The loop, then restart the phone and leave it locked: no crash dialog over the lock screen; after the unlock, as above.
- [ ] The phone full (`fallocate`) with the loop: *Your phone's storage is full*, *Free up space*; a report still goes out.
- [ ] With the app broken: touch and hold the icon › *Help and feedback* and App info › *Additional settings in the app* open the
      page, and the email app can open the attached files.
- [ ] TalkBack (the cover page says what *Done* does), the largest font, Spanish, light and dark, *Remove animations*.

## Q38 Dexcom Share source

FEATURES.md *Dexcom Share as a source*, docs/56. Android first, on the emulator against the fake only, never Dexcom's servers and never a real
account (a real one locks after a few wrong passwords, in the Dexcom app too): `python3 tools/dexcom-share-fake/fake.py`, `adb
reverse tcp:8772 tcp:8772`, the debug `DEXCOMSHARE --es server http://127.0.0.1:8772`. Its accounts live in *Another country*
(`_fake?region=us` moves them); `_fake` alone shows its switches with the sign-ins counted.

- [ ] Source → *Dexcom Share* over a source in use: *Switch* → the form, *Nothing changes until this connects*. *United States* or
      the password `wrong`: refused, naming the three; again: the warning about the lock. `login=locked`: *Sign in* greyed with
      its time, also after ending the app; another name isn't greyed. `login=ok`, 15 minutes later (`date` on the emulator): it signs in.
- [ ] `share=off`, sign in: *Signed in, but no glucose yet*; *Try again*; *Change account* → the form; *Use it anyway* → home says that
      Dexcom Share has no glucose, never *Connecting*, and the history step doesn't say that 24 hours came. `share=on` → the readings
      come, 24 hours of them.
- [ ] **Watched without a reading**: with `share=off`, each way to an account, then nothing for 20 minutes → *No data* rings: a first
      setup; from another source of yours; from yours to someone else's; *Change account* → `other…` → *Someone else*; *Sign out*, 16
      minutes, sign in again. The same with LibreLinkUp's and Nightscout's fakes when the source or whose glucose changes.
- [ ] The card is live; ages up to about 6 minutes. `twice=1`: no double points. `value=39`: LOW; `value=401`: HIGH.
- [ ] `stopped=1` → *Late*, after 15 minutes *No readings from Dexcom Share* and the no-data alert at its own time; `stopped=0` → what
      was missed comes at once and only the newest alerts.
- [ ] `read=down&login=down` → *Dexcom doesn't answer*, *Try again*, *Dexcom's status page*; back by itself. `read=retired` →
      *stopped answering Sukrara*.
- [ ] `read=expired`: the glucose goes on, one more sign-in in `_fake`. With `login=refused` too: *Dexcom refused the password* on home
      and Source at once; `_fake` counts one more sign-in after 15 minutes and no other, whatever is tapped or restarted.
      *Sign in again*: the country and the name are there, the password isn't.
- [ ] `login=refused&read=expired`, `login=locked` before the 15 minutes are over, `login=refused` again: after the lock's half hour one
      last sign-in in `_fake`, then none. `read=odd`: after three 401s one new sign-in and the glucose is back.
- [ ] From Juggluco or a sensor with readings to an account with `share=off`, 25 minutes later: home says that Dexcom Share has no glucose,
      never *its last reading was…*.
- [ ] Another name (`other…`): *Is it the same person?* → *Cancel* (nothing changed), *Same person* (the history stays), *Someone else*
      → what goes, *Delete and continue*; from your own glucose the Source page then says *Someone else's*.
- [ ] Signed out in Settings: home says *Not signed in to Dexcom Share* with *Sign in* at once, under the last value while that shows, Source *Not signed in*, Settings › Sensor
      keeps the start set by hand. The same with LibreLinkUp.
- [ ] Change to LibreLinkUp (its fake) and, before its first reading and a minute after it, tap *Dexcom Share*, signed out: it asks both times, and
      *Nothing changes until this connects*; Back leaves LibreLinkUp read.
- [ ] To Juggluco and back: *Also saved on this phone* lists the account, no call in the fake's log meanwhile; back: no sign-in.
      *Sign out*: the readings stay, the row goes.
- [ ] Phone asleep (`dumpsys battery unplug`, `dumpsys deviceidle force-idle`) for 30 minutes: the fake's log has a read for every
      reading, within a minute of it.
- [ ] Settings › Sensor: *Choose sensor* has the Dexcom G7, ONE+ and G7 15 Day, and the G6 (*No longer made*) by its search; *Started* and
      *Lasts* (10, 15 days). *Lasts* 15 days, started 11 days ago, then *Lasts* 10 days: *−1d* and *Replace in Dexcom app* while readings come;
      `stopped=1` → after 15 minutes *Sensor ended*.
- [ ] Tidepool: *Glucose from Dexcom*, on; LibreView: nothing goes up.
- [ ] The Dexcom pairing page: *Use Dexcom Share* → the switch's question. Omnipod 5 and Tandem: *Dexcom Share* among what brings the
      glucose, with its map.
- [ ] Spanish, dark, 200 % text, TalkBack on the form (the menu, the greyed button's reason, the answers read out).

The Mac, against the same fake:

- [ ] `python3 tools/dexcom-share-fake/fake.py`, then a debug run with its own data: `SUKRARA_DEV=1 SUKRARA_DEV_HOME=<a new folder>
      SUKRARA_DEV_DEXCOMSHARE=http://127.0.0.1:8772 swift run Sukrara` in `apps/macos`. Setup → *No · Read it here* → *Dexcom Share*:
      password `wrong` once → what to check; twice → also the lock; `curl 'http://127.0.0.1:8772/_fake?login=locked'` → *Sign In*
      greyed with the time, another name isn't; `login=down` → *Dexcom doesn't answer* with the status page; `login=ok` → *Reading
      received*, the value in the menu bar.
- [ ] `share=off` and a new sign-in → *Signed in, but no glucose yet*; *Use It Anyway* → the panel says *Dexcom Share has no glucose*;
      `share=on` → it comes by itself.
- [ ] *Change Account…* → a name starting with `other` → *Is it the same person?*: each of its three answers; *Someone Else* lists the
      first history in *Also saved on this Mac*; signing in as the first one again brings it back.
- [ ] `stopped=1` → *Nothing new from Dexcom Share*; `read=expired` → one new sign-in, no state shown; `login=refused&read=expired` →
      *Dexcom refused the password*, *Sign In Again* with the country and the name filled in.
- [ ] Settings › Source › Dexcom Share: *Set Start…*, *Lasts* 10 → the card's time left; past its end *Replace in Dexcom app* beside
      the value, *Sensor ended* once the readings stop.
- [ ] Dexcom Share signed in, then another source chosen → no more calls in the fake's output; *Also saved on this Mac* › *Sign Out…*.
      Back to it an hour later with `read=down`: no sound at first, *Dexcom doesn't answer*, never *Nothing new*, and *No data* 20 min
      later (also after quitting and opening Sukrara); `read=ok` → the glucose.
- [ ] *Is it the same person?*: Return and Escape both cancel, and no button but *Cancel* is the blue one.

## Q39 Sukrara for Windows

A debug build with made-up data ([PORTING.md](../apps/windows/PORTING.md) "Look at it"); pages with `tools/windows/ui.ps1`. In Spanish and
English, light and dark.

**Doses, typed on a real keyboard** (*Add treatment*, then the same in an entry's *Edit*); after each, what the Treatments page has:

- [ ] Carbs 20, then rapid 4,5 at once → both. "45" and Enter in the same instant → 45. "45", Tab, Enter → 45.
- [ ] 0,5 by the arrows, then 8 → 0,58, never 80,5; Backspace takes the last digit.
- [ ] A paste with spaces and a unit (" 7,5 u") → 7,5. A comma in Spanish, a point in English.
- [ ] A note with an accent by a dead key, and an emoji from Windows' panel.
- [ ] Enter held for 2 s on 45 → one entry, and nothing else pressed. Enter on *Cancel* → nothing. An edit left with Esc → unchanged.
- [ ] Rapid and long-acting insulin and carbs, near doses of two pens and a bolus of the pump → one question names every dose; Enter, Esc and
      *Cancel* → nothing logged, all still typed; *Log anyway* → all of it, once. With ten doses near: they scroll, both buttons in sight.

**The window and the panel**

- [ ] Sukrara's own icon (the cube) in the Start menu, on the taskbar and in Alt+Tab with each window open, in the Task Manager, in *Installed apps* and
      on the downloaded installer; 100 and 200 %, light and dark.
- [ ] Many apps on the taskbar: open and close some with the glucose there → it stands beside the clock or before Start, never over a button, and doesn't
      jump back and forth; with the apps at the left; with the widgets' button and its weather on and off.
- [ ] Icon and glucose: open, close by Esc, a second click (also a slow one) and a click elsewhere, also right after signing in.
- [ ] Every page once, wide and narrow; a settings page keeps its place and what is typed while a reading comes in (a minute).
- [ ] The overview: wheel, Ctrl+wheel, drag, double-click, *Now*; touch and touchpad; with *Animation effects* off.
- [ ] Drag the glucose off the taskbar, to a second screen, back; unplug that screen; a film in full screen; a taskbar that hides.
- [ ] Explorer ended in Task Manager and started again; another scale: the number is back and goes on changing.
- [ ] The mouse on the glucose: words above it, on the taskbar, floating at the top of the screen, light and dark.
- [ ] Installed app: right-click its taskbar button → four entries, each opens its place, with Sukrara running and not. A `sukrara:join#…`
      link from a browser → the follow step, in front of the browser.
- [ ] Setup left halfway and opened again; a wrong alert level → *Confirm levels* doesn't go on.
- [ ] Narrator over the panel, Add treatment and a settings page; a contrast theme; 100, 150 and 200 %.

**Following someone** (`SUKRARA_LINK=none` for the made-up wearers; with a real phone, all of it once more)

- [ ] A link pasted, dropped, opened from the browser with Sukrara closed and open; a link that is none. Enter twice, fast → nobody is followed.
- [ ] A photo and a screenshot of the QR code, one from a dark theme, one without a code, a HEIC from an iPhone.
- [ ] *Choose picture…* (Windows' own dialog: no script can press it). Make the picture first: on their phone *Share › Invite*, a screenshot sent to
      this PC. Then *Settings › Source › Follow someone › Choose picture…*: the dialog opens over Sukrara, in *Pictures*, and lists only pictures.
      Its *Cancel* and Esc → the page as it was. The screenshot → *Looking up the invite…*, then who invites. Any other picture → *No Sukrara invite QR
      code found in that image*. The screenshot dragged from the Explorer onto the *Invite link* card does the same.
- [ ] **A real camera** (never tried): its light goes off with *Cancel*, another page, the window minimized or closed, and the invite read; during a
      video call; turned off in Windows' settings and on again; unplugged while it runs; two cameras.
- [ ] **With LibreLinkUp working, follow someone and don't answer on their phone**: the glucose and a low's alert go on. Then *Deny*, and once more
      with the invite expired and with *Cancel*: nothing changed. Then *Allow*: the glucose, the name and the alert settings are theirs at once.
      The same with Sukrara closed and opened while it waits.
- [ ] The same with a history here and *Someone else*: still there while it waits and after a *Deny*, gone after *Allow*.
- [ ] A real phone: *Allow*, *Deny*, the invite used by another device, expired, removed. *Cancel* while it waits → the phone hears of it.
- [ ] *Pair nearby*: the same six digits on both; *Different code* → nothing on the phone. Bluetooth off and refused.
- [ ] *Stop following* online and with the internet off (*Not told yet*, gone once back); keep and delete the history; then another source.
- [ ] First start of an installed Sukrara by an invite link → Welcome, then who invites. The setup closed at each step and opened again.
- [ ] *Only the icon* with the icon behind the ^ → the tip in the panel; taken out → gone within a minute; *Not now* → never again.

**The source** (made up: any password signs in; `refused`, `locked`, `offline`, `noOne`, `terms`… as the password is that answer; a Dexcom name that begins
with `empty` has no glucose). Then all of it with a real account and the real logic, which nobody has done yet:

- [ ] LibreLinkUp by keyboard alone: *Choose source…*, email, Enter, password, Enter, whose glucose. The old source goes on until then.
- [ ] A wrong password (once); the internet off; *Change account…* and back; *Sign out*; two people, and from one to the other: what the question says
      happens to the history is what happens.
- [ ] A password typed, then another page, or the window closed → gone. *Copy report* and the logs have no password, email, token or name.
- [ ] Nightscout: an address with `?token=` pasted and typed; http; a site that moved; *Treatments both ways* off and on.
- [ ] Dexcom Share: another account → *Same person* / *Someone else* / *Cancel*; a locked account (never on purpose with a real one).
- [ ] **MiniMed on Medtronic's real page** (never tried): the captcha, the code by email, the host in the bar, closing it, a second sign-in asks for
      the password again; `%TEMP%\Sukrara-sign-in-*` is gone afterwards. Once on a Windows 10 without WebView2.
- [ ] Medtrum: whose pump → yes, no, and another person's glucose afterwards → hidden and asked again.
- [ ] Juggluco on this network (made up: three phones; .42 wants a secret, .77 is another person's, .99 doesn't answer): nothing is looked for before *Look for Juggluco*; a phone
      found isn't read until it is clicked; `8.8.8.8` and a name are refused at once; .77 after .23 asks *Is it the same person?*, *Cancel* leaves *Answer…*; *Use the other now*.
- [ ] Juggluco for real, once the logic reads it: a phone with its web server on, on a home Wi-Fi that Windows calls *public*. **Windows Firewall asks nothing**, the first time either. The
      phone gets another address (its Wi-Fi off and on, or the router's list): Sukrara finds it again by itself. With a VPN on: *No answer*, never another network's phone.
- [ ] *Cancel* on a sign-in, at once and just before it ends, with another source in use: that one goes on, and the account is as before. MiniMed: *Cancel* before Medtronic's page shows.
- [ ] A pump that brought the glucose → *No pump* → another source: both change together, and going back half-way changes nothing.
- [ ] Narrator: the map's sentence, *In use*, a greyed row's reason, a sign-in's result without moving the focus.

**The Microsoft Store's version**, installed: docs/66 "With the first installed package" from start to end, before anything else of it.

**Widgets board**, with that package. Windows key + W:

- [ ] The picker has the three, with names, pictures and texts in Windows' language; each at each size, light and dark, nothing cut, at text
      size 150 % too.
- [ ] The board closed with a number, opened again: first *Getting your glucose…*, then the glucose, in how long?
- [ ] Sukrara quit, then once ended in Task Manager, with the board open → *Open Sukrara* at once, no number. A click opens it, and the
      glucose is back.
- [ ] The source silent for 6 and 21 minutes with the board open → struck through, then no number.
- [ ] The PC asleep for an hour, with the board open and with it closed → no old number when it wakes.
- [ ] `Sukrara.Widget.exe` ended in Task Manager: the alerts go on, and the board is right the next time it opens.
- [ ] Narrator: the picture's sentence, its day and time, what a click does. By keyboard: Tab to a widget, Enter.
- [ ] Settings › Graph and Metrics: *Widgets* can be chosen, and the widgets follow. In the website's version it is greyed, says why, and
      Task Manager has no `Sukrara.Widget.exe`.

**Real alerts** (the icon's right-click › *Real alerts*, or the installed app once it has a source)

- [ ] The sound stops with each button, the ×, and *Clear all* in the notification center.
- [ ] A high with the PC muted for 20 minutes → one banner, and one more only at its own repeat. The sound on again with the high still up → it rings
      once within some seconds; back in range by then → nothing. The same without speakers, and with Sukrara's notifications off.
- [ ] The icon's menu and *Choose picture…* left open for three minutes: Sukrara goes on (nothing on its error output, no restart).
- [ ] A silent change of the value while an alarm is up. Do not disturb. Headphones pulled out while it rings.
- [ ] *Sukrara may have stopped*: end Sukrara in Task Manager, wait: shown, with sound? Once more with `Sukrara.exe` renamed, after a
      restart of Windows, and on Windows 10.
- [ ] The PC asleep for an hour: on waking no old alert, *No data* only after the source was asked.
- [ ] Following with *Their settings*, a low up there and here (#395): *Mute all* for 30 min, then the PC asleep. The emulator back in
      range; awake again after the Mute's end: nothing rings and no low is on screen. The same with the low still on: it rings within a
      minute or so of the first reading. With alerts turned off here before the Mute ends: nothing rings; turned on again, it does.
- [ ] Sign out with Sukrara open, sign in: no word of a crash.
- [ ] A feed with `<sparkle:criticalUpdate/>` on a newer version: one notification, *This version of Sukrara may not alert you*, once; a click opens the
      panel with the update's row; gone two minutes after the new version runs.
- [ ] Installed, a notification shown, uninstalled → `HKCU\Software\Classes\AppUserModelId` has no `app.mauri.sukrara`, and nothing starts with Windows.
      Installed again over the data that stayed → the setup asks for *Start with Windows* again.

## Q42 Pebble (phone → watch, the plugin)

Nothing of it has been on a real phone or watch yet (docs/68). First an emulator with a stand-in app named `coredevices.coreapp`, then a
phone with the Pebble app, then a wrist. Made-up glucose until the last step.

**The link**
- [ ] Turn Pebble on in Sukrara with Sukrara's face already open on the watch: it gets glucose after it is opened once more, not before.
      The other way round (Pebble on, then the face opened): within seconds.
- [ ] Android ends Sukrara (swiped away, then the phone locked for an hour): opening the face starts it again and brings the value.
- [ ] Turn Pebble off: the face ages and strikes its value, nothing more arrives, and the Pebble app says that Sukrara is missing.
- [ ] Each row of docs/68 "One ring, one way" that a wrist can show: 1, 3, 4, 5, 8, 12. Count the buzzes, never two for one ring, but row 6.
- [ ] docs/68 "On a real watch, first": the seven questions.

**The page** (a development build; a published one must not have it, nor find it)
- [ ] Gravel on the phone: from off to a value on the wrist by what the page says alone, with no help. Each line under the switch goes by itself when it is solved, without leaving the page.
- [ ] Its button opens Gravel; while not allowed, Sukrara's page in it (`pebble://permission-requests/…`, read in the source only).
- [ ] Pebble's own app instead: does the notice read calmly, and is it clear what works? The row *Separate alert notifications* lands on that setting in Settings › Alerts, flashed, and says the new state on the way back.
- [ ] Take the app's *notification access* away: the page says so on the way back; *Allow* opens Android's page.
- [ ] Each of the four louder options, one at a time, on a wrist: does it do what its line says, no more?
- [ ] **Not logged from your watch, with only a Pebble**: with Pebble off in Sukrara, log 1 g of carbs in its app on the watch; turn Pebble on and open the app there again. The
      watch says that it wasn't logged, a silent notification comes, and its tap opens **the Pebble page** with the carbs and their time, also with Sukrara open on another page, and once more with a
      second entry. *Log* → in home's list at that time, once; gone from the Garmin page too. With a Garmin as well: each entry's notification opens its own watch's page.
- [ ] TalkBack: the question's number is read digit by digit; each greyed row says why; a watch's row with a problem reads the problem and then what it says of the connection.

**A test build, and the store** ([DEVELOPMENT.md](DEVELOPMENT.md#a-test-build), [docs/20](20-publishing.md#pebbles-store))
- [ ] The pre-release's text alone, on a phone that never had ours: from the link to a value on the wrist, in Gravel and in Pebble's app.
- [ ] The next test build opened over the last one: its number shows, and what the app had kept is still there.
- [ ] The store's app beside a test build: two apps, each keeps to itself; then the test one removed.
- [ ] The first automatic version: installed from the store before, does it arrive by itself, and when? In Gravel too?

**The plugin**
- [ ] *Connect* in its page in the Pebble app: the Pebble app shows the address, *Open* brings Sukrara's question with **the same number** as
      the page. *Not now*: the page stays "Waiting", then says not connected; the same link doesn't ask again. *Connect* once more, *Allow*:
      within seconds the page says "Connected" with the value and its time.
- [ ] **Who opened the link is Android's own record** (`PebblePlugin.openedBy`; docs/68 "A stranger's link"), read only in the source so far. The
      same link from the browser, from a note, by `adb shell am start -d` and from a small app that writes
      `android.intent.extra.REFERRER` = the Pebble app: the Pebble page opens and **nothing is asked**. From the Pebble app: it asks. On Android's oldest and newest that Sukrara runs on.
- [ ] A question left alone goes away after five minutes; leaving it with Back is a no.
- [ ] Another maker's face shows the glucose; one with internet access is asked about first. Sukrara stopped: when the value turns old the face
      loses it at its next refresh, or keeps it (many do): the time says so.
- [ ] The Pebble app's settings, *Complications*: the list of readings under *Health: glucose* with their values beside them, *Glucose with time* chosen first.
      On Core's *Complication Face* and one of Modern, BlockFace or Tangent: each of the first four readings; is the text cut, does an empty box show
      anywhere? *Trend* as a picture in Complication Face: it turns with the trend, and it goes when the value is old or Sukrara is closed.
- [ ] *Disconnect* in Sukrara: the page says "Disconnected in Sukrara". *Disconnect* in the page: Sukrara says it isn't connected.
- [ ] From another app on the phone, `http://127.0.0.1:17583/sukrara/plugin` answers 401 while connected, and nothing at all while not.
- [ ] Sukrara stopped and another app on that port (`toybox nc -s 127.0.0.1 -p 17583 -L cat` in `adb shell`): its page says that Sukrara doesn't answer, faces
      get `---`, and no question that arrives there has the key in it.
- [ ] TalkBack through the plugin's page: the state is read when it changes, once, not every three seconds.

## Q43 Sukrara on a Pebble's wrist (the watch app)

One sitting of 20 minutes, in this order, with a Time 2 (it has colour, touch and a speaker). Needs Sukrara on the phone with *Send to your Pebble* and *Alerts on the watch* on, a source with a reading each minute, and the sensor's own app or a
meter at hand: this moves a real limit and mutes real alerts. **To make an alert ring**: write down the *High* limit (Settings › Alerts), put it just under the glucose of now, lock the phone. To ring it again: the old limit, then the low one.

**Alerts (11 min)**
- [ ] The app open on the watch, it rings: one vibration, not two, and the alert with its reason, value and graph. No notification beside it.
- [ ] Press a button the moment it comes: nothing happens. A second later, Up: the amount of rapid insulin; Back: the alert again.
- [ ] Down, then Back: nothing is muted. Down, then Select: *Sending*, then *Highs muted* until the hour the phone says too. Select: unmuted, on both.
- [ ] Ring it again. The middle button, *Repeat less*: the phone says so; Select within 10 s takes it back. Then answer the alert on the phone: it leaves the watch by itself.
- [ ] *Keep vibrating* and *Sound* on, an amount half chosen from the list, ring it again: the alert covers it, and vibrates every 5 s with a tone until any button. Back returns to the amount.
- [ ] The watch's Quiet Time on, ring it again: the alert shows, dark, without vibrating or sounding.
- [ ] The phone on silent, ring it again: the watch vibrates as ever. In the phone's Do Not Disturb: it only shows the alert.
- [ ] The app closed, ring it again: the alert comes as a notification. With *Open Sukrara for an alert* on, once more: the app opens at the alert, and Back leaves it.

**Logging (5 min)**: 1 g of carbs, taken back each time. Out of reach = the watch's own Airplane Mode; the phone's Bluetooth off would stop a Libre 3 too.
- [ ] A short press on the middle button goes to the time and back. Held halfway and let go: nothing logged. Held: the screen fills, *Sending*, *Logged*; the phone has it with the right time. Select: undone, gone on the phone.
- [ ] Out of reach, hold again, with the finger over the edge of the glass too: *Not logged yet* at once, and it stays when the finger lets go. After Back it stands at the bottom of *Now*, first in the list, and, with the app closed, in the watch's list of apps.
- [ ] A second one, opened from the list and taken back: gone. *Mute all alerts* for 15 min: *Not muted yet*, *All alerts still ring*; take it back.
- [ ] In reach again, the app opened: the first is logged by itself, once, at its own time. Undo it on the phone.

**Reading it (3 min)**
- [ ] The four screens against the phone: the value, the arrow, time in range, the average. In daylight and in the dark, at arm's length.
- [ ] A finger at the right edge does what the button beside it does, and nowhere else.
- [ ] Out of reach for 5 minutes: the value says its age, then it is struck through; *Phone out of reach* below.

**Before you stop (1 min)**
- [ ] The *High* limit back, no alert muted (the phone and the watch's list), the three options and Quiet Time as before, nothing of these tests in the log.
