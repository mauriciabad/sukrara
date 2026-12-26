// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
/**
 * Sukrara for Pebble on the site: its screens (components/pebble/screens.json), their pictures, and what is true today, read
 * from the one registry the phone and the watch builds read (contracts/watchface/payload/pebble.json), so the pages say it
 * by themselves the day it changes.
 */
import { existsSync, readdirSync } from 'node:fs';
import { join } from 'node:path';
import spec from '../components/pebble/screens.json' with { type: 'json' };
import registry from '../../../contracts/watchface/payload/pebble.json' with { type: 'json' };

export type Lang = 'en' | 'es';
type Localized = Record<Lang, string>;
interface Watch {
	name: string;
	size: number[];
	round?: boolean;
}
interface Named {
	title: Localized;
	note: Localized;
}

export const WATCHES: Record<string, Watch> = spec.watches;
export const FACES: Record<string, Localized> = spec.faces;
export const MOMENTS: Record<string, Named> = spec.moments;
export const SCREENS: Record<string, Named> = spec.screens;
/** The first Pebble's one page, in place of all SCREENS. */
export const FIRST: Record<string, Named> = spec.first;

/** Where a picture is told from the site's other files: one pixel a pixel, by apps/pebble/tools/pictures.py. */
const FILES = join(process.cwd(), 'src/assets/pebble');

/** Every picture: watch and name (`-es` at its end: the same in Spanish). */
export const pictures = () =>
	Object.keys(WATCHES).flatMap((watch) =>
		readdirSync(join(FILES, watch))
			.filter((file) => file.endsWith('.webp'))
			.map((file) => ({ watch, name: file.slice(0, -'.webp'.length), file: join(FILES, watch, file) })),
	);

/** A picture's address, in the page's language when there is one. The build stops at one that isn't there. */
export function picture(watch: string, name: string, lang: Lang): string {
	const has = (n: string) => existsSync(join(FILES, watch, `${n}.webp`));
	if (!has(name)) throw new Error(`Pebble: no picture ${watch}/${name} (apps/pebble/tools/pictures.py)`);
	return `/pebble/shots/${watch}/${lang === 'es' && has(`${name}-es`) ? `${name}-es` : name}.png`;
}

/** What a picture is, by its name: a face's moment (`hills-low`), a screen of the app, or the first Pebble's page. */
export function named(name: string, lang: Lang): { title: string; note: string } {
	const screen = SCREENS[name] ?? FIRST[name];
	if (screen) return { title: screen.title[lang], note: screen.note[lang] };
	const [face, moment] = [name.slice(0, name.indexOf('-')), name.slice(name.indexOf('-') + 1)];
	if (!FACES[face] || !MOMENTS[moment]) throw new Error(`Pebble: screens.json has no ${name}`);
	return { title: `${FACES[face][lang]}, ${MOMENTS[moment].title[lang].toLowerCase()}`, note: MOMENTS[moment].note[lang] };
}

export type PebbleApp = 'app' | 'hills' | 'tilt' | 'plugin';

/** Each one's page in Pebble's store, or nothing while it isn't there. */
export const store = (app: PebbleApp): string | undefined => {
	const id = registry.apps.find((a) => a.app === app)?.store;
	return id ? `https://apps.repebble.com/${id}` : undefined;
};

/** What the pages say only once it is so. */
export const IS = {
	/** Everything of ours is in Pebble's store. */
	store: () => (['app', 'hills', 'tilt', 'plugin'] as const).every(store),
	/** Sukrara talks to Pebble's own phone app: its certificate is known (docs/68 "The Pebble app's certificate"). */
	pebbleApp: () => registry.phoneApps.some((a) => a.app === 'pebble' && a.cert !== null),
};
