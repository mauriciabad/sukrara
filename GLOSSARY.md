# Sukrara

The words Sukrara uses for glucose, insulin and the people around them, in English and Spanish (Spain). Each thing has
one name, the same in the apps, the website, the store texts and the docs. When a live state comes from a pump, that
pump's own word wins (*SmartGuard*, *Temp Target*). In Spanish Sukrara is feminine, like *la app*: *está lista*, *una
Sukrara más nueva*.

Why the less obvious names were chosen, with their sources: [docs/55](docs/55-names.md).

**How to read an entry:** the name in English · in Spanish, what it is, and the words to avoid for it, again English ·
Spanish. A word to avoid in **bold** is wrong in any sense; the others are wrong only for this thing. Brackets are
remarks. `tools/check` (`words`) reads these lines and lists the ones a new or changed text has.

## People

**You** · tú:
The person holding the device. Never "the user".
_Avoid_: user, patient · usuario, paciente

**Wearer** · quien lleva el sensor:
The person whose glucose it is. Only in the docs: in the apps, "you" or the person's name.
_Avoid_: patient, host, owner · paciente, portador

**Follower** · seguidor:
A person, or a device of one, that sees the wearer's glucose through Sukrara.
_Avoid_: caregiver, viewer, guest · cuidador, observador

**Care partner** · cuidador:
A person CareLink lets see a pump's data. CareLink's word, only for CareLink accounts.

**Care team** · equipo médico:
The professionals who treat the wearer. **Clinic** · clínica is where their data goes.
_Avoid_: healthcare provider, HCP

## Glucose

**Reading** · Lectura:
One glucose value at one moment. What a pen sends is a *pen read*, never a reading.
_Avoid_: measurement, scan, sample · medición, dato

**Range** · Rango:
A span of glucose with its own name and colour: very low, low, in range, high, very high, extremely high · muy baja,
baja, en rango, alta, muy alta, extremadamente alta. In Spanish always feminine, like *glucosa*: the value, the range
and the alert.
_Avoid_: band, zone, target range, hypo, hyper · banda, zona, rango objetivo, hipo, hiper

**Very good** · Muy bien:
The middle part of *in range*, 70 to 140 mg/dL unless changed. Clinics call it *tight range* · *rango estrecho*.
_Avoid_: tight range (fine in help, search and the report)

**Extremely high** · Extremadamente alta:
The highest range, above *very high*.
On a watch, where the whole word doesn't fit: *Extrem. alta*.
_Avoid_: urgent high · alta urgente

**Time in range** · Tiempo en rango:
The share of readings that were in range over a period.
_Avoid_: TIR (fine in search)

**Above range, below range** · Por encima del rango, por debajo del rango:
The share of readings higher, or lower, than *in range* over a period.

**Average glucose** · Glucosa media:
The mean of the readings over a period.
_Avoid_: mean glucose · promedio

**GMI** · GMI:
The A1c that the average glucose points to, in percent.
_Avoid_: estimated A1c (as its name; fine in its explanation)

**Variability** · Variabilidad:
How much glucose swings around its average, in percent.
_Avoid_: CV (fine beside the name), standard deviation · coeficiente de variación

**Goal** · Objetivo:
The value a number such as time in range should reach. A pump's *Temp Target* is another thing.
_Avoid_: target · meta

**Trend** · Tendencia:
How fast and in which direction glucose moves: steady, rising, rising fast, rising very fast, falling, falling fast,
falling very fast · estable, subiendo, subiendo rápido, subiendo muy rápido, bajando, bajando rápido, bajando muy rápido.
_Avoid_: rate, slope, very fast rise · velocidad, **subida brusca**, **bajada brusca**

**Trend arrow** · Flecha de tendencia:
The arrow that shows the trend.

**LO, HI** · LO, HI:
What a sensor sends when glucose is below or above what it can measure.

**Old reading** · Lectura antigua:
A reading too old to act on, shown grey and struck through.
_Avoid_: stale, outdated · obsoleta

**Fingerstick** · Glucemia capilar:
A glucose test with a drop of blood, read by a **meter** · glucómetro.
_Avoid_: blood test, BG (only where the pump says it) · prueba de sangre, medidor

**Compression low** · Falsa baja por compresión:
A low that isn't real, from lying on the sensor. Only in the docs.

## The overview

