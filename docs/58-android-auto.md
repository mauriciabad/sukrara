# 58 · Android Auto: the glucose on the music's cover

Issue #366. Written 2026-12-24, before the code. Android only. Marks: **[B]** seen on the bench (Android 16 emulator, Android
Auto 18.2.664664, Desktop Head Unit), **[P]** read in a primary source, **[R]** reported by others, **[U]** untested, **[E]** my own
estimate. **No car has been tried yet.**

## The design

### What our session says

Android Auto shows a card for any media session [B]. The card that *started* last is in front, and the wheel's keys go to the app that
started last [B]. So Sukrara's session has one law: **it says what the music says, after the music said it, and never more.**

| The music | Sukrara's session | In front | Wheel, headphones, the card's buttons |
|---|---|---|---|
| No music app has a session | *Sukrara's card*, always "paused" (or no session, if that is off) | One swipe away; stays once swiped to [B] | *Play* goes on to the app Android would wake (the last that made a sound) [U]. The rest does nothing |
| Paused | "paused", its position | As it was | Forwarded; ours changes only when the music does |
| Starts | "playing", a moment after it | **Ours** [B] | To ours, forwarded: next, pause and like reached the player [B] |
| Next song | The new song; still "playing" | Ours [B] | Forwarded |
| Another music app starts | "paused", then "playing" with the new app's song | Ours [U] | Forwarded to the new one |
| Call, navigation, assistant | Whatever the music says (it pauses, or goes on quieter) | The call's card, by Android Auto | The call has them |
| The music app ends | Three seconds later as without music | | |
| A message we can't pass on (search, browse, queue) | Not offered | | |

- **Never "playing" alone.** With ours "playing" while the music was paused, the second press went to us and the music didn't come
  back [B]. *Sukrara's card* is therefore never "playing", also not for an instant to get in front.
- **Never before the music.** A press changes nothing in ours; the music's own answer does. A press that the music ignores is ignored.
- **Every state, in order.** States go from the music's callback to our session on one thread of their own: no `StateFlow`, no wait for a
  picture, not the main thread.
- **Raw keys stay raw.** A key event is handed on as it came (`dispatchMediaButtonEvent`), so a double press means what the music app says.
- **Which app is the music:** the one Android gives the media keys to, which is the one that last *made a sound*
  (`getMediaKeyEventSession`, API 33 [P]). An app can say "playing" in silence (another glucose app's card; a lyrics app that mirrors us
  while we mirror it).
- **No loop.** Android 17's source leaves alarm and notification sounds out of that choice, behind a flag [P]; without it, Sukrara's own
  alarm could make Sukrara the app that gets the keys. So we forward to the music's session, and never send a key to Android while Android
  would give it back to us.
- **If Sukrara crashes**, Android ends its session with it [P: `MediaSessionRecord.binderDied`]; the music app's own session was never
  touched, so its card and its keys are back [U]. The monitoring service starts again by itself, and the card with it.
- **If the access is taken away**, ours closes at the next look (each reading, song and minute): the music's card is back.

### Two screens, two pictures

Android Auto draws the centre screen. **Other screens are drawn by the car itself**, as the one behind the wheel: Android Auto sends it the
title, artist, album and the picture's bytes ([notes](https://github.com/mrmees/open-android-auto/blob/main/docs/channels/media.md) [R]:
"when the track changes"). Nobody can take a picture back there, and a car may keep the old one while the title is the same: a cluster mod did
([its author's explanation](https://github.com/MacsInSpace/mib2-android-auto-vc/issues/1) [R]). **A glucose that stays there and looks
current is the worst thing this feature could do.** So:

1. **The glucose goes only where Sukrara can replace it.** A song's data has two picture fields. The *address* carries the cover with
   glucose, for Android Auto's card; the *bitmap* carries the song's own cover, untouched, for the car's own screens. Behind the wheel the
   driver sees the cover as without Sukrara. That the card takes the address and the car the bitmap is reported [R], not proven: **the first
   thing the bench must show.** Until then the code counts them as one picture (`PictureWay.Together`) and shows no number in a car that wasn't checked.
2. **The value is never in the title, artist or album.** It would perhaps make the car see a new song and take the new picture, but
   every few minutes a title would scroll or a car announce a song, Android Auto's suggestions keep the title they copied
   ([GlucoDataAuto #12](https://github.com/pachi81/GlucoDataAuto/issues/12) [R]), and a car that keeps the picture may keep the title too.
   An invisible change of the title has the first and last problem as well.
3. **Every cover says its reading's time, from the first second**, as the *Graph only* widget does for the same reason (a launcher that
   stops redrawing). An old picture then says 14:32 beside the car's clock. On a 23 mm cover the time can't be read (a text needs
   3.5 mm, 15 % of it [E]), so the time alone isn't enough there, and rule 1 stands.
4. **The number behind the wheel is the person's choice, after a check they do parked** (below). Off until then.

| When | The card (address) | The car's own screens (bitmap) |
|---|---|---|
| A reading, a song | A new cover at a new address | The song's cover; after a passed check, the new cover |
| The reading gets old | At each step of the freshness rules: struck and grey at 5 min, *no readings since* at 20 min | Same |
| A picture is due and doesn't come within 30 s | The session closes | Same |
| Off, access gone, monitoring stopped | The song's own cover first, the session ends 2 s later | Same |
| The phone leaves, Sukrara dies | Android Auto's screen goes, or the music's card is back | Nothing can be sent. Only the song's cover is there, or the car passed the check that it goes |

**The parked check** (*Behind the wheel*, second part of the build): the page asks to park, connect and play music. Sukrara puts **A**, then **B**,
then **C** on that cover, ten seconds each: letters, never a number that could be taken for glucose. *Did each letter replace the one before?* Then:
*Disconnect the phone. Did the C go away?* Two yes turn it on, for this car. Anything else leaves it off and says why. Which car it is comes from the
car's Bluetooth connection [U]; a car that can't be told apart is an unchecked one, so a rental never inherits the yes.

