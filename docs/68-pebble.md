# 68 · Pebble: an app, two watch faces, and glucose for other faces

Issue #423 (from #201). Checked 2026-12-26: Pebble's guides (SDK 4.44), the source of its phone app, its firmware and PebbleKit
Android 2, the whole store catalogue, and a bench on the seven emulated watches with synthetic values. **Nothing was
tried on a real watch.** The first release is being built since 2026-12-26 ([decided](#decided)).

**Marks:** **C** read in the docs or the source · **P** proven on the bench · **R** reported by someone · **?** unknown.

## In half a page

- **An app, two watch faces (Hills and Tilt) and a plugin, all in the first release.** The plugin puts glucose on faces others made, but most of
  those can't tell that a value is old. On our own screens Sukrara strikes it as everywhere else.
- **Sukrara on the phone talks to the watch directly**, through PebbleKit Android 2: no server, no account, no internet
  permission for our app or face. It works in Pebble's own app and in Gravel (its build without Google services, on F-Droid).
- **Alerts: more control than on Garmin.** The phone can open our app on the watch, which vibrates its own pattern,
  repeats, stops by itself and gets through Quiet Time. It also closes whatever was open there, so it is an option.
- **Every Pebble**, round ones too: one code base in C drew the same payload on all seven. The first Pebble (24 KB) has
  room for one page, not for the whole app.
- **It can't drift from Garmin**: the payload, its rules and its cases are the ones Garmin has; the watch's decoder, the
  phone's packer and the C tests are generated from them.
- **The biggest unknown is the night.** A watch that lies still for 30 minutes turns Bluetooth and vibration off. Whether
  a sleeping arm counts as still has to be tried on a wrist.
- **Before #417 and without watch software**, Sukrara's glucose alerts don't reach a Pebble unless *Separate alert
  notifications* is on ([below](#sukraras-alerts-on-a-pebble-without-our-apps)).

![The same payload on the seven watches: Time 2, Round 2, 2 Duo, Time; Time Round, Pebble 2, the first Pebble](img/pebble/bench-seven-watches.webp)

*The bench's screens (synthetic data). They prove the platform; they are not a design.*

## Decided

By the owner, 2026-12-26:

| | Question | Decided |
|---|---|---|
| **P1** | What is in the first release? | "i want the full thing on the first release, including the plugin": the whole app with Garmin's feature set, the face, the plugin. (Recommended was a simple face and a one-page app first.) |
| **P2** | How does an alert reach the wrist, unless the person says otherwise? | As a notification, or by our face when it is open. *The phone opens our app* is an option: it closes whatever was open |
| **P3** | Are Sukrara's own notifications fixed for Pebble now? | Yes, in the next Android version (#417) |
| **P4** | The store | Published once it is ready, and CI publishes the updates by itself if possible. It is: [20 › Pebble's store](20-publishing.md#pebbles-store) |
| **P5** | The look | Approved the same day: the app as drawn, and both faces, Hills and Tilt ("we can make the hills and tilt watchfaces for the first release"), each an app of its own in the store |

They follow: **every watch** ("should also work for other pebble,s including round ones"), **C**, and the plugin's names from
those already in use. Writing to the plugins' makers or to Core Devices is the owner's to decide once ours works.

## The link

| | PebbleKit Android 2 | Classic PebbleKit | A plugin or JavaScript reading Sukrara's local server |
|---|---|---|---|
| How | a bound service between the two apps | broadcasts | `fetch` to 127.0.0.1 |
| Pebble's app / Gravel / Gadgetbridge | yes / yes / no | yes / off by default / yes | yes / no / no |
| Internet permission off for the Pebble app | works by design (**?** on a phone) | the same | fails: GrapheneOS's permission [covers localhost too](https://grapheneos.org/features#network-permission-toggle) |
| Can another app on the phone read the glucose? | no, one chosen app | yes, from the watch to the phone | only with the secret |

**Chosen: PebbleKit Android 2** ([source](https://github.com/pebble-dev/PebbleKitAndroid2), Apache-2.0) **C**:
- Sukrara sends to the open face or app and gets an answer per watch: taken, another app open, no permission, not
  connected, no answer in 10 s. It can open and close our app, and see which watches are connected and what is open.
- **Only what is open on the watch receives.** So the app asks for data when it opens, and the face is pushed to.
- It can't say whether our app is installed; only a message from it proves that.
- **The Pebble app is chosen and pinned** (package and signing certificate). The library's automatic choice takes the first
  app that declares the service, so a false one would get the glucose.
- Both apps have to be **in the same phone profile**.
- **No JavaScript in our app or face.** Then nothing of ours in the Pebble app can go online, and the text of our
  messages never reaches its log (with JavaScript it does, and a log can go out with a crash report).

**Built** (2026-12-26, Android `:integrations` `pebble`):
- **Our own few calls, not the library** **C**. The wire is one call each way with a bundle; the library is Apache-2.0 and fits F-Droid, but it picks the
  Pebble app itself, keeps that choice in DataStore (one more dependency, with Kermit), and has no place to check a certificate where a message comes in.
  Sukrara does the same for Garmin Connect.
- **What costs battery**: only an open face or app is sent to, a minute's reading at most each minute. A closed one, one out of reach or one not allowed
  waits for that to change, which Android tells us; only a send without an answer is tried again, after 15 s, then up to every 2 min.
- **Gravel hides the watch's serial number** in one direction and gives it in the other, so the link never depends on the two being equal.
- **The key its entries and mutes are signed with is a Pebble's own** (`pebble-watch-key`): when a key was made says what a watch had kept waiting for it (payload README *What
  waited for a key*), so Garmin's is never made or given by the Pebble link, nor the other way round.
- **Whose glucose changes, so does that key** (payload README *Another person's glucose*): what a watch kept for the person before is never logged, listed or done as a mute for the new one.
- **Both Pebble apps can't be installed together** **C**: they declare the same provider. The choice exists in Sukrara all the same.

**The door.** `PebbleListener`, where the Pebble app brings what a watch sends, is open to every app on the phone: no permission would do better **C**. PebbleKit's own
(`io.rebble.pebblekit2.permission.RECEIVE_DATA_FROM_WATCH`) is still asked for by both Pebble apps, but nobody defines it any more, and if Sukrara did, anyone could ask for it too. So it is
switched off until Pebble is on in Sukrara and a known Pebble app is here; every call is looked at (uid, package, certificate) before any of it is read; a stranger never gets an answer, the
same whatever Sukrara's state, and leaves neither work nor a line in the log. What a stranger can still learn: that Pebble is on. The cost: a face opened before Pebble is turned on has to be
opened again, since the Pebble app looks for Sukrara only then.

**The Pebble app's certificate.** Gravel's is in F-Droid's own index: `ffb5bd16…08d5d2`. **Pebble's own app has no official source**: Core Devices publishes it only
on Google Play and names its certificate nowhere. Looked for on 2026-12-26, one by one:
- **Digital Asset Links**: `repebble.com`, `www.` and `store.repebble.com` serve an empty list, and Google's own service says the same; `cloud.repebble.com`, the one App Links host in the app's manifest
  (`autoVerify`), has no file (404), nor have `apps.`, `developer.` and `index.repebble.com`.
- **Their repository** (`coredevices/mobileapp` e806799): its `google-services` file is a dummy ("replaceme" where the certificate goes). No releases, no build files to download; no issue names it.
- **F-Droid and IzzyOnDroid**: not there.
- **Exodus Privacy**, which downloads from Google Play itself: no certificate read ("no signatures found"), but the file's own SHA-256 for 1.18.0.3, `ba8141ebf68eb21adf3359d7c1da3613e263f22bf7f2d7bbd6858533b6a4908e`.
- **APKMirror**, which isn't theirs: `e16246184f6fc8f7a3f27314a43c300854556d11acf5956008a4df4ffe61c39d` ("C=US, ST=CA, L=Palo Alto, O=Core Devices, OU=Apps, CN=Core Devices") on 1.0.4.1 and 1.0.13.4, the versions whose page shows it.

**Sukrara takes APKMirror's** (26 December, the owner's decision to publish before the first try on a real watch). If it were wrong, Sukrara would say that the Pebble app on the phone isn't its
maker's and send it nothing: nobody else would get a reading. Still to do: compare it with a phone that has the app from Google Play (`adb shell pm path coredevices.coreapp`, `adb pull`,
`apksigner verify --print-certs`). If it is another, `cert` goes back to null in `PebblePhoneApp` and `pebble.json` until the right one is in, and the page says by itself that Sukrara on the watch needs Gravel.

**iPhone:** no companion link today: the phone app's own source says PebbleKit iOS doesn't work through it, and since
PebbleOS 4.48 the watch refuses other apps' Bluetooth services ([#3342](https://github.com/coredevices/PebbleOS/issues/3342)). What is left is mirrored notifications and
JavaScript, whose timers were measured 4 to 8 minutes late in the background (**R**, [forum](https://forum.repebble.com/t/1557)). Looked at again once
Sukrara's iPhone app is out.

**Following over the internet:** the follower's own phone runs Sukrara as a follower and feeds the watch, with history,
alerts, *No data* and mute already there. The Pebble side reading our relays by itself is possible, and discarded: a third
implementation of the protocol and of the alert rules, with no reliable alert.

## Alerts

| Way | Its own pattern | Quiet Time | Over another app | Answered on the wrist |
|---|---|---|---|---|
| The phone's notification, mirrored | new watches only | shown, silent | yes | our buttons; "Done" is Android's word, not Sukrara's |
| **Our face is open** | yes | gets through: we have to ask | only while it is open | no buttons on a face |
| **The phone opens our app** | yes, repeats, stops by itself | the same | closes it | anything, with Sukrara's own answer |
| A wakeup the watch set itself | yes | the same | closes it | the same; works with the phone away |
| The background worker | can't vibrate, can open our app | – | – | – |
| The speaker (Time 2, 2 Duo) | tones | plays unless the person mutes it for Quiet Time | with our app or face | – |

All **C**, from the firmware and the phone app. On Garmin a background or a face can't vibrate at all ([47](47-garmin-apps.md) §5).

- **The phone decides**, as everywhere: the watch has no limits of its own. Never two ways at once for one ring. The rule
  of `contracts/alerts` "On the wrist" holds: only what rang while the phone was locked.
- **Off by default, each its own option**: opening our app, repeating, sound, getting through Quiet Time, the watch's own
  *No data* (a wakeup moved forward by every reading).
- **Every buzz leaves its reason on the screen.** A buzz without one is what people complain about
  ([example](https://github.com/andrewchilds/t1000-pebble-cgm/issues/6)). No mute by shaking: another maker took it out for its accidental ones.
- **Standby Mode** (on by default) **C**: 30 minutes without movement turn off Bluetooth, vibration and light until the arm
  moves. A wakeup ends it on the three new watches; a message from the phone can't. The person can turn it off in the
  Pebble app.
- A notification that comes while the watch is out of reach is dropped, not sent later: Sukrara posts it again when the
  watch is back and the alert still stands.
- On the charger, mirrored notifications don't vibrate.

### One ring, one way

What the link does with each ring of the phone (Android `PebbleLink.takes`; every line is a test of the same name in `PebbleLinkTest`,
against a stand-in for the Pebble app written from its source; `AlertsOverThePebbleLinkTest` has the notification's side real too, `PebbleMeetsWatchTest` the watch's own C). The phone always rings as it would without a watch. "The notification"
is the phone's own, which the Pebble app mirrors: until Sukrara's face or app has answered, it is marked for this phone only, and if
the answer doesn't come it is posted again without that mark and without a sound.

| | When the phone rings | The watch gets it from |
|---|---|---|
| 1 | Locked, our face or app is open | our face or app, once |
| 2 | The same alert rings again | the same, once for each ring |
| 3 | Something else is open | the notification |
| 4 | In the person's hand (unlocked) | nothing: contracts/alerts "On the wrist" |
| 5 | The face closes before the message reaches it | the notification, at once |
| 6 | The face closes between buzzing and its answer | **both**: nobody can know, and a second buzz is better than none |
| 7 | No answer in 10 s, watch busy, not allowed, Pebble app killed | the notification, at most 30 s later |
| 8 | No watch in reach | whatever is open on it when it comes back, if the alert still stands unseen; never twice |
| 9 | The watch goes out of reach with the ring on its way | as 8 |
| 10 | As 8, but over, muted or seen meanwhile | nothing |
| 11 | Two watches, our face on one of them | the notification, on both; our face says it only when every watch can |
| 12 | *Sukrara opens on the watch* is on | our app, opened; the notification if it hasn't asked for its data in 8 s |
| 13 | Our face never heard from, another watch's app reads the notifications (Garmin Connect, Fitbit, Zepp, Mi Fitness, Huawei Health, Gadgetbridge… `OtherWatches`) or is Android's own, or alerts on the Pebble off | the notification, as without the link: marked for this phone only, it could be missing on the other watch |
| 14 | Before the link runs: Android had ended Sukrara and the alert itself starts it (*No data* above all, whose next ring is an hour away) | the phone rings at once, as ever; once the link knows that the alerts go to a watch, as 8 |
| 14 | A second ring with the first on its way | each by its own line |
| 15 | Android ends Sukrara with a ring on its way | decided again at the next start |
| 16 | Unlocked while the ring is on its way | nothing more |
| 17 | The notification fails and its plain stand-in is posted | the same way, one buzz |
| 18 | The watch comes and goes while a ring waits for it | as 8, once it stays |
| 19 | It gives the ring back before Android has the notification up | the notification, once it is up |
| 20 | The next ring comes by the notification while an older one waits for a watch | the notification, once for both |
| 21 | It rang very low without a watch, which comes back to a low | as 8, for what stands now |
| 22 | A worse level rings while the first is on its way | the worse one by its own line; the first is told with it |
| 23 | *Sukrara opens on the watch*: two alerts of one moment, or two watches | our app, opened once on each; each alert said there |
| 24 | Muted with the ring on its way | nothing: the note that takes the alert's place never goes to the watch |
| 25 | No watch in reach as far as the link knows, and one is there | the link asks again at each such ring, and then as 8: about 3 s later |
| 26 | The phone's Do Not Disturb silences it, or its channel has neither sound nor vibration | our face or app where one is open on every watch, shown with the glucose, no vibration, nothing opened; else the notification, as without the link. Nobody owes it later |
| 27 | It rang with no watch in reach, and the phone would be silent by the time one is back | as 26 |

- **The answer proves the buzz** **C**: the firmware confirms a message only after the app's callback has run (`app_message_inbox_receive`), and our
  watch code buzzes in that callback. So the buzz is asked for in the message itself (`RING`), never worked out from a new kind in the payload:
  a face opened after a notification shows the alert and stays quiet.
- **Only Do Not Disturb and the alert's own channel keep the wrist still** (26, 27): what they silence doesn't vibrate by our face or app, whatever the options say. **A phone on silent doesn't** (nor in vibrate mode, nor with
  the volume at nothing): whoever silences the phone and wears a watch wants the alert there, at night above all, and any app's notification vibrates there then too, as the Pebble app looks at Do Not Disturb but never at silent mode
  (`LibPebbleNotificationListener.isNotificationFilteredByDoNotDisturb`). So an alert does the same whatever is open on the watch. One like an alarm that gets through Do Not Disturb vibrates here too, and so does one that Android dropped by
  itself (a call, a car, #372): nobody silenced that.
- **The phone stays awake until the ring is on the wrist** (`StayAwake`, at most 30 s for each step): the runtime keeps it awake for 15 s from right before a ring, and
  the slow ways above (7, 8, 12) take longer; asleep, their waits would stand still and the alert would come with the phone's next waking. Not for glucose, which is struck in time by itself.
- **While the link gives alerts, they are notifications of their own** also with *Separate alert notifications* off: the Pebble app leaves out the glucose notification.
- **Not covered**: a watch that is out of reach while the Pebble app still thinks it is connected loses the notification, as any other app's; the
  next ring comes through. An alert that rings only once has no next one.

### Sukrara's alerts on a Pebble without our apps

Checked in both sources. By default an alert rings inside the ongoing glucose notification (`alerts.separate` off,
`LiveNotification` `setOngoing(true)`), and the Pebble app ignores every ongoing notification
([NotificationHandler.kt](https://github.com/coredevices/mobileapp/blob/master/libpebble3/src/androidMain/kotlin/io/rebble/libpebblecommon/notification/NotificationHandler.kt), "Don't even check (or persist) ongoing notifications"). So nothing reaches the wrist.

What P3 changed (#417, [36](36-glucose-notification.md) §15 has the how and the why):
1. *Separate alert notifications* is suggested when a Pebble app is installed (Pebble, Gravel, microPebble, Gadgetbridge), as it is for Wear OS and Samsung.
2. One buzz for each ring. The Pebble app takes each changed text as a new notification, whether Android sounded or not, and drops one that says
   the same even when it rang. So a ring is a new notification (the last one is taken away first), and what goes without a sound is for the phone
   only. Keeping the text still between rings, as this page asked for first, would have made every low a flat one: one buzz, then none.
3. The watch gets buttons of its own, *Mute 30 min* and *Mute 1 h*: today's *Mute* takes a typed answer, and the watch
   offers "Ok, Yes, No, Call me" for it.
4. The alert again when the watch comes back into reach: only over the link ([above](#one-ring-one-way), 8), which knows that the watch missed it.
   Without the link the wait is at most one repeat.

How often it really buzzes has to be seen on a watch.

## The plugin

- **What it is**: JavaScript in the Pebble phone app that lends readings to any face, app or voice assistant that asks
  ([guide](https://developer.repebble.com/guides/plugins/preview/)). Pebble's own app only; it runs only while something reads it, so it can't be an alarm.
- **Reach** **C**: 252 faces and apps read plugins, 72 of them (Core's demos aside) show the readings the person picked. Glucose
  would be on those with no work of their makers.
- **Old values** **C**: about 59 of the 72 don't look at a reading's `validUntilMs`, nor does the phone app. Core's
  [demo face](https://github.com/coredevices/pebble-apps/tree/main/complication-face) keeps the last value on the watch and shows it again after a restart. With the phone out of reach, an old number looks current.
  (Counted by searching the published JavaScript, ±2; a few may age values on the watch by a rule of their own.)
- **So**: the plugin stops serving a value the moment Sukrara would strike it, offers one reading that carries its own time
  (`112 14:35`, the first in the Pebble app's list, which chooses the first by itself), and its page says plainly that other faces may keep an old value.
- **No value is said, not left out** **C**: a face that gets fewer readings than before, or an error, often keeps the last ones (Core's demo keeps an
  arrow). So an old value becomes `---` and the arrow an empty picture; Sukrara's silence is a reading too (`status`), not an error.
- **The arrow** **C**: no text or number font of PebbleOS has ↗ ↑ ↓ ↘; it draws an empty box. → ⬆ ⬇ are among the emoji that go with Gothic 14 to 28, and
  the number fonts lack even `\` and `^`. So the texts have the signs of the other glucose plugins (`112 /`), and a face that asks for a picture gets
  the arrow, turned by degrees, in black or in the level's colour. (Read 2026-12-26 in PebbleOS's `resource_map.json` and the glyph tables of its Gothic,
  emoji and Bitham files; not seen on a watch.)
- **For a face's colours and graph**: the level as a word and a number, the person's five limits, 3 h of history, the change. What each is for, for who makes
  faces: [PEBBLE-FACES.md](PEBBLE-FACES.md), whose example the plugin's test runs.
- **Names**: three glucose plugins exist and disagree, `health/glucose` (two) and `glucose/reading` (one). **Take `health/glucose`**, which four
  faces read by name: the number in mg/dL with its `unit`, the text in the person's unit. The bench used the other name; one word to change.
- **Our own permission** guards it, of the kind `read` **C**: the Pebble app asks the person about a face that can send data off the phone, when it is installed or first reads. One that can't shows the glucose unasked,
  which stays on the phone and the watch; the plugin's page says so. In the Pebble app's settings a person can have every app ask, or none. The other kinds:
  - `dangerous`, asked about always, whatever those settings: **what we would like**. The guide and the phone app (since 1.16.0.4) have it, but SDK 4.44's build stops at it. Written into the finished file it would work on the phone; whether
    the store takes such a file isn't known, so not done. To be changed the day the SDK takes it.
  - `write`: asked about for every face, but it says of ours that it changes the person's data, which is false.
  - `exfiltrating`: the same, and every face that holds it then counts as one that sends data away, so it is asked about all it reads.
- **Link**: a local server of its own in Sukrara, so it needs the Pebble app's network permission. Pebble plans PebbleKit for plugins; it
  would then use the same link as our app.

### The plugin's source

Android `PebblePlugin`, 127.0.0.1:17583 (`pebble.json` `source`). Any app on the phone can reach a local port and Android doesn't say which one does, so it answers only what is signed with a key. It is open only while Pebble is on
and the plugin is allowed, gives the glucose, its history and the person's limits, never treatments, sensor or pump, and is apart from Garmin's port, which needs no key.
It needs no certificate, since the person hands the key over: it works with Pebble's own app today.

**The key itself never goes there** (`pebble-source.json` has the cases, run by both sides). Any app can take the port while Sukrara is closed, and would have been sent the key with the first question. So:
- A question carries the time, a number that is new each time and their HMAC-SHA256 with the key. It is good once and for 15 s: both sides have the same phone's clock.
- The answer is signed for that very question, so whoever else has the port can't pass a glucose off as Sukrara's, not even one it saw before.
- **What is left**: an app that had the port could repeat a question it caught within those 15 s, once Sukrara has the port again, and get one reading. It would have to give the
  port up in time for that. Encrypting the answer would close it too; not worth a cipher of our own.
- The plugin's script has no crypto on any phone, so SHA-256 is written out in it (`sign.js`), held to Node's by the test.

How the key gets from one app to the other **C** (read in the Pebble app's source, not tried on a phone):

| Way | For the person | |
|---|---|---|
| Sukrara opens the plugin's settings page filled in | nothing to type | **Can't be done**: `pebble://` opens the store, a tab or an app's page (`permission-requests/<id>`), never a settings page, and takes nothing along |
| Copy and paste a long key | two apps, a long press in a web page | the clipboard has a key to the glucose |
| Type a code that Sukrara shows | six digits, from memory | works; needs a limit of tries |
| **The other way round: the plugin's settings page makes the key and opens Sukrara with it** | *Connect*, *Open*, *Allow* | **taken**: nothing to type, and Sukrara asks in its own words |

- The page's *Connect* makes a random key of 128 bits, keeps it in the plugin's `secureStorage` and opens `https://sukrara.mauri.app/pebble/connect/#<key>` (`Pebble.openUrl`, http(s) only; the Pebble app shows the
  address and asks). Android gives that link to Sukrara, as it does an invite's.
- **A stranger's link.** Anyone can write such a link with a key of their own, and would read the glucose if the person said yes. So:
  - Sukrara asks only when **the Pebble app opened it**, by Android's own record (`Activity.getReferrer` with the opener's own words taken out first **?** on a phone). A web page or another app only gets the Pebble page.
  - Another maker's settings page in the Pebble app could still open one. The question therefore shows **a number of four digits made from the key, which our plugin's page shows too**, says to answer yes only right after *Connect* there, and has *Not now* as the easy answer.
  - It asks **once per link**, for five minutes; a yes counts only for the number that was on the screen. A key from an app that isn't asked about is dropped.
- **If the browser opens the link** instead, the key stays in its history and is worth nothing: Sukrara never got it, and *Connect* makes a new one each time. The page there says that nothing was connected and how to let Sukrara
  open its links, and takes the part after the # out of the address. That part never reaches the website's server.
- The key is kept in each app's encrypted store. It is no setting: it isn't in the settings file, nor in a log.
- **It ends from both sides**: *Disconnect* in the plugin tells Sukrara and forgets the key; in Sukrara the port closes, and the plugin's page says it was disconnected there.
- Its page says what a face can't: always look at the time.

## What is shared, and what holds it

| Shared with Garmin | Not shared |
|---|---|
| The payload: schema, cases, profiles, version and order rules | The code: C here, Monkey C there, held by the same cases |
| Entries, undo, mutes: the contract and the phone's side | How messages travel |
| Words, settings schema, the 64-colour palette, the reference drawings, the round 260 px class | Layouts, fonts for text, the system's menus, the store |

- **C, not Pebble's JavaScript (Alloy)** **P**: Alloy runs on two of the seven watches. Our references don't run there either: `app.js` compiles to
  134 KB for a heap of 122 KB, and Aura's layout runs out of memory.
- **The payload travels packed** **P**: a full day is 612 bytes (2,006 as JSON), the fullest allowed 1,522 (4,173). Pebble's messages are flat, so the same dictionary isn't
  possible. The parts that never move (`contracts/apps/formats.json`) come first, so any version can read the current value.
- **Generated from `schema.json` and `cases.json`** **P**: the C decoder, the plan of the phone's packer, the C tests. 349 checks run on a computer in about a second and pass on six
  watches (the test suite is too big for the first Pebble). A Kotlin packer gives the same bytes as the JavaScript one for all 32 cases. The plugin's rules pass
  1,345 checks in Node.
- **Gaps in the contract** found by breaking rules on purpose: `cases.json` doesn't notice a wrong strike time (`freshness.json` does, so it is generated too), and has no case for the rounding of mmol/L.
- **Pictures** **P**: two boots gave identical ones, so a fingerprint per case works. 20 to 25 s per watch. GitHub's Linux runner: **?**, another project does it.

**Garmin had a fault that this found** (#418, mended): the watches struck every value at 300 s, while `contracts/graph/freshness` gives 420 to 480 s for sources that
send every 5 minutes (Dexcom, MiniMed, Nightscout). The payload now says when its glucose turns old (`g.old`), for Garmin and Pebble alike.

## The watches

| | Time 2 | Round 2 | 2 Duo | Time | Time Round | Pebble 2 | First Pebble, Steel |
|---|---|---|---|---|---|---|---|
| Platform | emery | gabbro | flint | basalt | chalk | diorite | aplite |
| Screen | 200×228 | **round** 260×260 | 144×168 | 144×168 | **round** 180×180 | 144×168 | 144×168 |
| Colours | 64 | 64 | black, white | 64 | 64 | black, white | black, white |
| Free beside the 24 h profile **P** | 119 KB | 119 KB | 54 KB | 54 KB | 54 KB | 54 KB | **13 KB** |
| Storage per app | 1 MB | 1 MB | 1 MB | 4 KB | 4 KB | 4 KB | 4 KB |
| Speaker / microphone | yes / yes | no / yes | yes / yes | no / yes | no / yes | no / yes | no / no |
| New firmware | yes | yes | yes | no | no | no | no |

- **Round**: the value centred high, the chart across the widest part, rows inside the circle.
- **Without colour** a low and an in-range value look the same: a word or an inverted band has to say it.
- **First Pebble**: value, arrow, age and chart. The list, the numbers and logging don't fit (the whole app's size is an estimate).
- **Battery** with an update a minute: **?**. Start there, keep every 5 minutes as the fallback.

## What people ask for

In order, from forums, GitHub, Hacker News and store texts (Reddit and Discord couldn't be read):
1. The number always in view, never an old one as new. "I have to click multiple buttons and wait" is said of other watches ([HN](https://news.ycombinator.com/item?id=42876702)).
2. No server, no account, no internet permission. No glucose app found on Pebble offers a follower that.
3. An alert decided by the phone, with its reason, stopped with one button.
4. Glucose on the face they already like ([forum](https://forum.repebble.com/t/data-provider-plugins-for-the-pebble-app/1870)).
5. The chart, how long the sensor has left, logging.

**In Pebble's own style** ([guides](https://developer.repebble.com/guides/design-and-interaction/core-experience/)): one thing per screen, buttons first (Up and Down move, Select acts, Back leaves), the action bar, large bold type,
few flat colours, short animations that explain, the past and the future as a timeline. Holding a button on any face opens our app (*Quick Launch*). From our Garmin design, Aura's glow, thin rings and
small text would look foreign; the freshness steps, the person's limits, words before colour, the one list and undo stay.

**Voice** (later): carbs, shown large and confirmed with a button. **Insulin never by voice alone.**

## Plan

All of it is the first release; the steps say what waits for what.

1. **Sukrara for Android** (#417): the points above. On its own, in the next Android version.
2. **The time a glucose turns old** in the watch payload (#418), for Garmin and Pebble.
3. **Ground**: the generator, the packer, the C rules with entries, undo and mutes, their tests and checks.
4. **Link**: PebbleKit Android 2 in Sukrara, its settings page, alerts on the wrist.
5. **Design**: the face, the whole app and the phone's page, for a rectangle and a circle, with and without colour. The owner approves it; steps 3, 4 and 7 don't wait for it.
6. **Screens**: the app (chart, numbers, the list, logging, mute, alert) and the face, drawn from the approved design.
7. **Plugin**, on the same generated rules.
8. **First test on a wrist** with a `.pbw` file, before the store: the Pebble app opens such a file without a store, an account or a cable.
9. **Store and CI**: listings, publishing from CI, README, FEATURES.md, QA.md, the website.

The code: [`apps/pebble`](../apps/pebble/README.md), the phone's side beside Garmin's in `:integrations` (`pebble`), a side `pebble` in the parity group `watchface-link`.

### In Sukrara

**Step 3, the ground** (2026-12-26), from the bench:

| Brought in | Changed on the way |
|---|---|
| The packed payload | its own version (`watch-packed`), since a new key moves its bytes though JSON readers ignore it; the glucose's time and value once, in the head; a number outside the schema's range is a damaged message |
| The generator | in Python; it stops at an expectation it doesn't know, at a list or a text without a limit, and at changed bytes under a version that is out |
| The rules in C | with what rings, the outbox, its signature; when a glucose turns old comes from the payload (`g.old`, #418), 5 minutes where it doesn't say |
| The plugin's rules | `health/glucose` instead of `glucose/reading`; the value with its own time (`112 14:35`); the history in mg/dL |

| Left out | Why |
|---|---|
| The bench's drawing | the design isn't approved: a placeholder stands in its place |
| The cases run on the watches themselves | the same C runs on a computer with stricter checks; the bench had shown six watches agree |
| Writes without a signature | the link says who speaks, and still: one rule for every watch, and what changes a dose or silences an alert doesn't hang on one check (payload README "The watch's requests") |
| The plugin inside the app's file | the app would then ask for the local network and carry JavaScript ([why](../apps/pebble/README.md#the-plugin-is-an-app-of-its-own)) |

**Step 4, the page** (2026-12-26), [FEATURES.md](FEATURES.md) "Sukrara on a Pebble (the phone's side)":

| Brought in | |
|---|---|
| The page, built from the Garmin page's parts | the first thing in the way under the switch; the watches; the alerts of P2; the plugin with the question and its number |
| In every build from Android 0.29.1 on (`PebbleOffer`) | it leads to sukrara.mauri.app/pebble for the watch apps, which has their files from the release on and Pebble's store once `pebble.json` has the listings (`store`). So no version of Sukrara waits for a store |
| *Separate alert notifications* greyed while the Pebble gets the alerts | it is on by itself then, on both pages that have it |
| The website's page for the plugin's link when the browser opens it | says that nothing was connected, and takes the part after the # out of the address |
| *Not logged from your watch*, and the line for a phone without a key, as the Garmin page has them (`NotLoggedList`, `PushedKey`: one class each for both) | they were on the Garmin page alone, where somebody with only a Pebble never looks. The notification opens the page of the watch that sent the last one |

| Left out | Why |
|---|---|
| A page that says *coming* in published versions, where a Pebble app is installed | it could do nothing and would go stale; what works there today is offered in Settings › Alerts (#417) |
| A *Send* button, as Garmin has | every change goes out by itself, and only to what is open on the watch: a tap would mostly show nothing. Without a key, opening Sukrara on the watch again asks for it |
| An address on the website for the notification's tap, as the watch's and the plugin's links have | nothing outside Sukrara opens it: an action of its own (`ACTION_WATCH_PAGE`), as the other notifications |
| Rows to our listings in the store | there are none yet: they come with step 9, where *Open Sukrara once on your watch* needs them |
| A preview of the watch | the design isn't approved |

**Step 6, the faces** (2026-12-26), [FEATURES.md](FEATURES.md) "Hills and Tilt". Both approved as drawn, two apps with one program:

| Brought in | |
|---|---|
| The drawings, function by function, over one drawing kit that the app has too | laid over the approved pictures, picture by picture, on every watch |
| The treatments of the last 3 h in a face's payload (`also`) | Hills' flags; Garmin's face has only the last one |
| A message box of 1,024 bytes for a face (`faceMessage`) | the first Pebble has 24 KB for the face, its message and its drawing |
| The screens as a test, drawn by each watch's own software | fingerprints, the stack, cut texts: `apps/pebble/test/screens`; the app's code runs as it is, with a clock and a language that the test sets |

| Left out | Why |
|---|---|
| **A field of the person's choice** from another plugin (weather, next event, steps) | Only JavaScript in the face can read one today (`preferences/complications`, the readings a person picked in the Pebble app). It would cost: the face that can't go online and asks for nothing would ask for the location or the calendar, one question each, because we have an app on the phone and data could leave it; Gravel has no plugins; our messages would reach the Pebble app's log; and a second listener would stand beside the one that answers for an alert. Pebble says that reading plugins from C is *likely*: then it is a small text beside the date, off until chosen, and nothing of the above. The issue of Pebble's limits has it |
| Dial | the owner chose two |
| A setting on the watch or on the phone's page | nothing to choose yet |

**Step 9, the store** (2026-12-26), [20 › Pebble's store](20-publishing.md#pebbles-store). Nothing published, nobody signed in:

| Brought in | |
|---|---|
| New versions sent by GitHub, with no password anywhere | the store takes GitHub's own word for the repository, the workflow file and the branch; Pebble's own apps go out that way |
| A step `pebble` in `release.py`, and `pebble-store.yml` | the store gets the file of the GitHub release, which GitHub built, and is read until it gives out that very file |
| Test builds: `pebble_test.py`, `pebble-test.yml` | a pre-release with ids of their own, SHA-256 and where they were built |
| The three listings' words | [`apps/pebble/<app>/store`](../apps/pebble/README.md); to read again when the screens are in |

| Left out | Why |
|---|---|
| `pebble publish` itself | it goes on without the screenshots when the store refuses them, doesn't look at what the store gives out, and brings over twenty packages into the one job that can publish as us |
| Publishing at a push or a tag, as others do | the owner's word comes first; a tag's run is refused by the store anyway |
| A feed of our own for test builds | not tried whether it updates without an account; one person, a link |
| Icons | drawn with the solid-colour ones |

**The words and pictures** (2026-12-26): the website's [Pebble page](https://sukrara.mauri.app/pebble/), its Features group and home page, the README, the privacy policy, four listings.

| Brought in | |
|---|---|
| Every picture from the watches' own software: the website's by [`pictures.py`](../apps/pebble/tools/pictures.py), the store's by [`render.py`](../assets/brand/sukrara/pebble/render.py) | one folder of screens from the emulator, so none shows what a watch doesn't. In the colours our software draws: the first ones imitated a display, and yellow was cream |
| Both faces side by side, at the watch and the moment a person picks | shows all of it in one place without a wall of pictures; the app's screens follow the same watch |
| What the pages say of the store and of Pebble's own app, read from `pebble.json` | they change by themselves with the listings' ids (`store`) and the certificate (`cert`) |

| Left out | Why |
|---|---|
| **A live preview, as Sukrara Aura's** | it may only run the faces' own C. Looked at on 2026-12-26: they call 22 of Pebble's functions for shapes, text and fonts, and a picture equal to the watch's needs Pebble's own drawing code and Gothic fonts behind them, so either a second drawing of ours that drifts, or a port of a part of PebbleOS with a C compiler in the website's build. Pebble's whole software in a browser [exists](https://github.com/ericmigi/pebble-qemu-wasm): about 50 MB to load, and glucose reaches a face only from a phone app. To look at again as [those emulators](https://github.com/huntrontrakkr/pebble-browser-emulator) get smaller |
| The plugin's picture on another maker's face | no real face of others is ours to show |

### On a real watch, first
1. A night with *Standby Mode* on, one with it off: when is Bluetooth gone?
2. The phone locked for an hour: how long from Sukrara's start to the vibration, 20 times?
3. The Pebble app without its network permission: pairing, notifications, our link both ways.
4. *Separate alert notifications* on, during a long low: how many buzzes?
5. What the watch shows after our app closes.
6. Out of reach during an alert, and back.
7. A week's battery with an update a minute, then every 5.

## Discarded

| What | Why |
|---|---|
| Only a plugin | not in Gravel, can't ring, most faces don't age a value |
| Alloy, our JavaScript references on the watch | two watches of seven; they don't fit |
| The Pebble side as a follower of its own | a third implementation, no reliable alert |
| Classic PebbleKit, so also Gadgetbridge | any app on the phone can read what the watch sends |
| Limits or alerts decided on the watch | two judges, and a buzz nobody can explain |
| A set of names of our own for the plugin | three exist already |
| Mute by shaking | accidental mutes, as others found |