**Overview** · Vista general:
Glucose, its trend arrow, the metrics and the graph, drawn the same everywhere. Our word for it in the docs and the
code. To a person, say what it shows: *your glucose*, *the graph*. Only a text that has to mean all of it says
*overview*.
_Avoid_: card, tile, dashboard · tarjeta, panel

**Graph** · Gráfica:
Glucose over the last hours. Any other graph says what it is of: *active insulin graph*.
_Avoid_: **chart**, plot · **gráfico**

**Mini graph** · Minigráfica:
A small line of the last hours, with no scale drawn, in the menu bar, on a watch or on a song's cover in the car, where it can have axis labels.
_Avoid_: **sparkline** · **minigráfico**

**Time shown** · Tiempo mostrado:
How many hours the graph covers.

**Metric** · Métrica:
One number beside the glucose, such as time in range or active insulin: **main**, **second** and **third** · **principal**,
**segunda** y **tercera**.
_Avoid_: ring, slot, stat · anillo, hueco, estadística

**Ring** · Anillo:
The circle around a metric that shows its share. Only the drawing, never the metric. The page of its look is *Time in
range ring* · *Anillo de tiempo en rango*.

**Temporary metric** · Métrica temporal:
What takes a metric's place for a while: a pump status or the last treatment.
_Avoid_: override, badge · insignia

**Rewards** · Premios:
The laurel, flowers and crown a time in range ring earns · laurel, flores y corona.
_Avoid_: badges, medals, gamification · insignias, medallas

**Time in range column** · Columna de tiempo en rango:
The column beside the graph with the share of each range.
_Avoid_: distribution · distribución

**Last treatment** · Último tratamiento:
The newest treatment, beside the glucose while it still matters.

**Line** · Línea:
A dashed line across the graph at a glucose you choose.

**Mute line** · Línea de silencio:
The line on the graph that shows how long a treatment mutes alerts.
_Avoid_: quiet line

**Time left** · Tiempo restante:
How long something still lasts: the sensor, the infusion set, the reservoir, the battery, a mute. Beside the thing:
*3 days left* · *quedan 3 días*.
_Avoid_: remaining, life left · faltan

**Countdown** · Cuenta atrás:
A time left that changes by the minute, in the notification or on the overview.

**Shading** · Sombreado:
Colour over the graph while a pump status lasts.
_Avoid_: band, tint · banda, tinte

**Status icons** · Iconos de estado:
The small signs under the graph for what the pump was doing.
_Avoid_: states on the line · estados en la línea

**Graph and metrics** · Gráfica y métricas:
The guide to everything beside the glucose and on the graph, one example of each. On a button, *See examples* ·
*Ver ejemplos*.
_Avoid_: **card guide**, what the symbols mean, legend (fine in search) · **guía de la tarjeta**, qué significa cada
símbolo, leyenda

## Treatments

**Treatment** · Tratamiento:
Something a person took and logged: rapid insulin, long-acting insulin or carbs; a note counts too.
_Avoid_: event, entry · evento, entrada, anotación

**Add by voice** · Añadir por voz:
Saying a treatment: the microphone of the treatment form fills it in, and *Save* is a press. Its button to begin is *Speak* · *Hablar*; on the Mac it has macOS's own names: *Start Dictation*, *Stop Dictation* · *Iniciar dictado*, *Detener dictado*.
_Avoid_: dictate, listen · dictar, escuchar

**Speech recognition** · Reconocimiento de voz:
What turns what somebody says into words: the phone's own, or the service it uses for every app, by its name (*Google*).
_Avoid_: who hears you · quién te oye

**Rapid insulin** · Insulina rápida:
Insulin for meals and corrections. Short: **rapid** · **rápida**.
_Avoid_: bolus insulin, fast-acting insulin · insulina de acción rápida

**Long-acting insulin** · Insulina lenta:
Insulin that works for a day or more. Short: **long-acting** · **lenta**.
_Avoid_: **long insulin**, basal insulin, slow insulin · insulina basal, de acción prolongada

**Carbs** · Hidratos:
Carbohydrates eaten or drunk, in grams.
_Avoid_: carbohydrates · **carbohidratos**, HC, raciones

**Note** · Nota:
Words a person logs at one moment.

**Log** · Registro:
The list of a person's treatments.
_Avoid_: logbook, history, diary · diario, libro de registro

**Dose** · Dosis:
Insulin a pen or a pump gave at one time.

**Unit** · Unidad:
How insulin is counted, written with a small u: *1.6u*. Carbs are in grams: *20g*.
_Avoid_: U, IU · UI

