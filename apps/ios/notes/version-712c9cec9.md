# VERSION: the iPhone's next version out of ios-next (newest state on top)
**26 Dec, 4:40 PM. FROZEN: 712c9cec9** (`ios-version`; joined into ios-next). = next ca1d4347f + ios-next 65d630749 + unmute-rings 4e4fcc618 + say-2 ec64d4a19 + c90 0323a8d8e + the seats' cures + the reader's findings 1 and 2. clock-behind, the watch and the G7 are not in it; Siri's asking is off.
- **More than af6b705ac (which the reader read):** 271b3081f only makes my own test compile. 712c9cec9: finding 1 (`endRung` takes what rang out of `byAlarm`), finding 2 (`forgotten` no longer waited for in the line of the readings), their tests, and a test of mine put right (its readings all had one moment).
- **Green here on 712c9cec9** (this Mac, its own build log): 451 in 35 suites, all timelines, without `timelineWithARestartAfterEveryMoment`.
- **Seen red without the cure:** the seats' 1 and 2 (50f47af9e). The reader's two seen red on 40add6b09 (open and treatment at 12 minutes, answered later; the low during a deletion). NOT seen red: the two cures in 343885b27 ( for the seats' two the runs ios-version-sixty / -sixty-red).
- **READY TO INSTALL, 4:52 PM:** `ios-app/install-iphone.sh 712c9cec9 35f3b8924 "<words>"` (12261631). ios-next = cc086fc89, the same files.
- Restarts green (ten parts). Rest of the suite green but `silenceEnds` (15.3 s for 15) and `aNewTokenHasItsOwnTime` at load 84; both green alone at load 25, neither changed since 35f3b8924. release-run PASS over 35f3b8924's data, no debug code in the Release and the signed build; the signed one differs from 35f3b8924's only in its number.
- **What the silent run showed and what not:** the Release app starts, stays, goes to the background and back, reads all of 35f3b8924's data, and stays idle while iOS refuses every notification (4 times *not authorized* in its log). Nothing of the seats: iOS took no notification, so none waited, and no seats.json was written. That each ring waits once is proven by the tests and SEATS' probe only; Sukrara itself shows it first on the iPhone, by day.
- Installed on the test iPhone 5:10 PM (coordinator). **Every page once: 163 opened, 0 without rest; everyPlace *all asked*.** rest.py: readings arriving, background and back are right, no crash report; 17 pages marked bad at load 130 to 250, repeated on a quieter Mac now (version/pages2.txt).
- **The 17 pages again at load 25: 17 of 17 right.**
- **The hanging low sixty times** (`aLowThatIsBackStays`, seats on, by notification and by alarm = 120 rounds): with the Seats of 1f9f1e60f 22 of 120 red (8067497db), with 343885b27 0 of 120 (d2e8ba27c). The tests of its two cures are red without them too. So every cure of this version was seen red once.
- **GitHub's full check 51968500050 on 712c9cec9: RED in three places, none of them the installed app's alerts.** iPhone: 906 green with all timelines; one red with Android's engine, `LibreViewWholeWayTests.besideTheLibreApp` ("the dose is there", 300 s; LibreView is off in the build), repeated ten times in 51980922413; restarts and Release step skipped there, green here. Windows' logic lacked NetworkState.kt (moved by c90). Android's SettingsFileContractTest: Android's file has the pump modes' own names as an object, the iPhone read only a text.
- **ios-next = 3053b9ba7** cures the last two (not in the installed version, needs no install): 108 iPhone tests green here, Android and Windows' logic green on GitHub (51977898432).
- **The ten rounds (51980922413, the 47 tests with Android's engine, on 712c9cec9): NOT all right, and not cured.** `besideTheLibreApp` red in rounds 1, 2, 4 and 5 (each waits 300 s in vain; else it takes under a second): a real race of the LibreView upload or of its test, for whoever has SENDING. Round 3: `the90DaysComeOnceByThemselves` and `anExpiredTokenIsRenewedOnceByTheSource` (both forms), 9 issues: for C90-2; the 90 days ARE in the installed version, for one's own CareLink account. Rounds 1 and 2: `anIntervalSendsReadingsTogether`. Rounds 6 to 10 green. The next full check can be red by these.
- A green of follow.sh says nothing by itself on a throwaway branch: 51977998906 was green because its iphone job was skipped. Look at the job.

## What the version changes for the person (against 35f3b8924)
1. *Unmute* and *Repeat as Usual* on a notification ring again: they used to end the very alarm they had just started.
2. When you open or answer an alert, every alarm that rang for it is silent, not only the newest.
3. Should iOS stop answering about its waiting notifications, the next alert still gets out. If its alarms hang, Sukrara stands still, as before.
4. The sensor's and pump's reminders are no longer pushed out by *No Readings* moving on, except with *No Readings* repeated very often.
5. With the Libre 3 that the iPhone reads itself, no pump silences a low. Your answer to *Where Alerts Ring* is kept meanwhile.
6. *Pump on the Graph*: what of the pump shows, the shape of active insulin, its colours, and the time left of set, reservoir and battery.
7. With your own CareLink account the last 90 days come by themselves. Never tried with a real account.
8. Following another Sukrara, an empty log says that more may still come, never *Nothing logged* too early.
9. *Read Glucose Aloud* says whose glucose it is when it isn't yours, never a surname from LibreLinkUp or CareLink.
10. History and import: the graph goes back to your oldest day; the pages were looked at once more, also with the largest text.

## Before that
**26 Dec, 4:20 PM. JOINED: `ios-version` = 271b3081f** = the seats' cures + next ca1d4347f + ios-next 65d630749 + unmute-rings 4e4fcc618 + say-2 ec64d4a19 + c90 0323a8d8e. **clock-behind stays out** (two conflicts with say-2 in what is said and in FEATURES.md, its own last runs and its second reader still open): the version after.
- Asked once, near tests and all timelines: GitHub (KOTLIN=1, with the 90 days, and the app built) and this Mac's line, whichever is first; the other is withdrawn. Green = frozen, then the FINALLY list without waiting.

## Before that
**26 Dec, 4:05 PM.** Worktree `.claude/worktrees/ios-version`, branch `ios-version` = 645b44c97: ios-next 65d630749 + next ca1d4347f + the cures. Not on ios-next yet: waits for its tests.
- First answers (bfd3619b6): cures 1 and 2 seen red without them (six issues in three tests). With them two reds: my own test (cured), and `HangingIOSTests.aLowThatIsBackStays` red in one of two runs of the same code: two *Very low* on the Lock Screen after a hang of iOS.
- So two more small cures in Seats (343885b27): an answer of iOS from before a seat's last change changes nothing (the review's "suspected" in finding 1); what rang before iOS took it away goes also when its seat is the next one's by now (its answer 6). Going now on GitHub's Mac: that test sixty times with and without them (ios-version-sixty, -sixty-red), then ios-version's near tests.
- The Release build for the simulator of 645b44c97 is in this Mac's Swift line, then release-run.sh over 35f3b8924's data = the silent run.
- Throwaway branches to delete on origin: ios-version-red, -seated, -sixty, -sixty-red.
- Left out on purpose: keeping the sensor's and pump's reminders when somebody goes back to 35f3b8924. It would want a second kind of seat with its own free ones (more in iOS's 64), and the old version couldn't take those reminders away any more: a wrong one would ring.
