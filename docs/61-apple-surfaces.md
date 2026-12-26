# 61 — Every place on an iPhone and an Apple Watch where Sukrara can be

*2026-12-24 · desk research for the iOS and watchOS foundation: the installed SDKs (Xcode 27.3), Apple's documentation,
the source code of seven open-source glucose apps, about 1,900 App Store reviews (US and UK) searched for
these places. Nothing was run on a device. Each claim is marked:*
**[S]** *read in the installed SDK,* **[D]** *Apple's documentation,* **[C]** *another app's source code,* **[R]**
*reported by users or developers,* **[A]** *assumed. Builds on [12](12-android-widgets.md), [13](13-macos-widgets.md),
[42](42-watch-faces.md), [46](46-sugar-sense.md), [47](47-garmin-apps.md).*

## The answer

1. **The Live Activity is Sukrara's main place on iOS**, the counterpart of Android's Live Update and glucose
   notification. One Live Activity gives the Dynamic Island, the Lock Screen, StandBy, the Apple Watch's Smart Stack, the
   CarPlay Dashboard and the Mac's menu bar. The app updates it itself with each reading, with no server.
2. **Its weak point is its life: 8 hours, and a background app can't start the next one.** Without a push server, what
   renews it is opening the app, an App Intent, or perhaps a scheduled start (untested). Below: *Keeping it alive*.
3. **Widgets and complications can't follow every reading.** A widget gets about 40–70 reloads a day, the iPhone 50
   priority transfers a day to the watch, and a sensor makes 288 to 1,440 readings. They must say their reading's time and
   turn old by themselves, which WidgetKit allows.
4. **Nobody but Apple can make a watch face in watchOS 27.** The nearest: Apple's *Siri Modular* face, which can show our
   Live Activity large; a shared `.watchface` with our complications; our watch app kept in front for up to an hour.
