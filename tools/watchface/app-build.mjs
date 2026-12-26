// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
//
// Sukrara on Garmin: the reference pictures of the screens on every screen class, from the reference (app.js).
//   node tools/watchface/app-build.mjs                  the committed set: one picture per screen (PICTURED) on every
//                                                       class → docs/img/app/ref/<class>/<case>.webp (SPEC §14)
//   node tools/watchface/app-build.mjs --all <dir>      every case on every class → <dir>/<class>/<case>.png (a folder
//                                                       outside the repo: to look at, never committed)
//   node tools/watchface/app-build.mjs --sheets <dir>   a contact sheet of every case per class (<dir>/<class>.png),
//                                                       outside the repo too
//   node tools/watchface/app-build.mjs --class r360     one class (ids: app.js CLS), with any of the above
//   node tools/watchface/app-build.mjs --list           the cases
//   node tools/watchface/app-build.mjs --check          only the checks: no text cut by the screen or the rim, no word
//                                                       under the watch's FONT_XTINY
// Needs Google Chrome (set CHROME to its binary) and cwebp (`brew install webp`), as build.mjs. The tests draw their own references (app_test.py,
// field_test.py): no picture here is a test's baseline.

import { createRequire } from 'node:module';
import { execFile } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { shootAs } from './webp.mjs';

const require = createRequire(import.meta.url);
const WL = require('./app.js');
const here = path.dirname(fileURLToPath(import.meta.url));
const root = path.resolve(here, '..', '..');
const refDir = path.join(root, 'docs/img/app/ref');
const chrome = process.env.CHROME || '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome';
const args = process.argv.slice(2);
const opt = (f, d) => (args.includes(f) ? args[args.indexOf(f) + 1] : d);

// the folder of each class
export const DIRS = { r360: 'round-360', r390: 'round-390', r416: 'round-416', r454: 'round-454', r466: 'round-466', m218: 'mip-218', m240: 'mip-240', m260: 'mip-260', m280: 'mip-280', sq2: 'rect-venu-sq2', x1: 'rect-venu-x1' };

