# 62 — iPhone and Apple Watch: reading, ringing and reaching followers in the background, and publishing

*2026-12-24 · investigation report · iOS 27.3 SDK, App Review Guidelines of 16 October 2026, source code and issues of Loop, Trio,
xDrip4iOS, LoopFollow + LF Hub, FLwatch, iPump-mini · nothing here ran on an iPhone of ours*

Marks: **[doc]** Apple says so · **[ran]** someone ran it on a real device and wrote it down · **[rep]** reported, forum or search
excerpt · **[ours]** checked here (SDK, typecheck, arithmetic) · **[?]** assumed. Apple's forum blocks automated reading: its threads
are quoted from search excerpts, so they are [rep] even when Apple staff wrote them.

## The answer

1. **The wearer's iPhone can be trusted while the sensor is in range**, not as much as Android. Every Bluetooth packet wakes the app
   (about 10 s, some 30 s if asked), enough for alerts, database, relays, uploads, widgets. Three holes: a force quit, the time
   between a restart and the first unlock, and our own bugs (a lost reconnect silenced Loop and Trio for hours this autumn).
2. **No data is rung by iOS, not by us**: an alarm scheduled ahead and pushed forward with every reading. It rings with the app dead.
3. **"Like an alarm" = AlarmKit** (iOS 26): through silent mode and Focus, loops until stopped, no entitlement, needs only the
   person's yes. Loop, Trio and LoopFollow use it for glucose. **Critical Alerts** are asked for now as the second way: individual
   developers of glucose apps did get them in 2026.
4. **A follower's iPhone needs Apple's push (APNs); no other way rings a locked iPhone in seconds.** APNs only takes pushes signed
   with our key, so somebody of ours must run something. Recommended: **a stateless gateway** (one small Worker, no database, no accounts) that
   passes on our own signed, encrypted events. An extension on the phone decrypts them and rings an AlarmKit alarm, app closed or not.
   LoopFollow runs this same path (push → extension → AlarmKit) in families since October.
5. **It can be published.** docs/20 thought reading sensors directly was the trouble; since then **FLwatch** (one person, open source,
   *Medical*, reads a Libre 3 by Bluetooth on iPhone and on Apple Watch, critical alerts) and **iPump-mini** (GPL-3, reads a 780G by
   Bluetooth) are on the App Store. A cloud source polled with silent audio is what App Review refuses.
6. **Decide now**: the bundle id, then the Critical Alerts request (days to months); and whether the project runs the gateway, because
   it changes the sentence "no server".

## 1. The wearer's iPhone

### What wakes the app, and what survives

