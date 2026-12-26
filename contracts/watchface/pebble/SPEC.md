# Sukrara on a Pebble: the watch app and the watch face

*2026-12-26 · first version · issue #423 · platform facts and the owner's decisions: [docs/68](../../../docs/68-pebble.md)*

What holds **whatever the look**: the screens, the buttons, the states and their exits, and what each watch gets. The look
is drawn and waits for the owner's approval; colours, sizes and the face's idea are added here once it is approved.

**The rules are Garmin's.** What a value, a trend, a mute, a last treatment, a goal or an outbox means is in
[`app/SPEC.md`](../app/SPEC.md) and [`payload/README.md`](../payload/README.md), and isn't repeated. This file says where Pebble differs.
Words come from [`GLOSSARY.md`](../../../GLOSSARY.md), so *Repeat less*, *graph* and *no readings* here, where the older Garmin drawings say otherwise.

## 1. Ground rules

1. **The phone decides, the watch shows.** The watch works out only ages, countdowns and when a value turns old, from absolute times, at every draw.
2. **Never an old value as current**: struck, grey, a hollow ring for the arrow, and its age in words. 20 min without a reading: no value.
3. **Never colour alone.** Out of range always carries its word. Without colour, the value's area is also turned over (black and white swapped).
4. **Buttons first.** Every action has a button. Touch (Time 2, Round 2) only repeats what the button beside it does.
5. **One thing per screen**, words in the watch's own font (Gothic), 18 px and up on the large screens. Atkinson for glucose and amounts.
6. **Every buzz leaves its reason on the screen** until the alert ends or is answered.
7. **Nothing moves by itself** except when a reading arrives or a button is pressed, and then for less than half a second.

## 2. The app's screens

