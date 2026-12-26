**Verdict: yes, it may go onto that iPhone, once af6b705ac's own tests are green and the silent Release run has been done. No cure has to come first. Findings 1 and 2 are small and belong in the next build (finding 1 is one line: take it along if this one is built again anyway).**

Review of `ios-version` af6b705ac, 26 Dec 2026, by somebody who wrote none of it. Only read: nothing built, run or measured. "Sure" = followed through the code. What came before 1f9f1e60f in `App/Outside` is in REVIEW-SEATS.md. When I read it, VERSION.md had no test result for af6b705ac itself yet.

I found no way in which this version loses, delays or doubles an alarm that 35f3b8924 rings.

## Findings

**1. Low to medium harm, uncommon. Sure of the code; how often is suspected. *Open* and *Treatment* can still leave an older alarm of the plan ringing.** Not worse than today: 35f3b8924 does the same. The cure is only not whole, and its tests can't see it.
- **Where:** `AlertAnswers.swift:37` and `:38`, `PhoneCenter.swift` `endRung` and `takeBack` (`where !wanted.contains(id)`).
- **Why:** `takeBack` spares every alarm that is in `byAlarm`, and only a new plan (`handOver`) takes one that has rung out of it. *Mute*, *Repeat Less*, *Unmute*, *Repeat as Usual*, a typed amount, *Stop* and *Forget This Sensor* all make a new plan first. *Open* on an alert's own notification (`rules.dismissed`) and *Treatment* (`.treatment`) only catch up, without one. *Sensor ended* opened is built the same way, but there the newest ring normally is the alarm.
- **What happens:** very low, its first alarm is stopped, Sukrara sleeps. At 5 minutes iOS rings an alarm, at 10 a notification. The person opens the one of 10 minutes. The newest ring was no alarm, so `book.alarm` is empty and `alarmAnswered` does nothing. `endRung` names the alarm of 5 minutes, `takeBack` spares it, and it rings on while Sukrara is open, until *Stop*, the level is back or another answer. Nothing is silenced that should ring.
- **When not:** if Sukrara's own timer or its coming to the front ticks before the answer arrives, the plan is new and the alarm ends. Which comes first on an iPhone I can't tell by reading.
- **Why the tests are green:** `whatIOSRangEndsWithTheAnswer(open, (12, false))` is exactly this case, but the made-up iPhone answers in the same turn, so `takeAwayShown` cleans `byAlarm` before `takeBack` runs. The real one answers later. `AlertAnswersTests` never sets `answersLater`.
- **Smallest cure:** in `endRung`, before `goes`: `for id in rung.keys { byAlarm.remove(id) }`. They have rung: no plan wants them.
- **Test:** `whatIOSRangEndsWithTheAnswer` and `allThatIOSRangEndWithTheAnswer` also with `p.ios.answersLater = true`. By my reading the first is red now for open and treatment at 12 minutes without a restart.

**2. High harm, very rare, only with two CareLink accounts. Sure of the code. Deleting what is kept of an old CareLink account can stop the reading of glucose until Sukrara is started again.**
- **Where:** `LiveLogic.swift:340`: `await fileDesk?.forgotten(id)` inside the line in which every reading waits.
- **Why:** it waits for `CareLinkFill.removed`, which waits for the fill's `turn`. If the account in use has just answered, that turn is held by `heard`: 2 seconds of pause, then it asks what is here (`FillPlace.own` → `ownHistory` → `settled`), and that waits for the line. Each waits for the other, without a limit.
- **For the person:** no reading is judged any more: a low doesn't ring. *No Readings* does, by the plan iOS has. Starting Sukrara again mends it.
- **How often:** one's own second CareLink account must be in use, the old one must have had its 90 days, and *Delete* must fall in the 2 to 3 seconds after an answer (about 1 in 100 of such deletions). Nobody without CareLink can meet it.
- **Also there, sure, harmless:** the same deletion stops the 90 days of the account *in use*: `removed` doesn't know which account was meant.
- **Smallest cure:** not in the line: `Task { [fileDesk] in await fileDesk?.forgotten(id) }`; and `removed` only when the fill speaks for that account.
- **Test:** a `HistoryEngine` whose `removed` only comes back after `own()` was answered: tell `.forgotten`, then a low; the low must ring. Red now.

**3. Low, suspected. The reports use the same time in the background as the live reading.**
- `AwakeCareLinkHTTP` holds Sukrara awake for every report, and a new token is only asked for with 10 seconds left. In a wake in which reports go on, a live renewal can be put off to the next look. The first question after a wake has its full time, so it takes bad luck.
- **Cure, if a log ever shows it:** no report while Sukrara isn't on the screen and less than about 15 seconds are left.

