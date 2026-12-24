# 59 — Sukrara on iPhone and Apple Watch: the plan

*2026-12-24 · nothing of this is on `next` · research in [60 sensors](60-apple-sensors.md), [61 places](61-apple-surfaces.md),
[62 background, alerts, followers, publishing](62-apple-background.md), [63 shared code](63-shared-code.md),
[64 feature parity](64-feature-parity.md). This page decides and orders; the reasons and links are there.*

**The goal** (the owner, 2026-12-24): feature parity with Android that uses what only Apple has, a watch app that does what
the Garmin ones do, and a foundation where no app forgets a feature and the logic isn't written in unrelated ways.

## In one page

1. **The iPhone and the watch use the Mac's Swift.** Card, alert rules, sharing and models already build for both; 733 of 735 tests
   passed on an iPhone simulator, the other two were about Mac-only ids. No Kotlin or Rust on Apple.
2. **Three things keep the apps equal, and each catches another mistake**: shared code (Mac = iPhone = watch), shared
   timelines and fixtures that every app runs (Swift = Kotlin = C#), and a list of every feature × app with a check.
3. **The follower's iPhone app comes first, the wearer's right behind it.** The Mac already is a follower, so most of it exists,
   and it proves the hardest promise early: a *Very low* that wakes somebody.
4. **A follower's iPhone needs a small push relay of ours.** Nothing else rings a locked iPhone in seconds. It can't read
   anything and stores nothing, but "no server" stops being true to the letter. The owner decides (Q1).
5. **The iPhone reads the Libre 3 itself. The watch can too**, and the connection can move both ways, dependably only during
   a workout. Under water nothing arrives; at the wall it does.
6. **A foundation is laid first, by few agents in order; then many work in parallel**, each in its own folder with its own contract.
7. **What could sink the plan is tested first on a real iPhone**, with throwaway apps, while the foundation is being laid.

## Decisions

Numbers are stable. **R** = recommended.

### Needed from the owner

| | Question | Options | Needed before |
|---|---|---|---|
| **Q1** | Does Sukrara run a push relay for followers on an iPhone? | **R: yes**, one small Cloudflare Worker, no accounts, nothing stored, end-to-end encrypted; free at our size. It's the only way that wakes a parent at night. README, website and privacy page change · no: a follower's iPhone shows glucose when open or near, and rings late or never | the alerts of milestone 1 |
| **Q2** | Reading a Libre 3 needs Abbott's app certificate and private key. Android does it today, though docs/23 rule 2 forbids it and refuses the Dexcom G7 for it. Keep it? | **R: yes, as a written exception** ("only where nothing else reads your own sensor directly"), with legal advice before the App Store · hold the rule: no Libre 3 on iPhone and watch, and Android's goes too | milestone 2 |
| **Q3** | Which iPhone app first? | **R: the follower's**, the wearer's right behind · the wearer's first: the owner's own use sooner, but it waits for Q2, a sensor and nights of testing | work after the foundation |
| **Q4** | One listing with the Mac app? | **R: yes**, same id `app.mauri.sukrara` (as the simulator app has): one page, one privacy label, links work. **It can't be undone** once approved ([Apple](https://developer.apple.com/help/app-store-connect/create-an-app-record/add-platforms/)) · a separate id | Q5 |
| **Q5** | Ask Apple for Critical Alerts now, iPhone and watch? | **R: yes**: free, takes days to months, and belongs to the id. AlarmKit is the first way to ring, this is the second · after seeing AlarmKit on a device | now |
| **Q6** | Does a forgotten feature block a change, or only remind? | **R: block**; one line answers it. Reminders are what we had · remind | the foundation |
| **Q7** | New alert expectations: four scenarios (A–D), and the list of rings due when nothing new arrives | **R: yes to both.** They describe today's rules, change none, and an iPhone can't ring *No data* without the second | the foundation |

### Taken as recommended unless the owner objects

| | Decision | Why |
|---|---|---|
| D1 | TestFlight, then the App Store; AltStore PAL only if Apple refuses | Two apps like ours passed this autumn |
| D2 | iOS 26.1 and watchOS 26 or newer | Alarms through silent mode need AlarmKit |
| D3 | The watch reads the sensor in a workout or swim started in Sukrara; all day only after a test | The only mode with a guaranteed running time |
| D4 | Cloud sources are offered on iPhone, and say that alerts can come late | iOS has no steady polling; the silent audio trick gets refused |
| D5 | The Live Activity is renewed by opening the app, our buttons and an optional automation; tested: scheduled ahead | No server for it |
| D6 | Left out: glucose in a contact's photo, on the app icon's badge and in a control | None can show its age; the photo may put glucose in iCloud |
| D7 | The watch app opens on a plain page; Sukrara Aura as a page comes later, with its own design round | A rectangle isn't Garmin's circle |
| D8 | An app-store permission is added to our GPL licence now | Easy with one copyright holder, hard later |
| D9 | #182 is closed: no Kotlin Multiplatform on Apple | docs/63 §3 |
| D10 | CarPlay app and Apple's private watch Bluetooth permissions: asked for after milestone 1 | Apple will want to see an app |

**Decided:** real iPhones on the latest iOS can be borrowed (the owner, 2026-12-24). The owner wants a Windows app now and left its shape to the two sessions: they
agreed on C# in one process, with its deciding code apart from the UI and tested by the same timelines. docs/63 §4 had recommended a Kotlin process; it needs a trial first.

## How the apps stay equal

| Layer | Holds together | Catches | Doesn't catch |
|---|---|---|---|
| **1. Same code** `packages/swift` | Mac, iPhone, watch | Everything in it: written once | What each app does around it |
| **2. Same cases** `contracts/`, run through each app's **runtime**, not only its engine | Swift, Kotlin, C#; Garmin for its payload | Another answer to the same case. 9 of 23 past differences came from around the engine | A case nobody wrote |
| **3. Same list** `contracts/features/features.json` + check | All six | A feature or change nobody answered for on another app | A `yes` that isn't true: QA walks do |

- A new rule lands with its case first, then in Kotlin, Swift and C#. A new feature adds one line to the list.
- Texts: Android's `strings.xml` is the source, a generator writes the iPhone's catalogue. 50 texts already differ in Spanish today.
- `packages/swift` has no screens. Settings, alert decisions and sources in an app folder are a mistake: they go in `SukraraRuntime`.

## The order

```
now ──► P  proofs on a real iPhone (throwaway apps) ───────────────┐ change the plan if one fails
now ──► D  design round: drawings to choose from ───────────┐      │
        F1 ► F2 ► F3 ► F4 ► F5  foundation, few agents      ▼      ▼
                               └──► S1…S12 in parallel ──► M1 follower ► M2 wearer ► M3 watch ► M4 parity
```

### P. Proofs, first (one agent, one iPhone, throwaway apps outside the repo)

| | Question | If it fails |
|---|---|---|
| P1 | Encrypted push → extension → alarm: seconds, locked, app swiped away, Sleep focus, a whole night | Milestone 1's promise changes; Critical Alerts decide |
| P2 | Memory of that extension with our alert rules and decryption (about 24 MB allowed) | A smaller extension that rings first and judges later |
| P3 | A planned *No data* alarm rings with the app dead, and after a restart before the first unlock | The setup says it can't |
| P4 | A night with a Libre 3 on the iPhone: gaps, reconnections, battery | Milestone 2 waits for the fix |
| P5 | The watch keeps the connection after leaving and coming back six times | The swim idea changes (docs/60 §5) |
| P6 | A Live Activity scheduled ahead takes over from the old one at night | D5 without it |

P1 to P3 need any iPhone and our developer account; **P1 also needs Q1**. P4 needs a sensor and Q2. P5 needs an iPhone that can stay paired with one of the
owner's watches: moving a watch to another iPhone erases it.

### F. Foundation (in this order, one agent on shared files at a time)

| | What | Done when |
|---|---|---|
| **F1** | **Platforms as a list** in every registry and in `tools/check`: iPhone, watch and Windows. Join the Windows session's edits with docs/64 *Edits to the existing rules*. Turn on the feature check (Q6) | Both sessions' checks pass on one commit; `features.py` counts six apps |
| **F2** | **Move the four Swift packages** to `packages/swift`: first a commit that only moves, then the paths, then the spike's iOS edits. At a quiet moment: branches with Mac changes (`dexcom-mac`, `mac-sound`, `clock-doses`, `same-person`) land first. Tell the Windows session before | Mac tests pass; the package's tests run on an iPhone simulator; CI builds both |
| **F3** | **Contracts** (list below) | Android, Mac and Windows run them |
| **F4** | **`SukraraRuntime`**: what decides in the Mac's `AppModel` and `AlertController`, behind protocols for clock, stores and notifications. High care: it is the alerts' path | The Mac behaves as before; every timeline passes through the runtime, restarts included; reviewed by an agent that didn't write it |
| **F5** | **`apps/ios`** from the spike: app, widget, notification extension, watch app, watch widget; settings from the schema; text generator; picture tests; `install.sh iphone`; CI job; checks for hard-coded texts, greyed controls and debug values over the new folders | An empty app with every target installs on an iPhone, and every check knows it |

**F3, the contracts to add** (details in docs/63 §6 and docs/60 §7):

| | Contract | For |
|---|---|---|
| C1 | Runtime timelines: new steps for a source change, a late batch and the first reading after a restart | All. The most frequent cause of past differences |
| C2 | The plan: rings due, and when, if nothing new arrives | iPhone; useful to Android and Windows |
| C3 | Texts from one source; the 50 Spanish differences settled with GLOSSARY.md | iPhone, then Mac |
| C4 | One rounding rule for exact halves. Today 0.25 u reads 0.3 on Android and 0.2 on the Mac | All |
| C5 | Scenarios A–D, run on Android and Mac first | All |
| C6 | `PROTOCOL-v2`: the version in four rules (says 4, is 5); a Bluetooth device name for Windows; push as a third transport (after Q1) | All |
| C7 | Libre 3 exchange with made-up keys, the three receiver ID forms, moving the connection as a state machine | Milestones 2 and 3 |
| C8 | Uploads as recorded requests; the wearer's sharing decisions; the watch payload | Milestones 2 and 3 |

C1, C2, C4 and C5 come before F4. The rest can wait for the work that needs it.

### D. Design round (from now, no code)

Drawn options for: home, the Live Activity in each form, the alert, the setup, the watch's pages. They look like iOS, not like Android's
Material, with the same words, icons and card. An agent that didn't draw them checks them against the owner's UI checklist before the owner chooses.

### S. Work in parallel (after F5)

| | Work | Its folder | Starts from | Milestone |
|---|---|---|---|---|
| **S1** | Ringing: alarms, notifications with answers, planned *No data*, *Alert reliability* | `apps/ios/App/Alerts` | `SukraraRuntime`, C2, P1–P3 | 1 |
| **S2** | Push: the relay, Android's and the iPhone's sending, the extension, *not reached since* for the wearer | `services/push`, `apps/ios/Notifications`, Android `:share` | C6, docs/62 §3 | 1 |
| **S3** | Live Activity and widgets | `apps/ios/Widget` | `SukraraGraph`, docs/61 | 1 |
| **S4** | Home, log, treatment form, report | `apps/ios/App/Home`, `Log`, `Report` | the Mac's models | 1 |
| **S5** | Setup, settings, source page | `apps/ios/App/Settings`, `Setup` | the schema, docs/SETTINGS.md | 1 |
| **S6** | `SukraraSensor`: Libre 3, then the G7 beside its app. From MIT sources, never from Juggluco or xDrip+ | `packages/swift/…/SukraraSensor` | C7, simulated sensors, P4 | 2 |
| **S7** | Sharing as the wearer, Bluetooth nearby | `packages/swift/…/SukraraShare` | C8 | 2 |
| **S8** | Uploads, Apple Health, then history import | `packages/swift/…/SukraraShare/Upload` | C8 | 2 |
| **S9** | Insulin pens | `packages/swift/…/SukraraPens` | `contracts/pens` | 2 |
| **S10** | Watch app, complications, logging | `apps/ios/Watch`, `WatchWidget` | C8, docs/61 §3 | 3 |
| **S11** | The watch reads the sensor; workout and swim | `apps/ios/Watch/Sensor` | S6, C7, P5 | 3 |
| **S12** | Siri, controls, Action button, Focus | `apps/ios/App/Intents` | S1, S4 | 4 |

S6 to S9 are pure packages with simulated devices, so they can start right after F2 and their contract.

**One integrator** owns `SukraraRuntime`, `contracts/`, the registries and the project's settings. Others ask for a change there; they don't make it.

### Milestones

| | Who can use it | Done when |
|---|---|---|
| **M1** Follower | The family, on TestFlight, following an Android or an iPhone | S1–S5. A week with a real follower: every *Very low* rang, no false *No data*, every state has a way out |
| **M2** Wearer | Somebody with a Libre 3 and only an iPhone | S6–S9. Seven nights beside Android or a meter; the checklist finds what would keep an alarm silent |
| **M3** Watch | Both, with a Series 6 or newer | S10–S11. The Garmin list answered line by line; the move survives each failure of docs/60 §4.2; a real swim |
| **M4** Parity | Everybody, App Store | `features.py gaps iphone` has no silent line and the platform is `out`; legal advice in; review video recorded on a real iPhone |

## Rules for the agents that build it

1. Read this page, your row's documents and `CLAUDE.md`. Not the five reports in full.
2. Your own folder and branch. A need outside it goes to the integrator, in one paragraph.
3. The case first, then the code. A rule that differs from Android is a bug, unless the list says it on purpose.
4. **This Mac compiles one Swift build at a time, and CI has one Mac runner.** At most 4 or 5 agents, and no more than two of them on Swift; the
   others on the push relay, Android's side, contracts, texts or design. While writing: only your package's tests (`swift test --filter`).
   Full suites once, when the group is joined.
5. Simulators: one at a time, shut down after. Never the owner's devices, except the agent of P and of a milestone's walk.
6. GPL code by others never enters `apps/ios` or `packages/swift`, not even translated.
7. No screen reaches the owner before an agent that didn't draw it has checked it.
8. A feature is `yes` in the list only after its section of `docs/FEATURES.md` was walked on an iPhone.

## The starting point

| Where | What | State |
|---|---|---|
| branch `ios-foundation` | This page, 60–64, the feature list (123 features, iPhone and watch filled in as proposals), its check | Check only prints notes |
| branch `ios-spike` | The four packages building for iOS and watchOS; `apps/ios` with the real card, a widget and the Dynamic Island | 1,371 Mac tests pass; merges with `next` without conflicts (24 December). Never ran on a device |
| `~/sukrara-backups/ios-foundation/` | `CONTRACT-GAPS.md` (scenarios A–D and the rest), `WINDOWS.md`, `parity/land.py`, the extension sketch, crypto proof, screenshots | Outside the repo |

**First hour of the next session:** read this page · take the owner's answers to Q1–Q7 · ask *Sukrara Windows app build* for its shared-file commit ·
start F1, P and D together. The switch for the feature check goes on with `land.py`, after reading its 12 `not-…` answers.

## Found on the way (not part of this plan)

- **Mac App Store**: from early 2027 an update needs a declared medical device status (#186).
- **Android**: a sensor started by the newest *Libre by Abbott* uses a receiver ID that Sukrara doesn't know; the sensor offers missed minutes that
  Sukrara doesn't read; Juggluco's C could go (docs/60).
- **Mac**: the alert timelines run through its engine only, not through what surrounds it (C1, F4).
- **Mac**: the 31 *on purpose* reasons in the feature list are an agent's wording: the owner reads them once.
- `python3 tools/settings/gen.py --help` writes files instead of helping.

## What this plan doesn't know

- Nothing ran on a real iPhone or watch. P1 to P6 are there for that; docs/60 to 62 list the smaller tests.
- How long Apple takes for Critical Alerts, and whether review accepts the Libre 3 from us as it did from FLwatch.
- Whether Abbott objects. Nobody we found has asked in public.
