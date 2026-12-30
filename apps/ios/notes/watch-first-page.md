# WATCH-B: the watch opens on the overview or the number (branch `ios-watch-b`, 554a7f657), 26 Dec

**State: written and pushed, ios-watch-2 up to 2cb86868c merged in. NEVER COMPILED, no test has run, no picture exists.** GitHub's Macs never got to it (one run cancelled after 49 min). Only `swiftc -parse` of two files, `swift format` and the repo's own checks passed. Not merged into ios-watch-2. features.json says `part` for the iPhone's `send.watch`, ahead of any picture.

## Written, and where
- **Page B**: `apps/ios/WatchShared/FirstCard.swift`: `FirstCard` (either page), `WholeCard` (A, moved here from OverviewPage), `NumberCard` (B), `FirstGround` (black; under B the range's colour, none when old, dimmed or hidden). Linked into `App/WatchLink` with `FacePicture.swift` for the iPhone's page. `Watch/OverviewPage.swift` is the frame of both: hidden, the iPhone's note, the foot.
- **The foot**: `Watch/Foot.swift`, empty, takes no room. WATCH-ALERT's bell and WATCH-LOG-2's + go in there, once, for both pages and while hidden.
- **Renderer**: `CardSurface.watchNumber` (3 h, no labels, treatments, metric or pump), `GlucoseCard.rangeAndTrend` ("High, rising", in VoiceOver's own words, en / es), `ExampleCard.snapshot`. `surfaces.json` has `watch-number`, and both names in its `api`.
- **The message**: one more field, `WatchMessage.opensOn` (optional). The watch's question carries `opensOn` too. `WatchBox.opensOn` keeps the choice in a file beside the message.
- **iPhone**: `LookFacts.watchOpensOn` (+ `takingOver`, `after`), `OwnLook`, `LiveLogic.hear(watchOpensOn:)`, `WatchFeed.Stand.opensOn`, `WatchLink` / `WatchLine` (`tellState`, `got`), `WatchPaired` (now holds a `WatchState`: paired, has Sukrara, last got), page `App/Watch/AppleWatchView.swift`, row `App/Places/Places+Watch.swift`.
- **Settings**: `watch.opensOn` (iPhone only). gen.py writes no row that only an iPhone has, so SettingsSpec doesn't change. Settings file: store `iphone`, key `watchOpensOn`, only once chosen; Android counts it as one it has no place for.
- FEATURES.md (*Apple Watch (iPhone)*, with States and exits), features.json, GLOSSARY (*Number*), QA Q41, `changes/iphone-watch-opens-on.md`.

## Why the choice lives on the iPhone alone
It is chosen once, by looking at both pages, and only the iPhone has room to show them side by side. With one place to choose, the two can't disagree, and the watch needs no settings page.
How: with the next message, at once; a watch that is away gets it when it is back (only the newest message waits, each has it). nil = nobody has chosen on this iPhone: the watch keeps its own and tells the iPhone when it asks, which takes it over. Reset and *Undo* send `overview`, else the watch would keep the last.
Behind B the pages are A's, in the same order: who wants more for once turns the crown, or taps the graph for the whole one with their own *Time Shown*.

## Guesses only a build or a picture can answer
- `.containerBackground(for: .tabView)` stands INSIDE the TimelineView, so that the colour goes when the value turns old: does it reach the page?
- `asks` (`nonisolated(unsafe)`) in `PhoneLine.ask`; `Ears.got` / `didFinish`; `WatchLink.shared.watchOpensOn` called from the actor.
- `FirstCard`'s words *Go Back in Time* aren't in the iPhone's texts (never said there; `TextTablesTests` may object).
- Heights: value 48 % (at most 92), graph at most 72. The foot takes about 44: look again with it.
- `LayoutTests` may want the range on the card: `watchNumber` says it beside the card (`rangeSaid`), the first Mac surface that does.
- *Last Update* counts only what surely arrived: answers, and `didFinish` of what waited. Messages to the open app don't count.

## Tests (none has run), each to be seen red once without its rule
| Test | Take away |
|---|---|
| WatchCardTests `theNumberPageHasTheNumberAndThreeHours` | `st.rangeSaid = true`; then `g.treatments = false` |
| WatchCardTests `theRangeAndTheTrendInWords` | the `valueColor(…) != nil` guard in `rangeAndTrend` |
| WatchFeedTests `theFirstPageGoesAtOnce` | `opensOn` out of `Stand`'s comparison |
| WatchMessageTests `theFirstPageStaysAsChosen` | write `choice` also when `chosen` is nil; write it before `isOlder` |
| WatchMessageTests `anIPhoneWhereNobodyChoseTakesTheWatchsOver` | the guards in `takingOver` and `after`; the field in `OwnLook` |
| WatchMessageTests `theFirstPageIsInTheSettingsFile` | `take(watch)` in `SettingsFile.read` |

Changed or touched, to run too: SettingsSchemaTests (`look`: 52 rows), FilesTests, SettingsFileTests, HistoryFiledSettingsTests, TextTablesTests, LookTests, LayoutTests, PumpFloorFixtureTests.
**Without a test:** that `LiveLogic.set(OwnSettings)` and `FileDesk.openStandard` call `after` (reset, *Undo*), and `LiveLogic.hear`.

## Pictures wanted
Watch (49 and 42 mm; en, es, ax when none is named), arguments of `quick-watch.py`:
`overview 'overview?opensOn=number' 'low:overview?opensOn=number' 'high:overview?opensOn=number' 'old:overview?opensOn=number' 'none:overview?opensOn=number' 'muted:overview?opensOn=number' 'following:overview?opensOn=number' 'waiting:overview:en,es?opensOn=number' 'away:overview?opensOn=number' 'newer:overview:en,es?opensOn=number' 'overview?opensOn=number&hidden=1' 'overview?opensOn=number&unit=mmol' 'overview?opensOn=number&dim=1' 'low:overview:en?opensOn=number&dim=1' graph alone`
iPhone (light, dark, es, ax), pages of quick.sh: `'appleWatch?watch=paired' 'appleWatch?watch=none' 'appleWatch:light,es?watch=without' 'appleWatch:light,es?watch=new' settings` (the row is greyed under *Not in This Version Yet* without SUKRARA_WATCH).
**The owner's two sheets don't exist yet:** 1. A and B side by side in every state; 2. the choice (the iPhone's page).

## Left, in order
1. Join. Conflicts are likely in OverviewPage (keep the frame here; bell and + into `Foot`), WatchMessage, WatchFeed, WatchLink, WatchModel, PhoneLine, surfaces.json, FEATURES.md.
2. Compile the watch, the iPhone with and without SUKRARA_WATCH, the tests; each rule red once.
3. Pictures, against sheets 2 and 9 and the checklist; correct; make the two sheets.
4. A real watch: change it with the app open, with the watch off, after a restart of both.
5. The iPhone's little watch pictures have no bell and + (those are in the watch's frame): once the foot exists, decide whether they should.

Worktree `.claude/worktrees/ios-watch-b` stays for WATCH-JOIN.
