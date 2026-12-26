// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// The link preview of every page (/og/<page id>.png, 1200 × 630): its title and description on the brand gradient,
// with the app icon. The Pebble page's is Hills' banner, as in Pebble's store: in a forum it says more than its title.
// route-data.ts points each page's og:image here.
import { join } from 'node:path';
import type { APIRoute } from 'astro';
import { getCollection } from 'astro:content';
import { OGImageRoute } from 'astro-og-canvas';
import sharp from 'sharp';

const entries = await getCollection('docs');
const pages = Object.fromEntries(entries.map(({ id, data }) => [id || 'index', data]));

const titled = await OGImageRoute({
	param: 'route',
	pages,
	getImageOptions: (_path, page: (typeof pages)[string]) => ({
		title: page.title,
		description: page.description,
		logo: { path: '../assets/brand/sukrara/web/apple-touch-icon.png', size: [110] },
		bgGradient: [
			[27, 181, 201],
			[11, 46, 94],
		],
		padding: 70,
		font: {
			title: { families: ['Nunito'], weight: 'ExtraBold', size: 68, lineHeight: 1.1, color: [255, 255, 255] },
			description: { families: ['Nunito'], weight: 'Normal', size: 34, lineHeight: 1.35, color: [226, 244, 248] },
		},
		fonts: ['./node_modules/@fontsource-variable/nunito/files/nunito-latin-wght-normal.woff2'],
	}),
});

/** Pages whose preview is a banner with its words, 1440 × 640 (scripts/pebble-art.py). */
const BANNERS: Record<string, string> = { 'pebble.png': 'en', 'es/pebble.png': 'es' };

/**
 * The banner at the preview's width. Above and below, where nothing is written, it goes on: the night and the dawn as their own mirror, the
 * strap and the day around it (`watch`: where they begin) as they end.
 */
async function banner(lang: string): Promise<Buffer> {
	const [room, watch] = [{ top: 38, bottom: 50 }, { left: 750, width: 450 }];
	const wide = await sharp(join(process.cwd(), `src/assets/pebble-banners/${lang}/preview.webp`))
		.resize({ width: 1220, height: 542 })
		.extract({ left: 12, top: 0, width: 1200, height: 542 })
		.png()
		.toBuffer();
	const along = await sharp(wide).extract({ ...watch, top: 0, height: 542 }).extend({ ...room, extendWith: 'copy' }).png().toBuffer();
	const whole = await sharp(wide).extend({ ...room, extendWith: 'mirror' }).png().toBuffer();
	return sharp(whole).composite([{ input: along, left: watch.left, top: 0 }]).png({ palette: true, colours: 256, dither: 0 }).toBuffer();
}

export const getStaticPaths = titled.getStaticPaths;
export const GET: APIRoute = async (context) => {
	const lang = BANNERS[context.params.route!];
	return lang ? new Response(new Uint8Array(await banner(lang)), { headers: { 'Content-Type': 'image/png' } }) : titled.GET(context);
};
