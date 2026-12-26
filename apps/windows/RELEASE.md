<!-- Sukrara — https://github.com/mauriciabad/sukrara -->
<!-- Copyright (C) 2026 Maurici Abad -->
<!-- SPDX-License-Identifier: GPL-3.0-or-later -->

# When Sukrara for Windows is released

The owner, 2026-12-25: the loop goes on "until the windows app is released and working and all release related such as web", "the full app with
same functionality as mac". This page says what that means. A point is ticked only with its proof written beside it, and nobody but the owner
takes one away or makes it easier.

**Released** = anyone can download it from [sukrara.mauri.app/windows](https://sukrara.mauri.app/windows/), install it, read their glucose from
every source the Mac reads, and be woken by it.

*Who*: **W** the Windows session · **L** the logic's (iOS session, Kotlin) · **R** the release session · **Owner** only they can.

## 0.1.0 is out

2026-12-26, 5:23 AM: [Sukrara for Windows 0.1.0](https://github.com/mauriciabad/sukrara/releases/tag/windows-v0.1.0), of fd0c7ebe4, its own run green in every job (51888930297). Downloaded from
the website and tried the same morning (at the end of this page). What still has an empty box below comes after it, by the owner's yes:

- **By day, with the owner at the PC or their phone**: the night of 2026-12-26 beside the phone (its times are with the release session), a real account a source, an invite's QR code with the camera, *Pair nearby*,
  away and back, the internet off, a dose from one device to the other for real, Narrator by ear.
- **When there is one**: a second screen, Windows 10, ARM, a real very low, the PC's first real sleep with Sukrara watching.
- **The Microsoft Store's version** with the widgets: branch `windows-store`, [docs/66](../../docs/66-windows-distribution.md#the-package-and-the-widgets-board).
- **By hand, with made-up data**: another sound output, the start of a sound over Bluetooth, an update that doesn't open, Explorer ended.

## For the owner's yes: not before the first release

Asked on 2026-12-26. The owner in the Windows session, about 01:45, when told that this yes and the restart were what was needed: "you can publish whevever you need. you can
restart the laprop yourself when you want and i will open back this session". In the release session, about 4:15 AM, asked to publish the website's
version first, with what nobody has tried said on the page and the comparison with the phone following in the morning: **"btw, yes, publish Sukrara for Windows 0.1.0"**. The website says
each of the points (`/windows/` › *Not tried yet*, *What it can't do*).

1. **The Microsoft Store's version with the widgets** comes after the website's: the owner uploads it, and Microsoft's look can take days. The owner said on
   2026-12-25 that the widgets belong to the first release, so this changes their word.
2. **Real accounts** of LibreLinkUp, Dexcom Share, Nightscout, CareLink and EasyView, and Juggluco with a real phone. All were walked here with made-up servers.
3. **An invite's QR code** with a real camera. The link and nearby do the same.
4. **Windows 10 and ARM**: GitHub's machine builds both installers, and nobody has either PC.
5. **Narrator by ear and a second screen.** Every button has its name in words.
6. **A real very low heard on the PC.** Made-up ones rang until answered; nobody makes a real one for it.
7. **The rest by hand**: another sound output, an update that doesn't open, Explorer ended, *Pair nearby* with a real phone and the internet off. Each has its tests.

Not in this list, so still before the release: the restart, last night beside the phone, the release session's look, and the download tried as anyone would.

## 1. It does what the Mac does

- [x] **Every Mac file has its twin** or its reason: [PARITY.md](PARITY.md) has no row left. *W.* 2026-12-25, 100 %: the check `twins` fails for a new one
      that isn't listed. 99 % since 2026-12-26: `Moment.swift` came with the iPhone, which alone uses it; for the Mac and Windows it is planned (#407).
- [ ] **Each source works in the app**, over the real logic and a made-up server on this PC: connect, a wrong password, several people, a change of
      person, the service away and back, the network away and back, sign out, after a restart. *L writes it, W walks it*, and only then turns it on in
      `website/src/lib/windows.ts`:
  - [x] LibreLinkUp: walked whole on 2026-12-25 over 0272c5ab6; the Source page's map and the name of who is read, over 72870a4e5
  - [ ] Following someone, by invite over the internet: walked on 2026-12-25 (denied, allowed, also with the app closed, used, restart, stop); left are
        only `flow`: their alert rang here and ended with
        their phone's, a mute here stayed here, their phone gone silent rang *No data* after 20 min
  - *GitHub's Windows machine walks each of them at every push* (job `walk`, `LogicSourceWalkTests`), also both ways of following, with Android's own
        sharing at the other end: the app's model asks what its pages ask, over the real logic and the servers of `tools/*-fake`. All six sources,
        the invite and *Pair nearby* passed on 2026-12-25 (run 51762336691; for Bluetooth the radio itself is a stand-in). Left for each: once in its windows on this PC.
  - [x] Nightscout. [#404](https://github.com/mauriciabad/sukrara/issues/404) is on `next` and in the logic since 2026-12-25: live glucose first, the years
        of history between. Walked over it at GitHub, with its own tests and Android's (run 51767138861). In its windows, 2026-12-25: a secret refused, the
        same person's other site with a loop's pump, somebody else's (only theirs on the graph), its token taken away, down and back, started again
  - [x] Dexcom Share. In its windows, 2026-12-25: a wrong password, away and back by itself, another account (*Is it the same person?*, unanswered and
        answered: theirs alone on the graph, the alert of the one before ended), started again, signed out
  - [x] MiniMed CareLink, with its pump. In its windows, 2026-12-25: its page by keyboard alone, a wrong password there, the page closed, signed out from
        elsewhere (said so), a carer's account with two people, one of them chosen, signed out
  - [x] Medtrum EasyView's pump. In its windows, 2026-12-25, beside Dexcom's glucose: a wrong password, several people, not shown until it is said whose it
        is, somebody else's (never shown), the same person's, away, signed out
  - [ ] Following a phone nearby, over Bluetooth. 2026-12-26, with the owner's own phone, followed by its invite: connected by itself, and the panel says
        *Las lecturas llegan por Bluetooth desde su móvil, cerca*. Left: *Pair nearby* in its windows, away and back, and readings with the internet off
  - [x] Juggluco on the home network. In its windows, 2026-12-25: found, its secret asked for and never sent to another phone, another person's phone, gone
        and back, forgotten. The address stayed the old one's after a change: cured
- [ ] **With real things**, once each: a real account a source, a real phone over Bluetooth, the camera's QR code. CareLink among them: which authority
      vouches for its real server was never looked at against the Java that ships (we don't connect to it), so a first sign-in there says it. *Owner.*
- [ ] **Widgets**: written and tried on a made-up board (2026-12-25). Windows' own board takes them only from a signed package, which the Microsoft Store
      gives for free. Before any package goes out, *W*: it must alert, start with Windows, and survive a Store update while it runs. Written on 2026-12-25 with
      its tests; seen in an installed package: [what was tried, and what is left](../../docs/66-windows-distribution.md#with-the-first-installed-package-before-anything-else).
      The website's version has none of this.
      The owner, 2026-12-25: "i want widgets for the release". Their Store account is ready since that evening, and the name *Sukrara* was free. So the
      Store's version is part of this release: published there too, and seen on a real Widgets board. *W, Owner.*
      First round on the owner's PC (2026-12-25, a package of the trial's own beside their Sukrara): a scheduled notice outlives an update, `defer` refuses even a forced one,
      *Start with Windows* stays on, one version hands over to the other within a second. Two things weren't as wanted: closed for an update all the same, Sukrara
      left no notice; the Widgets board didn't have the trial in its list.
      Second round, after a restart (2026-12-26, 03:00 to 03:16): the notice is left, Windows opens Sukrara again after 2 s and it watches after 5; a very low comes to the screen in 0.6 s in *Do not disturb*, silent here, and *Mute* is
      answered; from one version to the other and back nothing is lost, never two watch, and nobody for 1 s; *Sukrara trial* is in the board's list, and its card is on the board after 6 s and has the next reading. Found and cured since,
      with tests, **to be seen again** (`run.ps1 -Only d,e`): *may have stopped* of the version that was ended still waited with the other one watching; after a restart the older version watched for 100 s before the newer one came, and a yes
      in that time would have put its older history over the newer; the website's 0.1.0, which knows of no other version, would have been called *not responding*. The Store's version opens late after a restart: 171 s after the sign-in there.
      With the owner at the PC (2026-12-26, 16:03 to 16:13): the sound of an alert, its button and its ×, *Start with Windows* off in the Task Manager and Windows' question about important notifications: "all worked".
      [Nothing is left](../../docs/66-windows-distribution.md#what-had-to-be-seen-before-the-first-upload) that the first upload waits for.
      **With somebody there**: Narrator on a card and a click on it, light and dark, every size, the widgets' program ended with the board open, the board closed and opened again.
      **Only the Store itself can show, in a private audience**: its own update, with Sukrara running, closed
      and the PC asleep; *Close and update*; the version it names.

## 2. Its alerts can be trusted

- [x] **Every timeline** of `contracts/alerts/scenarios` gives the alerts it says, over the app and the logic of the same commits. *L and W.*
      2026-12-25: 404 of 404 over 0a4a25c8a, app and logic in one tree (GitHub run 51752523070, job `logic`). Every push of `windows-app` plays them
      again, and the release commit's own run does (`windows-logic`).
- [x] **An independent review** of the night's rules, the loop and the presenter, its findings fixed. *L arranges it.* Read on 2026-12-25 (app 27411d8df,
      logic 64602a8bd): not yet. Its findings 1 to 4 and 6, 7 and 9 are cured since, for *L* to look at. Left: an alarm from before a sleep may sound for up
      to 5 s on waking (whether the rules look before the source is asked is the owner's open question), and a hung window is noticed only by
      Windows' own notice. The second is cured since 2026-12-25: a window that takes no work for two minutes is ended and opened again (`MainThreadWatch`),
      after a report that WinUI's queue can stop for good after a standby on that PC's very Windows. Seen there in a development copy: its thread
      frozen from outside, told after 120 s; a menu left open for 145 s is no hang. The end and the new start are the crash's own, tested.
      Read again on 2026-12-25 (`next`'s 7ccc44afe): yes for the alerts, with a list before the first release: what a removed and reinstalled Sukrara starts
      with, what the setup says of a PC that sleeps, a history that survives *Go back*, somebody else in front of the PC, an update that matters, how a
      release is taken back, and what the website left out. All of it is written (branch `windows-before-release`), for *L* to look at.
      2026-12-26: two outside reviews, all their findings settled, and the release session's own reading of everything since: yes.
- [ ] **On a real Windows**: sound, repeats, buttons, *Do not disturb*, the volume at zero, the logic killed, the app killed, and what *Start with
      Windows* runs, run by hand. *W*, the sounds when the house allows it. From the review, to see here: Java killed three times while readings come (it rings);
      the seconds from a ring to its sound, with laptop speakers, over Bluetooth and after ten frozen minutes; Sukrara muted in the volume mixer or
      sent to another output; a muted PC with a high for 20 min (count the banners); the speakers unplugged and back during an alarm; ended from
      the Task Manager, *may have stopped* comes with its sound, also in *Do not disturb*.
      2026-12-25, over the real logic with a made-up phone, what leaves the speakers measured: a low sounds 0.8 s after its reading, once, for 2 s; a very low
      0.4 s after, again and again for 2 min, until the glucose is back; its notification stays with the value, *Tratamiento*, *Repetir menos* and *Silenciar* with
      a length, and *Silenciar* clicked there ends the sound within the second and Home says *Bajas silenciadas · quedan 29 min*. In *Do not disturb* the low waits in the list without a sound
      and the very low comes and rings. The test alert is titled *Prueba* and has *Parar*.
      Sukrara ended from outside: 22 min after its last reading Windows itself showed *Puede que Sukrara se haya detenido* with *Abrir Sukrara* and rang for 5 s, in
      *Do not disturb* too. Java killed three times while readings came: back after 1 s and 10 s, and at the third one sound within the second and *Sukrara ha dejado
      de monitorizar* where the value was. The PC muted, its volume at zero, Sukrara muted in the mixer: the test alert says each in words, with *Abrir ajustes de
      sonido*. A PC that was off for a
      while (#406, the logic of f5032105a): a low up, Sukrara ended without a word, opened after 16 min with no newer reading: *lectura antigua,
      hace 16 min*, the low's notification went by itself, no sound, and Windows' own notice stood until No data's time (2026-12-25, 16:28–16:47).
      Its file held open by another program, as a virus scanner does (c1f134a41, 2026-12-25): the panel and Home said *Sukrara no puede guardar en este PC*
      after five seconds and stopped by themselves; a site forgotten meanwhile and Sukrara quit with *Salir* seconds later was gone at the next start.
      Ended from outside in that very second it was still there, as nothing could be written: the next start shows it.
      A high for 22 min on a muted PC (2026-12-25, 20:39–21:01): one notification in the list, but 27 banners in its first 13 minutes. Cured: one, and one
      ring once the PC sounds again (`RingsTest`, `LogicRingsTests`; still to be seen on the PC).
      Left: another output, the start of a sound over Bluetooth and after ten frozen minutes.
- [ ] **Asleep and awake again** (2026-12-25: readings back within a second, but an alarm that was over rang once: its cure is a rule, the owner's word): app and logic suspended for ten minutes, then the readings are back and nothing rings falsely; once with the network
      off at waking. *W.* (The PC itself is neither put to sleep nor restarted: the owner to the iOS session, 2026-12-25. So it doesn't show Windows'
      own clocks over a real sleep: the log of that PC's first one will.)
- [ ] **Two devices of one person**: the phone and the PC ring for the same alert; a dose on one reaches the other, also when the PC was asleep; a mute
      stays on its own device (the owner, 2026-10-21: "if someone wants to mute, it shouldn't mute the other"; until 2026-12-25 this line said the
      opposite, by mistake). *W with the made-up relay, the owner once for real.*
      Walked at GitHub at every push (`FollowingByInvite`, `FollowingNearby`): her phone's alert rings here and ends with hers, a meal logged here is in
      her log, one of hers is here, and so is one she logs while the PC sleeps (run 51766972680, job `walk`). Left: the *Owner's* once for real.
- [x] **An hour or two with real glucose**: the installed app opens, gets data and shows it; memory, handles and the log's size at the start and at the
      end. *Owner and W.* (Instead of a whole night: the owner to the iOS session, 2026-12-25, "not needed to run for the entire night, just check it
      opens and gets data, it can take some time but not the entire night".)
      2026-12-25, 22:16 to 23:18, the installed app of 53bed2dab following the owner's own phone: 30 hours of history (2260 readings) at once, then 67 readings
      in 62 minutes, all from the same minute but for two gaps (22:20, and 22:34 to 22:38; not compared with the phone). Memory of its own at the
      start and the end: window 156 and 159 MB, logic 116 and 113, helper 6; handles 1773 and 1635, 561 and 534; data 4.5 MB, its log 17 lines.
      What the owner found: no icon; only the number on a full taskbar; a false *No data* for a second as the follow began; a closed camera that is only black
      (#415). The first two are cured, the third on the wearer's phone (`follow-begins`). No real alert came in that hour.
- [ ] **That hour beside the phone**: a few values, and the minutes 22:20 and 22:34 to 22:38 of 2026-12-25, for which the PC has no reading. The PC's readings stay
      in the owner's own Sukrara there, nowhere else. *R, when the phone can be read; or the owner.*
- [ ] **One real alert on the PC beside the phone's**: its time, its kind, its sound and its end. Whenever one comes by itself; nobody makes a low for it. *Owner and
      W* (the log says times and kinds only).
- [x] **One restart of that PC**, ten minutes with the owner there (asked for by the iOS session, once). It answers everything that only a restart can.
      2026-12-26: down at 01:51:32, started at 01:52:14, signed in at 01:52:38. The owner's Sukrara (0.0.3) opened by itself 62 s after the sign-in, as Windows lets such programs
      wait; it had all of 2499 readings and 169 treatments, the last of the minute the PC went down; it followed live again with the reading of 01:54, seen at 01:54:33, and
      *may have stopped* waited for 02:16. No crash told, no notification, no ring. Open: 01:52 and 01:53, when the PC was off, had no reading a minute later; to be looked at beside the
      phone. The trial's own two (3, 4 and what of 2 is theirs) belong to the Store's version: the website's came first, 72 s after the sign-in, and the Store's, used last, after 171 s, in version 2; it asked for the place
      at once. Never both, never none ([the whole order](../../docs/66-windows-distribution.md#after-a-restart)). *Sukrara trial* was in the board's list, one was added; the trial was taken away and the owner's Sukrara ran on. What was asked:
  1. *Before*: the log's alerts of the night, times and kinds only, before anything else. Is *Start with Windows* on in the owner's own Sukrara, and does it follow? Version 1 of
     the trial's package registered, its start turned on, updated to 2 (`morning-restart.ps1 -Before`). The Widgets board's programs since when.
  2. *Right after signing in*: the owner's Sukrara opens by itself, after how many seconds; the trial's too, in version 2; which of the trial's two watches when both
     start with Windows, never both and never none. No crash told, no alert of before the restart, no *may have stopped* from while the PC was off.
  3. *Five minutes later*: the owner's follows again, with the readings of the minutes in between; *may have stopped* waits with Windows for it. *Sukrara trial* is in the
     board's list of widgets, and one can be added.
  4. *At the end*: the trial is taken away, and the owner's Sukrara runs and follows.

## 3. It installs and updates

- [x] **The logic's release build** for x64 (and arm64, or x64 emulated there): clean, of the release's commit, with `build.json` and its licences, and
      proven free of the test's doors. *W.*
      2026-12-25: `-Prelease` has no made-up server or world in it, `windows-release.py logic` reads the kind from its code, and GitHub starts it
      once: green in runs 51752218307 (4839060c4) and 51752523070 (0a4a25c8a: clean, Java 21.0.13.1, installers of 152 and 148 MB with it). The release
      commit's own run does all of it again, and refuses anything else.
- [x] **What is stored, and who can read it**: passwords and keys only encrypted for this Windows account (DPAPI); nothing of them in the log, a crash
      file or exported settings; uninstalling leaves the history only if the person wants it kept. *W, L for the logic's half.*
      2026-12-25: in the files of twelve walks (LibreLinkUp, following by invite, made up) no password, token or `nsec` stands anywhere, in any
      encoding; the keys are DPAPI's, and the log has only lines such as `alerts low: rang`. The uninstaller asks *Delete your data too?*: yes and
      no tried on this PC, no answer in 45 s keeps them. The same look is part of every walk since (`NothingInTheClear`), of all six sources and both ways
      of following: green for all of them (run 51764329316).
- [x] **The installer** on a Windows that never had it: install, first start, start with Windows, an invite link, uninstall with nothing left. *W.*
      Walked on 2026-12-25, without the logic: installed for one person, no administrator; the first start crashed twice on Windows' own lock of a
      file, cured, then one start that stayed; a `sukrara:` link opens the page in the one that runs; uninstalled, only the person's own data stays
      (the website says where). *Start with Windows* writes its entry and takes it away again, also with the uninstall. Walked again with the logic in it (ed6b55d72,
      Setup of 152 MB built on that PC): installed and open in 4 s, the logic monitoring beside it (416 MB on the disk; 230 + 90 MB of memory), the first page
      asks what it should. A link that is no invite opens the follow step and says so, with Sukrara open and closed. The logic ended → back in 1.2 s.
      A crash → back in 1.4 s, a second one → 10 s; ended as the Task Manager does, it stays closed. Uninstalled: only the person's data is left. The warning
      on a downloaded file is word for word the one the website describes, in Spanish: *Más información*, the file's name, *Ejecutar de todas formas*.
      One thing was left after that uninstall: what a click on a notification starts. Cured, and seen on that PC (53bed2dab, 2026-12-25, 22:10): open 5 s after
      installing; removed in 6 s, and Windows has no folder, start entry, link, uninstall entry, notification id or click of Sukrara's; the data stayed, and
      the setup's step for *Start with Windows*, done before, is open again. A good
      invite link: the owner's own, into the installed app, the same evening at 22:16; it followed their phone at once, with 2260 readings.
- [x] **The update key**: made on the owner's Mac, 2026-12-25; its public half in the app, and confirmed by the owner before the first release. The owner
      keeps a copy of it outside that Mac (their word to the iOS session, 2026-12-25). `windows-release.py key --key-file …` on that Mac, 2026-12-25 (the iOS
      session, at 60d59abe6): "this Mac's update key is the one Sukrara for Windows has", asked with the very file the owner copied. The keychain's own wasn't asked:
      sign with `--key-file`, or ask it once before. *W, Owner.*
- [ ] **An update** from one version to the next, and one that is broken and is only told. *W, with a key for tests until there is the real one.*
      Walked on 2026-12-25 with real installs, a feed on that PC and a key made for it: one with a wrong signature was refused, in words, and left
      nothing; 0.1.0 became 0.2.0 in 5 s; a 0.3.0 that ends as it opens left the way back, which brought 0.2.0 back, and that one says that 0.3.0
      isn't installed. The app as it ships takes no feed that isn't https.
      With the owner's own data (2026-12-25, 23:24): the installer of 0.0.3 over the 0.0.1 that followed their phone, quit first; it asks *¿Desea actualizar a la
      versión 0.0.3?*; 11 s from quitting to running, 2332 readings and 168 treatments all there, following again within the minute, nothing rang. Left: the notice of an update that doesn't open, which only a Sukrara
      that was watching leaves.
- [x] **The licence's permission** for Microsoft's WinUI parts: the owner's yes of 2026-12-25, [LICENSE-EXCEPTION.md](LICENSE-EXCEPTION.md), in the
      notices of every build (`test_windows_release.py`). Nobody else's work that it can't cover is in the app: Juggluco's launcher icon is a sign of our
      own now.
- [x] **The Java that ships is known to be clean**, and trusts nobody it shouldn't. *W, R.* It was Temurin's until 2026-12-25. Adoptium, who makes it, took its servers
      offline that day "while we investigate a security incident" and hasn't said what happened (looked at until 14:28). And its list of authorities, of
      2026-11-20, still has *emSign Root CA - G1*: keys of eMudhra's came out in October 2026, and whoever has one could pass for LibreLinkUp or CareLink.
      So the app carries **Microsoft's build of OpenJDK 21.0.13.1-1**, whose second release was made for that list alone (Microsoft's release notes):
      - GitHub's machine fetches it from Microsoft by its SHA-256 at every push (`JDK` in `tools/release/windows-release.py`: address, checksum, date,
        reason), and tests the logic with that very one. The release takes no other (`JDKS`), none with *java4shell* (CVE-2026-114938, `JAVA_LEAST`)
        and none that trusts an authority of `DISTRUSTED`; the last fails at every push too.
      - Checksums and signature (*Microsoft Java Engineering*) as Microsoft's pages say them: looked at on GitHub's machine, 2026-12-25 (run 51813779134): the signature is good, and
        beside Temurin's only eight authorities are missing (emSign G1, DigiCert Trusted Root G4, QuoVadis 1 G3 and 3 G3, Buypass 2 and 3, Certigna, Firmaprofesional). The logic built with it
        is as big (78 MB) and starts, and LibreLinkUp's, Dexcom's (three regions), EasyView's (two), the website's and GitHub's https hold as with
        Temurin (a handshake each, nothing asked; the same run).
      - **The next one**, which nothing brings by itself: Java's cures come on the third Tuesday of January, April, July and October (next 2027-01-19), and between
        them when they must. Look at [Microsoft's release notes](https://learn.microsoft.com/java/openjdk/release-notes) then and before every release, write
        the new zip's address and checksum ([their download page](https://learn.microsoft.com/java/openjdk/download)) into `JDK`; the job then says the
        folder's checksum for `JDKS`. A hole that concerns us raises `JAVA_LEAST`. People have it with the next version of Sukrara, so such a cure
        is a reason for one.

## 4. Everyone can use it

- [ ] Narrator, contrast themes, text at 200 %, only the keyboard, light and dark, English and Spanish, two screens, on every page. *W.*
      2026-12-25, with made-up data: on 39 pages, the panel and the taskbar every button, field, list and picture has a name in words, in English and
      Spanish, and the keyboard reaches all of them (the − and + beside a number are the arrow keys there). *Minimize*, *Maximize* and *Close* are
      English for a screen reader on a Spanish PC too: they are Microsoft's own, which has no other.
      Text at 200 % and *Negro en alto contraste* on that PC (the owner's OK), and back: Home, Treatments, Report, Alerts and one of them, Add treatment, the panel.
      Cured: cut words in the menu and in settings rows, the unit beside a dose, and dark digits on the black taskbar and graph. Left: Narrator itself, a second
      screen. 2026-12-26: *Desierto*, a light contrast theme, on Home, the panel and Alerts: all of it legible.
- [ ] `docs/QA.md` Q39 walked from start to end. *W.* 2026-12-25, in Spanish on a real keyboard with made-up data: the doses, all but an accent by its
      dead key, Windows' emoji panel and two pens at once. Each gave what was typed, once; Enter held for 2 s, on *Cancel* and on the question about the
      pump's own dose logged nothing more.
      With a real mouse's moves: the glucose's words, its click, a second one, one elsewhere and Esc; dragged off the taskbar and back; the overview's
      Ctrl+wheel, drag, double-click and *Back to now*. An invite link that is none, and Enter twice on a good one. A film in full screen: it goes, and comes back. 2026-12-26: a taskbar that hides: the glucose goes with it and
      comes back in its place (it stood on the weather for a moment: cured). Left: a second screen, Explorer ended, another scale, Narrator, the source's part over the real logic.

## 5. It is out, and everything says so

- [x] **The website**, English and Spanish: `/windows/`, Features, the guides, the privacy policy, *Get Sukrara*, and pictures of the app that is
      released. No page says *Coming to Windows*. *W.*
      2026-12-25: `/windows/` read against the app in both languages: following by link, QR code or Bluetooth, every source, no phone needed, a Dexcom
      without an Android phone. 2026-12-26, as published: every page that names Windows, in both languages, none
      says that it is coming; the button on `/windows/` and the home page, the size, the ARM link, both checksums, what Windows says, *Not tried yet*. For the next version: the picture of
      Settings › Taskbar has one line from before, and on a phone the copy button covers digits of the checksum.
- [x] README, FEATURES, GLOSSARY, DEVELOPMENT, the change files and the CHANGELOG. *W.* 2026-12-26: the README names Windows wherever it does what the Mac does
      (6b274f9f3); the rest was written with each change, as the checks ask. `release.py` makes 0.1.0 of `changes/windows-first.md`, which was read against the app.
- [x] **The logic's changes in Android's files are on `next`**, each part read by someone who didn't write it: the moves and seams (`moves-seams`), the
      alert files' moves, the rules for a computer that sleeps. `windows-app` can't be there before them. *L and R.*
      2026-12-25: all of them, up to 013858203: `git diff origin/next windows-app -- apps/android apps/macos contracts/alerts` is empty.
- [x] `contracts/apps/apps.json` and `release.py` know the app; `windows-app` is on `next` with every check green, its own workflow gone. *R and W.*
      On `next` since 229e9e33b (2026-12-25; every check green in run 51782807820 but one impatient test, cured and seen green seven times in
      51789753223), `unreleased` in apps.json until the owner's word: the release commit's own run on GitHub
      builds the files, the owner's Mac fetches, signs and publishes them (docs/66 › A release).
- [x] **The release's own job on GitHub**, tried for real: run 51841024616 (2026-12-25, 6 minutes) took a commit made like a release's, version 0.0.2, from
      `next`'s 7ccc44afe: Microsoft's Java fetched and checked, the logic built for a release and started once, the installers and updates of x64 and arm64 built
      and checked, 575 MB in all. Nothing was signed or published, and the branch is gone. *W.*
      Once more on exactly 9e2d9af1d, what 0.1.0 is to be made of: run 51868874060 (2026-12-26, 7 minutes), version 0.0.4, every step green, 576 MB.
- [x] **The release session's look** at what was tested. *R.*
      Its reader's look at the updates and the release scripts (app 6504cb219, 2026-12-25): "not yet", and no way found to install a wrong or an older
      update. Its ten points are settled with *R* (2026-12-25): 1, 2, 4, 6 to 9 cured with tests, 10 as *R* decided. *Go back* (7) pressed on a
      real install here, by its link: with no `current`, an empty one, and a new version without its program, Sukrara was open again within 8 s each
      time, whole. Before `windows-app` goes on `next`, *R* wants the logic's green run and the release's trial with the logic in it (5: size,
      minutes, arm64). A second copy of the update key: the owner keeps one since 2026-12-25 (3).
      2026-12-26, *R*: "the release session's look is done: yes". It read all of windows-before-release, windows-first-trial and windows-after-trial; two outside reviews,
      their findings settled; the full check of 9e2d9af1d green in every job (run 51865884283), and the release job's trial on it (run 51868874060).
- [x] **Published**: the GitHub release `windows-v…` and its feed. *R and W.* 2026-12-26, 5:23 AM: `windows-v0.1.0`, both installers, both packages and SHA256SUMS.txt; the feed with two
      signed items, served since 5:39 at the latest. Android's stays the latest release.
- [x] **Downloaded again as anyone would**, from the website, on a PC: it installs, starts, reads a source and finds no newer version. *W.*
      2026-12-26, 5:39 to 5:44, Windows 11 (26300, x64, Spanish): by the page's button, 152038610 bytes, the checksum as on both pages and in SHA256SUMS.txt. Opened as a downloaded file Windows
      warns word for word as the page says. Installed over the owner's 0.0.3: closed for 5 s, all of 2771 readings and 171 treatments there, following their phone again with the reading of 5:41, no
      crash, no alert that wasn't. *Buscar actualizaciones…*: "Sukrara 0.1.0 es la versión más nueva." Over nothing, and uninstalled: 2026-12-25, 22:10, with 53bed2dab.

## Only the owner

None of these holds up the rest. In the order they become useful: the update key · the licence's permission · the Store account · real accounts,
a phone and the camera · the hour or two with real glucose.
