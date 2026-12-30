# 65 — Windows: the look

*2026-12-24 · design, chosen by the owner and [mostly built](#in-sukrara) · sources: Microsoft's design and developer pages, [46](46-sugar-sense.md)
(Sugar Sense on Windows), the Mac app's code and [FEATURES.md](FEATURES.md), other glucose apps for Windows · pictures:
[`img/windows/look.html`](img/windows/look.html) (open it in a browser; made-up data) · no real health data*

## Goal

The owner wants to choose how Sukrara for Windows looks before it is built, with everything the Mac app does, and the two
kept in step. Decided already: C# and WinUI 3, Windows 10 1809 and later and Windows 11, x64 and arm64, the overview (value,
arrow, metrics, graph) drawn by our own renderer. So this report is only about what is **around** the overview.

## Short answer

- **Three directions**, each with the same five parts: **1** taskbar icon, **2** always visible, **3** panel, **4** alert,
  **5** window. Parts can be mixed ("A with B1").
  - **A · Part of Windows (recommended):** glucose sits on the taskbar like the clock, the panel works like quick settings,
    one window holds the rest.
  - **B · The Mac's twin:** only the icon, the Mac's panel and a window per thing.
  - **C · The monitor:** floating glucose, a tall side panel, a big display for a second screen.
