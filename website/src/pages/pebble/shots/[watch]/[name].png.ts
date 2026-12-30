// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// The Pebble's pictures (lib/pebble.ts), three pixels for each of the watch's: whatever size a browser shows them at, the
// pixels stay even and sharp. A few KB each.
import type { APIRoute, GetStaticPaths } from 'astro';
import sharp from 'sharp';
import { pictures } from '../../../../lib/pebble';

export const getStaticPaths: GetStaticPaths = () =>
	pictures().map(({ watch, name, file }) => ({ params: { watch, name }, props: { file } }));

export const GET: APIRoute = async ({ props }) => {
	const image = sharp(props.file);
	const { width = 0 } = await image.metadata();
	const png = await image.resize({ width: width * 3, kernel: 'nearest' }).png({ palette: true, effort: 7 }).toBuffer();
	return new Response(new Uint8Array(png), { headers: { 'Content-Type': 'image/png' } });
};
