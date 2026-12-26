**Final shared code for *none*: `mac-assistants` 17db79223 (26 Dec evening; replaces 02e13ead1; three more ways closed: another version's dose stays "may be missing" until the same author sends it readable, an unreadable list of kept histories, a corrected dose; `isKnown` and `isOfAnotherVersion` take the author). Comes to us through next with the next round.**

**BEFORE SIRI'S SWITCH (26 Dec, 4:46 PM, from the assistants session; tried, not only read):** TreatmentsRead.swift:40: a dose logged by a carer's app of another treatment format (Mac before 0.23.0, Android before 0.26.0) is "may be missing" over the relays, but *none* once the wearer's phone is near over Bluetooth. The cure is 02e13ead1 on `mac-assistants` (red with the old rule, green with the new; TreatmentsRead and FollowerRuntime): it reaches next with the Mac's join, take it from there, don't write it again. Also look at T2 in ~/sukrara-backups/assistants-round/reviews/mac-assistants.md (MiniMed: does the iPhone's model say *two in a row* the same way?). Reaches home's and *Log*'s empty lists in 712c9cec9 too, asking is off there.

# SAY: what Siri says (findings 3 to 8 of ios-app/REVIEW-ANSWERS.md), 26 Dec, SAY-2
**4:45 PM. On ios-next, inside the version 712c9cec9 (this part's last commit there: ec64d4a19). Asking is still OFF (`SUKRARA_ASKS = NO`).**
**Left before the switch:** 1. `clock-behind` onto ios-next · 2. the runs named under *Not proven* · 3. an independent reader (next part) · 4. the switch.

## What ran
- **Green:** iPhone ec64d4a19, on GitHub, 296 tests in three runs (Siri*, GivenAway, TextTables, SourceDesk, PumpsDesk, Sharing …; `quick/say-2-phone`). Mac ec64d4a19, on GitHub,
  119 tests (AssistantAnswer, AssistantReason, TreatmentsRead, FollowerRuntime, CareLink-/LibreLinkUpSource, AppLanguage …; its log is gone, a later question took its folder). With Android's engine
  2aa062368: 19 tests, WholeWayTests among them. Android's `:share` (owner, transport) 139, and Kotlin's own for Apple. Each of the four commits compiles.
- **Seen red without its cure:** 3a, 3b, 5, 6, 7, 8 on the iPhone (8cf72e661, `land/out`), 3a, 3b, 4, 5, 7, 8 and the two relays' table on the Mac, 3b's
  four rules in Kotlin (two relays, another version, a log that didn't take it, a log that failed).
- **Not seen red:** `theFollowerSaysWhenTheyAreAllHere` with two relays (its test was wrong then, with one relay; the table `everyCase` was red for the rule) · the
  numbers in the doses Siri repeats (QuickWords: only the locale's own test) · `WholeWayTests`' two lines · CareLink's and LibreLinkUp's `firstName` through a stored log.
- **Not proven:** these tests on the version itself. After ec64d4a19 came CareLink's 90 days, which change CareLinkSource, SourceDesk, LiveLogic and LiveFiles as
  this part does. They joined without a conflict, but my runs on 308aa7b70 (the same join) were stopped. Run on ios-next: iPhone
  `SiriAsked|SiriTexts|SiriQuickLog|SourceDesk|GivenAway|TextTables`, Mac `mac:AssistantAnswer|CareLinkSource|TreatmentsRead`, engine `WholeWayTests`.
  Never: an iPhone, a simulator, Siri's voice.
- **With the switch on** (unpushed copy 187f6c685): 210 iPhone tests green, before the three later joins.

## An independent reader looks at (NONE's and this part together)
Whether an answer can leave out a dose without a word. An answer may say too little certainty, never too much.
1. **What still can: a dose that two relays lost and only a third keeps.** Two of four default relays (the only one, where there is one) have to
   give all they keep. Before, for somebody followed, one with older doses was enough (NONE's limit): cured, `TreatmentsRead.isWhole`. Asking all
   of them isn't small: one that is down or refuses would make every answer uncertain, for ever. Is two right?
2. **Two relays that end with nothing because they never kept anything of the follower's** (one's own log, `OwnerEngine.untilAdded`): counts as *all
   is here*. On the followed side a relay without the wearer's hours doesn't count; here nothing shows whether a relay keeps what followers send.
   Smallest cure if you want one: a relay counts once it answered `OK` to something of ours.
3. `OwnerEngine.onInbound` / `withMissing`: an entry that can't be read (another version), or that the log couldn't keep, makes its relay not count, for
   3 days back. Handled before the end is, one after another (`locked`), and `SwiftLog.upsertIfNewer` comes back only when the hub has it.
   `SyncTreatments.Verdict.NotKept` is new: is anything else *not in the log* left (`Invalid`, `NotCreator` count as here, on purpose)?
4. A dose the follower's phone hasn't sent yet (no internet there): nobody can know it. *As of 14:32* is all that hints at it, and only for what comes
   from elsewhere; one's own log with a follower who may add has no *as of*.
5. `AssistantAnswer.gap`: `isOnItsWay`, `began`, `asOf` together. `isOnItsWay` → never *none*, never *In total*.
6. 3a, `SourceChoice.changed(from:)`: a new date at every change, back to an old source and from a sensor never scanned too, so *may be missing* is said
   once too often for as far back as the question goes, never too seldom.
7. *As of* beside a dose logged on this iPhone after that time: *as of 14:30 … today 14:33*. Honest, but does it sound right?
8. A followed Sukrara's name is said whole (it is what they call themselves), so a surname typed there is spoken.
9. NONE's own: a treatment that can't be read counts for 72 hours (`TreatmentsRead.reach`); over Bluetooth the order of the backlog is the proof.

## What is written
| Finding | Cure | Where | Its test |
|---|---|---|---|
| 3a changed source | `SourceFacts.since` → `AssistantFacts.began`: *What was logged before … may be missing* | SourceDesk, Facts, AssistantAnswer.gap | afterAChangeOfSource…, theOneInUseGoesOn… |
| 3b followers who may add | asked at each question, 4 s at most; else *may not all have arrived yet*. Who follows not known yet = not known | OwnerEngine.untilAdded, WearerSharing.added, LiveShare.added, AskedGlucose.answer | WritersLogTest (6), whatAFollowerLogged…, withoutTheFollowers…, WholeWayTests |
| NONE's limit | two relays | TreatmentsRead.isWhole, answers.json `stored` | TreatmentsReadTests |
| 4 numbers | `AppLanguage.spoken`, `CardWords.spoken`; the doses Siri repeats too | AppLanguage, A11y, QuickWords | AppLanguageTests |
| 5 last minutes | *as of 14:32* for a followed Sukrara, MiniMed, Nightscout | AssistantAnswer | theLastMinutes… |
| 6 no name | *the person you follow* (`Whose.unnamed`), for an address too | SpokenGlucose, AssistantAnswer | aloudAnothers…, aLockedIPhone… |
| 7 surnames | the first name kept apart | LibreLinkUp*, CareLink*, Heard, LiveFiles, SpokenGlucose.spokenName | noSurnameIsSaid, CareLink-/LibreLinkUpSourceTests |
| 8 CareLink's end | `.arrives(from:upTo:read:)` | AskedGlucose, AssistantAnswer | thePumpsTreatmentsEnd… |

**es_US keeps its point, on purpose.** Files made by this Mac's voices, compared byte by byte (nothing played): Paulina (es_MX) says "1,125 unidades" as
"1125 unidades"; Mónica (es_ES) says "1.125" as "mil ciento veinticinco"; Samantha and Daniel say "1,125 units" as "1125 units". English: always a
point. Spanish: its country's own where Spanish is spoken, else a comma. Assumed, not heard: that Siri's es-US voice reads like Mexico's.

## The switch, e466144aa
`git cherry-pick e466144aa` applies without a conflict. When it goes on, FEATURES.md's paragraph from that commit needs two words: *(or where it comes
from)* is *the person you follow* now, and *its own sensor's log* has the exceptions of the paragraph *What an answer about treatments doesn't know*.
Joining `clock-behind`: tried with `git merge-tree`, small conflicts in two files. SpokenGlucose.swift: this part's `words: words` with its comment and
its `said += …`. FEATURES.md, *Read Glucose Aloud*: its *it says the value, and then that*, then this part's *For somebody you follow …*. Then run
SiriAsked and TreatmentsRead (it changes that test file too) on the joined commit.

## Tools
`packages/siri/say-tests/mutate.py <tree>` takes all cures out at once.
