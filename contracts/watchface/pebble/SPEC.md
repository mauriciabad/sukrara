# Sukrara on a Pebble: the watch app and the watch face

*2026-12-26 · second version, after a review · issue #423 · platform facts and the owner's decisions: [docs/68](../../../docs/68-pebble.md)*

The screens, the buttons, the states and their exits, what each watch gets (§1 to §7), and how it looks (§8), as drawn for the owner's
approval. The owner chooses the face; the rest holds for each of them.

**The rules are Garmin's.** What a value, a trend, a mute, a last treatment, a pump's value, a goal or an outbox means is in
[`app/SPEC.md`](../app/SPEC.md) and [`payload/README.md`](../payload/README.md), and isn't repeated. This file says where Pebble differs.
Words come from [`GLOSSARY.md`](../../../GLOSSARY.md), so *Repeat less*, *graph* and *no readings* here, where the older Garmin drawings say otherwise.

## 1. Ground rules

1. **The phone decides, the watch shows.** The watch works out only ages, countdowns and when a value turns old, from absolute times, at every draw.
2. **Never an old value as current**: struck, grey, a hollow ring for the arrow, and its age in words. 20 min without a reading: no value.
3. **What isn't known isn't drawn.** No line, no land and no arrow where there was no reading: not for a new sensor, not after the last reading, not for LO and HI (no trend).
4. **A range is said three times**, each enough by itself: its word, its shape (§8), its colour. Nothing takes the word away, a mute included.
5. **Buttons first.** Every action has a button. Touch (Time 2, Round 2) only repeats what the button beside it does.
6. **One thing per screen**, words in the watch's own font (Gothic), 18 px and up on the large screens. Atkinson for glucose and amounts.
7. **Every buzz leaves its reason on the screen** until the alert ends or is answered.
8. **Done looks done only when it is.** A tick and the kind's full colour, *Muted* and *Undone* wait for the phone's answer. Until then the screen is plain and says what is true.
9. **Nothing moves by itself** except when a reading arrives or a button is pressed, and then for less than half a second.

## 2. The app's screens

