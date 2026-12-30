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
- **What the person does about an alert never waits behind another question**: `mute`…`unmuteAll`, `seen`, `opened`, `set`, `network`, `sleeps`,
  `awake`, `clock` and `zone` go past the ones that wait for a service. `log`s keep their own order.
- **A state is always whole**: `glucose`, `alerts`, `link`… replace what the window had of them. Only `readings` adds.
- **A number from nowhere costs no more than a wrong time.** The window takes every time of the logic's for one between 1970 and the
  year 9000, and leaves out a treatment of any other: a date that can't be would end whatever shows it.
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
  stops. 15 s without a line is a hang, as later. (The longest piece of a start, measured on 2026-12-25 on a laptop of 8 GB: 0.4 s with 90 days of
  readings, 0.7 s with three years, 1.6 million; the test leaves the 15 s a third.) **`ready` never waits for a network**, a sign-in or a first reading: only for what is
  on the disk. Not ready after 2 min, however it beats: ended and started again, counted as a failure. From 20 s on the panel says
  that nobody is alerting yet. The notice left with Windows by the last run stays until `ready` and the first `plan`. Each state is
  said once, so the window keeps what a slow start has said, and forgets it only when the run ends, ready or not.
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
| Three times in 10 min | The window rings itself: *Sukrara stopped monitoring*, and goes on trying. **One failure rings once** (Sukrara must not annoy; the owner agreed, 2026-12-25): once this rang, the notice left with Windows is taken away until the logic is `ready` again. Only shown, because every alert is muted for a while, the notice stays, for its moment is after the mute. Whether something was read, and until when everything is muted, the window keeps on its disk (`LogicLast`): the PC may be started again with a logic that can't start |
| The window dies | The job object ends the logic; `Sukrara.Restart` opens Sukrara again |
| Both, or the PC's files are broken | The notice left with Windows shows: *Sukrara may have stopped* |
| A saved file of the logic is damaged | It sets the file aside, sends `{"m":"damaged","what":"treatments"}` and goes on; the window tells the person. Of a history (`readings`, `pump`) every row that can still be read comes back behind the start, a page's rows at a time. Another program that has the file open, or a part of it locked, says nothing of its rows: it is tried again after 2 s, then more slowly, and at each start until it is done. A part of a copy that can't be read five times in a run is stepped over, as the disk may be broken there; a copy that gives no row at all is owed for as long as it takes. A page of the table that lies in another's place, which SQLite doesn't notice, is stepped over like a damaged one. A version outside 1 to 999 is damage too. *Stop following* is noted in the index of the histories before it begins and struck out once all of it is done, so a start does the rest of one that the damage or the PC cut. Whoever stopped following meanwhile gets what the link had brought as it stays after *Keep it* (read-only, never sent on), and with *Delete* nothing; a copy that Windows doesn't let go because another program has it open is noted as done. A damaged inner page costs what is below it, and with the first one SQLite reads nothing; the file stays |
| A database is of another version of Sukrara | Each version keeps its own file: the other's is put aside under its version (`sukrara.db.seen-v4`), and the one this version had left comes back. `damaged` with `by`: `anew` (there was none: a new history begins) or `back`. The window says it. Nothing is converted |

**A ring counts as rung only once it was heard**, and only then goes to the disk. Saved before, a crash in between would lose the
alarm. So after a start of either side a `ring` with a sound may come again, **only when the logic never got `rang` for it**: nobody can
know that it was heard, and it is played. One that was heard comes back with `sound: false`, an alarm too: a restart never rings (SPEC; the
owner, 2026-12-24).

## From the logic: states

Each once before `ready`, then whenever it changes.

