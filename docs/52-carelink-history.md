# 52 — CareLink in *Bring your history back*: the plan

*2026-12-13 · plan for [#216](https://github.com/mauriciabad/sukrara/issues/216) · the owner: "'bring your history back'
should also work with carelink … it is similar to tidepool and libreview" · builds on
[Import history](FEATURES.md#import-history) (Tidepool, LibreView's file, a Sukrara file), [27](27-tidepool.md),
[49](49-minimed.md) (CareLink), [51](51-minimed-source.md) (the MiniMed source, D2 ranks, D4 manual boluses and meals
only) · measured on the friend's EU account and her real 14-day export on 2026-12-13 (no values, names or serials
recorded here) · desk research with cited sources*

## Short answer

- **Two paths, like LibreView and Tidepool together.** **A file** (CareLink's *Data export (CSV)*, chosen in *Import
  history*) always works and uses no API. **Online** (Sukrara downloads the same CSV through CareLink's report API) only
  once an experiment shows it can be done without costing the phone its CareLink session.
- **What comes back**: the last 90 days of sensor glucose, the manual boluses and the bolus wizard's carbs (read-only,
  *From your pump*, D4), never an automatic dose. Never twice: THE import path's ±2 min rules, plus one new rule (a
  live CareLink entry replaces its imported copy).
- **One CareLink session, never two**: the import borrows the MiniMed source's session (its single-flight refresh). It
  never signs in a second time with the CareLink Connect client while the phone holds a session.
