---
title: Privacy policy
description: What Sukrara keeps on your phone, what it sends where (only when you turn a feature on), and how to delete it. No account, no server, no analytics.
---

*Sukrara for Android (the Google Play build and the GitHub build), Sukrara for Mac (the App Store version and the
GitHub version), Sukrara for Windows, Sukrara for Garmin (the Sukrara Aura watch face, the Sukrara watch app and Sukrara data field, from
the Connect IQ store or GitHub), Sukrara for Pebble (the watch faces Sukrara Hills and Sukrara Tilt, the watch app and the plugin, from
Pebble's store or GitHub), Sukrara for iPhone (private TestFlight beta) and this website. Last changed 2026-12-27; every change is in [the project's history](https://github.com/mauriciabad/sukrara/commits/main/website/src/content/docs/privacy.md).*

**In short:** Sukrara has no account, no server of its own, no analytics, no ads and no crash reporting. Your glucose,
treatments and settings stay on your phone. Something leaves the phone only when you turn on a feature that sends it,
and only to where that feature says: the people you share with (end-to-end encrypted, so no one in between can read
it), or a service you sign in to yourself (LibreView, Tidepool, CareLink, Dexcom Share, your Nightscout site), or, if you choose it
for [the microphone](#microphone), your phone's speech service. The developer receives none of it, only [a report or an idea you send](#reports).

Sukrara is made by Maurici Abad (Spain) as free software
([source code](https://github.com/mauriciabad/sukrara), GPL-3.0-or-later). Questions or requests:
**support-googleplay@a.mauri.app**, or [an issue on GitHub](https://github.com/mauriciabad/sukrara/issues).

## What stays on your phone

- **Glucose readings** from your sensor (or from the person you follow): kept with no time limit, until you uninstall.
- **Treatments** you add (rapid or long insulin units, carbs in grams, a short note) and doses read from an insulin
  pen (with the pen's serial number): kept until you delete them or uninstall.
- <span id="microphone"></span>**What you say to the microphone** of the treatment form (Android). It's off until you turn it on there. It listens only after you tap it,
  and stops by itself. Sukrara keeps neither the sound nor what you said, only the treatment you save. If the form closes by itself
  before you save, for example over the lock screen, the amounts in it wait on the phone for up to 12 hours. With *On this phone*, Android turns your voice
  into words on the phone itself, without the internet. The other choice, your phone's speech service, is in the table below.
- **Your settings**, your profile name and generated picture (shown only to the people you share with), and the
  sensor's pairing.
- **Keys and sign-ins**: the sharing keys, the tokens for LibreView, Tidepool, Nightscout and CareLink when you use
  them, and your LibreView e-mail and password once you sign in to LibreView (so you sign in once for starting sensors
  and the LibreView upload; *Sign out* deletes them), and your Dexcom account while you are signed in to Dexcom Share. These are encrypted with a key in the phone's Android Keystore.
  The e-mail of a LibreView or Tidepool account is kept in Sukrara's own storage so the settings can show which account
  is signed in.
- **MiniMed Mobile's notification**, when MiniMed is your source: Sukrara reads MiniMed Mobile's status notification
  on the phone (the glucose, its arrow, active insulin and the pump's status line) and keeps the readings like any
  others. It also reads the pump's alerts MiniMed Mobile shows; one it doesn't know goes to the
  diagnostic log with its digits hidden, which leaves the phone only if you share it. Every other notification Android
  passes it, of MiniMed Mobile or any other app, is dropped and never logged.
- **Omnipod 5's notifications**, when you choose *Omnipod 5* in Settings › Source › *Choose pump*: Sukrara reads the Omnipod 5 app's
  notifications on the phone (the mode, active insulin and the pump's alarms) and keeps them with your pump's data. One it
  can't read goes to the diagnostic log with its digits hidden. While someone else's glucose shows, nothing of it is kept
  or shared.
- **What plays on your phone**, with *Glucose on the music cover* on (Settings › Android Auto) and only while Android Auto is connected: Sukrara sees
  which music app plays, the title, artist, album, cover and position, and its buttons. It shows them again with your glucose and passes the
  buttons you press on to that app. Android lets an app see this only with notification access; for the music, Sukrara reads no notification.
  What plays is never stored or written to the diagnostic log. Sukrara keeps only that a car was connected once, and the diagnostic log says
  when Android Auto connected and left.
- **Your insulin pump's data**, from any source you connect: active insulin, boluses, automatic doses, modes, alarms and
  what's left in it, kept like your treatments. It goes to the people who follow you as part of sharing (below).
- **History you import** (Share with apps › Import history): a LibreView or CareLink file you choose is read on the
  phone (a copy waits in Sukrara's cache until its import ends) and not kept, only its readings and entries are; the header of a CareLink file (your name, date of birth and
  serial numbers) isn't read. Downloading your last 90 days from CareLink asks CareLink's report service with the
  CareLink sign-in you already have (your patient id, the days asked, the time on your phone) and reads the export it
  makes the same way; only where the import got to (the days done, the counts) is kept until it finishes.
- **A diagnostic log** of what Sukrara did (a reading came, an alert rang), never what a reading said. It never leaves the
  phone unless you send it in a report.
- **A report you are writing** and the pictures you added to it, already covered, until you send it and tap *Done* or
  delete it.
- **What stopped Sukrara** the last times, if it ever crashed: where in the code, the time, the app's version, the phone's
  model and its free space. Never a glucose value or a name. It never leaves the phone unless you send it in a report.

Only Sukrara can read its storage. Android backup and device-to-device transfer are turned off for Sukrara, so none of
it goes to a Google backup. Uninstalling Sukrara, or *Clear storage* in Android's settings for Sukrara, deletes all of
it.

## What leaves your phone, and only when you turn it on

| Feature (where you turn it on) | What is sent | To |
|---|---|---|
| **Sharing with people over the internet** (setup's *Your followers* step or Settings › Sharing; *Over the internet* can be turned off there) | Readings, alerts, treatments and notes, your insulin pump's status, the settings followers mirror, your name and picture: all end-to-end encrypted (NIP-44) to the people you allowed. A backup of your sharing (your followers with their names and pictures, your open invites, the keys) is end-to-end encrypted to your own key, so only your phone (or the one you restore it on) can read it. Your phone publishes them from the moment sharing is set up, so a follower can catch up. | Public Nostr relays (by default nos.lol, relay.primal.net, nostr.mom, relay.snort.social), over encrypted connections. Relays can't read the content. They do see your IP address, Sukrara's version, random public keys (one of them stays the same for as long as you share), the time, size and kind of each message (a live reading, an alert, stored data, a key or invite message) and when it expires, and when someone follows the same stream. |
| **Sharing over Bluetooth** (Settings › Sharing › *Over Bluetooth nearby*, on once you have a follower; *Pair nearby*) | The same encrypted messages the relays get, phone to phone: any device in Bluetooth range that asks receives them, and only your followers can read them. While *Pair nearby* is open (up to 10 minutes), devices in range can also read your name, your picture, a one-time invite code and your relays; you both confirm a 6-digit code before anything is shared. | Devices nearby (your followers' phones and Macs read it) |
| **Invite link or QR code** (Settings › Sharing) | A one-time link, valid 24 hours. Its secret is after the `#`, which browsers never send to this website. Whoever has the link can see your name, picture and relays and ask to follow; you decide with *Allow*. | Whoever you give it to |
| **LibreView sign-in** (setup, a new sensor, Settings › Sensor or Share with apps › LibreView: one account for the app) | Your LibreView e-mail and password, to get your account's receiver ID (for starting Libre 3 sensors). They are kept encrypted on the phone until you sign out, so you sign in once. | Abbott (api.libreview.io) |
| **LibreView upload** (Share with apps › LibreView) | Your LibreView e-mail and password when it signs in (with the account above); then glucose readings with their times (and so your time zone) and trend, insulin, carbs and notes, sensor starts, a random device ID for this install, the current sensor's number (set as the account's active sensor), and the name and date of birth your LibreView account already has. | Abbott (LibreView; its settings from fsll3.freestyleserver.com) |
| **Tidepool upload** (Share with apps › Tidepool) | Your Tidepool e-mail and password at sign-in; then glucose readings with their times and trend, insulin, carbs, notes, your time zone, the sensor's model, Sukrara's version and a random device name. A follower can turn this on for the person they follow: then that person's readings go to the Tidepool account the follower signs in to. *Import history* from Tidepool signs in the same way and only downloads. | Tidepool (api.tidepool.org) |
| **Nightscout upload** (Share with apps › Nightscout) | Glucose readings, insulin, carbs, notes, sensor changes (with the sensor's number), the phone's battery level and whether it is charging, and a random device name. Only to an `https://` address. | Your own Nightscout site |
| **LibreLinkUp as the source** (setup or Settings › Source, phone or Mac) | The LibreLinkUp e-mail and password you sign in with (kept encrypted on the device, the Mac's Keychain, with the token LibreLinkUp gives, until you sign out; never in a backup or export); Sukrara reads the glucose, its trend and the sensor's number and start of the person the account follows. It sends nothing else: while LibreLinkUp is your source, the LibreView upload sends nothing at all. To say when LibreView's maintenance ends and warn before a planned one, Sukrara also reads Abbott's public status page (every 6 hours, every 10 minutes during maintenance, only while LibreLinkUp is your source): nothing of yours is sent, Abbott's status page provider sees your IP address. | Abbott (api.libreview.io and its regional hosts, api-&lt;region&gt;.libreview.io; the status page, status.freestyle.abbott) |
| **Dexcom Share as the source** (setup or Settings › Source, phone or Mac) | The username, email or phone and the password of the Dexcom account you sign in with, and the country you choose, which only decides the server. They are kept encrypted on the device (the Android Keystore, the Mac's Keychain) with the account's and the session's ids, until you sign out (the name of an account Dexcom locked, until the lock is over); never in a backup or export. Sukrara sends them only to Dexcom, straight from your device, with its own name and version and Dexcom's own application id, which Share requires. It reads the glucose, its trend and its time, about every 5 minutes, and uploads nothing to Dexcom. Dexcom's terms don't allow other apps to sign in: it's your account, so you decide. | Dexcom (share2.dexcom.com in the United States, share.dexcom.jp in Japan, shareous1.dexcom.com elsewhere) |
| **MiniMed CareLink** (Settings › Source, phone or Mac: *Add CareLink* beside MiniMed Mobile's notification, or CareLink alone) | You sign in on Medtronic's own page (Chrome's sign-in tab, or a web view cleared afterwards where Chrome can't; the Mac's sign-in sheet): Sukrara never sees your password. It keeps only what CareLink gives back, the tokens with the account's username, role and region (and, for a care partner account, the person picked), encrypted with the Android Keystore or in the Mac's Keychain, never in a backup or export; *Sign out of CareLink* revokes the session at CareLink and deletes them. Every 5 minutes, and once or twice more when MiniMed Mobile shows a change, it asks CareLink for that person's last 24 hours of glucose and trend, the sensor's time left, the manual boluses and meals given on the pump, and the pump's status (active insulin, automatic doses, modes, reservoir, batteries); a care partner account also lists the people it follows. Each request carries the username, the person picked and the app's version; Sukrara uploads nothing to CareLink. | Medtronic (CareLink: clcloud.minimed.eu, carelink.minimed.eu and the sign-in at carelink-login.minimed.eu; .com in the United States) |
| **Medtrum EasyView** (your insulin pump, phone or Mac) | The e-mail and password of the EasyView follower account you sign in with, kept encrypted on the device (the Mac's Keychain) and never in a backup or export. Sukrara reads the names of the people the account follows, to ask you whose pump it is; when it's the person whose glucose you see, it reads that pump every 2 minutes, and until then it asks for nothing more. It uploads nothing. | Medtrum (easyview.medtrum.eu, or easyview.medtrum.fr in France) |
| **Tandem Source** (Import history) | You sign in on Tandem's own page: Sukrara never sees your password and keeps no sign-in. It downloads your pump's log once and uploads nothing. | Tandem (tandemdiabetes.com) |
| **Nightscout as the source** (setup or Settings › Source, phone or Mac) | Your access token (exchanged for a short-lived sign-in) or your API secret (sent only as its SHA-1 hash), kept encrypted on the device; Sukrara reads glucose and treatments from the site and, with *Treatments both ways*, writes the insulin, carbs and notes you log here with a random device name. Only to an `https://` address. Nothing that came from the site is uploaded back to it. | Your own (or the person's) Nightscout site |
| **Your phone's speech service** (the microphone in the treatment form, if you choose the service there instead of *On this phone*) | The sound of your voice, from your tap until it stops listening, and the language. The service turns it into words and gives them to Sukrara; Sukrara sends nothing else. It's the one your phone uses for every app, and the form says its name before you use it. Catalan isn't understood on the phone today, only by Google's. A service that has no access to the internet keeps the sound on the phone, and the form says so. | That service's company, under its own privacy policy: often Google ([its policy](https://policies.google.com/privacy?hl=en)) |
| **Health Connect** (Share with apps › Health Connect) | Your glucose readings (write only; Sukrara reads nothing from Health Connect). They stay in Health Connect if you turn this off; delete them there. | Health Connect, on your phone |
| **Sukrara on your Garmin watch** (Share with apps › Garmin, on whenever Garmin Connect is installed) | To each Sukrara app on your watch (watch faces, the watch app, the data field), only what it shows: each reading and the recent hours (up to 24), the state of your alerts and the one ringing now, your treatments (up to 24 hours) and usual amounts, time in range and the glucose report's numbers, the sensor's dates and the display settings; to the watch app also a key that signs what it sends back. Each app also fetches the same from this phone (127.0.0.1:17582), which opens only while a watch is known to have a Sukrara app: then any app on this phone can read it too, and other watch faces on your watch can read the watch faces' part the same way (read only). Back from the watch app, through Garmin Connect on this phone to Sukrara on it (127.0.0.1): the treatments you log and the mutes you set there, each signed, so no other app can add them. The data field saves your glucose in the activity (on by default, a setting of the field turns it off); your watch syncs it to your Garmin account with the rest of the activity. The switch *Send to Sukrara on your watch* turns all of it off. | Your Garmin watch, through Garmin Connect on this phone; an activity's glucose, with the activity, to your Garmin account |
| **Sukrara on your Pebble** (Share with apps › Pebble, off until you turn it on) | To Sukrara's watch face or app while it is open on the watch, only what it shows: each reading and the recent hours (up to 24), the state of your alerts and the one ringing now, your treatments (up to 24 hours) and usual amounts, time in range and the glucose report's numbers, the sensor's dates and what your pump is doing; to the watch app also a key that signs what it sends back. It goes through the app your watch is paired to on this phone, the Pebble app or Gravel, and only to one whose signature Sukrara knows. Back from the watch app: the treatments you log and the mutes you set there. An alert that comes as a notification is read by that app like any other notification. **Sukrara's plugin**, only once you connect it and say yes in Sukrara: your glucose, its recent hours and your range, to the plugin inside the Pebble app, from this phone itself (127.0.0.1:17583), which answers only to the key you allowed. The plugin gives them to other makers' watch faces: the Pebble app asks you before a face that can send data off the phone gets them; one that can't may show them unasked. | Your Pebble, through the Pebble app or Gravel on this phone; with the plugin, the other makers' watch faces you use |
| **Sukrara in Android Auto** | Opening Sukrara in the car shows passengers your glucose or the glucose of the person you follow, its trend, reading time, graph and metrics. Turn it off in Settings › Android Auto. No internet transfer is needed. | Android Auto on this phone and the car’s centre display |
| **Android Auto** (Settings › Android Auto › *Glucose on the music cover*) | A picture with your glucose (or that of the person you follow), its arrow, the last hours and the metrics you chose, on the cover of what plays. Sukrara gives it to Android Auto on this phone, which shows it on the car's screen: everyone in the car sees it. The screens the car draws itself get the song's own cover, without your glucose. Other apps on this phone with notification access can see that Sukrara shows the song, and the colour of your glucose's range, not the value or the picture with it. Sukrara sends nothing over the internet for this. | Android Auto (Google's app) on this phone, and the car it is connected to |
| **Apps on this phone** (Share with apps: broadcasts, xDrip+ server, Nightscout API) | Each new reading (and the sensor's number) to the apps you pick, one by one. The xDrip+ server lets any app on this phone read the last 24 hours of glucose while it is on; the Nightscout API (readings and treatments) needs its secret, and *Also on this Wi-Fi* serves it unencrypted to devices on your home network. With Juggluco as the source, Sukrara reads it on the phone itself. | Apps on this phone; devices on your Wi-Fi if you allow it |
| **Sensor end in your calendar** (Settings › Sensor end) | An event when the sensor ends, with its number. In Sukrara's own calendar on the phone by default; if you pick one of your accounts' calendars, that account syncs it. | Your calendar |
| **Backup** (Settings › Backup) | Your sharing key, saved as a password in the password manager you choose, or shown as a recovery code protected by your own password. | Your password manager |
| **Export data** (Settings › Export data) | A CSV file of readings and treatments, saved or shared where you choose. | Where you choose |
| **Report a problem**, *Suggest an idea* (Settings › Help and feedback) | Your words, the parts you left on and the pictures you added, in your own email or another app you pick: [Reports you send](#reports). | The developer, or where you share it |
| *Send feedback* | Opens GitHub in your browser; *Send feedback* about an untested sensor fills in your phone model, Android and Sukrara versions and the sensor type. Nothing is sent unless you submit it there. *Send report*, when Sukrara can't read a MiniMed Mobile version, opens the share sheet with Sukrara's and MiniMed Mobile's versions and the names of the checks that failed, never a reading. | GitHub, if you submit it; where you share the report |

All of these are off until you turn them on, except sharing itself: once you set up sharing the relays are used, and
Bluetooth too once someone follows you, because that is how sharing works (Settings › Sharing › *Over the internet*
and *Over Bluetooth nearby* turn them off). Every connection Sukrara makes is encrypted (`https` or `wss`), except the
opt-in ones on your own phone or home network named above.

Sukrara never asks for your location, contacts or files. The microphone is used only after you tap it to say a treatment. Android or macOS asks you about it the
first time; you can take it away in Android's settings for Sukrara › Permissions, or in the Mac's System Settings › Privacy & Security › Microphone, and everything else works the same. The camera is used only to scan an invite QR code,
on the phone. Bluetooth finds the sensor and nearby phones, never your location. Notification access is asked only for
MiniMed Mobile as the source and for Omnipod 5, for the notifications above, and for Android Auto, to see what plays and pass its buttons
on: for the music, Sukrara reads no notification.

**Only in the GitHub build** (not the Google Play build): Sukrara asks GitHub for the list of Sukrara releases once a
day (Settings › About › Updates, on by default) and when About opens, and downloads an update from GitHub when you
install it; GitHub sees your IP address, nothing else is sent.

<span id="reports"></span>

## Reports you send

A report or an idea travels in your own email, or in another app you pick. Sukrara never sends one by itself.

- **What.** Your words, the parts you left on, the pictures you added and your email address. The app shows all of it before
  you send it. The parts never hold a glucose value, an amount of insulin, a name, a serial number or a password; a picture
  shows whatever you don't cover. A report still says something about your health, if only that you use a glucose sensor.
- **Why.** To fix the problem and answer you. You agree by sending it. If you change your mind, write to
  **sukrara-support@a.mauri.app** and it is deleted.
- **Who reads it.** Maurici Abad, Sukrara's developer. AI tools help to read reports: Claude, made by Anthropic. Mail to that
  address travels through Proton, the developer's mail service.
- **How long.** Files, 30 days after the case is closed. Everything, 90 days after the last message.
- **Your rights.** Ask to see, correct or delete it at the same address. You can also complain to the Spanish data protection
  agency ([AEPD](https://www.aepd.es/en)).
- **Under 14.** Ask a parent or guardian to send it.

## The people who follow you

They receive what you share: readings, alerts, sensor start and end, treatments with notes, the settings they mirror,
your name and picture. Their phone or computer keeps the readings with no time limit. If you allow them to add entries,
they can send you treatments and notes. Removing someone stops what they get from then on; what they already received
stays on their device.

## Sukrara for Mac

The Mac app follows a wearer: it connects to the same relays and to the wearer's phone over Bluetooth, and sends your
follow request (with a name, by default the computer's name, and a picture), the encrypted messages that keep the
follow working (requests for new keys and for missed readings) and, if allowed, the entries you add, all end-to-end
encrypted.
*Juggluco on this network*, when you turn it on, reads glucose from Juggluco on your home network: without an address
it looks for it on the home network's private addresses, and it sends a hash of Juggluco's API secret if you set one
(plain http, home network only). The version from GitHub (the dmg or Homebrew) reads the list of updates from this
website (`sukrara.mauri.app/appcast.xml`) once a day and when you choose *Check for Updates…*, and downloads an update
from GitHub; the App Store version does neither (the App Store updates it). It keeps readings with no time limit and
your keys in the Mac's Keychain, on that Mac only; nothing goes to iCloud. It also keeps what stopped it the last
times, if it ever crashed, as on the phone: never a glucose value or a name, and nothing sends it. The camera reads an invite QR code only
while the scanner is open: nothing is recorded or sent. The microphone is open only after you press it in *Add Treatment*, until you stop
speaking, close the window or an alert sounds. The Mac turns your voice into words by itself, with Apple's speech recognition on the device: neither the sound nor the words
are sent to us, to Apple or to anyone, or kept. The first time you use a language, its model may be downloaded from Apple, if you say so.

**AI apps** on that Mac, such as ChatGPT and Claude, can ask Sukrara only after you turn it on (Settings › Assistants) and connect each one. What
one asks for then goes to the company behind it: the glucose now, or why there is none, summaries of up to 90 days with your range and the hours of your night, the insulin and carbs logged in the last 3 days, the name of
the person you follow or of the source, such as Dexcom Share, and that a pump gives insulin by itself, if one does. Never a note or the address of a site. The company keeps it under its own privacy policy: in the chat, and maybe in its memory, which other chats can use. Your settings there say whether it
may be used to train their AI. *Disconnect*, or the switch, ends it at once; what they already have you delete there, the chat and its memories. When the Mac begins to show another person's glucose, it turns itself off. The same questions in Spotlight and Shortcuts are answered on the
Mac, and go nowhere unless you ask through Siri, which Apple may then process, or a shortcut of yours sends them on. Any app on that Mac, AI apps too, can run a shortcut you made and read its answer, even with the switch off.

## Sukrara for Windows

The Windows app follows a wearer: it connects to the same relays and to the wearer's phone over Bluetooth, and sends your
follow request (with a name, by default the computer's name, and a picture), the encrypted messages that keep the follow
working (requests for new keys and for missed readings) and, if allowed, the treatments you add, all end-to-end encrypted.
Where it reads an online source instead, it connects to that service only when you choose it, and sends it what the table
above says. MiniMed's sign-in page is Medtronic's own, in a window that forgets everything when it closes. *Juggluco on this
network* looks for it on the home network's private addresses only when you press *Look for Juggluco*, and sends it a hash of
its API secret if it has one (plain http, home network only). The camera reads an invite QR code only while the scanner is
open: nothing is recorded or sent.

It reads the list of updates from this website (`sukrara.mauri.app/appcast-windows.xml`) once a day, which you can turn off
in Settings › General › Updates, and when you choose *Check for updates…*, and downloads an update from GitHub. Both see your
IP address; nothing else is sent.

Everything it keeps is on that PC, in your Windows account's folder `%LOCALAPPDATA%\Sukrara`: readings with no time limit,
treatments, your settings, the diagnostic log and what stopped it the last times, if it ever crashed. Nothing sends them.
Your keys and sign-ins are encrypted by Windows, so that only your Windows account on that PC can read them. An alert's
notification, with the glucose in it, can also show on the lock screen, as Windows' settings say, and stays in Windows' own list of
notifications until it's cleared. Uninstalling Sukrara
asks whether to delete that folder too; if you keep it, it's there when you install it again.

**The Microsoft Store's version** does the same with three differences. It downloads nothing: once a day, and when you choose *Check for updates…*,
it asks the Microsoft Store on your PC whether there is an update, which Microsoft answers under its own privacy statement. From this website it
reads the same list once a day, and you can't turn that off: only to see whether your version may fail to alert you, so that it can tell you. This
website sees your IP address; nothing else is sent. It keeps everything in its own folder,
`%LOCALAPPDATA%\Packages\MauriciAbad.Sukrara_0sjvswt6g0p1r`, which Windows deletes when you uninstall it, without asking. And it has widgets: if you put one of
them on Windows' Widgets board, Sukrara gives the board a picture of your glucose, the graph and the time of the reading while the board is
open, and takes it back when it closes. The board is Microsoft's.

With both versions on one PC, the one you open can copy the other's readings, settings and sign-ins, once you say yes.

## Sukrara for iPhone

For this invitation-only test, Apple shares your name and email address, usage information, crash logs and feedback you submit through TestFlight with the developer. Keep health information out of feedback and screenshots. To leave, select Sukrara in TestFlight and tap *Stop Testing*.

When you sign in to scan a sensor, Sukrara sends your email address and password to Abbott. It keeps the account ID on this iPhone for later scans. This step does not save your password or turn on LibreView uploads.

A Libre 3 sensor talks only to an app that shows it a certificate. That certificate isn't Sukrara's, so it isn't in
the app: before its first sensor the iPhone downloads it, a public file, from `arweave.net`, or from `turbo-gateway.com` if
the first doesn't answer. It keeps the file and doesn't ask again. The request says nothing of you or your sensor; whoever
runs that address sees your IP address. With any other source it isn't made.

If you invite somebody to follow you (Settings › Sharing), your glucose leaves the iPhone as it leaves Sukrara for Android: end-to-end
encrypted, through the same public relays (the table above, *Sharing with people over the internet*). What goes: readings,
alerts, treatments and notes, your sensor's start and end, how your source is doing, the levels and graph settings followers
can mirror, and the name and drawn picture you choose. Before you allow the first person, and once nobody follows you any more, none of it is
sent; the relays then see only your invites, the list of followers and a backup of it, all encrypted, and your IP address.
The keys, the followers and the links of unused invites are in the iPhone's keychain, for this iPhone only. Only if you say yes, your
sharing key with your name also goes to your iCloud Keychain, so that a new iPhone of yours can bring your followers along: your first
invite asks, with the switch on, and you change it whenever you like in Settings › Backup; off takes it out of there again. Apple encrypts it so that only your own devices can read it.
A recovery code, protected by your password, is made only when you ask for it, and goes where you paste it.

This build does not access Apple Health or read insulin pens over NFC.

Test versions can also send your glucose, insulin, carbs and notes to LibreView (Settings › Share with Apps › LibreView). Signing in for uploads starts sending the data you selected. Turn uploads off there to stop sending without stopping sensor readings. What goes, to Abbott: your LibreView e-mail and password when it signs in; then the glucose of a sensor this
iPhone reads, with its times (and so your time zone) and trend, the sensor's start and number, the insulin, carbs and notes you log, a
device ID made from your e-mail, and the name and date of birth your LibreView account already has. While the Libre app reads your sensor
only the insulin, carbs and notes go, with a random device ID. You choose which of them are sent. Your e-mail and password are in the iPhone's keychain, for this iPhone only,
until you tap *Sign Out*; what LibreView has stays in your account there.

Test versions can also upload to your own Nightscout site and to your Tidepool account (Settings › Share with Apps). Both are off until you
turn them on. What goes, and to whom, is what the table above says of *Nightscout upload* and *Tidepool upload*, with the iPhone's battery for the
phone's. Your token or API secret, Tidepool's sign-in and the account's e-mail are in the iPhone's keychain, for this iPhone only, until you
tap *Remove Nightscout Site* or *Sign Out* (the e-mail stays, so that you can sign in again); your Tidepool password isn't kept. What they got stays there.

## Sukrara for Garmin

The watch face, the watch app and the data field get what they show only from Sukrara for Android on the phone the
watch is paired with, through Garmin Connect (the table above, *Sukrara on your Garmin watch*), and send back only to
it: the treatments you log and the mutes you set in the watch app. They talk to no server, ours or anyone else's, and
have no account, analytics or ads; the developer receives nothing from them.
On the watch they keep the newest data the phone sent (so a restart shows it at once, aging) and, while the phone is
out of reach, what you logged until the phone has it; removing the app from the watch deletes it. The watch face
reads your watch's own data for its fields and your sleep and wake times for night mode: that stays on the watch.
Garmin Connect, the Connect IQ store and your Garmin account are Garmin's, under
[Garmin's privacy policy](https://www.garmin.com/en-US/privacy/connect/policy/); an activity with the data field's
glucose goes to your Garmin account like the rest of the activity (the field's *Record glucose* setting turns that
off).

## Sukrara for Pebble

The watch faces and the watch app get what they show only from Sukrara for Android on the phone the watch is paired with
(the table above, *Sukrara on your Pebble*), and send back only to it. They can't use the internet, and have no account,
analytics or ads; the developer receives nothing from them. On the watch they keep the newest data the phone sent and, while the
phone is out of reach, what you logged until the phone has it; removing them from the watch deletes it. The plugin keeps its key
inside the Pebble app until you disconnect it.
The Pebble app, Pebble's store and a Pebble account are Core Devices', under
[Pebble's privacy policy](https://repebble.com/privacy): with them its maker can know which apps you have on your watch, Sukrara's among them.
Gravel is [another maker's](https://github.com/david-cant-code/pebble-app-degoogled).

## How long things last, and how to delete them

- **On your phone or computer:** readings with no time limit, treatments until you delete them. Delete a treatment and it is
  also deleted for your followers and in LibreView, Tidepool and Nightscout. Uninstall to delete everything, keys
  included; on a PC, delete [Sukrara's folder](#sukrara-for-windows) too. A follower's *Stop following* deletes what they received from you on that device.
- **On the relays:** every message carries an expiry, after which relays delete it: live readings and alerts after 1
  hour, readings history after 7 days, treatments, settings and the follower list after 30 days, the encrypted backup
  of your sharing after 90 days. Sukrara doesn't send separate deletion requests; relays run by others decide how
  they honour expiry.
- **LibreView, Tidepool, Nightscout:** what was uploaded stays in your account there after you sign out; delete it in
  that service.
- **Password manager, calendar, Health Connect, exported files:** they are yours; delete them there.

The developer holds only what you send in a report or an idea ([how long](#reports)); of everything else there is nothing to
delete on our side. Write to the address above if you have a question.

## Children

Sukrara collects nothing by itself from anyone, children included. A parent who sets Sukrara up on a child's phone decides which
of the features above are on.

## This website

sukrara.mauri.app is a static site on GitHub Pages, without analytics or cookies; GitHub serves it and sees your IP
address. Everything it shows, fonts and search included, comes from the site itself: no other service is contacted.
Search runs in your browser, the invite page reads the invite only in your browser, and your browser remembers the
theme you pick and whether you closed the language hint (in its local storage, never sent). The download buttons get
the files from GitHub.

## Not a medical device

Sukrara is not a medical device and does not diagnose, treat, cure or prevent any medical condition. FreeStyle Libre
and LibreView are trademarks of Abbott, Dexcom of Dexcom, Inc., MiniMed and CareLink of Medtronic, Omnipod of Insulet; Sukrara is not
affiliated with or endorsed by any of them.
