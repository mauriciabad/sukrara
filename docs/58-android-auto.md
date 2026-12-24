# 58 · Android Auto: the glucose on the music's cover

Issue #366. Designed, built and put on the emulator on 24 December 2026. Android only. Marks: **[B]** seen on the bench (Android 16 emulator, Android
Auto 18.2.664664, Desktop Head Unit), **[P]** read in a primary source, **[R]** reported by others, **[U]** untested, **[E]**
my own estimate. **No car has been tried yet.**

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
2. The glucose goes only to screens where Sukrara can take it back ([Two screens, two pictures](#two-screens-two-pictures)).
3. No car declaration in any version, so no car review and no *Unknown sources* ([Google Play and
   F-Droid](#google-play-and-f-droid)).
4. No pop-up over the map for now ([A low while driving](#a-low-while-driving)).
5. No key, button or tap in the car answers an alert.
6. A card that the driver swiped away never keeps an old glucose: a new one takes its place, behind the card they chose ([A card
   that was swiped away](#a-card-that-was-swiped-away)).

**What would make it worse than nothing:** an old value that looks current; a play button that does nothing; an update
refused by Google Play, which also holds back fixes to the alerts; a driver who trusts the card and turns the alerts down.
Each has a rule here and a check in [Before it ships](#before-it-ships).

## What it does and doesn't

**The one place with the facts.** Whoever writes a text about Android Auto in Sukrara takes it from here, and whoever changes the code or measures
something changes the row and the texts it names.

How it is known: **code** = the file that does it, held by a test · **seen** = on the emulator (Android 16, Android Auto 18.2.664664, the test
head unit "wide", a test player, made-up glucose) on 24 December 2026 · **reported** = by others · **not proven** = nobody has looked. **→ 7** =
check 7 of [Before it ships](#before-it-ships) answers it in the coming emulator round, **→ car** = only [QA Q40](QA.md#q40-android-auto-in-a-real-car).

Where it is said: **W** the website's Android page (en, es) · **T** its Features tile · **P** the privacy policy · **R** README · **F**
FEATURES.md · **C** changes/android-auto.md · **S** Settings › Android Auto itself. "–" = nowhere, on purpose or because nobody needs it.

### What shows, and when

| Fact | How it is known | Said in |
|---|---|---|
| The glucose, its arrow, its reading's time, a mini graph of the last 3 hours and up to two metrics stand on the cover of what plays | code `GlucoseCover`, `CarChoices.cover` · seen, 6:43 PM | W T R F C |
| Music, a podcast or a radio: whatever plays on the phone and has a title. Not what is cast to a speaker | code `MusicChoice` · seen with the test player only · Spotify, YouTube Music, a podcast app **not proven → 10** | W R F C |
| Playing or paused, while Android Auto is connected, the switch is on and monitoring runs | code `CarCard.of` · seen | F S |
| Music that starts brings it to the front by itself, within a second | seen, twice | W F |
| A new reading is on the card within 2.5 s of its cover, also with Google Maps over the whole screen | seen, 9 of 9 with ours in front. A tenth, at 6:50 PM under Maps, wasn't opened for 30 s: probably another card was in front · **→ 13** | F |
| A follower sees the glucose of the person they follow, with the page's choices of their own phone | code `AppGraph.car`, `CarSettings` · **not proven** in the car | W P F |
| A song without a cover of its own, or with only an address, gets a dark ground: Sukrara loads nothing from the internet | code `songOf`, `DARK` · how many music apps give only an address: **not proven → 10** | F |
| On the phone nothing is added: no notification, no second player | code `AndroidCardSession` · nobody looked at the phone's own media controls: **not proven → 10** | F |

### On which screens

| Fact | How it is known | Said in |
|---|---|---|
| Android Auto's card on the car's centre screen | seen at 1280 × 720, by day. Small, portrait and very wide screens, the night: **not proven → 8** | W R F C |
| **Behind the wheel**, and wherever the car draws by itself: the song's own cover (a dark picture without one), never the glucose | code `CarFacts.way`, `CarDecisionsTest` · seen twice, by the size of what the head unit is sent · a real car: **not proven → car** | W R F P C |
| Android Auto's older design cuts the cover's sides, greys it and writes over its lower part; *Fits any car* stays whole there | seen | W F S |
| Its new design shows covers whole and bright | reported. Which of the two pictures it takes: **not proven** | W F S |
| No full player: a tap on the card opens a page on the phone | seen | F |
| **Any real car** | **not proven → car.** "Nobody has tried it in a real car yet" stays until somebody has | W T R F C |

### What it needs

| Fact | How it is known | Said in |
|---|---|---|
| Notification access. The switch asks before it turns on; *Not now* leaves it off; without the access nothing shows, *Sukrara's card* neither | code `CarPage`, `CarPageTest`; `CarCard.of` | W T P R F C S |
| For the music no notification is read; the access works although Android has the listener unbound | code `CarMusicAccess` · seen, 6:39 PM | W P R F C S |
| Installed from a file, Android refuses the access once, and then App info has *Allow restricted settings* | code `CarAccess`, `CarAccessTest` · the way itself measured on Android 17 for MiniMed Mobile ([docs/51](51-minimed-source.md)), read in the source of 13 · walked from this page: **not proven** | W R F S |
| Sukrara 0.28 or newer | the release plan: look at the number again on the day | W |
| Android 13 or newer | code: nothing newer is called · run on 16 only; 13, 14, 15 and 17 **not proven** with a car | W F |
| Android Auto on the phone, up to date. Since 17.3 it gives any app's media session a card | reported ([9to5Google](https://9to5google.com/2026/10/02/google-android-auto-media-app-updates/)) · seen with 18.2, its developer mode on, as the test head unit needs. A phone without that mode: **not proven → car** | W S |
| No root, nothing to turn on in Android Auto, the same in every version of Sukrara | code `ManifestTest` · seen with *Unknown sources* off | F |
| Off until the person turns it on, because everyone in the car sees that screen | code `car.on` | W R P F |

### Looks, sizes, metrics

| Fact | How it is known | Said in |
|---|---|---|
| Five looks: *Mini graph* (recommended), *Big number*, *Graph*, *Lower half*, *Corner*. The last two need *Whole cover* | code `CoverLook`, `wholeOnly`, the goldens `cover-looks` · on the car's screen only *Mini graph* was seen; the others **→ 8** | W R F S |
| *Fits any car* is the default. *Whole cover* is larger, asks first, and says why: with the sides cut, 163 reads 63 | code `CarPage.chooseSize`, `CarPageTest` · 124 read 24 in the lab | W F S |
| Nothing else turns *Whole cover* on: no look, no search, no settings file | code `CarSettings.FROM_FILE` | F |
| The number and its arrow have the range's colour, in both sizes; so do the play button and the progress line. On the side card the reds, the orange and the magenta are lighter | code `CoverFace`, `GlucoseCover.accent` · seen in range (green). A low, a high and very high: **→ 8** | W R F |
| The time of the reading is on every cover; axis labels only with *Whole cover* | code `GlucoseCover`, `CarChoices.cover` · the time seen | W F S |
| *Metrics shown*: as in the app, none, one or two. *Lower half* has room for one, *Corner* for none | code `CoverLook.metrics` · two seen | F S |
| Left out, because it can't be read or acted on while driving: treatments, lines, the range in words, the sensor's time, the insulin rate | code `GlucoseCover.style` | F |

### Buttons, and what the card loses

| Fact | How it is known | Said in |
|---|---|---|
| The title, the artist, play, pause, next and previous are the music's, on the card and on the wheel | code `SessionWatch.send` · seen, 100 of 100 presses. During a new song 5 of 5; after another app has started only one press: **→ 4, 10** | W R F C |
| Forward, back and the position too | code · **not proven**: nobody pressed them | F |
| Browsing, searching, the queue and voice stay in the music app, in the car's app list | code `Play.FORWARDED` · voice **not proven → 10** | W R F S |
| Only some of the music app's own buttons pass: from apps on Android's media3. Spotify's like doesn't | code `MusicButtons` · Spotify itself **not proven → 10** | W F |
| A tap opens the music app on the phone, or Sukrara where the music app names no page | code `CarController.stand` · seen for the second | F |

### Other cards, calls, other music

| Fact | How it is known | Said in |
|---|---|---|
| Swiped to another card, that one stays in front, and the glucose is one swipe away | code `HeldCover` · before ours is replaced, music that goes on after a pause brings it back in front · the new card behind the driver's: **not proven → 13** | W F |
| Back at the card: the current value. Within about 15 s of the first newer reading the previous one stands there for a moment, with its time | code · **not proven → 13**: the build before the cure showed 167 for 5 s when it was 162 | W F |
| A call has the screen; afterwards the glucose is back with the music | code, `CarControllerTest` · **not proven → 13** | F |
| Another music app that starts takes over the card | seen once. The first one again, the second one closed: **→ 10** | F |
| If that app is another glucose app with a silent player, the card has two values: Sukrara's on the cover, theirs as the title | seen, 7:01 PM. Whether such an app counts as music is open ([Open points](#open-points)) | – |
| The switch off: the song's own cover at once, the music's own card 2 s later | code `AndroidCardSession.close` · off and on seen three times; what is left on the screen: **→ 5** | F |

### Old readings

| Fact | How it is known | Said in |
|---|---|---|
| Struck through and grey once it is old, *no readings since* from 20 minutes, as everywhere | code `nextCardChangeAt`, the freshness steps' tests · on the car's screen seen only at 1 minute: **→ 7** | W F |
| A new cover that can't be drawn within 30 s closes the card | code `PictureAge`, `CarControllerTest` | F |
| If Sukrara stops, or its access is taken away, the music's own card is back | Android's source · **→ 5** | F |

### Alerts

| Fact | How it is known | Said in |
|---|---|---|
| The card is no alert: nothing rings from it, and nothing pops up over the map | code: `:car` doesn't know `:monitor` | W R F C |
| No button, key or tap in the car answers an alert; the phone does | code, [SPEC §4](../contracts/alerts/SPEC.md), `CarCardTapTest` · **→ 9, 11** | W F |
| From 0.27.0 on an alert sounds in the car from the **phone's own speaker**, some seconds later where Android Auto silenced it (#372) | code `RingProof` · read in Android's logs with a real Android Auto on an emulator; nobody heard it · **whether it is heard in a car: not proven → car. No text promises the car's speakers** | W R, the change file of 0.27.0 |
| Do Not Disturb has to allow alarms. Where only reminders get through, an alert at most vibrates | code `PhoneSound`, `DndRingTest` · read in the same logs, 7:05 to 7:33 PM | W, the change file of 0.27.0 |
| The music stops for an alarm and comes back, and the glucose with it | with the music's own card in those logs; with ours on it **→ 9, 11** | – |

### *Sukrara's card*

| Fact | How it is known | Said in |
|---|---|---|
| A card of its own when no music app is open. **Off by default** | code `car.ownCard` | W R F C S |
| One swipe away: it never says that it plays, so it doesn't come to the front, and stays once it was swiped to | code `Play.OWN` · seen with the lab's session, not with this one: **→ 6** | W F |
| Its cost: after an alert, the headphones' *play* may start nothing until the music app is opened | Android's source · **→ 12**, which also decides the default | W F S |
| It waits until music has played from an app that headphones can start | code `SessionWatch.wakes` · **→ 6** | F S |
| *Play* on it starts the last music app | code · **not proven → 6** | F, as not proven |

### Widgets, battery, privacy

| Fact | How it is known | Said in |
|---|---|---|
| Sukrara's home screen widgets are ready for Google's widgets in the car, on Android 17 and newer | code `WidgetScreen`, `CarWidgetTest` · Google hasn't released them, and nobody has seen ours there ([docs/12](12-android-widgets.md#in-a-car-366-2026-12-24)) | F only, on purpose |
| Nothing runs without a car, but one receiver. With one, a cover per reading and per song | code `CarModule` · **what it takes of the battery was never measured** | – |
| What plays is never stored, logged or sent. Kept: that a car was connected once, and in the diagnostic log when Android Auto connected and left | code `CarRecord`, `CarModule.start` | P F S |
| Only Android Auto can open the picture. An app with notification access sees the song and the range's colour, never the value | code `CarCoverProvider`, `CarCoversTest` · seen: nobody else asked | P F |

### What isn't there

- **The glucose behind the wheel**: only after a check that a person does parked ([Two screens, two pictures](#two-screens-two-pictures)), which isn't built.
- **A pop-up over the map, an icon in the car's bar, a page in the car's app list**: they need a car app in the manifest ([Google Play and
  F-Droid](#google-play-and-f-droid)).
- **The value as text**: never in the title, and nothing in the car reads it aloud. *Read glucose aloud* does, on the phone.
- **Cars with Android built in**, used without the phone: only Android Auto from the phone counts (`AndroidCarLink.PROJECTION`).
- **Google Play, at first.** GitHub, and with it F-Droid and Obtainium, gets 0.28.0; Google Play when the owner says so, after *Data safety* has been
  looked at again. How Google sees a media session that isn't declared: **not proven**.

### What the coming emulator round must answer

| Question | Check | If the answer is no |
|---|---|---|
| Is the old number gone after a swipe, does the new card stay behind the driver's, and does nothing but another card in front keep covers from being opened (the car's own screen, the app list, the music app's page)? | 13, before everything else | Notice after 4 minutes instead of 10 s, or no card until the music starts. W "Just after you swipe back…", F *Swiped to another card* and *States and exits*, QA Q40 |
| Does a value that gets old say so on the car's screen, at 5 and at 20 minutes? | 7 | No release before it does |
| Two real music apps and a podcast app, one after the other and back: does the card follow, does every press reach the right one, which of their buttons are missing, which covers are dark? | 10, 4 | W and F "Some of the music app's own buttons…", "whatever plays" |
| Our own alarm with the glucose on the card: does it ring on through next, pause and a tap, does the music come back with the glucose, and does the headphones' *play* find the music app? | 9, 11, 12 | No release before the first two are cured; the last decides *Sukrara's card* |
| Small, portrait and very wide screens, the night, the colours of a low and a high: is *Fits any car* whole and readable in each? | 8 | The shape (`CoverShape`), W step 3 and S "nothing is lost where the cover is cut" |
| Switch, access, cable, Sukrara ended: is the music's own card back, does it obey, is no glucose left? | 5 | No release before it is so |
| *Sukrara's card*: one swipe away, does it stay, what does *play* on it start? | 6 | It is off by default. If it harms the music's keys, its switch goes, with its sentences in W, R, F and C |

### The website's pictures

They come from the emulator round (`web.py`), with made-up glucose and the test player's drawn covers. WebP by `tools/img/webp.py`, 300 KB each at
most. **Only the card is cut out:** the map beside it is Google's. Then the names below go into `website/src/lib/screens.ts` (the page into
`settings-screens.ts` and the gallery's *Everything else*), and the comments in `android.mdx` and `es/android.mdx` turn into the two lines they name.

| Name | File in `website/src/assets/` | Size | From | Alt text |
|---|---|---|---|---|
| `carCard` | `car/{en,es}/card-{light,dark}.webp`: day, night | 410 × 700, the head unit's own at 1280 × 720 (x 860, y 10), shown 246 wide; sharper: 1920 × 1080 at 240 dpi, 615 × 1050 | `web-card-{en,es}-{day,night}.png` | Android Auto's music card: … mg/dL with its arrow, the time and a mini graph on the song's cover; below, the song's title, pause, previous and next. · La tarjeta de música de Android Auto: … mg/dL con su flecha, la hora y una minigráfica en la portada de la canción; debajo, el título, pausa, anterior y siguiente. *(… = the picture's value)* |
| `setCar` | `settings/{en,es}/android-auto.webp`: English light, Spanish dark | 822 wide, whole, the empty foot cut | the gallery's `car-on-en-light.png`, `car-on-es-dark.png` (`CarGallery`), no emulator needed | Page name *Android Auto*. Glucose in the car on, with its access, the cover as the car draws it, its size, the five looks and Sukrara's card, off. · Glucosa en el coche activada, con su acceso, la portada como la dibuja el coche, su tamaño, los cinco aspectos y la Tarjeta de Sukrara, desactivada. |

The five looks need no picture of their own: `setCar` shows them. The Features tile takes `shot="carCard"`; a tile with a picture is a button, so
its link *How to set it up* goes then.

## What the bench showed

| Question | Answer |
|---|---|
| Does a session with no car words in the manifest get the card? | **Yes, the full card**, with *Unknown sources* off [B, with Android Auto's developer mode on: the test head unit needs it]. Press reports the same since 17.3 ([9to5Google](https://9to5google.com/2026/10/02/google-android-auto-media-app-updates/)) [R] |
| What is missing without the declaration? | An icon in the taskbar and the launcher, and the full player: a tap on the card opens the app on the phone [B] |
| What does the card do to the cover? | The current design cuts a square to its middle 59 %, greys it to about 27 % of its strength and writes over its lower part [B]. The redesign, in beta since December, shows it whole and bright ([pictures](https://www.androidauthority.com/android-auto-redesign-ui-first-look-apk-teardown-3743306/)) [R] |
| Can Sukrara tell which one a car has? | No. What Android Auto tells a media app says nothing about the screen [R] |
| Does the mirror work? | Yes: it takes the front, and next, pause and like reach the music [B] |

**24 December, evening**, the built app on the same bench, readings a minute apart, the Mac very busy (all [B]):

| Question | Answer |
|---|---|
| Does Android Auto open Sukrara's covers? | Yes, 0 to 2.5 s after each is posted, while our card is in front; also under Google Maps over the whole screen (4 of 4). Nobody else asks for one |
| With another card swiped in front | **None is opened** until ours is swiped back; then the newest, within about a second |
| What does our card show at that moment? | **The picture it held**: 167 of 6:55 PM in full colour at 6:57, for about 5 s, until 162 was there. The title was already the new song's |
| Coming back from Maps | The song's own cover (the bitmap) first, then the current value. So the bitmap seems to stand in where Android Auto has no picture of a card (seen once) |
| An ended session's card | **Android Auto keeps it for 3 s** (its log, 3 of 3: "Scheduling removal … in 3000ms"). In that time a new session of the same app may take the card over ("Replaced items", seen once with the test player) instead of getting its own ("Added new items") |
| Our session, new and "playing" | In front within a second, its cover opened at once (twice) |
| Closing the card when a cover isn't opened for 30 s (the rule tried first) | It was back 1 s later, "playing", **in front of the card the driver had chosen** (twice) |
| The buttons | Play / pause, next and previous from the card and from the wheel: all 100 obeyed; so were a double press and presses after off and on within 0.4 to 1.7 s |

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
| Plays, and the driver has another card in front | "paused", from the moment our card holds an old glucose until they swipe back ([below](#a-card-that-was-swiped-away)) | The driver's card; ours one swipe away | To the music's own session [U] |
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

1. **The glucose goes only where Sukrara can replace it.** A song's data has two picture fields. The *address* carries the
   cover with glucose, for Android Auto's card; the *bitmap* carries the song's own cover, untouched, for the car's own
   screens. Behind the wheel the driver sees the cover as without Sukrara. That the card takes the address and the car the
   bitmap was reported [R], and the bench has shown it (check 1 [B]): `PictureWay.Apart`. What the screens of a real car
   take is still [U]. If one ever takes the card's picture, `PictureWay.Together` shows no number in a car that wasn't checked.
2. **The value is never in the title, artist or album.** It would perhaps make the car see a new song and take the new
   picture, but every few minutes a title would scroll or a car announce a song, Android Auto's suggestions keep the title
   they copied ([GlucoDataAuto #12](https://github.com/pachi81/GlucoDataAuto/issues/12) [R]), and a car that keeps the
   picture may keep the title too. An invisible change of the title has the first and last problem as well.
3. **Every cover says its reading's time, from the first second**, as the *Graph only* widget does for the same reason (a
   launcher that stops redrawing). An old picture then says 14:32 beside the car's clock. On a 23 mm cover the time can't be
   read (a text needs 3.5 mm, 15 % of it [E]), so the time alone isn't enough there, and rule 1 stands.
4. **The number behind the wheel is the person's choice, after a check they do parked** (below). Off until then.

| When | The card (address) | The car's own screens (bitmap) |
|---|---|---|
| A reading, a song | A new cover at a new address | The song's cover; after a passed check, the new cover |
| The reading gets old | At each step of the freshness rules: struck and grey at 5 min, *no readings since* at 20 min | Same |
| A picture is due and doesn't come within 30 s | The session closes | Same |
| Off, access gone, monitoring stopped | The song's own cover first, the session ends 2 s later | Same |
| The phone leaves, Sukrara dies | Android Auto's screen goes, or the music's card is back | Nothing can be sent. Only the song's cover is there, or the car passed the check that it goes |

**The parked check** (*Behind the wheel*, second part of the build): the page asks to park, connect and play music. Sukrara
puts **A**, then **B**, then **C** on that cover, ten seconds each: letters, never a number that could be taken for glucose.
*Did each letter replace the one before?* Then: *Disconnect the phone. Did the C go away?* Two yes turn it on, for this car.
Anything else leaves it off and says why. Which car it is comes from the car's Bluetooth connection [U]; a car that can't be
told apart is an unchecked one, so a rental never inherits the yes.

### A card that was swiped away

Android Auto opens the covers of the card in front only, and shows a card that comes back with the picture it held, until the newest is
there [B]. After forty minutes away that would be a number forty minutes old, in full colour. Nobody can change a picture in the car
from outside, so **the card goes, and the picture with it**:

1. **Noticed.** The car holds a glucose of ours and hasn't opened the cover that replaces it for 10 s (a card in front takes 2.5 s at
   most [B]). So another card is in front, or something else keeps Android Auto from opening covers (check 13).
2. **Replaced.** Our session gets the song's own cover and goes on as it was for 2 s: a press in that moment still means what the card says,
   and reaches the music. Should the car open that cover, the driver has just come back: the glucose follows, and nothing is replaced.
   Else the session ends. Android Auto keeps its card for 3 s more [B], so the new session comes 4 s later: any sooner it might take over the
   old card, with its picture. It is "paused" and has the song's own cover; 2 s later it gets the glucose. A new session is a new card, because Android Auto lists sessions, not apps
   ([media3](https://github.com/androidx/media/blob/release/libraries/session/src/main/java/androidx/media3/session/MediaSession.java)
   [P]), and one that is "paused" from its start stays behind [B, with the test app].
3. **Swiped back.** The new card holds no number. The car opens the newest cover, and that is the sign. A second later Sukrara posts the
   same cover once more. Opened at once: the driver is still there, and the session says again what the music says. Not opened: they only
   passed by on the way to another card, and ours stays "paused".

| The driver | What they see |
|---|---|
| Swipes away and back before anything new has come | The current value, at once |
| Comes back within about 15 s of the first newer cover (10 to notice, 2 with the song's cover, 3 in which Android Auto keeps the old card) | For a moment the value before, with its time |
| Comes back in the second or two after that | No card of ours yet, only the music's own |
| Comes back later, after 2 minutes or 40 | The song's cover, then the current value; the button turns from *play* to *pause* a second or two later |
| Stays away; the song changes, or the music pauses and goes on, by hand or for an alarm | Once ours waits, their own card, whatever happens. Before that, music that goes on after a pause still brings ours to the front |
| Is in a call as a reading comes, and Android Auto shows the call | Ours comes back with the music, with the current value |
| Starts another music app | Ours in front with it, as at each start |
| Opens Maps over everything | No change: covers are opened there |
| Turns the switch off, or leaves the car | Nothing of ours |

- **Out of date** is the held picture as soon as a cover would be drawn otherwise in anything but the song: a newer reading, the next step
  of its age (91 s, 5 min, 20 min), a metric. Another song alone replaces nothing. So a number that looks new there is less than two
  minutes old, whatever the source's rhythm.
- **How often:** once each time the driver leaves. The new card holds no glucose until they come back, so nothing gets old there. That is
  what the song's own cover is for, first: should Android Auto load the first picture of a new card that nobody looks at [U], it has no
  number.
- **"Paused" while the music plays** is less than the truth, never more, so the law holds. The media keys stay with the music's own session,
  in Android (ours makes no sound) and in Android Auto (the app that started last [B]). On our card *play* stands only until the second
  look has answered. Pressed then, it goes to the music, which plays already, and the session says the truth at once: somebody believed it.
  It isn't turned into *pause*: Android Auto may send *play* by itself, and that would stop the music.
- **Music that goes on, or another app that starts, while it is being noticed** (an alarm pauses the music for some seconds) would bring ours
  to the front, with the old number. Then 5 s without the cover being opened are enough, and ours doesn't start until it is replaced.
- **For the 4 s without a session** there is no card of ours: nothing of ours can be swiped to, shown or pressed, and after a call or with
  another music app the glucose comes that much later. The buttons of the driver's own card and the wheel's keys go straight to the music; ours isn't
  between them.
- **A car that takes 5 s or more for every cover** would be asked without end whether the driver is still there: its second late answer counts as
  one.
- **A call** is one that rings or that somebody is on, as the alerts ask it: some apps leave the phone in that mode without one.
- **It waits by app, not by session:** some music apps begin a new session for each song.
- **No session that said goodbye is used again** (the switch off and on within 2 s, a picture that came too late): the car may hold an old
  picture of it.
- **A car that opens no cover at all** holds no glucose either: nothing is ever replaced.
- **What it costs:** music that goes on after a pause no longer brings the glucose back to a driver who swiped it away. They swipe, or
  start another music app.

**Compared, and left out:**

| What | Why not |
|---|---|
| No card until the music starts or resumes | No old number either, but no way back: in a long podcast the glucose would be gone for an hour. The next best, if the new card doesn't stay behind (`CAR --es away gone`) |
| Closing it after 30 s, open again with the next picture (`unopenedCloses`, removed) | It came back "playing", in front of the driver's card, at each reading [B] |
| A picture that can't mislead when it is held | Nothing tells that the driver is about to swipe, so every picture would have to be harmless: no number at all. One that is animated and turns grey by itself: nothing says that Android Auto plays it, least of all on a card that isn't shown [U] |
| Another title, another artist | Our card had the new song's title over the old picture [B] |
| A media id, extras | No sign that Android Auto drops a picture for one: nothing in Media3's documentation or in other apps' reports. Not tried [U] |
| Only the bitmap while away, no address | The card might come back with the song's own cover at once. But the opened address is the only sign that the driver is back: the glucose would stay away until the next reading |
| The same session made inactive and active again | Android Auto may know it by its token, and its picture too [U] |
| Another cover every few seconds, to notice it sooner | Drawing and loading all through the drive, for the ten seconds of one swipe |

### The journey

| Moment | What happens | What the person does |
|---|---|---|
| **Finds out** | Home's last tip, once a car was connected and only while none is: *Glucose in your car*. Else the row in Settings, the search, the website's Features page. Never a notification, never in the car | Opens the page, or closes the tip (*Undo*, *Show closed tips*) |
| **Sets it up**, at home | One switch. Android's own page for the access opens after one sentence that says why | Three taps. With an install from a file, first *Allow restricted settings* |
| **Starts driving** | Music that starts by itself brings the card to the front | Nothing |
| **No music** | Nothing of Sukrara's. With *Sukrara's card* on, it is one swipe away, and stays after it | One swipe, or nothing |
| **Browses or searches** | Not on our card. The music app is in the car's app list, as always, and voice goes to it. What it starts gets the glucose again | Opens the music app |
| **Wants another card in front** | It stays there. Ours is one swipe away, and never shows an old value | Swipes; swipes back for the glucose |
| **A call** | The call's card, by Android Auto. Afterwards ours says what the music says | Nothing |
| **A low** | [Below](#a-low-while-driving) | Stops, treats; the phone answers the alert |
| **No readings, sensor ended, warming up** | The cover says it as every card does: *no readings since 14:32*, *Sensor ended* | Nothing in the car. The fix is on the phone, parked |
| **A follower's phone** | The wearer's glucose, the same page. *Sukrara's card* has no name on it | |
| **Leaves the car** | The session ends. On the phone nothing was ever added: no notification, no second player | Nothing |
| **Turns it off** | The same switch. The song's own cover comes back within 2 s | One tap |

**What the mirror loses:** browse, search, queue and voice, which stay in the music app; buttons of the music app that we
have no picture for; the full player, for as long as there is no declaration; after an alarm with the music paused and a restart of the
phone, the headphones' *play*, until a music app is opened once ([above](#what-our-session-says)). A tap on the card opens the *music app* on the
phone (its own `sessionActivity`).

### A low while driving

- **The sound is the alert's** (#372, `:monitor`): nothing here plays, mutes or waits for it.
- **The card** has the new value within a second or two, in its usual place: the number, the arrow down, the play button in
  the range's colour. No other layout, no blinking, no words: the driver knows where to look. It doesn't push itself to the
  front, because the only way is to say "playing", and that is the music's.
- **Nothing in the car answers it.** The wheel's keys and the card's buttons are the music's. So a very low that nobody
  answers on the phone still reaches the followers after 5 minutes, which is right: nobody has shown that the driver is well.
  A *Mute* on the card is left out: a slip would silence a very low.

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
| Access | **Notification access** · To show the song and use its buttons. For the music, Sukrara reads no notification | **Acceso a las notificaciones** · Para mostrar la canción y usar sus botones. Para la música, Sukrara no lee ninguna notificación | | Under the switch. Given: *Allowed* · *Permitido*. From a file: the way past Android's refusal, below |
| Now | **In the car now** · *Android Auto isn't connected*, *On Spotify's cover*, *Sukrara's card*, *Connected. Play music to see your glucose*; only *Connected* while the switch or the access is what's missing | **Ahora en el coche** · *Android Auto no está conectado*, *En la portada de Spotify*, *Tarjeta de Sukrara*, *Conectado. Pon música para ver tu glucosa*; *Conectado* | | |
| Preview | The cover with this page's choices, *Example* and *Yours* | | example | |
| Size | **Size on the cover** | **Tamaño en la portada** | fits any car | |
| · any | *Fits any car* · Smaller, so nothing is lost where the cover is cut | *Vale para cualquier coche* · Más pequeña, para no perder nada si la portada se recorta | | |
| · whole | *Whole cover* · Larger, only if your car shows covers whole and bright. Where the sides are cut, 163 reads 63 | *Portada entera* · Más grande, solo si tu coche muestra las portadas enteras y con su color. Si se cortan los lados, 163 se lee 63 | | Asks first, below |
| **Look** · **Aspecto** | *Mini graph* (Recommended), *Big number*, *Graph*, *Lower half*, *Corner* | *Minigráfica* (Recomendado), *Número grande*, *Gráfica*, *Mitad inferior*, *Esquina* | mini graph | *Lower half*, *Corner*: *Needs Whole cover* · *Necesita Portada entera* |
| Labels | **Axis labels** · Your range and how long ago | **Etiquetas de los ejes** · Tu rango y hace cuánto | off | Other looks: *Only on Mini graph* · *Solo en Minigráfica*. Then *Needs Whole cover*. *Graph*, whole: *Graph always has them* · *Gráfica siempre las tiene* |
| Metrics | **Metrics shown** (`st_shown`): Same as the app, None, Only 1, Up to 2 | Its existing words | same as the app, two at most | Corner: *No room in the corner* · *No cabe en la esquina* |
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
  (16.3 and 6.3 in mmol/L) · *Use Whole cover* / *Cancel*, which keeps *Fits any car*. Its row says the same before and
  after. **No other way leads there:** the row and the notice's *Use Whole cover* go through that one question (`CarPage`'s
  `chooseSize`), a look that needs it is greyed and never turns it on, a result of the search only opens the page, and a
  settings file can't bring it (`CarSettings.FROM_FILE`): this phone keeps its size and the import counts one setting that
  couldn't be used. Considered: leaving *Whole cover* and what needs it out until the new design has reached most people;
  its number in the middle, safe in every car but no larger.
- **From a file**, Android refuses the access once and only then App info offers *Allow restricted settings*
  ([docs/51](51-minimed-source.md), measured), so App info can't come first. The dialog and the row say that it will be
  refused, and name the button of this phone's dialog (*Close*; *OK* on Android 13 and 14, `RefusalTexts`); back from there the row leads to App info, and back from App info the access page opens by itself.
- **A look that needs the whole cover** (*Lower half*, *Corner*): on any car's cover the drawing would have to move it to the
  top, against its name. So with *Fits any car* it can't be chosen. Chosen before, it stays ticked and stored, the car shows
  *Mini graph* (`CarChoices.cover`), and a notice under the size says so: "Lower half needs Whole cover. Until then your car
  shows Mini graph." · *Use Whole cover*, which asks. The size stands above the looks, since it decides which have room.
- **Reused, never asked again:** which metrics and their order, ranges, unit, the arrow, *Time shown* (for *Graph*), the
  pump.
- **Not asked, on purpose:** the car or its screen (it can't be detected, and people don't know it), how dark the cover gets,
  day or night, when to redraw.
- **Preview:** `ExampleCard.cover(…)` on a drawn example cover, the same call as the car's. *Fits any car* is shown as the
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
| `car.ownCard` | bool | | false: after Sukrara's own alarm Android may send the headphones' play button to it instead of the music app |

`only`: "Android Auto is Android's; on a Mac there is no car". Not settings (state file `car`): that a car was connected
once, and the parked checks by car.

### States and exits

For docs/FEATURES.md, with the engine and the page:

| State | Where it is seen | How it changes or ends |
|---|---|---|
| Off | The page, its switch | The switch |
| On, no access | The switch's line and the access row, marked; nothing in the car | The row; the switch |
| On, blocked by Android (file install) | The same row says each step | The row, App info, the row |
| A look that waits for *Whole cover* | A notice under the size; the preview | *Use Whole cover*, which asks; another look |
| The question before *Whole cover* | A dialog | *Cancel*: *Fits any car* stays; *Use Whole cover*, and *Fits any car* again |
| On, no car | The page and its preview | Connect; the switch |
| On the music's cover | The car's card | Swipe to another card; the music app; the switch |
| *Sukrara's card* | The car, one swipe away | Its switch; music that starts |
| *Sukrara's card* on, and it waits: nobody knows whom the headphones' *play* would be taken from | Its row, in the place of the cost: "Waiting: it shows after music from an app that headphones can start" | Such music; its switch. An app without a media button receiver that others may name doesn't end it |
| Value late, old, gone; sensor warming up, ended | On the cover, with the time | A new reading; the phone |
| A music app that never shows the glucose (it casts, or has no title) | Its own card | None of ours; nothing is lost |
| The card swiped away | The car's other cards; ours waits behind them, "paused", with the current value | Swipe back; another music app that starts; the switch |
| Tip open, closed | Home | *Set up*, close, *Undo*, *Show closed tips* |
| Behind the wheel: not checked, on, a letter stayed, no cover there (second part) | Its row and page | Check again; its switch |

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
  the value. **Once the number may stand behind the wheel** the bitmap has the value, and then those apps and a car connected by Bluetooth get
  it too. The sentence for that day: "With *Behind the wheel* on, the cover with your glucose also reaches your car's own screens, also by
  Bluetooth, and every app that you gave access to your notifications." · "Con *Detrás del volante* activado, la portada con tu
  glucosa llega también a las pantallas propias del coche, también por Bluetooth, y a cualquier app a la que hayas dado acceso a tus
  notificaciones."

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
| `CarCard`, `PlayPosts`, `MusicChoice`, `CarFaces`, `PictureAge`, `HeldCover` | Every decision, pure |
| `CarController` | When: one coroutine on the car thread, from the first car to its end |
| `CarModule` : `CarPort` | Built by `AppGraph`, started once storage is ready; off means nothing runs but a receiver that hears a car connect |
| `AndroidCarLink` | `androidx.car.app.connection.action.CAR_CONNECTION_UPDATED`, then the query with an *unstable* client. The one follower of the connection: the widgets on the car's screen take it from `CarState.connected`. `:monitor`'s `AndroidRingPhone.inCar()` (#372) asks for itself as an alert rings: an alert depends on nothing here |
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
- **Two pictures:** the address gets `CoverShape.CROPPED` for *Fits any car* and `WHOLE` for *Whole cover*; the bitmap the
  song's cover, or `WHOLE` after a passed check. `TALL`, by address, replaces `CROPPED` once the bench has shown that the
  card takes it. One constant each (`PictureWay`, the shape), no setting.
- **Lighter colours in `CROPPED` and `TALL`:** under the veil the app's own very low has a contrast of 1.4 [E], so the reds, the
  orange and the magenta are lighter there, on black: every range has 2.1 to 2.3 (white 2.9), very low no less than in range. The play
  button keeps the app's colour (`accent`).
- **An address nobody opens** within 10 s is written to the log (never the song, never a value). The bitmap doesn't take the
  glucose instead: that could be the screen behind the wheel. If the car holds an older glucose, the card is replaced ([A card that was
  swiped away](#a-card-that-was-swiped-away)).
- **Battery:** only while a car is connected, when the phone draws the car's whole screen anyway; a picture per reading.
- **A tap on *Sukrara's card*** opens Sukrara on the phone with `byItself()`: opened that way it answers no alert. The intent
  is given to the module by `AppGraph`.
- **Before the first unlock** nothing runs: the settings are encrypted until then.

`GlucoseCover` (`:core:graph`, branch `car-graph`) says the reading's time at every age and gives the range's colour, as asked here.

### Tests

Pure first: the table above as cases of `CarCard.of` and `PlayPosts`; `MusicChoice` with a silent player, a mirror of us,
casting, two apps; `CarFaces`, all eight; `PictureAge`. Then with Robolectric: the session's posts in order for a script of
the music (start, pause, song, app change, crash of the music app); no command changes our state; *play* is never sent while
the key app is Sukrara; a refused caller of the provider; closing takes the glucose off first; **no title, artist, album or
description ever has a digit of the value**. `ManifestTest` (no car declaration, one listener), `SettingsSchemaTest`, the
search, the page's gallery in both languages, the surface `music-cover` in the layout tests and goldens.

## The build

| Who | Files | Not theirs |
|---|---|---|
| **Cover** (`car-graph`, running) | `:core:graph`, `CardSurface`, `surfaces.json`, `ExampleCard.cover` | |
| **Engine** | `apps/android/car/**`, `settings.gradle.kts`, `AppGraph.kt`, `CarMusicAccess.kt`, `ManifestTest`, `allow.json`, `in_minimed_listener`, debug commands in `src/debug`, docs/ARCHITECTURE.md | `:monitor`, `:integrations` but for that one string |
| **Page and words** | `settings.json` and the generated spec, `feature/settings/car/**`, start page, search, `SettingsDeps`, home's tip, FEATURES, README, website (Features tile, privacy policy; English and Spanish), QA, `changes/android-auto.md` | `AppGraph.kt`: the engine passes the `CarPort` in |
| **Behind the wheel**, after the bench | The check's page, `WheelCheck` by car; a card that waits behind another says the truth as the check begins | |

Order: engine and page side by side now; the page draws the preview once `car-graph` is merged into `car`; the last part only
after check 1 below. An agent that drew none of it goes through docs/SETTINGS.md §8 before the owner sees the page. `:car`
lands after `ring-slow`: the alerts must be heard in the car before the car invites people to look at glucose there.

### Before it ships

On the emulator, in this order. **1 decides the rest.**

1. First: does Android Auto load a cover from Sukrara at all? The lab served a file, Sukrara a pipe, which can't be read twice. Then two
   different pictures by address and bitmap: which one does the card take, and which one the head unit's own media data? *Apart* →
   `PictureWay.Apart`. *Together* or unclear → no release without the parked check. *(Passed twice on 24 December, 6:39 and 6:53 PM, by the size of
   what the head unit is sent: 30,726 and 33,142 bytes with the switch off and on, 35,557 and 36,777 with the glucose on both pictures.)*
2. The same song, five pictures a minute apart: does the card change each time, and does Android Auto send the car each one
   or only at a new title? Again with another app open over the dashboard: are the addresses still opened? *(24 December: yes.
   Not with another card in front: check 13.)*
3. The access given and the listener *unbound*: does `getActiveSessions` answer? *(24 December: yes.)*
4. The wheel's keys and the card's buttons, 20 each, with the mirror up: play, pause, twice quickly, next, during a new song,
   after an app change. The music must obey each. Then the switch off and on within 2 s, and *next* and *pause* on the card. *(24 December: all
   obeyed. After an app change only one press was tried, and off and on needs doing again: a new session answers now, check 13.)*
5. Kill Sukrara while music plays; take the access away; switch off; pull the cable. Is the music's card back, do its keys
   work, is there no glucose anywhere?
6. No music at connecting; *play* on *Sukrara's card*; Android Auto's *Start music automatically* when ours was the last
   card.
7. Readings stopped: 5 and 20 minutes later the card says so. *(24 December: only the picture at 1 minute.)*
8. `CROPPED`, `TALL` and `WHOLE` on small, wide and tall screens; look B in each, by day and at night, in a low's and a high's colour.
9. A very low rings while the music plays: next, pause, a tap on the card. It rings on, and the followers are told after 5
   minutes.
10. Two real music apps, a podcast app, and another glucose app's player beside them. *(24 December: a second test player that starts takes the
    card. As a glucose app it brings a second value, [Open points](#open-points).)*
11. *Play / pause* pressed once, right after Sukrara's own alarm sound: the music reacts, the alarm neither stops nor counts as
    answered. Android 16 may give the next media key to the app whose player was heard last, which is Sukrara then. Our card
    passes it to the music it remembers.
12. **The headphones' *play* after an alarm.** Music paused, an own alarm, the car disconnected, then *play* on a headset
    (`adb shell input keyevent KEYCODE_MEDIA_PLAY`): the music app starts. The same without music and with *Sukrara's card* on; then both after a
    restart of the phone. `adb shell settings get secure media_button_receiver` and `dumpsys media_session` ("Last MediaButtonReceiver") before
    and after each. What passes decides the default of *Sukrara's card*.
13. **Swiped away** ([the rule](#a-card-that-was-swiped-away)), with `CAR --es away stays`, then `waits`, and `gone` if `waits` fails:
    - **First, with ours in front and nobody swiping:** does anything else keep covers from being opened? One reading each with the car's own screen
      over Android Auto (`focus video off` in the head unit, then `focus video on`), the app list, the music app's own page, the assistant. The rule takes
      "not opened for 10 s" for "swiped away", and only Maps was measured. If one of them does it too, the driver would find the music's card in
      front after each such visit. **Then notice after 4 minutes instead of 10 s** (`HeldCover.AWAY_MS`): the held number is then at most some
      5½ minutes old, about where every surface strikes it through.
    - At the replacement, `adb logcat -s Gh.ComposeMediaSwitcher`: *Item removed after timeout* for our old card, then **`Added new items`** with
      `app.mauri.sukrara`, never `Replaced items`. The same line, and the first picture, after off and on within 2 s, where the new session comes at once.
    - Away over one reading and 20 s more, then back: what stands in the first pictures? Never the old number. The same after 10 minutes.
    - While away, at the replacement: does the driver's card stay in front? Is a cover of the new session opened before the swipe? Is ours
      one swipe away afterwards?
    - The wheel's *play / pause* and *next*, 5 each, while ours waits, and in the 6 s of the replacement. The music obeys each. *Play pressed on
      the waiting card* in the log without a touch on it: Android Auto sends the wheel's keys, or a *play* of its own, to ours.
    - Off, 0.4 / 1.0 / 1.7 s, on, then *next* and *pause* on the card, once more: a new session answers now, not the old one.
    - Back: how long until *pause* stands there? A swipe over ours to the next card: does that one stay?
    - Away, then a pause of 20 s and *play* on the music's card; an own alarm; a call: which card is in front afterwards?

**How to run them** (a debug build with synthetic glucose; `debug` = `adb shell am broadcast -n
app.mauri.sukrara/.debug.DebugReceiver -a app.mauri.sukrara.debug.`…): `SYNTHETIC --ez on true`, then
`adb shell cmd notification allow_listener app.mauri.sukrara/app.mauri.sukrara.integrations.minimed.MiniMedListener`, then
`CAR --ez on true --es way apart`. For 1, `apart` already sends two different pictures: the glucose by address, the song's cover as the
bitmap. `CAR --es letter A` (B, C, `off`) puts a letter on both. For 5, `adb shell am crash app.mauri.sukrara`, and `cmd notification
disallow_listener`. For 7, `SYNTHETIC --ez frozen true`. For 8, `CAR --es shape cropped|tall|whole|any`. For 9 and 11, `SYNTHETIC --ez on true
--ei cycle 135` (its lowest point). What Sukrara says: `adb shell dumpsys media_session` (session `SukraraCar`) and `adb logcat -s
SukraraDebug Sukrara.car`: `CAR` alone logs what counts and what the car shows; `Sukrara.car` follows every cover by the end of its random
name: *posted* (with the reading's age), *opened after … s*, *not opened after 10 s* (*replaced* when a newer one is up), *after 30 s*, and every
other app that asked for one. For 13 it also says *card away with an old cover*, *card new, paused, waiting*, *play pressed on the waiting card* and *card back in front*.
`CAR --es away stays|gone|waits` compares what happens to such a card: nothing, none until the music starts, or the new one (what a release
does); the two that lose go from the code once this is decided.

**In a real car, parked, before the number may stand behind the wheel by default** (until then it is each person's choice
after the check):

1. Does the screen by the speed show the song's cover with Android Auto at all? Which of the two pictures?
2. Does each new picture of the same song replace the one before? (A, B, C)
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
| The row *Behind the wheel* | The page had it greyed, "not ready yet": a promise, not a setting. It comes with the parked check |
| A row for car widgets | Google hasn't released them; Sukrara's widgets are made ready on their own |

**Discarded after the bench:** the app icon as the value (it stays at the value it had when the car connected, and a tap on
an old one made Android Auto crash [B]); the weather category (it draws well beside the map [B], but Google Play allows it
only for weather); glucose as a message (chimes at each reading, and the card kept an old value for minutes after it was
taken back [B]).

## Open points

- **[U] The new card behind the driver's** (check 13): that it stays behind and theirs in front, that its cover isn't loaded before the
  swipe, what stands there until then, and who gets the wheel's keys as the old one ends.
- **[U] The car's own screen in front of Android Auto** (its radio, the camera for reversing), the app list, the music app's page: if no cover is
  opened there, the music's card is in front afterwards and the glucose one swipe away, although nobody swiped. Check 13 says what to do then.
- **Two values on one card** [B]: if the app that plays is another glucose app with a silent player, ours stands on the cover and theirs is the
  title ("88 → · 1.2 U" under Sukrara's 173). To decide: whether such an app counts as music.
- [U] Everything about real cars, first of all which of the two pictures their own screens take.
- [U] The older card's veil by night and with other covers: measured with one cover, by day.
- [U] Whether the redesign takes the address or the bitmap.
- [U] Whether *play* reaches a music app that isn't running through `dispatchMediaKeyEvent`.
- [E] The car's screen keeps the phone awake enough for a timer to be on time.
- The music apps' own buttons by their real pictures (media3 has a key for an icon's address): after the first version.
