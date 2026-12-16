# Treatments + LibreView upload — shared spec (investigation 04)

Both apps implement this. The phone (`glucobridge-android`) and the Mac (`menubar`) each keep a treatment log,
sync it over the existing BLE link, and either one can upload to LibreView. `lv.py` in this folder is the
executable reference: it generates `fixture.json`, which both apps' tests must reproduce byte for byte.

## 1. Treatment

One JSON object per treatment. The same shape is stored on disk, sent over BLE and (later) published to Nostr.

```json
{"id":"6f1c2b9a-0d3e-4c5f-8a7b-0123456789ab","k":"rapid","a":2.5,"t":1792067696,"n":"","u":1792068000123,"del":false,"o":"phone","lv":0}
```

| key | meaning |
|---|---|
| `id` | UUID v4, lowercase, created once by the device that creates the treatment. Never changes. |
| `k` | `rapid` \| `long` (insulin units) · `carbs` (grams) · `note` (text only) · `site` (*Set changed*: an infusion set, pod or patch went in; `a` = `0`). Immutable after creation. |
| `a` | amount: insulin with 1 decimal when typed, as dosed when read from a pump (to 0.001 u: a MiniMed's 0.025 u steps, `1.725`), carbs whole grams, `0` for notes. Shown to the person exactly as stored (`amounts.json`) |
| `t` | when it happened, epoch **seconds** (UTC) |
| `n` | free text (LibreView: a `note`'s text, and an insulin's or carbs' note as its own note record, §3); ≤ 100 UTF-8 bytes |
| `u` | last modified, epoch **milliseconds** — the version for last-writer-wins |
| `del` | tombstone (deleted treatments are kept so the delete syncs and reaches LibreView) |
| `o` | device that created it: `phone` \| `mac` |
| `lv` | the `u` that was last confirmed uploaded to LibreView by either device (0 = never) |
| `pr` | *pen entries only* (insulin): primed units (air shots before or between doses), 1 decimal; never injected, never uploaded |
| `pen` | *pen entries only*: serial (string) of the insulin pen the entry was read from |
| `pd` | *pen entries only*: the pen's doses for this injection, time order: `[{"t":<epoch s>,"a":<units>,"p":<bool>}…]`, `p` = priming (absent = `false`) |
| `st` | *site entries only*: the set's id: the catalogue's ([`contracts/pump/sets.json`](../pump/sets.json): `minimed-extended`, `omnipod-5`, …), or a custom set's, `own-` and 8 hex digits; ≤ 32 UTF-8 bytes; absent = not said |
| `sd` | *site entries only*: how many days it lasts her, whole (1–30); absent = not said: no days left and no reminder |

**Set changed entries** (`k` = `site`, docs/50 "The infusion set", treatment format 3): the moment a set, pod or
patch went in, with the set (`st`) and how many days it lasts her (`sd`). **`sd` is the due day's one source**: the card,
the page, the reminders and every follower count from the newest entry and the pump's own site part
(contracts/pump/cases/sets.json `site`), so they always agree. Her set settings aren't shared; what they change about the
set she is wearing, the wearer's phone writes into its entry: *Days it lasts* changed while it is worn (`sd`), and an
entry that says no set, once she has one (`st`, `sd`). Older entries never change by themselves. A reservoir alone is
never an entry, so it never restarts the set's clock. Every implementation keeps `st` and `sd` through merge, storage,
edits and re-publish, like the pen keys; an edit changes `t`, `n`, `st` and `sd`. Uploads: Nightscout
`{"eventType":"Site Change"}` (with `notes` = `n`); never to LibreView (no record for it); Tidepool not yet. Glucose
alerts never read them.

**An id a device doesn't know** (a custom set of another phone, whose name never leaves it; a newer catalogue; what
format 2 logged: `set3`, `extended`, `pod`, …) shows as *Infusion set* · *Equipo de infusión* and counts its `sd` all the
same: nothing is converted, and no set loses its days. The wearer's phone publishes its last 30 days again when it starts
(PROTOCOL-v2 "Treatments"), so after an update the followers get them in the new format.

```json
{"id":"…","k":"site","a":0,"t":1792075020,"n":"","u":1792075200000,"del":false,"o":"phone","lv":0,"st":"minimed-extended","sd":7}
```

**Pen entries** (investigation 29, [novopen-android/DESIGN.md](../novopen-android/DESIGN.md) §4–§5): an insulin entry
read from a NovoPen carries `pr`, `pen`, `pd`; a hand-typed one has none of them. `a` stays the **injected** units
(the non-priming doses of `pd`), so every consumer that ignores the new keys stays right: the graph marks, insulin
mutes, LibreView (`units` = `a`; `pr` is never sent), the Nightscout API (`insulin` = `a`), the CSV export. Every
implementation **keeps** the three keys through merge, storage, edits and re-publish (an edit on any device changes
`a` / `n` / `t` and leaves them as they are; a tombstone keeps them too).

**Correcting the split**: the user may mark any dose of `pd` as priming or injected (only where they may change the
entry: the wearer's devices, writer scope). A role change recomputes from `pd`: `a` = the injected doses, `pr` = the
priming doses (1 decimal each), `t` = the time of the first injected dose; new `u`, `pen` kept, published like any
edit. A change that would leave every dose priming isn't saved (priming alone never makes an entry); the app offers
deleting the entry instead. The phone treats an entry whose `pd` roles differ from its own computation as
user-edited and never reverts it (later doses that would join it become a question, DESIGN §4.7). The same holds
for an edit that changes `a` directly without updating `pd`: the split is user-edited, and every display uses `a`.

**Pen entries are the wearer's.** Only the wearer's own typed entries (`o` = `phone` / `mac`) are merged in place
with a pen injection. When the match is a **writer's** entry (`o` = `follower`, a caregiver or a Mac), the phone
tombstones it and creates a new pen entry with `o` = `phone`, copying its `n`: a writer may edit its own entries
(writer scope), and that could break `a` = the injected doses, or a third-party writer could drop the keys. So pen
entries are only ever created and changed on the wearer's devices.

```json
{"id":"…","k":"rapid","a":8.5,"t":1792075020,"n":"","u":1792075200000,"del":false,"o":"phone","lv":0,"pr":1.5,"pen":"FHB2N9KE","pd":[{"t":1792074870,"a":1,"p":true},{"t":1792074930,"a":0.5,"p":true},{"t":1792075020,"a":8,"p":false},{"t":1792075090,"a":0.5,"p":false}]}
```

**Merge** (receiving `inc` for an `id` we hold as `cur`):
`winner = inc if (inc.u, inc.o) > (cur.u, cur.o) else cur`; result = winner with `lv = max(cur.lv, inc.lv)`.
`o` compares as its string, so on equal `u` the greater origin wins (`phone` > `mac` > `follower`) and every device
keeps the same version whatever order the two arrive in; an equal `(u, o)` changes nothing. Changed if the result
differs from `cur`. Unknown ids are inserted as-is. Every store applies it, the apps' databases included
([merge.json](merge.json), read by both apps).

**Needs upload** when `lv < u`. Upload policy (avoids both devices racing for the same row): the origin device
uploads immediately; the other device uploads only if the row still needs upload 2 minutes after it learned it.
Double uploads must be harmless anyway (same device identity + same `recordNumber`) — that is one of the
things this spike verifies.

**Nostr later**: a treatment maps to a parameterized-replaceable event (`d` = `id`, `created_at` ≈ `u`); the
merge rule above is the same rule relays apply. Nothing here depends on BLE.

## 2. BLE sync (GATT, phone = server, Mac = client)

New characteristic in the existing GlucoBridge service:
`TREATMENTS 6c1f0004-5b8a-4d8e-9a3c-676c75636f42` — write (with response) + notify (CCCD).
Each write / notification is **one** UTF-8 JSON object with an `op`. Every message fits one notification
(≤ MTU − 3 bytes; the phone truncates `n` if needed).

The phone numbers every accepted change with its own increasing `seq` (persisted). The Mac keeps a cursor.

| direction | message | meaning |
|---|---|---|
| Mac → phone | `{"op":"pull","since":42}` | send every record with `seq > 42` |
| phone → Mac | `{"op":"rec","s":43, …treatment}` | a record (reply to pull, or a live change) |
| phone → Mac | `{"op":"end","s":57,"dev":"<LibreView DeviceId or empty>"}` | end of a pull reply; `s` = phone's max seq |
| Mac → phone | `{"op":"rec", …treatment}` (no `s`) | an `lv` watermark after a Mac upload; the GATT write response is the ack, or ATT error `0x03` (write not permitted) when refused |

Flow on every (re)connect: Mac subscribes → writes all its un-acked `lv` watermarks → writes `pull` with its
cursor. Each `rec` it receives is merged and moves the cursor to `s`. If `end.s < cursor` the phone's store was
reset: set cursor 0 and pull again. The phone also notifies a `rec` for every change it stores (its own, v2
writers', `lv` updates).
The Mac stores `dev` and uses it as its LibreView DeviceId (so both apps are one LibreView device).

GlucoBridge (investigation 04) only. Sukrara doesn't use this link (removed in v0.10.9): its Macs follow over
protocol v2 and sync treatments as in §5.

## 3. LibreView (impersonates the FreeStyle Libre 3 Android app, like Juggluco's `newlibre3.cpp`)

**Config** (cache it): `GET https://fsll3.freestyleserver.com/Payloads/Mobile/FSLibre3/Android/Assets/3.3.0/DE.json`
→ `Configuration` (URL) → `GET` it → `newYuUrl`, `newYuApiKey`.

**Headers** on both calls below:
```
Content-Type: application/json
Platform: Android
Version: 3.3.0
Abbott-ADC-App-Platform: Android/16/FSL3/3.3.0.9092
Accept-Language: en-ES
x-api-key: <newYuApiKey>
x-newyu-token: <UserToken, or empty for auth>
```

**Auth** `POST {newYuUrl}/api/nisperson/getauthentication`
`{"Culture":"en-ES","DeviceId":"<uuid>","Password":"…","SetDevice":false,"UserName":"…","Domain":"Libreview","GatewayType":"FSLibreLink3.Android"}`
→ `{"status":0,"result":{"UserToken":…,"AccountId":…,"DateOfBirth":…,"FirstName":…,…}}`.
`status 20` + reason containing `wrongDeviceForUser` = another device is the account's active one. **Do not**
retry with `"SetDevice":true` unless the user enabled "take over" — that kicks the other app (Juggluco) off.

**Upload** `POST {newYuUrl}/api/measurements` with the payload below → `{"status":0}`.
`status 20` + `wrongDeviceInToken` → re-auth once and retry. Anything else non-zero → stop and report.

**Sensor registration** (phone, before the first glucose upload of a sensor): `PUT {newYuUrl}/api/nisperson`
(same headers) with `{"DateOfBirth":"…","DomainData":"{\"activeSensor\":\"<serial9>\"}","FirstName":…,"GuardianFirstName":…,"GuardianLastName":…,"LastName":…,"UserToken":…,"Domain":"Libreview","GatewayType":"FSLibreLink3.Android"}`
(values from the auth result).

### Payload — exact bytes

Compact JSON (no whitespace), keys in exactly this order, built by string concatenation so both apps match.
Strings are JSON-escaped (`"` `\` and control chars as `\uXXXX`, except `\n` `\t`).

```
{"DeviceData":{"deviceSettings":{"factoryConfig":{"UOM":"mg/dL"},"firmwareVersion":"3.3.0","miscellaneous":{"selectedLanguage":"en-ES","valueGlucoseTargetRangeLowInMgPerDl":70,"valueGlucoseTargetRangeHighInMgPerDl":140,"selectedTimeFormat":"24hr","selectedCarbType":"grams of carbs"},"timestamp":"<NOW_LOCAL_MS>"},"header":{"device":{"hardwareDescriptor":"GlucoBridge-spike","hardwareName":"GlucoBridge","modelName":"com.freestylelibre3.app.de","osType":"Android","osVersion":"36","uniqueIdentifier":"<DeviceId>"}},"measurementLog":{"capabilities":[CAPS],"currentGlucoseEntries":[…],"foodEntries":[…],"genericEntries":[…],"insulinEntries":[…],"scheduledContinuousGlucoseEntries":[…],"unscheduledContinuousGlucoseEntries":[]}},"UserToken":"<token>","Domain":"Libreview","GatewayType":"FSLibreLink3.Android"}
```
`CAPS` = `"scheduledContinuousGlucose","unscheduledContinuousGlucose","currentGlucose","insulin","food","generic-com.abbottdiabetescare.informatics.exercise","generic-com.abbottdiabetescare.informatics.ondemandalarm.low","generic-com.abbottdiabetescare.informatics.ondemandalarm.high","generic-com.abbottdiabetescare.informatics.ondemandalarm.projectedlow","generic-com.abbottdiabetescare.informatics.ondemandalarm.projectedhigh","generic-com.abbottdiabetescare.informatics.customnote","generic-com.abbottdiabetescare.informatics.sensorstart","generic-com.abbottdiabetescare.informatics.sensorEnd","generic-com.abbottdiabetescare.informatics.isfGlucoseAlarm","generic-com.abbottdiabetescare.informatics.alarmSetting","generic-com.abbottdiabetescare.informatics.bleDisconnect","generic-com.abbottdiabetescare.informatics.bleReconnect","generic-com.abbottdiabetescare.informatics.error"`

Language, target range (70/140) and 24 h format copy what Juggluco sends for this account today, so uploads
don't change the account's settings. `hardwareDescriptor`/`hardwareName` mark everything as spike data.
The header (incl. `osVersion` 36 / `Android/16`) is constant: phone and Mac present themselves as one device.

**Time formats** (local = the device's current zone, offset `±hh:mm`):
- `UTC_MIN` = `2026-10-15T09:34:00Z` — treatment `factoryTimestamp`: UTC, seconds forced to `00`, no millis
- `LOCAL_MIN` = `2026-10-15T12:34:00+03:00` — treatment `timestamp`
- `UTC_MS` = `2026-10-15T09:34:56.000Z` — glucose `factoryTimestamp` (millis always `000`)
- `LOCAL_MS` = `2026-10-15T12:34:56.000+03:00` — glucose `timestamp`, `deviceSettings.timestamp`

**Treatment record numbers** — one record per *version* (deterministic, so both apps produce the same row):
`recordNumber(id, v) = (first 5 bytes of SHA-256("<id>:<v>") as a big-endian integer) << 8 | type`,
type `rapid`=1, `long`=3, `carbs`=4, `note`=16. Always positive, < 2^48.
Measured: **LibreView ignores a changed value sent under an existing record number** (first write wins), so a
row is uploaded as: a retraction `recordNumber(id, lv)` with `DEL` if `lv ≠ 0` and (`del` or `lv ≠ u`), then — unless
`del` — the current version `recordNumber(id, u)`. A row deleted before any upload sends nothing.
Known gap: if a device edits a row before it has learned the other device's upload of the previous version, that
version is never retracted (a real app would keep the set of uploaded versions, merged by union).

Entries sorted by `t`, then `id` (retraction before the current version). `DEL` = `"action":"deleted",` on a
retraction, else empty.
- insulin → `insulinEntries`:
  `{"insulinType":"RapidActing"|"LongActing","units":2.5,"extendedProperties":{"factoryTimestamp":"UTC_MIN",DEL"linkedGlucoseRecordNumber":"0"},"recordNumber":N,"timestamp":"LOCAL_MIN"}`
  (`units` always with one decimal: `2.0`, `14.0`)
- carbs → `foodEntries`:
  `{"foodType":"Breakfast"|"Lunch"|"Dinner"|"Snack","gramsCarbs":60,"extendedProperties":{"factoryTimestamp":"UTC_MIN",DEL"linkedGlucoseRecordNumber":"0"},"recordNumber":N,"timestamp":"LOCAL_MIN"}`
  foodType (Juggluco's rule): if grams > 50, by local hour h: 4 ≤ h < 11 Breakfast, 11 ≤ h < 16 Lunch,
  16 ≤ h < 22 Dinner; otherwise Snack.
- note → `genericEntries`:
  `{"type":"com.abbottdiabetescare.informatics.customnote","extendedProperties":{"factoryTimestamp":"UTC_MIN","text":"<n>",DEL"linkedGlucoseRecordNumber":"0"},"recordNumber":N,"timestamp":"LOCAL_MIN"}`
- **an insulin's or carbs' note** (#228) → its own note record in `genericEntries`, the same shape with the
  treatment's `t` and `n`, as the Libre app sends a dose's note (a note row of the dose's minute). Its number depends
  on the note and its time only, not on the version, so an edit of the amount leaves it alone:
  `noteRecordNumber(id, t, n) = (first 5 bytes of SHA-256("note:<id>:<t>:<n>")) << 8 | 16`. The uploader keeps the
  note record LibreView has per treatment (`nr`, 0 = none; uploader state, like `lv`, never synced). Wanted =
  not `del` and `n` ≠ `""`; then: a retraction of `nr` (`DEL`, the treatment's current `t` and `n`) if `nr` ≠ 0 and
  `nr` ≠ the wanted number (note or time changed, note removed, treatment deleted), then the wanted number if it
  isn't `nr`. A kind change (rapid ↔ long ↔ carbs) leaves the note record alone. In `genericEntries` each treatment
  sorted as above brings its records in turn: a `note` its versions, an insulin or carbs entry its note records.
  Vectors: `libreview-fixture.json` (`nr` on a treatment, `noteRecordNumbers` = `[id, t, n, number]`). On import, a
  note row on the minute of a dose of the same device becomes that dose's note (one note per dose).

**Glucose** (phone only — it has the sensor serial and life counts):
`histor = fold(c in last 9 chars of serial: acc = acc << 5 | unalf(c)) << 19` (64-bit wrapping),
`recordNumber = histor | lifeCount`. `unalf` = Juggluco's base-32 serial alphabet (`share/serial.hpp`).
- `currentGlucoseEntries` (the newest 1-minute reading, at most one):
  `{"extendedProperties":{"trendArrow":"Stable","isActionable":true,"isViewed":false,"factoryTimestamp":"UTC_MS","isFirstAfterTimeChange":false},"recordNumber":N,"timestamp":"LOCAL_MS","valueInMgPerDl":123.0}`
  trendArrow from rate r (mg/dL/min): r > 2 RisingQuickly, r > 1 Rising, r ≥ −1 Stable, r ≥ −2 Falling,
  else FallingQuickly; unknown → `Undetermined`.
- `scheduledContinuousGlucoseEntries` (5-minute history, ascending):
  `{"extendedProperties":{"canMerge":true,"isFirstAfterTimeChange":false,"factoryTimestamp":"UTC_MS"},"recordNumber":N,"timestamp":"LOCAL_MS","valueInMgPerDl":123.0}`
  A sensor read every minute (a Libre 1 / 2 / 2 Plus through Juggluco, serial `[03]M` + 9, docs/41): its readings by
  the sensor's own minute (Juggluco's `SERIAL#lifeCount`) become one value per 5 minutes of life, the first reading in
  `[5k, 5k + 5)` under life count `5k` (`k > 0`); vectors in `libreview-glucose-fixture.json`.
- once per sensor, first in `genericEntries`, both times at the sensor's start (it may go up days later):
  `{"type":"com.abbottdiabetescare.informatics.sensorstart","extendedProperties":{"factoryTimestamp":"UTC_MS of sensor start","puckGen":0,"wearDuration":W,"warmupTime":60,"productType":P},"recordNumber":histor,"timestamp":"LOCAL_MS of sensor start"}`
  (`P` = 4, `W` = 21600 for a Libre 3; `P` = 3, `W` = 20160 for a Libre 1 / 2, as LibreLink sends them). The
  registration's `activeSensor` is a Libre 3's last 9 characters, a Libre 1 / 2's whole serial.

### LibreLink: treatments beside the official app ([docs/45](../../docs/45-libreview-two-uploaders.md))

LibreView keeps **one active device and one live session per app identity** (`FSLibreLink3.Android`,
`FSLibreLink.Android`): any sign-in that gets a token ends that identity's previous session, the same DeviceId
included, and an official app doesn't sign in again by itself (its upload stops silently). So while the official app
uploads (the source is LibreLinkUp), the uploader sends **treatments only, under the identity it doesn't use**, with a
DeviceId of its own per identity, and **never signs in on the official app's identity**:

| LibreLinkUp `patientDevice.dtid` (else `activeSensors[0].device.dtid`) | the official app | send as |
|---|---|---|
| 40068 | the FreeStyle Libre 3 app (`FSLibreLink3.Android`) | LibreLink (`FSLibreLink.Android`) |
| 40066, 40067 | LibreLink (a Libre 1, a Libre 2) | the Libre 3 app (above) |
| anything else, none | unknown (Abbott's unified *Libre* app, …) | nothing |

An entry lives under the identity it first went up under: its edits and deletes go there (they wait while that is the
official app's), never a second copy under the other. No glucose, no `PUT nisperson`, no `sensorstart` as LibreLink.
A sign-in beside the official app is watched: if LibreLinkUp gets none of its readings for 10 min after it (while
answering, and the app uploaded in the 5 min before), the upload stops until the person signs the official app out
and in. Vectors: `libreview-librelink-fixture.json` (generated by `investigations/45-libreview-two-uploaders/lv45.py
fixture`).

**Config**: `GET https://fsll.freestyleserver.com/Payloads/Mobile/FSLibreLink/Android/Config/FSLibreLink_Android_2.10_GB_config.json`
→ `newYuUrl` (no API key; the GB server took an EU account, docs/45).

**Headers**, sign-in only: `Content-Type: application/json; charset=utf-8`, `Abbott-ADC-App-Platform:
Android/16/FSLL/2.10.1.10406`, `Accept-Language: en-ES, en;q=0.8`. The upload: `Content-Type: application/json`, the
token in the body only. Auth body as above with `"GatewayType":"FSLibreLink.Android"`.

**Payload** (Juggluco `libreview.cpp`'s template; the entry arrays byte for byte the Libre 3 body's):
```
{"DeviceData":{"connectedDevices":{"insulinDevices":[]},"deviceSettings":{"factoryConfig":{"UOM":"mg/dL"},"firmwareVersion":"2.12.0","miscellaneous":{"isStreaming":false,"selectedLanguage":"en-ES","valueGlucoseTargetRangeLowInMgPerDl":70,"valueGlucoseTargetRangeHighInMgPerDl":140,"selectedTimeFormat":"24hr","selectedCarbType":"grams of carbs"},"timestamp":"<NOW_LOCAL_MS>"},"forceUpload":false,"header":{DEVICE},"measurementLog":{"bloodGlucoseEntries":[],"capabilities":[LL_CAPS],"currentGlucoseEntries":[],DEVICE,"foodEntries":[…],"genericEntries":[…],"insulinEntries":[…],"ketoneEntries":[],"scheduledContinuousGlucoseEntries":[],"unscheduledContinuousGlucoseEntries":[]}},"UserToken":"<token>","Domain":"Libreview","GatewayType":"FSLibreLink.Android"}
```
`DEVICE` = `"device":{"hardwareDescriptor":"Sukrara","hardwareName":"Sukrara","modelName":"com.freestylelibre.app.gb","osType":"Android","osVersion":"36","uniqueIdentifier":"<DeviceId>"}`
(twice, as LibreLink sends it). `LL_CAPS` = `"scheduledContinuousGlucose","unscheduledContinuousGlucose","currentGlucose","bloodGlucose","insulin","food"`
then `generic-com.abbottdiabetescare.informatics.` + `exercise`, `customnote`, `ondemandalarm.low`, `ondemandalarm.high`,
`ondemandalarm.projectedlow`, `ondemandalarm.projectedhigh`, `sensorstart`, `error`, `isfGlucoseAlarm`,
`alarmSetting`, `sensorend`, `bleDisconnect`, `bleReconnect`. The target range is the Libre 3 body's (70 / 140), so the
two identities never set the account's range differently. LibreView lists these uploads as the device *FreeStyle
LibreLink*.

## 4. Spike hygiene

Every device appends each uploaded treatment row (`recordNumber`, `id`, `k`, `t`, deleted?) to a local ledger.
`lv.py cleanup` (and the apps' "delete all spike treatments") re-sends every ledger row as deleted.

## 5. Treatments over Nostr (fits investigation 03's [PROTOCOL.md](../nostr/PROTOCOL.md) and its v2 key design in investigation 06)

**Built** (2026-10-16, Sukrara for Android, both roles; Mac in parallel): writer → owner (investigation 07) and
owner → followers. Who publishes what, the follower filter and "echo = accepted" are in
[PROTOCOL-v2 "Treatments"](../nostr/PROTOCOL-v2.md). Differences from the proposal below: the owner publishes its
whole merged log with its **device key** `D` (a roster `devices` key, not a `writers` key); followers subscribe to
`authors = roster.devices ∪ roster.writers`, `since` now − 30 d (no cursor); the owner also republishes when a
follower is approved and weekly. Not built: the Mac's own `W` in `writers` (the Mac's entries reach followers through
the phone's log, signed by `D`).

Glucose stays as 03/07 define it. Treatments differ in one way that matters: **several devices create them**
(phone, Mac, later a parent's phone), so they can't all be "the uploader". Terms from 07's PROTOCOL v2 (draft,
2026-10-16 — names may still change): identity key `I` (root, in the password manager), rotatable device key(s),
read key `G_n` with **epochs** `n` (rotated when a follower is revoked, delivered by NIP-59 gift wrap), a **stable
stream id** `sid` (32 bytes, never rotates), and `H(x) = hex(sha256(x))[:32]`.

**Event**: kind `30078` (addressable, like 03's hourly chunks), one per treatment per author:
```
tags:    [["d", H("cgm2:tr:" + sid + ":" + id)],
          ["c", H("cgm2:treatments:" + sid)],                // opaque, same for every treatment → `#c` filter
          ["gk", hex(sha256(G_n.pub))[:8]],                  // which read-key epoch encrypted it (v2 convention)
          ["expiration", now + 30 days]]
content: nip44_encrypt(author.sec, G_n.pub, {"v":3, …§1 treatment JSON without "lv"})
created_at = now (publish time)
```
- **Tags derive from `sid`, not `G`**, so they survive read-key rotation; the `gk` tag tells the reader which `G_n`
  to decrypt with (no trial decryption). A revoked follower can still see *that* events exist (as the author key already
  reveals) but not read them.
- **`u` lives only in the content** and is the merge key; `created_at` is the publish time, because relays may
  reject old timestamps (NIP-11 `created_at_lower_limit`, rate limits). Replacement still works: per (author, d),
  the latest publish carries the latest state that author knows.
- **Signed by the device that made the change** (the phone with its device key, others with their own key `W`). Relays replace
  per *author*, so a Mac edit of a phone entry is a second event; followers apply the §1 merge (newest `u` wins),
  the same rule as for BLE.
- **Who may write = keys the identity authorized**: writer keys go in the `writers` array of v2's roster (kind 30078,
  `d = H("cgm2:roster:" + sid)`, signed by `I`) — not a list signed by the phone's key, which would silently drop
  every writer when the phone changes. The phone asks for the
  Mac's `W` to be added when they first pair over BLE. Followers ignore treatment events from keys not on the roster.
- **Follower**: `REQ {"authors":[roster writers], "kinds":[30078], "#c":[index], "since": cursor}` once on start and
  as a live subscription; decrypt with the epoch's `G`, check the author is on the roster, merge.
- **On a `G` rotation** the phone re-publishes the merged current state of every treatment still in the buffer,
  encrypted to the new epoch (signed by its device key, an authorized writer), paced per 03's rules.
- **30-day expiry** instead of 7: a few events per day cost nothing, and an entry the doctor will see shouldn't be lost
  because a laptop was closed for a week. Devices remain the database. Deletes are the same event with `"del":true`.

**LibreView stays with the LibreView devices** (phone + Mac, sharing one DeviceId). A Nostr-only follower never
uploads; entries it creates reach LibreView through the phone after the §1 grace period, like Mac entries do.

**Nightscout adapter (03's tier 1)** can serve `/api/v1/treatments.json` from the same log instead of `[]`:
rapid → `{"eventType":"Correction Bolus","insulin":a}`, carbs → `{"eventType":"Carb Correction","carbs":a}`,
note → `{"eventType":"Note","notes":n}`, site → `{"eventType":"Site Change","notes":n}`, with `_id`/`identifier` = `id`, `created_at` = ISO of `t`. Long-acting
has no single standard eventType in Nightscout (open question).

**Code seams**: GlucoBridge `TreatmentStore.onChange` → listener list (BLE + Nostr); all GATT notifications through
`BridgeService.enqueue()`.