5. **The watch is current on its face only if it reads by itself** (sensors' topic) **or during a workout**, when
   reloads are reported as not counted.
6. **A locked iPhone can still log**: from an alert's text field, Siri and probably a control. Not from widget or
   Live Activity buttons, which need an unlock.
7. The Mac's renderer (`SukraraGraph`) can draw nearly every graph here. System text and symbols are needed only in the
   Dynamic Island's compact and minimal forms, the inline and corner complications and controls.

## 1. iPhone

### Live Activity: the facts

| Question | Answer |
|---|---|
| Where it shows | Lock Screen, Dynamic Island, StandBy, Smart Stack, CarPlay Dashboard, Mac menu bar **[D]** [HIG][hig-la]. In the EU also third-party watches since iOS 26.5, once their firmware takes it **[R]** [the5krunner][5k] |
| Life | 8 h active, then gone from the Dynamic Island; up to 4 h more on the Lock Screen **[D]** [ActivityKit][ak] |
| Who starts it | The app in the foreground; a `LiveActivityIntent` from the background; a push (iOS 17.2); a scheduled `start:` date asked for in advance (iOS 26) **[D]** [ActivityKit][ak], [schedule][sched] |
| Who updates it | The app, also in the background. Four CGM apps do it locally with `Activity.update`: [xDrip4iOS][src-xdrip], [Loop][src-loop], [Trio][src-trio], [FLwatch][src-fl] **[C]**. FLwatch does it every minute from a Libre 3 |
| Update budget | A budget is documented for **pushes** only, avoidable with priority 5 **[D]** [push][ak-push]. Local updates: no number published. Apps kept awake by *audio* report ignored updates **[R]** [forum][f717]; none found for Bluetooth |
| Size | 4 KB for attributes and state together **[D]** [ActivityKit][ak]. Loop hit it with one-minute sensors and thins its points **[C]** [#2559][loop2559] |
| Turning old alone | One step: at `staleDate` the system draws the view again with `isStale` **[D]** [ActivityKit][ak]. Dates and timers also run by themselves |
| Landscape | New in iOS 27: compact and minimal show there too, with `isDynamicIslandLimitedInWidth`; the content must fit a 28 pt circle **[S][D]** [WWDC26 223][w223], [HIG][hig-la] |
| Beside another app's | The iPhone 18 Pro shows two compact ones, narrower; other iPhones make both minimal **[D]** [ActivityKit][ak] |
| Buttons | Lock Screen and expanded forms only. Dead on a locked phone until it is unlocked, and always dead in CarPlay **[D]** [interactivity][inter], [ActivityKit][ak] |
| Always-on display | Drawn as in dark mode, dimmed, without animations (`isLuminanceReduced`) **[D]** [views][la-views] |
| Privacy | The person can keep Live Activities off the locked screen; Trio's docs send people there when the values are grey **[R]** [Trio docs][trio-la] |

### Live Activity: what each form shows

| Form | Content | Drawn with |
|---|---|---|
| Compact | Arrow on one side, the value in its range colour on the other. Old: the reading's time instead of the value, as Android's chip does | Text and our arrow symbol |
| Compact, limited width | The value alone; the arrow drops first | Text |
| Minimal | The value, never the logo. Better than Android, whose chip loses the number beside another app's | Text |
| Expanded | Value, arrow, metrics, the graph; **Add treatment**, and *Mute* while an alert is up | Renderer + buttons |
| Lock Screen | The overview: value, metrics, graph | Renderer |
| StandBy | Minimal first; a tap opens the Lock Screen view, enlarged to 200 %; background only where `showsWidgetContainerBackground` is true; checked in the red night look | Renderer, larger ink |
| `.small` (Smart Stack and CarPlay) | Value and arrow large, the mini graph under them. No buttons: the layout is shared with CarPlay | Renderer |

Rules that follow:
- **Pack the points**: minutes and mg/dL as deltas, a few bytes each, so 3–6 h of a one-minute sensor fit in 4 KB. The
  state must carry the graph: the view is drawn outside the app.
- `staleDate` = the reading's time + the source's own limit in `contracts/graph/freshness` (5 min, or later for a
  5-minute source). The stale look is struck through and grey **with the reading's clock time**, because there is no
  second automatic step at 20 min or 3 h. While the app still runs, it sends those steps as updates.
- Opaque dark background on the `.small` form: xDrip4iOS users couldn't read a see-through one on the watch
  **[R]** [#761][xd761].

### Keeping it alive for a whole day

| Way | Works without a server | Cost to the person | State |
|---|---|---|---|
| Replace it whenever the app comes to the front and it is older than a set age | Yes | None | **[C]** FLwatch and Trio |
| Any `LiveActivityIntent` the person triggers (a button, a control, Siri, the Action button) also renews it | Yes | None | **[D]** the intent may start one |
| *Restart* action in a Shortcuts automation, for instance every night at 3 AM | Yes | Setting it up once | **[C]** [xDrip4iOS][src-xdrip], which says one at 3 AM is enough for most people; it broke once in 6.2.1 **[R]** [#686][xd686] |
| Schedule the next one ahead with `start:` | Yes | Starts with an alert (mandatory); counts toward the limit of simultaneous activities | **[D]** the system starts it in the background. **Untested** as a renewal; nobody found doing it |
| Push-to-start | No: needs a key and something that sends | A server, or each person's own key | **[C]** [LoopFollow][src-lf] renews at 7.5 h with the person's own APNs key. Nightguard sells server pushes in its top plan **[R]** [releases][ng-rel] |

An APNs key can't ship inside a public app: anyone could send with it. So Sukrara uses the first three, tries the fourth,
and says plainly when the Live Activity ended (a quiet notification, *Tap to show your glucose again*). Losing the
Live Activity must never touch the alerts, which don't depend on it.

### The other places

| Place | What it can do | For Sukrara |
|---|---|---|
| **Lock Screen widgets** (circular, rectangular, inline) | Monochrome (vibrant). About 40–70 reloads a day for a widget seen often, entries at least about 5 min apart **[D]** [keeping up to date][wk-upd] | Circular: value and arrow. Rectangular: value and mini graph. Inline: *112 ↗ 14:05*. For people without the Live Activity |
| **Home Screen widgets** | Light, dark, clear and tinted looks **[D]** [HIG][hig-w]. New in iOS 27: `systemExtraLargePortrait`, a whole page **[S]** | The Mac's three widgets as they are, plus the full page with graph, metrics and last treatments |
| **CarPlay widgets** | `systemSmall`, background removed, iOS 26; no CarPlay app needed **[D]** [CarPlay guide][cp] | *Glucose only* with a removable background |
| **StandBy** | Two small widgets, or the Live Activity full screen; red in the dark **[D]** [HIG][hig-w] | A bedside clock for free: a strong place for parents |
| **Apple HomeView** | Shows iPhone small widgets **[D]** [HIG, October 2026][hig-w] | Works if the small widget does |
| **Controls** (Control Center, Lock Screen, Action button) | A button or toggle with a symbol and short text **[D]** [controls][ctl] | *Add treatment*, *Mute alerts*, *Read aloud*, *Show glucose* (starts the Live Activity). **Never the value**: a control has no timeline, so an old value would look current |
| **Siri, Shortcuts, Spotlight** | App Intents run locked by default (`alwaysAllowed`) **[D]** [policy][auth]. iOS 26 snippets show a drawn answer; iOS 27 adds `UndoableIntent` **[D]** [updates][ai-upd] | *What's my glucose?*, *Log 20 grams*, *Mute alerts for an hour*, each answered with the overview. Free-form Siri AI actions are still a developer preview, off in App Store builds **[D]** [preview][siri] |
| **Alert notifications** | Expanded form can be our own view with controls **[D]** [content extension][nce]. Actions work locked unless marked otherwise **[D]** [auth option][una]; one can ask for typed text **[D]** [text action][unt] | The overview on expand; *Treatment*, *Repeat less*, *Mute*. *Treatment* takes grams or units in a text field, so logging works locked |
| **Critical Alerts** | Sound through silent mode and Focus; Apple must grant the entitlement | Very low, extremely high, no data (delivery: *background*) |
| **AlarmKit** | A system alarm, also in the Dynamic Island and on the watch; only the person's permission | Loop and Trio use it for critical alarms on iOS 26 because it fires when the app is suspended **[C]** [Loop #2520][loop2520]. To the person it looks like an alarm clock: only for the alerts that must wake |
| **Focus filters** | Per-Focus settings through `SetFocusFilterIntent` **[D]** [filter][focus] | *Sleep* → night alerts; *Work* → hide the value on the Lock Screen. Never turn off the very low alert. Android should learn this |
| **App icon badge** | A whole number, no decimals, no age | **No.** It can't turn old by itself, and mmol/L doesn't fit |
| **Apple Health** | Other apps read glucose, insulin and carbs from it. Writing works while locked **[D]** [privacy][hk] | The counterpart of Health Connect. Off until asked for, one write per reading |
| **CarPlay app** | *Driving task* category: must "actually help with the drive", refresh at most every 10 s **[D]** [CarPlay guide][cp] | Two open-source glucose apps carry the entitlement ([FLwatch][src-fl], [nightguard][src-ng]) **[C]** and sell or give CarPlay in the App Store, so Apple does grant it. Second round |
| **NFC, QR, links** | The camera app opens an invite's universal link. A sensor scan needs our app in front with the system's scan sheet **[A]** | A control and Siri phrase, *Scan sensor*, open that page |
| **Mac menu bar** | Shows the iPhone's Live Activity; a click opens iPhone Mirroring **[D]** [HIG][hig-la] | Someone with Sukrara for Mac sees the glucose twice: the guide says how to turn one off |

### iPad and iPhone Duo: what must stay possible

- **Layouts from size classes, never from the device.** The foldable iPhone Duo is compact outside, regular inside, with
  bars moved to the side **[D]** [HIG][duo]. Trio needed a series of five changes, one of them for sizes taken from the screen
  **[C]** [#1686][trio1686].
- Home is two parts, the overview and the log, in an `ArrangementView` (iOS 27.1) or a split view.
- Toolbar items always have an icon and a title. The renderer takes any size already.
- The iPad has the Live Activity on its Lock Screen but no Dynamic Island: the Lock Screen form must stand alone.

### What is new and what nobody uses yet

| New | Use it for | Seen in other glucose apps? |
|---|---|---|
| iOS 27 landscape Dynamic Island | Glucose during games, video, maps | Not found |
| iOS 27 full-page widget | The bedside or kitchen phone | Not found |
| iOS 26 scheduled Live Activity | Renewal without a server | Not found |
| iOS 26 interactive snippets, iOS 27 `UndoableIntent` | Log by voice, see the graph, undo by voice | Not found |
| watchOS 26 controls and relevance widgets | *Log* on the Ultra's Action button; a card that comes up at bedtime or in a workout | Not found |
| macOS 27.3 own Live Activities **[S]** | Nothing: the menu bar already has the glucose | — |

"Not found" means not in the seven repositories read nor in the store listings; closed apps may have them.

## 2. How fresh each place really is

Readings come every minute (Libre 3) or every 5 minutes (Dexcom, Libre through a cloud later still).

| Place | Update path | Limit | Age it reaches | Turns old by itself? |
|---|---|---|---|---|
| App in front | Direct | None | The reading's own | Yes, own clock |
| Live Activity on the iPhone | `Activity.update` on each Bluetooth wake | None published; 8 h life | The reading's own, while the app is woken **[C]** | **One step**, `staleDate`; then only the clock time |
| Live Activity in the Smart Stack, CarPlay, Mac | Forwarded by the system | Not published | Close to the iPhone's **[A]** | Same `staleDate` **[A]** |
| Home and Lock Screen widgets | `reloadTimelines` from the woken app | About 40–70 a day per widget; free while the app is in front **[D]** [WidgetKit][wk-upd] | 15–60 min by Apple's figure | **Yes, every step**: timeline entries |
| Widgets by push | WidgetKit push (iOS 26) | Budgeted, "opportunistic" **[D]** [push][wk-push]; needs a server | — | Yes |
| Interactive widget, after a press | The intent's own reload | Always reloaded **[D]** [interactivity][inter] | At once | Yes |
| Complication, fed by the iPhone | `transferCurrentComplicationUserInfo` | **50 a day**, only while it's on the active face **[D]** [WCSession][wc50] | Every 29 min spread over 24 h, every 19 min over 16 h | Yes |
| Complication, extra | `updateApplicationContext`, `transferUserInfo` | When the system likes | Unknown | Yes |
| Complication, own refresh | Background app refresh with a complication on the face | Throttled by the system **[D]** [tasks][wk-bg] | Unknown | Yes |
| Complication, watch reads the sensor | Bluetooth wake → `reloadTimelines` | The reload budget; Bluetooth *alerts* 5 a day **[D]** [tasks][wk-bg] | "The most up-to-date … I've ever seen on a watch" with a G7 **[R]** [Trio #1809][trio1809] | Yes |
| Complication, during our workout | Workout session | Reloads not counted, as an Apple reply says **[R]** [forum][f819] (read in excerpt only) | The reading's own **[A]** | Yes |
| Watch app in front | `sendMessage`, or Bluetooth | None while reachable | The reading's own | Yes, `TimelineView` |
| Control | `reloadControls` | Not published | — | **No**: so no value there |
| Notification | Local | None | A fixed moment: always with its time | No |

**What this means for the freshness rule** (`docs/FEATURES.md` "Freshness"):
- The rule stands everywhere: the time from 91 s, struck through from 5 min, no value from 20 min, no graph from 3 h.
- WidgetKit places reuse `WidgetTimeline` (one entry per step), already proven on the Mac.
- **A widget and a complication always write the reading's clock time, fresh too**, as *Graph only* does today: the
  system may stop drawing them at any moment.
- **A complication fed only by the 50 transfers would be struck through most of the time** (fresh for 5 of every 19 to
  29 minutes). So the rectangular one with the mini graph comes first: an older line is still useful. Transfers go where
  they matter: a range crossed, an alert, a treatment, then an even pace over waking hours, as Trio and Loop pace theirs
  **[C]** [Trio][src-trio], [Loop #816][loop816].
- FLwatch found that reloading widgets each minute used up the day's budget "within the hour" **[C]** [source][src-fl].
  Keep the Mac's `WidgetReloadPolicy` idea with a budget: at once for a state change, else every 20–30 minutes.

## 3. Apple Watch

### Watch faces: the owner's question

**No third party can make one in watchOS 27.3.** The watch SDK has no framework for it; ClockKit keeps only complications
and `CLKWatchFaceLibrary`, which adds a *configured Apple face* **[S][D]** [sharing][wf]. In 2023 Apple gave reliability
and working after updates as the reasons **[R]** [AppleInsider][ai-faces]; nothing newer was found.

| Nearest thing | What the person gets | What it costs them |
|---|---|---|
| **Siri Modular face** (watchOS 27) + our Live Activity | Apple's clock with the top Smart Stack card large in the middle **[R]** [MacStories][ms-watch] | The system picks the card: music often takes the place |
| **Live Activity on wrist raise** | The Smart Stack opens on it instead of the face (*Auto-Launch Live Activities*) **[R]** [groovyPost][groovy] | The time is small. It doesn't always come up, "during workouts useless" **[R]** [Trio #386][trio386] |
| **`.watchface` files** with our complications, from an *Add Watch Face* button | A ready *Modular Ultra* or *Infograph* with Sukrara in every place | One tap; complications' freshness; only from TestFlight or store builds **[D]** [sharing][wf] |
| **Our app kept in front**, drawn like Sukrara Aura | The closest to Aura: dial, clock, graph, always-on | *Return to Clock › After 1 hour* set by hand; at most 1 h **[D]** [always-on][aod]; the crown leaves it; more battery |
| **A workout session kept running** to stay in front | Aura all day | **No.** Fills the rings with fake workouts, drains the battery; sessions are to be chosen by use **[D]** [sessions][ext], and reviewers can refuse it **[R]** [forum][f816] |

So Sukrara Aura becomes **the watch app's first page**. Its spec (`contracts/watchface/aura`) stays the reference; the
Apple screens are a rounded rectangle, so it needs a design round, not a port.

### Garmin today → Apple Watch

| On Garmin today | On Apple Watch |
|---|---|
| **Sukrara Aura**, the watch face | Page 1 of the watch app, plus a `.watchface` with our complications |
| Aura's *Private* mode | `privacySensitive` on the always-on screen, switched by the same setting |
| Night follows Do Not Disturb | Focus filter for *Sleep* |
| Aura's four fields | Not needed: the person's own face has them |
| **Glance** (value, mini graph, main metric) | A rectangular widget in the Smart Stack, and the Live Activity's `.small` form. Raised by a `RelevanceConfiguration` for bedtime, workouts and after a treatment (`.sleep`, `.fitness`, `.date`) **[S]** |
| **Complications**: value, data, 24 h graph, *Log* | See the next table. Tapping opens the matching page |
| Watch app page 1: value, 12 h graph, pill | The same; the crown changes the time shown |
| Page 2: report | The same, by vertical paging |
| **Logging**: amount with buttons, hold to log, *Undo* 10 s | The crown for the amount, a haptic at each step, double tap as the confirming action (`handGestureShortcut`) **[D]** [double tap][dt], *Undo* 10 s. Better than Garmin's |
| Outbox while the phone is away | `transferUserInfo` queues and delivers by itself; keep our own ids so nothing is logged twice |
| Mute from the watch, all lengths | The same, and a control for Control Center |
| **Alert screen** with its answers | The iPhone's notification reaches the watch when the phone is locked; a drawn view with *Treatment*, *Repeat less*, *Mute*. The first harmless action answers a double tap **[D]** [watchOS updates][w-upd] |
| *Waiting for your phone* | The same page; with a follower's own network path or direct reading, not needed |
| **Data field** in a workout | **Not possible in Apple's Workout app**: no such extension in the SDK **[S]**. Ours: a workout started in Sukrara with glucose, line, heart rate and a low alert; FLwatch and Sugar Sense do this |
| Glucose recorded in the activity | Glucose goes to Apple Health, beside the workout |
| Pump: active insulin and mode | The same metrics on page 1, in the rectangular complication and the Live Activity |
| `SukraraFace` library for others' faces | None: other apps read Apple Health |
| Watch settings | Few, in the iPhone app, sent with the payload |

### Complications

| Family | Where | Content | Drawn with |
|---|---|---|---|
| `accessoryCircular` | Most faces, Smart Stack | Value, arrow round the ring, time | Text and symbols: must survive tinting |
| `accessoryCorner` | Infograph, Modular Ultra and other Ultra faces | Value, with the range as a curved gauge | Text + system gauge |
| `accessoryRectangular` | Modular, Modular Ultra, Smart Stack | Value, time, mini graph of 3 h | **Renderer**, its tinted mask in accented mode |
| `accessoryInline` | Top line, along the bezel | *112 ↗ 14:05* | Text only |
| A second circular | Any | *Log*: the last treatment's age, opens logging | Text and symbol |

One user asks Dexcom for exactly this in September 2026: corner and photo-face complications **[R]** [reviews][rev-dex].
On tinted faces colour is lost, so low and high also need a shape or word.

### Rules for the watch app

- **One watch app for wearer and follower.** It shows a payload (reading, history, bands, trend, alerts, treatments) and
  doesn't ask where it came from: the iPhone, a relay, or the sensor. That seam lets a direct reading arrive later.
- A follower's watch can use the network by itself when the iPhone is away; the same freshness rules cover the gaps.
- Always-on: `isLuminanceReduced`, no filled areas, one drawing a minute, the reading's time always there.
- watchOS 27 needs a Series 9, Ultra 2 or SE 3 **[R]**; watchOS 26 reaches older ones. The owner's Series 10 and Ultra 3
  run both.

## 4. What the others do

| App | Places | Good for the person | Bad for the person |
|---|---|---|---|
| **Dexcom G7** 2.16 | Lock and Home Screen widget, watch app, sensor straight to the watch | Direct to the watch, with alerts | Widgets "never seem to stay updated", "5–10 points different", broken in the clear look; no arrow in the complication **[R]** [reviews][rev-dex], Sep–Dec 2026. No Live Activity found |
| **Libre by Abbott** 1.5 | Watch app, US only, needs the phone nearby **[R]** [Abbott][libre-app] | Alarm silenced on both at once | No widget: the most common wish for it and LibreLinkUp **[R]** [reviews][rev-llu] |
| **xDrip4iOS** (Zukka) 7.3 | All of them, CarPlay through the Live Activity, now direct to the watch | Hides the value after 20 min; honest docs | A priority transfer every 17 min: "often several minutes older" **[D]** [docs][xd-watch] |
| **Loop** | Live Activity, widget, complication | Paces its transfers by what's left | "Open app to update widget", vanishing Live Activity **[R]** [#2456][loop2456], [#2560][loop2560] |
| **Trio** 1.x | Live Activity, contact picture, configurable complications, direct G7 | Stale at 6 min **[C]** | Needs the direct reading or a trick for a current face |
| **LoopFollow** | Live Activity renewed by push, CarPlay form | The most robust renewal | Each person needs an Apple developer key. It set the stale date at 7.5 h, so old readings looked current in CarPlay; being fixed **[C]** [#829][lf829] |
| **nightguard** 4.9 | All, CarPlay app | Bedside view | Current Live Activity only in a paid plan; complications "too small to read", "25+ minutes" old **[R]** [reviews][rev-ng] |
| **FLwatch** 3.2 (MIT, open) | All, CarPlay app, Libre 3 straight to the watch in a workout | The nearest to our plan: read its code | Direct only during its own workout |
| **Sugar Sense** 2.8 | All, CarPlay with alerts, Garmin, Sport mode | CarPlay praised: "that's huge for me" **[R]** [reviews][rev-ss] | Most places paid. Details in [46](46-sugar-sense.md) |
| **Sweet Dreams** | Live Activity, widgets, watch, CarPlay | Parents love the Live Activity on watch and phone | Moved widgets behind a subscription in October 2026: a wave of 1-star reviews **[R]** [reviews][rev-sd] |
| **Gluroo / GotCGM** | Live Activity, contact picture, widgets | One app to all places | Widgets and contact "rarely update" **[R]** [reviews][rev-got] |
| **Sugarmate** | Lock Screen widget, calendar entries | Calendar reaches any car or face **[R]** | Fills the calendar |
| **Glyph** (MIT, 2026) | iPhone Duo layouts, Live Activity, widgets | First designed for the foldable; good to read **[C]** [repo][glyph] | Libre 2 only, not in the store |

**What the reviews ask for**: a widget that exists and is right; glucose on the watch face; not paying for either;
larger complications. CarPlay is what they praise most warmly. Free places that tell the truth about their age are the opening for Sukrara.

**The contact picture.** Several apps write the value into a contact's photo, since Apple's Contacts complication updates
more often. It needs full access to contacts, shows no reading time, and Apple decides when it syncs **[D]**
[xDrip4iOS][xd-contact]. If contacts sync with iCloud the glucose goes there, against guideline 5.1.3 (ii): apps "may not
store personal health information in iCloud" **[D]** [guidelines][guide]. It also breaks our freshness rule: **left out**.

## 5. Proposal

Order: **1** = the first usable version, **2** = next, **3** = later. *Card* = drawn by `SukraraGraph`; *text* = system
text and symbols.

| Feature or moment | Android today | iPhone | Apple Watch | Drawn |
|---|---|---|---|---|
| Glance with the phone in use | Live Update chip | **1** Dynamic Island | **1** Live Activity in the Smart Stack | text / card |
| Glance at the locked phone | Notification; lock widget (root) | **1** Live Activity · **2** Lock Screen widgets | — | card |
| Home screen | Three widgets | **1** the Mac's three · **2** full page | — | card |
| Wrist raised | Through Garmin | — | **1** rectangular and circular complications · **2** corner, inline, *Log* | card / text |
| Open the app | Home | **1** | **1** page 1, 12 h graph | card |
| A low or high rings | Alert with its answers | **1** notification with answers · **2** drawn on expand | **1** forwarded, with answers · **2** drawn | text → card |
| Must wake me | Through Do Not Disturb | **1** Critical Alerts or AlarmKit (*background*) | **1** same alert | system |
| Log while locked | Quick treatment dialog | **1** text field on an alert · **2** Siri, control, Action button | **1** crown and *Undo* | text |
| Mute | Notification, app | **1** alert, app · **2** control, Siri | **1** app · **2** control | text |
| Tap the pen or sensor | NFC, any time | **1** *Scan sensor* page · **2** a control for it | — | — |
| Night, beside the bed | — | **1** StandBy, free with the Live Activity · **2** red look tuned | **2** bedtime card | card |
| In the car | Android Auto (#366) | **1** the `.small` Live Activity · **1** small widget · **3** CarPlay app | — | card |
| Workout | Garmin data field | **2** shows the watch's workout | **2** Sukrara workout with a low alert | card |
| Swim without the phone | — | **3** hands the sensor over (*sensors*) | **3** reads the sensor | card |
| Read aloud | Shortcut | **2** Siri, control | **2** Siri | text |
| Follower | Everything above | **1** the same places | **1** the same watch app | same |
| Other apps read it | Health Connect | **1** Apple Health | — | — |
| Ready watch face | Sukrara Aura on Garmin | **2** *Add Watch Face* button | **2** Aura as page 1 | card |
| Focus | Do Not Disturb | **2** filters | **2** follows the iPhone | — |

**Version 1 in one line:** the app, the Live Activity in all its forms, the three widgets, alert notifications with
answers and a text field, Apple Health; on the watch the app with logging, two complications and forwarded alerts.

**What Android should learn:** per-mode settings from Android's *Modes*, a bedside view, the value kept in the smallest
chip, undo by voice.

### Reusing the Mac's renderer

- The Mac widget draws a `CGImage` through `GlucoseCard.widgetImage` from a `WidgetSnapshot` in the App Group, one entry
  per freshness step, with a tinted mask for accented looks. That works the same on iOS and watchOS.
- **To port:** 7 of `SukraraGraph`'s files import AppKit, for fonts, symbol images and the drawing context (`Ink`,
  `Badges`, `SensorLife`, `Ring`, `PumpArea`, `PumpShape`, `PumpSlots`). The package declares macOS only.
- **New in the registry:** each place in the table goes into `contracts/graph/surfaces/surfaces.json` as `card` or
  `glyph`, under a new `ios` and `watch` platform, so `tools/check` finds a missing one.
- A Live Activity image must not exceed the size it is shown at, or the activity may not start **[D]** [request][sched].
- The clear and tinted Home Screen looks use the existing mask, not a desaturated picture: the Dexcom widget's lost graph
  is that mistake.

## Decisions for the owner

- **S1. How does the Live Activity live past 8 hours?** (a) Free ways: opening the app, every Sukrara button, an optional
  Shortcuts automation, and the scheduled start if the test works. (b) A small push server for everyone.
  **Recommended: (a)**: Sukrara has no server and promises so. Revisit if the test fails and people complain.
- **S2. The contact picture for a more current value on any face?** (a) Leave out. (b) Offer it, off by default, with a
  warning. **Recommended: (a)**: it can't show its age and can put glucose in iCloud.
- **S3. Ask Apple for the CarPlay *driving task* entitlement?** (a) Now, build later. (b) After version 1.
  **Recommended: (b)**: the Live Activity and widget already reach the car, and Apple will want to see an app.
- **S4. What does the watch app open on?** (a) Sukrara Aura adapted to the Apple Watch. (b) The Garmin app's plain page 1.
  **Recommended: (b) first, (a) in the second round**: Aura needs its own design round for a rectangular screen.
- **S5. Oldest system?** (a) iOS 26 and watchOS 26. (b) iOS 27 and watchOS 27. **Recommended: (a)** as far as places go:
  only the landscape Dynamic Island, the full-page widget and voice undo need 27, and those can be conditional.

## In Sukrara

*The iPhone app, 2026-12-26 ([FEATURES.md](FEATURES.md#live-activity-and-widgets-iphone)).*

| Went in | As |
|---|---|
| Home Screen widgets | The Mac's three, small to large, and iOS 27's over nearly a whole page: the card alone, without a list of treatments under it. Each has its own choices (*Edit Widget*) |
| Lock Screen widgets | Round, wide (all three widgets) and the line over the clock. The line says *Was 112* of an old value: plain text can't be struck through |
| StandBy, CarPlay's widgets | One look for both: iOS tells no app which of the two shows a small widget |
| CarPlay's Dashboard, the watch's Smart Stack | The Live Activity's `.small` form, with Android Auto's list of what a driver may see ([58](58-android-auto.md)) |
| The Live Activity's own time shown, metrics, sensor time | Settings › Live Activity; 12 h at most, for its 4 KB |

| Stayed out | Why |
|---|---|
| Glucose in the car off until turned on, as with Android Auto | iOS shows every Live Activity there; without a form of ours it shows the closed Island's. The page says where to turn it off |
| Widgets kept away from CarPlay (`disfavoredLocations`) | They are useful there, and the person puts them there |
| Add treatment or mute on a widget | Its own package (Siri, controls); buttons do nothing in CarPlay |
| A CarPlay app | Decision S3: after version 1 |
| The contact picture | Decision S2: it can't show its age |

## Untested, and how to test it

| Question | Needs | How |
|---|---|---|
| Does a scheduled Live Activity renew one, and can the woken app update it? | iPhone | Schedule one 10 min ahead, lock, feed updates over Bluetooth; then a chain over a night; also after a force quit and a restart |
| Are local updates every minute from Bluetooth wakes ever dropped over 8 h? | iPhone, a Bluetooth source | Log each `update`; film the Lock Screen or compare the time shown each half hour |
| Is `isStale` drawn on time with the app suspended, on the iPhone, watch, CarPlay and Mac? | iPhone, watch | Stop the source; note when each place turns grey |
| Real reloads a day of widgets and complications | iPhone, watch, Developer Mode's WidgetKit switch **off**, no debugger | A counter written by each `getTimeline`, over three days |
| Does a transfer's reload count toward the watch's reload budget? | Watch | The same counter against `remainingComplicationUserInfoTransfers` |
| Do reloads in a workout really go uncounted? | Watch | A 90-minute workout, one reload a minute |
| Does a control or its intent log on a locked phone? | iPhone | Lock, press, look at the log |
| Does a text-field action log from the locked phone and from the watch? | Both | Send a test alert in a debug build |
| Does the Siri Modular face keep our Live Activity in the middle? | Watch, watchOS 27 | Wear it for a day with music and timers |
| Red night look, tinted and clear looks | Simulator | Snapshot tests per rendering mode |

A simulator can check looks, stale drawing and layouts, but no budget: the limits aren't those of a device.

## For others

- **sensors:** three open projects read a sensor on the watch: [FLwatch][src-fl] (MIT; Libre 3, in its own workout),
  [xDrip4iOS][src-xdrip] (`DirectWatchCollector`), [Trio][src-trio] (`WatchCGMHost`; Dexcom G7, handed over by the iPhone).
  FLwatch warns of drop-outs with the watch on the far arm.
- **background:** watchOS gives 5 Bluetooth alert wakes per rolling 24 h, refilled when the app is opened ([tasks][wk-bg]);
  Apple's example is a glucose rise. Apps awake by *audio* report ignored Live Activity updates ([forum][f717]).
- **parity:** `surfaces.json` needs `ios` and `watch` platforms before the first widget is written.
- **shared-code:** a compact history encoding (Live Activity 4 KB, watch transfers) belongs in one shared format.
- **Garmin:** in the EU, iOS 26.5 can forward Live Activities to third-party watches ([the5krunner][5k]): a possible path
  for Garmin users with an iPhone.

[hig-la]: https://developer.apple.com/design/human-interface-guidelines/live-activities
[hig-w]: https://developer.apple.com/design/human-interface-guidelines/widgets
[duo]: https://developer.apple.com/design/human-interface-guidelines/designing-for-iphone-duo
[ak]: https://developer.apple.com/documentation/activitykit/displaying-live-data-with-live-activities
[ak-push]: https://developer.apple.com/documentation/activitykit/starting-and-updating-live-activities-with-activitykit-push-notifications
[la-views]: https://developer.apple.com/documentation/activitykit/creating-custom-views-for-live-activities
[sched]: https://developer.apple.com/documentation/activitykit/activity/request(attributes:content:pushtype:style:alertconfiguration:start:)
[w223]: https://developer.apple.com/videos/play/wwdc2026/223/
[inter]: https://developer.apple.com/documentation/widgetkit/adding-interactivity-to-widgets-and-live-activities
[wk-upd]: https://developer.apple.com/documentation/widgetkit/keeping-a-widget-up-to-date
[wk-push]: https://developer.apple.com/documentation/widgetkit/updating-widgets-with-widgetkit-push-notifications
[ctl]: https://developer.apple.com/documentation/widgetkit/creating-controls-to-perform-actions-across-the-system
[auth]: https://developer.apple.com/documentation/appintents/appintent/authenticationpolicy
[ai-upd]: https://developer.apple.com/documentation/updates/appintents
[siri]: https://developer.apple.com/documentation/appintents/siri-ai-developer-preview
[nce]: https://developer.apple.com/documentation/usernotificationsui/customizing-the-appearance-of-notifications
[una]: https://developer.apple.com/documentation/usernotifications/unnotificationactionoptions/authenticationrequired
[unt]: https://developer.apple.com/documentation/usernotifications/untextinputnotificationaction
[focus]: https://developer.apple.com/documentation/appintents/setfocusfilterintent
[hk]: https://developer.apple.com/documentation/healthkit/protecting-user-privacy
[cp]: https://developer.apple.com/download/files/CarPlay-Developer-Guide.pdf
[guide]: https://developer.apple.com/app-store/review/guidelines/
[wc50]: https://developer.apple.com/documentation/watchconnectivity/wcsession/remainingcomplicationuserinfotransfers
[wk-bg]: https://developer.apple.com/documentation/watchkit/using-background-tasks
[ext]: https://developer.apple.com/documentation/watchkit/using-extended-runtime-sessions
[aod]: https://developer.apple.com/documentation/watchos-apps/designing-your-app-for-the-always-on-state
[dt]: https://developer.apple.com/documentation/watchos-apps/enabling-double-tap
[w-upd]: https://developer.apple.com/documentation/updates/watchos
[wf]: https://developer.apple.com/documentation/clockkit/sharing-an-apple-watch-face
[f717]: https://developer.apple.com/forums/thread/717701
[f816]: https://developer.apple.com/forums/thread/816544
[f819]: https://developer.apple.com/forums/thread/819899
[ai-faces]: https://forums.appleinsider.com/discussion/232493
[ms-watch]: https://www.macstories.net/stories/watchos-27-the-macstories-review/2/
[groovy]: https://www.groovypost.com/howto/live-activities-apple-watch/
[5k]: https://the5krunner.com/2026/05/16/garmin-ios-26-5-eu/
[src-xdrip]: https://github.com/JohanDegraeve/xdripswift
[src-loop]: https://github.com/LoopKit/Loop
[src-trio]: https://github.com/nightscout/Trio
[src-fl]: https://github.com/poml88/FLwatch
[src-lf]: https://github.com/loopandlearn/LoopFollow/blob/main/LoopFollow/LiveActivity/LiveActivityManager.swift
[src-ng]: https://github.com/nightscout/nightguard
[ng-rel]: https://github.com/nightscout/nightguard/releases
[glyph]: https://github.com/bitwise-media-group/glyph
[loop2559]: https://github.com/LoopKit/Loop/pull/2559
[loop2520]: https://github.com/LoopKit/Loop/pull/2520
[loop2456]: https://github.com/LoopKit/Loop/issues/2456
[loop2560]: https://github.com/LoopKit/Loop/issues/2560
[loop816]: https://github.com/LoopKit/Loop/issues/816
[trio1809]: https://github.com/nightscout/Trio/pull/1809
[trio1686]: https://github.com/nightscout/Trio/pull/1686
[trio386]: https://github.com/nightscout/Trio/issues/386
[trio-la]: https://triodocs.org/configuration/settings/notifications/live-activity/index.pdf
[lf829]: https://github.com/loopandlearn/LoopFollow/pull/829
[xd761]: https://github.com/JohanDegraeve/xdripswift/issues/761
[xd686]: https://github.com/JohanDegraeve/xdripswift/issues/686
[xd-watch]: https://xdrip4ios.readthedocs.io/en/latest/display/appleWatch/
[xd-contact]: https://xdrip4ios.readthedocs.io/en/latest/display/contactImage/
[libre-app]: https://www.freestyle.abbott/en-us/products/freestyle-libre-app.html
[rev-dex]: https://apps.apple.com/us/app/dexcom-g7/id1569432518?see-all=reviews
[rev-llu]: https://apps.apple.com/us/app/librelinkup/id1234323923?see-all=reviews
[rev-ng]: https://apps.apple.com/us/app/nightguard/id1116430352?see-all=reviews
[rev-ss]: https://apps.apple.com/us/app/sugar-sense-blood-glucose-cgm/id6737151615?see-all=reviews
[rev-sd]: https://apps.apple.com/us/app/sweet-dreams/id1644428422?see-all=reviews
[rev-got]: https://apps.apple.com/us/app/gotcgm/id6754181671?see-all=reviews
