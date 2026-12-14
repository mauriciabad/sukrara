# 53 — More pumps: how others show them, and how Sukrara reads, stores and shares them

*2026-12-13 · research report, no spike · desk research (web passes with cited sources) and code reading ·
third-party code linked at the commits in `third_party/` (AAPS `aa16db6`, Nightscout `92d0834`, Trio `0b29cd5`,
LoopFollow `4a74b78`, nightguard `75b8b03`, xDrip+ `8532095`, GlucoDataHandler `215b2f0`, tconnectsync `4de4772`,
pumpX2 `6fa9459`, controlX2 `45e3795`, Tidepool platform `cb7e01e`, TidepoolService `99ac354`, Tidepool uploader
`ff6d32a`); code that isn't cloned is linked on GitHub at a commit · builds on [28](28-insulin-pump.md),
[44](44-external-sources.md), [49](49-minimed.md)–[52](52-carelink-history.md) and [24b](24b-open-standard-draft3.md) ·
"unverified" = no primary source found · Reddit can't be reached from the research tools, so its voice is missing ·
the 780G material is a friend's: no names, serials or values here*

## Goal

The owner (2026-12-13), condensed:

- research how DIY systems and official apps show modes and pumps, so Sukrara resembles them in the good things;
- use the same research to implement support for AAPS, Nightscout, xDrip+, Loop, other DIY systems and the official apps;
- gather this session's pump research that helps support more pumps into one report;
- added during the run: the draft protocol standard for Nostr and Bluetooth (OGS, [24b](24b-open-standard-draft3.md))
  must carry pump data: how to build it and what to take from existing solutions; how to **store** it; and anything
  else related, "not limited to what was asked".

Pump support stays **view-only**: no pump commands, no dose advice ([50](50-pump-users.md) "Never").

## Short answer

1. **One model fits every pump** (§1): the **parts** (site, insulin, battery, and the **controller** when a phone runs
   the algorithm), a **delivery state**, an **automation level**, a **temporary mode**, a **bolus state**, **active
   insulin as the source counts it**, and **a time per value**. Every source maps onto it; none fills all of it (§3.10).
2. **Show** (§2): a named state with its cause and its way out; a time beside every value; dashes instead of old
   numbers; modes as bands with time left; parts quiet until the pump's own thresholds; followers that see the parts.
   **Avoid**: "looping" inferred from an upload, silent drops out of automation, an active insulin that leaves insulin
   out without saying so, letter codes without words, pump state that exists only inside the vendor's app.
3. **Read, in this order** (§3, §7): **Nightscout** (one reader covers AAPS, Loop, Trio, OpenAPS, tconnectsync,
   carelink-bridge and xDrip+ uploads, on both apps) → **AAPS's local broadcast** on Android (offline, and the only
   source with live bolus progress) → **official apps' notifications** (Omnipod 5, CamAPS FX / mylife Loop; MiniMed is
   [51](51-minimed-source.md)) → **Tandem Source** → **Tidepool** → Glooko and Medtrum EasyFollow.
4. **Nightscout has no field for the automation mode or a temporary mode.** Each uploader writes them its own way
   (AAPS: an `OpenAPS Offline` treatment with `mode`; Trio: `openaps.dosingMode` and `Exercise` treatments; Loop:
   `override` in devicestatus; tconnectsync: `Sleep` / `Exercise` treatments). Sukrara needs one parser per uploader,
   chosen from `device` / `enteredBy`, and must say "unknown" rather than guess.
