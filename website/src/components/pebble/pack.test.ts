// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import assert from 'node:assert/strict';
import test from 'node:test';
import { pack, unpack } from './pack.ts';

test('a film comes back as it was, frame by frame', () => {
	const [width, height, ms] = [5, 4, [60, 120, 1400]];
	const colours = [0xff000000, 0xffffffff, 0x00000000, 0xff55aa00];
	const rgba = Uint32Array.from({ length: width * height * ms.length }, (_, i) => colours[(i * 7 + (i >> 3)) % colours.length]);
	const film = unpack(pack(width, height, ms, rgba));
	assert.deepEqual([film.width, film.height, film.ms], [width, height, ms]);
	for (let frame = 0; frame < ms.length; frame++) {
		for (let y = 0; y < height; y++) {
			for (let x = 0; x < width; x++) {
				const index = film.pixels[y * width * ms.length + frame * width + x];
				assert.equal(film.colours[index], rgba[(frame * height + y) * width + x], `frame ${frame}, ${x}, ${y}`);
			}
		}
	}
});

test('more colours than a byte can name are refused', () => {
	assert.throws(() => pack(300, 1, [60], Uint32Array.from({ length: 300 }, (_, i) => i)), /300 colours/);
});