// what waits for the phone, as page 1 and the one list say it
const WAIT = { icon: 'carbs', col: 'carbs', text: '5g not logged yet', short: '5g waiting', amt: '5g' };
// every screen of SPEC §1, and the states that change a layout
export const CASES = [
  ['glance', { screen: 'glance' }],
  ['glance-low', { screen: 'glance', scenario: 'low' }],
  ['glance-old', { screen: 'glance', age: 7 }],
  ['glance-pump', { screen: 'glance', pump: true }],
  ['app-pump', { screen: 'appA', pump: true }],
  ['glance-not-logged', { screen: 'glance', sending: { text: 'Not logged', lost: true } }],
  ['glance-not-logged-pill', { screen: 'glance', scenario: 'low', sending: { text: 'Not logged', lost: true } }],
  ['glance-warmup', { screen: 'glance', sensor: 'warmup' }],
  ['glance-setup', { screen: 'glance', setup: true }],
  ['setup', { screen: 'setup' }],
  ['setup-opened', { screen: 'setup', opened: true }],
  ['update-phone', { screen: 'update', update: 'phone' }],
  ['update-app', { screen: 'update', update: 'app' }],
  ['update-opened', { screen: 'update', update: 'phone', opened: true }],
  ['update-old', { screen: 'update', update: 'app', age: 8 }],
  ['glance-update-phone', { screen: 'glance', update: 'phone' }],
  ['glance-update-app', { screen: 'glance', update: 'app' }],
  ['app', { screen: 'appA' }],
  ['app-low', { screen: 'appA', scenario: 'low' }],
  ['app-high', { screen: 'appA', scenario: 'high' }],
  ['app-muted', { screen: 'appA', pill: 'muted' }],
  ['app-old', { screen: 'appA', age: 7 }],
  ['app-no-reading', { screen: 'appA', age: 29 }],
  ['app-warmup', { screen: 'appA', sensor: 'warmup' }],
  ['app-numbers', { screen: 'appNums' }],
  ['list', { screen: 'actions' }],
  ['list-muted', { screen: 'actions', muted: true }],
  ['log-amount', { screen: 'logAmount' }],
  ['log-amount-carbs', { screen: 'logAmount', kind: 'carbs', amount: 30 }],
  ['log-amount-two-buttons', { screen: 'logAmount', buttons: 'two' }],
  ['log-hold', { screen: 'logConfirm' }],
  ['log-hold-same-kind', { screen: 'logConfirm', dup: true, progress: 0.2 }],
  ['log-sending', { screen: 'logSending' }],
  ['log-done', { screen: 'logDone' }],
  ['app-waiting', { screen: 'appA', wait: WAIT }],
  ['app-waiting-low', { screen: 'appA', scenario: 'low', wait: { icon: 'carbs', col: 'carbs', text: '15g not logged yet', short: '15g waiting', amt: '15g' } }],
  ['list-waiting', { screen: 'actions', wait: WAIT }],
  ['list-waiting-on', { screen: 'actions', sel: 4, wait: { icon: 'phone', col: 'soft', text: '2 not sent yet', short: '2 waiting', amt: '2' } }],
  ['waits', { screen: 'waits' }],
  ['waits-no-key', { screen: 'waits', send: false, foot: 'Log it on your phone: can’t be sent yet' }],
  ['waits-mute', { screen: 'waits', title: 'Not muted yet', line: 'Mute lows · 30 min', lineCol: 'note', since: 'Waits 11:02 to 11:12', foot: 'Lows still ring until your phone is near', sel: 1 }],
  ['waits-undo', { screen: 'waits', title: 'Not undone yet', undo: false, foot: 'May be on your phone: undone when near' }],
  ['wait-list', { screen: 'waitList' }],
  ['wait-list-more', { screen: 'waitList', sel: 2, rows: [['carbs', 'carbs', '5g carbs', '5g', '11:02'], ['rapid', 'rapid', '4.5u rapid', '4.5u', '11:03'], ['bellPause', 'note', 'Highs: remind less', 'Highs', '11:05'], ['long', 'long', '12.5u long-acting', '12.5u', '11:06'], ['carbs', 'carbs', '125g carbs', '125g', '11:09'], ['rapid', 'rapid', '2u rapid', '2u', '11:13']] }],
  ['log-not-logged', { screen: 'logLost' }],
  ['log-not-logged-more', { screen: 'logLost', kind: 'long', amount: 12.5, at: '26 Dec', n: 13, why: null }],
  ['mute-lengths', { screen: 'muteLengths' }],
  ['mute-done', { screen: 'muteDone' }],
  ['muted', { screen: 'muted' }],
  ['notification', { screen: 'wake' }],
  ['alert-low', { screen: 'alert', scenario: 'low' }],
  ['alert-very-low', { screen: 'alert', scenario: 'veryLow' }],
  ['alert-high', { screen: 'alert', scenario: 'high', relaxed: true }],
  ['alert-extremely-high', { screen: 'alert', scenario: 'high', glucose: 330 }],
  ['remind-done', { screen: 'remindDone' }],
  ['field-whole', { screen: 'dfSlot', form: 'whole' }],
  ['field-half', { screen: 'dfSlot', form: 'half' }],
  ['field-band', { screen: 'dfSlot', form: 'band' }],
  ['field-quarter', { screen: 'dfSlot', form: 'quarter' }],
  ['field-cap', { screen: 'dfSlot', form: 'cap' }],
  ['field-band-very-low', { screen: 'dfSlot', form: 'band', scenario: 'veryLow' }],
  ['field-quarter-low', { screen: 'dfSlot', form: 'quarter', scenario: 'low' }],
  ['field-alert', { screen: 'dfAlert', scenario: 'low' }],
  ['field-alert-high', { screen: 'dfAlert', scenario: 'high', kind: 'high' }],
  ['field-old', { screen: 'dfSlot', form: 'band', age: 8 }],
  ['field-setup', { screen: 'dfSetup', form: 'band' }],
  ['field-setup-quarter', { screen: 'dfSetup', form: 'quarter' }],
  ['field-update', { screen: 'dfSlot', form: 'band', update: 'phone' }],
  ['field-update-whole', { screen: 'dfSlot', form: 'whole', update: 'app' }],
  ['field-update-quarter', { screen: 'dfSlot', form: 'quarter', update: 'phone', scenario: 'low' }],
  ['complications', { screen: 'faceCx' }],
];

// the committed pictures: one case per screen of SPEC §1 (§14.6's rows), the rest on demand (--all, --sheets)
export const PICTURED = ['glance', 'setup', 'update-phone', 'app', 'app-numbers', 'list', 'log-amount', 'log-hold',
  'mute-lengths', 'muted', 'notification', 'alert-low', 'field-band', 'complications'];

