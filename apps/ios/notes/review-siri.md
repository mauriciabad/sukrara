**Verdict: the switch (e466144aa) may go on after cures 1 to 4. Not today as it is.** 5 to 8 can follow; none of them gives a wrong number.

Review of Siri's answers, ios-next c604d5d47 and the switch e466144aa (2026-12-26). Read only, by somebody who wrote none of it: nothing built, run or heard. Lines are those of e466144aa. "Sure" = seen in the code; what a voice makes of a text I could not hear.

## Before the switch

**1. Following a Sukrara: the list and its total can lack the newest doses, and say nothing of it.** `apps/ios/App/Live/AskedGlucose.swift:115` (`.sukrara: .arrives()`), `:98` (`hasReadTheLog` = always true), `Sources/SourceDesk.swift:309-320`.
- The author names *none* too early. It is wider: with older doses there, Siri reads them as the whole list, *"In total: rapid insulin 7.5 units"*, without a caveat.
- When: any wake with a dead connection, not only a fresh start. The wait ends at the first new **reading**, plus 1 s. Treatments are the last thing asked of the relays (`resubscribe` goes by name: chunks, inbox, live, roster, settings, treatments; 30 days of them).
- Hears and decides: a parent hears a list without the 6 units of 20 minutes ago, and gives them again.
- Sure of the way; how often is not known (slow network, somebody who logs a lot).
- Smallest cure: `FollowerRuntime.swift:780` notes when a relay's `.endOfStored` for `treatments` came on this connection (nearby: once its backlog is in, which sends treatments before the glucose). Without it the log is known only up to the last time it was, and `gap` says so. `freshen(log:)` waits for it within its 4 s.
- Test: a new reading, and a treatment that the relay gives 3 s later: no answer without *may be missing*, both with an empty log and with an older dose in it.

**2. Following a Sukrara with this iPhone's clock behind: an old value is told as new.** `Sources/Heard.swift:219` (`FollowerSnapshot.why`) never says the clock, so `clockBehind` (`AskedGlucose.swift:90`) stays false.
- The author's own condition, confirmed: `clock-behind` is **not** on ios-next (checked now). `git cherry-pick e466144aa` alone would bring back one of the three faults it was switched off for.
- Hears and decides: *"112, steady, just now"* for a value of half an hour ago, in a low.
- Sure. Cure: join `clock-behind` first; in that join keep `named:` in `SpokenGlucose.swift` (both branches change that line).
- Test: `withThisClockBehindNothingIsTold` with `.sukrara`, through a real follower snapshot. Today's test tells `.why(.clockBehind)` by hand and only for Nightscout, so it is green with the fault there.

