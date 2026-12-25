// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
/**
 * The pages of the apps' settings, each one whole from top to bottom, for a <Gallery>: name, caption (the page's own
 * title in the app, strings.xml / Localizable.xcstrings / the Windows app's Strings; then whose it is, where one page has
 * several) and alt text in both languages. The English pages show English light pictures, the Spanish ones Spanish dark
 * ones, whatever the viewer's theme, so a gallery always has one look.
 * Where the pictures come from: website/README.md "Pictures".
 */
import type { ImageMetadata } from 'astro';
import type { Screen } from './screens';

const FILES = import.meta.glob<ImageMetadata>(
	['../assets/settings/{en,es}/*.webp', '../assets/mac/{en,es}/settings-*.webp', '../assets/windows/{en,es}/settings-*.webp'],
	{ eager: true, import: 'default' },
);

/** A picture of each language; a missing one fails the build. */
function pictures(path: (lang: 'en' | 'es') => string): Screen['pictures'] {
	const file = (lang: 'en' | 'es') => {
		const picture = FILES[`../assets/${path(lang)}.webp`];
		if (!picture) throw new Error(`No picture ${path(lang)}.webp in website/src/assets`);
		return { light: picture };
	};
	return { en: file('en'), es: file('es') };
}
type Words = [page: string, alt: string];
const screen = (path: (lang: 'en' | 'es') => string, en: Words, es: Words): Screen => ({
	pictures: pictures(path),
	page: { en: en[0], es: es[0] },
	alt: { en: en[1], es: es[1] },
});
const page = (file: string, en: Words, es: Words) => screen((lang) => `settings/${lang}/${file}`, en, es);
const macPage = (file: string, en: Words, es: Words) => screen((lang) => `mac/${lang}/settings-${file}`, en, es);
const winPage = (file: string, en: Words, es: Words) => screen((lang) => `windows/${lang}/settings-${file}`, en, es);

