// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
/**
 * A Pebble's film as it travels, before gzip: each frame exactly, in less than a video of it takes. A line of the screen changes little from
 * a frame to the next, so the pixels go line by line, each line through all frames, as the difference to the line above.
 * Four bytes with the head's length, the head (JSON), a byte a pixel.
 */
export interface Pixels {
	width: number;
	height: number;
	/** How long each frame stays. */
	ms: number[];
	/** RGBA, as an image's data has it in a Uint32Array. */
	colours: number[];
	/** Indexes in `colours`: line by line, each line through all frames. */
	pixels: Uint8Array;
}

/** `rgba`: the frames one under another. */
export function pack(width: number, height: number, ms: number[], rgba: Uint32Array): Uint8Array {
	const colours = new Map<number, number>();
	const pixels = new Uint8Array(rgba.length);
	const line = width * ms.length;
	let i = 0;
	for (let y = 0; y < height; y++) {
		for (let frame = 0; frame < ms.length; frame++) {
			for (let x = 0; x < width; x++, i++) {
				const colour = rgba[(frame * height + y) * width + x];
				if (!colours.has(colour)) colours.set(colour, colours.size);
				pixels[i] = colours.get(colour)!;
			}
		}
	}
	if (colours.size > 256) throw new Error(`${colours.size} colours: more than a watch has`);
	for (i = pixels.length - 1; i >= line; i--) pixels[i] ^= pixels[i - line];
	const head = new TextEncoder().encode(JSON.stringify({ width, height, ms, colours: [...colours.keys()] }));
	const out = new Uint8Array(4 + head.length + pixels.length);
	new DataView(out.buffer).setUint32(0, head.length, true);
	out.set(head, 4);
	out.set(pixels, 4 + head.length);
	return out;
}

export function unpack(bytes: Uint8Array): Pixels {
	const start = 4 + new DataView(bytes.buffer, bytes.byteOffset).getUint32(0, true);
	const head = JSON.parse(new TextDecoder().decode(bytes.subarray(4, start))) as Omit<Pixels, 'pixels'>;
	const pixels = bytes.subarray(start);
	const line = head.width * head.ms.length;
	for (let i = line; i < pixels.length; i++) pixels[i] ^= pixels[i - line];
	return { ...head, pixels };
}