## The five questions

**1. Alerts: right, but for finding 1.**
- *Ends one that should ring:* no. An alarm still to sound (`at > now`) ends only by an answer on its own notification (`isItsOwn`) or by *Mute*, which is meant. An answer to the old low leaves the very low's alarm. A low and a high are told apart by their side.
- *Unmute, Repeat as Usual:* what was heard ends before the rules act, so the new alarm (always a new id) stays. One the tick itself starts hasn't sounded and stays too.
- *Twice:* no. What iOS rang by the plan is taken as rung before `unmute`, which then has nothing to ring.
- *In the 2 s before:* *Repeat as Usual* and a typed amount let their own alarm sound once although somebody is there. Too much rather than too little, and hardly possible by hand.
- *After a restart:* `byAlarm` is empty and the plan isn't made anew, so all that rang ends.
- *Swipe:* as before. The two known things in next.md stand, and are the owner's.

**Seats: the four cures hold together.**
- One seat has one ring, iOS's; the ring that is pushed out is missing for `check`, which gives it again in the same turn.
- `unheard` only makes `waiting()` more careful: a seat iOS never answers for keeps what the file says. It is empty after a start.
- The late `removeDelivered` can't take the new ring: it runs only before that one's time, and iOS counts from later than `given`.
- The new name changes nothing for this version: `check` compares by the rings' own ids, and empty seats aren't told.
- I found no planned ring that is lost, and no old one that stays longer than one check.

**2. CareLink's 90 days: the live reading is not worse, but for findings 2 and 3.**
- *One owner:* only `CareLinkSource` has and writes tokens; Kotlin never sees one. One renewal at a time (`refreshing`), and the live question renews only if the token it asked with is still the saved one.
- *A refusal:* ends the reports for this version of the app, never signs out. It costs one early renewal. If the sign-in server refuses that one, *Sign In Again* comes some hours sooner (known, and the same on Android).
- *429:* one to a report doesn't hold the live reading; one to the live reading holds the reports. A limit that CareLink counts over both can't be seen in the code.
- *A hang:* one report at a time, each with a limit, outside the actor's turn. The live loop has its own task.
- *Alerts:* the rules read only the source's readings and log. An imported pump is history only, with another id (`carelink`, live is `minimed`), so taking it out doesn't touch the live pump. Nothing goes to followers or uploads.
- *A deleted dose:* deleted entries are handed over too and block their copy. Those CareLink itself no longer lists may come back by its report, which is right. Deleted days don't come again until asked for.

**3. Number settings: right.** `about` and `saysWhy` change only the footer. What is offered, stepped, typed, rounded and saved is untouched, in both units, and the alert levels don't use either. New for them: nothing.

**4. Siri: asking can't be reached.** `ASKS_YES` is defined nowhere outside the Swift files that ask for it; the actions, phrases, page and door are all behind it. There are only *Log a treatment*, *Undo* and *Read Glucose Aloud*. *What was logged may not all have arrived yet* shows only while a Sukrara is followed, only on an empty list, and is false after every start and lost connection until the log was read to its end. With one relay of several reachable it stays: honest. Another person is never spoken as if it were you, and no surname is said. A followed person's name counts for no decision: whose log it is goes by the account.

**5. The first start after 35f3b8924: right.** Nothing is migrated or emptied. The new fields (`since`, `firstName`, `byItself`, `spokenFor`) are optional, so all files read as before. The alert rules, their kept state and the book of planned rings are the same code. The old planned rings: REVIEW-SEATS, answer 4. Two things are read differently:
- The answer to *Where Alerts Ring* is kept beside one's own Libre 3 and doesn't count there: lows ring here.
- Whoever has CareLink as their own source sees 90 days come by themselves at the first look.

## If one part is the trouble

Without `c90` findings 2 and 3 are gone and the rest is fine without it. For this iPhone it needn't go: without a CareLink sign-in none of it runs.

## On the iPhone, beside what REVIEW-SEATS asks

- By day, *Very Low* set just under the glucose: stop the first alarm, leave Sukrara closed, let the next alarm (5 min) ring and the notification after it (10 min) come, then open that notification: does the alarm end? That is finding 1.

## Not reached

- The words and pictures, *Active Insulin Shape*, the settings file's new entries beyond that they take nothing of the alerts.
- `FollowerRuntime` and `RelayPool` since 35f3b8924 (the order of the questions, the treatments asked for under a new name each time): read once, nothing found, not followed case by case. Somebody followed over relays should be looked at for an hour.
- Android's importer beyond the paths above; how CareLink really answers; the tests one by one.
