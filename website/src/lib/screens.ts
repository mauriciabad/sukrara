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
 *   - the glucose on Windows' taskbar, drawn by the app's own code (website/src/assets/windows/bar, the same README);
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
// The glucose on Windows' taskbar, every way it can be shown (website/README.md "Pictures").
import winDesktopDark from '../assets/windows/bar/en/desktop-dark.webp';
import winDesktopLight from '../assets/windows/bar/en/desktop-light.webp';
import winDesktopDarkEs from '../assets/windows/bar/es/desktop-dark.webp';
import winDesktopLightEs from '../assets/windows/bar/es/desktop-light.webp';
import winAlertDark from '../assets/windows/bar/en/alert-dark.webp';
import winAlertLight from '../assets/windows/bar/en/alert-light.webp';
import winAlertDarkEs from '../assets/windows/bar/es/alert-dark.webp';
import winAlertLightEs from '../assets/windows/bar/es/alert-light.webp';
import winBarTaskbarDark from '../assets/windows/bar/taskbar-dark.webp';
import winBarTaskbarLight from '../assets/windows/bar/taskbar-light.webp';
import winBarStartDark from '../assets/windows/bar/start-dark.webp';
import winBarStartLight from '../assets/windows/bar/start-light.webp';
import winBarRoomDark from '../assets/windows/bar/room-dark.webp';
import winBarRoomLight from '../assets/windows/bar/room-light.webp';
import winBarSideDark from '../assets/windows/bar/side-dark.webp';
import winBarSideLight from '../assets/windows/bar/side-light.webp';
import winBarOldDark from '../assets/windows/bar/old-dark.webp';
import winBarOldLight from '../assets/windows/bar/old-light.webp';
import winBarNoneDark from '../assets/windows/bar/en/none-dark.webp';
import winBarNoneLight from '../assets/windows/bar/en/none-light.webp';
import winBarNoneDarkEs from '../assets/windows/bar/es/none-dark.webp';
import winBarNoneLightEs from '../assets/windows/bar/es/none-light.webp';
import winBarFloatingDark from '../assets/windows/bar/floating-dark.webp';
import winBarFloatingLight from '../assets/windows/bar/floating-light.webp';
import winBarSizesDark from '../assets/windows/bar/sizes-dark.webp';
import winBarSizesLight from '../assets/windows/bar/sizes-light.webp';
import winBarIconDark from '../assets/windows/bar/icon-dark.webp';
import winBarIconLight from '../assets/windows/bar/icon-light.webp';
import winBarIconsDark from '../assets/windows/bar/icons-dark.webp';
import winBarIconsLight from '../assets/windows/bar/icons-light.webp';
import winBarArrowSparkRightDark from '../assets/windows/bar/arrow-graph-right-dark.webp';
import winBarArrowSparkRightLight from '../assets/windows/bar/arrow-graph-right-light.webp';
import winBarArrowSparkLeftDark from '../assets/windows/bar/arrow-graph-left-dark.webp';
import winBarArrowSparkLeftLight from '../assets/windows/bar/arrow-graph-left-light.webp';
import winBarArrowDark from '../assets/windows/bar/arrow-dark.webp';
import winBarArrowLight from '../assets/windows/bar/arrow-light.webp';
import winBarSparkRightDark from '../assets/windows/bar/graph-right-dark.webp';
import winBarSparkRightLight from '../assets/windows/bar/graph-right-light.webp';
import winBarSparkLeftDark from '../assets/windows/bar/graph-left-dark.webp';
import winBarSparkLeftLight from '../assets/windows/bar/graph-left-light.webp';
import winBarTextDark from '../assets/windows/bar/value-text-dark.webp';
import winBarTextLight from '../assets/windows/bar/value-text-light.webp';
import winBarPillDark from '../assets/windows/bar/value-pill-dark.webp';
import winBarPillLight from '../assets/windows/bar/value-pill-light.webp';
import winBarMixedDark from '../assets/windows/bar/value-mixed-dark.webp';
import winBarMixedLight from '../assets/windows/bar/value-mixed-light.webp';
import winBarNoColorDark from '../assets/windows/bar/no-colour-dark.webp';
import winBarNoColorLight from '../assets/windows/bar/no-colour-light.webp';
import winBarInsulinDark from '../assets/windows/bar/en/insulin-dark.webp';
import winBarInsulinLight from '../assets/windows/bar/en/insulin-light.webp';
import winBarInsulinDarkEs from '../assets/windows/bar/es/insulin-dark.webp';
import winBarInsulinLightEs from '../assets/windows/bar/es/insulin-light.webp';
import winBarCornersDark from '../assets/windows/bar/corners-dark.webp';
import winBarCornersLight from '../assets/windows/bar/corners-light.webp';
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
	winDesktop: {
		pictures: {
			en: { light: winDesktopLight, dark: winDesktopDark },
			es: { light: winDesktopLightEs, dark: winDesktopDarkEs },
		},
		alt: {
			en: 'A Windows desktop with another app’s window. On the taskbar, between the widgets button and Start, your glucose: 108, its trend arrow and a mini graph. Above it, Sukrara’s panel, open: 108 and the graph of the day, Add treatment, Mute all, Treatments and Report.',
			es: 'Un escritorio de Windows con la ventana de otra app. En la barra de tareas, entre el botón de widgets e Inicio, tu glucosa: 108, su flecha de tendencia y una minigráfica. Encima, el panel de Sukrara abierto: 108 y la gráfica del día, Añadir tratamiento, Silenciar todo, Tratamientos e Informe.',
		},
	},
	winAlert: {
		pictures: {
			en: { light: winAlertLight, dark: winAlertDark },
			es: { light: winAlertLightEs, dark: winAlertDarkEs },
		},
		alt: {
			en: 'A very low alert: a Windows notification above the clock with 51 in a red square, “Very low, 51 mg/dL” and an arrow pointing down, a list to choose how long to mute, and the buttons Treatment, Repeat less and Mute. On the taskbar, 51 in a red pill.',
			es: 'Una alerta de glucosa muy baja: una notificación de Windows encima del reloj con 51 en un cuadrado rojo, «Muy baja, 51 mg/dL» y una flecha hacia abajo, una lista para elegir cuánto silenciar y los botones Tratamiento, Repetir menos y Silenciar. En la barra de tareas, 51 en una píldora roja.',
		},
	},
	winBarTaskbar: {
		pictures: { en: { light: winBarTaskbarLight, dark: winBarTaskbarDark } },
		alt: {
			en: 'The right end of the taskbar: after the open apps, 108, its trend arrow and a mini graph of the last 3 hours stand beside the ^, the network, sound and battery icons and the clock.',
			es: 'El extremo derecho de la barra de tareas: tras las apps abiertas, 108, su flecha de tendencia y una minigráfica de las últimas 3 horas, junto a la ^, los iconos de red, sonido y batería y el reloj.',
		},
	},
	winBarStart: {
		pictures: { en: { light: winBarStartLight, dark: winBarStartDark } },
		alt: {
			en: 'The left end of a taskbar full of apps: the widgets button with the weather, then 108, its trend arrow and the mini graph, then Start and a long row of apps.',
			es: 'El extremo izquierdo de una barra de tareas llena de apps: el botón de widgets con el tiempo, luego 108, su flecha de tendencia y la minigráfica, y después Inicio y una larga fila de apps.',
		},
	},
	winBarRoom: {
		pictures: { en: { light: winBarRoomLight, dark: winBarRoomDark } },
		alt: {
			en: 'The same taskbar three times, each with one more app open: first 108, its trend arrow and the mini graph; then 108 and the arrow; last, only 108.',
			es: 'La misma barra de tareas tres veces, cada una con una app abierta más: primero 108, su flecha de tendencia y la minigráfica; luego 108 y la flecha; al final, solo 108.',
		},
	},
	winBarSide: {
		pictures: { en: { light: winBarSideLight, dark: winBarSideDark } },
		alt: {
			en: 'A taskbar at the left side of the screen: above the icons and the clock, 108 with its trend arrow under it.',
			es: 'Una barra de tareas en el lado izquierdo de la pantalla: encima de los iconos y del reloj, 108 con su flecha de tendencia debajo.',
		},
	},
	winBarOld: {
		pictures: { en: { light: winBarOldLight, dark: winBarOldDark } },
		alt: {
			en: 'An old reading on the taskbar: 108 in grey with a line through it, a ring instead of the arrow, and a faded mini graph.',
			es: 'Una lectura antigua en la barra de tareas: 108 en gris y tachado, un anillo en lugar de la flecha y la minigráfica apagada.',
		},
	},
	winBarNone: {
		pictures: {
			en: { light: winBarNoneLight, dark: winBarNoneDark },
			es: { light: winBarNoneLightEs, dark: winBarNoneDarkEs },
		},
		alt: {
			en: 'On the taskbar, instead of the number: a crossed-out sensor signal and “No readings”, in grey.',
			es: 'En la barra de tareas, en lugar del número: la señal del sensor tachada y «Sin lecturas», en gris.',
		},
	},
	winBarFloating: {
		pictures: { en: { light: winBarFloatingLight, dark: winBarFloatingDark } },
		alt: {
			en: 'The floating glucose: 108, its trend arrow and a mini graph in a small card above the clock, over the corner of another window.',
			es: 'La glucosa flotante: 108, su flecha de tendencia y una minigráfica en una pequeña tarjeta encima del reloj, sobre la esquina de otra ventana.',
		},
	},
	winBarSizes: {
		pictures: { en: { light: winBarSizesLight, dark: winBarSizesDark } },
		alt: {
			en: 'The floating glucose in its three sizes, small, medium and large: each with 108, its trend arrow and the mini graph.',
			es: 'La glucosa flotante en sus tres tamaños, pequeño, mediano y grande: cada uno con 108, su flecha de tendencia y la minigráfica.',
		},
	},
	winBarIcon: {
		pictures: { en: { light: winBarIconLight, dark: winBarIconDark } },
		alt: {
			en: 'Only the icon: 108 as small as the other icons of the taskbar, between the ^ and the network icon.',
			es: 'Solo el icono: 108, tan pequeño como los demás iconos de la barra de tareas, entre la ^ y el icono de red.',
		},
	},
	winBarIcons: {
		pictures: { en: { light: winBarIconsLight, dark: winBarIconsDark } },
		alt: {
			en: 'The icon close up, six times: 108; 152 with a triangle above it; 96 with two triangles below it; 51 and a triangle down in a red square; 276 and a triangle up in an orange square; and a crossed-out sensor signal.',
			es: 'El icono de cerca, seis veces: 108; 152 con un triángulo encima; 96 con dos triángulos debajo; 51 y un triángulo hacia abajo en un cuadrado rojo; 276 y un triángulo hacia arriba en un cuadrado naranja; y la señal del sensor tachada.',
		},
	},
	winBarArrowSparkRight: {
		pictures: { en: { light: winBarArrowSparkRightLight, dark: winBarArrowSparkRightDark } },
		alt: {
			en: '112, its trend arrow and, to their right, the mini graph.',
			es: '112, su flecha de tendencia y, a su derecha, la minigráfica.',
		},
	},
	winBarArrowSparkLeft: {
		pictures: { en: { light: winBarArrowSparkLeftLight, dark: winBarArrowSparkLeftDark } },
		alt: {
			en: 'The mini graph and, to its right, 112 with its trend arrow.',
			es: 'La minigráfica y, a su derecha, 112 con su flecha de tendencia.',
		},
	},
	winBarArrow: {
		pictures: { en: { light: winBarArrowLight, dark: winBarArrowDark } },
		alt: {
			en: '112 and its trend arrow, without a mini graph.',
			es: '112 y su flecha de tendencia, sin minigráfica.',
		},
	},
	winBarSparkRight: {
		pictures: { en: { light: winBarSparkRightLight, dark: winBarSparkRightDark } },
		alt: {
			en: '112 and, to its right, the mini graph, whose end points where the glucose is going. No arrow.',
			es: '112 y, a su derecha, la minigráfica, cuyo final apunta hacia donde va la glucosa. Sin flecha.',
		},
	},
	winBarSparkLeft: {
		pictures: { en: { light: winBarSparkLeftLight, dark: winBarSparkLeftDark } },
		alt: {
			en: 'The mini graph, whose end points where the glucose is going, and 112 to its right. No arrow.',
			es: 'La minigráfica, cuyo final apunta hacia donde va la glucosa, y 112 a su derecha. Sin flecha.',
		},
	},
	winBarText: {
		pictures: { en: { light: winBarTextLight, dark: winBarTextDark } },
		alt: {
			en: 'The value as text in four ranges, each with its trend arrow: 51 and 63 in shades of red, 125 in the taskbar’s own colour and 276 in orange.',
			es: 'El valor como texto en cuatro rangos, cada uno con su flecha de tendencia: 51 y 63 en tonos rojos, 125 en el color de la barra de tareas y 276 en naranja.',
		},
	},
	winBarPill: {
		pictures: { en: { light: winBarPillLight, dark: winBarPillDark } },
		alt: {
			en: 'The value always in a pill, in four ranges, each with its trend arrow: 51 and 63 in shades of red, 125 in the taskbar’s own colour and 276 in orange.',
			es: 'El valor siempre en una píldora, en cuatro rangos, cada uno con su flecha de tendencia: 51 y 63 en tonos rojos, 125 en el color de la barra de tareas y 276 en naranja.',
		},
	},
	winBarMixed: {
		pictures: { en: { light: winBarMixedLight, dark: winBarMixedDark } },
		alt: {
			en: 'A pill only when very low or very high: 51 in a red pill, 63 as red text, 125 as text in the taskbar’s own colour and 276 in an orange pill.',
			es: 'Píldora solo cuando está muy baja o muy alta: 51 en una píldora roja, 63 como texto rojo, 125 como texto en el color de la barra de tareas y 276 en una píldora naranja.',
		},
	},
	winBarNoColor: {
		pictures: { en: { light: winBarNoColorLight, dark: winBarNoColorDark } },
		alt: {
			en: 'Without colour by range: 51, 63, 125 and 276 with their trend arrows, all in the taskbar’s own colour; 51 and 276 are still in a pill.',
			es: 'Sin color según el rango: 51, 63, 125 y 276 con sus flechas de tendencia, todos en el color de la barra de tareas; 51 y 276 siguen en una píldora.',
		},
	},
	winBarInsulin: {
		pictures: {
			en: { light: winBarInsulinLight, dark: winBarInsulinDark },
			es: { light: winBarInsulinLightEs, dark: winBarInsulinDarkEs },
		},
		alt: {
			en: '124, its trend arrow, the mini graph and, last, 2.4u: the active insulin.',
			es: '124, su flecha de tendencia, la minigráfica y, al final, 2,4u: la insulina activa.',
		},
	},
	winBarCorners: {
		pictures: { en: { light: winBarCornersLight, dark: winBarCornersDark } },
		alt: {
			en: 'The three corners a pill can have, each with 276 and its trend arrow: square, rounded and round.',
			es: 'Las tres esquinas que puede tener la píldora, cada una con 276 y su flecha de tendencia: cuadradas, redondeadas y redondas.',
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
