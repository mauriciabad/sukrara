# 51 — MiniMed as a source: the plan

*2026-12-12 · plan for [#216](https://github.com/mauriciabad/sukrara/issues/216) · from the live tests in
[49](49-minimed.md), the pump-user research in [50](50-pump-users.md) (mostly a later round) and the source model of
[44](44-external-sources.md) · a product / UX design and an engineering plan written in parallel, merged here; where
they differed, the choice and why is in Decisions · the owner: "take the recommended decisions … if i dont like some i
will ask to change later"*

## Scope

This round: **glucose from a MiniMed 780G**, offline from MiniMed Mobile's notification on Android and online from
CareLink on both apps, plus what glucose directly needs (sensor life, the pump's arrow, manual boluses and meals
read-only, every state with its exit). Not this round (issues): active insulin on the card, the insulin lane and
automatic doses, pump status, pump alerts, "pump arrow first", which app rings ([Later](#later)).

## Decisions

| # | Decision | Why | Where the two plans differed |
|---|---|---|---|
| D1 | **One source *MiniMed*, two channels**: Android `notification` (offline) + optional `careLink`; Mac and someone else's glucose: `careLink` only. Like *Sukrara on another phone* (relay + nearby in one source) | one pump, one person, one link; the notification gives offline glucose within ~1 min, CareLink exact times, 24 h back, boluses, meals, sensor life. Channels of one source, not #230's fallback between sources | — |
| D2 | **The notification ranks above CareLink; its times snap to the pump's 5-min grid; CareLink fills gaps and never replaces a stored reading** | replacing a reading's time leaves duplicates downstream (followers' relay store, Nightscout identifiers, Health Connect); identical times are idempotent everywhere | the UX design had CareLink's time replace the estimate: dropped for the duplicates |
| D3 | **The pump's arrow is stored as the reading's sensor rate** (0 / ±1.5 / ±2.5 / ±3.5 for 0–3 arrows: Medtronic's 1–2 / 2–3 / >3 bands are Sukrara's ±1 / 2 / 3). THE trend stays computed; *Trend arrow › From the sensor* shows the pump's own. **Since #289** the default *Trend arrow* is *From the pump*: this arrow is THE trend ([50](50-pump-users.md) "In Sukrara" I2) | no change to `contracts/trend` or to what the rate alerts judge this round | the UX design made the pump's arrow THE trend (an alert-rule change needing a scenario): "pump arrow first" is an issue |
| D4 | **CareLink's manual boluses and meals are read-only treatments** (*From your pump*); `AUTOCORRECTION` and `AUTO_BASAL_DELIVERY` are **not imported** (since L1 only `RECOMMENDED` / `MANUAL` are, an unknown `activationType` neither: the automatic-dose guard, [50](50-pump-users.md) "In Sukrara" L1) | a logged rapid dose mutes highs for 60 min; ~26 auto corrections and ~150 microboluses a day would mute them all day (xDrip+ imports every marker: the trap). Manual boluses keep today's rule for a logged dose: no alert-rule change | — |
| D5 | **Sign-in in the system browser**: Android Auth Tab (androidx.browser ≥ 1.9, Chrome 137+; no intent filter, so no clash with the CareLink Connect app), WebView fallback; Mac `ASWebAuthenticationSession(.customScheme)`, `WKWebView` sheet fallback. Medtronic's scheme is never declared in a manifest or Info.plist. Through the CareLink Connect app's **public** client ([49](49-minimed.md) "Identity") | RFC 8252; the browser brings the password manager, captcha and email 2FA as Medtronic made them | — |
| D6 | **Sukrara's alert defaults unchanged**, one line in the alert step: the pump and MiniMed Mobile ring about 1 min earlier | changing defaults is an alert change; *which app rings* is an issue | — |
| D7 | **No database change** this round (treatments by `via`, readings by new source ids, pump values in the source's typed state) | a schema bump wipes history and CareLink gives back only 24 h | — |
| D8 | **The wearer's Mac follows her phone**, not CareLink; CareLink on the Mac is for someone who doesn't run Sukrara on a phone, or a follower with a **care partner account** | a new CareLink sign-in with the same login ends the older session | — |
| D9 | **Developer Options are watched, never changed**: a warning with *Turn off* (opens them) | MiniMed Mobile won't start with them on ([49](49-minimed.md)) | — |
| D10 | Outputs: LibreView **no**, CareLink **never**, Tidepool **off by default** (CareLink may already reach it), Nightscout, Health Connect, followers, Garmin **yes**, app broadcasts **no** this round (a loop must not dose from a notification read) | the UX design said Tidepool on, the engineering plan off: off is the safe default for doubled data |

*D9, field test 2026-12-13: on Android 17 an app reads Developer Options and USB debugging as off (0) while they are on, for SDK 36 and 37 targets alike, so the warning never shows there and MiniMed's own blocker most likely can't fire either ([49](49-minimed.md)); the watch stays for older Android, where apps read them.*

## The person and journeys (product design)

**Lucía, 780G + Instinct + MiniMed Mobile EU on a Pixel, Spain, mg/dL.** The pump boluses, corrects every 5 min and
alarms; MiniMed Mobile repeats the alarms on the phone with its own melody, every minute (docs/50 §4). She doesn't
need a third alarm or a second place to type boluses. She comes to Sukrara for what Medtronic doesn't give:

| Moment | What she needs from Sukrara | What the data path must survive |
|---|---|---|
| Meal out, phone in the bag | glucose on the watch / lock screen at a glance; the bolus she gave on the pump visible later | basement, no signal: the **notification** path is offline (docs/49 offline test) |
| Night | nothing new ringing; the partner sees she's fine | pump under the pillow, phone on the charger: *Reconnecting to pump…* for minutes |
| Flight / roaming | glucose with Wi-Fi and data off | CareLink goes blank (`sg: 0`), never 0 mg/dL |
| Sensor every 15 d, set every 2–7 d | the countdown; Sukrara never trying to pair the Instinct | warm-up ~1 h with no value; a new sensor is started in MiniMed Mobile |
| Play updates MiniMed at 03:50 | Sukrara still right in the morning, or saying plainly it isn't | the self-check on her phone |
| Phone restart | everything back with no tap | the listener rebinds; MiniMed's Developer Options check runs at its start |
| At the office | the Mac's menu bar | one CareLink login per device |

**Her partner / a parent** use CareLink Connect today: 2.0★ / 2.2★, "logs me out far too often", "select country,
user name, password, bot verify, email 2FA, skip tips…" to see a low at night [1]. Sukrara's link (relay + Bluetooth)
is the better follow; CareLink is for when she doesn't run Sukrara (iPhone, or a parent following a child's pump).

### Journeys

| # | Who | Path | How they find it |
|---|---|---|---|
| J1 | Wearer, MiniMed Mobile on this Android | **MiniMed** source, notification channel (offline), CareLink added optionally | setup / Settings › Source: the row says *On this phone* (package found); home's no-data reason when MiniMed is installed and the source is quiet; *Pair new sensor* while MiniMed is installed asks first |
| J2 | Wearer, MiniMed Mobile on an iPhone, Sukrara on Android (rare) or Mac | MiniMed source, CareLink channel only, her own login | the online group's *MiniMed CareLink* row |
| J3 | Wearer's Mac, her phone runs Sukrara | **follows the phone** (existing *Sukrara on a phone*): everything incl. CareLink's data, no second login | setup's *Do you have Sukrara on your phone? Yes* (unchanged) |
| J4 | Partner / parent, wearer runs Sukrara | Sukrara link (invite / nearby), unchanged; gets the new status reasons | unchanged |
| J5 | Partner / parent, wearer doesn't run Sukrara | *Someone else's* → MiniMed CareLink with **a care partner account for Sukrara** (she accepts it in MiniMed Mobile › Sync to CareLink › Manage Care Partners, 24 h, up to 5 [2]) | Android *Someone else's* list; Mac *No · Read it online* |
| J6 | Sukrara user who moves to a 780G | J1 | the Libre sensor ends; home's reason offers *Read it from MiniMed Mobile* (only while no readings flow) |

Nothing is advertised while readings flow (docs/44 "Discovery"). Website Features tile + README in the same change.

## Design per surface

**Model** (`contracts/sources/sources.json`): new source `minimed`, persons yours / theirs, platforms android / mac,
`life` `maybeEnd` (CareLink's time left; the notification alone: a manual start),
wear `source.minimedWear` (default 15: Instinct; 7 for Guardian 4 / Simplera). Channels:

| Channel | Platforms | Offline | Delay | Backfill | Brings | Reading id / rank |
|---|---|---|---|---|---|---|
| notification | android | yes | ~60 s (55–76 measured) | no | glucose, pump arrow, warm-up / sensor messages, link state | `minimed-notification`, *phone app* |
| carelink | android, mac | no | ~90 s | 24 h | glucose with exact time, trend, manual boluses, meals, sensor time left | `carelink`, *online* |

- Reading time from the notification: snapped to the pump's 5-min grid (D2; the phase learned from the posts, or from
  CareLink when signed in). A new reading = a value change, or the next grid slot (a steady value is still a reading;
  the double post of docs/49 is one). CareLink fills gaps and never replaces a stored reading.
- Readings belong to the person: a CareLink login of another patient asks *Read Leo's glucose?* (LibreLinkUp's rule).
- Region: Android from MiniMed's package (`.eu` → outside the US, `.us` → US); else the phone's / Mac's region; a
  *Region* row changes it.
- Outputs (`outputs.json` row `minimed`): LibreView **no** (the pump's sensor; the clinic reads CareLink), CareLink
  **never** (MiniMed uploads), Tidepool **off** by default (D10),
  Nightscout, Health Connect, Sukrara followers, Garmin **yes**, app broadcasts **no** (they carry a Libre 3's reading).

**Android, setup (J1)**: Whose glucose → Source → **Read MiniMed Mobile** (replaces the Sensor step) → Permissions →
Alerts → done. The step is a self-ticking checklist (the pattern of the move's checklist), each line ticking by itself:

```
 [MiniMed icon] Read MiniMed Mobile
 (art: pump → phone with MiniMed's notification → Sukrara; a dot travels, Bluetooth only, no cloud)
 ✓ Notification access            Sukrara reads only MiniMed Mobile's notification.     [Allow]
   (installed from a file: three steps in its place, "Restricted settings" below)
 ◌ MiniMed Mobile 3.4.0 checked   236 checks · glucose, arrow, active insulin
 ◌ Waiting for MiniMed's next reading · every 5 min
 ──────────────────────────────────────────────
 [+] Add CareLink                 The last 24 hours, exact times, boluses, meals and sensor life. Needs internet.
                                                                        [Sign in to CareLink]   Later
```

- *Allow* opens the app's own access page (`ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS`, API 30+, fallback to the
  list [8]); the line re-reads on resume. Installed from a file, Android blocks it: *Restricted settings* below. xDrip+
  users hit exactly this greyed toggle [7].
- The check runs as soon as access is on (MiniMed's installed resources, MiniMed never started; docs/49 SelfTest).
- *MiniMed shows mmol/L. Show mmol/L in Sukrara too?* *Switch* / *Keep* (once, when units differ; Sukrara converts
  either way).
- *Developer options are on: MiniMed Mobile won't open after a restart or an update.* *Turn off* (opens them), when on.
- *Continue* once access is on and the check passed (a reading isn't required: *Waiting…* says why, as Nightscout).
- **Add CareLink** shows the two channels as lanes (the `DirectReadExplainer` pattern, drawn with the map's stops, ways and signs: `FlowLane`): *From the notification* pump →
  MiniMed → Sukrara, *About 1 min late*, *No internet needed*; *From CareLink* pump → MiniMed → CareLink → Sukrara,
  dashed hops, *About 1.5 min late*, *24 h back, boluses, meals*.

**Restricted settings (#216)**: Android 13+ blocks notification access for an app installed from a file (the GitHub APK
downloaded in a browser, a file manager): the access page shows the switch greyed, *Controlled by Restricted Setting*,
and a tap says *App was denied access* · *Close* (PermissionController's Enhanced Confirmation dialog, from Android 15 on)
or, on 13 and 14, *Restricted setting* · *OK* (Settings' own dialog; #371: the step quotes the phone's). Only after that refusal does App info's ⋮ offer *Allow restricted
settings*, confirmed with the screen lock (*Verify it's you*); then the switch works. On 13 and 14 the page looks the refusal up by the uid in
its intent's extra `uId` (Settings' `AppInfoDashboardFragment.getUid`), so `ListenerAccess.appInfo()` gives it (#371: without it, no item). Play installs never meet it, nor
did adb debug builds, which is why the field test missed it. Measured on an Android 17 emulator (Files › the APK ›
Install): `packageSource` 3 (`LOCAL_FILE`), the app-op `ACCESS_RESTRICTED_SETTINGS` *default* → *ignore* after the
dialog → *allow* after App info. The app can't read that op (`setRestrictRead`, [R2]) nor Enhanced Confirmation's state
(a `@SystemApi`), only its own `InstallSourceInfo.packageSource` ([R3]). So:
- `ListenerAccess.restriction()`: `LOCAL_FILE` / `DOWNLOADED_FILE` → *Restricted*; `STORE` or a known store installer
  → *None*; anything else (adb, Obtainium, an installer the phone's maker may not trust [R4]) → *Unsure*.
- The checklist (`MiniMedStep` `AccessRows`): *Restricted* puts three self-ticking steps in the access line's place at
  once, so the refusal is expected, not a scare; *Unsure* only after a return from the access page without access (that
  refusal counts as the first step done); *None* keeps the one line.
  1. *Try it once* · *Tap Allow, then Allow notification access. Android blocks apps installed from a file and says
     “App was denied access”: tap Close and come back.* · **Allow** → ticks on return without access.
  2. *Allow restricted settings* · *App info › ⋮ (top right) › Allow restricted settings, then your screen lock. Back
     here, notification access opens again.* · **Open App info** (shown once step 1 is done: before it the menu is
     empty) → ticks on return, and after a beat (the tick and its haptic seen first) the access page opens by itself.
  3. *Notification access* · **Allow** → ticks with the access. Back from the access page still without it after step
     2: step 2 is to do again (the person didn't finish in App info).
  The steps tick from what the person did (`RestrictedPhase`), never from Android's hidden state; once shown they stay
  to the end. Android's words are quoted as Android 17 shows them, English and Spain Spanish (*Se ha denegado el acceso
  a la aplicación*, *Cerrar*, *Información de la aplicación*, *Permitir ajustes restringidos*, *Permitir acceso a las
  notificaciones*), read from the emulator's Settings and PermissionController resources; *⋮* stays a symbol (OEM menus
  differ in name, not in look: One UI and HyperOS keep App info › ⋮ [R5]).
- Settings › Source's *Notification access* row: restricted and off → *Off: Android blocks it for apps installed from
  a file. Allow restricted settings first*, and the tap opens the checklist (*Unsure*: the plain *Off*, the same
  tap); home's *Sukrara can't read notifications* · **Allow** opens the checklist the same way. Otherwise both open
  the access page directly.
- Not used: `pm install --package-source`, Android's `SHOW_RESTRICTED_SETTING_DIALOG` (13–14: firing it restricts an app
  that wasn't), ECM's dialog intent (signature permission); Google's help page [9] (it doesn't say the switch must be
  tried first). Other listener apps (xDrip+, Gadgetbridge, KDE Connect) only point to forum or wiki steps [R6]. Sources
  [R1]–[R6] under *Engineering* below; the menu appears only after the refusal [R1].

**CareLink sign-in (both apps, J1 add / J2 / J5)**: *Sign in to CareLink*: *Region* row, the line *Use a login no
other device or app uses: a new sign-in ends the older one.* (J5 adds *A care partner account just for Sukrara: she
can accept up to 5.*), button → Medtronic's page in Auth Tab / the Mac's sheet → back: *Signing in…* → *Signed in as
lucia_g* → several patients (care partner) → *Whose glucose?* rows → *Reading Lucía's glucose* + the health → *Reading
received*. Back / closing the browser: nothing saved. Tokens in the Keystore / Keychain only.

**Android, Settings › Source › MiniMed** (`MiniMedSourceRows`):

| Row | Shows | Tap |
|---|---|---|
| *MiniMed Mobile* | health line (*Live · last reading 2 min ago*, or the state) | the checklist step alone |
| *Notification access* | *On* / *Off* | the access page |
| *Checked with* | *MiniMed Mobile 3.4.0 · 236 checks* | *Check again* (runs it, counting) |
| *CareLink* | *Signed in as … · Live* / *Add CareLink* | the CareLink page: *Account*, *Region*, *Person*, status with its one exit, *Boluses and meals from the pump* (switch, on), *Sign out of CareLink* |
| *Sensor* | *Started … · ends Sat 20:10 · from CareLink* | Settings › Sensor |

Leaving MiniMed: *Also saved on this phone* lists *Sign out of CareLink* and **Notification access · On · Turn off**
(Sukrara reads nothing while another source is in use; the row lets the person take the access back). Not while Omnipod 5 or *Glucose in the car*
uses the access (#366).

**Home, notification, widgets, Garmin**: the card as for any source (value, the pump's arrow, age). No new element this
round. The no-data reason, the glucose notification's line and the widgets' short reason name the MiniMed state (table
below). An online-only MiniMed shows the existing path badge *CareLink* on the Mac.

**Sensor (Android)**: Settings › Sensor for MiniMed: *Your pump reads this sensor. Start a new one with your pump and
MiniMed Mobile.*, *Status* (*Warming up* from MiniMed's message / CareLink's state), *Ends* (CareLink's time left),
*Lasts*; no *Pair new sensor*, no *This phone*, no LibreView. Reminders and *Sensor end in calendar* as for any source;
*Replace sensor* says *Start it on your pump*. *Pair new sensor* reached anyway (a notification, a shortcut) while
MiniMed is the source or installed: **Is this sensor on your pump?** *Yes · read it from MiniMed Mobile* / *No, pair
it here*. The reader-mode scan never activates or takes over a sensor while MiniMed is the source (an Instinct is a
Libre 3 Plus inside: a takeover would cut SmartGuard's CGM, docs/49).

**Treatments (D4)**: rows and ▼ / ● marks with a pump mark, *From your pump · read-only* (no edit, no swipe), a stopped
bolus *2.1 of 4u*; a meal joined to its bolus (*6.5u · 55g*). Mac: the same, beside its own log.

**Followers over Sukrara's link**: the wearer's `status` event gains the source *MiniMed Mobile* / *CareLink* and its
reasons (*Their pump is out of range of their phone.*, *MiniMed Mobile on their phone isn't posting.*, *Sukrara can't
read MiniMed Mobile since its update.*). A new status value: a shared-format change in every app (formats.json).

**Mac**: *MiniMed CareLink* in *Online · needs internet* (*Glucose, boluses and meals · about 2 min late · nothing
arrives while CareLink is down*); the sign-in sheet; Settings › Source rows as Android's CareLink page; the panel's
reasons and *CareLink* path badge; the sensor section as LibreLinkUp's. The wearer's Mac follows her phone instead
(J3): her login stays on one device.

## States and exits

| State | Seen on | Words (en) | Exit |
|---|---|---|---|
| Access off (never, or revoked) | checklist, Settings, home reason, notification line | *Sukrara can't read notifications* | *Allow* → the access page |
| Restricted (installed from a file) | checklist (Settings › Source and home's *Allow* lead there) | *Try it once* / *Allow restricted settings* / *Notification access* | *Allow* → *App was denied access* → *Close* → back (ticks) → *Open App info* → ⋮ › *Allow restricted settings* → screen lock → back (ticks; the access page opens again) → the switch → back (ticks) |
| Listener unbound (after an update / reboot) | — first, then Settings | *Notification access stopped after an update. Turn it off and on.* | rebind by itself (rebind, then the component toggle, as other listeners do [10]); else *Open* |
| MiniMed not installed | Settings, home | *MiniMed Mobile isn't on this phone.* | *Change source* / CareLink |
| MiniMed not posting (> 6 min, access on) | home reason, Settings, no-data alert title | *No notification from MiniMed Mobile since 21:04. It may be closed, or its status notification off.* | *Open MiniMed Mobile*, *Its notifications* (MiniMed's app notification page); clears with a post |
| Pump out of range of the phone | home reason (once the value hides), Settings, followers | *Pump out of range of the phone · since 02:10* | bring them together; clears by itself |
| Updating / no reading (`---`) | Settings only, home after 10 min | *MiniMed Mobile has no reading yet* | by itself |
| MiniMed's sensor message (warm-up, no signal, calibration, suspended) | Settings, home reason | *MiniMed Mobile says: "Calentamiento…"* (its own words, read in its language) ; warm-up → *Sensor warming up* | on the pump; by itself |
| Developer Options on | checklist, Settings (warning, not an error) | *Developer options are on: MiniMed Mobile won't open after a restart or an update.* | *Turn off*; leaves when off |
| Checking (MiniMed updated) | Settings | *Checking MiniMed Mobile 3.5.0…* | seconds |
| Check passed | Settings | *Checked with MiniMed Mobile 3.5.0* | — |
| Check failed | home reason, notification, Settings, followers | *MiniMed Mobile 3.5.0 changed its notification. Sukrara shows no glucose from it until an update of Sukrara reads it.* (+ *Glucose comes from CareLink meanwhile.* when signed in) | *Check for updates* (GitHub) / Play page, *Send report* (versions + failed checks, no readings) |
| Reduced (layout gone, text passes) | Settings | *Read from its text since MiniMed's update: Sukrara's arrow meanwhile.* | an update of Sukrara |
| Not recognised (two posts in a row refused) | Settings, home reason | *Sukrara couldn't read MiniMed Mobile's notification at 21:14.* | *Send report*; clears with a readable post |
| CareLink signing in / refused / no internet | sign-in | *CareLink didn't accept the sign-in.* / *No internet* | *Try again*, Back |
| CareLink live / late / no internet / no answer | Settings (home only if CareLink is the only channel) | health.json words | by themselves |
| CareLink blank (phone offline / pump or sensor out of range) | Settings | *Nothing new from CareLink since 20:24: MiniMed Mobile hasn't uploaded. It catches up when it's online.* | by itself (MiniMed backfills) |
| CareLink signed out (another sign-in, a CareLink release like 2026-12-18 17:00) | Settings; home only if CareLink-only | *CareLink signed Sukrara out. Another device may have signed in with this login.* | *Sign in again* |
| CareLink stopped (*Upgrade application*) | Settings, home if only channel | *CareLink stopped answering Sukrara: Medtronic changed it. An update of Sukrara may bring it back.* | update; *Where it comes from* |
| Before the first unlock | existing notice | *Unlock to resume MiniMed* | unlock |

**FEATURES.md "States and exits" draft**: Source → *MiniMed Mobile* (on this phone) → *Read MiniMed Mobile*:
*Allow* → the access page → back (ticks) / installed from a file: *Try it once* → *Open App info* → *Allow restricted
settings* → back (the access page again) → back (ticks); the check
→ passed / failed (*Send report*, *Later*); *Waiting for MiniMed's next reading* → *Reading received* → *Continue*;
*Later* → home's *Finish setup*; Back → the picker, nothing stored. *Add CareLink* → *Sign in to CareLink* →
Medtronic's page → signed in → (several) *Whose glucose?* → *Reading …* / closed or Back (nothing saved) / refused →
*Try again*; *Later*. Live: nothing to do. Not posting → *Open MiniMed Mobile* / *Its notifications*; out of range,
updating, MiniMed's own messages, CareLink blank → clear by themselves. Access off → *Allow*. Developer options on →
*Turn off*. Check failed → an update of Sukrara / *Send report*; CareLink carries glucose meanwhile when signed in.
CareLink signed out → *Sign in again*; *Sign out of CareLink* (confirmed) → the notification alone. Leaving: *Where it
comes from* → another source (*Switch to …?*); *Also saved on this phone*: *Sign out of CareLink*, *Notification
access* → *Turn off*. Coming back: access still on and the token valid → reading at once. Sensor: *Pair new sensor* →
*Is this sensor on your pump?* → *Read it from MiniMed Mobile* / *No, pair it here* / Back. Mac: *MiniMed CareLink* →
the sign-in sheet (Escape: nothing saved) → the same states; *Sign Out of CareLink…*. Everything reachable from
Settings › Source without a notification; TalkBack / VoiceOver read each checklist line with its state (*Notification
access, done*), MiniMed's quoted words in MiniMed's language (a locale span), and the status lines as polite live
regions.

## Motion, haptics, sound

| Moment | Motion (M3 expressive springs for space, effects springs never bounce [11]) | Haptic [12] |
|---|---|---|
| Checklist line ticks | the existing check pop; the next line's spinner fades in | CONFIRM |
| Self-check | a ring fills as the checks run, *236* counting up beside it; passed: check pops in the ring | CONFIRM; failed: the ring turns the error colour, REJECT |
| Channel lanes (explainer, Add CareLink) | a drop runs each lane on one clock (the notification lands first, CareLink waits in the cloud) | — |
| Auth Tab / sheet return | *Signing in…* → *Signed in as …* cross-fade, check pops | CONFIRM / REJECT |
| First reading | value counts in from *—* (existing) | CONFIRM |
| CareLink's 24 h arriving | the chart draws in from the left once (≈600 ms, emphasized decelerate) with *288 readings from the last 24 h* | — |
| Time correction | none (≤ 1 min at 5-min spacing: motion would say "something changed" when nothing did) | — |
| Pump out of range / back | the status line cross-fades; the pump icon's waves fade out, return once | none (alerts own strong haptics) |
| Mac | SwiftUI springs; `.levelChange` on the first reading and sign-in | trackpad |

Reduced motion / Reduce Motion: final states at once, cross-fades only, information kept in words (HIG: replace
movement with fades [13]). No sounds beyond the alerts.

## Copy (en / es)

| Where | en | es |
|---|---|---|
| Row (offline group) | *MiniMed Mobile* · *Every 5 min from its notification* | *MiniMed Mobile* · *Cada 5 min desde su notificación* |
| Row (online group) | *MiniMed CareLink* · *Glucose, boluses and meals · about 2 min late · nothing arrives while CareLink is down* | *MiniMed CareLink* · *Glucosa, bolos y comidas · unos 2 min tarde · no llega nada mientras CareLink no funcione* |
| Step title | *Read MiniMed Mobile* | *Leer MiniMed Mobile* |
| Access | *Notification access* · *Sukrara reads only MiniMed Mobile's notification.* · *Allow* | *Acceso a notificaciones* · *Sukrara solo lee la notificación de MiniMed Mobile.* · *Permitir* |
| Restricted, step 1 | *Try it once* · *Tap Allow, then Allow notification access. Android blocks apps installed from a file and says “App was denied access”: tap Close and come back.* | *Pruébalo una vez* · *Toca Permitir y luego Permitir acceso a las notificaciones. Android bloquea las apps instaladas desde un archivo y dice «Se ha denegado el acceso a la aplicación»: toca Cerrar y vuelve.* |
| Restricted, step 2 | *Allow restricted settings* · *App info › ⋮ (top right) › Allow restricted settings, then your screen lock. Back here, notification access opens again.* · *Open App info* | *Permitir ajustes restringidos* · *Información de la aplicación › ⋮ (arriba a la derecha) › Permitir ajustes restringidos y luego tu bloqueo de pantalla. Al volver, se abre otra vez el acceso a las notificaciones.* · *Abrir información de la aplicación* |
| Restricted, Settings | *Off: Android blocks it for apps installed from a file. Allow restricted settings first* | *Desactivado: Android lo bloquea en apps instaladas desde un archivo. Permite antes los ajustes restringidos* |
| Check | *Checked with MiniMed Mobile 3.4.0* · *Check again* | *Comprobado con MiniMed Mobile 3.4.0* · *Comprobar de nuevo* |
| Waiting | *Waiting for MiniMed's next reading · every 5 min* | *Esperando la próxima lectura de MiniMed · cada 5 min* |
| Add CareLink | *Add CareLink* · *The last 24 hours, exact times, boluses, meals and sensor life. Needs internet.* | *Añadir CareLink* · *Las últimas 24 horas, horas exactas, bolos, comidas y vida del sensor. Necesita internet.* |
| Sign-in note | *Use a login no other device or app uses: a new sign-in ends the older one.* | *Usa un usuario que no use otro dispositivo ni app: un inicio de sesión nuevo cierra el anterior.* |
| Region | *Region* · *Outside the US* / *United States* | *Región* · *Fuera de EE. UU.* / *Estados Unidos* |
| Out of range | *Pump out of range of the phone · since 02:10* | *Bomba fuera del alcance del teléfono · desde las 02:10* |
| Not posting | *No notification from MiniMed Mobile since 21:04. It may be closed, or its status notification off.* · *Open MiniMed Mobile* · *Its notifications* | *Sin notificación de MiniMed Mobile desde las 21:04. Puede estar cerrada o con su notificación de estado desactivada.* · *Abrir MiniMed Mobile* · *Sus notificaciones* |
| Dev options | *Developer options are on: MiniMed Mobile won't open after a restart or an update.* · *Turn off* | *Las opciones para desarrolladores están activadas: MiniMed Mobile no se abrirá tras reiniciar o actualizarse.* · *Desactivar* |
| Check failed | *MiniMed Mobile 3.5.0 changed its notification. Sukrara shows no glucose from it until an update of Sukrara reads it.* · *Send report* | *MiniMed Mobile 3.5.0 cambió su notificación. Sukrara no muestra glucosa de ella hasta que una actualización de Sukrara la lea.* · *Enviar informe* |
| Signed out | *CareLink signed Sukrara out. Another device may have signed in with this login.* · *Sign in again* | *CareLink cerró la sesión de Sukrara. Puede que otro dispositivo haya entrado con este usuario.* · *Volver a entrar* |
| Sensor | *Your pump reads this sensor. Start a new one with your pump and MiniMed Mobile.* | *Tu bomba lee este sensor. Inicia uno nuevo con tu bomba y MiniMed Mobile.* |
| Gate | *Is this sensor on your pump?* · *Yes · read it from MiniMed Mobile* · *No, pair it here* | *¿Este sensor está en tu bomba?* · *Sí · leerlo de MiniMed Mobile* · *No, emparejarlo aquí* |
| Treatment | *From your pump · read-only* | *De tu bomba · solo lectura* |
| Alerts line | *Your pump and MiniMed Mobile alert too. Sukrara's alerts come about 1 min after theirs.* | *Tu bomba y MiniMed Mobile también avisan. Las alertas de Sukrara llegan como 1 min después.* |

Status icons take the text's colour; the MiniMed / CareLink rows show the app's own icon (`SourceIcon`: MiniMed Mobile's on
*MiniMed Mobile + CareLink*, CareLink Connect's on *MiniMed CareLink* and CareLink's rows, the Mac's too), the installed
app's or Sukrara's copy from the store listings (Medtronic's terms forbid it; the owner's choice: docs/10 "Service and
app icons").

## Engineering

### Contracts

Synthetic data only; each new folder has a `generate.py` that `python3 -I` runs, as `librelinkup/` has.

| File | New content | Run by |
|---|---|---|
| `contracts/sources/sources.json` | Source `miniMed`: `persons` [yours, theirs], `platforms` [android, mac], `firstHand` true, `brings` [sensorLife, treatments], `life` `maybeEnd`, `wear` `source.miniMedWear`, `readings` [minimed, carelink]. **New `channels`** array, each with `{id, platforms, persons, offline, delay_s, backfill, readings}`: `notification` (android, yours, offline, 65 s, no backfill, [minimed]) and `careLink` (android+mac, yours+theirs, online, 90 s, 24 h backfill, [carelink]). The source's `offline` / `group` per (platform, person) are derived from its channels: Android "yours" = offline, everything else online. `keying` rows: (yours, miniMed, wearer) owner WEARER; (theirs, miniMed, custom) FOLLOWER_OWN. `macKeying`: (miniMed, custom) FOLLOWER_OWN | Android `SourcesContractTest`, Mac `SourcesTests` |
| `contracts/sources/dedup.json` | `readingRank`: `minimed` → phoneApp, `carelink` → online. Cases: same slot with the notification first, CareLink dropped; CareLink backfill first, then the notification at the same `t`, notification replaces it (idempotent downstream); CareLink fills a gap between notification readings; two notification slots 300 s apart stay two readings; an unsnapped first reading (±15 s) vs CareLink, the same measurement | `ReadingRank` tests, both apps |
| `contracts/sources/sensor-life.json` | Life `maybeEnd`: the source says the end (CareLink `sensorDurationHours/Minutes`, the time left); start = end − wear. When nothing is said (notification only), a manual start is offered (yours). A jump of the end by more than 1 h = a new sensor, `id` = `carelink-<end epoch>`. Cases: Instinct 15 d, Simplera / Guardian 7 d, warm-up from `sensorState: WARM_UP`, end ahead/behind now | `SensorLivesContractTest` / `SensorLivesTests` |
| `contracts/sources/outputs.json` | Rows `minimed`, `carelink`, `carelink-treatments`. `libreView` no; `tidepool` off (CareLink may already reach Tidepool: owner); `nightscoutOther`, `healthConnect`, `followers`, `garmin` yes; `broadcasts` no (D10) | Output routing tests |
| `contracts/sources/link.json` | `pick` case "linked, MiniMed picked" → keepFollowing | `LinkContractTest(s)` |
| `contracts/sources/status.json` | `sources.miniMed` words. New `st`: `notificationAccess`, `pumpOutOfRange` ("Reconnecting to pump…"), `pumpAppQuiet` (no status notification), `pumpAppChanged` (self-check failed after a MiniMed update). CareLink problems reuse the online states. `wearer` rules plus `reasons` cases (an unknown `st` already falls back to `notArriving`). Copy is product's; the ids are fixed here | `WearerStatusTest`, Mac `NoDataReason` tests |
| `contracts/protocol/PROTOCOL-v2.md` + `sync/source-status.json` | `src` list += `miniMed`; `st` list += the 4 above. **No sharing version bump**: followers keep unknown `src` / `st` and show them generically (spec line 357), the pump arrow already travels as `r`, and `dev` stays "". `formats.json` is unchanged | `FormatsTest` / `FormatsTests` unchanged; `protocol-v2` group |
| `contracts/alerts/copy.json` | No-data headline `why` = `wearer_miniMed` (follower), plus a wearer-side "nothing from MiniMed Mobile" if product wants one. Copy only, no rule change | `AlertCopyTest(s)` (`alert-spec` group) |
| `contracts/graph/sensor/life.json` (+ `spoken/card.json`) | `renew` = `pump` (*Replace on your pump*; the Instinct belongs to the pump). Android `SensorRenew.of` and the Mac equivalent | graph tests (`graph`, `graph-fixtures`) |
| **`contracts/sources/minimed/notification.json`** (new) | **The reader fixture.** A synthetic `vocabulary` (unit words and the high / low phrases in 3 languages, incl. a comma decimal; arrow drawable names) plus cases `{snapshot, expect}`. `snapshot` = `{ongoing, channel, postTime, title, text, views: {sg_value: {shown, text}, sg_trend: {shown, drawable}, sg, updating, reconnecting_to_pump, message, message_icon, message_active_insulin_value, auto_mode_shield, plgm_state}}` (`null` = the layout is missing). `expect` = `{state: VALUE / HIGH / LOW / NO_VALUE / UPDATING / RECONNECTING / MESSAGE / NOT_RECOGNISED, mgdl, unit, arrows, iob, smartGuard, message, via: layout / text}`. Covers the spike's 236-case matrix in shape (languages × units × 7 arrows, high / low in 3 forms, the refusals, the text-only path, a foreign layout, a non-ongoing alert notification ignored) | Android `MiniMedReadTest` (pure JVM). Any future reader uses the same snapshot shape |
| **`contracts/sources/minimed/slots.json`** (new) | Posts → readings. Inputs: `delay_s` 65 (measured 55–76), `settle_s` 5 (a burst of posts settles to its last), `slot_s` 300, `window` [40, 150] s after a slot, phase learning (median of `(post − 65) mod 300` over the last 6 value changes; reset when one is off by more than 30 s), the phase from CareLink when known. Sequences: the 20:19 double post (old glucose, then the new one 1 s later → one reading); steady glucose re-posted (one per slot, **only once the phase is known**); IOB-only posts mid-cycle ignored; reconnect → updating → `---` → value; an active notification found at connect | `MiniMedSlotsTest` |
| **`contracts/sources/minimed/health.json`** (new) | The channels' states → the source's state and **which channel speaks** (a `MiniMedPath`: notification / careLink / none, like `LinkPath`). Notification states: `accessNeeded`, `appMissing`, `notPosting`, `pumpOutOfRange`, `noReading(message)`, `notRecognised`, `live`. CareLink: health.json's states. Cases include: access revoked with CareLink live (live through CareLink, plus a problem line); notification live with CareLink signed out (live, plus a quiet line) | `MiniMedHealthTest` + Mac (CareLink half only) |
| **`contracts/sources/carelink/`** (new) | `discovery.json`: discover answer → region by country (`supportedCountries` → `CP[]`), SSO config, hosts checked against `*.minimed.eu` / `*.minimed.com`; a missing region gives `unsupportedCountry`. `auth.json`: authorize URL (PKCE S256, state, audience, `response_mode=query`), redirect parse (code + state match / `error=` / state mismatch), token answers, refresh (a rotated token stored **before** use; no `refresh_token` in the answer keeps the old one; 403 "Unknown or invalid refresh token" → `signedOut`; 429; 5xx). `calls.json`: `users/me` role → patient / carepartner, `links/patients` → pick (like `connections.json`), `display/message` outcomes (401 → refresh once, then `signedOut`; 403 "Upgrade application" → `retired`; 5xx → `server`). `display.json`: payload → readings with anchored times (`lastConduitUpdateServerDateTime` − `lastConduitDateTime` offset applied to pump-local stamps), `lastSGTrend` → rate, `sg: 0` / `--` = no reading, the **offline-blank payload** → no readings + `noNewReadings` with the conduit's last upload time, sensor life, `sensorState` → warming / ended, markers → treatments (D4, ids uuidV5(`carelink:<type>:<anchored epoch s>`)), the pump snapshot fields kept; the pump's own clock, pins and `reconcile` over timelines in **`clock.json`** ([Clocks](#clocks-travel-and-a-pump-clock-set-by-hand)). `poll.json`: `headers` (`appVersion` 3.8.0, discovery path version), `cadence_s` 300, a timed margin of 90 s (+10 when late, max 150), `min_s` 120, `slow_s` 900 while the notification is live, `renewBefore_s` 300, backoff [60, 120, 300, 600], `rateLimited_min_s` 600, `retired_s` 3600 | `CareLinkContractTest` (Android `:core:data`), `CareLinkContractTests` (Mac CoreTests) |
| `contracts/settings/settings.json` | `source.kind` += `miniMed`. `source.careLinkCountry` (string, both), `source.careLinkPatient` (string, both; a care partner's pick), `source.careLinkSecret` (secret: Android `secure/careLinkSource`, Mac `keychain/careLinkSourceSecret`; never exported), `source.miniMedWear` (number `wear`, both), `source.miniMedTrust` (only android, internal: the MiniMed version that passed the self-check; or keep it in the typed state file instead). Then `python3 tools/settings/gen.py` | `SettingsSchemaTest(s)` |

**M1, as built** (where it differs from the table):

- `source.miniMedTrust` is not a setting: the version that passed the self-check is internal state, kept in the typed
  state `minimed-source` (M2).
- `notification.json`: one more state, `IGNORED` (not the status notification: an alert, another ongoing post), and
  `messageKind` (warmUp / noSignal / calibration / suspended, from `vocabulary.messages`) so M2 can say *Sensor warming
  up* from MiniMed's own message.
- `slots.json`: the phase is known after 3 value changes (`learnMin`), a circular median of up to 6.
- `health.json`: the notification channel also has `appChanged` (self-check failed) and `warmingUp`; `st` maps each
  state to status.json's.
- `display.json`: the time anchor is rounded to whole minutes, so a poll's upload delay never moves a stored reading
  (one source never merges with itself). Discovery path `3.6` (measured), not xDrip+'s 3.8 (E5).
- `sensor-life.json`: a `maybeEnd` source's `said` is `{id, end}`.
- Status `src` `miniMed` is named *MiniMed* for followers whichever channel speaks; `sync/source-status.json` gained
  a MiniMed step (no version change).
- `SourceId.MiniMed` / `CareLink` are not in `SourceId.FirstHand` yet: output routing (outputs.json) lands with the
  channels (M2, M3). `SourceKind.MiniMed.offered` / Mac `SourceKind.offered` keep it out of every picker until then.
- `tools/check` `fixtures`: each `contracts/sources/*/generate.py` must reproduce its folder's JSON.

**M4, as built** (the Mac):

- **E4 done 2026-12-12**: `ASWebAuthenticationSession(callback: .customScheme("com.medtronic.carepartner"))` with
  `prefersEphemeralWebBrowserSession` and **no `CFBundleURLTypes`** returns the redirect in a sandboxed (app-sandbox +
  network.client, ad-hoc signed) and in a direct build: a throwaway app against `fake.py`'s redirect. No `WKWebView`
  fallback was built. The real page (reCAPTCHA) is the owner's one sign-in.
- `tools/carelink-probe/fake.py` serves Medtronic's paths: a client swaps only scheme, host and port (the Mac's
  `LoopbackCareLinkHTTP`, `CareLinkHTTP.page` for the sign-in page). Knob `region` added (the EU and US SSO configs
  share a path once rewritten).
- The keychain item is the source's `Account` JSON (`country`, the region's endpoints, the SSO client, `username`,
  `role`, `access`, `refresh`, `expiresAt`, `signedOut`); Android M3 may take the same shape.
- The *Region* row picks the cloud (*Outside the US* / *United States*); `source.careLinkCountry` holds the country
  discovery is asked with ("" = the Mac's region).
- Not on the Mac this round: Android's *Boluses and meals from the pump* switch (always on), the channel lanes art, the
  meal joined to its bolus in one row (two rows, same time).
- `KeptHistory` id `miniMed-<username>/<patient or username>`; the pump's entries are kept with it.

**M2, as built** (Android notification channel; where it differs from the plan):

- **E7 answered**: `default_filter_types="ongoing"` hides MiniMed's status notification: Android files an ongoing
  notification on a default-importance channel as *Notifications* (alerting), not *Real-time* (seen with
  `tools/minimed-fake`, whose channel is MiniMed's importance). The listener declares `ongoing|alerting|silent` (not
  conversations) and takes only ongoing posts of MiniMed's packages itself. The filter is set at the grant: an access
  granted with another filter keeps it until revoked and granted again.
- Readiness: MiniMed (your glucose) is `Ready` from the first unlock whether or not access is on, so *Sukrara can't read
  notifications* shows and no data counts (the plan had Ready only with access or CareLink).
- `SourceChannel.built` replaces `SourceKind.offered`: a source is offered to a person through a built channel (MiniMed:
  yours now; someone else's when CareLink is built, M3).
- Setup keeps the walk's order: *Permissions*, then *Read MiniMed Mobile* in the sensor step's place.
- MiniMed's message kinds come from MiniMed Mobile 3.4.0's string names (`BC_STATUS_WARM_UP`, `_WAITING_WARM_UP`,
  `_SENSOR_STARTING`, `_NO_SENSOR_SIGNAL`, `_SEARCHING_FOR_SENSOR_SIGNAL`, `_CALIBRATION_REQIRED`, `_ENTER_BG_NOW`,
  `_DELIVERY_SUSPEND`, `_SUSPENDED_BEFORE_LOW` / `_ON_LOW`); a message with a number (*warm-up 1 h 20 min*) reads as
  MiniMed's words without a kind. MiniMed's warm-up is `SensorState.WarmingUp` without an end (`readyAt` null;
  `saidAt` = the message's first post since the last glucose, which only the no-data alert's quiet counts from, 2 h 15 min:
  contracts/alerts/SPEC.md §1): *Warming up* alone until the first reading. Nothing makes MiniMed post it again, so it counts
  while its notification is up, not for the 6 min of a value (health.json `warmUpNotPosting_s`).
- Posts are decided whether or not the hub collects: readings wait in a buffer (a post at the listener's connect, before
  the hub runs, isn't lost); the slots' grid and the checks live in the typed state `minimed-source`.
- Tests: `MiniMedReadTest`, `MiniMedSlotsTest`, `MiniMedHealthTest` (contracts), `MiniMedSourceTest` (JVM: trust, the
  grid, every channel state, the rebind), `MiniMedLanguageTest`, the notification's lines in `LiveNotificationContentTest`,
  goldens `minimed-step-{light,dark}` and `minimed-alerts-light` (`MiniMedStepGoldenTest`). The extractor and
  self-check are walked on the emulator with the fake (Q33) instead of Robolectric: they run on another app's
  resources (`createPackageContext`, `RemoteViews.apply` with MiniMed's layout), which Robolectric can't install; a
  synthetic layout in `src/debug/res` would need MiniMed's string names in Sukrara's own resources.
- The glucose notification's line names MiniMed's state under *No reading since* / *Waiting* (access, out of range, not
  posting, its update), never under a value (as home). The widgets keep the card's *No reading since* and open the app,
  as for every other source: the card has one reason of its own (`CardPause`, LibreView's maintenance, an expected
  wait) and a MiniMed reason there is a cross-app card round (`contracts/graph`, both renderers), left for one.
- The alerts step's line (D6) is an info notice above the thresholds, MiniMed only.
- MiniMed's quoted words carry a locale span (`miniMedStateText` returns an `AnnotatedString`): the language is the one
  whose MiniMed words the message is (`LoadedVocabulary.messageLangs`, the phone's first when several say it alike),
  else the phone's language MiniMed carries, else English.
- Field test (the owner's 780G, 2026-12-12): a steady value was read once only until the grid was learnt (3 changes):
  at a flat low the value went stale. `slots.json` now takes the grid from the first reading (post − delay_s) until it
  is learnt: the first post in the next slot's window is that slot's reading even with the value unchanged, active
  insulin re-posts after it in the window are ignored (cases: the field trace, connecting on a re-post). Developer
  options count USB debugging too (the warning didn't show on the phone; not reproduced on API 36 / 37 emulators).
  With MiniMed Mobile installed the picker recommends it; the permissions step has no Bluetooth row for it.
- **Seams for M3 (CareLink)**: `MiniMedSource(careLink = …)` takes CareLink's `OnlineHealth` (combined by
  `MiniMedHealth.combine`, the page's `health`); `MiniMedSlots.careLinkPhase()` takes CareLink's grid; CareLink's
  readings join the same `readings` flow (the hub ranks them); `SourceChannel.CareLink.built = true` offers someone
  else's MiniMed; `AppGraph.readingSource` / `sourceReadiness` for `Person.Theirs`; `MiniMedSource.sensorLife` passes
  CareLink's `said` end to `NsSensorLife.effective`; `MiniMedSourceRows` gets the CareLink row; `SourceId.CareLink` joins
  `FirstHand` and `NightscoutQueue.UPLOADED_SOURCES`.

**M3, as built** (Android CareLink; where it differs from the plan):

- **Discovery path** `3.6` (measured, as M1 found), not the plan's 3.8; the client sends a Chrome user agent like the
  Mac's; the WebView fallback keeps the system WebView's own.
- **Another person after a sign-in** waits in the channel (`waiting`, nothing read) until *Read …'s glucose?* →
  `confirm` (*Cancel* ends that sign-in; the readings held stay): the plan had the page decide. The channel pauses
  before the new tokens are saved, so its loop never reads the new person first.
- **Android 17** blocks `10.0.2.2` for apps without local network access: the fake is reached through `adb reverse` and
  `127.0.0.1`.
- `CareLinkFeed` carries the channel into `MiniMedSource` (health, readings, grid, sensor); someone else's MiniMed is
  the same source with the notification channel out (`setTheirs`). Readiness for someone else's: a saved sign-in;
  monitoring starts when one is saved.
- Since 2026-12-25 CareLink's part stands by itself, for apps without MiniMed Mobile: `CareLinkSource` has the source's
  loop, state, sensor and readings, and `MiniMedSource` is the notification beside it (`SecondVoice`: in use or not, its
  state, its warm-up, when it was last heard). Nothing the phone does changed.
- The pump's entries: `CareLinkTreatments` writes them by CareLink's id (`via` `carelink`, first version stamped with the
  pump's time so a re-read is the same version); the stopped bolus's programmed dose stays in the channel's state (D7: no
  database change), so *2.1 of 4u* shows for the last 7 days. *Boluses and meals from the pump* is
  `source.careLinkTreatments` (Android only). The meal joins its bolus's row when both carry the same pump time.
- `SourceKind.group(person)` now groups the picker (someone else's MiniMed sits under *Online*); `miniMedWear` joined
  the source file (*Lasts* for CareLink's end).
- Not in M3: the chart's ▼ / ● marks carry no pump mark (the card is the renderer's: a change for every app), README and
  website tiles (the round's end).

**After the field test, one source shown twice** (owner, 2026-12-13: the two are "meant to be used together"; with no
MiniMed Mobile he found no CareLink in the picker; hiding a row would hide what Sukrara supports; "both sources are
actually the same, simply displayed as 2 in the source picker"):

- One `SourceKind.MiniMed`, one Settings › Source page. For your glucose the picker always lists it twice: *MiniMed
  Mobile + CareLink* (on this phone; *Recommended* when MiniMed Mobile is installed) and *MiniMed CareLink* (online,
  CareLink alone). Both are views of one stored setting, `source.careLinkOnly` (Android only; default off, so a stored
  MiniMed source keeps reading both channels after the update). Picking a row sets it (`SetupViewModel.reviewMiniMed`,
  stored before the spec); Settings › Source's *Read MiniMed Mobile's notification* turns it on / off
  (`AppGraph.readMiniMedNotification`, the one path the home tip uses too); *In use* follows.
- The page: the *MiniMed Mobile* section (the switch; its state, access, check and ways out only while on), *Sensor*,
  then the *MiniMed CareLink* section inline (the former *CareLink* row's page; that page stays for Import history).
- *Read MiniMed Mobile and CareLink*: CareLink's lanes and sign-in under the checklist at once (`CareLinkPaired`); the
  folded *Add CareLink* is gone. MiniMed Mobile missing: *Install it… Use CareLink alone*, the sign-in still below; on
  return an installed app shows the checklist. CareLink alone: the sign-in alone (`MiniMedCareLinkStep`).
- `MiniMedSource.setCareLinkOnly` (was `setTheirs`): CareLink alone never reads, binds or asks for the notification.
  MiniMed Mobile missing reads as `appMissing` before access (health.json's order said *Sukrara can't read
  notifications* first, not the problem then). Home's MiniMed reason shows only while the source has a notification
  state.
- Home tip `BannerKind.ReadMiniMedMobile` (CareLink alone while MiniMed Mobile is installed, the person may have picked
  the wrong row): *Set up* = the switch on + the checklist; closed like every tip (Undo, *Show closed tips*).
- Discarded: inferring the way from what is installed (the first build of this round): the choice is the person's; a
  second source kind or a second settings layout for CareLink alone: one source, one page.

### Android

#### Files

| Module | File | What |
|---|---|---|
| `:core:model` | `Source.kt` | `SourceKind.MiniMed` + `channels` (D1); `SourceId.MiniMed` ("minimed"), `SourceId.CareLink` ("carelink") into `Online` / `FirstHand`; `SourceLife.MaybeEnd` |
| | `ReadingRank.kt` | the two ranks |
| | `SourceHealth.kt`, `WearerSource.kt` | `SourceProblem` += NotificationAccess, PumpOutOfRange, PumpAppQuiet, PumpAppChanged; `SHARED` += MiniMed; the new `st` values |
| | `storage/Storage.kt` | `TreatmentRecord.FROM_CARELINK` / `fromPump`: read-only, never sent back, outputs row |
| | **`minimed/MiniMedRead.kt`** | the pure decision: `decide(snapshot, vocabulary) → MiniMedPost`. The spike's `MiniMedParser` logic minus Android views |
| | **`minimed/MiniMedSlots.kt`** | grid phase, settle, slot window → `Reading`s with `sensorRate` from the arrows (D3); LO / HI via `Reading.lo/hi` ("Below 40/50" → LO, "Above 400" → HI) |
| | **`minimed/MiniMedHealth.kt`** | the channels combined (`MiniMedPath`) |
| `:core:data` | **`carelink/CareLink.kt`** | OkHttp client: discovery, token, refresh, `users/me`, `links/patients`, `display/message`, revoke. https only, hosts from discovery checked against the allow-list, redirects never followed; loopback only from tests or the debug `CARELINK` command |
| | **`carelink/CareLinkParse.kt`**, **`CareLinkAuth.kt`** | pure parsing and time anchoring; PKCE, authorize URL, redirect parse |
| | `secure/KeystoreSecureStore.kt` | `SecretName.CARELINK_SOURCE` (atomic writes already) |
| `:integrations` | **`minimed/MiniMedListener.kt`** | the `NotificationListenerService` (below) |
| | **`minimed/MiniMedExtractor.kt`** | `RemoteViews.apply` (off the main thread, on one `HandlerThread` looper) → snapshot: views by id, visibility up the parent chain, `ImageView` → arrow name by alpha mask against the 12 `sg_rate_*` masks only (the spike's whole-table scan is dropped) |
| | **`minimed/MiniMedVocabularyLoader.kt`** | `createPackageContext` → ids, unit words and phrases in every locale MiniMed carries, arrow masks; cached per `longVersionCode` in `cacheDir` |
| | **`minimed/MiniMedSelfCheck.kt`** | port of `SelfTestActivity`: MiniMed's real layout filled with its own strings × locales × units × arrows × states + refusals. Runs **before trusting** a new `longVersionCode` (checked on every post; `PACKAGE_REPLACED` / `ADDED` are not delivered to manifest receivers since API 26, so a context-registered receiver lives in the listener). Fail → `notRecognised`; no resource names (layers 1–2 gone) → text-only, "reduced" |
| | **`minimed/MiniMedFeed.kt`** | the process-wide hand-off from listener to source (a `StateFlow` of posts plus the connected flag); last post kept in the typed state `minimed-source` |
| | **`minimed/ListenerAccess.kt`** | granted? (`NotificationManager.isNotificationListenerAccessGranted`); `ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS`; App info; `restriction()` from `getInstallSourceInfo().packageSource` ("Restricted settings"); rebind watchdog |
| | **`minimed/DevOptionsWatch.kt`** | `Settings.Global.DEVELOPMENT_SETTINGS_ENABLED` / `ADB_ENABLED` + `ContentObserver`, read-only (MiniMed's blocker, docs/49) |
| | **`minimed/CareLinkChannel.kt`** | poll loop (timed like `LluPoll`, every 5 min: the pump's data comes only from CareLink, docs/54 I2), single-flight refresh `Mutex`, write-before-use |
| | **`minimed/CareLinkAccount.kt`**, **`CareLinkTreatments.kt`** | secure store; markers → `TreatmentRecord` via `carelink` (upsert by id, a moving 24 h window, never deleted when the window leaves) |
| | **`minimed/MiniMedSource.kt`** | **one `ReadingSource`**: merges both channels' batches (the hub ranks them), `status`, `sensor`, `view` for the pages, `personName` (a care partner's patient), `sensorLife` |
| | **`minimed/CareLinkSignInActivity.kt`** | Auth Tab launcher + WebView fallback (exported=false, JS on, `shouldOverrideUrlLoading` catches `com.medtronic.carepartner:`; cookies and storage cleared after; https only) |
| | `minimed/MiniMedSourceRows.kt` | Settings › Source rows (as `LibreLinkUpSourceRows`) |
| | `AndroidManifest.xml` | the listener + the activity; `<queries>` += `intent:android.support.customtabs.action.CustomTabsService` (the MiniMed eu / us packages are already there) |
| `:app` | `AppGraph.kt` | `readingSource` / `sourceReadiness` (`AfterUnlock`; Ready when access is granted **or** CareLink is signed in), `sensorLife`, `setName`, the rebind check at start |
| | `AppMiniMedSource.kt`, `SourceRecord.kt`, `SourceScreen.kt`, `SetupPorts.kt`, `HomeModule.kt` | setup port (as `AppLluSource`), record fields, screens |
| `:app` `src/debug` | `DebugReceiver.kt`, `BuildVariant.kt` | `MINIMED --es package <pkg>\|off` (the listener also accepts the fake app's package) and `CARELINK --es server http://127.0.0.1:8767\|off` |
| `:core:graph` | `CardModel.kt` | `SensorRenew.PUMP` |
| features | `:feature:sharing` setup steps (`SourceSteps`, `SetupMachine`, a MiniMed step), `:feature:settings` (`SourcePage`, `SensorSettings`, `SettingsIndex`), `:feature:home` (`HomeBanners`, `NoDataReason`, `HomeViewModel`), `:core:designsystem` (`SourceTexts`, `OnlineHealthText`, `WearerSourceText`, `AppIcons`: MiniMed Mobile's and CareLink Connect's icons), `:monitor` (`AlertCopy`, `GlucoseHubImpl`), `:share` (`WearerStatus`) | The compiler finds every exhaustive `when` (11 files). UI follows the product agent's design |

#### Notification listener, in detail

- **Where**: `:integrations` `app.mauri.sukrara.integrations.minimed.MiniMedListener`. `exported=true`, `permission=BIND_NOTIFICATION_LISTENER_SERVICE`. Meta-data `default_filter_types="ongoing|alerting|silent"` (E7; since #288 the alerting posts are read too). `directBootAware=false`: MiniMed isn't direct-boot aware and the cache is credential-encrypted.
- **Filter**: package ∈ {`com.medtronic.diabetes.minimedmobile.eu`, `.us`} (both signed by one Medtronic key); every other app's post returns on the first line and is never looked at. Ongoing posts with `sg_value` in the layout or a channel starting with `STATUS_CHANNEL_ID` go to the glucose reader; since #288 alerting posts go to the alert reader (`MiniMedAlerts`, [49](49-minimed.md) "Its other notifications"), and every MiniMed post neither reader recognises writes one diagnostic line (channel id, title, text and the layout's texts by view id, digits masked as `#`; once per distinct line). And Medtronic's signing certificate pinned (`hasSigningCertificate`, the SHA-256 from E6); a mismatch → `notRecognised`: no other app can post a glucose Sukrara would read.
- **Callbacks** run on the main thread and only hand off: the work goes to one background looper.
- **Lifecycle**:
  - `onListenerConnected`: reads `activeNotifications` (the current value).
  - `onNotificationRemoved` for the status notification → `notPosting`.
  - While MiniMed isn't the source: `requestUnbind()`. When it becomes the source: `requestRebind(component)`.
    Android snoozes the listener then without calling `onListenerDisconnected` (seen on Android 17, #315), so the
    listener itself says that it isn't bound any more (`MiniMedFeed.left`).
  - Right before each `requestUnbind()`: `requestRebind(component)` (`unbindForGood`). Android binds a snoozed listener again by itself 10 s after an app update (`ManagedServices.reregisterService`) and then ignores a second unbind (`setComponentState`: already snoozed), so the service stays bound and deaf and every later rebind answers "already bound". Seen on the emulator at the update from 0.25.0 (#315).
- **Rebind after process death or an update**:
  - `onListenerDisconnected` isn't called when the process dies, and `requestRebind` only undoes `requestUnbind`.
  - So at app start and on `MY_PACKAGE_REPLACED`: if access is granted but the listener is not connected, call `requestRebind`, again after 3 s, 12 s, 30 s and then each minute (`ListenerKeeper`). If it is still not connected after 15 s, toggle the component's enabled state (disabled → default), at most once per process.
  - MIUI / MagicOS may need auto-start; that is a QA note.
- **Access revoked**: disconnected and not granted → `accessNeeded`.
  - With CareLink signed in: readings continue through CareLink, with a problem line.
  - Without CareLink: `Interrupted(NotificationAccess)`; followers get `st` `notificationAccess`. The no-data alert counts as usual.
- **Developer Options**: `DevOptionsWatch` state is shown (UX decides where). Sukrara never changes them.

#### CareLink on Android

- **Sign-in** (D5): discovery → SSO config → authorize URL (PKCE S256, state, `response_mode=query`) → Auth Tab / WebView → code → token.
  - The country defaults from the phone's region; MiniMed's `.us` package means US.
  - Each sign-in needs the password (no Auth0 session reuse, docs/49).
- **Tokens**: one JSON secret holding `{refresh, access, expiresAt, country, region config, username, role, patient}`.
  - The rotated refresh token is written atomically **before** the new access token is used, and every refresh goes through one `Mutex`.
  - If the response is lost: retry once at once (inside Auth0's reuse interval, if Medtronic set one: E2). Otherwise `signedOut`.
  - The secret is never exported, never backed up, and never copied to another device: a copy would reuse a token and revoke the session.
- **Scheduler**: the existing online-source pattern (`LibreLinkUpSource`: a loop inside the monitoring service while the hub collects). No WorkManager: it is the same foreground service, and the alerts need it anyway.
- **Sensor life**: `maybeEnd`.
- **Pump snapshot**: IOB + time, SmartGuard state, reservoir, batteries, `lastAlarm`. Kept in the typed state only, shown nowhere this round (§7).

#### Clocks (travel and a pump clock set by hand)

*2026-12-13, as built on both apps after a trip left one bolus twice, an hour apart (research and links: [49
Clocks](49-minimed.md#clocks-travel-a-pump-clock-set-by-hand)).*

**What happened.** Pump and phone on Cyprus time (UTC+2). On landing in Italy the phone went to UTC+1; the pump stayed
on UTC+2 until she set it back by hand. Sukrara anchored the pump's stamps with `server − lastConduitDateTime`, the
**phone's** offset, so from landing on every stamp was placed an hour late: the bolus moved to 09:07 (one id, moved),
the newest readings were in the future (dropped, and they pushed `newestS` ahead, holding CareLink's next readings
back). Once the pump was set back, CareLink listed the bolus under a **rewritten** stamp (the new clock), anchored
right at 08:07: a new text, so a new id (`carelink:<type>:<stamp text>`), so a second entry beside the stale one.
`tools/carelink-probe/fake.py` (`--tz 2`, then `phone=1`, `tz=1`, `rewrite=1`) replayed through the old rules gives
exactly 08:07 and 09:07, and 63 readings an hour off when the stamps aren't rewritten.

**Added** (`display.json`, `clock.json`; Android `CareLinkParse`, Mac `CareLink`):

- **What was placed stays, what is new follows it** (rewritten 2026-12-16, #315, see "The cliff" below;
  `CareLinkStamps`, reference `generate.py`): each stamp (reading `SG|<naive>|<mg/dL>`, entry
  `<type>|<naive>|<amount>`) keeps the time it was first given (pins, 26 h, in the channel's state `clocks`). A new
  reading comes as long after the last placed one as their stamps say. Where the pump's clock changed between the two,
  the step that makes the sensor's 5 minutes out of it takes the change. So nothing hangs on how exactly one answer's
  clock is known.
- **The pump's own clock now**: its last status (`medicalDeviceTime`, else `activeInsulin.datetime`) against that
  status's server time, never later than `lastSG` allows; a whole quarter hour from UTC when within 90 s of one, else
  its own minutes, ahead or behind. An answer without a reading (no sensor) says it too, by a status with its own
  server time. The last answer's status again says nothing new: the pump is away from the phone, which uploads on. The
  last answer's stays while it is within 90 s. Further ahead counts at once (a delay only makes a pump look behind).
  Further behind counts at once with a reading from a quarter hour on, after an hour without an answer, or when the
  newest reading has no place on the old clock; else when the next upload says it too.
- **Entries** go on the clock of the readings around them, else on the clock now or an earlier answer's, the first that
  puts them after the last answer and at most 2 min past the upload. One nothing explains happened before the upload: it
  is put there. **No dose is ever left out.**
- **Stamps CareLink writes again** on the new clock: the first one gone from the answer, the same value, within 90 s of
  its place (or a whole number of quarter hours off): the same entry, one to one.
- **Ids by time**: `carelink:<type>:<anchored epoch s>`; two stamps of one bolus are one entry.
- **The answer mirrors CareLink** (`reconcile`): inside the span an answer covers, a kept pump entry it no longer
  lists is removed (Android: a deleted version; Mac: out of `fromPump`); an entry within 2 s of a kept one keeps that
  one's id. This also clears the copy her phone already holds, without a migration (the first answer after the update;
  while it is inside CareLink's 24 hours). A blank answer, one without markers, or one with an entry whose time isn't
  sure removes nothing. Nor does any in the first half hour of its 24: an entry placed minutes late (before a
  clock change, or by an earlier version) is still there when it has left CareLink's list, and isn't gone.
- **The one doubt left**: readings an answer lists on two clocks **in no order** (more than 3 stamps closer than 2.5
  min) with no earlier answer to go by. Those that share a slot stay out (`doubtUntil`, kept), the newest never.
- `tools/carelink-probe/fake.py`: `tz` sets the pump's clock from now on, `phone` the phone's zone, `rewrite` every
  stamp on the clock now, `--tz` the clock from the start; `medicalDeviceTime` and its server time in the answer.
- CareLink's CSV (52 D7): readings a set-back clock wrote for the minutes before it stay on the new clock.

**Discarded**:

- *`clientTimeZoneName`* (another bridge's anchor): a Windows zone name the account carries, not the pump's clock; 49
  already said never the zone name.
- *`displayTime` instead of `timestamp`* (xDrip+'s choice): one public answer has them 1 s apart on every marker,
  another equal; with pins and ids by time either works, and nothing says which one a change rewrites.
- *`TIME_CHANGE` markers*: no answer of hers has shown one; their two times would place the old clock exactly. Read
  them when E5 sees one.
- *Whole-hour rounding* (xDrip+): half-hour and 45-minute zones exist; quarter hours with a 90 s slack.
- *Matching a bolus to one an hour away by amount alone*: a real second bolus of the same size an hour later would
  vanish. Only a stamp first seen after the last answer may land on a twin a whole number of quarter hours away
  (within 3 h).

**The cliff (2026-12-16, a safety review before 0.25).** The first fix for a pump minutes ahead rounded its clock to
the quarter hour up to 180 s and took its own minutes beyond, with 90 s of patience between answers. A pump 200 to 250 s
ahead then jumped 3 to 4 minutes from one answer to the next; each jump put two readings on one slot, which read as two
clocks, and everything new up to 5 minutes past the upload was left out for good: 4 to 9 of 23 boluses a day.

`contracts/sources/carelink/simulate.py` runs two days of a made-up pump (a reading every 5 minutes, boluses, some
twice the same 3 minutes apart) through the rules, as a phone that reads CareLink alone: clocks from 15 min behind to
15 ahead, polls missed, read once an hour, statuses late by up to 10 min, the phone offline for hours, no sensor,
seconds dropped, the clock corrected by 1 min to an hour, or by hours on a flight while there is no sensor, summer and
winter time, stamps kept, written again or sorted, a sign-in after the change, and mixes of all. It checks that every
reading and bolus is there once and that the newest reading is the pump's. `--full` runs it in steps of 10 s, `--old
FILE` an earlier version beside it, `--from FILE` an update on the way.

| 184 pumps, 2 days each (2026-12-16, before the rules for a pump away from the phone) | readings lost | answers whose newest was wrong | boluses lost | there twice |
|---|---|---|---|---|
| 0.24.0 | 29,732 | 16,563 | 1,645 | 2 readings, 167 boluses |
| the first fix (never released) | 3,225 | 2,507 | 178 | 2 readings, 183 boluses |
| now | 24, all in one pump | 0 | 0 | 0 |

0.24.0 loses everything with a pump some 6 to 12 minutes ahead, and hours of it around a corrected clock; with a clock that
stays within 5 minutes it loses nothing. The 24 are "the one doubt left": signed in 3 hours after the pump was set an hour back, with
the stamps listed in order.

`wide()` there draws harder days: the pump away from the phone for 20 minutes to 8 hours while the phone uploads on (its
status's server time moves or stands still: nobody knows which CareLink does), boluses listed up to two hours late, hours
without a sensor, the phone offline, late statuses.

| 200 random days each (2026-12-16) | newest wrong | boluses lost or more than 5 min off | there twice |
|---|---|---|---|
| the pump's clock steady: 0.24.0 | 5,483 | 1,445 | 741 |
| now | 0 | 19, none lost | 0 |
| the clock changed once or twice: 0.24.0 | 6,450 | 1,542 | 1,500 |
| now | 0 | 59 | 4 |

**Where it still errs.** Steady clocks, only when the phone was offline too or a status came minutes late: a first
sign-in on a status 7 min late puts the day's boluses 7 min off (14 of the 19), a pump away while the phone was offline
puts one or two off. In 5 of the 200 days with a changed clock one number is worse than 0.24.0's, by one or two boluses
off or three there twice: the clock changed and a bolus was listed late, or in the first answer after it, 10 min to an
hour off. Two clocks fit such a stamp, and nothing in the answer tells which.

`days.json` (generate.py writes it from the same pumps) is the short version both apps run in their tests.

**Where the line is.** A dose is never left out, and the newest reading never is: a wrong time or a copy for a while is
better than a missing dose or a late low alert. A reading that isn't the newest is left out only when every slot around
it is taken, or in "the one doubt left". Two readings are one only with one value (1 mg/dL, mmol/L rounds): another
value within 2.5 min is another reading, until better ones on both sides show there is no gap.

**Not simulated, for want of a real answer**: the order CareLink lists stamps in after a clock change (all three ways
are), whether it writes them again, what it lists while the pump's clock is being set, which server time CareLink gives
the status of a pump away (both ways are), a value CareLink corrects later, two pumps on one account.

**The span left out, filled (field report, 2026-12-13 evening).** She installed 0.22.0 fresh, after setting the pump
back at about 14:30 in Italy: the live answer mixed both clocks, so everything up to 15:29 was left out (as above), and
the automatic fill ([52 Automatic](52-carelink-history.md#automatic-299-2026-12-13)) looks only at what is older than
the live 24 hours: 00:00–15:30 stayed empty. The fake server replays it (`tz` 2 → 1 at 13:30 UTC, `phone` 1, a fresh
read at 18:00 UTC: readings from 15:00 on, `ambiguousUntil` (now `doubtUntil`) 15:29, today's part the fill looks at: none). Now:

- **Added**: the fill takes the channel's `doubtUntil` as where the live span starts (`fill.json` `liveFrom`), so
  today is asked; a day asked under 2 h ago waits (`retryOpenHours`). The ask reaches today, where the live readings
  are, so the report lines up with them (D7 (1)) and its `New Device Time` row places the hours before the change
  (`carelink-reports.json` `clockChange`; `CareLinkOnlineTest`). For 26 h after such a span a pump the stored readings
  don't line up is left out, never placed by the phone's zone, and its days stay unsettled. `fake.py` writes the
  pump's changes into its report and has `historyLag`.
- **Her phone after the update**: the state 0.22.0 kept holds `ambiguousUntil` (15:29), so the next read's fill asks
  for today; once CareLink's history reaches the live readings after 15:29, the gap fills at the right times, each
  reading once (the import's *already here* rule). Before that, it asks again every 2 hours. No migration.
- **The Mac** reads CareLink alone and has no report import: a span its live read leaves out stays empty there (the
  wearer's Mac follows her phone instead).
- **Discarded**: `TIME_CHANGE` markers (still never seen in her answers); filling the span from the live answer by
  guessing which stamps are old (the reason it was left out).
- **Seen, not fixed here**: her 0.22.0 import of the older days most likely had nothing stored to line up with (the
  live span left out, the notification only from install), so each pump was placed by the phone's zone (Italy, +1)
  while the pump showed Cyprus time (+2) since Dec 5: those imported days are probably an hour late. Check a bolus of
  Dec 5–12 against the pump's history; an import of the same days doesn't replace earlier imported readings.

**Still open** (needs her phone or her answers): whether her v13 answer carries `medicalDeviceTime` /
`lastMedicalDeviceDataUpdateServerTime` (else `activeInsulin.datetime` alone, which docs/49 saw), whether it rewrites
markers' `timestamp` after a change and lists `TIME_CHANGE` markers; a fresh sign-in within 24 hours of a change while
CareLink keeps the old stamps leaves that span out.

#### Debug-only fakes (emulator, no pump)

- **[`tools/minimed-fake/`](../tools/minimed-fake/README.md)** (built). A standalone Gradle app: Kotlin, GPL headers, package `app.mauri.sukrara.fake.minimed`. It has a **synthetic** `system_status_notification` layout with the same view ids, `BC_*`-named strings in en / es / de with our own wording, and its own `sg_rate_*` vector arrows. `adb` broadcasts make it post the ongoing status notification: `--ei mgdl --es unit --ei arrows --es state value|high|low|novalue|updating|reconnecting|message|warmup --es lang --ez double true`, a layout without `sg_value` (`--es layout renamed`), and its `renamed` build is the "update" that renamed `sg_value`. `check.py` runs it against the spike's parser.
  - This exercises the real path end to end: listener → `createPackageContext` → vocabulary → `RemoteViews.apply` → parser → self-check (each with the fake's resources).
  - Sukrara's debug build accepts it through `MINIMED --es package app.mauri.sukrara.fake.minimed`, with `<queries>` in `src/debug/AndroidManifest.xml` only.
- **`tools/carelink-probe/fake.py`** (new, like `librelinkup-probe/fake.py`). Loopback only. It serves discovery, an Auth0-like login page that redirects to `com.medtronic.carepartner:/sso?code=…`, token / refresh (rotation and reuse revocation simulated), `users/me`, `links/patients` and `display/message` with the `SYNTHETIC` curve. Its knobs: `/_fake?offline=1` (the blank payload, then backfill), `rotate=reuse`, `signedout`, `upgrade`, `down`, `role=carepartner`, `sensor=warmup`.

### Password managers (#315, 2026-12-16)

*"The password managers don't work inside Sukrara browser for logging into external services, such as libreview or
carelink."* Looked at on an Android 17 emulator with Chrome 145, a test autofill service that logs which fields it is
asked about, and KeePassDX 4.6.2; made-up accounts on the local fakes, and LibreView's real page signed out.

- **CareLink (Auth Tab): Chrome doesn't ask.** Since Chrome 135 it fills in by itself from the Google account and asks
  another password manager only when its own *Autofill services* page says *Autofill using another service*, whatever
  Android's setting is ([Android Developers](https://android-developers.googleblog.com/2025/02/chrome-3p-autofill-services-update.html)).
  At *Autofill with Google* the fake's fields made no request at all; switched, the same private tab offered and filled
  the sign-in. So the private (ephemeral) tab isn't the cause. Whether Google's own passwords show in it needs a Google
  account: not checked.
- **What Sukrara does**: before the sign-in it reads Chrome's answer (a content provider made for this) and, when
  another service than Google's is on and Chrome won't ask it, says so over the button, with *Open Chrome settings*
  (`BrowserAutofill`). It blocks nothing and goes away once switched.
- **LibreView's page (WebView): it is asked, its list could end up elsewhere.** The page marks both fields
  `autocomplete="off"`; Proton Pass, Bitwarden and KeePassDX read the field's name and type anyway (their sources). But
  the line above the page folded away as the keyboard came up, the page moved under the focused field, and a list
  (instead of the suggestions over the keyboard) stayed where the field had been, over the keyboard or gone. The line
  now stays in a window at least 600 dp tall.

| Left out | Why |
|---|---|
| The WebView for CareLink when Chrome wouldn't ask | the password would be typed in a page Sukrara controls; D5 chose the browser so that it never is |
| Asking in a dialog before the browser opens | a step for people who type the password, or use Google's |
| Naming the password manager | reading its name needs package visibility for every password manager |
| Saying LibreView's site for Sukrara's own sign-in forms (`setWebDomain`) | an app claiming a site that isn't its own is what password managers guard against; the entry saved for Sukrara itself is offered |

### Mac (CareLink only)

| Target | File | What |
|---|---|---|
| SukraraCore | `Model/Source.swift` | `SourceKind.miniMed` (`readings` [carelink] on the Mac), `ReadingRank` += 2, `life` / `wear`; the compiler-driven switches in 14 files (`ServiceIcon`, `SourcePane`, `SensorLifeRows`, `AlsoSaved`, `LeaveLink`, `SetupWindow`, `KeptHistory` id = `careLink:<username>/<patient>`, `NoDataReason`, `WearerStatus`, `NoDataText`, `WidgetWords`, `AlertText`, `Notifier`, `A11y`) |
| | **`CareLink/CareLink.swift`**, **`CareLinkPoll.swift`**, **`CareLinkState.swift`** | pure: the parse, anchoring and markers of `display.json` / `calls.json` / `auth.json` / `discovery.json`; timing |
| | `SensorLives.swift` | `maybeEnd` |
| SukraraShare | **`CareLink/CareLinkApi.swift`** (`CareLinkHTTP` protocol + URLSession), **`CareLink/CareLinkSource.swift`** | actor, generation loop as `LibreLinkUpSource`, single-flight refresh, Keychain write-before-use |
| SukraraApp | **`Windows/Settings/CareLinkSignIn.swift`** | `ASWebAuthenticationSession(url:, callback: .customScheme("com.medtronic.carepartner"))`, `prefersEphemeralWebBrowserSession = true`, anchored to the Settings / setup window. Fallback: a `WKWebView` sheet (`WKWebsiteDataStore.nonPersistent()`, `decidePolicyFor` catches the scheme) |
| | `Windows/Settings/CareLinkRows.swift`, `Setup/SetupFlow.swift` | as `LibreLinkUpRows` / `LibreLinkUpConnect` |
| | `AppModel.swift`, `AppDelegate.swift`, `Launch/LaunchMode.swift` (`Service.careLink`), `Launch/AppServices.swift`, `Launch/DevOnline.swift` (`SUKRARA_DEV_CARELINK=http://127.0.0.1:8767` → `fake.py`, accounts in memory) | start / stop as `syncLibreLinkUp`; only an installed `.normal` build starts it (`LaunchPlan`) |
| Keychain | `MacSettings.careLinkSecretAccount = "careLinkSourceSecret"` via `SecretStoring` | one item, the same JSON as Android |
| Bundle | none | no URL type for Medtronic's scheme. The App Store build already has `network.client`. Verify E4 before building UI |
| Tests | `CoreTests/CareLinkContractTests.swift`, `ShareTests/CareLinkSourceTests.swift`, `AppTests/AppModelCareLinkTests.swift`, `SukraraTesting/FakeCareLinkHTTP.swift`; `SourcesTests` picks up sources.json | |

The states are health.json's online states plus `warmingUp`. The phone's notification states never appear on the Mac's own source; they reach the Mac only as a followed wearer's `st`.

### Tests, checks, docs

| Piece | Automated | Manual (`docs/QA.md`) |
|---|---|---|
| Reader (pure) | `MiniMedReadTest` over `notification.json`; `MiniMedSlotsTest`; `MiniMedHealthTest` | — |
| Extractor + vocabulary + self-check | Robolectric `MiniMedExtractorTest` with a synthetic layout in `:integrations/src/debug/res` (no strings: the text is set at runtime); `MiniMedSelfCheckTest` against the same | **New Q33 MiniMed source**: emulator + `tools/minimed-fake` (every language / unit / arrow / state, double post, access revoked → granted, Sukrara update → rebind, the fake "updated" with a renamed id → `notRecognised`); then her phone (below) |
| Listener lifecycle | Robolectric `ShadowNotificationListenerService` for connect, post, remove and unbind / rebind; `ListenerAccessTest` (install source → restriction), `RestrictedPhaseTest`, `RestrictedStepsTest`, `MiniMedStepTest` (the walk) | Q33: process kill (`am kill`), reboot, revoke in Settings, restricted settings on an APK installed through the package installer |
| CareLink client | `CareLinkContractTest` (MockWebServer) over `carelink/*.json`; refresh race (two callers, one refresh); lost-response retry | Q33 against `fake.py`: sign-in via Auth Tab **and** WebView (an emulator with Chrome < 137 or no Chrome), offline blank → backfill, signed out, upgrade |
| Source + hub | `MiniMedSourceTest` (both channels, D2 snapping, no duplicate after backfill), `NonLinkSourceTest` / `AppSourcesTest` / `SourceRecordLifeTest` rows, `GlucoseHubTest` | Q30 (source picker walk) and Q19 (states and exits) with MiniMed |
| Mac | contract + source + AppModel tests; `SourcesTests` | Q6 panel states; E4 on the App Store build |
| Repo checks | `tools/check/run.sh`: `allow.json` `network_ok` (`core/data/carelink/CareLink.kt`, `integrations/minimed/CareLinkSignInActivity.kt`), `cleartext_ok` (debug `CARELINK` loopback), `queries` (+ CustomTabsService; `ManifestTest`, `verify-apk.sh`); `header`; `strings` (en + es per module); `settings` (gen.py); `debug` + `debug-docs` (`MINIMED`, `CARELINK` in DEVELOPMENT.md "Debug and test code" and the QA.md emulator list); `states` (FEATURES section with *States and exits*); `qa.json` map → Q33 | |
| Parity groups | **fail**: `sources`, `settings`, `protocol-v2`, `alert-spec`, `graph` + `graph-fixtures` (`renew` pump), `strings`. **Not touched**: `trend` (D3), `alerts` / `alert-scenarios` (D4), `formats` (no version change) | |
| Docs | `docs/FEATURES.md`: new "MiniMed 780G as a source (Android: notification + CareLink; Mac: CareLink)" with *States and exits*; edits to Source, Trend arrow (pump arrow as the sensor rate), Treatments (read-only from CareLink), Sensor life (`maybeEnd`), Before the first unlock, Their phone and its source. `README.md`; website `features.mdx` + `es/features.mdx` (one tile each), `privacy.md` + `es/privacy.md` (the notification is read on the phone only; CareLink sign-in with Medtronic, tokens on the device), `android.mdx` / `mac.mdx` (+ es) if they list sources; `docs/49` "In Sukrara" (added; discarded with reasons: the spike's JSON / PNG logging, the whole-resource mask scan, the title characters as the main path, `when` as the reading time); `docs/ARCHITECTURE.md`; DEVELOPMENT.md (fakes); `changes/minimed-source.md` (android + mac, `feature`); Play Data safety (notification content processed on the device, not collected) | |

## Milestones

Each milestone carries its own UI (the design above), strings (en + es), FEATURES.md with *States and exits*, tests
and checks, so each lands complete. Agents in worktrees from `next`, two at a time.

| # | Milestone | Size | After | Device |
|---|---|---|---|---|
| M1 | Contracts + generators (§ Contracts), settings gen, both apps' contract tests (red where code is missing) | M | — | none |
| M2 | **Android notification channel**: reader, extractor, vocabulary, self-check, listener, access / rebind, Developer Options watch, `MiniMedSource` (notification only), setup step *Read MiniMed Mobile*, Settings › Source rows, home / notification / widget reasons, sensor page and the *Is this sensor on your pump?* gate, followers' `st`, `tools/minimed-fake`, debug `MINIMED`. Shippable alone | L | M1 | emulator + fake; then the friend's phone |
| M3 | **Android CareLink channel**: client, sign-in (Auth Tab + WebView), account, poll, treatments (D4), sensor life, combined health, *Add CareLink* and the CareLink page, `tools/carelink-probe/fake.py`, debug `CARELINK` | L | M1 (M2 for the combined health) | emulator + fake; one real sign-in |
| M4 | **Mac CareLink source**: client, sign-in sheet, rows, setup, panel reasons, sensor section | L | M1, M3's fake | Mac against the fake; one real sign-in |
| M5 | README, website Features (en + es), privacy page, docs/49 *In Sukrara*, ARCHITECTURE, change file, QA Q33 walks on both apps | M | M2–M4 | emulator, Mac, the friend's phone |

### Experiments first

| # | Question | How (small) | Changes |
|---|---|---|---|
| E1 | Does MiniMed re-post when nothing changes? How often is there a double post, in what order? Is the grid phase stable across a sensor change and the pump clock? Are the channel and id (7777) stable? Warm-up / no-signal / suspend texts live | 24–48 h on her phone with the spike's listener, logging **times, states and view ids only** (no values) off-repo. **Install without adb** (APK file + *Allow restricted settings*, log shared through the share sheet), so Developer Options stay off and MiniMed's blocker can't fire | `slots.json`: re-post rule, settle, window; `notification.json` messages |
| E2 | Does a second CareLink sign-in (same account + client) end the first session? Auth0 reuse interval (refresh the same token twice within 5 s)? Absolute refresh lifetime (Auth0 default with rotation: 30 days, not extended)? | `cl216.py` with two `CL216_STATE` dirs, on a **care partner account the owner creates and she accepts** (never her own login for tests); a long run for the lifetime | `auth.json`, the "sign in again by date X" state, phone + Mac with one account (the UX must say so) |
| E3 | Auth Tab with a custom scheme against `carelink-login.minimed.eu` (reCAPTCHA, the redirect returned); the WebView fallback (captcha difficulty with and without a Chrome UA; `X-Requested-With`) | emulator, Chrome ≥ 137 vs a non-Auth-Tab browser, the E2 account | D5; whether the UA is overridden (xDrip+ sets a Chrome UA) |
| E4 | `ASWebAuthenticationSession` with `.customScheme` and **no `CFBundleURLTypes`**, in the **sandboxed App Store build** (a reported sandbox failure: Apple forum 808304) and the direct build | a throwaway target in the scratchpad, against `fake.py` and then the real page | the Mac sign-in path (WKWebView fallback if it fails) |
| E5 | CareLink `sg` in mmol/L accounts (mg/dL always?), LO / HI representation, US region discovery / Auth0 config, discovery path 3.6 vs xDrip+'s 3.8 | desk: xDrip+ `CareLinkClient` / `CareLinkDataProcessor`, carelink-python-client, NovaLux notes | `display.json`, `discovery.json` |
| E6 | Medtronic's signing cert SHA-256 | **done 2026-12-12**: MiniMed Mobile 3.4.0 EU, v3 signer *CN=IT Connected Care, O=Medtronic* `e85752c7cc1ef31fa21fd689556b2e589d98b776921ec7c49b70a60139c0c82c` (the `.us` package: check when someone has it) | the pinned certificate |
| E7 | Does the status notification survive Android 15+'s sensitive-notification redaction and user filter changes (Android 13+ filter types)? | emulator with the fake | listener filter docs |

### How fresh the pump's data is (#315)

*2026-12-16 · the owner's friend saw glucose 2 min old beside active insulin 20 min old, and a gap in its graph up to the
fresh number. No new data from her phone: the chain from docs/49's measurements, the cause from the code, Android's
documented clocks and a test of a sleeping phone; her phone's own sleep wasn't measured.*

| Step | Delay after the sensor's reading | Source |
|---|---|---|
| Pump → MiniMed Mobile's notification (glucose, arrow, **active insulin**, shield) | 55–76 s, every 5 min | docs/49 |
| MiniMed Mobile → CareLink | 78–84 s, about 10 s after the notification | docs/49 |
| CareLink → Sukrara, as planned | the newest reading + 5 min + 90 s: the pump 1.5 to 6.5 min old | poll.json |
| CareLink → Sukrara, on a phone that slept | 20 min to an hour and more | below |
| Sukrara → its surfaces | at once (the hub's state is each surface's redraw) | |

- **Cause 1, the call came late.** The channel waited with a coroutine's delay, which runs on the CPU's uptime: *"This
  clock stops when the system enters deep sleep"* ([SystemClock](https://developer.android.com/reference/android/os/SystemClock)).
  Nothing else woke Sukrara for CareLink. MiniMed Mobile wakes the phone for its own reading every 5 min, so a wait of
  300 s needs as many wake-ups as it takes to add up: awake 30 s in each 5 min → a call every **20 min**, 20 s → 30
  min, 10 s → an hour. The glucose stayed fresh because the notification is handed over at the wake-up itself.
- **Cause 2, the gap.** An answer carries one active insulin, the newest, never its history, so a late call leaves a gap
  nothing can fill later; the first point after it had no line to draw, so the number came back and the graph didn't.
- **Not the cause:** Doze's network block (a foreground service keeps its network,
  [AOSP `NetworkPolicyManagerService`](https://cs.android.com/android/platform/superproject/main/+/main:frameworks/base/services/core/java/com/android/server/net/NetworkPolicyManagerService.java)).
  Failures back off 1, 2, 5, 10 min; a 429 waits 10 min or its *Retry-After*.

**Now** (Android; `CareLinkTimer`, poll.json `news`):

- An exact alarm wakes the phone for the call (a broadcast keeps it awake until the call ends, 9 s at most; no wake lock of
  ours), since 2026-12-16 the one alarm every source shares (docs/44 "On a sleeping phone"): after an hour without an answer
  every 15 min. A new reading in the notification moves the call to 15 s
  after it: CareLink has the answer, and the phone and its radio are awake for MiniMed Mobile's own upload. **Still 12
  calls an hour**, with a steady pump: what an awake phone always did.
- **The notification's own active insulin** feeds the number and the graph, offline, about a minute after the pump. CareLink's copy of a
  number already there is left out. The hub takes the newer of the status's and the series'; the status's own time stays, so the
  rate, the modes and *holding* never look fresher than they are (the reason it wasn't fed before, docs/50 I2).
- **A change of its picture, its message or a pump alert** asks after 15 s, and once more 75 s after the change when the answer
  is older than it; at most 6 changes an hour. Whether MiniMed Mobile uploads at a change or only at its next 5-min cycle
  isn't known: then the pause shows with that upload, 1.5 to 6.5 min after it.
- **The Mac** needed neither: `Task.sleep` counts the Mac's sleep, and it has no notification.

**How often others ask.** CareLink documents no limit and no block was found reported. xDrip+: the reading + 5 min + 30 s, then
every 5 min, with an exact alarm and a wake lock ([CareLinkFollowService](https://github.com/NightscoutFoundation/xDrip/blob/e02fd01c1f16fe819a522d83a65e203a1089a41e/app/src/main/java/com/eveningoutpost/dexdrip/cgm/carelinkfollow/CareLinkFollowService.java));
[minimed-connect-to-nightscout](https://github.com/nightscout/minimed-connect-to-nightscout/blob/master/run.js) and
[NovaLux's bridge](https://github.com/NovaLux12/carelink-bridge/blob/d1bab66f03827d4066547004581c007ea3fcb469/USER-GUIDE.md) every 5 min;
[carelink-cumulus-bridge](https://github.com/doctor-schmidt/carelink-cumulus-bridge) every 2 min, *"Do not go below 60"*. The terms
allow ending *"abusive"* use (docs/49), and a signed-out or blocked account would cost her the pump, so Sukrara stays at
12 an hour and spends more only on a change.

**The shield's picture.** MiniMed Mobile's status layout stacks `message_icon`, `auto_mode_shield` and `plgm_state` in one corner;
the shield is drawn in code as a bitmap (also the large icon): the app's resources (3.3.0 EU, names only) hold the plain
shield and its star, `plgm_lgs_state_*`, and no pause or exercise picture to match by name. One public account, an xDrip+ fork by a
780G user ([accea60](https://github.com/mortenfyhn/xDrip/commit/accea6045ee026417a07b28eff9539bb6ab1eff9), January 2026,
read from its own screenshots), says a red stop sign (about 25 % of it near `#df0552`) while delivery is suspended and a green running man (about 26 %
near `#02ff00`) with a temp target. One phone, one app version, nothing on a suspend before a low, a stopped pump or
Safe Basal, which may share the red: **not enough to tell someone their insulin is paused**. So a picture is only a reason to ask.
What would prove it: the diagnostic log now writes one line per change, `minimed shows: auto_mode_shield=117x126 <sign> #rrggbb n% …`,
and one when CareLink's words change, `carelink pump: AUTO_BASAL TEMP_TARGET`. A few days of them from her phone
(*Copy report*, only those two kinds of line) say which picture goes with which state, with no reading, name or picture in them. Never pause the pump for it:
the pauses and temp targets of normal days are enough.

**Opening the official app at the sensor's end.** MiniMed Mobile starts an Instinct, but its sensor pages (`ApplyNewSensorActivity`,
`ScanNewSensorActivity`) aren't exported, and its one link is CareLink's registration (`carelink://www.carelink.com/registration`): only its front page can be opened
(its manifest, 3.3.0). Juggluco and the Libre app get the same: their launcher page. Not on this phone: Settings › Source, as before;
a store page would be wrong where the app is on another phone.

### Room for the pump round (docs/50), without building it

**Built since (docs/54 I2, docs/50 "In Sukrara" I2):** CareLink's pump data feeds the pump hub as the `minimed` source
(`contracts/sources/carelink/pump.json`): active insulin, SmartGuard / Safe Basal / suspends / Temp Target, automatic
doses, every bolus's details (an `UNDETERMINED` one as the unconfirmed ball pile, never a treatment), the reservoir and
both batteries. CareLink polls every 5 min whether the notification is live or not (`slow_s` dropped: the pump's doses
and states come only from CareLink). The pump's alerts (#288) are read by MiniMed's own titles, not yet seen live (docs/50 "In Sukrara" #288); the trend follows the pump (#289).

- **Active insulin, SmartGuard, reservoir, batteries, alarms**: parsed now and held in the typed state as a `PumpSnapshot` (value + time + channel), with no UI. The pump round moves them into `:core:model` `PumpState` and a `pump` hub flow, adds a slot on the card (`graph` group), and puts them on the wire for followers (**sharing v4**, `formats.json`).
- **Automatic doses**: not stored this round (D4). The pump round adds a treatment kind or a `pump_events` table, so one DB bump (a history wipe). Import history can't restore MiniMed history (CareLink holds 24 h), so the pump round should land early, or add a CareLink CSV export reader to *Import history › File* first.
- **Pump alerts** (the `alarm_alert_notification_big` layout): built in #288 with MiniMed's own titles by resource name (`contracts/sources/minimed/alerts.json`); the alert's own time (`notification_time`) isn't parsed, the post's time is the alarm's.
- **Trend "pump arrow first"** (decision 7): a `contracts/trend` change, both apps.

### Risks

| Risk | Mitigation |
|---|---|
| A MiniMed update renames ids, strings or drawables | The on-phone self-check before trusting a version; `notRecognised` / reduced states; CareLink keeps working |
| Refresh-token reuse revokes the session (a crash between the token answer and the write; two devices; a restored backup) | write-before-use, a single-flight `Mutex`, the secret never exported; E2 measures the reuse interval |
| The same CareLink login on the phone and the Mac signs each other out; the CareLink Connect app on the same account too | E2 confirms it. The UX says so: the Mac follows the phone through Sukrara, or uses a care partner account |
| Medtronic refuses an `appVersion` / discovery version, or maintenance (2026-12-18 17:00–17:45) / outages | `retired` → `stopped` ("an update of Sukrara may fix it"), constants in `poll.json`, 5xx → `unreachable`. The notification channel is unaffected |
| GitHub builds: restricted settings block notification access; OEMs that don't rebind | the three steps from the install source ("Restricted settings"), the rebind watchdog, Q33 on a file-installed build |
| A testing session with adb triggers MiniMed's Developer Options blocker on her phone | E1 / M6 without adb; `DevOptionsWatch` warns her |
| A wrong value from a misread notification | refuse, never guess (range, unit, title cross-check); the self-check; the pinned certificate |
| Times on the phone's clock vs CareLink's server-anchored grid | snapping uses CareLink's offset mapped to the phone clock; the existing `clockBehind` state covers a wrong clock |
| Regulatory / terms | read-only viewer, no dose advice (docs/50 §9); the public client and the person's own password (docs/49 "Identity", the owner's call) |

## QA walks

Access off → on → revoked from system settings mid-use; GitHub vs Play build (restricted); Sukrara updated while
MiniMed runs (rebind); MiniMed updated (check passes / fails on a doctored layout); phone language es / de, MiniMed in
mmol/L with Sukrara in mg/dL; *Above 400* / *Below 40* → HI / LO; double post = one reading; a steady value for 15 min
= three readings; pump out of range 10 min (no-data alert counts from the last reading's time); flight mode 15 min
(notification keeps coming, CareLink blank, backfilled on reconnect, no duplicate on the chart); CareLink signed out
by a second sign-in; care partner with two patients; region US; switching to Nightscout and back (access and token
kept, *Also saved* rows); *Pair new sensor* gate; follower over relay and Bluetooth seeing each reason; Mac sign-in
with Reduce Motion and VoiceOver; TalkBack through the checklist.

## Later

One issue each: active insulin on every surface (#285); the insulin lane and automatic doses, never quieting alerts
(#286); pump status (#287); MiniMed's pump alerts (#288); the pump's arrow first (#289); which app rings (#290);
sensor start from MiniMed's warm-up message (#291); other apps on the same reader (#292); the pump-care round of
[50](50-pump-users.md) §5–6 (#293). The EU Data Act request joins #230's item.

## Sources

Product design:

1. CareLink Connect reviews: [App Store US](https://apps.apple.com/us/app/carelink-connect-us/id1535972481?see-all=reviews&platform=iphone), [App Store AU](https://apps.apple.com/au/app/carelink-connect/id1467892577), [Google Play](https://play.google.com/store/apps/details?id=com.medtronic.diabetes.carepartner&hl=en)
2. Medtronic: [Setting up CareLink Connect](https://www.medtronicdiabetes.com/customer-support/minimed-780g-system-support/setting-up-carelink-connect-app), [How care partners follow](https://www.medtronicdiabetes.com/res/docs/How-to-set-up-care-partners.pdf)
3. [AuthTabIntent](https://developer.android.com/reference/androidx/browser/auth/AuthTabIntent), [passkeys architecture (Auth Tab, Chrome 137)](https://developer.android.com/identity/passkeys/architecture)
4. [ASWebAuthenticationSession.Callback.customScheme](https://developer.apple.com/documentation/authenticationservices/aswebauthenticationsession/callback/customscheme(_:))
5. [RFC 8252 §8.12](https://www.rfc-editor.org/rfc/rfc8252.txt)
6. [xDrip4iOS CareLink follower](https://xdrip4ios.readthedocs.io/en/latest/connect/careLink/) (dedicated care partner account; Medtronic's page); xDrip+ [#3105 browser login](https://github.com/NightscoutFoundation/xDrip/discussions/3105), [#4318](https://github.com/NightscoutFoundation/xDrip/discussions/4318), [#4281 Instinct → Companion App](https://github.com/NightscoutFoundation/xDrip/discussions/4281); [nightscout-connect #83 login broke](https://github.com/nightscout/nightscout-connect/issues/83); [carelink-bridge #12 MFA](https://github.com/NovaLux12/carelink-bridge/issues/12)
7. xDrip+ companion with MiniMed: [#2609 language](https://github.com/NightscoutFoundation/xDrip/discussions/2609), [#3365 5-min delay on IOB change](https://github.com/NightscoutFoundation/xDrip/discussions/3365), [#4316 German IOB](https://github.com/NightscoutFoundation/xDrip/discussions/4316); [InsulinPumpLife: restricted setting, arrows don't match](https://insulinpumplife.com/diabetes-tips/how-i-got-my-blood-glucose-on-my-oneplus-watch-face-using-xdrip-app/); [Strimma companion (post time as reading time, own trend)](https://strimma.org/data-sources/companion/)
8. [ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS (API 30)](https://learn.microsoft.com/en-us/dotnet/api/android.provider.settings.actionnotificationlistenerdetailsettings?view=net-android-34.0); [fallback note](https://github.com/eric11yothelast-Hwanshen/PhantomCheck/issues/288)
9. [Google: Allow restricted settings](https://support.google.com/android/answer/12623953)
10. Listener rebind after updates: [listenbrainz #772](https://github.com/metabrainz/listenbrainz-android/issues/772) / [PR #773](https://github.com/metabrainz/listenbrainz-android/pull/773), [kRon PR #21](https://github.com/arontz/kRon/pull/21), [NotificationListenerService](https://developer.android.com/reference/kotlin/android/service/notification/NotificationListenerService)
11. [M3 motion physics](https://m3.material.io/styles/motion/overview/how-it-works)
12. [Android haptics principles](https://developer.android.com/develop/ui/views/haptics/haptics-principles), [HapticFeedbackConstants](https://developer.android.com/reference/android/view/HapticFeedbackConstants)
13. [Apple HIG Motion](https://developer.apple.com/design/human-interface-guidelines/motion) (summarised via [reduced-motion notes](https://gist.github.com/robertpenner/19812c7c6e51cdefee8e55c231090ed6))
14. Measured facts: /Users/blue/Projects/sukrara/docs/49-minimed.md (notification, CareLink, offline test, self-test, Developer Options), docs/50, docs/44, FEATURES.md

Engineering:

- Auth Tab: [AuthTabIntent API](https://developer.android.com/reference/androidx/browser/auth/AuthTabIntent), [passkey / Auth Tab architecture](https://developer.android.com/identity/passkeys/architecture) (androidx.browser 1.9+, Chrome 137+, falls back to a Custom Tab, which needs the intent filter)
- xDrip+ CareLink WebView login: [CareLinkAuthenticator.java](https://github.com/NightscoutFoundation/xDrip/blob/master/app/src/main/java/com/eveningoutpost/dexdrip/cgm/carelinkfollow/auth/CareLinkAuthenticator.java) (WebView, Chrome UA, discovery `…/v13/discover/android/3.8`), [CareLinkDataProcessor.java](https://github.com/NightscoutFoundation/xDrip/blob/master/app/src/main/java/com/eveningoutpost/dexdrip/cgm/carelinkfollow/CareLinkDataProcessor.java) (imports every INSULIN marker), [#3105 captcha](https://github.com/NightscoutFoundation/xDrip/discussions/3105), [#4318 Auth0](https://github.com/NightscoutFoundation/xDrip/discussions/4318)
- RFC 8252 §8.12 (embedded user agents): [rfc-editor.org/rfc/rfc8252](https://www.rfc-editor.org/rfc/rfc8252#section-8.12)
- ASWebAuthenticationSession on macOS: [AppAuth-iOS #715](https://github.com/openid/AppAuth-iOS/issues/715) (headerdoc: register the scheme **or** pass it as `callbackURLScheme`), [Apple forum 808304](https://developer.apple.com/forums/thread/808304) (fails silently in a sandboxed app), [Apple forum 679251](https://forums.developer.apple.com/forums/thread/679251)
- Auth0 rotation: [Configure Refresh Token Rotation](https://auth0.com/docs/secure/tokens/refresh-tokens/configure-refresh-token-rotation) (leeway off by default), [reuse within the interval](https://support.auth0.com/center/s/article/Failed-token-exchange-when-reusing-an-older-refresh-token-within-leeway-period)
- Restricted settings: [Android Authority, Android 15](https://www.androidauthority.com/android-15-restricted-settings-sideloading-3481098/), [9to5Google](https://9to5google.com/2024/09/12/android-15-sideloaded-apps-restrictions/)
- Restricted settings in AOSP and elsewhere (#216, cited in "Restricted settings" above): [R1] the menu only after a refusal: [AppInfoDashboardFragment (17)](https://android.googlesource.com/platform/packages/apps/Settings/+/refs/heads/android17-release/src/com/android/settings/applications/appinfo/AppInfoDashboardFragment.java), [ActionDisabledByAppOpsDialog (14)](https://android.googlesource.com/platform/packages/apps/Settings/+/refs/heads/android14-release/src/com/android/settings/ActionDisabledByAppOpsDialog.java), [EnhancedConfirmationDialogActivity (17)](https://android.googlesource.com/platform/packages/modules/Permission/+/refs/heads/android17-release/PermissionController/src/com/android/permissioncontroller/ecm/EnhancedConfirmationDialogActivity.kt); [R2] the op is read-restricted: [AppOpsManager](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android17-release/core/java/android/app/AppOpsManager.java), ECM a system API: [system-current.txt](https://android.googlesource.com/platform/packages/modules/Permission/+/refs/heads/android17-release/framework-s/api/system-current.txt); [R3] which installs: [EnhancedConfirmationService (17)](https://android.googlesource.com/platform/packages/modules/Permission/+/refs/heads/android17-release/service/java/com/android/ecm/EnhancedConfirmationService.java), [InstallPackageHelper (13)](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android13-release/services/core/java/com/android/server/pm/InstallPackageHelper.java), [InstallRepository (the package installer's source)](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android17-release/packages/PackageInstaller/src/com/android/packageinstaller/v2/model/InstallRepository.kt), [ComputerEngine (`getInstallSourceInfo`)](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android17-release/services/core/java/com/android/server/pm/ComputerEngine.java), the strings: [PermissionController en](https://android.googlesource.com/platform/packages/modules/Permission/+/refs/heads/android17-release/PermissionController/res/values/strings.xml) / [es](https://android.googlesource.com/platform/packages/modules/Permission/+/refs/heads/android17-release/PermissionController/res/values-es/strings.xml), [Settings en](https://android.googlesource.com/platform/packages/apps/Settings/+/refs/heads/android17-release/res/values/strings.xml) / [es](https://android.googlesource.com/platform/packages/apps/Settings/+/refs/heads/android17-release/res/values-es/strings.xml); [R4] trusted installers: [enhanced-confirmation.xml](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android17-release/data/etc/enhanced-confirmation.xml) (empty in AOSP), [Rubify #4 (adb install restricted on an Android 16 tablet)](https://github.com/V-inn/Rubify/pull/4), [F-Droid's session installer (`PACKAGE_SOURCE_STORE`)](https://github.com/f-droid/fdroidclient/blob/bad280d9b8ae5fabfc20ff9631bc47a25b309bf7/app/src/main/kotlin/org/fdroid/install/SessionInstallManager.kt); [R5] One UI / HyperOS: [CleanBrowsing](https://cleanbrowsing.org/support/mobile/disable-restricted-settings-android), [Samsung Community](https://us.community.samsung.com/t5/Discussions/Restricted-Settings-missing/m-p/3125819), [HyperRear](https://github.com/Nerzouille/HyperRear-Unlocker); [R6] other apps: [xDrip+ #2627](https://github.com/NightscoutFoundation/xDrip/discussions/2627), [AAPS docs](https://androidaps.readthedocs.io/en/latest/CompatibleCgms/DexcomG7.html), [Gadgetbridge wiki](https://codeberg.org/Freeyourgadget/Gadgetbridge/wiki/Notifications), [KDE Connect](https://discuss.kde.org/t/kde-connect-on-android-wont-allow-device-app-notifications-permission/2077), [Kvaesitso](https://kvaesitso.mm20.de/docs/user-guide/troubleshooting/restricted-settings.html), [GlucoDataHandler #329](https://github.com/pachi81/GlucoDataHandler/issues/329)
- Listener rebind: [listenbrainz-android #772](https://github.com/metabrainz/listenbrainz-android/issues/772) / [#773](https://github.com/metabrainz/listenbrainz-android/pull/773), [kRon PR #21](https://github.com/arontz/kRon/pull/21) (component toggle)
- Android 17 Advanced Protection only blocks AccessibilityService, not listeners: [Android Authority](https://www.androidauthority.com/android-17-beta-2-advanced-protection-mode-accessibility-apps-3648860/)
- MiniMed packages `.eu` / `.us`, one signing key: [APKPure eu](https://apkpure.com/minimed%E2%84%A2-mobile/com.medtronic.diabetes.minimedmobile.eu/download), [APKPure us](https://apkpure.com/minimed%E2%84%A2-mobile-us/com.medtronic.diabetes.minimedmobile.us/download/2.9.0) (mirrors; E6 confirms on her phone)
