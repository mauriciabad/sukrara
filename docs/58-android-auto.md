# 58 · Android Auto: the glucose on the music's cover

Issue #366. Designed, built and put on the emulator on 24 December 2026. Android only. Marks: **[B]** seen on the bench (Android 16 emulator, Android
Auto 18.2.664664, Desktop Head Unit), **[P]** read in a primary source, **[R]** reported by others, **[U]** untested, **[E]**
my own estimate, **[C]** seen [in one real car](#in-a-real-car-25-december-2026) on 25 December, parked.

## In half a page

**What the person gets.** While they drive with Android Auto, the music's card shows the glucose, its arrow and a mini graph
on the song's cover. The music's title and buttons stay, and work. Without music, Sukrara can have a small card of its own (off by default).
Nothing to do at each start.

| | |
|---|---|
| **How** | A media session of Sukrara's that repeats the music app's, drawn by the one card renderer. No sound, no car app, nothing in the manifest that says *car* |
| **Asks for** | Notification access, once: Android lets only such an app see what plays. No notification is read for it |
| **Who** | Everyone with Android Auto: wearer or follower, with or without a pump, GitHub, F-Droid and Google Play alike. No root |
| **Off by default** | A passenger sees that screen too |
| **It isn't an alert** | The alerts ring by themselves (#372). The card never replaces one, and nothing in the car answers one |

**Decided** (the reasons are below):

1. The card says only what the music says, after it ([What our session says](#what-our-session-says)).
2. The glucose goes only to screens where Sukrara can take it back ([Two screens, two pictures](#two-screens-two-pictures)). Behind the wheel a number
   goes only once the person has looked at what their car does and turned it on, each with a title of its own ([Behind the
   wheel](#behind-the-wheel)).
3. No car declaration in any version, so no car review and no *Unknown sources* ([Google Play and
   F-Droid](#google-play-and-f-droid)).
4. No pop-up over the map for now ([A low while driving](#a-low-while-driving)).
5. No key, button or tap in the car answers an alert.
6. A card out of sight doesn't keep a number that the rest of Sukrara has struck through: a new card takes its place ([A card that was
   swiped away](#a-card-that-was-swiped-away)).

**What would make it worse than nothing:** an old value that looks current; a play button that does nothing; an update
refused by Google Play, which also holds back fixes to the alerts; a driver who trusts the card and turns the alerts down.
Each has a rule here and a check in [Before it ships](#before-it-ships).

## What it does and doesn't

**The one place with the facts.** Whoever writes a text about Android Auto in Sukrara takes it from here, and whoever changes the code or measures
something changes the row and the texts it names.

How it is known: **code** = the file that does it, held by a test · **seen** = on the emulator (Android 16, Android Auto 18.2.664664, the test
head unit, "wide" where nothing else is said, a test player, made-up glucose) on 24 and 25 December 2026 · **reported** = by others · **not proven**,
**not tested** = nobody has looked. **→ 7** = check 7 of [Before it ships](#before-it-ships) would answer it, **→ car** = only
[QA Q40](QA.md#q40-android-auto-in-a-real-car) · **car** = seen [in one real car](#in-a-real-car-25-december-2026) on 25 December.

Where it is said: **W** the website's Android page (en, es) · **T** its Features tile · **P** the privacy policy · **R** README · **F**
FEATURES.md · **C** changes/android-auto.md · **S** Settings › Android Auto itself. "–" = nowhere, on purpose or because nobody needs it.

### What shows, and when

| Fact | How it is known | Said in |
|---|---|---|
| The glucose, its arrow, its reading's time, a mini graph of the last 3 hours and up to two metrics stand on the cover of what plays | code `GlucoseCover`, `CarChoices.cover` · seen, 6:43 PM | W T R F C |
| Music, a podcast or a radio: whatever plays on the phone and has a title. Not what is cast to a speaker | code `MusicChoice` · seen with the test player only · Spotify, YouTube Music, a podcast app **not proven → 10** | W R F C |
| Playing or paused, while Android Auto is connected, the switch is on and monitoring runs | code `CarCard.of` · seen | F S |
| Music that starts brings it to the front by itself, within a second, also in a car that connected before | code `CarController.toFront` · seen, twice · car, 0.4 s | W F |
| Android Auto opens a new cover within 2.5 s, also with Google Maps over the whole screen | seen, 9 of 9 with ours in front. A tenth, at 6:50 PM under Maps, wasn't opened for 30 s: probably another card was in front · **→ 13** | F |
| Opened isn't shown yet: a busy phone draws it seconds later | seen: 7 s later once, over 4 s once; at once on a quiet phone | F |
| A follower sees the glucose of the person they follow, with the page's choices of their own phone | code `AppGraph.car`, `CarSettings` · seen in our session on Android 13, **not** on a car's screen | W P F |
| A song without a cover of its own, or with only an address, gets a dark ground: Sukrara loads nothing from the internet. An address without the cover is waited for, 4 s at the most, once for each app | code `songOf`, `DARK`, `CarController.waits` · car: Spotify's came after 0.3 and 1.5 s · how many music apps give only an address: **not proven → 10** | F |
| On the phone nothing is added: no notification, no second player | code `AndroidCardSession` · seen on 13 and 16: one player in the shade, the music's (the test player's) | F |

### On which screens

| Fact | How it is known | Said in |
|---|---|---|
| Android Auto's card on a wide centre screen, large (1280 × 720) or small (800 × 480): number, arrow and time whole, nothing over them. On the small one the title lies over the graph's lower part | seen, 25 December: small with 172 and 45, by day; large by day and by night, when only the map changes. Very wide screens: **not tested → 8** | W R F C |
| **On a tall screen (720 × 1280) no number can be seen.** The older design's card is a low, wide strip there: it shows only the middle of the cover (the time, half cut, a piece of the graph and of the rings) with the title over it | seen, 25 December, with 172 and with 45, in *Fits wide screens*; *Whole cover* and the other looks there: **not tested** · the new design there: **not proven** | W T R F C S |
| **Behind the wheel**, and wherever the car draws by itself: the song's own cover (a dark picture without one), without the option in the next row never the glucose | code `CarFacts.way`, `CarFaces`, `CarDecisionsTest` · seen twice, by the size of what the head unit is sent · car: never the glucose; the song's cover itself **not seen yet → car** | W R F P C |
| ***Glucose behind the wheel***, off: there too the number, its arrow and its time, under a title with the reading's time and date, *Van Gogh · 16:45 · 25 Dec 2026*. Only a number that is current; else the song's own title and cover | code `WheelRule`, `WheelTitle`, `WheelTest`: a car that keeps one picture for each title for good · **never on a car's screen, nor on the emulator → car** · what such a car takes as a new title: [the letters](#in-a-real-car-25-december-2026) · whether the last picture goes when the phone leaves: **not known → car** | F S C. **Not W, T or R before it was seen**; P, because it says who gets the picture |
| Android Auto's older design cuts the cover's sides, greys it and writes over its lower part; *Fits wide screens* stays whole there, but on a tall screen | seen | W F S |
| Its new design shows covers whole and bright | reported. Which of the two pictures it takes: **not proven** | W F S |
| No full player: a tap on the card opens Sukrara on the phone | seen | F |
| **Real cars** | car: one, parked, with Spotify. Every other **not proven → car** | W T R F C |

### What it needs

| Fact | How it is known | Said in |
|---|---|---|
| Notification access. The switch asks before it turns on; *Not now* leaves it off; without the access nothing shows, *Sukrara's card* neither | code `CarPage`, `CarPageTest`; `CarCard.of` | W T P R F C S |
| For the music no notification is read; the access works although Android has the listener unbound | code `CarMusicAccess` · seen, 6:39 PM | W P R F C S |
| Installed from a file, Android refuses the access once, and then App info has *Allow restricted settings* | code `CarAccess`, `CarAccessTest` · the way itself measured on Android 17 for MiniMed Mobile ([docs/51](51-minimed-source.md)), read in the source of 13 · walked from this page on 13 and 16: the words match Android's in English | W R F S |
| Whether Android refused can't be known, so after a way back without the access the row says what to do *if* it did; whoever had it and turned it off reads only *Off* | code `CarAccess.of`, `CarAccessTest` | F S |
| With MiniMed Mobile as the source or Omnipod 5 as the pump the same access brings the glucose, or the pump's data: the row says so. *Settings › Source* tells nobody to turn it off while the switch is on | code `AccessReader`, `AccessReaderTest`, `CarPageTest` | F S |
| Sukrara 0.28 or newer | the release plan: look at the number again on the day | W |
| Android 13 or newer | code: nothing newer is called · run on 16 only; 13, 14, 15 and 17 **not proven** with a car | W F |
| Android Auto on the phone, up to date. Since 17.3 it gives any app's media session a card | reported ([9to5Google](https://9to5google.com/2026/10/02/google-android-auto-media-app-updates/)) · seen with 18.2, its developer mode on, as the test head unit needs. A phone without that mode: **not proven → car** | W S |
| No root, nothing to turn on in Android Auto, the same in every version of Sukrara | code `ManifestTest` · seen with *Unknown sources* off | F |
| Off until the person turns it on, because everyone in the car sees that screen | code `car.on` | W R P F |

### Looks, sizes, metrics

| Fact | How it is known | Said in |
|---|---|---|
| Five looks: *Mini graph* (recommended), *Big number*, *Graph*, *Lower half*, *Corner*. The last two need *Whole cover* | code `CoverLook`, `wholeOnly`, the goldens `cover-looks` · on the car's screen only *Mini graph* was seen; the others **not tested → 8** | W R F S |
| *Fits wide screens* is the default. *Whole cover* is larger, asks first, and says why: with the sides cut, 163 reads 63 | code `CarPage.chooseSize`, `CarPageTest` · 124 read 24 in the lab | W F S |
| Nothing else turns *Whole cover* on: no look, no search, no settings file | code `CarSettings.FROM_FILE` | F |
| The number and its arrow have the range's colour, in both sizes; so do the play button and the progress line. On the side card the reds, the orange and the magenta are lighter | code `CoverFace`, `GlucoseCover.accent` · seen in range (green, and yellow-green at 172) and very low (45, red, whole). A high and very high: **not tested → 8** | W R F |
| The time of the reading is on every cover; axis labels only with *Whole cover* | code `GlucoseCover`, `CarChoices.cover` · the time seen | W F S |
| *Metrics shown*: as in the app, none, one or two. *Lower half* has room for one, *Corner* for none | code `CoverLook.metrics` · two seen | F S |
| Left out, because it can't be read or acted on while driving: treatments, lines, the range in words, the sensor's time, the insulin rate | code `GlucoseCover.style` | F |

### Buttons, and what the card loses

| Fact | How it is known | Said in |
|---|---|---|
| The title, the artist, play, pause, next and previous are the music's, on the card and on the wheel | code `SessionWatch.send` · seen, 100 of 100 presses, and 3 of 3 after each way a card ended. During a new song 5 of 5; after another app has started only one press: **→ 4, 10** | W R F C |
| Forward and back too. The position only where an own button of the app is on our card, or the app has none, or can't skip: else Android Auto draws 10 s back and forward in place of previous and next | code `SessionWatch.skipping` · car: the drawing · **not proven**: nobody pressed forward or back | F |
| Browsing, searching, the queue and voice stay in the music app, in the car's app list | code `Play.FORWARDED` · voice **not proven → 10** | W R F S |
| Only some of the music app's own buttons pass: from apps on Android's media3. Spotify's like doesn't | code `MusicButtons` · Spotify itself **not proven → 10** | W F |
| A tap opens Sukrara on the phone, not the music app | seen, 25 December, with an alert and without: Android Auto starts the app whose session it is, by its launcher intent. The page a session names (`setSessionActivity`) it never used, so ours names none | F W |

### Other cards, calls, other music

| Fact | How it is known | Said in |
|---|---|---|
| Swiped to another card, that one stays in front, and the glucose is one swipe away. Music that starts brings it back | seen for a minute or two · another app's player or a call may bring the glucose to the front sooner: **→ 13** | W F |
| Back at the card, a reading from up to 5 minutes before may stand there for a moment, with its time | seen: gone before the card stood still on a quiet phone, 2 of 2; on a very busy one after about 4 s and after 8 s, once each | W F |
| Once the reading that the car still holds is struck everywhere, at 5 minutes (a 5-minute source: its own step), the card is replaced, and that number is gone 15 to 20 s later | code `valueOldAt`, `CarController.timeHeld`, `CarControllerTest` · seen, 25 December, once on a quiet phone and once on a very busy one: nothing moved for 5 minutes; our card ended 5:14 and 5:16 after that reading, a card of our own came 5:24 and 5:25 after it, a new one each time, never the old one taken over. Swiped back on the quiet one: the current value from the first picture on. On the busy one that swipe was **not measured** · a second absence, the music paused meanwhile, other screens in front than *For you*: **not tested → 13** | F |
| Another person's or source's number goes 10 s after the change, also when the song's own cover is up at that moment | code, `CarControllerTest` | F |
| At that moment Android Auto goes from its page *For you* to the music's own card, by itself, once | seen, 4 of 4; with the 5 minutes nothing moved a second time, 2 of 2 | F |
| A call has the screen; afterwards the card is there again, after a long one perhaps a swipe away | code · **not tested → 13** | F |
| Another music app that starts takes over the card | seen once. The first one again, the second one closed: **→ 10** | F |
| If that app is another glucose app with a silent player, the card has two values: Sukrara's on the cover, theirs as the title | seen, 7:01 PM. Whether such an app counts as music is open ([Open points](#open-points)) | – |
| The switch off: the music's own card, within 3 s | code `CardLife.close`: the card ends 2 s after the car has opened the song's own cover, 10 s at the latest · seen, 25 December, once each: on a quiet phone no glucose from 0.6 s on, the music's own card at 0.8 s; on a very busy one the glucose stood until 2.8 s | F |
| Off and on again before the card has ended, it goes on, with its buttons; after that the next one waits 10 s | code `CardLife` · seen, 25 December, once each, a new reading in between: on after 0.4 s and after 1.7 s, the same card with the new number about a second later; on after 5 s, a new card 7.7 s later. The old number was never seen, every press obeyed | F |
| The cable out: the music pauses, our session is gone within 10 s, and the headphones' *play* starts the music. In again: the glucose is in front | seen, 25 December, once | F |

### Old readings

| Fact | How it is known | Said in |
|---|---|---|
| Struck through and grey once it is old, *no readings since* from 20 minutes, as everywhere | code `nextCardChangeAt`, the freshness steps' tests · on the car's screen seen at 5 minutes, once, and with each new song until 11; 20 minutes: **not tested → 7** | W F |
| A new cover that can't be drawn within 30 s closes the card | code `PictureAge`, `CarControllerTest` | F |
| If the access is taken away, or Sukrara is ended, the music's own card is back | seen, 25 December, once each, every press obeyed. Access: the glucose still there at 2.5 s, the song's own cover at 4.5 s, an empty card at 8.6 s, the music's own at 15.5 s. Process ended: no glucose at 1.6 s, the music's own card at 4.6 s, ours again with the current value at 8.6 s, by itself. A crash, *Force stop* and monitoring stopped: **not tested → 5** | F |
| **The access given back during the same drive: our card stays away.** The switch off and on brings it back, or a restart of Sukrara | seen, 25 December, 2 of 2, for up to 130 s ([Open points](#open-points)) | F |

### Alerts

| Fact | How it is known | Said in |
|---|---|---|
| The card is no alert: nothing rings from it, and nothing pops up over the map | code: `:car` doesn't know `:monitor` | W R F C |
| No button, key or tap in the car answers an alert; the phone does | code `OpenedByPersonActivity`, [SPEC §4](../contracts/alerts/SPEC.md), `OpenedByPersonTest`, `CarModuleTest` · seen, 25 December, once each: a tap on the card with the phone unlocked, locked and dark, and in a process that had just started: the sound to its end, no answer. A touch on the phone, and a tap on Sukrara's notification there: answered ([how](#a-tap-on-the-card-and-an-alert)) | W F |
| From 0.27.0 on an alert sounds in the car from the **phone's own speaker**, some seconds later where Android Auto silenced it (#372) | code `RingProof` · read in Android's logs with a real Android Auto on an emulator; nobody heard it · **whether it is heard in a car: not proven → car. No text promises the car's speakers** | W R, the change file of 0.27.0 |
| Do Not Disturb has to allow alarms. Where only reminders get through, an alert at most vibrates | code `PhoneSound`, `DndRingTest` · read in the same logs, 7:05 to 7:33 PM | W, the change file of 0.27.0 |
| The music stops for an alarm and comes back, and the glucose with it | seen, 25 December, once: the alarm sounded to its end, 4.5 s; the music went on by itself within 4 s, the same card in front all the time, with 45 in red 1 s after the sound | – |
| *Play / pause* on the wheel as the alarm sounds, then *next* on the card: the music obeys both, the alarm sounds on | seen, 25 December, once | – |

### *Sukrara's card*

| Fact | How it is known | Said in |
|---|---|---|
| A card of its own when no music app is open. **Off by default** | code `car.ownCard` | W R F C S |
| One swipe away: it never says that it plays, so it doesn't come to the front, and stays once it was swiped to | code `Play.OWN` · seen with the lab's session; this one **not tested → 6** | W F |
| Its cost: after an alert, the headphones' *play* may start nothing until the music app is opened | Android's source · without this card the music did start, seen 25 December, once with the music app running and once with it closed; with it, and after a restart of the phone: **not tested → 12**, which also decides the default | W F S |
| It waits until music has played from an app that headphones can start | code `SessionWatch.wakes` · **→ 6** | F S |
| *Play* on it starts the last music app | code · **not tested → 6** | F, as not proven |

### Widgets, battery, privacy

| Fact | How it is known | Said in |
|---|---|---|
| Sukrara's home screen widgets are ready for Google's widgets in the car, on Android 17 and newer | code `WidgetScreen`, `CarWidgetTest` · Google hasn't released them, and nobody has seen ours there ([docs/12](12-android-widgets.md#in-a-car-366-2026-12-24)) | F only, on purpose |
| Nothing runs without a car, but one receiver. With one, a cover per reading and per song | code `CarModule` · **what it takes of the battery was never measured** | – |
| What plays is never stored, logged or sent. Kept: that a car was connected once, and in the diagnostic log when Android Auto connected and left | code `CarRecord`, `CarModule.start` | P F S |
| Only Android Auto can open the picture. An app with notification access sees the song and the range's colour, never the value | code `CarCoverProvider`, `CarCoversTest` · seen: nobody else asked | P F |

### What isn't there

- **The glucose behind the wheel by itself**: only for who looks at their car first and turns it on ([Behind the wheel](#behind-the-wheel)).
- **A pop-up over the map, an icon in the car's bar, a page in the car's app list**: they need a car app in the manifest ([Google Play and
  F-Droid](#google-play-and-f-droid)).
- **The value as text**: never in the title (behind the wheel its reading's time and date are), and nothing in the car reads it aloud. *Read glucose aloud* does, on the phone.
- **Cars with Android built in**, used without the phone: only Android Auto from the phone counts (`AndroidCarLink.PROJECTION`).
- **A difference between the stores**: GitHub and Google Play get it at the same time (the owner, 25 December: what isn't fit for users is published
  nowhere). *Data safety* stays as it is: the cover with the glucose goes to Android Auto only after the person has turned the feature on and been told
  so, which Google doesn't count as sharing ([its rule](https://support.google.com/googleplay/android-developer/answer/10787469) [P], our reading).
  How Google sees a media session that isn't declared: **not proven**.

### What the emulator has answered, and what it hasn't

After the round of 25 December. *Open* = not tested.

| Question | Check | Answered | Open, and what depends on it |
|---|---|---|---|
| More than 5 minutes at *For you*: never an old card taken over, no struck number, one move of the screen? | 13 | Yes, on a quiet and on a very busy phone | The swipe back on the busy one; a second absence; whether the car's own screen, the app list or the music app's page keep covers from being opened. F *Swiped to another card*, QA Q40 |
| Does a value that gets old say so on the car's screen? | 7 | At 5 minutes, yes | At 20 minutes |
| Does anything else bring our card to the front: another app's player that starts or ends, a car that connects while the music is paused? | 13 | The last one: yes, once it plays, in a real car | The rest. "Stays in front", "once" and *Starts driving* in F and here |
| Two real music apps and a podcast app, one after the other and back: does the card follow, does every press reach the right one, which of their buttons are missing, which covers are dark? | 10, 4 | Spotify alone, in a real car: next obeyed, its own buttons missing, its covers late | The rest. W and F "Some of the music app's own buttons…", "whatever plays" |
| Our own alarm with the glucose on the card: does it ring on, does the music come back with the glucose, does the headphones' *play* find the music app? | 9, 11, 12 | Yes through *play / pause* and *next*; yes; yes. A tap stopped it, and no longer does ([the cure](#a-tap-on-the-card-and-an-alert)) | A tap in the first second of a process, a tapped alert's repeat; the headphones with *Sukrara's card* on |
| Is *Fits wide screens* whole and readable on every screen, by night, in each colour? | 8 | Wide and small: yes. Night: yes. Very low: yes. **Tall: no** | Very wide screens, a high's colours, the other looks. The shape (`CoverShape`), W step 3 and S "nothing is lost where the cover is cut" |
| Switch, access, cable, Sukrara ended: is the music's own card back, does it obey, is no glucose left? | 5 | Yes, all four | A crash, *Force stop*, monitoring stopped |
| *Sukrara's card*: one swipe away, does it stay, what does *play* on it start? | 6 | – | All of it. It is off by default. If it harms the music's keys, its switch goes, with its sentences in W, R, F and C |

### The website's pictures

Made-up glucose, and the test player's drawn cover. **Only the card is cut out:** the map beside it is Google's. To draw them again: `web.py` of the
emulator round, and `CarGallery` in a test run of `:feature:settings`. Then WebP by `tools/img/webp.py`, 300 KB each at most.

| Name | File in `website/src/assets/` | Size | From | Where |
|---|---|---|---|---|
| `carCard` | `car/{en,es}/card-{light,dark}.webp`: day, night | 410 × 700, the head unit's own at 1280 × 720 (x 860, y 10), cut along the card's round corners, shown 246 wide; sharper: 1920 × 1080 at 240 dpi, 615 × 1050 | the round of 25 December | `/android/#android-auto`, the Features tile |
| `setCar` | `settings/{en,es}/android-auto.webp`: English light, Spanish dark | 822 wide, whole, the empty foot cut | the gallery's `car-on-en-light.png`, `car-on-es-dark.png` | `/android/#android-auto`, the gallery's *Everything else* |

Names and alt texts are in `website/src/lib/screens.ts` and `settings-screens.ts`; the values in `carCard`'s are the picture's. The five looks need no
picture of their own: `setCar` shows them.

## What the bench showed

| Question | Answer |
|---|---|
| Does a session with no car words in the manifest get the card? | **Yes, the full card**, with *Unknown sources* off [B, with Android Auto's developer mode on: the test head unit needs it]. Press reports the same since 17.3 ([9to5Google](https://9to5google.com/2026/10/02/google-android-auto-media-app-updates/)) [R] |
| What is missing without the declaration? | An icon in the taskbar and the launcher, and the full player: a tap on the card opens Sukrara on the phone [B] |
| What does the card do to the cover? | The current design cuts a square to its middle 59 %, greys it to about 27 % of its strength and writes over its lower part [B]. The redesign, in beta since December, shows it whole and bright ([pictures](https://www.androidauthority.com/android-auto-redesign-ui-first-look-apk-teardown-3743306/)) [R] |
| Can Sukrara tell which one a car has? | No. What Android Auto tells a media app says nothing about the screen [R] |
| Does the mirror work? | Yes: it takes the front, and next, pause and like reach the music [B] |

**24 December, evening**, the built app on the same bench, readings a minute apart, the Mac very busy in the first round and quiet in the second
(all [B]):

| Question | Answer |
|---|---|
| Does Android Auto open Sukrara's covers? | Yes, 0 to 2.5 s after each is posted, while our card is in front; also under Google Maps over the whole screen (4 of 4). Nobody else asks for one |
| With Android Auto's page *For you* in front | **None is opened** until ours is swiped back; then the newest, within about a second |
| With the music's own card in front | Each is opened at once, although ours is out of sight. **So an opened cover doesn't say that our card is in front**, only that what it holds is new |
| What does our card show as it is swiped back from *For you*? | **The picture it held**, until the newest is there. Very busy Mac: 167 of 6:55 PM in full colour at 6:57, still at 7.5 s and gone at 8.0 s, although the new cover was opened at 1.1 s. Quiet: gone at 0.7 s, before the card stood still (2 of 2). A very slow phone (16 loops): until about 4.3 s (once). The title was already the new song's |
| Does another kind of picture replace the held one at once? | A bitmap inside the metadata: no, the old one stands first and cross-fades, as with an address (6 of 6 with a slow finger). No picture at all in the metadata: not tried, the lab can't post it |
| Coming back from Maps | The song's own cover (the bitmap) first, then the current value. So the bitmap seems to stand in where Android Auto has no picture of a card (seen once) |
| An ended session's card | **Android Auto keeps it for 3 s, counted from when its own busy main thread gets to it** ("Scheduling removal … in 3000ms"): 3.0 to 3.5 s after the session's end in 21 of 26, and 4.0, 4.1, 4.5, 5.3 and 6.7 s. In that time a new session of the same app takes the card over ("Replaced items", 6 of 6, 0.3 to 1.0 s after the end) instead of getting its own ("Added new items", each time after it). Whether the picture stays on a card that was taken over: nobody has looked |
| Whom does Android Auto count as the one that plays? | The first in its list of those that play: "Multiple playing browser services ([ours, music]), choosing ours". A session that opens "playing" goes to the top; **one that opens "paused" stays behind the music's, also once it says "playing"** (2 of 2: "choosing" the music's, and nothing moved) |
| And later? | Android moves a session to the top of its list when it starts to play, and tells apps of the list only when one appears or ends. The lab's session, new and "paused", then "playing", stood second; at the next list Android Auto had it first, twice of twice, and its next start scrolled to it. Ours was watched for 65 and 20 s, and no list came. **So ours may still come to the front by itself** when another app's session appears or ends: check 13 |
| What moves the screen? | A change of that choice, and nothing else that was seen: our session's end (it goes to the music's own card), our "paused" while the music plays, our new "playing". The end of a session that wasn't the chosen one moved nothing |
| Our session, new and "playing" | In front within a second, its cover opened at once (twice) |
| Closing the card when a cover isn't opened for 30 s (the rule tried first) | It was back 1 s later, "playing", **in front of the card the driver had chosen** (twice) |
| The buttons | Play / pause, next and previous from the card and from the wheel: all 100 obeyed; so were a double press and presses after off and on within 0.4 to 1.7 s |

### In a real car, 25 December 2026

Parked, with its owner's photos of both screens and Android Auto's own log: a car of 2025 with a wide centre screen (Android Auto draws 1920 × 984) and a screen of
its own behind the wheel, Android 17, Android Auto 18.2.664664, wireless, Spotify. The pictures and titles for the screen behind the wheel came from a small
test app that showed one large letter after another, never a glucose.

| Question | Answer |
|---|---|
| Is the card whole on the centre screen? | Yes: the older design, *Fits wide screens*, *no reading since* with its time, the graph and two metrics |
| The car connects with the music paused, then it plays | **0.28 stayed behind the music's own card for the whole drive.** Ours was listed "paused", and Android Auto keeps the order of the list it was last given. Told the list again it took the new order within 30 ms, but looked at it only as a player next said something. So ours now has the list told again 0.2 s after the music's start and says "playing" once more 0.3 and 1.5 s later: in front 0.4 s after the start, by itself |
| Previous and next | **0.28 had 10 s back and forward instead** with Spotify. Android Auto draws those on a card that can be moved in (`ACTION_SEEK_TO`) and has no button of its own (3 of 3); without the one or with the other it draws previous and next (2 of 2). Spotify's own buttons stay behind, so ours no longer offers the moving there |
| Which picture does the screen behind the wheel take? | The bitmap, never the address: no glucose there |
| When does it take a new one? | **Only with a title that it hasn't had yet.** It keeps one picture for each title and brings that back when the title comes again, also after others. Not a new title for it: another album, artist or length, a space at the end, an invisible character (U+200B), a full stop at the end. A new one: a no-break space inside, a look-alike letter, " ·" and a time at the end |
| What did it show with 0.28? | A black square, or the car's own disc: Spotify gives a song's title first and its cover 0.3 to 1.5 s later, and our dark stand-in was the first picture. Now the song waits for its cover, 4 s at the most. **Not seen since** |
| Does its picture go when the phone leaves? | Not tried |
| Is an alert heard? | Not tried |

**What follows for a number behind the wheel:** each picture needs a title that this car has never had, also not days ago, or an old number comes
back and looks current. How: [Behind the wheel](#behind-the-wheel).

## The design

### What our session says

Android Auto shows a card for any media session [B]. The card that *started* last is in front, and the wheel's keys go to the
app that started last [B]. So Sukrara's session has one law: **it says what the music says, after the music said it, and
never more.**

| The music | Sukrara's session | In front | Wheel, headphones, the card's buttons |
|---|---|---|---|
| No music app has a session | No session; *Sukrara's card*, always "paused", if that is on | One swipe away; stays once swiped to [B] | *Play* goes on to the app Android would wake (the last that made a sound) [U]. The rest does nothing |
| Paused | "paused", its position | As it was | Forwarded; ours changes only when the music does |
| Starts | "playing", a moment after it | **Ours** [B] | To ours, forwarded: next, pause and like reached the player [B] |
| Next song | The new song; still "playing" | Ours [B] | Forwarded |
| Another music app starts | "paused", then "playing" with the new app's song | Ours [U] | Forwarded to the new one |
| Call, navigation, assistant | Whatever the music says (it pauses, or goes on quieter) | The call's card, by Android Auto | The call has them |
| The music app ends | "paused" at once if it played; three seconds later as without music | | |
| Plays, and our card was replaced out of sight | "paused" for the new one's first 3 s, then "playing" ([below](#a-card-that-was-swiped-away)) | The music's own card, or whichever the driver chose; ours one swipe away | To the music's own session [U] |
| A message we can't pass on (search, browse, queue) | Not offered | | |

- **Never "playing" alone.** With ours "playing" while the music was paused, the second press went to us and the music didn't
  come back [B]. *Sukrara's card* is therefore never "playing", also not for an instant to get in front.
- **Never before the music.** A press changes nothing in ours; the music's own answer does. A press that the music ignores is
  ignored.
- **Every state, in order.** States go from the music's callback to our session on one thread of their own: no `StateFlow`,
  no wait for a picture, not the main thread.
- **Raw keys stay raw.** A key event is handed on as it came (`dispatchMediaButtonEvent`), so a double press means what the
  music app says.
- **Which app is the music:** the one Android gives the media keys to, which is the one that last *made a sound*
  (`getMediaKeyEventSession`, API 33 [P]). An app can say "playing" in silence (another glucose app's card; a lyrics app that
  mirrors us while we mirror it).
- **No loop.** Android 17's source leaves alarm and notification sounds out of that choice, behind a flag [P]; without it,
  Sukrara's own alarm could make Sukrara the app that gets the keys. So we forward to the music's session, and never send a
  key to Android while Android would give it back to us.
- **If Sukrara crashes**, Android ends its session with it [P: `MediaSessionRecord.binderDied`]; the music app's own session
  was never touched, so its card and its keys are back [U]. The monitoring service starts again by itself, and the card with
  it.
- **If the access is taken away**, ours closes at the next look (each reading and each minute): the music's card is back.
- **What our session must give back.** Android gives the media keys to the app that sounded last *and has a session*, and remembers
  that session's receiver for later [P: `MediaSessionStack.updateMediaButtonSessionIfNeeded`,
  `MediaSessionService.rememberMediaButtonReceiverLocked`, Android 13, 16, 17]. Sukrara's own alarm sounds in Sukrara's name, so while our session
  is there and the music stands still, Android would forget the music app, and the headphones' *play* would wake nothing after the drive.
  So our session names the music app's own receiver (`setMediaButtonReceiver`), and *Sukrara's card* stands only where that
  receiver is known, or Android remembers no app at all: not without the access. What stays [P, not tried]: Android 14 to 16 don't keep
  another app's receiver over a restart of the phone. An alarm with the music paused or absent, then a restart before anything
  has played: *play* does nothing until a music app is opened once. Android 17 leaves alarm sounds out of the choice (the flag
  `filter_session_audio_playback_by_usage` is on in its release), so there it shouldn't happen at all. *Sukrara's card* is off until check 12 has
  passed, on Android 16, where the fault exists. Where the way back isn't known the card doesn't stand, and `CarState.ownCardWaits`
  lets the page say so.

### Two screens, two pictures

Android Auto draws the centre screen. **Other screens are drawn by the car itself**, as the one behind the wheel: Android
Auto sends it the title, artist, album and the picture's bytes
([notes](https://github.com/mrmees/open-android-auto/blob/main/docs/channels/media.md) [R]: "when the track changes"). Nobody
can take a picture back there, and a car may keep the old one while the title is the same: a cluster mod did ([its author's
explanation](https://github.com/MacsInSpace/mib2-android-auto-vc/issues/1) [R]). **A glucose that stays there and looks
current is the worst thing this feature could do.** So:

1. **The glucose goes only where Sukrara can replace it**, but for rule 4. A song's data has two picture fields. The *address* carries the
   cover with glucose, for Android Auto's card; the *bitmap* carries the song's own cover, untouched, for the car's own
   screens. Behind the wheel the driver sees the cover as without Sukrara. That the card takes the address and the car the
   bitmap was reported [R], and the bench has shown it (check 1 [B]): `PictureWay.Apart`. A real car did the same [C]. If one ever takes the card's picture, `PictureWay.Together` shows no number
   anywhere.
2. **The value is never in the title, artist or album.** It would perhaps make the car see a new song and take the new
   picture, but every few minutes a title would scroll or a car announce a song, Android Auto's suggestions keep the title
   they copied ([GlucoDataAuto #12](https://github.com/pachi81/GlucoDataAuto/issues/12) [R]), and a car that keeps the
   picture may keep the title too. An invisible change of the title has the first and last problem as well.
3. **Every cover says its reading's time, from the first second**, as the *Graph only* widget does for the same reason (a
   launcher that stops redrawing). An old picture then says 14:32 beside the car's clock. On a 23 mm cover the time can't be
   read (a text needs 3.5 mm, 15 % of it [E]), so the time alone isn't enough there, and rule 1 stands.
4. **The number behind the wheel is the person's choice**, after a look at their own car ([below](#behind-the-wheel)). Off until then.

| When | The card (address) | The car's own screens (bitmap) |
|---|---|---|
| A reading, a song | A new cover at a new address | The song's cover. With the option the number, and a title that says when it is from |
| The reading gets old | At each step of the freshness rules: struck and grey at 5 min, *no readings since* at 20 min | The song's own title and cover at the first step |
| A picture is due and doesn't come within 30 s | The session closes | Same |
| Off, access gone, monitoring stopped | The song's own cover first, then the session ends ([How a card ends](#how-a-card-ends)) | The song's own title and cover, at the same moment |
| The phone leaves, Sukrara dies | Android Auto's screen goes, or the music's card is back | Nothing can be sent. Without the option only the song's cover is there; with it [the two cases below](#behind-the-wheel) |

### Behind the wheel

*Glucose behind the wheel*, off. The owner, in the car: "it has the cover in 2 places […] can we make each show the correct one?" The screen there keeps **one
picture for each title** and brings it back whenever the title comes again ([seen](#in-a-real-car-25-december-2026)). For how long, nobody knows, so
the rule takes it for good:

1. **A song's own title only ever goes out with the song's own cover.** So it is what takes a number away, whatever ended it: nothing has to be
   known of the car but that it shows a title's picture.
2. **A number only ever goes out with a title that no other number had:** the song's, the reading's time, its date with the year.
3. **Only a number that is current.** Struck through, *no readings since*, *Sensor ended*, warming up: none of them goes there. A strike can hardly be seen on
   a cover 2 cm wide, and the card on the centre screen says it all.

**What stands there:** *Big number* without metrics (the number, its arrow, its time and a mini graph), whatever the card's look, in the card's *Size on the cover*. In the
default size the number is some 4 mm high on a 20 mm cover [E]. It isn't drawn larger, because Android Auto's card showed the bitmap for a moment on the way back from
Maps [B, once], and there the older design would make 63 of 163.

| What happens | What goes there | What the car then shows |
|---|---|---|
| A reading | *Van Gogh · 16:46 · 25 Dec 2026*, the new number | The new number |
| No reading for 5 minutes, or the source's own step | *Van Gogh* | The song's cover, within 2 s; at the latest when a picture that can't be drawn closes the card, 30 s later |
| The next song | Its own title and cover if the picture takes over 0.3 s, then its title with the time | The same number on another cover |
| A song that waits for its cover | Nothing, 4 s at the most: the song before with its number | The song before |
| Back to a song within one reading | The same title as before | The picture it had: the same number |
| Two readings within one minute | The same title twice | The first number; it goes when the first is old |
| A reading corrected within its minute; another person's or source's within the same minute, or from before the last title | The song's own title, until a reading of a later minute | The song's cover |
| Another person's or source's glucose, later | The song's own title at once, then the new number | The song's cover, the new number |
| The hour that comes twice as summer time ends; a time zone further west; the clock set back | The song's own title, until the clock is past the last title's minute | The song's cover, for that hour |
| The switch, the access, the monitoring or the music gone | The song's own title, as the card says goodbye | The song's cover |
| No music, *Sukrara's card* | Its own title, never a number: no music app would be there to take one away | A dark picture |
| **Sukrara ends without a word** | Nothing of ours. Android Auto goes to the music's own card, whose title is the song's own [B for the card; **U** for this screen] | The song's cover |
| **The phone leaves, or Android Auto ends** | **Nothing: can't be cured** | **Not known.** The last picture may stay, with its title: the time and the date say how old it is, the number doesn't |

**What keeps a title from coming twice** (`WheelRule`): a number's minute, as the phone's clock writes it, is always later than the last one that went out, or
the same with the same person's reading. The last one (`WheelMark`: the minute, the reading, whose as a number, never a song) is written to the car's record **before**
its title goes out, so also a Sukrara that ends a moment later knows it. If it can't be written or read, no number goes out. No song is
stored. What this can't see: a second phone with Sukrara in the same car, the same song and the same minute; and the clock set back after Sukrara's data was deleted.

**A clock that was far ahead** and is put right holds the numbers back there until it has passed that minute. It is the safe side, and only that screen's.

**Does the last case rule it out?** Not by itself: a car that takes the cover away with the phone leaves nothing. Whether yours does is seen **without any
glucose**: the song's own cover stays or goes in the same way. So the switch asks for that look first, parked and with the option off, and says that a cover
that stays would be a number that stays. Sukrara can't tell cars apart
(the car's Bluetooth name would take one more permission [U]), so the answer is the person's for every car, and the question says so.

**What is a guess**, and what goes wrong if it is wrong:

| Guess | If wrong |
|---|---|
| A longer end than the tried " · 4:33" makes a new title too: a second " · " and the date | An old number could come back: look in the car |
| A title of up to 60 bytes is looked at whole. Tried: 19 letters. A longer song name is cut before its time, *Symphony No. 5 in C minor, Op. 67… · 16:45 · 25 Dec 2026* | With long names the first number stays: look in the car with one |
| Other cars treat a new title at least as well | Unknown cars: the question, and *off* |
| A title and its picture reach the car together, as the letters did | A number under a song's own title, for good. Nothing seen points there |
| Android Auto sends the car every change of our session also while another card, *For you* or the car's own screen is in front. If it changes to the music's own session, that title is right too | **An old number would stay there** until ours is in front again. The one guess that would end the option: first in the car, 7 minutes at *For you* |

**The title's side effects:** it is the card's title on the centre screen too, there and on every player that shows our session. With a 1-minute source it
changes each minute, else every 5. Some cars announce a new title: in one of Hyundai's systems a pop-up "is shown, whenever content changes", which [*Display media change
notifications*](https://ownersmanual.hyundai.com/ivi/STD_GEN5W/AVNT2/EU/English/general.html) turns off [P]; whether it comes for a new title of the same song: [U].
Android Auto's suggestions may keep such a title: it says when, never how much. An app that notes what was heard sees a new song each minute, if
it follows Sukrara at all.

**Compared, and left out:**

| What | Why not |
|---|---|
| Only the time, *Van Gogh · 16:45*, as first told to the owner | The same song at the same minute of another day brings back that day's number. On a commute that is a matter of days |
| The time, and a list of every title that ever was; a repeated one gets no number | A song heard daily at the same hour has used its minutes up within weeks. It would store what plays, which the privacy policy says Sukrara doesn't, and a new install or phone knows nothing of it |
| The date without the year | Comes again after a year. Whether a car keeps a picture that long isn't known |
| A short code instead of the date, *Van Gogh · 16:45 · k3f9q* | As safe, five characters shorter, and nobody knows what it is. The date tells the driver that an old picture is old |
| Something invisible: a no-break space, a look-alike letter | Those two were new titles for this car, an invisible character and a space at the end were not. A few spaces give a handful of titles, not thousands |
| The time before the song's name | Never cut, but the name would be on both screens; and only the end was tried |
| The strike as a title of its own, *Van Gogh · 16:45 · old* | One more title that must never repeat, for a picture that says less than the card |
| Another title for the card on the centre screen (`DISPLAY_TITLE`) | It would leave the card's title clean. Which of the two Android Auto sends to the car isn't known, and the wrong one puts numbers under the song's own title. **Worth a look on the bench**, with two different titles |
| Letters A, B, C in the app, then *did the C go away?* (the first design) | In this car the letters under one title never change, so the check fails there although numbers would work. And the song's own cover answers the one question that is left |
| Nothing there | What it was, and what stays the default |

**Others:** a picture is found by a name in other cars' screens too. In a mod for Volkswagen's, "The cockpit only asks for a new cover when that name changes", so [each cover
got a file name of its own](https://github.com/MacsInSpace/mib2-android-auto-vc/issues/1) [R]. In one for another car's screen a cover [stays if the phone never
sends another](https://github.com/shihabal3amri/DiPlay/pull/1033), and is cleared at the disconnection because the mod does it [R]. No report was found
of what stays in a car after Android Auto disconnects, nor of a glucose app that uses that screen.

**Before it is promised anywhere**, or a default changes: the owner sees that the cover goes with the phone, then the list in
[QA Q40](QA.md#q40-android-auto-in-a-real-car).

### How a card ends

Every goodbye but a crash is the same (`CardLife`): the switch, the access, the monitoring, the car, no music, a picture that came too late.

1. **At once** our session says "paused" and gets the song's own cover, and no glucose can be opened any more, also one that was posted a moment
   before.
2. **The session ends 2 s after the car has no glucose of ours any more**, which it says by opening that cover. On a busy phone that was 1.6 s after
   the switch, and with 2 s flat the session ended before the cover was drawn [B]. **10 s after the goodbye it ends all the same**: behind some
   cards the car opens nothing.
3. **Until then the card's buttons work.** The access isn't needed for it: what Sukrara has of the music's session still takes a press.
4. **After the end no card of ours begins for 10 s**, whatever ended the last one. Android Auto keeps an ended session's card for up to 6.7 s, and a new
   session takes it over, with its picture (what the driver would see then: [U]). The last cover, which has no glucose, can be opened until then. So who
   comes back to a card that has ended gets the song's own cover.
5. **What comes back before the end takes the goodbye back:** the same session goes on, so nobody waits, no card is taken over and no press is
   lost. That was so on the bench, off and on three times [B], and what the car held of it is still timed ([below](#a-card-that-was-swiped-away)).

| Meanwhile | What the driver has |
|---|---|
| During the goodbye, 2 to 10 s | The music's own card comes to the front as ours says "paused", after 0.1 to 2.3 s [B, the logs]. On ours, one swipe away, the song's own cover and working buttons |
| Android Auto's 3 to 7 s after the end | The same, but a press on ours, which is about to go, reaches nobody: there is no session behind it. The wheel's keys go to the music itself [U] |
| Until 10 s after the end | No card of ours; the music's own has everything but the glucose. The page says *Connected*, not that music is missing |

A crash can't be helped: a new process knows nothing of the old one's card, and may take it over. The current number follows within seconds.

### A card that was swiped away

Behind some other cards Android Auto opens no covers, and a card that comes back shows the picture it held until the newest is there [B]. On a
quiet phone that is over before the card stands still; a very busy one showed the old number for 4 and for 8 s [B]. Nobody can change a picture in the
car from outside. So the rule is the app's own: **up to the second in which every surface strikes a number through, it may stand there for that
moment. After it the card goes, and the picture with it.**

1. **When.** The last cover that the car opened shows a number, and that number is struck 5 minutes after its reading, or at a 5-minute source's own
   step (`Freshness`). One timer runs to that second, and 10 s more, in which a card in front has long opened the struck cover. A cover opened
   meanwhile sets it anew; a struck number, or none, needs no timer. With step 2 and Android Auto's own 3 to 7 s the old picture is gone 15 to 19 s
   after that second, within the 30 s that every late picture has here (`PictureAge.GRACE_S`).
2. **How.** Our session gets the song's own cover and goes on as it was for 2 s. If the car opens that, the old number is gone from it, and the
   card stays. Else the session ends, and the new one comes 10 s later, when the car has forgotten the old card ([above](#how-a-card-ends)). It says
   "paused" for 3 s and then what the music says. A new session is a new card, because Android Auto lists sessions, not apps
   ([media3](https://github.com/androidx/media/blob/release/libraries/session/src/main/java/androidx/media3/session/MediaSession.java) [P]).
3. **Why "paused" first.** Android Auto puts a session that opens "playing" at the top of its list and scrolls to it. One that opens "paused" stays
   behind the music's own, and nothing moves when it says "playing" later [B, 2 of 2, for up to a minute]. A card that was closed because no picture
   came in time begins the same way if the car hadn't opened its last cover, because then another card was in front.

| The driver | What they see |
|---|---|
| Swipes back within 5 minutes | For a moment perhaps the number they left, with its time; then the current one |
| Stays at *For you* longer | **Once**, about 5¼ minutes after the last reading they saw: Android Auto goes to the music's own card, because the session that it counted as playing ended [B]. Our new card is one swipe away with the current value. A second absence should move nothing, because the new session isn't the chosen one [U] |
| Has the music's own card in front | Nothing: covers are opened there |
| Opens Maps over everything | Nothing: covers are opened there |
| Lets the music pause and go on | Ours comes to the front, as at each start, also after a replacement: the list of players is told again [C, for a card that began "paused"] |
| Uses another app with a player, or gets a call | Android Auto reads the list of sessions anew, and ours may be first in it: then the screen goes to the glucose, whose value is current [U] |
| Turns the switch off, or leaves the car | Nothing of ours |

- **An opened cover is no sign that the driver looks at our card:** with the music's own card in front ours are opened too. So nothing is
  concluded from it but what is true either way: the car holds that picture now. Checked for harm: the timer runs from what is held, wherever the
  card is; a card about to go stays if it was opened, because the old number is off it; what the session says never depends on it. The first
  version said "playing" at that sign. Nothing had moved then either (2 of 2), and the sign isn't needed any more.
- **The law holds:** "paused" for the new card's first 3 s is less than the music says, never more. The card is out of sight then. A press on it
  goes to the music like any other.
- **For the 10 s without a session** nothing of ours can be swiped to. The buttons of the card in front and the wheel's keys go to the music
  itself.
- **Another person's or source's number** doesn't get the 5 minutes: 10 s after the change. It is the number that the car *holds* that counts, not
  what our card has now, which may be the song's own cover at that moment. The number isn't opened after the change either.
- **A car that opens no cover** holds no number: nothing is ever replaced.
- **What is held outlives the switch:** off and on during the goodbye the next drive goes on timing it (`CoverShelf.held`).

**Compared, and left out:**

| What | Why not |
|---|---|
| Nothing at all | After an hour at *For you* an hour-old number would stand there in full colour, for up to some seconds on a slow phone |
| Replacing 10 s after a newer cover that isn't opened (built first) | The screen left *For you* after 12 s, twice of twice [B], for a number a minute old, which every surface still shows as current |
| Waiting "paused" until the car opens our cover, asked twice | The sign is wrong (above), and "paused" first is enough |
| No card until the music starts | No way back: in a long podcast the glucose would be gone for an hour |
| Closing it after 30 s, open again with the next picture | It came back "playing", in front of the driver's card, at each reading [B] |
| A bitmap in the metadata instead of an address | Doesn't replace the held picture: it stands first and cross-fades [B, 6 of 6] |
| No picture in the metadata | Not tried. The song's own cover would be gone too, and nothing would tell when to give the glucose back |
| A picture that can't mislead when it is held | Nothing tells that the driver is about to swipe, so no cover could have a number. One that is animated and turns grey by itself: nothing says that Android Auto plays it [U] |
| Another title or artist | Our card had the new song's title over the old picture [B] |
| A media id, extras | No sign that Android Auto drops a picture for one. Not tried [U] |

### The journey

| Moment | What happens | What the person does |
|---|---|---|
| **Finds out** | Home's last tip, once a car was connected and only while none is: *Glucose in your car*. Else the row in Settings, the search, the website's Features page. Never a notification, never in the car | Opens the page, or closes the tip (*Undo*, *Show closed tips*) |
| **Sets it up**, at home | One switch. Android's own page for the access opens after one sentence that says why | Three taps. With an install from a file, first *Allow restricted settings* |
| **Starts driving** | Music that starts by itself brings the card to the front | Nothing |
| **No music** | Nothing of Sukrara's. With *Sukrara's card* on, it is one swipe away, and stays after it | One swipe, or nothing |
| **Browses or searches** | Not on our card. The music app is in the car's app list, as always, and voice goes to it. What it starts gets the glucose again | Opens the music app |
| **Wants another card in front** | It stays there until the music starts anew, as far as was seen (check 13). After 5 minutes at *For you* Android Auto goes on to the music's own card, because ours is replaced | Swipes; swipes back for the glucose |
| **A call** | The call's card, by Android Auto. Afterwards ours says what the music says | Nothing |
| **A low** | [Below](#a-low-while-driving) | Stops, treats; the phone answers the alert |
| **No readings, sensor ended, warming up** | The cover says it as every card does: *no readings since 14:32*, *Sensor ended* | Nothing in the car. The fix is on the phone, parked |
| **A follower's phone** | The wearer's glucose, the same page. *Sukrara's card* has no name on it | |
| **Leaves the car** | The session ends. On the phone nothing was ever added: no notification, no second player | Nothing |
| **Turns it off** | The same switch. The song's own cover is back within a few seconds, then the music's own card | One tap |

**What the mirror loses:** browse, search, queue and voice, which stay in the music app; buttons of the music app that we
have no picture for; the full player, for as long as there is no declaration; after an alarm with the music paused and a restart of the
phone, the headphones' *play*, until a music app is opened once ([above](#what-our-session-says)); and the way to the music app: a tap on the card opens Sukrara on the
phone [B].

### A low while driving

- **The sound is the alert's** (#372, `:monitor`): nothing here plays, mutes or waits for it.
- **The card** has the new value within a second or two, in its usual place: the number, the arrow down, the play button in
  the range's colour. No other layout, no blinking, no words: the driver knows where to look. It doesn't push itself to the
  front, because the only way is to say "playing", and that is the music's.
- **Nothing in the car answers it.** The wheel's keys and the card's buttons are the music's. So a very low that nobody
  answers on the phone still reaches the followers after 5 minutes, which is right: nobody has shown that the driver is well.
  A *Mute* on the card is left out: a slip would silence a very low.

### A tap on the card and an alert

On the bench, 25 December, 1:22 AM, a tap on the card stopped a *Very low* that rang: *app opened*, *very_low: answered before it sounded* [B].
Android Auto 18.2 ignores the page that a session names. It starts the app as `getLaunchIntentForPackage` does, `MAIN` / `LAUNCHER` with
the package and no extras: to the letter what the phone's icon sends, and what an alert's notification had. The caller can't be asked
either: `onNewIntent` brings the referrer of an earlier start, or none.

So the rule goes by whether a car is there, not by who asks. **While a tap in a car is possible, opening Sukrara answers nothing; the first
touch, key or click on the phone does.** One place decides (`OpenedByPersonActivity`), and all that an opening answers hangs on it: the sound,
the repeats, the followers' wait, *No data*, *Sensor ended*, a pump's alarms, the test alert, a followed person's alert, the watch's.

| Is a car there? (`CarPort.carMayTap`) | Opening Sukrara |
|---|---|
| Yes, and for 30 s after Android Auto's last word of it: our card goes 10 s later at the most, and Android Auto keeps it for 3 to 7 s more | Waits for the touch, for good: the car that goes meanwhile changes nothing |
| Not known: the process has just started, perhaps by that very tap, or Android Auto failed | Waits. If the first answer is that there is none, it counts then, once: only if Sukrara has been in front all the time, nobody has touched it, and no alert has begun or rung since it was opened (`AlertRuntime.begunSince`) |
| No | Answers at once, as ever |

**Sukrara's own intents** say that a person tapped them on the phone (`NavTargets.EXTRA_BY_PERSON`: notifications, widgets, the tile's dialog,
the alarm page's *Open Sukrara*), and answer in a car too. A car can't send one: its widgets have no tap, and Android Auto shows none of
these notifications. A link, a file or another app's intent has no such mark and waits for the touch.

**With the cure on the bench**, 25 December, 1:56 to 2:05 AM, once each; the build before it, with the same script, answered in the first three:

| Done while it rang | Outcome |
|---|---|
| The card tapped 0.9 s after a *Very low* began, the phone unlocked · a *Low*, locked and dark · a *Very low*, Sukrara killed and started again 11 s before | Played to its end, no answer |
| The card tapped, then a touch on the phone | The touch stopped it |
| Sukrara's notification tapped on the phone, the car connected | Answered at once |
| The head unit off for 40 s, during a phone call, Sukrara's icon tapped | Answered 0.13 s later. Without a call Android plays the sound itself, and it goes on: no log shows the answer then |

**Not tested:** a tap in the first second of a process (*not known*), and the repeat 5 minutes after a tap.

**Left out:** asking Android Auto anew at each opening (it would start it each time, and the sound would go on for that long without a
car); who started the activity (above); a page named by our session, which only another version of Android Auto might open: every version
that ignores it opens the same Sukrara.

**What the card shows of an alert that is on: nothing of its own.** The number, its arrow and the play button have the range's colour, so a low
is seen; that an alert rings or waits for an answer isn't said, nor a pump's alarm or *No data* before the 20 minutes. Proposed for later: the alerts' bell
beside the reading's time, in every look, while an alert is up on the phone and nobody has answered it. No words, no blinking, nothing to
press. It needs one more fact from `:monitor` and a mark in the one renderer.

**The pop-up over the map: in neither version today.** It works on the bench: 8 seconds, over any app, with Android Auto's
own chime, and only with a car app in the manifest [B]. But:

- A car app outside the accepted categories gets the **whole update** refused in production
  ([Google](https://developer.android.com/training/cars/distribute) [P]), and glucose has no category.
- In the GitHub version a real car would probably not take it: Android Auto lists car apps only from trusted stores, and
  *Unknown sources* doesn't apply to them ([testing](https://developer.android.com/training/cars/testing) [P]). What happens
  to such an app's notifications: [U].
- What it would add is the reason; the sound already comes. If it is wanted later: Google Play's internal testing track,
  which has no car review [P], and a real car.

The sentence for the alerts' contract is in [SPEC §4](../contracts/alerts/SPEC.md), *The car's screen is not the phone*.

### Settings › Android Auto

One page, in the start page's group with *Status bar* and *Lock screen*: places where the glucose shows. Section `car`, a car
icon (Material `directions_car`; Android Auto's own logo is Google's), search words: car, drive, Android Auto, music, song,
cover, Spotify · coche, conducir, música, canción, portada. Without Android Auto on the phone the row is greyed, *Needs
Android Auto*, and still opens.

| Row | English | Spanish | Default | Greyed |
|---|---|---|---|---|
| Start page | **Android Auto** · Glucose on your music's cover | **Android Auto** · La glucosa en la portada de tu música | | *Needs Android Auto* · *Necesita Android Auto* |
| Main switch | **Glucose in the car** · On the cover of what plays, while Android Auto is connected | **Glucosa en el coche** · En la portada de lo que suena, con Android Auto conectado | off | |
| Access | **Notification access** · To show the song and use its buttons. For the music, Sukrara reads no notification | **Acceso a las notificaciones** · Para mostrar la canción y usar sus botones. Para la música, Sukrara no lee ninguna notificación | | Under the switch. Given: *Allowed* · *Permitido*. From a file: the way past Android's refusal, below. While MiniMed Mobile or Omnipod 5 is read, one line more: *Your glucose from MiniMed Mobile needs it too* · *Tu glucosa de MiniMed Mobile también lo necesita* |
| Now | **In the car now** · *Android Auto isn't connected*, *On Spotify's cover*, *Sukrara's card*, *Connected. Play music to see your glucose*; only *Connected* while the switch or the access is what's missing, and for the seconds until a next card may begin | **Ahora en el coche** · *Android Auto no está conectado*, *En la portada de Spotify*, *Tarjeta de Sukrara*, *Conectado. Pon música para ver tu glucosa*; *Conectado* | | |
| Preview | The cover with this page's choices, *Example* and *Yours* | | example | |
| Size | **Size on the cover** | **Tamaño en la portada** | fits wide screens | |
| · any | *Fits wide screens* · Smaller, so nothing is lost where the cover is cut | *Vale para pantallas anchas* · Más pequeña, para no perder nada si la portada se recorta | | |
| · whole | *Whole cover* · Larger, only if your car shows covers whole and bright. Where the sides are cut, 163 reads 63 | *Portada entera* · Más grande, solo si tu coche muestra las portadas enteras y con su color. Si se cortan los lados, 163 se lee 63 | | Asks first, below |
| Under the sizes, never greyed | On a tall screen, the card of Android Auto's older design has too little height to show your glucose. | En una pantalla vertical, la tarjeta del diseño antiguo de Android Auto tiene muy poca altura y tu glucosa no se ve. | | |
| **Look** · **Aspecto** | *Mini graph* (Recommended), *Big number*, *Graph*, *Lower half*, *Corner* | *Minigráfica* (Recomendado), *Número grande*, *Gráfica*, *Mitad inferior*, *Esquina* | mini graph | *Lower half*, *Corner*: *Needs Whole cover* · *Necesita Portada entera* |
| Labels | **Axis labels** · Your range and how long ago | **Etiquetas de los ejes** · Tu rango y hace cuánto | off | Other looks: *Only on Mini graph* · *Solo en Minigráfica*. Then *Needs Whole cover*. *Graph*, whole: *Graph always has them* · *Gráfica siempre las tiene* |
| Metrics | **Metrics shown** (`st_shown`): Same as the app, None, Only 1, Up to 2 | Its existing words | same as the app, two at most | Corner: *No room in the corner* · *No cabe en la esquina* |
| Behind the wheel | **Glucose behind the wheel** · On the small cover by the speed, if your car has one. Song titles then say when the reading is from. Then what isn't known: "Not tried with glucose yet. If your car keeps the cover without the phone, an old number stays there". Under it that cover and its title, drawn | **Glucosa detrás del volante** · En la portada pequeña junto a la velocidad, si tu coche la tiene. Los títulos dicen entonces de cuándo es la lectura. "Aún sin probar con glucosa. Si tu coche deja la portada sin el móvil, ahí se queda un número viejo" | off | Asks first, below. Only by the main switch |
| Without music | **Sukrara's card** · Your glucose also when no music app is open. Then its cost, in both: "After an alert, headphones may not start music until you open its app"; while it waits, instead: "Waiting: it shows after music from an app that headphones can start" | **Tarjeta de Sukrara** · Tu glucosa también sin apps de música abiertas. "Tras una alerta, tus auriculares quizá no pongan música hasta que abras su app"; "En espera: se mostrará tras oír música de una app que los auriculares puedan iniciar" | off | |
| See also | *Metrics*, *Graph*; and *Metrics shown* leads here | | | |
| Footer | To browse or search, open your music app from the car's app list. | Para explorar o buscar, abre tu app de música desde la lista de apps del coche. | | |

- **The question before the access**, a dialog when the switch goes on without it: *Notification access* · "Android lets
  Sukrara see what plays only with this access, and will warn you that Sukrara can read all your notifications and answer
  calls. For the music it does neither: it sees only the song, its cover and its buttons, while the car is connected. None
  of it is stored or sent over the internet.", then what Android calls it: "Android calls it “MiniMed Mobile, Omnipod 5 and
  music in the car”." · *Continue* / *Not now*. It says *for the music*, because with MiniMed Mobile or Omnipod 5 as a
  source Sukrara does read their notifications through the same access. Android's own warning, right after it, is where
  people turn back, so its two heaviest points are said before ([Android 16's
  text](https://android.googlesource.com/platform/packages/apps/Settings/+/refs/heads/android16-release/res/values/strings.xml),
  `notification_listener_security_warning_summary`). With *Not now* the switch stays off: without the access nothing shows
  in the car, and a switch that says *on* would lie. *Continue* turns it on. Back without the access, or with it taken away
  later, the switch says "On. Shows once you allow Notification access" and the row *Off* in the error colour; the choices
  below still work.
- **The question before *Whole cover*.** The older card shows the middle 59 % of the cover, and there the number starts
  at 3 % of the width, so its first digit is gone: 124 read 24 on the bench [B]. It looks current and has its colour. Which
  design a phone has can't be read, so the person says it, knowing that: "Android Auto's older design cuts the sides of the
  cover, and 163 would read 63. Use Whole cover only if your car shows covers whole and bright, not grey behind the title."
  (16.3 and 6.3 in mmol/L) · *Use Whole cover* / *Cancel*, which keeps *Fits wide screens*. Its row says the same before and
  after. **No other way leads there:** the row and the notice's *Use Whole cover* go through that one question (`CarPage`'s
  `chooseSize`), a look that needs it is greyed and never turns it on, a result of the search only opens the page, and a
  settings file can't bring it (`CarSettings.FROM_FILE`): this phone keeps its size and the import counts one setting that
  couldn't be used. Considered: leaving *Whole cover* and what needs it out until the new design has reached most people;
  its number in the middle, safe on every wide screen but no larger.
- **The question before *Glucose behind the wheel***, each time it goes on: "First look at it parked, with this off: play music, then disconnect the phone and leave
  the car on. Does the song's cover by the speed go away? If it stays, your last glucose would stay there too and look current, and without the phone Sukrara
  can't take it back." · "Turn this on only if the cover goes away. Sukrara can't tell one car from another, so look again in every car." · who else gets the
  picture · *Turn on* / *Cancel*. A settings file can't turn it on (`CarSettings.FROM_FILE`), and can turn it off.
- **Named for what is true** (25 December): the size was called *Fits any car* until a tall screen showed no number at all. *Whole cover* has its
  number at the top too [E: not tried there], so the sentence about it stands under both sizes and belongs to neither. "Tall" is said in Spanish as *vertical*.
- **From a file**, Android refuses the access once and only then App info offers *Allow restricted settings*
  ([docs/51](51-minimed-source.md), measured), so App info can't come first. The dialog and the row say that it will be
  refused, and name the button of this phone's dialog (*Close*; *OK* on Android 13 and 14, `RefusalTexts`). Back from there without the access nobody can tell Sukrara
  whether Android refused it or the person only looked (docs/51), and App info has the item only after a refusal. So the row says what is true either
  way: "Off. Tap to open App info: if Android refused it, ⋮ › Allow restricted settings is there. When you come back, Android's page opens again".
  Whoever had the access and turned it off there reads *Off*, and the tap opens Android's page.
- **A look that needs the whole cover** (*Lower half*, *Corner*): on the older design's card the drawing would have to move it to
  the top, against its name. So with *Fits wide screens* it can't be chosen. Chosen before, it stays ticked and stored, the car shows
  *Mini graph* (`CarChoices.cover`), and a notice under the size says so: "Lower half needs Whole cover. Until then your car
  shows Mini graph." · *Use Whole cover*, which asks. The size stands above the looks, since it decides which have room.
- **Reused, never asked again:** which metrics and their order, ranges, unit, the arrow, *Time shown* (for *Graph*), the
  pump.
- **Not asked, on purpose:** the car or its screen (it can't be detected, and people don't know it), how dark the cover gets,
  day or night, when to redraw.
- **Preview:** `ExampleCard.cover(…)` on a drawn example cover, the same call as the car's. *Fits wide screens* is shown as the
  older side card shows it: cut, under its measured veil, bars for the title and the buttons over it. *Whole cover* square. One
  line under it says whose picture it is: Android Auto's older design, or its new one.
- **Home's tip** (`BannerKind.AndroidAuto`, last): *Glucose in your car* · *La glucosa en tu coche*; "On your music's cover,
  with Android Auto" · "En la portada de tu música, con Android Auto"; *Set up* · *Configurar*. Only with the switch off and
  after a car was connected once, and never for who had it on and turned it off.
- **The access's own name** in Android's list (`in_minimed_listener`): *MiniMed Mobile, Omnipod 5 and music in the car* ·
  *MiniMed Mobile, Omnipod 5 y música en el coche*.

Schema (`contracts/settings/settings.json`, section `car`, store `car`, Android only, never mirrored: each phone has its own
car):

| id | type | values | default |
|---|---|---|---|
| `car.on` | bool | | false |
| `car.look` | enum | `number`, `mini`, `graph`, `half`, `corner` (`CoverLook`) | `mini` |
| `car.size` | enum | `any`, `whole` | `any` |
| `car.axisLabels` | bool | | false |
| `car.metrics` | enum | `same`, `0`, `1`, `2` | `same` |
| `car.wheel` | bool | | false: what a car keeps there without the phone isn't known |
| `car.ownCard` | bool | | false: after Sukrara's own alarm Android may send the headphones' play button to it instead of the music app |

`only`: "Android Auto is Android's; on a Mac there is no car". Not settings (state file `car`): that a car was connected
once, and the reading of the last title behind the wheel (`WheelMark`).

### States and exits

For docs/FEATURES.md, with the engine and the page:

| State | Where it is seen | How it changes or ends |
|---|---|---|
| Off | The page, its switch | The switch |
| On, no access | The switch's line and the access row, marked; nothing in the car | The row; the switch |
| On, back from Android's page without the access (a file install) | The same row says what to do if Android refused it | The row, App info, and Android's page again |
| The access turned off | The switch's line and the access row, *Off*. With MiniMed Mobile the glucose stops too, which the row says before and after | The row |
| Off and on, and the last card has just ended | *In the car now*: *Connected* | By itself, within 10 s |
| A look that waits for *Whole cover* | A notice under the size; the preview | *Use Whole cover*, which asks; another look |
| The question before *Whole cover* | A dialog | *Cancel*: *Fits wide screens* stays; *Use Whole cover*, and *Fits wide screens* again |
| On, no car | The page and its preview | Connect; the switch |
| On the music's cover | The car's card | Swipe to another card; the music app; the switch |
| *Sukrara's card* | The car, one swipe away | Its switch; music that starts |
| *Sukrara's card* on, and it waits: nobody knows whom the headphones' *play* would be taken from | Its row, in the place of the cost: "Waiting: it shows after music from an app that headphones can start" | Such music; its switch. An app without a media button receiver that others may name doesn't end it |
| On a tall screen: the card, and no number on it | The sentence under the sizes | None in Sukrara; the phone, and the switch |
| Value late, old, gone; sensor warming up, ended | On the cover, with the time | A new reading; the phone |
| A music app that never shows the glucose (it casts, or has no title) | Its own card | None of ours; nothing is lost |
| The card swiped away | The car's other cards | Swipe back; music that starts, unless ours was replaced meanwhile; the switch |
| Tip open, closed | Home | *Set up*, close, *Undo*, *Show closed tips* |
| *Glucose behind the wheel*, off | Its row, with what isn't known and a picture | The switch, which asks |
| The question before it | A dialog | *Cancel*: off; *Turn on* |
| On, and a number stands there | That screen, its title with the time and date | Its switch, the main switch: the song's own cover at once |
| On, and none stands there: the reading is old or corrected, the clock went back, no music | The song's own title and cover there; the card says why, but for the clock | The next reading of a later minute |
| **A number stayed there after the phone left** | That screen, with its time and date | The car: another source, or off. The phone connected again: the next song or reading. Then turn the option off |

**TalkBack:** the page reads like every settings page; each look and size is a radio with its name and description, and the
preview says the card's own sentence (`A11y`). In the car the cover is a picture that nothing reads aloud, and its title is
the song's: the value isn't put there for that either. *Read glucose aloud* is the way without looking.

### Google Play and F-Droid

**Both versions have the same code and the same manifest, with no word about cars:** no
`com.google.android.gms.car.application`, no `automotive_app_desc`, no media browser service.

- A declared media app is reviewed as one, and in production a refusal **rejects the submission**
  ([Google](https://developer.android.com/training/cars/distribute) [P]). The mirror would fail: *VC-1* asks for voice
  commands, and there is nothing of ours to play ([quality
  rules](https://developer.android.com/docs/quality-guidelines/car-app-quality) [P]).
- The review is for builds "compatible" with Android Auto, and that is what the declaration says. A plain media session needs
  none (my reading, not confirmed by Google).
- In the GitHub and F-Droid versions a declared media app needs *Unknown sources* in Android Auto's developer settings, which
  nobody should have to do. Whether a declared but untrusted app even keeps the plain card: [U].
- `ManifestTest` holds it: a merged manifest of either version with a car declaration fails.
- No Google library, nothing loaded from the internet: F-Droid is fine. An address of a cover on the internet isn't opened.
- **The privacy policy** (English and Spanish) names the music: which app plays, its song, cover and buttons, only while the
  switch is on and a car is connected, never stored and never sent. Data safety doesn't change: nothing leaves the phone.
  And who can see the card: any app with notification access sees a player with the song's words, its own cover and the range's colour, never
  the value. With *Glucose behind the wheel* on, the bitmap has the value, and then those apps and a car connected by Bluetooth get it too. The policy
  and the question before the switch say so.

**The risk that stays:** Android Auto may stop showing undeclared sessions. Then the card is gone and the music's own is
there: nothing breaks.

## How it is built

`:car` (`apps/android/car`, package `app.mauri.sukrara.car`), a library that depends on `:core:model` and `:core:graph` only:
no Compose, no `:monitor`, no `:integrations`. Its newest calls are Android 13's, which is the app's minimum (`getMediaKeyEventSession`,
`getMediaKeyEventSessionPackageName`), so nothing in it asks for the phone's version. `settings.gradle.kts` says that modules aren't added: this one is, and docs/ARCHITECTURE.md says why (it
must be able to go without touching anything).

```
settings, CarLink, MusicAccess ─► CarModule ─► CarCard.of ─► CardSession ─► Android Auto
music app ─► MusicWatch ─────────(every state, car thread)──────►│   ▲
hub, treatments, graph config ─► CoverPainter ─► CoverShelf ─────┘   └─ MusicRemote ◄─ buttons, keys
```

| Part | What it does |
|---|---|
| `CarCard`, `PlayPosts`, `MusicChoice`, `CarFaces`, `WheelRule`, `PictureAge`, `valueOldAt` | Every decision, pure |
| `CarController` | When: one coroutine on the car thread, from the first car to its end |
| `CardLife` | How a card ends, and when the next one may begin; one for all drives |
| `StoredWheel` : `WheelMemory` | The last number that went behind the wheel, written down before its title goes out. `CarPictures.stamp` is what that title gets; without one the bitmap is always the song's own cover |
| `CarModule` : `CarPort` | Built by `AppGraph`, started once storage is ready; off means nothing runs but a receiver that hears a car connect |
| `AndroidCarLink` | `androidx.car.app.connection.action.CAR_CONNECTION_UPDATED`, then the query with an *unstable* client. The one follower of the connection: the widgets on the car's screen take it from `CarState.connected`, what opening Sukrara means from `CarPort.carMayTap`. `:monitor`'s `AndroidRingPhone.inCar()` (#372) asks for itself as an alert rings: an alert depends on nothing here |
| `SessionWatch` : `MusicWatch` | `getActiveSessions(listener)` with its listener, the key session with its listener, one callback per session. A `SecurityException` = no access |
| `AndroidCardSession` : `CardSession` | The framework's `MediaSession`, not media3: exact control of each state, no service |
| `CoverPainter` | `GlucoseCover.image`; one at a time off the main thread, the newest wins |
| `CoverShelf` | An exported, read-only provider `${applicationId}.carcover` that serves only `getCallingPackage()` = Android Auto, from memory, a random name for each picture |
| `CarMusicAccess.kt` (`:app`) | The only file that names `ListenerAccess` |

- **Nothing here may end the process: it rings the alerts.** Every callback, timer and drawing goes through
  `Survived.report`, and a failure closes the card.
- **Drawn again** at a reading, a song, a changed setting, unit, language or clock format, and at `nextCardChangeAt` (a timer
  while connected, and `freshnessTicks`). Nothing on a fixed beat. A song waits up to 300 ms for its picture; then it goes
  with its own cover, and the glucose follows. Another person's or source's glucose never waits: the picture goes first.
- **Due** is a picture from the moment it is asked for, not only at its next step: a new reading that can't be drawn closes the card
  after the same 30 s, and the first picture that comes brings it back.
- **As built, beyond the design:** a music app that is stopped or failed reads as "paused" on our card (an error of theirs would
  stand on it); while Android gives the media keys to a call or to Sukrara's own alarm, the music stays the app that had them last; a
  music app that says no title for a while keeps its card as long as it plays;
  *play* without music goes nowhere in a call, or when Android won't say who has the keys; the music app's own buttons are passed on only
  from apps on media3, which say what a button's picture means (Spotify's aren't).
- **Two pictures:** the address gets `CoverShape.CROPPED` for *Fits wide screens* and `WHOLE` for *Whole cover*; the bitmap the
  song's cover, or *Big number* in the address's form with *Glucose behind the wheel* (`CarCover.wheel`). `TALL`, by address, replaces `CROPPED` once the bench has shown that the
  card takes it. One constant each (`PictureWay`, the shape), no setting.
- **Lighter colours in `CROPPED` and `TALL`:** under the veil the app's own very low has a contrast of 1.4 [E], so the reds, the
  orange and the magenta are lighter there, on black: every range has 2.1 to 2.3 (white 2.9), very low no less than in range. The play
  button keeps the app's colour (`accent`).
- **An address nobody opens** within 10 s is written to the log (never the song, never a value). The bitmap doesn't take the
  glucose instead: that could be the screen behind the wheel.
- **Battery:** only while a car is connected, when the phone draws the car's whole screen anyway; a picture per reading.
- **A tap on the card** is Android Auto's: it opens Sukrara, and [answers no alert](#a-tap-on-the-card-and-an-alert). Our session names no page
  for it.
- **Before the first unlock** nothing runs: the settings are encrypted until then.

`GlucoseCover` (`:core:graph`, branch `car-graph`) says the reading's time at every age and gives the range's colour, as asked here.

### Tests

Pure first: the table above as cases of `CarCard.of` and `PlayPosts`; `MusicChoice` with a silent player, a mirror of us,
casting, two apps; `CarFaces`, all four; `WheelTitle`, no minute twice; `PictureAge`; `valueOldAt`. Then with Robolectric: the session's posts in order for a script of
the music (start, pause, song, app change, crash of the music app); no command changes our state; *play* is never sent while
the key app is Sukrara; a refused caller of the provider; closing takes the glucose off first. `StandInCar` keeps an ended card for 7 s with its picture, hands it to a session that comes earlier, and may open
covers late or not at all: every test of `CarController` runs against it, and none may end with a card that was taken over; **no title, artist, album or
description ever has the value**. `StandInWheel` keeps the first picture of each title for good, over all drives, and looks only at the first 63 bytes: at every second of
`WheelTest` the number there is current and the right person's. Each of its rules was broken once by hand, eleven in all, and a test failed each time. `ManifestTest` (no car declaration, one listener), `SettingsSchemaTest`, the
search, the page's gallery in both languages, the surface `music-cover` in the layout tests and goldens.

## The build

| Who | Files | Not theirs |
|---|---|---|
| **Cover** (`car-graph`, running) | `:core:graph`, `CardSurface`, `surfaces.json`, `ExampleCard.cover` | |
| **Engine** | `apps/android/car/**`, `settings.gradle.kts`, `AppGraph.kt`, `CarMusicAccess.kt`, `ManifestTest`, `allow.json`, `in_minimed_listener`, debug commands in `src/debug`, docs/ARCHITECTURE.md | `:monitor`, `:integrations` but for that one string |
| **Page and words** | `settings.json` and the generated spec, `feature/settings/car/**`, start page, search, `SettingsDeps`, home's tip, FEATURES, README, website (Features tile, privacy policy; English and Spanish), QA, `changes/android-auto.md` | `AppGraph.kt`: the engine passes the `CarPort` in |

Order: engine and page side by side now; the page draws the preview once `car-graph` is merged into `car`; the last part only
after check 1 below. An agent that drew none of it goes through docs/SETTINGS.md §8 before the owner sees the page. `:car`
lands after `ring-slow`: the alerts must be heard in the car before the car invites people to look at glucose there.

### Before it ships

On the emulator, in this order. **1 decides the rest.**

1. First: does Android Auto load a cover from Sukrara at all? The lab served a file, Sukrara a pipe, which can't be read twice. Then two
   different pictures by address and bitmap: which one does the card take, and which one the head unit's own media data? *Apart* →
   `PictureWay.Apart`. *Together* or unclear → no release. *(Passed twice on 24 December, 6:39 and 6:53 PM, by the size of
   what the head unit is sent: 30,726 and 33,142 bytes with the switch off and on, 35,557 and 36,777 with the glucose on both pictures.)*
2. The same song, five pictures a minute apart: does the card change each time, and does Android Auto send the car each one
   or only at a new title? Again with another app open over the dashboard: are the addresses still opened? *(24 December: yes.
   Not with *For you* in front: check 13.)*
3. The access given and the listener *unbound*: does `getActiveSessions` answer? *(24 December: yes.)*
4. The wheel's keys and the card's buttons, 20 each, with the mirror up: play, pause, twice quickly, next, during a new song,
   after an app change. The music must obey each. Then the switch off and on within 2 s, and *next* and *pause* on the card. *(24 December: all
   obeyed. After an app change only one press was tried. Off and on needs doing again, once within the goodbye and once after it: check 13.)*
5. Switch off, quiet and with 16 loops; take the access away; kill Sukrara while music plays; pull the cable. Is the music's card back, do its keys
   work, is there no glucose anywhere, and after how long? In the log: the session ends 2 s after the song's own cover is *opened*, 10 s at most.
   *Next* on our card in the first second after the switch: the music obeys. *(25 December: passed for these four.)*
6. No music at connecting; *play* on *Sukrara's card*; Android Auto's *Start music automatically* when ours was the last
   card.
7. Readings stopped: 5 and 20 minutes later the card says so. *(24 December: struck at 5 minutes, and with each song until 11. Not 20.)*
8. `CROPPED`, `TALL` and `WHOLE` on small, wide and tall screens; look B in each, by day and at night, in a low's and a high's colour. *(25 December:
   `CROPPED` passed on wide and small screens and by night, and failed on a tall one.)*
9. A very low rings while the music plays: next, pause, a tap on the card, with Sukrara open on the phone, behind another app, closed, and its
   process ended (`am kill`). It rings on, *Recent activity* has no *answered*, and the followers are told after 5 minutes. Then one touch in
   Sukrara: it stops. Again, a tap on the alert's notification on the phone: it stops at once. Out of the car for a minute: the icon stops
   it at once; with the process ended a moment later, untouched: write down how long.
10. Two real music apps, a podcast app, and another glucose app's player beside them. *(24 December: a second test player that starts takes the
    card. As a glucose app it brings a second value, [Open points](#open-points).)*
11. *Play / pause* pressed once, right after Sukrara's own alarm sound: the music reacts, the alarm neither stops nor counts as
    answered. Android 16 may give the next media key to the app whose player was heard last, which is Sukrara then. Our card
    passes it to the music it remembers. *(25 December: passed, once.)*
12. **The headphones' *play* after an alarm.** Music paused, an own alarm, the car disconnected, then *play* on a headset
    (`adb shell input keyevent KEYCODE_MEDIA_PLAY`): the music app starts. The same without music and with *Sukrara's card* on; then both after a
    restart of the phone. `adb shell settings get secure media_button_receiver` and `dumpsys media_session` ("Last MediaButtonReceiver") before
    and after each. What passes decides the default of *Sukrara's card*. *(25 December: the music starts, with *Sukrara's card* off.)*
13. **Swiped away** ([the rule](#a-card-that-was-swiped-away)). Swipe from ours to *For you*, readings a minute apart:
    - *(25 December: passed, quiet and with 16 loops; the swipe back only quiet.)* 6 minutes there: *card holds an old number* 311 s after the reading that ours showed; then in `adb logcat -s Gh.ComposeMediaSwitcher` *Item
      removed after timeout*, **`Added new items`** with `app.mauri.sukrara`, never `Replaced items`; one *nowPlaying session changed*, to the music's
      own card; **none after ours says "playing" again**, 3 s after it was added. Swiped back: the current number, *pause* on the button.
    - To *For you* again for 6 minutes: replaced again, and nothing moves.
    - The same several times with 16 loops on the phone: the new session 10 s after the old one's end, **never `Replaced items` with ours** after
      *card holds an old number*. Does Android Auto list it while it still says "paused"?
    - Swiped away in the second in which the struck cover is posted, back after 2 minutes: is a cover that was opened as the card left also the one
      that stands there?
    - 4 minutes there: nothing is replaced, nothing moves.
    - After a replacement: the music paused for 20 s and on again; a call of 6 minutes; an own alarm. Which card is in front?
    - The wheel's *play / pause* and *next*, 5 each, in the 15 s of the replacement and after it. The music obeys each.
    - **What else brings ours to the front?** After a replacement start another app's player, then end it. Then the music paused and on again. And: connect
      with the music paused, then play: is ours in front, as *Starts driving* says?
    - Off, 0.4 / 1.0 / 1.7 s, on, then *next* and *pause* on the card: the same session answers (one `released` less in the log). Off, 5 s, on: the new
      one 10 s after the old one's end, `Added new items`, in front.
    - One reading each with the car's own screen over Android Auto (`focus video off` in the head unit, then `focus video on`), the app list, the music
      app's own page: are the covers opened?

**How to run them** (a debug build with synthetic glucose; `debug` = `adb shell am broadcast -n
app.mauri.sukrara/.debug.DebugReceiver -a app.mauri.sukrara.debug.`…): `SYNTHETIC --ez on true`, then
`adb shell cmd notification allow_listener app.mauri.sukrara/app.mauri.sukrara.integrations.minimed.MiniMedListener`, then
`CAR --ez on true --es way apart`. For 1, `apart` already sends two different pictures: the glucose by address, the song's cover as the
bitmap. `CAR --es letter A` (B, C, `off`) puts a letter on both, under a title of its own (*Song · A*). `CAR --ez wheel true` turns *Glucose behind the wheel* on. For 5, `adb shell am crash app.mauri.sukrara`, and `cmd notification
disallow_listener`. For 7, `SYNTHETIC --ez frozen true`. For 8, `CAR --es shape cropped|tall|whole|any`. For 9 and 11, `SYNTHETIC --ez on true
--ei cycle 135` (its lowest point). What Sukrara says: `adb shell dumpsys media_session` (session `SukraraCar`) and `adb logcat -s
SukraraDebug Sukrara.car`: `CAR` alone logs what counts and what the car shows; `Sukrara.car` follows every cover by the end of its random
name: *posted* (with the reading's age), *opened after … s*, *not opened after 10 s* (*replaced* when a newer one is up), *after 30 s*, and every
other app that asked for one. For 13 it also says *card holds an old number*. `CAR --ez replace false` leaves such a card as it is.

**In a real car, parked, before the number may stand behind the wheel by default** (until then it is each person's choice
after a look at their own car, and the first car's answers are [above](#in-a-real-car-25-december-2026)):

1. Does the screen by the speed show the song's cover with Android Auto at all? Which of the two pictures?
2. Does each number replace the one before, also with a long song name, and with a song that was there yesterday?
3. Does it go when the switch goes off, when Sukrara is stopped, and when the phone leaves, by cable and wirelessly? How long
   does it take?
4. Can the reading's time be read there?
5. Does the car announce or scroll anything when only the picture changes?

More than one make of car has to pass before a default changes; one car proves only itself.

## Left out of the first version

| What | Why |
|---|---|
| A car declaration (taskbar icon, full player) | Google Play's review of the whole update; *Unknown sources* for everyone else |
| The pop-up over the map | [Above](#a-low-while-driving) |
| The value in the title | Old values in Android Auto's suggestions, scrolling, announcements |
| Coming to the front without music | Needs a false "playing"; then the wheel's keys come to us |
| A *Mute* or *Answer* on the card | One slip silences a very low |
| Browse, search, queue, voice | The music app has them, one tap away |
| Finding out the car's layout | Not possible; *Size on the cover* instead |
| The value in the taskbar (root) | After the trial on a phone with root |
| A row for car widgets | Google hasn't released them; Sukrara's widgets are made ready on their own |

**Discarded after the bench:** the app icon as the value (it stays at the value it had when the car connected, and a tap on
an old one made Android Auto crash [B]); the weather category (it draws well beside the map [B], but Google Play allows it
only for weather); glucose as a message (chimes at each reading, and the card kept an old value for minutes after it was
taken back [B]).

## Open points

- **Tall screens** [B]: in the older design the card is a low strip that shows the middle of the cover, with the title over its left part, so no
  number is seen there. Android Auto doesn't tell an app the screen's shape, so Sukrara can't choose another drawing by itself. **For later:** a third
  size that the person chooses, *Fits tall screens*, with only the number and its arrow in the part of the strip that the title leaves free. First
  measure that part with the lab's grid, with a long title too.
- **[U] Behind the wheel**: the guesses, and what stays when the phone leaves ([above](#behind-the-wheel)). On the bench, without a car: two titles, one as
  `DISPLAY_TITLE`: which one is the head unit sent, and which one stands on the card?
- **The access given back during the same drive** [B, 2 of 2]: our card doesn't come back until the switch goes off and on, or Sukrara starts again.
  To cure in `:car`.
- **[U] After a card was replaced** (check 13): the swipe back on a slow phone, a second absence, a call, and who gets the wheel's keys as the old
  session ends and in the 10 s without one.
- **[U] What else brings our card to the front** after a replacement, or leaves it behind when a car connects with the music paused (check 13).
  What stands there is current either way.
- [U] The car's own screen in front of Android Auto (its radio), the app list, the music app's page: if no cover is opened there for more than 5
  minutes, the music's card is in front afterwards and the glucose one swipe away, although nobody swiped.
- **Two values on one card** [B]: if the app that plays is another glucose app with a silent player, ours stands on the cover and theirs is the
  title ("88 → · 1.2 U" under Sukrara's 173). To decide: whether such an app counts as music.
- [U] Other cars than the one that was tried, and in that one what is left of [the parked list](QA.md#q40-android-auto-in-a-real-car).
- [U] The older card's veil by night and with other covers: measured with one cover, by day.
- [U] Whether the redesign takes the address or the bitmap.
- [U] Whether *play* reaches a music app that isn't running through `dispatchMediaKeyEvent`.
- [E] The car's screen keeps the phone awake enough for a timer to be on time.
- The music apps' own buttons by their real pictures (media3 has a key for an icon's address): after the first version.