| `m` | What it has | For |
|---|---|---|
| `glucose` | `reading` {`t`, `mgdl`, `flag`: lo/hi, `rate`, `band` (-3 … 3, as in `contracts/trend`), `from`}; `whose` (yours / theirs) and `name`; `stale` (s); `start` (when monitoring began); `answered` (the source's last answer **in this run**, null = none yet); `awaits`: a source is set up that should bring readings, with some already or none yet = *No data* counts, and a stop of Sukrara may cost an alert (signed out, or once she stopped sharing: false); `ownLog`; `someoneElse`; `pumpArrows` (the readings bring a pump's own arrow, #289) | Tray, glance, panel; whether an update's notice may go (docs/66) |
| `why` | Why there is no value, as facts, by the names of `contracts/sources`: `state` (`live` = nothing to say), `problem`, `since`, `until`, `clockBehind` (min), `update` (this / wearer), `wearer` (which side of theirs is quiet). The window's table (`NoDataReason`, `NoDataText`) makes the sentence and what can be done. Alerting over the last readings is `link.keysUnreadable` with readings there | The panel's first line, tooltip, Home |
| `readings` | `history` (a number that changes when what was sent before no longer holds, **never one used before in this run**: a late line of a replaced one may be another person's, and is left out), `list` [[`t`, `mgdl`, `rate`, `band`]…] oldest first. Before `ready` always the last 14 days, in lines of 2,000; the older ones, up to 90 days, behind it. Older than 31 days `rate` and `band` are null | Chart, report |
| `sensor` | `kind`, `id`, `start`, `end`, `warmUntil`, `says` (asked / holds), `ended`, `manual` | Card, notices |
| `pump` | `PumpState` as in `contracts/pump`: source, status, active insulin, doses, slots, intervals, modes, parts, alarms, boluses, `attached`; and `unheard`: true, written only then = a pump is used by whose glucose shows, or may be, and nothing is heard of it (Android's `PumpUnheard`), so nothing says *Take insulin* | Card, Pump page |
| `treatments` | `entries` (contracts/treatments) of the last 90 days, `deliveries` {id: `sending`, `sent`, `accepted` or `failed`} only of what this PC may change, `canWrite`, `pulled`, `fromPump`, `tokenOnlyReads` | Treatments, card |
| `alerts` | `active` {group: `kind`, `firedAt`, `n`}; `quiets`, one a quiet alert or side: **the `kind` it quiets** (an active alert is quiet when its own kind is named here or everything is muted, so a very low that rings beside a quiet low is never taken for quiet), `on`, `reason` (`treatment` + `what`, `at`, `until`; `muted` + `until`; `falling_back` / `rising_back` + `minutes`, which count from the newest reading, null = not known: the card says paused without a time, never *Take insulin*; null = only *Repeat less*), `relax`, `canRelax`; `muteAllUntil` (0 = off, null = until turned off), `lifted`, `nightUntil`, `mirroring`, `rules` (the settings in force, SPEC §3's JSON) | Panel, pills, menus, Settings › Alerts |
| `link` | `state` (following, requested + `code` + `pairing`, joining, declined, revoked, broken…), `name`, `me`, `canWrite`, `path` (nearby / internet / offline, `site`), `held`, `heldSince`, `keysUnreadable`; `avatar`: the wearer's picture; `status`: their source and how it goes, as their phone last said it (contracts/sources/status.json), null = not yet; `untold`: who hasn't been told yet that this PC stopped following them ("" = no name), null = nobody | Follow, Settings › Source, leaving |
| `offers` | `list` of the phones nearby that offer to be followed (*Pair nearby*): `id`, `name`, `avatar`, `update` (this / wearer: whose Sukrara must update first). Always the whole list, empty unless `searchNearby` is on | Follow |
| `saves` | `trouble`: `full` (the disk) or `failing`: nothing the logic keeps reaches the disk, for 5 s already; null = all is saved. It goes on in memory, tries again after 0.2, 1 and 4 s and every 15 s, and a last time before it ends | The panel |
| `wearer` | The settings the wearer's phone shares, by schema id | *Settings from*, everything mirrored |
| `sources` | `chosen` {`person`, `kind`}: where the glucose comes from, as the logic keeps it, null = not answered. `list`: one a source **it can read**, set up or not. `pumps`: the same for the accounts pumps have of their own. `kept`, `keepsApart`: the histories. [The sources](#the-sources) | Settings › Source, setup |
| `flow` | What the map of the glucose's way needs (`contracts/sources` flow cases) | Settings › Source, lists |
| `plan` | `noData`: **when *No data* would ring if nothing new came** and nobody answered; null = never (off, muted for good, nothing read) | `LastWord` |

`plan` isn't the rules' next look: it is the engine run ahead on a copy, night, mutes and the time to answer after a sleep included
(C#: `LastWord.NextNoData`). The window leaves its notice 2 minutes after it, takes it away when
the PC goes to sleep, and puts it back once the PC has slept or is said to be awake; or 2 minutes later, when it didn't sleep after all, which
Windows doesn't say. A `plan` that comes in between changes nothing.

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
  after an `error` they try again every minute for up to 15, until it is heard or a person has `opened` Sukrara. `high_check` is answered
  like the others, but the logic doesn't wait for it or try it again.
- **A PC that is silent as it is set** (`notifications_off`, `no_device`, `muted`): a try would be one more banner and nothing else, so there
  is none. The alert shows once and stays in the panel and on the taskbar; its own repeats come as everywhere else, each with its banner.
  The window looks every 10 s whether the PC sounds again and says `{"m":"audible"}`: what still holds rings then, once, also hours
  later. (Measured before, 2026-12-25, with a high on a muted PC: a try with each minute and each reading, 27 banners in 13 minutes.)
- **Heard after all**: a sound that starts later than the answer may wait (speakers over Bluetooth, a PC that just woke) is told by a second
  `rang` with the same `q` and `id`, `heard: sukrara` or `windows`, and the alert isn't due again.
- **Several at once** sound one after the other, the more serious first: very low before anything, then one like an alarm before one that
  sounds once, then low, *No data* (and what takes its place), the rest. One that waits behind a sound that is heard is answered
  `sukrara` at once, for its turn is certain. **Should it not come after all** (the speakers go, it can't be played, and Windows
  isn't heard instead), `rang` goes out again with the same `q` and `id`, `heard: nobody` and why: the alert is due again, within
  a minute, or once there are speakers. Answered or muted before its turn: nothing more is
  sent, that is no failure.
- A ring the person answers before it sounds is `heard: windows`: they have seen it.
- A ring that crosses a `mute` or `muteAll` sounds until its `ok`, and is silent then.
- `{"m":"clear","slot":"level"}`: it is over; the sound stops, the notification goes.
- `{"m":"muted","side":"low","until":…}` / `{"m":"muted","side":"low","until":null}`: the note that says so, and its end. While a wearer's
  alerts are mirrored, only the mirror's own mute ends it (#385).
- `because`, for *No data* only: why none comes when it is no error, as `contracts/alerts/copy.json` `why` has it: `{"what":"maintenance",
  "until":…}`, `{"what":"update","who":"this"}` (or `wearer`), `{"what":"wearer","side":"phone"}` (or the source of theirs that is quiet, by
  `contracts/sources/status.json`). `two_apps` is a phone's and never comes. One the window doesn't know changes no word.
- *Send test alert* is the window's alone: nothing of it crosses.
- What the person does is a message like any other (below); the window stops the sound **first**, whatever the logic says.
- The window puts back by itself what Windows takes away when a button is used: it still has the last `ring` of the slot.

At `ready` the window takes away the glucose alerts that aren't in `alerts.active`, also those of a Sukrara that ended before this one: Windows still
shows them; and the note of every muted side that isn't in `alerts.quiets`. After a start the logic sends `clear` for each of a pump's slots, `sensor_ended` and `high_check` that isn't up, before `ready`: for those the
window can't tell by `alerts.active` that they ended meanwhile.

## The phone nearby

Bluetooth is the way to the wearer's phone without internet (contracts/protocol "Bluetooth link"). Windows' radio is a WinRT API, so **the
window finds a phone, connects and moves frames** (`NearbyRadio`), one phone at a time; **the logic knows what they mean**: cutting and joining
them, greeting, whose phone it is, what to send again, when a silence is too long. `phone` is the address it has now: it names a connection,
nobody. None of these has a `q`.

| | |
|---|---|
| logic → `radio` | `on`: look for phones, or stop. Off until it is said, and again whenever the logic starts; it may come before `ready`. A `retry` of `sukrara` says off, then on, also with a phone connected |
| logic → `send` | `phone`, `frame` (base64): one frame, written after those before it |
| logic → `leave` | `phone`, `for` (s): avoided for so long. Another person's; up to 57 s, its connections keep failing; 0 = only this connection ends: 5 min of silence, a `wrote` that failed, or another search needs the radio |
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
| `log` | `entry` (contracts/treatments): new, changed or deleted; `history`, [below](#whose-history-an-answer-is-about). `ok` = it **is in the log** on the disk. `notAllowed` = they don't let this PC write, or the entry isn't this PC's to change |
| `choose` | `person` ([below](#the-sources)), `kind`, `same` (the same person: the history goes on with the new source), `history` ([below](#whose-history-an-answer-is-about)) |
| `signIn` | `kind`, `account`, `password`, `region`; answered `ok`, or `failed` + `why`: `refused`, `locked`, `offline`, `unreachable`, `terms`, `rateLimited`, `noOne` (nobody shares with this account), `stopped`, `maintenance`. One message = one try |
| `signInPage` | `kind`, `region` → `ok` with `url`, `redirect`: for a source that signs in on its own web page (MiniMed); `failed` + `why`, also `noRegion`. The logic makes the address and keeps the secret part of it (PKCE); the window opens the page and catches the address it ends at. Then `signIn` with `kind` and `redirectedTo`, nothing else. The person closed the page: no second message |
| `cancelSignIn` | `kind`: the person takes back the `signIn` on its way (or the `signInPage` before it). It ends, nothing of it is kept, and **the account is as it was before it, also when it had just succeeded**. The `signIn` is answered `failed`, `cancelled`, then this one `ok`; with nothing to take back, `ok` too |
| `signOut`, `retry` | `kind`. `retry` of `sukrara` is *Reconnect now*: the internet and the phone nearby, from the start |
| `patient` | `kind`, `id`, `same`, `history`: reads one of `people`, or the one that `waits`. `id` null: the one that waits is forgotten, whoever was read stays |
| `site` | `kind`, `url` (Nightscout: its root; Juggluco: the phone's [address](#juggluco-on-this-network)), `token` (null = the one it has stays, empty = none from now on), `treatments` (both ways / read only), `same`, `history`. Answered once the site has answered: `refused`, `offline`, `unreachable`; a phone also `notHome`, `notJuggluco` |
| `look` | `kind` (`lanJuggluco`): looks once for its phones on this PC's networks. `ok` once it has looked everywhere, within 30 s, with `found` in the `sources` before it, also empty; `failed`, `offline` without a network `failed`, `unreachable`: it couldn't ask everywhere in time; `found` has what it found. |
| `bringBack` | `kind`, `on`: *Bring back your history*, and *Stop* |
| `deleteKept` | `id` of one of `kept`: deletes it for good |
| `invite` | `link` → `ok` with `by`, `avatar`, `scope`, `expires`, `version`. **It only reads**: nobody hears of it. A new one ends the one before (`cancelled`). `failed` + `why`: `notAnInvite`, `notFound`, `expired`, `used`, `mismatch` (not the link's own), `offline`, `following` (someone already), `updateThis` / `updateWearer` (another version: who updates) |
| `join` | `name`, `avatar`, `same` ([the histories](#the-sources)), `history`: asks whoever sent the last `invite` answered `ok`. `ok` = asked, and the `link` that says `requested` came before it; nothing else changed ([below](#the-source-while-a-follow-waits)). `failed` + `why`: the same words, `noInvite` (none looked up in this run), `key` (it couldn't be stored), `whose` |
| `searchNearby` | `on`: the page that shows `offers` is on screen, and nobody is followed. Off until it is said, and again whenever the logic starts |
| `joinNearby` | `id` of an offer, `name`, `avatar`, `same`, `history`; answered like `join`; an `id` that is no offer any more: `failed`, `noInvite`. `link.pairing.code` comes once their phone answered |
| `sameCode` | `code`: the one the person saw, `same`. Another code by now isn't confirmed (`failed`, `changed`). Not the same: the join ends as if it had never been, and nothing is shared |
| `cancelJoin` | Takes back an `invite`, a `join` or a `joinNearby`, also while the wearer hasn't answered, and forgets one that ended without a yes (declined, used, expired). `ok` = nobody is followed, and nothing of it goes on. Their *Allow* that crosses it is told as a leave, and the source in use stays |
| `leave` / `profile` | `keep` (the history) / `name`, `avatar` |
| `pumpIs` | `asked`, `same`: the answer to *Is this Ana's pump?* |
| `stored` | `since`, `history` ([below](#whose-history-an-answer-is-about)) → `ok` with `list`: the stored readings from then on, the oldest first and the sensor's own rate with each, for the export; and `next`: since when to ask for the rest, null = that is all. **In pieces**: years of them in one line would fill the logic's memory, and the alerts live there |
| `set` | `settings` {schema id: value}: changed ones. No answer needed: it can't fail |
| `opened` | **A person** opened the panel or the window (a click, a key), never when Windows or Sukrara brings it to the front. It only ends the tries of a ring nobody heard, so it doesn't ring for what they are looking at. It answers no alert and quiets nothing: the next repeat rings as set |
| `sleeps` | Answered when saved, 1 s at most. **It holds nothing back**: a sleep that Windows calls off, or an `awake` that never comes, must not silence anything. What is quiet after waking the rules know by themselves (SPEC §1) |
| `awake` | `online`: ask the sources, then look (SPEC §1). How long it slept the logic measures by itself, since a timer that was due may run before this comes; `slept` only in `--test` |
| `clock` | Nothing: the clock was set, look again |
| `zone` | `id`, an IANA name (Windows' own are translated by the window): night is where the PC is now |
| `network` | `online`, `again` (another network, or back) |

### Answered before the logic is `ready`

With the click on a notification that starts Sukrara, or while the logic is started again. The sound stops at once, and `mute`, `unmute`,
`remindLess`, `remindAsUsual`, `muteAll`, `unmuteAll` and `seen` wait in the window: told in their order right after `ready`, before
anything else is asked. Everything else asked meanwhile fails at once, as it does with no logic running.

- They wait through as many starts as it takes, in memory only: with the window they are gone. Another version is never `ready`, so with it they
  didn't happen.
- A `mute`'s minutes count from the click: told is what is left, in whole minutes, rounded up. Over by then, a `mute` or a `muteAll` isn't told.
- The states before `ready` don't know of the answer. A `ring` without a sound or a `muted` of that side, and of what was dismissed, is taken and
  not shown until the answer is on its way. A `ring` **with** a sound is another ring: it sounds, until a `mute`'s `ok`.
- What is dismissed and doesn't say which ring it was of (a pump's, `sensor_ended`, `high_check`) is the one the logic has up when it is `ready`.
- *Mute all* holds at once for what the window rings by itself, *Sukrara stopped monitoring*.

### Whose history an answer is about

What a person says of a history can cross a change of it in the pipe: Ana allows this PC while *Same person* is on its way, about the history before
hers. A dose typed for one person's log can cross it too. So `choose`, `patient`, `site`, `join`, `joinNearby`, `log` and `stored` say which one they mean:

- `history` = the number of the last `readings` the window had taken when the person **answered**, not when the line left. Before it takes the number, the
  window looks whether what it asked about is still so (`StillSo`). An empty `readings` has a number like any other. The window forgets the number when the logic
  starts anew.
- The logic looks at it **before anything else**, `whose` and the network included. A number of another person's readings: `failed`, `changed`, and nothing is
  changed or kept. The same person's that went out anew meanwhile (their trend is worked out in another way) are theirs still: an older number of theirs
  is right. Null = the window had taken none yet: right only while the logic has sent none; after that null is `changed` too.
- The window doesn't show `changed` as an error. It asks anew about what is so by then; if nothing is to be asked, the page shows how it is. **It never sends
  the same again by itself with another number**: nobody has answered for that history.

### The source while a follow waits

One person, one link (contracts/sources/link.json): a followed Sukrara is the source, and nothing else is read beside it. **But only from the
moment somebody is followed.** Asking takes minutes or a night, and nobody may be without glucose and alerts for it:

- A source in use goes on, with its alerts, until `link.state` is `following`. `sources.chosen` stays what it was while the link is `joining` or
  `requested`, and so do `glucose`, `why`, `alerts` and `readings`.
- Declined, used, expired, taken back with `cancelJoin`: nothing changes. `leave` empties `chosen` only when the followed Sukrara is what is chosen.
- At `following` everything changes at once, and once: `sources` with `sukrara` chosen, `readings` with another `history`, `glucose`, then `link`.
  What `same` said counts from then on, also after a restart in between: false deletes nothing before it.
- **An answer is about the history that was here when it was asked** (on its way to the logic: [above](#whose-history-an-answer-is-about)). If the source, the person or the site changes while the link waits, or a history
  is deleted, what `same` said is void: at `following` it counts as null, and their history begins beside the one that is here, unmixed, nothing
  deleted.
- A second `join` while one waits: `failed`, `following`; the first request goes on untouched. The window sends none.
- `leave` with `keep` false deletes **only what the link brought**. What was here before stays, also when `same` was true, for the dialog says "what you
  received from Ana". Where the logic can't tell the two apart, it keeps.
- The window says whom it waits for and which source goes on, and choosing among the others asks nothing about the link.
- With nothing chosen, the link is the source as soon as `join` is answered `ok`. After `leave` nothing is chosen until the window says `choose`.

This is the rule for Windows and the iPhone (2026-12-24). The Mac and Android still stop the source as they ask.

A password crosses once, in `signIn` or `site`. Neither side writes that line to a log, and the logic keeps it with DPAPI.

### The sources

What Settings › Source and setup show of them is all in `sources`; the window keeps what is typed, what is on its way and the last answer. **A
`sources` that a question changed comes before its answer.** A source that isn't in `list` stands in the window's lists greyed, *Not in this
version yet*: at first `libreLinkUp` and `sukrara`, then the others one by one. One of `list`, and of `pumps` (`kind` = `medtrum`, EasyView's account):

| | |
|---|---|
| `kind` | contracts/sources/sources.json's id. `signIn`, `signOut`, `retry`, `patient` take the pumps' too |
| `account` | As the person sees it, never a password: the email, the username, the site's root. Null = not set up |
| `state` | contracts/sources/health.json's, also while another source is chosen; null = not set up. `signedOut` = the service refused what is kept. A pump's account whose pump was said to be someone else's is `live`, with `last` null and `flow.account.said` false: it isn't read |
| `trouble` | What is wrong with what this PC keeps of it: `unreadable` (it is tried again), `lost` (sign in again); null = nothing |
| `until`, `ahead` | When a wait ends (maintenance, asked to wait); `ahead` {`start`, `end`}: LibreView's next maintenance. The window leaves its one quiet heads-up with Windows, an hour before, and says it anew in another time zone |
| `last` | Its newest reading (a pump's: its newest word) |
| `people`, `reads` | Whom the account can show; whom it reads. `reads` null = nobody yet: several to choose from, nobody shares, no glucose yet. An account that is the wearer's own has no `people` and reads its own id; a site reads itself |
| `waits` | Another person or account that a `signIn` or a `retry` found, **not read** until `patient` says so: `id`, `name`, `glucose` (false = Dexcom Share has none yet), `other` (there are readings or treatments here, and this may be another person). Null = nobody |
| `held` | Whose readings or treatments there are from it (an id as `reads`), also after `signOut`. Null = nobody's. The window asks before anyone else is read |
| `region` | Where the account lives, by the service's own name (Dexcom `us` / `jp` / `ous`, EasyView `eu` / `fr`, CareLink a country) |
| `follows` | The account follows someone: CareLink's care partner |
| `locked` | {`account`, `region`, `until`}: not to be tried before (Dexcom); each try makes it longer |
| `token`, `treatments`, `readOnly` | A Nightscout site: it has a token; both ways; the token can only read |
| `fill` | The history's read-back: `state` (`running` back to `to`, `fills`, `stopped`, `retrying`); null = none |
| `found` | Juggluco's: the phones the last `look` found, [below](#juggluco-on-this-network); null = nobody has looked |

**`person`.** Android keys behaviour by *Whose glucose* (`SourceSpec`); a computer doesn't ask (contracts/sources/sources.json `macKeying`). The window
sends `theirs` for `sukrara` and `yours` for every other source, because that is what `macKeying` says in Android's words: the alert sources and the
unexplained-high checklist show, a sensor's start set by hand counts, LibreLinkUp reads the account's own person. Two things of `yours` are **not** true
of a computer, and its logic must not take them from Android: (1) `SourceRecord.with` keeps what was said of a pump when `yours` stays `yours`. Here two
sources can be two people, so without `same` every answer to *Is this Ana's pump?* is void, as for `theirs`: **another person's active insulin beside this
glucose would be dangerous**. (2) Among several people LibreLinkUp picks the account's own by itself; here `reads` stays null and the person picks
(`connections.json` `mac`). `glucose.someoneElse` is true for `sukrara` and for a CareLink account that `follows`, false for the rest.

**The histories.** On the Mac each person's history has a folder of its own and nothing is ever lost by choosing (`KeptHistory`); Android's
`anotherPerson()` deletes the readings, the treatments and the pump's rows. The window can't know which from the outside, so `sources` says it:

- `keepsApart: true`: another person's history stays, apart, and comes back when they are read again. The window asks with the Mac's words, asks
  nothing before `choose`, and lists `kept` (`id`, `kind`, `name`, `at`: when it was read last; none that an account still signed in stands for) with
  *Delete…*. **Decided 2026-12-24 (the iOS session): so it will be on Windows**, a database for each person's history, from the logic's part 2 on.
- `keepsApart: false`, or not said: they are deleted. The window then asks *Is it the same person?* before `choose` too, and every question says
  what is deleted, in Android's words.
- `same`, in `choose`, `patient`, `site`, `join` and `joinNearby`: true = the person said so, and what is here goes on. False = it is someone else, asked and answered.
  Null = nobody was asked.
- **The logic refuses what wasn't asked**: one with `same` null that would delete somebody's history answers `failed`, `whose`, and changes nothing.

**A sign-in that was cancelled takes nobody's place.** After *Cancel* the window chooses nothing of that kind until another try is done. While a
logic doesn't know `cancelSignIn` (it answers `failed`), a late `ok` is followed by `signOut` if there was no account of the kind before,
else the page says which account it is now. A new `signIn` waits until the cancelled one is over.

### Juggluco on this network

*Proposed 2026-12-24 to the Kotlin side, which writes the source once, for every computer.* Reading it is the Mac's: the requests, the history, the
two sensors, whose it is (docs/FEATURES.md "Juggluco on this network", `contracts/sensor/two-sensors.json`, `contracts/history/fill.json`).
**One thing isn't: the Mac reads the first Juggluco that answers. Here a phone found is shown, and read only once the person chose it.**

**One new message, `look`, and one new field, `found`.** Everything else is what there was:

| What | How |
|---|---|
| Which phone, and its API secret | `site` with `kind` `lanJuggluco`, for a found one and for a typed one: `url` is `192.168.1.23`, with `:port` when it isn't 17580; `token` is the secret, sent on hashed as Juggluco wants it. `ok` once it has answered as Juggluco and taken the secret; then `account` is the address, in the same form |
| How it goes | `state`: `signedOut` = it refuses the secret, `stopped` = something else answers there now, `noNewReadings` with `last` null = it has no reading yet |
| Whose it is (#323) | `waits`: another Juggluco, with none of the sensors read here; `id` and `name` are its address. Nothing of it is read. `patient` with that `id` and `same`: true = the history goes on with this phone, false = someone else's; either way it is the phone read from then on. `id` null = *Cancel*: it **stays in `waits` with `declined` true**, also after a start, so that *Answer…* still can and the question doesn't open by itself again While somebody is read, another Juggluco only goes into `waits`: `account` stays the phone that is read, and its reading goes on until the answer, also after *Cancel* (the Mac moves to the new phone at once; here nobody goes without glucose for a question). One the person typed stays until they answer, choose a phone or sign out, also when hers reads again. One that names no sensor waits too, unless hers names none and it has the readings that are here. |
| Which of two sensors (#374) | `people` has both by their names while Juggluco reads two, else it is empty; `reads` is the one whose readings count (null = no reading yet; the address, if that Juggluco doesn't name its sensors). `patient` with the other's name and `same` true = *Use the other now* |
| Whose history is here | `held`: the person's key, as in `kept`: one of the logic's own, never the network's or the address |
| The history | `fill` and `bringBack`: everything Juggluco has, from its web server, by itself once after connecting |
| The sensor's start and length | As every source's; Juggluco's length is `source.jugglucoWear` |
| Try again, forget it | `retry`; `signOut` forgets the address and the secret, never the readings |

`look` is new because nothing else asks for something without setting it up: `searchNearby` is on or off and lists phones that offer to be
followed, and `retry` goes on with the phone chosen. `found` has {`address`, `secret`} each: `secret` = it answered 401 or 403, so it wants its
API secret (it can't say it is Juggluco before that). `declined` is new because Juggluco's question can't end by forgetting: the phone goes on
answering. `notHome` and `notJuggluco` are said by the page in words of their own.

**Who looks: the logic**, and Windows should ask nobody anything. Windows Firewall asks when a program *listens*
([Microsoft](https://learn.microsoft.com/windows/security/operating-system-security/network-security/windows-firewall/rules)); going out it allows on
private, public and work networks alike, as it comes set (seen on a Windows 11 26300; not tried with a real phone yet: docs/QA.md Q39).
So a look only goes out: one `GET /api/v1/status.json` to each address of the PC's own networks, as the Mac does (up, not loopback, home
ranges, at most a /22, 64 at a time, 1.5 s each). **No mDNS, no broadcast, no socket that listens**: listening is what
raises the question, whose *Cancel* blocks for good, and Juggluco announces itself in no way. No setting like the Mac's *Local
Network* is known in Windows for a program like this. Whether the network is *public* must not count: Windows calls new Wi-Fi public by itself, the one at home too.

**Rules of the plain http**, checked by the logic whatever the window sent (the window refuses the same before sending, `HomeAddress`):

- Only to an IPv4 address written as four numbers in 10/8, 172.16/12 or 192.168/16. A name is never looked up: it could lead anywhere. Anything else:
  `failed`, `notHome`, and nothing was asked of it.
- No redirect is followed, and no proxy of Windows is used: either would take the request, and the secret, out of the home.
- **Nothing before the person's yes**: no look without `look`, no reading without `site`. A look sends no secret and reads no value.
- After that yes the phone is known by its sensors, not by its address, which changes by itself. When it hasn't answered three times, or has had
  nothing for 15 min, the logic looks again by itself, every minute (every 5 min while it answers), **only in the network its address is in**:
  one with a sensor read here is that person's and goes on, one with none `waits`. The secret goes only to the phone chosen and, in such a
  look, to one that refused without it.

On screen: readings travel unencrypted between the phone and this PC. The page says so, always.

### Medtronic's own page

MiniMed's sign-in ends at an address of Medtronic's own app (`com.medtronic.carepartner:/sso`, contracts/sources/carelink/auth.json). **It opens in a WebView2
window of Sukrara's, not in the person's browser** (`SignInWindow.cs`, behind `SignInBrowsing`):

- A browser hands that address to whichever program is registered for its scheme. Sukrara would have to register another maker's scheme in Windows, take
  it back after each sign-in (a crash in between leaves it there), and still depend on the browser's own question (*Open Sukrara?*) and on
  its remembered answer. If Medtronic ever ships a Windows app, the two would fight over it. The address also carries the code, and any
  program could be the one registered.
- A WebView2 tells the program that shows it every address before it opens (`NavigationStarting`, `LaunchingExternalUriScheme`), so it always comes
  back, and nothing of Windows is changed.
- What a browser gives and this has to: the window's bar says the page's host beside a lock. Nothing is read of the page: no script, no messages, no
  host objects, no DevTools, no saved passwords. Only `https:` pages load; other links open in the person's browser. Its folder is a new private
  one in the temporary files, deleted when its process ends (the next sign-in deletes what a crash left), so no cookie stays, and another
  sign-in asks for the password again, as Medtronic made it.
- **Without the WebView2 runtime** (it comes with Windows 11, and with Edge on nearly every Windows 10) nothing opens: the page says so, with *Get WebView2*.

**Not tried with Medtronic's real page yet**: Auth0 could refuse an embedded browser. Android has the same way as its second (docs/51 D5).

## Settings

**The window owns the file** (`settings.json`, which comes back from its copy after damage). It is there before the logic is, and with
the logic gone the taskbar, theme and language still need it. `start` carries all of them by schema id
(`contracts/settings/settings.json`, the `windows` column), `set` the changes. The logic keeps no settings of its own.

- **The alert settings cross as one value**, `alerts`: the JSON of SPEC §3, not its rows.
- **`source.*` are no settings here.** Whose glucose, from where, which account and patient change only by `choose`, `signIn`, `patient`
  and `site`; the logic keeps them and says them in `sources`.
- *Settings from* is the window's: theirs as `sources.chosen` becomes `sukrara`, never before, and this PC's own when a `leave` was answered `ok`.

In the Kotlin this is one seam: `FollowerSettingsBridge.own` over a map filled by `start` and `set`, instead of a file.

## Tests

1. **Every message once**: `contracts/windows/logic.json` (to be written from this page): each message as an example. Both sides read
   each one into their own types and write it back equal. A field added on one side alone fails there.
2. **The timelines through the pipe**: `logic --test` takes the time from `{"m":"time","t":…,"elapsed":…}` instead of the clock, and the window's
   side runs the timelines of `contracts/alerts/scenarios` over a real process: what rings, what is heard, and again with the rules
   started anew after each instant. C# has the driver (`Sukrara.Testing/Scenario*.cs`, over its real notifier). Only with `--test`:
   - `given` {`device`: computer / mirror / phone} first: whose rules the timeline is about. Then `given` with one of `reading`, `doses`,
     `sensor`, `source`, `event`: the engine's inputs, one to one.
   - `elapsed` (s) is the clock that never jumps, as Android's `elapsedRealtime`: **the time asleep counts in it** (of which `awake.slept` says how much it
     was), a clock that is set doesn't, and it goes on through `again`, a killed process and from one timeline to the next. `t` moves by
     more or less than `elapsed` only where a timeline sets the clock.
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
  `why`; `readings` for chart and report; `log` and deliveries; `sources`; `flow`; `pumpIs`; `stored`; `damaged`; `opened`, which reads nothing again: every state is there already.
- **Not in version 1**: `draw` / `frame` (condition 3: they come as version 2 if the card moves), `ping`, `gc` (tests only).

## Open

- **How long the first 14 days take** from the database at a reading a minute: not measured.
- `answered` comes from LibreLinkUp and a followed Sukrara first; null from the others until theirs is written, and null means *No data*
  rings, the safe side.
- **After a restart of the logic `alerts.active` can lack a mirrored alert that still stands** (found by the joint run of 2026-12-24, a fault of Android's rules, filed):
  the window then takes its notification away until the wearer's phone rings again. The cure is the logic's.
- `plan` says nothing of a low that is up and would ring again. If both processes die during one, the notice left with Windows is about
  *No data*, some 22 minutes after the last reading.

## Settled

- The engine's run ahead, the beat's loop and the sleep rules are new Kotlin, in Android's alert module.
- **Bluetooth from the phone** ("nearby"): the radio stays in the C# and its frames cross as they are ([above](#the-phone-nearby)); agreed with the
  Kotlin side 2026-12-24, which has the rest once for Windows and the iPhone. Still version 1: a logic that never says `radio` has none.
- **Juggluco on this network** comes before the first release (the owner wants the full feature set), written in Kotlin, once:
  [the proposal](#juggluco-on-this-network) waits for the Kotlin side's yes. Its page is built; the source stands greyed until the logic lists it.
- **The rule *Windows is the Mac's twin*** (CLAUDE.md) becomes: Windows' logic is Android's Kotlin, what the C# keeps is its windows, and
  the check `twins` guards only what is still ported. It changes in one step with the iPhone's shared files.
- **"Your glucose" on a PC runs with a PC's rules**, not as the wearer's phone: carbs never quiet a very low there, as on the Mac. In
  `--test` the driver says which device a timeline is about.
- **The rules for a computer that sleeps** go into Android's alert module, off for a phone that reads its own sensor. The owner has said
  yes to the ten timelines (2026-12-24, through the iOS session): they come to `contracts/` with the shared step.
- **Added after "final"** (2026-12-24, both sides; nothing older reads otherwise, so it is still version 1): `signInPage`, with `region`; all of
  `sources` but `chosen`, `list`, `kind`, `account`, `state`, `people` and `last`; `same` in `patient` and `site`, and null as a value of it in `choose`; `bringBack`, `deleteKept`; `offers`, `searchNearby`,
  `joinNearby`, `sameCode`, `cancelJoin`; `same` in `join`; `cancelSignIn`; `look`, `found`, `declined` in `waits`, `history` in the five that change person, `kind` in `site` and its empty `token`; `avatar`, `status` and `untold` in `link`, `avatar` in the answer to `invite`.

## In Sukrara

**The C# side is built** (2026-12-24, `apps/windows/src/Sukrara.App/Logic`), over a stand-in for the logic; the Kotlin side is written from this
page and [`contracts/windows/logic.json`](../contracts/windows/logic.json). Nothing changes for a person until a logic is installed beside the app
(`logic\`): until then the app says that this version can't read glucose yet.

| | |
|---|---|
| `FromLogic`, `ToLogic`, `LogicJson` | the messages and their lines |
| `LogicProcess`, `ProcessJob` | one run: the process in its job, the pipe on threads of its own, the answers it owes |
| `LogicGuard` | the times of *A run*, and *When one of them dies* |
| `LogicModel`, `LogicWhy`, `LogicAlerts`, `LogicHistory`, `LogicSettings`, `LogicLast` | the states as `AppModel` says them, what it asks, the settings |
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
killed after each. The timelines in which somebody scans a sensor (`sensor scanned`, #416) are a phone's and aren't played here: a PC reads
none, and no message tells its rules of a scan. The driver speaks only the page's messages, so it runs over the Kotlin's `--test` too. `SUKRARA_TEST_LOGIC` names another
logic for it: a program, or the folder that has `logic\` in it.

**Once beside the app on a real PC** (2026-12-25; x64, 8 GB, Windows 11; the Kotlin's build of 8a0cea97a, no source, no server but this PC): it is
`ready`, takes 83 MB and no measurable processor time at rest, opens no connection, says hello again 1.6 s after it was killed, and goes with
the app when that is killed. It must start in its own folder (`LogicCommand.Installed` does): its native libraries are looked for from there.

**Not tested**: sounds and
notifications of a real Windows, a real sleep, the ten sleep timelines.
