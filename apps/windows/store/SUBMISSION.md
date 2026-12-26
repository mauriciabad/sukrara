<!-- Sukrara — https://github.com/mauriciabad/sukrara -->
<!-- Copyright (C) 2026 Maurici Abad -->
<!-- SPDX-License-Identifier: GPL-3.0-or-later -->

# Sukrara in the Microsoft Store: what goes into the form

A draft (2026-12-25, read against the app and the website's page again on 2026-12-26), nothing of it sent. What each field takes was read that day on Microsoft's pages: [the listing](https://learn.microsoft.com/en-us/windows/apps/publish/publish-your-app/msix/add-and-edit-store-listing-info)
(2026-12-18), [the submission's options](https://learn.microsoft.com/en-us/windows/apps/publish/publish-your-app/msix/manage-submission-options) (2026-08-17),
[the policies](https://learn.microsoft.com/en-us/windows/apps/publish/store-policies) 7.20 (in force since 2026-10-22). How the package is made and what has to be
seen before: [docs/66](../../../docs/66-windows-distribution.md#the-package-and-the-widgets-board).

**Uploading, every agreement and every *Submit* are the owner's.** The name is kept for three months from 2026-12-25 unless something is submitted.

## The first time

1. *Pricing and availability* › **Private audience**, with the owner's own Microsoft account in the group. **Not *Public*: that can't be taken back**, and only a private first
   version lets us see what an update by the Store does.
2. Free, all markets, no trial. *Discoverability* as it is.
3. The package: `Sukrara-<version>.msixupload` (if the form refuses it, the two `.msix` beside it, together).
4. Installed from the Store **on a PC with the website's Sukrara**, it asks to take that one's place, and the history, the settings and the sign-ins come along; the website's keeps its own copy. The
   website's 0.1.0 can't turn its own start with Windows off: uninstall it once the Store's watches, or update it first. Then everything of docs/66 "With the first installed package" that a developer's
   installation couldn't show.
5. A second submission with a higher version: does Sukrara say that there is an update, does it stay open until then, does *Close and update* lead there, is it open and watching again?
6. Then *Public*, by a new submission.

## Properties

| Field | What goes in |
|---|---|
| Category | *Health & fitness* (or *Medical*, if the form offers it: the Mac's is that) |
| Privacy policy | `https://sukrara.mauri.app/privacy/` (Spanish: `https://sukrara.mauri.app/es/privacy/`). Policy 10.5.1 asks for it, and for one that names what is read, kept and sent |
| Website, support | `https://sukrara.mauri.app/windows/`; the support address is the owner's to choose |
| Does it access, collect or transmit personal information? | Yes: glucose, treatments and sign-ins, kept on the PC; they go only where the person sends them (policy 10.5.5: health data only for what the app does) |
| Alternate drives or removable storage | Off (Microsoft ticks it): on a drive that is unplugged Sukrara couldn't alert |
| Automatic backups to OneDrive | Off (Microsoft ticks it): glucose, treatments and sign-ins stay on the PC, as the privacy policy says of Android's backup |
| Tested to meet accessibility guidelines | Off until somebody has tried Narrator |
| Minimum hardware | None beyond Windows 11 24H2. Recommended: speakers; Bluetooth LE to follow a phone nearby |
| Age rating | Whatever the questionnaire gives, with medical information in it |

## The listing

The descriptions are [description-en.txt](description-en.txt) and [description-es.txt](description-es.txt), plain text. They begin with what Sukrara needs, as policy 10.2.4 asks of an app
that depends on another. They have no address in them: Microsoft asks for none there. *Not tried yet* says what the website's page says under the same name: each goes from both once somebody has tried it.

| | English | Spanish |
|---|---|---|
| Name | Sukrara | Sukrara |
| Short description (270 characters show) | Your glucose on the Windows taskbar, with alerts for lows and highs. It follows a phone with Sukrara, or reads LibreLinkUp, Dexcom Share, CareLink, Nightscout or Juggluco. Not a medical device. | Tu glucosa en la barra de tareas de Windows, con alertas de bajas y altas. Sigue a un móvil con Sukrara, o lee LibreLinkUp, Dexcom Share, CareLink, Nightscout o Juggluco. No es un producto sanitario. |
| Features (up to 20) | Glucose, arrow and graph on the taskbar · Alerts with your own levels and sounds · Follows someone over the internet or Bluetooth · Insulin, carbs and the insulin pump · Widgets for the Widgets board · Glucose report with CSV export · No account, no ads, free software | Glucosa, flecha y gráfica en la barra de tareas · Alertas con tus niveles y sonidos · Sigue a alguien por internet o Bluetooth · Insulina, hidratos y la bomba de insulina · Widgets para el panel de widgets · Informe de glucosa con exportación a CSV · Sin cuenta, sin anuncios, software libre |
| Search terms | glucose, CGM, diabetes, insulin, blood sugar | glucosa, MCG, diabetes, insulina, azúcar |
| What's new | Empty the first time; later the version's entry of the CHANGELOG, 1500 characters at most | The same in Spanish |

**Pictures**: at least one, better four, PNG of 1366 × 768 or more, made-up data only. The website's (`winPanel`, `winHome`, `winTreatment`, `winReport`), taken again from the version that is sent.

**Never in a listing**: that Sukrara measures glucose, how exact it is, "safe", "approved", "certified", what dose to take; a brand in the name or the search terms. (docs/20
has the reasons, for the Mac.)

## Why `runFullTrust`

The form asks for it, as for every restricted capability. A person reads it:

> Sukrara is a desktop app (WinUI 3 on .NET) that shows a person's glucose and alerts them when it is low or high. It needs runFullTrust for what a confined app can't do:
> - it stays running beside the clock, so that an alert comes at any time: an icon in the notification area and a small window over the taskbar with the current value;
> - it plays an alarm sound until the person answers, and looks at whether the PC is muted, to say so instead of staying silent;
> - it starts its own second process, included in the package (a Java runtime with our code, which connects to the person's glucose source), and starts itself again after a crash;
> - a system-wide keyboard shortcut reads the glucose aloud.
>
> It installs no driver or service, asks for no administrator rights and changes no Windows setting. It starts with Windows only if the person turns that on, by the package's own startup task. The source code is public:
> https://github.com/mauriciabad/sukrara

## Notes for certification

> Hello, and thank you for looking at Sukrara. (Written on <date>.)
>
> Sukrara shows the readings of a glucose sensor that somebody already wears. It reads no sensor itself, and has no account of its own.
>
> WITH MADE-UP READINGS: <what the owner chooses below>.
>
> WITHOUT ANY READINGS you can see all of the app: on the first page press "Set up later". Then:
> - Settings > Alerts > Low > "Send test alert": the notification, its sound and its buttons. "Very low" rings until you press Stop.
> - Report, Treatments and the settings pages open. What needs a source of glucose is greyed, with the reason.
> - The value on the taskbar and the panel say why there is no glucose.
>
> Closing the window leaves Sukrara running beside the clock, because it has to be able to alert. "Quit Sukrara" is in the menu of its icon and at the end of Settings > General.
>
> Widgets: Windows key + W, "+", Sukrara. Without readings they say to open Sukrara.
>
> Updates: the manifest has uap17:UpdateWhileInUse = "defer", so that an update never closes it without the person knowing. Sukrara tells the person that there is one, closes when they say so, and opens its page in the Store.
>
> The webcam is used only to scan an invitation's QR code, Bluetooth only to follow a phone nearby. The camera begins when the person presses the button. Bluetooth looks for the followed person's phone for as long as somebody is followed.

*To check against the version that is sent: every button's name above (all of them are in the app as of 2026-12-26).*

**For the owner: how does the reviewer see a glucose?** Policy 10.3: what can't be tested may be refused.

1. **A Nightscout site with made-up readings**, reachable by anyone, its address and token in the notes (*recommended*: everything can be tried, alerts too). Somebody has to run it for as long as Sukrara
   is in the Store.
2. A video of Sukrara with made-up readings, as for the Mac. Nothing to run; the reviewer sees and can't try.
