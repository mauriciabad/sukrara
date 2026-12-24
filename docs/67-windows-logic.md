# 67 — Windows: how the windows and the logic talk

*2026-12-24 · interface, **version 1, final**: both sides are written to it, and a change from here on is version 2 · from the Windows app's `AppModel` (what its windows really read and ask) and the
probe's messages (branch `windows-kotlin-probe`, `Main.kt`, `ToastPresenter.kt`) · becomes the schema both sides test*

**Decided 2026-12-24** (the iOS session, whom the owner let decide): the logic of Sukrara for Windows is Android's Kotlin, in a small
Java process that the C# app starts and guards. The C# logic stays committed as the way back until three things hold: the
rules for a PC that sleeps, a night on a real PC, and the card. This page is only about what crosses between the two.

## Who does what

| The logic (`logic\`, Kotlin) | The windows (`Sukrara.exe`, C#) |
|---|---|
| Asks the sources, follows the phone, sends to it | Hears Windows: sleep, waking, clock, zone, network, sign-out |
| Decides **whether** something rings, repeats, is muted, is over | Rings it: notification, sound, words; says whether it was heard |
| Keeps readings, treatments, pump, link, passwords, the alerts' state | Keeps the settings' file and Windows' own (taskbar, start with Windows) |
| Works out the trend, the pump's state, why there is no value | Draws the card (until condition 3), says everything in English or Spanish |
| Says when *No data* would ring next | Leaves the notice with Windows for that moment (`LastWord`) |

**Facts cross, not words.** The logic says `kind: low, treated: 2`; the window writes "Low glucose · eat more", as
`contracts/alerts/copy.json` has it, in the PC's language and with "this PC". (The probe sent finished texts, with Android's words.)

## The pipe

- The logic is a child of `Sukrara.exe`, in a job object that ends it with its parent. Its input and output are the pipe; nothing
  listens on the network. Its error output is its log, a line each, never a glucose value, a name, a password or a key.
- One JSON object a line, UTF-8. `m` = the message. Times are whole seconds since 1970, glucose is mg/dL, insulin units, enums by
  their names in `contracts/`. A field nobody knows is ignored; a message nobody knows is answered `failed`.
- **A question has `q`** (a number, the asker's own count) and gets exactly one answer with the same `q`: `ok` (with what was asked
  for) or `failed` with `why`, a word for the program (`not_stored`, `not_allowed`, `offline`, `refused`…), never a sentence.
- **A state is always whole**: `glucose`, `alerts`, `link`… replace what the window had of them. Only `readings` adds.
- Neither side waits for the other to read. The logic queues up to 1,000 lines and then ends: a window that stopped reading is dead.
- The version is one number for both. They ship in one folder and are swapped together (docs/66), so they must be equal: another
  version means a broken installation, and the window says that instead of going on.

## A run

```
window → {"m":"start","v":1,"data":"C:\\…\\Sukrara\\logic","language":"es","zone":"Europe/Madrid","settings":{…},"online":true}
logic  → {"m":"hello","v":1,"build":"0915c7c9"}
logic  → {"m":"beat","starting":"readings"}        every 5 s until ready
logic  → …every state once…
logic  → {"m":"ready"}
logic  → {"m":"beat","ran":1798135200}            every 5 s
window → {"m":"quit","q":9}   logic → {"m":"ok","q":9}   and it ends
```

- Before `ready` the window says *Starting…*, never *No data*, and draws nothing of the last run as if it were now's.
- **A slow start isn't a hang, and a hang isn't a slow start.** `hello` comes within 10 s of `start`, before any file is read. From
  then on a `beat` every 5 s, from the start's own work, says what it does (`files`, `readings`, `alerts`); it stops when that work
  stops. 15 s without a line is a hang, as later. **`ready` never waits for a network**, a sign-in or a first reading: only for what is
  on the disk. Not ready after 2 min, however it beats: ended and started again, counted as a failure. From 20 s on the panel says
  that nobody is alerting yet. The notice left with Windows by the last run stays until `ready` and the first `plan`.
- `beat` comes from **the loop that runs the alert rules**: every 5 s it takes the rules' turn, runs them when something is due or a
  minute after the last time, and only then beats. `ran` is when they last ran, never older than about 65 s awake. A thread of its
  own would go on beating over rules that hang.
- `quit`: 2 s to save. `ends` (Windows ends the session): the same in 1 s, and the window doesn't wait for more. After either the
  logic rings nothing.
- The pipe closed = the parent is gone: the logic saves and ends at once.

### When one of them dies

| | What happens |
|---|---|
| The logic ends, no `beat` for 15 s **awake**, or a `ran` older than 90 s awake | The window ends it whole and starts it again: after 1 s, 10 s, 1 min, 5 min in a row (`RestartRule`) |
| Three times in 10 min | The window rings itself: *Sukrara stopped watching*, and goes on trying |
| The window dies | The job object ends the logic; `Sukrara.Restart` opens Sukrara again |
| Both, or the PC's files are broken | The notice left with Windows shows: *Sukrara may have stopped* |
| A saved file of the logic is damaged | It sets the file aside, sends `{"m":"damaged","what":"treatments"}` and goes on; the window tells the person |

**A ring counts as rung only once it was heard**, and only then goes to the disk. Saved before, a crash in between would lose the
alarm. So after a start of either side a `ring` with a sound may come again, **only when the logic never got `rang` for it**: nobody can
know that it was heard, and it is played. One that was heard comes back with `sound: false`, an alarm too: a restart never rings (SPEC; the
owner, 2026-12-24).

## From the logic: states

Each once before `ready`, then whenever it changes.

| `m` | What it has | For |
|---|---|---|
| `glucose` | `reading` {`t`, `mgdl`, `flag`: lo/hi, `rate`, `band` (-3 … 3, as in `contracts/trend`), `from`}; `whose` (yours / theirs) and `name`; `stale` (s); `start` (when monitoring began); `answered` (the source's last answer **in this run**, null = none yet); `awaits`; `ownLog`; `someoneElse`; `pumpArrows` (the readings bring a pump's own arrow, #289) | Tray, glance, panel; whether an update's notice may go (docs/66) |
| `why` | Why there is no value, as facts, by the names of `contracts/sources`: `state` (`live` = nothing to say), `problem`, `since`, `until`, `clockBehind` (min), `update` (this / wearer), `wearer` (which side of theirs is quiet). The window's table (`NoDataReason`, `NoDataText`) makes the sentence and what can be done. Alerting over the last readings is `link.keysUnreadable` with readings there | The panel's first line, tooltip, Home |
| `readings` | `history` (a number that changes when what was sent before no longer holds), `list` [[`t`, `mgdl`, `rate`, `band`]…] oldest first. Before `ready` always the last 14 days, in lines of 2,000; the older ones, up to 90 days, behind it. Older than 31 days `rate` and `band` are null | Chart, report |
| `sensor` | `kind`, `id`, `start`, `end`, `warmUntil`, `says` (asked / holds), `ended`, `manual` | Card, notices |
| `pump` | `PumpState` as in `contracts/pump`: source, status, active insulin, doses, slots, intervals, modes, parts, alarms, boluses, `attached` | Card, Pump page |
| `treatments` | `entries` (contracts/treatments), `deliveries` {id: state}, `canWrite`, `pulled`, `fromPump`, `tokenOnlyReads` | Treatments, card |
| `alerts` | `active` {group: `kind`, `firedAt`, `n`}; `quiets`, one a quiet alert or side: **the `kind` it quiets** (an active alert is quiet when its own kind is named here or everything is muted, so a very low that rings beside a quiet low is never taken for quiet), `on`, `reason` (`treatment` + `what`, `at`, `until`; `muted` + `until`; `falling_back` / `rising_back` + `minutes`; null = only *Repeat less*), `relax`, `canRelax`; `muteAllUntil` (0 = off, null = until turned off), `lifted`, `nightUntil`, `mirroring`, `rules` (the settings in force, SPEC §3's JSON) | Panel, pills, menus, Settings › Alerts |
| `link` | `state` (following, requested + `code` + `pairing`, joining, declined, revoked, broken…), `name`, `me`, `canWrite`, `path` (nearby / internet / offline, `site`), `held`, `heldSince`, `keysUnreadable` | Follow, Settings › Source, leaving |
| `wearer` | The settings the wearer's phone shares, by schema id | *Settings from*, everything mirrored |
| `sources` | `chosen` {`person`, `kind`}: whose glucose and where from, as the logic keeps it, null = not answered. One a source: `kind`, `account` (as shown, never the password), `state`, `people` to choose from, `last` | Settings › Source |
| `flow` | What the map of the glucose's way needs (`contracts/sources` flow cases) | Settings › Source, lists |
| `plan` | `noData`: **when *No data* would ring if nothing new came** and nobody answered; null = never (off, muted for good, nothing read) | `LastWord` |

`plan` isn't the rules' next look: it is the engine run ahead on a copy, night, mutes and the time to answer after a sleep included
(C#: `LastWord.NextNoData`). The window leaves its notice 2 minutes after it, takes it away when
the PC goes to sleep, and puts it back with the first `plan`, `awake` or minute that it runs on after that.

## Rings

```
logic  → {"m":"ring","q":31,"id":"5f…","slot":"level","kind":"low","side":"low","sound":true,"alarm":false,"escalated":false,"treated":1,
          "n":2,"at":1798135200,"threshold":70,"reading":{"t":…,"mgdl":62,"rate":-1.2,"band":-1},"who":null,"relaxed":0,"canRelax":true,"because":null}
window → {"m":"rang","q":31,"id":"5f…","heard":"sukrara"}
```

- `slot` is the place on screen: one notification a slot (`level`, `rate`, `no_data`; `pump_stopped`, `pump_blocked`… by
  `PumpAlertKind`'s names; `sensor_ended` with `sure`; `high_check`). A new `ring` of a slot takes the old one's place. `side` is null
  for a pump's and for `sensor_ended`.
- `sound: false` shows or changes it without a sound: a new value while it is up, a start, an answer. It has no `q` and no `rang`.
- **Every ring with a sound is a question** (`q`), answered within 3 s, every time: the same `id` rings again when nobody heard it.
  `rang` overtakes everything: it never waits behind an answer, and the logic takes it at once, for a `mute` may wait for the ring.
  `heard` = `sukrara` (its own sound), `windows` (Windows' instead), or `nobody`,
  which alone has a `why` (`notifications_off`, `no_device`, `muted`, `error`). No answer counts as `nobody`. What the rules do then is theirs:
  they try again every minute for up to 15, until it is heard or a person has `opened` Sukrara. `high_check` is answered like the
  others, but the logic doesn't wait for it or try it again.
- `{"m":"clear","slot":"level"}`: it is over; the sound stops, the notification goes.
- `{"m":"muted","side":"low","until":…}` / `{"m":"muted","side":"low","until":null}`: the note that says so, and its end. While a wearer's
  alerts are mirrored, only the mirror's own mute ends it (#385).
- `because`, for *No data* only: why none comes when it is no error, as `contracts/alerts/copy.json` `why` has it: `{"what":"maintenance",
  "until":…}`, `{"what":"update","who":"this"}` (or `wearer`), `{"what":"wearer","side":"phone"}` (or the source of theirs that is quiet, by
  `contracts/sources/status.json`). `two_apps` is a phone's and never comes. One the window doesn't know changes no word.
- *Send test alert* is the window's alone: nothing of it crosses.
- What the person does is a message like any other (below); the window stops the sound **first**, whatever the logic says.
- The window puts back by itself what Windows takes away when a button is used: it still has the last `ring` of the slot.

After a start the logic sends `clear` for each of a pump's slots, `sensor_ended` and `high_check` that isn't up, before `ready`: for those the
window can't tell by `alerts.active` that they ended meanwhile.

## The phone nearby

Bluetooth is the way to the wearer's phone without internet (contracts/protocol "Bluetooth link"). Windows' radio is a WinRT API, so **the
window finds a phone, connects and moves frames** (`NearbyRadio`), one phone at a time; **the logic knows what they mean**: cutting and joining
them, greeting, whose phone it is, what to send again, when a silence is too long. `phone` is the address it has now: it names a connection,
nobody. None of these has a `q`.

| | |
|---|---|
| logic → `radio` | `on`: look for phones, or stop. Off until it is said, and again whenever the logic starts |
| logic → `send` | `phone`, `frame` (base64): one frame, written after those before it |
| logic → `leave` | `phone`, `for` (s): another person's; avoided for so long |
| window → `nearby` | `state`: `searching`, `off`, `refused` (Windows doesn't let Sukrara), `missing` (this PC has none); `open` with `phone` and `mtu`: connected and listening; `closed` with `phone` |
| window → `frame` | `phone`, `frame` |
| window → `wrote` | `phone`, `ok`: the oldest `send` not answered yet. After `closed` none is answered |

The window avoids a phone that doesn't connect within 25 s, or isn't a share link, for 60 s, and looks again 3 s after a disconnection.

## From the window

Every one has `q` and is answered.

| `m` | Fields |
|---|---|
| `mute` / `unmute` / `remindLess` / `remindAsUsual` | `side`; `mute` with `minutes` |
| `muteAll` / `unmuteAll` | `until`, null = until turned off |
| `seen` | `slot`, `id`: dismissed, clicked away or opened: it stays away until its next ring |
| `log` | `entry` (contracts/treatments): new, changed or deleted. `ok` = it **is in the log** on the disk |
| `choose` | `person` (yours / theirs), `kind`, `same` (still the same person: the history stays) |
| `signIn` | `kind`, `account`, `password`, `region`; answered `ok`, or `failed` + `why`: `refused`, `offline`, `unreachable`, `terms`, `rateLimited`, `noOne` (nobody shares with this account), `stopped`, `maintenance` |
| `signInPage` | `kind` → `ok` with `url`, `redirect`: for a source that signs in on its own web page (MiniMed). The logic makes the address and keeps the secret part of it (PKCE); the window opens the page and catches the address it ends at. Then `signIn` with `kind` and `redirectedTo`, nothing else. The person closed the page: no second message |
| `signOut`, `retry` | `kind` |
| `patient` | `kind`, `id`: whom of the account |
| `site` | `url`, `token`, `treatments` (both ways / read only) |
| `invite` | `link` → `ok` with `by`, `scope`, `expires`, `version`; `failed` + `why` (`used`, `expired`, `version`…) |
| `join` / `leave` / `profile` | `name`, `avatar` / `keep` (the history) / `name`, `avatar` |
| `pumpIs` | `asked`, `same`: the answer to *Is this Ana's pump?* |
| `stored` | `since` → `ok` with `list`: every stored reading, for the export |
| `set` | `settings` {schema id: value}: changed ones. No answer needed: it can't fail |
| `opened` | **A person** opened the panel or the window (a click, a key), never when Windows or Sukrara brings it to the front. It only ends the tries of a ring nobody heard, so it doesn't ring for what they are looking at. It answers no alert and quiets nothing: the next repeat rings as set |
| `sleeps` | Answered when saved, 1 s at most. **It holds nothing back**: a sleep that Windows calls off, or an `awake` that never comes, must not silence anything. What is quiet after waking the rules know by themselves (SPEC §1) |
| `awake` | `online`: ask the sources, then look (SPEC §1). How long it slept the logic measures by itself, since a timer that was due may run before this comes; `slept` only in `--test` |
| `clock` | Nothing: the clock was set, look again |
| `zone` | `id`, an IANA name (Windows' own are translated by the window): night is where the PC is now |
| `network` | `online`, `again` (another network, or back) |
| `report` | → `ok` with `text`: the logic's part of *Copy report*, without values or names |

A password crosses once, in `signIn` or `site`. Neither side writes that line to a log, and the logic keeps it with DPAPI.

## Settings

**The window owns the file** (`settings.json`, which comes back from its copy after damage). It is there before the logic is, and with
the logic gone the taskbar, theme and language still need it. `start` carries all of them by schema id
(`contracts/settings/settings.json`, the `windows` column), `set` the changes. The logic keeps no settings of its own.

- **The alert settings cross as one value**, `alerts`: the JSON of SPEC §3, not its rows.
- **`source.*` are no settings here.** Whose glucose, from where, which account and patient change only by `choose`, `signIn`, `patient`
  and `site`; the logic keeps them and says them in `sources`.
- *Settings from* is the window's: it sets it when a `join` or a `leave` was answered `ok`.

In the Kotlin this is one seam: `FollowerSettingsBridge.own` over a map filled by `start` and `set`, instead of a file.

## Tests

1. **Every message once**: `contracts/windows/logic.json` (to be written from this page): each message as an example. Both sides read
   each one into their own types and write it back equal. A field added on one side alone fails there.
2. **The timelines through the pipe**: `logic --test` takes the time from `{"m":"time","t":…}` instead of the clock, and the window's
   side runs the timelines of `contracts/alerts/scenarios` over a real process: what rings, what is heard, and again with the rules
   started anew after each instant. C# has the driver (`Sukrara.Testing/Scenario*.cs`, over its real notifier). Only with `--test`:
   - `given` {`device`: computer / mirror / phone} first: whose rules the timeline is about. Then `given` with one of `reading`, `doses`,
     `sensor`, `source`, `event`: the engine's inputs, one to one.
   - `again`: the rules start anew from the disk in the same process, so thousands of instants take seconds. A process that really ends
     is tested now and then too.
   - `did` {`back`, `events`, `next`} before each `ok`: what a driver needs and no ring tells. `awake` has `slept`.
3. **Sleep**: the ten proposed timelines, with `sleeps` and `awake`.
4. **The guard**: a logic that hangs, ends, answers no `quit`, writes half a line, beats without running the rules.
5. **A night on a real PC** (condition 2), by hand.

## Against the probe's list

- **The same, renamed or widened**: `state` → `glucose`, `why`, `alerts`…; `plan`; `ring`, `clear`, `muted`, `rang` (now by `id`, with
  how it was heard); `mute`… by `side`, not by `kind`; `awake` with how long; `set`; `invite`, `join`, `leave`, `signIn`.
- **New**: `start` over the pipe (the probe: arguments); `q`; `ran` in `beat`; `sleeps`, `clock`, `zone`; `seen` with the ring's `id`;
  `why`; `readings` for chart and report; `log` and deliveries; `sources`; `flow`; `pumpIs`; `stored`; `report`; `damaged`; `opened`, which reads nothing again: every state is there already.
- **Not in version 1**: `draw` / `frame` (condition 3: they come as version 2 if the card moves), `ping`, `gc` (tests only).

## Open

- **How long the first 14 days take** from the database at a reading a minute: not measured.
- **LibreView's maintenance a day ahead** (*LibreView maintenance today, 22:00–23:00*, as the Mac says it): version 1 knows only the end of one
  that has begun.
- `answered` comes from LibreLinkUp and a followed Sukrara first; null from the others until theirs is written, and null means *No data*
  rings, the safe side.
- `plan` says nothing of a low that is up and would ring again. If both processes die during one, the notice left with Windows is about
  *No data*, some 22 minutes after the last reading.

## Settled

- The engine's run ahead, the beat's loop and the sleep rules are new Kotlin, in Android's alert module.
- **Bluetooth from the phone** ("nearby"): the radio stays in the C# and its frames cross as they are ([above](#the-phone-nearby)); agreed with the
  Kotlin side 2026-12-24, which has the rest once for Windows and the iPhone. Still version 1: a logic that never says `radio` has none.
- **Juggluco on this network**: not on Windows in version 1. It comes before the first release (the owner wants the full feature set), written
  in Kotlin, once.
- **The rule *Windows is the Mac's twin*** (CLAUDE.md) becomes: Windows' logic is Android's Kotlin, what the C# keeps is its windows, and
  the check `twins` guards only what is still ported. It changes in one step with the iPhone's shared files.
- **"Your glucose" on a PC runs with a PC's rules**, not as the wearer's phone: carbs never quiet a very low there, as on the Mac. In
  `--test` the driver says which device a timeline is about.
- **The rules for a computer that sleeps** go into Android's alert module, off for a phone that reads its own sensor. The owner has said
  yes to the ten timelines (2026-12-24, through the iOS session): they come to `contracts/` with the shared step.
- **Added after "final"** (2026-12-24, both sides; nothing older reads otherwise, so it is still version 1): `signInPage`.

## In Sukrara

**The C# side is built** (2026-12-24, `apps/windows/src/Sukrara.App/Logic`), over a stand-in for the logic; the Kotlin side is written from this
page and [`contracts/windows/logic.json`](../contracts/windows/logic.json). Nothing changes for a person until a logic is installed beside the app
(`logic\`): until then the app says that this version can't read glucose yet.

| | |
|---|---|
| `FromLogic`, `ToLogic`, `LogicJson` | the messages and their lines |
| `LogicProcess`, `ProcessJob` | one run: the process in its job, the pipe on threads of its own, the answers it owes |
| `LogicGuard` | the times of *A run*, and *When one of them dies* |
| `LogicModel`, `LogicWhy`, `LogicAlerts`, `LogicHistory`, `LogicSettings` | the states as `AppModel` says them, what it asks, the settings |
| `LogicRings` | *Rings*: through the `Notifier`, each answered with who was heard |
| `NearbyRadio`, `WindowsBluetooth` (`Nearby/`) | *The phone nearby*: the rules of finding and leaving, over fakes in the tests; Windows' Bluetooth itself, never tried with a phone yet |

What the page leaves open and how it was taken is said at the top of `logic.json`. Its command is one constant (`LogicCommand`).

**Added** to what the page asks: a line of the process that can't be read is logged by its name, never its text, and one with a `q` is answered
`failed`; a logic that lives but doesn't read (a line waits 15 s) is ended like one that hangs; a time in which Windows paused its programs
counts as asleep, for this process stood still too.
**Discarded**: a last value shown greyed while the logic starts again (it would pass for now's); a second ring for the same series of failures
(the owner: whatever makes Sukrara ring more is asked first).

**Tested** (`tests/Sukrara.App.Tests/Logic*Tests.cs`, the logic a real program at the other end of a real pipe, `tests/Sukrara.LogicStandIn`): every message; the
guard's cases; all the timelines the C# rules know once, a sample with the rules started anew after each instant, and three with the process
killed after each. The driver speaks only the page's messages, so it runs over the Kotlin's `--test` too. **Not tested**: sounds and
notifications of a real Windows, a real sleep, the ten sleep timelines.