**3. This iPhone's own sensor: *none* is said where something is missing.** `AskedGlucose.swift:106` (`.own`), `AssistantAnswer.swift:260` (`case .own: break`: no caveat, whatever happened). Two ways:
- **a. Changed source.** Each source has a log of its own (`LiveLogic.read(id)`, `LiveFiles.open` with `new: KeptLog()`), and nothing takes the old one along. LibreLinkUp until noon, 6 units logged in Sukrara at 11:30, own sensor scanned at noon: *"Treatments logged, last 24 hours: none, or they weren't logged."* They were, in this same app. The same for one's own other phone (`.sukrara`, `.yours`) and one's own CareLink. Sure.
- **b. A follower who may add treatments.** The iPhone lets followers add (`Sharing/FollowerView.swift:55`: *"… they add appear in your log"*), over relays. Offline, or before they arrive, a child's iPhone says *none*, or a list without the dose a parent logged from work. `hasReadTheLog` is true for `.sensor`, so nothing is asked either. Sure that there is no caveat; how often is not known.
- Decides: the dose is given twice.
- Smallest cure: a. keep when the source was chosen beside the choice (`SourceDesk`'s `Read`; `readsSince` is no use, it begins anew at each start), and with `.yours` start there: *"What was logged before 26 Dec 12:00 may be missing."* The words exist (`before`, `from`). b. with any follower who `canAdd`, treat it as 1: known up to when the relays last gave everything.
- Tests: log under LibreLinkUp, choose the sensor, ask for 24 h → *may be missing*, not a bare *none*; 24 h later → *none* again. A follower who can add and no network → not a bare *none*. The contract's case *one's own log … is all there is* needs the same two conditions, and FEATURES.md's sentence on *None* too.

**4. English with a region that writes a comma: *"4,5 units"*, *"7,8 millimoles"* for an English voice.** `AskedGlucose.swift:18` (`CardWords.current`) → `SukraraCore/AppLanguage.swift:16`: the number takes the iPhone's region when its language is the app's. English with Spain's formats is that file's own example.
- Hears and decides: *"four, five units"*, or worse. With a MiniMed's steps of 0.025 a row can be *"1,125 units"*, which in English is one thousand one hundred and twenty-five. The other way round, Spanish with a region that writes a point: *"1.125 unidades"*. Spanish in Spain is right (*4,5*), and so is English in the US and UK.
- Sure of the text; the voice was not heard.
- Smallest cure: what is spoken takes the language's own separator: `words.locale = Locale(identifier: words.language)` for `AskedGlucose` (answers and *Read Glucose Aloud*). Screens stay as they are.
- Test: `en_ES` and `es_US`: 4.5 and 1.125 units, 7.8 mmol/L. Today's tests use `.en` and `.es`, which never have a region.

## After it

**5. What came in the last minutes isn't here, and no answer says up to when it is known.** `AssistantAnswer.swift:264-275`: while the value isn't old, the log counts as known until *now*. For MiniMed that is up to 7.5 min, Nightscout 8, a followed Sukrara 5 (`staleAfter`).
- *"Did he bolus?"* is asked right after the meal: the bolus of 4 min ago isn't in CareLink's last answer, and the total comes without a word. (*Or they weren't logged* is only said with an empty list; *what the pump hasn't confirmed* helps a little.)
- Sure. Cure: for every log but `.own`, the time in the head: *"last 24 hours, as of 14:29"*, *"hasta las 14:29"* (last reading, or the site's last read). Test: contract cases with a reading of 4 min.

**6. Another person's glucose isn't always said to be another's.**
- *Read Glucose Aloud*, `Live/SpokenGlucose.swift:20`: with no name (Nightscout and Dexcom Share never have one) it returns the bare value, not even *Nightscout*. That is in every build today, switch or not. Nor does it look for an address in the name. Cure: the `whose(named:)` that the answers use. Test: `aloud` for every `.theirs` source, without a name and with an email as one.
- Locked with a widget, following a Sukrara: *"Glucose from Sukrara: 62"*, *"Glucosa de Sukrara: 62"*. Everything Sukrara says is from Sukrara, so nobody hears that it is the child's. Cure: *"Glucose of the person you follow"*, *"Glucosa de la persona a la que sigues"* for every nameless one.
- Sure of both. The danger is small: one iPhone reads one person.

**7. A surname is said.** LibreLinkUp and CareLink names are first **and** last name (`LibreLinkUp.swift:238`, `CareLink.swift:516`), and `AskedGlucose.swift:126` says them whole: *"Ana García López's glucose: 62, low"*, aloud in a shop, and as the text a shortcut passes on. Only unlocked, or where the Live Activity shows the same name. Sure. Cure: for these two only the first name (kept apart where it is read, for *María José*). Test: *Ana García* → no *García* in any answer.

**8. CareLink's upper end is thrown away.** `AskedGlucose.swift:109` passes only `treatmentsRead.lowerBound`. An answer with new glucose that speaks for no pump rows (`covers` nil: a doubtful pump clock, or no rows at all) counts as known until now. Seldom, and with a doubtful clock the rows are still listed. Fairly sure. Cure: end at `upperBound` when it is older than a reading may be, as for a site. Test: `treatmentsRead` up to two hours ago with a reading of 2 min → not a bare *none*. Today's test gives both the same end.

## The author's four questions
1. *None* wrong: yes, 1 and 3 (and 8, seldom). Right for LibreLinkUp, Dexcom Share, Juggluco, Nightscout (both ways or not, after a start, hours old), and a pump beside the sensor, Medtrum's too.
2. `QuickDoor.sees`: right. The Live Activity has the name whenever there is one, the widgets never. Not certain without an iPhone: a widget on a Lock Screen that isn't the one in use, or widgets switched off for a locked iPhone, may count as *shown*. Then the value is said, never a name.
3. `CareLinkLive` → `Account`: the line is right; what is made of it is 8.
4. `gap` and `silence`: right for `arrives`, `site` and `here`. With a gap in the middle of a period only its coverage says it; that is honest enough.

## Looked at, and right
- **Age:** every value has its age and its time; 5 to 20 min says *old reading* first and has no trend; after that there is no number. Warm-up and an ended sensor: why, no value, nothing to do. Nothing for days: since when, never *none*.
- **Before the first unlock:** the app ends itself, so nothing is said. Just woken: not ready is told as not ready.
- **Locked:** a period and the treatments ask for the unlock; the glucose is said only with a Live Activity or a Lock Screen widget.
- **Addresses and codes:** none left in the answers. The only reason the iPhone passes is *no sensor*, the card's sentence has none, and a name that looks like an address becomes its source.
- **English and Spanish:** the same in meaning, all 48 cases and the phrases. Units are said in words for the value and the doses, and mmol/L is rounded as on the card. *mg/dL* and *70–179* in a period are left to the voice: listen to them once.
- **Asking changes nothing:** it looks for news as any wake does. It logs nothing, mutes nothing and answers no alert, for the followers neither.
