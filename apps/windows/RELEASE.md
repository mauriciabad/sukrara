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

## 1. It does what the Mac does

- [ ] **Every Mac file has its twin** or its reason: [PARITY.md](PARITY.md) has no row left. *W.* 328 have one, 59 wait: 40 are the sources' and
      the follower's (the logic's Kotlin has them, or gets them), 12 are development builds and pictures for tests, 7 the widgets.
- [ ] **Each source works in the app**, over the real logic and a made-up server on this PC: connect, a wrong password, several people, a change of
      person, the service away and back, the network away and back, sign out, after a restart. *L writes it, W walks it*, and only then turns it on in
      `website/src/lib/windows.ts`:
  - [ ] LibreLinkUp (in the logic since 0272c5ab6)
  - [ ] Following someone, by invite over the internet (in the logic since 0272c5ab6)
  - [ ] Nightscout
  - [ ] Dexcom Share
  - [ ] MiniMed CareLink, with its pump
  - [ ] Medtrum EasyView's pump
  - [ ] Following a phone nearby, over Bluetooth
  - [ ] Juggluco on the home network
- [ ] **With real things**, once each: a real account a source, a real phone over Bluetooth, the camera's QR code. *Owner.*
- [ ] **Widgets**: Windows' Widgets board takes them only from a signed package, which the Microsoft Store gives for free. *Owner opens the
      [Store account](../../docs/66-windows-distribution.md#for-the-owner), W writes them.*

## 2. Its alerts can be trusted

- [ ] **Every timeline** of `contracts/alerts/scenarios` gives the alerts it says, over the app and the logic of the same commits. *L and W.* Last
      whole run: 360 of 365.
- [ ] **An independent review** of the night's rules, the loop and the presenter, its findings fixed. *L arranges it.*
- [ ] **On a real Windows**: sound, repeats, buttons, *Do not disturb*, the volume at zero, sleep and waking, sign-out, the logic killed, the app
      killed, the PC restarted. *W*, the sounds not at night.
- [ ] **One whole night** with the owner's own Sukrara, its alerts heard. *Owner.*

## 3. It installs and updates

- [ ] **The logic's release build** for x64 (and arm64, or x64 emulated there): clean, of the release's commit, with `build.json` and its licences. *L.*
- [ ] **The installer** on a Windows that never had it: install, first start, start with Windows, an invite link, uninstall with nothing left. *W.*
- [ ] **The update key**, made on the owner's Mac; its public half in the app. *Owner.*
- [ ] **An update** from one version to the next, and one that is broken and is only told. *W, with a key for tests until there is the real one.*
- [ ] **The licence's permission** for Microsoft's WinUI parts. *Owner.*

## 4. Everyone can use it

- [ ] Narrator, contrast themes, text at 200 %, only the keyboard, light and dark, English and Spanish, two screens, on every page. *W.*
- [ ] `docs/QA.md` Q39 walked from start to end. *W.*

## 5. It is out, and everything says so

- [ ] **The website**, English and Spanish: `/windows/`, Features, the guides, the privacy policy, *Get Sukrara*, and pictures of the app that is
      released. No page says *Coming to Windows*. *W.*
- [ ] README, FEATURES, GLOSSARY, DEVELOPMENT, the change files and the CHANGELOG. *W.*
- [ ] `contracts/apps/apps.json` and `release.py` know the app; `windows-app` is on `next` with every check green, its own workflow gone. *R and W.*
- [ ] **The release session's look** at what was tested. *R.*
- [ ] **Published**: the GitHub release `windows-v…` and its feed. *R and W.*
- [ ] **Downloaded again as anyone would**, from the website, on a PC: it installs, starts, reads a source and finds no newer version. *W.*

## Only the owner

None of these holds up the rest. In the order they become useful: the update key · the licence's permission · the Store account · real accounts,
a phone and the camera · the night.
