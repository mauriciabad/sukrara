# 56 · Dexcom: Dexcom Share, and its app's notification

Issues #230, #213. Contract: [`contracts/sources/dexcomshare`](../contracts/sources/dexcomshare) (Share),
[`contracts/sources/dexcom-app`](../contracts/sources/dexcom-app) (the notification) and every shared file that names the sources.
Checked 2026-12-22.
Nobody here has a Dexcom: nothing below was tried on a real account or sensor, and Dexcom's servers were never called.

**Built** ([In Sukrara](#in-sukrara)): **Dexcom Share**, on Android and the Mac, and **the Dexcom app's notification** on Android, with what
a follower's phone or Mac says of it. The notification came apart, because it changes when *No data* rings.

## In half a page

**What the person gets.** Glucose, arrow and Sukrara's alerts from a Dexcom, besides Nightscout and Juggluco, in three ways:

| Way | Where | Internet | Past readings | Asks for | Sensors | State |
|---|---|---|---|---|---|---|
| **The sensor**, beside the Dexcom app ([23](23-sensors.md)) | Android | no | since the last contact | the Dexcom app on the same phone | G7, G7 15 Day, ONE+, Stelo; G6 and ONE only **in place of** the app | built, *Untested* |
| **The Dexcom app's notification** | Android, your own | no | none | notification access, the app's always-on notification (*Quick Glance* in the G7 and ONE+ apps) | G6, G7, G7 15 Day, ONE+ | built, *Untested* |
| **Dexcom Share** | Android, Mac | yes | 24 h | the wearer's own Dexcom sign-in, Share on with a follower | G6, G7, G7 15 Day, ONE+ | built, *Untested* |

- **A Mac without Sukrara on any phone**: Dexcom Share alone puts the glucose, the graph and the alerts in the menu bar;
  treatments are logged on the Mac, as with LibreLinkUp.
- **The notification has holes**: it doesn't say when its glucose was measured, so a number that repeats isn't a new
  reading. A steady glucose shows as *late*, its value goes after 20 min, and *No data* is a silent notice then and rings
  after 45 min (D12). It suits
  a G6 beside its app; a G7 or ONE+ is better read by Bluetooth.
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

**Before.** Someone with a Dexcom opens *Choose source* and has to pick between rows with one brand (three on Android). What
tells them apart is where the Dexcom app is, so each row says it: on this phone → the sensor or the app's notification; on
another phone, an iPhone, or a Mac → Dexcom Share.

| Moment | What happens |
|---|---|
| Choosing | *Your sensor* first (offline, fills gaps), then the app on this phone, then the online account: the owner's order (#213). No *Recommended* while none is confirmed; every row says *Untested*. The Dexcom pairing page has a way out: *Is the Dexcom app on another phone, or an iPhone? Use Dexcom Share* |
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
| D12 | **A number that repeats is no reading. *No data* says so without sound at the person's time and first rings 45 min after the last reading**, each with a minute more for the next number to arrive, while the Dexcom app is alive, its arrow is flat and the glucose is from 80 to below 250 mg/dL ([below](#a-number-that-repeats)). A switch beside *No data* makes it ring at the person's time always | ringing after 20 min would wake a person who is fine on 13 % of nights in mg/dL and 44 % in mmol/L | counting a repeat as a reading (an old number shown as new) · a longer *No data* for this source (also late when the app dies) · not offering it in mmol/L (the wait works there too) · waiting from 70 (a glucose of 70 to 79 is the one that matters most) · holding the source back until somebody captures a real post |
| D13 | **A number of unknown age that is a low is said at once**, as the low alert it would be, *age unknown · check with a meter*, for 15 min from its post; it is never a reading. The lowest one counts, and followers get it whatever rules they use | after Sukrara lost sight of the app for a moment, 52 where the last reading was 84 can only be newer than it. Silence could cost a low, a wrong ring costs a look at the Dexcom app | waiting for the next number (5 min or, while it repeats, longer) · taking it as a reading (its time would be made up) |
| D14 | **A low goes on ringing while the living Dexcom app still shows it**, a reading's or one of unknown age: the same alert, its repeats, *Mute* and escalation, from its 15th minute on as an old number (*since 3:00 · check with a meter*), for 12 min after the app's last post at most. Followers the same, with their own rules by the phone's status | LOW is one word for everything below 40 and a repeat is no reading, so the alert of a severe low went at 15 min while the app still showed it, and *No data* rang once an hour. With any other source the person is rung every 5 min all along. A wrong ring costs a look at the Dexcom app | keeping the 15 min and only saying it in the setup · highs too (days of a high glucose aren't an emergency by the minute, and *No data* says it) · ringing on after the app died (nothing shows it any more) |
| D15 | **Past an end typed in by hand *Sensor ended* waits as *No data* does** while the app still shows the last reading's number (alerts SPEC §10): 46 min after that reading at the latest, on the wearer's phone also over a restart (a follower's phone and a Mac: 15 min after a start or a wake, if that is later), with the same switch, also beside a low that lasts | a Dexcom goes on for 12 h past its end, and each steady stretch over 15 min rang it: on 914 recorded nights the wearer's phone rang on 68 % (mg/dL) and 93 % (mmol/L), now 15 % and 44 %. With an app that leaves a dead sensor's number up it comes 31 min later, and nothing else rings meanwhile | the word counted as a reading: it would take a notice down and ring it anew |

### A number that repeats

**How often.** Readings of 15 people with type 1 on pumps, from a Dexcom G7 (10 of them, 659 nights) and a G6 (7, 279), 23:00 to
07:00 with at least 95 % of the readings ([Meal Time Observational Study](https://doi.org/10.5281/zenodo.23327312), CC BY 4.0;
mmol/L = mg/dL ÷ 18.0182 with one decimal). *Steady* = 70 to 180 mg/dL and within 40 all night (60 nights).

| Nights with | mg/dL | mmol/L | steady, mg/dL | steady, mmol/L |
|---|---|---|---|---|
| 4 equal readings in a row or more | 37 % | 74 % | 70 % | 93 % |
| 5 or more: *No data* would ring at 20 min, whatever the delay | 13 % | 44 % | 33 % | 80 % |
| 10 or more: unchanged for over 45 min | 0.3 % | 1.2 % | 0 | 3 % |
| the silent notice with D12 | 11 % | 39 % | 32 % | 77 % |
| *No data* rings with D12 | 2.7 % | 8.8 % | 1.7 % | 12 % |
| the same, and no other alert had rung before it (nearly all at 70 to 79) | 1.3 % | 5.7 % | 1.7 % | 12 % |

The fourth new number is due 20 min after the last reading to the second, the ninth after 45. Without the minute more a number a few
seconds late would miss both: at worst (every one late) the notice on 32 % and 68 % of nights, the alarm on 6.8 % and 17 %.

What is left rings on purpose: of the flat stretches at 70 to 79 on those nights 4.1 % reached 55 within 45 min (1.4 % within 20),
at 80 to 89 1.3 %, at 100 to 119 0.4 % (the independent review of this rule).

In people without diabetes ([PhysioNet](https://physionet.org/content/big-ideas-glycemic-wearable/1.1.2/), G6, 16 people, 120
nights) 5 equal ones come on 73 % and 90 % of nights, and over 45 min on 7 % and 35 %: the steadier the person, the more it rings.

**What could tell a new equal number from an old one.**

| Sign | How sure |
|---|---|
| The Dexcom app says it itself: `---`, or *Signal Loss* | G7, ONE+: the places for it are in the layout (its resources), and the banner comes after two missed readings, with no number and no arrow ([ONE+ guide][d1], PDF p. 65; [G7 guide][g7], pp. 50 and 125). **Likely** in the notification too: of *Quick Glance* the guides only say that an icon shows "if the system isn't working correctly" (ONE+ p. 23, G7 p. 86). G6: `---` is in its texts, and the app shows *Signal Loss* only after 20 min, 4 readings ([G6 guide][g6], p. 88), so its number can be old for longer |
| A slanted arrow over a number that doesn't move | **Certain** that it isn't steady: slanted is 1 mg/dL a minute or more, so 5 at the next reading |
| The posts go on every 30 s | the app is alive, seen on one phone (G7 2.11.2). Says nothing of the sensor |
| Three posts within 2 s, off that rhythm, with each new reading | 3 of 3 in [one log](https://github.com/NightscoutFoundation/xDrip/discussions/4327), but another reader's author saw them "during connection lost" too ([code](https://github.com/pachi81/GlucoDataHandler/tree/3c5715c307e2f20529574dd726d88f29d63009c0)). **Only a capture settles it** |
| The graph's picture: its newest dot stays at the right, or a gap opens | the guides show it in the app. In the notification, **only a capture** |
| The arrow changes while the number stays | rare on a steady night, no help |

**What others do.** GlucoDataHandler takes the equal number after 250 to 315 s, AAPS after 4 min: always fresh, also out of
range. xDrip+ drops repeats: flat glucose is missed ([4327](https://github.com/NightscoutFoundation/xDrip/discussions/4327), [4909](https://github.com/NightscoutFoundation/xDrip/discussions/4909)); its users add Bluetooth.

**Dexcom's own alarm is no net to count on.** *Signal Loss* sounds or vibrates after about 20 min (ONE+ p. 65, G7 p. 125), but:

- ONE+: its alerts are optional, the guide's own picture of the settings shows *Signal Loss Off* (p. 42), and none sounds on a phone
  that is silent, on vibrate or in *Do Not Disturb* (pp. 7, 10, 39).
- G7: it is on (p. 67), and *Silence All* takes its sound and vibration away for up to 6 hours (pp. 16, 66).

So the setup and the Source page say it and ask the person to turn it on; nothing in Sukrara assumes it is.

**So.** The reading gets older on every surface, as always. If the sensor is out of range and the Dexcom app doesn't say so (nobody
has seen what its notification does then), the person gets a silent notice at their own time and the first alarm up to 26 min later
than from another source. If *No data* rang within the hour before, its next ring is that alert's repeat (60 min by default). From
70 to 79, a low, a very high, a slanted arrow or a reason never wait, and the low's own alert goes on beside it (D14). An app that died with its notification up is believed for up
to 12 min more. Pinned in
`contracts/alerts/scenarios/dexcomapp.txt` and `contracts/sources/dexcom-app/health.json`.

| Where | What it says while the number repeats |
|---|---|
| The card: home, widgets, the lock screen, a follower's phone and Mac | the value struck as late, then *Same number since 3:10* in its place (not *No reading since*) |
| Home, under it | *The Dexcom app shows the same number since 3:10: steady, or the sensor is out of range. Look at it there.* |
| The notice at the person's time, without sound | *Same number, it can be old* · *Since 3:10 · 120 mg/dL in the Dexcom app. Look at it there* |
| The alarm | *No data · the Dexcom app's number hasn't changed* |
| Followers | the same notice for their own *No data* (*in their Dexcom app*), and the reason under *Their source* |
| Garmin | *Same number since* from the payload's `same`; a watch app from before says *No reading since*, also true. The silent notice never reaches a wrist, the alarm does |
| Settings › Alerts › No data | the switch, below |

Under another arrow, and for LOW and HIGH, nothing says *steady*: home says *so it can be old*, or the word with what to do; followers read *it can be
old* under *Their source*, and the card keeps *No reading since*.

**States and exits** (the same number): *late* → the next number · *silent notice* → swipe, *Mute*, the switch (it rings at once if
the time is over), or the next number · *No data rings* → a reading, *Mute* · *low, age unknown* → a reading, *Mute*, or 15 min ·
*a low that lasts* → a newer number, *Mute*, *Remind less*, the app showing something else, or 12 min without a sign of it.

[d1]: https://dexcompdf.s3.us-west-2.amazonaws.com/OUS+Specific+PDFs/AW-1000027-06_REV004_UG_D1Plus_OUS_en_MGDL_r6_WEB.pdf
[g7]: https://dexcompdf.s3.us-west-2.amazonaws.com/en-us/G7-CGM-Users-Guide.pdf
[g6]: https://s3-us-west-2.amazonaws.com/dexcompdf/LBL015871+Rev+003+Artwork,+G6+Using+Your+G6+mmol+OUS+EN_WEB.pdf

**Joined the round besides Share**: the rows told apart; the way out of the pairing page; *Which sensor?* with the Dexcoms; the
Dexcom ways beside an Omnipod 5 or a Tandem. The notification came right after it, reviewed apart.

## Left out

| What | Why | What would unblock it |
|---|---|---|
| Clarity's file in *Bring your history back* | its columns are documented in English only; other languages' headers and mmol/L files aren't | one real export, anonymised, best in Spanish |
| Share filling the notification's holes | D1 | someone who uses the notification and misses it |
| A steady glucose as readings, from the notification | *A number that repeats*: a new equal number can't be told from an old one yet | a day of the reader's `burst` lines from one real G7 or ONE+ beside its app's own list, with 40 min out of range |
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

**The notification** needs only the Dexcom app on an Android phone:

1. Compare three readings, their arrows and the unit with the Dexcom app.
2. The phone out of the sensor's reach for 40 min, with a meter at hand: when does the number go, what stands there, does *No data*
   ring at 20 min or come as a silent notice first?
3. A steady night: a silent notice, no alarm? Then *Help and feedback* › *Report a problem*.

## In Sukrara

### Dexcom Share

Both apps, 2026-12-23 (#230). What each does: [FEATURES.md](FEATURES.md#dexcom-share-as-a-source-both-apps). Walked only
against a local fake (`tools/dexcom-share-fake`) and synthetic fixtures.

**Added**

- **The contract** (`contracts/sources/dexcomshare`, with the shared files that name the sources): the sign-in, one round's calls, the
  timing, the readings, two alert timelines. Both apps run the same cases. No alert rule changed.
- **Android**: the source, its sign-in step for yours and someone else's, its page, the no-glucose step, *Is it the same person?*, the
  Tidepool switch, the way out of the pairing page, *Which sensor?* with the Dexcoms, and its row on an Omnipod 5's and a Tandem's
  page.
- **The Mac**: the source with a treatment log of its own, setup, Settings › Source, the panel's and widgets' reasons, the map, and the
  greyed Dexcom sensor row that names Dexcom Share.
- **The model of the notification** (`dexcomApp`: its id, rank, map and follower states), so the shared contract tests passed and a
  Mac could name it before any app read it.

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

- **One row *Dexcom* before its ways** on the pump pages: with two ways it was only one tap more, so each way is its own row.
- **One Dexcom source with channels** (D1), **reading Dexcom Follow** (D2), **trying each server** (D3), **sending to LibreView or by
  broadcast** (D8): the reasons are in the table above.
- **Asking the Mac's person whose glucose it is**: decided against for every source (2026-11-18).
- The rest is under [Left out](#left-out).

### The Dexcom app's notification

On Android, with followers on both (FEATURES.md *The Dexcom app's notification as a source*, QA Q39). Built as decided above, and:

| Added | Why |
|---|---|
| The step says the better way first for a G7 or ONE+ (*Read the sensor*), and the Source page keeps it | the notification loses steady glucose and gaps; Bluetooth beside the app loses neither |
| *Choose source*'s map of the apps on this phone draws *App*, not Juggluco | two apps can be there now; a Mac reads Juggluco alone and keeps its map |
| Several Dexcom apps here: the person says which one | each can be another person's sensor (a parent's phone) |
| A chosen app that is gone and replaced by one that came after the choice is followed, and starts over. One that was there already is asked about, by name | a G6 user who moves to a G7 shouldn't have to find a setting; a parent who removes their own app must not get their child's glucose |
| A G6 is told of Dexcom Share where a G7 is told of Bluetooth | it takes one phone, and Share has every reading with its time |
| Nothing known counts after 12 min without a post, or after a time as another source's | the 64 of Monday would pass for Thursday's, and the low not be said |
| A clock set back by more than a minute starts the reader over; only the first post after a connect may be an older one. Until the clock is past the old readings the new ones go to the alerts as numbers of unknown age too | it was deaf for up to 10 min, with a low falling in between |
| One post Sukrara can't read changes nothing; an app it refuses counts as showing | *No data* rang at night for one odd post; *has no notification* was false and led nowhere |
| Every held number below 120 goes to the followers | a parent whose lows start at 80, or a child with the alerts off, would never have heard of a held 75 |
| The first number of another person, app or start is always held | its age isn't known |
| Home says a low of unknown age itself, with its *Mute*, on both phones | the card keeps the last reading and its advice; without this only the notification would say it |
| A held number never makes a lower fresh reading's alert milder | 64 of unknown age after a reading of 50 a minute ago is no better news |
| A held low ends only with a reading newer than itself, and `live` waits one minute for its reading | a follower gets the alert before the readings it was behind |
| The Mac says all of it for the person it follows: card, widgets, menu bar, panel, notifications, and its own switch | a parent's Mac may be the one that rings; it can't read the notification itself |

| Left out | Why |
|---|---|
| The unit question MiniMed's step has (*Show mmol/L too?*) | the unit is read with each number; the person's own unit stays the app's |
| Garmin's words for `same` | the payload has it; the watch apps say *No reading since* until their next version, true as well |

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
| States for followers | `dexcomAccess`, `dexcomMissing`, `dexcomQuiet`, `dexcomChanged`, `dexcomSame`, `dexcomOld`, `dexcomUnsure` | the online ones |
| Map | link and place `dexcomApp` | links `account`, `upload`; places `dexcomApp`, `dexcomShare` |
| Card `renew` | `dexcomApp` | `dexcomApp` |

## Texts

New ones; *(reuse)* = the text LibreLinkUp or Nightscout already has. The Mac has one *Form*
text for yours and theirs, and its *Another account* text says the history stays apart.

| Where | English | Español |
|---|---|---|
| Row, sensor (replaces *Every 5 min, offline, beside the Dexcom app*: wrong for a G6) | Every 5 min, offline, with the readings you missed. A G6, without the Dexcom app | Cada 5 min, sin internet y con las lecturas que faltan. Un G6, sin la app Dexcom |
| Row *Dexcom app* · *App Dexcom*, yours | Its notification on this phone, offline. A glucose that doesn't change shows as late | Su notificación en este móvil, sin internet. Una glucosa que no cambia sale con retraso |
| Home, the same number for 6 min or more | The Dexcom app shows the same number since %1$s: steady, or the sensor is out of range. Look at it there. | La app Dexcom muestra el mismo número desde las %1$s: está estable o el sensor está fuera de alcance. Míralo allí. |
| Home, a number of unknown age | The Dexcom app shows %1$s, age unknown. Sukrara takes the next one. | La app Dexcom muestra %1$s, de antigüedad desconocida. Sukrara toma el siguiente. |
| the same, when it is a low, added | Check with a meter. | Compruébalo con un glucómetro. |
| Home, the same number under a slanted arrow (`%1$s` = the app's name) | %1$s shows the same number since %2$s, so it can be old. Look at it there. | %1$s muestra el mismo número desde las %2$s, así que puede ser antiguo. Míralo allí. |
| Home, LOW, HIGH, and a low that lasts (`%2$s` = *< 40 mg/dL*) | %1$s shows %2$s since %3$s. Check with a meter. | %1$s muestra %2$s desde las %3$s. Compruébalo con un glucómetro. |
| the same, a follower's phone | Their Dexcom app shows %1$s since %2$s. Check with a meter. | Su app Dexcom muestra %1$s desde las %2$s. Hay que comprobarlo con un glucómetro. |
| The alert of a low of unknown age | %1$s · check with a meter · Dexcom app, age unknown | %1$s · usa un glucómetro · Dexcom, antigüedad desconocida |
| the same, a follower's | %1$s · check with a meter · their Dexcom app, age unknown | %1$s · que use un glucómetro · su Dexcom, antigüedad desconocida |
| The alert of a low that lasts | %1$s · check with a meter · Dexcom app, since %2$s | %1$s · usa un glucómetro · Dexcom, desde las %2$s |
| the same, a follower's | %1$s · check with a meter · their Dexcom app, since %2$s | %1$s · que use un glucómetro · su Dexcom, desde las %2$s |
| Settings › Source, a number of unknown age (`%1$s` = *< 40 mg/dL*), then after 15 min | %1$s · age unknown · %1$s · since %2$s | %1$s · antigüedad desconocida · %1$s · desde las %2$s |
| Step and Source page, a G6 | Dexcom Share gives Sukrara every reading of a %1$s with its time, the last 24 hours, and No data on time. It needs your Dexcom account and internet. · Use Dexcom Share | Dexcom Share le da a Sukrara todas las lecturas de un %1$s con su hora, las últimas 24 horas y Sin datos a tiempo. Necesita tu cuenta Dexcom e internet. · Usar Dexcom Share |
| Step, Source page and home, the chosen app gone and one left | The Dexcom app you chose isn't here any more. Choose %1$s if it has your sensor. | La app Dexcom que elegiste ya no está aquí. Elige %1$s si tiene tu sensor. |
| Settings › Alerts › No data, a switch | Wait while the number repeats | Esperar mientras el número se repite |
| on (`%1$s` = the *No data* time) | If the Dexcom app keeps an old number, No data can come about 45 min after the last reading, or with its next reminder if it rang just before. After %1$s there is a silent notice. Sensor ended waits as long | Si la app Dexcom se queda con un número antiguo, el aviso de sin datos puede llegar unos 45 min después de la última lectura, o con el próximo recordatorio si acaba de sonar. A los %1$s hay un aviso sin sonido. El de sensor finalizado espera lo mismo |
| off | Rings after %1$s, also when your glucose is steady. Sensor ended doesn't wait either | Suena a los %1$s, también con la glucosa estable. El aviso de sensor finalizado tampoco espera |
| the same three, a follower's phone | their Dexcom app · their glucose | su app Dexcom · la glucosa |
| Mac, the switch, on (`%1$s` = *No data*'s time, under 45 min) | If their Dexcom app keeps an old number, No data can come about 45 min after the last reading, or with its next reminder if it rang just before. After %1$s there is a silent notice. Sensor ended waits as long | Si su app Dexcom se queda con un número antiguo, el aviso de sin datos puede llegar unos 45 min después de la última lectura, o con el próximo recordatorio si acaba de sonar. A los %1$s hay un aviso sin sonido. El de sensor finalizado espera lo mismo |
| both apps, *No data* off or at 45 min or more: on · off | Only Sensor ended waits, up to about 45 min after the last reading · Sensor ended doesn't wait (at 45 min or more: as below) | Solo espera el aviso de sensor finalizado, hasta unos 45 min después de la última lectura · El aviso de sensor finalizado no espera |
| Mac, off | Rings after %1$s, also when their glucose is steady. Sensor ended doesn't wait either | Suena a los %1$s, también con la glucosa estable. El aviso de sensor finalizado tampoco espera |
| Mac, the menu bar's tooltip | Sukrara · same number since %1$s | Sukrara · mismo número desde las %1$s |
| Step, title | Read the Dexcom app | Leer la app Dexcom |
| Step, a G7 or ONE+ (`%1$s` = the app's name) | Sukrara can read a %1$s sensor itself, by Bluetooth and beside the Dexcom app: every reading, also when your glucose doesn't change, and the ones you missed. | Sukrara puede leer un sensor %1$s por sí misma, por Bluetooth y junto a la app Dexcom: todas las lecturas, también cuando tu glucosa no cambia, y las que faltan. |
| Home, a low of unknown age, title | It can be very low · It can be low | Puede estar muy baja · Puede estar baja |
| Settings › Source, several Dexcom apps | Several Dexcom apps are here. Choose the one with your sensor. | Aquí hay varias apps Dexcom. Elige la que tiene tu sensor. |
| greyed, another source | Only for the Dexcom app's notification | Solo para la notificación de la app Dexcom |
| Setup, the last step; Source page | Turn on the Signal Loss alert in the Dexcom app. It can be off, and a silenced phone can mute it. If the app keeps an old number, Sukrara's No data can come about 45 min after the last reading, or later if it rang just before. | Activa la alerta de pérdida de señal en la app Dexcom. Puede estar desactivada, y un móvil en silencio puede callarla. Si la app se queda con un número antiguo, el aviso de sin datos de Sukrara puede llegar unos 45 min después de la última lectura, o más tarde si acaba de sonar. |
| its button | Open the Dexcom app | Abrir la app Dexcom |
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
| `core/alerts/…/alerts` | *The same number* and *A number of unknown age* (alerts/SPEC.md §1): `AlertEngine.kt`, `AlertMachine.kt` (two new inputs), `Episodes.kt` (kept over a restart), `Rules.kt` (80, 250, 45 min, the minute more), `AlertSettings.kt` + its codec (`waitForSameNumber`), `AlertEvent.kt` (`held`, `still`, state `held`) and the scenarios' driver `AlertScenarios.kt` (`same number`, `still shown`, `held`, `held still`, `same.wait`, `mirror own`, `follower.<key>`). *A low that lasts*: `ShownNumber`, `lastingLow`. Without a same number or a held one nothing may change for the other sources, also not when the next check is scheduled |
| `monitor/…/monitor` | `alerts/AlertCopy.kt`, `alerts/AlertNotifier.kt`, `hub/GlucoseHubImpl.kt` |

Debug: `DEXCOMSHARE --es server http://127.0.0.1:8772|off` in `src/debug` (each region at `/<region>` of it) against
`python3 tools/dexcom-share-fake/fake.py`; add it to docs/DEVELOPMENT.md, docs/QA.md, docs/FEATURES.md and `ALL_DEBUG` in
`tools/check/selftest.sh`. `tools/check/allow.json`: `network_ok` for the client.

## Mac

Pattern: LibreLinkUp's files. Paths under `apps/macos/Sources`.

| Target | What learns it |
|---|---|
| the alert engine and its scenarios' driver | *The same number* (alerts/SPEC.md §1), for a Mac that follows: believed for 12 min after each status `dexcomSame`; *A low that lasts*, by that one, `dexcomOld` and `dexcomUnsure`; `held` in the alert events, also with its own rules; the switch, for its own *No data* |
| `SukraraCore` | `Model/Source.swift` (kind, rank, slot sources), `Model/NoDataReason.swift`, `Model/WearerStatus.swift` (also `dexcomApp`: a wearer may use it), `Model/LinkRules.swift`, `Stores/KeptHistory.swift` (`dexcomShare-<region>-<id>`), `Settings/MacSettings.swift`, `Flow/SourceNow.swift`, `Flow/FlowPicture.swift`, `Flow/FlowWords.swift`, `Flow/FlowMap.swift` (every case of `flow.json`, `dexcomApp` too), new `DexcomShare/` (the pure rules), `Model/SameNumberBelief.swift` (how long the phone's word lasts) |
| `SukraraShare` | new `DexcomShare/` (API + source with its own treatments log, as `LibreLinkUp/LibreLinkUpSource.swift`) |
| `SukraraGraph`, `SukraraWidget`, `SukraraAlerts` | `Badges.swift`, `SensorLife.swift` (`renew`) · `WidgetWords.swift` · the headlines (`SukraraApp/Alerts/AlertText.swift`); `AlertDoubt` on a firing (*same number*, *age unknown*), `SameNumber` and `held` in the engine's snapshot; `CardData.sameUntil` (a time, not a flag: the widget ends it alone) |
| `SukraraApp` | `AppModel.swift` (every `.libreLinkUp`; `hearSameNumber`), `Alerts/AlertController.swift` (`sameNumber`, `heldLow`), `HeldLowNotice` in the panel, `SameNumberSection` in Alerts, `AppDelegate.swift`, `Launch/AppServices.swift`, `Launch/LaunchMode.swift` (offline in tests and snapshots), `Launch/DevOnline.swift` (`SUKRARA_DEV_DEXCOMSHARE`, `#if DEBUG`), `Panel/NoDataText.swift`, `Panel/PanelView.swift`, `Windows/FollowerAdapter.swift`, `Windows/ServiceIcon.swift`, `Windows/WindowCoordinator.swift`, `Windows/Flow/FlowLine.swift`, `Windows/Flow/FlowTexts.swift`, `Windows/Setup/SetupFlow.swift`, `Windows/Setup/SetupWindow.swift` |
| `SukraraApp/Windows/Settings` | `PumpAndSourceLists.swift` (the online row; the greyed Dexcom sensor row's reason names Dexcom Share), a sibling of `LibreLinkUpRows.swift`, `SourcePane.swift`, `SourceWords.swift`, `AlsoSaved.swift`, `LeaveLink.swift`, `SettingsModel.swift`, `SourcePages.swift`, `SourceSwitch.swift`, `SensorLifeRows.swift`, `SettingsWindow.swift`, `TrendArrowSection.swift`; `Localizable.xcstrings` |

The Mac takes a manual start whoever wears the sensor. It has no exact-alarm problem: `Task.sleep` counts its sleep.

## Traps (LibreLinkUp's build fell in most of them)

- *The same number*: give the engine a new reading before taking the sameness back, or *No data* rings in between. The other way round for
  rules that start with a reading already old (a change that failed, back from another source): they hear both at once.
- A new start of the source makes the rules forget what they were told of a number of unknown age: tell them again, or a low goes quiet.
- A follower can get a reading older than a held number after it (the alert goes at once, readings at the *Upload interval*): only a
  reading newer than the number may end it. An app that gives its stored reading to the engine again after a restart must not end the wait.
- The wearer's statuses `dexcomSame`, `dexcomOld` and `dexcomUnsure` ignore the *Upload interval*: the unsent readings first, then every 5 min (PROTOCOL-v2).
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
