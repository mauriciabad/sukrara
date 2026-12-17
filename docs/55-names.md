# 55 — Names: why the glossary says what it says

*2026-12-16 · decision · issue #319 · every app, the website, the store texts and the docs*

[`GLOSSARY.md`](../GLOSSARY.md) has the names; this is why the less obvious ones were chosen and who else uses them.
The words of the makers people already know come first, then other apps', then a plain word of Sukrara's own. The owner
approved the names on 2026-12-16. To change one, change the glossary first, then its reason here.

## The choices

| Name | Instead of | Why |
|---|---|---|
| **No readings · Sin lecturas** | no data, signal loss | Says what is missing in the word Sukrara uses for a glucose value, and leaves *no pump data* for the pump. xDrip4iOS, AAPS and xDrip say nearly the same. *Signal loss* is the best-known name (Dexcom, Libre, CamAPS, SED) but is wrong when the internet or the other phone is the cause; search finds it |
| **Alert level · Nivel de alerta** | threshold, limit | Dexcom's "nivel de alerta" and Abbott's "alarm level". Plain in both languages. *Limit* (Medtronic) is too close to the ranges |
| **Repeat every, Repeat less, Repeat as usual · Repetir…** | remind less, avisar menos, recordar menos | CamAPS, Dexcom, MiniMed Mobile and xDrip call the interval *repeat*. The button is Sukrara's own, so it takes the same verb. *Remind* is left for reminders, which are planned |
| **Automatic mute · Silencio automático** | quiet times, quiet rules | No maker has it. One verb, *mute*, for one effect; *automatic* says who did it. *Quiet times* reads like hours of the day |
| **Delete · Eliminar** | borrar | Android's and macOS's own word, Loop's and Juggluco's. *Borrar* stays for emptying a field, as in Android |
| **Baja, alta, muy baja, muy alta** | bajo, alto, for a range | They describe the glucose, in the value, the alert and the range. MiniMed Mobile, Omnipod 5 and Abbott Spain; clinical reports say *bajo, alto* |
| **Recent activity · Actividad reciente** | Log · Registro, for what Sukrara did | Your log is your treatments. Decided with *Help and feedback* (#312), which shows the same thing; our own words |

**In the code:** types, functions, files and string keys take the glossary's words when their area is next touched.
Setting ids, stored keys, the sharing format and the watch format keep their names, because renaming one breaks a format
or puts a setting back to its default. `contracts/README.md` will list both names of each, with the first rename.

## Settled, because the sources agree

| Name | Instead of | Who says it |
|---|---|---|
| **Fuente** (source) | origen | xDrip, xDrip4iOS, AAPS, Nightscout, Trio. No app says *origen* |
| **Calentamiento, Calentando el sensor** | calentándose, se está preparando | Omnipod 5, AAPS, SED. With a time, *Sensor listo en…*, as Abbott, Omnipod 5 and Juggluco |
| **Sensor finalizado** | sensor terminado | Omnipod 5, MiniMed Mobile. *Caducado* also means an unused sensor out of date |
| **Graph · Gráfica** | chart, gráfico | One word in each language, since [35](35-settings-organisation.md) §7 |
| **Sin monitorizar** | sin vigilancia | CGM in Spanish is *monitorización continua de glucosa* (SED) |
| **Predeterminado** | por defecto | Android, Medtronic, Omnipod 5 |
| **Hidratos** | carbohidratos | Spain's Health Ministry, Medtronic |
| **Pluma** | bolígrafo | Novo Nordisk Spain, xDrip, Juggluco |
| **Purgado** | purga, cebado | Health Ministry, xDrip. *Cebado* is a pump's |
| **Glucemia capilar, glucómetro** | medidor | Health Ministry, SED, SEMERGEN. *Medidor* doesn't say of what |
| **Long-acting insulin · Insulina lenta** | long insulin | Dexcom, Medtronic; in Spanish, what people and the Health Ministry say |
| **Bajada rápida, subida rápida** (the alerts) | bajando rápido | xDrip4iOS. The trend keeps the verb: *bajando rápido* |
| **En directo** | en vivo | macOS, xDrip4iOS. Android's *Live Update* keeps Android's name |
| **Mini widget** (Garmin's glance) | vistazo | Garmin's Spanish manual, always |
| **Difusión a apps** | avisos a apps | Juggluco. Nothing is being warned about |
| **Relé** | relay | Nostr's own guides in Spanish |
| **Sustituir** | reemplazar | Omnipod 5. For a sensor, *cambiar*: MiniMed Mobile and people |
| **Registrar** | anotar, apuntar | Loop, and the same root as *Registro* |
| **Iniciar sesión** | entrar | Android, macOS, MiniMed Mobile |

## Our call between good words

| Name | The other word | Why |
|---|---|---|
| **Alert · Alerta** | alarm: Libre, Juggluco, Nightscout | Dexcom, Medtronic and xDrip4iOS say *alert*; *alarm* is left for the pump's sound and for *like an alarm* |
| **Móvil** | teléfono: Android | What people in Spain say. Tandem's and SED's Spanish guides have it more often, and most of Sukrara already did |
| **Where alerts ring · Dónde suenan las alertas** | alert sources | *Source* is where glucose comes from. Ours |
| **Mini graph · Minigráfica** | sparkline | Jargon; xDrip4iOS has *Mini-Chart* |
| **Import your history** | bring back, recuperar | The same thing as *Import history*, and *recuperar* reads as the recovery code |
| **Very good · Muy bien** | tight range | Decided in [39](39-metrics.md): it needs no explaining. *Tight range* is in its help, search and the report |
| **Extremely high** | urgent high | Clearly above *very high*; *urgent* sounds like an order |
| **Follower · Seguidor** | cuidador (LibreLinkUp) | Dexcom, CamAPS, xDrip and xDrip4iOS. A partner or a friend isn't a carer |
| **Treatment · Tratamiento**, notes too | event: Dexcom, Medtronic | xDrip, AAPS, Nightscout |
| **Esfera** (the watch face), **Fondo** (Aura's dial) | pantalla del reloj | *Esfera* is what people and Garmin's store page say, so the dial needed another word |
| **Secreto de la API** | API secret, secreto de API | One of the four forms Sukrara had |
| **Reactivar** (unmute) | dejar de silenciar (Android) | Short enough for a button |
| **Sukrara**, feminine in Spanish | un Sukrara | *La app Sukrara* |
| **Overview · Vista general** (docs and code only) | card, glucose view, dashboard | No maker or app we read has one word for the glucose, the metrics and the graph wherever they show: they name the place and its parts. So a person reads what is shown, and we keep one word for ourselves. *Glucose view* leaves out the insulin and the pump; *card* is any box on a screen, as in Dexcom's guide; *status* is the pump's; *resumen* sounds like the report; *panel* is the Mac's |
| **Graph and metrics · Gráfica y métricas** (the guide) | card guide, what the symbols mean | Inside *Guides* it only has to say what it is about. Search still finds it by *symbols* and *legend* |

Plain words of ours, with nothing like them outside: *ring, rewards, time in range column, mute line, status icons, old reading, pen read, take over the sensor, untested, late, how you appear, sharing identity, tell my
followers, like an alarm, sound pack, alert reliability, fine-tuning, high that won't come down, pill, same as the app*.

## Pumps

Approved with #315. The pump's own word wins on a live state; these are Sukrara's, for every pump.

| Name | Instead of | Why |
|---|---|---|
| **Insulin suspended · suspendida**, **stopped · detenida** | paused, parada | Two things on a MiniMed 780G: a person suspends, a fault stops. Loop, Trio, AAPS and Medtrum suspend too; *paused* is Omnipod's |
| **Basal at 0 · Basal a 0** | pump holding insulin back | No maker says *hold back*. What they share is *basal* and *0* |
| **Auto mode · Modo automático** | automation, closed loop | MiniMed Mobile, CamAPS, Medtrum, SED |
| **Exit in 3:20 · Salir en 3:20** (780G) | Safe Basal | What the pump shows. *Safe Basal* is the 670G's name; CareLink still sends it as a code |
| **Infusion set · Equipo de infusión** | set, cánula, catéter | Medtronic, Tandem and Accu-Chek in Spanish |
| **Reservoir · Reservorio** | insulin left | Most makers, and it can't be taken for the active insulin |
| **Insulin rate · Tasa de insulina** | ritmo | *Tasa* in all but two sources; not *basal*, which would leave out the corrections in it |

## Sources

- **App texts**, from the apps' own string tables:
  [MiniMed Mobile 3.3.0](https://play.google.com/store/apps/details?id=com.medtronic.diabetes.minimedmobile.eu), Guardian
  Connect 3.5.0, [Omnipod 5 4.1.0](https://play.google.com/store/apps/details?id=com.insulet.myblue.pdm),
  [CamAPS FX 1.4](https://camdiab.com/) ·
  [xDrip+](https://github.com/NightscoutFoundation/xDrip/blob/master/app/src/main/res/values-es/strings-es.xml) ·
  [xDrip4iOS](https://github.com/JohanDegraeve/xdripswift/tree/master/xDrip/Storyboards/es.lproj) ·
  [AAPS](https://github.com/nightscout/AndroidAPS/blob/master/core/ui/src/androidMain/res/values-es-rES/strings.xml) ·
  [Juggluco](https://github.com/j-kaltes/Juggluco/blob/primary/Common/src/main/res/values-es/strings.xml) ·
  [Nightscout](https://github.com/nightscout/cgm-remote-monitor/blob/master/translations/es_ES.json) ·
  [Loop](https://github.com/LoopKit/Loop/blob/dev/Loop/Localizable.xcstrings) ·
  [Trio](https://github.com/nightscout/Trio/blob/main/Trio/Sources/Localizations/Main/Localizable.xcstrings)
- **Makers' guides:** Dexcom [G7](https://dexcompdf.s3.us-west-2.amazonaws.com/en-us/G7-15-CGM-Users-Guide.pdf) and
  [in Spanish](https://dexcompdf.s3.us-west-2.amazonaws.com/en-es/G7-CGM-Users-Guide.pdf) · Libre 3
  [manual](https://freestyleserver.com/Payloads/IFU/2026/q2/ART48742-103_rev-A.pdf) and
  [in Spanish](https://freestyleserver.com/Payloads/IFU/2024/q4/ART51302-004_rev-A.pdf) ·
  [MiniMed 780G](https://www.minimed.com/content/dam/documents/user-guides/us/en-us/minimed-780g-system-user-guide.pdf) ·
  [Tandem Control-IQ, Spain](https://www.novalab.es/sites/novalab/files/2025-12/guia-usuario-control-iq-7-8-1.pdf) ·
  [CamAPS FX, Spain](https://www.aemps.gob.es/informa/notasInformativas/productosSanitarios/2025/NI-PS-59/128489_IFUes.pdf) ·
  [NovoPen, Spain](https://www.novonordisk.es/content/dam/nncorp/es/es_es/instrucciones-de-uso/tarjeton-pacientes-np6-echo-plus.pdf) ·
  [Garmin fēnix 8, Spanish](https://www8.garmin.com/manuals/webhelp/GUID-EECCAC99-90D6-4AB1-9A3A-EC433D3365E2/ES-XM/fenix_8_Series_OM_ES-XM.pdf)
- **The screen with the glucose** (*overview*), read in the guide unless it says otherwise, PDF pages:
  [Dexcom G7 15 Day](https://dexcompdf.s3.us-west-2.amazonaws.com/en-us/G7-15-CGM-Users-Guide.pdf) p. 30, "The tabs are
  divided into cards. The first card in the Glucose tab shows your current glucose information", and p. 80, its Android
  notification, *Quick Glance*; [in Spanish, US edition](https://dexcompdf.s3.us-west-2.amazonaws.com/en-es/G7-CGM-Users-Guide.pdf)
  p. 39 *tarjetas*, p. 98 *Vista rápida* ·
  [MiniMed Mobile](https://www.minimed.com/content/dam/documents/en-us/MiniMed-Mobile-App-User-Guide.pdf.coredownload.inline.pdf)
  p. 16, "The Home screen shows an overview of data received from the pump", in two areas, "the status area and the
  graph" · [Omnipod 5](https://www.omnipod.com/sites/default/files/Omnipod-5_User-guide-1-0.pdf) §3.5, Home screen with
  the tabs DASHBOARD, INSULIN and POD INFO; its app in Spanish, PANEL DE CONTROL ·
  [Libre, in Spanish](https://freestyleserver.com/Payloads/IFU/2024/q4/ART51302-004_rev-A.pdf), "La pantalla de inicio
  muestra su glucosa actual, la flecha de tendencia de glucosa y el…". Through a summary of the page:
  [AAPS](https://androidaps.readthedocs.io/en/latest/DailyLifeWithAaps/AapsScreens.html) "Status block", "Main graph";
  [Trio](https://triodocs.org/usage/interface/) "Current Status", "Graph and History";
  [Loop](https://loopkit.github.io/loopdocs/setup/displays/) "Heads-Up Display", "Charts";
  [Nightscout](https://nightscout.github.io/nightscout/discover/) "main page", "pills". Only from search results: Tandem
  in Spanish, *pantalla de inicio* and *pantalla de estado actual*
  ([guide, Spain](https://www.novalab.es/sites/novalab/files/2022-08/guia-de-usuario-tandem-tslim-x2-control-iq-version-7.4.pdf)),
  and Android's At a Glance, *De un vistazo*, from the press
- **Clinicians, Spain:** SED's [CGM guide 2026](https://www.sediabetes.org/wp-content/uploads/GTTAD_GUIA_MCG_2026_vF.pdf)
  and [closed-loop guide 2025](https://www.sediabetes.org/wp-content/uploads/GTTAD_GUIA_SAC_2025_vF.pdf) ·
  [SEMERGEN](https://semergen.es/files/docs/grupos/diabetes/guiarapidadeMonitorizaci%C3%B3nContinua.pdf) ·
  [Health Ministry, children's diabetes](https://www.sanidad.gob.es/areas/calidadAsistencial/estrategias/diabetes/docs/Lo_que_debes_saber_sobre_la_diabetes_en_la_edad_pediatrica.pdf)
- **Platforms:** Android's [Settings](https://android.googlesource.com/platform/packages/apps/Settings/+/refs/heads/main/res/values-es/strings.xml)
  and [SystemUI](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/packages/SystemUI/res/values-es/strings.xml)
  in Spanish; macOS's own tables · [nostr.how](https://nostr.how/es/what-is-nostr) for *relé*

**Not verified:** the Spanish Dexcom guides are the US edition, and the Libre 3 one doesn't say its country. LibreLinkUp's,
Sugarmate's and Gluroo's apps weren't read, nor xDrip+'s name for its main screen. Android's own Spanish name for *Live Updates* comes from the press, which
writes both *en vivo* and *en directo*.
