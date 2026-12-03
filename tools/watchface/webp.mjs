// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
//
// The committed renders are lossless WebP (docs/DEVELOPMENT.md "Pictures"; tools/check images): Chrome writes a PNG,
// cwebp (`brew install webp`) re-encodes it pixel for pixel, the PNG goes.

import { execFile } from 'node:child_process';
import fs from 'node:fs';

// png → webp (lossless), the png removed
export function toWebp(png, webp) {
  const a = ['-quiet', '-lossless', '-z', '9', '-metadata', 'none', png, '-o', webp];
  return new Promise((res, rej) => execFile('cwebp', a, (e) => {
    if (e) return rej(new Error(e.code === 'ENOENT' ? 'cwebp not found: brew install webp' : 'cwebp ' + png + ': ' + e.message));
    fs.rmSync(png, { force: true });
    res();
  }));
}

// a picture file the caller asked for: a .webp is shot as a PNG next to it, then converted; anything else as is
export async function shootAs(file, shootPng) {
  if (!file.endsWith('.webp')) return shootPng(file);
  const png = file.slice(0, -5) + '.tmp.png';
  await shootPng(png);
  await toWebp(png, file);
}
