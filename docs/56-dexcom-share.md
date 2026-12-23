# 56 · Dexcom: Dexcom Share, and its app's notification

Issues #230, #213. Contract: [`contracts/sources/dexcomshare`](../contracts/sources/dexcomshare) (Share)
and every shared file that names the sources; the notification's own comes with it. Checked 2026-12-22.
Nobody here has a Dexcom: nothing below was tried on a real account or sensor, and Dexcom's servers were never called.

**Built: Dexcom Share, on Android and the Mac** ([In Sukrara](#in-sukrara)). **Not yet: the Dexcom app's notification.** It is designed
here and comes in a pull request of its own, because it changes when *No data* rings.

## In half a page

**What the person gets.** Glucose, arrow and Sukrara's alerts from a Dexcom, besides Nightscout and Juggluco, in two ways, and a third to come:

| Way | Where | Internet | Past readings | Asks for | Sensors | State |
|---|---|---|---|---|---|---|
| **The sensor**, beside the Dexcom app ([23](23-sensors.md)) | Android | no | since the last contact | the Dexcom app on the same phone | G7, G7 15 Day, ONE+, Stelo; G6 and ONE only **in place of** the app | built, *Untested* |
| **The Dexcom app's notification** | Android, your own | no | none | notification access, the app's always-on notification (*Quick Glance* in the G7 and ONE+ apps) | G6, G7, G7 15 Day, ONE+ | not built yet: a later pull request |
| **Dexcom Share** | Android, Mac | yes | 24 h | the wearer's own Dexcom sign-in, Share on with a follower | G6, G7, G7 15 Day, ONE+ | built, *Untested* |

- **A Mac without Sukrara on any phone**: Dexcom Share alone puts the glucose, the graph and the alerts in the menu bar;
  treatments are logged on the Mac, as with LibreLinkUp.
- **The notification will have holes**: it doesn't say when its glucose was measured, so a number that repeats isn't a new
  reading, and a steady glucose shows as *late*. When that rings *No data* is settled with it. It suits a G6
  beside its app; a G7 or ONE+ is better read by Bluetooth.
- **A parent** reads a child's Dexcom with Dexcom Share and the child's sign-in: Dexcom Follow can't be read (D2).
- **It can't**: say when the sensor started or ends (the person sets it), bring treatments or Dexcom's alarms, read a
  Dexcom ONE or a Stelo through Share (they have none), or be faster than the phone's upload.
- **Dexcom's terms** forbid other apps from signing in, and allow it to suspend an account (no case found). Every open client
  also sends Dexcom's own `applicationId` (D9). **Decided by the owner, 2026-12-22**: "the singin concern is fine, i take the
  risk (that is very little actually)". So it ships. **2026-12-23**: the sign-in form says it too, in both apps, not only
  the website and the README, so the person reads it before signing in.

**Decided, the owner's to overturn in review** (the reasons are under [Decisions](#decisions)):

1. **D1** Three separate sources, not one *Dexcom* with channels like MiniMed.
2. **D3** One sign-in per tap, in the country the person says; never a second region by itself.
3. **D5** A refused saved password is tried once more after 15 min, then never again, whatever comes in between.
4. **D8** Tidepool: sent unless turned off, one switch.
5. **D10** Another Dexcom account asks whether it is the same person before anything is read.

## Does it still work? Yes

Third-party apps read Dexcom Share at the end of 2026: an Android app reading every 5 minutes
([harmonichq/android #4](https://github.com/harmonichq/android/issues/4), 17–18 December), nightscout-connect's Share
code changed on 20 December ([88787c3](https://github.com/nightscout/nightscout-connect/tree/88787c3)), an account
outside the US ([naensom #24](https://github.com/nicklasjepsen/naensom/issues/24), October),
[Nocturne](https://github.com/nightscout/nocturne) and [JugglucoNG](https://github.com/ctqvva/JugglucoNG) (autumn). No
announcement of an end was found.

**It breaks for hours, a few times a year**: 15 October 2025
([GDH #255](https://github.com/pachi81/GlucoDataHandler/issues/255)); January and March 2026; 17 June 2026, every
third-party app for part of a day while Dexcom Follow worked ([GDH #324](https://github.com/pachi81/GlucoDataHandler/issues/324));
9 July, one report ([GDH #335](https://github.com/pachi81/GlucoDataHandler/issues/335)). What the servers answered then
isn't written down.

## How Dexcom Share works

*Code* = read in the source of pydexcom ([3447aa0](https://github.com/gagebenne/pydexcom/tree/3447aa0)), nightscout-connect
(88787c3), LoopKit ([3f26e91](https://github.com/LoopKit/dexcom-share-client-swift/tree/3f26e91)), GlucoDataHandler
([3c5715c](https://github.com/pachi81/GlucoDataHandler/tree/3c5715c)) or xDrip+; *app* = the resources of Dexcom G7 2.16.0;
*reported* = by users; *unknown* = nobody says.

| | Fact | From |
|---|---|---|
| Calls | POST `AuthenticatePublisherAccount` → account id · `LoginPublisherAccountById` → session · `ReadPublisherLatestGlucoseValues` → readings | code |
| Servers | US `share2.dexcom.com` · elsewhere `shareous1.dexcom.com` · Japan `share.dexcom.jp`. Which other countries of Asia use Japan's: *unknown* | code |
| Wrong server | the answer of a wrong password | code, [pydexcom #71](https://github.com/gagebenne/pydexcom/issues/71), [#88](https://github.com/gagebenne/pydexcom/issues/88) |
| Name | username, email, or phone with + and country code. Some accounts take only the username ([pydexcom #91](https://github.com/gagebenne/pydexcom/issues/91)) | code, reported |
| Whose account | the wearer's own. A Dexcom Follow account is refused; a parent's main account signs in and has no glucose, the child's dependent account has it ([pydexcom #60](https://github.com/gagebenne/pydexcom/issues/60)) | reported |
| Share off, no follower | signs in, answers `[]` ([pydexcom #86](https://github.com/gagebenne/pydexcom/issues/86)). The app: *"To activate Share, invite your first Follower."* Oneself can be it; at most 10 | reported, app |
| Session | others renew it after 8 or 24 h; its real length: *unknown*. Its end: HTTP 500 `SessionIdNotFound` / `SessionNotValid`, or nothing at all | code |
| Several devices | each has its own session; no conflict | reported (GDH #311) |
| Refused | HTTP 500 with a `Code` (`AccountPasswordInvalid`…), never which part is wrong | code |
| Lock | after some refusals in a row (how many: *unknown*) `SSO_AuthenticateMaxAttemptsExceeded`, for 10–15 min without tries ([Nightscout](https://nightscout.github.io/uploader/setup/)), also in the Dexcom app itself | code, reported |
| Reading | `WT` (UTC ms), `Value` mg/dL (39 low, 401 high), `Trend` by name or number; newest first; at most 1440 min and 288 | code |
| Doubles | a phone and an Apple Watch both upload: one reading twice within a second ([pydexcom #95](https://github.com/gagebenne/pydexcom/issues/95)) | reported |
| How late | *unknown*: no figure published. Others ask 10 to 36 s after the reading is due | code |

**Terms.** Dexcom's [App Terms of Use](https://www.dexcom.com/en-us/legal/app-terms-of-use) (1 November 2025: §1.6, §2,
§6) forbid sharing the password and connecting other apps, and allow suspending the account; the
owner accepted it, and the sign-in form says it (D9). **Stores:** GlucoDataHandler
(Google Play) and GlucoseBar (Mac App Store) ship Share. Dexcom's official API gives readings 1 to 3 h late.

**What people want**: a Dexcom in the Mac's menu bar has at least five small apps, all on Dexcom Share
([GlucoseBar](https://glucosebar.t1d.tools/), [Tidebar](https://github.com/JustinFay01/Tidebar),
[DexcomMenuBar](https://github.com/doodaddude/DexcomMenuBar), [Sugarcane](https://github.com/yuvalezrati/sugarcane),
[DexBar](https://github.com/SucculentGoose/dexbar)).

## The person's way through it

**Before.** Someone with a Dexcom opens *Choose source* and has to pick between rows with one brand (two now, three
with the notification). What tells them apart is where the Dexcom app is, so each row says it: on this phone → the sensor (later
also the app's notification); on another phone, an iPhone, or a Mac → Dexcom Share.

| Moment | What happens |
|---|---|
| Choosing | *Your sensor* first (offline, fills gaps), then the app on this phone (to come), then the online account: the owner's order (#213). No *Recommended* while none is confirmed; every row says *Untested*. The Dexcom pairing page has a way out: *Is the Dexcom app on another phone, or an iPhone? Use Dexcom Share* |
| Signing in | country, name, password. One tap, one try. Nothing of the old source changes until it connects |
| Refused | says that Dexcom doesn't tell which part is wrong, and names the three; after the second in a row, that more tries lock the account in the Dexcom app too |
| Locked | says until when (15 min later), and the button is greyed until then for that account; another name or country can be tried (a parent who locked their own types the child's) |
| Signed in, no glucose | its own step: what to look at in the Dexcom app, *Try again*, *Use it anyway*, *Change account* |
| First reading | the last 24 h at once; the history step offers Tidepool or a file for more, never twice (one rule for doubles) |
| Sensor | *Which sensor?* and *Started* on Android's Sensor page, for your own; the Mac's source page has *Started*, whoever wears it. 10 or 15 days. Past its end the readings go on for up to 12 h: *Replace in Dexcom app* beside the value; *Sensor ended* once they stop. A Mac's notice says only *No readings*, as the start was set by hand, and *No data* rings there when Dexcom stops answering (alerts SPEC §1, §10) |
| Days of use | a reading about a minute after the sensor's, if the phone uploads at once; a missed one is asked for 3 times, then with the next |
| Late, nothing new | the last reading's time and what to look at: that phone and its internet. *No data* counts from the reading's own time |
| Back after a gap | the missing readings fill the graph; only the newest is judged (`contracts/alerts/scenarios/dexcomshare.txt`) |
| Password changed | *signed out* at once on home, Source and followers; one quiet try 15 min later (D5); *Sign in again* keeps country and name |
| Dexcom down | *Dexcom doesn't answer*, tries again by itself, `status.dexcom.com` on the Source page |
| Changing to or from it | the history stays. The better copy of each reading wins: sensor > this phone's app > online |
| A parent | Dexcom Share with the **child's** account. Someone else's glucose is never uploaded or shared on |
| Leaving | *Sign out* (confirmed): the readings stay, no glucose arrives until another source. Another source keeps the account under *Also saved*, with *Sign out* there |

**States and exits** (Share): *not signed in* → sign in · *signing in* → cancel · *refused* → correct it · *locked* → wait, or
another source · *no glucose* → check, try again, use it anyway, change account · *connected* → sign out, change account,
another source · *late / nothing new / no internet / no answer* → by itself, or *Try again* (not while late) · *signed out* → sign in again · *stopped*
(the service gone) → an update, or another source · *another account* → same person, someone else, cancel.

**Alerts** (#213, 20 November: "not at the right moments"). What was found then was Android asleep: the calls came late,
so every alert did; fixed in #315 and #332 ([44](44-external-sources.md) "On a sleeping phone"). The new source uses the same timer
(`Wakes`, `SleepPoll`). A 5-minute reading some minutes late was already covered by `scenarios/online.txt`; two
timelines are new. What stays: with one reading each 5 min an alert can come up to 5 min after the glucose crosses, and
the Dexcom app, which hears the sensor itself, rings first.

## Decisions

| # | Decided | Why | Instead of |
|---|---|---|---|
| D1 | **Separate sources**: `sensor` (Bluetooth), `dexcomApp` (its notification on this phone, yours only), `dexcomShare` | MiniMed is one source because its halves complete each other: only CareLink has the boluses and the sensor's end. Here each way brings the same glucose, so nobody needs two. MiniMed's pair also cost: it had to be shown as two rows after all, with a stored choice, a tip for the wrong pick and a table of which half speaks ([51](51-minimed-source.md)). And a password nobody needs isn't asked for | one *Dexcom* source with three channels. It would let Share fill the notification's holes, the one real gain. Not now: whoever signs in to Share has every reading already. `dexcom-app` ranks above `dexcom-share`, so Share can still become its channel |
| D2 | **Dexcom Follow isn't read** | it does have a *Quick Glance* notification since 1.4.0, but as one text, *name, number, arrow*: no unit, and nothing certain about whose it is. A person acts on that number | guessing the unit from the number |
| D3 | The person says the **country of residence** (Dexcom's words for it; the device's country preselected) and one tap makes one try | a wrong server looks like a wrong password, and refusals lock the person's own Dexcom app | trying each server in turn (what some apps do) |
| D4 | The session is used until refused, then one sign-in in the same round, never two. After 3 answers to the readings call that nobody knows (401, 403, a page, a new code), one new session is asked for, at most once an hour; the old one stays unless Dexcom gives another | its length is unknown; fewest sign-ins. How it ends is known only from other clients' code: ended in another way, the kept one would be used for ever while a new sign-in works | renewing by the clock · renewing while Dexcom is down (5xx) |
| D5 | A refused saved password: *signed out* at once, **one** more try after 15 min, then only the person | a server in trouble may refuse good passwords, and at night nobody retypes one; two refusals are below what others allow (nightscout-connect stops at 3). Refusals and locks are counted apart, and only a sign-in Dexcom takes clears them: a lock between two refusals made each the first again, without end | never (LibreLinkUp's rule) · every round (locks) |
| D6 | Asks when the next reading is due plus a **learned margin**: 20 s at first, half way towards what it finds, sooner again when in time. A missing one after 30, 60 and 90 s | the lag is unknown, so it is measured. About 14 calls an hour; `poll.json` `simulated` | fixed 5 min (up to 5 min late) · every minute |
| D7 | `life` *none*: a manual start, 10 or 15 days, 15 until said; one length for both Dexcom sources | too short a length would call the sensor ended and keep *No data* quiet | guessing the start from the first reading |
| D8 | **LibreView no, Tidepool on** with one switch, Nightscout, Health Connect, followers and Garmin yes, broadcasts no; no tip about the clinic | Tidepool links Dexcom itself only in the US ([FAQ](https://support.tidepool.org/hc/en-us/articles/21415013012756)), as with LibreLinkUp, whose switch this copies; Clarity has the clinic's copy already | Tidepool off (MiniMed's rule): most people outside the US would find it empty |
| D9 | Sends the `applicationId` every client sends, and `User-Agent: Sukrara/<version>` | **the owner, 2026-12-22: accepted, with the sign-in Dexcom's terms forbid; 2026-12-23: the form says that they do.** The id names the Share service; without it there is no answer. [27](27-tidepool.md) and [23](23-sensors.md) reject another app's **identity**; here only the id is Dexcom's, as with LibreLinkUp's product header. nightscout-connect also sends its own name and works | posing as Dexcom's app · no Share at all |
| D10 | The identity is `<region>:<account id>`. Another one asks first: *same person* keeps the history, *someone else* parts it: Android deletes it after asking, the Mac keeps it apart, as each does for its other online sources | Share says no name, so a new account of the same person can't be told from another person | LibreLinkUp's rule (another id is another person): it would delete a person's history for a new account |
| D11 | Both apps ring as with any online source; the rings aren't delayed | decided already for online sources | |

**Joined the round besides Share**: the rows told apart; the way out of the pairing page; *Which sensor?* with the Dexcoms; the
Dexcom ways beside an Omnipod 5 or a Tandem. The notification left it, for a pull request of its own.

## Left out

| What | Why | What would unblock it |
|---|---|---|
| The Dexcom app's notification | it changes when *No data* rings, in both apps, on facts nobody has seen on a real phone | its own pull request, reviewed apart |
| Clarity's file in *Bring your history back* | its columns are documented in English only; other languages' headers and mmol/L files aren't | one real export, anonymised, best in Spanish |
| Share filling the notification's holes | D1 | someone who uses the notification and misses it |
| Dexcom Follow's notification | D2 | a real one from each unit setting, with two Sharers |
| Stelo and Dexcom ONE through the notification | their apps post no glucose in it | Dexcom |
| Dexcom's own broadcast (what AAPS reads) | needs a patched app or Dexcom's permission | — |
| Dexcom ONE and Stelo through Share | they have no Share ([diaTribe](https://diatribe.org/diabetes-technology/continuous-glucose-monitors)) | Dexcom |
| A G6 read beside its app | the G6 takes one phone; the free slot is the receiver's | a G6 wearer |
| Which Asian countries use Japan's server | sources disagree | an account from one of them |
| Reading Dexcom's status page | what it says of Share in an outage is unknown: a link is enough | an outage watched |

## Untested, and how someone with a Dexcom can test it

Needs: the Dexcom app with Share on and one follower (oneself is fine). In this order, 20 minutes in all:

1. Sign in with the username, then with the email. Which one works, and the country chosen.
2. The last 24 h appear; compare 3 readings and arrows with the Dexcom app.
3. *Help and feedback* › *Report a problem* after a day: the log has the lag of each reading and how often a session ended.
4. The phone with the Dexcom app in flight mode for 20 min, then back: one *No data*, and the gap fills.
5. **Not** the lock: never try wrong passwords on a real account.

## In Sukrara

Dexcom Share, both apps, 2026-12-23 (#230). What each does: [FEATURES.md](FEATURES.md#dexcom-share-as-a-source-both-apps). Walked only
against a local fake (`tools/dexcom-share-fake`) and synthetic fixtures.

**Added**

- **The contract** (`contracts/sources/dexcomshare`, with the shared files that name the sources): the sign-in, one round's calls, the
  timing, the readings, two alert timelines. Both apps run the same cases. No alert rule changed.
- **Android**: the source, its sign-in step for yours and someone else's, its page, the no-glucose step, *Is it the same person?*, the
  Tidepool switch, the way out of the pairing page, *Which sensor?* with the Dexcoms, and its row on an Omnipod 5's and a Tandem's
  page.
- **The Mac**: the source with a treatment log of its own, setup, Settings › Source, the panel's and widgets' reasons, the map, and the
  greyed Dexcom sensor row that names Dexcom Share.
- **The model of the notification** (`dexcomApp`: its id, rank, map and follower states), so the shared contract tests pass and a
  Mac can name it. No app offers it or reads it.

**After the review of 2026-12-23**, before the pull request: a lock between two refusals gives no new try; a lock is of its account
alone (Android); odd answers ask for one new session; the Mac, coming back from another source, says nothing of Dexcom's and rings no
high or low before its first answer (*No data* counts from the moment the account is used, #353); Android's home never calls another source's reading Dexcom Share's; an account used without glucose is a new
start of the source on Android (without one it isn't started), so *No data* counts from there; *Try again* on *nothing new* in both apps;
on the Mac, Return in *Is it the same person?* cancels.

**After the second walk of 2026-12-23** (Android, on an emulator against the fake), mostly for every online source: a source's last reading is
only its own; with nobody signed in, home asks to sign in and not to pair a sensor, and Source says so; a source that is set up
is asked about before another replaces it, whatever it has brought; the keyboard goes when *Sign in* is tapped; a step with a title of its own comes whole.

**Where the two apps differ, on purpose**

| | Android | Mac | Why |
|---|---|---|---|
| *Someone else* | deletes the earlier history, after *Export CSV first* | keeps it apart, and it comes back with its account | as each does for its other online sources |
| The sign-in's text | one for yours, one for someone else's | one for both | the Mac doesn't ask whose glucose it is |
| The sensor's start by hand | only for your own | whoever wears it | on Android it also drives your reminders |

**Discarded or left for later**

- **The Dexcom app's notification**: a later pull request ([Left out](#left-out)).
- **One row *Dexcom* before its ways** on the pump pages: with two ways it was only one tap more, so each way is its own row.
- **One Dexcom source with channels** (D1), **reading Dexcom Follow** (D2), **trying each server** (D3), **sending to LibreView or by
  broadcast** (D8): the reasons are in the table above.
- **Asking the Mac's person whose glucose it is**: decided against for every source (2026-11-18).
- The rest is under [Left out](#left-out).

---

# For the builders

The brief both apps were built from; where they differ from it, [In Sukrara](#in-sukrara) says so. Both apps use these texts, ids and rules as they are. The contract tests fail until you add the sources: that is the
to-do list. `dexcomApp` is Android's alone; its reading rules come with it.

## Ids

| | `dexcomApp` | `dexcomShare` |
|---|---|---|
| Person | yours | yours and theirs |
| Reading ids | `dexcom-app` (rank phoneApp) | `dexcom-share` (online). Both are 5-minute `slotSources` |
| Settings | `source.dexcomWear` | `source.dexcomShareAccount`, `source.dexcomShareSecret`, `source.dexcomWear` |
| States for followers | `dexcomAccess`, `dexcomMissing`, `dexcomQuiet`, `dexcomChanged` | the online ones |
| Map | link and place `dexcomApp` | links `account`, `upload`; places `dexcomApp`, `dexcomShare` |
| Card `renew` | `dexcomApp` | `dexcomApp` |

## Texts

New ones; *(reuse)* = the text LibreLinkUp or Nightscout already has. The row *Dexcom app* isn't shown yet. The Mac has one *Form*
text for yours and theirs, and its *Another account* text says the history stays apart.

| Where | English | Español |
|---|---|---|
| Row, sensor (replaces *Every 5 min, offline, beside the Dexcom app*: wrong for a G6) | Every 5 min, offline, with the readings you missed. A G6, without the Dexcom app | Cada 5 min, sin internet y con las lecturas que faltan. Un G6, sin la app Dexcom |
| Row *Dexcom app* · *App Dexcom*, yours | Its notification on this phone, offline. A glucose that doesn't change shows as late | Su notificación en este móvil, sin internet. Una glucosa que no cambia sale con retraso |
| Row *Dexcom Share*, yours | What the Dexcom app shares, from any phone, iPhone too | Lo que comparte la app Dexcom, desde cualquier móvil, también un iPhone |
| Row *Dexcom Share*, theirs | Only glucose, with their Dexcom account | Solo glucosa, con su cuenta de Dexcom |
| Pairing page, way out | Is the Dexcom app on another phone, or an iPhone? | ¿La app Dexcom está en otro móvil o en un iPhone? |
| its button | Use Dexcom Share | Usar Dexcom Share |
| Form, title | Sign in to Dexcom Share | Inicia sesión en Dexcom Share |
| Form, yours | Use the account of your Dexcom app. In that app, Connections › Share must be on with at least one follower: you can invite yourself. | Usa la cuenta de tu app Dexcom. En esa app, Conexiones › Share debe estar activado y con al menos un seguidor: puedes invitarte a ti. |
| Form, theirs | Use the account of the Dexcom app on the phone with the sensor. A Dexcom Follow account doesn't work here, and a parent's own has no glucose. | Usa la cuenta de la app Dexcom del móvil conectado al sensor. Una cuenta de Dexcom Follow no sirve aquí, y la del padre o la madre no tiene glucosa. |
| Form, note | Dexcom's terms don't allow other apps to sign in, and it can change or stop Share any day. Sukrara tells you if it does. | Las condiciones de Dexcom no permiten iniciar sesión desde otras apps, y puede cambiar o cerrar Share cualquier día. Sukrara te avisa si pasa. |
| Field | Country of residence | País de residencia |
| its options | United States · Japan · Another country | Estados Unidos · Japón · Otro país |
| Field | Username, email or phone | Usuario, correo o teléfono |
| its help | A phone number starts with + and the country code | Un teléfono empieza con + y el código del país |
| Field, buttons | Password · Sign in *(reuse)* | Contraseña · Iniciar sesión |
| Refused | Dexcom refused it and doesn't say what is wrong: check the country, the username and the password. Some accounts only take the username, not the email. | Dexcom lo rechazó y no dice qué está mal: revisa el país, el usuario y la contraseña. Algunas cuentas solo aceptan el usuario, no el correo. |
| from the second in a row, added | More wrong tries lock the account for a while, in the Dexcom app too. | Más intentos fallidos bloquean la cuenta un rato, también en la app Dexcom. |
| Locked | Dexcom locked this account for a while after too many wrong tries. Each new try makes it longer. | Dexcom bloqueó esta cuenta un rato tras demasiados intentos fallidos. Cada intento nuevo lo alarga. |
| the button's reason (greyed) | Wait until %1$s | Espera hasta las %1$s |
| No answer, in the form | Dexcom doesn't answer. Try again in a moment. | Dexcom no responde. Vuelve a intentarlo en un momento. |
| Asked to wait, in the form (Sukrara doesn't try by itself there) | Dexcom asks to wait after too many sign-ins. Try again in a few minutes. | Dexcom pide esperar tras demasiados inicios de sesión. Vuelve a intentarlo en unos minutos. |
| No glucose, title | Signed in, but no glucose yet | Sesión iniciada, pero aún sin glucosa |
| its list | In the Dexcom app, Connections › Share is on with at least one follower | En la app Dexcom, Conexiones › Share está activado y con al menos un seguidor |
| | It is the account of the phone with the sensor | Es la cuenta del móvil conectado al sensor |
| | The sensor is running and that phone has internet | El sensor funciona y ese móvil tiene internet |
| its buttons | Try again *(reuse)* · Use it anyway · Change account *(reuse)* | Reintentar · Usarla igualmente · Cambiar de cuenta |
| Another account, title | Is it the same person? | ¿Es la misma persona? |
| text | The readings here came from another Dexcom account. If this one is someone else's, they are deleted. | Las lecturas que hay aquí vinieron de otra cuenta de Dexcom. Si esta es de otra persona, se borran. |
| buttons *(reuse)* | Same person · Someone else · Cancel | La misma persona · Otra persona · Cancelar |
| Source page, what it is, yours | The Dexcom app sends your glucose there · nothing arrives while Dexcom's servers don't work · it can stop working any day | La app Dexcom envía allí tu glucosa · no llega nada mientras los servidores de Dexcom no funcionan · puede dejar de funcionar cualquier día |
| theirs | Their Dexcom app sends the glucose there · *(the same)* | Su app Dexcom envía allí la glucosa · *(lo mismo)* |
| Nothing new | Nothing new from Dexcom Share: its last reading was %1$s. Check that the phone with the Dexcom app is on and has internet. | Nada nuevo de Dexcom Share: su última lectura fue %1$s. Comprueba que el móvil con la app Dexcom está encendido y tiene internet. |
| its button, and *No glucose*'s | Try again *(reuse)*: the other phone put right, nobody waits 5 min to see it | Reintentar |
| No glucose | Dexcom Share has no glucose. In the Dexcom app, Connections › Share must be on with at least one follower. | Dexcom Share no tiene glucosa. En la app Dexcom, Conexiones › Share debe estar activado y con al menos un seguidor. |
| Signed out | Dexcom refused the password. Sign in again. | Dexcom rechazó la contraseña. Vuelve a iniciar sesión. |
| Home, nobody signed in: title, text, button | Not signed in to Dexcom Share · Sign in to see the glucose here. No alerts ring until then. · Sign in | Sin iniciar sesión en Dexcom Share · Inicia sesión para ver la glucosa aquí. Ninguna alerta suena hasta entonces. · Iniciar sesión |
| No answer | Dexcom doesn't answer. Sukrara tries again by itself. | Dexcom no responde. Sukrara lo vuelve a intentar sola. |
| its link | Dexcom's status page | La página de estado de Dexcom |
| Locked, asked to wait | Dexcom asked Sukrara to wait after too many sign-ins. It tries again by itself. | Dexcom pidió a Sukrara que espere tras demasiados inicios de sesión. Lo vuelve a intentar sola. |
| Stopped | Dexcom Share stopped answering Sukrara: Dexcom changed it. An update of Sukrara may bring it back. | Dexcom Share dejó de responder a Sukrara: Dexcom lo cambió. Una actualización de Sukrara puede devolverlo. |
| Changing to it, yours | Sukrara reads your glucose from Dexcom Share: the Dexcom app keeps the sensor and its alarms. The history here stays. | Sukrara lee tu glucosa de Dexcom Share: la app Dexcom se queda el sensor y sus alarmas. El historial de aquí se queda. |
| theirs | Sukrara reads their glucose from Dexcom Share: their Dexcom app keeps the sensor and its alarms. The history here stays. | Sukrara lee su glucosa de Dexcom Share: su app Dexcom se queda el sensor y sus alarmas. El historial de aquí se queda. |
| History step | Your last 24 hours came with Dexcom Share. For more, import your history from Tidepool or a file. | Tus últimas 24 horas llegaron con Dexcom Share. Para más, importa tu historial de Tidepool o de un archivo. |
| History step, when nothing came (*Use it anyway*) | Import your history from Tidepool or a file. | Importa tu historial de Tidepool o de un archivo. |
| Sign out, row | Sign out of Dexcom Share | Cerrar sesión en Dexcom Share |
| title; text and summary *(reuse)* | Sign out of Dexcom Share? | ¿Cerrar sesión en Dexcom Share? |
| Tidepool switch | Glucose from Dexcom | Glucosa de Dexcom |
| on | Sent to Tidepool. If your Tidepool account links Dexcom (US), turn this off: it would count twice | Se envía a Tidepool. Si tu cuenta de Tidepool enlaza Dexcom (EE. UU.), desactívalo: contaría dos veces |
| off | Off: Tidepool gets your glucose from Dexcom itself | Desactivado: Tidepool recibe tu glucosa de Dexcom directamente |
| Trend arrow, *Same as your sensor's app* | The arrow you see in the Dexcom app. Turn it off to choose yours. | La flecha que ves en la app Dexcom. Desactívalo para elegir la tuya. |

The map's words and sentences are in `flow.json`, the followers' in `status.json`, the no-data headlines in
`alerts/copy.json`, the card's pill in `graph/sensor/life.json` and `graph/spoken/card.json`.

## Rules worth a test of your own

- `rounds.json` is the whole client: one function from (ids kept, answers) to (calls, outcome, ids kept). Save the new
  session **before** reading with it. An empty 200 is a session's end, not *no glucose*; `[]` is *no glucose*.
- `failures` in `poll.json` counts rounds in a row that ended in the **same** outcome. Refused and locked aren't counted so: `tries`
  counts each apart, through whatever comes between, until Dexcom takes a sign-in. A restart must not grant new tries: both are kept
  with the account. A lock met in the form for the account read now counts too, also while its session still reads.
- *Sign in* during a round waits for it: never two sign-ins at once (one lock around the client).
- An answer that arrives after the account changed is dropped, never stored.
- Locked: *Sign in* stays greyed for 15 min from the last refusal, for that name and country alone (both kept in the secret, never in
  plain settings); by itself the client waits longer (`poll.json` `locked_s`).
- *Use it anyway* stores the source with no reading: home says *No glucose*, with the reason, not *Connecting*, and *No data* counts
  from the moment it is used (SPEC §1 "The source's start").
- *Its last reading* is Dexcom Share's own: one kept from another source isn't.
- The country isn't a setting: it lives in the secret, and *Sign in again* shows it filled in.
- Never log the name, the password, the ids or a URL with `sessionId`. Log per reading: its lag, and each session's age at
  its end (what the test above needs).
- https only, no redirects followed, 30 s, no cookies.

## Android

Pattern: LibreLinkUp's files. Paths under `apps/android`; `…` = `src/main/kotlin/app/mauri/sukrara`.

| Module | What learns it |
|---|---|
| `core/model/…/core/model` | `Source.kt` (`SourceKind`), `Reading.kt` (`SourceId`, `Online`), `ReadingRank.kt` (`FIVE_MINUTES`, `RANKS`), `WearerSource.kt`, `SourceHealth.kt`; `flow/FlowMap.kt` (`FlowSource`, `FlowPlace`, `FlowWord`, `FlowLink.DexcomApp`; a Dexcom feeds an Omnipod 5 and a Tandem also from these sources), `flow/FlowSay.kt`, `flow/FlowPicture.kt`; then `FLOW_WRITE=1` on `FlowContractTest` writes `flow-layout.json`: only new cases may change. `MoveRules.kt`: not for Dexcom |
| `core/data/…/core/data` | new `dexcomshare/` (client + account + round), `secure/KeystoreSecureStore.kt`, `settings/SettingsTransfer.kt` (never exported) |
| `core/designsystem/…/designsystem` | `source/SourceTexts.kt`, `source/OnlineHealthText.kt` (its `llu` flag becomes the source's kind), `source/flow/FlowTexts.kt`, `source/flow/FlowLine.kt`, `sharing/WearerSourceText.kt`, `icons/AppIcons.kt`; `AndroidManifest.xml` `<queries>` for the Dexcom packages |
| `core/graph/…/core/graph` | `CardModel.kt` (`renew`), `StatusBadge.kt`, strings en + es |
| `integrations/…/integrations` | new `dexcomshare/` (source + settings rows, as `librelinkup/LibreLinkUpSource.kt`, `LibreLinkUpSourceRows.kt`; the wait through `Wakes` / `SleepPoll`), `IntegrationsModule.kt`, `ClinicSends.kt`, `tidepool/TidepoolPage.kt`, `tidepool/TidepoolUploader.kt` (`fromDexcom`), `nightscout/NightscoutQueue.kt` (`UPLOADED_SOURCES`) |
| `app/…` | `AppGraph.kt` (every `SourceKind.LibreLinkUp`: about 12), `SourceRecord.kt`, `SourceScreen.kt`, `SetupPorts.kt`, a sibling of `AppLluSource.kt`, `SensorSettingsBridge.kt`, `HomeModule.kt`, `SukraraNavigation.kt`; `SourceStoreTest` expects `dexcomShare` to be unknown: change it |
| `feature/home`, `feature/settings`, `feature/sharing` | home's reasons (`NoDataReason.kt`, `HomeViewModel.kt`, `HomeScreen.kt`) · `source/SourcePage.kt`, `source/SourceNow.kt`, `source/ConnectPumpPage.kt` (each way a row of its own: with two of them, one row *Dexcom* before the ways was only a tap more), `sensor/SensorSettingsPage.kt`, `TrendArrowPage.kt`, `search/SettingsIndex.kt` + keywords · `setup/SourceSteps.kt`, `SetupViewModel.kt`, `SetupScreens.kt`, `SetupMachine.kt`, siblings of `LluStep.kt` and `LluSource.kt`, `SetupModule.kt`; the pairing page's way out |
| `monitor/…/monitor` | `alerts/AlertCopy.kt`, `alerts/AlertNotifier.kt`, `hub/GlucoseHubImpl.kt` |

Debug: `DEXCOMSHARE --es server http://127.0.0.1:8772|off` in `src/debug` (each region at `/<region>` of it) against
`python3 tools/dexcom-share-fake/fake.py`; add it to docs/DEVELOPMENT.md, docs/QA.md, docs/FEATURES.md and `ALL_DEBUG` in
`tools/check/selftest.sh`. `tools/check/allow.json`: `network_ok` for the client.

## Mac

Pattern: LibreLinkUp's files. Paths under `apps/macos/Sources`.

| Target | What learns it |
|---|---|
| `SukraraCore` | `Model/Source.swift` (kind, rank, slot sources), `Model/NoDataReason.swift`, `Model/WearerStatus.swift` (also `dexcomApp`: a wearer may use it), `Model/LinkRules.swift`, `Stores/KeptHistory.swift` (`dexcomShare-<region>-<id>`), `Settings/MacSettings.swift`, `Flow/SourceNow.swift`, `Flow/FlowPicture.swift`, `Flow/FlowWords.swift`, `Flow/FlowMap.swift` (every case of `flow.json`, `dexcomApp` too), new `DexcomShare/` (the pure rules) |
| `SukraraShare` | new `DexcomShare/` (API + source with its own treatments log, as `LibreLinkUp/LibreLinkUpSource.swift`) |
| `SukraraGraph`, `SukraraWidget`, `SukraraAlerts` | `Badges.swift`, `SensorLife.swift` (`renew`) · `WidgetWords.swift` · the headlines (`SukraraApp/Alerts/AlertText.swift`) |
| `SukraraApp` | `AppModel.swift` (every `.libreLinkUp`), `AppDelegate.swift`, `Launch/AppServices.swift`, `Launch/LaunchMode.swift` (offline in tests and snapshots), `Launch/DevOnline.swift` (`SUKRARA_DEV_DEXCOMSHARE`, `#if DEBUG`), `Panel/NoDataText.swift`, `Panel/PanelView.swift`, `Windows/FollowerAdapter.swift`, `Windows/ServiceIcon.swift`, `Windows/WindowCoordinator.swift`, `Windows/Flow/FlowLine.swift`, `Windows/Flow/FlowTexts.swift`, `Windows/Setup/SetupFlow.swift`, `Windows/Setup/SetupWindow.swift` |
| `SukraraApp/Windows/Settings` | `PumpAndSourceLists.swift` (the online row; the greyed Dexcom sensor row's reason names Dexcom Share), a sibling of `LibreLinkUpRows.swift`, `SourcePane.swift`, `SourceWords.swift`, `AlsoSaved.swift`, `LeaveLink.swift`, `SettingsModel.swift`, `SourcePages.swift`, `SourceSwitch.swift`, `SensorLifeRows.swift`, `SettingsWindow.swift`, `TrendArrowSection.swift`; `Localizable.xcstrings` |

The Mac takes a manual start whoever wears the sensor. It has no exact-alarm problem: `Task.sleep` counts its sleep.

## Traps (LibreLinkUp's build fell in most of them)

- Compiler-checked `switch` / `when` catches half the places. The others: sets of ids (`Online`, `FIVE_MINUTES`,
  `UPLOADED_SOURCES`), string maps, `<queries>`, the settings search, the snapshot and golden lists.
- A row's *In use*, the Source page and home must read one state, not three.
- *Source kept but not used* must stop calling: no polling behind another source.
- A new sensor started by hand while the old one's readings still come: the warm-up shows only without newer readings.
- `renew` is for the glucose's app: a Dexcom Sukrara reads over Bluetooth keeps *Replace sensor*.
- Spanish: *iniciar sesión*, *la app Dexcom*, and Dexcom's own *Conexiones › Share*, *País de residencia*, *Vista rápida*
  (Quick Glance) as its app writes them.
- Docs of the feature: the Android builder writes the FEATURES.md section *Dexcom Share as a source* (with *States and
  exits*), Q38 in docs/QA.md, README and the website's Features and Android pages (en + es) with the privacy page's list
  of servers; the Mac builder adds its paragraph to that section and to the Mac page. One change file for both apps.
