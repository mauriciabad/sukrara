# Sukrara on Garmin — the app, its glance, the data field, the complications

*2026-11-22 · design spec · approved by the owner on the design canvases
([round 2, final](https://claude.ai/code/artifact/e53c8936-3c98-4978-90e2-797751ca0507);
[round 1](https://claude.ai/code/artifact/43aed169-cf1b-44f7-9723-e7f0b00455c7)) · issue #199 · platform facts: docs/47
(the code session's report)*

**How to use it.** The reference is [`tools/watchface/app.js`](../../../tools/watchface/app.js): `screen(cfg)` returns
every screen as a display list (origin at the screen's centre, y down, 1 unit = 1 px of the 390 × 390 Descent Mk3i 43 mm,
drawn in order), from one input `d` (§2). Every other screen class (round 360 – 466 AMOLED, round MIP 218 – 280, the Venu Sq 2
and X1) is `cfg.cls` on the same code (§14). Where this text and the code disagree, the code wins and the text gets fixed,
as with Aura. The round-2 canvas draws every state from the same code (board → section below). Two known
approximations, to be done right in the port from the phone widget's renderer (the owner): the % column's dots and the
way they mask the line (§4.1).

**Ground rules** (Aura's, binding): Sukrara decides, the watch shows (bands, trend, pill, metrics, the kinds' order, the
last treatment's rule all come from the phone; the watch only computes ages and countdowns from absolute times at
every draw); never an old value as current; never colour alone; Aura's palette, type and arrow (`aura.js` `pal()`,
`widths()`, the arrow path); every word en / es; every state has a visible way out (§10).

## 1. Surfaces

| Surface | Garmin app | Reference | Canvas board |
|---|---|---|---|
| Glance | the Sukrara watch app (glance + app + background + 4 complications) | `S.glance` | The glance |
| App: page 1 (the widget), page 2 (numbers) | same | `S.appA`, `S.appNums` | The app |
| One list (log kinds + mute), amount, hold to log, sending, logged, not logged | same | `S.actions`, `S.logAmount`, `S.logConfirm`, `S.logSending`, `S.logDone`, `S.logLost` | Logging |
| What waits for the phone (§6.1): page 1's line, the list's row, one of them, the list of them | same | `S.appA`, `S.actions` (`wait`), `S.waits`, `S.waitList` | — |
| Mute: lengths, muted (undo), unmute / change time | same | `S.muteLengths`, `S.muteDone`, `S.muted` | Mute |
| Alerts: Garmin's notification, the app's alert, remind less | same | `S.wake`, `S.alert`, `S.remindDone` | Alerts |
| Data field: whole / half / band / quarter / cap, its own alert | a separate data-field app | `S.df1` … `S.df4small` (any class: `S.dfSlot`, §14.4), `S.dfAlert` | Data field |
| Complications as other faces draw them | the watch app publishes 4 | `S.faceCx` | Complications |
| Waiting for the phone (no message yet): app, glance, data field | both | `S.setup`, `S.glanceSetup`, `S.dfSetup` | Waiting for the phone |
| Another version (§4.4): app, glance, data field | both | `S.update`, `S.glance` (`update`), `S.dfSlot` (`d.update`) | — |

## 2. The input (what the payload must give each screen)

`d` in `app.js` (`data(cfg)` fills it from a made-up day; the port fills it from the payload + the watch clock):
`g` (mg/dL; LO < 40, HI > 400), `rate` (mg/dL/min, null = no trend), `age` (min, from the reading's time), `old` (struck: the payload's `g.old`, 5 min with a source every minute, later with a
slower one), `readAt`
("20:38"), `unit`, `hist` (`{m: minutes ago, v}`: the payload's slots, every 5 min for 12 h then every 10 to 24 h
for the app, 3 h every 5 min for the data field), `tr` (treatments in the window `{m, k: rapid / long / carbs, a}`), `pill` (Aura's: `{k, text, filled, icon}`), `clock`,
`sensorDays`, `sensorState` (`ok` / `warmup` …, Aura's sensor states), `tir1` / `tir7` (`{pct, split}` per band: the
phone's metrics as set, in the card's priority), `slot` (the watch's last treatment, §8: `{k, m, a}` or null),
`pump` (§8b: `{text, old, ago, k, word}` or null),
`order` (the kinds' order, §5). Settings (§9) arrive resolved per watch.

## 3. The glance (`S.glance`)

Garmin draws the list and Sukrara's icon (60 × 60); the app draws 248 × 103 to its right (Descent; other sizes in
docs/47). No input: selecting it opens the app.
- **The widget's top row**: value + arrow left (Atkinson 58, 54 when a row sits under it); from the right end, in the card's
  priority, as many slots as fit (r 23, stroke 5, 6 apart): the main metric's ring, then the last treatment (§8) when
  there is one, else the second metric (dimmed). Rings carry **no period label** and a bigger number (23).
- **Under the value**, only when needed: the reading's time when late (≥ 90 s), then Sukrara's pill, then the outbox's
  line where it fits; all in the glance's font (`FONT_GLANCE`, §14.1), the pill 1.5 caps tall. Every word of the glance
  is in that font. ***Not logged*** (§6, the high colour) is there until the app has said it: where it doesn't fit beside them the pill gives way,
  then the reading's time (page 1 has both), and the places rise for it. Without a value (*No reading since*, *Warming up*) only the app says it.
- **Vertically centred** (the owner, 2026-11-23: "the metrics are not vertically centered … moved up and looks
  missaligned"): the value and its row are one block (the value's caps, 8, the row) on the content's middle, and the
  places are centred there too, the row keeping left of them; only where the row would reach under them (late and a
  pill on a narrow glance) do they rise beside the value, centred on it. No row: the value alone on the middle.
- **States**: old (from the payload's `g.old`) struck grey with a hollow ring for the arrow; no reading for 20 min → "No reading since" +
  the time; warming up → the pie + "Warming up" + "Ready at …"; no message from the phone yet → "Waiting for your phone" (§4.3), on one line
  where it fits the content's width, else on two, the title's halves as the watch's strings give them (*Waiting for* /
  *your phone*; no wrapping code in the glance: its 64 KB).

## 4. The app

UP / DOWN or a swipe between the two pages (dots at the bottom); START opens the one list (§5) from either page.
On every screen a tap acts on what it lands on (a chip, a row, a button, a chevron), START on the selection (#250: a
BehaviorDelegate sends a tap to onSelect first, so the app tells START, whose key press comes first, from a tap).

### 4.1 Page 1: the widget (`S.appA`)
- Top: the clock (tiny, soft), or what waits for the phone in its place (§6.1). The value + arrow (Atkinson 88) between the card's first two places: right = the main
  metric's ring (never dimmed, on the glance too: the payload's `dim` is for the places after it, as on the phone; #250);
  left = the next in the card's priority: the last treatment (§8, never dimmed; its time in xtiny) when there is one,
  else the second metric (dimmed). Rings r 25, stroke 6, no period label, number 22 (Atkinson).
- **The chart**: 12 h (the place's `graph.hours`), x −134 … 146, y −22 … 88. Height on **Kovatchev's symmetrised
  scale** over 40–300 mg/dL (K(g) = 1.509·((ln g)^1.084 − 5.381), as Aura's rail; symmetric there: lows 27 %, the range
  47 %, highs 26 %; above 300 pins to the top). Bands: very good 70–140 (tight green 13 %), good 141–180 (target green
  7.5 %), dashed limit lines, labels 70 / 180 right (xtiny). The line in its bands' colours, the bead; treatment marks
  per `graph.marks` with labels in the hours' row (xtiny; an overlapping label, or one the screen would cut, is
  dropped). Old: the line grey, ending at the reading. The plot's left and right edges give way to the shares' and the
  labels' widths in the watch's font.
- **The % column** (the widget's, on per the place's setting): the window's readings as dot rows per 10 mg/dL from the
  plot's left edge (up to 22 % of its width), **over the line, masking it** (each row repaints the plot's own background,
  band tint included, before its dots), the shares above / in / below to its left (xtiny). Port it from the widget's
  renderer.
- Bottom row: Sukrara's pill (or the reading's time when late), else the sensor's days; xtiny.
- **States**: low / high (pill), muted (tonal pill counting down), old, no reading for 20 min, warming up.

### 4.2 Page 2: numbers (`S.appNums`)
The phone's Glucose report card, simplified: period chips 1d · 7d · 14d · 30d (the phone's `report.days` by default;
tapping one switches it here without saving; buttons: MENU steps 1d → 7d → 14d → 30d, hold UP on most watches), the stacked bar of the bands, *Above range*,
*In range* (with *very good*), *Below range* with their consensus goals as chips (✓ met in green, ✕ not in orange),
then average, GMI, CV, each with the goal check the phone's report gives it (✓ met / ✕ not: the phone sends whether
each goal is met, so the watch holds no threshold of its own). Very high / very low rows and the coverage note stay on the phone.
Type (§14.1): chips, goal chips, *very good* and the numbers' names xtiny; the shares' names tiny (*In range* small); their
numbers small (*In range*'s medium); average / GMI / CV small.

### 4.3 Waiting for the phone (`S.setup`)

Nothing to set up on the watch (the owner, 2026-11-22: no more configuration than one switch): Sukrara for Android
sends to every Sukrara app Garmin Connect reports, its one switch (*Send to Sukrara on your watch*) on by default.
Until the phone's first message reaches this app (a fresh install: up to a minute; Sukrara for Android missing; that
switch off; Garmin Connect not running), every surface says so instead of drawing empty values. **The watch never names
a phone screen or setting**: the phone's pages change, the watch app in the store doesn't; the phone and the website
say where.
- **The app**: one page, no dots, laid out from the button up (title medium on up to two lines, else small; the body tiny on up to
  two, else xtiny; the icon where room is left): Sukrara for Android's own icon (the disc, the cube, the dot: the phone app that
  needs to be open, big enough to read; the owner, 2026-11-22), not the watch's cyan launcher icon; *Waiting for your phone*; soft: *Sukrara for Android sends your
  glucose here*; a button **Open on phone** (START or a tap) → `Communications.openWebPage` with the setup link
  (`https://sukrara.mauri.app/garmin/setup/`, `/es/garmin/setup/` when the watch's language is Spanish). Garmin Connect
  shows it on the phone; Sukrara for Android claims it as an App Link and opens where the person can act (its Garmin
  page, or its setup when that isn't done); without Sukrara the website's page says how to get it. After the press:
  *Look at your phone* for 5 s, then the button again. On opening and after the press the app also asks the phone at
  once (the fetch), so a working phone fills it in seconds. START never opens the list here. The first message (push or
  fetch) replaces the page with page 1 by itself; an entry logged before the first push (no `key` yet) waits in the
  outbox like one with the phone away. BACK leaves the app.
- **The glance**: *Waiting for your phone* (soft) where the value goes; selecting it opens this page.
- **Complications**: as with no data ("---", *Log*); selecting one opens this page.
- **The data field** (`S.dfSetup`): *GLUCOSE* and *Waiting for phone* (soft, two lines where narrow); no alert,
  nothing written to the activity.

### 4.4 Another version (`S.update`)

A payload of another version (docs/48 § When versions differ; `Link.update()`: this app is older, `app`, or Sukrara on
the phone, `phone`): the app keeps its glucose alone and names the app to update, the smaller version.
- **The app**: the waiting page's layout (§4.3) in place of the pages: the current glucose (58, its band's colour, struck
  once old, none from 20 min; no trend) where the phone's icon goes; the title *Update Sukrara on your phone* /
  *Update this app* (es *Actualiza Sukrara en tu móvil* / *Actualiza esta app*); the body *This app is newer* /
  *Sukrara on your phone is newer* (es *Esta app es más nueva* / *Sukrara en tu móvil es más nueva*); **Open on phone**
  → `openWebPage`: this app's Connect IQ listing (`apps.json` `store`, `es-ES` in Spanish), or the website's Android
  page `/android/#versions` (`/es/android/#versiones`); then *Look at your phone* for 5 s, and the phone is asked at
  once. BACK leaves. The Log complication still opens the one list: entries wait in the outbox (the phone answers
  `r: v`), *Waiting: update Sukrara* / *En espera: actualiza Sukrara* where the outbox's line shows. The first payload
  of this version brings the pages back and sends what waited.
- **The glance**: the title alone (ink), on one line or its two halves (*Update Sukrara* / *on your phone*).
- **The data field**: its label row names the app, *UPDATE PHONE* / *UPDATE FIELD* (es *ACTUALIZA MÓVIL* /
  *ACTUALIZA CAMPO*) in the high colour (the low block's ink on a low), over the current glucose (no trend, the
  sparkline its one point); a slot too narrow for the words shows the value alone.
- **Complications**: the current glucose as usual (no trend, no history in the graph).

## 5. The one list (`S.actions`)

START in the app (or a tap on the Log complication, on a face of a touch watch): the three kinds **in the phone's order**, the first
selected, each with its last entry and how long ago ("4.5u · 1h"), then *Mute alerts* (or *Muted* + time left).
Names small (fitted down where the detail needs the room), the detail xtiny, the title *Sukrara* tiny.
The order is one rule on the phone (`TreatmentOrder`, cases in `contracts/treatments/kind-order.json`, the treatment
dialog's focus too): carbs when low, the other insulin after a pen dose, else rapid; then Rapid · Long · Carbs. The
watch never decides it (payload `log.order`).

## 6. Logging

- **Amount** (`S.logAmount`): the kind's name (small) and mark in its colour on top, the amount (Atkinson 128) with its
  unit, chevrons above / below; UP / DOWN one step per press (0.5 u, 5 g); touch: a tap on a chevron one step; a drag or
  swipe up / down runs through the values in one go, the value following the finger (one step every 14 units, down for
  more; the same steps and limits; #250, until #249's native picker); the person's three usual amounts as chips (small;
  the chosen one filled in the kind's colour); *Now* (tiny; MENU for earlier); START next.
- **Hold to log** (`S.logConfirm`): the amount big in the kind's colour with its mark, "rapid insulin · now", the quiet
  line as the phone says it ("Highs quiet for 1 h"); the rim fills from START over about 1 s while START (or a touch) is
  held; letting go cancels; a notification over the screen cancels. No two-step confirm (the owner).
- **The same kind in the last 15 min** is said first, in the high colour ("4.5u 3 min ago").
- **Sending** (`S.logSending`) until the phone has it → **Logged** (`S.logDone`): check, "Logged 4.5u rapid", the quiet
  line, *Undo* for 10 s (START; a ring counts down).
- **Phone out of reach**: *Not logged yet* (§6.1), after 8 s without an answer or at once when Garmin has no phone; by itself it closes to page 1 after 10 s,
  where the line is.
- **The phone's question** (*Already logged by your pen?*) about an entry it got while nobody looked, or one left with BACK: the
  glance says *The phone has a question*, and the app asks it when it opens on page 1, until it is answered (after an alert that
  rings; never over what a notification's action or the Log complication opened it for).
- **Not logged** (`S.logLost`, #429): what left the outbox without getting into the log (the phone answered `when` or `off`, payload
  README *What waited for a key*; it waited too long for the outbox's room). The warning mark in the high colour, *Not logged*
  (*Not logged: 3* when there are more), the newest one with its time in its kind's colour, and *Log what's missing on your phone*, or
  *The phone takes no entries now*. One of over a day ago has its day instead, and no advice: nothing can be logged that far back. At
  once when the person is looking, else the glance says *Not logged* and the app shows it over page 1 when it opens (after the
  phone's question). It stays until a press (START, BACK, a tap), and with it the glance's line goes; that goes by itself once the
  person has logged it from the phone's list, or it would be logged once more. No buzz, no notification: the phone has one, silent.

### 6.1 What waits for the phone

The owner, 26 December 2026: "in the garmin app i dont have any way to see the pending treatments (would be useful if we know they dont always work
instantly)". An entry, a mute or an *Undo* the phone hasn't answered is seen where a person looks, with what it is, since when it waits and what they
can do. It is the *Muted* page's layout (§7) and the list's rows, with the Pebble app's words
([`../pebble/SPEC.md`](../pebble/SPEC.md) "What waits for the phone").

- **Page 1**: in the clock's place, the kind's mark and *5g not logged yet* (xtiny, ink); a mute *Not muted yet* with the crossed bell, *Undo* *Not undone yet*;
  several *2 not logged yet*, with a mute among them *3 not sent yet*. Also while a pill is up: the low that asks for carbs doesn't know about the
  ones that wait. Where it doesn't fit: *5g waiting*, then *5g* with the crossed phone. A tap opens it. The glance keeps its words (§3).
- **The one list**: the same words in the title's place, on a card when selected. The other rows keep their places and the first kind stays selected (START twice still
  logs); UP from it, DOWN from the last row or a tap reach this one.
- **One of them** (`S.waits`): the crossed phone; *Not logged yet* / *Not muted yet* / *Not unmuted yet* / *Not undone yet* / *Not sent yet* (medium); what and
  when in the kind's colour, *5g carbs · 11:02* (tiny; its day once it is a day old); *Waiting for 12 min*, for what silences *Waits 11:02 to 11:12* (§7's 10 minutes);
  two buttons, **Send now** and **Undo**; under them what makes it go (xtiny). Opening it tries at once, and it turns into *Logged* (or the phone's question, or *Not
  logged*) while the person looks, also when the background sent it.

| When | Under the buttons |
|---|---|
| the phone is away | *Goes by itself when your phone is near*; a mute *Lows still ring until your phone is near*; an undo *Still logged until your phone is near* |
| Garmin has the phone, and Sukrara didn't answer | *No answer: open Sukrara on your phone* |
| no key yet, or another phone's (#429) | *Log it on your phone: can't be sent yet* (a mute: *Do it on your phone …*); **Send now** greyed. It is never logged by itself (§13.1) |
| another version (§4.4) | *Update Sukrara on your phone* / *Update this app*; **Send now** greyed |
| an undo of what may have arrived (below) | *May be on your phone: undone when near* |

- **Undo while it waits** takes it back for good: *Undone*, and it can never arrive afterwards (payload README *Taking back what waits*). When Garmin may have carried it already,
  its undo goes to the phone instead, at once: *Undone* once the phone says so, else *Not undone yet* waits in its place, with *Send now* only. When it has just
  arrived, the page is *Logged* with its own *Undo*. A mute that may have arrived is followed by *Unmute*; *Unmute* itself has no way back then: *Your phone may
  have done it*.
- **Two or more** (`S.waitList`): *Waiting*, a row each, the oldest first (*5g carbs* · 11:02), four at once, a chevron where more are above or below. After one is done with, back
  here; after the last one, page 1.
- **The same kind in the last 15 min** (§6) counts one that waits: the phone's messages don't have it yet.
- BACK leaves it waiting.

## 7. Mute, alerts

- **Mute** (`S.muteLengths` → `S.muteDone` → `S.muted`): from the list, all alerts (very low and no data too, as the
  phone's Mute all): 15 min · 30 min · 1 h · 2 h · Until I unmute; from an alert, that side only (15 min – 2 h). It mutes
  the phone's alerts and the watch's (the phone runs them; a watch → phone command). Done: the off bell, "Alerts muted ·
  for 30 min · until 21:11", *Undo* 10 s. While muted: the pill everywhere, the list's *Muted 1h 20m* → *Unmute* (primary)
  / *Change time*.
- **Only while the phone can't say it** (#248; the owner, 2026-11-23: "only … if the phone is locked and at the same
  time i get the phone notification. otherwise it makes alarm fatigue"): every alert on the watch (Garmin's
  notification, the app's alert, the data field's) is for an alert that rang with the phone locked and is still up
  there, unseen (an unlock takes it off; a relock brings it back only with its next ring). The phone decides it (the
  payload's `ring`, contracts/alerts SPEC §1 "On the wrist") and pushes at once on an unlock; the watch only obeys
  `ring`. One that the phone couldn't sound buzzes again each time the phone tries it (#377, payload README "A ring tried again"). With the phone in hand the watch stays quiet: the value,
  its colour and the pill as always, no buzz, no alert screen (one open closes, the alert stays on the phone).
- **Garmin's notification** (`S.wake`, the background's `showNotification`, `dismissPrevious`): the app's alert as far
  as Garmin's notification goes (§14.7: Garmin lays it out in its own type and places). Its icon is the alert's bell in
  the alert's colour, the alert screen in small (a ring of the colour; very low and extremely high a disc of it, the
  bell white, black on MIP; a rate alert the value's band, no data grey; one picture per colour at the launcher icon's
  size), the title "Low 62" (the word and the value), the subtitle "Falling · 20:41" (the trend's words, left out after
  a rate alert's own, then the reading's time), three actions: *Treatment*, *Remind less*, *Mute lows 30m*. Each opens
  the app with the action; Remind less and Mute send it, say in a toast what the phone answered (*Lows muted for 30 min*, *Not
  sent*, or *Waiting for the phone* after 8 s; never "muted" before it is) and close; the notification itself opens the
  app's alert (`S.alert`), the designed screen. The background shows it first thing in its run, before it stores
  anything.
- **The app's alert** (`S.alert`, the app open; it vibrates itself): the alert's word with the bell, the value with
  **Aura's sparkline** (watch setting *Sparkline on alerts*, on by default; off: value + arrow, bigger), then the phone's
  three as buttons: *Treatment* (filled, the side's kind: carbs for lows, rapid for highs; START), *Remind less* / *Remind
  as usual* (shown only when it would slow anything; the interval under the buttons once relaxed), *Mute*. Very low and
  extremely high: the whole screen in the band's colour, everything white (Aura's very-low block); otherwise a 10 px
  ring in the colour. Treatment opens the amount on that kind with the usual amounts.
- **An old press never silences** (#429; payload README *Mute from the watch*): *Mute* and *Remind less* wait 10 minutes at most for
  a phone out of reach (*Not muted yet*, §6.1), then they leave the outbox and the alerts go on; *Unmute* and *Remind as usual*
  wait on, as entries do, unless the person muted on the phone since. The phone holds the watch to it.
- **Remind less** (`S.remindDone`): "Lows: remind less · Reminders every 30 min", *Undo* 10 s.
- Copy is informational (Garmin's store rule): it says what is happening, never promises more.

## 8. The watch's last treatment

**The widget's**, one source of truth (the owner, 2026-11-22: "follow whatever app settings does for the widget… a
single source of truth, so they are synced"): the card's last treatment (`LastTreatment`, the payload's `last` chain:
running rapid insulin, the one covering the alert, else the newest rapid (4 h) or carbs (3 min per gram, 30 min – 3 h);
never long-acting or notes) and the phone's settings for it as resolved for the watch (`graph.last` on / off,
`graph.lastElse` = what the slot shows meanwhile, the payload's `else`). The watch shows **one** treatment, never the
amount: the first item of the first step of `last` whose end is still ahead at every draw (so it goes on time with the
phone away). Drawn as a stack the size of a ring (`lastStack`): the kind's mark (▼ rapid filled, ● carbs) in its
colour, then the time since in Sukrara's short durations, split over two lines from 1 h ("1h" / "5m"). Long-acting
shows on the watch when it shows on the widget: a change to the rule changes both.

## 8b. The pump (docs/54 P3)

A pump user's places follow the card's pump card (docs/50 "Slots and their priority"): **active insulin first** (the
card's shape), then the pump's **state** while it runs, then the last treatment (never rapid insulin: the pump's active
insulin covers it; the meal's carbs keep their place), then the main metric; no `else`, no second metric. So page 1
and the glance show active insulin on the right and the state, else the carbs, else the main metric on the left.
- **Active insulin** (`iobStack`, a ring's room): a drop in rapid insulin's colour over the amount as the card writes it
  ("2.4u", "0.25u": `SukraraFace.units`). **Old** (the pump's data past its source's step, the payload's `old`): the
  drop's outline left of the amount struck through, both grey, its age under it ("15m"), as the card's "22m ago".
  **Lost** (`lost`, the card's "no data"): no pump place; the places are a phone's without a pump until the next message.
  A source that sends no active insulin (the iLet): no such place, its state first.
- **The state** (`modeStack`): a small square in the state's colour (a stop red, more insulin amber, less violet, sleep
  indigo, a pause or the automation's limit grey) over its word or value as the phone's card says it, in the phone's
  language (*Paused*, *Stopped*, *Sleep*, "+35%", her own name); a word wider than the place goes on two lines at its
  first space. It goes when the pump's data turns old or at its set end (the phone's next message says what follows).
- Nothing to set: the places follow the phone (no pump on the phone, no pump place); no phone path on the watch.

## 9. Data field (`S.df*`)

Its own store app; the phone sends it its own data (≤ 3 h). No input. Label *GLUCOSE* (xtiny, soft), the reading's time
xtiny, the value Atkinson; *Waiting for phone* / *No reading since* tiny, else xtiny.
- **Aura's sparkline** (§6.5 of Aura's SPEC, `auraSpark`, scaled by `sc` per slot): log time axis (the newest 10 min
  widest; up to 3 h as the width allows), 0.6·sc px per mg/dL never rescaled, the window panning on the last hour,
  overflow fading, the limits dotted with the very-good band at 9 %, the trend ray, the end dot. Whole page: the value
  (116) over the sparkline (sc 1.4); half / band: value and sparkline side by side, centred (Aura's row); quarter / cap:
  value + arrow only.
- **Low / very low**: the slot becomes a block in the band's colour, the value white. Old: struck. Late: the reading's
  time.
- **No reading for 20 min**: "---"; on the whole page *No reading since* + the reading's time.
- **Its own alert** (`S.dfAlert`, `DataField.showAlert` + vibration; on per activity in its Alerts › Connect IQ), for
  every kind the phone rings with its notification up while the phone is locked (§7; in an activity the phone is
  mostly in a pocket): the whole page in the level's colour (a rate alert: the value's band; no data: grey), the
  bell and the word (medium, smaller where the circle cuts it at its top), the value + arrow, "Sukrara · now" (tiny,
  smaller where it reaches the edge). Ink white on the low side, else black or white by contrast
  (`inkOn`); an old value struck in that ink.
- **Always its own black ground**, whatever the activity's colours (no light design).
- **Where the slot is**: Connect IQ gives a field its size, not its place; the field works it out from which edges the
  screen cuts (`obscurity`).
- ***Record glucose***: the value into the activity's file at each new reading until it's old (`g.old`, as on the screen); then
  Garmin's "no value", so the file never carries an old value as current.

## 10. Complications (the watch app publishes four, for any face)

| # | Long label | Short | Value (String, Latin letters and digits only) | Unit | Ranges | Icon | Selecting it opens |
|---|---|---|---|---|---|---|---|
| 0 | CGM-GB-value (Face It: "Sukrara glucose"; the glance folder's preview) | CGM | "175", "9.7", "LO", "HI"; "---" when old (`g.old`), about to stand there old (below), no data, warming up | null | null | a drop | the app |
| 1 | CGM-GB-data | D-DATA | the same | null | [unit, trend 0–9, low, high, very low, very high, reading time, `g.old`, reading time +1200 s] | a drop | the app |
| 2 | CGM-GB-graph | D-GRAPH | the same | null | 288 values, 24 h every 5 min, newest first (past 12 h the history is every 10 min: a mark between two is their mean) | a drop | the app |
| 3 | Sukrara log (Face It: "Sukrara log") | LOG (fixed) | §8's treatment as the watch setting *Log complication shows* says: the time since "1h 5m" (default), the amount "4.5u", or both "4.5u 1h5m"; else "Log" | null | null | the app's insulin pen (Android `ds_ic_dia_pen`) | the one list |

- Glucose keeps CGM+ GB's name so it is the generic one and CGM+ GB faces find it too (their code reads only the value).
- **Never old as current**: the background republishes when the reading turns old (`g.old`), phone or not. Garmin starts
  it 5 min after its last run at the soonest, so with the phone's messages lost and only the fetch left:
  - a source every 5 minutes: the fetch comes when a reading turns old, with the next one just in, and stays in step with
    it. Out of step, a value the next run can't take away within 1 min of `g.old` is "---" at once, and that run waits
    (9 min at most) until it is in step;
  - a source every minute: no better time exists, so a value stays until the next run, before 10 min from its reading.
- The trend: in CGM-GB-data only; Garmin's system fonts don't draw arrows (§13, decided 5).

## 11. Settings (the watch is a place, docs/38)

*Same as the app* until the watch gets its own value, set on the phone (Share with apps › Garmin › *Sukrara on your
watch* › *Sukrara*); the phone resolves and sends them: metrics (main / second / third, last treatment, no recent treatment, ring
order, number in the ring, rewards), the chart's time, treatment marks, the % column, the report period
(switchable on the watch, not saved). Watch-only: *Sparkline on alerts* (on), *Log complication shows* (time since);
the data field's *Record glucose* (on: its value every reading in the activity's file, Garmin Connect's chart).
Never per watch: unit, limits, alerts.
The phone tells the watches apart by the payload's `w` (push only), which the app sends back on its fetch (`&w=`).

## 12. States and exits (for FEATURES.md)

Waiting for the phone (§4.3) → *Open on phone* (*Look at your phone*, 5 s) / BACK; it leaves by itself on the
phone's first message. Glance → select → the app. App page 1 ↔ page 2 (UP / DOWN, swipe); BACK leaves the app. START → the one list → a kind →
amount → hold to log (let go: back to the amount; BACK: the list) → logged (*Undo* 10 s), *Not logged yet* (§6.1: *Send now*, *Undo*, BACK: it waits on;
untouched, page 1 after 10 s) or not logged (§6; at once, or the glance's *Not logged* → open the app; START, BACK or a tap: seen, gone from both). The list's
*Mute alerts* → a length → muted (*Undo* 10 s) or *Not muted yet* (§6.1); page 1's line or the list's first row → what waits: one of them, or the list of them →
one (*Send now* / *Undo* / BACK); *Muted* → *Unmute* / *Change time* / BACK. Garmin's notification →
open (the app's alert) / Treatment (the amount) / Remind less / Mute (toast, close) / dismiss. The app's alert → Treatment / Remind less ↔ Remind as
usual / Mute (lengths) / BACK (the alert stays on the phone). Data field: no input; its alert dismisses as Garmin's do.
Another version (§4.4) → *Open on phone* (*Look at your phone*, 5 s) / BACK; it leaves by itself at the first payload
of this version. The pump's places (§8b) have no input of their own: they come with a pump linked on the phone and go
when it is unlinked, its data is lost, or (the state) when it ends; old data is struck with its age.

## 13. Decided, and open

Decided (the owner, 2026-11-22):
1. **Logging with the phone out of reach**: the watch keeps the entry with its own time and sends it when the phone is
   back (`S.waits`, *Not logged yet*); the phone's same-kind check runs when it arrives. That is for what is logged:
   a mute doesn't wait (§7). And for a watch that can sign what it sends, which is every one that has had a message with the phone's key: an
   entry that waited for that key, also with the phone at hand, isn't logged by itself (#429, payload README *What waited for a
   key*); the phone lists it and the watch says *Not logged* (§6).
2. **Two buzzes**: Sukrara's own alert on the watch (with its buttons); the Garmin page tells the person to switch
   Sukrara off in Garmin Connect's notifications. Watches without `showNotification` (API 5.0: Venu 2 family, Venu
   Sq 2, D2 Air X10) keep Garmin Connect's forwarded one.
3. **The data field writes glucose into the activity file** (Garmin Connect charts it), on by default; a data-field
   setting turns it off.
4. **The last treatment** follows the widget (§8): no rule or duration of the watch's own.
5. **No arrows in complication values** (tested 2026-11-22): in the simulator (Descent Mk3 43, SDK 9.3.0) every one of
   Garmin's 29 system fonts draws → ↗ ↘ ↑ ↓ as the replacement diamond (text fonts) or a box (number-only fonts), and
   none of the system font files of the fēnix 8 47, Venu 3 and FR 265S contains them. The trend stays in CGM-GB-data.
   The number-only fonts also draw "LO" / "HI" as boxes ("---" and "5.4" render): a face that draws a complication in
   one shows those as boxes; Sukrara keeps the honest words.
6. **The watch alerts only while the phone can't** (the owner, 2026-11-23, #248): the alert rang with the phone locked
   and its notification is still up on it, unseen (no unlock since), else quiet on the wrist (no double alert in the
   hand: alarm fatigue). Decided on the phone,
   carried by `ring` (its meaning, not its format: payload version 5 unchanged); the app and the field react to `ring`
   as before. A follower's watch follows the follower's phone.
7. **Words in the watch's own fonts** (#252, 2026-11-23; the owner: "following their guidelines instead of trying to copy
   an artifact pixel to pixel"): every small and body text was under Garmin's smallest system font on all 9 class
   watches (39 – 73 % of `FONT_XTINY`; the 390 design scaled by px, unhinted atlases worst on MIP). Every word is now
   drawn in the watch's system fonts by role, never under `FONT_XTINY` (§14.1); Atkinson stays only for the big numbers
   (value, amount, the alert / done values, the ring numbers). The layout follows the fonts: widths and line heights
   from the watch; what no longer fits takes a smaller role (never under xtiny), wraps, or gives way by a rule (§14.1).
   Measurements and sources: the phase-1 findings (issue #252).

Open:
1. The name **CGM-GB-value** in the fēnix 8's own face editor, and Face It's rendering (a real watch).

**Not designed yet**: the Instinct 3 Solar / Instinct E mono layouts (1 bit, 32 KB glance and field; #221); Aura's
two top fields and more field options (#240, design-first in `aura.js`).

## 14. Screen classes

The 390 × 390 design (§1–§12) on every screen the manifests target (docs/47 §9: 73 products, API 5+, all but the 1-bit
Instinct 3 Solar / E). The reference is `app.js` with `cfg.cls` (its table `CLS`: one watch per class, read from that
watch's SDK 9.3 device files: screen, panel, touch, the glance's icon and content areas, the data-field slots, the
button angles); `tools/watchface/app-build.mjs` renders one case per screen of §1 (its `PICTURED`) on each into
`docs/img/app/ref/<class>/`, and every case on demand (`--all <dir>`, `--sheets <dir>`: a folder outside the repo).

| Class | Reference watch (cls) | Same screen | Pictures |
|---|---|---|---|
| Round AMOLED 360 | FR 265S (`r360`) | Venu 2S | [`round-360/`](../../../docs/img/app/ref/round-360/) |
| Round AMOLED 390 | Descent Mk3 43 (`r390`, the design) | docs/47 §9's 19 | [`round-390/`](../../../docs/img/app/ref/round-390/) |
| Round AMOLED 416 | fēnix 8 43 (`r416`) | epix 2 / Pro 47, fēnix 9 43 / Pro 43, fēnix E, FR 265, Venu 2 / 2 Plus, D2 Air X10, D2 Mach 1, Approach S72 43, Instinct 3 AMOLED 50 | [`round-416/`](../../../docs/img/app/ref/round-416/) |
| Round AMOLED 454 | fēnix 8 47 / 51 (`r454`) | fēnix 8 Pro, fēnix 9 47 / Pro 47, Descent Mk3 51, epix Pro 51, FR 965 / 970 / 570 47, Venu 3, Venu 4 45, MARQ 3, D2 Mach 2, Approach S70 47 / S72 47 | [`round-454/`](../../../docs/img/app/ref/round-454/) |
| Round AMOLED 466 | fēnix 9 Pro 51 (`r466`) | — | [`round-466/`](../../../docs/img/app/ref/round-466/) |
| Round MIP 218 | FR 255S (`m218`, no touch) | FR 255S Music | [`mip-218/`](../../../docs/img/app/ref/mip-218/) |
| Round MIP 240 | fēnix 7S (`m240`) | fēnix 7S Pro | [`mip-240/`](../../../docs/img/app/ref/mip-240/) |
| Round MIP 260 | fēnix 7 (`m260`) | fēnix 7 Pro, FR 255 / 955, fēnix 8 Solar 47, fēnix 9 Pro Solar 47 | [`mip-260/`](../../../docs/img/app/ref/mip-260/) |
| Round MIP 280 | fēnix 7X (`m280`) | fēnix 7X Pro, enduro 3 / 4, fēnix 8 Solar 51, fēnix 9 Pro Solar 51 | [`mip-280/`](../../../docs/img/app/ref/mip-280/) |
| Rectangle 320 × 360 | Venu Sq 2 (`sq2`) | Venu Sq 2 Music | [`rect-venu-sq2/`](../../../docs/img/app/ref/rect-venu-sq2/) |
| Rectangle 448 × 486 | Venu X1 (`x1`) | — | [`rect-venu-x1/`](../../../docs/img/app/ref/rect-venu-x1/) |

### 14.1 What scales and what doesn't (every class)
- **Layout units.** Round classes draw the 390's layout × s (s = W / 390: 0.56 – 1.19). Rectangles have their own
  layouts in the Venu Sq 2's px (s = 1; Venu X1 1.2, its extra room going to the layout, §14.5).
- **Type: the watch's fonts** (§13 decided 7; Garmin's UX guidelines, Typography: "The system fonts that come with the
  device have been tested for readability for the device and should be used whenever possible"). Every word is drawn
  in the watch's system font of its role, never smaller than `FONT_XTINY` (≈ 1.4 – 1.8 mm cap, 15 – 21′ at 30 cm: the
  ergonomic minimum):

  | Role | Font | For |
  |---|---|---|
  | xtiny | `FONT_XTINY` | fine print: the chart's hours, 70 / 180 and % shares, the list's detail, goal chips, pills, the sensor's days, the data field's label and time, footnotes |
  | tiny | `FONT_TINY` | sub-lines and body: the clock, *Ready at*, the quiet line, *Sending to your phone*, the done screens' second line |
  | small | `FONT_SMALL` | list items, buttons, the amount's chips, the report's numbers |
  | medium | `FONT_MEDIUM` | titles: the done screens, the alert's word, *Waiting for your phone* |
  | glance | `FONT_GLANCE` (`FONT_XTINY` where a watch lacks it) | every word of the glance |

  An icon beside a word (the alert's bell, the answers' marks) is drawn about as tall as the word's capitals (its box
  1.1 – 1.2 × them); a pill or chip is as wide as its word needs. A text that doesn't fit its width takes the next smaller role, down to xtiny and never below (`fitRole`); paragraphs
  wrap to the fewest lines, as even as they come (`wrap`; the watch the same, measuring its own fonts). **Atkinson** (the `n` atlases, digits and `.:-LOHIug`) stays
  only for the big numbers: the value, the amount and its unit, the alert / done values, the ring numbers, the
  no-reading time; they snap to the class's atlas set (`ATLAS`, `snapFont`: AMOLED 14, 16 … 32 (every 2), 36, 40 … 64
  (every 4), 72 … 136 (every 8), 148; MIP 12, 14 … 24, 28, 32 … 48, 56 … 88; the 390 keeps its approved sizes).
  `app-build.mjs --check` fails on a word in Atkinson or under the class's xtiny (`smallWords`). The references draw the
  words in Roboto Condensed Bold (the CDPG bitmap watches: MIP, Descent) or Roboto Regular (the TTF AMOLEDs, the Venu
  Sq 2) from `apps/garmin/fonts` (OFL) as stand-ins for Garmin's font files, which can't be shipped: each class's
  `TYPE` holds every role's height, ascent, cap and measured width on its reference watch (SDK 9.3 simulator), and each
  word is stretched to that width. The watch never reads `TYPE`: it measures its own fonts.

  | Class (watch) | xtiny h / cap | tiny | small | medium | glance |
  |---|---|---|---|---|---|
  | r390 Descent Mk3 43 (cond) | 29 / 17 | 39 / 23 | 44 / 26 | 51 / 30 | 33 / 19 |
  | r360 FR 265S (reg) | 29 / 18 | 39 / 24 | 43 / 27 | 50 / 30 | 34 / 21 |
  | r416 fēnix 8 43 (reg) | 34 / 21 | 43 / 27 | 50 / 30 | 58 / 35 | 39 / 24 |
  | r454 fēnix 8 47, r466 fēnix 9 Pro 51, x1 Venu X1 (reg) | 37 / 22 | 47 / 29 | 53 / 32 | 61 / 37 | 42 / 26 (X1 37 / 22) |
  | m218 FR 255S (cond) | 19 / 11 | 23 / 13 | 26 / 16 | 32 / 18 | 19 / 11 |
  | m260 fēnix 7 (cond) | 19 / 11 | 29 / 16 | 32 / 18 | 37 / 22 | 22 / 12 |
  | m240 fēnix 7S, m280 fēnix 7X (cond; from their fonts' sizes, not measured) | 19 / 11 | 27 / 15, 30 / 17 | 30 / 17, 34 / 20 | 34 / 20, 38 / 23 | 22 / 12 |
  | sq2 Venu Sq 2 (reg) | 39 / 23 | 44 / 26 | 51 / 30 | 59 / 34 | 44 / 26 |
- **Strokes**: AMOLED × s to the half px, never under 1; MIP whole px, hairlines (≤ 1.6 at 390) 1 px, everything else
  ≥ 2 px (rings 4, the chart's line 2 – 3, the rims 5 – 7).
- **Physical size**: the AMOLEDs are 310 – 327 ppi, the MIPs 202 ppi, so a MIP pixel is 1.6× larger: the 260's
  layout is 0.67× the 390's in px but 1.07× in mm. Words take the watch's own fonts (above), whose sizes Garmin set per
  device for legibility; only the drawings scale by s.
- **The glance's places** (`S.glance`): the same two as page 1, the main metric's ring and then the last treatment
  (else the second metric, dimmed); never a third. They are decided per class, never per reading: a class keeps both
  when the widest value (288 and its arrow) fits beside them at the smallest value size (58 → 46; 54 → 42 with a row
  under it); otherwise it shows the main ring only, always. Every class keeps both today. The value then takes the
  largest size that fits beside them (the 390: 58 for 175, 52 for 288).
- **Text stays inside the screen and clear of the rim**: every text's box lies 2 px inside the screen's shape, and
  inside the rim where the screen draws one (`clippedTexts`; `app-build.mjs --check` lists any, and the build fails on
  one). Where a screen can't fit something, it gives way by a rule: the alert's value + sparkline narrows the
  sparkline (132 → 96 units), then the value (84 → 68); the alert's *Reminders every 30 min* line under the buttons is
  left out where it would reach the rim (the button's *Remind as usual* already says it); a centred line fits the
  screen's width where it stands (`edgeX`: a smaller role, never under xtiny), the muted page's footnote wraps; the
  report's *very good* is left out where even xtiny doesn't fit beside its chip (the Venu Sq 2; the phone's report has
  it); the report's three numbers (average, GMI, CV) never overlap: where their columns don't fit, the goal marks give
  way first (the name then in the goal's colour, green met, orange not), then the numbers' size (small → tiny →
  xtiny; `numsRow`); the mute lengths share the room under their title; the glance mock's Garmin rows (Heart Rate, Body Battery) are
  left out where the circle would cut them.
- **The chart's height** scales with s; the hours row and the % labels are in the watch's xtiny, so its plot keeps
  what's left. The drop rules (§14.3) give it back its width.

### 14.2 Round AMOLED 360 / 416 / 454 / 466
The 390 scaled. Only the glance and the data field take their device's own geometry:
- **Glance**: the device's content area (`ga`) with the 390's glance (248 × 103) scaled to the tighter of its height
  and width: FR 265S 240 × 104 (scale 0.97), fēnix 8 43 325 × 122 (1.18), fēnix 8 47 349 × 130 (1.26), fēnix 9 Pro 51
  359 × 130 (1.26); the icon area (`gi`) is the device's (40 – 60 px). The epix / FR 265 / Venu style 416 glances
  (274 × 103) take the same rule. Value 50 – 68 px, both places on every one.
- **Data field**: by slot room (§14.4), from the device's own layouts.
- **Buttons**: the class's angles (START 60 – 63°, BACK 118 – 122°, UP 268 – 271°, DOWN 238 – 242°).
- **Two-button rounds** (Venu 2 / 2S / 2 Plus / 3 / 3S / 4, vívoactive 5 / 6, Approach S50 / S72, D2 Air X10; Approach
  S70 has MENU too): no UP / DOWN. Page 1 ↔ 2 and the amount by swipe and tap (the chevrons are the targets; the + / −
  hints go, `cfg.buttons: 'two'`). The D2 Air X10's top button sends no onSelect (device file): hold to log is a touch
  hold there.
- **Buttons only**: Instinct 3 AMOLED 45 / 50 and Crossover AMOLED (390 / 416) have no touch: everything already works
  with buttons (UP / DOWN pages and amounts, START opens and holds to log, BACK leaves). Their glances have no icon
  area (320 × 99, 340 × 92): the content starts at the left. Hold to log starts at their START (69°).

### 14.3 Round MIP, 64 colours (218 / 240 / 260 / 280)
- **Palette** (`PAL_MIP`), each AMOLED token to one of the 64 (channels 00 / 55 / AA / FF), picked for hue and
  sunlight, not nearest: ink FFFFFF, soft AAAAAA, dim / faint 555555 (dim is never text: text in dim draws AAAAAA),
  grid 555555 dithered 50 %, grey AAAAAA (old is also struck / hollow), very low FF0000, low FF5555, tight 00FF55,
  target AAFF00, high FFAA00, very high FF5500, extremely high FF55FF, rapid 55AAFF, long AAAAFF, carbs FFAA55, note
  AAAAAA, on-colour 000000.
- **No alpha**: every tint becomes one of three things. A solid where the tint is ≥ 60 % (the low block 85 % → FF5555);
  an **outline** where text sits on it (the tonal pill → a 2 px outline in the kind's colour; `card2`, a selected row /
  chip / secondary button → black with a 2 px AAAAAA outline); a **dither** where it's a background area (the chart's
  very-good band 13 % → 005500 checkerboard, good 7.5 % → 005500 one pixel in four, the sparkline's band, the remind /
  mute discs, the % column's mask). Partial strokes (the sparkline's overflow fade) step to the colour × 0.55 (555555
  at least). The references run the whole screen through a 64-colour filter, so anti-aliased edges show as the panel
  shows them.
- **Blocks**: the ink on a colour block is white or black, whichever has the higher contrast (`inkOn`): very low
  FF0000 → black 5.3 : 1 (white 4.0); low FF5555 → black 6.7 (white 3.1); extremely high FF55FF → black 8.0 (white
  2.6). The block's secondary buttons become outlines in that ink.
- **No always-on dimming**: MIP is always on in full colour; no AOD palette, no luminance budget. (AMOLED: the data
  field keeps Aura's always-on palette while the activity screen dims.)
- **Contrast** (WCAG, on black): ink 21, soft / grey / note 9.0, low 6.7, very high 6.6, very low 5.3, extremely high
  8.0, rapid 8.6, long 9.9, carbs 11.1, high 11.0, tight 15.4, target 17.0; dim 2.8 (marks only, never text). On the
  very-good band's dither (005500 at most): ink 9.1, every band colour ≥ 2.8, the line drawn over it in full. Pairs that
  are close in colour carry a second cue, as on AMOLED: tight / target (1.1, hue) sit in the same band anyway; high /
  carbs (1.0) — carbs always has its ● mark; low / very high (1.0) sit at opposite ends of the chart and carry words.
- **Smaller screens, what goes first** (`drops()`), page 1: the sensor's days (≤ 260, MIP), then the % column and the
  chart's 70 / 180 labels (≤ 240: the dashed lines stay, the plot takes their width), then the clock (218). Never: the
  value, the arrow, the two places, the chart, the pill, the page dots.
- **Glance**: content only 63 px high on the fēnix 7 family (151 / 171 / 191 wide), 93 on FR 255 / 955, 81 – 88 on fēnix
  8 Solar / enduro, 140 × 79 on FR 255S: the 390 glance at 0.56 – 0.79; value 32 – 42 px (28 – 32 on the FR 255S),
  rings r 13 – 16 px with 12 – 16 px numbers; both places on every one.
- **FR 255 / 255S**: buttons only (as the Instinct AMOLEDs).

### 14.4 The data field: the form by slot room
One rule on every class (`S.dfSlot`, `fitBox`): **whole** when the slot is the screen (the 390's whole page);
**value + sparkline** when a box of **260 × 100 units** (× s px) fits inside the slot and the screen (the box sits at
the slot's side toward the centre, as wide as the circle allows there); otherwise **value + arrow**, the largest atlas
size that fits (label row, xtiny, when ≥ 64 units high). Every size the layout computes snaps to the class's atlas set, the
390 included (76.8 → 80); the approved fixed sizes stay. The 390's half and band are side by side, its quarter and cap
value-only, and so on every round class, AMOLED and MIP (the thresholds are in units, so the MIP slots, 0.56 – 0.72×
in px, keep the 390's forms). Rectangles have no obscured edges: the Venu Sq 2's 97 px slots are under 100 (band and
the 4-field top value-only, half side by side); the Venu X1's 169 / 173 px band and top go side by side. Low / very
low: the slot is the band's block with `inkOn`, cut by the screen's shape like every slot (the field's text keeps
inside it, §14.1).

### 14.5 Rectangles (Venu Sq 2, Venu X1)
Their own layouts in `R` (`R.appA`, `R.appNums`, `R.actions`, `R.logAmount`), the rest the round screens with the
rectangle's edge (`rim`, `full`):
- **Glance**: full-width rows, the icon at the left edge (Sq 2: 40 px at x 0; X1 65 px), content 254 × 114 / 314 × 150.
- **Page 1**: the corners hold the two places (main right, the next left) beside the clock; the value + arrow gets the
  whole width (96 units); the chart runs edge to edge (x −116 … 126 on the Sq 2, 120 units high; the X1's 295 × 165), the % column and its
  shares on the left, 70 / 180 on the right; the pill / sensor row at the bottom; the page dots in the bottom-left
  corner.
- **Page 2**: chips across the top, the stacked bar down the left edge, the three shares (name tiny and number small on
  one line, the goal chip under it), then average / GMI / CV across the bottom; the rows share the height the fonts
  leave.
- **The list**: full-width rows (selected 64 high), the last entry right-aligned; Sukrara top-left.
- **Amount**: no UP / DOWN: the chevrons are full-width buttons above and below the number (tap; swipe up / down too),
  the usual amounts, *Now*.
- **Hold to log / sending / logged / alerts / mute**: the round screens; the rim is the screen's rounded rectangle and
  hold to log fills it clockwise from START (the top-right button). Alert buttons widen to the screen.
- **Data field**: §14.4.
- **Buttons**: START top right, BACK bottom right; the hints are bars on the right edge at the button's height (Garmin's
  `hint_button_right_top / bottom`). Swipes: up / down pages, right = BACK. The Venu Sq 2's top button has no onSelect
  in the device file: hold to log is a touch hold there (test on the watch).

### 14.6 Every screen per class
| Screen (§1) | Round AMOLED 360 – 466 | Round MIP 218 – 280 | Rectangles |
|---|---|---|---|
| Glance | the device's content area (§14.2), both places | 63 – 93 px high, both places | full-width row, both places |
| Page 1 | scaled | scaled, drops (§14.3) | own (§14.5) |
| Page 2 | scaled | scaled | own |
| The list | scaled | scaled, selected row outlined | own |
| Amount | scaled (two-button: no + / −) | scaled | own, chevron buttons |
| Hold to log, sending, logged, queued, not logged | scaled, rim from START | scaled | rounded-rect rim from START |
| Mute: lengths, muted, undo | scaled | scaled, outlines | the round ones, full width |
| Garmin's notification | Garmin's (illustrative) | Garmin's | Garmin's (none on the Sq 2, API 5.0: §13 decided 2) |
| The app's alert | scaled | block ink by `inkOn` | full-width buttons |
| Data field | by room (§14.4) | by room | by room |
| Complications | the face's | the face's | the face's |


### 14.7 Garmin's notification: what Connect IQ lets the app shape (platform notes)
The app's alert (`S.alert`) needs the app open, and only the person opens it: a background can't start it
(`Background.requestApplicationWake` is a yes / no prompt), can't vibrate (`Attention` isn't in the background) and
can't draw a screen. What it can do is `Notifications.showNotification` (API 5.1+): a title, a subtitle, a body, an
icon and actions, which the watch lays out in its own type, places and colours (and its own buzz, per its
notification settings). So the alert's design reaches it as words and as the icon (§7), and its open is the app's alert.
- **The icon is a picture from the app's resources** (`WatchUi.BitmapResource` / `Graphics.BitmapReference`, scope
  background): a bitmap the background draws at run time (`Graphics.createBufferedBitmap`, which the background may
  call since 5.1) is refused (`UnexpectedTypeException`, SDK 9.3 simulator, 2026-11-23), so the value can't be in it.
- **How watches show it**: full screen on the Descent Mk3 43 (icon at the top, the title, the subtitle small;
  the owner, 2026-11-23); on a Forerunner 955 the subtitle wasn't shown and it didn't buzz, on an epix 2 Pro it buzzed
  ([forum 406092](https://forums.garmin.com/developer/connect-iq/f/discussion/406092/new-notifications-api)). Not on
  the API 5.0 watches (§13 decided 2).
- **The SDK 9.3 simulator crashes** (SIGSEGV) when a notification shows on macOS: its look is checked on a watch.
- Other Connect IQ apps that alert from a background do the same or less: faBolus and Blood Sugar Logger post a plain
  `showNotification` ([faBolus](https://github.com/faBolus-app/faBolusGarmin/blob/HEAD/source/app/BgService.mc),
  [BloodSugar](https://github.com/SebastiaanDenHertog/BloodSugar/blob/HEAD/source/services/BloodSugarNotificationManager.mc)),
  Handsfree a notification whose action opens the app ([Handsfree](https://github.com/grigorye/Handsfree/blob/HEAD/WatchApp/source/BusinessLogic/OpeningAppOnIncomingCall.mc));
  the CGM faces and widgets don't alert on the watch at all (docs/47 §5).
