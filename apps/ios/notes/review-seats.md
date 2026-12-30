**Verdict: yes, after two small cures (1 and 2) and one silent run of Sukrara itself in a simulator. By day first, then a night.**

Review of `ios-next` 1f9f1e60f against 35f3b8924 (`git diff … -- apps/ios/App/Outside` and what calls it), 26 Dec 2026, by somebody who wrote none of it. Only read: nothing built, run or measured. "Sure" = followed through the code. Paths are under `apps/ios/App/Outside/`.

In ordinary use I found no ring that is lost, late or doubled compared with today. The alarms' half is really out. Both cures are about rare days, but each is a line or two.

## Findings

**1. High harm, very rare. Sure of the code. When `seats.json` is older than what iOS has, the plan can be emptied right after it was given.**
- **Where:** `Seats.swift:164` (`waiting()`): the ring iOS names gets its seat, but another ring that the file has in the same seat keeps it too. Then `:73`, `:81` and `:86`.
- **What happens:** the file says R1 sits in S; iOS has R2 there. Sukrara starts and plans by its files, which are as old: R1 is *missing*, R2 a *stray*. `check` (`PhoneCenter.swift:738-741`) gives R1 in place of R2. R1 already "has" S, so it sits there, and R2 stays in `left`. Once iOS has taken all, `left` is taken away: S is emptied, and R1 with it. This happens to every pair, so to the whole *No Readings* plan.
- **For the person:** if no reading comes after that start, nothing says so. The next reading or tick mends it. For a while after, S can be both free and taken, so a low's repeat and a *No Readings* can push each other out.
- **How often:** only if the file is behind: storage full; the iPhone lost power or was forced to restart just after a reading; the app killed in the milliseconds between `center.add` and `save()`. ios-wave has no such file, so this is new.
- **Suspected, same cause:** iOS answers what waits by a state older than an `add` it was handed before.
- **Smallest cure:** before `:164`, `for (id, its) in kept.taken where its == seat && id != ring { kept.taken[id] = nil }`. One seat, one ring, and iOS's word counts.
- **Test** (`SeatsTests`): give *a*, keep a copy of the file, move *a* to *b* (`inPlaceOf: ["a"]`), put the old file back, new `Seats`, `waiting()`, then `add([a], inPlaceOf: ["b"])`: iOS has *a*. Red now, by my reading.

**2. Medium harm, only when going back to 35f3b8924. Sure. Rings in seats are unknown to the old version, and it can't take them away.**
- **Where:** `Seats.swift:29`: seats are named `app.mauri.sukrara.seat.…`. The old `check` (its `PhoneCenter.swift:740`) only clears what starts with `app.mauri.sukrara.ahead`.
- **For the person:** the new version misbehaves, somebody installs the old one over it, and for up to 12 hours *No Readings* rings (some 12 times by default) although readings come, at night too, plus the repeats of a low that is over. Opening Sukrara doesn't help. Nothing is missing, for the old version gives its own again.
- **Smallest cure:** name them `app.mauri.sukrara.ahead.seat.…`. The old version then clears them at its first check; the new one compares by the ring's own id, so nothing changes there. Price: after going back, the sensor's and pump's reminders that sat in seats go too, and the old version believes it gave them. Or: never go back, only forward. Decide it before the install.
- **Test:** plan with `Seats`, then a `PhoneCenter` without it over the same iPhone: after its first check only its own plan waits. Red now.

**3. Low to medium harm, rare. Sure of the code, not of how late iOS is. A repeat that is due but hasn't rung can be taken silently, when Sukrara is started in that very moment.** See answer 1.
- **Where:** `PhoneCenter.swift:305` → `:362` → `:552`.
- **For the person:** one repeat makes no sound; the alert is on the Lock Screen, and the next repeat comes 5 minutes later (*Low*, *Very Low*). An AlarmKit alarm isn't touched.
- **Smallest cure:** in `show`, for a passive request, `until: now.addingTimeInterval(-2)`: it stays in the book and goes at the next show or end. Not needed before the phone.
- **Test:** the made-up iPhone rings 1 s late; low, `launch()` half a second after the repeat's time: the repeat sounds. Red now.

