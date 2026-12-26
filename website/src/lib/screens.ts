// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
/**
 * Every app picture the site shows, by name, with its alt text in both languages. Pictures come from where they're
 * already kept, so they follow the apps:
 *   - Android screenshot goldens (website/src/assets/android): drawn by the app's own code from synthetic data, light
 *     and dark; recording the goldens (`recordGoldens`, the Goldens workflow) refreshes these copies;
 *   - the example day's card, drawn by `sukrara-snap showcase` (website/src/assets/showcase);
 *   - Mac renders by `sukrara-snap` (website/src/assets/mac: how to render them again is in website/README.md);
 *   - the Windows app's own windows, living the example day (website/src/assets/windows, the same README);
 *   - Sukrara Aura renders by its reference implementation (website/src/assets/garmin, the same README);
 *   - Android Auto's card, cut out of the test head unit's screen (website/src/assets/car, docs/58-android-auto.md);
 *   - the pages of the apps' settings (lib/settings-screens.ts);
 *   - report pictures in docs/img.
 * A golden that's renamed or deleted fails the build here, never a broken picture on the site.
 */
import type { ImageMetadata } from 'astro';
import { SETTINGS_SCREENS } from './settings-screens';

// The example day (website/README.md "Pictures"): the card of someone with a pen and of someone with a pump.
import cardDark from '../assets/showcase/en/pen-card-dark.webp';
import cardLight from '../assets/showcase/en/pen-card-light.webp';
import cardDarkEs from '../assets/showcase/es/pen-card-dark.webp';
import cardLightEs from '../assets/showcase/es/pen-card-light.webp';
import pumpDark from '../assets/showcase/en/pump-card-dark.webp';
import pumpLight from '../assets/showcase/en/pump-card-light.webp';
import pumpDarkEs from '../assets/showcase/es/pump-card-dark.webp';
import pumpLightEs from '../assets/showcase/es/pump-card-light.webp';
import lockscreenDark from '../assets/android/widget-lock-fresh-dark.webp';
import lockscreenLight from '../assets/android/widget-lock-fresh-light.webp';
import widgetDark from '../assets/android/widget-combined-4x2-fresh-dark.webp';
import widgetLight from '../assets/android/widget-combined-4x2-fresh-light.webp';
import treatmentsDark from '../assets/android/treatment-list-dark.webp';
import treatmentsLight from '../assets/android/treatment-list-light.webp';
import shareDark from '../assets/android/share-screen-new-dark.webp';
import shareLight from '../assets/android/share-screen-new-light.webp';
import lockTreatmentDark from '../assets/android/treatment-dialog-lock-dark.webp';
import lockTreatmentLight from '../assets/android/treatment-dialog-lock-light.webp';
import carCardDark from '../assets/car/en/card-dark.webp';
import carCardLight from '../assets/car/en/card-light.webp';
import carCardDarkEs from '../assets/car/es/card-dark.webp';
import carCardLightEs from '../assets/car/es/card-light.webp';
import home from '@repo/docs/img/home/home.webp';
import alert from '@repo/docs/img/notification/alert-actions.webp';
import statusBar from '@repo/docs/img/statusbar-chip.webp';
import macWidgetDark from '../assets/mac/en/widget-dark.webp';
import macWidgetLight from '../assets/mac/en/widget-light.webp';
import macWidgetDarkEs from '../assets/mac/es/widget-dark.webp';
import macWidgetLightEs from '../assets/mac/es/widget-light.webp';
import macPanelDark from '../assets/mac/en/panel-dark.webp';
import macPanelLight from '../assets/mac/en/panel-light.webp';
import macPanelDarkEs from '../assets/mac/es/panel-dark.webp';
import macPanelLightEs from '../assets/mac/es/panel-light.webp';
import macReportDark from '../assets/mac/en/report-dark.webp';
import macReportLight from '../assets/mac/en/report-light.webp';
import macReportDarkEs from '../assets/mac/es/report-dark.webp';
import macReportLightEs from '../assets/mac/es/report-light.webp';
import macTreatmentDark from '../assets/mac/en/treatment-add-dark.webp';
import macTreatmentLight from '../assets/mac/en/treatment-add-light.webp';
import macTreatmentDarkEs from '../assets/mac/es/treatment-add-dark.webp';
import macTreatmentLightEs from '../assets/mac/es/treatment-add-light.webp';
import winPanelDark from '../assets/windows/en/panel-dark.webp';
import winPanelLight from '../assets/windows/en/panel-light.webp';
import winPanelDarkEs from '../assets/windows/es/panel-dark.webp';
import winPanelLightEs from '../assets/windows/es/panel-light.webp';
import winHomeDark from '../assets/windows/en/home-dark.webp';
import winHomeLight from '../assets/windows/en/home-light.webp';
import winHomeDarkEs from '../assets/windows/es/home-dark.webp';
import winHomeLightEs from '../assets/windows/es/home-light.webp';
import winReportDark from '../assets/windows/en/report-dark.webp';
import winReportLight from '../assets/windows/en/report-light.webp';
import winReportDarkEs from '../assets/windows/es/report-dark.webp';
import winReportLightEs from '../assets/windows/es/report-light.webp';
import winTreatmentDark from '../assets/windows/en/treatment-add-dark.webp';
import winTreatmentLight from '../assets/windows/en/treatment-add-light.webp';
import winTreatmentDarkEs from '../assets/windows/es/treatment-add-dark.webp';
import winTreatmentLightEs from '../assets/windows/es/treatment-add-light.webp';
import garminHero from '../assets/garmin/en/hero.webp';
import garminHeroEs from '../assets/garmin/es/hero.webp';
import garminHigh from '../assets/garmin/en/high.webp';
import garminHighEs from '../assets/garmin/es/high.webp';
import garminLow from '../assets/garmin/en/low.webp';
import garminLowEs from '../assets/garmin/es/low.webp';
import garminVeryHigh from '../assets/garmin/en/very-high.webp';
import garminVeryHighEs from '../assets/garmin/es/very-high.webp';
import garminSparkline from '../assets/garmin/en/sparkline.webp';
import garminSparklineEs from '../assets/garmin/es/sparkline.webp';
import garminPrivate from '../assets/garmin/en/private.webp';
import garminPrivateEs from '../assets/garmin/es/private.webp';
import garminOld from '../assets/garmin/en/old.webp';
import garminOldEs from '../assets/garmin/es/old.webp';
import garminAlwaysOn from '../assets/garmin/en/always-on.webp';
import garminAlwaysOnEs from '../assets/garmin/es/always-on.webp';
import garminNight from '../assets/garmin/en/night.webp';
import garminNightEs from '../assets/garmin/es/night.webp';