| Situation | What happens | Evidence |
|---|---|---|
| Suspended, sensor sends (Libre 3 each minute, Dexcom each 5) | Woken for each event with `bluetooth-central` | [doc] ["around 10 seconds"](https://developer.apple.com/library/archive/documentation/NetworkingInternetWeb/Conceptual/CoreBluetooth_concepts/CoreBluetoothBackgroundProcessingForIOSApps/PerformingTasksWhileYourAppIsInTheBackground.html); apps that take long "can be throttled back or killed". `beginBackgroundTask` / `performExpiringActivity` give about 30 s |
| iOS ends it for memory, or it crashes | Relaunched by state restoration if a scan, connect or subscription is pending | [doc] [TN3115](https://developer.apple.com/documentation/technotes/tn3115-bluetooth-state-restoration-app-relaunch-rules) (updated 15 Sep 2025) |
| **Force quit** (swiped away) | Not relaunched, until it is opened. Since iOS 26 it is, *only* for accessories set up with AccessorySetupKit | [doc] TN3115 note 5; [rep] one developer says it doesn't work for a wake by advertising |
| Bluetooth off in Settings | Not relaunched. Control Center's button and Airplane Mode: TN3115 says yes, with the same note 5 | [doc] |
| **Restart, before the first unlock** | TN3115: not relaunched. **In practice it is launched**: Loop crashed 17 s after a boot with `wasUnlockedSinceBoot = 0` ([Loop #2539](https://github.com/LoopKit/Loop/issues/2539), iOS 27.0), Trio started and couldn't open its database ([Trio #1672](https://github.com/nightscout/Trio/pull/1672), iOS 26.6.1), LoopFollow logs a recovery ([#710](https://github.com/loopandlearn/LoopFollow/pull/710), iOS 26) | [ran] by three projects, against the document |
| iOS update at night; 72 h without an unlock | A restart, so the row above ([inactivity reboot](https://www.theregister.com/2024/11/19/ios_18_secret_reboot/)) | [rep] |
| Low Power Mode | Turns off Background App Refresh ([Apple](https://support.apple.com/en-us/101604)); Bluetooth wakes aren't on the list. xDrip4iOS still tells users to turn it off when readings stop | [doc] / [rep] |
| A Live Activity is running (iOS 26) | An app with a `CBManager` keeps its foreground Bluetooth privileges in the background ([Core Bluetooth](https://developer.apple.com/documentation/corebluetooth)). A forum thread says the scan limits return with the display off | [doc] / [rep] |

**What fails for users of the DIY apps**, and the rule each gives us:

| Failure | Rule for our driver and app |
|---|---|
| After a memory kill, `connect` was called in `willRestoreState`, before power-on: iOS dropped it and the app never woke again ([G7SensorKit #134](https://github.com/LoopKit/G7SensorKit/pull/134), [#147](https://github.com/LoopKit/G7SensorKit/pull/147)). Behind outages of 4 h ([Loop #2544](https://github.com/LoopKit/Loop/issues/2544)) and 5.5 h ([Trio #1709](https://github.com/nightscout/Trio/issues/1709)) at night, probably | Keep restored peripherals, act on them only at `poweredOn`; always place the connect again |
| Suspended in the 2 s between the link's end and the next connect: 20 of 923 times ([#135](https://github.com/LoopKit/G7SensorKit/pull/135)) | Hold the process from `didConnect` until the next connect is placed |
| 1.7 GB in the background from Core Data and charts: killed for CPU and memory ([Trio #1253](https://github.com/nightscout/Trio/issues/1253)) | The background path loads no UI, no chart, no whole history. A memory budget with a test |
| A backfill cut the alarm 1 s after it began ([Loop #2520](https://github.com/LoopKit/Loop/pull/2520)); a successful loop did too ([Trio #1716](https://github.com/nightscout/Trio/pull/1716)) | Alert state only changes in the engine; `contracts/alerts/scenarios` already covers it |

### One wake, in this order

1. Parse → database → alert engine → ring or clear. 2. Push *No data* and the planned repeats forward. 3. Snapshot for widgets, Live
Activity update (allowed in the background; *starting* one isn't, except by push or an intent, [doc](https://developer.apple.com/documentation/activitykit/activity)).
4. Then, inside a background task: relays (live, alert, chunk), the push gateway, Nightscout / LibreView in batches.

- **Relays**: connect, publish, close in each wake; no socket survives suspension ([TN2277](https://developer.apple.com/library/archive/technotes/tn2277/_index.html)).
  Followers' requests wait for the next reading (1–5 min). With the app open: as on Android.
- **Local servers** (Nightscout-style, for a watch) answer only during a wake; iPump-mini holds a 25–30 s window per reading ([ran]).

### Ringing while nothing runs: plan ahead

Android wakes at a time and decides. **iOS can't run our code at a time**, only show what was scheduled. So the engine needs one more
output: *the rings due if nothing new arrives* (no data and its repeats, a level's next repeat, the end of a mute, a warm-up,
*Sensor ended*, night's edges). Every reading and every action cancels the plan and writes it again.

- Loop does this: "Loop Failure" at 20, 40, 60 and 120 min, rescheduled after every loop ([AlertManager.swift](https://github.com/LoopKit/Loop/blob/dev/Loop/Managers/Alerts/AlertManager.swift)). It rang during the 4 h outage above ([ran]).
- Plan the **whole night** ahead (no data at 20 min, then every hour for 12 h): a dead app must not fall silent after two hours. A pending request
  with the same identifier is replaced; iOS keeps the 64 soonest.
- *Like an alarm* on: an AlarmKit alarm instead. Scheduled alarms are "expected to persist regardless of app or device state changes"
  (Apple's AlarmKit FAQ, [rep]).
- The text is fixed when scheduled: **"No data since 3:10. If your iPhone restarted, unlock it."** covers the first-unlock case with
  no code running.

### Before the first unlock

Android monitors fully there (FEATURES "Before the first unlock"). On iPhone: **promise nothing, build for it, test it.** Keep the
sensor link, alert state and last 3 h in files with no protection class (still encrypted with the device's key, the same level as Android's
device-protected storage), everything else locked, and gate startup on it. If the device test passes, it is parity; if not, the
planned *No data* is the net. Never treat an unreadable store as an empty one (Trio, LoopFollow).

### Compared with Android

| Android guarantees | iPhone |
|---|---|
| Service restarts itself within 15 min (exact alarm) | No health check; pending connect + planned no data |
| Swiping the app away stops nothing | Stops everything. Ring the planned *No data*, say it once in setup, detect it at the next open. AccessorySetupKit if the sensors allow it |

## 2. A source that isn't Bluetooth (LibreLinkUp, Dexcom Share, Nightscout, CareLink)

Nothing in iOS polls every few minutes for an app that isn't woken by something.

| Way | How often | App Review | Judgement |
|---|---|---|---|
| **Bluetooth heartbeat**: hold a link to any nearby device that talks regularly, poll when it wakes us | 1–5 min; stops out of range | **Accepted**: FLwatch ships it for LibreLinkUp since April 2026 with the person's own Libre 3 as the beat ([listing](https://apps.apple.com/us/app/flwatch-glucose-sensor-graph/id6670172928), [code](https://github.com/poml88/FLwatch/blob/moresimple/LibreWrist/BluetoothHeartbeatManager.swift)) | **Use it** when the wearer reads their own cloud. LoopFollow also accepts an expired Dexcom transmitter (5 min, months of battery) or a RileyLink (1 min) |
| A Sukrara that never sleeps (Android, or a Mac kept awake) reads the cloud and shares; the iPhone follows by push | at once | nothing special | **Use it**: the best answer for a family that has one |
| `BGAppRefreshTask` | iOS decides; nightguard says about every 20 min with a lock-screen widget, 5–10 often ([#290](https://github.com/nightscout/nightguard/issues/290)) | fine | Always on, as a bonus |
| Widget timeline reloads | iPump-mini counts 40–70 a day | fine | Bonus: the widget fetches by itself |
| Silent audio | about 1 min until a call, a timer or CarPlay stops it | **Refused**: 2.5.4, the audio key is "for use by apps that provide audible content to the user while in the background" ([rep](https://developer.apple.com/forums/thread/95216), [a refusal for exactly this](https://github.com/mattonik/mouselook/pull/23)) | **No.** LoopFollow calls it "battery drain and limited reliability" ([docs](https://loopfollowdocs.org/setup/lf-features/)) and built a server to leave it; xDrip4iOS offers three strengths and still says readings may stop |

So the Source page must say it: with a cloud source and no heartbeat, *"iPhone updates this when it can, about every 20 minutes or
more. Alerts can come late."* Planned *No data* still rings, but with only 20-min refreshes it would ring falsely: its minutes have to
follow what the source really achieves. That is an alert rule change and needs a scenario and the owner's OK.

## 3. A follower's iPhone

### The ways that exist

| Design | Rings a locked phone in seconds | Privacy | Cost and upkeep | When it is down | "No account, no server" |
|---|---|---|---|---|---|
| **A. Our stateless gateway → APNs** (recommended) | Yes, app closed too. [ran] by LF Hub on iOS 26.2 | Gateway: sender's IP, a sealed-then-opened push token, time, size, ring or reading. Never glucose, names or keys. Apple: the token and the same | Free to about 330 wearers, then $5 a month (below). One key, one deploy | iPhone followers only: planned *No data* rings; the wearer's app sees the errors. Relays and Bluetooth go on | No account. *One small relay of ours* |
| **B. A gateway that listens on the relays** ([Damus notepush](https://github.com/damus-io/notepush), [Marmot's Transponder](https://github.com/marmot-protocol/transponder), draft [NIP-9a](https://github.com/nostr-protocol/nips/pull/2194)) | Yes, plus a relay hop; content-free, so the phone must fetch from a relay at that moment | Hides the sender's IP | A machine always on with sockets and state. notepush calls itself experimental, no NIP is merged | As A, plus when the relays fail | As A |
| **C. CloudKit subscription as the wake** | In theory; a public database that pushes in development and not in TestFlight, no answer ([rep](https://developer.apple.com/forums/thread/820562)) | Apple sees the records; 5.1.3 forbids health data in iCloud, so content-free only | Free; an Android wearer needs a key shipped inside the app | Nobody can look inside | Yes, but iCloud sign-in |
| **D. Web Push straight to Apple** from the wearer's phone, to a Home Screen web app of sukrara.mauri.app | Notification yes ([WebKit](https://webkit.org/blog/13878/web-push-for-web-apps-on-ios-and-ipados/): no developer membership needed), no Time Sensitive, no alarm, a Focus holds it back | End-to-end by the standard | Zero, no key of ours | Independent of A | **Yes, fully** |
| **E. Pushover / ntfy** | [Pushover](https://pushover.net/api): its own app, repeats until acknowledged, optional end-to-end encryption. ntfy on a private server still goes through ntfy.sh for iOS ([docs](https://docs.ntfy.sh/config/)) | A company's account | $4.99 once per follower; 10,000 messages a month | Their problem | No: an account |
| **F. A hub per family** ([LF Hub](https://github.com/loopandlearn/lfhub)) | Yes | The hub holds the glucose and the cloud password | A server, a database and an Apple key per family | Its docs: with the phone locked, nobody notices | No |
| **G. The push key inside our app** | Yes | — | — | One extracted key pushes to every user | Never |
| **H. Bluetooth only** | In the same house | Best | Zero | Out of range | Yes |

**A, with H beside it.** B asks for a machine that must not sleep and adds a relay to the most urgent path. D is the only true
"no server" and can't wake anybody through a Focus: keep it as a spare idea, not as the promise. Local Push Connectivity is for
networks without internet and needs a grant ([doc](https://developer.apple.com/documentation/networkextension/local-push-connectivity)).

**Proof that the hard part works**: LF Hub's extension rings an AlarmKit alarm for a push with the app "in the foreground, in the
background and terminated", daily in four families since 24 October ([LoopFollow #796](https://github.com/loopandlearn/LoopFollow/pull/796),
[its extension](https://github.com/loopandlearn/LoopFollow/blob/main/LoopFollowNotificationService/NotificationService.swift), AGPL: read, don't copy).
On the App Store, [Lowake](https://apps.apple.com/us/app/lowake/id6771808256) lets a caregiver set off a system alarm on the sleeping person's iPhone,
app closed, for lows of type 1 diabetes. The AlarmKit, notification and widget calls we need compile for an app extension **[ours]**
(`~/sukrara-backups/ios-foundation/background/proto/NSE.swift`).

### Protocol sketch: push as a third transport

Relays and Bluetooth already carry the same signed events into one `onEvent(json, via)`. Push is `via = "push"`: the same events, the
same acceptance rules (roster, epoch, signature, 10 min for alerts). A new part of PROTOCOL-v2; older wearers ignore the unknown `type`.

**1. Register** (follower → wearer, end-to-end, no contact with the gateway). Rumor kind 30500 in a gift wrap to `I`:
```json
{"v":5,"type":"push","gw":["https://push.sukrara.mauri.app/v1"],"p":"<32 random bytes>",
 "app":"<sealed token>","la":"<sealed token>|null","every":5,"x":<expiry, now+30 d>}
```
`sealed token` = HPKE (X25519, HKDF-SHA256, AES-256-GCM) to the gateway's public key, built into the app, of
`{"a":"apns","t":"<device token>","e":"prod|sandbox","k":"app|liveactivity|widget","h":"<sha256(secret)>","x":<expiry>}`; the `secret`
travels beside it in the same wrap. Sent after *Allow*, when a token changes and weekly. `{"type":"push","gw":[]}` = stop. The wearer
keeps it in the follower's row and in the owner backup, so a new phone keeps pushing. (The idea of a token sealed to the server is Marmot's
[adopted push spec](https://github.com/marmot-protocol/marmot/blob/master/features/push-notifications.md).)

**2. Send** (wearer's Android or iPhone, in the same step that publishes to relays). One HTTPS POST for all followers:
```json
{"m":[{"t":"<sealed token>","s":"<secret>","c":"ring|read|live","ttl":600,"d":"<sealed payload>"}, …]}
→ {"r":[200, 410, 429]}
```
`d` = ChaCha20-Poly1305 under that follower's `p`, of `[<live event 21078>, <active alert event 21079, if any>]`. Computed from the wire format: 611 + 695 B,
1.9 KB sealed, 2.2 KB with Apple's part; the limit is 4 KB **[ours]**. **Every push carries the reading *and* the alert that is up**: APNs keeps only
one undelivered notification per app ([doc](https://developer.apple.com/documentation/usernotifications/sending-notification-requests-to-apns)),
so a later reading must never swallow a *Very low*.

| `c` | When | APNs |
|---|---|---|
| `ring` | every `fire` of the engine, escalation included; again after 20 s and 60 s without a receipt | `alert`, priority 10, Time Sensitive (Critical once granted), expires in 10 min |
| `read` | every 5 min (`every`), at once on a new range, a `clear`, `answered` | `alert`, **passive** (no screen, no sound), one collapse id: always one notification with now's glucose |
| `live` | each reading, at most once a minute | `liveactivity`, priority 5 (10 on a new range), `stale-date` |

**3. The gateway**: opens the token, checks `sha256(s) = h` and the expiry, adds a fixed text, signs with our `.p8`, posts to APNs, returns
its verdict. `410` → the wearer drops the token and waits for a new one. **It keeps no glucose, name, key or list of people.** It does keep, for minutes: counters per token
hash and IP (Workers don't share memory, so limits need a stored counter) and Apple's provider token (Apple answers 429 when it is renewed more than once in 20 min).
The privacy page says both. Fixed text (Apple and the gateway see it): *"Glucose alert · Open Sukrara"* with a real sound, so that **a push rings
even when the extension fails**. It can: an iOS bug keeps extensions from starting after an app update until a restart
([rep](https://developer.apple.com/forums/thread/733844)), and before the first unlock the key can't be read.

**4. On the phone** (`mutable-content`; about 30 s, [doc](https://developer.apple.com/documentation/usernotifications/modifying-content-in-newly-delivered-notifications)):
(AlarmKit permission is asked in the app; inside the extension it reads as undetermined, so just schedule: LoopFollow [ran].)
decrypt → `onEvent` → the alert rules (*Wearer* mirrors the event, *Default* / *Custom* run the engine on the reading) → AlarmKit or a normal ring → real text →
**push the planned *No data* forward** → snapshot, widgets. For a `ring`, a receipt (gift wrap to `I`) through the relays. If the payload is under an unknown epoch, ask for
the key and read the relays.

**5. The follower knows** without anybody's help: no push for *No data*'s minutes → their own iPhone rings, whatever failed (gateway,
APNs, relays, internet, the wearer's phone). LF Hub lacks this and says so. **The wearer knows** by `r` and receipts: *"Mum's iPhone: not reached since 3:10"*.

**Limits against abuse**: a token works only with its secret, which only the wearer has; per token 10 rings a minute and 2,500 pushes a day; per
IP 120 requests a minute; 20 messages per request; bodies up to 60 KB; a switch that stops one token hash.

**Cost**: APNs is free. **Take the $5 plan from the first follower**: the free one stops for *everybody* at 100,000 requests a day, junk included, until midnight UTC. Rings get their own budget,
and something outside Cloudflare checks the gateway and tells the owner. Cloudflare's [free plan](https://developers.cloudflare.com/workers/platform/pricing/) gives 100,000 requests a day, the $5 plan 10 million a month. One wearer
at one batch per 5 min plus rings is about 300 a day whatever the number of followers: **about 330 wearers free, 1,100 for $5**; with a Live Activity every
minute (1,440 a day), 69 and 230. Others push to APNs from a Worker ([rep](https://github.com/lorislabapp/lumen-push)); it is said to fail in local runs, so test it deployed. `gw` is a list, so a second host with the same key can stand by.

**Upkeep**: the `.p8` (it can push to every app of the team: only in the Worker's secrets and the owner's password manager), an uptime
check, an alert when APNs answers 403.

**Self-hosting**: APNs takes pushes for the App Store's Sukrara only from the owner's team, so *nobody else can host the gateway for the store app*. Whoever builds
Sukrara themselves runs the same Worker with their own key and address (a build setting). ntfy and Matrix have the same limit. Say it plainly.

**What Android followers gain**: the envelope takes other platforms (`"a":"fcm"`, `"webpush"`). A second path when a phone maker kills the
service, and later no open socket. FCM needs Google; UnifiedPush endpoints need no gateway of ours. Not in the first round: Android works today.

**Live Activity**: `content-state` can be one encrypted string that the widget extension opens when it draws. One project does it and hit a
trap on real devices: iOS refused the extension's keychain read, so its key goes into a protected App Group file ([supaterm #984](https://github.com/supabitapp/supaterm/pull/984)).
Seal the card's state for it, not Nostr events: a Live Activity can't reach the network and should verify nothing. Broadcast channels don't fit (one audience, no per-follower key).
**Widget pushes** (iOS 26) are budgeted and carry no content; reload from the extension instead.

### Bluetooth between phones

*Built on 26 December 2026 (`NearbyCentral` with `NearbyManner.iPhone`, `NearbyPeripheral`, `SwiftNearby.kt`), tried with a made-up
radio only.* Two managers beside the sensor's, each with its own queue and restore identifier (`app.mauri.sukrara.sensor`, `.nearby`,
`.sharing`), so none waits for another; neither of the two new ones asks for Bluetooth by itself.

**Certain** (Apple's documentation)

| | |
|---|---|
| A link that is there | Stays in the background, on both sides (`bluetooth-central`, `bluetooth-peripheral`). Each word wakes the app; the wearer's is awake for its sensor's reading anyway |
| iPhone follows, in the background | Finds a phone that advertises the service openly (Android; an iPhone with Sukrara in front), later than in front. iOS tells of each phone once a scan. The scan has to be placed at once after a link ends: asleep nobody would place it later |
| iPhone shares, Sukrara in front | Found by all |
| iPhone shares, in the background | The service moves to the "overflow" area: [found only by an iOS device that scans for it](https://developer.apple.com/documentation/corebluetooth/cbperipheralmanager/startadvertising(_:)) |
| After iOS ended the app | Started again for a pending connect, a scan by service, a subscription, or while advertising ([TN3115](https://developer.apple.com/documentation/technotes/tn3115-bluetooth-state-restoration-app-relaunch-rules)); not after a force quit, nor before the first unlock |
| Ending a link from the sharing side | No call for it (PROTOCOL-v2 *Bluetooth link*) |

**Only two real devices show it**

| Question | What is known |
|---|---|
| iPhone finds iPhone, both locked | [ran, 2020] [the receiving iPhone needs its screen on](https://davidgyoungtech.com/2020/05/07/hacking-the-overflow-area) to see the overflow area. Row 12 below |
| Android, Mac, PC with an iPhone in the background | By the service: no. Does the Live Activity privilege of iOS 26 ("the same privileges … as in the foreground") cover advertising? Apple names only scanning. Row 9 |
| Can Android and Windows look into the overflow area? | [rep] It is Apple's manufacturer data (`0x004C`, type 1), a 128-bit mask with one bit per service, so a filter on ours is possible; not documented, and a bit is shared by many services. Not built |
| A phone's address changes about every 15 minutes | A connect that waits for the old one may never end: while it waits the scan goes on, and a phone found then takes its place |
| Does the second role cost the sensor's link anything? | Not expected: other queue, few bytes. Row 13 |

**What the person is told** (Settings › Sharing › *Over Bluetooth*): with Sukrara open all devices find this iPhone; in the background only
another iPhone, maybe only while its screen is on; a connected device stays connected; what doesn't arrive this way arrives over the internet. Pairing
nearby needs its page open, so it always runs in front, where everybody finds it.

**Not chosen**: swapped roles (the follower advertises, the iPhone connects) would also reach Android and computers in the background; it changes
the link of every app, so only if row 9 says no and somebody misses it.

## 4. Alerts that get through

| | AlarmKit | Critical Alert | Time Sensitive |
|---|---|---|---|
| Permission | The person's yes; `NSAlarmKitUsageDescription` in app **and** extension | Apple's grant per app id, then the person's yes | Self-serve capability |
| Silent switch / Focus | through both [doc] | through both [doc] | Focus only |
| Sound | loops until stopped ([ran](https://github.com/LoopKit/Loop/pull/2689)); a file of ours by name works from the bundle or `Library/Sounds` ([ran](https://github.com/LoopKit/Loop/pull/2520)) | one play, under 30 s, **our volume 0–1** | one play, under 30 s; longer files become the default sound [doc] |
| Volume | the system's; one developer finds it quiet on a locked phone [rep] | ours | ringer |
| Look | full screen when locked: **title only**, Stop, one button. No value, no arrow, no graph (Trio tried a body: [cut off](https://github.com/nightscout/Trio/pull/1882)) | a notification: value, arrow, picture, 4 buttons | the same |
| With an Apple Watch worn | phone rings **and** the watch taps until stopped ([ran](https://github.com/LoopKit/Loop/pull/2689)) | reports of the phone going almost quiet and the watch only tapping ([rep](https://developer.apple.com/forums/thread/710825)) | on the watch *or* the iPhone, [never both](https://support.apple.com/en-us/108369) |
| Limits | undisclosed maximum (`maximumLimitReached`); must be set about 2 s ahead, a date in the past never rings; any side button stops it; an app hidden or locked with Face ID **fails silently** (Apple's FAQ [rep]); no AlarmKit on watchOS **[ours]** | no snooze or loop | |
| Known bug | alarms minutes late or silent until the screen is touched, iOS 26.0 to 27.0 RC (FB22887867, FB24483266, [rep](https://developer.apple.com/forums/tags/activitykit)) | — | — |

**May a health app use AlarmKit for this?** Apple's session says alarms "are not a replacement for … critical alerts or time-sensitive
notifications" ([WWDC25 230](https://developer.apple.com/videos/play/wwdc2025/230/)); an answer at WWDC26 sent an accident-alarm developer to AlarmKit
([rep](https://developer.apple.com/forums/thread/833511)); the guidelines don't mention it. Lowake and NotiAlarm (which lists "Nightscout CGM glucose alarms") passed review with it. Risk: low.

**Critical Alerts, who gets them.** FLwatch, sold under a person's name, has the entitlement in app and watch app and offers "optional critical delivery" on the App Store
([README](https://github.com/poml88/FLwatch)). Two Trio builders got it for their own builds in July 2026 ([Trio #998](https://github.com/nightscout/Trio/issues/998)). nightguard, Sugar Alarm and
SangraMate offer them. xDrip4iOS, Trio and Loop don't ask because each person builds their own app id. Refused, second-hand: Pushover, medication reminders. Time: 3 days to months, often without an email
(look at the App ID's *Additional Capabilities*); no answer in 3–4 weeks → send it again. [Form](https://developer.apple.com/contact/request/notifications-critical-alerts-entitlement/); text to adapt:

> Sukrara (free, open source) shows the glucose of a person with diabetes from their own sensor, and of the people they care for. We ask for critical alerts for *very low glucose*,
> *extremely high glucose* and *no data from the sensor*, off for every other kind. A severe low can cause seizures or loss of consciousness, often asleep with the phone silent. At most one per 5 minutes while the
> condition lasts; the person turns each on or off and sets its limits. For the iPhone app and its Apple Watch app.

**Recommended per alert** (`alarm` stays each device's own setting, same meaning as on Android):

- `alarm` on → AlarmKit. If it isn't allowed or `schedule` fails → Critical Alert if granted → Time Sensitive. The notification is always posted too, silent when the alarm rings, with the value and buttons.
- `alarm` off → Time Sensitive for lows and no data, plain (`active`) for the rest. **Neither sounds on a phone in silent mode**, and *No data* has `alarm` off by default (SPEC §3): the net under
  every failure of section 3 would be mute at night. So setup asks *Ring like an alarm when readings stop*, with *yes* chosen; the gateway's fixed text has the same limit, and says so in the checklist.
- One AlarmKit alarm at a time, the most severe: two in the same minute are "non-deterministic" (FAQ [rep]), and on 26.6.2 a later one cuts the earlier one's sound [rep].
- *Alert reliability* checklist, as on Android: notifications, Time Sensitive, AlarmKit, Critical, Bluetooth, app not hidden or locked, Background App Refresh, and a test alarm in 10 s with the phone locked.

### While an app records

For the microphone in *Add Treatment* (#200, December 2026). Read, and tried only without sound; **a real iPhone has the last word** (docs/QA.md Q41).

- System sounds and haptics don't play "while the session is actively using audio input" unless the app allows it (`setAllowHapticsAndSystemSoundsDuringRecording`, off by default: `AVAudioSession.h`).
  Whether that goes for a *notification's* sound no page of Apple's says. Two people report notifications without a sound while the microphone was on ([screen recording, iOS 13](https://discussions.apple.com/thread/251009476),
  [filming](https://discussions.apple.com/thread/251614184)) [rep]. So: allowed, and not relied on.
- "A phone call arrives, a Clock or Calendar alarm sounds": that interrupts an app's audio session ([Apple](https://developer.apple.com/library/archive/documentation/Audio/Conceptual/AudioSessionProgrammingGuide/HandlingAudioInterruptions/HandlingAudioInterruptions.html)) [doc].
  For AlarmKit nobody says it.
- So the microphone is closed before anything sounds. With the app in front iOS asks `willPresent` first and plays after the answer: the answer waits for the microphone, half a second at most (`OpenMicrophone`), and is given on the main thread, for UIKit
  ends an app that answers from another one (seen for `didReceive`).
  AlarmKit asks nobody, but its alarms are known ahead (`AlarmManager.alarmUpdates`; one for now is set 2 s ahead): closed 3 s before, or at once.
- `AVCaptureSession` sets the app's audio session by itself and leaves it on when it ends: ours is set by hand, let go after the last word, and other apps' music goes on.

### SPEC → iPhone

| contracts/alerts/SPEC.md | iPhone |
|---|---|
| Sound per kind, packs, shuffle | Same `.caf` files as the Mac, in `Library/Sounds` of the App Group; the variant is picked when it is scheduled |
| Alarm volume | Volume settable only with Critical Alerts |
| Vibration per kind | **Not possible** in notifications or alarms. With the app open: Core Haptics |
| Episodes, repeats, waits, rate alerts, mutes, *Remind less*, night | The engine, unchanged. Repeats come with a reading, or from the plan |
| The value stays now's, without sound | Same identifier posted again, `.passive`. Whether that cuts a sound within the 10 s: test |
| Cleared → gone | App or extension removes it and stops the alarm. For a follower, the next `read` push does it |
| Swipe = seen; buttons | `customDismissAction`; up to 4 buttons that run in the background. **Stop on an alarm is one gesture**: it means *seen*, like a swipe. A side button may stop it without telling us (one test logged 4 stops of about 25, [ran](https://github.com/LukGer/shift-calendar/issues/9)): then it counts as **not answered**, so a very low still escalates to the followers |
| Escalation after 5 min | On the next reading (1–5 min): up to 5 min later than on Android with a Dexcom |
| One notification: the glucose notification *is* the alert | Follower: yes (the `read` notification). Wearer: the Live Activity is the glucose, the alert a notification beside it |
| On the wrist only when the phone is locked | iOS does exactly this by itself |
| Ring that must sound even if the app dies between | Scheduled 2 s ahead in the system: once scheduled it rings |

## 5. Publishing

### Precedents (App Store API and pages, 2026-12-24)

| App | How it reads | Where | Why / what happened |
|---|---|---|---|
| [FLwatch](https://apps.apple.com/us/app/flwatch-glucose-sensor-graph/id6670172928) (MIT, a person) | **Libre 3 by Bluetooth, iPhone and Watch**; LibreLinkUp; Dexcom Share | App Store, Medical, since Sep 2024; Bluetooth since 26 Aug 2026 | "Not for treatment decisions"; critical alerts; insulin log |
| [iPump-mini](https://apps.apple.com/us/app/ipump-mini/id6823150975) (**GPL-3**, a person) | **MiniMed 780G by Bluetooth**, read-only | App Store, Medical, since 18 Oct 2026 | Asked under 2.5.4 (16 Oct): "no BLE functionality found", the reviewer had no pump. Answered with a recording on a real iPhone; out two days later. [Its texts](https://github.com/sgitaize/iPump-mini/blob/main/docs/internal/store-application.md) |
| [Zukka](https://apps.apple.com/us/app/zukka/id6743448282) (xDrip4iOS renamed, a person) | Dexcom, Libre 2 by Bluetooth | App Store, *Lifestyle*, since Mar 2025 | Listing with a "Regulatory Use Notice": only where the sensors are approved |
| nightguard, Gluroo, Sugar Sense, Luka, Glide, GlucoLive | Nightscout, clouds, own servers | App Store | nightguard since 2016 |
| Shuggah | Dexcom, Libre 2 by Bluetooth | gone from the US store | no public reason (docs/20) |
| xDrip4iOS, Loop, Trio, LoopFollow | Bluetooth / clouds | self-built | Loop and Trio dose insulin; xDrip4iOS and LoopFollow declare background audio. Those are my readings: I found no published refusal of any |
| DiaBLE, Glucose Direct | Bluetooth | TestFlight, full or pruned | the 10,000 limit |

### Guidelines that matter ([16 Oct 2026](https://developer.apple.com/app-store/review/guidelines/)), beyond docs/20

| | For the iPhone app |
|---|---|
| 1.4.1 | "Using only the sensors on the device" isn't us: the sensor is the person's. No accuracy claims; remind of the doctor in the app. Reviewers may ask for clearance or for fewer countries ([rep](https://developer.apple.com/forums/thread/708478)) |
| 1.4.2 | No dose calculator, ever. *Take insulin* / *Eat carbs* stay out of listing and pictures; ready to drop on iPhone if asked |
| 2.1 | The reviewer has no sensor: a **recording on a real iPhone** (pairing, reading, locked, alert) from the first submission, plus an invite to a test wearer. No demo mode: our rule against made-up values stands |
| 2.5.4 | Declare only modes we use and explain each in the notes. No `audio` |
| 4.5.4 | Push "must not be required" (Sukrara reads the relays when open) nor carry "sensitive personal" information: ours is encrypted, as Apple's [payload guide](https://developer.apple.com/documentation/usernotifications/generating-a-remote-notification) asks |
| 5.1.3 | Nothing of the health data in iCloud; HealthKit only with real readings |
| 5.2.2 | Cloud clients of LibreLinkUp and Dexcom Share do pass |
| Privacy label | "Collect" means [keeping data longer than needed to serve the request](https://developer.apple.com/app-store/app-privacy-details/): a gateway that stores nothing should keep *Data Not Collected*. It stops being true the day it logs tokens |

**Regulated medical device status**: [since 26 March 2026](https://developer.apple.com/news/?id=nyqbfz1y) a new app in *Medical* or *Health & Fitness* (or with frequent medical information) must
declare it for the EEA, UK and US; *No* is a valid answer. **The Mac app needs it too, by early 2027, or it can't be updated.** It is the owner's statement, consistent with docs/20's "not a medical device". What iOS changes about the EU rules (MDR rule 3.3, docs/20): nothing, but
now the iPhone reads the sensor itself, which the Mac never did, so the risk is Android's, not the Mac's.

### GPL-3

- The conflict is real: the App Store's usage rules are "further restrictions" ([FSF, 2010](https://www.fsf.org/blogs/licensing/more-about-the-app-store-gpl-enforcement)), and one VLC author had VLC removed in 2011 [rep]. Only a **copyright holder** can complain.
- **The owner's own code: no problem** (2,684 commits are theirs, the rest bots'). A copyright holder isn't bound by their own licence.
- **Others' GPL code: not in the iPhone app.** Not Juggluco's core, and not a Swift or shared-Kotlin port of our drivers that name Juggluco or xDrip+ as source (`Dexcom.kt`, Aidex X, SmartGuide): a port is a derived work. Zukka and iPump-mini ship others' GPL code and I found no complaint; that is luck, not a right.
  Take the MIT sources: [RoundWhiteDiscKit](https://github.com/poml88/RoundWhiteDiscKit), [LibreLoop](https://github.com/LoopKit/LibreLoop), [G7SensorKit](https://github.com/LoopKit/G7SensorKit), DiaBLE; NostrSDK is MIT. LoopFollow and LF Hub are AGPL.
- **Do now, while there is one holder**: an additional permission for app stores (GPL §7) in LICENSE, as [Nextcloud](https://github.com/nextcloud/ios/blob/master/COPYING.iOS) does, and contributions accepted only under it.

### Other ways out

| Way | For us |
|---|---|
| **TestFlight** | [10,000 testers, 90 days per build, first build reviewed](https://developer.apple.com/help/app-store-connect/test-a-beta-version/testflight-overview/). First step, not the destination: a build that expires stops reading |
| **App Store** | The destination. France waits for ANSSI, as on the Mac |
| **AltStore PAL** (EU) | Open to an individual: notarization, a lighter review; no fee for a free app since [1 October 2026](https://developer.apple.com/support/apps-in-the-eu/). The fallback if App Review or Abbott says no |
| **Web distribution** (EU) | No: an *organisation* with a credit rating, investors, $1M credit or a million installs ([Apple](https://developer.apple.com/support/web-distribution-eu)) |

## 6. Privacy and storage

| What | Where | Class |
|---|---|---|
| `sukrara.db` | the app's container, never the App Group: an app suspended with an SQLite lock there is killed (`0xDEAD10CC`, [GRDB](https://github.com/groue/GRDB.swift/blob/master/GRDB/Documentation.docc/DatabaseSharing.md)) | *Until first unlock* (iOS's default). No SQLCipher: docs/31's reasons hold, the key would be needed while locked |
| Snapshot for widgets, Live Activity, watch; sounds; the extension's inbox | App Group, small files written atomically; the extension appends, the app imports at its next run | *Until first unlock* |
| Sensor link, alert state and plan, last 3 h | app container | *None* (section 1), as little as Android keeps there |
| Sharing identity `I`, device key, read keys, follower key, push key | keychain, group shared by app and notification extension | `AfterFirstUnlockThisDeviceOnly`: used while locked; never in a backup. A copy of `I` alone goes to iCloud Keychain, once the person said yes to it |
| Live Activity key (derived) | App Group file (section 3) | *Until first unlock* |

- **iCloud backup**: exclude database and snapshots (`isExcludedFromBackup`): guideline 5.1.3 and Android's `allowBackup="false"`. A new iPhone gets its history from export, clouds or Import history.
- **A keychain error isn't a missing key**: before the first unlock a read fails. Never make a new key because of it.
- The extension and the app can run at once: one owner of the alert state, with file coordination.
- The lock screen shows the glucose by design; the existing setting for it applies to notification, Live Activity and widgets.

## 7. Ask for at the start

| What | Lead time | For |
|---|---|---|
| **Bundle ids** (app, watch app, widget, notification extension) | decide first; grants belong to an id | everything |
| **Critical Alerts**, iPhone and Watch app | **days to months** | section 4 |
| **Notification filtering** (`usernotifications.filtering`), extension | Apple's review, unknown | hide a `clear` or a stale push; optional |
| **APNs key** (`.p8`, one app's topics if the portal offers it) | minutes, the owner | gateway |
| **ANSSI** for iOS, export answers | weeks, already running | France. Does the filed declaration cover a new app and HPKE? |
| Regulated medical device status, DSA status, age rating | minutes, the owner, before review | listing |
| Push Notifications, Time Sensitive, App Groups, Keychain Sharing, Associated Domains, NFC tag reading, HealthKit | self-serve | |
| `UIBackgroundModes`: `bluetooth-central`, `bluetooth-peripheral`, `remote-notification`, `fetch`, `processing` — **no `audio`** | self-serve, explained in the review notes | |

## Decisions for the owner

| | Question | Options | Recommended |
|---|---|---|---|
| **B1** | Does the project run a push gateway for iPhone followers? | a) our stateless gateway · b) Web Push only, no server, held back by a Focus · c) iPhone followers only see glucose with the app open or over Bluetooth | **a**: the only one that wakes a parent at night. README, website and privacy page change from "no server" to "no account, and nothing of yours on a server; alerts to iPhones pass encrypted through a small relay of ours" |
| **B2** | Where does it run? | a) Cloudflare Worker · b) a rented machine | **a**: nothing to patch, free at our size; a second host later with the same key |
| **B3** | Cloud sources on iPhone without a heartbeat | a) allowed, saying alerts can be late · b) silent audio in a non-store build · c) not offered | **a**: honest and publishable. b splits the app in two |
| **B4** | First public home | a) TestFlight, then App Store · b) AltStore PAL first · c) TestFlight only | **a**: two apps like ours passed this autumn |
| **B5** | App-store permission in the GPL now? | yes / no | **Yes**: free while the owner is the only holder, hard after the first contribution |
| **B6** | Ask for Critical Alerts now? | a) now · b) after seeing AlarmKit on a device | **a**: waiting costs nothing, needing it later costs months |
| **B7** | Minimum iOS | a) 26.1 (AlarmKit, system Stop button) · b) 18, with Critical Alerts only | **a**: no second way to ring to keep alive |

### What SPEC gained on 24 December, for the iPhone (#372, #368, #359)

| Rule | iPhone |
|---|---|
| A ring the phone couldn't sound is tried again every minute, 15 min at most | AlarmKit loops by itself; if `schedule` fails, the next way at once. iOS doesn't say whether a notification sounded: none to retry |
| Opening the app answers an alert only when a person does it | `scenePhase` alone isn't an answer: a tap on the notification, or the first touch in the app |
| An alarm has its own page over the lock screen | The system's alarm screen: a title and one button, no value |
| A dose keeps its age when the clock changes | The same rule in the shared code; iOS has a monotonic clock that counts sleep |

## Untested, and how to test it

Needs an iPhone on iOS 26.1 or later (27 better), the paid account, a sensor. Watch cases with the owner's watches. The simulator runs neither
extensions for `simctl push` nor alarms on a lock screen ([rep](https://github.com/brenobrum/PushAlarm)).

| # | Question | Test |
|---|---|---|
| 1 | **Is the app launched, and can it read a sensor, before the first unlock?** | Throwaway app with a pending connect and class-*None* logs; restart, 30 min without unlocking |
| 2 | Do a planned notification and an AlarmKit alarm ring before the first unlock? (one report of yes for AlarmKit, iOS 27.0.1, [blog](https://www.wakeupbroo.com/blog/will-alarm-go-off-if-iphone-updates-overnight)) | Both at +5 min, restart, don't unlock |
| 3 | Push → extension → AlarmKit: delay, locked, force-quit, Sleep Focus, Low Power, after an app update, 8 h untouched | 200 rings over three nights, timestamps from sender, extension and alarm. One developer's extension was refused on iOS 27.2.1 ([rep](https://developer.apple.com/forums/topics/app-and-system-services/app-and-system-services-notifications)) |
| 4 | Is AlarmKit ever late or quiet? Loud enough beside a bed? With AirPods, with a call? | Same log; a sound meter. If late: ring a Critical Alert as well for very low |
| 5 | Does a passive push every 5 min for days get throttled? Priority 5 or 10? | One week, count what the extension received |
| 6 | Seven nights with a real sensor: gaps against Android, battery, memory kills, 30 app updates at once (stopped Trio, #1709), Bluetooth off and on | Log every wake, its length, and the next connect placed |
| 7 | Phone and watch: who sounds, for each of the three ways; Stop on the wrist; watch in silent mode | A table of 12 cases |
| 8 | Which gestures report a Stop (`stopIntent`)? Volume and side button, screen, watch | One alarm at a time, 10 of each |
| 9 | iPhone wearer found by Android and the Mac in the background, with a Live Activity, screen off | Two devices, one hour |
| 12 | An iPhone follower finds an iPhone wearer again: both locked; one screen on; with a Live Activity | Walk away for 20 min and come back, 5 times each; time until *Over Bluetooth* |
| 13 | A Libre 3's readings with *Share over Bluetooth* on and two followers connected, against off | A night each; gaps and reconnects in the sensor's log |
| 10 | Encrypted Live Activity: does the extension read its key while locked for hours? | APNs updates overnight |
| 11 | Does Cloudflare reach APNs, and how fast? | Deployed probe: `POST /3/device/00` must answer 403 |

## For others

- **shared-code**: the engine needs *the plan* (section 1); engine, crypto and event acceptance must run inside a notification extension, whose memory limit developers put at [about 24 MB](https://github.com/NaKoCorp/Barking/issues/12): measure a Kotlin runtime there before choosing it.
- **sensors**: FLwatch + RoundWhiteDiscKit (MIT) read a Libre 3 on iPhone and Watch *in the App Store*; the reconnect rules of section 1; AccessorySetupKit is what makes a force quit survivable.
- **surfaces**: ActivityKit exists on macOS 27.3 in this SDK; a Live Activity ends after 8 h; an AlarmKit countdown needs a widget extension.
- **parity**: `via = "push"` and `type = "push"` are a protocol change for every app; docs/20's sentence "the trouble is reading sensors directly" is out of date.
- **sources / Mac**: iPump-mini reads a 780G by Bluetooth (GPL-3). The Mac app must declare its medical device status before early 2027.
