# WATCH-LOG: logging from the wrist (step 4) · for WATCH-JOIN, 26 December, 2:20 PM
Branch `ios-watch-log`, **235884572, pushed, worktree clean**; ios-watch-2 up to 0d7b3355c is in it. Not merged into ios-watch-2: nothing is green.
**The own end and every page are written. No commit after 811bc7559 has compiled, no test has run on them, no picture exists. No line OWN END was ever given.**

## Left, in this order 1 to 6: what is written
| | Written | Proof |
|---|---|---|
| 1 own end | all: `PhoneLine`, `WatchModel`, `FaceProvider` | none |
| 2 + form | all of sheet 4: `LogSheet.swift` (kinds, amount, When, same again), `AfterPage.swift` (after the press, trouble), `WatchForm.swift` (what they decide, pure), `WatchWords.swift` | none |
| 3 15g / 20g | all: `OverviewFoot.swift`, `WatchOneTap`, `WatchModel.oneTap` | none |
| 4 treatments | all: tap or swipe, edit, delete, *Undo* | none |
| 5 *Log* complication, docs | all: *Last Dose* is *Log* now and opens the form; FEATURES, features.json (`wrist.log`: "part: written, and seen on no watch yet"), formats.json, ARCHITECTURE, QA Q41, `changes/iphone-watch-log.md` | the repo's checks passed at the commits |
| 6 pictures | the debug pages and scenes | none |

## Compiled or not
- 459365be5 on GitHub's Mac: **red**, one error, `WatchMessage.shown` (overlapping access). Corrected in 235884572, which was never built (cancelled twice). The compiler stopped there: **the pages may have more errors**; they only passed `swiftc -parse`.
- Never compiled by anybody: everything in `Watch/` after dd32461bb, `WatchForm.swift`, the new tests, and still `WatchLink.swift` / `Live.swift` with the acts (`embedded` proves them).
- The iPhone's tests on GitHub never ran either: the Mac failed at `git fetch`.
- `.buttonRepeatBehavior` on watchOS is from memory.

