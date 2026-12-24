# 67 — Windows: how the windows and the logic talk

*2026-12-24 · interface, version 1, **accepted by both sides**, nothing built yet: from the Windows app's `AppModel` (what its windows really read and ask) and the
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
window → {"m":"start","v":1,"data":"C:\\…\\Sukrara\\logic","language":"es","zone":"Europe/Madrid","settings":{…},"online":true,"slept":0}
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
- `beat` comes from **the loop that runs the alert rules**, with the time they last ran (`ran`). A thread of its own would go on
  beating over rules that hang.
- `quit`: 2 s to save. `ends` (Windows ends the session): the same in 1 s, and the window doesn't wait for more. After either the
  logic rings nothing.
- The pipe closed = the parent is gone: the logic saves and ends at once.

### When one of them dies

| | What happens |
|---|---|
| The logic ends, or no `beat` for 15 s **awake** | The window ends it whole and starts it again: after 1 s, 10 s, 1 min, 5 min in a row (`RestartRule`) |
| Three times in 10 min | The window rings itself: *Sukrara stopped watching*, and goes on trying |
| The window dies | The job object ends the logic; `Sukrara.Restart` opens Sukrara again |
| Both, or the PC's files are broken | The notice left with Windows shows: *Sukrara may have stopped* |
| A saved file of the logic is damaged | It sets the file aside, sends `{"m":"damaged","what":"treatments"}` and goes on; the window tells the person |

The alerts' state is on the disk before `ring` leaves, so a start neither repeats a ring nor loses one.

## From the logic: states

Each once before `ready`, then whenever it changes.