**4. Low harm, rare. Sure, given that iOS drops what it was given the longest ago (the author's reading). Empty seats can fill the 64 after a long gap with *No Readings* repeated every 5 to 15 minutes.** See answer 5.
- **Smallest cure:** in `post`, where the ring is still sounding (`PhoneCenter.swift:345-349`), take away the older rung ones of that place, so that only one stays. Not needed before the phone.

**5. Low, suspected. What is taken away is no longer certain to be with iOS when the app is put to sleep.** The old removal came back only once iOS had done it. Now the empty seat is handed over and nobody holds the app for it (`Seats.swift:183`; `settled()` doesn't know of it). It should be out in well under a millisecond. Seen if a low muted from the Lock Screen repeats all the same. Cure then: hold the background time until iOS has answered.

## The seven answers

1. **`takeAwayShown`: yes, it can.** Which: planned rings of the same place (level, fast change, *No Readings*, *Sensor ended*) whose time has come by Sukrara's clock and that iOS hasn't rung. For how long: as late as iOS is, normally under a second, in a hang for minutes.
   - *With a sound posted in its place* (nearly always): the person hears that one, and today's possible second ring is gone. Better than today.
   - *Without a sound*: the value's update waits 10 s after a ring (`afterRing`), so it doesn't meet one. What is left is a start, which shows what was up again silently: finding 3.
   - When an alert is over or muted, today's version takes the waiting ones too. No difference.
2. **Really out.** `ask`, `Louder`, `late`, `took` and an alarm's own new id are nowhere. `alarmID` is 35f3b8924's (from the ring's name). In `PhoneCenter` no line that sets, ends, plans, repeats or checks an alarm differs. The differences around it, all of them:
   - `takeBack`: all notifications go before the alarms are ended, not some before and some after. They no longer block, so an alarm's end comes sooner.
   - `takeAwayShown`: `takeAway` in place of `removeDelivered`, before the same question about alarms.
   - `IPhoneRings`: the calls are timed, and one over 0.5 s writes a line. Same calls, same order, same thread.
   - `ThisPhone`: the settings page asks AlarmKit's permission on another thread. No ring depends on it.
   - If AlarmKit hangs, the app stands still, as today.
3. **One door: yes** for all that is planned (alerts, sensor, pump, look, test, closed, unlock). `removeDelivered` alone is left only where the thing was posted at once, or stays wanted. A seat is used again while the old one waits; that is the design, and iOS replaces it in one step (seen in the probe).
   - *Before the first unlock:* right. The notice has its own id, a new seat a UUID, and the app ends.
   - *Storage full, or ended in the middle:* finding 1. Otherwise it mends itself: what a stale "free" seat loses isn't in the other files either, so it is given again.
4. **First start: right.** A ring still wanted isn't given again; it stays under its old id, which becomes its seat at the first `waiting()`. One that moves on or is over before that isn't found yet, stays, and goes as a stray in the same plan's check. One that the new version gives anew has two entries until then, and the old one is emptied. Seconds, not longer; a ring due in just those can come once too many. Only sensor or pump reminders dropped in those same seconds (the sensor changed during the update) would ring once wrongly. Alarms: untouched.
5. **They count, but fit.** Each seat stays for good, so what counts is the most that were ever taken at once.
   - *Default settings:* some 12 *No Readings*, 3 or 4 repeats, a few reminders: about 25.
   - *At the plan's limit of 48:* about 52 for the plan and up to 12 others: just 64.
   - *What the author's test doesn't have:* rings that have rung keep their seat until a reading comes, and then each becomes an empty one, newer than everything. With *No Readings* every 5 minutes and over an hour without readings that passes 64. iOS drops the oldest: first the sensor's and pump's reminders, then the soonest *No Readings* until the next reading. Today's version loses the reminders at every reading with such settings, so it is still better than today.
6. **Both cures are right, and neither rings anything:** they only take away or give an empty one. The closed notice is known by its own id, also without the file. The late removal (`:200`) runs only if nobody was given the seat since. What is left: if a newer ring took the seat during the hang, the old one stays on the Lock Screen until that ring comes or goes. Only a wrong text.
7. **Ordinary use: the same.**
   - *A low that comes, repeats and goes:* first ring at once, repeats at the same times; once over, they are emptied in the same turn.
   - *No Readings:* each new one takes an old one's place; never fewer than before, none twice. Within 10 s of ringing the old one goes first, as today.
   - *Mute and unmute:* as today, but for finding 5.
   - *Somebody followed:* the same way, nothing of its own.
   - *Less:* finding 3. *Twice:* less often than today.

## Before the phone

1. Cures 1 and 2, with their tests, and `PhoneCenterTests` once more with `SUKRARA_SEATS=1`.
2. **Sukrara itself has never run with this**, only `Seats.swift` in a probe. Once in a simulator, without a sound: install 35f3b8924, a low with repeats, update over it, list what waits (each ring once); level back, list (only *No Readings*); end the app, start it, list again.

## On the iPhone, by day

- *High* set just under the glucose: it rings, repeats once on time and once only. Threshold back: nothing for 20 minutes.
- The same, muted from the Lock Screen with Sukrara asleep: no repeat.
- Out of the sensor's reach: *No Readings* after 20 minutes, once. Back: it goes from the Lock Screen, and an hour later none comes.
- Swipe Sukrara away and open it at once: *Sukrara is closed* doesn't stay.
- In the log: *AlarmKit's … took*, *notification not taken*, *no answer from iOS*. Any of them: tell before the night.

## Not looked at

The rest of ios-next (Siri, the pump on the graph, the treatments on their way, pages, texts); the Live Activity and widgets beyond whether an alert waits for them (none does); the tests one by one; iOS's frameworks (the order of its queue and which of the 64 go are the author's and the earlier review's reading).