export const SETTINGS_SCREENS = {
	setStart: page(
		'first-page',
		['Settings', 'The first page of Settings: a search, your profile and a row for each page, with what it has now.'],
		['Ajustes', 'La primera página de Ajustes: un buscador, tu perfil y una fila por página, con lo que tiene ahora.'],
	),
	setStartPen: page(
		'first-page-pen',
		['Settings, with pens', 'The first page of Settings for someone with a FreeStyle Libre 3 and pens: Infusion set is greyed, as it needs an insulin pump.'],
		['Ajustes, con plumas', 'La primera página de Ajustes de alguien con un FreeStyle Libre 3 y plumas: Equipo de infusión sale en gris, porque necesita una bomba de insulina.'],
	),
	setStartFollower: page(
		'first-page-follower',
		['Settings, following someone', 'The first page of Settings for someone who follows Ana: her glucose, her pump and Settings from, with Ana’s settings.'],
		['Ajustes, siguiendo a alguien', 'La primera página de Ajustes de alguien que sigue a Ana: su glucosa, su bomba y Ajustes de, con los ajustes de Ana.'],
	),
	setSource: page(
		'source',
		['Source', 'A map of how the glucose and the pump reach Sukrara: sensor, pump, MiniMed Mobile and CareLink. Below, the MiniMed 780G, Choose pump and Choose source.'],
		['Fuente', 'Un mapa de cómo llegan a Sukrara la glucosa y la bomba: sensor, bomba, MiniMed Mobile y CareLink. Debajo, la MiniMed 780G, Elegir bomba y Elegir fuente.'],
	),
	setSourcePen: page(
		'source-pen',
		['Source, a sensor alone', 'Source with a FreeStyle Libre 3 that Sukrara reads directly, and Choose pump to show one beside the glucose.'],
		['Fuente, solo un sensor', 'Fuente con un FreeStyle Libre 3 que Sukrara lee directamente, y Elegir bomba para ver una junto a la glucosa.'],
	),
	setSourceFollowing: page(
		'source-following',
		['Source, following someone', 'Source for someone who follows Ana: her sensor and her pump reach Ana’s Sukrara, and from there this phone.'],
		['Fuente, siguiendo a alguien', 'Fuente de alguien que sigue a Ana: su sensor y su bomba llegan a la Sukrara de Ana, y de ahí a este móvil.'],
	),
	setChoosePump: page(
		'choose-pump',
		['Choose pump', 'The pumps by how their data arrives, each way with its map: with your glucose too, as the MiniMed 780G; separately, as Omnipod 5, AAPS and Medtrum Nano; or past days only, as Tandem.'],
		['Elegir bomba', 'Las bombas según cómo llegan sus datos, cada forma con su mapa: con tu glucosa, como la MiniMed 780G; por separado, como Omnipod 5, AAPS y Medtrum Nano; o solo días pasados, como Tandem.'],
	),
	setChooseSource: page(
		'choose-source',
		['Choose source', 'Where your glucose can come from, each way with its map: a sensor Sukrara reads, an app on this phone, an online account or another Sukrara.'],
		['Elegir fuente', 'De dónde puede venir tu glucosa, cada forma con su mapa: un sensor que lee Sukrara, una app de este móvil, una cuenta online u otra Sukrara.'],
	),
	setConnectPump: page(
		'connect-pump',
		['Connect a pump', 'Connecting an Omnipod 5: a map of the pump and the sensor, the sensor your glucose comes from, and Allow notification access.'],
		['Conectar una bomba', 'Conectar un Omnipod 5: un mapa de la bomba y el sensor, el sensor del que viene tu glucosa y Permitir acceso a notificaciones.'],
	),
	setPump: page(
		'insulin-pump',
		['Insulin pump', 'A MiniMed 780G with SmartGuard on: 5 days left of the infusion set, 112 units in the reservoir, 80% of battery, its clock, the names of its modes and where Sukrara shows it.'],
		['Bomba de insulina', 'Una MiniMed 780G con SmartGuard activado: quedan 5 días del equipo de infusión, 112 unidades en el reservorio y un 80 % de batería, su reloj, los nombres de sus modos y dónde la muestra Sukrara.'],
	),
	setPumpNone: page(
		'insulin-pump-none',
		['Insulin pump, without one', 'Insulin pump before you choose one: Choose pump, and the rows it would fill, greyed.'],
		['Bomba de insulina, sin bomba', 'Bomba de insulina antes de elegir una: Elegir bomba, y en gris las filas que rellenaría.'],
	),
	setModeNames: page(
		'mode-names',
		['Mode names', 'Your own name for each of the pump’s modes: Temp Target shows as Gym. Below, greyed, the modes of other pumps.'],
		['Nombres de modos', 'Tu propio nombre para cada modo de la bomba: Objetivo temporal se ve como Gym. Debajo, en gris, los modos de otras bombas.'],
	),
	setSensor: page(
		'sensor',
		['Sensor', 'A FreeStyle Libre 3, drawn, with 9 days left and Pair new sensor; below, its status, serial number, start and LibreView account.'],
		['Sensor', 'Un FreeStyle Libre 3, dibujado, con 9 días por delante y Emparejar sensor nuevo; debajo, su estado, número de serie, inicio y cuenta de LibreView.'],
	),
	setSensorEnd: page(
		'sensor-end',
		['Sensor end', 'When this sensor ends, with reminders 3 days before, 1 day before and on the day, live countdowns, and a reminder every 2 hours after it ends.'],
		['Fin del sensor', 'Cuándo termina este sensor, con recordatorios 3 días antes, 1 día antes y el mismo día, cuentas atrás en vivo y un recordatorio cada 2 horas cuando ya ha terminado.'],
	),
	setSet: page(
		'infusion-set',
		['Infusion set', 'The infusion set in use, drawn, with 5 days left and Log change; below, the last change, my infusion sets and the reminders to change it.'],
		['Equipo de infusión', 'El equipo de infusión en uso, dibujado, con 5 días por delante y Registrar cambio; debajo, el último cambio, mis equipos y los recordatorios para cambiarlo.'],
	),
	setSetNoPump: page(
		'infusion-set-no-pump',
		['Infusion set, without a pump', 'Infusion set without a pump: Choose pump first, and the rest of the page greyed.'],
		['Equipo de infusión, sin bomba', 'Equipo de infusión sin una bomba: primero Elegir bomba, y el resto de la página en gris.'],
	),
	setMySets: page(
		'my-infusion-sets',
		['My infusion sets', 'The infusion sets you use, each with its drawing and its days: Extended, in use, Mio Advance and a custom one.'],
		['Mis equipos', 'Los equipos de infusión que usas, cada uno con su dibujo y sus días: Extended, en uso, Mio Advance y uno personalizado.'],
	),
	setAddSet: page(
		'add-infusion-set',
		['Add infusion set', 'The infusion sets that fit a MiniMed 780G, with drawings, a search, other brands and Custom set.'],
		['Añadir equipo', 'Los equipos de infusión para una MiniMed 780G, con dibujos, un buscador, otras marcas y Equipo personalizado.'],
	),
	setCustomSet: page(
		'custom-set',
		['Custom set', 'An infusion set of your own: its name, the days it lasts and its look, to pick from twelve drawings.'],
		['Equipo personalizado', 'Un equipo de infusión propio: su nombre, los días que dura y su aspecto, a elegir entre doce dibujos.'],
	),
	setOneSet: page(
		'one-set',
		['One infusion set', 'The Extended infusion set, drawn large: the days it lasts, its type and the pumps it fits.'],
		['Un equipo de infusión', 'El equipo de infusión Extended, dibujado en grande: los días que dura, su tipo y las bombas compatibles.'],
	),
	setPens: page(
		'insulin-pens',
		['Insulin pens', 'Where to touch the phone with the pen, the notification after each read, how priming is told apart, and your pens: a NovoPen 6 with rapid insulin.'],
		['Plumas de insulina', 'Dónde tocar el móvil con la pluma, la notificación tras cada lectura, cómo se distingue el purgado, y tus plumas: una NovoPen 6 con insulina rápida.'],
	),
	setPensNoNfc: page(
		'insulin-pens-no-nfc',
		['Insulin pens, without NFC', 'Insulin pens on a phone without NFC: the page says it’s needed, and its options are greyed.'],
		['Plumas de insulina, sin NFC', 'Plumas de insulina en un móvil sin NFC: la página dice que hace falta y sus opciones salen en gris.'],
	),
	setGraph: page(
		'graph',
		['Graph', 'The graph at the top, with an example or your data; below, its ranges, the time shown, what goes under it and beside it, and its lines.'],
		['Gráfica', 'La gráfica arriba, con un ejemplo o con tus datos; debajo, sus rangos, el tiempo mostrado, lo que va debajo y a su lado, y sus líneas.'],
	),
	setTimeShown: page(
		'time-shown',
		['Time shown', 'How many hours the graph shows: 3, 6, 12, 24 or your own, and the same or another for the notification and the widgets.'],
		['Tiempo mostrado', 'Cuántas horas muestra la gráfica: 3, 6, 12, 24 o las que quieras, y las mismas u otras en la notificación y los widgets.'],
	),
	setTreatments: page(
		'treatments',
		['Treatments', 'What each treatment shows under the graph: its mark, its mute line, its amount and how long ago, for rapid and long-acting insulin, carbs and notes.'],
		['Tratamientos', 'Qué muestra cada tratamiento bajo la gráfica: su marca, su línea de silencio, su cantidad y cuánto hace, para la insulina rápida y la lenta, los hidratos y las notas.'],
	),
	setIobGraph: page(
		'active-insulin-graph',
		['Active insulin graph', 'The blue area under the graph with the insulin still working, and its switch.'],
		['Gráfica de insulina activa', 'El área azul bajo la gráfica con la insulina que aún hace efecto, y su interruptor.'],
	),
	setStatusLine: page(
		'pump-status-line',
		['Pump status line', 'The line under the graph with what the pump was doing, and a switch for each thing: insulin stopped or suspended, basal at 0, auto mode limited, manual mode and Temp Target.'],
		['Línea de estado', 'La línea bajo la gráfica con lo que hacía la bomba, y un interruptor por cosa: insulina detenida o suspendida, basal a 0, modo automático limitado, modo manual y objetivo temporal.'],
	),
	setSensorOnGraph: page(
		'sensor-on-graph',
		['Sensor on the graph', 'How long until the sensor ends, at the bottom left of the graph, and its switch.'],
		['Sensor en la gráfica', 'Cuánto le queda al sensor, abajo a la izquierda de la gráfica, y su interruptor.'],
	),
	setSetOnGraph: page(
		'set-on-graph',
		['Set on the graph', 'How long until you change the infusion set, at the bottom left of the graph, and its switch.'],
		['Equipo en la gráfica', 'Cuánto le queda al equipo de infusión, abajo a la izquierda de la gráfica, y su interruptor.'],
	),
	setReservoir: page(
		'reservoir',
		['Reservoir', 'The insulin left in the pump, beside the graph: the units, the time left or both, in either order.'],
		['Reservorio', 'La insulina que queda en la bomba, junto a la gráfica: las unidades, el tiempo restante o los dos, en el orden que quieras.'],
	),
	setPumpBattery: page(
		'pump-battery',
		['Pump battery', 'The pump’s battery, beside the graph: the charge, the time left or both, in either order.'],
		['Batería de la bomba', 'La batería de la bomba, junto a la gráfica: la carga, el tiempo restante o los dos, en el orden que quieras.'],
	),
	setShape: page(
		'active-insulin-shape',
		['Active insulin shape', 'The active insulin as a drop or a cookie, a table to read its colour and its tip, and how its rate is averaged.'],
		['Forma de la insulina activa', 'La insulina activa como gota o como galleta, una tabla para leer su color y su punta, y cómo se calcula la media de su tasa.'],
	),
	setScale: page(
		'scale',
		['Scale', 'What the darkest colour and the longest tip of the active insulin mean: automatic, from your last 7 days, or your own numbers.'],
		['Escala', 'Qué indican el color más oscuro y la punta más larga de la insulina activa: automático, según tus últimos 7 días, o con tus números.'],
	),
	setGraphPen: page(
		'graph-pen',
		['Graph, with pens', 'The graph for someone with pens: what needs an insulin pump is greyed and says so.'],
		['Gráfica, con plumas', 'La gráfica de alguien con plumas: lo que necesita una bomba de insulina sale en gris y lo dice.'],
	),
	setMetrics: page(
		'metrics',
		['Metrics', 'Your glucose and its metrics at the top; below, the main one, active insulin, and the second and third, time in range over 7 and 30 days.'],
		['Métricas', 'Tu glucosa y sus métricas arriba; debajo, la principal, la insulina activa, y la segunda y la tercera, el tiempo en rango de 7 y 30 días.'],
	),
	setMainMetric: page(
		'main-metric',
		['Main metric', 'What the main metric shows: active insulin, time in range, GMI, average glucose or variability, each drawn.'],
		['Métrica principal', 'Qué muestra la métrica principal: insulina activa, tiempo en rango, GMI, glucosa media o variabilidad, cada una dibujada.'],
	),
	setSecondMetric: page(
		'second-metric',
		['Second metric', 'The second metric: time in range over 7 days, with its period, a dimmed look and its ring.'],
		['Segunda métrica', 'La segunda métrica: el tiempo en rango de 7 días, con su periodo, un aspecto atenuado y su anillo.'],
	),
	setMetricsShown: page(
		'metrics-shown',
		['Metrics shown', 'How many metrics go beside your glucose, from none to three, each choice drawn, and what happens when they don’t fit.'],
		['Métricas visibles', 'Cuántas métricas van junto a tu glucosa, de ninguna a tres, cada opción dibujada, y qué pasa cuando no caben.'],
	),
	setMetricsOrder: page(
		'metrics-order',
		['Metrics order', 'The main metric on the right or on the left, and the temporary ones after it or before it, each choice drawn.'],
		['Orden de las métricas', 'La métrica principal a la derecha o a la izquierda, y las temporales después o antes, cada opción dibujada.'],
	),
	setPumpStatus: page(
		'pump-status',
		['Pump status', 'What the pump is doing, beside your glucose while it lasts, with a switch for each: insulin suspended, auto mode limited, manual mode and Temp Target.'],
		['Estado de la bomba', 'Lo que hace la bomba, junto a tu glucosa mientras dura, con un interruptor para cada cosa: insulina suspendida, modo automático limitado, modo manual y objetivo temporal.'],
	),
	setLastTreatment: page(
		'last-treatment',
		['Last treatment', 'The last treatment beside your glucose: how long ago and how much, and for how long it shows.'],
		['Último tratamiento', 'El último tratamiento junto a tu glucosa: cuánto hace y la cantidad, y durante cuánto tiempo se ve.'],
	),
	setRing: page(
		'time-in-range-ring',
		['Time in range ring', 'The ring beside the glucose: the number it shows, in range or very good, its rewards and the order of its colours.'],
		['Anillo de tiempo en rango', 'El anillo junto a la glucosa: el número que muestra, en rango o muy bien, sus premios y el orden de sus colores.'],
	),
	setMetricsPen: page(
		'metrics-pen',
		['Metrics, with pens', 'The metrics of someone with pens: time in range over 7 days, 30 days and 1 day.'],
		['Métricas, con plumas', 'Las métricas de alguien con plumas: el tiempo en rango de 7 días, 30 días y 1 día.'],
	),
	setPumpStatusPen: page(
		'pump-status-pen',
		['Pump status, without a pump', 'Pump status without a pump: Choose pump, an example of how it looks, and its switches greyed.'],
		['Estado de la bomba, sin bomba', 'Estado de la bomba sin una bomba: Elegir bomba, un ejemplo de cómo se ve y sus interruptores en gris.'],
	),
	setTrend: page(
		'trend-arrow',
		['Trend arrow', 'The trend arrow as on your pump, or your own choice of how it’s calculated and how it looks: a precise angle, 45° steps or a number of arrows.'],
		['Flecha de tendencia', 'La flecha de tendencia como en tu bomba, o a tu gusto: cómo se calcula y cómo se ve, con un ángulo preciso, en pasos de 45° o con varias flechas.'],
	),
	setAlertSources: page(
		'alert-sources',
		['Alert sources', 'Where alerts ring when the pump, its app and Sukrara could all ring for the same low: your pump, MiniMed Mobile or Sukrara.'],
		['Fuentes de alertas', 'Dónde suenan las alertas cuando la bomba, su app y Sukrara podrían sonar por la misma baja: tu bomba, MiniMed Mobile o Sukrara.'],
	),
	setNight: page(
		'night-alerts',
		['Night alerts', 'Night alerts from 22:00 to 07:00, with levels and repeats of their own for lows, highs, fast changes and no data; very low is always on.'],
		['Alertas de noche', 'Las alertas de noche, de 22:00 a 7:00, con niveles y repeticiones propios para bajas, altas, cambios rápidos y falta de datos; muy baja está siempre activa.'],
	),
	setMute: page(
		'mute-highs',
		['Mute highs after insulin', 'Rapid insulin you log mutes the high alerts for 1 hour while it starts working; if glucose is still high after that, it alerts at once.'],
		['Silenciar altas tras la insulina', 'La insulina rápida que registras silencia las alertas de glucosa alta durante 1 hora mientras empieza a actuar; si después sigue alta, avisa al momento.'],
	),
	setReliability: page(
		'alert-reliability',
		['Alert reliability', 'Everything alerts need from the phone, each with its state: two are missing, in red. Below, Do Not Disturb, the sound while the phone is unlocked and a test alert.'],
		['Fiabilidad de las alertas', 'Todo lo que las alertas necesitan del móvil, cada cosa con su estado: faltan dos, en rojo. Debajo, No molestar, el sonido con el teléfono desbloqueado y una alerta de prueba.'],
	),
	setCar: page(
		'android-auto',
		['Android Auto', 'Glucose in the car on, with its access; the cover as Android Auto draws it, its size on the cover, the five looks, and Sukrara’s card, off.'],
		['Android Auto', 'Glucosa en el coche activada, con su acceso; la portada como la dibuja Android Auto, su tamaño en la portada, los cinco aspectos y la Tarjeta de Sukrara, desactivada.'],
	),
	setFiles: page(
		'import-export',
		['Import and export', 'Export, import or reset the settings, as a file with no glucose, keys or accounts.'],
		['Importar y exportar', 'Exportar, importar o restablecer los ajustes, en un archivo sin glucosa, claves ni cuentas.'],
	),
	setFrom: page(
		'settings-from',
		['Settings from', 'For someone who follows Ana: use Ana’s ranges, graph and alert rules, or this phone’s own.'],
		['Ajustes de', 'Para alguien que sigue a Ana: usar sus rangos, su gráfica y sus reglas de alerta, o los de este móvil.'],
	),
	setAdvanced: page(
		'advanced',
		['Advanced', 'The relays and their connection, the recent activity, the sharing identity and the statistics.'],
		['Avanzado', 'Los relays y su conexión, la actividad reciente, la identidad para compartir y las estadísticas.'],
	),
	setHelp: page(
		'help',
		['Help and feedback', 'Report a problem, suggest an idea, alert reliability and what the symbols mean.'],
		['Ayuda y comentarios', 'Informar de un problema, proponer una idea, la fiabilidad de las alertas y qué significa cada símbolo.'],
	),
	setReport: page(
		'report-problem',
		['Report a problem', 'A report by email: what happened, where, a picture, and what goes with it, each with its switch.'],
		['Informar de un problema', 'Un informe por correo: qué ha pasado, dónde, una imagen y qué se envía, cada cosa con su interruptor.'],
	),
	setAbout: page(
		'about',
		['About', 'The version, whether it’s up to date, automatic updates, Sukrara on other devices, the source code and the privacy policy.'],
		['Acerca de', 'La versión, si está actualizada, las actualizaciones automáticas, Sukrara en otros dispositivos, el código fuente y la política de privacidad.'],
	),
	macSetSource: macPage(
		'source',
		['Source', 'Source on the Mac: whose glucose it is and a map of how the sensor and the pump reach Sukrara, with Choose Pump… and Choose Source…'],
		['Fuente', 'Fuente en el Mac: de quién es la glucosa y un mapa de cómo llegan el sensor y la bomba a Sukrara, con Elegir bomba… y Elegir fuente…'],
	),
	macSetPump: macPage(
		'insulin-pump',
		['Insulin Pump', 'Insulin Pump on the Mac: a MiniMed 780G with SmartGuard on, and what is left of the infusion set, the reservoir and the battery.'],
		['Bomba de insulina', 'Bomba de insulina en el Mac antes de elegir una: Elegir bomba…, las filas que rellenaría, en gris, y Medtrum EasyView.'],
	),
	macSetModeNames: macPage(
		'mode-names',
		['Mode Names', 'Mode Names on the Mac: Temp Target shows as Gym; below, greyed, the modes of other pumps.'],
		['Nombres de modos', 'Nombres de modos en el Mac: Objetivo temporal se ve como Gym; debajo, en gris, los modos de otras bombas.'],
	),
	macSetSet: macPage(
		'infusion-set',
		['Infusion Set', 'Infusion Set on the Mac: the set in use with 7 days left, the last change, Log Change… and My Infusion Sets.'],
		['Equipo de infusión', 'Equipo de infusión en el Mac: el equipo en uso con 1 día de retraso, el último cambio, Registrar cambio… y Mis equipos.'],
	),
	winSetTaskbar: winPage(
		'taskbar',
		['Taskbar', 'Taskbar on Windows: where you see your glucose (on the taskbar, floating or only the icon), how to keep the icon in sight, and the value, its pill and the trend, each with a drawing.'],
		['Barra de tareas', 'Barra de tareas en Windows: dónde ves tu glucosa (en la barra, flotante o solo el icono), cómo tener el icono a la vista, y el valor, su píldora y la tendencia, cada uno con un dibujo.'],
	),
	winSetMetrics: winPage(
		'metrics',
		['Metrics', 'Metrics on Windows: an example with an insulin pump on top, then the metrics beside the glucose, the temporary ones, how many show and in which order.'],
		['Métricas', 'Métricas en Windows: arriba un ejemplo con una bomba de insulina, y después las métricas junto a la glucosa, las temporales, cuántas se ven y en qué orden.'],
	),
	winSetSet: winPage(
		'infusion-set',
		['Infusion set', 'Infusion set on Windows: the set in use with 7 days left, the last change, Log change… and the time left on the graph.'],
		['Equipo de infusión', 'Equipo de infusión en Windows: el equipo en uso con 7 días por delante, el último cambio, Registrar cambio… y el tiempo restante en la gráfica.'],
	),
} satisfies Record<string, Screen>;