- **The icon alone isn't enough.** Windows puts every new icon behind the **^** and
  [no app can take its own out](https://learn.microsoft.com/en-us/windows/win32/uxguide/winenv-notification). The Mac shows
  the number from the first minute; on Windows only a small window of ours can.
- **The Mac's menu bar item becomes two things**: the icon (a 16-pixel square, Windows' rules) and *Glucose on the taskbar*
  (the same value, arrow and mini graph as the Mac's, with the same settings).
- **Nearly everything has a counterpart.** What doesn't is in [What Windows makes different](#what-windows-makes-different).

## Decided

**A, Part of Windows, with floating glucose as a choice** (the owner, 2026-12-24: "A, Part of Windows, but i also want the
option to have the floating glucose"). So Settings › Taskbar has one row, *Where you see your glucose*: **On the taskbar**
(from the start), **Floating** (C2: three sizes, on any screen) or **Only the icon**. Dragging it off the taskbar or back
changes the same choice. A's other parts as recommended: A1, A3, A4 (a very low stays and rings until answered) and one
window (A5).

## From the person's life

| Moment | What they need | What Sukrara does |
|---|---|---|
| Working, a glance | The number and which way, without a click | *Glucose on the taskbar*; the icon too, once taken out |
| A meeting, the screen shared | Nobody else reads it; still told if low | Right-click › *Hide for 1 h*. Alerts go by *Do not disturb*, which Windows can turn on by itself when the screen is [duplicated](https://support.microsoft.com/en-us/windows/notifications-and-do-not-disturb-in-windows-feeca47f-0baf-5680-16f0-8801db1a8466) |
| A game or a film in full screen | Nothing over it, but a very low must get through | The glucose hides. Windows can turn *Do not disturb* on by itself; alerts *like an alarm* go as Windows alarms |
| Night, the PC on in the bedroom | A sound that wakes, a dim screen | Night alerts, as on the Mac. The panel and the glucose follow Windows' dark mode |
| The PC asleep | To know that nothing will ring here | Nothing can ring on a sleeping PC: setup says so. Awake again, the Mac's rules (it asks the source first, then alerts) |
| Locked, in the kitchen | To hear it | The sound plays; Windows decides if the text shows on the lock screen |
| Two screens | The number on the one they look at | Icons are [only on the main screen](https://techcommunity.microsoft.com/discussions/windowsinsiderprogram/windows-11-taskbar-icons-on-multiple-screens/4507648), people report; *Glucose on the taskbar* goes to any |
| The taskbar hides by itself | The number all the same | It hides with the taskbar; dragged off, it stays. Setup starts it off the taskbar there |
| The icon behind the ^ | To find out, and fix it once | A step in setup, and a tip in the panel until it's done or closed |
| Low vision, a screen reader | One sentence, not pixels | Icon, taskbar glucose and panel say the overview's sentence; *Read glucose aloud*, Ctrl+Alt+Shift+G |

## What was looked at

- **Sugar Sense's Windows app** ([46](46-sugar-sense.md)): an icon with the number, a capsule over the taskbar (on by
  default), a panel on click, every setting in a right-click menu, no window and no notifications. What went wrong there
  and is avoided here: the icon starts hidden and nothing says so; *Hide in Full Screen* brought the capsule back after 6 s;
  a large capsule covers its own menu; the panel is painted by hand (46 didn't check what a screen reader finds in it).
- **Small open-source apps.** [GlucoseTray](https://github.com/Delubear/GlucoseTray) strikes an old value through, as we do,
  and its page has to explain the ^ and that after a crash the icon can stay there with an old number.
  [FloatingGlucose](https://github.com/shanselman/FloatingGlucose) and [TrayTrend](https://github.com/slicke/traytrend)
  float the number over other windows. Several people built the always-visible number for themselves.
- **Windows' own rules.**
  - The icon: 16, 20 and 24 pixels, a tooltip, left click shows something small near it, right click a menu; it shouldn't be
    [a swath of pure red, yellow or green, change often or blink](https://learn.microsoft.com/en-us/windows/win32/uxguide/winenv-notification).
    (That guide is from Windows 7 and says so; the parts used here still hold in principle.)
  - Since Windows 11, [apps can't customize areas of the taskbar](https://www.microsoft.com/en-us/windows/windows-11-specifications):
    anything on it is a window lying over it. TrafficMonitor shows itself there, and people have reported it
    [missing from the taskbar](https://techcommunity.microsoft.com/t5/windows-11/rafficmonitor-not-showing-on-windows-11-taskbar/m-p/4504366).
  - Since [26H2](https://pureinfotech.com/windows-11-26h2-taskbar-move-resize/) the taskbar can be at the top or a side, and
    small. The panel and the glucose have to follow it.
  - [Mica](https://learn.microsoft.com/en-us/windows/apps/design/style/mica) for windows that stay, Acrylic for what comes
    and goes (the panel). Mica becomes plain with transparency off, in battery saver and on Windows 10.
  - [Settings](https://learn.microsoft.com/en-us/windows/apps/design/app-settings/guidelines-for-app-settings): last item in
    the navigation at the left, one column of rows, a change applies at once, and a greyed row says why in its description:
    our own rule.
  - [Notifications](https://learn.microsoft.com/en-us/windows/apps/develop/notifications/app-notifications/app-notifications-content):
    a 48-pixel picture, a list to choose from, up to 5 buttons, and four kinds: *reminder* (stays), *alarm* (stays and
    loops its sound), *incoming call* and *urgent* (may pass *Do not disturb* if the person allows it).
  - Shortcuts: [Ctrl+Alt is AltGr](https://devblogs.microsoft.com/oldnewthing/20040329-00/?p=40003) on many keyboards, Spanish
    included, and [Windows+ combinations are the system's](https://learn.microsoft.com/en-us/windows/win32/api/winuser/nf-winuser-registerhotkey).
    So Sugar Sense's Ctrl+Alt+G isn't copied: **Ctrl+Alt+Shift+G**, close to the Mac's ⌃⇧⌘G.

## 1 · The taskbar icon

Three digits have to fit in 16 pixels (20, 24, 32 with a larger scale). The digits are drawn for that size, not set in a
font. The tooltip always has the whole sentence. Every state is in the pictures, at real size and enlarged.

| | For | Against |
|---|---|---|
| **A1 Number and trend marks** (recommended): white or black like the other icons in range, the range's colour out of it, a filled square only when very low, very high or extremely high; one to three small triangles above (rising) or below (falling) | Quiet when all is well, so a colour means something; number and trend in one place; the same colour rule as the Mac's menu bar | The smallest digits of the three |
| **B1 Coloured square** | The largest digits; found at once among the others | No trend; always coloured, which Windows advises against; close to Sugar Sense's |
| **C1 Arrow on a disc** | Clear even at 16 pixels | No number |

The same in all three: old (5 to 20 min) grey and struck through (C1: a ring); no readings (from 20 min) the sensor sign
crossed out; warming up the time left; the sensor's end a flag. Muted is a small × (as Windows' own muted speaker), in B1
only the outline; at 16 pixels the × is the weakest sign of all, so the tooltip and the panel say it too. In a contrast theme
the colours are the system's and the filled square still marks a very low. Settings › Taskbar can offer the other two, as the
Mac offers its styles.

**Out of the ^.** Setup's step *Where do you want to see your glucose?* shows the drag with the person's own number and opens
Windows' page (*Taskbar settings*). It says *You can see it now* if Windows lets us tell; that is to be tested, and without a
sure way the step only explains. Later, a tip in the panel, closed for good with *Not now*. Never written into Windows'
registry behind the person's back.

## 2 · Always visible

| | For | Against |
|---|---|---|
| **A2 Glucose on the taskbar** (recommended, on by default, shown in setup): value, arrow, mini graph, left of the ^, no box | The Mac's menu bar, one to one; covers nothing but empty taskbar | Our window over the taskbar: after a Windows update it may need a fix; a full taskbar has no room |
| **B2 Nothing** but a small number on Sukrara's own taskbar button while a window is open or minimized | [Windows' own badge](https://learn.microsoft.com/en-us/windows/win32/api/shobjidl_core/nf-shobjidl_core-itaskbarlist3-setoverlayicon): the safest | 16 pixels, only while a window is open, none with small taskbar buttons |
| **C2 Floating glucose**, three sizes, anywhere | Works with any taskbar, on any screen; readable from far | Always covers a piece of something |

A2 and C2 are **one thing in two places**: dragged off the taskbar, A2 becomes C2, and back. So A2's risk has a way out: if
Windows breaks the taskbar place, it floats above the clock instead.

- **Little room:** first the mini graph goes, then the arrow, never the number. At a side taskbar the arrow goes under it.
  Windows 11 has the apps in the middle, so there are two gaps: with many apps the glucose stands before Start, if more of it fits there.
  Found by the owner on 2026-12-25: 13 apps left 74 pixels beside the clock, enough for the number alone, and 236 before Start.
- **Full screen:** it hides, and comes back when the full screen ends. Windows
  [sends no message for it](https://learn.microsoft.com/en-us/windows/win32/api/shellapi/nf-shellapi-shqueryusernotificationstate),
  so the state is asked again before every showing, or Sugar Sense's bug comes back.
- **Leaving it:** right-click › *Hide for 1 h* · *Hide until tomorrow* · *Taskbar settings* (its switch).

## 3 · The panel

Opens with a click on the icon or on the glucose, or Windows+B, arrows and Enter. Beside the taskbar, wherever that is, and
whole on its screen. Closes with Esc, a second click, a click outside or another app. 388 wide; the overview keeps the Mac's
340 × 196. Pinch, Ctrl+wheel and a sideways scroll move the graph.

- **A3** (recommended): the overview · whatever needs attention (a low with *Mute lows*, notifications off, *Finish setup*,
  *Sukrara stopped at 3:12*…: the Mac's notices, in the Mac's order) · **Add treatment** (Enter) · tiles *Mute all ▾*,
  *Treatments*, *Report*, *Pump* · a strip with whose glucose it is, how it arrives (*Nearby*, *Internet*, *Offline*), the
  window and Settings. The person's name isn't in the Mac's panel; if liked, the Mac gets it too.
- **B3**: the overview, *Mute all alerts*, then the Mac's rows.
- **C3**: as tall as the screen, with a line to log at once and today's treatments. Logging in place is its best idea, but it
  is a second treatment form to keep the same as the first.

*Pump* and *Log set change* are there only for someone with a pump, as on the Mac. *Add treatment* that can't be used stays,
grey, with its reason under it. *Add treatment* opens the Mac's small window at the panel's place, the cursor in the first
field.

**Keyboard and Narrator:** the focus starts on *Add treatment*, Tab goes in reading order. The overview is one element that
says its sentence, with the Mac's actions (*Earlier*, *Later*, *Zoom in*, *Back to now*). Only WinUI's own controls around it,
so every one has a name.

## 4 · Alerts

| | For | Against |
|---|---|---|
| **A4 A Windows notification with the number large** (recommended): the value on its range's colour, title and text as everywhere (*Low* · *64 mg/dL ↘*), *Mute for 30 min ▾*, then *Treatment*, *Repeat less*, *Mute* | Readable from the chair; the time to mute is picked right there (the Mac has a text field) | No graph |
| **B4 The same with the overview as picture** | Shows the last hours | About 180 pixels taller |
| **C4 A window of our own** | The hardest to miss | Ignores *Do not disturb*, covers a shared screen, isn't kept in the notification centre |

- **A click** on the notification opens the panel; *Treatment* opens *Add treatment* on carbs (a low) or rapid insulin (a high).
- **Like an alarm** (very low, extremely high) uses Windows' *alarm* kind: it stays and rings until answered. It is as loud as
  the PC is set, and silent on a muted one. Settings says so.
- **Sound:** our own packs, played by Sukrara so an answer stops them at once; the notification itself is silent. Never two
  sounds for one alert.
- **Do not disturb** is the person's choice, as on the Mac (#184): ordinary alerts wait. Windows' page says
  [alarms, reminders and chosen apps](https://support.microsoft.com/en-us/windows/notifications-and-do-not-disturb-in-windows-feeca47f-0baf-5680-16f0-8801db1a8466)
  still show. *Let Sukrara through* uses *urgent*, which asks the person; on Windows 10 the switch is grey, *Needs Windows 11*.
- **Notifications off or silent:** the Mac's warning in the panel, with a button to Windows' page and *Hide warning*.

## 5 · The window

| | For | Against |
|---|---|---|
| **A5 One window** (recommended): Home, Treatments, Report, Insulin pump; below, Guides and Settings | The usual shape of a Windows app; one thing to find, resize and pin; Windows' [navigation](https://learn.microsoft.com/en-us/windows/apps/develop/ui/controls/navigationview) folds by itself in a narrow window | Not the Mac's shape; Treatments and Report aren't side by side |
| **B5 A window per thing** | The Mac's shape | Up to six windows on the taskbar |
| **C5 A big display** and Settings apart | A second screen shows it from far | Mostly for one use |

**Home** is the overview, large, with *Add treatment*, *Mute alerts* and today's treatments. It is also C5's idea: made larger,
the overview grows with the window. A full-screen button can come later, on both apps.

**Settings** opens as Windows' own: a start page with a row per page, the page's path at the top, a search. The Mac's eight
pages in the Mac's order, and one more: General · **Taskbar** · Source · Alerts · Readings · Graph · Metrics · Insulin pump ·
Infusion set. *Taskbar* holds the Mac's *Menu bar* section and what is new here (glucose on the taskbar, its place, the icon's
look). [SETTINGS.md](SETTINGS.md) applies whole. An alert's details open as a page, not a dialog. About is the last thing in
General, and in the right-click menu.

## First run, and the Widgets board

- **First run:** the Mac's steps in the Mac's order (Welcome, the phone question, Source, Follow or connect, Alerts,
  Notifications, start with Windows, Done), plus *Where do you want to see your glucose?* after Alerts. *Skip* and *Finish setup*
  in the panel as on the Mac.
- **Widgets board:** the Mac's three widgets, written and waiting for a package to be seen in
  ([docs/66](66-windows-distribution.md#the-package-and-the-widgets-board)). It needs Windows 11 and an
  [app installed as a package](https://learn.microsoft.com/en-us/windows/apps/develop/widgets/widget-providers), and the
  frame is Windows', with our overview as a picture in it. Less urgent than on the Mac: the board has to be opened to be seen.

## Mac and Windows, one by one

| Mac | Windows |
|---|---|
| Menu bar: value, arrow, mini graph | *Glucose on the taskbar*, the same, and the icon |
| Menu bar style (value, pill, colour, trend) | Settings › Taskbar, the same choices; the icon has its own |
| Hidden by the notch or a full bar | Hidden behind the ^: setup's step and the tip |
| Tooltip | The same sentence |
| Click: the panel | The same; it takes the focus and gives it back |
| Pinch, ⌘-scroll, two-finger scroll | Pinch, Ctrl+wheel, sideways scroll, touch |
| Right-click menu | The same items; *Hide for…* on the glucose |
| The overview's pills (*Eat carbs*, *12m left*) | The same |
| Mute all, a side's mute, *Repeat less*, night line, notices | The same, in the panel and on Home |
| Add treatment and *Set* window | The same small window, beside the taskbar |
| Treatments, Glucose report, Pump, Graph and metrics windows | Pages of the one window (*Graph and metrics* under Guides) |
| Edit treatment sheet | A dialog in the window |
| Swipe a treatment to delete | Buttons on hover, Delete key, right-click; *Undo* and Ctrl+Z the same |
| Export CSV | The same, with Windows' save dialog |
| Settings window, panes on top | Settings in the window, a page each, with a search |
| About, Check for updates | The same; a version from the Store updates itself |
| First-run setup | The same steps and one more |
| Invite: link, QR picture, camera, nearby | The same. A web link opens Sukrara only in a [packaged version, with a file on our site](https://learn.microsoft.com/en-us/windows/apps/develop/launch/web-to-app-linking); `sukrara:` links in every version |
| An iPhone as the camera | No counterpart: the PC's cameras |
| Alert notification | The same words and buttons; the mute's length from a list |
| Focus, *Let Sukrara through* | *Do not disturb*, the same switch; grey on Windows 10 |
| Read glucose aloud, ⌃⇧⌘G | Ctrl+Alt+Shift+G; with Narrator on, Narrator says it |
| Open at login | *Start with Windows*; turned off in Windows' own list, the row says so and opens it |
| Comes back by itself after a crash | The same helper: [Windows' own restart](https://learn.microsoft.com/en-us/windows/win32/recovery/registering-for-application-restart) asks the person first |
| Desktop and Notification Center widgets | [Widgets board](FEATURES.md#widgets-board-windows), in the Store's version |
| VoiceOver, Increase Contrast, Reduce Motion | Narrator, contrast themes, *Animation effects* off |
| Haptics on the trackpad | None planned: the motion alone says it |
| Dock icon while a window is open | The taskbar button, with *Add treatment*, *Treatments*, *Report* and *Settings* on its right-click |

### What Windows makes different

- **Impossible:** taking our icon out of the ^ by ourselves; a supported place *in* the taskbar; alerts while the PC sleeps
  (the Mac neither); an iPhone as camera.
- **Only on Windows 11:** *Let Sukrara through*, the Widgets board, Mica.
- **Only in a packaged version** (the Store's, or an MSIX): the Widgets board and invite links straight from the browser.
- **To test on a real PC before promising:** whether our *alarm* and *urgent* notifications show over a full-screen game, and whether *urgent*
  ones pass *Do not disturb* once they are allowed (Microsoft's pages disagree on the build they need); the glucose over a taskbar at the side and
  over one that hides; telling whether the icon is out of the ^. Seen since (Windows 11, build 26300): *alarm* passes *Do not disturb*; *urgent*
  makes Windows ask the person, at the first one ([docs/66](66-windows-distribution.md#with-the-first-installed-package-before-anything-else)).

## States and exits

- *The icon hidden* → setup's step or the panel's tip: drag it out, *Taskbar settings*, or *Not now* (the tip doesn't come back).
- *Glucose on the taskbar* → *Hide for 1 h* / *Hide until tomorrow* → back by itself, or Settings › Taskbar; its switch off → on
  again there. *Dragged off* → drag it back, or *Put back on the taskbar* in its right-click menu. *On a screen that is gone*
  (a laptop undocked) → it returns to the main taskbar. *Hidden in full screen* → by itself.
- *Everything of ours hidden* (icon behind the ^, glucose off) → Start › Sukrara opens the window. Alerts go on.
- *Panel open* → Esc, a second click, a click outside. *A window opened from it* → the panel closes, the window stays.
- *An alert up* → *Treatment*, *Repeat less*, *Mute*, a click (the panel), its × (it repeats as set), or glucose back in range.
  *Like an alarm* → the same ways out; the sound stops with the answer or with the alert's end.
- *Muted* → *Unmute* in the panel, on Home, or on the notification that says it is muted.
- *The window closed* → Sukrara goes on beside the clock; said once, the first time. *Quit Sukrara* (right-click) → no glucose
  and no alerts until it is opened, or Windows starts it again.
- *A Settings page* → back, Alt+←, or another page.

## Recommendation

**A, with two things from the others:** the floating look of C2 when the glucose is dragged off the taskbar, and B1 and C1 as
choices for the icon. It gives a Windows user on the first day what the Mac gives, and it stays quiet until something is up.
Its weak spot, a window over the taskbar, has a fallback from the first version.

**Keeping the two apps in step:** the structure is shared, the shape isn't. Same pages, same settings in
`contracts/settings`, same words, same notices in the same order; Windows' own controls. What is new here and good (the name in
the panel, the mute's length in the alert, a search in Settings) goes to the Mac as its own change, or to neither.

**Words to add to [GLOSSARY.md](../GLOSSARY.md) once chosen:** *Taskbar* · *Barra de tareas*; *Taskbar icon* · *Icono de la
barra de tareas* (never *tray*); *Glucose on the taskbar* · *Glucosa en la barra de tareas*; *Floating glucose* · *Glucosa
flotante*; *Do not disturb* and its Spanish as Windows writes them. The Mac's buttons still say *Remind Less*, the glossary
*Repeat less*: Windows starts with the glossary's.

## For the owner to decide

1. **Direction:** **a** A, part of Windows (recommended) · **b** B, the Mac's twin · **c** C, the monitor. Or a mix: "A with B1".
2. **Glucose on the taskbar, from the start:** **a** on, shown in setup with its switch (recommended) · **b** off, offered in
   setup · **c** on, but floating above the clock.
3. **A very low *like an alarm*:** **a** a notification that stays and rings until answered (recommended) · **b** the same and our
   own window in front · **c** a notification that goes by itself, as on the Mac.
4. **Windows:** **a** one for everything (recommended) · **b** one per thing, as on the Mac.

## Not checked

Nothing ran on Windows for this: no prototype, no notification sent. The pictures are drawings of ours, the overview included.
The icons were judged at 16 pixels from screenshots of the page, by one pair of eyes. Windows 10 was only read about.

## In Sukrara

**Added** (2026-12-24, a debug build with made-up readings): A1's icon in every state; A2 and C2 as one thing in three places
(taskbar, floating, only the icon), with little room, side and hiding taskbars, full screen, *Hide for 1 h* and *Hide until
tomorrow*; A3's panel with the overview, its actions greyed until they exist. Seen on a real Windows 11 PC (26300, 125 %): the
taskbar's old inner windows no longer say where the apps' buttons are, so they are read from its accessibility tree.

Since then: the one window (A5) with its pages, Settings › Taskbar and the setup step about the ^; the alerts' notifications (A4), tried
with made-up readings; the words over the glucose; the list on the taskbar button (*Add treatment*, *Treatments*, *Glucose report*,
*Settings*); `sukrara:` links.

And the follow step with its QR scanner, the whole setup, and the panel's tip about the ^ (Windows 11 writes down under
`HKCU\Control Panel\NotifyIconSettings` which icons are in sight; without its switch one is behind the ^).

**Still to try on a PC**: a real camera, a side
taskbar, one that hides by itself, a full-screen game, a second screen, Narrator.