type Lang = 'en' | 'es';
interface Pictures {
	light: ImageMetadata;
	/** The dark theme's picture; the light one in both themes when there's none. */
	dark?: ImageMetadata;
}
export interface Screen {
	/** Per language; Spanish falls back to English. */
	pictures: Partial<Record<Lang, Pictures>> & { en: Pictures };
	alt: Record<Lang, string>;
	/** The picture's plain background, per theme, when it's drawn edge to edge: shown as a margin around it. */
	ground?: { light: string; dark: string };
	/** A round watch screen: shown in a plain dark ring (no brand's bezel), the same in both themes. */
	round?: true;
	/** The app page it shows, by its title in the app: its caption in a <Gallery groups>. */
	page?: Record<Lang, string>;
}

export const SCREENS = {
	...SETTINGS_SCREENS,
	card: {
		pictures: { en: { light: cardLight, dark: cardDark }, es: { light: cardLightEs, dark: cardDarkEs } },
		ground: { light: '#ffffff', dark: '#1c1c1e' },
		alt: {
			en: '108 mg/dL with its trend arrow, 6 units of insulin and 55 g of carbs 8 minutes ago, 93% of the last 7 days in range with its laurel, and the graph of the day: breakfast, a low treated with carbs, lunch and a small correction.',
			es: '108 mg/dL con su flecha de tendencia, 6 unidades de insulina y 55 g de hidratos hace 8 minutos, un 93 % de los últimos 7 días en rango con su laurel y la gráfica del día: el desayuno, una baja tratada con hidratos, la comida y una pequeña corrección.',
		},
	},
	pumpCard: {
		pictures: { en: { light: pumpLight, dark: pumpDark }, es: { light: pumpLightEs, dark: pumpDarkEs } },
		ground: { light: '#ffffff', dark: '#1c1c1e' },
		alt: {
			en: 'With an insulin pump: 108 mg/dL and its trend arrow, 55 g of carbs 8 minutes ago, 6.2 units of active insulin with 0.3 units per hour going in, and the graph with the active insulin below it, a set change, a Temp Target and a pause during sport, three boluses, and the time left of the pump battery, the insulin, the infusion set and the sensor.',
			es: 'Con una bomba de insulina: 108 mg/dL y su flecha de tendencia, 55 g de hidratos hace 8 minutos, 6,2 unidades de insulina activa con 0,3 unidades por hora entrando, y la gráfica con la insulina activa debajo, un cambio de equipo, un objetivo temporal y una pausa durante el deporte, tres bolos y lo que les queda a la batería de la bomba, la insulina, el equipo de infusión y el sensor.',
		},
	},
	widget: {
		pictures: { en: { light: widgetLight, dark: widgetDark } },
		alt: {
			en: 'A home-screen widget: 140 mg/dL, 72% of the day in range, and the night’s chart.',
			es: 'Un widget de la pantalla de inicio: 140 mg/dL, un 72 % del día en rango y la gráfica de la noche.',
		},
	},
	treatments: {
		pictures: { en: { light: treatmentsLight, dark: treatmentsDark } },
		alt: {
			en: 'The treatments list: rapid and long insulin, carbs and a note, each with the time, the glucose and trend then, and whether it reached LibreView.',
			es: 'La lista de tratamientos: insulina rápida y lenta, carbohidratos y una nota, cada uno con la hora, la glucosa y la tendencia de ese momento y si llegó a LibreView.',
		},
	},
	share: {
		pictures: { en: { light: shareLight, dark: shareDark } },
		alt: {
			en: 'Share with someone: an invite for one person, who asks to follow; you allow them. They see your glucose and trend, alerts, treatments and the sensor’s time left, end-to-end encrypted.',
			es: 'Compartir con alguien: una invitación para una persona, que pide seguirte; tú la aceptas. Ve tu glucosa y tendencia, las alertas, los tratamientos y el tiempo que le queda al sensor, cifrado de extremo a extremo.',
		},
	},
	lockTreatment: {
		pictures: { en: { light: lockTreatmentLight, dark: lockTreatmentDark } },
		alt: {
			en: 'Adding a treatment from the lock screen: rapid insulin, long insulin, carbs and a note.',
			es: 'Añadir un tratamiento desde la pantalla de bloqueo: insulina rápida, insulina lenta, carbohidratos y una nota.',
		},
	},
	home: {
		pictures: { en: { light: home } },
		alt: {
			en: 'Home on the phone: the wearer with six followers, a banner to share with the clinic through LibreView or Tidepool, a backup reminder, and the glucose and its graph with Add treatment.',
			es: 'El inicio en el móvil: quien lleva el sensor, con seis seguidores, un aviso para compartir con la consulta por LibreView o Tidepool, un recordatorio de copia de seguridad, y la glucosa y su gráfica con Añadir tratamiento.',
		},
	},
	carCard: {
		pictures: { en: { light: carCardLight, dark: carCardDark }, es: { light: carCardLightEs, dark: carCardDarkEs } },
		alt: {
			en: 'Android Auto’s music card: 107 mg/dL with its arrow, the time, a mini graph and two time-in-range rings on the song’s cover; below, the song’s title, pause, previous and next.',
			es: 'La tarjeta de música de Android Auto: 109 mg/dL con su flecha, la hora, una minigráfica y dos anillos de tiempo en rango en la portada de la canción; debajo, el título de la canción, pausa, anterior y siguiente.',
		},
	},
	lockscreen: {
		pictures: { en: { light: lockscreenLight, dark: lockscreenDark } },
		alt: {
			en: 'The lock screen widget: 140 mg/dL, 72% of the day in range and the night’s chart, around the fingerprint sensor.',
			es: 'El widget de la pantalla de bloqueo: 140 mg/dL, un 72 % del día en rango y la gráfica de la noche, alrededor del sensor de huellas.',
		},
	},
	alert: {
		pictures: { en: { light: alert } },
		alt: {
			en: 'A low glucose alert at 62 mg/dL falling, with buttons to mute it for 15 minutes to 2 hours, log carbs, or be reminded less often.',
			es: 'Una alerta de glucosa baja a 62 mg/dL bajando, con botones para silenciarla de 15 minutos a 2 horas, apuntar carbohidratos o que avise menos a menudo.',
		},
	},
	statusBar: {
		pictures: { en: { light: statusBar } },
		alt: {
			en: 'The status bar: Sukrara’s chip, 138 and rising fast, next to the clock.',
			es: 'La barra de estado: el chip de Sukrara, 138 y subiendo rápido, junto a la hora.',
		},
	},
	macPanel: {
		pictures: {
			en: { light: macPanelLight, dark: macPanelDark },
			es: { light: macPanelLightEs, dark: macPanelDarkEs },
		},
		alt: {
			en: 'Sukrara for Mac: 108, its trend arrow and the last hours in the menu bar; its panel with the glucose and the graph as on the phone, Mute All Alerts, Nearby over Bluetooth, and Add Treatment, Treatments, Glucose Report and Settings.',
			es: 'Sukrara para Mac: 108, su flecha de tendencia y las últimas horas en la barra de menús; su panel con la glucosa y la gráfica como en el móvil, Silenciar todas las alertas, Cerca por Bluetooth, y Añadir tratamiento, Tratamientos, Informe de glucosa y Ajustes.',
		},
	},
	macReport: {
		pictures: {
			en: { light: macReportLight, dark: macReportDark },
			es: { light: macReportLightEs, dark: macReportDarkEs },
		},
		alt: {
			en: 'The glucose report on the Mac: time in ranges over 90 days, average glucose, GMI and variability, each against the international consensus goal, and Export CSV.',
			es: 'El informe de glucosa en el Mac: tiempo en rangos durante 90 días, glucosa media, GMI y variabilidad, cada uno frente al objetivo del consenso internacional, y Exportar CSV.',
		},
	},
	macTreatment: {
		pictures: {
			en: { light: macTreatmentLight, dark: macTreatmentDark },
			es: { light: macTreatmentLightEs, dark: macTreatmentDarkEs },
		},
		alt: {
			en: 'Add Treatment on the Mac: rapid and long insulin, carbs and a note at once, now or earlier.',
			es: 'Añadir tratamiento en el Mac: insulina rápida y lenta, carbohidratos y una nota a la vez, ahora o antes.',
		},
	},
	macWidget: {
		pictures: {
			en: { light: macWidgetLight, dark: macWidgetDark },
			es: { light: macWidgetLightEs, dark: macWidgetDarkEs },
		},
		alt: {
			en: 'A Sukrara widget on the Mac desktop: 108 with its trend arrow, the last treatment, the time in range and the graph of the day.',
			es: 'Un widget de Sukrara en el escritorio del Mac: 108 con su flecha de tendencia, el último tratamiento, el tiempo en rango y la gráfica del día.',
		},
	},
	winPanel: {
		pictures: {
			en: { light: winPanelLight, dark: winPanelDark },
			es: { light: winPanelLightEs, dark: winPanelDarkEs },
		},
		alt: {
			en: 'Sukrara for Windows: its panel with 108, the trend arrow and the graph of the day as on the phone, Add treatment, Mute all, Treatments and Report, and whose glucose it is, over the internet; below, the floating glucose with the same value, arrow and the last hours.',
			es: 'Sukrara para Windows: su panel con 108, la flecha de tendencia y la gráfica del día como en el móvil, Añadir tratamiento, Silenciar todo, Tratamientos e Informe, y de quién es la glucosa, por internet; debajo, la glucosa flotante con el mismo valor, la flecha y las últimas horas.',
		},
	},
	winHome: {
		pictures: {
			en: { light: winHomeLight, dark: winHomeDark },
			es: { light: winHomeLightEs, dark: winHomeDarkEs },
		},
		alt: {
			en: 'The window of Sukrara for Windows: Home, Treatments, Report, Guides and Settings at the left, the glucose and its graph in large, and today’s treatments with Add treatment and Mute all alerts.',
			es: 'La ventana de Sukrara para Windows: Inicio, Tratamientos, Informe, Guías y Ajustes a la izquierda, la glucosa y su gráfica en grande, y los tratamientos de hoy con Añadir tratamiento y Silenciar todas las alertas.',
		},
	},
	winReport: {
		pictures: {
			en: { light: winReportLight, dark: winReportDark },
			es: { light: winReportLightEs, dark: winReportDarkEs },
		},
		alt: {
			en: 'The glucose report on Windows: time in ranges over 14 days, average glucose, GMI and variability, each against the international consensus goal, and Export CSV.',
			es: 'El informe de glucosa en Windows: tiempo en rangos durante 14 días, glucosa media, GMI y variabilidad, cada uno frente al objetivo del consenso internacional, y Exportar CSV.',
		},
	},
	winTreatment: {
		pictures: {
			en: { light: winTreatmentLight, dark: winTreatmentDark },
			es: { light: winTreatmentLightEs, dark: winTreatmentDarkEs },
		},
		alt: {
			en: 'Add treatment on Windows: 6 units of rapid insulin and 55 g of carbs, now, with room for long insulin and a note; it says that highs stay quiet for 1 h and lows for 15 min.',
			es: 'Añadir tratamiento en Windows: 6 unidades de insulina rápida y 55 g de hidratos, ahora, con sitio para insulina lenta y una nota; dice que las altas se callan 1 h y las bajas 15 min.',
		},
	},
	garmin: {
		pictures: { en: { light: garminHero }, es: { light: garminHeroEs } },
		round: true,
		alt: {
			en: 'Sukrara Aura on a round watch screen: Monday 16 November, 6,420 steps, 10:09, and 112 in green with the last hours as a small flat line beside it, in range; the level rail’s bead in the green band, 9 days of battery, 82 % time in range and 2 units of insulin 1 h 20 min ago.',
			es: 'Sukrara Aura en una pantalla de reloj redonda: lunes 16 de noviembre, 6.420 pasos, 10:09 y 112 en verde con las últimas horas como una pequeña línea plana al lado, en rango; la bolita del riel de nivel en la franja verde, 9 días de batería, 82 % de tiempo en rango y 2 unidades de insulina hace 1 h 20 min.',
		},
	},
	garminHigh: {
		pictures: { en: { light: garminHigh }, es: { light: garminHighEs } },
		round: true,
		alt: {
			en: 'Sukrara Aura, high: 236 in amber, rising, with the grain dial spread wide around it; alerts quiet for 25 more minutes after 4.5 units of insulin and 45 g of carbs 35 minutes ago.',
			es: 'Sukrara Aura, alta: 236 en ámbar, subiendo, con el grano extendido a su alrededor; alertas en calma 25 minutos más tras 4,5 unidades de insulina y 45 g de hidratos hace 35 minutos.',
		},
	},
	garminLow: {
		pictures: { en: { light: garminLow }, es: { light: garminLowEs } },
		round: true,
		alt: {
			en: 'Sukrara Aura, low: 62 in red, falling, with a red glow rising from below and the Carbs pill under it.',
			es: 'Sukrara Aura, baja: 62 en rojo, bajando, con un brillo rojo desde abajo y la píldora Hidratos debajo.',
		},
	},
	garminVeryHigh: {
		pictures: { en: { light: garminVeryHigh }, es: { light: garminVeryHighEs } },
		round: true,
		alt: {
			en: 'Sukrara Aura, very high: 320 in magenta, steady, magenta lasers across the face and the Insulin pill under it.',
			es: 'Sukrara Aura, muy alta: 320 en magenta, estable, láseres magenta cruzando la esfera y la píldora Insulina debajo.',
		},
	},
	garminSparkline: {
		pictures: { en: { light: garminSparkline }, es: { light: garminSparklineEs } },
		round: true,
		alt: {
			en: 'Sukrara Aura with the last hour instead of the arrow: 77, turning up after a dip, as a small line next to the value.',
			es: 'Sukrara Aura con la última hora en vez de la flecha: 77, subiendo tras una bajada, como una pequeña línea junto al valor.',
		},
	},
	garminPrivate: {
		pictures: { en: { light: garminPrivate }, es: { light: garminPrivateEs } },
		round: true,
		alt: {
			en: 'Sukrara Aura in private mode while you hold the screen: 142 with a shrinking neon line under it, before it hides again.',
			es: 'Sukrara Aura en modo privado mientras mantienes la pantalla: 142 con una línea neón que se acorta debajo, antes de ocultarse otra vez.',
		},
	},
	garminOld: {
		pictures: { en: { light: garminOld }, es: { light: garminOldEs } },
		round: true,
		alt: {
			en: 'Sukrara Aura with an old reading: 104 struck through in grey, a hollow ring instead of the arrow, and the reading’s time, 10:00.',
			es: 'Sukrara Aura con una lectura antigua: 104 tachado en gris, un anillo hueco en vez de la flecha y la hora de la lectura, 10:00.',
		},
	},
	garminAlwaysOn: {
		pictures: { en: { light: garminAlwaysOn }, es: { light: garminAlwaysOnEs } },
		round: true,
		alt: {
			en: 'Sukrara Aura always-on: the time outlined and 112 in green on black, without fields or dial.',
			es: 'Sukrara Aura siempre activa: la hora perfilada y 112 en verde sobre negro, sin campos ni fondo.',
		},
	},
	garminNight: {
		pictures: { en: { light: garminNight }, es: { light: garminNightEs } },
		round: true,
		alt: {
			en: 'Sukrara Aura at night: the same face in dimmer colours, 118 steady and in range.',
			es: 'Sukrara Aura de noche: la misma esfera en colores más tenues, 118 estable y en rango.',
		},
	},
} satisfies Record<string, Screen>;

export type ScreenName = keyof typeof SCREENS;
