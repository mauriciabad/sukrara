# Sukrara for Windows: changelog

Each release of Sukrara for Windows (GitHub tag `windows-v<version>`), newest first: `tools/release/release.py` writes each entry
from the [change files](../../changes/README.md) that name it.

## 0.1.6 — 2026-12-26

- **Ready for a second Sukrara on the same PC.** Sukrara is also getting a version for the Microsoft Store. If you ever have both, only one runs at a time, and your
  history goes from one to the other only after Sukrara has asked you. With this version alone nothing changes.

## 0.1.4 — 2026-12-26

- **Let Sukrara through asks at once.** Turn it on in Settings › Alerts and Windows asks right away whether Sukrara may show important
  notifications. Before, it asked at the first alert, which waited meanwhile. Until you allow it, the page says so.
- **More of a damaged history comes back.** When your saved readings are damaged, Sukrara begins a new history and brings back everything it
  can still read. If a backup or a virus scanner had a part of the damaged one locked at that moment, Sukrara took that part for damaged too
  and gave it up. Now it tries again. Some damage it didn't notice at all; now it does. And if you had stopped following somebody, what they
  had logged comes back as theirs, never as yours.

## 0.1.0 — 2026-12-26

- **Sukrara for Windows**: your glucose, or that of someone you follow, on the taskbar of a PC or floating over the other windows, with its
  arrow and its colour. A click opens the graph with the treatments. Windows 10 (1809) and 11, Intel, AMD and ARM, in English and Spanish.
- **The alerts of the phone and the Mac**: the same rules, sounds and settings, *Mute* and *No data* included, and a notice when Sukrara may
  have stopped.
- **The glucose comes from** a phone with Sukrara, by invite over the internet or nearby over Bluetooth, from LibreLinkUp, Dexcom Share,
  Nightscout, MiniMed CareLink, or Juggluco on your home network. Medtrum EasyView brings the pump beside them.
- **Treatments, reminders and statistics**, as on the Mac: what you log on one device shows on the others.
- **It installs without an administrator and updates itself.**
