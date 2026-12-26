// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// The Pebble page's choices: a watch and a moment turn the pictures to that watch's own (lib/pebble.ts), nothing is drawn.

interface Data {
	watches: Record<string, { name: string; size: number[]; round?: boolean }>;
	words: Record<string, string>;
	own: string[];
}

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
	let moment = 'in';

	const url = (name: string) =>
		`/pebble/shots/${watch}/${data.own.includes(`${watch}/${name}-es`) ? `${name}-es` : name}.png`;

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

	const show = () => {
		const first = watch === 'aplite';
		for (const row of document.querySelectorAll<HTMLElement>('[data-pb-row]')) {
			row.hidden = first !== (row.dataset.pbRow === 'first');
		}
		for (const words of document.querySelectorAll<HTMLElement>('[data-pb-app]')) words.hidden = first;
		for (const frame of document.querySelectorAll<HTMLElement>('[data-pb]')) {
			const name = frame.dataset.pb!;
			if (stage.contains(frame)) void turn(frame, `${name.split('-')[0]}-${moment}`);
			else if (!first) void turn(frame, name);
		}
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
			ahead();
		});
	}
	for (const input of moments) {
		input.addEventListener('change', () => {
			moment = input.value;
			stage.querySelector('[data-pb-note]')!.textContent = input.dataset.note!;
			show();
		});
	}
	stage.addEventListener('pointerover', ahead, { once: true });
	stage.addEventListener('focusin', ahead, { once: true });
	// A browser that comes back to the page keeps the choices it had.
	const kept = (of: HTMLInputElement[]) => of.find((input) => input.checked)?.value;
	watch = kept(watches) ?? watch;
	moment = kept(moments) ?? moment;
	if (watch !== 'emery' || moment !== 'in') show();
}
