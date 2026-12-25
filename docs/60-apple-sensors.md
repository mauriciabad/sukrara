# 60 — Sensors on the iPhone and the Apple Watch

*2026-12-24 · research report, no app code · Xcode 27.3 SDKs (iOS and watchOS 27.3) · no sensor, phone or watch was
touched*

Marks: **proven** (run here, or logged on hardware by a named project) · **documented** · **reported** (one person's
words) · **assumed**.

## The answer

1. **An iPhone can read the Libre 3 / 3 Plus itself, start to end.** Three open iOS apps do it in daily use, one of them
   on the App Store. The other families Android reads can be read too, each with open Swift code to learn from.
2. **None of Juggluco's C is needed.** For the Libre 3 its 23,800 lines give byte for byte what P-256 + SHA-256 + AES-CCM
   give (proven here on the challenge answer, not yet with a real sensor): about 150 lines of Swift.
3. **The Apple Watch can read the Libre 3 without the phone, and moving the connection both ways works today**: xDrip4iOS
   7.4.0 (2026-12-22) and FLwatch (App Store) ship it. The watch needs a copy of 4 + 16 secret bytes, no NFC scan.
4. **Reliable only inside a workout.** A workout keeps the app running; outside one, readings come every 2–3 min at best
   and can stop. Dexcom's watch app has private Apple entitlements that nobody else is known to have.
5. **Swimming: nothing arrives under water** (2.4 GHz dies within about 15–18 cm of pool water). The person gets a value
   after about 1–2 min of rest with the arm out, and the missed minutes filled in from the sensor.
6. **The main swimming risk is not the water but watchOS**: after 5 lost connections in about 6 h it seems to reconnect
   only at very close range until Bluetooth is turned off and on (observed by FLwatch, not documented). Test this first.
7. **One decision comes before all this**: reading a Libre 3 needs Abbott's app certificate and private key. Android
   does this already, and docs/23's rule 2 refuses the Dexcom G7 for the same thing (decision 1).

## 1. The iPhone reads the sensor

