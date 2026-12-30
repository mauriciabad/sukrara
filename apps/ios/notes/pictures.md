# PAGES: pictures of every page on this Mac (hand-over, 26 Dec)
**State:** the Spanish light look is taken of `c1a46b6d1` and read once by me; dark, largest text and English are **not taken**. Review: `ios-app/REVIEW-WAVE-PAGES.md`; each package's own in `packages/<P>-review.txt` (last part, *PAGES*).

**Pictures** `pictures/c1a46b6d1/es/`: one PNG a page (`<P>-<page>.png`), sheets `SHEET-es-001.webp` … `-211.webp` (ten a sheet, the last fifteen). The app they are of: `pictures/c1a46b6d1/app/Sukrara.app` (own copy, not silent: only through quiet-app.sh). Pages without *Datos de ejemplo* on top were not there yet when taken; which ones hang is in the review.
Sheets 191 and 201: everything of P11 with `-live` after `importingSettings-live-used` was taken with the settings that page had brought in (mmol/L, *Alta* off): an effect of my order, not of the app. The script clears it now; those pictures were taken again only in part.

**How to take them** (tools in `packages/PAGES-tools/`; start from any folder but ios-foundation, where our `wave.py` hides Python's `wave`):
1. `here.sh ios-wave`, then `python3 PAGES-tools/take-app.py`: copies the desk's app under the desk's lock, only if the desk's last build was ios-wave's, passed, and it stands clean at that commit. Says the commit.
2. `ios-app/quiet-app.sh pictures/<commit>/app/Sukrara.app 30A74534-B9FE-4FBB-87C7-B94BBAB37916`: must end with *OK, installed silent*.
3. `quick/venv/bin/python -u PAGES-tools/shoot.py <commit> <es|dark|ax|light> [missing | part of a name]`: every page, then sheets of ten, `said.txt`. It stops if iOS would let the app notify. 7.2 s a page with this Mac busy: 27 minutes a look. `missing` = only pages without a picture or with a white one.
4. `sheet.py <commit> <look> <from> [wide] [per row] [rows]`: a sheet while it still runs. 390 wide is legible; `ax` too with 300.

**The 17e is PUT BACK (HANG, 9:27 AM, asked by the coordinator): switched off, and Sukrara MAY NOTIFY there again. Before anybody starts it: while it is off copy `PAGES-tools/refused/VersionedSectionInfo.plist` over iOS's own file (path below), then `allowed.py` must say 1;** `shoot.py` and `rest.py` stop if it isn't so, `quiet-app.sh` doesn't look. Afterwards back again. The app of cecbddd11 (not silent) is in `pictures/cecbddd11/app`.

**As it was before (for the way back):** it was switched off when I came (not booted); I started it. An older session had given Sukrara leave to notify, so I refused it in iOS's own file (switched off at the time). To put back: `xcrun simctl shutdown 30A74534-…`, then copy `PAGES-tools/before/VersionedSectionInfo.plist` over `~/Library/Developer/CoreSimulator/Devices/30A74534-…/data/Library/BulletinBoard/VersionedSectionInfo.plist`. `PAGES-tools/allowed.py` says how it is (1 = refused, 2 = allowed). **While anybody still takes pictures it stays refused.** Before that also: `simctl status_bar … clear`, `simctl ui … appearance light`, `content_size large`. The app in it is a newer, silent one than before. Three made-up *Sensor ends* notices of an older session wait there for 1 and 3 January: with leave to notify they would sound then if it is running.

**GitHub's pictures** wait as long as `quick/PICTURES-STOP` exists (new in quick.py); delete it and GitHub takes them again.

**Condition 11, as I would run it** (the app of the very commit, five minutes, silent; green on cecbddd11, HANG, 26 Dec 9:14 AM):
1. Steps 1 and 2 above for that commit; note the newest file in `~/Library/Logs/DiagnosticReports/Sukrara-*`.
2. `-page everyPage` the same way (HANG, 26 Dec; 3 s a page): opens every page, prints *every page: <name> HANGS* and ends the app there (`-after <name>` goes on behind it) or *HAS NO REST*; must end with *0 without rest*. `shoot.py` says it too, for the pages with arguments.
   And `-page everyPlace` in a terminal (`simctl launch --console-pty`): must say *all asked* (39 scenes; again with `-penQuestion 1 -pump medtrum -sharing followers`).
3. and 4. in one: `quick/venv/bin/python -u PAGES-tools/rest.py <commit> <folder for its pictures>` (HANG; 17 minutes). By hand: home (`-scene ordinary`, `low`, `pumpLate`, `following`), Settings, **Source**, first start (`-scene firstStart`), the + form (`-page add`): each 12 s, *Example data* on top, and **under 20 % of a processor after 10 s**: a page that hangs lives on and makes no crash report, only this shows it.
4. A reading's arrival: `-example live -every 30`, two minutes; to the background (open another app with `simctl launch … com.apple.Preferences`) and back.
5. No new crash report. Never `-rings`, `-outside` or `-notifies`: those reach iOS.
The start without `-scene` is the real hub (no made-up data, no source): that one start was never tried by me; with notifications refused it can't sound.

**Left by me:** worktree `.claude/worktrees/PAGES-wave` with the local branch `ios-wave-pages` (all of it is on ios-wave as c1a46b6d1; cleanup.sh takes it), and S1, S3 of the review, P12's, not begun. The simulator is switched off again (`xcrun simctl boot` before step 2); its notifications stay refused until the last pictures are taken.