**Bolus** · Bolo:
Insulin a pump gives at one time, for a meal or a correction. Never for a pen.

**Bolus in progress** · Bolo en curso:
A bolus the pump is still giving.
_Avoid_: **bolus going in** · **bolo entrando**

**Extended bolus** · Bolo extendido:
A bolus given partly or fully over time.
_Avoid_: slow part, square, dual · bolo cuadrado, dual

**Automatic correction** · Corrección automática:
A bolus auto mode gives by itself. Not a treatment.

## Pens

**Insulin pen** · Pluma de insulina:
A pen that injects insulin. Short: **pen** · **pluma**. Sukrara reads the ones that keep their doses, such as NovoPen.
_Avoid_: smart pen · **bolígrafo**, pluma inteligente

**Plain pen** · Pluma genérica:
The picture of a pen that isn't a maker's: one nobody chose a model and colour for, or that isn't in the list.

**Pen read** · Lectura de la pluma:
What one tap of the pen on the phone brings. Always with "pen", so it is never taken for a glucose reading.
_Avoid_: scan, sync · escaneo, sincronización

**Injection** · Inyección:
The doses a person gave at one time, priming left out.
_Avoid_: shot · pinchazo

**Priming** · Purgado:
A small dose fired into the air to check that insulin comes out. The verb is **prime** · **purgar**.
_Avoid_: test dose, air shot · purga, cebado

## The sensor

**Sensor** · Sensor:
The glucose sensor on the body.
_Avoid_: CGM, transmitter · MCG, parche, transmisor

**Warm-up** · Calentamiento:
The time after a sensor starts and before its first reading. The state is *Sensor warming up* · *Calentando el sensor*;
in a sentence, *warm-up period* · *periodo de calentamiento*.
_Avoid_: preparing, initialising · **calentándose**, preparación, iniciación

**Sensor ready** · Sensor listo:
The warm-up is over. With a time: *Sensor ready in 58 min* · *Sensor listo en 58 min*.

**Sensor life** · Vida útil del sensor:
How many days a sensor lasts.
_Avoid_: wear, session · duración, sesión

**Sensor end** · Fin del sensor:
The moment a sensor should stop giving readings, planned from its start.
_Avoid_: expiry · caducidad

**Past its end** · En tiempo extra:
The sensor's end has passed and it still gives readings, which can stop at any moment. With the time: *Sensor 9 min past
its end* · *El sensor lleva 9 min en tiempo extra*; on the card, *−9m* · *−9 min*.
_Avoid_: expired, overdue, grace period · caducado, vencido, periodo de gracia, fuera de plazo

**Sensor ended** · Sensor finalizado:
The sensor's life is over and it gives no more readings: never said while they still come. Before that, the verb is *ends* · *termina*: *termina en 3 días*.
_Avoid_: expired · **sensor terminado**, caducado

**Pair** · Emparejar:
To join a sensor, or another phone, to this device so it can read it.
_Avoid_: link, connect · vincular, enlazar

**Scan** · Escanear:
To hold the phone to a sensor, or its camera to a QR code.

**Take over the sensor** · Tomar el sensor:
To read a sensor that another app was reading, which then stops.
_Avoid_: steal, switch · relevo

**Untested** · Sin probar:
A sensor, pen, pump, app or account Sukrara should read but nobody has confirmed yet.
_Avoid_: experimental, beta

## Where the glucose comes from

**Source** · Fuente:
Where this device gets its glucose from: the sensor itself, another app, a website or another Sukrara.
_Avoid_: provider, input, uploader · **origen**, proveedor

**Choose pump**, **Choose source** · Elegir bomba, Elegir fuente:
The two lists of Settings › Source, and setup's. The pump comes first: it decides how the glucose can arrive.

**Map** · Mapa:
The small drawing of how the glucose and the pump reach Sukrara.
_Avoid_: diagram, flow · diagrama, flujo

**Its app** · Su app:
The maker's app between a sensor or pump and Sukrara, when the map can't name it.

**Not shown** · No se muestra:
A pump that is chosen and that Sukrara doesn't show, with the reason. Never *off* or *error*: nothing is broken.
_Avoid_: not on the card, hidden, withheld · no se ve en la tarjeta, oculta

**Whose pump** · De quién es la bomba:
The answer to *Is this Ana's pump?*, for a pump that can't say it.

**Don't suggest it** · No sugerirlo:
The map's no to a clinic service that could be set up.

**Live** · En directo:
Readings that arrive as the sensor makes them.
_Avoid_: real time, online · **en vivo**, en tiempo real