| Sensor | Can the iPhone? | How | Open iOS code (state on 2026-12-24) | For Sukrara |
|---|---|---|---|---|
| **Libre 3 / 3 Plus** | **Yes, proven** | CoreNFC ISO 15693 commands `A1` / `A0` / `A8`, then Core Bluetooth | [RoundWhiteDiscKit](https://github.com/airedev326/RoundWhiteDiscKit) (MIT), used by [LibreLoop](https://github.com/LoopKit/LibreLoop) (MIT), [FLwatch](https://github.com/poml88/FLwatch) (MIT) and [xDrip4iOS](https://github.com/JohanDegraeve/xdripswift) (GPL-3, since [7.2.0](https://github.com/JohanDegraeve/xdripswift/releases/tag/7.2.0)) | First |
| **Dexcom G7 / ONE+ / Stelo**, beside the Dexcom app | **Yes, proven** | Core Bluetooth, writes nothing | [G7SensorKit](https://github.com/LoopKit/G7SensorKit) (MIT); its newer own pairing presents Dexcom certificates: refused, as on Android | Second |
| **Dexcom G6 / ONE** | Yes, proven | Core Bluetooth, key from the transmitter id | [CGMBLEKit](https://github.com/LoopKit/CGMBLEKit) (MIT) | Last: platform ending |
| **Accu-Chek SmartGuide** | Yes; its README says only European / Dutch sensors were tested | Standard CGM service, iOS shows its own PIN dialog | [AccuChekKit](https://github.com/LoopKit/AccuChekKit) (no licence file: read, don't copy). It warns that some Accu-Chek sensors have "advanced security" and don't work: true for Android too | Port |
| **Aidex X / LinX** | Yes, reported | Core Bluetooth; readings also in the advertisement | [AidexKit](https://github.com/JetFoxy/AidexKit) (MIT) | Port |
| Libre 2, CareSens Air, Sibionics, Medtrum… | — | — | xDrip4iOS reads some | Same refusals as docs/23: the reasons don't depend on the platform |

[DiaBLE](https://github.com/gui-dos/DiaBLE) is archived since July 2026: a reference only.
[Libre3Bridge](https://github.com/EasyLars/Libre3Bridge) never got past the handshake.

### 1.1 The Libre 3: what moves over and what is rewritten

| Part of Android's path | On iOS |
|---|---|
| `sensor/src/main/cpp` + Juggluco's `libre3/process` (C) | **Compiles unchanged** for iOS arm64, watchOS arm64 and arm64_32 (proven, 0.7 MB, no dependencies). **Not needed**, see below |
| `Libre3Driver` (478 lines, no Android imports), `Libre3Glucose`, `PatchState`, `SensorStart` | Rewrite in Swift behind the same small link interface (`BleLink`); same traces and tests |
| `Libre3Nfc`: patch info, start / take over, CRC, answers | Rewrite the bytes; the transport becomes `NFCISO15693Tag.customCommand` (iOS adds the maker's code itself) |
| `GattLink`, `AndroidGatt`, `SensorScanner` | New: Core Bluetooth works differently (1.2) |
| `TwoAppsWatch`, `ReceiverIds`, `PairingStore` | Rules port 1:1; storage is the Keychain |

**Proof that the C can go.** With a made-up sensor (100 runs, random keys), Juggluco's core for security version 1, the one Sukrara
uses, answered the challenge with exactly the bytes of:

```
Ze = ECDH(our session key, sensor's session key)      Zs = ECDH(app key, sensor's certificate key)
kAuth = SHA-256(00 00 00 01 ‖ Ze ‖ Zs)[0..<16]        answer = AES-128-CCM(kAuth, 7-byte nonce, 4-byte tag)
```

This matches [RoundWhiteDiscKit's protocol.md](https://github.com/airedev326/RoundWhiteDiscKit/blob/main/protocol.md).
The harness is `~/sukrara-backups/ios-foundation/sensors/build/kdf/main.swift`. Two consequences:

- Android could drop the NDK, the Juggluco checkout and the 149-byte record for the same few lines. Both apps would then
  run the same shared vectors, and the saved secret would be the same 16 bytes everywhere.
- **Licence.** Sukrara's own code is the owner's to put on the App Store. Juggluco's GPL-3 code isn't: the FSF holds that
  the [App Store's terms conflict with the GPL](https://www.fsf.org/blogs/licensing/more-about-the-app-store-gpl-enforcement).
  So write the iOS driver from the MIT sources above, not from Juggluco or xDrip4iOS. `Libre3Driver.kt` says it follows
  Juggluco's `Libre3GattCallback`: use its tests and rules as the spec, not its text.

**Test without a sensor:** [libre3sim](https://github.com/LoopKit/libre3sim) (MIT) emulates a Libre 3 for the iOS
Simulator, NFC included, with drops, outages, warm-up and end.
[g7sim](https://github.com/LoopKit/g7sim) does the same for the G7. This lets many agents build in parallel with no sensor.

### 1.2 Where Core Bluetooth differs from Android

| Android | iPhone | Do this |
|---|---|---|
| Connects by MAC address | No addresses: a UUID that is different on every device | The Libre 3 advertises its address as its name (`E464476E2CFE`): match it to the NFC answer. Save the UUID per device, never send it to another |
| A scan hears the service and the name | The service is in the first packet, the name in the second. iOS reads that one only with the app in use, since iOS 26 also behind another app or on a lit Lock Screen while it has a Live Activity, never with the screen dark ([Apple engineer, 2026](https://developer.apple.com/forums/thread/815189)) | Scan by the service. One without a name is connected to: iOS hears its name then. One that says none has to know us in the handshake, as in [FLwatch](https://github.com/poml88/FLwatch), and its minutes have to fit the scan; its id is kept only then. Three refused pairings leave it alone for an hour, a broken try for 10 min; only another name does for good. [LibreLoop](https://github.com/LoopKit/LibreLoop/pull/18) and xDrip4iOS pass nameless ones by. Seen on the owner's iPhone on 2026-12-25: found after 76 s without a name, and not read until the app was opened. It calls once a minute: all it did in that log was at the same second. Not known yet: what a Libre 3 calls itself once connected, and whether its certificate holds the NFC id, as [DiaBLE](https://github.com/gui-dos/DiaBLE) prints it (the log says so at the next scan) |
| `autoConnect`, the controller waits | `connect()` has no timeout; iOS wakes the app when the sensor appears | Always leave one pending `connect()`; never cancel it to retry ([LibreLoop's lesson](https://github.com/LoopKit/LibreLoop/blob/main/LibreLoop/Pairing/LibreLoopPairingService.swift)) |
| Foreground service | `bluetooth-central` mode + a restore identifier; iOS relaunches the app for a pending event | Create the central at launch, before any UI. Not relaunched after a force quit, a Bluetooth switch-off, or a restart before the first unlock ([QA1962](https://developer.apple.com/library/archive/qa/qa1962/_index.html), iOS 11; the background report has today's rules) |
| `createBond`, bond state broadcasts | No bonding API: the dialog comes when a protected characteristic is touched | SmartGuide: say "type the PIN" before the first read; treat "no answer" as "dialog not answered" |
| `getConnectionState` finds another app's link | `retrieveConnectedPeripherals(withServices:)` does the same job | Same `LinkProbe` rule |
| Each app has its own link object | All apps share **one** link: `connect()` succeeds even while the sensor talks to another app | A connection proves nothing; only the challenge answer does (3636 min of silent "searching" in [FLwatch](https://github.com/poml88/FLwatch/commit/81b6501)) |

Keep Android's rule of subscribing to all seven characteristics: LibreLoop also arms every one before asking for history.

**History after a gap.** The 5-minute values lag about 17 min. The sensor also replays **every minute** it buffered on
the "clinical" channel (`08981ab8`): 38+ minutes came back within seconds
([RoundWhiteDiscKit README](https://github.com/airedev326/RoundWhiteDiscKit#minute-resolution-gap-fill)). Android
subscribes to it but doesn't read it: **worth adding on both**.

**The G7's slots.** Slot 1 is for a pump or receiver, 2 for the phone, 3 for the watch, each with its own key; reading
along with the Dexcom app uses no slot of its own.

## 2. One sensor, two phones, two apps

The rules of the Libre 3 (LibreLoop, FLwatch, docs/02):

- It is bound for life to the **receiver ID** that started it. Any phone with that ID can take it over by NFC.
- **Every NFC scan makes a new PIN**, and the previous phone's key stops working. Bluetooth alone can't pair again.
- One authorized session at a time.

| Move | What the person does | Notes |
|---|---|---|
| Android → iPhone, or back | Let go on the old phone, scan with the new one | Same LibreView account = same receiver ID. The old phone is refused 3 times and says so: with both Sukraras linked, say *Your iPhone reads the sensor now* instead of *in two apps* |
| Without a scan | Send the address, PIN, kAuth and start time through Sukrara's encrypted sharing | Possible once Android stores the plain 16-byte kAuth (1.1). Later: a scan is one tap |
| Libre app on the iPhone → Sukrara | Take over with a scan | An iPhone can't list or stop other apps: the person deletes the Libre app or turns off its Bluetooth in Settings. Android's *Force-stop* step has no equivalent |
| Sukrara → Libre app | Scan with the Libre app | As on Android |
| Both on one iPhone | Not offered | Since autumn 2026 Abbott's apps give up after about 10 min and ask for a scan, which ends the other app's pairing ([FLwatch, 2026-11-04](https://github.com/poml88/FLwatch/commit/27b59a2)) |

**The receiver ID now has three forms**, and Android knows only the first: the classic Libre 3 app's; *Libre by Abbott*
up to 1.3 (another formula over the same account ID); and *Libre by Abbott* 1.4+ (Germany first), which gets the ID from
Abbott's server ([FLwatch, 2026-09-23](https://github.com/poml88/FLwatch/commit/8a77b14)). A sensor started by the newer
app refuses today's Android takeover with `B1`. Check this against docs/44; the formulas belong in `contracts/sensor/`.

## 3. The Apple Watch reads the sensor

### 3.1 What watchOS allows

| Question | Answer | Source |
|---|---|---|
| Connect as a central, scan, restore | Yes, same API as iOS. Connect, scan, restore identifier, AutoReconnect, start delay and `.backgroundTask(.bluetoothAlert)` all compile for watchOS 11+ | Proven (type check, 27.3 SDK) |
| NFC | **No.** CoreNFC isn't in the watchOS SDK and its headers say `API_UNAVAILABLE(watchos)` | Proven |
| Act as a peripheral | No (`CBPeripheralManager` can't be created) | SDK headers |
| Connections | Two per app | [WWDC22](https://developer.apple.com/videos/play/wwdc2022/10135/) |
| Background, no workout | Series 6+: the link stays and the app gets a few seconds per notification, with a **limit of 5** until the person opens the app or 24 h pass; then only background refresh | WWDC22 |
| Background refresh | Needs a complication on the active face; reconnect, read, disconnect | [Apple](https://developer.apple.com/documentation/watchkit/using-background-tasks) |
| Workout session | Runs in the background until it ends, Bluetooth included | [Apple](https://developer.apple.com/documentation/healthkit/running-workout-sessions) |
| Extended runtime session | Physical therapy 1 h, smart alarm 30 min, mindfulness 1 h: too short, and wrong use | [Apple](https://developer.apple.com/documentation/watchkit/using-extended-runtime-sessions) |
| Private entitlements | `bluetooth-central-background` and `bluetooth-central-screen-off-scanning` are in Dexcom's G7 watch app. An Apple engineer said in 2019 the first is for CGM apps. Trio's developers asked for them in April 2026; no public answer found | [DiaBLE discussion](https://github.com/gui-dos/DiaBLE/discussions/17), [Apple forum](https://developer.apple.com/forums/thread/109947) |

### 3.2 Who does it, and how well

| App | How | Result |
|---|---|---|
| **Dexcom G7** | Own slot, private entitlements | The reference. Its own FAQ: in water "you may not get sensor readings until you get out" ([Dexcom](https://www.dexcom.com/en-us/faqs/when-using-direct-to-watch-will-i-get-my-numbers-while-i-am-swimming)) |
| **Loop, Trio** (G7, own slot, no workout) | `bluetooth-central` only | Loop: every reading in the background with the phone's Bluetooth off, Series 9 ([#2605](https://github.com/LoopKit/Loop/pull/2605)). Trio: complication redrawn for 200 of 201 readings over 17 h, Series 10 ([#1809](https://github.com/nightscout/Trio/pull/1809)). Another tester got about half on a walk ([#2545](https://github.com/LoopKit/Loop/pull/2545)) |
| **xDrip4iOS** (Libre 3 since [7.4.0](https://github.com/JohanDegraeve/xdripswift/releases/tag/7.4.0); the numbers are one tester's, in the Libre 2 work) | Moves the link by hand | "One reading every 2–3 minutes", wrist down, first Ultra; gaps filled later ([#811](https://github.com/JohanDegraeve/xdripswift/pull/811)). The app itself warns that "collection is not guaranteed every cycle" |
| **FLwatch** (Libre 3) | Only inside its own workout | On the App Store. It tried `bluetooth-central` and [removed it two days later](https://github.com/poml88/FLwatch/commit/52e0339) |
| **Abbott** | The watch mirrors the phone | No direct connection ([App Store](https://apps.apple.com/app/id6670330506)) |
| **Juggluco** (Wear OS) | Switches phone ↔ watch by hand | Works; quality depends on the watch ([discussion](https://github.com/j-kaltes/Juggluco/discussions/71)). It also moves a Libre 3 to a **Garmin** (*Libre 3 Kerfstok*) |

**Why the G7 does better than the limit of 5 suggests** isn't known. Assumed: it connects and leaves every 5 minutes, and
a connection may not count as a notification. The Libre 3 stays connected and notifies every minute, the case Apple limits.

### 3.3 What FLwatch learned about the Libre 3 on a watch (proven on its hardware, watchOS 26.6)

- **Scan, don't wait.** Unconnected, the sensor advertises in a short burst once a minute. A pending `connect()` on the
  watch caught about 1 burst in 100; a scan found the sensor in the next burst 7 times out of 7
  ([commit](https://github.com/poml88/FLwatch/commit/157915f)). The iPhone catches the first burst with a pending connect.
- **After a drop, use AutoReconnect**: 82.7 s in a forced test; 40 to 376 s in the field.
- **Setup is slow**: subscribing to the seven channels takes 13–15 s. Allow 30 s.
- **The arm matters**: −94 dBm across the body, the edge of what can be received. Wear the watch on the sensor's arm.
- **The reconnect limit**: after 5 connection timeouts within 20,864 s (5.8 h), watchOS seems to reconnect only at
  −70 dBm or stronger; turning Bluetooth off and on clears it
  ([commit](https://github.com/poml88/FLwatch/commit/cbece02)). WWDC22 documents the principle ("the reconnection range
  will be reduced"), without numbers, and says opening the app resets it.
- **Battery**: about 5 % per 20 min while scanning (one log). Loop's tester went from 95 % to 62 % in 2.5 h on an old
  Series 7, with a 30 min Strava walk inside. No numbers found for an Ultra 3 or a Series 10.

## 4. Moving the connection, phone ↔ watch

### 4.1 What must travel

| Family | To the watch | Second device accepted? |
|---|---|---|
| **Libre 3** | Serial, address (= name), start, warm-up and wear length, **PIN (4 bytes), kAuth (16 bytes)** | **Yes**: xDrip4iOS, FLwatch and Juggluco all resume from a copy. The receiver ID and the app certificate stay on the phone |
| Dexcom G7 | Nothing useful under our rules: slot 3 needs its own pairing, with Dexcom's certificate | Dexcom's own watch app does this |
| Dexcom G6 / ONE | Transmitter id | Two slots: the receiver's one is free without a pump or receiver |
| SmartGuide, Aidex X | The bond can't be copied: pair on the watch with the same PIN / serial | Unknown |

**Two rules for the Libre 3.** The watch never does the full pairing: that makes a new key and locks the phone out. And
the phone never deletes its copy: both devices can always read the sensor, and *owner* only says which one may connect.

### 4.2 The protocol

Two devices trying at once costs readings, not insulin. So, unlike Loop, which never moves a pump on silence, **when in
doubt, someone connects**.

Messages (WatchConnectivity, versioned as a format in `contracts/apps/formats.json`): `PREPARE(secrets, revision)` →
`PREPARED(hash)` · `GIVE(epoch)` → `RELEASED(epoch, last minute)` → `READING(epoch, value)` · `STATUS(owner, epoch, last
reading, battery)`. The epoch grows with each move; the higher one wins.

| State | Phone | Watch | Leaves when |
|---|---|---|---|
| **Not ready** | Reads | No secrets, says *Open Sukrara on your iPhone once* | `PREPARED` |
| **Phone reads** | Reads | Holds the secrets, no Bluetooth | Asked on either device, or a workout starts on the watch |
| **To the watch** | Disconnects, confirms it, sends `RELEASED` | Scans | First reading on the watch → *Watch reads*. None in 3 min → the phone connects again, both say so |
| **Watch reads** | No Bluetooth to the sensor; shows the watch's readings, or *Your watch reads the sensor* and the time of the last one | Reads, alerts, keeps every reading until the phone confirms it | *Back to iPhone* on either, the workout ends, watch battery at 10 % |
| **To the phone** | Connects, asks the sensor for the gap | Disconnects first, then says `RELEASED` | First reading on the phone → *Phone reads* |
| **Taken without an answer** | Connects by itself (below) | Connects by itself (below) | On contact: the higher epoch keeps it, the other lets go |

| What goes wrong | What happens |
|---|---|
| Phone dead or at home when the swim starts | The watch already has the secrets: it connects and raises the epoch. The phone finds no sensor and learns why on contact |
| Watch dies while it reads | No word from the watch for 10 min: the phone tries to connect. In range it reads again and fills the gap from the sensor; out of range its no-data alert rings as today |
| A message is lost | Each step repeats safely, keyed by epoch; both save state before touching Bluetooth |
| Person scans the sensor with the phone meanwhile | New PIN: the watch is refused. The phone sends new secrets; until then the watch says *Your iPhone took the sensor* |
| Nobody reads | Each device keeps a **scheduled notification**, moved forward by every reading: it rings even if the app is dead |

**Alerts while the watch reads.** The watch runs the same alert rules on its own readings (low, high, falling fast, no
readings), with a haptic. The phone stops its glucose alerts, never its no-data one. FLwatch declares the critical alerts
entitlement for its watch app; Loop says third-party watch apps don't get them: the background report must settle this.

**Missed readings.** Whoever connects asks the sensor for everything since the last minute **the pair** has. Readings
merge by sensor + life count, so nothing is doubled. LibreView, Nightscout and followers get them from the phone afterwards.

### 4.3 Automatic?

- **At the start of a swim or workout in Sukrara: yes**, and it is the recommended way. The person's tap gives the app its
  running time, the best moment to connect, and a clear end.
- **Phone out of range, no tap: only as an extra.** When the phone leaves, the sensor starts advertising again; a
  background scan on the watch (allowed since watchOS 9, same limit of 5 wake-ups) could notice it. Untested.
- **Dexcom avoids the question**: phone and watch have a slot each and both read all the time. The Libre 3 has one.

## 5. Swimming

**The physics.** In a real pool, two 2.4 GHz nodes under water lost 0 % of packets at 15 cm and 100 % at 18 cm; with a
laptop above, the signal was gone at 15 cm deep ([Lloret et al. 2012](https://pmc.ncbi.nlm.nih.gov/articles/PMC3355409/),
Wi-Fi at 1 Mbps). Fresh water costs about 270 dB/m, sea water about 1000
([ACM 2014](https://dl.acm.org/doi/pdf/10.1145/2671490.2674571), read in excerpt). The upper arm is some 50 cm from the wrist.

| Situation | What the person gets | Basis |
|---|---|---|
| Arm under water (breaststroke, kicking) | Nothing | Papers; Dexcom's FAQ |
| Front crawl, watch on the **sensor's** arm | Perhaps some readings: both leave the water together every stroke, and an existing connection may last the few seconds between | Assumed |
| Front crawl, watch on the other arm | Practically nothing | Assumed |
| At the wall, arm out | After about 1–2 min: up to 60 s until the sensor advertises, then about 15 s to connect, then the value and the missed minutes. **A 20 s rest is too short** | 3.3; not measured in a pool |
| Open water | As above while floating with the arm up; salt water is worse | Papers |
| Out of the water | Everything, in seconds once connected | RoundWhiteDiscKit |

The only swimmer's report found is xDrip4iOS's author of the Libre 2 watch connection, first Ultra: in pool sessions
"frequent outages are naturally the norm", and recovery sometimes needed Bluetooth off and on or an app restart
([#811](https://github.com/JohanDegraeve/xdripswift/pull/811)).

**Design from this:**

- *Start a swim* on the watch: the connection moves, a pool or open-water workout starts, Water Lock goes on.
- The screen gives the value and its age, large. Under water it says *Under water: no readings*, not an error.
- **Tell people before the swim** to rest with the arm out for a minute or two, and to wear the watch on the sensor's arm.
- When a value arrives, a haptic says so; low and falling fast get their own.
- **Disconnect on purpose before the water does.** Five timeouts would trigger the limit of 3.3 within five lengths. Once
  the watch is under water, cancel the connection cleanly, and scan again at rest. Whether a clean disconnect avoids the
  limit is assumed: test 1. `CMWaterSubmersionManager` says when the watch is under water; the entitlement for up to 6 m
  can be added in Xcode ([Apple](https://developer.apple.com/documentation/coremotion/accessing-submersion-data)). Check
  `waterSubmersionAvailable` on the Series 10: Apple's page names only the Ultra.
- Abbott rates the Libre 3 Plus for 1 m and 30 min and expects a weaker connection in water
  ([Abbott](https://www.freestyle.abbott/en-us/support/faq/sensor/freestyle-libre-3-plus-sensor-water-resistance-details.html)).
- A new sensor or a takeover always needs the iPhone (NFC).

## 6. Insulin pens over NFC on the iPhone

**It works**: xDrip4iOS 7.4.0 reads the NovoPen 6 and Echo Plus (CoreNFC, ISO 14443, marked experimental when added).

| | Android | iPhone |
|---|---|---|
| Set-up | Tech filter | `TAG` entitlement; `D2760000850101` in `com.apple.developer.nfc.readersession.iso7816.select-identifiers`; `NFCReaderUsageDescription` |
| Start | **Tap the pen from any app, phone unlocked** | **Open the scan first**: from the app, or a control, widget, Shortcut or the Action button that opens it |
| From the background | Yes | **No**: iOS only delivers tags with a web link in an NDEF record ([Apple](https://developer.apple.com/documentation/corenfc/adding-support-for-background-tag-reading)); the pen has its own data type |
| While reading | Sukrara's own card | Apple's sheet, one line of our text, one scan at a time |
| First full read (3–8 s) | Fine | Fits; the text should count the doses |
| Cards and passports | Filtered in silence | Tags without that application aren't reported as pens |

**What is lost** is the tap from anywhere. The nearest thing is a Lock Screen or Control Center button: two steps.

**The code.** `pen/opennov` and `pen/engine` (about 2,500 lines) have no Android imports. `contracts/pens/scenarios.json`
is already shared, so the Swift engine is tested the day it is written. `opennov` comes from xDrip+ (GPL-3): for the App
Store, port the protocol from [nov-open-reader](https://github.com/lcacheux/nov-open-reader) (Apache-2.0) instead.

## 7. What to build, in order

| Step | What | Done when |
|---|---|---|
| 0 | `contracts/sensor/`: Libre 3 vectors (handshake with made-up keys, frames, history, clinical), the receiver ID formulas, the move's state machine as scenarios | Android's tests run the ones that apply |
| 1 | `SukraraSensor`, a Swift package target for iOS, watchOS and macOS tests: driver, crypto, NFC bytes behind `BleLink` and `NfcTransceiver`; no UI | Vectors pass; pairs with libre3sim |
| 2 | iPhone: Core Bluetooth link with restoration, NFC scan, Keychain, two-apps rule | A night on a real sensor beside a meter |
| 3 | G7 beside the Dexcom app; pens | g7sim; one real pen |
| 4 | Watch: the same package, secrets copied, *Start a workout / swim*, alerts on the watch | Tests 1–4 below |
| 5 | SmartGuide, Aidex X, G6, tagged *Untested* as on Android | Traces pass |

Settings, words and the *States and exits* paragraph come with the feature. *Take over the sensor* is already in
GLOSSARY.md; *move to the watch* needs an entry.

## Decisions for the owner

1. **Does reading the Libre 3 break docs/23's rule 2 ("no vendor identity")?** As written, yes: Android already sends
   Abbott's app certificate (`Libre3Protocol.APP_CERTIFICATE`) and uses its private key (Juggluco's
   `fixed_app_private_keys.c`), and docs/23 marks the Libre 3 "done" without saying so.
   a) **Recommended: keep the Libre 3 as a written exception**: *a vendor's identity only where there is no other way to
   read your own sensor directly*. The G7 stays refused, because it can be read beside the Dexcom app.
   b) Hold the rule: no Libre 3 on the iPhone or the watch, and Android's goes too.
   If (a), a second choice: ship the key inside the app, or download it at first use as LibreLoop, FLwatch and xDrip4iOS
   do. Downloading keeps it out of the store build but doesn't change what it is, and adds a server to depend on. Get
   legal advice before the App Store.
2. **When does the watch read the sensor?**
   a) **Recommended: during a workout or swim started in Sukrara.** The only mode with a guaranteed running time.
   b) Also all day, marked *can miss readings*. Decide after test 3.
   Either way, ask Apple for the two private entitlements now: it is free and may take months.
3. **Is there an iPhone to test with?** Decided (the owner, 2026-12-24): yes, a borrowed one on the latest iOS, model to be
   confirmed. A watch pairs with one iPhone at a time, so the watch tests need one that can stay paired.
4. **Should Android drop Juggluco's C for the plain crypto?** Recommended: yes, as its own change with an old-against-new
   test: one formula in both apps, no NDK. The saved pairing changes format, so the current sensor needs one scan.

## Untested, and how to test it

All need a Libre 3 on the arm, the watch, an iPhone and a meter; Android or the Libre app can take the sensor back by scan.

| # | Question | Test |
|---|---|---|
| 1 | Does a clean disconnect avoid the reconnect limit? | Watch workout, 6 drops by walking away, then 6 by `cancelPeripheralConnection`; compare the reconnect distance. An hour, no pool |
| 2 | What does a swim give? | 30 min in a pool on each wrist, logging signal, drops and seconds to the first value at the wall. Ultra 3 and Series 10 |
| 3 | All-day reading without a workout | 24 h, complication on and off, counting gaps over 5 min, and battery |
| 4 | Does the move survive failures? | Turn each device off at each step of 4.2; nobody may stay without readings and without an alert |
| 5 | Two devices connecting at once | Phone and watch both told to connect: who wins, does either lose its key |
| 6 | Does the watch's background scan notice the phone leaving? | Phone in another room; time until the watch wakes |
| 7 | Android → iPhone → Android by scan | Three scans, same account; check that the history has no holes |
| 8 | Battery per hour | Workout with and without the sensor connection, both watches |

## For others

- **Background:** critical alerts on a watch app (4.2 has two contradicting sources); relaunch after a force quit.
- **Shared code:** a Swift port can take its spec from the contracts; GPL code by others must stay out of the store build.
- **Surfaces:** Trio's tester found that one complication refresh per reading is drawn within 26 s, and that 2.6 per
  reading gets delayed by minutes. A pen button for the Lock Screen and Control Center.
- **Parity:** two Android gaps found here: the newer Libre app's receiver IDs (2) and minute history (1.2).
- **Garmin:** Juggluco's *Libre 3 Kerfstok* reads the Libre 3 directly from a Garmin with the same kind of secret copy.
