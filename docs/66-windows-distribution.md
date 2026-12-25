# 66 — Windows: how you get it, update it and remove it

*2026-12-24 · decision paper · sources: Microsoft's developer pages and policies, the source code of Velopack, NetSparkle and
Inno Setup, the certificate sellers' shops, all read this day · nothing was bought, signed, installed or published · what is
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
- **The way back:** the version before stays on the PC (some 90 MB) until the new one watches. The notice's *Go back* installs
  it with no network and no Sukrara that opens.

## The ways compared

| | 1. Installer + own starter | 1b. Inno Setup + NetSparkle | 2. Velopack (chosen) | 3. MSIX + `.appinstaller` | 4. Microsoft Store |
|---|---|---|---|---|---|
| Without administrator rights | Yes: `PrivilegesRequired=lowest` [never asks](https://jrsoftware.org/ishelp/topic_setup_privilegesrequired.htm) | Yes | Yes, in `%LocalAppData%` | Yes, per person | Yes |
| First download, no certificate | SmartScreen: [*Windows protected your PC*](https://learn.microsoft.com/en-us/windows/apps/package-and-deploy/smartscreen-reputation), *Run anyway* | The same | The same | [Doesn't install](https://learn.microsoft.com/en-us/windows/msix/app-installer/installing-windows10-apps-web): it must be signed by a certificate Windows trusts | No warning: [Microsoft signs it](https://learn.microsoft.com/en-us/windows/apps/package-and-deploy/code-signing-options), free |
| Where an update comes from | Ed25519 over the whole file; version and processor inside it, so an old signed update can't pass for a new one | Ed25519 over the file | Its own: [a checksum in the same feed](https://github.com/velopack/velopack/blob/master/src/lib-rust/src/manager.rs), nothing if the feed is taken over. Ours goes [before it](https://github.com/velopack/velopack/blob/master/src/lib-csharp/Sources/IUpdateSource.cs): as in 1 | The package's certificate | Microsoft's |
| Without alerts during an update | Quit, two renames, start | Quit, every file copied, start | Quit, [unpack](https://github.com/velopack/velopack/blob/master/src/bins/src/commands/apply.rs), two renames, start: 5 to 6 s here, from the old one's end to the new one's start | Windows refuses while the app runs, [unless asked to close it](https://devblogs.microsoft.com/insidemsix/msix-servicing-while-in-use/) | Not confirmed: closes it, or waits |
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

**Going back can lose what is stored here.** Formats aren't migrated, so an older Sukrara over a newer one's files (tested, with
the files there are): settings stay, but one the newer version stores another way is its default again, *without a word*; a
treatment list of a newer format is set aside and starts empty, and the panel says so; mutes are gone; keys stay unless the newer
version locks them another way, and then it asks to sign in or follow again. Nothing is written over: the files are still there.

## The notice

`UpdateNotice` ([its code](../apps/windows/src/Sukrara.App/Alerts/UpdateNotice.cs)): *Sukrara isn't watching your glucose* · *It was
updated and gives no alerts on this PC yet. Open it. If it doesn't open, go back to the version before.* · **Go back** ·
**What to do** (the website). Windows opens both buttons itself. A version that can't alert, or has no source, leaves none.

- **At most how late?** Five minutes after Sukrara quits, with the PC awake: long enough for a slow PC's update. A PC that is off
  or asleep then shows nothing: Windows
  [drops a notice more than 5 minutes late](https://learn.microsoft.com/en-us/windows/apps/develop/notifications/app-notifications/app-notifications-scheduled).
- **With *Do not disturb*?** Microsoft says [banners still show for alarms](https://support.microsoft.com/en-us/windows/notifications-and-do-not-disturb-in-windows-feeca47f-0baf-5680-16f0-8801db1a8466),
  and says nothing of sound. It is sent as an alarm, whose
  [sound repeats until it is answered](https://learn.microsoft.com/en-us/windows/apps/develop/notifications/app-notifications/app-notifications-content).
  Whether an app's alarm counts as one, and is heard, is **not confirmed**. A muted PC is silent for sure.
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

1. **The logic**, built on GitHub from the release commit: a zip a processor (`logic-windows-x64`), with GitHub's own record of the run.
2. **On Windows**, from the same commit: `python tools/release/windows-release.py build --logic <zip>`. It refuses a changed tree and an app
   without a key, builds x64 and arm64, puts the logic in, packs them, and checks every file: no symbols, no made-up data, the version, the
   processor. Of the logic it takes only what `logic\build.json` calls a **release build, clean, of this very commit and of the page's
   version** (docs/67); a test build, which takes made-up readings, never gets in. Its zip's SHA-256 is in `release.json`, to compare with
   GitHub's. Until there is one for arm64, Windows on ARM runs the x64 one, emulated, in its own process.
3. **On the owner's Mac**, with the key: `python3 tools/release/windows-release.py sign <folder>`. It signs with Sparkle's
   `sign_update`, checks the signature with the key the app has, and writes `website/public/appcast-windows.xml`.
4. The GitHub release `windows-v<version>` with every file, then the feed is committed. `build --dry-run` tries step 2 from any tree, also without a logic.

**What this needs from others** (nothing of theirs was touched):

- `tools/release/appcast.py`: `notes()` and `inline()` take the tag and the app's folder as arguments (today's as defaults), and
  join paths with `/` on every computer. Until then the script sets the two constants while it calls them.
- `contracts/apps/apps.json`: the entry `windows` (`APP` in the script, word for word), and then `release.py`: its steps, `build` and `sign`.
- The website: written on the branch `windows-app` (`/windows/` with its part `#back`, and the empty feed: the app opens all three). It says
  *Coming to Windows* until a release has an installer, and then changes by itself; what the app reads is switched on in
  `website/src/lib/windows.ts` as each source works.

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
> **Going back to the version before** (`#back`). If an update doesn't open, press *Go back* in the notice, or install the version
> before from here. It may not understand what the newer one stored: some settings can be their defaults again, the treatment list
> can start empty, and you may have to sign in or follow again. Check your alerts first. Until then this PC gives none: keep your
> phone's on.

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
> **Volver a la versión anterior** (`#back`). Si una actualización no se abre, pulsa *Volver a la anterior* en el aviso, o instala
> desde aquí la versión anterior. Puede que no entienda lo que guardó la nueva: algunos ajustes pueden volver a su valor inicial, la
> lista de tratamientos puede empezar vacía, y quizá tengas que volver a iniciar sesión o a seguir a alguien. Revisa primero tus
> alertas. Hasta entonces este PC no da ninguna: deja activadas las de tu móvil.

## For the owner

1. **The update key** is made (2026-12-25, on the owner's Mac, keychain account `sukrara-windows`); its public half is in `UpdateKey.cs`. Before
   the first release: compare it once with what `generate_keys --account sukrara-windows -p` prints there. Whoever has the other half can change every
   installed Sukrara. *It is the same / it isn't.*
2. **Add a permission to the licence** for Microsoft's WinUI parts (GPL-3.0, section 7), after asking someone who knows? *Yes / no.* The words would
   be the GNU project's own model ([its FAQ](https://www.gnu.org/licenses/gpl-faq.html#GPLIncompatibleLibs), kept by
   [SPDX](https://spdx.org/licenses/GPL-3.0-linking-exception.html)), in a file of its own under `apps/windows`, named in the README and in About ›
   Licences: "Additional permission under GNU GPL version 3 section 7: If you modify this Program, or any covered work, by linking or combining it
   with the Windows App SDK and WinUI (or a modified version of those libraries), containing parts covered by the terms of the Microsoft Software
   License for the Windows App SDK, the licensors of this Program grant you additional permission to convey the resulting work." Only for our own work: so
   Juggluco's launcher icon isn't in the Windows app, which has a sign of its own.
3. **Open a Microsoft Store account** ([free, with an ID and a selfie](https://learn.microsoft.com/en-us/windows/apps/publish/whats-new-individual-developer)) for the version after? *Yes / later.*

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
The release script's dry run made both processors' files: x64 88 MB to update and 96 MB to install, arm64 86 and 92.

**Never tried:** the installer and the uninstaller; *Go back* pressed in a real notice; the notice from Sukrara itself (it can't alert
yet), its sound, *Do not disturb*, Windows 10; arm64 on an arm64 PC; the signing step; Windows' Spanish words on the download page.

**Smaller:** the folder went from 396 MB to 211 (x64): the Windows App SDK's parts nobody uses, the debug symbols of SkiaSharp and
HarfBuzz (131 MB), WinUI's texts in some 80 languages. No trimming: WinUI and the JSON code find types by name.

**Known, and left:** a sensor that warms up with no reading yet counts as *not watching*, so the notice comes although its source
answers (the model can't say that a source answered). *Go back* and Velopack keep a log in `%LOCALAPPDATA%\velopack`, also after an
uninstall. A page that opens `sukrara-before:` in those minutes could ask the browser to go back; nothing of it gets into the command.

**Left out:** our own starter with an undo (decided above), NetSparkle (its windows are for other kits, its script gives up without a
word), deltas (our source could offer them later), ECDSA (no package needed, but a second key and tool beside the Mac's).
