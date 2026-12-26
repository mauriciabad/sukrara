// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
/**
 * The Pebble's pictures that move: real screens, one after another (pack.ts), drawn on a canvas over the still picture that is there
 * without them. They come when they are about to be seen, play while they are, one player at a time on a page, and stop with its button. Where
 * a person asked for less motion or less data nothing moves or comes until they press it.
 */
import { ticker } from '../face-playground/ticker.ts';
import { unpack } from './pack.ts';

/** Draws the frame of this moment, in ms. */
type Film = (canvas: HTMLCanvasElement, ms: number) => void;

/** Three pixels for each of the watch's, as the still pictures: even and sharp at any size. */
const SCALE = 3;

async function load(url: string): Promise<Film> {
	const packed = await fetch(url);
	if (!packed.ok || !packed.body) throw new Error(url);
	const bytes = new Uint8Array(await new Response(packed.body.pipeThrough(new DecompressionStream('gzip'))).arrayBuffer());
	const { width, height, ms, colours, pixels } = unpack(bytes);
	const line = width * ms.length;
	let end = 0;
	const ends = ms.map((of) => (end += of));
	const small = document.createElement('canvas');
	[small.width, small.height] = [width, height];
	const pen = small.getContext('2d')!;
	const image = pen.createImageData(width, height);
	const rgba = new Uint32Array(image.data.buffer);
	return (canvas, at) => {
		const found = ends.findIndex((e) => at < e);
		const frame = found < 0 ? ends.length - 1 : found;
		if (canvas.dataset.frame === `${url} ${frame}`) return;
		canvas.dataset.frame = `${url} ${frame}`;
		for (let y = 0; y < height; y++) {
			const from = y * line + frame * width;
			for (let x = 0; x < width; x++) rgba[y * width + x] = colours[pixels[from + x]];
		}
		pen.putImageData(image, 0, 0);
		if (canvas.width !== width * SCALE || canvas.height !== height * SCALE) [canvas.width, canvas.height] = [width * SCALE, height * SCALE];
		const to = canvas.getContext('2d')!;
		to.imageSmoothingEnabled = false;
		to.clearRect(0, 0, canvas.width, canvas.height);
		to.drawImage(small, 0, 0, canvas.width, canvas.height);
	};
}

const still = matchMedia('(prefers-reduced-motion: reduce)');
const calm = () => still.matches || !!(navigator as { connection?: { saveData?: boolean } }).connection?.saveData;

type Player = ReturnType<typeof player>;
/** The players on screen, the one that plays last. */
let seen: Player[] = [];
const choose = () => {
	const turn = seen.findLast((p) => p.wants());
	for (const p of seen) p.run(p === turn);
};

/**
 * What `root` holds, on one clock: its canvases ([data-pb-film], the picture's name) and its button ([data-play]). `speed` and `period`: the
 * clock's (ticker.ts); `ms`: where the films are at a time of it; `shown`: what else the page says of it.
 */
export function player(
	root: HTMLElement,
	o: { speed: number; period: number; from: number; url: (name: string) => string; ms: (at: number) => number; shown: (at: number) => void },
) {
	const canvases = [...root.querySelectorAll<HTMLCanvasElement>('[data-pb-film]')];
	const button = root.querySelector<HTMLButtonElement>('[data-play]')!;
	const clock = ticker({ speed: o.speed, period: o.period, minutes: o.from });
	let films: Film[] = [];
	let wanted = !calm();
	let near = false;
	let off = false;
	/** The last time they were asked for, and whether they are on their way. */
	let asked = 0;
	let coming = false;

	const draw = () => {
		if (films.length) canvases.forEach((canvas, i) => films[i](canvas, o.ms(clock.clock.minutes)));
	};
	const fetchAll = async () => {
		const mine = ++asked;
		coming = true;
		const got = await Promise.all(canvases.map((c) => load(o.url(c.dataset.pbFilm!)))).catch(() => undefined);
		if (mine !== asked) return;
		coming = false;
		// Without them the still picture stays, and nothing offers to play it.
		button.hidden = !got;
		films = got ?? [];
		draw();
		for (const canvas of canvases) canvas.hidden = !got;
		choose();
	};
	const drop = () => {
		asked++;
		coming = false;
		films = [];
		for (const canvas of canvases) canvas.hidden = true;
	};
	/** Fetches them if they aren't here: something needs them now. */
	const need = () => {
		if (!films.length && !coming && !off) void fetchAll();
	};
	/** They play as soon as they are here, or stand at a moment that the still picture isn't of. */
	const needed = () => near && (wanted || clock.clock.minutes !== o.from);

	const me = {
		wants: () => wanted && !off && films.length > 0,
		run(turn: boolean) {
			if (turn) clock.play();
			else clock.pause();
			button.setAttribute('aria-pressed', String(turn));
		},
		/** To this moment; `play` or not, as it was. */
		seek(at: number) {
			need();
			clock.seek(at);
		},
		playing: () => clock.clock.running,
		/** Another watch: its own films, at the same moment. */
		turn() {
			drop();
			if (needed()) need();
		},
		/** Something else is shown in their place, or no longer. */
		set(on: boolean) {
			if (off === !on) return;
			off = !on;
			if (off) drop();
			else if (needed()) need();
			choose();
		},
	};

	clock.listen((c) => {
		draw();
		o.shown(c.minutes);
	});
	button.addEventListener('click', () => {
		wanted = !clock.clock.running;
		if (wanted) {
			seen = [...seen.filter((p) => p !== me), me];
			need();
		}
		choose();
	});
	still.addEventListener('change', () => {
		wanted &&= !calm();
		choose();
	});
	new IntersectionObserver(
		([e]) => {
			near = e.isIntersecting;
			if (needed()) need();
		},
		{ rootMargin: '400px 0px' },
	).observe(root);
	// In sight: most of it, or as much of it as a small screen shows.
	new IntersectionObserver(
		([e]) => {
			const inSight = e.intersectionRatio >= 0.6 || e.intersectionRect.height > innerHeight * 0.6;
			if (inSight === seen.includes(me)) return;
			if (inSight) seen.push(me);
			else {
				seen = seen.filter((p) => p !== me);
				me.run(false);
			}
			choose();
		},
		{ threshold: [0, 0.2, 0.4, 0.6, 0.8] },
	).observe(root);
	return me;
}
