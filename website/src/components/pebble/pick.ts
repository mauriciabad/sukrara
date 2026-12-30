// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// The Pebble page's choices: a watch and a moment turn the pictures to that watch's own (lib/pebble.ts), nothing is drawn. The ones that move
// follow them: the faces' day (PebbleStage) and the app's stories (PebbleStory).

import { player } from './film.ts';

interface Data {
	watches: Record<string, { name: string; size: number[]; round?: boolean }>;
	words: Record<string, string>;
	own: string[];
	day: { from: number; happens: [number, string][] };
}

/** The day in 18 s: 80 minutes a second. Its film has 12 ms for each minute (scripts/pebble-art.py). */
const DAY = { speed: 4800, period: 1440, ms: 12 };

let mounted = false;

export function mountPebble() {
	const stage = document.querySelector<HTMLElement>('[data-pb-stage]');
	if (!stage || mounted) return;
	mounted = true;
	const data = JSON.parse(stage.dataset.pbStage!) as Data;
	const still = matchMedia('(prefers-reduced-motion: reduce)');
	const radios = (of: string) => [...document.querySelectorAll<HTMLInputElement>(`[${of}] input`)];
	const watches = radios('data-pb-watches');
	const moments = radios('data-pb-moments');
	let watch = 'emery';
	let moment = 'day';

	const path = (kind: string, name: string) =>
		`/pebble/${kind}/${watch}/${data.own.includes(`${watch}/${name}-es`) ? `${name}-es` : name}`;
	const url = (name: string) => `${path('shots', name)}.png`;
	const film = (name: string) => `${path('films', name)}.bin`;

	/** The picture changes once the new one is here, so nothing flashes; the last choice wins. */
	const turn = async (frame: HTMLElement, name: string) => {
		const img = frame.querySelector('img')!;
		const src = url(name);
		if (frame.dataset.want === src || (!frame.dataset.want && img.getAttribute('src') === src)) return;
		frame.dataset.want = src;
		const { size, round, name: watchName } = data.watches[watch];
		const alt = `${watchName}: ${data.words[name]}`;
		const next = new Image();
		next.src = src;
		await next.decode().catch(() => undefined);
		if (frame.dataset.want !== src) return;
		img.loading = 'eager';
		img.src = src;
		img.alt = alt;
		[img.width, img.height] = size;
		frame.classList.toggle('is-round', !!round);
		if (!still.matches) {
			frame.animate([{ opacity: 0.55, transform: 'scale(0.98)' }, { opacity: 1, transform: 'none' }], {
				duration: 200,
				easing: 'cubic-bezier(0.2, 0.9, 0.3, 1.2)',
			});
		}
	};

	const dayRoot = stage.querySelector<HTMLElement>('[data-pb-day]')!;
	const bar = dayRoot.querySelector<HTMLElement>('.fu-play-bar')!;
	const scrub = bar.querySelector<HTMLInputElement>('[data-scrub]')!;
	const now = bar.querySelector<HTMLElement>('[data-now]')!;
	const note = dayRoot.querySelector<HTMLElement>('[data-pb-note]')!;
	const day = player(dayRoot, {
		...DAY,
		from: data.day.from,
		url: film,
		ms: (minute) => ((minute - data.day.from + DAY.period) % DAY.period) * DAY.ms,
		shown(minute) {
			// The clocks on the faces go by fives.
			const at = Math.floor(minute / 5) * 5;
			const says = `${Math.floor(at / 60)}:${String(at % 60).padStart(2, '0')} · ${data.day.happens.findLast(([from]) => from <= minute)![1]}`;
			scrub.value = String(minute);
			if (now.textContent === says) return;
			now.textContent = says;
			scrub.setAttribute('aria-valuetext', says);
		},
	});
	scrub.addEventListener('input', () => day.seek(Number(scrub.value)));

	const stories = [...document.querySelectorAll<HTMLElement>('[data-pb-story]')].map((root) => {
		const period = Number(root.dataset.pbStory);
		const steps = [...root.querySelectorAll<HTMLButtonElement>('[data-step]')];
		const begins = steps.map((step) => Number(step.dataset.step));
		const ends = [...begins.slice(1), period];
		const story = player(root, {
			speed: 60000, // a ms is a ms
			period,
			from: 0,
			url: film,
			ms: (at) => at,
			shown(at) {
				steps.forEach((step, i) => {
					const done = Math.min(1, Math.max(0, (at - begins[i]) / (ends[i] - begins[i])));
					step.style.setProperty('--done', done.toFixed(3));
					if (at >= begins[i] && at < ends[i]) step.setAttribute('aria-current', 'step');
					else step.removeAttribute('aria-current');
				});
			},
		});
		// Playing, a step plays from its beginning; standing still, it shows what it is about.
		steps.forEach((step, i) =>
			step.addEventListener('click', () => story.seek(story.playing() ? begins[i] : begins[i] + (ends[i] - begins[i]) * 0.6)),
		);
		return story;
	});

	const show = () => {
		const first = watch === 'aplite';
		for (const row of document.querySelectorAll<HTMLElement>('[data-pb-row]')) {
			row.hidden = first !== (row.dataset.pbRow === 'first');
		}
		for (const words of document.querySelectorAll<HTMLElement>('[data-pb-app]')) words.hidden = first;
		for (const frame of document.querySelectorAll<HTMLElement>('[data-pb]')) {
			const name = frame.dataset.pb!;
			if (stage.contains(frame)) void turn(frame, `${name.split('-')[0]}-${moment}`);
			// a face's moments are on every watch, the app's screens not on the first Pebble
			else if (!first || /^(hills|tilt)-/.test(name)) void turn(frame, name);
		}
	};

	/** The hour of the day, or what the moment is. */
	const say = () => {
		bar.hidden = moment !== 'day';
		note.textContent = moment === 'day' ? '' : moments.find((input) => input.value === moment)!.dataset.note!;
		day.set(moment === 'day');
	};

	/** The other moments of this watch, before they are asked for. */
	const ahead = () => {
		for (const { value } of moments) {
			for (const frame of stage.querySelectorAll<HTMLElement>('[data-pb]')) {
				new Image().src = url(`${frame.dataset.pb!.split('-')[0]}-${value}`);
			}
		}
	};

	for (const input of watches) {
		input.addEventListener('change', () => {
			watch = input.value;
			for (const other of watches) other.checked = other.value === watch;
			show();
			day.turn();
			// The first Pebble's app has none of them.
			if (watch !== 'aplite') for (const story of stories) story.turn();
			ahead();
		});
	}
	for (const input of moments) {
		input.addEventListener('change', () => {
			moment = input.value;
			show();
			say();
		});
	}
	stage.addEventListener('pointerover', ahead, { once: true });
	stage.addEventListener('focusin', ahead, { once: true });
	// A browser that comes back to the page keeps the choices it had.
	const kept = (of: HTMLInputElement[]) => of.find((input) => input.checked)?.value;
	watch = kept(watches) ?? watch;
	moment = kept(moments) ?? moment;
	if (watch !== 'emery' || moment !== 'day') {
		show();
		say();
	}
}
