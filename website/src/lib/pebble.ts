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
import { gzipSync } from 'node:zlib';
import sharp from 'sharp';
import { pack } from '../components/pebble/pack';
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

/** The opening's pictures (PebbleBanners). */
export const BANNERS: Record<string, Named & { alt: Localized }> = spec.banners;

/** A story of the watch app that moves: its frames as [name, ms], and the steps that begin at one. */
export interface Story extends Named {
	frames: [string, number][];
	steps: (Named & { from: string })[];
}
/** A day on both faces, and the app's stories. */
export const DAY = spec.moving.day as unknown as Named & { from: number; happens: [number, Localized][] };
export const STORIES = { log: spec.moving.log, alert: spec.moving.alert } as unknown as Record<'log' | 'alert', Story>;

/** Where a picture is told from the site's other files: one pixel a pixel, by apps/pebble/tools/pictures.py. */
const FILES = join(process.cwd(), 'src/assets/pebble');
/** The ones that move, by scripts/pebble-art.py. The first Pebble's faces are the 2 Duo's. */
const MOVING = join(process.cwd(), 'src/assets/pebble-moving');
const mover = (watch: string) => (watch === 'aplite' ? 'flint' : watch);

const webps = (folder: string, watch: string) =>
	readdirSync(folder)
		.filter((file) => file.endsWith('.webp'))
		.map((file) => ({ watch, name: file.slice(0, -'.webp'.length), file: join(folder, file) }));

/** Every picture that moves: a face's day (`hills-day`) and the app's stories (`log`), `-es` as below. */
export const films = () =>
	Object.keys(WATCHES).flatMap((watch) =>
		webps(join(MOVING, mover(watch)), watch).filter(({ name }) => watch !== 'aplite' || name.endsWith('-day')),
	);

/** Every picture: watch and name (`-es` at its end: the same in Spanish). Of one that moves, its first frame. */
export const pictures = () => [...Object.keys(WATCHES).flatMap((watch) => webps(join(FILES, watch), watch)), ...films()];

/** How long one takes, in ms. */
export const lasts = async (watch: string, name: string) =>
	((await sharp(join(MOVING, watch, `${name}.webp`), { animated: true, limitInputPixels: false }).metadata()).delay ?? []).reduce((a, b) => a + b, 0);

/** One that moves, as the page plays it (components/pebble/film.ts). */
export async function filmed(file: string): Promise<Uint8Array> {
	const film = sharp(file, { animated: true, limitInputPixels: false });
	const { width = 0, pageHeight = 0, delay = [] } = await film.metadata();
	const raw = await film.ensureAlpha().raw().toBuffer();
	return gzipSync(pack(width, pageHeight, delay, new Uint32Array(raw.buffer, raw.byteOffset, raw.length / 4)), { level: 9 });
}

/** A picture's address, in the page's language when there is one. The build stops at one that isn't there. */
export function picture(watch: string, name: string, lang: Lang): string {
	const has = (n: string) => existsSync(join(FILES, watch, `${n}.webp`)) || existsSync(join(MOVING, mover(watch), `${n}.webp`));
	if (!has(name)) throw new Error(`Pebble: no picture ${watch}/${name} (apps/pebble/tools/pictures.py, scripts/pebble-art.py)`);
	return `/pebble/shots/${watch}/${lang === 'es' && has(`${name}-es`) ? `${name}-es` : name}.png`;
}

/** What a picture is, by its name: a face's moment (`hills-low`) or day, a screen of the app or a story, or the first Pebble's page. */
export function named(name: string, lang: Lang): { title: string; note: string } {
	const screen = SCREENS[name] ?? FIRST[name] ?? STORIES[name as 'log'];
	if (screen) return { title: screen.title[lang], note: screen.note[lang] };
	const [face, moment] = [name.slice(0, name.indexOf('-')), name.slice(name.indexOf('-') + 1)];
	const what = moment === 'day' ? DAY : MOMENTS[moment];
	if (!FACES[face] || !what) throw new Error(`Pebble: screens.json has no ${name}`);
	return { title: `${FACES[face][lang]}, ${what.title[lang].toLowerCase()}`, note: what.note[lang] };
}

export type PebbleApp = 'app' | 'hills' | 'tilt' | 'plugin';

/** Each one's page in Pebble's store, or nothing while it isn't there. */
export const store = (app: PebbleApp): string | undefined => {
	const id = registry.apps.find((a) => a.app === app)?.store;
	return id ? `https://apps.repebble.com/${id}` : undefined;
};

/** What the pages say only once it is so. */
export const IS = {
	/** Sukrara talks to Pebble's own phone app: its certificate is known (docs/68 "The Pebble app's certificate"). */
	pebbleApp: () => registry.phoneApps.some((a) => a.app === 'pebble' && a.cert !== null),
};