Up and Down move, Select acts, Back leaves. On a screen without an action bar, a half circle at the right edge, at Select's
height, carries the icon of what Select does (the system's own sign on notifications).

| Screen | Shows | Up / Down | Select | Back |
|---|---|---|---|---|
| **Now** (opens first) | clock, value, arrow, the line of §5; 3 h of graph; at the bottom the first that applies: a dose that waits, *Phone out of reach*, the pump's active insulin and state, the last treatment with today's time in range | – / Graph | the list | leaves the app |
| **Graph** | the value small, the graph with its hours, treatments with amounts up to 6 h where they fit | Now / Time in range | time shown: 3, 6, 12, 24 h (starts at the phone's) | leaves the app |
| **Time in range** | above, in, below range, each with its goal met or not | Graph / Averages | period: today, 7, 14, 30 days (not saved) | leaves the app |
| **Averages** | average glucose, GMI, variability, each with its goal | Time in range / – | the same period | leaves the app |
| **The list** | what waits for the phone, first; rapid insulin, long-acting insulin, carbs in the phone's order, each with its last entry; *Lows muted*, *Highs muted* with the time left; *Repeat as usual* for a side that repeats less; *Mute all alerts*, or *All alerts muted* with the time left | rows | opens the row | Now |
| **Amount** | the kind, the amount, the time, *Hold to log*, the mute it brings, the same kind in the last 15 min (one that waits counts) | more / less; held: the next usual amount | **pressed: the time**, with a clock as its icon, and back to the amount, with the kind's mark; **held about 0.8 s: logs it** | where it was opened from (the list, the alert), nothing logged |
| **Sending** | what goes, on a plain screen | – | – | Now; it goes on |
| **Logged** | the entry; the mute it brought | – | undo, 10 s, counted down | Now |
| **Not logged yet** | the entry with its time; what makes it go | – | undo, as long as it waits | Now; it keeps waiting |
| **Your pen logged it** | the pen's dose and time | rows | *Same dose, skip it* / *Another dose, log it* | not logged |
| **Mute** | the side, how long and until when; what else it covers: *Very low too*, *Very high too*, *Very low and no readings too* | longer / shorter: 15, 30 min, 1, 2 h, *Until I unmute* (all alerts only) | mute; once muted: unmute | keeps it as it is; from an alert: the alert |
| **Alert** | the bell and the reason, the value, the arrow, 2 h of graph, the trend's word | log carbs (low side) or rapid insulin (high side) / **opens Mute for this side at 30 min** | the rest: repeat less (or as usual), the other insulin, mute all | leaves it; the alert stays on the phone |
| **Repeat less** | which side and how often | – | undo, 10 s | Now |

- **The amount starts at the first usual one**, else the last one logged.
- **The hold** fills the screen with the kind's colour from Select's side, and only then shows a tick. The amount stays whole all the while: in two colours, what the
  fill has reached changes places, black and white. Letting go drains it; a notification over the app cancels it. Full: *Sending*, plain again.
- **One press never mutes a low.** In Pebble's own notifications Down reads on, so people press it half asleep, and an app the phone has just opened gets a press meant for something else.
  No button counts in the first second after the app opened by itself.
- **Any button ends an alert's vibration**, and does what it always does.
- **A phone that takes no entries** (`log` null): the three kinds stay in the list, greyed, with *This phone can't add treatments*; the cursor starts at the first row that works.
- **Our line in the watch's app list**: a dose that waits (*4.5u not logged yet*); else the last value, the trend's word and the reading's time (*112, steady. 14:35*), written when the app closes, with an end at
  the moment the value turns old. After it: no line.

### What waits for the phone

An app on a Pebble can only send while it is open. So an entry, a mute or an undo that the phone hasn't answered goes when the app is open and the phone in reach,
now or the next time it is opened, and never by itself after Back (the outbox holds it, the phone refuses it after a day). The screens say that and no more:

| | Title | Under it |
|---|---|---|
| a dose | *Not logged yet* | *4.5u rapid, 14:35* · *Goes out with your phone near and this app open* |
| a mute | *Not muted yet* | *Lows still ring* · the same |
| an undo | *Not undone yet* | *4.5u is still logged* · the same |

They come after 10 s without an answer, or at once with the phone out of reach. After Back the dose stands on *Now*, first in the list and in the watch's app list.
Two or more: *2 not logged yet*, one row each. An answer that refuses it (`off`, `when`, `amount`) says so: *Not logged: this phone can't add treatments*, *Not logged: too old*.
The face is an app of its own and can't see it.

### Different from Garmin

| Garmin | Pebble | Why |
|---|---|---|
| Two pages, START always the list | Four screens, Select acts on the one you see | One thing per screen; the graph's hours and the period get a visible button |
| Amount, then *Hold to log* | One screen | Two presses fewer; the time gets a visible place |
| Lengths, then *muted*, then *unmute / change time* | One screen in two states | The same place sets, shows, changes and ends it |
| An alert's *Treatment* | the range's word, *High* | the word is the state, and without colour it has to be there; the button has the kind's mark |
| *Open on phone* | A QR code (§4) | A Pebble app can't open a page on the phone |
| The background sends what waits, every 5 min | only the open app | a Pebble has no such background |
| *Very good*, the distribution column, the second metric, the usual amounts as chips | not here; the usual amounts: Up or Down held | the size of the screen |

## 3. An alert on the wrist

One ring, one way ([docs/68](../../../docs/68-pebble.md) "Decided" P2, "One ring, one way"); `ring` decides, as on Garmin (§7 there):
1. **Sukrara's face is open**: the face vibrates and shows the alert until it ends. It has no buttons: the phone answers it, or the app (Quick Launch opens it at the alert).
2. **Anything else is open**: the phone's notification, drawn by the watch, with its own buttons (#417).
3. **Option, off by default**: the phone opens our app at the *Alert* screen. When the alert ends or is answered on the phone, the app closes by itself; after an answer
   on the wrist it stays until the answer can no longer be taken back, or until Back.

**Falling fast, rising fast**: their words are the title, since the glucose can be in range; the colour and the shape stay the value's. **No readings**: since when, as on *Now*, and the graph as far as it goes; Down mutes all alerts, Up does nothing.

While Quiet Time is on, face and app show it without vibrating, unless its own option (off) says otherwise. The phone rings as always.

## 4. When there is nothing to show

| State | True when | Shows | Way out |
|---|---|---|---|
| Waiting for your phone | no message has ever arrived | Sukrara's icon, *Sukrara for Android sends your glucose here* | by itself at the first message; Select: a QR code to `https://sukrara.mauri.app/pebble/`; Back |
| No sensor yet | Sukrara answers and has no source | *Set up Sukrara on your phone* | by itself; Select asks again; Back |
| Update Sukrara on your phone / Update this app | a payload of another version | the glucose alone, ageing as always, and which app to update; on the face *Update Sukrara* in the line | by itself at the first payload of this version; Select: the list, entries wait on the watch; Back |
| Phone out of reach | the watch has no link to the phone app | the value, ageing; *Phone out of reach* in the bottom row | by itself |
| No readings | 20 min without one | *since 13:05* (past 12 h with the day); the graph as far as it goes | by itself |
| Warming up | the phone says so | *ready at 15:10*, a filling circle, no graph | by itself |
| Sensor ended | the phone says so | *at 13:05*, the graph as far as it goes | by itself |

The watch never names a screen or a setting of the phone.

## 5. The face

- **Always**: the time, the date, the value, the arrow, and one line under the value.
- **The line**, on the face and on *Now*, from left to right, whatever of these is true:
  1. the word out of range, or *Falling fast*, *Rising fast*; a bell before it while the alert rings;
  2. a crossed bell and the time left of a mute that covers this side; in range it says whose: *All, 25m*, *Highs, 50m*;
  3. the reading's age from 2 min.

  An old value has only its age (*12m ago*). When none of the three is true: the pump's active insulin and state, else the last treatment. Its type steps down until the line fits; a word is never cut or left out.
- **States**: in range, out of range (every one), an alert that rings, old, no readings, warming up, sensor ended, another version, each by day and by night.
- **Ringing looks like ringing**: besides the bell, the clock's half changes: Hills' sky takes the range's colour (it turns over when only the trend rings, in range), Tilt's upper half turns over.
- **A timeline event** covers the bottom 51 px of the rectangles (`UnobstructedArea`; not on round watches): the date and Hills' land make room, and the time, the value, the arrow and the line stay whole.
- **No setting on the watch.** What the phone's page offers is designed with that page.
- **Night look**: §6. Times follow the watch's 12 / 24 h.

## 6. Light and dark

Light by default, dark while Quiet Time is on (`quiet_time_is_active()`), for the app and the face. PebbleOS has a dark mode and an accent colour since December 2026,
but SDK 4.44 has no call that reads them. Text size: `preferred_content_size()`, read at start. Left-handed mode turns the whole screen and needs nothing from an app (read in the release notes, not tried).

## 7. What each watch gets

| | Time 2 | Round 2 | Time | Time Round | 2 Duo, Pebble 2 | First Pebble, Steel |
|---|---|---|---|---|---|---|
| Layout | large, rectangle | large, round | small, rectangle | small, round | small, rectangle, two colours | the same |
| The face | whole | whole | whole | whole | whole | whole |
| The app | §2 | §2 | §2 | §2 | §2 | **one screen** |
| Alerts | §3 | §3 | §3 | §3 | §3 | notification and face |
| Line in the app list | yes | yes | yes | yes | yes | no |

- **Round**: the value centred high, the graph across the widest part, the selected row in the middle with its detail, time in range as a thick ring, countdowns along the rim. No date on the Time Round's face.
- **Small**: the same content one text size down; the treatments' amounts leave the graph first; where *78% in range* has no room, a small ring before *78%*.
- **First Pebble** (24 KB): value, arrow, age, word, graph. Up and Down change the time shown, Select asks the phone again, Back leaves. No list, logging, mute or numbers.
- **Unit and language**: both units and both languages fit every screen at their widest (`22.2`, *Hasta que las reactive*). Sizes are chosen per watch and unit, never per reading.

## 8. The look

**The ranges.** The field behind the number has the range's colour, and its edge the range's shape. By day in range is light and by night it is the ground itself, with a green line.

| | Edge | By day and by night | Ink |
|---|---|---|---|
| Very low | waves, two rows | `AA0000` | white |
| Low | waves, one row | `FF5555` | black |
| In range | none | `AAFFAA`; at night black | black; at night white |
| High | peaks, one row | `FFFF00` | black |
| Very high | peaks, two rows | `FFAA00` | black |
| Extremely high | peaks, three rows | `FF55FF` | black |

- **Two colours** (2 Duo, Pebble 2, first Pebble): out of range the field turns over, white on black by day, black on white by night. Edge and word say the rest.
- **Checked as the display shows them**, not as pure colours, with the conversion of Pebble's own screenshot tool, for full colour sight and for protan and deutan eyes (Machado 2009). The nearest pair is
  low and very high, ΔE 31, 25 and 16; the nearest of one side, low and very low, 25 for all three. `FF5500` for very high was 8 from low, and a dark green in range 10 from a dark red very low: neither is used.
- **Marks**: rapid insulin ▼ `0055FF`, long-acting ▽ `5500AA`, carbs ● `FF5500`, as fields `55AAFF`, `AAAAFF`, `FFAA55`. In two colours the shape is the mark.

**The faces**, in px: the clock's and the value's digit height.

| | Time 2 | Round 2 | Time, 2 Duo, first | Time Round |
|---|---|---|---|---|
| **Hills**: clock (Fredoka) / value (Atkinson) | 49 / 49 | 49 / 49 | 38 / 37 | 38 / 33 |
| in mmol/L | 49 / 41 | 49 / 41 | 38 / 33 | 38 / 33 |
| **Tilt**: clock / value (Barlow Condensed) | 47 / 78 | 47 / 78 | 38 / 55 | 38 / 55 |
| **Dial**: value (Atkinson) | 24 | 33 | 19 | 19 |

In mm the value is 6.2 (Hills) and 9.8 (Tilt) on the Time 2, 6.2 and 9.9 on the Round 2, 5.3 and 7.9 on the 2 Duo, 4.7 and 7.8 on the Time Round. Sukrara Aura's is 4.6.

- **Hills**: the land is the last 3 h and ends at the last reading. The sun, at night the moon, stands at the last reading; what lies beyond it is pale and leans with the trend, and is there only while the
  value is current. Over 180 there is snow, under 70 water. Treatments are flags. The ground in front is the field of the ranges.
- **Tilt**: the seam between clock and value leans with the trend, as far as it can without touching a digit. Clock and value stand on the side where the lean leaves room; they change sides only once the trend
  has passed 8° the other way, so a steady glucose doesn't make them jump.
- **Dial**: 8 h round the rim, each reading at its hour, so that nothing old stands beside the hour hand. Its shapes: bars that stick out of the ring when high, into it when low.

## 9. Open

1. The face, and the app as drawn: the owner.
2. Not drawn: the phone's page, large text sizes, 12-hour times, two doses that wait at once, the answers that refuse an entry.
3. To find out on a real watch: the colours in daylight, and how far a hold of 0.8 s is from an accidental one.
4. The website answers 404 to `/PEBBLE/`: the QR code has the address in small letters.
