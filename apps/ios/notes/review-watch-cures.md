**VERDICT: YES, AFTER ONE CURE (1), on a revision that has *Alerts 3* in it (d4eba0c9a has, dd1762cd8 hasn't).** All that was asked for doses is cured. The one cure that brought a new fault is the automatic taking back of a mute.

Read at dd1762cd8, only the cures, 26 December. By reading only: nothing built, run or seen. "Sure" = follows from the code; "suspected" = also needs something only a watch shows. Paths under `apps/ios/`.

# The author's question: may the watch take a mute back by itself?
**No.** It unmutes what the person meant to be muted, mostly with nobody looking, and also when the iPhone's *yes* is already on its way. Least surprising: **the watch never unmutes unasked. It asks the iPhone what became of the press, and says that**: *Lows muted until 12:10 AM*, with *Unmute* under it, or *Not muted*. The iPhone can already answer this. It is also the rule doses have now: what the iPhone shows as done is done.

# Before it goes onto a wrist

## 1. A mute that worked is ended by the watch, unasked
- **Where**: `WatchShared/WatchOutbox.swift:112-120` (`expire`), run by every `WatchPost.send`; done on the iPhone by `App/WatchLink/WatchDesk.swift:260-271`. **Sure.**
- **Nobody has to look.** `Watch/SukraraWatchApp.swift:31-33`: watchOS wakes the app about every 15 min, `look()` → `send()` → `expire` → the undo goes out, by iOS's queue too.
- **It doesn't need a lost answer, only one not read yet.** *Mute* 2 h with the iPhone in the next room: the page says "It goes when your iPhone is near within 10 min". It does, the iPhone mutes, and its *yes* lies in iOS's queue for the watch. 40 min later the app starts: `expire` runs in the first turn, before the session is active and the *yes* can be read. The mute is ended. (Suspected: how often watchOS hands over the *yes* earlier by itself.)
- **To the person**: in a meeting or asleep, lows ring again long before the time they chose. If a low is up it rings **at once** (`unmutedAtALowItRings`), like an alarm if it is set so. *Unmute* also lifts the quiet after carbs (`AlertEngine`, `liftedAt`), so it rings at somebody who has just eaten. The iPhone's bell said *Lows muted* all along, and its history then says that they unmuted.
- ***Try Again* on that page** sends *undo* and the new *Mute* in one parcel, in this order: at a low the iPhone may ring in between, because somebody pressed *Mute*.
- **After they muted anew on the iPhone**: a mute with an end stays, for its end is another one (right). **Not so** *Repeat Less* and *Mute Alerts › Until you turn it off*: `WristAnswer.holds` (`WristAnswers.swift:57-65`) compares only "is it so", so the one chosen anew on the iPhone goes too. And where the new mute stays, the watch then says *Not muted* (`AnswerPage.swift:33-36`), which is wrong again.
- It also goes against the owner's rule: what makes Sukrara ring more is never on by itself.
- **Smallest cure**: in `expire`, an answer that was **tried** gets no trouble and no undo: it stays and is sent again. `WatchDesk.outcome` looks into `done` before it looks at the age, so it answers either *done*, with the bell of now, or *too late*, and then it never happens. Both are true, and nothing changes on the iPhone. Lines 111 and 115-120 go. The page after 10 min: *No answer from your iPhone* · *It may have done it. It says so once it is near* · **Cancel** (that is the undo, asked for). *Unmute* and *Repeat as Usual* gain too: today they say *Not unmuted* though it may be done. `docs/FEATURES.md` (*Late*) changes with it.
- **Test**: `doneButNeverHeardOfItIsTakenBack` turned round: `losesAnswer`, *Mute* 120, away for 11 min, near again, `send` → still muted with the same end, `said` = `.alerts`, outbox empty, nothing rang. The same with the *yes* delivered only after the first `send`. Never arrived → *too late*, not muted (`tooLateItMutesNothing` stays green but for its `trouble` before the iPhone is near).

# Soon after, not a reason to wait

2. **Cancel can end what was chosen anew on the iPhone.** The same `holds`, for *Repeat Less* and *Until you turn it off*, when the person presses *Cancel* late. Sure, rare. Cure: `WatchDesk.undo(_:_:_:)` leaves it when `app.answered(side)` is later than `old.at`, as `answer` does. Test: *Repeat Less* on the watch, answer lost; *Repeat as Usual*, then *Repeat Less* on the iPhone; *Cancel* → still less.
3. **The new note on the iPhone can lead to two doses.** `WatchDesk.swift:423-430`: *Not saved: 4u* after 10 min. Whoever reads it with the iPhone in their hand types it there. Then the watch's comes and is saved too: `log` (170-189) asks only about pens. Two entries of 4u: more insulin seems active than is. This is *Doses 8*, likelier now. Sure in the code; only where the log is kept elsewhere (Nightscout, another phone) and that is away. **Take this next, and before a wrist whose log is not on its own iPhone.** Cure and test as in *Doses 8*.
4. **That note can come for a dose just saved.** `remind()` goes over a copy of `late` and waits for iOS between two. A second dose saved meanwhile gets *Not saved* all the same, and nothing takes it away. Needs two that waited over 10 min and a slow iOS: very rare, but it says the wrong thing about insulin. Cure, one line: `guard late[id] != nil else { continue }` first in the loop. Test: two late doses, `note` held in the first, both saved → no note is left.
5. ***Log Anyway* or *Try Again* from the first page ends on "Nothing waits for an answer"** (`LogSheet.swift:58`, `AfterPage.swift:231-234`): not whether it was logged. Logging again does ask (*Already logged*). Sure. Cure: from there too go on to `AfterPage`. Test: a picture.
6. ***Repeat Less* under an alert is still one touch**, asleep too, and makes lows and very lows rare (30 min). The first reader left it to the owner; it is missing from *Later*. 15g / 20g log nothing any more, but such a touch, as any on the card, still ends the alarm that rings now; it comes again after 5 min.

# The questions
| | |
|---|---|
| Said to be gone though saved | No way found. The card's word beats *later*, *pens* and *refused*; an older answer can't undo that; *gone* is left only for what was taken back or deleted |
| Saved with another time | Cured, both halves: a late answer moves no clock, and the copy goes to iOS only after the straight try. What stays: iPhone away and a watch whose clock is wrong without knowing it; the queue's copy then has that time. Real clocks hardly differ. An answer over 5 s with a wrong clock saves nothing until the next try: right |
| *Log Anyway*, *Undo* by mistake | Guarded for 0.8 s, both ways, and the last page takes one press. *Don't Log* has no guard and needs none: it means what *Undo* means. Whether they lie on each other: not seen |
| Silent because the watch app is there | No way found. With it open every alert that rings gets banner and sound; the names of the wrist's buttons do nothing on the iPhone; without a watch nothing is carried. A mute for the wrong person: cured |
| The card dropped, never the alert | Right. `PhoneCenter.hand` gives once more, without the card, only what iOS refused; the seat is given back before that; one that rings now, a planned one and a missing one all go through it. No answer is no refusal: the next plan gives it again. The card isn't part of `look`, so nothing is given twice for it |

# The findings
- **Doses 1, 2, 3, 4, 5, 6, 7, 9: cured.** 4 and 5 by their words; no picture was seen.
- **Alerts 2** (15g, 20g), **5, 6, 7, 9** (from the future; the queues): **cured**. **3**: not at dd1762cd8; merged at d4eba0c9a, which I didn't read. **8**: the bell of now and *As of* are right; the first part is cure 1.
- Alerts 1: by its author's word 179 tests and 389 timelines are green. I ran none.

# The first evening
- After cure 1: a build of that revision and `WristAlertTests` green, then pictures of `sure`, `sure-long`, `following:form` and `low:answer?answer=late` on 42 mm. Nobody has seen these pages.
- WATCH-ALL.md still has the pushed graph page drawing for ever: not mine, but one tap on the first page's graph opens it. Correct it, or don't tap there that evening.
- The two readers' lists hold: doses with a test build and made-up entries; alerts, step 5 (wrist down, Sukrara in front) before any night.
- **One more step**: *Mute* 30 min with the iPhone in another room, wrist down. Go near it after 3 min without touching the watch. After 20 min look at the iPhone's bell: muted, with the end that was meant? Then open Sukrara on the watch: it must say so, and the iPhone must stay muted.

# Not looked at
The seats' and rework's part of `PhoneCenter` beyond `hand`, the look, the graph, Spanish, battery, d4eba0c9a.