5. **Store** (§4): **intervals** for delivery and modes (Tidepool's `basal` with `deliveryType` and `suppressed`;
   AAPS's running-mode records), **snapshots** for status with a time per part, **boluses as treatments** with
   programmed and delivered amounts, keys from the pump's own record ids, and the pump's own clock kept beside UTC.
   One schema change for all of it, shipped after *Bring your history back* can refill a wiped history.
6. **Share** (§5): OGS draft 3 left pump data as "the first extension" (D§12). Proposal: record types `pump` (status),
   `delivery` (a series like `cgm`), `mode` (intervals) and `part` (changes), plus `insulin` gaining `auto`,
   `programmed` and `ext`; alarm kinds borrowed from Bluetooth IDS and Tidepool; field names from Tidepool / LoopKit;
   no serials. Sukrara's sharing format takes the same shapes in its next version, Android and Mac together, and the
   Garmin payload gains active insulin and the mode.
7. **Never** (unchanged): no dose advice, no commands, no active insulin of Sukrara's own, a pump value never without
   its age, never re-ringing pump alarms on the wearer.

## 1. The model every pump fits

Condensed from this session's research ([50](50-pump-users.md) and the working notes) and checked against how
Tidepool, LoopKit and Bluetooth IDS model a pump (§5.2).

### 1.1 Parts

Decided this session ([50](50-pump-users.md) "Every pump: the parts she looks after"): every pump has a **site** (a
set, a pod or a patch), **insulin** (a reservoir, a cartridge or the pod) and maybe a **battery**. A part with a life
gets a badge in whole days; a part without one shows its level. The pump decides which parts exist: the source names
it, otherwise it's asked once. Badges stack on the sensor badge (set D, Pod A, drop, Battery A); the set counts whole
days from the end of THE night window; insulin and battery show "112u · 2d" (units first, the sooner of the 7-day
average dose and the reservoir's own life); Omnipod shows ">50u" only when no amount is given.

**New from this research: the controller is a part too**, when a phone (or a PDM) runs the algorithm (AAPS, Loop,
Trio, CamAPS FX / mylife Loop, twiist, DBLG2). Its battery and its last contact decide whether
automation runs at all. The sources already carry it: Nightscout `uploader.battery` / `uploaderBattery` ([AAPS][aaps-ds],
[Loop][nk-ds]), Tidepool's `controllerStatus` battery ([TidepoolService][tps-dd]), CamAPS "Last time connected to pump"
([manual p.36](https://s3-eu-west-1.amazonaws.com/camdiab.user.manual/user_manual_fx_mmoll_commercial.pdf)), Gluroo's
header with the Omnipod 5 phone's battery ([Gluroo](https://gluroo.com/support/integration-omnipod-5/)). It joins the stack
only where the algorithm runs off the pump, and only when low or out of touch.

| Part | Life | Change events in the sources | Level / state in the sources |
|---|---|---|---|
| Site | set 2–3 d or 7 d, pod 72 h + 8 h, patch 3 d | NS `Site Change`; Tandem `LID_CANNULA_FILLED` / `LID_TUBING_FILLED` ([tconnectsync][tc-cart]); Tidepool `prime` (`cannula` / `tubing`) ([platform][tp-prime]); Glooko `pod_activated`, `set_site_change`… ([nightscout-connect][nc-map]); AAPS `CANNULA_CHANGE`, `TUBE_CHANGE` ([AAPS][aaps-te]); CareLink's CSV fills ([50](50-pump-users.md)) | pod / patch time left: Loop's pump highlight, Medtrum `remainingTime` ([HA integration][mt-ha]), EasyFollow "2d 22h left" |
| Insulin | units; a cartridge or pod has its own life | NS `Insulin Change`; Tandem `LID_CARTRIDGE_FILLED`; Tidepool `reservoirChange` ([platform][tp-resv]); Glooko `reservoir_change` | NS `pump.reservoir` (+ `reservoir_display_override`), Tidepool `pumpStatus.reservoir` ([platform][tp-pumpstatus]), Medtrum `remainingDose`, CareLink `reservoirRemainingUnits` |
| Battery | AA, rechargeable, or inside the pod / patch | NS `Pump Battery Change` | NS `pump.battery.percent` / `voltage`; Tidepool `battery` `charging` / `full` / `unplugged` ([platform][tp-batt]); Tandem only in the daily basal event ([tconnectsync][tc-batt]) |
| Controller | the phone's battery | — | NS `uploader.battery`, `isCharging`; Tidepool `controllerStatus` |

### 1.2 Modes across pumps

From the modes research ([key links](#sources-for-1)); vendors' names kept, because the person knows them.

| Kind | Pumps and names | Data | Sukrara (decided or pending) |
|---|---|---|---|
| **Less insulin** | Omnipod 5 Activity (150 mg/dL, 1–24 h); 780G Temp Target (150, 30 min–24 h, no auto corrections); Tandem Exercise (140–160, 30 min–8 h or open); CamAPS Ease-off (≤ 24 h, plannable); Diabeloop Zen (target raised, 1–8 h); twiist Workout; Loop / Trio overrides < 100 %; AAPS Activity temp target or profile % | CareLink `TEMP_TARGET` + time left; NS `Temporary Target`, `Temporary Override`, `Profile Switch`, `Exercise`; Tandem user mode `Exercising` ([tconnectsync][tc-mode]) | slot 2 + band, the vendor's name |
| **More insulin** | CamAPS Boost (~+35 %, ≤ 12 h); overrides > 100 %; AAPS Eating soon; Loop / twiist Pre-Meal (≤ 1 h or until carbs); Tandem user mode `EatingSoon` exists in the pump's event log ([tconnectsync][tc-mode]; which pumps offer it: unverified); DBLG2 fat-meal mode | NS `Temporary Override` with `insulinNeedsScaleFactor` > 1 (Loop), `Temporary Target` low (AAPS) | slot 2 + band, own icon and blend (direction readable) |
| **Sleep** | Tandem Sleep (112.5–120, no auto boluses, schedules); DBLG2 Night; AAPS "Sleep" | tconnectsync `Sleep`; Tidepool override `sleep` ([platform][tp-override]) | band only (routine) |
| **Automation limited** | 780G Safe Basal ("Exit in X:XX", ≤ 4 h); Omnipod 5 Limited (≥ 20 min without CGM); CamAPS Attempting (orange, pre-set basal after ~30 min, [TGA](https://www.tga.gov.au/safety/recalls-and-other-market-actions/market-actions/mylife-camaps-fx-app)); Control-IQ inactive; iLet BG-run; AAPS LGS or loop disabled by constraints | CareLink shield `SAFE_BASAL`; Tandem PCM state ([tconnectsync][tc-pcm]); Glooko `pumpOp5Limited` ([nightscout-connect][nc-glooko]); AAPS `CLOSED_LOOP_LGS` ([AAPS][aaps-rm]) | floor segment; a pill only when an action restores it |
| **Manual** | auto off in every system | CareLink manual; AAPS `OPEN_LOOP` / `DISABLED_LOOP`; Trio `dosingMode` `open`; Tandem `NoControl` / `OpenLoop` | floor segment "manual"; a manual temp basal as a % label |
| **Pause that doesn't restart itself** | Omnipod 5 pause 0.5–2 h (tap Start); Tandem Stop insulin; Loop suspend; AAPS Disconnect / Suspend; Accu-Chek Solo STOP (beeps hourly, [manual](https://www.manualslib.com/manual/2240452/Accu-Chek-Solo.html)) | NS `Temp Basal` rate 0 `reason: suspend` (Loop), `Suspend Pump` / `Resume Pump`, AAPS `SUSPENDED_BY_USER` / `DISCONNECTED_PUMP` with a duration | "Insulin stopped" pill once the pause time is over and delivery hasn't resumed |
| **Stop before or at a low** | 780G suspend before / on low; Control-IQ suspend (reason `AutoSuspendByPlgs`, [tconnectsync][tc-susp]); Medtrum low / predictive low suspend (codes 64 / 65, [HA integration][mt-const]); AAPS LGS | CareLink `pumpBannerState`; Tandem suspend reason | floor segment (round 11 redraws its look) |
| **Pump stopped itself** | occlusion, empty reservoir, flat battery, pod expired, alarm | Tidepool alarm types ([platform][tp-alarm]); Tandem suspend reason `TerminatedByAlarm`; Medtrum 96–102; IDS annunciations (§5.2) | red floor segment; *Delivery stopped* pill |
| **Extended / dual bolus** | 780G square / dual, Omnipod 5 extended (manual mode only), Tandem ≤ 8 h, AAPS | CareLink `DUAL_BOLUS` / `SQUARE_BOLUS`; NS `Combo Bolus` (`splitNow` / `splitExt`, `relative`); Loop `Correction Bolus` `type: Square`; Tidepool `extended` / `combination` | ring for the extended part's time left; one marker with the total |

Usage facts that shaped this: 780G users leave SmartGuard under once a week
([n = 7,499](https://pubmed.ncbi.nlm.nih.gov/38377317/)); Omnipod 5 Limited over 10 % of the time points at sensor
placement; Tandem advises Sleep nightly; CamAPS Ease-off must start 60–90 min early; tconnectsync's Sleep / Exercise
intervals are unreliable in Nightscout. Left out on purpose: target settings (Pump page), SMB / temp-basal markers,
learning / autosens, max / min delivery limits, block / lock modes, insulin type, a separate shower state (a pause covers it).

### 1.3 What each system's active insulin counts

Sukrara shows **the source's number with its age**, never one of its own ([50](50-pump-users.md) §1).

| System | Counts | Below 0 | Where it reaches a viewer |
|---|---|---|---|
| MiniMed 780G | boluses only, auto corrections included by inference; active insulin time 2–3 h ([Medtronic](https://www.minimed.com/en-us/support/product-support/780g/adjusting-active-insulin-time)) | — | MiniMed Mobile notification; CareLink `activeInsulin.amount` |
| Omnipod 5 | basal it delivers + boluses; manual bolus decays linearly; Activity raises the shown value | shown as 0 | app notification "IOB: x U" ([xDrip+][xd-ui]); Glooko only with a bolus ([nightscout-connect][nc-iob]) |
| Control-IQ (t:slim, Mobi) | basal above / below the profile + all boluses | clamped to 0, even at −6 u ([Tandem](https://www.tandemdiabetes.com/hc/en-us/articles/1500011432222-Insulin-on-Board-IOB-with-Control-IQ-)) | pump only; Source logs it at each bolus (`LID_BOLUS_COMPLETED.iob`, [tconnectsync][tc-bolus]), so no live series |
| CamAPS FX / mylife Loop | bolus-calculator insulin only, "excludes algorithm driven insulin" | — | behind a tap on the home screen ([manual p.36](https://s3-eu-west-1.amazonaws.com/camdiab.user.manual/user_manual_fx_mmoll_commercial.pdf)) |
| iLet | none shown | — | — |
| Loop, Trio, AAPS, OpenAPS, twiist | net of the scheduled basal, all insulin (bolus + basal parts) | yes | NS `loop.iob` / `openaps.iob` (`basaliob` split in OpenAPS-style); AAPS broadcast `bolusIob` / `basalIob` / `iob` ([AAPS][aaps-bc]) |
| xDrip+ (any source) | stores "bolus IOB" only ([xDrip+][xd-ps]) | — | its broadcast `pumpJSON` |

Nightscout itself shows a device's IOB only while it's at most 30 min old, prefers Loop's over a pump's, and reads a
pump's as `pump.iob || pump.bolusiob` ([iob.js][ns-iob]). Users trip on the difference: "phantom IOB" on Omnipod 5
([FUDiabetes](https://forum.fudiabetes.org/t/omnipod-5-keep-tweaking-or-reset/15567)); a pump at 1.6 u while
Nightscout showed 0.34 ([600SeriesUploader #273](https://github.com/pazaan/600SeriesAndroidUploader/issues/273));
"There is no 'negative' IOB in our bodies" ([AAPS #1311](https://github.com/nightscout/AndroidAPS/issues/1311)).
So the Pump page says what the number counts, and the disc shows a minus only when the source sends one.

### 1.4 The states a viewer must be able to say

One vocabulary for every source, close to Tidepool's `pumpStatus` (itself LoopKit's `PumpManagerStatus`,
[TidepoolService][tps-map]) plus what the vendors add:

| Axis | Values | Notes |
|---|---|---|
| **Delivery** | scheduled · temporary (rate or %) · automated · suspended (by the person / by the pump before a low / by the pump for a fault / by the controller) · unknown | `suspended` needs *who* and *until*; a 0-rate temp basal is not a suspend (Trio showed "Suspended" for it, [#1663](https://github.com/nightscout/Trio/issues/1663); Loop's "fake cancel" enacts rate 0, [NightscoutService][nss-enacted]) |
| **Automation** | automatic · limited · manual · off · unknown | each with the vendor's word |
| **Temporary mode** | less insulin · more insulin · sleep · custom, with name, target, %, start, expected end | an interval, not a flag |
| **Bolus** | none · starting · delivering *x of y* (estimated or reported) · extended running *x of y, ends hh:mm* · finished (delivered of programmed, how it ended) · uncertain | Tidepool `bolusDelivery` `initiating` / `delivering` / `canceling` ([platform][tp-bolusdel]); Tandem's end reasons `UserAborted` / `TerminatedByAlarm` / `Completed` ([tconnectsync][tc-bolus]) |
| **Uncertain delivery** | yes / no | LoopKit `deliveryIsUncertain`, Tidepool `deliveryIndeterminant` ([platform][tp-pumpstatus]): "the pump may or may not have delivered"; never shown as delivered |
| **Link** | fresh · old (with age) · lost; and *where the algorithm runs* (pump or phone) | on-pump algorithms keep dosing when the phone loses the pump; phone-run ones stop ([notes on modes](#sources-for-1)) |
| **Parts** | §1.1 | each with its own time |

### Sources for §1

Modes: [Omnipod 5 technical guide](https://www.omnipod.com/sites/default/files/omnipod-5_technical-user-guide_uk-en_06-25.pdf) ·
[780G user guide](https://www.medtronicdiabetes.com/sites/default/files/library/download-library/user-guides/MiniMed-780G-system-user-guide.pdf) ·
[xDrip+ `PumpBannerState`](https://github.com/NightscoutFoundation/xDrip/blob/8532095b9333ae9939a95e0d116a198f20392617/app/src/main/java/com/eveningoutpost/dexdrip/cgm/carelinkfollow/message/PumpBannerState.java) ·
[Tandem Mobi guide](https://assets.ctfassets.net/k5s5iz8jouwn/35k3yosmS1NcqFhcK8Hi3M/c58f22f10d4497d3304532cb976744d3/user-guide-tandem-mobi-control-iq-7-6-0-3-mgdl-en-us-aw1012691.pdf) ·
[CamAPS FX manual](https://s3-eu-west-1.amazonaws.com/camdiab.user.manual/user_manual_fx_mmoll_commercial.pdf) ·
[iLet meal announcements](https://www.betabionics.com/articles/meal-announcements/) ·
[DBLG1 guide](https://hellokaleido.com/wp-content/uploads/2026/03/DBLG1Z-RA-IFU-001-mgdl-en-Rev9-User-guide-mgdl-en.pdf) ·
[AAPS screens](https://androidaps.readthedocs.io/en/latest/DailyLifeWithAaps/AapsScreens.html) ·
[AAPS temp targets](https://androidaps.readthedocs.io/en/latest/DailyLifeWithAaps/TempTargets.html) ·
[LoopDocs overrides](https://loopkit.github.io/loopdocs/operation/features/overrides/) ·
[Nightscout `OpenAPS Offline`](https://github.com/nightscout/cgm-remote-monitor/pull/8568) ·
[Omnipod 5 and swimming](https://pmc.ncbi.nlm.nih.gov/articles/PMC13616093) ·
[PANTHER Control-IQ](https://www.adces.org/docs/default-source/panthertools/panther-tool_control-iq_v02-23(1)1d014983-7f84-451a-ae70-1c9df75e0a57.pdf?sfvrsn=5fd66d59_3).

## 2. How others show pumps and modes

The vendor apps' home screens, graphs and bolus screens are in [50](50-pump-users.md) and its research page; Loop for
iOS in [50](50-pump-users.md#loop-for-ios). This adds the DIY viewers read in code, the surfaces beyond the home
screen, and the verdicts.

### 2.1 DIY systems and viewers

| App | Mode / loop state | Pump state | Parts | Freshness | Surfaces |
|---|---|---|---|---|---|
| **Nightscout** web | Loop pill symbols ↻ looping, ⌁ enacted, ⏀ recommendation, x error, ⚠ warning ([loop.js][ns-loopsym]); OpenAPS adds ◉ waiting ([openaps.js][ns-oapssym]); an `OpenAPS Offline` treatment silences its alerts ([openaps.js][ns-offline]); override pill "BG Target: 90 \| O: 120% ⇥ 18:30", ∞ when open ([override.js][ns-override]) | pump pill status `normal` / `bolusing` / `suspended` from `pump.status` ([pump.js][ns-pump-status]) | reservoir (warn 10 U, urgent 5 U), battery % or V (30 / 20 %, 1.35 / 1.3 V), Omnipod "50+ U" ([pump.js][ns-pump-prefs]); CAGE 44 / 48 / 72 h, IAGE 44 / 48 / 72 h, BAGE 312 / 336 / 360 h ([cannulaage.js][ns-cage]) | "Last Clock" warn 30, urgent 60 min; loop warn 30, urgent 60 min | web; alerts by Pushover; every plugin's value also at `/api/v2/properties` ([api2][ns-props]) |
| **AAPS** | running mode on home and as a band on the graph; `OPEN_LOOP`, `CLOSED_LOOP`, `CLOSED_LOOP_LGS`, `DISABLED_LOOP`, `SUPER_BOLUS`, `DISCONNECTED_PUMP`, `SUSPENDED_BY_PUMP` / `_USER` / `_DST` ([RM.kt][aaps-rm]) | temp basal, extended bolus, last bolus in the pump status ([PumpStatusProviderImpl][aaps-pumpjson]); bolus progress % | status lights: cannula 48 / 72 h, reservoir 80 / 10 U, battery 51 / 26 % ([IntKey.kt][aaps-lights]) | last connection minutes | phone, Wear OS complications (running mode, IOB split, target time left, [docs](https://androidaps.readthedocs.io/en/latest/RemoteFeatures/RemoteControlWearOS.html)), Garmin, a broadcast (§3.3) |
| **Trio** | `dosingMode` closed / open / low glucose suspend / basal testing ([DosingMode.swift][trio-dm]); loop dot yellow at 6–10 min, red after 10 ([TrioDocs](https://triodocs.org/usage/interface/)); Adjustment Status for the running override | "Bolusing x of y U", pump status `normal` / `suspended` / `bolusing` ([PumpStatus.swift][trio-ps]) | reservoir, pod life, battery (Medtronic) | last loop | phone, Live Activity (glucose, IOB, COB, last loop; lock screen, Watch, CarPlay, [TrioDocs](https://triodocs.org/configuration/settings/notifications/live-activity/)), watch app |
| **LoopFollow** | not looping after 16 min (alarm); override from `devicestatus.override` (Loop) or treatments (Trio) ([DeviceStatus.swift][lf-ds]) | suspend / resume treatments; SMBs apart from boluses by `automatic` or `SMB` ([Treatments.swift][lf-tr]) | reservoir with Omnipod's ">50" gaps carried 30 min, discarded at a new pod ([PumpReservoir.swift][lf-res]); pump change 12 h before 72 h; battery | pump clock (but see [#851](https://github.com/loopandlearn/LoopFollow/issues/851), Avoid 1) | iPhone, Watch, Live Activity, alarms |
| **Nightguard** | from `/api/v2/properties` ([NightscoutService][ng-props]) | temp basal % and time left from AAPS's `pump.extended` ([NightscoutService][ng-ds]) | reservoir; it also **writes** site, sensor and battery change treatments | — | iPhone, Watch |
| **xDrip+** | an external status line pushed by AAPS (free text: IOB, temp basal) shown above the graph and sent on to watches ([xDrip #2636](https://github.com/NightscoutFoundation/xDrip/discussions/2636)) | — | three numbers only: reservoir, bolus IOB, battery, as "📟112U 🔋80%" ([PumpStatus.java][xd-ps]); Nightscout-follow falls back to the **phone's** battery when the pump sends none ([NightscoutFollow.java][xd-nsf]) | per value | phone, watches |
| **GlucoDataHandler** | — | — | IOB and COB only: from AAPS's broadcast, Nightscout's `/pebble`, or a chosen app's notification by regex ([NotificationReceiver.kt][gdh-notif]) | — | widgets, Wear, Android Auto |
| **Juggluco** | — | — | its own IOB from doses labelled in Juggluco ([50](50-pump-users.md)) | — | phone, watches |
| **Garmin faces** | LoopFace: no loop or reservoir status ([docs](https://loopface.app/docs/)); NightscoutWatch2: letters L (no loop > 15 min), P (pump suspended or battery ≤ 25 %), R (reservoir ≤ 20 U) ([store](https://apps.garmin.com/en-US/apps/2a6da9b4-af1a-41d9-8586-5022ce7c6c3b)) | | | | watch |

### 2.2 Official apps: the surfaces beyond the home screen

| App | Lock screen / notification | Widget | Watch | Follower |
|---|---|---|---|---|
| Omnipod 5 | ongoing notification with the mode and IOB, dashes when unknown ([UK guide](https://www.omnipod.com/sites/default/files/Omnipod-5_User-Guide-SoC_United-Kindgom_English.pdf)); Limited after 20 min without CGM, its alarm only after 1 h ([US guide](https://www.omnipod.com/sites/default/files/Omnipod-5_User-guide-1-0.pdf)) | none found | none ([FAQ](https://www.omnipod.com/current-podders/resources/omnipod-5/faqs/phone-control-mobile-apps)) | none live; Glooko hourly; Omnipod Discover weekly ([Insulet](https://investors.insulet.com/news/news-details/2026/Insulet-Announces-Omnipod-Discover-Now-Available-in-U-S-/default.aspx)) |
| CamAPS FX / mylife Loop | Android "Quick Status Check": glucose and the mode on the locked screen (p.38) | iOS: glucose, trend, Auto mode and time since the update (p.39) | none found | Companion: Auto mode, Boost / Ease-off, reservoir, battery; a disconnect icon after 12 min without data (p.68, p.91) |
| Tandem Mobi / t:slim app | alerts only while the app is open ([Mobi guide](https://www.tandemdiabetes.com/docs/default-source/user-guide/user-guide-tandem-mobi-control-iq-7-6-0-3-mgdl-en-us-aw1012691.pdf?sfvrsn=11d2f5d7_3)) | none | none | none; Source "not intended … as a remote monitoring tool" ([Tandem](https://www.tandemdiabetes.com/support-center/software-and-apps/tandem-source/article/data-sharing-capability-tandem-source)) |
| MiniMed Mobile (780G) | ongoing notification: glucose, arrow, active insulin, shield ([49](49-minimed.md)) | none (the old one is gone) | Apple Watch, phone nearby; alerts on the watch only while the phone is locked ([guide](https://www.minimed.com/content/dam/documents/en-us/MiniMed-Mobile-App-User-Guide.pdf.coredownload.inline.pdf)) | CareLink Connect, ≤ 5 partners |
| iLet | — | — | — | Bionic Circle: insulin left, battery, glucose, meals, doses ([guide](https://www.betabionics.com/wp-content/uploads/LA000119_D-Bionic-Circle-App-User-Guide.pdf)); no occlusion or low-cartridge alerts ([Play reviews](https://play.google.com/store/apps/details?id=com.betabionics.circle&hl=en)) |
| Medtrum EasyTouch / EasyView | status words: "Delivering Basal / Normal Bolus / Extended Bolus, Lost Pump, Occlusion Detected, Empty Reservoir, Patch Expired, Patch Battery Depleted", patch life under them ([guide](http://eifron-diabetes.gr/wp-content/uploads/2021/02/D-UG889001GB-Medtrum-EasyTouch-App-User-Guide-V1.5.pdf)) | — | — | EasyFollow ~2 min |
| Diabeloop DBLG1 / DBLG2 | loop ON / OFF; "Waiting for glucose values" during warm-up, then starts on its own ([guide](https://www.dbl-diabetes.com/wp-content/uploads/2025/01/DBLG1E-RA-IFU-001-mmoll-en-Rev0-User-guide_mmoll-en.pdf)); Zen and Night on home ([Diabeloop](https://www.diabeloop.com/products)) | unverified | unverified | unverified |
| Accu-Chek Solo | Status: basal, ongoing boluses, reservoir, a "no communication" and a STOP symbol | — | — | — |
| Glooko (clinic view) | an Omnipod 5 "System" row: Automated, Automated: Activity, Automated: Limited, Manual; no basal line in Automated ([Glooko](https://support.glooko.com/hc/en-us/articles/4480777604499-How-do-I-view-the-system-details-data-from-my-Omnipod-5)) | | | |
| Tidepool (clinic view) | letters on the basal row: A automated, M manual, E exercise, Z sleep; a dotted line for scheduled basal not delivered; Time in Automation, "Automation Exited" ([Tidepool](https://support.tidepool.org/hc/en-us/articles/360060243891-Viewing-your-Tandem-t-slim-X2-insulin-pump-with-Control-IQ-technology)) | | | |

Third parties fill the gaps vendors leave: Gluroo reads Omnipod 5's notification for mode and IOB ("EXPERIMENTAL AND
ALPHA QUALITY … MUST ALWAYS REFER TO THE LIVE DATA ON THE … OMNIPOD 5 APP"); Sweet Dreams and PumpDash put Tandem
Source data on a Live Activity and the watch, PumpDash with "pump data age" ([pumpdash.app](https://pumpdash.app/));
Guardian Monitor shows the 780G's active insulin and set status on a Live Activity
([App Store](https://apps.apple.com/us/app/guardian-monitor/id1546989938)).

### 2.3 Resemble

Each with why it matters in the person's day.

1. **A named fallback state with its cause and what happens now** (CamAPS *Attempting* with its causes and "pre-set
   basal after ~30 min"; Omnipod 5 *Limited*; Diabeloop "Waiting for glucose values"). At night or in a hurry the
   person learns that delivery is safe but reduced, and why, without opening the vendor app.
2. **A time next to every value** (CamAPS "Last time connected to pump", its widget's elapsed time, Trio's last loop,
   PumpDash's data age). A locked phone, a widget or a watch shows old data as if new unless it says otherwise.
3. **Dashes, not old numbers** (Omnipod 5's notification, Trio's proposed complications
   [PR #1723](https://github.com/nightscout/Trio/pull/1723)). A stale IOB invites a wrong correction.
4. **Freshness thresholds that change the mark** (Trio 6 / 10 min; Nightscout 30 / 60 min; Loop's ring 6 / 16 min).
   Tied to where the algorithm runs: for a phone-run loop, stale means *not dosing*.
5. **Mode as a band on the graph, with time left** (CamAPS bar + Boost / Ease-off bands; Tidepool and Glooko rows;
   AAPS target time left). Users forget modes: "I put it in activity mode yesterday and forgot to take it out! 140 all
   night long" ([FUDiabetes](https://forum.fudiabetes.org/t/control-iq-first-day-thoughts/9388?page=2)).
6. **Mode and IOB in the ongoing notification** (Omnipod 5, CamAPS, MiniMed Mobile). The phone is locked most of
   the day; the lock screen is the glance surface that always exists.
7. **Parts for followers** (Bionic Circle, CamAPS Companion): "I would like to see the battery life and how much
   insulin is left" ([App Store](https://apps.apple.com/us/app/bionic-circle/id6477549955)). A parent plans the
   evening change, a partner brings the charger.
8. **One status slot with a fixed priority, each state naming its exit** (Loop's status row, [50](50-pump-users.md#loop-for-ios)).
9. **Parts quiet until the pump's own thresholds** (Loop's reservoir colours at 25 / 10 %, units only when low; pod
   life only in its last stretch; Omnipod "50+ U" honest).
10. **Suspend said in words with what it means** (Medtrum "Occlusion Detected"; Solo's hourly "no insulin is being
    delivered").
11. **Automatic doses smaller than the person's own** (780G bars, Tandem navy drops, AAPS / Trio small triangles;
    [50](50-pump-users.md) §2), and never one marker per microdose.

### 2.4 Avoid

1. **"Looping" from a field that only proves an upload.** LoopFollow keyed freshness on `pump.clock`, so a night on
   scheduled basal showed as looping ([#851](https://github.com/loopandlearn/LoopFollow/issues/851)); Loop's
   `pump.clock` is the decision time, not the pump's last contact ([NightscoutService][nss-pump]). Freshness of the
   loop = the last *enacted* decision; of the pump = the pump's own time.
2. **Silent drops out of automation.** "Loop silently disabled by constraints after brief pump BLE dropout – no alarm"
   ([AAPS #5091](https://github.com/nightscout/AndroidAPS/issues/5091)); Omnipod 5 shows Limited after 20 min but rings
   after 1 h. Sukrara can't add pump alarms on the wearer, but the floor segment and the follower news must show it.
3. **An active insulin that leaves insulin out without saying so** (CamAPS "excludes algorithm driven insulin",
   behind a tap; xDrip+'s "bolus IOB" shown as IOB). Say what it counts.
4. **Pump state only while the vendor app is open or the phone is locked** (Tandem alerts, MiniMed watch alerts).
5. **Wrong or contradictory states**: "Suspended" during a 0 U/h temp basal (Trio #1663); "35791394 h 4 min" on a
   watch during a suspend ([PR #131](https://github.com/DIY-T1D/AndroidAPS/pull/131)); the pump's battery replaced by
   the phone's (xDrip+ Nightscout-follow, [code][xd-nsf]); a pill saying not looping when it is
   ([Loop #1484](https://github.com/LoopKit/Loop/issues/1484)).
6. **Blanks without a reason** ("NaN U" reservoir, [PR #93](https://github.com/Baz00k/AndroidAPS/pull/93); empty
   properties shown as "not looping", [nocturne #2959](https://github.com/nightscout/nocturne/pull/2959)). Every
   empty value says why: not sent by this pump, old, lost.
7. **Letter codes as the only signal** (NightscoutWatch2 L / P / R, Tidepool A / M / E / Z): words where there's
   room, an icon plus a word where there isn't.
8. **Parsing free text** (LoopFollow reads COB and the carb ratio out of oref's `reason` string,
   [DeviceStatusOpenAPS.swift][lf-oaps]; AAPS's pump status is a translated sentence, §3.1). It breaks with the
   language and the version.
9. **A level without an alert for followers** (Bionic Circle shows the cartridge but never warns); and the reverse,
   loop alarms buried among glucose alarms ([Loop #333](https://github.com/LoopKit/Loop/issues/333)).
10. **A feature that vanishes in an update** (Bionic Circle 1.3.0 dropped battery and cartridge: "the pump battery
    and insulin cartridge level is gone!", back in 1.3.1). Contract tests per source keep Sukrara's from regressing.
11. **A temporary mode that changes or sticks without a cue**: "has gone into exercise mode, and didn't know how long
    it was before noticing it" ([FUDiabetes](https://forum.fudiabetes.org/t/tandem-exercise-mode/14360)).

## 3. How Sukrara can read it

| Source | Platform | Fresh | Auth | Pumps it brings | Open code, licence |
|---|---|---|---|---|---|
| **Nightscout** (API v1 / v2 / v3) | both | as its uploader: 1–5 min (loops), ~1.5 min (CareLink), ≥ 1 h (Tandem, Glooko) | read token, or API secret (full access) | every loop's pump (AAPS, Loop, Trio, OpenAPS), Tandem (tconnectsync, controlX2), 780G (CareLink bridges), Omnipod 5 history (Glooko) | Nightscout AGPL-3.0 |
| **AAPS broadcast** | Android, same phone | each loop (~5 min) and live during a bolus | none (any app can listen) | AAPS's pumps ([list](https://androidaps.readthedocs.io/en/latest/Getting-Started/CompatiblePumps.html): Dana, Omnipod, Medtrum, Accu-Chek Combo / Insight, older Medtronic…) | AAPS AGPL-3.0 |
| **Official app notification** | Android, same phone | as posted | notification access | Omnipod 5, CamAPS FX / mylife Loop, MiniMed (done, [49](49-minimed.md)), Medtrum, Diabeloop (unverified) | xDrip+ GPL-3.0, GDH MIT |
| **CareLink** | both | ~1.5 min | the person's login, browser once | 780G, MiniMed Fit (unverified) | [49](49-minimed.md), [51](51-minimed-source.md), [52](52-carelink-history.md) |
| **Medtrum EasyView** | both | ~2 min | a follower account | Medtrum Nano / TouchCare | HA integration MIT, xDrip4iOS GPL-3.0 |
| **Tandem Source** | both | hourly to "many hours" | Tandem login (OIDC), US / EU | t:slim X2, Mobi | tconnectsync MIT; Tandem's terms forbid it (§3.6) |
| **Tandem, local Bluetooth** | Android | live | 6-digit pairing code | t:slim X2, Mobi | pumpX2 MIT; takes the official app's slot ([28](28-insulin-pump.md)) |
| **Tidepool** | both | not live | OIDC; password grant for partners only | Loop, Trio, twiist, Uploader devices | platform BSD-2 |
| **Glooko** | both | ~40 min to hours | partner API; unofficial login impersonates its app | Omnipod 5, Tandem, mylife / CamAPS | nightscout-connect AGPL-3.0 |
| Health Connect / HealthKit | — | — | — | Health Connect has no insulin record ([Android](https://developer.android.com/health-and-fitness/health-connect/data-types)); HealthKit has insulin as basal / bolus only, and the Mac can't read it ([44](44-external-sources.md)) | — |

### 3.1 Nightscout

**Endpoints.** v1 `/api/v1/devicestatus.json?count=…` and `/api/v1/treatments.json?find[created_at][$gte]=…`, with
`api-secret` (SHA-1 of the secret: full write access) or `token=` (a role). v2 `/api/v2/properties[/iob,pump,loop,…]`
returns what the server's plugins computed (pump pill level, loop symbol, ages, IOB), used by Nightguard
([api2][ns-props]). v3 `/api/v3/{devicestatus,treatments}` with a JWT from `/api/v2/authorization/request/<token>`,
`/history/{lastModified}` returning changes **and deletions** (`isValid: false`), and `srvModified`
([security.md][ns-v3sec], [tutorial][ns-v3hist]); pushes by socket.io ([44](44-external-sources.md)). No rate limit
in the server code; hosts may have their own (unverified). **A follower is just another reader with a token**, which
is why Nightscout is every DIY family's follower path.

**There is no common shape for the mode.** Per uploader:

| Uploader (`device` / `enteredBy`) | `devicestatus` | Mode and temporary modes | Notes |
|---|---|---|---|
| **AAPS** `openaps://<phone>` | `pump{clock, reservoir, battery.percent, status{status, timestamp}, extended{TempBasal*, ExtendedBolus*, BaseBasalRate, ActiveProfile, LastBolus*}}`, `openaps{suggested, enacted, iob}`, `uploaderBattery`, `isCharging`, `configuration` ([NSDeviceStatus][aaps-ds]); nothing when the pump's data is over 60 min old ([PumpStatusProviderImpl][aaps-pumpjson]) | `OpenAPS Offline` treatments carry `mode` (`CLOSED_LOOP`, `SUSPENDED_BY_PUMP`…), `autoForced`, `reasons`, `duration` ([RunningModeExtension][aaps-rmns]); `Temporary Target`; `Profile Switch` with `percentage` | `pump.status.status` is the running mode **translated into the phone's language** ([TranslatorImpl][aaps-tr]): never parse it. Treatments also carry `pumpType`, `pumpSerial`, `pumpId` |
| **Trio** `Trio` | `openaps{iob, suggested, enacted, version, recommendedBolus, dosingMode}` ("Raw value, not the localized name: followers parse this"), `pump{clock, battery, reservoir, status{status, bolusing, suspended, timestamp}, bolusIncrement}`, `uploader{battery, batteryVoltage, isCharging}` ([NightscoutStatus.swift][trio-ns]) | `dosingMode` `closed` / `open` / `lowGlucoseSuspend` / `basalTesting`; `Temporary Target`; overrides as `Exercise` with duration (open = 43 200 min) and the **name only** in `notes` ([OverrideStorage][trio-ex]) | an override's % and target don't reach Nightscout |
| **Loop** `loop://<phone>` | `pump{clock (= the decision's time), pumpID, manufacturer, model, secondsFromGMT, reservoir (left out when > 15 min old), reservoir_display_override, battery.percent, suspended, bolusing}`, `loop{iob, cob, predicted, automaticDoseRecommendation, recommendedBolus, enacted, failureReason}`, `override{active, name, currentCorrectionRange, duration (s left), multiplier}`, `uploader` ([NightscoutService][nss-pump], [NightscoutKit][nk-ds]) | override in devicestatus and as `Temporary Override` treatments (`reason`, `correctionRange`, `insulinNeedsScaleFactor`); **no closed / open loop field** (unverified how open loop shows) | `suspended` / `bolusing` sit directly in `pump`, while Nightscout's pill reads them from `pump.status` ([pump.js][ns-pump-status]): Loop's suspend likely never reaches the pill (inference from the code). Suspend uploads as `Temp Basal` rate 0 `reason: suspend`; **resume uploads nothing** ([DoseEntry][nss-dose]) |
| **OpenAPS** rigs `openaps://<host>` | `openaps{iob, suggested, enacted, version}`, `pump{clock, battery, reservoir, status}`, `uploader`, `mmtune` ([oref0 ns-status.js][oref-ns]) | temp targets | — |
| **tconnectsync** `Pump (tconnectsync)` | battery once a day, from the daily basal event ([process_device_status][tc-batt]) | `Sleep`, `Exercise` treatments ([parser][tc-ns]); Control-IQ on / off not uploaded (unverified) | treatments `Temp Basal`, `Combo Bolus`, `Site Change`, `Basal Suspension`, `Basal Resume`, `Alarm`, `CGM Alert`, sensor events; delay ≥ 1 h |
| **controlX2** `ControlX2` (Tandem, local) | `pump{battery.percent, reservoir, iob{bolusIob, iob}, status{status, bolusing, suspended}, clock}`, `utcOffset` ([model][cx2-ds]) | — | its README still lists the upload as planned ([README][cx2-readme]) |
| **CareLink** (xDrip+ follower, carelink-bridge, nightscout-connect) | reservoir, pump battery, active insulin, conduit state ([nightscout-connect][nc-cl]) | per bridge | Sukrara reads CareLink itself ([51](51-minimed-source.md)) |
| **Glooko** (nightscout-connect) | `pump.iob` from the newest bolus record only ([convert.js][nc-iob]) | Omnipod 5 Automated / Manual / Limited / Activity and max / paused bands as **historical `Note`s with a duration**; "no live pump status" ([docs][nc-glooko]) | its login presents itself as Glooko's Android app ([index.js][nc-login]) |

**Treatments → Sukrara.** Nightscout's own lists: [careportal.js][ns-careportal], [ddata.js][ns-ddata]; LoopFollow's
routing is a good reference ([Treatments.swift][lf-tr]).

| `eventType` (fields) | Written by | In Sukrara |
|---|---|---|
| `Correction Bolus` / `Meal Bolus` / `Snack Bolus` / `Bolus` with `automatic: true`, `isSMB`, `type: "SMB"`, or `SMB` | Loop (`automatic`), AAPS (`Correction Bolus` + `type: SMB`, [BS.kt][aaps-bs]), Trio (`SMB`) | automatic dose → the delivery band; never a treatment, never mutes an alert (today it's skipped: [contract](../contracts/sources/nightscout/treatments.json)) |
| the same without those flags (`insulin`, `programmed`, `bolusOrigin`) | everyone | the person's bolus: read-only treatment, *From your pump*; delivered of programmed when they differ |
| `Combo Bolus` (`enteredinsulin`, `splitNow`, `splitExt`, `relative`, `duration`); Loop `type: Square` | careportal, AAPS, tconnectsync, Glooko | bolus with an extended part |
| `Temp Basal` (`rate`, `absolute`, `percent`, `duration`, `automatic`, `reason`) | Loop, AAPS (`type` `NORMAL` / `PUMP_SUSPEND` / `EMULATED_PUMP_SUSPEND` / `SUPERBOLUS`, [TB.kt][aaps-tb]), Trio, Glooko | a delivery interval; rate 0 with `reason: suspend` or a suspend type = suspended |
| `Suspend Pump` / `Resume Pump`; `Basal Suspension` / `Basal Resume` | Trio, tconnectsync | suspended interval |
| `OpenAPS Offline` (`mode`, `autoForced`, `reasons`, `duration`) | AAPS | automation interval; also silences Nightscout's loop alerts |
| `Temporary Target` (`targetTop`, `targetBottom`, `duration`, `reason`) | AAPS, Trio | temporary mode, direction from the target |
| `Temporary Override` (`reason`, `duration` / `durationType`, `correctionRange`, `insulinNeedsScaleFactor`) | Loop | temporary mode, direction from the factor |
| `Exercise` (`duration`, `notes`), `Sleep` | Trio overrides, tconnectsync, a person's log | temporary mode **only** when `enteredBy` is a loop or pump uploader; else the person's exercise entry |
| `Profile Switch` (`percentage`, `duration`) | AAPS | temporary mode when ≠ 100 % with a duration |
| `Site Change`, `Insulin Change`, `Pump Battery Change` | all | part changes (§1.1) |
| `Note` / `Announcement` from pump alarms | Loop, Glooko (`glookoAlarm`) | a pump alarm only with a structured code; else a note |

### 3.2 AAPS on the same phone (Android)

AAPS's *Samsung Tizen* plugin (a general data broadcaster the person turns on) sends `info.nightscout.androidaps.status`
after each loop, each sensitivity run and **each bolus-progress step** ([TizenPlugin.kt][aaps-bc]). Extras:
`glucoseMgdl`, `glucoseTimeStamp`, `slopeArrow`, `deltaMgdl`, `bolusIob`, `basalIob`, `iob`, `cob`, `phoneBattery`,
`rigBattery`, `suggested` / `enacted` JSON with their times, `baseBasal`, `profile`, `tempBasalStart`,
`tempBasalDurationInMinutes`, `tempBasalAbsolute` or `tempBasalPercent`, `tempBasalString`, `pumpTimeStamp`,
`pumpBattery`, `pumpReservoir`, `pumpStatus` (short text), and while a non-SMB bolus goes in `progressPercent` and
`progressStatus`. **The only source anywhere with live bolus progress that a viewer can read.** Missing: the running
mode as a value (text only), temporary targets, site age. It goes to every app with a receiver, with no permission
(L196–205): any app on the phone can read it, a lesson for Sukrara's own outputs. A follower gets AAPS's data through
Nightscout (or AAPS's own client app).

### 3.3 xDrip+ (Android)

xDrip+ keeps three pump numbers, reservoir, "bolus IOB" and battery, each with its time, from whichever source fed it
(Nightscout emulation, Nightscout follow, CareLink follow, AAPS's status, notification readers) ([PumpStatus.java][xd-ps],
[CareLinkDataProcessor][xd-cl]), and sends them as `pumpJSON` to registered watch apps ([BroadcastService][xd-bc]).
No modes, no bolus state. Use it only when xDrip+ is the person's hub, and prefer the original source.

### 3.4 Official apps' notifications (Android)

| App (package) | In the notification | Readers |
|---|---|---|
| Omnipod 5 (`com.insulet.myblue.pdm`) | the mode (Automated / Limited / Manual) and "IOB: x U" (the dashes when unknown are the app's dashboard tab, not the notification: §3.4.1) | xDrip+ reads the IOB with an English-only pattern ([UiBasedCollector][xd-ui]), GDH by a regex the person can edit ([PackageUtils][gdh-pkgs]), Gluroo the mode too |
| CamAPS FX / mylife Loop (`com.camdiab.fx_alert.*`) | glucose and Auto mode on / Attempting / off (Quick Status Check, p.38) | xDrip+ and GDH, glucose only ([UiBasedCollector][xd-ui-pk]) |
| MiniMed Mobile (`com.medtronic.*`) | glucose, arrow, active insulin, shield, status lines | Sukrara ([49](49-minimed.md)), by view id |
| Medtrum, Diabeloop DBLG2 (`com.diabeloop.dblg2`) | glucose; the rest unverified | xDrip+, GDH |

Offline and immediate, but no reading time, no history and wording that changes with language and version. The
pattern that holds up is [49](49-minimed.md)'s: read by **view id** from the custom layout, fall back to text, record
the app version, and say *the app changed* when the layout stops matching.

### 3.4.1 Omnipod 5, CamAPS FX, Guardian Connect: what a reader could rely on (#292, 2026-12-14)

Desk research (official guides, public code) plus each app's **string resources**: `aapt2 dump resources` of the
string table only, from APKs the owner downloaded (Omnipod 5 4.1.0, CamAPS FX mmol/L 1.4(189), Guardian Connect 3.5.0;
nothing installed, run or decompiled). No open-source project reads any of these apps' **alarm** notifications; xDrip+
and GlucoDataHandler read glucose or IOB only ([UiBasedCollector](https://github.com/NightscoutFoundation/xDrip/blob/e02fd01c1f16fe819a522d83a65e203a1089a41e/app/src/main/java/com/eveningoutpost/dexdrip/services/UiBasedCollector.java#L152-L260),
[GDH NotificationReceiver](https://github.com/pachi81/GlucoDataHandler/blob/c1753629f7d24dfcb673215fb7cd9ed4d8c33892/common/src/main/java/de/michelinside/glucodatahandler/common/receiver/NotificationReceiver.kt#L707-L736)).

| | Omnipod 5 | CamAPS FX / mylife | Guardian Connect / Simplera |
|---|---|---|---|
| Where it runs | the person's phone in the **US only**; Europe uses Insulet's locked Controller ([Insulet 2025](https://investors.insulet.com/news/news-details/2025/Insulet-Launches-Revolutionary-Omnipod-5-in-Five-More-Countries-in-Europe/default.aspx)) | Android, YpsoPump and Dana | Guardian Connect discontinued; Simplera on phones |
| Status notification | title `%1$s (IOB: %2$s U)` (resource `status_bar_notification`, the same "IOB" in Spanish, ~90 languages), mode words `status_bar_automated_mode` / `status_bar_limited_mode`; live: `Automated Mode (IOB: 0.85 U)`, no text ([xDrip PR #4185](https://github.com/NightscoutFoundation/xDrip/pull/4185)) | id 1, channel `notification_info_channel`, ongoing, a custom view with *CamAPS FX*, *Auto mode*, the state, unit, value ([GDH #374](https://github.com/pachi81/GlucoDataHandler/issues/374)) | glucose (xDrip+ reads it), channel *Status Information* (`LS_Channel_Status_Notifications_Name`) |
| Channels (names in resources; ids in code) | *Hazard Alarms*, *Advisory Alarms*, *Status*, *Custom Alerts*, *Reminders*, *Action Items* | not readable (below) | *Alerts*, *Status Information* |
| Alarm titles | in resources by name (`occlusion_alarm` *Blockage Detected* / *Bloqueo detectado*, `pod_alarm`, `pod_expired`, `pod_shut_off`, `low_reservoir` *Low Pod Insulin*, `system_alarm`, `pdm_alarm`, `data_corruption_alarm`, `check_bg_header`, `missed_egvs_title`) and pictured on the lock screen in the US guides ([EN](https://www.omnipod.com/sites/default/files/Omnipod-5_User-guide.pdf) pp. 185–197, 390–394; [ES-US](https://www.omnipod.com/sites/default/files/Omnipod-5_User_Guide_US_Espanol.pdf) pp. 189–201); *Pod Out of Insulin* and *Start Insulin* not found by name. *Pod Expired* and *Pod Shut-Off* are both hazard and advisory (same title) | **resource names stripped** (numbers only) and this download carries English only: no by-name lookup; the manual lists alert settings, no notification titles ([manual](https://s3-eu-west-1.amazonaws.com/camdiab.user.manual/user_manual_fx_mmoll_commercial.pdf) p.55) | sensor alerts only (`LS_Alerts_*`: *Lost Communication*, *Calibrate Now*…), no pump |
| Demo mode | none in the app (Insulet's *Omnipod 5 Simulator* is another package) | **yes**: the in-app training's virtual pump and CGM, which sounds no alarms (manual p.20, p.93) | none |

**Verdict per app.** (Since: the owner chose to build the Omnipod 5 reader from these strings, I4, unverified until a
real post: docs/50 "In Sukrara" I4. Its own strings ship in 12 languages, 17 configurations; the ~90 in the bundle are
its libraries'.) Omnipod 5: the evidence for a reader in the MiniMed pattern is the strongest (names and words in
the app, every language, a format for the status line), but no tester, no channel ids or ongoing flag, no proof of when
an alarm's post goes, and the US-only phone app: **findings only**, a reader waits for a US tester's capture.
CamAPS FX: obfuscated names rule out reading by name, and text in one language is the English-only trap
[49](49-minimed.md) warns about; its virtual mode is the cheapest capture (an account needed): **findings only**.
Guardian Connect / Simplera: a CGM app whose alerts Sukrara rings itself; nothing to build. Corrected in [44](44-external-sources.md):
Simplera's notification carries the value (xDrip+ has read it since 2024).

**What it would take, per app (the capture #292 asks for):** a phone with the app, `adb shell dumpsys notification
--noredact` in each state (automatic, limited, a pause, an alarm on screen and after it is acknowledged), with the
app's version and the phone's language; for Omnipod 5 in English and Spanish. The strings are in hand: the extraction
runs again with `python3 -I extract.py <out> <bundle>` (the #288 handoff).

### 3.5 Loop and Trio

From Android and the Mac, only through Nightscout (§3.1) or Tidepool (§3.7). Their richer state (LoopKit's
`PumpManagerStatus`: basal delivery state, bolus state, `deliveryIsUncertain`, battery, insulin type,
[LoopKit][lk-pms]) reaches Tidepool whole ([TidepoolService][tps-map]) but Nightscout only in part.

### 3.6 Tandem

- **Tandem Source** (what tconnectsync reads): login through `sso.tandemdiabetes.com` / `tdcservices…` OIDC, US and EU
  hosts ([tandemsource.py][tc-auth]); events from `api/reports/bff/pump-logs/{deviceAssignmentId}`. Useful events:
  user mode `Normal` / `Sleeping` / `Exercising` / `EatingSoon` ([events.py][tc-mode]); Control-IQ state `NoControl` /
  `OpenLoop` / `Pining` / `ClosedLoop` ([events.py][tc-pcm]); suspend with its reason (`UserAborted`,
  `TerminatedByAlarm`, `AutoSuspendByPlgs`) ([events.py][tc-susp]); bolus completed with the IOB at that moment and how
  it ended ([events.py][tc-bolus]); cartridge, cannula and tubing filled; alarms and alerts activated / cleared;
  battery once a day. **Uploads take "a few minutes to many hours"**, Source is "not intended … as a remote monitoring
  tool", and Tandem's terms forbid bots, scraping and "unauthorized third-party applications"
  ([terms](https://www.tandemdiabetes.com/legal/terms-of-use)); tconnectsync broke on a Tandem change before (v3.0.0).
  History, never live; an account-suspension risk to state plainly.
- **Local Bluetooth** (pumpX2): live everything (IOB, basal status, insulin left, bolus status), but it takes the
  pump's only phone slot ([28](28-insulin-pump.md)); only for someone who doesn't use Tandem's app (controlX2's case).

### 3.7 Tidepool

The richest vocabulary (§4.1, §5.2), but not live. Auth: Keycloak OIDC, access tokens of ≤ 10 min; the password
grant is "enabled only for trusted partners"; the legacy `X-Tidepool-Session-Token` still works
([developer.tidepool.org](https://developer.tidepool.org/TidepoolApi/)). Pump paths: Uploader by hand (t:slim X2,
Omnipod DASH, Medtronic 6xx), twiist cloud-to-cloud, Loop and Trio uploads; Omnipod 5 and 780G not listed
([devices](https://www.tidepool.org/providers/devices)); a Tandem cloud driver is in progress
([platform #983](https://github.com/tidepool-org/platform/pull/983)). Sharing invites carry a `follow` permission
([hydrophone](https://github.com/tidepool-org/hydrophone/blob/22fa91c5ef006a7944e1f0f01b77ceba8dc6d265/api/hydrophoneApi.go#L232-L258)).
Sukrara already imports from Tidepool ([27](27-tidepool.md)): pump history belongs there.

### 3.8 Glooko

Partner-only API ("Individual user One-Click access is not available",
[developers.glooko.com](https://developers.glooko.com/docs/oneclick)). Omnipod 5 data arrives about hourly
([Omnipod](https://www.omnipod.com/en-gb/current-podders/resources/omnipod-5/faqs/data-management)); nightscout-connect
measures ~40 min of lag ([docs][nc-lag]) and logs in as Glooko's own Android app. mylife Cloud closes on 2026-12-31 in
favour of Glooko ([mylife](https://www.mylife-diabetescare.com/en/products/therapy-management/mylife-digital/mylife-cloud-phase-out)).
For Sukrara: history at most, behind a partnership; impersonating the app is out.

### 3.9 Medtrum EasyView / EasyFollow

A follower account (`easyview.medtrum.eu` and regional hosts; login, then `monitor/{uid}/status`). Its `pump_status`
is the most complete live follower payload found: `status` (codes below), `remainingDose`, `remainingTime` (patch
life), `basalRate`, `bolusDeliveried` with its time, `iob`, `bGTarget`, `autobasalstatus`, `updateTime`
([HA integration][mt-ha]); ~2 min. Status codes ([const.py][mt-const]): 32 delivering basal · 64 / 65 low /
predictive low suspend · 66 auto off · 67 / 68 max per hour / max daily exceeded · 69 suspend · 96 occlusion · 97 patch
expired · 98 empty reservoir · 102 battery depleted · 1–6 fill, prime, insert, activated · 128 delivery stopped. GDH
already reads its `iob` ([44](44-external-sources.md)).

### 3.10 What each source can't say

✓ yes · ~ partly · ✗ no · ? unverified.

| Source | Auto / limited / manual | Temp mode | Suspended (who) | Bolus live | Extended | Insulin left | Battery | Site age | Active insulin | Controller |
|---|---|---|---|---|---|---|---|---|---|---|
| NS · AAPS | ✓ (treatment) | ✓ | ✓ | ✗ | ✓ | ✓ | ✓ | ✓ | ✓ net | ✓ |
| NS · Trio | ✓ `dosingMode` | ~ name only | ~ no who | ~ flag | — | ✓ | ~ | ✓ | ✓ net | ✓ |
| NS · Loop | ✗ | ✓ | ~ no who, no resume | ~ flag | ~ Square | ✓ ≤ 15 min | ✓ | ✓ | ✓ net | ✓ |
| NS · tconnectsync | ? | ~ unreliable | ✓ | ✗ | ✓ | ✗ | ~ daily | ✓ | ✗ | ✗ |
| NS · Glooko | ~ history | ~ history | ~ | ✗ | ✓ | ✗ | ✗ | ✓ | ~ at boluses | ✗ |
| AAPS broadcast | ~ text | ~ temp basal | ~ text | ✓ % | ✗ | ✓ | ✓ | ✗ | ✓ split | ✓ |
| xDrip+ `pumpJSON` | ✗ | ✗ | ✗ | ✗ | ✗ | ✓ | ✓ | ✗ | ~ bolus only | ✗ |
| Omnipod 5 notification | ✓ | ? | ? | ? | ✗ | ✗ | — | ✗ | ✓ | the phone itself |
| CamAPS notification | ✓ | ? | ~ (Attempting) | ✗ | ✗ | ✗ | ✗ | ✗ | ✗ not read | the phone itself |
| MiniMed notification + CareLink | ✓ | ✓ + time left | ✓ | ~ started, then delivered | ✓ | ✓ | ✓ | ✗ live (CSV ✓) | ✓ bolus only | ✓ |
| Tandem Source | ✓ | ✓ | ✓ reason | ✗ | ✓ | ? | ~ daily | ✓ | ~ at boluses | ✗ |
| Tandem local (pumpX2) | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ fills | ✓ | — |
| Tidepool | ✓ | ✓ | ✓ reason | ✗ | ✓ | ✓ (Loop) | ✓ | ✓ prime | ✓ (Loop) | ✓ |
| Medtrum EasyView | ✓ | ~ target | ✓ codes | ~ last | ~ | ✓ | ~ depleted only | ✓ | ✓ | ✗ |

**What no source says:** which set type went in (log it: [50](50-pump-users.md)); a live bolus through any cloud; the
pump's own active insulin for Control-IQ outside the pump; an Omnipod reservoir above 50 U.

## 4. Storing it

### 4.1 What others do

| System | Shape | Identity, edits, deletes | Time |
|---|---|---|---|
| **Nightscout** | `treatments`: one document per event, an `eventType` and a `duration`, turned into intervals when read ([ddata.js][ns-ddata]); `devicestatus`: one snapshot per upload, append-only; plugins pick the newest in a window ([pump.js][ns-pump-status]) | v3: a client-made `identifier`, `srvModified`, deletion as `isValid: false` in `/history` | `created_at` / `date` + `utcOffset` |
| **Tidepool** | one typed datum per fact. **Basal = an interval**: `deliveryType` scheduled / temp / automated / suspend, `rate`, `duration` + `expectedDuration`, and `suppressed` (the basal it replaced) ([temporary.go][tp-temp], [automated.go][tp-auto]). **Bolus**: `normal` / `extended` / `combination` / `automated` with `expectedNormal` / `expectedExtended` (programmed vs delivered) and `deliveryContext` device / algorithm / remote / watch / oneButton ([bolus.go][tp-bolus], [normal.go][tp-normal], [extended.go][tp-ext]). `deviceEvent`: `status` suspended / resumed with `reason` and `duration` ([status.go][tp-status]), `alarm` ([alarm.go][tp-alarm]), `prime` cannula / tubing, `reservoirChange`, `timeChange`, `pumpSettingsOverride` physicalActivity / preprandial / sleep / preset / custom, automatic or manual ([pump.go][tp-override]). `pumpStatus`: a snapshot with a `time` per part ([pump.go][tp-pumpstatus]). `dosingDecision` with `insulinOnBoard` ([dosing_decision.go][tp-dd]). `alert` with issued / acknowledged / retracted times ([alert.go][tp-alert]) | `origin`, `deduplicator`, `deletedTime`, `annotations` ([base.go][tp-base]) | `time` (UTC), **`deviceTime` (the pump's own wall clock)**, `timezoneOffset`, `clockDriftOffset`, `conversionOffset` ([base.go][tp-base]); the uploader rebuilds offsets from the pump's time-change events ([TimezoneOffsetUtil.js][tp-tz]) |
| **AAPS** (Room) | a table per kind: boluses (`NORMAL` / `SMB` / `PRIMING`), temp basals (`NORMAL` / `PUMP_SUSPEND` / `EMULATED_PUMP_SUSPEND` / `SUPERBOLUS`), extended boluses, **running modes** (mode, duration, `autoForced`, `reasons`), temp targets, profile switches, therapy events (incl. `TUBE_CHANGE`, `OCCLUSION`, `RESERVOIR_EMPTY`, `BATTERY_EMPTY`, `PUMP_STOPPED` / `STARTED` / `PAUSED`, `LEAKING_INFUSION_SET`, [TE.kt][aaps-te]), daily totals, device status | `isValid` (soft delete), `version`, `referenceId` (an edit keeps the old copy pointing at the current), and `IDs`: Nightscout id, **`pumpType` + `pumpSerial` + `pumpId`**, a **`temporaryId` for a bolus before the pump's history id is known**, start / end ids ([IDs.kt][aaps-ids], [PumpSync.kt][aaps-sync]) | `timestamp` + `utcOffset` per row |
| **Trio** (Core Data) | pump events, boluses (`amount`, `programmedAmount`, `isSMB`, `isExternal`), temp basals; overrides and temp targets split into the **preset** and **what actually ran** (`OverrideRunStored`, `TempTargetRunStored`) ([data model][trio-cd]) | `syncIdentifier`; **one upload flag per destination** (`isUploadedToNS`, `…ToHealth`, `…ToTidepool`) | `timestamp` |

### 4.2 Sukrara today

Android: Room version 3 with `readings` keyed by (time, source), `treatments`, `outbox` and others, and **destructive
migration: a version change drops every table** ([Entities.kt](../apps/android/core/data/src/main/kotlin/app/mauri/sukrara/core/data/db/Entities.kt),
[DataModule.kt](../apps/android/core/data/src/main/kotlin/app/mauri/sukrara/core/data/DataModule.kt)). Mac: one JSON file
per store ([Stores](../apps/macos/Sources/SukraraCore/Stores)). No pump data. [51](51-minimed-source.md) D7 held the
schema change back because a bump wipes history and CareLink gives back only 24 h. The rule stays: no migrations,
history returns through *Bring your history back*.

### 4.3 Proposal

Six stores, the same on Android (tables) and the Mac (files), defined once in `contracts/pump/` with fixtures:

| Store | One row | Key | Why this shape |
|---|---|---|---|
| `pump_status` | the latest per source: model family, where the algorithm runs, automation, active insulin {units, what it counts, time}, insulin left {units, time}, battery {%, charging, time}, controller {%, time}, bolus state, uncertain delivery, last contact | source | Tidepool's `pumpStatus`: a time per part, because parts arrive at different moments (Loop drops the reservoir after 15 min; Tandem's battery comes once a day) |
| `iob` | (time, units) at every arrival | (source, time) | the chart's active-insulin area, drawn only from stored numbers (decided) |
| `delivery` | an interval: scheduled / temp / automated / suspended / unknown, rate or %, start, end, expected end, delivered units when known, why (person, low, fault, controller) | source + the pump's record id, else (source, start) | the floor line and bands; Tidepool's `basal`; intervals answer "what was happening at 03:10" without replaying snapshots |
| `auto_dose` | automatic doses per 5-min slot: units, count | (source, slot) | ~150 microdoses + ~26 auto corrections a day on a 780G ([50](50-pump-users.md)): grouped as the chart draws them |
| `mode` | an interval: kind (less / more / sleep / custom / limited / manual / pause), the vendor's name, target, %, start, expected end, actual end, by (person / pump / automation) | source + record id | Trio's lesson: keep **what ran**, not only the preset; AAPS's `autoForced` + `reasons` |
| `pump_alarm` | kind (§5.3 enum), time, cleared time, the pump's own code | (source, code, time) | quiet on the wearer, news for followers ([50](50-pump-users.md)) |

**Boluses stay treatments**, with new fields: `programmed`, `ext` {units, minutes}, `ended` (completed / cancelled /
alarm / uncertain) and a pump record id. Automatic doses never become treatment rows. **Part changes** are the
*Set changed* treatment already designed ([50](50-pump-users.md#the-infusion-set-time-left-late-one-tap)), extended to
insulin and battery, with `by` (pump, person, follower) and the pump's event winning over a tap.

Rules:

- **Time**: UTC + the offset at the time, **plus the pump's own wall clock when the source has one** (CareLink and
  Tandem report pump-local times; the 780G's clock is set by hand and drives its basal). A clock change is a row of
  its own (Tidepool's `timeChange`), so day charts can be redrawn when the zone was wrong.
- **Identity**: the pump's record id, hashed with the source; never a serial in anything that syncs. AAPS keeps the
  serial in each row and sends it to Nightscout ([RunningModeExtension][aaps-rmns]); OGS forbids it (D§1).
- **A bolus in flight** gets a temporary id that the delivered record fills later (AAPS's `temporaryId`), so
  "started 6 u" and "delivered 5.4 u" are one row.
- **Edits and deletes** as treatments do today (`modified_at`, `deleted`); Nightscout v3 deletions honoured.
- **One upload state per destination** where Sukrara forwards (Trio's flags), never re-uploading what came from there
  ([44](44-external-sources.md) "nothing duplicated").
- **Derived numbers** (daily totals, time in automation, auto share) are computed from these rows, never stored as truth.
- **One schema change** for all six, shipped after *Import history* can refill from CareLink's CSV ([52](52-carelink-history.md)),
  Nightscout and Tidepool.

## 5. Sharing it: OGS and Sukrara's sharing format

### 5.1 Where they stand

- **OGS draft 3** ([data model](../poc/spec/draft3/ogs3-data.md), frozen in `poc/`): records `cgm`, `sensor`,
  `device`, `settings`, `alert`, `ack`, `bg`, `insulin`, `carbs`, `exercise`, `note`. `insulin.how` may be `pump`, but
  "pump basal programmes, temporary basals and automated delivery are out of scope" (D§9.3); planned: `basal` and
  `loop` with IOB, COB and predictions (D§12); "pump/AID records" are open ([24b](24b-open-standard-draft3.md#not-done--open)).
  Its rules fit pumps as they are: open enumerations, unknown fields ignored, `x_` for experimental types, no
  identifiers of devices, every time in seconds + `tz`.
- **Sukrara's sharing format** ([PROTOCOL-v2](../contracts/protocol/PROTOCOL-v2.md), draft 1 underneath): `live`,
  hour chunks, `status`, treatments, alerts. [50](50-pump-users.md#followers-and-the-protocol-in-the-first-implementation)
  decided pump status goes into the first implementation: a replaceable pump status event, automatic insulin per
  5 min in the hour chunks, boluses as treatments with the pump as origin, pump alarms through the alert event, one
  format version, the Garmin payload with active insulin.

### 5.2 What to take from the state of the art

| Concept | Nightscout | Tidepool | LoopKit | Bluetooth IDS | Take |
|---|---|---|---|---|---|
| Delivery state | `pump.status` normal / suspended / bolusing | `basalDelivery` scheduled / temporary / suspended (+ transitions) ([basal_delivery.go][tp-basaldel]) | `BasalDeliveryState` ([LoopKit][lk-pms]) | Therapy Control State Run / Pause / Stop, Operational State Off / Standby / Priming / Ready ([IDS 1.0.1][ids]) | Tidepool's names without the transitions (`initiating…` matter only to a controller); IDS's **Pause vs Stop** (Pause delivers the missed insulin after resuming) |
| Automated basal | `automatic` flag (Loop) | `deliveryType: automated` | — | basal context "AP Controller" | an `auto` flag on delivery and doses |
| Bolus | `insulin` + `programmed` (Loop), `Combo Bolus` | `normal` / `expectedNormal`, `extended` / `expectedExtended`, `deliveryContext` | `BolusState`, `deliveryIsUncertain` | Fast / Extended / Multiwave; activation Manual / Recommended / Commanded; delivered **with its end reason** | delivered + programmed + extended part + who started it + how it ended |
| Temporary mode | `Temporary Target`, `Temporary Override`, `Profile Switch` | `pumpSettingsOverride` physicalActivity / preprandial / sleep / preset / custom, automatic / manual ([pump.go][tp-override]) | `TemporaryScheduleOverride` | — | Tidepool's kinds + a direction (less / more) + the vendor's name |
| Alarms | `Note` text | `alarm` auto_off / low_insulin / low_power / no_delivery / no_insulin / no_power / occlusion / over_limit / other ([alarm.go][tp-alarm]); `alert` with issued / acknowledged / retracted ([alert.go][tp-alert]) | — | Annunciations: occlusion, reservoir low / empty / issue, infusion set incomplete / detached, priming issue, battery low / empty, power insufficient, bolus canceled, TBR over / canceled, max delivery, date-time issue, temperature, air pressure, system / mechanical issue | an open enum, the union of IDS and Tidepool, carried by OGS's existing `alert` + `ack` |
| Active insulin | `loop.iob`, `openaps.iob` {iob, basaliob}, `pump.iob` / `bolusiob` | `dosingDecision.insulinOnBoard` | — | Insulin On Board + remaining duration | amount + **what it counts** + its time |
| Parts | `reservoir`, `battery`, ages from treatments | reservoir, battery state, `prime`, `reservoirChange` | — | reservoir remaining + attached flag, counters, priming events | per part {value, unit, time}; changes as sessions (below) |
| Uncertain | — | `deliveryIndeterminant` | `deliveryIsUncertain` | — | a flag; never shown as delivered |
| Time | `created_at` + `utcOffset` | `time`, `deviceTime`, offsets | — | Reference Time history event | OGS `t` + `tz`, plus an optional device wall clock |
| Privacy | AAPS sends `pumpSerial`; Loop `pumpID` | `deviceId` | `HKDevice` | serials in the device information service | none: a coarse `model` family only |

Not usable as a base: HL7 FHIR has no pump or AID guide (the CGM IG is glucose only; generic
`MedicationAdministration` / `Device` / `DeviceMetric` remain, [CGM IG](https://hl7.org/fhir/uv/cgm/)); Open mHealth has
no insulin-delivery schema ([schemas](https://github.com/openmhealth/schemas/tree/df386000a93a35c1d7f33a023f759e41202a7d3d/schema/omh));
HealthKit has `insulinDelivery` with only `basal` / `bolus` ([Apple](https://developer.apple.com/documentation/healthkit/hkinsulindeliveryreason));
Health Connect has no insulin record. Which pumps speak IDS is unverified (no public source names one); IEEE
11073-10419 is its paywalled twin ([ISO](https://www.iso.org/standard/69528.html)).

### 5.3 Proposal for the next OGS draft

Experimental names first (`x_pump`…), registered once two apps speak them. All in lane `r`; `delivery` may go in
lane `g` instead, so its rhythm hides among the glucose series' (S§3).

**`pump`** — publisher status for the pump, replaceable like `device` (D§6); sent on change and with `device`'s
15-minute refresh:

```json
{"type":"pump","model":"minimed_780g","algo":"pump","auto":"limited","auto_name":"Safe Basal",
 "dlv":"automated","unc":false,"last":1792086400,
 "iob":{"u":1.35,"counts":"bolus","t":1792086400},
 "ins":{"u":112,"t":1792086100},"bat":{"pct":80,"chg":false,"t":1792086100},"ctl":{"pct":46,"t":1792086400},
 "bolus":{"state":"delivering","u":2.1,"of":6.0,"est":true,"t":1792086380},"rev":1792086410000}
```

`algo` (open: `pump`, `phone`, `none`) decides what a stale `last` means. `auto` (open: `auto`, `limited`, `manual`,
`off`). `dlv` (open: `scheduled`, `temp`, `automated`, `suspended`, `unknown`). `counts` (open: `bolus`, `net`,
`delivered`). Every part optional, each with its own `t`.

**`delivery`** — a series, like `cgm` (D§4): 15-minute blocks, one row per 5-minute slot, republished as it fills:

```json
{"type":"delivery","start":1792085400,"len":900,"tz":60,
 "rows":[[0,"automated",null,0.075],[300,"automated",null,0.65],[600,"suspended","low",0]]}
```

Row = `[dt, state, why|null, units delivered automatically in the slot]` (`why` open: `person`, `low`, `fault`,
`controller`). A 780G day is 288 rows; the person's boluses stay `insulin` entries.

**`mode`** — an interval with an identity, edited as it runs:

```json
{"type":"mode","id":"6f1c…","kind":"less","name":"Temp Target","target":[150,150],"pct":null,
 "start":1792080000,"end_exp":1792087200,"end":null,"by":"person","rev":1792080001000}
```

`kind` (open: `less`, `more`, `sleep`, `custom`, `pause`). The pump's automation level lives in `pump.auto` and its
history in `delivery`, so `mode` holds only what the person (or a schedule) turned on.

**`part`** — a session, shaped like `sensor` (D§5), so members count days the same way:

```json
{"type":"part","sess":"a81f…","part":"site","model":"set_extended_7d","state":"active",
 "start":1791900000,"end":1792504800,"by":"pump","rev":1791900100000}
```

`part` (open: `site`, `insulin`, `battery`); `ended` and `reason` (open: `replaced`, `occlusion`, `detached`,
`expired`, `empty`) when it ends. The set type comes from the wearer's *Sets I use* ([50](50-pump-users.md)): no pump reports it.

**`insulin`** (D§9.3) gains `auto` (boolean; a receiver MUST NOT mute alerts for it), `prog` (programmed units),
`ext` ({`u`, `dur`}), `end` (open: `done`, `cancelled`, `alarm`, `uncertain`) and `ctx` (open: `person`, `algorithm`,
`remote`). **`alert`** (D§8) gains pump kinds from §5.2: `delivery_stopped`, `occlusion`, `insulin_low`,
`insulin_empty`, `battery_low`, `battery_empty`, `site_detached`, `automation_exit`, `pod_expired`, `pump_link_lost`.

**Sizes**: `pump` ≈ 450 B of JSON, two 256-byte pads; at iOS's 185-byte ATT MTU the JSON alone fills 3 Bluetooth
frames, before the envelope's overhead (B§4). `delivery` blocks are smaller than `cgm` blocks. **Bridges** (D§11): `pump` ↔ Nightscout `devicestatus.pump`
+ `loop.iob`; `delivery` ↔ Nightscout `Temp Basal` / Tidepool `basal` (`automated`, `suspend`) / HealthKit
`insulinDelivery` `basal`; `mode` ↔ `Temporary Target` / `Temporary Override` / Tidepool `pumpSettingsOverride`;
`part` ↔ `Site Change` / `Insulin Change` / `Pump Battery Change` / Tidepool `prime` and `reservoirChange`.

**Sukrara's format** takes the same shapes in its next version ([formats.json](../contracts/apps/formats.json), both
apps in one release): a replaceable `pump` event beside `status` (kind 30078, `d = H("cgm2:pump:"+sid)`), `delivery`
rows inside the hour chunk (`"p":[[dt,state,why,units]…]`, so history requests, backfill and the Bluetooth backlog
carry them with no new mechanism), `mode` and `part` as treatment-like entries, the treatment fields above, and alert
kinds added to the alerts spec with scenarios first. The Garmin payload gains active insulin (with its age) and the mode.

## 6. Paths nobody asked about

1. **Where the algorithm runs decides what "old" means.** On the pump (780G, Omnipod 5, Control-IQ, iLet) a lost
   phone link only ages the data: dosing goes on. On a phone (AAPS, Loop, Trio, CamAPS, twiist, DBLG2) it means
   *automation stopped*. `algo` in the model (§5.3) carries it, and the copy differs: "Pump data 22 min old" vs
   "Your phone hasn't reached the pump for 22 min: automation is off".
2. **Clocks.** The 780G's clock is set by hand and drives its basal; Tandem logs pump-local times that tconnectsync
   converts ([tandemsource.py][tc-auth]); AAPS has a mode just for daylight-saving changes (`SUSPENDED_BY_DST`,
   [RM.kt][aaps-rm]). Keep the pump's wall clock beside UTC (§4.3) and the time-zone prompt decided in [50](50-pump-users.md).
3. **Precision.** Doses come in 0.025 u steps on the 780G; Trio uploads the pump's `bolusIncrement` and LoopFollow
   formats with it, falling back to the model ([DeviceStatus.swift][lf-ds]). Format by the source's step (two decimals
   under 1 u, decided), never round a 0.025 to "0.0".
4. **Uncertain delivery.** Loop and Tidepool have a flag for "the pump may or may not have delivered"
   ([pump.go][tp-pumpstatus]); Loop's remote-bolus advice is to assume it was delivered ([LoopDocs](https://loopkit.github.io/loopdocs/nightscout/remote-commands/)).
   Sukrara shows *uncertain* as its own state (dashed marker, decided for unconfirmed boluses), never as delivered or
   as nothing.
5. **Alerts.** On the wearer, pump alarms never ring again (decided). For followers, pump news by category
   (CareLink Connect's categories: automation, insulin delivery stopped, device status, reminders; [50](50-pump-users.md)).
   Sukrara-made pump alerts worth considering, follower-side and only with alert scenarios first
   (`contracts/alerts/scenarios`): *automation stopped* for a phone-run loop (Nightscout warns at 30 / 60 min; Loop
   schedules its own at 20 / 40 / 60 / 120 min ahead of time, [50](50-pump-users.md#loop-for-ios)), and *insulin
   stopped* past its pause. Automatic doses never mute alerts (decided). A follower alarm about pump states is close
   to what the FDA regulates for CGM secondary alarms ([Federal Register](https://public-inspection.federalregister.gov/2021-07860.pdf)):
   a question for the owner before any sound.
6. **Statistics.** Time in automation (Medtronic's goal ≥ 85 %), the automatic share of insulin (> 30 % hints at
   missed meal boluses) and daily totals split by kind come from `delivery` + `mode` rows ([50](50-pump-users.md)
   "Metrics"); AAPS keeps daily totals per day ([TDD.kt][aaps-tdd]); Tidepool shows Time in Automation and
   "Automation Exited". Weekly, not as a ring.
7. **Tests without a pump.** Fixtures from the uploaders' own models: AAPS documents a full `devicestatus` in its
   handler ([NSDeviceStatusHandler][aaps-dssample]), Loop's shape is in NightscoutKit ([models][nk-ds]), Trio's in
   its models ([NightscoutStatus.swift][trio-ns]), Medtrum's codes in the HA integration. Simulators exist: AAPS's
   virtual pump (`pump/virtual`), LoopKit's `MockPumpManager` ([MockKit](https://github.com/loopandlearn/LoopKit/tree/f974241f5f25053d51da3e80833c85b13c387e6f/MockKit)).
   Sukrara's synthetic pump goes in `src/debug/` / `#if DEBUG` only (CLAUDE.md), driving every state in §1.4 on the
   emulator.
8. **Licences.** AAPS, Nightscout, LoopFollow, nightguard and nightscout-connect are **AGPL-3.0**: GPL-3.0 code may be
   combined with them (GPLv3 §13), but copied code keeps AGPL's network clause, so Sukrara implements the formats
   from these notes rather than copying. MIT / BSD (Trio, NightscoutKit, NightscoutService, Tidepool, tconnectsync,
   pumpX2, GlucoDataHandler) can be reused with their notice; xDrip+ and Juggluco are GPL-3.0. controlX2 has no
   licence file at the pinned commit: read only.
9. **Security lessons**, stated as lessons:
   - AAPS's broadcast has no permission, so every app on the phone can read glucose, IOB and the pump (§3.2). Sukrara's
     own outputs stay behind a signature permission or an explicit target ([22](22-ecosystem-outputs.md)).
   - A Nightscout API secret gives full write access. Sukrara asks for a read token where it only reads.
   - nightscout-connect's Glooko login presents itself as Glooko's Android app: fragile, and not a path Sukrara takes.
   - AAPS sends pump serials to Nightscout; Sukrara never forwards them to followers.
   - Tandem's terms forbid automated clients; say so before the person links Tandem Source.
10. **Demand.** Every gap a vendor leaves already has a third party in it: Omnipod 5 followers (Gluroo), Tandem on
    the watch and lock screen (Sweet Dreams, PumpDash), the 780G on a Live Activity (Guardian Monitor), IOB in the Mac
    menu bar (GlucoseBar, Nightscout Menu Bar; [50](50-pump-users.md)). Sukrara's edge is doing it for every pump with
    one card, on Android, the Mac and Garmin.

## 7. For implementation

Each step a future agent can take alone, in order. Display work follows [50](50-pump-users.md)'s decisions; MiniMed
follows [51](51-minimed-source.md) and [52](52-carelink-history.md).

**0. Contracts (both apps).**
1. `contracts/pump/`: `states.json` (the axes of §1.4 with each source's mapping from §3), `parts.json` (§1.1 per
   pump family), `alarms.json` (§5.3 kinds), fixtures per source; a parity group `pump`.
2. Settings rows in `contracts/settings/settings.json` (band switches per mode, badge format), then `gen.py`.
3. FEATURES.md *States and exits* for each pump state before any UI.

**1. Storage (§4.3), both apps.**
1. Confirm *Import history* can refill from Nightscout, Tidepool and CareLink's CSV.
2. One schema change: the six stores + treatment fields; Room version bump (destructive), Mac files.
3. Contract tests for keys, merges and deletes, as `contracts/sources/dedup.json` does for readings.

**2. Nightscout pump reader (both apps)**: the widest reach.
1. Read `devicestatus` (v1 `count`, or v3 `history` where the site has it), newest per `device`.
2. Tell the uploader apart: `openaps://` + `configuration` → AAPS; `openaps.dosingMode` → Trio; `loop://` → Loop;
   `openaps://` + `mmtune` → OpenAPS rig; `ControlX2`; `enteredBy` `Pump (tconnectsync)`; else generic.
3. Map per §3.1's table into `pump_status`, each part with its own time; never parse AAPS's translated status.
4. Extend [the treatments contract](../contracts/sources/nightscout/treatments.json): automatic doses → `auto_dose`;
   `Temp Basal` and suspends → `delivery`; `OpenAPS Offline`, `Temporary Target`, `Temporary Override`, `Profile
   Switch`, uploader `Exercise` / `Sleep` → `mode`; `Site Change`, `Insulin Change`, `Pump Battery Change` → parts.
5. Omnipod's reservoir: carry a reading 30 min across gaps, drop it within 15 min of a new pod (LoopFollow's rule,
   [PumpReservoir.swift][lf-res]); ">50u" when none.
6. Fixtures: AAPS's documented sample, Loop's and Trio's models, a tconnectsync and a Glooko upload; QA against a
   throwaway test site, never a real one.

**3. AAPS broadcast (Android).**
1. A manifest receiver for `info.nightscout.androidaps.status` (AAPS sends to each package that declares one, as GDH
   does: [manifest](https://github.com/pachi81/GlucoDataHandler/blob/215b2f071f86942a5b9714cbf88808a71708a33f/mobile/src/main/AndroidManifest.xml#L333)).
2. Parse the extras of §3.2; `progressPercent` drives the disc's bolus ring ("estimated" off, it's AAPS's own).
3. Rank it above Nightscout for the same AAPS (local first, as [51](51-minimed-source.md) D2), merge by time.
4. The mode still comes from Nightscout's `OpenAPS Offline` (or shows *unknown*).

**4. Official apps' notifications (Android).**
1. Omnipod 5: capture the notification's layout on a real phone (a tester), then read mode and IOB **by view id** in
   every language, as [49](49-minimed.md) did; never an English-only pattern.
2. CamAPS FX / mylife Loop: the mode (On / Attempting / Off) for the floor segment.
3. Each reader records the app version and reports *the app changed* when the layout stops matching.

**5. Medtrum EasyView (both).** Follower login, `monitor/{uid}/status` every 60–120 s with backoff, the status codes
of §3.9 mapped into §1.4, `remainingTime` as the patch badge.

**6. Tandem Source (both): history only, opt-in.**
1. Say Tandem's terms and the delay before linking; sign in in the browser (as [51](51-minimed-source.md) D5).
2. Read pump-logs; map user mode, Control-IQ state, suspends with reasons, boluses with end reasons, fills, alarms.
3. Feed *Bring your history back* first; never present it as live.

**7. Tidepool (both).** Add `basal`, `bolus` subtypes, `deviceEvent` (status, alarm, prime, reservoirChange,
timeChange, pumpSettingsOverride) and `pumpStatus` to the existing import ([27](27-tidepool.md)).

**8. Glooko.** Only through a partnership; no login that impersonates its app.

**9. Protocol (§5).** OGS: write the `x_` records into the next draft's data model with vectors; Sukrara's format:
one version, Android and Mac together, the Garmin payload; alert kinds with scenarios first; follower parity tests.

**10. The Pump page.** Per source, what it counts and what it can't say (§1.3, §3.10), so a missing value always has
its reason.

## Gaps and unverified

- Which pumps implement Bluetooth IDS; HealthKit / Health Connect writes by Omnipod 5, Tandem, MiniMed, mylife,
  Medtrum, Diabeloop (none found).
- How Loop shows open loop in Nightscout; whether Nightscout's pill misses Loop's `suspended` on a live site.
- Omnipod 5's notification in other languages, and whether it shows Activity, a pause or a bolus.
- Tandem: whether Control-IQ state reaches Nightscout through tconnectsync; which pumps offer *Eating soon*.
- Diabeloop's and the mylife app's widgets, watch and followers; Tidepool's rate limits and per-path delays.
- Reddit's voice (unreachable).

## In Sukrara

This report fed the pump round ([54](54-pump-implementation-plan.md); what landed is in [50](50-pump-users.md) "In
Sukrara"). For #292 (2026-12-14) §3.4.1 adds what each official app's resources and guides say. The owner then chose
to build the Omnipod 5 reader from its strings without waiting for a capture (I4, landed on Android, unverified: docs/50
"In Sukrara" I4); CamAPS FX and Guardian Connect stay out, for the reasons there.

[aaps-bc]: https://github.com/nightscout/AndroidAPS/blob/aa16db64196e570b15bf41e85422fc159c058308/plugins/sync/src/main/kotlin/app/aaps/plugins/sync/tizen/TizenPlugin.kt#L76-L205
[aaps-bs]: https://github.com/nightscout/AndroidAPS/blob/aa16db64196e570b15bf41e85422fc159c058308/core/data/src/main/kotlin/app/aaps/core/data/model/BS.kt#L36-L39
[aaps-ds]: https://github.com/nightscout/AndroidAPS/blob/aa16db64196e570b15bf41e85422fc159c058308/core/nssdk/src/main/kotlin/app/aaps/core/nssdk/localmodel/devicestatus/NSDeviceStatus.kt#L13-L77
[aaps-dssample]: https://github.com/nightscout/AndroidAPS/blob/aa16db64196e570b15bf41e85422fc159c058308/plugins/sync/src/main/kotlin/app/aaps/plugins/sync/nsclient/data/NSDeviceStatusHandler.kt#L23-L72
[aaps-ids]: https://github.com/nightscout/AndroidAPS/blob/aa16db64196e570b15bf41e85422fc159c058308/core/data/src/main/kotlin/app/aaps/core/data/model/IDs.kt#L6-L13
[aaps-lights]: https://github.com/nightscout/AndroidAPS/blob/aa16db64196e570b15bf41e85422fc159c058308/core/keys/src/main/kotlin/app/aaps/core/keys/IntKey.kt#L29-L42
[aaps-pumpjson]: https://github.com/nightscout/AndroidAPS/blob/aa16db64196e570b15bf41e85422fc159c058308/implementation/src/main/kotlin/app/aaps/implementation/pump/PumpStatusProviderImpl.kt#L76-L111
[aaps-rm]: https://github.com/nightscout/AndroidAPS/blob/aa16db64196e570b15bf41e85422fc159c058308/core/data/src/main/kotlin/app/aaps/core/data/model/RM.kt#L43-L61
[aaps-rmns]: https://github.com/nightscout/AndroidAPS/blob/aa16db64196e570b15bf41e85422fc159c058308/plugins/sync/src/main/kotlin/app/aaps/plugins/sync/nsclientV3/extensions/RunningModeExtension.kt#L23-L71
[aaps-sync]: https://github.com/nightscout/AndroidAPS/blob/aa16db64196e570b15bf41e85422fc159c058308/core/interfaces/src/main/kotlin/app/aaps/core/interfaces/pump/PumpSync.kt#L154-L216
[aaps-tb]: https://github.com/nightscout/AndroidAPS/blob/aa16db64196e570b15bf41e85422fc159c058308/core/data/src/main/kotlin/app/aaps/core/data/model/TB.kt#L40-L46
[aaps-tdd]: https://github.com/nightscout/AndroidAPS/blob/aa16db64196e570b15bf41e85422fc159c058308/core/data/src/main/kotlin/app/aaps/core/data/model/TDD.kt#L12-L17
[aaps-te]: https://github.com/nightscout/AndroidAPS/blob/aa16db64196e570b15bf41e85422fc159c058308/core/data/src/main/kotlin/app/aaps/core/data/model/TE.kt#L57-L106
[aaps-tr]: https://github.com/nightscout/AndroidAPS/blob/aa16db64196e570b15bf41e85422fc159c058308/implementation/src/main/kotlin/app/aaps/implementation/utils/TranslatorImpl.kt#L243-L255
[cx2-ds]: https://github.com/jwoglom/controlX2/blob/45e3795bad357472c1ff736dbfd7013e574dd28c/db/src/main/java/com/jwoglom/controlx2/sync/nightscout/models/NightscoutDeviceStatus.kt
[cx2-readme]: https://github.com/jwoglom/controlX2/blob/45e3795bad357472c1ff736dbfd7013e574dd28c/README.md
[gdh-notif]: https://github.com/pachi81/GlucoDataHandler/blob/215b2f071f86942a5b9714cbf88808a71708a33f/common/src/main/java/de/michelinside/glucodatahandler/common/receiver/NotificationReceiver.kt#L60-L74
[gdh-pkgs]: https://github.com/pachi81/GlucoDataHandler/blob/215b2f071f86942a5b9714cbf88808a71708a33f/common/src/main/java/de/michelinside/glucodatahandler/common/utils/PackageUtils.kt#L204-L226
[ids]: https://www.bluetooth.com/wp-content/uploads/Files/Specification/HTML/IDS_v1.0.1/out/en/index-en.html
[lf-ds]: https://github.com/loopandlearn/LoopFollow/blob/4a74b781ad6836dd77eccc03bb08a42749dd59a6/LoopFollow/Controllers/Nightscout/DeviceStatus.swift#L95-L213
[lf-oaps]: https://github.com/loopandlearn/LoopFollow/blob/4a74b781ad6836dd77eccc03bb08a42749dd59a6/LoopFollow/Controllers/Nightscout/DeviceStatusOpenAPS.swift#L52-L93
[lf-res]: https://github.com/loopandlearn/LoopFollow/blob/4a74b781ad6836dd77eccc03bb08a42749dd59a6/LoopFollow/Controllers/Nightscout/PumpReservoir.swift#L20-L37
[lf-tr]: https://github.com/loopandlearn/LoopFollow/blob/4a74b781ad6836dd77eccc03bb08a42749dd59a6/LoopFollow/Controllers/Nightscout/Treatments.swift#L92-L136
[lk-pms]: https://github.com/loopandlearn/LoopKit/blob/f974241f5f25053d51da3e80833c85b13c387e6f/LoopKit/DeviceManager/PumpManagerStatus.swift
[mt-const]: https://github.com/sapk/medtrum-easyview/blob/f1a118507647e7dc02f4cab3d9c0307879c0671c/custom_components/medtrum_easyview/const.py#L53-L87
[mt-ha]: https://github.com/sapk/medtrum-easyview/blob/f1a118507647e7dc02f4cab3d9c0307879c0671c/custom_components/medtrum_easyview/sensor.py#L66-L185
[nc-cl]: https://github.com/nightscout/nightscout-connect/blob/4dde1ecdcad1fd923e69d458e5e2faa7bc78e4f1/lib/sources/minimedcarelink/index.js#L175-L215
[nc-glooko]: https://github.com/nightscout/nightscout-connect/blob/4dde1ecdcad1fd923e69d458e5e2faa7bc78e4f1/docs/glooko-sync.md#L72-L74
[nc-iob]: https://github.com/nightscout/nightscout-connect/blob/4dde1ecdcad1fd923e69d458e5e2faa7bc78e4f1/lib/sources/glooko/convert.js#L262-L300
[nc-lag]: https://github.com/nightscout/nightscout-connect/blob/4dde1ecdcad1fd923e69d458e5e2faa7bc78e4f1/docs/glooko-pump-events.md#L49-L52
[nc-login]: https://github.com/nightscout/nightscout-connect/blob/4dde1ecdcad1fd923e69d458e5e2faa7bc78e4f1/lib/sources/glooko/index.js#L124-L147
[nc-map]: https://github.com/nightscout/nightscout-connect/blob/4dde1ecdcad1fd923e69d458e5e2faa7bc78e4f1/lib/sources/glooko/map.js#L289-L321
[ng-ds]: https://github.com/nightscout/nightguard/blob/75b8b03b427691318a054cd4d4aae85daa218838/nightguard/external/NightscoutService.swift#L2082-L2123
[ng-props]: https://github.com/nightscout/nightguard/blob/75b8b03b427691318a054cd4d4aae85daa218838/nightguard/external/NightscoutService.swift#L1708-L1745
[nk-ds]: https://github.com/LoopKit/NightscoutKit/blob/ece8646e2b51594a9ab3a693f06cb75b91386ed9/Sources/NightscoutKit/Models/DeviceStatus.swift#L34-L64
[ns-cage]: https://github.com/nightscout/cgm-remote-monitor/blob/92d0834219aa771b5837dbcbf1baeb839a200cf6/lib/plugins/cannulaage.js#L16-L22
[ns-careportal]: https://github.com/nightscout/cgm-remote-monitor/blob/92d0834219aa771b5837dbcbf1baeb839a200cf6/lib/plugins/careportal.js#L20-L107
[ns-ddata]: https://github.com/nightscout/cgm-remote-monitor/blob/92d0834219aa771b5837dbcbf1baeb839a200cf6/lib/data/ddata.js#L252-L346
[ns-iob]: https://github.com/nightscout/cgm-remote-monitor/blob/92d0834219aa771b5837dbcbf1baeb839a200cf6/lib/plugins/iob.js#L58-L140
[ns-loopsym]: https://github.com/nightscout/cgm-remote-monitor/blob/92d0834219aa771b5837dbcbf1baeb839a200cf6/lib/client-core/devicestatus/loop.js#L33-L51
[ns-oapssym]: https://github.com/nightscout/cgm-remote-monitor/blob/92d0834219aa771b5837dbcbf1baeb839a200cf6/lib/client-core/devicestatus/openaps.js#L94-L121
[ns-offline]: https://github.com/nightscout/cgm-remote-monitor/blob/92d0834219aa771b5837dbcbf1baeb839a200cf6/lib/plugins/openaps.js#L183-L191
[ns-override]: https://github.com/nightscout/cgm-remote-monitor/blob/92d0834219aa771b5837dbcbf1baeb839a200cf6/lib/plugins/override.js#L10-L58
[ns-props]: https://github.com/nightscout/cgm-remote-monitor/blob/92d0834219aa771b5837dbcbf1baeb839a200cf6/lib/api2/properties.js
[ns-pump-prefs]: https://github.com/nightscout/cgm-remote-monitor/blob/92d0834219aa771b5837dbcbf1baeb839a200cf6/lib/plugins/pump.js#L44-L60
[ns-pump-status]: https://github.com/nightscout/cgm-remote-monitor/blob/92d0834219aa771b5837dbcbf1baeb839a200cf6/lib/plugins/pump.js#L285-L299
[ns-v3hist]: https://github.com/nightscout/cgm-remote-monitor/blob/92d0834219aa771b5837dbcbf1baeb839a200cf6/lib/api3/doc/tutorial.md?plain=1#L384-L426
[ns-v3sec]: https://github.com/nightscout/cgm-remote-monitor/blob/92d0834219aa771b5837dbcbf1baeb839a200cf6/lib/api3/doc/security.md
[nss-dose]: https://github.com/LoopKit/NightscoutService/blob/00276930cecd849bc0683e8719804cc61d06f94d/NightscoutServiceKit/Extensions/DoseEntry.swift#L14-L68
[nss-enacted]: https://github.com/LoopKit/NightscoutService/blob/00276930cecd849bc0683e8719804cc61d06f94d/NightscoutServiceKit/Extensions/StoredDosingDecision.swift#L75-L87
[nss-pump]: https://github.com/LoopKit/NightscoutService/blob/00276930cecd849bc0683e8719804cc61d06f94d/NightscoutServiceKit/Extensions/StoredDosingDecision.swift#L93-L133
[oref-ns]: https://github.com/openaps/oref0/blob/88cf032aa74ff25f69464a7d9cd601ee3940c0b3/bin/ns-status.js#L154-L169
[tc-auth]: https://github.com/jwoglom/tconnectsync/blob/4de47729c091f11e3265a4b21d0766bb201dfbc5/tconnectsync/api/tandemsource.py#L35-L216
[tc-batt]: https://github.com/jwoglom/tconnectsync/blob/4de47729c091f11e3265a4b21d0766bb201dfbc5/tconnectsync/sync/tandemsource/process_device_status.py#L65-L82
[tc-bolus]: https://github.com/jwoglom/tconnectsync/blob/4de47729c091f11e3265a4b21d0766bb201dfbc5/tconnectsync/eventparser/events.py#L1081-L1110
[tc-cart]: https://github.com/jwoglom/tconnectsync/blob/4de47729c091f11e3265a4b21d0766bb201dfbc5/tconnectsync/sync/tandemsource/process_cartridge.py#L50-L56
[tc-mode]: https://github.com/jwoglom/tconnectsync/blob/4de47729c091f11e3265a4b21d0766bb201dfbc5/tconnectsync/eventparser/events.py#L4034-L4083
[tc-ns]: https://github.com/jwoglom/tconnectsync/blob/4de47729c091f11e3265a4b21d0766bb201dfbc5/tconnectsync/parser/nightscout.py#L6-L22
[tc-pcm]: https://github.com/jwoglom/tconnectsync/blob/4de47729c091f11e3265a4b21d0766bb201dfbc5/tconnectsync/eventparser/events.py#L4236-L4290
[tc-susp]: https://github.com/jwoglom/tconnectsync/blob/4de47729c091f11e3265a4b21d0766bb201dfbc5/tconnectsync/eventparser/events.py#L669-L698
[tp-alarm]: https://github.com/tidepool-org/platform/blob/cb7e01e4f58b662e024c375404ca3965d313224f/data/types/device/alarm/alarm.go#L14-L22
[tp-alert]: https://github.com/tidepool-org/platform/blob/cb7e01e4f58b662e024c375404ca3965d313224f/data/types/alert/alert.go#L15-L64
[tp-auto]: https://github.com/tidepool-org/platform/blob/cb7e01e4f58b662e024c375404ca3965d313224f/data/types/basal/automated/automated.go#L15-L36
[tp-base]: https://github.com/tidepool-org/platform/blob/cb7e01e4f58b662e024c375404ca3965d313224f/data/types/base.go#L32-L63
[tp-basaldel]: https://github.com/tidepool-org/platform/blob/cb7e01e4f58b662e024c375404ca3965d313224f/data/types/status/pump/basal_delivery.go#L11-L17
[tp-batt]: https://github.com/tidepool-org/platform/blob/cb7e01e4f58b662e024c375404ca3965d313224f/data/types/status/pump/battery.go#L13-L16
[tp-bolus]: https://github.com/tidepool-org/platform/blob/cb7e01e4f58b662e024c375404ca3965d313224f/data/types/bolus/bolus.go#L14-L19
[tp-bolusdel]: https://github.com/tidepool-org/platform/blob/cb7e01e4f58b662e024c375404ca3965d313224f/data/types/status/pump/bolus_delivery.go#L11-L14
[tp-dd]: https://github.com/tidepool-org/platform/blob/cb7e01e4f58b662e024c375404ca3965d313224f/data/types/dosingdecision/dosing_decision.go#L22-L37
[tp-ext]: https://github.com/tidepool-org/platform/blob/cb7e01e4f58b662e024c375404ca3965d313224f/data/types/bolus/extended/extended.go#L19-L22
[tp-normal]: https://github.com/tidepool-org/platform/blob/cb7e01e4f58b662e024c375404ca3965d313224f/data/types/bolus/normal/normal.go#L17-L18
[tp-override]: https://github.com/tidepool-org/platform/blob/cb7e01e4f58b662e024c375404ca3965d313224f/data/types/device/override/settings/pump/pump.go#L22-L29
[tp-prime]: https://github.com/tidepool-org/platform/blob/cb7e01e4f58b662e024c375404ca3965d313224f/data/types/device/prime/prime.go#L12-L13
[tp-pumpstatus]: https://github.com/tidepool-org/platform/blob/cb7e01e4f58b662e024c375404ca3965d313224f/data/types/status/pump/pump.go#L17-L21
[tp-resv]: https://github.com/tidepool-org/platform/blob/cb7e01e4f58b662e024c375404ca3965d313224f/data/types/device/reservoirchange/reservoirchange.go#L12
[tp-status]: https://github.com/tidepool-org/platform/blob/cb7e01e4f58b662e024c375404ca3965d313224f/data/types/device/status/status.go#L12-L32
[tp-temp]: https://github.com/tidepool-org/platform/blob/cb7e01e4f58b662e024c375404ca3965d313224f/data/types/basal/temporary/temporary.go#L35-L40
[tp-tz]: https://github.com/tidepool-org/uploader/blob/ff6d32a2cebf7d9742e4ce3777a1252f6b5c72ec/lib/TimezoneOffsetUtil.js
[tps-dd]: https://github.com/LoopKit/TidepoolService/blob/99ac3544f8462973f6ea886d1a46c2954ad0cc0f/TidepoolServiceKit/Extensions/StoredDosingDecision.swift#L15-L35
[tps-map]: https://github.com/LoopKit/TidepoolService/blob/99ac3544f8462973f6ea886d1a46c2954ad0cc0f/TidepoolServiceKit/Extensions/StoredDosingDecision.swift#L300-L330
[trio-cd]: https://github.com/nightscout/Trio/blob/0b29cd53415e7f0e668677749cad8daf81c68c2f/Model/TrioCoreDataPersistentContainer.xcdatamodeld/TrioCoreDataPersistentContainer.xcdatamodel/contents
[trio-dm]: https://github.com/nightscout/Trio/blob/0b29cd53415e7f0e668677749cad8daf81c68c2f/Trio/Sources/Models/DosingMode.swift
[trio-ex]: https://github.com/nightscout/Trio/blob/0b29cd53415e7f0e668677749cad8daf81c68c2f/Trio/Sources/APS/Storage/OverrideStorage.swift#L270-L281
[trio-ns]: https://github.com/nightscout/Trio/blob/0b29cd53415e7f0e668677749cad8daf81c68c2f/Trio/Sources/Models/NightscoutStatus.swift#L3-L32
[trio-ps]: https://github.com/nightscout/Trio/blob/0b29cd53415e7f0e668677749cad8daf81c68c2f/Trio/Sources/Models/PumpStatus.swift#L3-L13
[xd-bc]: https://github.com/NightscoutFoundation/xDrip/blob/8532095b9333ae9939a95e0d116a198f20392617/app/src/main/java/com/eveningoutpost/dexdrip/services/broadcastservice/BroadcastService.java#L499
[xd-cl]: https://github.com/NightscoutFoundation/xDrip/blob/8532095b9333ae9939a95e0d116a198f20392617/app/src/main/java/com/eveningoutpost/dexdrip/cgm/carelinkfollow/CareLinkDataProcessor.java#L227-L231
[xd-nsf]: https://github.com/NightscoutFoundation/xDrip/blob/8532095b9333ae9939a95e0d116a198f20392617/app/src/main/java/com/eveningoutpost/dexdrip/cgm/nsfollow/NightscoutFollow.java#L166-L178
[xd-ps]: https://github.com/NightscoutFoundation/xDrip/blob/8532095b9333ae9939a95e0d116a198f20392617/app/src/main/java/com/eveningoutpost/dexdrip/utilitymodels/PumpStatus.java#L19-L116
[xd-ui]: https://github.com/NightscoutFoundation/xDrip/blob/8532095b9333ae9939a95e0d116a198f20392617/app/src/main/java/com/eveningoutpost/dexdrip/services/UiBasedCollector.java#L147-L158
[xd-ui-pk]: https://github.com/NightscoutFoundation/xDrip/blob/8532095b9333ae9939a95e0d116a198f20392617/app/src/main/java/com/eveningoutpost/dexdrip/services/UiBasedCollector.java#L91-L95
