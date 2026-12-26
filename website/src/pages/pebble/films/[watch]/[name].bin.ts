// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// The Pebble's pictures that move, packed for the page's player (lib/pebble.ts filmed, components/pebble/film.ts).
import type { APIRoute, GetStaticPaths } from 'astro';
import { filmed, films } from '../../../../lib/pebble';

export const getStaticPaths: GetStaticPaths = () => films().map(({ watch, name, file }) => ({ params: { watch, name }, props: { file } }));

export const GET: APIRoute = async ({ props }) =>
	new Response(new Uint8Array(await filmed(props.file)), { headers: { 'Content-Type': 'application/octet-stream' } });