function shoot(hash, file, w, h) {
  const url = pathToFileURL(path.join(here, 'app-render.html')).href + '#' + hash;
  const a = ['--headless=new', '--hide-scrollbars', '--force-device-scale-factor=1', '--default-background-color=00000000',
    '--window-size=' + w + ',' + h, '--virtual-time-budget=8000', '--screenshot=' + file, url];
  // headless Chrome sometimes exits with an error after writing the file: a picture on disk counts; else try again
  const once = () => new Promise((res) => { try { fs.rmSync(file, { force: true }); } catch (e) { /* none */ } execFile(chrome, a, { timeout: 90000 }, () => res(fs.existsSync(file))); });
  return once().then((ok) => ok || once()).then((ok) => ok || once()).then((ok) => { if (!ok) throw new Error('no picture: ' + file); });
}
async function pool(jobs, n) {
  let i = 0;
  await Promise.all(Array.from({ length: n }, async () => { while (i < jobs.length) { const j = jobs[i++]; await j(); } }));
}

if (args.includes('--list')) { CASES.forEach((c) => console.log(c[0], JSON.stringify(c[1]))); process.exit(0); }
// every text inside the screen and clear of the rim, on every class (app.js clippedTexts), and every word in the watch's
// own fonts, never under its FONT_XTINY (app.js smallWords): listed, and the build fails
let clippedN = 0;
for (const k of Object.keys(WL.CLS)) for (const [id, cfg] of CASES) {
  const r = WL.screen(Object.assign({ cls: k }, cfg));
  if (r.clipped.length) { clippedN++; console.log('clipped', k, id, JSON.stringify(r.clipped)); }
  if (r.small.length) { clippedN++; console.log('under xtiny', k, id, JSON.stringify(r.small)); }
}
if (args.includes('--check')) process.exit(clippedN ? 1 : 0);
if (clippedN && !args.includes('--force')) { console.log(clippedN, 'screens cut a text or draw a word under xtiny'); process.exit(1); }
const only = opt('--class');
const classes = Object.keys(WL.CLS).filter((k) => !only || k === only);
const all = opt('--all'), sheets = opt('--sheets');
// on-demand pictures go outside the repo (they are looked at, never committed)
for (const d of [all, sheets].filter(Boolean)) {
  const rel = path.relative(root, path.resolve(d));
  if (!rel.startsWith('..') && !path.isAbsolute(rel)) { console.log('app-build: ' + d + ' is inside the repo: pick a folder outside it'); process.exit(2); }
}
const jobs = [];
for (const k of classes) {
  const cl = WL.CLS[k];
  if (all) {
    const dir = path.join(path.resolve(all), DIRS[k]);
    fs.mkdirSync(dir, { recursive: true });
    for (const [id, cfg] of CASES) jobs.push(() => shoot('cfg=' + encodeURIComponent(JSON.stringify(Object.assign({ cls: k }, cfg))), path.join(dir, id + '.png'), cl.w, cl.h));
  }
  if (!all && !sheets) {
    // the committed set, and nothing else in its folder
    const dir = path.join(refDir, DIRS[k]);
    fs.mkdirSync(dir, { recursive: true });
    for (const f of fs.readdirSync(dir)) if (!f.endsWith('.webp') || !PICTURED.includes(f.slice(0, -5))) fs.rmSync(path.join(dir, f));
    for (const [id, cfg] of CASES.filter(([id]) => PICTURED.includes(id))) {
      const hash = 'cfg=' + encodeURIComponent(JSON.stringify(Object.assign({ cls: k }, cfg)));
      jobs.push(() => shootAs(path.join(dir, id + '.webp'), (f) => shoot(hash, f, cl.w, cl.h)));
    }
  }
  if (sheets) {
    fs.mkdirSync(path.resolve(sheets), { recursive: true });
    const cols = Math.max(4, Math.floor(3000 / (cl.w + 16))), rows = Math.ceil(CASES.length / cols);
    const W = 40 + cols * (cl.w + 16), H = 120 + rows * (cl.h + 44);
    const sh = { title: DIRS[k] + ' · ' + cl.name + ' (' + cl.w + ' × ' + cl.h + (cl.mip ? ', MIP 64 colours' : ', AMOLED') + (cl.touch ? ', touch' : ', buttons only') + ')',
      sub: 'Every screen of contracts/watchface/app/SPEC.md §1 from tools/watchface/app.js at 1:1 px (cls: ' + k + ').', items: CASES.map(([id, cfg]) => ({ id, cfg: Object.assign({ cls: k }, cfg) })) };
    jobs.push(() => shoot('sheet=' + encodeURIComponent(JSON.stringify(sh)), path.join(path.resolve(sheets), DIRS[k] + '.png'), W, H));
  }
}
await pool(jobs, 4);
console.log('wrote', jobs.length, 'pictures for', classes.join(', '), all || sheets ? 'to ' + [all, sheets].filter(Boolean).join(', ') : 'to ' + path.relative(root, refDir));
