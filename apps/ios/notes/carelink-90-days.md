# C90-2, 4:30 PM: done, on ios-next as b74376ec1
Last runs there: 15 of 15 with the engine; app compiles (0323a8d8e, the join before). **Seen red without:** one renewal (`refused && a.access == reported`) · the live read's (`saved().access == a.access`) · `source.reads` in `FillPlace.folder` · `leavePerson` for another account · `removed` · `off` in `stop` (only while it waits for its next try: a running import remembers a stop by itself).

**Green:** 14 of 14 (CareLinkDaysTests, ImportSourcesTests, with Android's engine) on 309817f4b · its neighbours 69 (Files, TextTables, PumpsDesk, HistoryStaysHere, SourceDesk) on 309817f4b · Kotlin `:jdk` 17 · Android's CareLink and Nightscout tests, Spotless (96c31b1b3; Android not touched since) · Mac's 45 CareLink tests on d80430444, GitHub (CareLinkSource not touched since).
**Pictures:** `pictures/c90-309817f4b` (light Spanish every state, dark, largest text). `-page careLinkFile -example live -kind careLink -import ready -days running|stopped|retrying|refused|signedOut|carePartner|fills`.
**Found by running it:** two ends of the app (Kotlin called closures of the main thread: at the engine's first word, and at *Delete Import*) · no room on the iPhone would have asked CareLink for a report every half hour and said nothing.
**Shared Swift changed:** `CareLinkSource`: `reportGate`, `report`, `reads`, `reportClocks` are new and only the iPhone calls them; `call` (the live read's) renews only if the token it asked with is still the saved one.
**Knowingly so:** a refused report has the token renewed once, as on Android and in the contract; if the sign-in server refuses *that*, CareLink has ended the session and the live read says *Sign In Again* then instead of at its own next renewal (at most 3 h later).

# C90: CareLink's last 90 days by themselves (data.fill), paused 26 Dec 2026 for the weekly usage
Branch **`c90`** on GitHub, one commit, fcf8b15c0, on 2b1e5715c. **Not on ios-next.** Worktree `.claude/worktrees/c90-next` (branch `c90-next`), clean, build output deleted: its session removes it.

## State: written, not proven
- Android's Kotlin for Apple (`:sharing:compileKotlinMacosArm64`) compiled once. After that `CareLinkFill.stop()` and two tests in `ImportJdkTest` changed: not compiled.
- **Swift: never compiled. No test has run, none was seen red. Android not built** (`NetworkState` moved out of NightscoutSource.kt, unchanged). No picture seen.
- features.json, FEATURES.md and docs/52 say so. The change file `iphone-carelink-90-days.md` reads as if it were done: true only once it lands.

## How it is built
- Kotlin: `CareLink`, `CareLinkAuth`, `CareLinkParse`, `CareLinkStamps`, `CareLinkReports`, `CareLinkOnline`, `NetworkState` are linked as they are. Stand-in: `core/…/CareLinkAccount.kt` (asks Swift for the session). Entry: `sharing/…/CareLinkFill.kt`.
- Session: `CareLinkSource.reportGate / report / reads / reportClocks` (shared with the Mac). The source puts its own token on each report and alone renews it; Kotlin never sees one. A 429 of the live read holds the reports too.
- Where it goes: `ImportShelf.fill`, one import that grows (`KeptImport.byItself` = the account's history id), so the shelf's rules hold (no alert, no follower, no upload). `FillPlace`, `CareLinkFillDesk` (Live/History/CareLinkDays.swift), `FileDesk.fill(from:)`, `SourceDesk.onCareLink`. Place kept in `carelink-days.json`.
- Page: `CareLinkDaysSection`, words `CareLinkDaysWords`, Spanish in History.xcstrings. Pictures: `careLinkFile` with `-days running|stopped|retrying|refused` (ExampleDays); `access` stays `.none` there, so the section doesn't show yet.

## Left, in order
1. Engine: `git checkout --detach origin/c90` in share-wave, `apps/ios/Tests/sharing.sh --build`; then `land/kotlin/run.sh c90 CareLinkDaysTests ImportSourcesTests`. Correct what the compiler says.
2. `:jdk:macosArm64Test`; Android `:integrations:testDebugUnitTest --tests '*CareLinkOnlineTest*'` and `spotlessCheck`; the Mac's CareLinkSourceTests; `land/run.sh` with Files, TextTables, PumpsDesk, HistoryStaysHere.
3. Red once without its rule: `refused && a.access == reported` (one renewal), `source.reads` in `FillPlace.folder`, `off` in `stop`, `leavePerson` for another account, `removed`.
4. Pictures (light, dark, es, largest text). Then the texts of features.json, FEATURES.md, docs/52 to: `part: tested against a made-up CareLink; no real account yet`. Then ios-next.

## Traps
- A care partner's account is never asked, as on Android (docs/52 H2: the reports are the patient's): the page points to the file. The brief said *or the chosen care partner's data*: that would be new.
- iOS stops the app in the middle: a run can last hours, so a token may end twice; `CareLinkOnline` renews once per run after a 401. Harmless as long as `report` asks for a fresh token before each question.
- *Delete Import* must go through `FileDesk.remove`, or the days come again. Android's corrections by a report are left out on purpose: an import only adds.
- `CareLinkFillDesk.hears` learns that it is no longer one's own glucose only with CareLink's next word; `FillPlace` checks again before it keeps anything.
