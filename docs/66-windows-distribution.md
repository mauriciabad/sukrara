# 66 — Windows: how you get it, update it and remove it

*2026-12-24, the package 2026-12-25, tried on a PC that night and after a restart · decision paper · sources: Microsoft's developer pages and policies, the source code of Velopack, NetSparkle and
Inno Setup, the certificate sellers' shops, all read this day · nothing was bought, signed or published · what is
built: [In Sukrara](#in-sukrara)*

## Goal

One way for a person to get Sukrara for Windows, keep it up to date and remove it. It wakes people at night, so one rule
comes before size, cost and looks: **an update never leaves someone without alerts and without a word.** The second is the
owner's: little code of our own.

## Decided

- **An update that goes wrong is told, not undone** (2026-12-24, the sessions for Windows and iOS, whom the owner asked to
  decide). A program of our own that put the old version back was written, never run, and deleted.
- **No certificate for now** (2026-12-24, the owner: "i wont pay 49 eur per year"). So Windows warns about the installer, and
  each version starts unknown to it. The [download page](#the-words-for-the-download-page) says so.
- **The update key is made on the owner's Mac**, never on a PC that builds. Only its public half goes into the app.

## How it works

- **Get it:** an installer from the website (GitHub releases), for one person, without administrator rights. A Microsoft Store
  version can follow, as on the Mac: that one has no updater at all.
- **Keep it up to date:** [Velopack](https://velopack.io) unpacks and swaps the versions. Around it, ours: the Mac's kind of
  feed, an Ed25519 signature made with the Mac's tool and checked before Velopack gets the file, and the window.
- **Never without a word:** before Sukrara quits for an update it leaves [a notice](#the-notice) with Windows, five minutes
  ahead. The new version takes it away only once it watches: glucose arrives and alerts can be shown.
- **With the person there:** an update goes in place when someone presses *Restart now*, never by itself, and never while an
  alert is up or waits to ring again (*No data* doesn't count: an update may be what ends it).
- **The way back:** the version before stays on the PC (some 150 MB) until the new one watches. The notice's *Go back* installs
  it with no network and no Sukrara that opens.

## The ways compared

| | 1. Installer + own starter | 1b. Inno Setup + NetSparkle | 2. Velopack (chosen) | 3. MSIX + `.appinstaller` | 4. Microsoft Store |
|---|---|---|---|---|---|
| Without administrator rights | Yes: `PrivilegesRequired=lowest` [never asks](https://jrsoftware.org/ishelp/topic_setup_privilegesrequired.htm) | Yes | Yes, in `%LocalAppData%` | Yes, per person | Yes |
| First download, no certificate | SmartScreen: [*Windows protected your PC*](https://learn.microsoft.com/en-us/windows/apps/package-and-deploy/smartscreen-reputation), *Run anyway* | The same | The same | [Doesn't install](https://learn.microsoft.com/en-us/windows/msix/app-installer/installing-windows10-apps-web): it must be signed by a certificate Windows trusts | No warning: [Microsoft signs it](https://learn.microsoft.com/en-us/windows/apps/package-and-deploy/code-signing-options), free |
| Where an update comes from | Ed25519 over the whole file; version and processor inside it, so an old signed update can't pass for a new one | Ed25519 over the file | Its own: [a checksum in the same feed](https://github.com/velopack/velopack/blob/master/src/lib-rust/src/manager.rs), nothing if the feed is taken over. Ours goes [before it](https://github.com/velopack/velopack/blob/master/src/lib-csharp/Sources/IUpdateSource.cs): as in 1 | The package's certificate | Microsoft's |
| Without alerts during an update | Quit, two renames, start | Quit, every file copied, start | Quit, [unpack](https://github.com/velopack/velopack/blob/master/src/bins/src/commands/apply.rs), two renames, start: 5 to 6 s here, from the old one's end to the new one's start | Windows refuses while the app runs, [unless asked to close it](https://devblogs.microsoft.com/insidemsix/msix-servicing-while-in-use/) | [Waits until it is closed](#an-update-by-the-store), then as long as the person takes in the Store |
| x64 and arm64 | An installer each | The same | The same | One bundle | One bundle |
| Start with Windows | The `Run` key; the switch in Windows' settings respected | The same | The same | A startup task: the same switch | The same |
| Notifications, `sukrara:` links | Our own id, which the app registers; links in the registry | The same | The same | In the manifest; web links open the app too | The same |
| Uninstall | From Windows' apps, to write | The same | [Removes its own folder](https://docs.velopack.io/integrating/uninstalling), never the readings'; Sukrara takes its notices and its start with Windows away | Windows also removes [what the app wrote in AppData](https://learn.microsoft.com/en-us/windows/msix/desktop/desktop-to-uwp-behind-the-scenes) | The same |
| Widgets board | No: it needs a [packaged app](https://learn.microsoft.com/en-us/windows/apps/develop/widgets/widget-providers) | No | No | Yes | Yes |
| As the Mac's *GitHub version* | Same feed format, key tool and steps | Nearly | The same | No | It is the *Store version* |
| Licence, against GPL-3.0 | Inno Setup's own, free; [companies are asked to buy](https://jrsoftware.org/isdl.php) | The same and MIT | MIT | – | Ours stays ([agreement 8.11, "FOSS Licenses"](https://go.microsoft.com/fwlink/?linkid=528905)) |
| How alive | Inno Setup 7.1.1, 2026-10-28, since 1997 | [NetSparkle](https://www.nuget.org/packages/NetSparkleUpdater.SparkleUpdater) 3.1.0, 2026-05; a 4.0 in preview | [1.2.161](https://www.nuget.org/packages/velopack), 2026-09-29; mostly one person's; 1.2.158 was withdrawn for "critical bugs", so we pin and try each version | Windows' own; its web link is [off since 2023](https://learn.microsoft.com/en-us/windows/msix/app-installer/installing-windows10-apps-web) | Microsoft's |

**The strongest argument against all of it is the Store first:** free, no warning, signed, Widgets, no updater. It isn't first
because a review decides whether it exists at all (the Mac's took 17 days and said no the first time), and because nobody could
tell what it does to an app that must not stop.

**5. winget** is a list, not a way to install: a file with the installer's address and checksum, accepted
[by hand and after virus scans](https://learn.microsoft.com/en-us/windows/package-manager/package/repository), one per version.
**Before winget:** a silent run of the installer (`winget upgrade`) ends Sukrara by force and doesn't open it again. That is an
update that leaves someone without alerts. `LastWord` tells them, which is right and not enough: no winget until it opens Sukrara.

**Others' licences**: each release has `THIRD-PARTY-NOTICES.txt`, made by the release script from the packages of that very build (.NET's too), opened
from *About Sukrara* › *Licences*. A part that says nothing of its licence stops the release. The logic's folder brings its own (Java's `legal/`).

**For every way:** the parts of WinUI that ship with the app aren't free software.
[Their terms](https://www.nuget.org/packages/Microsoft.WindowsAppSDK.WinUI/2.7.2/License) let us pass them on, and ask that
people accept them. Whether GPL-3.0 needs an added permission for that is question 2; I'm not a lawyer.

## When an update goes wrong

| | What Velopack does (read in its code) | What the person sees |
|---|---|---|
| The new version ends at start | The crash helper tries 4 times | The helper's message, and the notice within five minutes |
| It hangs, or opens and gets no glucose | Nothing | The notice |
| Windows blocks it (Smart App Control, a virus scanner) | Nothing; the crash helper is blocked too | The notice. Without a certificate this isn't far-fetched: to Windows [each unsigned version starts from zero](https://learn.microsoft.com/en-us/windows/apps/package-and-deploy/smartscreen-reputation), and [Smart App Control](https://learn.microsoft.com/en-us/windows/apps/develop/smart-app-control/overview) has no *Run anyway* |
| Another program holds the files | Tries for 10 s and starts the old one; between its two renames, [30 tries and "left in a broken state"](https://github.com/velopack/velopack/blob/master/src/bins/src/commands/apply_windows_impl.rs) | The old one says that the update isn't installed; or the notice |
| Sukrara doesn't quit | Ends it by force after 60 s and goes on | Nothing |
| The PC is switched off in the middle | Between the two renames, milliseconds, there is no version to start | **Nothing: a PC that is off drops the notice.** The one hole left |
| It works, and is wrong later (a bad alert rule) | – | Nothing: the scenarios and the owner's own use are for that |

**Going back finds the history as it was.** Formats aren't migrated: each version keeps its own database. One whose history is stored another
way puts the other's aside under its version (`sukrara.db.seen-v3`, the pump's the same) and begins its own, and *Go back* puts that one
aside and finds the first again, as it was before the update (`DamagedDatabase.exchange`, `OtherVersionTest`). The panel says which of the two
happened, and the sources that keep a history fill in the days between. They go with the rest when somebody deletes their history.
What a newer version stores another way otherwise: settings stay, but one of those is its default again, *without a word*; mutes are gone; keys
stay unless the newer version locks them another way, and then it asks to sign in or follow again.

## The notice

`UpdateNotice` ([its code](../apps/windows/src/Sukrara.App/Alerts/UpdateNotice.cs)): *Sukrara isn't monitoring your glucose* · *It was
updated and gives no alerts on this PC yet. Open it. If it doesn't open, go back to the version before.* · **Go back** ·
**What to do** (the website). Windows opens both buttons itself. A version that can't alert, or has no source, leaves none.

- **At most how late?** Five minutes after Sukrara quits, with the PC awake: long enough for a slow PC's update. A PC that is off
  or asleep then shows nothing: Windows
  [drops a notice more than 5 minutes late](https://learn.microsoft.com/en-us/windows/apps/develop/notifications/app-notifications/app-notifications-scheduled).
- **With *Do not disturb*?** Microsoft says [banners still show for alarms](https://support.microsoft.com/en-us/windows/notifications-and-do-not-disturb-in-windows-feeca47f-0baf-5680-16f0-8801db1a8466),
  and says nothing of sound. It is sent as an alarm, whose
  [sound repeats until it is answered](https://learn.microsoft.com/en-us/windows/apps/develop/notifications/app-notifications/app-notifications-content).
  **An app's alarm counts as one**: silent ones came to the screen within half a second in *Do not disturb*, from an installed package and from a name without
  one, and an ordinary one stayed away (build 26300, 2026-12-26). *Sukrara may have stopped*, the same kind, was also heard there (2026-12-25). A muted PC is silent for sure.
- **With the program gone? Yes, once it has shown one before.** Microsoft: shown "[regardless of whether your app is running](https://learn.microsoft.com/en-us/windows/apps/develop/notifications/app-notifications/app-notifications-scheduled)",
  and nothing about a program that is blocked or missing. So it was tried on this PC (Windows 11, build 26300, 2026-12-24): a notice
  scheduled a minute ahead under a name with no program behind it, by a script that had ended by then.

  | The name | What Windows did with its notice |
  |---|---|
  | had shown a notification before | shown, 2 of 2 |
  | had shown one nobody saw (`SuppressPopup`, taken away at once) | shown, 1 of 1 |
  | had never shown one | listed as waiting, then **dropped without a word**, 2 of 2 ([as another project found](https://github.com/nsgo-dev/nsgo/pull/4381)) |

  So Sukrara shows one that nobody sees each time it opens (`LastWord`).

## A release

`tools/release/release.py windows` on the owner's Mac, as for every other app (docs/DEVELOPMENT.md › Release). A Mac can't build it, so
**the release commit's own run on GitHub does**, and the Mac fetches the files of that very run. Nobody's PC takes part.

1. **The version**: `release.py` writes `VERSION` and the CHANGELOG entry from the change files, one commit on `next`.
2. **On GitHub**, in that commit's Checks run, once its tests are green (job `windows-release`): the logic with the real servers (`./gradlew
   kit -Prelease`), described by `windows-release.py logic` and started once (`tools/windows/logic_start.py`); then `windows-release.py
   build --logic …`. It refuses a changed tree and an app without a key, builds x64 and arm64, puts the logic in, packs them, and checks
   every file: no symbols, no made-up data, the version, the processor. Of the logic it takes only a **release build, clean, of this very
   commit and of the page's version** (docs/67). The kind is read from the code in it, so a test build, which takes made-up readings, never
   gets in. Nor does one whose Java has a known hole (`JAVA_LEAST`), trusts an authority whose keys came out (`DISTRUSTED`), or was taken
   from another JDK than the one we looked at (`JDKS`: the checksum of the whole folder). It is Microsoft's build of OpenJDK, fetched from
   them by its checksum (`JDK`, `windows-release.py fetch-jdk`); the logic's tests run on the same one. Until there is one for arm64, Windows on ARM runs the x64
   one, emulated, in its own process. A commit that isn't a release's builds nothing (`windows-release.py ready`), and a pull request never
   does: a fork's files would look like ours.
3. **On the owner's Mac**, with the key (`release.py`'s step `github`): the files are fetched, compared with what was built, and signed with
   Sparkle's `sign_update` (`windows-release.py sign`), if their commit is in this checkout's history with this version. The signature is
   checked with the key the app has, and a feed that already has these very files with good ones stays as it is (`windows-release.py
   signed`); that this Mac's key is that one is asked before anything starts (`windows-release.py key`).
4. The GitHub release `windows-v<version>` with every file, and then (step `sparkle`) `website/public/appcast-windows.xml`, so no item names a
   download that isn't there yet.

### An update that matters

What a check by itself finds shows only in the panel, which may stay closed for weeks. When a version cures something that keeps the ones
before from alerting, its items in the feed get Sparkle's mark, `<sparkle:criticalUpdate/>`:

```
python3 tools/release/windows-release.py matters 0.1.1
```

after `sign`, or any day later; then the feed goes to `main` as with a release. Every Sukrara from 0.1.0 on that has an older version then shows one
ordinary Windows notification, *This version of Sukrara may not alert you*, once a version, also where it was skipped, and also when plain versions came after
it. A PC learns of it with its daily check; one with *Check for updates automatically* off doesn't. Only for that: a mark on anything else would teach people to
pass over it.

**The Microsoft Store's version reads the same mark** (`StoreUpdater`, `UpdateFeed.Cure`), once a day, whatever the person asks in between; an hour later if the website doesn't
answer. It takes from the feed one number to compare with, the first marked version after its own: no address, no file, nothing to install. The feed has Sukrara's own versions and the Store a
package's, one ahead, which `MicrosoftStore.Ours` takes back. **The mark can't be for one of the two alone.**

*The Store's own mark isn't used.* A submission can say *Make this update mandatory*, and the app then reads
[`StorePackageUpdate.Mandatory`](https://learn.microsoft.com/en-us/uwp/api/windows.services.store.storepackageupdate.mandatory) (2024-10-15). But two people saw it true on updates
nobody had marked, one of them at Microsoft ([2025-01-24](https://learn.microsoft.com/en-us/answers/questions/2151181/issue-with-mandatory-package-update-status-in-micr),
[2026-01-28](https://learn.microsoft.com/en-us/answers/questions/5745991/storecontext-getappandoptionalstorepackageupdatesa); neither has an answer), and Microsoft says that it
[can stay on a plain one after a marked one](https://learn.microsoft.com/en-us/archive/blogs/appinstaller/developer-controlled-app-updates). *This version may not alert you* said without a reason is the last thing it should say.

| The Store | What Windows says, under *This version of Sukrara may not alert you* |
|---|---|
| has a version that cures it, or doesn't say which one it has | *Sukrara 0.1.1 cures it. Update it now.* (*A new version cures it.*) |
| has none, an older one, or doesn't answer | *Keep your phone's alerts on until the Microsoft Store has the version that cures it. Sukrara will tell you.* |
| has it since the row above was said | The first row in its place, shown and not heard |

**Why it is said before the Store has it** (2026-12-25): Microsoft looks at every version first, which can take days, and somebody may sleep beside this one meanwhile. Saying nothing would leave them without
alerts and without a word although we know; sending them to the Store would leave them before a page with nothing to update. What they can do is to keep another alarm on, so it says that. Each
of the two at most once for the version that runs, the second without a sound. After an update to one that isn't the cure either, the new one asks within minutes and says it of itself.

### Taking a release back

A version that harms (it doesn't alert, it doesn't open) is taken back in this order. No PC that has it goes back by itself: only a higher
version reaches it.

1. **Out of the feed**: delete its `<item>`s (one a processor) from `website/public/appcast-windows.xml`, commit, and bring that to `main`: the website is
   published from there, and from then on no Sukrara is offered it.
2. **Off the download button**: make its GitHub release a draft or delete it, and start the website's build by hand (`gh workflow run website.yml --ref
   main`): the button's address is written when the site is built, and taking a release away doesn't build it. Until then the button answers 404. With no
   other release of Windows the page says again that it is coming.
3. **A cured version with a higher number**, also if it is the old code again, and `matters` if the bad one didn't alert. The number that was
   taken back is never used again: a PC that has it would not take another file under the same one.

The releases of the other apps don't wait for the Windows jobs, which are the slowest and say nothing of them: `release.py` goes on, and
says so, when those are all that is red or still runs. A release with `windows` in it needs every job, and so does whatever lands on `next`.

`windows-release.py build --dry-run` tries step 2 on a Windows PC from any tree, also without a logic.

## The package, and the Widgets board

The Microsoft Store's version is the same program in an MSIX: `apps/windows/package/` has its manifest, its texts and its build
(`Package.targets`), which `Sukrara.csproj` takes in only with `SukraraPackaged=true`. The program asks Windows whether it runs from that
package (`PackageIdentity`), and then has widgets, and the Store as its updater. **The website's version has nothing of it**: no program, library,
registration or COM class (`WidgetPackageTests`; the release script refuses a build with a widget file).

**What Windows asks of a widget** (Microsoft's pages, with the day each was last changed):

| | What it says | What Sukrara does |
|---|---|---|
| Who may have one | Of the desktop apps, [only one in a package](https://learn.microsoft.com/en-us/windows/apps/develop/widgets/widget-providers); Windows 11 (2026-10-27) | The Store's version only |
| How it is called | [`IWidgetProvider`, an out-of-process COM server](https://learn.microsoft.com/en-us/windows/windows-app-sdk/api/winrt/microsoft.windows.widgets.providers.iwidgetprovider) (2026-07-28), named in [the manifest](https://learn.microsoft.com/en-us/windows/apps/develop/widgets/widget-provider-manifest) with each widget's sizes, texts and pictures (2026-10-27). `IWidgetProvider2` only adds *Customize widget* | `Sukrara.Widget.exe`, class `15e9c463-…`; no *Customize*: the settings are in Sukrara |
| Library | Since the Windows App SDK is split, [Microsoft.WindowsAppSDK.Widgets](https://www.nuget.org/packages/Microsoft.WindowsAppSDK.Widgets) | 2.7.2, as WinUI's |
| Its life | [Windows starts it and lets it go when it likes](https://learn.microsoft.com/en-us/windows/windows-app-sdk/api/winrt/microsoft.windows.widgets.providers.iwidgetprovider#remarks), widgets or not; `Activate` and `Deactivate` say when the board looks, and it may be [updated at any time](https://learn.microsoft.com/en-us/windows/apps/develop/widgets/implement-widget-provider-cs), with no number for how often (2026-12-03) | Nothing is drawn while nobody looks; it ends when no widget is left |
| Without the program | The board goes on [showing the card it kept](https://learn.microsoft.com/en-us/windows/apps/design/widgets/widgets-states-and-ui), its age in the header (2026-10-27) | So the kept card has no number |
| The card | An [Adaptive Card](https://learn.microsoft.com/en-us/windows/apps/develop/widgets/widgets-create-a-template) 1.6; `$host.hostTheme` is light or dark (2026-10-27). HTML only in the [EEA](https://learn.microsoft.com/en-us/windows/apps/design/widgets/) | One picture a theme, as `data:` addresses. No page says how large they may be; [Microsoft's own widgets](https://github.com/microsoft/devhome/blob/main/extensions/CoreWidgetProvider/Helpers/ChartHelper.cs) send their charts so. Ours are under 300 kB |
| Sizes | Small, medium, large; [16 px margins, 48 px for the header](https://learn.microsoft.com/en-us/windows/apps/design/widgets/widgets-design-fundamentals) (2026-12-18); [the medium one 300 × 304](https://learn.microsoft.com/en-us/windows/apps/design/widgets/widgets-picker-integration) (2026-10-27) | Pictures of 268 × 208 and 268 × 364. The large one's 300 × 462 is worked out from the grid: no page has it |
| Lock screen | A widget goes there [if it has the small size](https://support.microsoft.com/en-us/windows/experience/personalization/customize-the-lock-screen-in-windows) (no date) | No small size |
| Where in the world | A widget can leave out countries; nothing else is said | Everywhere |

**What Windows can't, and the Mac can:** a timeline of cards ahead that the system shows by itself. The board shows the one card it
has, so an old number is avoided by taking it away when the board closes ([FEATURES](FEATURES.md#widgets-board-windows)). **One hole is
left:** the widgets' program ended by force *while the board is open and shows a number*. That card stays until the board is opened again and
Windows starts the program, with its reading's day and time under it.

**Built, and seen:** `python tools/release/windows-release.py package --dry-run` makes the `.msix` of x64 and arm64, and Microsoft's own
`makeappx` takes the manifest. The three cards were looked at as pictures. **Seen on a real board** (2026-12-26, on one PC,
after a restart): *Sukrara trial* in its list, a medium card with the glucose 6 s after it was added, and the next reading on it. **Seen by nobody:** Narrator on one, the click, light and dark, the large and
the small one, what stays when the widgets' program is ended with the board open, and which card shows first when the board opens again. ([The trial](#with-the-first-installed-package-before-anything-else).)

If a card stays too long after its program ended, there is one that hides its number by itself to try: the card's language has `utcNow()`,
and no page says whether the board knows it, or when it looks.

### An update by the Store

*Read 2026-12-25. What is marked **seen** is from the same night, on one PC (Windows 11, build 26300) with a package registered from a folder. An update by the
Store itself nobody has seen, and its own pages don't say what it does to a program that never closes.*

| | What is said, by whom | What it means here |
|---|---|---|
| A running app | "If your application is open when users install an update to it, the application closes" ([Microsoft](https://learn.microsoft.com/en-us/windows/apps/desktop/modernize/desktop-to-uwp-extensions#restart-automatically-after-receiving-an-update-from-the-microsoft-store), 2026-09-28). In one PC's log: a few tries that fail because it is in use, then one that ends it by force ([PowerShell 28272](https://github.com/PowerShell/PowerShell/issues/28272), Windows 11 26H2, 2026-10-28) | At any hour, an alarm or not |
| What it hears first | `WM_QUERYENDSESSION`, `WM_ENDSESSION`, `WM_CLOSE` in each top-level window, then 30 s (the same page). `PackageCatalog.PackageUpdating` [exists](https://learn.microsoft.com/en-us/uwp/api/windows.applicationmodel.packagecatalog.packageupdating) (2025-11-21) and promises no time | Sukrara's tray window hears the first. **Seen**, and also that it wasn't enough: Windows sends that message, and while a thread with windows answers a sent one, it may call no other program ([`0x8001010D`](https://learn.microsoft.com/en-us/windows/win32/com/com-error-codes-3)). The notice was lost. Cured: the calls go from a thread without windows (`SystemNotificationCenter`). **Seen again, cured** (2026-12-26): the notice waited, and went once Sukrara watched |
| A program with no window | Hears nothing and is ended after about 33 s ([WindowsAppSDK 6797](https://github.com/microsoft/WindowsAppSDK/issues/6797), measured, 2026-09-24) | The widgets' program has a hidden window now (`WidgetsWindow`) |
| **A PC in standby** | Windows freezes the programs, updates the package all the same, and ends the frozen ones, which heard nothing (the same issue, a publisher's measurements and dumps, 2026-10-12) | The worst case: nobody watches when the PC wakes, and no notice was left. *Sukrara may have stopped* was taken away before the sleep |
| Is it opened again? | Yes, with `RegisterApplicationRestart` (Microsoft, the first page). Others saw it work within 2 s, some also before the 60 s its page asks for ([1](https://github.com/abhee235/kuchu/pull/3), [2](https://github.com/Guck111/calm-calendar/pull/311)), and one of long standing says that it no longer does on Windows 11 26H2 ([Monitorian 819](https://github.com/emoacht/Monitorian/issues/819), 2026-12-04) | **Seen** twice, after a run of 62 s: open again 2 s after the update began. Not to be counted on all the same |
| **`UpdateWhileInUse` = `defer`** | Windows 11 24H2 and later: the update waits "until the next time the app is restarted by the user or a system reboot", also against whoever forces it ([Microsoft](https://learn.microsoft.com/en-us/uwp/schemas/appxpackage/uapmanifestschema/element-uap17-updatewhileinuse), 2026-06-17). Windows Terminal, Notepad and PowerShell have it. It also holds for a frozen program (6797). One report that Windows 11 25H2 ignores it ([410](https://github.com/MicrosoftDocs/winrt-related/issues/410), 2026-02-10), later ones that 25H2 (6797) and 26H2 (28272) do hold the update | **Chosen. Seen**: an update and both kinds of a forced one were refused (`0x80073D02`), and the same Sukrara went on |
| Can it wait for ever? | Yes. Terminal's makers: the Store "will no longer install updates to Terminal while any part of it is running", the ones a person asks for too ([18866](https://github.com/microsoft/terminal/issues/18866), 2025-05-07). When it goes in after the app has closed: nobody says; asked of Microsoft in 6797, unanswered | **Seen**: with Sukrara closed it didn't go in by itself within 51 s, and at once when it was asked for again. The panel says that one waits, closes Sukrara for it and opens the Store's page |
| How the app knows of one | `StoreContext.GetAppAndOptionalStorePackageUpdatesAsync`: every 30 minutes, ten times a day at most, up to some hours after the publication ([Microsoft](https://learn.microsoft.com/en-us/uwp/api/windows.services.store.storecontext.getappandoptionalstorepackageupdatesasync), 2026-10-21) | Asked once a day |
| Scheduled notifications after an update | No page says whether they stay | **Seen**: they stay, over two updates in a row, and come at their moment. The notice stands on it |

**Decided** (2026-12-25):

1. **The Store never closes a Sukrara that watches**: `defer`.
2. **The Store's version is for Windows 11 24H2 and later** (`MinVersion` 10.0.26100). On an older one `defer` does nothing, and the row about standby would leave
   somebody without alerts and without a word. Those have the website's version; widgets need Windows 11 anyway.
3. **An update is the person's, as in the website's version.** `StoreUpdater` asks the Store once a day; the panel says *Sukrara 0.2.0 is available*. *Close and
   update* (not while an alert is up) opens Sukrara's page in the Store, leaves the notice for five minutes later, ends the widgets' program and quits. In the Store
   the person presses *Update* and then *Open*. The notice then has **Open Sukrara** and **Open the Store**, and goes once the new version watches.
4. **If Windows closes it all the same**, it leaves the same notice before it goes, and Windows may open it again (`RegisterApplicationRestart`).
5. **One that matters** is said by Windows too, from the mark in our feed ([above](#an-update-that-matters)), not from the Store's.

**Left out**: installing from inside Sukrara (`RequestDownloadAndInstallStorePackageUpdatesAsync`). With `defer` it is refused while Sukrara runs, so a helper outside the
package would have to close it, wait and open it again: other projects wrote one ([FaifoCode](https://github.com/ketvietlab/faifocode/pull/1171),
[Chudware](https://github.com/Chudware-Foundation/Chudware/pull/774)), and none has seen it work with a real update of the Store.

### What a package changes for the rest of the app

All of it is written and has its tests. What was seen of it in an installed package is in [the table below](#with-the-first-installed-package-before-anything-else); as long as
something was left there, the release script refused a release; nothing is any more ([what was seen](#what-had-to-be-seen-before-the-first-upload)).

| | Why it is another way | What Sukrara does |
|---|---|---|
| **Alerts** | A package's name, icon and what a click starts come from its manifest. Told them by the program, the Windows App SDK refuses ([its code](https://github.com/microsoft/WindowsAppSDK/blob/main/dev/AppNotifications/AppNotificationManager.cpp): `E_ILLEGAL_METHOD_CALL`), so as it was **it would have alerted nobody** | `toastNotificationActivation` and a COM class in the manifest; `NotificationActivator` tells neither. *Do not disturb* and the person's switches are read under the package's own name, `MauriciAbad.Sukrara_0sjvswt6g0p1r!Sukrara` |
| **Start with Windows** | What a package writes to the registry [only it reads](https://learn.microsoft.com/en-us/windows/msix/desktop/desktop-to-uwp-behind-the-scenes) (2026-10-12) | The package's [startup task](https://learn.microsoft.com/en-us/uwp/api/windows.applicationmodel.startuptask) (`PackageStartup`), off until the person turns it on. Turned off in the Task Manager, no program can turn it on: the switch is off, says so and opens that page. **It opens late**, [below](#after-a-restart) |
| **Its data** | Windows shows a package the real `AppData`, lets it change the files that are there and keeps the new ones elsewhere (the page of the row above). A database of the website's version would be changed in one place and have its journal in another | A folder of its own, named outright: `%LOCALAPPDATA%\Packages\<family>\LocalCache\Sukrara`. [The one Windows doesn't back up to the cloud](https://learn.microsoft.com/en-us/uwp/api/windows.storage.applicationdata.localcachefolder) (2026-10-21). **Windows deletes it with the app, and doesn't ask** |
| **Camera, Bluetooth** | Windows refuses both to a package that doesn't name them | `webcam`, `bluetooth` in the manifest. The Store's page lists them |
| **Links, the taskbar button's list** | The manifest's; Windows doesn't let others start a package's program by its path | `sukrara:` in the manifest; the list through Windows' `JumpList` |
| **The icon behind the ^** | Windows keeps that choice for each path, and a package's has the version in it (seen on this PC with WhatsApp: 21 entries, one a version) | After each update the icon is behind the ^ again. The glucose on the taskbar isn't concerned; with *Only the icon* the panel's tip says it |

**Both versions on one PC** (`SingleInstance`, `OtherVersion`). One runs at a time: whichever has the mutex watches, so there are never two, nor none because each counts
on the other. On the Mac one version replaces the other and begins anew; here both can be there, so:

- **Opened by hand while the other runs**, it asks *Use this Sukrara from now on?* Yes: the other quits in order and no longer starts with Windows, its history,
  settings and sign-ins come along, and this one starts with Windows if that one did. No: the other one's window opens.
- **Opened for the first time where the other was used**, it asks *Bring your history along?*
- What comes is a copy, whole or not at all. It takes the place of what this version had from before: what was used last is what a person expects. (Where that isn't certain, it is asked: below.)
  Only the CareLink sign-in can't be in both, since a key used twice ends it (docs/51): once it has come over, its file in the one that was left is emptied, also at the next start where the PC went off in between. Not deleted:
  without a file that one would take it that nobody is signed in and miss no readings, and a 0.1.0 that still starts with Windows would be silent. As it is, it says that the sign-in is lost, and *No data* rings. An empty one never takes the place of a good one.
  A first copy that the PC's end cut short is made at the next start, without asking: nobody may be there. A later one: what this version had is put back, and it says that it isn't the one used last, as below.
- **Both start with Windows**: the one used last watches, whichever Windows started first, if it has a source. (One that was only opened once would take the place of the one that alerts, and nobody
  would.) Nobody is asked, no window opens, and nothing comes over: what it has is the newer.
- **The older one is opened while neither runs.** Alone it would show an older history and alert by older settings, a *Mute all* for good too, and nobody would know (`OtherVersion.WhenAlone`):

  | | The website's | The Store's |
  |---|---|---|
  | **A person opened it** | *Replace this one's history?* The place is theirs before they answer: the other one, which Windows may start while the question stands there, doesn't undo it | the same |
  | **Windows, or another program** | It starts the Store's and gives its place up once that one is there; until then it monitors. After five minutes without it, *This isn't the Sukrara you used last* | It monitors, and says the same: at once where the website's doesn't start with Windows, else after five minutes. What a package starts carries the package's identity, so it can't start the website's |

  Windows starts the website's first and the Store's up to minutes later, or never where only the website's starts with it: so the website's doesn't wait for it.
  While it stands in like this, its own run doesn't count as use (`Data\not-used-since.txt`), and its box asks *Go on with this one from now on?*, with *No* chosen: until somebody says yes, each start does the same again. The box says what isn't as they expect:
  all its alerts muted, MiniMed to be signed in again, the other one uninstalled with its history still there. The website's version leaves that when it is uninstalled, and the Store's is then the only way to it: whoever opens the Store's is asked once whose
  history it goes on with, also after a yes to the box.
- **Who opened it** the Store's version is told by Windows (the startup task). The website's sees it in how it was started: a shortcut's path stands in its `STARTUPINFO`
  ([`STARTF_TITLEISLINKNAME`](https://learn.microsoft.com/en-us/windows/win32/api/processthreadsapi/ns-processthreadsapi-startupinfow), 2026-12-26). Looked at on the owner's PC that day: with it, what the Start menu, a shortcut and the taskbar
  start; without it, what the `Run` key and the .exe itself do. A link, a clicked notification and the installer's first start (`VELOPACK_FIRSTRUN`) count as a person's too. What the restart helper opens after a crash doesn't: it is seen by its parent process. **Discarded**: an argument in the `Run` key (`--at-sign-in`, in 0.1.4 on a PC with both). 0.1.0 and 0.1.1 refuse to start with one, so whoever went back to them with their
  installer would have had nobody watching after the next sign-in; and one that hadn't run since the Store's came had none, and would have watched alone with the older history. The next version takes it out again (`RunKey.Renew`).
- **Each was used without the other**: a third question, *Replace this one's history?*, with *No* chosen, while the other one still watches. Until 2026-12-26 a yes to the first question put the older history
  over the newer one, which was deleted.
- **What the other one left with Windows** goes once this one watches, and not before: *Sukrara may have stopped* of one that was ended by force was still coming 20 minutes later, with the other one
  watching. The website's version takes the Store's away (seen 2026-12-26: 4.7 s after it was opened). **Windows doesn't let a package take the website's** (seen the same night: it still waited a minute later): [the reference](https://learn.microsoft.com/en-us/uwp/api/windows.ui.notifications.toastnotificationmanager.createtoastnotifier)
  (2026-10-21) wants an app of the same package, and [Microsoft's own account of programs that became packages](https://learn.microsoft.com/en-us/archive/blogs/tiles_and_toasts/how-to-ensure-your-toast-notifications-continue-to-work-when-converting-your-win32-app-into-a-windows-store-app-using-project-centennial)
  (of 2016) has Windows take any name from one. **Left so**: it takes the website's version ended by force and the Store's opened after it, both on one PC, and then one *Sukrara may have stopped* comes that isn't true, once. A program outside the package for that alone would be more to go wrong than it cures.
- **The older history goes with a yes**, and the question says so where this one has one: *…come along and take the place of this one's*. It is asked apart (*Replace this one's history?*, with *No* chosen) unless the other one has all of it:
  each writes down the last line of the other's log when that one's data came over (`Data\came-over.txt`), and as long as it is still the last, nothing is there that isn't here. Which one was used last doesn't say it: somebody may have used each for weeks
  without the other, or logged insulin in the one that stood in for five minutes. The price: after any run of the older one it asks, also where nothing was logged in it.
- **Whoever is asked has chosen**: the one they opened is the one used last from that moment, so neither the other's start with Windows a minute later nor its restart after a crash takes the place again. One that is opened again
  after its own crash monitors first, and asks afterwards: at night nobody would answer. 0.1.4 reads the time of use as "all of mine is in that one": it is told a time only where that is so, else none, and asks before anything of its own goes.
- **The other one started with Windows and this one isn't let**: a box says *Sukrara won't start with Windows*, since from then on neither does, and what to do: turn it on, or, where whoever manages the PC forbids it, open it after each restart.
- **Known, and left for later**: for some seconds of the change neither starts with Windows. A last use in the future (the PC's clock was wrong) counts as the last. The website's .exe itself, opened without its shortcut while it runs and with both installed, opens no window.
  Whether a package can start the website's outside its identity (`PROC_THREAD_ATTRIBUTE_DESKTOP_APP_POLICY`) nobody has tried.
- **A *Mute all* for good comes along**, and nothing says so apart: it is the one of the version they come from, and the panel shows it here as it did there. *(Asked for by a reader; left out: one more box, for what the
  person set and sees.)*
- **The website's 0.1.0 knows of no other version**: it is out before the Store's. It hears no wish for its place, so it is closed as from its own menu, and it goes on starting with Windows until it is
  updated or uninstalled. The question says so. Without this, Sukrara would have said of one that works that it isn't responding, at every sign-in, and ended it by force.
  It says nothing of when it was used, so at a sign-in the Store's takes its place even where the person had gone back to it. **Left so**: it takes a 0.1.0 that was never updated and both starting with Windows.
  Updated, it knows. So the version after 0.1.4 should come before the Store's is public.
- Settings › General says that the other is installed too and which version it is, with *Installed apps…*: Windows' list has two Sukrara, told apart by that number, and with the Store's its history goes.

### With the first installed package, before anything else

A PC with Windows' developer mode on, the package registered from a folder (`Add-AppxPackage -Register`, unsigned), several builds one version up each, one of them without `UpdateWhileInUse`.
`-ForceApplicationShutdown` closes a running app as the Store does; that the Store does nothing else is **not confirmed**. In this order: each decides whether the next is worth trying.

**A build of its own for it, where somebody uses Sukrara on that PC.** Nothing moves a release's names: the package would find that person's history and ask to bring it along, take their
Sukrara's place, or show a made-up glucose beside theirs. So the trial's build has a package name, a data folder, a notification name, a `Run` value and a link scheme of its own, and theirs stays
open the whole time. It puts no glucose on the taskbar, where theirs is; everything it shows says that it is made up; and it is silent in itself (muting the PC would mute their alarms too).
Its logic is a test build, which asks only servers of that PC. The rest is the Store's: the manifest, the programs, the code.
Started from a terminal of Windows' own: inside another package's app (Claude's), Windows keeps what is written to `AppData` and the registry for that app, and no Sukrara finds it.

| | What | How it is seen | Wanted | Seen, build 26300, 2026-12-25 and 26 |
|---|---|---|---|---|
| a | **A scheduled notification outlives an update** | Silent ones scheduled under the package's name before two updates, and one after them as the control; Windows' list of those that wait after each, and of those that came. No Sukrara, nothing on the screen | All come. If only the control does, the notice needs another way (a background task of the package that Windows starts after an update, [`ServicingComplete`](https://learn.microsoft.com/en-us/uwp/api/windows.applicationmodel.background.systemtriggertype), or at a time), and **the Store's version waits** | **Yes.** Three scheduled before one or two updates and the control all came at their moment; those already in the list stayed there |
| b | **Start with Windows after an update** | `StartupTask.State` asked from inside the package, and Windows' own key, before and after two updates; the same after the person's *off* on Windows' page | On stays on, the person's *off* stays off | **On stays on**, over two updates, and **after a restart Windows starts the updated version**, 171 s after the sign-in ([below](#after-a-restart)). Given its place up, Sukrara turned it off. Left: the person's *off* |
| c | **`UpdateWhileInUse` = `defer` holds with Sukrara running** | An update, a forced one of each kind, with Sukrara watching: the same process, the same version, event 638 of `AppXDeploymentServer/Operational` with its last value true. Then with the widgets' program alone, and after its window was closed. Then a version without `defer`: what Sukrara hears, whether the notice is left, whether and when Windows opens it again, and that the notice goes once it watches | Refused as long as one of its programs runs. Without `defer`: the notice, always | **It holds**: a plain update and both kinds of a forced one were refused (`0x80073D02`; event 638's last value was true for the forced ones, false for the plain one). The widgets' program counts as in use too, and ends when Sukrara closes its window. With Sukrara closed the update that waited didn't go in by itself within 51 s, but at once when asked. **Without `defer`** Windows closed it and had it open again 2 s after the update began. The first time **the notice was missing**: Windows had refused the call (`0x8001010D`, above). Cured, it was there, for five minutes later; Sukrara watched after 5 s, and the notice went. **All of c is seen** |
| d | **Notifications** | A very low with its picture, *Mute* with a length, the ×, a click with Sukrara closed, *It may have stopped* with Sukrara ended, the update that matters, a crash (open again, still the package's). **By day, with somebody there:** sounds, *Do not disturb*, a real click, the question of (e) as the message box it is | As the website's version | A very low came to the screen 0.6 s after it was posted, in *Do not disturb*, silent, with its picture, the list of lengths and the button. *Mute* for 30 min, told to Sukrara as Windows tells it, was answered (*Bajas silenciadas · Hasta las 3:32*) and the alert went. *It may have stopped* waited after Sukrara was ended by force; a click with it closed opened it from the package, and it watched again; the update that matters was said, with the words for a Store that has none. Left: a crash (the step's own slip, cured), whether the logic ends with a Sukrara ended by force (the step looks now), and what is for the day: the sound, the buttons and the × by hand |
| e | **From one version to the other and back** | Two made-up histories, never a real one; who runs a logic, looked at five times a second from outside; every row, setting and sign-in compared; the answer *No*; both started as at a sign-in; ended by force | Nothing lost, never two that watch, never none for longer than a start takes | **All of it as wanted** (38dd1672c). To the Store's and back: it asked, and the other went on meanwhile; never both in 19 and 18 looks, nobody for 1 s; every row, setting and sign-in came along, also what was new on the way back; the start with Windows went from one to the other. *No* kept the one that ran, without a gap. Both started as at a sign-in: the one used last, without a question. Ended by force, its notice waited, **and went on waiting with the other one watching**: cured since, and with it what the restart showed. Once more over the cures (04:13 to 04:22): all as wanted, but for the website's notice, which a package can't take away (above) |
| i | **The older one opened while neither runs**, after two readers' findings (2026-12-26, f9c9f2384) | The same two persons; opened as Windows does, by a shortcut, by the other version; e once more after it | Never the older one without a word, nothing replaced without asking | **As wanted**, both ways. Started by Windows, the website's had the Store's in its place after 5 s, asking nobody. By a shortcut it asked first, and *No* kept its own. One without a source took no place. The CareLink file: 9 bytes in one, 0 in the other. Whoever opened the newer one as the box says was asked twice before anything went. In e: nobody watched for 2 s at most, never two at once. The settings row: *la versión 1.1.3.0 en la lista de Windows*. **Once more with 1e23380c6**, after a second reader's seven points: the Store's started while the question stood there, and left; the packaged one crashed (0xC0000005) with the website's used later, and 2 s after was open again as the package's, with its data, monitoring, its box after that; e whole, both ways and at a sign-in, 54 of 55 as wanted (the other is the notice that a package can't take away) |
| f | **The widgets on the real board** | Added from the board's own list; how fast the glucose replaces *Getting your glucose…*; a new reading with the board open; `Sukrara.Widget.exe` ended with the board open: what stays, for how long; the board closed and opened: which card shows first | The resting card has no number. (QA.md Q39 has the rest) | The first night **the board didn't have it in its list**, though Windows' own catalogue of such apps (`AppExtensionCatalog`) did. **After a restart it does**: the board's programs had run since 22 December, before the package and before developer mode. Added from the list, its card was there with the glucose 6.4 s later, and 75 s after a new reading it showed that. UI Automation can't read a card on this build, so both were read in pictures. Left, with somebody there: `Sukrara.Widget.exe` ended with the board open, and the board closed and opened (`f-widgets.ps1 -Whole` takes the pictures) |

**Known of b without a restart** (this PC, Windows 11 26300, 2026-12-25): Windows keeps the state in `HKCU\Software\Classes\Local Settings\Software\Microsoft\Windows\CurrentVersion\AppModel\SystemAppData\<family>\<task>`,
under the package's family, which has no version in it. WhatsApp and Spotify, which this PC's deployment log shows updated in December, are on there (`State` 2), and so was the trial's own after both updates. No page of Microsoft's says so.

#### After a restart

2026-12-26, that PC, both of the trial's versions set to start with Windows, the Store's used last and updated once. From Windows' own logs (`Shell-Core/Operational` 9705 to 9708 and 62408, 62409; `AppModel-Runtime/Admin` 201):

| | After the sign-in (01:52:38) |
|---|---|
| Windows begins with the `Run` key's programs, one after the other | 35 s |
| the owner's own Sukrara, the website's | 62 s |
| the trial's website version: it opens, and watches | 72 s, 81 s |
| the `Run` key is through. Now the packages' programs, **one after the other, each only once the one before is up, 30 s at most each**: six others, two of which took those 30 s | 86 s |
| **the Store's**, the seventh, in its updated version. It was used last, so it asks for the place | **171 s** |
| the website's has turned its start with Windows off, as it does before it quits | by 176 s |

- **Never both, never none**: the script stopped looking 4 s after the Store's had come, and closed both. Step e did it again over the cure (2026-12-26, 04:20): the website's starts the Store's, nobody is asked, it watches 6 s
  later with all it had, nobody watched for 3 s, and Windows' own start of it a minute later changes nothing.
- For 100 s the older one watched, by its own settings and with its own history. A person would have seen that history, and may have been alerted by a level they had changed since. Whoever opened the
  Store's by hand in that time would have been asked, and with a yes the older history had taken the newer one's place. Both are cured ([above](#what-a-package-changes-for-the-rest-of-the-app)).
- **The Store's version alone opens as late**: nearly three minutes here, more on a PC with more such apps. No page of Microsoft's says how long, and nothing in the manifest asks for an earlier turn. The
  website says *about a minute*, which is so for its own version; the listing says *some minutes*. Once the Store's is out, `/windows/` › *What it can't do* has to say both.

**The board's list.** The manifest was laid beside [Microsoft's page](https://learn.microsoft.com/en-us/windows/apps/develop/widgets/widget-provider-manifest) (2026-10-27) and beside the one of Windows' own clock
(11.2610.8.0, on that PC), whose widgets are in the list: nothing in ours was wrong by the page. What differed is the clock's way now: the name is a resource, and a `LightMode` stands beside the
`DarkMode`. Neither package has the folder `Public` that both name. Microsoft's walkthrough [wants developer mode on](https://learn.microsoft.com/en-us/windows/apps/develop/widgets/implement-widget-provider-cs)
(2026-12-03) and says nothing of a board that runs already.

**Windows' question about important notifications.** *Let Sukrara through* (Settings › Alerts › *Do not disturb*; off until the person turns it on; Windows 11) makes the alerts that aren't like an alarm
*important* ones (`scenario="urgent"`). At the first one of an app, Windows asks in a second notification under it, *¿Permitir notificaciones importantes de …?*, with *Permitir* and *Ahora no*, and it stays on
the screen until somebody closes it (seen twice with the trial's name, 2026-12-26). Ten seconds after it came, with nobody having pressed *Permitir*, Windows' own setting for that name said no
(`AllowUrgentNotifications` 0). In 0.1.0 it would come with the first low, high or *No data*, maybe days later and at night, and that alert would wait. So now:

- **turning the switch on brings the question at once**, by a notification without a sound that says what it is for (seen in a package, 2026-12-26, 16:05:47; allowed at 16:05:50);
- until *Permitir* is pressed, the page says that only alerts like an alarm come;
- very low, extremely high and whatever else rings like an alarm never ask, and come anyway.

Not known: whether the question comes with *Do not disturb* off.

Then, by hand: `sukrara:` with both installed; the camera, Bluetooth, MiniMed's sign-in page, the taskbar button's list; Narrator on a widget and a click on
one; whether the board starts the widgets' program again after its window was closed for an update.

Only the Store itself shows the rest: that it finds the update, its version, and *Update* after *Close and update*. So the first submission goes to a
[private audience](https://learn.microsoft.com/en-us/windows/apps/publish/publish-your-app/msix/visibility-options), and a second one updates it.
**A product that was once public can't be private afterwards** (2026-08-28).

### What had to be seen before the first upload

All of it was, in an installed package on the owner's PC (Windows 11, 26300), so the release script holds nothing back any more:

- **An update while Sukrara watches**: it waited, a plain one and both forced ones (c, 2026-12-25, `0x80073D02`); one without `defer` left the notice, and the notice went once Sukrara watched (c, 2026-12-26, 03:01:30 and 03:01:36).
- **The logic**: it ran from the package's own folder (d, 03:01:45), wrote its history there, with nothing lost over three changes (e, 03:04 to 03:10), and nothing of it ran after a quit (c, 03:01:37).
- **An alert's sound, its button and its ×, by the owner's own hand** (2026-12-26, 16:03 to 16:13, a build that sounds, *Do not disturb* on): *Send test alert* for a very low rang until it was stopped, once by
  *Stop* and once by the ×. *Mute* wasn't pressed by a hand: Windows tells both buttons the same way, and *Mute* was answered when told so (d).
- **Start with Windows turned off in the Task Manager** (the same afternoon, the owner): the switch went off, and on again once it was on there. Looked at once more with Windows' own page: *It's switched off in Windows'
  startup apps. Switch Sukrara on there.*
- **Windows' question about important notifications** (the owner, 16:05): it came as *Let Sukrara through* was turned on, and the yes was with Windows 3 s later.

### The day it is public

**It has been public since 27 December 2026** (1.1.6.0; private audience from the evening before). The website, the privacy policy and the list of features say so since that day; the greyed
widget rows and the change file come with the next version of Windows (#445).

Until then nothing speaks of it as if people could get it. That day, in one change:

- `IN_THE_MICROSOFT_STORE` in `website/src/lib/windows.ts`: the website's pages have their words ready behind it;
- the privacy policy's *(in preparation, nobody can get it yet)*, in both languages;
- the greyed widget rows of the website's version (*…, which isn't there yet*, `PlaceSettings.cs`), with its next release;
- a change file for the widgets, and the lines `glance.widgets` and `app.store` of `contracts/features/features.json`.

### What goes to the Store

`windows-release.py package --logic <zip>` makes one `Sukrara-<version>.msixupload` with both processors, unsigned: [the Store signs it](https://learn.microsoft.com/en-us/windows/apps/publish/publish-your-app/msix/app-package-requirements)
(2026-08-24). The same page wants a version that doesn't begin with 0 and whose fourth number is 0, so Sukrara 0.1.0 is **1.1.0.0** there, and 1.0.0 will be 2.0.0.0. Sukrara
itself says its own. The texts, the reason for `runFullTrust` and the notes for the reviewer are in [apps/windows/store](../apps/windows/store/SUBMISSION.md).

## The words for the download page

> **Download Sukrara for Windows** · Windows 10 (1809) or 11
>
> **Windows will warn you.** Sukrara is made by one person and isn't signed with a paid certificate, so Windows doesn't know who
> made it. It says *Windows protected your PC*. To install it, press *More info*, check that the name is `Sukrara-…-Setup.exe`, and
> then *Run anyway*. On some PCs *Smart App Control* blocks it with no such button: Sukrara can't be installed there. We don't
> recommend turning that protection off.
>
> That warning is there for a reason. Go past it only for a file you took from this page, and only after comparing it:
> open PowerShell in your Downloads folder, write `Get-FileHash .\Sukrara-…-Setup.exe`, and compare all of what it answers with
> the checksum here. If one character is different, delete the file. Updates after that are checked by Sukrara itself.
>
> **Going back to the version before** (`#back`). If an update doesn't open, press *Go back* in the notice, or install the
> version before from here. If Go back does nothing, install Sukrara again: your data is still there. Check your alerts first.
> Until then this PC gives none: keep your phone's on. If the newer one stores your history another way, you see it as it was
> before the update; what came since is kept, and the newer version shows it again. Some settings can be their defaults again,
> and you may have to sign in or follow again.

> **Descargar Sukrara para Windows** · Windows 10 (1809) u 11
>
> **Windows te avisará.** Sukrara la hace una sola persona y no está firmada con un certificado de pago, así que Windows no sabe
> quién la ha hecho. Dice *Windows protegió su PC*. Para instalarla, pulsa *Más información*, comprueba que el nombre es
> `Sukrara-…-Setup.exe` y luego *Ejecutar de todas formas*. En algunos PC, *Control inteligente de aplicaciones* la bloquea sin ese
> botón: allí Sukrara no se puede instalar. No recomendamos desactivar esa protección.
>
> Ese aviso está por algo. Sáltatelo solo con un archivo descargado de esta página, y solo después de compararlo: abre PowerShell
> en tu carpeta Descargas, escribe `Get-FileHash .\Sukrara-…-Setup.exe` y compara todo lo que responde con la suma de comprobación
> de aquí. Si cambia un solo carácter, elimina el archivo. Las actualizaciones siguientes las comprueba la propia Sukrara.
>
> **Volver a la versión anterior** (`#back`). Si una actualización no se abre, pulsa *Volver a la anterior* en el aviso, o
> instala desde aquí la versión anterior. Si Volver a la anterior no hace nada, vuelve a instalar Sukrara: tus datos siguen ahí.
> Revisa primero tus alertas. Hasta entonces este PC no da ninguna: deja activadas las de tu móvil. Si la nueva guarda tu
> historial de otra forma, lo ves como estaba antes de la actualización; lo que llegó después se conserva, y la versión nueva lo
> vuelve a mostrar. Algunos ajustes pueden volver a su valor inicial, y quizá tengas que volver a iniciar sesión o a seguir a
> alguien.

## For the owner

1. **The update key** is made (2026-12-25, on the owner's Mac, keychain account `sukrara-windows`); its public half is in `UpdateKey.cs`. The owner
   keeps a copy of it outside that Mac, and it is the one the app has (`windows-release.py key`, 2026-12-25). Whoever has the other half can
   change every installed Sukrara.
2. **The licence's permission** for Microsoft's WinUI parts (GPL-3.0, section 7): the owner said yes, 2026-12-25. It is
   [LICENSE-EXCEPTION.md](../apps/windows/LICENSE-EXCEPTION.md); whoever knows such things may still look at it. The words are
   the GNU project's own model ([its FAQ](https://www.gnu.org/licenses/gpl-faq.html#GPLIncompatibleLibs), kept by
   [SPDX](https://spdx.org/licenses/GPL-3.0-linking-exception.html)), named in the README and in what the app
   installs (About › Licences). Only for our own work: so
   Juggluco's launcher icon isn't in the Windows app, which has a sign of its own.
3. **The Microsoft Store account** is open and the name *Sukrara* is kept (2026-12-25), for three months unless something is submitted. Its identity is in
   `Package.appxmanifest`; the Store ID is `9PN0TSV57CZR`. What is left there is in [SUBMISSION.md](../apps/windows/store/SUBMISSION.md).
4. **A PC to try the package on** before the Store: the owner's own, with developer mode on since 2026-12-25. Its one restart is done (2026-12-26); what is left is in [RELEASE.md](../apps/windows/RELEASE.md).

**If a certificate is wanted one day** (prices of 2026-12-24): [Certum, open source](https://shop.certum.eu/open-source-code-signing-on-simplysign.html)
49 € a year; [others](https://learn.microsoft.com/en-us/windows/apps/package-and-deploy/code-signing-options) 150 to 300 $, EV 400 $ or
more and no better; [Azure Artifact Signing](https://learn.microsoft.com/en-us/azure/artifact-signing/quickstart) not for people in Spain;
[SignPath Foundation](https://signpath.org/terms) free on application, for released open source, with its own name as the publisher.
Smart App Control then lets Sukrara run; SmartScreen still asks until enough people have it.

## In Sukrara

**Built** (2026-12-24, no build has a key yet, so none has an updater): the feed, the download, the signature and version check,
the engine with its window and texts, Velopack's part (`VelopackPlace`), the version before and its button (`VersionBefore`), the
notice, what an uninstall takes away (`InstallHooks`: the start with Windows, the button, every notice of Sukrara's), THE list of
Sukrara's programs that have to end before a swap (`OwnPrograms`; a Kotlin core adds its own), and the release script. 60 tests,
the feed's against a server on the PC itself, and 17 of the script.

**Tried on a PC** (Windows 11, x64), in a folder of its own, offline, installing and registering nothing: an update from 0.1.0 to
0.2.0 waited while Sukrara ran, went in place when it ended, and opened; *Go back*'s command put 0.1.0 back with 0.2.0 still running.
With the logic and its Java in it (GitHub's trial of 2026-12-25, 3 minutes): x64 144 MB to update and 152 MB to install, arm64 142 and 148;
487 files, 286 MB on the disk (x64). Without it they were 88 and 96, 86 and 92.

**Tried with real installs** (2026-12-25, a feed on the PC and a key made for the trial): what [RELEASE.md](../apps/windows/RELEASE.md) says of the
installer and of an update; the way back by its address, from a version that ends as it opens.

**Never tried:** *Go back* pressed in a real notice; the notice from Sukrara itself (a build with the logic), its sound, *Do not disturb*, Windows 10; arm64 on an arm64 PC; the signing step; Windows' Spanish words on the download page.

**Smaller:** the folder went from 396 MB to 211 (x64): the Windows App SDK's parts nobody uses, the debug symbols of SkiaSharp and
HarfBuzz (131 MB), WinUI's texts in some 80 languages. No trimming: WinUI and the JSON code find types by name.

**Known, and left:** a sensor that warms up with no reading yet counts as *not watching*, so the notice comes although its source
answers (the model can't say that a source answered). *Go back* and Velopack keep a log in `%LOCALAPPDATA%\velopack`, also after an
uninstall. A page that opens `sukrara-before:` in those minutes could ask the browser to go back; nothing of it gets into the command.

**Left out:** our own starter with an undo (decided above), NetSparkle (its windows are for other kits, its script gives up without a
word), deltas (our source could offer them later), ECDSA (no package needed, but a second key and tool beside the Mac's).
