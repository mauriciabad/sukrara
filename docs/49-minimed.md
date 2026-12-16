# 49 — MiniMed 780G: glucose from the notification, from CareLink, and nothing else

*2026-12-12 · investigation report for [#216](https://github.com/mauriciabad/sukrara/issues/216) (and #213) · live
tests on a friend's phone: MiniMed 780G + MiniMed Mobile 3.4.0 EU + Instinct sensor, Pixel 7a, Android 17, not rooted,
Developer Options on for adb · spikes in [`investigations/216-minimed`](../investigations/216-minimed/README.md) ·
desk research with cited sources · her readings, names and serials are not recorded here*

## Goal

The owner's friend wears a MiniMed 780G with the Instinct sensor (Abbott's Libre 3 Plus sold for MiniMed) and uses
MiniMed Mobile and CareLink. Can she use Sukrara?

1. A proof of concept that reads **CareLink**.
2. The "trick" of reading **MiniMed Mobile's notification**, for glucose **without internet**.
3. Any other way to read MiniMed Mobile, the pump or the sensor without internet. The phone was on adb to find out
   what is reachable. Earlier claims ([28](28-insulin-pump.md), [44](44-external-sources.md)) were to be tested, not
   trusted.

## Short answer

- **Offline: the notification works, and it gives more than other readers take from it.** MiniMed Mobile's ongoing
  notification carries the glucose, its unit, active insulin, the SmartGuard shield and the status lines ("Updating…",
  "Reconnecting to pump…"). The spike reads each one **by view id** from the notification's own layout, so no
  language-specific text parsing is needed. Updates come every 5 min, **55–76 s after the sensor reading**, and they
  **kept coming with the phone's internet off** ([Offline test](#offline-test)).
- **The trend arrow is in the notification twice.** The title starts with it as a character (`↑ NNN mg/dL`, U+2191;
  a space when steady), and the custom layout shows it as a picture: the `sg_trend` slot, hidden when steady,
  otherwise one of MiniMed's 12 arrow drawables (1, 2 or 3 arrows, up or down). The spike named the picture live,
  offline, with an exact match (`sg_rate_1_arrow_up_white`). The picture is the safer source: the title's characters
  for 2 and 3 arrows are not in the app's strings and were not seen.
- **No reading time in the notification.** `when` = post time. A reading is 55–76 s older than its post.
- **CareLink works with her own login**, after one browser sign-in: 24 h of readings (288), the exact reading times,
  trend, active insulin, boluses, meals, auto-basal microboluses, reservoir, pump and phone battery, sensor life,
  SmartGuard state and alarms. Upload measured **78–84 s after the sensor reading**, about 10 s behind the
  notification. Offline it goes blank (`sg: 0`), then MiniMed backfills it on reconnect. The sign-in needs a browser
  once.
- **Nothing else is reachable offline within Sukrara's rules.** MiniMed Mobile exposes no widget, watch app, Health
  Connect data, exported provider or receiver, or backup, and logs nothing useful. The pump's Bluetooth link is now
  publicly documented (OpenMinimed), but it needs Medtronic's static keys lifted from the app, and it takes the pump's
  only phone slot. The Instinct belongs to the pump, and its NFC gives no glucose.