**Late** · Con retraso:
Readings that arrive some minutes after the sensor made them.

**Monitoring** · Monitorización:
Sukrara reading glucose and ready to alert. The opposite is *not monitoring* · *sin monitorizar*.
_Avoid_: watching, running · **vigilancia**, vigilar, seguimiento

**The Libre app** · la app Libre:
Abbott's app for the sensor, whichever of its names it has in the store.
_Avoid_: official app, LibreLink (only where it is that app's name)

**The Dexcom app** · la app Dexcom:
Dexcom's app for the sensor, whichever of its names it has in the store.
_Avoid_: official app, Dexcom Follow (another app) · la app de Dexcom

**Dexcom Share** · Dexcom Share:
Dexcom's online account that the Dexcom app sends the glucose to. Always both words: *Share · Compartir* alone is Sukrara's own.
_Avoid_: Dexcom Follow (the app that reads it), the cloud · la nube

**Nightscout site** · Sitio de Nightscout:
A person's own Nightscout website. "Site" never goes alone: an infusion set has one too.
_Avoid_: server, instance · servidor, web

## Sharing

**Share** · Compartir:
To let followers see your glucose.

**Invite** · Invitación:
The link or QR code that lets one person ask to follow you. It works once.
_Avoid_: share code · código de compartir

**Follow** · Seguir:
To see another person's glucose in your Sukrara. Asking for it is **ask to follow** · **pedir seguir a alguien**.
_Avoid_: connect, join · conectar, unirse

**Can add treatments** · Puede añadir tratamientos:
What you let a follower do in your log. *Writer* is the docs' word.

**How you appear** · Cómo te ven:
The name and picture your followers see.
_Avoid_: profile, avatar · perfil, avatar

**Sharing identity** · Identidad para compartir:
What proves to your followers that the glucose is yours, kept on your phone.
_Avoid_: account, key · cuenta, clave

**Backup** · Copia de seguridad:
A saved copy of your sharing identity, so a new phone keeps your followers.

**Recovery code** · Código de recuperación:
Text that brings your sharing identity back on a new phone.
_Avoid_: key, seed, nsec · clave, frase

**Relay** · Relé:
A public server that passes encrypted glucose from your phone to your followers.
_Avoid_: server · **relay**, servidor

**Nearby** · Cerca:
Within reach of Bluetooth, without internet.

## Your data

**History** · Historial:
Every reading and treatment this device keeps.
_Avoid_: archive, past data · archivo

**Import** · Importar:
To add history from a file or from another service.
_Avoid_: **bring back your history**, backfill, restore · **recuperar tu historial**, restaurar

**Export** · Exportar:
To save history or settings as a file.

**Upload** · Subir:
To send your data to a service such as LibreView or Nightscout, by itself.
_Avoid_: sync, publish · sincronizar, publicar

**Take over the upload** · Tomar el relevo:
To upload to LibreView instead of the device that does it now, which then stops. For a sensor it is *take over the sensor*.
_Avoid_: replace, switch · reemplazar, sustituir

**Earlier glucose** · Glucosa anterior:
Glucose this device has and doesn't upload by itself, because another phone or app may have sent it already.
_Avoid_: backlog, missing data · atrasada, pendiente

**Share with apps** · Compartir con apps:
To give your glucose to other apps, watches and services.

**Apple Health** · Salud de Apple:
Where an iPhone keeps a person's health data, for the apps they allow. Its app is *Health* · *Salud*.

**Broadcasts to apps** · Difusión a apps:
Sending each reading to the apps on this phone that ask for it.
_Avoid_: · **avisos a apps**, transmisión

**API secret** · Secreto de la API:
The password an app gives to read glucose from Sukrara, Juggluco or Nightscout.
_Avoid_: key, secret (alone) · clave, **API secret**, **secreto de API**

**Glucose report** · Informe de glucosa:
One page with a period's metrics and its typical day, for you or your care team.
_Avoid_: stats, AGP (fine in search) · estadísticas

**Period** · Periodo:
The days a metric or the report counts.

**Recent activity** · Actividad reciente:
What Sukrara did lately, for solving problems. It has no glucose in it.
_Avoid_: log, activity log, diagnostics · registro, registro de actividad, diagnóstico

## Insulin in the pump and the body

**Insulin pump** · Bomba de insulina:
The device that gives insulin all day, with or without a tube.

**Active insulin** · Insulina activa:
Insulin already given that is still working, as the pump counts it: one number, now. Its past is the *active insulin
graph*.
_Avoid_: insulin on board, IOB (fine in search and help) · insulina a bordo

**Active insulin graph** · Gráfica de insulina activa:
The blue area under the graph: the active insulin the pump sent at each moment of the hours shown. Never a forecast.
_Avoid_: insulin curve, insulin history · curva de insulina, historial de insulina

**Basal** · Basal:
The insulin a pump gives little by little all day.

**Insulin rate** · Tasa de insulina:
Insulin going in per hour now, automatic corrections included. Without them it is the **basal rate** · tasa basal.
_Avoid_: pump giving now, flow · ritmo, régimen

**Reservoir** · Reservorio:
The insulin left in the pump. With a pod: **insulin in the pod** · insulina en el pod.
_Avoid_: insulin left, cartridge · insulina restante, depósito, cartucho

**Pump battery** · Batería de la bomba:
_Avoid_: · pila

## Pump status

**Pump status line** · Línea de estado:
The line under the graph that shows when insulin was suspended or stopped and which mode was on. What it does to the
graph above it is its **shading** · sombreado.
_Avoid_: floor line, band · banda

**Insulin suspended** · Insulina suspendida:
A person told the pump to stop giving insulin.
_Avoid_: paused, on hold · en pausa

**Insulin still suspended** · Insulina aún suspendida:
The time a person set for the suspension is over and the pump hasn't resumed.
_Avoid_: pause over · pausa terminada

**Insulin stopped** · Insulina detenida:
The pump stopped giving insulin because something failed: a blockage, an empty reservoir, an expired pod.
_Avoid_: pump stopped, delivery stopped · bomba parada, infusión detenida

**Resume** · Reanudar:
To let a suspended pump give insulin again.
_Avoid_: restart · reiniciar

**Basal at 0** · Basal a 0:
Auto mode gives no basal for now. Normal, not a problem.
_Avoid_: pump holding insulin back, suspended by itself · la bomba retiene insulina

**Blocked** · Bloqueada:
Insulin can't get through: *Insulin flow blocked* · *Infusión bloqueada*.
_Avoid_: occlusion · oclusión, obstrucción

## Auto mode and modes

**Auto mode** · Modo automático:
The pump, or the phone that runs it, adjusts insulin to the glucose. A live state says the pump's own name: *SmartGuard*.
_Avoid_: automation, closed loop · automatización, asa cerrada

**Auto mode limited** · Modo automático limitado:
Auto mode is on but can't adjust to the glucose. On a MiniMed 780G: *Exit in 3:20* · *Salir en 3:20*.
_Avoid_: Safe Basal (the 670G's name) · automatización limitada

**Manual mode** · Modo manual:
Auto mode is off and a person sets the basal.

**Mode** · Modo:
A temporary change a person sets for a while, such as *Temp Target* · *Objetivo temporal*. It keeps the pump's name.
_Avoid_: override, profile

**Less insulin**, **More insulin** · Menos insulina, Más insulina:
What a mode does, for a mode with no name of its own.
_Avoid_: mode with less insulin · modo con menos insulina

## Infusion sets

**Infusion set** · Equipo de infusión:
What joins the pump to the body: the piece on the skin, and its tube if it has one. Short, once it is clear: **set** ·
**equipo**.
_Avoid_: site, cannula, catheter (catheter only in search) · set, cánula, catéter

**Infusion site** · Zona de infusión:
The place on the body where the infusion set goes in.

**Pod** · Pod, **Patch** · Parche:
A pump, or part of one, worn on the skin without a tube.

**My infusion sets** · Mis equipos:
The sets a person uses, picked from Sukrara's list. One the list doesn't have is a **custom set** · **equipo
personalizado**.
_Avoid_: sets I use, set types · tipos de equipo

**Set change** · Cambio de equipo:
Putting on a new infusion set.

## Alerts

**Alert** · Alerta:
Sukrara telling a person that glucose or the pump needs them.
_Avoid_: warning, notification, alarm · aviso, notificación, alarma

**Alarm** · Alarma:
A sound from the pump, its app or the Libre app. For an alert of Sukrara it only says how it sounds: *like an alarm* ·
*como una alarma*.

**Reminder** · Recordatorio:
Sukrara telling a person about something planned: a sensor ending, a set change.
_Avoid_: alert · alerta, aviso

**Alert level** · Nivel de alerta:
The glucose at which an alert starts. Apart from the ranges, which only colour.
_Avoid_: **threshold**, limit · **umbral**, límite

**Falling fast, rising fast** · Bajada rápida, subida rápida:
The two alerts about the trend, not the value.
_Avoid_: drop, spike, rate alert · descenso, ascenso

**No readings** · Sin lecturas:
The alert, and the state, when readings stop arriving for any reason. For the pump it is *no pump data* · *sin datos de
la bomba*.
_Avoid_: no data, signal loss, stale data · sin datos, pérdida de señal

**Repeat** · Repetir:
To sound an alert again while it lasts: *Repeat every 5 min* · *Repetir cada 5 min*.
_Avoid_: remind, re-alert · recordar, avisar

**Repeat less** · Repetir menos:
To repeat an alert less often until glucose is back in range. The way back is *Repeat as usual* · *Repetir como siempre*.
_Avoid_: **remind less**, relax, snooze · **avisar menos**, **recordar menos**, relajar

**Mute** · Silenciar, **Unmute** · Reactivar:
To keep alerts silent for a time, and to end that early.
_Avoid_: silence, quiet, snooze · posponer, activar de nuevo

**Automatic mute** · Silencio automático:
Sukrara muting an alert by itself when you have already acted or glucose is already on its way back: *Mute highs after
insulin* · *Silenciar altas tras la insulina*.
_Avoid_: quiet time, **quiet rule** · silencios, **regla de silencio**

**Snooze** · Posponer:
To bring a reminder back later. Never for a glucose alert.

**Night alerts** · Alertas de noche:
Alert levels and sounds of their own for the hours you sleep.
An alert's page by day says how it comes then: *At night too* · *También de noche* when it goes by the day (*: a
notification* · *: una notificación* added while it isn't like an alarm), else *At night: a
notification* · *De noche: una notificación*, *like an alarm* · *como una alarma* or *off* · *desactivada*.

**Answer** · Responder:
To show an alert was seen: open it, mute it or log a treatment.
_Avoid_: acknowledge, confirm · confirmar, reconocer

**Tell my followers** · Avisar a quien me sigue:
Alerting your followers when nobody answers a very low. *Escalation* is the docs' word.

**Where alerts ring** · Dónde suenan las alertas:
Which of the pump, its app and Sukrara make a sound.
_Avoid_: **alert source** · **fuente de alertas**

**Like an alarm** · Como una alarma:
An alert at alarm volume, over the lock screen, until it is answered.
_Avoid_: critical, urgent · crítica, urgente

**Sound pack** · Paquete de sonidos:
A set of sounds, one or more for each alert.

**Alert reliability** · Fiabilidad de las alertas:
Whether the phone lets alerts through, and what to fix.

**Fine-tuning** · Ajuste fino:
The alert settings few people need to touch.
_Avoid_: advanced, expert · avanzado, experto

**High that won't come down** · Alta que no baja:
What Sukrara asks you to check when a high stays after a bolus.

**Episode** · episodio:
An alert and its repeats, from the first until glucose is back in range. Only in the docs.

## Devices and where glucose shows

**Phone** · Móvil:
_Avoid_: cell phone, device · **teléfono**, smartphone, celular

**Live Activity** · Actividad en directo:
iOS's own name for what an app keeps on the iPhone's Lock Screen (*pantalla bloqueada*) and in the Dynamic Island: there, the glucose
now with its graph. iOS ends it after 8 hours. It isn't a widget: those the person places, and they stay. *Dynamic Island* is the
same in Spanish.
_Avoid_: live widget, live notification · widget en vivo, actividad en vivo

**StandBy** · En reposo:
iOS's own name for what an iPhone shows while it charges on its side: two small widgets, or the Live Activity over the whole screen; all red in the dark.

**CarPlay's Dashboard** · Panel de CarPlay:
Apple's name for the car screen's page with the map, the music and the Live Activity.

**Focus** · Concentración, **Silent mode** · Modo silencio:
Apple's names for what keeps an iPhone or a Mac quiet: a Focus is chosen by name (*Sleep*), silent mode is the iPhone's switch or button.
What rings *like an alarm* goes through both.
_Avoid_: mute switch, ringer · interruptor de silencio, timbre

**Widget** · Widget:
What a person adds to the home screen, the lock screen, the Mac's desktop or Windows' Widgets board (*panel de widgets*). It's a place:
it shows the overview or a part of it. The app's home page, the notification and the Mac's panel aren't widgets.

**Glucose notification** · Notificación de glucosa:
The notification that stays on the phone with the glucose and the graph.
_Avoid_: basic, persistent, ongoing notification

**Chip** · Chip:
Glucose in a small shape in Android's status bar, from a Live Update.

**Root** · Root:
A way some people unlock their Android phone so apps can change the system. Never needed for glucose or alerts. The switch
is *Use root* · *Usar root*; an option without it says *Needs root* · *Necesita root*.
_Avoid_: superuser · superusuario

**Android Auto** · Android Auto:
The phone's own screen in the car. Sukrara's page for it has the same name. What the car draws by itself, as the screen
*behind the wheel* · *detrás del volante*, isn't Android Auto.
In the app list, *Full area* · *Área completa* fills Sukrara’s part of the centre screen.
*Compact* · *Compacta* shows text and, where the car allows, a small square picture.
Its *older design* · *diseño antiguo* shows the middle of a cover, grey behind the title; its *new design* · *diseño nuevo* all of it.
The car's screen is *wide* · *ancha*, or *tall* · *vertical* when it is taller than wide: there the older design's card can't show the glucose.

**Cover** · Portada:
A song's picture, where Android Auto shows the glucose.
_Avoid_: artwork, album art, thumbnail · carátula, miniatura

**Sukrara's card** · Tarjeta de Sukrara:
What Sukrara shows in Android Auto when no music app is open.
_Avoid_: player · reproductor

**Music app** · App de música:
Whatever plays in the car: music, a podcast, the radio.
_Avoid_: player, media app · reproductor

**Menu bar** · Barra de menús, **Panel** · Panel:
The Mac's bar with the glucose in it, and the window that opens from it. A page of settings isn't a panel: it has a name,
*Settings › Alerts*.
_Avoid_: tray, popover, pane · barra de menú, panel Alertas

**Taskbar** · Barra de tareas, **Icon** · Icono:
Windows' bar, and Sukrara's small picture beside the clock. **Glucose on the taskbar** · Glucosa en la barra de tareas is
the glucose, its arrow and its small line written on the bar itself.
_Avoid_: tray, notification area, system tray · bandeja, área de notificación

**Floating glucose** · Glucosa flotante:
The same glucose over the other windows, wherever the person leaves it.
_Avoid_: capsule, widget, overlay · cápsula, superposición

**Do not disturb** · No molestar:
Windows' own quiet time, by the name Windows gives it. On a Mac it is a *Focus*.
_Avoid_: quiet hours, focus assist, silent mode · horas de silencio, asistente de concentración

**Pill** · Píldora:
The coloured shape behind the glucose in the menu bar.

**Read aloud** · Leer en voz alta:
Sukrara saying the glucose and its trend.
_Avoid_: speak · anunciar, hablar

**Assistant** · Asistente:
What answers a question asked in one's own words, or does what it is told: Siri, Gemini, ChatGPT, Claude.
_Avoid_: bot, agent · bot, agente

**AI app** · App de IA:
An app whose assistant is a language model: ChatGPT, Claude. What it reads goes to the company behind it.
_Avoid_: chatbot, LLM · chatbot, LLM

**Watch face** · Esfera:
The watch's main screen. Sukrara's is *Sukrara Aura*.
_Avoid_: · pantalla del reloj, carátula

**Dial** · Fondo:
What moves behind the hands of Sukrara Aura and follows your glucose.
_Avoid_: · esfera

**Field** · Dato:
One number a person picks for the watch face.

**Data field** · Campo de datos:
Sukrara's glucose on a Garmin activity screen.

**Watch app** · App de reloj:
Sukrara's app on a Garmin watch or a Pebble, where you log and answer alerts.
_Avoid_: device app

**Glance** · Mini widget:
Sukrara's line in a Garmin watch's list of glances.
_Avoid_: · **vistazo**

**Complication** · Complicación:
A value Sukrara lends to other watch faces.

**Plugin** · Plugin:
Sukrara's part inside the Pebble app that gives your glucose to other makers' watch faces.
_Avoid_: extension, add-on · extensión, complemento

**Quiet Time** · Quiet Time:
A Pebble's own do not disturb, by the name the watch gives it, in both languages.

## Settings

**Settings** · Ajustes:
_Avoid_: preferences, options · configuración, preferencias

**Settings start page** · Página inicial de Ajustes:
The first page of *Settings*, with a row for each of the others.
_Avoid_: overview, home page · vista general

**Set up** · Configurar, **Setup** · Configuración:
To make something work for the first time.

**Default** · Predeterminado:
The value Sukrara comes with.
_Avoid_: factory · **por defecto**, por omisión

**Recommended** · Recomendado:
The choice Sukrara suggests, marked in the list. The *default* is the one it comes with.

**Custom** · Personalizado:
A value or a choice of your own instead of one from the list.

**Same as the app** · Igual que la app:
A place that follows what the app shows. On the Mac, *Same as the menu bar* · *Igual que la barra de menús*; with a pump,
*Same as your pump* · *Igual que tu bomba*.
_Avoid_: inherit, global, exception · heredado, excepción

**Settings from** · Ajustes de:
Whose ranges, graph and alerts a follower's device uses: the wearer's or its own.
_Avoid_: mirror · copia

**See also** · Ver también:
Links at the foot of a page to other pages about the same thing.

**Tip** · Consejo:
A suggestion in the app that can be closed for good.
_Avoid_: banner, hint · aviso, banner

**Guides** · Guías:
The page of *Settings* with what teaches Sukrara, one guide for each thing.
_Avoid_: tutorials, tips (those are the suggestions on the home page) · tutoriales, consejos

**Help and feedback** · Ayuda y comentarios:
The page of *Settings* for telling the developer something, with *Alert reliability* and *Graph and metrics*.
_Avoid_: support, contact · soporte, contacto

**Report a problem** · Informar de un problema, **Suggest an idea** · Proponer una idea:
What a person can send from it. On a button, *Report problem* · *Informar del problema*. What is sent is a *report* ·
*informe*, or an *idea*.
_Avoid_: bug report, ticket, feature request · incidencia, sugerencia

## What buttons do

When a button needs its verb in words, its icon or both is in [docs/SETTINGS.md](docs/SETTINGS.md) §7.

**Log** · Registrar:
To record something that happened, in one tap.
_Avoid_: record, changed now · **anotar**, apuntar

**Add** · Añadir:
To open a form for a new one.

**Save** · Guardar:
To close a form and keep it. Never with an icon.

**Cancel** · Cancelar:
To close a form and change nothing. Never with an icon.

**Edit** · Editar:
To change one that exists.
_Avoid_: modify, change · modificar, cambiar

**Delete** · Eliminar:
To destroy something kept: a treatment, a history.
_Avoid_: erase · borrar

**Remove** · Quitar:
To take something out of a list or a place. The thing itself isn't destroyed.
_Avoid_: delete · eliminar

**Clear** · Borrar:
To empty a field or a list of recent searches.

**Replace** · Sustituir:
To put one thing in the place of another. For the sensor: *Replace sensor* · *Cambiar sensor*.
_Avoid_: swap · **reemplazar**

**Reset** · Restablecer:
To go back to the defaults.
_Avoid_: restore · restaurar, reiniciar

**Restore** · Restaurar:
To bring a backup back.
_Avoid_: recover · recuperar

**Connect** · Conectar:
To let another app or service talk to Sukrara, after it was set up there. *Disconnect* · *Desconectar* ends it at once.
_Avoid_: link, pair · vincular, emparejar

**Undo** · Deshacer:
To take back what was just done, also what still waits for the phone.

**Not logged yet** · Aún sin registrar:
What was logged on a watch and waits there for the phone; in a line *5g not logged yet* · *5g sin registrar*. Likewise *Not muted yet* · *Aún sin
silenciar*, *Not undone yet* · *Aún sin deshacer*, *Not sent yet* · *Aún sin enviar*. What won't get into the log by itself is **Not logged** · No registrado.
_Avoid_: pending, queued, saved on the watch · pendiente, en cola

**Send now** · Enviar ahora:
To try at once what waits for the phone.

**Forget** · Olvidar:
To drop a sensor, a pen, a watch or a site from this device.
_Avoid_: unpair · desvincular

**Turn on, turn off** · Activar, desactivar:
_Avoid_: enable, disable · habilitar, encender, apagar

**Allow** · Permitir:
To give an app or a person access.
_Avoid_: grant, approve, accept · conceder, aprobar

**Sign in, sign out** · Iniciar sesión, cerrar sesión:
_Avoid_: log in, log out · entrar, salir

**Try again** · Reintentar:
_Avoid_: retry · volver a intentarlo

**Dismiss** · Descartar:
To make a notification or a tip go away. The alert isn't muted.

**Done** · Hecho:
To leave a page where everything is already kept.
_Avoid_: · listo, finalizado