- **Android only.** The Mac has no Import history (the wearer's Mac follows her phone); a later issue.

## The person

**Lucía** (780G, Instinct, MiniMed Mobile, CareLink for her clinic; [51](51-minimed-source.md#the-person-and-journeys-product-design)).

| Moment | What she needs | What it asks of the import |
|---|---|---|
| Switches to Sukrara mid-sensor, day 9 | the sensor's days and her last weeks on the graph, in reports and time in range from the first day | 90 days back, in setup's *Bring your history back*, with no second login |
| Sets up with the notification only (no CareLink in Sukrara) | the same, without being pushed into a CareLink sign-in she didn't want | the file path, explained in three steps like LibreView's |
| Clinic visit in 2 weeks | Sukrara's 90-day report (AGP, ranges) right, the boluses she gave | readings and manual boluses; automatic doses can't mute or skew anything |
| Years of CareLink history | to know they're safe | they stay in CareLink, where the clinic reads them; Sukrara keeps 90 days (said, not imported) |
| Moves from a 780G to a Libre read by Sukrara | the pump months on her graph | the file path, or a one-off online import that signs out at the end |
| A CareLink outage or the 2026-12-18 release | to know what happened, retry later | what was added stays; plain reasons; *Import again* adds only what's missing |
| Her partner, following her with a care partner account | nothing new | Import history is the wearer's (FEATURES); `/patient/reports` is the patient's |

## What CareLink has (measured 2026-12-13)

**The CSV** (*Informes* › period › *Exportación de datos (CSV)*; 14 days = 4985 lines, ~450 KB): UTF-8 with BOM, `;`
separated, `.` decimals, CRLF, rows `YYYY/MM/DD` + `HH:MM:SS` in **pump-local time** (no zone), English headers on a
Spanish account (a French account's tool reads the same English header, [4]).

| Part | Holds |
|---|---|
| Preamble (3 lines + blank) | name, patient id, period (`dd/mm/yyyy hh:mm:ss`), device `MiniMed 780G MMT-1886`, hardware / firmware, serial, software, date of birth, CGM `Instinct Go`, sensor firmware: **never read beyond the device and the period** |
| Section line | `-------;<device>;Pump\|Sensor;<serial>;-------` or `…;Aggregated Auto Insulin Data`; each followed by the same 54-column header (`Index;Date;Time;New Device Time;BG Source;BG Reading (mg/dL);…;Bolus Source;…;Sensor State`) |
| **Pump** (668 rows / 14 d) | each bolus = two rows with one `Bolus Number`: *Selected* only (programmed), then *Selected* + *Delivered*; `Bolus Type` Normal; `Bolus Source` `CLOSED_LOOP_BG_CORRECTION_AND_FOOD_BOLUS` (192 rows) / `CLOSED_LOOP_BG_CORRECTION` (2); 97 wizard rows (`BWZ Status` Delivered, `BWZ Carb Input (grams)`, estimates); 7 cancelled (`Bolus Cancellation Reason`); basal rates (150); `Suspend` (NORMAL_PUMPING / USER_SUSPEND / NEW_RESERVOIR_AND_SET / NEW_RESERVOIR), `Rewind`, `Prime Type` (cannula / tubing fill); meter BGs (`BG Source`); `Alert` (ALERT ON LOW, LOST SENSOR SIGNAL, URGENT LOW SENSOR GLUCOSE, …) |
| **Aggregated Auto Insulin Data** (14 rows) | automatic insulin as one total per day (`aggregatedCsvEnabled: true`): no microboluses, no auto corrections |
| **Sensor** (4290 rows) | `Sensor Glucose (mg/dL)` every 5 min (4189), `Event Marker` (57), `Sensor Exception` (44) |
| Order | rows are not strictly by time within a section (`Index` restarts per section and per export [4]) |

Other exports seen in public: `,` separated with the same `YYYY/MM/DD` dates and a `Sensor Calibration BG` column
instead of `System BG Check` (a US 780G, [1]); `(mmol/L)` headers on mmol accounts [1]; decimal commas suspected on EU
accounts but not seen [3]; `CLOSED_LOOP_AUTO_BASAL` / `CLOSED_LOOP_AUTO_BOLUS` rows when automatic insulin isn't
aggregated [5]; `m/d/yy` dates in pre-2014 exports [8]. Medtronic caps one CSV at 90 days [6]; the 780G site offers 7 /
14 / 30 days or a custom range [7]. Tidepool doesn't read the 780G at all [9]: no community bridge to copy.

**The report API** (the website, `carelink.minimed.eu`): `POST /patient/reports/generateReport` with a **bearer** (no
cookies) and `{clientTime, dailyDetailReportDays: [], patientId, reportFileFormat: "CSV", reportShow…: false (12 flags),
startDate, endDate, aggregatedCsvEnabled: true}` → `{uuid}` → `GET /patient/reports/reportStatus?uuid=` (poll; a tool
reads `{"status":"READY"}` [4]) → `GET /patient/reports/reportCsv?uuid=&dMInFileName=false`. Availability:
`GET /patient/reports/snapshotTimelinesRange` (`{start, end}` [2]). The bearer is the **website's** Auth0 client
(audience `personal.patient.ous` / `.nous` [3]), not the CareLink Connect client Sukrara holds
(`carepartner.patient.ous`, [49](49-minimed.md#carelink)); its access token lives ~50 min [4]. `patientId` is
`/patient/users/me`'s `id`, not `accountId` (a wrong pick gave 403 [3]). Another project's EU `generateReport` failed
with 400 / 403 for months [3]. A website sign-in did **not** sign the phone's Sukrara out (different client).

## Decisions

| # | Question | Options | Recommendation | Why |
|---|---|---|---|---|
| D1 | Which paths? | file · online · both | **Both: the file first (H1), online after X1 / X2 (H2)** | the file has no API risk and is what Medtronic offers every user; online saves her four steps but depends on an undocumented endpoint and a token we don't know is accepted |
| D2 | Online: which token? | **A** the MiniMed source's CareLink Connect session · **B** the website's client, a one-off sign-in · **C** none (file only) | **A if X1 passes; else B with the owner's OK (X2); else C** | A needs no new sign-in. B is a second Medtronic client: its id is public in the website's code, not in a published config ([49](49-minimed.md#carelink) "Identity" asks the owner). C is LibreView's answer |
| D3 | The one-session rule | sign in for the import · borrow the source's | **Borrow**: the import calls with `CareLinkAccount.session()` (its single-flight refresh, write-before-use), like Tidepool's `withAccount`. MiniMed without CareLink: the import's sign-in **is** *Add CareLink* (kept for the source). Another source: a one-off sign-in, revoked when the import ends. The note says what a sign-in ends | a second CareLink Connect sign-in ends the phone's session at once (E2, measured 2026-12-13); a refused call doesn't end anything, only a sign-in or a reused refresh token does |
| D4 | Period | 90 d · CareLink's whole history · the site's presets | **90 days** (`HistoryImport.RECENT`; since #302 for CareLink only: a file and Tidepool bring everything, "Everything everywhere" below), from `max(now − 90 d, availability start)`; online in **14-day windows** (7 requests, the site's own preset, ~450 KB each) until X5 says more fits | the phone keeps 90 days; older readings would be deleted again; years stay in CareLink |
| D5 | What's imported | everything · glucose · glucose + manual treatments | **Sensor glucose; manual boluses (delivered amount); the wizard's carbs; event markers per X3**. Not: automatic insulin (the aggregated section, `CLOSED_LOOP_AUTO_*`, any unknown `Bolus Source`), basal, suspends, rewinds, primes, meter BGs, alerts, ISIG, settings: counted as *what Sukrara doesn't keep* | D4 of [51](51-minimed-source.md#decisions): a logged rapid dose mutes highs for 60 min. An allow-list of manual sources, so an unknown one is left out, never guessed |
| D6 | How imported pump entries look | editable imported entries · read-only pump entries | **Read-only pump entries** (`via` `carelink` → *From your pump · read-only*) that are also **imported** (`importedFrom` `carelink`: never uploaded) | the same bolus looks the same whether the live channel or the import brought it; imported history never goes up anywhere |
| D7 | Time zone of pump-local times | the phone's zone · CareLink's anchor · the file's clock changes | **Anchor per device section**: (1) the offset (whole minutes) that lines the file's last day up with stored CareLink / notification readings, (2) else the live channel's current offset, (3) else the phone's zone at the export's end; then walk back through `New Device Time` rows (each moves the offset by its change: DST, travel, a reset clock) | the 780G's clock is set by hand; the zone name lies ([49](49-minimed.md#carelink)); identical times make the live and imported copies one |
| D8 | Imported first, live later (setup before *Add CareLink*) | live skips · live replaces · same ids | **A live pump entry replaces an imported `same()` one** (the import's copy deleted, the live one stored), and **the import gives the live id** (`carelink:<type>:<pump stamp>`) when the stamps match (X3) | today `CareLinkTreatments.store` checks ids only: the import's copy and the live one would both show. Readings already follow the rank rule (imported lowest) |
| D9 | *Boluses and meals from the pump* off | import them anyway · skip | **Skip them** (counted: *Boluses and meals from the pump are off*). On again un-hides every pump entry the switch hid, imported ones included | the switch is the person's word; pump entries can't be deleted by hand, so every deleted one was the switch's |
| D10 | Several files at once | one · several | **Several** (the picker's multiple selection; one tally, the period from each file's preamble) | if the site caps a range under 90 days (X5), three 30-day files are the way; costs one picker flag |
| D11 | Mac | an Import history page · *Bring back 31 days* on its CareLink rows · none | **None this round; an issue** | the Mac has no Import history; the wearer's Mac follows her phone (D8 of 51); a Mac alone on CareLink keeps 31 days: the issue reuses `contracts/history` |
| D12 | Storage | new table · new ids | **No database change**: `ImportSource.CareLink` (`carelink`) → readings `import-carelink`, rank *imported* | a schema bump wipes history (D7 of 51) |
| D13 | Where the fixtures live | `contracts/sources/carelink` · `contracts/export` · new | **`contracts/history/`** (new, Android's reader; README says why) + one rank row in `contracts/sources/dedup.json` (both apps) | the `sources` and `export` parity groups fail on a one-app reader |

## Design (Android)

**Import history** (Settings › Share with apps › Files › *Import history*). *From your accounts* gains **CareLink**:

| Source state | Row | Tap |
|---|---|---|
| online path available, MiniMed's CareLink signed in | *CareLink* · *Download the last 90 days from lucia_g* | starts the import |
| online, CareLink not signed in | *CareLink* · *Sign in to CareLink first* | the CareLink page / *Add CareLink* (Back returns); after it, the row above |
| file path only (C, or online refused) | *CareLink* · *CareLink gives your history as a file: download it there, then choose it here* | the steps dialog |

**Steps dialog** (LibreView's, with CareLink's own labels): *History from CareLink* · "1. Open CareLink and sign in.
2. Reports › Custom: from 14 Sep to today. 3. Data export (CSV), at the bottom. 4. Choose that file here." (the date
filled in: now − 90 d) · *Open CareLink* (the browser at the region's site, `carelink.minimed.eu` / `.com`) · *Choose the
file* · *Cancel*. Shown also as the fallback of every online failure that won't pass by itself.

**File** (*Choose a file*, now several at once): `HistoryCsv` tells the layouts apart (LibreView's *Glucose Data*, a
Sukrara export, **CareLink's** by its section line or `Index`+`Bolus Source` header) and hands CareLink's to
`CareLinkCsv`. *This isn't a glucose file* names CareLink's file too.

**Elsewhere**: setup's *Bring your history back* for MiniMed (source-aware, like LibreLinkUp's), and *Bring back 90
days* on Settings › Source › MiniMed's CareLink page (like Nightscout's), both opening Import history on the CareLink
row. Progress, *Stop*, done, stopped and failed are the existing card, with *Importing from CareLink…* and per window
steps.

**What maps to what** (`CareLinkCsv`):

| CSV | Sukrara | Rule |
|---|---|---|
| Sensor `Sensor Glucose (mg/dL)` / `(mmol/L)` | reading `import-carelink` | mmol × 18.0182 (`HistoryCsv`'s); `,` or `.` decimals; LO / HI per X3; an empty value or a `Sensor Exception` row is no reading |
| Pump rows of one `Bolus Number`, `Bolus Source` ∈ {`BOLUS_WIZARD`, `MANUAL`, `CLOSED_LOOP_FOOD_BOLUS`, `CLOSED_LOOP_BG_CORRECTION`, `CLOSED_LOOP_BG_CORRECTION_AND_FOOD_BOLUS`} (X3 completes the list), *Delivered* > 0 | rapid insulin, read-only, at the first row's time | square / dual: the delivered total; cancelled: what was delivered (the programmed dose isn't kept: D7 of 51) |
| Wizard row, `BWZ Status` Delivered, `BWZ Carb Input (grams)` > 0 | carbs, read-only | `(exchanges)`: skipped (country-dependent grams) |
| `Event Marker` | per X3: injection → rapid insulin, food → carbs, others → note | the person's own entries, not the pump's |
| Aggregated section, `CLOSED_LOOP_AUTO_*`, unknown sources, basal, suspend, rewind, prime, BG, alerts | — | counted as *what Sukrara doesn't keep* |
| `New Device Time` | — | D7's walk |
| Preamble | — | only the device and the period; name, birth date and serials are never read, kept or logged |

Ids: `HistoryImport.treatmentId(CareLink, "<kind>:<serial>:<pump stamp>")`, or the live id (D8). The file is read in
memory, never stored; the log says counts only.

**Online** (`CareLinkReports`, H2): `snapshotTimelinesRange` → the period → per 14-day window: `generateReport` →
`reportStatus` every 2 s up to 90 s → `reportCsv` → `CareLinkCsv` → THE import path (one transaction per window), 1 s
between windows, one window at a time, never while another runs. Host = the account's region (`baseUrlCareLink`'s
origin, checked against `*.minimed.eu` / `*.minimed.com`); https only; redirects not followed; 25 MB cap per CSV.

| Answer | What happens | Words (en) |
|---|---|---|
| 401 | one refresh through the source's session, the same request again; again 401 → *signed out* | *CareLink signed Sukrara out. Sign in again, then import again: what was added stays.* · *Sign in again* |
| 403 / 404 on `/patient/reports` (the token not accepted, the route gone) | the online row turns into the file row (kept per app version) | *CareLink doesn't let Sukrara download your history. Download it on CareLink's site and choose the file here.* · *Open CareLink* / *Choose a file* |
| 429 / 503 | `Retry-After` (30 s without, at most 2 min), three tries (Tidepool's) | — then *network* |
| 5xx, maintenance page, no answer | stop | *CareLink isn't answering (it may be under maintenance). What was added stays: import again later.* |
| `reportStatus` not ready in 90 s / FAILED | stop | *CareLink took too long to prepare your history. What was added stays: import again.* |
| CSV not readable | stop, *Report the problem* (layout only, as the file path) | the file path's words |
| no internet | stop | `UserErrors`' words |

**States and exits** (FEATURES draft): *No import yet* → the CareLink row (*Download…* / *Sign in to CareLink first* →
the CareLink page, Back returns / the steps dialog: *Open CareLink* (browser, Back returns) · *Choose the file* ·
*Cancel*). *Signing in for the import* (another source) → Medtronic's page → back: *Importing* / closed: nothing saved.
*Picking files* → the system picker (Back imports nothing). *Importing* → the card with *Stop*; leaving the page keeps it
running; the Share with apps row says *Importing…*. *Stopped* → *What was added stays…* + *OK*. *Imported* → counts
(added, already here, outside 90 days or the last 15 min, not kept: automatic insulin and pump events, boluses and meals
skipped by the switch) + *OK*. *Couldn't import* → the reason + its exit (*Sign in again*, *Open CareLink* / *Choose a
file*, *Report the problem*, *OK*). Setup's step → *Bring back 90 days from CareLink* / *Start empty* / Back. A one-off
sign-in is revoked at *Imported*, *Stopped* and *Couldn't import* alike. TalkBack reads the steps as a list, the card's
count as a polite live region, every exit as a button; nothing needs a notification.

**Motion, haptics**: the existing card (slides in, the bar advances per window, counts count up, snaps with *Remove
animations*), CONFIRM at the end, REJECT on failure; no new pattern (one per kind of action). No sound.

## Copy (en / es)

| Where | en | es |
|---|---|---|
| Intro | *…Bring back the last 90 days from where it already is…* (Tidepool, LibreView, **CareLink** or a file) | *…de Tidepool, LibreView, CareLink o un archivo…* |
| Row, online | *CareLink* · *Download the last 90 days from %1$s* | *CareLink* · *Descarga los últimos 90 días de %1$s* |
| Row, signed out | *Sign in to CareLink first* | *Primero inicia sesión en CareLink* |
| Row, file | *CareLink gives your history as a file: download it there, then choose it here* | *CareLink da tu historial como archivo: descárgalo allí y elígelo aquí* |
| Steps title | *History from CareLink* | *Historial de CareLink* |
| Steps | *1. Open CareLink and sign in.\n2. Reports › Custom: from %1$s to today.\n3. Data export (CSV), at the bottom.\n4. Choose that file here.* | *1. Abre CareLink e inicia sesión.\n2. Informes › Personalizado: del %1$s a hoy.\n3. Exportación de datos (CSV), abajo.\n4. Elige ese archivo aquí.* |
| Buttons | *Open CareLink* · *Choose the file* | *Abrir CareLink* · *Elegir el archivo* |
| One-off sign-in note | *A sign-in ends this login's other CareLink Connect sessions (the app, another Sukrara). Sukrara signs out when the import ends.* | *Iniciar sesión cierra las otras sesiones de CareLink Connect de este usuario (la app, otro Sukrara). Sukrara cierra la sesión al acabar.* |
| Running / done | *Importing from CareLink…* · *Imported from CareLink* | *Importando de CareLink…* · *Importado de CareLink* |
| Switch off | *Boluses and meals from the pump are off: %d left out* | *Los bolos y comidas de la bomba están desactivados: %d sin añadir* |
| Not kept | *%d automatic doses and pump events: Sukrara doesn't keep them* | *%d dosis automáticas y eventos de la bomba: Sukrara no los guarda* |
| Setup (MiniMed + CareLink) | *Your last 24 hours came with CareLink. For more, bring back 90 days from CareLink, where MiniMed Mobile uploads.* · *Bring back 90 days from CareLink* | *Tus últimas 24 horas llegaron con CareLink. Para más, recupera 90 días de CareLink, donde sube MiniMed Mobile.* · *Recuperar 90 días de CareLink* |
| Setup (notification only) | *MiniMed Mobile's notification brings what comes from now on. Bring back the last 90 days from CareLink, where MiniMed Mobile uploads.* | *La notificación de MiniMed Mobile trae lo que llegue a partir de ahora. Recupera los últimos 90 días de CareLink, donde sube MiniMed Mobile.* |
| Not a glucose file | *…Choose a Sukrara export, LibreView's Download glucose data file or CareLink's Data export (CSV).* | *…Elige una exportación de Sukrara, el archivo Descargar datos de glucosa de LibreView o la Exportación de datos (CSV) de CareLink.* |
| Footer | *…never goes to LibreView, Tidepool, Nightscout or Health Connect…* (unchanged: CareLink never gets anything) | — |

The steps use the site's own labels (Spanish measured; English *Reports* / *Data Export (CSV)* from Medtronic's guides
[6] [10]); X5 rechecks them.

## Engineering

| Piece | What |
|---|---|
| `contracts/history/` (new) | `README.md` (Android's readers; the Mac when it gets Import history, D11). `carelink-csv.json` + `generate.py` (`python3 -I`): **synthetic** exports (`Example;Alex`, serial `NG0000000X`) → expected readings, treatments, counts. Cases: the measured layout (BOM, `;`, CRLF, sections, preamble), the US `,` layout, mmol/L with `,` and `.`, unordered rows, bolus pairs by `Bolus Number`, cancelled, square / dual, every manual source, `CLOSED_LOOP_AUTO_*` and an unknown source left out, the aggregated section skipped, `(exchanges)` skipped, a `New Device Time` (DST forward, travel back), two pump sections with different clocks, the anchor by overlap / live offset / zone, event markers per X3, LO / HI per X3, a translated header (by position). `carelink-reports.json`: the request body, windows over 90 days and an availability start, status answers, outcomes (401 → refresh → signed out, 403, 404, 429, 503 with / without `Retry-After`, 5xx, timeout) |
| `contracts/sources/dedup.json` | `import-carelink` → `imported`; cases "CareLink over its imported copy", "the notification over imported CareLink" (both apps: `SourcesContractTest`, `SourcesTests`) |
| `contracts/treatments` (or `history/`) | the live-replaces-imported rule (D8) as cases |
| `:core:model` | `ImportSource.CareLink`; `HistoryImport` unchanged |
| `:integrations` `history/` | **`CareLinkCsv.kt`** (pure: sections, pairs, sources, anchor, walk), `HistoryCsv` dispatch, `HistoryImporter.launchFiles` (several) + `launchCareLink`, `ImportPage` (row, dialog, copy) |
| `:core:data` `carelink/` | **`CareLinkReports.kt`** (H2: the four calls over OkHttp, pure parse in `CareLinkParse`) |
| `:integrations` `minimed/` | `CareLinkTreatments`: D8 replace, D9 un-hide; a `CareLinkAccount` borrow for the import; for D2-B a `CareLinkWebSignIn` (WebView, non-persistent storage, https redirect caught, PKCE, access token only, never stored) |
| `:feature:sharing` | the MiniMed history step copy; `:feature:settings`: *Bring back 90 days* on the CareLink page |
| `tools/carelink-probe/fake.py` | `/patient/users/me`, `snapshotTimelinesRange`, `generateReport`, `reportStatus`, `reportCsv` (the synthetic export of `contracts/history`, its curve = the live fake's); knobs `reports=refused\|gone`, `status=slow\|failed`, `maintenance`, `window_max` |
| Checks | `allow.json` `network_ok` += `CareLinkReports.kt` (and the WebView sign-in for B); `strings` en + es; `header`; `states` (FEATURES); `qa.json` → Q23 / Q33; `fixtures` (each `generate.py`) |
| Tests | `CareLinkCsvTest` (fixtures), `HistoryImporterTest` (a CareLink file, several files, the online path over MockWebServer: windows, polling, every outcome, *Stop*), `CareLinkTreatmentsTest` (D8, D9), `CareLinkReportsTest`, `SourcesContractTest`; Mac `SourcesTests` (the rank row); `StringsParityTest`; the Import page golden with the CareLink row and dialog |
| Docs | FEATURES "Import history" (CareLink, States and exits) + "MiniMed as a source (Android)" (*Bring back 90 days*, setup); README (Import: CareLink); website `features.mdx` + `es/features.mdx` (*Import your history*: "From LibreView, Tidepool, CareLink or a CSV file"), `privacy.md` + es (the CSV read on the phone, never kept; the report call with the person's CareLink session); docs/49 "In Sukrara"; `changes/carelink-history.md` (android, `feature`); QA Q23 (+ CareLink) |

## Experiments (before H2; none may cost the phone its session)

| # | Question | How, safely | Decides |
|---|---|---|---|
| X1 | Do `/patient/users/me` and `/patient/reports/*` accept the **CareLink Connect client's** access token? | **Never a second sign-in with her login on that client while the phone holds its session, never the phone's token copied.** Either right after the 2026-12-18 17:00 CareLink release if it signs the phone out anyway, or at a time she agrees (costs her one *Sign in again* on the phone): `cl216.py` sign-in on the Mac → `users/me`, `supported`, `snapshotTimelinesRange`, a 1-day `generateReport` → status → CSV, **no refresh** → `revoke` → she signs in on the phone | D2 A |
| X2 | If X1 refuses: the website client: its id, audience, redirect, refresh token, token life; does a Sukrara sign-in on it end her browser's site session (expected), and not the phone's (measured: not) | the owner's Chrome with her login and consent, the network log read in place (Claude in Chrome), nothing saved; then a throwaway WebView catch on the emulator | D2 B, the note's words |
| X3 | Does the CSV line up with the live channel? | her real file + one `display/message` capture of the same day, compared in the scratchpad (never committed): the anchor offset, each manual `INSULIN` marker ↔ which bolus row (time to the second, delivered), each `MEAL` ↔ wizard carbs (and a cancelled bolus's meal), the full `Bolus Source` list, the 57 event markers' and 44 sensor exceptions' kinds, how LO / HI appear | D5, D7, D8 ids, the fixtures |
| X4 | `aggregatedCsvEnabled: false`: are automatic doses then rows? | one 1-day export each way (with X1 / X2) | the parser drops them either way; Sukrara asks `true` |
| X5 | The longest range one CSV takes (site and API), how far back her account goes, `reportStatus` answers, time per 14 days, 429s | the website in X2's session, then the API | D4 windows, D10, the steps' labels |
| X6 | Other layouts: an mmol/L account, a US account, another site language | community samples + whoever has one; the parser stays tolerant (by name, then position) | fixtures |

## Milestones

| # | What | Needs |
|---|---|---|
| H1 | **The file**: `contracts/history`, `CareLinkCsv`, several files, `ImportSource.CareLink`, the rank row (both apps), D8 / D9, the CareLink row as the file row + steps dialog, setup's MiniMed copy, docs, website, change file. Shippable alone | X3 (her file, offline) |
| H2 | **Online**: `CareLinkReports`, the borrow (A) or the one-off web sign-in (B), fake.py, failures, *Bring back 90 days* on the CareLink page | X1, X2, X5 |
| H3 | QA on her phone: import her 90 days by file and online, then the live channel for 24 h: no doubles on the graph, in the treatments list or on Nightscout | H1, H2 |

## Left out, and why

| Left out | Why |
|---|---|
| Automatic insulin (microboluses, auto corrections, daily totals) | D4 of 51 (it would mute highs all day); the insulin lane is #286 |
| Basal, suspends, rewinds, primes, alerts, settings, ISIG | Sukrara has no record for them; pump status is #287, pump alerts #288 |
| Meter BGs | as LibreView's finger-sticks: no record yet |
| More than 90 days online | CareLink's report API keeps 90 days (the row and tip say so); a CareLink file brings everything in it since #302 |
| The programmed dose of a stopped bolus (*2.1 of 4u*) on imported entries | no field (D7 of 51: no database change); the live channel keeps it 7 days |
| The Mac | no Import history there; the issue reuses `contracts/history` (D11) |
| Someone else's MiniMed (care partner) | Import history is the wearer's; the reports are the patient's |
| A name check of the file | LibreView's file has none either; the name is never read |
| Reading CareLink's PDF reports or the dashboard's `personalWebView` | the CSV has everything, in one layout |
| Catching the site's download inside a WebView (the person clicks, Sukrara takes the file) | the site builds the file with a script, `blob:` downloads need a JS bridge; the system browser + *Choose the file* is the same four steps without one |

## What the owner does

1. Ask the friend for X1's moment (the 2026-12-18 release, or one *Sign in again* on her phone at a time she picks).
2. X2 / X3 / X5 with her login in Chrome, about 15 min, values kept off the repo.
3. Decide D2-B (the website's client) if X1 refuses.
4. H3: she imports on her phone (or the owner, with her phone, as allowed).

## As built (H1 and the X1 probe, 2026-12-13)

**In Sukrara (Android, `next`)**: `CareLinkCsv` (`:integrations` `history/`) over `contracts/history/carelink-csv.json`
(10 synthetic cases, the scenario as the oracle); `ImportSource.CareLink` / `import-carelink` ranked *imported* on both
apps (`dedup.json` + 3 cases); several files at once (`OpenMultipleDocuments`, `HistoryImporter.importTexts`); the
*CareLink* row as the file row with the steps dialog (*Open CareLink* = `carelink.minimed.eu`, `.com` on a US / PR
phone); the tally's *automatic doses and pump events* and *pump switch off* lines; D8 / D9 in `CareLinkTreatments`;
setup's MiniMed history step; home's stored days re-read when an import adds something (it waited up to an hour: every
import source had that gap). The debug probe `CARELINK_REPORT --es from 2026-12-10 --es to 2026-12-12`
(`app/src/debug` `CareLinkReportProbe`): `CareLinkAccount.session()` (never a sign-in; no refresh of its own, never
`CareLinkAccount.call`, whose second 401 would mark the phone's account signed out), then `users/me`,
`snapshotTimelinesRange`, `generateReport` (the body above, `patientId` = `users/me`'s `id`), `reportStatus` every 2 s
up to 90 s, `reportCsv`; logs statuses, content types, sizes and section kinds only (`adb logcat -s
Sukrara.CareLinkProbe`). The seam for H2: `CareLink.postJson` + `Answer.contentType`, and `importTexts` takes the CSV
text whatever brought it.

**Changed from the plan, and why**:

| Plan | As built | Why |
|---|---|---|
| D8: the import gives the live id when the stamps match | pump entries are one bolus / meal within 5 min (`HistoryImport.SAME_PUMP_ENTRY_S`), either order | the marker's stamp text vs the CSV's isn't known until X3; her file has the delivered row up to 4 min after the programmed one, so ±2 min could double |
| D7 (2): the live channel's current offset | the pump clock of the channel's state (`clocks.anchors`, 26 h) that held at the export's newest row (`CareLinkCsv.liveOffset`; cases *the live channel's pump clock…* / *the phone's zone for an export that ends before…*) | first not used ((1) lines up whenever they overlap); 2026-12-14 on the emulator, with the fake's curve (it repeats every 3 h, so (1) never lines up) and the phone on UTC+2 against the pump's UTC+1, (3) put every imported bolus and meal an hour before its live copy: the same meal listed twice. Any day (1) can't line up and the pump's clock isn't the phone's zone does the same |
| Event markers per X3 | counted, not kept | X3 hasn't said which kinds are her own entries; her file has only *Start / End of the day* |
| The preamble's period | not read | each row has its time; nothing of the header block is read |
| Sensor exceptions in *what Sukrara doesn't keep* | one line with the pump events | one line, not two, for rows nobody acts on |
| Setup / CareLink page open Import history *on the CareLink row* | the page opens at its top; *Bring back 90 days* on the CareLink page waits for H2 | without the online path it would only open the same dialog |

**Her real export, once, locally** (counts only): 4985 lines; one pump; 4189 sensor readings, 97 manual boluses, 96
wizard carbs (one wizard row had 0 g), 391 pump rows and 101 sensor rows left out (44 sensor exceptions, 57 markers),
one `New Device Time` (+1 h). Anchored by the phone's zone (UTC+1, nothing stored overlapped). On the emulator: 3905
readings added, 284 "already here" (the file's own readings under 2 min apart: 140 under a minute), 193 entries as
*From your pump · read-only* at the pump's local times; the report showed the 14 days at once (after the reload fix).

**A clock change, read again (2026-12-13, #216 travel report)**: her export has one `New Device Time` (Dec 5,
10:39:52 → 11:39:53, +3601 s). Around it the Sensor section runs …10:22:17, then 11:27:18, 11:32:18, 11:37:18,
11:42:18…: the three readings of the minutes before the change were written after it (one batch), on the new clock,
seconds and all. D7's walk already keeps them for a change forward (they are past the old time); for a change **back**
it moved them an hour early (they sit below the new time). Now the rows a reading's step (≤ 330 s) below the new
clock's rows stay on it, and the old clock starts where the times jump up again
(`carelink-csv.json` "…set forward / back by hand, the readings just before written after it").

## As built (H2, the online import, 2026-12-13)

**X1 answered** (the friend's phone, its own CareLink Connect session, no sign-in): `users/me` 200 → `snapshotTimelinesRange`
200 → `generateReport` 200 → `reportStatus` `NOT_READY` then `READY` → `reportCsv` 200 `application/csv` (3 days: 103 847
chars, `;`, CRLF, **no BOM**), no 401, no refresh. So **D2 A**: the import borrows the MiniMed source's session; no
second client, no web sign-in (X2 not needed).

**In Sukrara (Android, `next`)**: `CareLinkReports` (`:core:data`: the five calls through `CareLink`, its capped GET
(25 MB), and the pure rules: body, windows, range, status, poll waits, what an answer means) and `CareLinkOnline`
(`:integrations` `history/`: the session borrow and each call's handling) over `contracts/history/carelink-reports.json`
(+ `generate.py`: 20 whole imports against a fake, every outcome); `HistoryImporter.importCareLink` (each window's CSV
through `CareLinkCsv` and THE import path, like a chosen file: dedup, read-only pump entries, D9's switch, never an
automatic dose); its place in the typed state file `carelink-import`; Import history's *CareLink* row as *Download the
last 90 days from …* / *Continue: N of M days done* / *Sign in to CareLink first* / the file's steps (`CareLinkAccess`);
the card's days, CareLink's first day, what it is doing or waiting on, counts that roll up; *Continue* / *Try again* /
*Sign in again* / *Open CareLink* + *Choose the file*; *Bring back 90 days* on the CareLink page; setup's *Bring back
90 days from CareLink* starts it when CareLink is signed in. `fake.py` serves `/patient/users/me` and the four report
routes (the CSV from `contracts/history`'s `synthetic_report`, the live payload's curve and boluses; knobs `reports`,
`status`, `history`). The X1 probe counts with `CareLinkCsv` now (its own counter read `1.00000` as no index: "0 rows").
Tests: `CareLinkReportsTest`, `CareLinkOnlineTest` (the contract's imports over MockWebServer, again = 0, *Stop* then
*Continue*, the process ending under it, a chosen file and a live reading first, the pump switch off).

**Changed from the plan, and why**:

| Plan | As built | Why |
|---|---|---|
| 401 → refresh → again 401 → *signed out* | a 401 after a refresh is a **refusal** (the file's steps); only a refresh CareLink refuses is *signed out* (the source's own state, written by `CareLinkAccount.session`) | a token the token endpoint just issued means the session is alive: marking it signed out would stop the person's live CareLink for a report route's answer |
| Windows in no stated order | **newest first**, each sharing its first day with the next one's last; a window keeps only what is older than what the newer ones stored | the newest days matter most if it stops; the shared day anchors an older window's pump clock (D7 (1)) by the readings the newer one stored |
| `reportStatus` every 2 s up to 90 s | 2 s, then each wait half again longer up to 8 s, 90 s in all (13 asks at most) | fewer asks while CareLink builds a 14-day report |
| No internet → stop | waits for the network up to 5 min (*Waiting for the internet…*), a lost answer asked again at most 3 times | a train tunnel shouldn't end a 7-window import |
| (not planned) | its place kept: *Stop*, a failure or the process ending keep the windows done; *Continue* asks only for the rest (7 days, then it starts over); after the process ended under it, it goes on by itself **once** (never a crash loop), then its card waits | the brief's resume; the windows done stay done |
| Another source: a one-off sign-in (D3) | not built: without MiniMed's own CareLink the row is the file's steps | never a sign-in for the import (the session's only owner is the source) |
| A care partner | the file's steps | the reports are the patient's |
| Pump events counted per window | a shared day's pump events count in both windows | the CSV's counts have no times to filter by; readings and entries are exact |

**What the real phone should show (H3)**: the row *Download the last 90 days from <her username>*; 7 windows (or
fewer, from CareLink's first day), each ~10–20 s; no refusal or wait in the diagnostic log (its `import carelink:` lines
say counts only); the live channel keeps working during and after; no doubles on the graph or in the
treatments list; *Download* again adds 0.

## Automatic (#299, 2026-12-13)

*The owner: "can't the import history from carelink be automated? we have the login credentials", then "it simply
happens automatically when data is missing or needed"; "same for libreview".*

**What Lucía sees now**: she signs in to CareLink in setup; *Reading received · 288 readings*; about 20 s later her
last 90 days start coming (CareLink's own days only), while she answers the alerts step. Setup's last step says *Your
history is coming back* (*Continue*). Home has her 7- and 30-day metrics a minute or two later, no tip. A reinstall, or
the phone off over a weekend while MiniMed Mobile kept uploading on another device, refills the same way: only the
missing days. CareLink in maintenance: it tries again in an hour; meanwhile home's *Bring back 90 days from CareLink*
is there if her metrics lack days. She taps *Stop* (on mobile data abroad): nothing starts by itself again until she
taps *Continue* (Import history, the CareLink page's row or home's tip).

| # | Question | Chosen | Why |
|---|---|---|---|
| A1 | When it starts | 20 s after each CareLink read that worked (the channel's newest reading moved), at most every 30 min by itself | a read proves the session (D3: never a sign-in) and stores the 24 h that anchor the pump clock (D7 (1)); no timer of its own: CareLink reads every 5 min anyway |
| A2 | What it asks for | the days of the last 90 whose part older than 24 h holds under 80 % of its 5-min stretches, from the oldest to the newest of them, through the online import (14-day windows, newest first, one at a time) | the live channel brings the last 24 h; 80 % lets a sensor's warm-up (≤ 2 h) pass; any source's readings count (a Libre history before the 780G isn't asked again) |
| A3 | Never twice | a day CareLink was asked for ≥ 2 h after it ended is *settled* with the 5-min stretches the phone then held; asked again only if the phone now holds fewer (the database emptied, another person) | days CareLink has nothing for (no sensor, before its first day) would otherwise be asked at every read |
| A4 | Failures | CareLink down or slow, no network, the app ending under it: again by itself after 1 h, 4 h, then daily; a refusal (403 / 404) keeps the file's steps until the next version; signed out: the source's own *Sign in again* | no loop, and a passing outage heals without the person |
| A5 | *Stop* | sticks: nothing by itself until the person brings history back by hand; their *Continue* / *Bring back 90 days* / the tip lifts it | the person's word wins (Complete flows: the way back is the same buttons) |
| A6 | How it shows | Import history's card (the same as a person's import), the CareLink page's *Bring back 90 days* row (*Missing days come back by themselves* / *Coming back now* / *Stopped: tap to continue* / *CareLink didn't finish: it tries again later*), Share with apps' *Importing…*; nothing on home while it runs | quiet next to glucose and alerts; on home the result is the metrics appearing |
| A7 | Home's tip, the buttons | the CareLink tip only while the fill can't (stopped, retrying, signed out, refused); the buttons stay as the person's own ask | the fallback the owner asked for |
| A8 | Setup | MiniMed with your own CareLink: *Your history is coming back* + *Continue* (no *Start empty*) | nothing to choose; *Stop* is the exit |
| A9 | Whose | your glucose and your own (patient) CareLink only; another CareLink login starts the memory over | a care partner's reports aren't theirs (the H2 rule) |
| A10 | A span the live read left out (2026-12-13 field report) | when the live channel couldn't tell two pump clocks apart (a fresh sign-in after the pump was set by hand while CareLink keeps the old stamps, [51 Clocks](51-minimed-source.md#clocks-travel-and-a-pump-clock-set-by-hand)), the part of a day before its `ambiguousUntil` is looked at too (`fill.json` `liveFrom`): today is asked, the ask reaching today; a day asked under 2 h ago waits (`retryOpenHours`: today never settles) | the live 24 h rule never looked at that span: her 00:00–15:30 stayed empty |
| A11 | Placing a report after a clock change | for 26 h after such a span, a pump is placed only by the readings stored (D7 (1)), never by the phone's zone: a report that doesn't reach them yet is left out and its days stay unsettled (asked again after 2 h); its `New Device Time` row places the hours before the change | the zone is the phone's, not the pump's: before the change the pump was on another clock; a report lags the live readings (her export at 15:57 reached 05:42 pump time) |

**In Sukrara (Android, `next`)**: `HistoryFill` (`:integrations` `history/`, pure: missing, settled, due, the back-off,
`FillStatus`), `FillMemory` in the `carelink-import` state file, `HistoryImporter.fillCareLink` (and `importCareLink`
for a span; days settled per window and at the end; *Stop* sets `off`; the person's `launchCareLink` clears it),
`HistoryImportStore.slotsPerHour` (one grouped Room query), `IntegrationsModule`'s trigger and `careLinkFill`, the
CareLink row's summaries, home's `historyPlace` gated on `FillStatus.needsHand`, setup's `careLinkHistory` step. Tests:
`HistoryFillTest`, `CareLinkOnlineTest` (first read fills 89 days then asks nothing; a 3-day gap asks one window; a stop
sticks then *Continue*; a 500 backs off an hour; another login). Emulator walk against `fake.py` (setup, Stop, a
failure and the tip).

**Discarded, and why**:

| Left out | Why |
|---|---|
| Only at the first connection | the owner: whenever data is missing (a reinstall, a gap, a database an update emptied) |
| A banner or notification while it runs | it steals attention from glucose and alerts for a minute's work; the card and the CareLink row say it |
| A switch to turn it off | it acts once per gap; *Stop* that sticks is the off, a switch more is clutter |
| *Start empty* for your own CareLink | nothing to decide; *Stop* in Import history is the exit |
| Home's graph re-read after each window | home re-reads when the import ends (1–3 min); per window is 7 reloads of 90 days for little |
| Settling a day by "asked once" | an emptied database would never refill; the held count tells |

**LibreView: no automatic way** (research 2026-12-13). The login Sukrara holds (LibreLinkUp's, and the app API's for the
upload) reaches no history: LibreLinkUp gives a follower 12 h and gets `ProductMismatch` on the website's routes (45b);
the app API only uploads ([Juggluco's calls](https://github.com/j-kaltes/Juggluco/blob/81f59687334771a44a6e348994f95f0065a671b5/Common/src/mobile/java/tk/glucodata/Libreview.java#L258-L503)).
The one full source online is the website's Daily Log (`POST /reports`; libre-desktop asks 90 days in one request
[12]), behind the website's own login, which asks some accounts (the owner's) for an SMS or email code [13];
*Download glucose data* is behind reCAPTCHA (a library pays a solving service [14]). Abbott's Patient Terms forbid
"accessing LibreView through any automated means, such as scripts or web crawlers" [15]; the Daily Log gives
treatments as hourly sums; Junction, the one commercial reader, no longer takes new patient logins [16]; the Libre
Data Sharing API is for partners Abbott authorises [17]. So nothing automatic: the person downloads, Sukrara does
the rest ([LibreView in Sukrara](#libreview-in-sukrara-299-2026-12-13)).

**Nightscout: the same pattern, built on both apps** (the owner: "yes … on both Android and the Mac, in the same
change"). The rule is shared: `contracts/history/fill.json` (rules, missing / due / settle / status cases), Android's
`HistoryFill` and the Mac's `HistoryFill` (SukraraCore) pass it, parity group `history-fill`. The source itself reads
back (no import: the site's readings rank *online*), after its live read, page by page (1000 entries, newest first,
`find[date][$lt]`), stoppable between pages; the days it asked settle when it ends; the memory sits in the source's own
state (`nightscout-source` / the Mac's `nightscout/state.json`), keyed by the site (another site starts over).
Android: your own site only; *Bring back 90 days* shows the state and stops a running read-back; home's tip only when
it can't; home re-reads its older days 3 s after a read-back brought readings; setup's *Your history is coming back*
replaces *Bring back 90 days from Nightscout* / *From a file or Tidepool instead* / *Start empty*. Mac: its 90-day
store (31 days until the 90-day report, 2026-12-13), a *History* row (*Bring Back 90 Days* / *Stop*, the same four states), the panel's history read again when a
read-back ends. Tests: `NightscoutSourceTest` (a 3-day gap asks one range; someone else's site nothing; a stop sticks
then *Bring back 90 days*; a 500 backs off, the glucose live), Mac `NightscoutSourceTests` (an empty Mac fills 30 days
then asks nothing; stop; failure). Walked: Android against a throwaway synthetic site on loopback, Mac snapshots
`settings-source-nightscout-fill-*`.

| Left out (Nightscout) | Why |
|---|---|
| The fill for someone else's site on the Mac | the Mac never asks whose glucose (`source.person` is Android's, the owner's 2026-11-18 decision); its store is per site, so nothing mixes |
| A separate card or page for the read-back | it takes seconds (90 days ≈ 26 pages); the row says it and stops it |
| Treatments in the read-back | the source syncs the last 24 h of treatments both ways; older ones are the site's log, not missing readings |
| *From a file or Tidepool instead* on setup's step | Import history stays in Settings; the step only says what happens |

**What others do**: xDrip+'s followers backfill a day at most (Nightscout follower, a fresh install's first fetch
[18]; Dexcom Share's 24-hour backfill [19]); Nightscout's CareLink plugin sends the latest values only [20]; none
reads CareLink's 90 days. Abbott's apps after a reinstall leave earlier sensors on LibreView [21], while the new
*Libre* app brings the person's data over from the cloud by itself [22]: the pattern this follows for CareLink.

## LibreView in Sukrara (#299, 2026-12-13)

*The owner: "try it. we may not fully automate it (so we are compliant) but make it as easy as possible to the user
and automate most of the process".*

**What Ana sees now** (LibreLinkUp, her own Libre 3): setup's last step *Bring back 90 days from LibreView* opens
LibreView's own site inside Sukrara under one line, *Sign in as ana@example.com, then tap Download glucose data. The
file comes straight into Sukrara.* Her password manager fills the sign-in; LibreView may send a code; Glucose History
› *Download glucose data*; the captcha; *Download*. The page closes by itself, *Importing LibreView's file…* counts up,
*Imported LibreView's file · Added 8,591 readings and 180 treatments*. No Downloads folder, no picker, no second app.
Home's tip and Import history's *LibreView* row open the same page.

**What stays hers, and why**: her sign-in and the code (LibreView's website login, not the one Sukrara holds [13]),
the captcha (v2 checkbox with picture prompts [23]; solving it is a service the Terms rule out [14, 15]) and the tap
that asks for the export (the export is a job LibreView runs for the signed-in person [23]). Sukrara never fills a
field, clicks, solves, stores the website password or sends her data anywhere new: Abbott's Privacy Notice names this
export as the person's own way to move their data [26], and GDPR Art. 20 gives that right [27].

**What LibreView's download is** (desk research; signed out only, nothing measured on a real account): the country
picker (`/chooseCountryLanguage`), email + password, for some accounts a code (`twoFactor-step1/2`) [24]; *Download
glucose data* on Glucose History; reCAPTCHA v2; `POST {api}/export` with `{type: "glucose", captchaResponse}` and no
range [25] starts a job whose channel ends in a file URL fetched with no auth (a pre-signed link) [23]; the file
`Name_glucose_DD-MM-YYYY.csv`, `Glucose Data` header row, columns in the account's language (THE reader, `FileDates`).
How the site hands the file over was a guess here (a link or a `blob:`, both taken); read from its code since:
[LibreView's real download](#libreviews-real-download-299-2026-12-13) (always a `blob:`).

| # | Question | Chosen | Why |
|---|---|---|---|
| L1 | Where the person downloads | LibreView's own https site in a WebView inside Sukrara (`LibreViewDownloadActivity`): close (X), *Open in your browser*, one guide line, a progress bar while a page loads | only a page Sukrara holds can hand the file back: a Custom Tab's or Auth Tab's downloads stay in the browser [28, 29], and another app's file in Downloads is out of reach without the picker [30] |
| L2 | How the file is taken | `DownloadListener`: a `blob:` of the page's own origin is read back by the page itself (an async `fetch`, after the download started; never before: no script on the page otherwise), in 1 M-character parts, ≤ 64 M; anything else is refused. *Changed after the owner's first real try:* [LibreView's real download](#libreviews-real-download-299-2026-12-13) | LibreView's site always makes the file itself; the bytes a browser would save |
| L3 | Before closing | the text must be in LibreView's glucose layout (its column row, `HistoryCsv.recognized`); else the line says *That isn't your glucose data. Tap Download glucose data on Glucose History.* and the page stays | a PDF report or the wrong button must not cost a new sign-in |
| L4 | Handing over | the text in this app's cache (`libreview-download.csv`), read and deleted by Import history, which imports it at once through THE import path (never twice) | an Intent can't carry 1–3 MB; the page can rotate or pause without losing the captcha (it handles its configuration changes) |
| L5 | What is kept | nothing: the WebView's cookies, storage, form data and cache are cleared when the page opens and when it closes | no LibreView session or form outlives the import |
| L6 | Rendering | Chrome's: wide viewport, pinch zoom, the captcha frame's third-party cookies, `MATCH_PARENT` layout params | LibreView's pages are made for computers [32]; inside `AndroidView` the default wrap-content height made the site's `100vh` 0 px (its card cut to 50 px, measured on the emulator) |
| L7 | Failures | the download didn't come (a revoked or gone `blob:`, a download that isn't the page's own file) → *The file didn't come through. Tap Download glucose data again.* with *Open in your browser*; LibreView didn't load → *Try again*; *Open in your browser* at any time → LibreView in the browser and, back in Import history, the file's steps (*Open LibreView* / *Choose the file* / *Cancel*) | every state has a way out; the browser and the picker always work |
| L8 | Who | the wearer (Import history's rule); home's tip and setup's step for LibreLinkUp as before; the email in the line is the app's LibreView account (the upload's), none when signed out | a LibreLinkUp login is often another account than the Libre app's |

**In Sukrara (Android, `next`)**: `LibreViewWeb` (pure: which pages load, which downloads are taken, the read-back
scripts, the log line), `LibreViewDownloadActivity` (the page, its strip, the blob read, the cache hand-over),
`HistoryCsv.recognized`, `ImportPage` (the row opens the page; `Caught` imports, `Browser` shows the file's steps),
`ImportLibreViewRoute` (home's tip, setup's LibreLinkUp step: the page at once), the debug `LIBREVIEW_WEB` command and
`tools/librelinkup-probe/fake.py`'s `/web/` (a synthetic page with the person's steps and LibreView's own download chain;
`web=libreview|revoked|pdf`). Tests: `LibreViewWebTest`, `LibreViewDownloadTest`. Emulator walk against the fake (8,591
readings and 180 treatments on a fresh install, 0 the second time; the failure line, *That isn't your glucose data*,
*Open in your browser*: the steps; the walk against LibreView's real chain is in the next section) and LibreView's
public country page (signed out) rendering as in Chrome.

The line above the page stays while the keyboard is up, except in a low window (landscape): folding it moved the page
under the focused field and left the password manager's list behind (#315, [51](51-minimed-source.md) "Password managers").

**Discarded, and why**:

| Left out | Why |
|---|---|
| Filling the email (or the password Sukrara holds for the upload) into LibreView's form | a script on Abbott's page (Terms §2 "may not modify", §5 automated means [15]); the person's password manager fills a WebView through Android's autofill [33] |
| Opening Glucose History by itself after the sign-in | a navigation in the person's session they didn't ask for; LibreView lands there |
| Keeping blobs alive with a script injected at page start | it changes how Abbott's page behaves; not needed either: LibreView's code never revokes its URL (below) |
| A Custom Tab or the Auth Tab (as CareLink's sign-in) | neither hands a downloaded file back [28, 29]; the person's own browser stays as the way out |
| *Open with Sukrara* for `.csv` (Chrome's *Open* sends `ACTION_VIEW` with the file [34]) | Sukrara in every CSV's chooser and a second import entry point; the page already takes the file. **Added since** (the owner's choice: [Open with Sukrara](#open-with-sukrara-299-2026-12-13)) |
| Watching Downloads for a new CSV | not possible without the picker since Android 10 [30] |
| Tidepool's Abbott connection as the way in | US only, a HIPAA step, backfill depth unknown [35]; Tidepool's row already imports what reaches it |
| A notification or a banner when the file arrives | the page closes onto Import history's card: the person is already looking |

**What others do**: none takes LibreView's download; each reads a file the person downloaded and chose (or uploaded),
or follows LibreLinkUp's last hours instead [36]. Tidepool's Abbott connection is the one automatic way, US only [35].

**Still the owner's to check**: their own LibreView download on their phone. The first try (2026-12-13) said *The file
didn't come through*: the cause and the fix are in [LibreView's real download](#libreviews-real-download-299-2026-12-13). Google calls reCAPTCHA in a WebView
"not recommended" [23]: more picture rounds than in Chrome are possible (no Google cookies there).

## LibreView's real download (#299, 2026-12-13)

*The owner's first real try on their phone: "the file didn't come through". The release build logged nothing and the
page is FLAG_SECURE, so the answer came from LibreView's own front end: the bundles www.libreview.com serves a
signed-out visitor (3.28.0.41), read on 2026-12-13 without signing in [40].*

**What *Download glucose data* does** (`360.3f37507c5a9b21429ae0.js` unless named):
1. Glucose History's button publishes `user:glucose:downloadRequest`, which opens `ExportDataModal`
   (`401.384ff1bb6373976eed4b.js`); its *Download* asks `user:glucose:download`.
2. That is one **POST**, `url: r.qb.lslApi+"export", data: {type:"glucose"}`. The captcha's token is no longer in the
   body: an axios interceptor adds it as a `Captcha-Token` header on the URLs that LibreView's config protects
   (`captchaTypes.js`: `"turnstile"` or `"smartCaptcha"`).
3. The answer's `data.url` opens a long-polled hub (`hub:create`). Its `user:glucose:client:update` messages count
   `currentStep/totalSteps`. The one that carries a `url` publishes `download:requestFromUrl` with
   `{contentType:"text/csv", url, filename:"<First><Last>_glucose_<date>.csv"}`.
4. `download:requestFromUrl` **GETs the file into the page**: `Object(n.a)(e.url,{method:"GET",responseType:"blob",
   headers:t})` (axios, so an async XHR with the account's headers). It then wraps the bytes in a Blob:
   `new Blob([t.data],{type:e.contentType||"application/pdf"})`.
5. The save (`ye`) checks `window.navigator.msSaveOrOpenBlob` first (old IE and Edge only, absent in a WebView). Otherwise
   it runs `createObjectURL(e)`, then `i.download=…, i.href=a, document.body.appendChild(i), i.click(),
   document.body.removeChild(i)`. Last comes `setTimeout(function(){window.URL.revokeObjectURL(e)},100)`, where `e` is
   the **Blob, not its URL**. A string that isn't an object URL revokes nothing [41], so the `blob:` URL lives as long
   as the page does.
6. There is no `window.open`, no new tab, no frame (the dialog's only `target:"_blank"` is its support link) and no POST
   for the file. Reports (PDF) take the same path.

**Why Sukrara missed it**: the `DownloadListener` got `blob:https://www.libreview.com/<uuid>`, as built. Sukrara then
read the blob back with a **synchronous** XHR. Every LibreView page is served with `Permissions-Policy: geolocation=(),
midi=(), sync-xhr=(), …`, and Chromium refuses a synchronous XHR on such a page ("Synchronous requests are disabled by
permissions policy", `XMLHttpRequest::InitSend` [42]). The read failed, so the page showed *The file didn't come
through*. The emulator reproduces it exactly: the fake's `/web/` now runs steps 2–5 under LibreView's header. The
build before this fix logs that console line and shows the failure line. The fake had served no such header, which is
why the synthetic page had passed.

**The fix, weighed** (every LibreView action stays the person's; nothing is filled, clicked or solved):

| Option | Verdict |
|---|---|
| `WebChromeClient.onCreateWindow` | nothing to catch: LibreView opens no window (6) |
| A download on another frame | none: the anchor is on the main page's body, the blob of the page's origin (5) |
| A `DownloadListener` URL that needs a POST | none: the POST starts a job (2); the file is a GET the page makes itself with the session's headers (4). Repeating it from Sukrara would be a request of its own with the person's session |
| The WebView's own `a[download]` handling | Android WebView saves nothing: it hands the app the URL ([31]), here a `blob:` whose bytes stay in the page |
| `shouldInterceptRequest` on the file's GET | the app can only answer a request, not watch its response: Sukrara would make the request itself, with the session |
| `addDocumentStartJavaScript` (wrap `createObjectURL`, keep blobs) | changes how Abbott's page runs before the person does anything, and isn't needed: the URL is never revoked (5) |
| `WebMessageListener` to carry the text back | an object injected into every LibreView document from the start, visible to all its scripts, third-party ones included; the poll below needs nothing on the page before the download [43] |
| **After the download, the page reads its own blob with an async `fetch`; Sukrara takes the text in parts** | **chosen**: the same bytes the browser would save, read in memory (a `blob:` fetch leaves the phone never), only after the person's tap, and nothing changes in what the person sees or does. Terms §2 forbid modifying the site [15]; this modifies nothing |

**As built** (`LibreViewWeb`, `LibreViewDownloadActivity`): the download must be a `blob:` of the page's own origin
(`pageBlob`); anything else (a link, a `data:` link, another frame's blob) is refused with the failure line. Those
paths were guesses, and LibreView has none (no backwards compatibility: removed, with the OkHttp fetch). `readScript`
starts `fetch(blob)` → `text()` under a random `window` key. `pollScript` hands back *wait*, an error name, or 1 M
characters from an offset, every 100 ms, for 60 s at most (`evaluateJavascript` doesn't await a Promise [44]).
`dropScript` deletes the key once the text is taken or the read is given up. The checks after it are unchanged: the
glucose layout, the cache hand-over, the import.

**Diagnostics, release builds too**: one `Log.i` line per download, tag `Sukrara.LibreViewWeb`. It holds the URL's
scheme and host, the type the page gave, the outcome and a size or a browser error name, never the URL's path or
query, the file, a cookie or the account. Examples: `download scheme=blob host=www.libreview.com type=text/csv
outcome=caught chars=816668`. The outcomes: `caught`, `not-glucose`, `unread <reason>` (e.g. `TypeError`: revoked;
`timeout`), `refused`, `not-kept`, `busy`. Read with `adb logcat -s Sukrara.LibreViewWeb`.

**Measured on the emulator** (`medium_phone`, the debug build, the fake's `/web/` with LibreView's header and chain;
`webfile=synthetic`):

| Mode | Result |
|---|---|
| before the fix, `libreview` | *The file didn't come through*; console: "Permissions policy violation: Synchronous requests are disabled by permissions policy." |
| `libreview` | `outcome=caught chars=816668`; imported |
| `libreview` with a 4 MB synthetic file | `outcome=caught chars=4081460` (5 parts); imported |
| `revoked` (the URL revoked at once) | `outcome=unread TypeError`; *The file didn't come through* with *Open in your browser* |
| `pdf` | `outcome=not-glucose chars=21`; *That isn't your glucose data* |

**Left open**: if Abbott fixes its revoke to pass the URL, the read races a 100 ms timer. The log would then say
`unread TypeError`, and *Open in your browser* with *Open with Sukrara* still brings the file in. Turnstile in a
WebView is the owner's to see on the real site.

## A whole history at once (#299, 2026-12-13)

*The owner's second real try (after c32c91297): `outcome=caught chars=34269561`. "when the download started the ui was
laggy and froze for some seconds, and when ended didnt show any success banner/tooltip/screen". Logcat: `Choreographer:
Skipped 454 frames` (about 7.5 s) at the catch. Then the page closed onto home, not onto Import history's card.*

**What went wrong.** LibreView's file holds the account's whole history (34 MB, years), not 90 days. Every step held
it whole:
- **On the main thread**: each 1 M-character part was decoded as JSON, then joined into a 34 M-character
  `StringBuilder` (68 MB as UTF-16) and copied by `toString()`. That is the freeze.
- **In the cache**: the text was written to the cache, then read back whole by Import history.
- **In THE reader**: `HistoryCsv.parse` split every row of those years into cells, about 380,000 rows × 19 strings. That
  is hundreds of MB on a heap that has about 256–512 MB.

**Likely cause of the landing on home**: the process ran out of memory during the import, and Android started Sukrara
again on home. Every entry point already lands on Import history (its route opens the page, and the page's answer
comes back to it), and the emulator walk below shows that. Not confirmed: no `FATAL`/`OutOfMemoryError` line was
seen.

**How to tell whether that import stored anything** (no values needed):
- Settings › Advanced › Log. The importer writes `integrations import file (libreview, 1): N readings, M entries,
  K here` only when it finished storing. An `import: …` line names an error. No line means it never finished.
- Home's *Glucose report* (30 days). Coverage near 100 %, and no *Bring back 90 days from LibreView* tip, mean the
  days are there.
- Importing again with this build. The card's *… were already here* counts what the first try stored.

**Changed**:

| # | What | How |
|---|---|---|
| W1 | Never held whole | `HistoryTrim` takes the file as it streams in. It keeps the first line and the column row, then each row that may fall in the last 90 days (+ 2 days for zones), in the file's order. A date stays if it fits the window under *any* order (DMY / MDY / YMD); a date it can't read stays. THE reader then picks the order and cuts the exact window, as before. Rows are found by line breaks outside quotes, so a multi-line note stays whole. Quote-free rows are split by the separator and their date's three numbers read without a regex. Other layouts pass through whole (CareLink's, at most 64 M characters). On the owner-sized synthetic file (36.4 MB, 11 years): 1.08 M characters kept, 381,808 rows left out |
| W2 | Off the main thread | The main thread only asks the page for parts and receives its answers. Each part is decoded and cut on `Dispatchers.Default` while the next is asked for (a `Channel`, at most 2 ahead). Whether to stop is decided without decoding (`LibreViewWeb.waiting` / `full`). Limits: 256 M characters in, 5 min |
| W3 | Progress | The strip says *Bringing your file in…* with a bar and *9.4 MB of 36 MB* (Android's short file sizes); an indeterminate bar while the page reads its own blob |
| W4 | Chosen files too | *Choose a file* and *Open with Sukrara* read through the same cut (`HistoryTrim.read`: UTF-16 with its mark, else UTF-8), so the browser fallback with the same 34 MB file never holds it either |
| W5 | Left out, counted | The cut's rows go into the card's *… older than 90 days or from the last 15 minutes left out* (`importTexts(…, leftOut)`) |
| W6 | Findable afterwards | Import history keeps the last import (typed state file `history-import-last`: source, outcome, end time, counts; never a value). After *OK*, or after the app restarts, a *Last import* section shows the same title, its date and time, and the counts |
| W7 | A lost answer | If the page caught a file but Import history never got the answer (a recreated screen), Import history imports it when it next opens, within 30 min |
| W8 | Logcat | A second `Sukrara.LibreViewWeb` line when the import ends: `import outcome=done added=8772 readings=8592 treatments=180 already=43 left-out=384651 skipped=0` (failed: `why=<kind>`); the download line adds `kept=` and `left-out=` |

**Measured on the emulator** (`medium_phone`, debug build, the fake's `web=libreview webyears=11`: 36,428,197 characters):
- From the file's GET in the page to the catch: about 9 s. The first build of this fix took 15 s, without the
  pipeline and the fast row split.
- The import afterwards took 1.3 s.
- No `Choreographer` skip during the read. The bar moved throughout, and gfxinfo's 99th percentile frame was 105 ms.
- All three entry points closed onto Import history's card: *Imported LibreView's file · Added 8592 readings and 180
  treatments · 43 were already here · 384651 older than 90 days… left out*. The entry points: Import history's
  *LibreView* row, setup's *Bring back 90 days from LibreView* (a fresh LibreLinkUp setup), and home's tip *Bring back*.
- After *OK*, and after a force stop, *Last import* showed the same.
- Tests: `HistoryTrimTest` (it keeps exactly what THE reader reads in the window, at any part size, with quotes, the
  three orders, ISO rows, other layouts, too big, the encodings), `HistoryImporterTest` (left out counted, the last
  import kept and handed back), `LibreViewDownloadTest` (the hand-over with its count; a lost answer imported when
  Import history opens; *Last import* after *OK*), `LibreViewWebTest` (the import line, `waiting` / `full`).

**Confirmed on the owner's phone** (2026-12-14): `outcome=caught chars=34271522 kept=3261692 left-out=316935`, then
`import outcome=done added=8008 readings=7933 treatments=75 already=17746`. There was no freeze and the bar showed. The
owner's nit: a few seconds pass after LibreView's dialog closes before the bar appears. In that time LibreView's server
builds the export and the page fetches it into itself, and Sukrara sees nothing until the download. Now, from the
page's export request until the download, the strip says *LibreView is preparing your file…* with a moving bar.
- **Seen, not changed.** `WebViewClient.shouldInterceptRequest` looks at each request and answers none (null), so the
  request goes ahead unchanged. A `POST` whose path ends in `/export` on LibreView's hosts (`*.libreview.io`,
  `*.libreview.com`, https) or the debug fake counts (`LibreViewWeb.exportRequest`). Its preflight and every other
  request don't. No script, and nothing on the page changes.
- **Leaving it.** With no download within 2 min, the guide line is back. Close (X) as always.
- **The fake.** `websteps` sets how many hub steps the fake sends: 20 shows the line for about 8 s on the emulator.

**Left out**:

| Left out | Why |
|---|---|
| Cutting the rows in the page's script | the date rules would be a second reader, written into Abbott's page; the page only hands its file back |
| Showing the result on home instead | every entry point already lands on Import history's card (one place for an import's progress and result); *Last import* keeps it findable |
| A foreground service for the read | the read lasts seconds with the page in front; the import already runs in the app's scope |

## Everything everywhere (#302, 2026-12-14)

*The owner, after the history became kept with no time limit: "Everything everywhere". W1, W4 and W5 above are
replaced: nothing is cut any more.*

| # | What | How |
|---|---|---|
| E1 | The whole file, never held | `HistorySpool` writes the file to this app's cache as it comes (LibreView's page: each part as it arrives, on `Dispatchers.IO`; a chosen or opened file: copied, UTF-16 with its mark or UTF-8). Its first 64 K characters tell LibreView's layout. Limit: 256 M characters. The import deletes it when it ends (`ImportText.delete`) |
| E2 | Two passes, a record at a time | `HistoryCsv.scan`: the column row in the first 12 records, then each row's date into `FileDates.Vote` (per order: does every date fit, the first that doesn't, steps against the file's direction, dates ahead of now, the newest), the same choice THE reader made over a whole file. A refusal (not glucose data, unknown dates) comes before anything is added. `HistoryCsv.Rows`: the rows into readings and entries, 5,000 records per step on the IO dispatcher. `HistoryCsv.parse` is the same two passes over a string |
| E3 | Stored as it comes | readings in a bucket per epoch week, stored a week per transaction once 20,000 wait and at the end; entries (a few thousand over years) at the end, a note joined to its dose (`mergeNotes`); *Stop* stores what was read, its entries too. Readings of the last 15 minutes and entries in the future are left out (counted: *… from the last 15 minutes or later left out*) |
| E4 | Progress | the card's bar runs through both passes (kilo-characters read, twice), the readings count up per step |
| E5 | CareLink's file | read whole as before (at most its 90 days, 64 M characters), everything in it stored |
| E6 | Tidepool | 4 weeks per request, newest first, back until 13 requests in a row hold nothing (a year: the account's start) or 2005; each stored as it comes; the notes of all of it at the end. The card: a moving bar and *Back to 22 Sep 2025* |
| E7 | Nightscout (both apps) | *Bring back your history*: everything the site has, newest first, a page of 1000 at most every second (`PAGE_PAUSE`, Mac `pagePause`) until a short page; the row says *Bringing back readings: back to …*. The automatic fill keeps its 90-day look-back: it never asks for older days by itself, and only the last 90 days settle (its memory never lists years) |
| E8 | CareLink online | unchanged, 90 days: its report API keeps 90 days. The row says *Download the last 90 days from …: all CareLink keeps*, home's tip stays *Bring back 90 days from CareLink* |

**Measured on the emulator** (`medium_phone`, Android 16, a debug build; a LibreView-shaped file of a Libre 3, a
historic reading every 5 minutes with scans, doses, meals and notes, opened with Sukrara from Downloads):

| File | Rows | Import | App's Java heap, start → peak | PSS peak |
|---|---|---|---|---|
| 3 years, 31.1 MB | 325,375 | 32 s: 314,491 readings, 7,822 entries, 3,062 already here | 29 → 66 MB | 245 MB |
| The same again | | 28 s: 0 added, 325,375 already here | | |
| 10 years, 103.8 MB | 1,084,576 | 109 s: 1,050,247 readings, 26,072 entries | 21 → 94 MB | 293 MB |

The spool was gone after each. Scrolling Import history during the second import: frames p50 38 ms, p90 69 ms, p99 121 ms
(gfxinfo), against 42 / 69 / 105 ms scrolling the same page with no import (an emulator drawing in software): the page
stays as responsive as it is.

**Left out**:

| Left out | Why |
|---|---|
| A foreground service for a long import | it runs in the app's scope like every import; a process the system ends keeps what was stored, and importing again adds only the rest |
| Storing entries as they come | a note row joins its dose by device and minute, anywhere in the file; the entries are a few thousand, held until the end (and on *Stop*) |
| The automatic fill reaching back further | the owner: "should not re-ask years on every run"; years come back by the person's ask, once |
| Asking Tidepool for its oldest datum first | its data API has no such query; a year of empty requests is a few dozen requests |

## Everything by itself (#299, 2026-12-14)

*The owner: "Nightscout should bring all, yes. All sources should if they can." E7 above is replaced for a site's first
read: the automatic fill now reads everything once, then keeps to its 90 days.*

**What Ana sees now**: she connects her own Nightscout site; *Reading received*; setup's last step says *Your history is
coming back* ("Everything your Nightscout site has comes back by itself…"). Settings › Source › *Bring back your
history* says *Bringing back readings: back to 3 Mar 2023*, the day moving back about a page a second; her graph
scrolls back years; then *Missing days come back by themselves*. She closes the app half-way: the next start goes on
from about where it got to. Marc reads Juggluco on his phone (or his Mac on the network): the same, *Every reading
Juggluco has*, every sensor Juggluco kept.

| Source | Android | Mac |
|---|---|---|
| Sukrara reads your sensor | the sensor's own: a Libre 3's last 24 h on each connection (unchanged; why below) | — |
| Juggluco | **everything Juggluco holds, once by itself**; a reconnect reads everything since the newest reading (≤ 16 days) | the same (on the network) |
| Nightscout | **everything the site has, once by itself** (your own site), then missing days of the last 90 | the same (the site it reads) |
| LibreLinkUp | its 12 h; LibreView offered at setup and by home's tip (unchanged) | its 12 h; no Import history on the Mac |
| MiniMed (CareLink) | its 90 days, all CareLink keeps, by itself (unchanged) | its 24 h (not built; why below) |
| Sukrara on another phone | 24 h at join (unchanged): #304 | the same |

| # | What | How |
|---|---|---|
| B1 | One rule | `HistoryFill.plan` (both apps, `contracts/history/fill.json` `plan`): a read-back of everything under way goes on where it got to; your own source's (the Mac: the one it reads; Juggluco: any, it is on the device) whole history once, from where the live day starts; then only the missing days. `FillMemory` gains `whole` and `wholeTo` |
| B2 | Its place | kept as it goes: Android at each page stored (Nightscout, #404) or a page behind what was handed on (Juggluco: the hub may still be storing the newest page), the Mac at each 10,000 readings stored. After the app ended: on from there 30 min after its start (`minGap`: never a restart loop); after a failure: the back-off (1 h, 4 h, daily); after a *Stop*: the person's *Bring back your history* (`HistoryFill.ask`). Once done, that ask reads everything again |
| B3 | Pace | a page every second (Nightscout 1,000, Juggluco 5,000), newest first; a full page of this install's own uploads still leads further back (it used to end a Nightscout read-back) |
| B4 | Juggluco | its web server's Nightscout entries (no new setup: the source's address and API secret), `count=5000&interval=270&find[date][$lt]=…`: Juggluco's own 5-minute thinning, every sensor it stored. Android `JugglucoHistory` (`:sensor`, typed state `juggluco-history`), Mac `JugglucoLanSource` (`juggluco/history.json`); the row *Bring back your history* / *History* with the Nightscout row's states and Juggluco's words; Android setup's history step for Juggluco: *Your history is coming back* |
| B5 | Juggluco's gaps | a reconnect reads everything since the newest reading (Android: of this run; the Mac: stored), 180 minutes to 16 days (`MAX_LIFE_MIN`, `gapCount`); it was 3 h (Android) and 26 h (the Mac) |
| B6 | The Mac's Nightscout read-back, fixed on the way | a new round (Try Again, a treatment written, the network back) stopped it for good (`off`); now it goes on at once. Its log is read and saved with no wait between (a treatment written during a read-back stays); one cut by a switch to another site never stores into or saves over the new one |

**Juggluco's history, checked in its source** (12.0.5, `81f5968`):
- `/api/v1/entries.json` is answered by `sgvinterpret`, over every sensor Juggluco stored, mirrored ones included, none
  deleted by age ([watchserver.cpp L1379–1393](https://github.com/j-kaltes/Juggluco/blob/81f59687334771a44a6e348994f95f0065a671b5/Common/src/main/cpp/net/watchserver/watchserver.cpp#L1379-L1393),
  [getitems.hpp L7–58](https://github.com/j-kaltes/Juggluco/blob/81f59687334771a44a6e348994f95f0065a671b5/Common/src/main/cpp/net/watchserver/getitems.hpp#L7-L58)).
- Newest first from just below the upper bound; `count` takes the newest N of `[$gte, $lt)`; `find[date]` is read in
  ms and compared in whole seconds (`$lt` excludes); `interval` is seconds between values (default the Interval setting,
  270 s; `0` = every value); no upper limit on `count`, the answer built whole (about 360 bytes reserved per value)
  ([watchserver.cpp L3548–3648](https://github.com/j-kaltes/Juggluco/blob/81f59687334771a44a6e348994f95f0065a671b5/Common/src/main/cpp/net/watchserver/watchserver.cpp#L3548-L3648),
  [L3285–3290](https://github.com/j-kaltes/Juggluco/blob/81f59687334771a44a6e348994f95f0065a671b5/Common/src/main/cpp/net/watchserver/watchserver.cpp#L3285-L3290),
  [getitems.hpp L19–96](https://github.com/j-kaltes/Juggluco/blob/81f59687334771a44a6e348994f95f0065a671b5/Common/src/main/cpp/net/watchserver/getitems.hpp#L19-L96)).
  `%5B`, `%5D` and `%24` are decoded in the query (`rewriteperc`, [L3505–3540](https://github.com/j-kaltes/Juggluco/blob/81f59687334771a44a6e348994f95f0065a671b5/Common/src/main/cpp/net/watchserver/watchserver.cpp#L3505-L3540)),
  so the Mac's encoded query and Android's literal one read the same.
- It serves stream values only (the 1-minute ones, a Libre 3's backfill included); the separate 5/15-minute history
  is `/x/history` (tab-separated) ([L2563–2591](https://github.com/j-kaltes/Juggluco/blob/81f59687334771a44a6e348994f95f0065a671b5/Common/src/main/cpp/net/watchserver/watchserver.cpp#L2563-L2591)):
  a sensor Juggluco only scanned (no stream) isn't in it. Read in its code, not tried: where two sensors overlap and
  the older one's last value is newer, the newer sensor is skipped ([getitems.hpp L37–46](https://github.com/j-kaltes/Juggluco/blob/81f59687334771a44a6e348994f95f0065a671b5/Common/src/main/cpp/net/watchserver/getitems.hpp#L37-L46)).
- Its help page names `count`, `interval`, `$gt` / `$lt` and `all_data` ("also displays values of previous sensors"),
  no retention limit ([webserver.html](https://www.juggluco.nl/Juggluco/webserver.html)).

**Not by itself, and why**:

| Source | Why |
|---|---|
| A Libre 3 read here | the sensor keeps its wear's 5-minute values (14 days, 15 for a 3 Plus: [Abbott's manual](https://freestyleserver.com/Payloads/IFU/2025/q4/ART48742-003_rev-B-pub.pdf), p. 49), and Juggluco asks from the last value it has, the whole wear for a sensor new to it ([Libre3GattCallback.java L1776–1818](https://github.com/j-kaltes/Juggluco/blob/81f59687334771a44a6e348994f95f0065a671b5/Common/src/libre3/java/tk/glucodata/Libre3GattCallback.java#L1776-L1818), [bluetooth.cpp L271–289](https://github.com/j-kaltes/Juggluco/blob/81f59687334771a44a6e348994f95f0065a671b5/Common/src/main/cpp/libre3/bluetooth.cpp#L271-L289)). Sukrara asks 24 h on each connection. Asking from the newest stored value of that sensor is possible, but it changes the one link that carries the alerts and can only be proved on a real sensor: a round with a sensor walk, not changed blind here |
| A Dexcom G7 / G6, SmartGuide, Aidex X | a G7 keeps 24 h ([Dexcom G7 user guide](https://advanceddiabetessupply.com/wp-content/uploads/2023/02/Dexcom-G7-User-Guide-%E2%80%93-English.pdf), specifications) and Sukrara takes the backfill the Dexcom app asks for (`G7Driver`, 288 records); a G6 sends the gap Sukrara asks; Aidex X only advertises its current value: nothing older to ask |
| LibreLinkUp | a follower's 12 h; LibreView needs the person ([LibreView in Sukrara](#libreview-in-sukrara-299-2026-12-13)): setup's *Bring back your history from LibreView* and home's tip are the right moments (the first days, while the metrics lack readings). The Mac has no Import history: the wearer's phone has it (D11) |
| The iPhone's CareLink | built on 2026-12-26 and tested against a made-up CareLink (`CareLinkDaysTests`); no real account yet: Android's own Kotlin (`CareLinkReports`, `CareLinkOnline`, `HistoryFill`, `HistoryImporter`) asks through the Swift source's session (`CareLinkSource.report`), so there is one session and no second set of rules. Left out: a report's corrections of what is here (an import on the iPhone only adds) and *Boluses and meals from the pump*, which has no switch there |
| The Mac's CareLink | possible: the Mac's CareLink source holds its own CareLink Connect session (a patient login reads its reports; a care partner's can't, H2), and the report calls are Android's (`CareLinkReports`). Not built: it needs `CareLinkCsv` and the clock anchoring (D7) on the Mac, `carelink-csv.json` / `carelink-reports.json` read by both apps, and a place to show it; about 1,100 lines of Kotlin to port and their contracts: its own round (D11) |
| Following someone | a new follower gets 24 h, relay chunks live 7 days (`contracts/protocol/PROTOCOL-v2.md`): more needs a protocol change, #304 |

**In Sukrara (both apps, `next`)**: `HistoryFill.plan` / `ask` / `reached` / `wholeDone`, `FillPlan`, `FillMemory.whole`
/ `wholeTo` (Android: moved to `:core:data` `history/`, so the sensor module reads it); `NightscoutSource.bringBack`
(both); `JugglucoHistory` + `JugglucoSource.historyPage` (Android), `JugglucoLanSource.readBack` +
`JugglucoApi.historyURL` (Mac); the rows (Android `JugglucoHistoryRow`, Mac `HistoryRow` shared by Nightscout and
Juggluco); setup's Juggluco step (Android). Tests: `HistoryFillTest` / `HistoryFillTests` (the `plan` cases),
`NightscoutSourceTest` / `NightscoutSourceTests` (everything once then nothing; cut short and going on; a stop
continued where it stopped; again on ask), `JugglucoHistoryTest` (Android: everything once, a page behind, cut short,
stop, failure), `JugglucoLanTests` (Mac: the same, the reconnect's gap), `JugglucoSourceTest` (the reconnect's count).

**Left out**:

| Left out | Why |
|---|---|
| A separate first-connection step or card for the read-back | the history row says it and stops it; setup's step says it comes |
| Missing days for Juggluco by the 90-day rule | Juggluco keeps everything on the device: a reconnect reads since the newest reading (16 days at most), the person's ask the rest |
| Juggluco every minute in the read-back | `interval=270` is Juggluco's own default and the other histories' 5 minutes: a year is 105,000 readings, not 525,000 |
| Someone else's Nightscout site by itself (Android) | the #299 rule stays: only the person's ask reads someone else's site |
| Continuing at once after the app ended | a crash under a read-back would loop; 30 min after its start is the existing gap |

## Open with Sukrara (#299, 2026-12-13)

*The owner chose to add it: the person downloads in their browser, taps* Open *on the download (or opens the file
from Files), picks Sukrara, and the file imports at once through the existing path.*

**What Ana does**: on LibreView's site in Chrome, *Download glucose data*; Chrome says *File downloaded* with *Open*;
she taps it (Sukrara is the only app for a CSV, or she picks it in Android's chooser); Sukrara opens on Import history,
*Importing LibreView's file…* counts up, *Imported LibreView's file* with the counts and *OK*. The same from Files'
*Open with* and from Chrome's Downloads list, and for CareLink's export or a Sukrara export. The steps behind *Open in
your browser* (LibreView's page) and CareLink's steps now say "Tap Open on the download and pick Sukrara, or choose
the file here".

| # | Question | Chosen | Why |
|---|---|---|---|
| O1 | Which types | `text/csv`, `text/comma-separated-values`, `application/csv`, `application/x-csv`, `text/x-csv`, `text/x-comma-separated-values`, `content:` only | Android maps `.csv` to `text/comma-separated-values` (its own override of Debian's `text/csv`) [37]; Chrome turns a generic server type (`application/octet-stream`, `binary/octet-stream`, `text/plain`…) into the extension's type before *Open* [38], and keeps a specific one as sent. Measured on the emulator (Android 16, Chrome, Files): MediaStore types a pushed `.csv` `text/comma-separated-values`; Files' *Open with* sends that type for `content://com.android.providers.downloads.documents/…`; Chrome's *Open* sends `text/csv` for a `text/csv` download and `text/comma-separated-values` for an `application/octet-stream` one (`content://media/…`, a read grant, `FLAG_ACTIVITY_NEW_TASK`, extras [34]). Sukrara is listed for a `.csv` only: `text/plain`, `application/octet-stream` and `application/vnd.ms-excel` resolve to other apps or none (`cmd package query-activities`) |
| O2 | Which activity | MainActivity (already exported for invites), its own filter: VIEW + DEFAULT, not BROWSABLE | it opens at once on Import history: no trampoline to finish before a read (a grant re-delegated to our own activity, or a transparent wait while a slow provider answers). Chrome's NEW_TASK lands in Sukrara's task (`onNewIntent` when it is on top); Files starts it in its own task, so Back from Import history goes to Sukrara's home and then Files |
| O3 | What is trusted | the action, the URI and the type only, never an extra (Chrome adds the originating URL and referrer); a `content:` URI of another app's provider (never `file:`, never Sukrara's own: a confused deputy could import its own export); read once, ≤ 64 MB, then THE readers decide (*This isn't a glucose file*) | an exported activity is a door any app can knock on; the content check is the import's own [39] |
| O4 | Who | Import history's rules (`OpenedFile.decide`): no source yet → *Didn't import the file* "Set up Sukrara first…" over setup; someone else's glucose or your own from another Sukrara → the follower's note; an import running → "Sukrara is already importing…"; the file is never read then | the same rules as the page; nothing is queued behind a running import (the grant ends with the activity, and a fill by itself may run for minutes) |
| O5 | Where it shows | Import history pushed on top of what is open (not twice when it is already there), its card, an import that starts puts LibreView's and CareLink's file steps away | the person is looking at it; the dialog that sent them to the browser has done its job |

**In Sukrara (Android, `next`)**: `OpenedFile` (the filter's types, `accepts`, `of`, `decide`), MainActivity's CSV filter
and `openFile` (onCreate and onNewIntent, `setIntent`), `SukraraNavigation` (Import history on top, over setup when there
is no source), `IntegrationsModule.openedFile` (the hand-over), `ImportViewModel.takeOpened` / `refusal`, `ImportContent`'s
*Didn't import the file* card, the steps' copy. Tests: `OpenedFileTest` (types, schemes, own provider, extras ignored, the
rules; Import history imports a wearer's file at once and never reads a refused one), `ManifestTest` (the filter's types
equal `OpenedFile.TYPES`, `content:` only, no host or path, no BROWSABLE). Emulator walk: Files' *Open with* (a
synthetic 90-day LibreView file pushed to Downloads; a random CSV: *This isn't a glucose file*), Chrome's *Open* on the
fake's `/web/` download (cold, and warm into the open page over the LibreView steps), Chrome's Downloads list with an
`application/octet-stream` download.

**Discarded, and why**:

| Left out | Why |
|---|---|
| `application/octet-stream`, `text/plain`, `application/vnd.ms-excel` in the filter | Sukrara offered for every unknown file, every text file and every spreadsheet; Chrome already turns a generic type into the CSV type [38], and Files types by extension [37] |
| A path pattern (`.*\.csv`) to take `octet-stream` only for `.csv` names | `content:` URIs rarely carry the name (`content://media/…/123`); it matches by luck |
| `ACTION_SEND` (the share sheet) | *Open* is what Chrome and Files offer for a downloaded file; a second door with a second set of extras (`EXTRA_STREAM`) for the same file |
| `file:` URIs | no app may send one since Android 7 (`FileUriExposedException`), and one could name Sukrara's own files |
| Queuing a file opened during a running import | the grant ends with the activity; a CareLink fill may run for minutes; the card says to open it again |
| A trampoline activity that hands the file to MainActivity | a grant passed on to our own activity or a transparent wait for slow providers; MainActivity reads it while it holds the grant |
| Back from Import history straight to Files (when Files started Sukrara in its task) | it would end the activity instead of the back stack's own Back; home (with the imported days) then Files is two steps |

## Duplicates (#315, 2026-12-16)

*The owner, about the friend's phone (0.24.0): "She has duplicated data, with time offset. Probably after import
history … We should prevent data becoming invalid, in this case duplicated."*

**How it was looked at.** `PumpWorld` (test code): one made-up 780G for three days, told by every route through the
app's own readers: MiniMed Mobile's posts (phone clock), CareLink's live answers (pump clock, readings' seconds
dropped, as two public answers show [45] [46]) and CareLink's reports (pump clock, 4 hours behind). What Sukrara holds
must be exactly what happened. 0.24.0's rules failed it in these ways:

| # | Cause | What she sees | On 0.24.0 |
|---|---|---|---|
| C1 | **The pump's clock is minutes off.** It is set by hand and drifts; the live channel puts its stamps right only to the quarter hour. Readings matched within 2 minutes only | two glucose lines 2 to 3 minutes apart | pump 3 min fast: 1361 pairs of neighbours under 200 s apart, where a 5-minute sensor has none |
| C2 | **The import found another clock than the live channel.** It lined the report up with the notification (true time) while the live boluses were on the pump's | every bolus and meal of the last day twice, as far apart as the pump is off (over 5 min) | pump 7 min fast: 13 boluses for 8 |
| C3 | **A few equal values far away taken for a match** (3 were enough), when little was stored after a fresh sign-in | everything hours off | found while fixing, with the same matcher: 14 h, a fresh sign-in 5 h after the clock was set |
| C4 | **The phone's zone as the guess**, and nothing ever put a wrong guess right: entries keep their id, readings sit on the slots | boluses an hour apart once the live ones come ([51 Clocks](51-minimed-source.md#clocks-travel-and-a-pump-clock-set-by-hand) had noted her 0.22.0 import as probably an hour late) | importing again changed nothing |
| C5 | **A bolus over a window's midnight**: the newer report has only its delivered row | once at each time, up to 19 min apart | 9 boluses for 8 |
| C6 | **The channel's state lost** (a file gone): the same stamps rounded to another minute | the last day's readings and boluses twice, a minute apart | read in the code, not run on it: ids by time, one source never merged with itself |
| C7 | **The opposite: two equal boluses within 5 minutes were one** | a dose missing | 7 boluses for 8, in every import |

Which of them her phone has can't be told from here: C2 and C4 fit "after import history" and "with time offset" best.

A public 780G export [47] shows why time alone can't pair a bolus: its delivered row is written 1 to 19 minutes after
the programmed one (0.7u: 6 min; 5.1u: 18 min 45 s), and the wizard's row up to 3 min before it.

**The rule** (`HistoryImport`, `ReadingRank`, `CareLinkCsv.anchor`, `CareLinkTreatments`):

1. **The pump's clock from its own stamps.** The live channel remembers where it put each stamp of the last 26 hours
   (docs/51 pins); the report has the same stamps from the same pump. They match as they are, so the import always
   agrees with the live channel, whatever that clock is worth. An older window takes them from the newer one (they
   share a day). Then CareLink's stored readings, the channel's clock, other readings (6 equal values, and 70 % of the
   readings with a stored one beside them). The phone's zone only when nothing contradicts it; else left out, and said.
2. **Entries one to one.** Same kind and amount, near in time (2 min; a pump's 5 min around programmed … delivered),
   the pairing that matches the most, then the nearest. One device's two entries are two events, so a second dose
   can't be taken for the first one's copy. An id says which is which first.
3. **Readings by slot.** [dedup.json](../contracts/sources/dedup.json): a MiniMed pump's two within half a slot
   with one value are one; between two better ones 5.5 min apart nothing is missing.
4. **The report corrects** (only on a clock known by 1): its own entry at another time moves, a pump entry it lists
   nowhere near but elsewhere goes, readings it doesn't confirm go, never where it misses one itself (the stored one
   may be it). The live answer does it for what it covers.

| Compared | Why not |
|---|---|
| A wider window (10 or 20 min) for the same amount | swallows real doses: two corrections of 0.5u a few minutes apart are common. One to one makes the window safe, and it still can't bridge an hour |
| The nearest pair first (greedy) | with every copy late by the same 2 min, pairs the wrong ones and leaves one over; the best pairing over the stretch doesn't (property test) |
| *Bolus Number* as the id | the live answer doesn't carry it |
| Only a better clock, no correction | leaves what is doubled already, and the next unknown case |
| Never guessing the zone | a file import without CareLink would never work; it is safe when nothing is there to double |
| Showing doubles once, storing both | active insulin, alerts, uploads and followers read the store |

**What is there already.** No migration. The last 24 hours put themselves right at the first CareLink read after the
update. For the rest: **Import history › CareLink, once**; the card says how many it corrected. Entries already sent
to a Nightscout site or Health Connect, and readings a follower's phone holds, aren't reached by it.

**Other routes checked**: LibreView's file had the same fault after a trip (ids and times by the phone's zone of the
day of the import): fixed by `FileClock` and ids from the time as written. Tandem Source's ids likewise. Two equal doses
on one minute of one LibreView device were one: now two. A Nightscout site pulled again what an import had brought, and
got imported entries pushed to it: fixed. Tidepool and Nightscout send UTC. The Mac imports nothing; its CareLink store
got rule 3 (C6).

**Left**: a pump within 90 s of the phone's clock has its live stamps as far off as that (docs/51); a wrong import older
than CareLink's 90 days; a dose the live channel stored that the report doesn't list, with the same amount listed within
26 hours, is taken for a copy on another clock and goes.

## The pump's history in a report (#315, 2026-12-16)

*The owner: "Import history didn't import pump info such as active insulin, it only imported glucose and boluses."*

**What CareLink's report holds**, measured on her export (2026-12-13, above) and a public 780G one [47]:

| In the report | Now | Why |
|---|---|---|
| Active insulin: `BWZ Active Insulin`, one value per use of the bolus wizard | taken where there is one | the public 780G export leaves it **empty** on all 11 wizard rows, and no other column has it. Not checked on hers. No series exists in any case |
| Automatic insulin, one total per day (the Aggregated section) | left out, said | it says nothing of when; spread over the day it would be made up |
| Automatic insulin dose by dose (`CLOSED_LOOP_AUTO_BASAL` / `_AUTO_BOLUS`) | taken as automatic doses | 780G exports of 2023 had it [5]. The report API's `aggregatedCsvEnabled` is `true` in every client that asks for the CSV [2] [4] and on the website; `false` is asked first now, `true` the first time that fails. **Not tried on a real account**: the import's log line says the pump counts |
| `Suspend` rows, `Alert` + `User Cleared Alerts`, rewind, tubing and cannula fills, the reservoir after a fill | taken | what the pump did, at its time |
| Basal rates | left out | the programmed pattern: the public day has 18 changes and 20.5u automatic beside them |
| SmartGuard on / off, Temp Target, batteries, reservoir level over time | not there | no column |

**The other sources**: Tidepool has basal, automatic doses, parts, alarms, modes, and a loop's active insulin (a pump
uploaded by itself has none). Tandem Source has all but active insulin. LibreView has no pump. Nightscout's read-back
of old days brings readings only; its pump data is read live (24 h).

**Not built, the owner's to decide**: an *estimated* active insulin for past days from boluses and automatic doses.
Without the doses one by one it would miss half the insulin; with them it needs a curve and her duration, and would
stand on the same band as the pump's own number.

## Detecting a set change

**In Sukrara (#455)**. MiniMed Mobile 3.3.0 EU's string resources distinguish `BC_STATUS_LOAD_RESERVOIR_AHCL`
(the Reservoir & Set banner in the issue), `BC_STATUS_LOAD_RESERVOIR` and `BC_STATUS_DELIVERY_SUSPEND`.
The notification reader recognises these as pauses when the message appears. The app screen does not establish
which messages also appear in notifications. The fill question and interrupted-fill warnings do not attest to
completion. The [780G instructions](https://origin.medtronicdiabetes.com/sites/default/files/library/download-library/user-guides/MiniMed-780G-system-Changing-the-MiniMed-Sure-T-infusion-set-and-reservoir.pdf)
include reservoir-only and set-only changes. A steel set can skip the cannula fill.

[MiniMed describes two upload schedules](https://www.minimed.com/en-us/support/product-support/780g/faq).
Live status arrives about every five minutes. Report data uploads about daily. The Android wearer service uses
a live `LOAD_RESERVOIR` or a rise of at least 10 units to look for evidence. It leaves the immediate question
available and checks again on fresh uploads around 15 minutes, 6 hours, 15 hours and 25 hours after the signal.
Missed checks coalesce. At 30 hours it stops. An offline phone, a report that arrives too late, a change without
a signal or a skipped fill may still need a manual entry.

Only the signed-in patient's report is eligible. The request covers the pump-local days from an hour before
the signal through the check. It uses the existing report client and reads the CSV in memory. It imports no
glucose or doses. One pump, a clock confirmed by matching live stamps, positive tubing then cannula fills
less than an hour apart and one matching completion within an hour of the signal are required. A rewind
separates procedures. A pause alone no longer creates a site part in imported history either. The log checks
for existing changes, including deletions, in the same transaction that writes the entry.

Other sources were assessed separately. [EasyView status 6](https://github.com/sapk/medtrum-easyview/blob/f1a118507647e7dc02f4cab3d9c0307879c0671c/custom_components/medtrum_easyview/const.py#L50-L83)
with a matching new patch start is eligible. Ordinary running and priming states are insufficient.
Nightscout already has its own Site Change documents, so writing another could feed a duplicate back to the
same site. Tandem Source's 61 and 63 and [Tidepool primes](https://tidepool.redocly.app/docs/device-data/data-types/device-event/prime)
are historical imports. Omnipod 5's activation screens and CamAPS FX's strings do not establish a successful
change in a notification. These sources keep their existing history and manual flows. All automatic paths
were developed with synthetic data. Live notification delivery and report timing still need field verification.

## Sources

1. lumose, CareLink CSV parser tests (780G header v15, `Bolus Source`, `;` + decimal comma, mmol/L): [test_carelink_csv.py](https://github.com/lumose-health/lumose/blob/HEAD/apps/api/tests/test_carelink_csv.py)
2. lumose, CareLink Personal client (users/me, snapshotTimelinesRange, generateReport → reportStatus → reportCsv, bearer): [client.py](https://github.com/lumose-health/lumose/blob/HEAD/apps/api/src/services/integrations/medtronic/client.py)
3. GlycemicGPT, EU historical import failing (400 / 403, `personal.patient.ous` tokens, `patientId` = `id`): [issue #811](https://github.com/lumose-health/GlycemicGPT/issues/811)
4. carelink-reports-generator (French account: windows of 15 days, `{"status":"READY"}`, `dMInFileName=false`, token ~50 min, UTF-8 BOM, `;`, `YYYY/MM/DD`): [download_carelink.py, merge_carelink.py](https://github.com/nmoral/carelink-reports-generator)
5. Basal-Rate-Calculator (780G CSV, 6 preamble lines, `CLOSED_LOOP_AUTO_BASAL` / `_AUTO_BOLUS`): [index.js](https://github.com/marxwes/Basal-Rate-Calculator/blob/main/index.js)
6. Medtronic, CareLink System User Guide (Data Export (CSV), at most 90 days, column definitions): [PDF](https://www.medtronicdiabetes.com/sites/default/files/library/download-library/workbooks/CareLink-System-User-Guide.pdf)
7. Medtronic, CareLink Personal guide for the 780G (7 / 14 / 30 days, custom range, 30 / 90-day view): [PDF](https://resources.cloud.medtronic-diabetes.com/sites/prd/files/documents/2024-11/738634065carelink_personal_software_guide_-_minimed_780g_1_0.pdf)
8. Tidepool's old CareLink CSV reader (Paradigm exports): [mmcsv-carelink-data](https://github.com/tidepool-org/mmcsv-carelink-data); [Carelink Files](https://github.com/tidepool-org/deprecated-data-model/wiki/Carelink-Files)
9. No 780G in Tidepool: [uploader #1427](https://github.com/tidepool-org/uploader/issues/1427); [SiDiary](https://www.sidiary.org/Medtronic-Carelink-Personal-EN-1071.asp)
10. A clinic's 780G guide (*Data Export (CSV)* at the bottom right): [DC Berne](https://www.dcberne.com/wp-content/uploads/2025/11/TIMES_Instruction_Medtronic.pdf)
11. Measured: [49](49-minimed.md) (CareLink, E2 in [51](51-minimed-source.md)), the friend's export and the website's requests on 2026-12-13 (not stored), the code: `HistoryImporter`, `HistoryImport`, `CareLinkParse`, `CareLinkAccount`, `CareLinkTreatments`
12. libre-desktop, the Daily Log for up to 90 days: [LibreViewClient.swift L140–154](https://github.com/sshivaji/libre-desktop/blob/e6f85d2137f2f206d0d40391c28e8bcb5e956a5f/Sources/LibreDesktop/LibreViewClient.swift#L140-L154)
13. LibreView, 2-factor authentication for patients ("If enabled for you"): [pat.libreview.io (archived 2026-05)](http://web.archive.org/web/20260513093315/https://pat.libreview.io/articles/complete-2FA)
14. libreview-lib, `/export` through a captcha-solving service: [libreview_api.py L148–162](https://github.com/DenerRodrigues/libreview-lib/blob/d0641f6aa96aa15b20a223283f1be8dacffa8c21/libreview/src/services/libreview_api.py#L148-L162)
15. LibreView Patient Terms of Use, §5: [pat-TOU 2026-07-06](https://files.libreview.io/files/documents/en-US/pat-TOU_2026-07-06.html)
16. Junction, Abbott LibreView ("no longer supported for new connections"): [guide](https://docs.junction.com/wearables/guides/abbott-libreview)
17. FDA K223537 (Libre Data Sharing API: access "will require prior authorization from Abbott Diabetes Care"): [PDF](https://www.accessdata.fda.gov/cdrh_docs/reviews/K223537.pdf)
18. xDrip+, a fresh install's Nightscout follower fetches a day: [PR #4610](https://github.com/NightscoutFoundation/xDrip/pull/4610)
19. xDrip+ release notes ("Dex share follow 24-hour backfill"): [ReleaseNotes](https://navid200.github.io/xDrip/docs/ReleaseNotes.html)
20. Nightscout, the mmconnect plugin (`MMCONNECT_SGV_LIMIT`, deprecated for nightscout-connect): [cgm-remote-monitor README](https://github.com/nightscout/cgm-remote-monitor)
21. Abbott, a lost or changed phone (earlier sensors stay on LibreView): [freestyle.abbott/en-ca](https://www.freestyle.abbott/en-ca/support/what-happens-if-i-lose-or-change-my-phone.html)
22. Abbott, moving to the Libre app (data brought over when signing in): [FAQ](https://www.freestyle.abbott/en-us/support/faq/apps/keeping-glucose-data-when-moving-to-the-libre-app.html)
23. libreview-lib, the export job (`POST /export`, the `hub-xx` channel, the file fetched with no auth, `download_file_from_s3`): [libreview_api.py L126–171](https://github.com/DenerRodrigues/libreview-lib/blob/d0641f6aa96aa15b20a223283f1be8dacffa8c21/libreview/src/services/libreview_api.py#L126-L171), [files.py L8–19](https://github.com/DenerRodrigues/libreview-lib/blob/d0641f6aa96aa15b20a223283f1be8dacffa8c21/libreview/src/utils/files.py#L8-L19); reCAPTCHA's supported browsers: [FAQ](https://support.google.com/recaptcha/faq/6080947?hl=en); in a WebView "not currently recommended": [reCAPTCHA Enterprise guidebook](https://services.google.com/fh/files/blogs/recaptcha_enterprise_guidebook.pdf)
24. libreview-lib, the website's steps (country picker, sign-in, `twoFactor-step1/2`): [web_scraping.py L37–76](https://github.com/DenerRodrigues/libreview-lib/blob/d0641f6aa96aa15b20a223283f1be8dacffa8c21/libreview/src/utils/web_scraping.py#L37-L76); Abbott, *Download glucose data*: [FAQ](https://www.freestyle.abbott/en-us/support/faq/apps/downloading-glucose-data-from-the-freestyle-libre-3-app.html)
25. YtoTech, the export's body (`type`, `captchaResponse`, no range): [export-data.py L37–44](https://github.com/YtoTech/libreview-data-export/blob/eead4eeb5fe2a9226e486ec561ca316d1b473b49/export-data.py#L37-L44)
26. LibreView Privacy Notice (2026-07-08), data portability "by using the export function in your LibreView account": [unified-PP](https://files.libreview.io/files/documents/en-US/unified-PP_2026-07-08.html)
27. GDPR Art. 20, the right to data portability: [gdpr-info.eu](https://gdpr-info.eu/art-20-gdpr/)
28. Android, the Auth Tab returns only a result code and a URI: [AuthResult](https://developer.android.com/reference/androidx/browser/auth/AuthTabIntent.AuthResult), [guide](https://developer.chrome.com/docs/android/custom-tabs/guide-auth-tab)
29. RFC 8252 §8.12 (embedded user agents, for OAuth clients; Sukrara isn't one here, the trust cost is the same): [RFC](https://www.rfc-editor.org/rfc/rfc8252#section-8.12); Play's rule on WebView apps (a site's webview as the *primary purpose*): [Spam policy](https://support.google.com/googleplay/android-developer/answer/9899034)
30. Android, another app's file in Downloads needs the Storage Access Framework: [shared media](https://developer.android.com/training/data-storage/shared/media), [documents](https://developer.android.com/training/data-storage/shared/documents-files)
31. Android, `DownloadListener` hands the app the URL: [reference](https://developer.android.com/reference/android/webkit/DownloadListener); third-party cookies off by default in a WebView: [CookieManager](https://developer.android.com/reference/android/webkit/CookieManager)
32. LibreView's minimum requirements (desktop browsers): [archived 2026-06](http://web.archive.org/web/20260611154343/https://pat.libreview.io/articles/min-requirements)
33. Android autofill in WebView (Android 8+): [Android Developers blog](https://android-developers.googleblog.com/2017/11/getting-your-android-app-ready-for.html)
34. Chrome's *Open* on a finished download (`ACTION_VIEW`, the content URI, a read grant): [DownloadIntentUtils L28–45](https://github.com/chromium/chromium/blob/8579b64e6bede96b4df0533ec3fb40f07f176f3f/chrome/browser/download/android/java/src/org/chromium/chrome/browser/download/DownloadIntentUtils.java#L28-L45)
35. Tidepool's Abbott connection (2025-07-28, US only): [blog](https://www.tidepool.org/blog/abbott-freestyle-libre-integration-launched), [support](https://support.tidepool.org/hc/en-us/articles/35556633048340)
36. What others do with LibreView's file: none takes the download; xDrip+ ([#2118](https://github.com/NightscoutFoundation/xDrip/discussions/2118)), Juggluco uploads only ([help](https://www.juggluco.nl/Jugglucohelp/libreview.html)), GlucoDataHandler follows LibreLinkUp ([README](https://github.com/pachi81/GlucoDataHandler)), nightscout-connect reads LibreLinkUp's ~12 h ([librelinkup.js L28–29](https://github.com/nightscout/nightscout-connect/blob/4dde1ecdcad1fd923e69d458e5e2faa7bc78e4f1/lib/sources/librelinkup.js#L28-L29)), libreview-to-nightscout reads the hand-downloaded file ("requires a CAPTCHA, so it can't be automated": [README](https://github.com/liamzebedee/libreview-to-nightscout/blob/34cad747249fecb084fd41660ed406e8294e5851/README.md)), Glooko takes the CSV's last 90 days by web upload ([support](https://support.glooko.com/hc/en-us/articles/35407885568915))
37. AOSP, Android's MIME map: `?text/comma-separated-values csv` overrides the extension's type (the `?` rules at the top): [android.mime.types L6–36, L114](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/mime/java-res/android.mime.types)
38. Chromium, `remapGenericMimeType` (generic types → `MimeTypeMap` by the file's extension): [MimeUtils.java L34–83](https://github.com/chromium/chromium/blob/f1bf0b5f3de16270b7b30687474f307d3d191fff/chrome/browser/download/android/java/src/org/chromium/chrome/browser/download/MimeUtils.java#L34-L83); *Open*'s intent (grants, `FLAG_ACTIVITY_NEW_TASK`, originating URL and referrer extras): [DownloadIntentUtils.java L28–60](https://github.com/chromium/chromium/blob/f1bf0b5f3de16270b7b30687474f307d3d191fff/chrome/browser/download/android/java/src/org/chromium/chrome/browser/download/DownloadIntentUtils.java#L28-L60)
39. Android, intent filters and `<data>` (a `content:` URI matches by its MIME type; explicit intents skip filters, so the activity checks again): [data element](https://developer.android.com/guide/topics/manifest/data-element), [intent security](https://developer.android.com/privacy-and-security/risks/intent-redirection)
40. LibreView's front end 3.28.0.41 (served to a signed-out visitor, read 2026-12-13): [index](https://www.libreview.com/), [360.3f37507c5a9b21429ae0.js](https://www.libreview.com/3.28.0.41/static/js/360.3f37507c5a9b21429ae0.js) (`user:glucose:download`, `download:requestFromUrl`, `ye`, `httpHeaders.js`, `captchaTypes.js`), [401.384ff1bb6373976eed4b.js](https://www.libreview.com/3.28.0.41/static/js/401.384ff1bb6373976eed4b.js) (`ExportDataModal`); its response header `permissions-policy: … sync-xhr=() …`
41. File API, `revokeObjectURL(url)`: a URL that doesn't parse, or isn't in the blob URL store, is left alone: [W3C File API](https://w3c.github.io/FileAPI/#dfn-revokeObjectURL)
42. Chromium, `XMLHttpRequest::InitSend`: a synchronous request on a page whose permissions policy disables `sync-xhr` fails with a network error: [xml_http_request.cc L747–767](https://chromium.googlesource.com/chromium/src/+/ccc90f35ca5456ce5a34f491f8630e920b75bc39/third_party/blink/renderer/core/xmlhttprequest/xml_http_request.cc#747)
43. androidx.webkit `WebViewCompat.addWebMessageListener` and `addDocumentStartJavaScript` (both inject into every matching frame from document creation): [WebViewCompat](https://developer.android.com/reference/androidx/webkit/WebViewCompat); `onCreateWindow`: [WebChromeClient](https://developer.android.com/reference/android/webkit/WebChromeClient#onCreateWindow(android.webkit.WebView,%20boolean,%20boolean,%20android.os.Message)); `shouldInterceptRequest` answers a request (no response to watch): [WebViewClient](https://developer.android.com/reference/android/webkit/WebViewClient#shouldInterceptRequest(android.webkit.WebView,%20android.webkit.WebResourceRequest))
44. `WebView.evaluateJavascript` hands back the script's value (a Promise isn't awaited): [WebView](https://developer.android.com/reference/android/webkit/WebView#evaluateJavascript(java.lang.String,%20android.webkit.ValueCallback%3Cjava.lang.String%3E))
45. paul1956/CareLink, a public display/message answer (readings' stamps end in :00 or :01, a bolus and its meal share theirs, the pump 32 s ahead): [SampleUserV2Data.json](https://github.com/paul1956/CareLink/blob/c042fa7aac11607ac8e464d12722dfb8204f0934/src/CareLink/SampleUserV2Data.json)
46. carelink-python-client, another: [data-20250823_194941.json](https://github.com/CvetomirKuzmanov/carelink-python-client/blob/610aece4b0778943c00e7e23b63f03e41ad29ef7/data-20250823_194941.json)
47. aidR, an R package's example export of a 780G (one day, published by its authors): [carelink_example.csv](https://github.com/madleina/aidR/blob/HEAD/inst/extdata/carelink_example.csv)