- **Developer Options:** MiniMed Mobile 3.4.0 contains the blocker ("we do not allow the app to run on a device with
  Developer options enabled"), and Medtronic documents it, but it was **never seen on this phone**: MiniMed kept
  running with them on, its screen included. Probed on 2026-12-13 (the spike's `SelfTestActivity --es devopts 1`): on
  this Pixel 7a with **Android 17, an app reads `development_settings_enabled` and `adb_enabled` as 0** while the
  system holds 1, for apps targeting SDK 36 (MiniMed's target) and 37 alike. If MiniMed checks those settings, its
  blocker can't fire here; on older Android, where apps read them, it can. A cold start of MiniMed with them on would
  settle it (not done: the owner's and her call).
- **Recommendation:** two sources for MiniMed users, used together. The **notification** (Android, offline, every
  5 min, glucose + arrow + active insulin + shield). **CareLink** (both apps, online), which fills gaps, corrects
  the times and brings treatments.

## Tested on the phone

| What | How | Result |
|---|---|---|
| Apps | `pm list packages`, APKs pulled | MiniMed Mobile 3.4.0 (`com.medtronic.diabetes.minimedmobile.eu`, minSdk 33, target 36); WeCare 1.28 (`com.medtronic.diabetes.wecare.eu`): a coaching app (Cordova, camera/audio), no pump or sensor link |
| Notification | `dumpsys notification`, then the spike's listener | id 7777, channel `STATUS_CHANNEL_ID_…`, ongoing foreground-service, custom `bigContentView` (`layout/system_status_notification`), `android.title` " NNN mg/dL" (steady) or "↑ NNN mg/dL" (rising), `android.text` "Active Insulin X U", largeIcon = the SmartGuard shield (117×126) |
| Layout ids | the spike inflates the RemoteViews with MiniMed's resources | see [The notification](#the-notification) |
| Exposed to other apps | manifest | no `appwidget-provider`, no Wear `WearableListenerService`, no health permissions, no exported provider or receiver with data; developer test screens (firmware-update simulation, sensor config) are disabled in release; `allowBackup=false` |
| Logs | `logcat --pid` | 10 lines, none with data |
| Bluetooth | `dumpsys bluetooth_manager` | MiniMed runs a **GATT server** and advertises (connectable, 16-bit service UUID `0xFE8x`); the pump connects **to the phone** (`is_locally_initiated:false`). Three link drops with `CONNECTION_TIMEOUT` in 40 min while the pump was out of range |
| Root / Developer Options checks | app strings | "Developer Options Enabled", "App Cannot Be Used" (root), "secure screen lock needed", "incompatible OS". With Developer Options on, the app kept running and its home screen was in use (19:53); they were switched on after its 17:51 start (`dumpsys settings` row ids) |
| CareLink | [`cl216.py`](../investigations/216-minimed/carelink/cl216.py) with her login | 200, role `PATIENT_OUS`, data as in [CareLink](#carelink) |
| Offline | Wi-Fi and mobile data off over adb, Bluetooth on | [Offline test](#offline-test) |

## The notification

`system_status_notification`, read by view id (`createPackageContext` resources, so the names are MiniMed's own):

| View id | Holds | Reader use |
|---|---|---|
| `sg_value` | "NNN mg/dL", "--- mg/dL" (no reading yet), "Above 400 mg/dL", "Below 40 mg/dL", or the mmol/L forms | glucose + unit; `---` = no reading |
| `sg_trend` | arrow drawable `sg_rate_{1_arrow,2_arrows,3_arrows}_{up,down}_{black,white}`; `GONE` when steady | trend (Medtronic: 1 arrow 1–2, 2 arrows 2–3, 3 arrows > 3 mg/dL/min, [780G guide p. 181](https://www.medtronicdiabetes.com/sites/default/files/library/download-library/user-guides/MiniMed-780G-system-user-guide.pdf)) |
| `message_active_insulin_value` | "X.XXX U" ("--- U" while reconnecting) | active insulin |
| `auto_mode_shield` | SmartGuard shield bitmap (also the largeIcon), drawn in code: no such picture in its resources | another one = ask CareLink ([51](51-minimed-source.md) "How fresh the pump's data is"); one person's account of the colours: suspended / temp target / on ([a fork reads the colours](https://github.com/mortenfyhn/xDrip/commit/accea6045ee026417a07b28eff9539bb6ab1eff9)) |
| `plgm_state` | low-glucose suspend icon (640G/670G/770G/780G variants) | suspend state |
| `message`, `message_icon` | status text replacing the value (warm-up, no signal, calibration, "Delivery Suspended"…, all in the app's strings) | sensor/pump state |
| `updating`, `reconnecting_to_pump` | "Updating…", "Reconnecting to pump…" | link state: no glucose |

Seen live: *Reconnecting to pump…* (pump out of range, 6 min) → *Updating…* → `--- mg/dL` with active insulin → the
value. **A post can repeat the previous value**: the 20:19 reading came as two posts a second apart, the first with the
new active insulin and the old glucose. A reader keys on the value's change, not on each post.

Timing (sensor time from CareLink's `sgs`, which has the exact time):

| Sensor reading | Notification shows it | CareLink server has it |
|---|---|---|
| 20:04:00 | 20:04:55 (after a reconnect: the previous value at 20:04:31) | — |
| 20:09:00 | 20:09:55 | — |
| 20:14:00 | 20:15:09 | 20:15:18 |
| 20:19:00 | 20:20:15 | 20:20:24 |
| 20:24:00 | 20:25:16, phone offline | 20:37:43 (backfill on reconnect) |
| 20:29:00 | 20:30:08, phone offline | 20:37:43 |
| 20:34:00 | 20:34:57, phone offline | 20:37:43 |

What other readers do ([xDrip+ UiBasedCollector](https://github.com/NightscoutFoundation/xDrip/blob/98f0631bea5e869832d3a4c84634e626bce257e1/app/src/main/java/com/eveningoutpost/dexdrip/services/UiBasedCollector.java#L274-L296),
[GlucoDataHandler](https://github.com/pachi81/GlucoDataHandler/blob/215b2f071f86942a5b9714cbf88808a71708a33f/common/src/main/java/de/michelinside/glucodatahandler/common/receiver/NotificationReceiver.kt#L701-L729)):
they parse numbers out of the title or `contentView` text and time the reading on arrival. xDrip+ strips arrow
characters and computes its own slope; GlucoDataHandler looks for `↑` and similar characters in the title, so it
likely gets MiniMed's single arrows.
Their breakages are all text: German "0,500 IE" ([xDrip #4316](https://github.com/NightscoutFoundation/xDrip/discussions/4316)),
the app's language following the country chosen at setup ([#4760](https://github.com/NightscoutFoundation/xDrip/discussions/4760)),
"Unter 50 mg/dl" read as 50 ([GDH 163efa9](https://github.com/pachi81/GlucoDataHandler/commit/163efa997092dfe0584f1de4c9dca7adbbda60af)),
IOB read as glucose ([GDH #277](https://github.com/pachi81/GlucoDataHandler/issues/277)). Reading by view id avoids
all four; it breaks instead if MiniMed renames a view, which the spike's log would show at once.

### Its other notifications

MiniMed Mobile has seven channels. Only the status one posted during the tests; the rest come from the app's channel
list (`dumpsys notification`) and its layouts and strings (APK resources), not seen live:

| Channel | Importance | What posts there |
|---|---|---|
| MiniMed™ Mobile Status | default | the status notification above |
| **MiniMed™ Pump Notifications** | high, own melody | the pump's alerts and alarms on the phone (which ones: the app's *Pump notification options*). Layout `alarm_alert_notification_big`: `notification_header` (the alert: "Low SG %s", "Alert on high %s", "Insulin flow blocked"…, 212 `BC_SID_*` texts), `notification_detail`, `notification_sg_value` + `notification_sg_units` (glucose at the alert), `notification_time` (**the alert's own time**), `notification_icon`, "Check your pump." |
| CareLink notifications (two: high, low) | | CareLink messages |
| Pump Software Update, Action Needed | low, high | pump firmware updates; "detected a security violation" |
| Diagnostic Logs | default | log export and upload progress |

For a reader: the alert notifications are not ongoing and carry glucose in their title ("Low SG 65"-style), so a
glucose source must take only the status notification (as GlucoDataHandler does by requiring "ongoing"). They are
also a second, timestamped source: an alert's glucose and time, and its kind (low, high, suspend, sensor, reservoir,
battery), which Sukrara could show beside its own alerts. Not tested: no alert fired during the session. Since #288
Sukrara reads them by the alert layout's `notification_header` and MiniMed's own alert titles (`BC_SID_*` /
`BC_TITLE_*` by name, from the installed app in every language it carries; docs/50 "In Sukrara" #288), and logs any
MiniMed post it doesn't recognise, so the first real alert confirms or corrects the mapping.

### Offline test

Wi-Fi and mobile data off over adb (`svc wifi disable`, `svc data disable`; no network, ping unreachable), Bluetooth
on, 20:22:30 → 20:37:55:

- **The notification kept coming**: the three readings in that window (rows above), each with its arrow
  (`sg_rate_1_arrow_up_white`, exact match), and every active-insulin change. Same 57–76 s after the sensor as online.
- **CareLink went blank, not stale**: at 20:35 `display/message` still answered 200 but with `lastSG {sg: 0}` (no
  time), `activeInsulin -1`, `sensorState UNKNOWN`, `conduitInRange` / `pumpCommunicationState` false,
  reservoir and battery 0, and three empty `sgs` slots. A CareLink reader must treat these as "no data", never as
  0 mg/dL.
- **On reconnect** MiniMed Mobile uploaded at 20:37:43, seconds after the network came back. CareLink then had all
  three readings with their real times (`isBackfill: false`) and trend `UP`, the notification's one arrow.

## A reader for every language, unit and update

What varies, as measured on the phone and in the app:

| | Evidence |
|---|---|
| Language | MiniMed follows the phone's (no per-app locale set; en-GB first here → English). The installed Spanish strings: "Insulina activa", "Actualizando...", "Sup. a 400 mg/dL", "Por debajo de 2,2 mmol/L"; Catalan has none and falls back to English. Play installs only the phone's languages |
| Numbers | mmol/L with the language's decimal separator (2,2); mg/dL whole numbers |
| Units | mg/dL or mmol/L (a pump setting); insulin `%s U` here, IE / E / J… elsewhere ([xDrip #4767](https://github.com/NightscoutFoundation/xDrip/pull/4767)) |
| Updates | wording and layout can change with any MiniMed update (one installed itself the day of the test) |

The spike's reader ([`MiniMedParser.kt`](../investigations/216-minimed/notif-reader/app/src/main/kotlin/dev/spike/minimed/MiniMedParser.kt))
takes every word from MiniMed itself, so it carries no table of MiniMed's texts:

1. **Layout by view id**, resolved by name in MiniMed's resources: `sg_value`, `sg_trend`, `updating`,
   `reconnecting_to_pump`, `message`, `message_active_insulin_value`, `auto_mode_shield`. No language involved.
2. **MiniMed's own words** loaded from the installed app in every language it carries: the unit words and the
   "Above 400" / "Below 40 / 50" phrases in their three forms each (plain, with a line break, with the unit apart).
3. **Numbers** with either decimal separator; the unit from MiniMed's unit word, else from the number's form.
4. **The arrow by shape** against MiniMed's 12 arrow drawables; the title's arrow characters only on the fallback.
   Masked **before anything draws the view**: drawing a vector arrow at the view's size goes through the drawable's
   shared render cache and moves a few edge pixels of the 48 px mask, so the exact match refused it (the spike drew
   its PNG log first; found with [`tools/minimed-fake`](../tools/minimed-fake/README.md)'s vector arrows, the spike parses first now).
5. **Fallback** to the title and text when the layout isn't there.
6. **Refuse, never guess**: outside MiniMed's display range (40–400 mg/dL, 2.2–22.2 mmol/L), a fractional mg/dL,
   an unknown unit word or arrow, or a title whose number disagrees with the layout's → *not recognised*, no value.
7. **Reload on every MiniMed update** (its version code).

Tested by [`SelfTestActivity`](../investigations/216-minimed/notif-reader/app/src/main/kotlin/dev/spike/minimed/SelfTestActivity.kt):
it fills MiniMed's real status layout with MiniMed's real strings the way the app does, for every translated language
installed (default, es, es-419, es-ES, es-US) × both units × every arrow, plus high, low, no value, updating,
reconnecting, a status message, six inputs it must refuse, the text-only path and a foreign layout. **236 / 236
pass** on MiniMed 3.4.0, and the live notification parses through the layout path. It needs only MiniMed's
installed resources (MiniMed itself never runs), so Sukrara can run the same check **on the person's phone whenever
MiniMed updates**: it knows the new version still reads correctly before showing a value from it, and says so when
it doesn't. Sukrara's own CI can't ship MiniMed's resources; it tests the parser on synthetic layouts.

Limits: only the languages installed on this phone ran; another language's phone carries its own strings and the
reader loads them the same way (not run). If MiniMed ever strips its resource names, layers 1–2 go and only the
text fallback is left: Sukrara should show that as reduced (no arrow picture, no states).

## CareLink

Flow (the one every bridge uses since Medtronic moved to Auth0 on 2026-01-02, [xDrip #4318](https://github.com/NightscoutFoundation/xDrip/discussions/4318)):

1. `GET https://clcloud.minimed.eu/connect/carepartner/v13/discover/android/3.6` (public): region `EU` →
   `baseUrlCareLink` `https://carelink.minimed.eu/api/carepartner/v2`, `baseUrlCumulus`
   `https://clcloud.minimed.eu/connect/carepartner/v13`, and the Auth0 config
   `carepartner_auth0_ous_sso_config_v1.json` (public): host `carelink-login.minimed.eu`, the CareLink Connect app's
   **public** client (no secret), scope `profile openid offline_access`, audience `carepartner.patient.ous`, redirect
   `com.medtronic.carepartner:/sso`.
2. **Browser sign-in once**, authorization code + PKCE. The page has a reCAPTCHA. On a desktop the redirect to
   `com.medtronic.carepartner:` goes nowhere: Chrome drops it silently, and with `response_mode=form_post` it stops on
   "Form is not secure". The spike caught it with a throwaway macOS URL-scheme handler. On a phone, an in-app WebView
   catches it, as xDrip+ and xDrip4iOS do. Each sign-in needed the password again (no Auth0 session reuse).
3. `POST /oauth/token` → access token **10 800 s**, rotating refresh token (reuse of an old one revokes the family,
   [cumulus-bridge](https://github.com/doctor-schmidt/carelink-cumulus-bridge/blob/4d3d7918678c4ea3bc527fd26f41e8f63d9f5953/README.md)).
   ≥ 14 days headless reported ([carelink-bridge #12](https://github.com/NovaLux12/carelink-bridge/issues/12)); the
   absolute lifetime is unknown.
4. `GET {baseUrlCareLink}/users/me` → role `PATIENT_OUS`, username, country `ES`.
5. `POST {baseUrlCumulus}/display/message` `{username, role:"patient", appVersion:"3.8.0", os:"android"}` → 200 in
   0.6 s, `{metadata, patientData}` (metadata `kind` `BLENGP`).

What `patientData` held:

| Field | Content |
|---|---|
| `sgs` | 287 readings, 24 h, every 5 min on the pump's grid, each `{sg, timestamp, sensorState, isBackfill}` |
| below 40 / above 400 | **no number**: `sg: 0` and `sensorState` `SG_BELOW_40_MGDL` / `SG_ABOVE_400_MGDL` (older pumps `SG_BELOW_50_MGDL`). Seen in a [public 780G answer](https://github.com/CvetomirKuzmanov/carelink-python-client/blob/610aece4b0778943c00e7e23b63f03e41ad29ef7/data-20250823_194941.json) (five such entries, 25 min, between 50 and 53); the names for above and 50 from [another client](https://github.com/paul1956/CareLink/blob/master/src/CareLink/Records/Pump%20Records/SummaryRecord.vb). Read as LO / HI since 2026-12-16 (#315); until then as no reading. What `lastSG` holds meanwhile isn't seen: its state, the answer's own `sensorState` and the last `sgs` entry are each enough |
| no number otherwise | `sg: 0` with another `sensorState` (`NO_SENSOR_SIGNAL`, `WARM_UP`, `CALIBRATION_REQUIRED`, `UPDATING`, `SENSOR_OFF`, `NO_DATA_FROM_PUMP`, `UNKNOWN`…): no reading |
| `lastSG`, `lastSGTrend` | value + time; trend `NONE` / `UP` / `UP_DOUBLE` / … |
| `activeInsulin` | amount + time |
| `markers` (204) | `AUTO_BASAL_DELIVERY` (150, the 5-min microboluses), `INSULIN` (40: programmed/delivered, `activationType` e.g. `AUTOCORRECTION`), `MEAL` (12, grams), `AUTO_MODE_STATUS`, `LOW_GLUCOSE_SUSPENDED`; each one's values under `data.dataValues`, mostly numeric strings (`"deliveredFastAmount":"0.2"`), the app's texts under `data.resourceValues`, then `views` (seen 2026-12-13: a flat reading imported no treatment, #216) |
| pump | `reservoirRemainingUnits`, `pumpBatteryLevelPercent`, `pumpSuspended`, `therapyAlgorithmState` (`autoModeShieldState` `AUTO_BASAL`, `plgmLgsState`), `maxAutoBasalRate`, `lastAlarm`, `notificationHistory` |
| sensor | `cgmInfo` (`sensorType` `OEM`, firmware 1.4.x: the Instinct), `sensorDurationHours`/`Minutes` (time left), `calFreeSensor`, `sensorState` |
| phone | `conduitBatteryLevel`, `conduitInRange`, `conduitMedicalDeviceInRange`, `conduitSensorInRange`, `lastConduitDateTime`, `lastConduitUpdateServerDateTime` (epoch ms) |
| summary | `averageSG`, `timeInRange`, limits |

**Times are pump-local with no zone** (`2026-12-12T20:14:00`), while `metadata.clientDateTime` said `+02:00` and
`clientTimeZoneName` "Eastern European Standard Time" on a phone in Spain (UTC+1). Anchor them with
`lastConduitUpdateServerDateTime` − `lastConduitDateTime`, as xDrip+ does
([CareLinkClient#L850](https://github.com/NightscoutFoundation/xDrip/blob/8532095b9333ae9939a95e0d116a198f20392617/app/src/main/java/com/eveningoutpost/dexdrip/cgm/carelinkfollow/client/CareLinkClient.java#L850)),
never with the zone name.

### Clocks (travel, a pump clock set by hand)

*Added 2026-12-13 after a trip (Cyprus UTC+2 → Italy UTC+1, the pump set back by hand after landing) left one 2.0 u ·
13 g bolus twice in Sukrara, an hour apart. [51 "Clocks"](51-minimed-source.md#clocks-travel-and-a-pump-clock-set-by-hand) is what Sukrara does about it.*

- **The pump's clock is the only clock in CareLink's times.** The 780G's time is set by hand (Menu › Settings › Device
  Settings › Time & Date) and never follows the phone; Medtronic asks to update it when travelling
  ([Updating time and date](https://www.minimed.com/en-us/support/product-support/780g/updating-time-date)). MiniMed
  Mobile "always shows pump data with the time displayed on the pump", shows *Check pump time* when the phone's time
  differs, and draws a dashed line where the pump's time was changed
  ([MiniMed Mobile user guide](https://www.minimed.com/content/dam/documents/en-us/MiniMed-Mobile-App-User-Guide.pdf.coredownload.inline.pdf),
  Time scale).
- **Which field is which clock.** `lastConduitDateTime` is the phone's (the conduit's) time at its upload: in a public
  answer it is within 2 s of the server's time while `medicalDeviceTime` (ms of the pump's local time read as UTC) and
  `activeInsulin.datetime` are 32 s ahead, the pump's drift
  ([paul1956/CareLink sample](https://github.com/paul1956/CareLink/blob/c042fa7aac11607ac8e464d12722dfb8204f0934/src/CareLink/SampleUserV2Data.json));
  `lastMedicalDeviceDataUpdateServerTime` is the server time of that pump status. In 2023 `lastConduitDateTime` still
  carried a zone offset, which nightscout-connect copies onto every pump time
  ([cfa9a50](https://github.com/nightscout/nightscout-connect/commit/cfa9a50e4de6447ae9c6f49b50811ecdd1f4bd78),
  [index.js#L691-L716](https://github.com/nightscout/nightscout-connect/blob/4dde1ecdcad1fd923e69d458e5e2faa7bc78e4f1/lib/sources/minimedcarelink/index.js#L691-L716)).
  `metadata.clientDateTime` is the pump's time with an offset suffix
  ([a public answer](https://github.com/CvetomirKuzmanov/carelink-python-client/blob/610aece4b0778943c00e7e23b63f03e41ad29ef7/data-20250823_194941.json):
  the same milliseconds as `medicalDeviceTime`).
- **So `server − lastConduitDateTime` is the phone's offset, not the pump's.** It places the pump's stamps right only
  while both clocks share a zone: after landing, before the pump is set, everything lands an hour off (as 49 above
  anchored it, and xDrip+ does: a whole-hour shift, < 26 h,
  [CareLinkClient#L850-L907](https://github.com/NightscoutFoundation/xDrip/blob/e02fd01c1f16fe819a522d83a65e203a1089a41e/app/src/main/java/com/eveningoutpost/dexdrip/cgm/carelinkfollow/client/CareLinkClient.java#L850-L907)). xDrip+'s older code anchored on the pump:
  `sMedicalDeviceTime` against `lastMedicalDeviceDataUpdateServerTime`
  ([4655d29](https://github.com/NightscoutFoundation/xDrip/commit/4655d29d5595fd962dc29088fb6a5196025eafd4)). Another
  bridge reads `clientTimeZoneName` and calls the conduit-against-`currentServerTime` reading a bug (a stale upload
  skews it: readings in the future)
  ([carelink-cumulus-bridge server.ts#L127-L194](https://github.com/CarlosJPV/carelink-cumulus-bridge/blob/0180b890ff81feb2f7d186d8bf0de4d10c850375/src/server.ts#L127-L194));
  NovaLux's map lists the clients' disagreement as open, with DST as the known failure
  ([10-open-questions](https://github.com/NovaLux12/carelink-api-research/blob/b7fecc9548f62532857a32ec446ebee0d7762446/docs/10-open-questions.md)).
- **A change of the pump's clock rewrites some stamps.** Her CareLink CSV (the clock set +3601 s on Dec 5): the three
  readings of the minutes before the change are listed on the new clock, seconds and all, the rows before them on the
  old one ([52](52-carelink-history.md)). Markers carry `timestamp` **and** `displayTime` (1 s apart on every marker of
  one public answer, equal in another); xDrip+ reads `displayTime` first
  ([Marker.java#L54-L63](https://github.com/NightscoutFoundation/xDrip/blob/e02fd01c1f16fe819a522d83a65e203a1089a41e/app/src/main/java/com/eveningoutpost/dexdrip/cgm/carelinkfollow/message/Marker.java#L54-L63)), its readings have a `timeChange` flag
  ([SensorGlucose.java#L20](https://github.com/NightscoutFoundation/xDrip/blob/e02fd01c1f16fe819a522d83a65e203a1089a41e/app/src/main/java/com/eveningoutpost/dexdrip/cgm/carelinkfollow/message/SensorGlucose.java#L20)), and a full Windows client knows a
  `TIME_CHANGE` marker whose two times differ by the change
  ([Form1CollectMarkersHelper.vb#L137-L141](https://github.com/paul1956/CareLink/blob/c042fa7aac11607ac8e464d12722dfb8204f0934/src/CareLink/Helpers/Form1Helpers/Form1CollectMarkersHelper.vb#L137-L141)).
  Whether display/message rewrites a marker's `timestamp` after a change isn't documented anywhere; her duplicate says
  it did once: an id made of the stamp's text gave the rewritten bolus a second entry. xDrip+ would have doubled it
  too (it dedups treatments by exact time and amounts,
  [CareLinkDataProcessor#L267-L280](https://github.com/NightscoutFoundation/xDrip/blob/e02fd01c1f16fe819a522d83a65e203a1089a41e/app/src/main/java/com/eveningoutpost/dexdrip/cgm/carelinkfollow/CareLinkDataProcessor.java#L267-L280)).

Risks: a planned EU CareLink release on **2026-12-18 17:00–17:45** may need a new sign-in
([NovaLux notes](https://github.com/NovaLux12/carelink-api-research/blob/b7fecc9548f62532857a32ec446ebee0d7762446/findings-log/2026-12-04-carelink-maintenance-window-2026-12-18/FINDINGS.md));
outages in 2026-03 and on 2026-12-02; the server refuses `appVersion` < 3.7 ("Upgrade application",
[xDrip #4711](https://github.com/NightscoutFoundation/xDrip/pull/4711)); one login per account and client ends the
older session, so Sukrara and the CareLink Connect app must not share an account. The EU terms of use don't forbid
automated access but reserve ending "abusive" or "disruptive" use
([ToU 2024-04-24](https://carelink.minimed.eu/media/en/gb/terms_of_use.pdf)). No action against clients found.

**Identity.** Sukrara would sign in through the CareLink Connect app's published public client, with the person's own
password typed into Medtronic's page. No secret, certificate or key is lifted. That fits the letter of rule 2
([23](23-sensors.md)); it is the owner's call.

**Which account.** For the wearer, **her own login**: it worked, and MiniMed Mobile kept uploading after it (it signs in
as another client). The one limit is per account and client: a new sign-in ends the older session, so two Sukrara
devices reading CareLink with the same login sign each other out. A **care partner account** is for someone else who
follows her (created by the follower, accepted by her in MiniMed Mobile › Sync to CareLink › Manage Care Partners
within 24 h, same country): their own password, and she can remove them without changing hers.

## Other routes

| Route | Gives | Verdict |
|---|---|---|
| MiniMed Mobile's screen (AccessibilityService) | what the UI shows | fallback at best: only while the app is on screen; Play declaration; Android 17 Advanced Protection revokes it ([THN](https://thehackernews.com/2026/10/android-17-advanced-protection-locks.html)) |
| Widget, Wear OS, Health Connect, exported components, backup, logcat | — | **none** (manifest and logs, above) |
| Pump Bluetooth | everything incl. history | **excluded**: [OpenMinimed](https://github.com/OpenMinimed/Documentation/blob/37ac341f900a0f2afa8e331fefc32ec7741fcf95/README.md) documents it (pump = central, phone advertises `0xFE82`/`0xFE81`; SIG CGM + Insulin Delivery services inside Medtronic's SAKE encryption), but SAKE starts from **static key databases taken from Medtronic's native library** ([key_databases.md](https://github.com/OpenMinimed/Documentation/blob/37ac341f900a0f2afa8e331fefc32ec7741fcf95/key_databases.md)): rule 2. A read-only Pebble link exists ([PebbleOS](https://github.com/OpenMinimed/PebbleOS/blob/45decb931cbd964fce068b2fdaf93965d6b85ccb/README.md)) and uses the pump's one phone slot, which MiniMed Mobile needs to start every Instinct (guide p. 46) |
| Instinct over Bluetooth | 1-min glucose | **excluded and unsafe**: one receiver, held by the pump; a takeover cuts SmartGuard's CGM. Nobody reports reading one |
| Instinct over NFC | sensor type, state, serial, wear time; **no glucose** ([Juggluco #507](https://github.com/j-kaltes/Juggluco/issues/507), [DiaBLE](https://github.com/gui-dos/DiaBLE/blob/e6a909c88faeada49f461d30834174cd95db4042/DiaBLE/Libre3.swift#L77)) | possible for sensor info only, read-only `patchInfo`, never an activation command. Not tested |
| Bluetooth HCI snoop, network interception | the encrypted link | **excluded** (rule 2, [44](44-external-sources.md)) |
| Tidepool, Glooko, Blue Adapter, meters, USB | — | no local feed ([Tidepool #1427](https://github.com/tidepool-org/uploader/issues/1427)) |
| EU Data Act request to MiniMed | official access | legitimate and cheap; MiniMed will likely answer with CareLink and cite art. 4(2) against local real-time access ([art. 4](https://www.eu-data-act.com/Data_Act_Article_4.html)) |

## Corrections

| Where | Was | Now |
|---|---|---|
| [28](28-insulin-pump.md) Short answer | "Its Bluetooth protocol has never been documented in public. Data reaches a phone only through MiniMed Mobile → CareLink cloud" | OpenMinimed documents it (still keyed by Medtronic's static keys). Data also reaches the phone **offline** through the notification |
| 28 §2 table | "Glucose, locally: **no**: cloud only"; "boluses/carbs not yet wired" | locally from the notification; CareLink's `markers` carry boluses and meals |
| 28 §2 table | "the Instinct needs the newer 'Cumulus' CareLink API … xDrip+'s CareLink Follower is unreliable with it" | "Cumulus" is the v13 `display/message` route every 780G account uses; xDrip+ has read Instinct through it since 2026-01-30 ([#4330](https://github.com/NightscoutFoundation/xDrip/pull/4330)). Read live here |
| 28, 44 | MiniMed Mobile refuses phones with Developer Options on | the blocker exists, but on Android 17 apps read Developer Options and USB debugging as off, so it most likely can't fire there; never seen |
| [44](44-external-sources.md) sources table | official app's notification: "value + often arrow" | holds for MiniMed too (title character + picture); MiniMed Mobile (780G, Instinct included) is an offline notification source with glucose, arrow, active insulin and pump state |
| 49 [CareLink](#carelink) | "Anchor them with `lastConduitUpdateServerDateTime` − `lastConduitDateTime`" | that is the phone's offset; the pump's stamps need the pump's own clock (`medicalDeviceTime` / `activeInsulin.datetime` against its server time) whenever the two differ (travel before the pump is set): [Clocks](#clocks-travel-a-pump-clock-set-by-hand) |
| 49 [CareLink](#carelink) | `clientDateTime` "+02:00" … "on a phone in Spain" | the friend's phone was in Cyprus then (her export shows the pump set +1 h on Dec 5); `clientDateTime` is the pump's time with an offset suffix, not the phone's place |
| [51](51-minimed-source.md) D4 / `display.json` | treatment id = UUID v5 of `carelink:<type>:<the marker's own timestamp text>`, "a re-read never duplicates it" | CareLink rewrote a marker's stamp after the pump's clock was set: a second id, a second entry an hour away. The id is now the type and the anchored time, and the answer's span mirrors CareLink ([51 "Clocks"](51-minimed-source.md#clocks-travel-and-a-pump-clock-set-by-hand)) |

## For Sukrara

Fits #213's *Person × Source* ([44](44-external-sources.md)): both are *yours* sources for the wearer, and CareLink
can be *someone else's* for a follower.

| Source | Where | Capabilities (`contracts/sources`) | States the person sees |
|---|---|---|---|
| **MiniMed Mobile's notification** | Android | offline, 5 min, ~1 min delay, glucose + trend + active insulin + SmartGuard state, no backfill, no exact time | needs notification access; MiniMed not posting (app stopped, pump out of range = "Reconnecting to pump…"); no reading ("---", warm-up and other messages, shown as MiniMed's own words); layout not recognised (MiniMed updated) |
| **CareLink** | Android + Mac | online, 5 min, ~1.5 min delay, 24 h backfill, exact times, trend, active insulin, boluses, meals, reservoir, batteries, sensor life | sign in (WebView); signed out by CareLink (a new sign-in elsewhere, the 2026-12-18 release); no data from the pump phone (`lastConduitUpdateServerDateTime` old); service down |

Together: the notification's value is live and offline, CareLink replaces its estimated time with the real one and
fills gaps, as *Import history* already does (±2 min = same reading, [FEATURES](FEATURES.md#import-history)). The
trend comes from MiniMed's own arrow picture; Sukrara's trend is the fallback when the slot is empty for a reason
other than steady glucose (no reading).
Treatments from CareLink are read-only, and microboluses (auto-basal) are a kind Sukrara doesn't model yet (#216: a
later issue). Uploads: MiniMed already uploads to CareLink, so Sukrara never sends glucose back there.

Discarded, with the reason: pump Bluetooth (Medtronic's static keys, and the phone slot MiniMed Mobile needs);
Instinct Bluetooth (owned by the pump, unsafe); accessibility reading (works only on screen, Advanced Protection);
text parsing of the notification as the main path (the view ids, drawables and MiniMed's own strings work in any language; text stays as the fallback); `when` as reading time (it's the post time).

## In Sukrara

*2026-12-13 · the plan and its as-built notes: [51](51-minimed-source.md) (the MiniMed source, both apps),
[52](52-carelink-history.md) (CareLink's CSV in Import history) · what the person sees: FEATURES
[MiniMed as a source (Android)](FEATURES.md#minimed-as-a-source-android), [(Mac: CareLink)](FEATURES.md#minimed-as-a-source-mac-carelink),
[Import history](FEATURES.md#import-history)*

**Added**

- **One source, two channels** (51 D1). Android reads MiniMed Mobile's notification offline and, optionally, CareLink;
  the Mac and someone else's MiniMed read CareLink alone. A wearer's Mac follows her phone (one CareLink login, one
  device).
- **The reader, layer by layer from the spike** (`MiniMedRead` over `contracts/sources/minimed/notification.json`): view
  ids, MiniMed's own words in every language it carries (loaded from the installed app, cached per version), numbers
  with either separator, the arrow by shape against the 12 `sg_rate_*` masks taken before anything draws the view, the
  title and text as the fallback (shown as *reduced*), refuse never guess. Only MiniMed's two packages and Medtronic's
  pinned signing certificate (E6); every other app's notification returns on the first line, unlogged. Since #288 its
  alerting posts are read too (the pump's alerts), and a MiniMed post Sukrara doesn't recognise writes one diagnostic
  line (its words and view ids, digits masked).
- **The self-check on the person's phone** (`SelfTestActivity` → `MiniMedSelfCheck`): MiniMed's real layout and strings
  × languages × units × arrows × states before a new MiniMed version is trusted; a failed one reads nothing and says so,
  with *Send report* (versions and the failed checks' names only).
- **Readings on the pump's 5-min grid** (`slots.json`): the post time minus ~65 s, snapped; the 20:19 double post is one
  reading; a steady value is a reading every slot. CareLink fills gaps and never replaces a stored reading (51 D2).
- **CareLink** as measured here: discovery `3.6`, the public client with PKCE, times anchored with
  `lastConduitUpdateServerDateTime` − `lastConduitDateTime` (whole minutes), the blank `sg: 0` answer as *nothing new*,
  never 0 mg/dL; tokens only in the Keystore / Keychain, a rotated refresh token written before use.
- **Manual boluses and meals** as read-only *From your pump* entries; the sensor's end from CareLink's time left.
- **The states seen live** (*Reconnecting to pump…* → *Pump out of range of the phone*, *Updating…*, `---`, MiniMed's
  own messages quoted in its language) on home, the notification and for followers.
- **Developer options watched, never changed** (51 D9): a warning with *Turn off*, for older Android (on Android 17 apps
  read them as off).
- **CareLink's Data export (CSV)** in Import history (52 H1): 90 days back, the same allow-list of manual boluses.
- Test stand-ins: [`tools/minimed-fake`](../tools/minimed-fake/README.md) (a synthetic MiniMed Mobile for the emulator)
  and `tools/carelink-probe/fake.py`.

**Left out, and why**

| Left out | Why |
|---|---|
| The spike's JSON log of every Medtronic notification (extras, every view, the large icon) and its PNG renders | the person's health data, needed only to explore; Sukrara logs states and check results, never a value from a post (since #288 a post it doesn't recognise logs its words with every digit masked) |
| The whole-resource mask scan (every drawable of MiniMed masked to name any picture) | only the 12 arrows matter; scanning every drawable on each version is slow and names pictures the reader never uses |
| The title's arrow characters as the main path | the 2- and 3-arrow characters aren't in MiniMed's strings; the picture is the source, the title only the fallback and a cross-check of the number |
| `when` as the reading time | it's the post time, 55–76 s after the sensor; the pump's grid gives the reading's slot |
| CareLink's time replacing the notification's (the "Together" paragraph above) | a reading whose time changes is a duplicate downstream (followers, Nightscout, Health Connect); snapped times are idempotent (51 D2) |
| MiniMed's arrow as Sukrara's trend | kept as the reading's sensor rate: *Trend arrow › From the sensor* shows it, the computed trend and the fast alerts stay as they are (51 D3); "the pump's arrow first" is #289 |
| The WebView as the first sign-in path (xDrip+'s) | the system browser brings the password manager (another than Google's once Chrome is told to ask it: [51](51-minimed-source.md) "Password managers"), the captcha and 2FA as Medtronic made them (RFC 8252): Chrome's Auth Tab, a WebView cleared afterwards only where the browser has none; on the Mac `ASWebAuthenticationSession` returned the redirect without a URL type (51 E4), so no `WKWebView` fallback was built |
| The URL-scheme catcher applet | Medtronic's scheme is declared nowhere: Auth Tab and `ASWebAuthenticationSession` hand the redirect back to the caller, and the CareLink Connect app keeps its own |
| Automatic doses (`AUTO_BASAL_DELIVERY`, `AUTOCORRECTION`) | a logged rapid dose quiets highs for 60 min; ~176 a day would quiet them all day (51 D4); the insulin lane is #286 |
| Active insulin, SmartGuard, reservoir, batteries, alarms on screen | parsed and kept, shown nowhere this round: #285, #287 |
| The pump's alert notifications (`alarm_alert_notification_big`) | their content wasn't seen live; read since #288 by MiniMed's own titles, not yet confirmed live |
| xDrip+'s discovery path `3.8` | `3.6` is what was measured |
| The Instinct's NFC (sensor info) | no glucose, and the sensor belongs to the pump; the pairing flow instead asks *Is this sensor on your pump?* |

## Not tested

- Two and three arrows, and the down arrows: same slot and drawables as the one seen, not seen live; nor the
  title's characters for them.
- Status texts besides *Updating…* and *Reconnecting to pump…* (warm-up, no signal, suspend), the `message`,
  `message_icon` and `plgm_state` slots, and every notification outside the status channel (pump alerts, CareLink,
  updates): their layouts and strings are known from the app, their content live is not.
- How long a refresh token lives; the care partner account.
- The Developer Options blocker at a cold start (on Android 17 apps read the settings as off, so most likely it can't fire there).

## Left on the phone and the Mac

Removed: the spike app and its notification access (phone), the CareLink session (`cl216.py revoke`: 200), the
URL-scheme applet (Mac), and every log, render, token and data file with her readings. Her phone is back online.
MiniMed Mobile was never started, stopped or opened. **Left for her:** Developer Options and USB debugging are still
on; turn them off when adb isn't needed, before the next phone restart or app update.