| `m` | What it has | For |
|---|---|---|
| `glucose` | `reading` {`t`, `mgdl`, `flag`: lo/hi, `rate`, `band`, `from`}; `whose`; `stale` (s); `start` (when the source began, or the PC woke); `answered` (the source's last answer **in this run**, null = none yet); `awaits`; `ownLog`; `someoneElse`; `pumpArrows` (the readings bring a pump's own arrow, #289) | Tray, glance, panel; whether an update's notice may go (docs/66) |
| `why` | Why there is no value: `reason` as `NoDataReason`'s cases with their fields (`waiting_approval`; `libre_link_up` + `wait`; `clock_behind` + `minutes`…), or null; `onLast` (alerting over the last readings); `maintenance` {`from`, `to`} | The panel's first line, tooltip, Home |
| `readings` | `history` (a number that changes when what was sent before no longer holds), `list` [[`t`, `mgdl`, `rate`, `band`]…] oldest first. The first ones: 90 days, in lines of 2,000 | Chart, report |
| `sensor` | `kind`, `id`, `start`, `end`, `warmUntil`, `says` (asked / holds), `ended`, `manual` | Card, notices |
| `pump` | `PumpState` as in `contracts/pump`: source, status, active insulin, doses, slots, intervals, modes, parts, alarms, boluses, `attached` | Card, Pump page |
| `treatments` | `entries` (contracts/treatments), `deliveries` {id: state}, `canWrite`, `pulled`, `fromPump`, `tokenOnlyReads` | Treatments, card |
| `alerts` | `active` {group: kind, quiet, firedAt, n}, `quiets`, `muteAllUntil`, `lifted`, `nightUntil`, `mirroring`, `rules` (the settings in force) | Panel, pills, menus, Settings › Alerts |
| `link` | `state` (following, requested + `code` + `pairing`, joining, declined, revoked, broken…), `name`, `me`, `canWrite`, `path` (nearby / internet / offline, `site`), `held`, `heldSince`, `keysUnreadable` | Follow, Settings › Source, leaving |
| `wearer` | The settings the wearer's phone shares, by schema id | *Settings from*, everything mirrored |
| `sources` | One a source: `kind`, `account` (as shown, never the password), `state`, `people` to choose from, `last` | Settings › Source |
| `flow` | What the map of the glucose's way needs (`contracts/sources` flow cases) | Settings › Source, lists |
| `plan` | `noData`: **when *No data* would ring if nothing new came** and nobody answered; null = never (off, muted for good, nothing read) | `LastWord` |

`plan` isn't the rules' next look: it is the engine run ahead on a copy, night, mutes and the time to answer after a sleep included
(C#: `LastWord.NextNoData`). The window leaves its notice 2 minutes after it.

## Rings

```
logic  → {"m":"ring","id":"5f…","slot":"level","kind":"low","side":"low","sound":true,"alarm":false,"escalated":false,"treated":1,
          "n":2,"at":1798135200,"threshold":70,"reading":{"t":…,"mgdl":62,"rate":-1.2,"band":"down"},"who":null,"relaxed":0,"canRelax":true,"because":null}
window → {"m":"rang","id":"5f…","heard":"sukrara"}
```

- `slot` is the place on screen: one notification a slot (`level`, `rate`, `no_data`, each pump alarm, `sensor_ended`, `high_check`).
  A new `ring` of a slot takes the old one's place.
- `sound: false` shows or changes it without a sound: a new value while it is up, a start, an answer. It needs no `rang`.
- **Every ring with a sound is answered** within 3 s: `heard` = `sukrara` (its own sound), `windows` (Windows' instead), or `nobody`
  with `why` (`notifications_off`, `no_device`, `muted`, `error`). No answer counts as `nobody`. What the rules do then is theirs.
- `{"m":"clear","slot":"level"}`: it is over; the sound stops, the notification goes.
- `{"m":"muted","side":"low","until":…}` / `{"m":"muted","side":"low","until":null}`: the note that says so, and its end. While a wearer's
  alerts are mirrored, only the mirror's own mute ends it (#385).
- `because`, for *No data* only: why none comes when it is no error (`maintenance` + `to`, `version`, `wearer_quiet`): the words change.
- *Send test alert* is the window's alone: nothing of it crosses.
- What the person does is a message like any other (below); the window stops the sound **first**, whatever the logic says.
- The window puts back by itself what Windows takes away when a button is used: it still has the last `ring` of the slot.

## From the window

Every one has `q` and is answered.

| `m` | Fields |
|---|---|
| `mute` / `unmute` / `remindLess` / `remindAsUsual` | `side`; `mute` with `minutes` |
| `muteAll` / `unmuteAll` | `until`, null = until turned off |
| `seen` | `slot`, `id`: dismissed, clicked away or opened: it stays away until its next ring |
| `log` | `entry` (contracts/treatments): new, changed or deleted. `ok` = it **is in the log** on the disk |
| `choose` | `person` (me / theirs), `kind`, `same` (still the same person: the history stays) |
| `signIn` | `kind`, `account`, `password`, `region`; answered `ok`, or `failed` + `why` (`refused`, `offline`, `terms`, `code`…) |
| `signOut`, `retry` | `kind` |
| `patient` | `kind`, `id`: whom of the account |
| `site` | `url`, `token`, `treatments` (both ways / read only) |
| `invite` | `link` → `ok` with `by`, `scope`, `expires`, `version`; `failed` + `why` (`used`, `expired`, `version`…) |
| `join` / `leave` / `profile` | `name`, `avatar` / `keep` (the history) / `name`, `avatar` |
| `pumpIs` | `asked`, `same`: the answer to *Is this Ana's pump?* |
| `stored` | `since` → `ok` with `list`: every stored reading, for the export |
| `set` | `settings` {schema id: value}: changed ones. No answer needed: it can't fail |
| `opened` | The panel or the window opened: read the history again |
| `sleeps` | Answered when saved, 1 s at most. Rings nothing until `awake` |
| `awake` | `slept` (s asleep, by the clock that doesn't stop), `online`: the rules look **after** the source was asked (SPEC §1) |
| `clock` | `back` (s it was set back, 0 = forward or only looked at) |
| `zone` | `id` (IANA): night is where the PC is now |
| `network` | `online`, `again` (another network, or back) |
| `report` | → `ok` with `text`: the logic's part of *Copy report*, without values or names |

A password crosses once, in `signIn` or `site`. Neither side writes that line to a log, and the logic keeps it with DPAPI.

## Settings

**The window owns the file** (`settings.json`, which comes back from its copy after damage). It is there before the logic is, and with
the logic gone the taskbar, theme and language still need it. `start` carries all of them by schema id
(`contracts/settings/settings.json`, the `windows` column), `set` the changes. The logic keeps no settings of its own, and answers
nothing it wasn't told. Two exceptions, sent by the logic as `{"m":"put","settings":{…}}` and stored by the window: what a source
corrects itself (the patient chosen on another device), and *Settings from* when a follow begins or ends.

In the Kotlin this is one seam: `data.settings` over a map filled by `start` and `set`, instead of a file.

## Tests

1. **Every message once**: `contracts/windows/logic.json` (to be written from this page): each message as an example. Both sides read
   each one into their own types and write it back equal. A field added on one side alone fails there.
2. **The timelines through the pipe**: `logic --test` takes the time from `{"m":"time","t":…}` instead of the clock, and the window's
   side runs every timeline of `contracts/alerts/scenarios` over a real process: what rings, what is heard, and again with the
   logic ended after each instant. C# has the driver (`Sukrara.Testing/Scenario*.cs`, over its real notifier).
3. **Sleep**: the ten proposed timelines, with `sleeps` and `awake`.
4. **The guard**: a logic that hangs, ends, answers no `quit`, writes half a line, beats without running the rules.
5. **A night on a real PC** (condition 2), by hand.

## Against the probe's list

- **The same, renamed or widened**: `state` → `glucose`, `why`, `alerts`…; `plan`; `ring`, `clear`, `muted`, `rang` (now by `id`, with
  how it was heard); `mute`… by `side`, not by `kind`; `awake` with how long; `set`; `invite`, `join`, `leave`, `signIn`.
- **New**: `start` over the pipe (the probe: arguments); `q`; `ran` in `beat`; `sleeps`, `clock`, `zone`; `seen` with the ring's `id`;
  `why`; `readings` for chart and report; `log` and deliveries; `sources`; `flow`; `pumpIs`; `stored`; `report`; `damaged`.
- **Not in version 1**: `draw` / `frame` (condition 3: they come as version 2 if the card moves), `ping`, `gc` (tests only).

## Open questions

1. **Settings**: can `FollowerSettingsBridge` take its own settings from a map the window fills? If not, the logic owns the shared ones
   and the window asks for them, and then it needs a copy for when the logic is gone.
2. **Facts, not words**: `AlertPresenter.show` has the `Firing`, so the facts are there. The Kotlin's `AlertCopy` then has no use here.
3. **`plan`**: does the Kotlin engine have a run ahead, or only its next look (`HostAlarm.planned`)? A notice at the next look would
   show while everything is fine.
4. **The beat**: which loop of `AlertRuntime` can send it, so that it stops when the rules hang?
5. **`readings` at a minute's pace for 90 days** are 130,000 rows: is the first load from the database under a second? Else 14 days
   first, and the rest behind it.
6. **What the C# knows and the Kotlin may not**: `answered` in this run, so a sensor that warms up counts as watched (docs/66).

1 to 5 are being answered from the Kotlin's code (branch `windows-logic`).

## Settled

- **Bluetooth from the phone** ("nearby"): Windows' Bluetooth is a WinRT API, so the radio stays in the C# and its frames cross as they
  are (`{"m":"nearby","from":"AB:…","frame":"base64"}`, both ways). Version 2, after the internet path works; until then `path` is
  never `nearby`.
- **Juggluco on this network**: not on Windows in version 1. When it comes, it is written in Kotlin, once.
- **The rule *Windows is the Mac's twin*** (CLAUDE.md) becomes: Windows' logic is Android's Kotlin, what the C# keeps is its windows, and
  the check `twins` guards only what is still ported. It changes in one step with the iPhone's shared files.
- **The rules for a computer that sleeps** go into Android's alert module, off for a phone that reads its own sensor; the ten timelines
  stay proposals until the owner has said yes to them.

## In Sukrara

Nothing is built of this yet. In the C# it is one class, `LogicModel : AppModel`, beside `FixtureModel` and `UnconnectedModel`; no
window changes.
