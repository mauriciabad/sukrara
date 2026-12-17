// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
/**
 * The pages of the apps' settings, for a <Gallery>: name, caption (the page's own title in the app, strings.xml /
 * Localizable.xcstrings) and alt text in both languages. The English pages show English light pictures, the Spanish
 * ones Spanish dark ones, whatever the viewer's theme, so a gallery always has one look.
 * Where the pictures come from: website/README.md "Pictures".
 */
import type { ImageMetadata } from 'astro';
import type { Screen } from './screens';

const FILES = import.meta.glob<ImageMetadata>(
	['../assets/settings/{en,es}/*.webp', '../assets/mac/{en,es}/settings-*.webp'],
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

export const SETTINGS_SCREENS = {
	setGraph: page(
		'graph',
		['Graph', 'The graph at the top, with an example or your data; below, its ranges, the time shown and the active insulin graph.'],
		['Gráfica', 'La gráfica arriba, con un ejemplo o con tus datos; debajo, sus rangos, el tiempo mostrado y la gráfica de insulina activa.'],
	),
	setMetrics: page(
		'metrics',
		['Metrics', 'Your glucose and its metrics at the top; below, the main one, active insulin, and the second and third, time in range over 7 and 30 days.'],
		['Métricas', 'Tu glucosa y sus métricas arriba; debajo, la principal, la insulina activa, y la segunda y la tercera, el tiempo en rango de 7 y 30 días.'],
	),
	setRing: page(
		'time-in-range-ring',
		['Time in range ring', 'The ring beside the glucose, with the number it shows to choose: in range, 70–179 mg/dL, or very good, 70–140 mg/dL.'],
		['Anillo de tiempo en rango', 'El anillo junto a la glucosa, con el número que muestra a elegir: en rango, 70–179 mg/dL, o muy bien, 70–140 mg/dL.'],
	),
	setLock: page(
		'lock-screen',
		['Lock screen', 'The lock screen widget turned on, the glucose notification hidden while it shows, and its backgrounds, each with a preview.'],
		['Pantalla de bloqueo', 'El widget de la pantalla de bloqueo activado, la notificación de glucosa oculta mientras se ve, y sus fondos, cada uno con una muestra.'],
	),
	setAlerts: page(
		'alerts',
		['Alerts', 'Glucose alerts turned on, Mute all, where alerts ring, a high that won’t come down, and each low and high with its level, its repeat and its switch.'],
		['Alertas', 'Las alertas de glucosa activadas, Silenciar todo, dónde suenan las alertas, una alta que no baja, y cada baja y cada alta con su nivel, su repetición y su interruptor.'],
	),
	setNight: page(
		'night-alerts',
		['Night alerts', 'Night alerts from 22:00 to 07:00, with levels, repeats and sound of their own; very low is always on.'],
		['Alertas de noche', 'Las alertas de noche, de 22:00 a 7:00, con niveles, repeticiones y sonido propios; muy baja está siempre activa.'],
	),
	setMute: page(
		'mute-highs',
		['Mute highs after insulin', 'Rapid insulin you log mutes the high alerts for 1 hour while it starts working; if glucose is still high after that, it alerts at once.'],
		['Silenciar altas tras la insulina', 'La insulina rápida que registras silencia las alertas de glucosa alta durante 1 hora mientras empieza a actuar; si después sigue alta, avisa al momento.'],
	),
	setSensorEnd: page(
		'sensor-end',
		['Sensor end', 'When this sensor ends, with reminders 3 days before, 1 day before and on the day, at the first unlock and the evening before.'],
		['Fin del sensor', 'Cuándo termina este sensor, con recordatorios 3 días antes, 1 día antes y el mismo día, al desbloquear y la tarde anterior.'],
	),
	setSource: page(
		'source',
		['Source', 'A map of how the glucose and the pump reach Sukrara: sensor, pump, MiniMed Mobile and CareLink. Below, the MiniMed 780G, Choose pump and Choose source.'],
		['Fuente', 'Un mapa de cómo llegan a Sukrara la glucosa y la bomba: sensor, bomba, MiniMed Mobile y CareLink. Debajo, la MiniMed 780G, Elegir bomba y Elegir fuente.'],
	),
	setPump: page(
		'insulin-pump',
		['Insulin pump', 'A MiniMed 780G with SmartGuard on: 5 days left of the infusion set, 112 units in the reservoir, 80% of battery, its clock and the names of its modes.'],
		['Bomba de insulina', 'Una MiniMed 780G con SmartGuard activado: quedan 5 días del equipo de infusión, 112 unidades en el reservorio y un 80 % de batería, su reloj y los nombres de sus modos.'],
	),
	setSet: page(
		'infusion-set',
		['Infusion set', 'The infusion set in use, drawn, with 5 days left and Log change; below, the last change, my infusion sets and the reminders to change it.'],
		['Equipo de infusión', 'El equipo de infusión en uso, dibujado, con 5 días por delante y Registrar cambio; debajo, el último cambio, mis equipos y los recordatorios para cambiarlo.'],
	),
	setPens: page(
		'insulin-pens',
		['Insulin pens', 'Where to touch the phone with the pen, the notification after each read, how priming is told apart, and your pens: a NovoPen 6 with rapid insulin.'],
		['Plumas de insulina', 'Dónde tocar el móvil con la pluma, la notificación tras cada lectura, cómo se distingue el purgado, y tus plumas: una NovoPen 6 con insulina rápida.'],
	),
	setStart: page(
		'settings',
		['Settings', 'The first page of Settings: a search, your profile and a row for each page, with what it has now.'],
		['Ajustes', 'La primera página de Ajustes: un buscador, tu perfil y una fila por página, con lo que tiene ahora.'],
	),
	setChoosePump: page(
		'choose-pump',
		['Choose pump', 'The pumps by how their data arrives, each way with its map: the ones that bring your glucose too, as the MiniMed 780G, and the ones where it comes separately.'],
		['Elegir bomba', 'Las bombas según cómo llegan sus datos, cada forma con su mapa: las que también traen tu glucosa, como la MiniMed 780G, y aquellas en las que llega por separado.'],
	),
	setChooseSource: page(
		'choose-source',
		['Choose source', 'Where your glucose can come from, each way with its map: a sensor Sukrara reads, as a FreeStyle Libre 3, or an app on this phone, as Juggluco.'],
		['Elegir fuente', 'De dónde puede venir tu glucosa, cada forma con su mapa: un sensor que lee Sukrara, como un FreeStyle Libre 3, o una app de este móvil, como Juggluco.'],
	),
	setGuide: page(
		'guide',
		['Graph and metrics', 'The guide to the symbols, with made-up examples: the label under the value, the colours, the rings, the active insulin drop and the octagon.'],
		['Gráfica y métricas', 'La guía de los símbolos, con ejemplos inventados: la etiqueta bajo el valor, los colores, los anillos, la gota de insulina activa y el octágono.'],
	),
	macSetSource: macPage(
		'source',
		['Source', 'Source on the Mac: whose glucose it is and a map of how the sensor and the pump reach Sukrara, with Choose Pump… and Choose Source…'],
		['Fuente', 'Fuente en el Mac: de quién es la glucosa y un mapa de cómo llegan el sensor y la bomba a Sukrara, con Elegir bomba… y Elegir fuente…'],
	),
	macSetPump: macPage(
		'insulin-pump',
		['Insulin Pump', 'Insulin Pump on the Mac: a MiniMed 780G with SmartGuard on, and what is left of the infusion set, the reservoir and the battery.'],
		['Bomba de insulina', 'Bomba de insulina en el Mac: una MiniMed 780G con un objetivo temporal, y lo que queda del equipo de infusión, el reservorio y la batería.'],
	),
	macSetSet: macPage(
		'infusion-set',
		['Infusion Set', 'Infusion Set on the Mac: the set in use with 7 days left, the last change, Log Change… and My Infusion Sets.'],
		['Equipo de infusión', 'Equipo de infusión en el Mac: el equipo en uso con 1 día de retraso, el último cambio, Registrar cambio… y Mis equipos.'],
	),
} satisfies Record<string, Screen>;
