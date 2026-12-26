# 59 — Sukrara on iPhone and Apple Watch: the plan

**Where the app stands today: [`apps/ios/README.md`](../apps/ios/README.md) and [#425](https://github.com/mauriciabad/sukrara/issues/425).** This is the plan it began with.

*Second version, 2026-12-24 evening, after an independent review and the owner's answers. Nothing of it was on `next` then. The reasons and links are in
[60 sensors](60-apple-sensors.md), [61 places](61-apple-surfaces.md), [62 background, alerts, followers, publishing](62-apple-background.md),
[63 shared code](63-shared-code.md), [64 feature parity](64-feature-parity.md). This page says what is built, in which order, and when a step is done.
Files named without a folder are in `~/sukrara-backups/ios-foundation/` (they join the repo with F1).*

> **In Sukrara, 2026-12-25.** The app is in the repository (`apps/ios`), in development, and was built in another order than below.
> [ARCHITECTURE.md › iPhone](ARCHITECTURE.md#iphone-appsios) says how it is made, [FEATURES.md](FEATURES.md) what it does, and
> `python3 tools/features/features.py gaps iphone` what it lacks.
> - **In**: steps 0 and 2 first: an iPhone that reads a Libre 3 itself, or LibreLinkUp, Dexcom Share, Nightscout or another Sukrara; home,
>   log, alerts with AlarmKit, Live Activity, one widget.
> - **Built differently**: the logic is **the Mac's Swift**, not Android's Kotlin. It was there and tested, and it runs the same timelines; the
>   app knows it only through one door (`Logic`), behind which the Kotlin can still take its place.
> - **Not in yet**: the push relay, so somebody who follows with Sukrara closed isn't woken (step 1); the watch (step 3); other sensors than the
>   Libre 3; CarPlay, Siri, Apple Health; the App Store.

## In one page

1. **What the person gets**: everything Android's Sukrara does, in Apple's own way: Dynamic Island, Lock Screen, StandBy, widgets, CarPlay, alarms through silent
   mode, Siri, and a watch app with what the Garmin ones do. **A watch face can't be made**: only Apple may. Nearest: a ready Apple face with our complications, and
   Sukrara Aura as a page of the watch app.
2. **Five steps**, each one usable by somebody: **0** your iPhone shows your Pixel's glucose · **1** the family follows, and is woken · **2** an iPhone alone, with its own
   sensor · **3** the Apple Watch · **4** everything Android has, and the App Store.
3. **What keeps the apps equal**: shared code, shared timelines run through each app's *whole* alert path, and the list of features with its check.
4. **The logic is Android's Kotlin, once for all apps; everything a person sees is Swift** ([below](#whose-logic)). Six gates stand before the first line of app logic, and a point where we turn back.

## Decided

| | Decision | By |
|---|---|---|
| Order | Followers first, then the wearer, then the watch | proposed to the owner, no objection |
| App ids | **One app id**, `app.mauri.sukrara`, shared with the Mac: one page in the store, which can't be split once Apple approved both. Its parts: `.widget` (exists), `.notify`, an App Group | owner |
| Push relay | Small, open source in this repo, on Cloudflare's free plan with a warning at half the daily limit; a setting for one's own server's address from the first version; end-to-end encrypted, keeps no glucose | owner |
| Home | **A, one page**: glucose, then the log, actions under the thumb. *15 g* and *20 g* in one tap during a low. Setup asks whether a *Low* rings in silent mode | owner |
| Design language | **Apple's**: its Human Interface Guidelines and system components, nothing of Android's carried over unnoticed. `design/IOS-NATIVE.md` is the table every agent follows | owner |
| No test app first | The checks on real alarms are part of the app (debug builds) and of steps 0 and 1 | owner |
| Test iPhone | iPhone 17, iOS 27.3.1, ready; may ring at night | owner |
| Quiet first | Nothing makes Sukrara ring more, longer or again than today, except as an option that starts off | owner |
| Oldest system | iOS 26.1, watchOS 26: alarms through silent mode need AlarmKit | this plan |
| Windows | C# windows, Android's Kotlin as logic (`DECISION-WINDOWS.md`) | this session, delegated |

## Whose logic

**Android's Kotlin** (`DECISION-APPLE.md`), after a probe and an agent that tried to refute it. It replaces the recommendation of docs/63.

| | |
|---|---|
| **Kotlin, once** | Alert rules, the runtime as decisions, protocol, following, sources, uploads, sensor and pen protocols, stores |
| **Swift** | Screens, card, widgets, Live Activity, the watch; Bluetooth, NFC, network transport, keychain, AlarmKit, notifications |
| **The notification extension** | Swift checks, decrypts and schedules the wearer's alarm **first**; then Kotlin judges own rules, the plan and the state. A crash comes after the ring |
| **What it saves**, estimated | 93,000 to 99,000 lines of logic in all apps, not 140,000 to 150,000; 4,000 to 6,500 written twice, not 53,000 to 61,000 |
| **What it costs** | New Xcodes wait for Kotlin; harder to undo; an unexpected error ends the process |

**Gates, before app logic is written**

| | | How |
|---|---|---|
| **K1** | A follower's timelines through Android's runtime and hub, with a restart after every step | GitHub, Linux |
| **K2** | **One entry** for app and extension: *saved state + events + now → what rings, what is planned, new state*; two writers; every ring planned, not only *No data*; hours asleep, then fresh data | GitHub |
| **K3** | On the iPhone 17: extension locked and cold, 200 pushes, under 15 MB, and a crash after Swift's ring loses nothing | the iPhone |
| **K4** | Runtime, follower engine and store compile for iPhone with fewer than about 1,500 changed lines; Android's tests green | GitHub |
| **K5** | Kotlin links with Xcode 27.3; a one-line change is on the simulator in under about 30 s | this Mac |
| **K6** | Shared Kotlin runs its timelines on the iPhone simulator before it lands | CI |

**Turning back**: K1, K2, K4 or K5 fail → all Swift on Apple. Only K3 → Kotlin in the app, a thin Swift extension. Twice a ring lost or late because of Kotlin by the end of step 1, without a cure in a week → Swift.
So nothing of the Mac's Swift is deleted before that. **The Mac**: Kotlin runs silently beside its Swift from step 1; rules, runtime and protocol switch before step 2 ends, or "the Mac stays Swift" is written down as a decision.

## Step by step

### Foundation (one agent at a time on shared files)

| | What | Done when |
|---|---|---|
| **F1** | **One joint change** with Windows, brought to the release session first: platforms as a list in `tools/check`, `surfaces.json`, `settings.json`, `apps.json`, `parity.json`, `gen.py`, CI; the feature list and its check switched on, blocking | All checks pass; `features.py` counts six apps |
| **F2** | `:core:model`, `:core:alerts`, `:core:protocol` for all platforms, as the probe did, then runtime, follower and stores (K1, K2, K4). The Swift card and its types move to `packages/swift` | K1, K2, K4; Android, Mac and simulator tests pass |
| **F3** | **Timelines for every app** ([list](#timelines-and-contracts-to-add)) through the whole alert path, also with a restart after every step | Android and Mac run them; Windows and iPhone as they arrive |
| **F4** | **The entry in the app and in the extension** (K2, K3): one state file, two writers, Swift ringing first | The timelines pass through the app's entry and the extension's; K3 on the iPhone |
| **F5** | **`apps/ios`** from the branch `ios-spike`: app, widget, notification extension, texts from Android's, settings from the schema, the store, picture tests, `install.sh iphone`, CI, a TestFlight build from `release.py` | It installs on the iPhone 17 |

F1 waits for Android 0.27.0, 0.28.0 and Mac 0.24.0. **F2 to F5 start before that**, on the branch `ios`.

### Step 0 · Your iPhone shows your Pixel's glucose

F5 plus: follow by link or QR, home A with the real card, the Live Activity, one widget. No alerts, and it says so.
**Done when** the owner carries it for a day beside the Pixel and the numbers never differ, and never look current when old.

### Step 1 · The family follows, and is woken

| | Work | Folder |
|---|---|---|
| **A1** | Alerts: alarms through silent mode, notifications with answers, *No data* planned for the whole night, *Alert reliability*, sounds | `apps/ios/App/Alerts` |
| **A2** | The push relay; sending from Android; the extension that decrypts and rings; *not reached since* for the wearer; the setting for one's own server | `services/push`, Android `:share`, `apps/ios/Notifications` |
| **A3** | Live Activity in all forms, renewal past 8 hours, Lock Screen and Home Screen widgets, StandBy, CarPlay | `apps/ios/Widget` |
| **A4** | Home, log, treatment form, report | `apps/ios/App/Home` |
| **A5** | First start and settings, Spanish, VoiceOver, large text | `apps/ios/App/Settings` |

**Follows Android wearers**; an iPhone as wearer comes with step 2. Privacy page, README and website change with A2.
**Done when**, on the iPhone 17: 200 test rings over three nights, none lost, 95 % within 15 s and none after 60 s; a week without a false *No data*; app swiped away,
Sleep Focus, Low Power, after a restart; every state has a way out. Until then the app says that it isn't proven at night. A TestFlight build ends after 90 days: it warns two weeks before.
**If rings are late or lost**: Critical Alerts, if Apple has granted them; if not, the app is offered for looking, not for waking.

### Step 2 · An iPhone alone, with its own sensor

| | Work | Folder |
|---|---|---|
| **B1** | Libre 3: scan, Bluetooth, reconnecting, history; then the G7 beside its app. Written from MIT sources, tried on simulated sensors first | sensors module |
| **B2** | Sharing as the wearer, Bluetooth nearby, the warning when a very low isn't answered | sharing module |
| **B3** | Cloud sources (they say that alerts can come late), pump data, uploads, Apple Health, import, export | sources module |
| **B4** | Insulin pens | pens module |

**Import, export, report and settings file, from the person's life** (B3, `docs/FEATURES.md` "Import, export and report (iPhone)"):

1. A new phone: the history and the settings come along without typing.
2. Years of LibreView come in once, never twice.
3. The wrong file goes again whole, a year later too.
4. Nothing imported rings, or keeps quiet what should.
5. A doctor gets one page, on paper or by mail.
6. A clinic or Tidepool gets the CSV it knows.
7. A parent sends it by AirDrop from the sofa.
8. No name is in any file.
9. The alert levels of a file are seen before they count, and the old ones come back.
10. A long file never holds the glucose or an alert back.

Out for now: LibreView's own page inside the app, Tidepool, CareLink and Tandem (accounts and pumps the iPhone doesn't have yet), several files at
once, *Reset all settings*, AGP (#202).

**Before B1 reaches anyone else's phone**: the owner's decision on Abbott's certificate and key (docs/60, decision 1), whether it ships in the app or is fetched, and legal advice.
**Done when**: seven nights beside Android; what a swipe, a restart, Airplane Mode and Bluetooth off do is known, shown and told.

### Step 3 · The Apple Watch

| | Work | Folder |
|---|---|---|
| **C1** | App: glucose, graph, logging with the crown and *Undo*, mute, report; for wearers and followers | `apps/ios/Watch` |
| **C2** | Complications, Smart Stack, a ready Apple face | `apps/ios/WatchWidget` |
| **C3** | The watch reads the Libre 3 in a workout or swim started in Sukrara; the connection goes over and comes back | `apps/ios/Watch/Sensor` |
| **C4** | Sukrara Aura as a page, after a design round of its own | `apps/ios/Watch` |

**Done when** each line of the Garmin list has its answer, the handing over survives every failure of docs/60 §4.2, and somebody swam with it.

### Step 4 · Everything, and the App Store

Siri, controls, Action button and Focus (**D1**); what is left of the feature list (**D2**); App Store page, review video on a real iPhone, medical device statement, Critical Alerts, France (**D3**).
**Done when** `features.py gaps iphone` is empty and the iPhone's `stage` is `out`.

## Every feature has its step

From `contracts/features/features.json`. None is missing: a script compared this table with the list.

| Work | Features |
|---|---|
| **0** | `glance.card` `glance.trend` `glance.arrow` `glance.unit` `glance.fresh` `follow.join` `follow.bluetooth` `app.home` `app.store` `data.keep` |
| **A1** | `alerts.kinds` `alerts.nodata` `alerts.sounds` `alerts.auto_mute` `alerts.night` `alerts.mute` `alerts.dnd` `alerts.lock_page` `alerts.pill` `alerts.reliability` `alerts.lately` `sensor.ended` `app.running` `pump.rings` `pump.followers` |
| **A2** | `follow.settings` `follow.why_stopped` `follow.leave` `share.profile` `app.versions` |
| **A3** | `glance.live` `glance.notification` `glance.widgets` `glance.lock` `glance.car` |
| **A4** | `glance.metrics` `glance.rewards` `glance.guide` `log.treatment` `log.list` `follow.log` `data.report` `sensor.life` `pump.card` `pump.boluses` `app.motion` |
| **A5** | `app.setup` `app.settings` `app.search` `app.blocked` `app.languages` `app.private` `app.help` `source.whose` `source.map` |
| **B1** | `sensor.libre3` `sensor.others` `sensor.pair` `sensor.move` `sensor.reminders` `sensor.calendar` `sensor.drawn` `app.locked_boot` |
| **B2** | `share.invite` `share.bluetooth` `share.stopped` `share.backup` `alerts.escalation` |
| **B3** | `source.nightscout` `source.librelinkup` `source.dexcom_share` `source.carelink` `pump.set` `pump.set_reminders` `pump.clock` `pump.high` `pump.whose` `pump.medtrum` `pump.which` `send.libreview` `send.tidepool` `send.nightscout` `send.health` `data.fill` `data.import` `data.export` `data.settings_file` |
| **B4** | `log.pens` |
| **C1–C4** | `send.watch` and the 20 `wrist.*` features the watch gets |
| **D1, D2** | `glance.aloud` `log.quick` `glance.other_devices` `data.agp` `source.juggluco` `source.minimed_app` |

## Timelines and contracts to add

**Approved by the owner, 24 December**: they describe today's rules and change none. Not taken: an alarm that goes on after a crash (it stays silent, as today; Sukrara must not annoy). Details: `CONTRACT-GAPS.md`, `SLEEP-TIMELINES.md`.

| | What | Found by |
|---|---|---|
| T1 | Every timeline through the app's whole alert path, and again with a restart after every step | five faults in the Mac's app in one day (#385) |
| T2 | Four rules that only one or two timelines hold (carbs and followers, clock and mutes, corrections, a mute's end) | the Windows port |
| T3 | A device that sleeps and has to ask its source: ten timelines | the same |
| T4 | *Like an alarm* only at night; a change of time zone; late batches | #385 |
| T5 | The plan: when *No data* would ring if nothing new came | iPhone and Windows ring with the app dead |
| T6 | One rounding rule (0.25 u is 0.3 on Android, 0.2 on the Mac); one source of texts, 50 Spanish ones differ | docs/63 |
| T7 | Push as a third way in the sharing protocol; Libre 3 exchange; handing the sensor over; uploads | steps 1 to 3 |

## Rules for the agents

1. Read this page, your row's documents, `IOS-NATIVE.md` for anything on a screen, and `CLAUDE.md`.
2. Your folder and your branch. **One integrator** owns the runtime, `contracts/`, the registries, the texts' source and the project file; others ask.
3. The timeline or case first, then the code. Android's behaviour is right unless the list says otherwise on purpose.
4. This Mac compiles one Swift build at a time: at most 5 agents, two of them compiling Swift. Slow suites on GitHub, once per joined group.
5. Nobody's GPL code but ours in `apps/ios` or what it links, not even translated.
6. An agent that didn't draw or write it checks every screen and every change to alerts before the owner sees it.
7. `yes` in the feature list only after its section of `docs/FEATURES.md` was walked on the iPhone.
8. Before anything lands on `next`: tell the release session.

## What is asked of the owner, and when

| When | What |
|---|---|
| Before step 0 on the phone | Sign in to Apple once (ids, App Group), with the Mac's profiles renewed in the same go |
| Step 1 | A free Cloudflare account; the push key; the text to Apple for Critical Alerts, read before it is sent; the iPhone where it may ring for three nights |
| Step 2 | Abbott's certificate and key: keep it as a written exception (recommended) or not; legal advice; a sensor for the iPhone |
| Step 3 | A watch paired with the test iPhone, which erases the watch first |
| Step 4 | The medical device statement; France's form |

## What can still change it

A gate that fails (K1 to K6) · Apple's push late at night (step 1) · Apple's or Abbott's objection (step 2) · watchOS dropping the sensor (step 3). Each step before is worth having without the next.