## Joining: what will collide
- **WATCH-ALERT (87f38bf86)** took over 459365be5. Conflicts: Package.swift, RootView, WatchModel, WatchScene, Localizable.xcstrings, formats.json, FEATURES.md.
  - Two feet: keep its `Foot` (WATCH-B's page has a `Foot` too), delete my `OverviewFoot`, but keep my `WaitsHere` (*Not saved: 3.5u* over the foot). Its `openForm` = `{ model.sheet = .log($0) }`; its `logCarbs` / `QuickGrams` must go through `WatchModel.oneTap`: that has the question after other carbs and the 0.8 s in which a second tap doesn't undo. Its + is only there when `openForm` is; mine is grey and says why (`WatchLogging.no`): keep that.
  - Both have a `WatchSheet` and a `model.sheet`: one enum.
  - Its new acts need a case in my switches: `WatchOutbox.hear(log:whose:written:)` (settled: an answer to an alert must not stay there), `TroublePage.title`, `WaitsHere.words`. `box.waiting` / `troubles` may hold its acts too: *Not on your iPhone yet*, `WaitsHere` and `KindsPage` speak of the log only.
- **WATCH-B (0f63b0d14)**: Live.swift, WatchFeed, WatchLink, OverviewPage, PhoneLine, WatchModel, WatchScene, FaceView, FEATURES.md. My `PhoneLine` is written anew; its change has to go into that.
- `WatchPage.treatmentsLink` is gone (the *Log* face opens `SukraraIDs.Link.newTreatment`); both neighbours still name it.
- `WatchOutbox.shown(on:whose:)`, `hear(_ word:at:)`, `WatchPost.hear(_ message:atOnce:)` have new arguments.

## What I changed in the outbox and the desk
- A saved dose stays on the watch's card until the iPhone's next card has it (`settled`): before, it vanished between answer and card, as if it had to be logged again.
- What waits is only on the card of the log it was meant for (`whose`).
- `WatchDesk.outcome`: a dose that was saved and then deleted on the iPhone answers `gone`, not `saved`.
- A dose that is only on the watch is changed by `replace`, deleted by `undo`; `WatchPost.Back` says what *Undo* does then.

## Tests (`Tests/PhoneModelTests/WatchLogTests.swift`), none has run on 235884572
- `WatchLogTests`: the predecessor's (green on 811bc7559) + `aSavedDoseStaysOnTheWatchUntilTheIPhoneShowsIt`, `whatWaitsIsOnNobodyElsesCard`.
- `WatchFormTests`, new: `beginsAtTheLastOneOrAtNothing`, `theCrownStopsAtWhatCanBeLogged`, `theLastOneIsTheNewestThatIsStillThere`, `theSameKindWithinAQuarterOfAnHourIsAskedAbout`, `theTimeGoesBackAndNeverAhead`, `undoStandsWhereTheOneTapWasUntilItWorks`, `afterThePressItSaysOnlyWhatIsSure`, `aDoseThatWaitsIsChangedHere`, `undoOfACorrectionThatWentOutMeanwhile`, `undoneWhileItIsAnswered`. `WatchLinkTests`: the keys `acts`, `said`.
- Filter: `(WatchLogTests|WatchFormTests|WatchPaceTests|WatchFeedTests|WatchMessageTests)/`. `WatchPaceTests/theDayIsSpread...` was red before me (last digit, WATCH-1).
- No test: a full disk on the iPhone, `lasts`, `WCSession` itself, the 0.8 s.

## To be seen red
`python3 packages/WATCH-LOG-red.py <commit>` takes 23 rules out, prints a commit in no branch, and names the 23 tests that must be red on it. It fits 235884572 (tried: e7c42a1a0); nothing has been run on it. After the join its lines may need another look. The rule *an undo also takes the settled dose away* has no test of its own that turns red. *Seen red so far: nothing.*

## Pictures wanted (quick-watch.py, `WATCH_BRANCH=<branch>`), against sheets 4, 2 and 6
`log form carbs first:form first:log:en low:overview tapped:overview:en 'form:en?picking=1' sure entry fixed:en locked:log:en refused:trouble pens:trouble refused:overview:en kept:overview:en kept:treatments:en 'after?after=saved' 'after?after=kept' 'after:en?after=sending' 'after:en?after=sent' 'after:en?after=gone' small:en`
Look at: does the form fit without scrolling on 42 mm, and *Log 3.5u* in the largest text; does the card keep its room over the foot; has `AfterPage` its close button (it has no NavigationStack); Spanish *Registrar 3,5u*.

## Left, in this order
1. Join, compile (watch, then `embedded`), then write OWN END.
2. The tests green on the joined commit, then the reds.
3. The pictures, and correct what they show.
4. features.json by what was seen. The change file says the watch app is there: take it out of a release that is built without `SUKRARA_WATCH`.
5. Merge into ios-watch-2. Then the independent reader, below.
6. On a real watch only: what is a quick turn (`WatchForm.quick`, 0.09 s between two steps, guessed), double tap, haptics, `isReachable`, QA Q41.

## Decided
No last amount: 0, *Log* grey, *Turn the crown to set the amount*. The two round buttons: 0.5u and 5g. *Already logged: 3.5u, 6m ago* and not *You logged* (a pen or somebody else may have). *Logged* only when the iPhone has said so; *Saved on your watch* after 4 s. A kind's last dose that was deleted today isn't suggested again.

## The outbox and the iPhone's side (`apps/ios`), by the predecessor
| File | What |
|---|---|
| `WatchShared/WatchAct.swift` | the messages: `WatchAct` (what was pressed), `WatchParcel` (watch → iPhone), `WatchSaid` (answer), `WatchLogging` (what can be logged, in the iPhone's message as `log`) |
| `WatchShared/WatchOutbox.swift` | what waits; pure. `shown(on:)` puts it into the day's marks, `pending` = not on the iPhone yet. `WatchOutboxFile` = the disk (App Group) |
| `WatchShared/WatchPost.swift` | the watch's one door: `log`, `press`, `undo`, `replace`, `logAnyway`, `again`, `seen`, `send`, `hear`. `said[id]` = what the page shows after the press |
| `App/WatchLink/WatchDesk.swift` | the iPhone's side; writes down what it did in `watch-acts.json` |
| `App/WatchLink/WatchOffer.swift` | last and usual amounts, the kinds' order, why + is grey |
| `WatchLink.swift` | its `WCSession` line takes acts and queued acts, off the main actor; `Live.connect` ties them |
| `Tests/PhoneModelTests/WatchLogTests.swift` | the real hub, a watch and the air between them |

The three `WatchShared` files are links in `App/WatchLink`, and named in Package.swift.

## The messages
- One key each (`acts`, `said`), the version's byte (`WatchMessage.version`), then JSON. Another version: only its byte comes back, nothing is read, the watch keeps all (`WatchPost.other`).
- An act: `id` (made at the press; a dose's id in the log), `at`, `whose` (hashed; another log refuses it), `what`: `log`, `edit`, `delete`, `undo(id of an act)`.
- Sent on both ways at once: left with iOS (`transferUserInfo`) and asked straight (`sendMessage`). What was done is known by its id and gets the same answer. An act leaves the watch only with an answer, or taken back before it ever went out.
- *Undo* replaces a dose that waits. The iPhone hears of the undo only, remembers the id, and never saves that dose should its copy come later.
- `later` = kept and tried again. `pens` and `refused` = not saved, kept as a trouble until the person says what to do (*Log Anyway* `logAnyway`, *Try Again* `again`, *Don't Log* `undo`).
- Clock: a straight message over 90 s off does nothing, the answer has the iPhone's time and the watch sends again with it. A dose over 7 days old is refused.
- A dose pressed over a minute ago and not saved: one silent notification on the iPhone, *Not saved: 3.5u rapid insulin*.

## *Mute*, *Unmute*, *Repeat Less* (WATCH-ALERT)
1. A case each in `WatchAct.What` (side; minutes for mute).
2. `lasts` for it, for example 600 s: a mute that comes hours later answers `refused(.tooLate)`. Without it the switch doesn't compile.
3. A case in `WatchDesk.perform`. Add closures to `WatchDesk.App` for `AppModel.mute / unmute / muteAll / unmuteAll / repeatLess / repeatAsUsual`, and end with `over(act, .done)`. Never a rule of its own. A mute's end counts from `act.at`, not from when it came.
4. `WatchDesk.undo` only takes back entries: for a mute send the opposite act, as Garmin does. An `undo` of a mute that was done would answer `done` and change nothing.
5. On the watch `post.press(.mute(…), whose:)`; `WatchOutbox.shown` and `pending` get an empty case, `seen` clears a refused one.

## The independent reader must look at
1. `WatchDesk.log` and `undo`: can any order of copies, restarts and lost answers save twice, or save what was taken back? What if `watch-acts.json` can't be written?
2. `WatchDesk.edit` / `delete`: only an entry that is as the person saw it.
3. `WatchDesk.said(Problem)`: `notStored` and `offline` are tried again for ever; is every such failure really without an entry, or with the same id?
4. `WatchPost.send`: as tried on the disk before it leaves; an *Undo* pressed while an answer is on its way.
5. `WatchOutbox.hear(clock:)`: moves a dose's time with the clock.
6. `WatchLine.pressed`: acts that come before the hub is there wait in memory only (the watch still has them).
7. `WatchOutbox.settled`: can a dose stay on the card that is in no log? Until the iPhone's card has it, or one written over 60 s after the answer comes; with the iPhone away, longer.
8. `WatchPost.edit` / `delete` / `takeBack` for a dose that only waits, and when it goes out between the press and *Undo*.
9. `FormPage.press`: the amount and time on the button are what is saved; *Now* is the moment of the press.
10. `SurePage`, *Undo* and `undoOneTap`: a second tap within 0.8 s does nothing.
11. `WatchForm.near`: a dose that isn't saved (*Not saved*) doesn't count as logged; it stands on top of the kinds instead.
