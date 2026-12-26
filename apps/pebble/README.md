<!-- Sukrara — https://github.com/mauriciabad/sukrara
     Copyright (C) 2026 Maurici Abad
     SPDX-License-Identifier: GPL-3.0-or-later -->
# Sukrara on a Pebble

In development ([docs/68](../../docs/68-pebble.md), [#423](https://github.com/mauriciabad/sukrara/issues/423)): nobody can
download it yet, and no real watch has run it.

| Folder | What |
|---|---|
| `app/` | the watch app ([its files](#the-watch-app)) |
| `hills/`, `tilt/` | the two watch faces: each its `package.json`, its listing and, in `src/c`, its drawing; a third one is a third folder |
| `faces/` | what every face shares: what there is to show (`face.c`), the program with the way a new reading moves in (`main.c`), the `wscript`. A face adds `face_draw` |
| `plugin/` | the glucose for other makers' faces: `src/reading.js` (its rules), `src/arrow.js` (the trend as a picture), `src/sign.js` (its questions to Sukrara are signed), `src/glue.js` (around them; what each reading is for: [PEBBLE-FACES.md](../../docs/PEBBLE-FACES.md)), `src/config.html` (its settings page: connects it to Sukrara), the manifest in `package.json` |
| `shared/sk_*` | **the rules in plain C**, no Pebble header: `sk_reading` (what a watch makes of the payload at a time, what rings, the texts, the chart's arithmetic), `sk_outbox` (entries, undo, mutes until the phone answers), `sk_sign` (their signature) |
| `shared/pb_*` | what needs a Pebble: `pb_link` (messages: one at a time, the question for the payload before the app's writes), `pb_store` (its storage), `pb_send` (the outbox on its way: kept before it is sent, again after 10 s without an answer; only the phone's answer says *Logged* or *Muted*; the app's alone), `pb_ring` (**the one way a watch of ours makes itself felt**: the vibration of each kind, the tones, *Keep vibrating*, Quiet Time), `pb_plain` (the placeholder look). `test/link.c` runs the first two on `test/watch/`, a stand-in for the watch, and `test/say.c` the line's words; `test/phone.c` is the same as a program that Android's `PebbleMeetsWatchTest` talks to, so what the phone sends and what the watch does with it are tested together |
| `shared/pb_kit`, `pb_line`, `pb_say` | **the drawing kit**, as approved ([SPEC](../../contracts/watchface/pebble/SPEC.md) §8): the ranges' colours and shapes, numbers, texts, arrows, marks, icons; the value with its arrow and the line under it; and, apart from the drawing, what that line says. `pb_fonts.h`: the number fonts with their metrics |
| `fonts/` | the number fonts, their digits only, under the SIL Open Font License |
| `words.json` | every word of the app and the faces, English and Spanish |
| `*/store/` | each one's listing in Pebble's store: its words, and which pictures ([docs/20](../../docs/20-publishing.md#pebbles-store)) |
| `gen/` | written by `tools/gen.py`, never by hand |
| `test/` | the contracts' cases over the rules, on a computer |
| `tools/` | the generator, the check of a built file, one round in the emulator, `pictures.py` (the website's pictures, from the screens that `test/screens` draws). The store's: [docs/20](../../docs/20-publishing.md#the-listings) |

## What keeps it equal to Garmin and the phone

`tools/gen.py` reads the contracts Garmin's apps have (`contracts/watchface/payload`, the freshness steps, the units, the
amounts) and writes the decoder, the phone's packing plan, the cases as C data and what the plugin needs. After a change to one
of them: `python3 apps/pebble/tools/gen.py`, then `apps/pebble/test/run.sh`. An expectation of `cases.json` that the C tests don't
know stops the generator. How the payload travels as bytes: *The packed form* in the
[payload's README](../../contracts/watchface/payload/README.md).

`test/run.sh` needs a C compiler and Node, no Pebble: it checks the generated files, runs every case, cuts every message at
every byte, damages 660,000 of them under the address and undefined-behaviour checks, and runs the plugin's script. `test/watch/`
stands in for the watch (its clock, storage, radio and buttons), so the app's own code runs over it: `test/link.c` the link, the storage,
`pb_send` and `pb_ring`'s vibration; `test/screens.c` the app's screens, button by button, with the words each then draws (`watch/draws.c`). Not there: how it looks, and the tones.

## One seam

As on Garmin ([its README](../garmin/README.md#one-seam)): the **input** from the payload and the watch's clock, nothing else; the
**layout**, a pure function of the screen; the **drawing**. `pb_plain` is the placeholder for all three; the approved design
replaces its layout and drawing, one for rectangles and one for circles, and nothing before them. Never test the watch's name in
the code: ask for the size, the shape and the colours.

## The watch app

What it does, with every state and its way out: [FEATURES.md](../../docs/FEATURES.md#sukrara-on-a-pebble-the-watch-app). In `app/src/c`:

| File | What |
|---|---|
| `state` | which screen stands, what each button does, what the phone's answer changes. It draws nothing |
| `view.c` | what there is to say now, from the payload and the outbox; the graph; the signs beside the buttons |
| `pages.c` | *Now*, *Graph*, *Time in range*, *Averages*, the pages with nothing to show, the QR code (`qr.h`) |
| `acts.c` | the list, the amount and its hold, the phone's answers, mute, the alert |
| `main.c` | the window: clicks, touch, what moves, the line in the watch's list of apps; `one.c`: the first Pebble's buttons |

`SK_PROFILES & 2` is what the first Pebble leaves out. One function per screen and no deep calls: the 64 KB watches have 2 KB of stack.

## The screens, on each watch's own software

`test/screens` runs an app's own code in each watch's emulator, over made-up scenes (`scenes.py`), and fails when a picture isn't the approved one (`pictures.json`, fingerprints),
when a scene leaves less than 256 bytes of the 2,016 of stack that a 64 KB watch gives, when a text is cut, and when the app closes. A forced include (`screens.h`) stands in for the clock, the
language and Quiet Time, and measures: the app's files don't know of it. CI's job `pebble` runs it and keeps the pictures of a red run as `pebble-screens`.

```sh
apps/pebble/build.sh hills --screens
~/.local/share/uv/tools/pebble-tool/bin/python apps/pebble/test/screens/screens.py hills emery,chalk /tmp/pictures [--record] [scene…]
```

After a change that was meant: look at the pictures, then `--record` and commit `pictures.json`. Another app joins with its scenes in `SCENES`.

## Building

`apps/pebble/build.sh app | hills | tilt | plugin [--test]` (the SDK: [DEVELOPMENT.md](../../docs/DEVELOPMENT.md#pebble)) builds for all seven
watches into `dist/` and checks the file (`tools/verify_pbw.py`): its id, every watch inside, no JavaScript in the app and the
faces, only the permissions expected, no test code, and on each watch the memory that [`budget.json`](budget.json) wants left.
`--test` gives it the test id of [`pebble.json`](../../contracts/watchface/payload/pebble.json), for a file handed to somebody
beside the store's: one command makes such a build and its GitHub pre-release ([DEVELOPMENT.md](../../docs/DEVELOPMENT.md#a-test-build)).

The first Pebble (24 KB) gets the face's payload in the app too: `SK_PROFILES` in `app/wscript` says which payloads a build reads.

## The plugin is an app of its own

Not inside the app's file, though that would be one install less:
- **Permissions**: it has to read Sukrara's local server, so it asks for the local network. Inside the app's file the app would ask
  for it too; alone, the app asks for one thing, to talk to Sukrara, and has no JavaScript at all.
- **Who wants it**: someone with another maker's face, who may not want our app; and the other way round.
- **Gravel** has no plugins: there the app's file would carry a dead part.
- **Its pace**: the names in it follow the other makers', the app's releases don't.

What it costs: two entries in the store, which the page in Sukrara links.

It never serves a value that Sukrara would strike through: from then on it says `---`, its time and that it is old. An answer says until when
it is good (`validUntilMs`), and most faces show what they were given for as long as they like.