Up and Down move, Select acts, Back leaves. On a screen without an action bar, a half circle at the right edge, at Select's
height, carries the icon of what Select does (the system's own sign on notifications).

| Screen | Shows | Up / Down | Select | Back |
|---|---|---|---|---|
| **Now** (opens first) | clock, value, arrow, the level's word or the age or the mute; 3 h of graph; the last treatment and today's time in range | – / Graph | the list | leaves the app |
| **Graph** | the value small, the graph with its hours, treatments with amounts up to 6 h | Now / Time in range | time shown: 3, 6, 12, 24 h (starts at the phone's) | leaves the app |
| **Time in range** | above, in, below range, each with its goal met or not | Graph / Averages | period: today, 7, 14, 30 days (not saved) | leaves the app |
| **Averages** | average glucose, GMI, variability, each with its goal | Time in range / – | the same period | leaves the app |
| **The list** | rapid insulin, long-acting insulin, carbs in the phone's order, each with its last entry; *Mute alerts*, or *Alerts muted* with the time left | rows | opens the row | Now |
| **Amount** | the kind, the amount, the time, the mute it brings, the same kind in the last 15 min | more / less; held: the next usual amount | pressed: amount ↔ time; **held about 0.8 s: logs it** | the list, nothing logged |
| **Sending**, **Logged** | the entry; the mute it brought | – | *Logged*: undo, 10 s, counted down | Now |
| **On the watch** | the entry waits for the phone | – | undo, until it is sent | Now |
| **Your pen logged it** | the pen's dose and time | rows | *Yes, skip it* / *Log it too* | not logged |
| **Mute** | how long and until when; what it covers | longer / shorter: 15, 30 min, 1, 2 h, *Until I unmute* (all alerts only) | mute; once muted: unmute | keeps it as it is |
| **Alert** | the word, the value, the arrow, 2 h of graph, the trend's word | log carbs (low side) or rapid insulin (high side) / mute this side 30 min | the rest: repeat less, the other insulin, mute all | ends the vibration, the alert stays on the phone |
| **Repeat less** | which side and how often | – | undo, 10 s | Now |

- **The amount starts at the first usual one**, else the last one logged. The hold fills the screen with the kind's colour from Select's side; letting go drains it; a notification over the app cancels it.
- **Muted from the alert** starts at once with 30 min on the *Mute* screen, where Up and Down change it and Select ends it. From the list the same screen waits for Select. On *no readings*, Down mutes all alerts and Up does nothing.
- **Our line in the watch's app list**: the last value, the trend's word and the reading's time, written when the app closes, with an end at the moment the value turns old. After it: no line.

### Different from Garmin

| Garmin | Pebble | Why |
|---|---|---|
| Two pages, START always the list | Four screens, Select acts on the one you see | One thing per screen; the graph's hours and the period get a visible button |
| Amount, then *Hold to log* | One screen | Two presses fewer; the time gets a visible place |
| Lengths, then *muted*, then *unmute / change time* | One screen in two states | The same place sets, shows, changes and ends it |
| *Open on phone* | A QR code (§4) | A Pebble app can't open a page on the phone |
| *Mute* on the alert asks how long | 30 min at once, changed on the same screen | One press silences it |

## 3. An alert on the wrist

One ring, one way ([docs/68](../../../docs/68-pebble.md) "Decided" P2); `ring` decides, as on Garmin (§7 there):
1. **Sukrara's face is open**: the face vibrates and shows the alert until it ends. It has no buttons: the phone answers it, or the app (Quick Launch opens it at the alert).
2. **Anything else is open**: the phone's notification, drawn by the watch, with its own buttons (#417).
3. **Option, off by default**: the phone opens our app at the *Alert* screen. When the alert ends or is answered on the phone, the app closes by itself.

While Quiet Time is on, face and app show it without vibrating, unless its own option says otherwise.

## 4. When there is nothing to show

| State | True when | Shows | Way out |
|---|---|---|---|
| Waiting for your phone | no message has ever arrived | Sukrara's icon, *Sukrara for Android sends your glucose here* | by itself at the first message; Select: a QR code to `sukrara.mauri.app/pebble/`; Back |
| No sensor yet | Sukrara answers and has no source | *Set up Sukrara on your phone* | by itself; Select asks again; Back |
| Update Sukrara on your phone / Update this app | a payload of another version | the glucose alone, ageing as always, and which app to update | by itself at the first payload of this version; entries wait on the watch; Back |
| Phone out of reach | the watch has no link to the phone app | the value, ageing; *Phone out of reach* in the bottom row | by itself |
| No readings | 20 min without one | since when; the graph as far as it goes | by itself |
| Warming up, sensor ended | the phone says so | the words and the time it is ready | by itself |

The watch never names a screen or a setting of the phone.

## 5. The face

- **Always**: the time (the largest or second largest thing), the date, the value, the arrow, and one more thing beside the value, the first that applies: its age (2 min and older), the mute with its time left, the level's word, the last treatment.
- **States**: in range, out of range (every band), an alert that rings, old, no readings, warming up, sensor ended, another version, each by day and by night.
- **No setting on the watch.** What the phone's page offers is designed with that page.
- **Night look**: §6. Times follow the watch's 12 / 24 h.
- A timeline event may cover the lower third (`UnobstructedArea`): time and value stay visible.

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

- **Round**: the value centred high, the graph across the widest part, the selected row in the middle with its detail, time in range as a thick ring, countdowns along the rim.
- **Small**: the same content one text size down; the treatments' amounts leave the graph first.
- **First Pebble** (24 KB): value, arrow, age, word, graph. Up and Down change the time shown, Select asks the phone again, Back leaves. No list, logging, mute or numbers.
- **Unit and language**: both units and both languages fit every screen at their widest (`22.2`, *Hasta que yo las reactive*). Sizes are chosen per watch and unit, never per reading; only an extremely high value may go one size down on the face, to leave room for its words.

## 8. Open

1. The face's idea and the app's look: the owner.
2. Not drawn: the phone's page, *Sensor ended*, an insulin pump's values (Garmin's §8b), large text sizes, the face under a timeline event.
3. A short form of *Extremadamente alta* for the faces (drawn as *Extrem. alta*), to be added to GLOSSARY.md first.
4. To find out on a real watch: how the colours read in daylight, and how far a hold of 0.8 s is from an accidental one.
