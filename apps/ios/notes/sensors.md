**BEFORE A G7 (or any Dexcom) REACHES A PHONE (LAND-4, 26 Dec, 3 PM):** the iPhone's rule "with its own sensor no pump rings" (`PumpCare.isSensorHere`, SPEC §2, on ios-wave) is right only because the iPhone reads nothing but a Libre 3. The moment it reads a Dexcom G6 / G7 itself the rule is WRONG for it: an Omnipod 5 and a Tandem take that glucose too, so lows would ring twice and the row's reason would be untrue. No G7 on any phone before the new rule by the flow map, or an exception for the Dexcom in `isSensorHere`. (`hears` on Android, 8b9187476, is taken back: don't build on it.)

# SENSORS: Dexcom G7, SmartGuide, AiDEX X and G6 read by the iPhone itself (`sensor.others`)
Begun 26 Dec 2026. Branch **`sensors-next`** (worktree `.claude/worktrees/sensors-next`, pushed). **Nothing of it is on `ios-next` yet. PAUSED, see 00.**

## 000. STATE (third agent G7-3 ended 26 Dec, 3:35 PM; newer than everything below)
Newest commit **88aca6652** on `sensors-next`, pushed and clean; ios-next of 1f9f1e60f (seats) and the iPhone's pump rule of ebd823837 are in it. **Not on ios-next, not in the next iPhone version. On no phone before an independent reader has seen it.** Nobody has a real G7: the app, FEATURES.md and features.json (`part: …`) say so.

| | Green on | Not run on 88aca6652 |
|---|---|---|
| Swift: `OtherSensorSourceTests` (16: made-up radio, Android's driver, hub, alerts), `OwnSensorTests`, `OwnSensorDeskTests`, `SourceDeskTests`, `PumpRingsTests`: 76 in all | **aa4c5a9a7** (the commit before the last join) | yes |
| Kotlin for the iPhone, 35 sensor tests | e55fd1a6b; no Kotlin changed since | - |
| Android's sensor tests, 219 | fab7c21e6; only its pump settings changed since (9692c3f9b), and those were compiled by nobody here | - |
| All alert timelines, the Libre 3's own tests, everything else | **never with the G7 in it** | yes |
| The app itself, built and started | **never** | yes |
| Pictures | **none taken** | yes |

**Seen red:** every rule in Kotlin (`mutate.py kotlin`, `kotlin2`); in Swift (`swift`) all of `OwnSensorTests` but one, the pump's rule with a G7, the clock set back, the locked pairing, the wake held until it is stored.
**Not seen red yet** (`swift2`): a choice broken off halfway (`endedHalfwayTheLibre3IsRead`), missing readings told after a restart (`startedAgainAndNothingComes`), an early end after a restart (`itsLastDayAndItsEnd`). They are green; `swift` broke the last two only through another fault.

**Left, in order** (scripts in packages/SENSORS-tools; `MB=~/sukrara-backups/ios-foundation/ios-app/mac-build.sh`)
1. Join ios-next. The engine again (its build output is deleted): `$MB bash SENSORS-tools/gradle-all.sh apple` (1½ min).
2. Everything green on the joined commit, then `swift2` red: `$MB bash SENSORS-tools/whole-and-red.sh > /tmp/g7.txt` (it changes the worktree and puts it back). Then delete `SENSORS-tools/build` and what run.sh wrote beside it. Or on GitHub: `KOTLIN=1 ./quick.sh sensors-next all`.
3. The app and its pictures: `bash SENSORS-tools/gh.sh -` (GitHub; Spanish, dark, largest text; it gave up twice after 90 minutes in the line), or here `here.sh sensors-next`, then the 17e by PAGES.md with the scenes of `sensors-pages.txt`.
4. The independent reader. 5. ios-next, by merge, and a few lines in next.md.

**Found by running it, all cured**
1. **Choosing a G7 ended the app** (ab1014ac6): Kotlin answers on its own thread, and the closure was the main actor's. Every closure given to the engine needs `@Sendable in`.
2. The clock set back hid missing readings, also after a restart (fab7c21e6).
3. A Libre 3 scanned in a G7's place wasn't told to the hub until the next start (aa4c5a9a7): with the pump's rule a low could have come without sound.
4. A G7 chosen while the app still begins kept the Libre 3's history (ab1014ac6); what the sensor before left wasn't listed (43b6766ea).
5. Two tests proved nothing: an assertion inside the engine is survived there; Swift Testing says nothing of a test bundle that crashed (look for *Note: Some test targets reported failures*).

**The pump's rule:** `PumpCare.isSensorHere` is true for a Libre 3 alone. With a G7 the answer of *Where Alerts Ring* counts and stays, for an Omnipod 5 or a Tandem hears it (`withADexcomOfItsOwnTheAnswerCounts`, SPEC §2). Nothing rests on 8b9187476. The right rule for all comes from the release session, by contracts/sources/flow.json.

**The reader looks at**
1. `SensorCentral`: no test reaches it. Restoring, `retrieveConnectedPeripherals`, whether Sukrara's own link can pass for another app's just after *Forget*, a `connect` right after a `drop`.
2. What crosses from Kotlin's thread to the main actor: `OtherSensorSource` (`pair`, `forget`, `News`, `Clocks`), `SharingSecrets`.
3. `OwnSensor.pair` and `scan` when the app ends halfway, and `SourceDesk.pair` / `scanSensor`: is a Libre 3 wearer ever left without readings, or the hub with the wrong `otherSensor`?
4. After a restart the driver knows no last packet: the very same one sent again minutes later would pass for new, as on Android.
5. The G7 sends no check sum with its glucose: shape, range and state are judged; the sum in `0x59` isn't checked.
6. `PumpCare.isSensorHere`: a low may come without sound with a G7 and *Your Pump*, as with every source a pump hears.

**Only a real G7 shows:** that iOS tells of the Dexcom app's link, that a value still comes when that app was first, that a waiting connect wakes a locked iPhone every five minutes.

**SmartGuide still needs:** its driver and `CgmService` written anew from Bluetooth's CGM Profile and Service (ours follows Juggluco, GPL) · `protectedValue()` = CGM Status, which makes iOS ask for the PIN · `canRead` and `driverFor` in `BrandSensor`, `OtherSensorFamily.readHere` · its trace test. Its pages, words and the PIN's states are there.
**The G6 / ONE still needs:** listening beside the Dexcom app, anew from CGMBLEKit's `passiveModeEnabled` (MIT; ours follows xDrip+, GPL): `G6Driver`, the packets in `G6Messages` · a page for the transmitter's six characters (`SensorSetup.TypedId`; Swift's `pair` sends an empty id) · a family of its own · `canRead`, `driverFor` · its trace test. AiDEX X after both.

**Leftover:** two local branches, `sensors-red-kotlin` and `sensors-red-swift`: rules taken out on purpose, never to be merged; the cleanup guard didn't let me delete them.

**To know:** the worktree needs `git sparse-checkout add poc/spec/reference` (done), else the tests of following find no wearer. A test bundle that crashes is only told by *Note: Some test targets reported failures*.

## 00. OLD (second agent, 26 Dec, 12:20 PM): the G7 waits, nobody of us has one
Newest commit **a9bcd2e29** on `sensors-next`, pushed; ios-next of 2b1e5715c is joined in (06475f7be). Not on `ios-next`. This part is newer than 0 below; 0.1, 0.2 and 0.4 still hold.

**Green**
- Types of app and widget with Android's engine, 0 errors: on the joined tree, **before** the changes of a9bcd2e29.
- Kotlin linked for Mac and simulator, also before them. The first agent's 34 Kotlin tests: not run again since.
- The static checks at the commit.

**Only written, never compiled or run**
- `Tests/PhoneSharingTests/OtherSensorSourceTests.swift` (made-up radio -> Android's driver -> hub -> alerts), `Tests/PhoneModelTests/OwnSensorTests.swift` (Libre 3 and the other one side by side), `whatWasLockedIsReadAtTheNextLook` in Kotlin's BrandSensorTest. **No test was seen red or green.**
- Changes of code in a9bcd2e29, found by reading: `OtherSensorSource` (missing readings are told after a restart too; an early end is no time to come; the clock set back; locked isn't *set up again*), `OwnSensor` (a choice broken off halfway doesn't come back), `BrandSensor.look()` reads a locked pairing again.
- docs/FEATURES.md, docs/23, docs/62, README, features.json, change file, sensor form, the Kotlin workflow's paths. FEATURES, docs/23 and features.json say *tried / tested with packets*: **true only once step 1 and 2 are green.** Website untouched: its line stays true.
- `packages/sensors-pages.txt`: scenes; no picture was taken.

**Left, in order**
1. Join ios-next. `mac-build.sh SENSORS-tools/gradle-kotlin.sh :core:macosArm64Test --tests '*sensor*' :sharing:linkDebugFrameworkMacosArm64 :sharing:linkDebugFrameworkIosSimulatorArm64` (51 s for the two links; keep *gradle* in the name, else it waits in Swift's line). Then types: `check-swift.sh`, `tcheck-swift.sh kotlin` (both want S = a folder with copies of types/m, mm, mk).
2. `SUKRARA_KOTLIN=1 land/run.sh <commit> --filter 'OtherSensorSourceTests|OwnSensor'`: land-run has no engine; copy `Kotlin/build/SukraraKotlin.xcframework` there first. Not tried; it compiles the shared folder anew for the others too.
3. Red: `SENSORS-tools/mutate.py kotlin|swift <apps folder>` takes the rules out, about one a test (its places were found on 26 Dec, its result never compiled). `aLowOfItRings` and `whatIsLocked…`'s Swift half have no fault of their own.
4. Android's own tests once: `:sensor:testDebugUnitTest` (Dexcom.kt, G6Messages.kt, G6Driver.kt, G7Driver.kt changed).
5. Pictures, an independent reader, then ios-next and a few lines in next.md.

**The reader looks at:** 1. `SensorCentral`: no test reaches it (restore, `retrieveConnectedPeripherals`, whether Sukrara's own link can pass for another app's just after *forget*). 2. After a restart the driver knows no last packet: the very same packet sent again minutes later would pass for new, as on Android; within one run it doesn't. 3. The G7 sends no check sum with its glucose, so there is none to fail: shape, range and state are judged; the sum in `0x59` isn't checked. 4. `OwnSensor.scan` and `pair` when the app ends halfway.

## 0. HANDOVER (first agent ended 26 Dec, about noon; newest commit da308fa5c on `sensors-next`, 10 commits behind `ios-next`)

| | Possible | Written | Compiled | Tested | Licence |
|---|---|---|---|---|---|
| **Dexcom G7 / ONE+ / Stelo** | yes, beside the Dexcom app | all but docs and Swift tests | yes: Kotlin linked for Mac and simulator; types of app and widget 0 errors, with and without Kotlin. Never built or started | Kotlin: 34 tests green on the Mac (15 of the iPhone's engine, 16 of Android's driver with 3 new, 3 checksums); 4 seen red against three deliberate faults | clean: G7SensorKit (MIT) |
| **Accu-Chek SmartGuide** | yes, instead of its app | its pages, words and the PIN's states; **no driver linked** | - | nothing | driver names Juggluco: see 0.3 |
| **Dexcom G6 / ONE** | yes, by listening | nothing | - | - | anew from CGMBLEKit (MIT) |
| **AiDEX X / LinX** | yes, dear | nothing | - | - | anew from AidexKit (MIT); Android's is a port of Juggluco and stays out |

**No real sensor, no simulator, no account was touched. No Swift test was written or run, no picture taken.**

### 0.1 What is where
- **Kotlin, linked from Android as it is:** `apps/ios/Kotlin/core/build.gradle.kts` (`"sensor" to …`). The engine around the drivers, iPhone only: `core/src/commonMain/kotlin/BrandSensor.kt` (stands in for SourceManager, SensorScanner and GattLink). Its tests: `core/src/commonTest/kotlin/BrandSensorTest.kt`; Android's own run there too (`sensorTests`). Entry for Swift: `sharing/…/OtherSensorLink.kt`; core's types are called `CoreBrand…` in Swift.
- **Android's files changed:** `Dexcom.kt` rests on G7SensorKit alone (each id, state and limit compared); the G6's hash moved to `G6Messages.kt`; `G7Driver` has `glucoseAtOnce`, off on Android. **Not run: Android's own Gradle tests** (`:sensor:testDebugUnitTest`), and `.github/workflows/kotlin-for-apple.yml` doesn't watch `apps/android/sensor` and `contracts/sensor` yet.
- **Swift:** `App/Sources/OwnSensor.swift` (Libre 3 or another one, one at a time; the Libre 3's code isn't touched), `OtherSensorSource.swift` (its words), `SensorCentral.swift` (Core Bluetooth: own queue, restore id `app.mauri.sukrara.other-sensor`), `App/Model/OtherSensor.swift` (families, states, words), `App/Start/OtherSensorPages.swift`, `App/Places/Places+Sensors.swift` (red *untested* card with the public form, `-page` pictures, `-otherSensor waitsForApp`), table `Texts/Sensors.xcstrings` (69 texts, English and Spanish).
- **Each kind of own sensor has a history of its own** (`OwnSensors`: `sensor-own`, `sensor-dexcom-g7` …), so followers, Nightscout and Tidepool hear who measured. Apple Health names only a Libre 3 (nothing for the others yet), and LibreView gets only a Libre 3's.

### 0.2 Decisions worth knowing
- **Whose G7:** only one that *another app of this iPhone is connected to* (`retrieveConnectedPeripherals`, `registerForConnectionEvents`; asked every second for 8 s after a G7 was heard calling). Never connected to before that. It is my reading of Apple's documents, seen on no iPhone.
- `glucoseAtOnce`: apps on an iPhone share one link, and G7SensorKit found that the Dexcom app may be done before a second app listens. Android may have the same gap: worth an issue.
- One that started over an hour before it was chosen is asked about (*Yes, Use It* / *No, Look On*), as on Android.

### 0.3 Left, in order
1. **Join `ios-next`** (10 newer commits) and check the types again; the test targets' types were **not** checked: `ownNewest`, `SourceFacts`, `WhyFacts.State` and `Desk` changed under `OwnSensorDeskTests`, `SourceDeskTests`, `WornKind`'s and `HomeBlocks`' tests.
2. **Swift tests**, seen red first: `OwnSensorTests` (Libre → G7 → Libre, a full disk, killed in between; `Tests/PhoneModelTests`), `OtherSensorSourceTests` through a made-up `CoreBrandRadio` into the hub (`Tests/PhoneSharingTests`): no alert from a warm-up, half a packet or an old one; quiet after 11 minutes; `isFirst`. `OwnSensorDeskTests` and `SourceDeskTests` for `ownNewest` by history. Run: `land/run.sh <commit> [filter]`.
3. **Pages' scenes** in `packages/sensors-pages.txt`: `otherSensors`, `otherSensorG7`, `otherSensorHome`, `otherSensorHome?otherSensor=searching` (notFound, found, waitsForApp, isItYours, noSession, calibration, error), `otherSensorSettings`. Look at them; an independent reader of the code before it lands.
4. **Docs:** features.json `sensor.others` (`part: … nobody has held one to an iPhone`), docs/FEATURES.md with *States and exits*, website features (en, es), README, docs/23 and docs/62 (what rests on what), `changes/iphone-other-sensors.md`, form field *Android version* in `.github/ISSUE_TEMPLATE/sensor-feedback.yml` (the iPhone fills `android` with *iOS …*). Then join `ios-next` (pull --rebase, never force).
5. **SmartGuide:** `SmartGuideDriver` / `CgmService` written anew from Bluetooth's CGM Profile and Service, with no name of Juggluco left as a source of code; `protectedValue()` in `BrandSensor` = CGM Status; `canRead`; `OtherSensorFamily.readHere` (until then its row is greyed under *Not Read by This iPhone*); its trace test. iOS asks for the PIN by itself: `asksPin` is written, untested.
6. **G6 listening** from CGMBLEKit's `passiveModeEnabled`; **AiDEX X** last: only what it sends by itself wakes an iPhone.

### 0.4 How to run
Kotlin's tests: `mac-build.sh`, tasks `:core:macosArm64Test --tests '*sensor*'` (18 s warm, 1½ min cold); delete `Kotlin/*/build` afterwards. The kits as read: `git clone` LoopKit/G7SensorKit d4f86da, CGMBLEKit d5b36de, JetFoxy/AidexKit 5afeca7.

**Types with Kotlin in the app:** link `:sharing:linkDebugFrameworkIosSimulatorArm64`, then `types/check.sh` with `R` = this worktree and `-F <worktree>/apps/ios/Kotlin/sharing/build/bin/iosSimulatorArm64/debugFramework` after `sc app -typecheck`; give it `< /dev/null` and leave out its two `mod` lines for NostrSDK and RoundWhiteDiscKit when `desk/tests/checkouts` points nowhere (it hung there for 13 minutes). Without `-F` the two files inside `#if canImport(SukraraKotlin)` are not looked at.

**Leftovers:** the worktree `sensors-next` and its branch, for whoever goes on. Build output, kits and my type folder are deleted.

## 1. Can it be done? (first word, before any code)

**Yes, all four, by what others' apps already do on iPhones.** None of us has held one to an iPhone or to Android, so all four stay *not tried with a real one yet*.

| | Dexcom G7 / ONE+ / Stelo | Accu-Chek SmartGuide | AiDEX X / LinX | Dexcom G6 / ONE |
|---|---|---|---|---|
| **On iOS** | Yes: [G7SensorKit](https://github.com/LoopKit/G7SensorKit) (Loop, Trio) | Yes: Trio reads it, [experimental](https://triodocs.org/configuration/settings/devices/cgm/) | Yes: [AidexKit](https://github.com/JetFoxy/AidexKit) (Trio), but its 3,400 lines are mostly trouble with the bond | Yes: [CGMBLEKit](https://github.com/LoopKit/CGMBLEKit) |
| **Maker's app** | **Beside it**: that app must stay, it opens the sensor; Sukrara only listens | **Instead of it**: the sensor [takes one phone](https://github.com/felipefrancobr/smartguide-reader); with both apps on one iPhone nobody has said | **Instead of it**: one bond, freed by *Unpair* in its own app first | **Beside it** by listening, or instead of it with the transmitter's six characters |
| **Whose it is** | iOS shows no bonds. Only a G7 that **another app of this iPhone is linked to** counts (`retrieveConnectedPeripherals`, `registerForConnectionEvents`): a stranger's is never even linked | Its PIN: iOS asks for it by itself when a protected value is read; no app can start or see that question | The serial on the box is in its name | The id is in its name (two characters) and in the key |
| **iPhone locked** | It hangs up after each value. A waiting `connect` wakes the app every 5 min | Stays linked: each value wakes it, minutely or every 5 | Its values in advertisements don't wake an iPhone: stays linked and asks once a minute, **which a sleeping app can't**: only what the sensor sends by itself wakes it | As the G7 |
| **Android's Kotlin as it is** | `G7Driver`, `G7Messages`, `BrandDriver`, `SensorStart`, `Pairing`, `SensorProfile` | `SmartGuideDriver`, `CgmService`, `Crc` | `AidexXDriver`, `AidexX` | `G6Driver`, `G6Messages` |
| **What they rest on** | G7SensorKit, **MIT**. `Dexcom.kt` names xDrip+ and Juggluco for ids and states that are in G7SensorKit and CGMBLEKit too: to be taken from there | Bluetooth's public CGM Service; the order of steps from **Juggluco (GPL)**: to be written anew from the standard | **Ported from Juggluco (GPL)**: stays out as it is; anew from AidexKit (MIT) | Layouts from **xDrip+ (GPL)**: anew from CGMBLEKit (MIT) |
| **The person** | Starts it in the Dexcom app as always, picks *Dexcom G7* here, waits up to 5 min. Both apps ring | Ends it in the SmartGuide app, types the PIN of the cap | *Unpair* in its app, types the serial | Types the transmitter's id |

**No:** the G7 without the Dexcom app. The sensor asks for a certificate that only Dexcom has (docs/23, rule 2).

**The bonding question of iOS** is the one thing an app can't steer: no call starts it, none says that it is open or was refused. So the page has to say *type the six digits* before it comes, and a sensor that stays silent afterwards is told as *no answer*, not as *wrong PIN*.

## 2. Order
1. The common part: one radio of its own (own queue, own restore id; the Libre 3's isn't touched), Kotlin's drivers over it, the pages, the red *not tried* step, the card on home.
2. **G7.** 3. **SmartGuide.** 4. **G6 listening** (cheap once the G7 runs) and **AiDEX X** (dear, and its once-a-minute question is against iOS's sleep) as far as time and proof allow.
