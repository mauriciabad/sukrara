# 57 · Health Connect and Apple Health: history, not a live source

Issue #213 (*"Apple Health / Health Connect"*, 2026-11-21). Contract:
[`contracts/history/healthconnect`](../contracts/history/healthconnect), the reading id `import-health`
(`contracts/sources/dedup.json`), the setting `healthConnect.importApps`. Checked 2026-12-23. Read in documentation and
source code, and one call on macOS 27.0.1; no phone was read. What was built and what differs: [In Sukrara](#in-sukrara).

## In half a page

| | Worth it? | Why |
|---|---|---|
| **Live glucose from Health Connect** | **No** | Dexcom's apps, Stelo and Lingo write it 3 h late, and the Libre apps never. Android never says that something new arrived. The apps that write at once (Juggluco, xDrip+, GlucoDataHandler) add nothing Sukrara can't read better (D1) |
| **Import history from Health Connect** (Android) | **Yes** | months of readings already on the phone: no account, no file, no internet. For a Dexcom without Tidepool or Nightscout it is the only past beyond 24 h, as far back as its app was linked to Health Connect. A new phone gets back what Sukrara itself wrote on the old one |
| **Filling holes by itself** (Android) | **Yes, with the import** | what the Dexcom app's notification or Dexcom Share missed comes in 3 h later, when Sukrara is opened. It costs one read, no extra permission |
| **Carbs from a food app** (Android) | **Later, as a suggestion** in the treatment form, never by itself | people ask for it, but food apps don't write when the food was eaten. Needs one test on a phone first |
| **Insulin** | **Can't** | Health Connect has no insulin record |
| **Apple Health on the Mac** | **Can't** | macOS answers *no health data*, macOS 27 too. It takes an iPhone app |

**What it costs.** Android: one importer beside Tidepool's and Tandem's, one page, three permission states, two new permissions
(*read blood glucose*, *access past data*). The Mac: one line. Google Play: a new declaration for reading glucose (Q1).

**The one question for you, Q1: does the Google Play version read Health Connect from the start?** Play has been stuck on
0.19 since the full-screen alarm rejection, and each review looks at the health declaration again.
- **(recommended) The GitHub version first.** Play's keeps only Sukrara's own readings (no new permission) and says so; it gets the
  rest once Play has accepted a version again. One refusal at a time.
- Both at once: the same feature everywhere, and a second reason to be refused in the same review.

**Yours to overturn:** D1 not a source · D3 the person sees and picks the apps · D5 filling only when Sukrara is opened · D7
no removal when another app deletes · D9 carbs wait.

## Facts

### Who writes glucose, and when

| App | Health Connect | How late | Detail |
|---|---|---|---|
| Dexcom G7, ONE+, G6 | yes ([Google](https://support.google.com/googlehealth/answer/14236603?hl=en); the apps G7 2.16.0, ONE+ 1.9.0 and G6 1.17.1 ask to write glucose; ONE 1.8.1 doesn't). An undated help page says the G7 app doesn't ([Endobits](https://endobits.com/help/android-troubleshooting/)) | **3 h** ([Dexcom](https://www.dexcom.com/en-gb/faqs/how-do-i-share-my-glucose-data-s-health-app); the G6 app's own text) | off until turned on in its *Connections*. Whether it then writes the days before: *unknown* |
| Stelo | yes | 3 h ([Stelo](https://www.stelo.com/en-us/faqs/using-stelo/how-do-i-share-my-glucose-data-with-health-apps)) | the same |
| Lingo | yes | about 3 h, one value each 5 min ([Abbott](https://www.hellolingo.com/blog/health-connect-integration-guide)) | **only 55 to 200 mg/dL**: lows are missing |
| Libre 3, LibreLink, Libre by Abbott | **no** (no health permission in their packages) | — | LibreView has it: *Import history* reads its file |
| CareSens Air | named in its [Google Play](https://play.google.com/store/apps/details?id=com.isens.csair&hl=en) release notes | *unknown* | — |
| SmartGuide, Eversense, Sibionics, LinX | nothing found | — | — |
| xDrip+, Juggluco, GlucoDataHandler | yes (their code: [xDrip+](https://github.com/NightscoutFoundation/xDrip/blob/master/app/src/main/java/com/eveningoutpost/dexdrip/healthconnect/HealthGamut.java), [Juggluco](https://github.com/j-kaltes/Juggluco/blob/primary/Common/src/mobile/java/tk/glucodata/HealthConnection.kt), [GlucoDataHandler](https://github.com/pachi81/GlucoDataHandler/blob/master/mobile/src/main/java/de/michelinside/glucodatahandler/healthconnect/HealthConnectManager.kt)) | as they get it | GlucoDataHandler doesn't say it is a sensor's; Juggluco 12.0.5 also writes fingersticks and carbs ([#498](https://github.com/j-kaltes/Juggluco/issues/498)) |
| OneTouch Reveal and other meters | yes, opt-in ([Google Play](https://play.google.com/store/apps/details?id=com.lifescan.reveal)) | — | fingersticks |
| **Sukrara** | yes, since [22](22-ecosystem-outputs.md) | at once | one a minute, the sensor's name; 30 days when turned on. LO and HI are left out |

So [44](44-external-sources.md)'s *never live* holds, for a wider reason than Dexcom's 3 hours, and it was too wide as a *never*: what is
useless live is good history.

**A record** has the time, mmol/L, the app, and optionally: where it was measured (often *unknown*), the device, the meal and whether it
was typed. No arrow, and no sensor start. Records stay when the app that wrote them goes
([Stridekick](https://help.stridekick.com/en/articles/10722338-how-do-i-set-up-health-connect); Google doesn't say) unless the person set
an auto-delete, and move to a new phone by cable or a file ([Android](https://support.google.com/android/answer/15323271)).

**Insulin and carbs.** There is no insulin record in the [data types](https://developer.android.com/health-and-fitness/health-connect/data-types)
(medicines exist only as clinical documents). Carbs are in the nutrition record. MyFitnessPal writes a **summary per meal**, from the
day it is connected ([healthmd](https://healthmd.app/blog/export-myfitnesspal-data/)); few food apps keep the time at all.

### What Android allows

| | |
|---|---|
| New data | *"your app can't get notified of new data"*: ask when opened, or by the clock ([sync](https://developer.android.com/health-and-fitness/health-connect/sync-data)). Android 17's interface has no such call either |
| In the background | a permission of its own. Without it a read doesn't fail: it answers **only Sukrara's own records** ([service](https://android.googlesource.com/platform/packages/modules/HealthFitness/+/refs/heads/android17-release/service/java/com/android/server/healthconnect/HealthConnectServiceImpl.java)). A running foreground service counts as in front (`AppOpsManager` in Android 16; Google [suggests it](https://developer.android.com/health-and-fitness/health-connect/read-data) for a long read) |
| How far back | 30 days before the first permission, and *Access past data* for the rest. Its own records: no limit ([read](https://developer.android.com/health-and-fitness/health-connect/read-data)) |
| Its own records | readable with the permission to **write** alone (`enforceReadAccessAndGetEnforceSelfRead`): Sukrara has it today |
| Quota | about 1,000 reads per 15 min in the background, far more in front (defaults in Android 17's `RateLimiter`); a read holds up to 5,000 records, 17 days at 5 min |
| Words on Android's sheet | *Allow Sukrara to access past data?* · *¿Permitir que Sukrara acceda a datos anteriores?* In Spanish Android's own texts call Health Connect ***Salud conectada*** |
| Interface | Android's own (`android.health.connect`), as today: no library |
| Google Play | the *Health apps* form names each data type with its reason, again whenever they change; a type that isn't declared shows the person an error ([publish](https://developer.android.com/health-and-fitness/health-connect/publish)). Sukrara wrote down its answers for writing, and Play never showed it the form ([20](20-publishing.md)) |

### Apple Health

- **The Mac: no.** *"The HealthKit framework is available on … macOS 13 and later, but your app can't read or write HealthKit data"*
  ([Apple](https://developer.apple.com/documentation/healthkit/hkhealthstore/ishealthdataavailable())). Tried on macOS 27.0.1:
  `HKHealthStore.isHealthDataAvailable()` is `false`. Mac tools that say otherwise
  ([Vitalink](https://github.com/RyanLisse/Vitalink)) name it as a requirement, not a result.
- **What an honest way needs**: an iPhone app that reads Health and passes it on. HealthKit does wake an app for new data
  ([Apple](https://developer.apple.com/documentation/healthkit/hkhealthstore/enablebackgrounddelivery(for:frequency:withcompletion:))) and it does have
  insulin and carbs. But Dexcom is 3 h late there too, and Libre writes nothing. Not a reason to build an iPhone app; if there is
  one some day, its first job is showing Sukrara's glucose, and this comes with it.
- A Mac with a Dexcom has [Dexcom Share](56-dexcom-share.md); with a Libre, LibreLinkUp.

### What people ask for

Carbs from the food app, so as not to log twice: [Juggluco #498](https://github.com/j-kaltes/Juggluco/issues/498) (October, picked up again on
18 December); its author is wary of doubles. Loop did it and turned it off by default, against *"unexpected insulin"*
([LoopDocs](https://loopkit.github.io/loopdocs/faqs/apple-health-faqs/)); a meal edited in MyFitnessPal counted twice there
([Loop #243](https://github.com/LoopKit/Loop/issues/243)). Nobody was found asking for live glucose from Health Connect, and the only
glucose requests found are for **writing** it. So the import rests on judgement, not on demand.

## The person's way through it

Marta wears a G7, had it linked to her phone's health app all year, and installs Sukrara today.

| Moment | What happens |
|---|---|
| Finding it | setup's last step › *Import history*; Settings › Share with apps › Import history; Share with apps › Health Connect has a row to it; Settings' search |
| Allowing | *Health Connect* → Android's sheet: read glucose, past data |
| Seeing | the apps that saved glucose, each with how many readings and since when. All are off, and the page says to turn on only the ones with her own glucose; a meter's and Lingo's are greyed with the reason |
| Choosing | she turns on what is hers (a child's Dexcom app on a parent's phone writes there too), then *Import* |
| Importing | the card every import has: the day it got back to, readings counting up, *Stop* |
| After | the graph and the metrics have her year. Nothing rings |
| Days later | the phone was off a morning: next time she opens Sukrara, the hole is filled, without a word |
| New phone | she moves Health Connect over with the phone's data, installs Sukrara, allows it: *Sukrara* is the first app on the list |
| Changing her mind | an app's switch off: nothing more comes from it. What came in stays, until *Delete what came from Health Connect* |

**States and exits** (as built: [FEATURES.md](FEATURES.md#import-history)): *not allowed yet* → allow, or Back · *refused* → *Open Health Connect*, or Back · *only Sukrara's own* → import them,
allow the rest · *the last 30 days only* → import, *Allow past data* · *no app saved glucose* → how to turn it on in the Dexcom
app, Back · *ready* → choose, *Import* · *importing* → *Stop* (what came stays) · *imported* → *OK*, import again, turn apps off ·
*permission taken away* → the page asks again; what is here stays · *another import runs* → greyed · *not on this phone* → greyed
· *someone else's glucose shown* → *Import history*'s own note.

## Decisions

| # | Decided | Why | Instead of |
|---|---|---|---|
| D1 | **Not a source**, on any platform: it isn't in *Choose source* and never feeds an alert | a glucose of 3 hours ago in the card's place is a danger, and *late* on every reading teaches people to ignore *late*. An app that is on time today can be 3 h late after an update, and Health Connect wouldn't say so | a source with a warning · live only for the apps known to be on time: Juggluco is a source already, and xDrip+ and GlucoDataHandler pass on what Sukrara reads itself |
| D2 | One more way in *Import history*, through the same path and rules | doubles, the last 15 minutes, never uploading and *Stop* are solved and tested there | its own store or page of records |
| D3 | **The person sees the apps and picks**; none is on before (changed after the review) | Health Connect doesn't say whose glucose it is. Two apps may carry one sensor, a meter's fingerstick in a sensor's line draws a spike that never was | everything at once · asking about each reading |
| D4 | An app is a sensor's when it has 12 readings or more and most are at most 16 min apart; capillary and typed values never count | GlucoDataHandler doesn't say it is interstitial fluid, and what the Dexcom apps say isn't known. A fixed list of apps would miss the next one | a list of packages (kept only for Lingo, whose lows are missing) |
| D5 | Holes fill **when Sukrara is opened**, at most every 15 min, looking at the last 7 days | nobody looks at yesterday's hole with the app closed; and no background permission to explain. 7 days forgive an app that wrote late | *Changes* tokens: they expire, need a fallback and find the same readings · the background |
| D6 | It never adds a reading **newer than the source's last one**, by itself or when the person starts it (changed when it was built) | the newest reading is what *No data* counts from: an imported one would quiet the alarm of a dead source. What is left out comes in by itself once the source reads again | the 15-minute rule alone · only by itself, as first decided: an import by hand from an app that writes at once would have quieted it too |
| D7 | What is edited or deleted there later doesn't change what is here | clearing an app's data or uninstalling it must not empty Sukrara's history. The import's rule: what is stored wins | following deletions, by keeping each record's id |
| D8 | One app after another, the fullest first; Sukrara's own before all | by time alone, two apps whose clocks differ by 2 to 3 min would draw two lines | one batch sorted by time |
| D9 | **Carbs wait.** When built: the treatment form offers *42 g · MyFitnessPal*, for what a food app **wrote** in the last hour; a tap fills the field, the person's time stays | carbs that appear alone are carbs nobody checked, at a time nobody ate; they would go on to LibreView, Nightscout and a loop | importing them, as Loop did |
| D10 | Imported readings are never written back or uploaded | already so for every import: no circle through Health Connect | — |

## Left out

| What | Why | What would unblock it |
|---|---|---|
| Carbs in the treatment form | D9; a third permission for Play | on one phone with Cronometer, YAZIO or MyFitnessPal: how long after saving a meal its record appears (`lastModifiedTime`) |
| Exercise, sleep, steps on the graph | a feature of its own, not a source | an issue with the person's question behind it (the low after sport) |
| The background permission | D5 | someone whose follower needs the hole filled with the phone in a pocket |
| Apple Health's export file | an XML of everything the iPhone ever recorded, for a move done once | someone who moves from an iPhone |
| Writing carbs or insulin there | decided in #124 | a Health Connect insulin record |
| Everything Sukrara has, on a new phone | Health Connect holds glucose only | #333 (one copy of everything) |

## Untested, and how to test it

On the emulator with made-up records: all of it but the makers' apps. On a real phone, 10 minutes:

1. Your phone, *Write glucose to Health Connect* on: open the page before allowing anything. *Sukrara* must be there with its
   readings, also older than 30 days (the code and the documentation don't say it with the same words).
2. A phone with a Dexcom app: turn on its *Connections › Health Connect*, look after 3 h. Do the days before come too?
   Which specimen does it say? What does it write for LOW?
3. The phone's language in Spanish: is it *Health Connect* or *Salud conectada* in Settings? Sukrara's texts say *Health Connect* today.

---

# In Sukrara

Built on Android on 2026-12-23, *not walked on a phone yet*. After its review the same evening: deleting, no app on by itself, unfinished
imports, the counts. **Added**: the page, its row on Import history and on Share with
apps › Health Connect, the import, the fill when Sukrara is opened, the debug command `HEALTHCONNECT_FAKE`. **Left out**: the
table above. What differs from the plan below:

| | Planned | Built | Why |
|---|---|---|---|
| D6 | only by itself | the person's import too, and the next fill goes on from where it had to stop (`held` in `fill.json`), also after more than 7 days | it would have been a new way to put off *No data* |
| D6, before a first reading | — | a source that started and never gave a reading: nothing newer than its start | *No data* counts from the start then (#354) |
| D6, after the clock is set back | — | a reading of the clock from before isn't the source's last one; with none left, nothing comes in until it reads. What came in from Health Connect is left out like the phone's own | those are ahead of the clock (#355): the import would have gone up to 15 minutes ago, and a filled hole would have hidden every new reading |
| The card | the day it got back to | that and a bar that knows its end | the page has counted the readings already |
| Treatments in the card | "Added 8,640 readings and 0 treatments" | "Added 8,640 readings" | Health Connect has none |
| The fill | when Sukrara comes to the front | 10 s after | the source's own readings come first, so the hole is known |
| Allowing on Google Play | — | *Allow Sukrara in Health Connect* asks for writing | Android gives an app its own records with that permission |
| *Open Health Connect* | a button | the row *Health Connect* with the open icon | as Share with apps › Health Connect has it (SETTINGS.md §7) |
| Before the first import | a sensor's app on | every app off, Sukrara's own too, and *Turn on only apps with your own glucose* above them | nothing tells whose glucose an app has, and a wrong *on* fills a parent's history with the child's. Comparing its readings with the source's would tell sometimes, never at a first setup, when people import |
| An app that isn't on the page | — | keeps its switch (`choice.json`) | with reading taken away, or nothing in the last 30 days, the next import turned it off without a word |
| Taking it out again | "what came in stays" | *Delete what came from Health Connect* (below) | the review of PR 3 |
| An import that didn't finish | nothing filled, and the row said it did | its apps' last 7 days fill all the same, and the row says to import again | what the row says must be true |
| The card's counts | "already here" for all that was left out | what this import had one close enough for is counted apart: *Sukrara keeps one reading every 3 minutes* | on a new phone it said that two thirds were already there |
| Too few readings to tell | "No sensor readings" | their own reason, *look again later* | a Dexcom app has 6 half an hour after its first one |
| Asking Health Connect | — | 30 s without an answer is an error; the permission to read is checked around every page | a call that never comes back held the import until *Stop* and every later fill; without that permission Health Connect answers with Sukrara's own records and no error |

## Taking it out again

A father wears a sensor and has his daughter's Dexcom app on his phone. He turned it on, or Sukrara's own records are those of who had the
phone before.

| Moment | What happens |
|---|---|
| Noticing | highs on the graph on nights that weren't his, a changed average, or the card right after the import: "Added 8,640 readings" |
| Looking | where it came from: the import's page (Import history › Health Connect, Share with apps › Health Connect, Settings' search for *delete imported*). *Delete what came from Health Connect* is there with how many and from when to when, whatever Health Connect allows now |
| Asked | what goes, that the rest of the history stays, that every app is turned off, that Health Connect keeps its own, and that followers' devices keep what they have |
| Going | the readings with the id `import-health`, in parts of 5,000, so a new reading never waits. Every app is off before the first one goes: ended in the middle, nothing comes back and the row offers the rest. If the history's file was damaged and its rows are still coming back (#315), these stay out |
| Staying | the sensor's own, other imports, every treatment |
| After | graph, metrics, reports, export, watch and local servers without them at once. The card and *Last import* go too. The page is as before the first import |
| Back again | he turns on the right app and imports: only what Health Connect still has |

**All of it, not one app.** Every app's readings are stored under one id, and the history's database has no place for the app's name (another
version of it starts empty). Two apps on, one of them wrong: delete, then import the right one; it takes a minute. An id per app
(`import-health:com.dexcom.g7`) would allow one alone, for a new kind of id in both apps and the contract.

**The word is *Delete*.** The glossary keeps *Remove* for taking something out of a list, and *Delete* for a history.

**Followers.** They get only the last 24 hours at any time, an imported reading among them. Deleting sends those hours again without it
(PROTOCOL-v2), so a new follower and the relays don't have it. A device that stored it keeps it, as after any correction: a follower never
removes readings, because an hour that arrives half full (the wearer's phone just restarted, still locked) would empty
its history. The question says so. Changing that is a change of the sharing format in both apps, not of this import.

**Another import after this one.** What Tidepool, a file or an account brought for the same minutes was left out as already here. After deleting,
those minutes are empty: import from there again. It adds only what is missing.

**Left out**: an *Undo* (importing again is one, as long as Health Connect has them) and the same row for the other imports: a file or an account is one
person's.

---

# For the builders

Android alone. Do the Mac's one line in the same change, or its contract test fails.

## Files

Paths under `apps/android`; `…` = `src/main/kotlin/app/mauri/sukrara`.

| Where | What |
|---|---|
| `core/model/…/core/model` | `Reading.kt`: `import-health` in `SourceId.Imported`; `storage/HistoryImport.kt`: `ImportSource.HealthConnect("health")`; `ReadingRankTest` then passes the new cases |
| `apps/macos/Sources/SukraraCore/Model/Source.swift` | `"import-health": .imported` |
| `integrations/…/integrations/healthconnect` | new `HealthConnectHistory.kt` (pure: `apps.json`, `import.json`, `fill.json`), `HealthConnectImportPage.kt`; `PlatformHealth.kt` learns to read; `HealthConnectPage.kt`: a row to the import, and its introduction |
| `integrations/…/integrations/history` | `HistoryImporter.kt`: `launchHealthConnect(apps)` like `importTidepool`, page by page, newest first; `ImportPage.kt`: the row in a new first group |
| `integrations/src/main/AndroidManifest.xml` | `READ_BLOOD_GLUCOSE`, `READ_HEALTH_DATA_HISTORY`, each with its why. Q1's recommendation: `app/src/play/AndroidManifest.xml` removes both, and `tools/check/allow.json` lists them in `permissions` and in `play_permissions` › `remove` |
| `app/…` | `SukraraNavigation.kt` (the page), `AppsSearch.kt` + keywords (*Dexcom, health, salud conectada*), the fill when home comes to the front; `Store.kt` of each flavor says whether other apps can be read |
| `core/data/…/settings/SettingsTransfer.kt` | `healthConnect.importApps` in `KEPT`: *needs this phone's Health Connect permissions* |
| `src/debug` | `HEALTHCONNECT_FAKE`: made-up records of four apps in the store behind `HealthStore`; into docs/DEVELOPMENT.md and `ALL_DEBUG` in `tools/check/selftest.sh` |

Tests: `HealthConnectImportTest` over the three files (every record through the real `HistoryImport.readings`), the importer against a
fake `HealthStore`, `ManifestTest`. Name it in both contract READMEs, which say *nothing yet*.

## Rules

- `apps.json` › `access` says which page: `ask`, `refused`, `own`, `recent` (30 days), `all`, `unavailable`. Read the permissions again each
  time the page comes back. Android shows its sheet twice at most, then answers *no* at once: that is `refused`.
- Ask for *read glucose* and *past data* in one request. One can be given without the other; *past data* alone is nothing.
- Read per app (`addDataOrigins`), so that one app's readings are whole before the next's.
- `healthConnect.importApps` is written at *Import*, not when the page opens. After the first import a switch counts at once.
- A fill says nothing: no card, no *Last import*. The time of the last look is kept only when every page of it was read.
- Not the CareLink fill's rules (`fill.json` one folder up): this reads the phone itself, so days aren't asked for or settled.

## Texts

*(reuse)* = the text is there already.

| Where | English | Español |
|---|---|---|
| Import history, first group | On this phone | En este móvil |
| Row | Health Connect | Health Connect |
| its summary, not allowed yet | Glucose that other apps saved on this phone, also from before Sukrara | La glucosa que otras apps guardaron en este móvil, también de antes de Sukrara |
| allowed | 3 apps on. Missing readings come in when you open Sukrara | 3 apps activadas. Las lecturas que faltan entran al abrir Sukrara |
| unavailable | Not available on this phone *(reuse)* | No disponible en este móvil *(reuse)* |
| Page, title | Import from Health Connect | Importar de Health Connect |
| introduction | Only history, never live glucose: some apps save it 3 hours late. | Solo historial, nunca glucosa en directo: algunas apps la guardan con 3 horas de retraso. |
| Allow, button | Allow reading glucose | Permitir leer la glucosa |
| refused | Health Connect doesn't let Sukrara read glucose | Health Connect no deja a Sukrara leer la glucosa |
| its button | Open Health Connect | Abrir Health Connect |
| 30 days, row | Allow past data | Permitir datos anteriores |
| its summary | Now only the last 30 days can come in | Ahora solo pueden entrar los últimos 30 días |
| Group of apps | Apps that saved glucose | Apps que guardaron glucosa |
| an app's summary | 8,640 readings since 23 Nov 2026 | 8.640 lecturas desde el 23 nov 2026 |
| Sukrara's own | 43,200 readings Sukrara saved here since 3 Aug 2026 | 43.200 lecturas que Sukrara guardó aquí desde el 3 ago 2026 |
| greyed, meter or few | No sensor readings: fingersticks don't come in | Sin lecturas de un sensor: las glucemias capilares no entran |
| greyed, Lingo | Lingo saves only 55 to 200 mg/dL, so your lows would be missing | Lingo solo guarda de 55 a 200 mg/dL, así que faltarían tus glucosas bajas |
| greyed, Google Play version (Q1) | The Google Play version of Sukrara can't read other apps yet | La versión de Google Play de Sukrara aún no puede leer otras apps |
| an app that is gone | An app that isn't on this phone any more | Una app que ya no está en este móvil |
| above the switches | Turn on only apps with your own glucose | Activa solo apps con tu propia glucosa |
| empty | No app has saved glucose here | Ninguna app ha guardado glucosa aquí |
| its text | In the Dexcom app, turn on Health Connect in Connections: its readings arrive 3 hours late. The Libre apps don't save here: import from LibreView. | En la app Dexcom, activa Health Connect en Conexiones: sus lecturas llegan con 3 horas de retraso. Las apps Libre no guardan aquí: importa de LibreView. |
| Button | Import | Importar |
| Running · done | Importing from Health Connect… · Imported from Health Connect | Importando desde Health Connect… · Importado desde Health Connect |
| Share with apps › Health Connect, row | Import from Health Connect | Importar de Health Connect |
| that page's introduction, last sentence stays true | Only readings from this phone's own sensor go in *(reuse)* | *(reuse)* |

The values in Lingo's line follow the person's unit (3.1 to 11.1 mmol/L). *Conexiones* is what Dexcom Share's texts call it too
([56](56-dexcom-share.md)).

## Traps

- **An id nobody declared ranks as a sensor** (`ReadingRank.of`): with `import-health` missing from `Imported`, history would replace real
  readings and be uploaded. Add the id before anything stores under it.
- **A read from the background answers only Sukrara's records, without an error**: it looks like *Dexcom has nothing*. Read while Sukrara is on
  the screen or its monitoring service runs; otherwise wait, and don't count the look as done.
- **Two factors for one unit**: Google's library stores 100 mg/dL as 100 / 18, Sukrara reads with 18.0182. Rounded, it comes back the same
  up to 400; never truncate.
- **The last 15 minutes and D6 are two rules**, and this import follows both. Tidepool's and a file's follow the first
  alone and can so delay *No data*: [#324](https://github.com/mauriciabad/sukrara/issues/324).
- **Names and icons of other apps** need `<queries>`: one `intent` (`VIEW_PERMISSION_USAGE` with the category `HEALTH_PERMISSIONS`) shows every
  app that uses Health Connect. List it in `allow.json`.
- Health Connect's *data sources and priority* sorts totals (steps), not glucose records: they all come.
- LO and HI: Sukrara doesn't write them, so its own history comes back with holes at the worst lows. Say nothing of 100 %.
- Records of a phone set to another time: they carry UTC. Use the instant, not the zone.

## What changes with it, in the same change

`docs/FEATURES.md` (*Import history*, *Share with apps*, *Not included*: Juggluco does write carbs now), `docs/QA.md` Q14 and Q23, README,
the website's Features and Android pages, and what stops being true: **privacy page** and docs/20 say *"Sukrara reads nothing from
Health Connect"* (en and es), and docs/20's Play answers. For the *Health apps* form: *"Reads the glucose other apps saved in Health Connect,
only from the apps the person picks, to show their past readings on the graph and in reports. Off until they ask for it. The
readings stay on the phone and reach only the followers they invited."* A change file for Android.
