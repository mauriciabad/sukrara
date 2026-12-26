// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// The plugin without a phone: the contracts' cases over its rules, then the joined script itself in a bare VM, each answer held
// to the manifest's shapes. apps/pebble/test/run.sh runs it.
import fs from 'node:fs';
import vm from 'node:vm';

const here = new URL('..', import.meta.url), root = new URL('../../', here);
const text = (p) => fs.readFileSync(new URL(p, here), 'utf8');
const json = (p) => JSON.parse(fs.readFileSync(new URL('contracts/' + p, root), 'utf8'));
const src = ['plugin/gen/contract.js', 'plugin/src/reading.js', 'plugin/src/glue.js'].map(text);
const C = json('watchface/payload/cases.json'), F = json('graph/freshness/freshness.json'), U = json('settings/units.json');
const box = vm.createContext({});
vm.runInContext(src[0] + src[1], box);
const R = box.Reading, K = box.CONTRACT;
let checks = 0, wrong = 0;
const is = (what, got, want) => {
  checks++;
  if (JSON.stringify(got) === JSON.stringify(want)) return;
  wrong++;
  console.log('FAIL', what, JSON.stringify(got), 'should be', JSON.stringify(want));
};

// what the plugin says of a watch's expectations; the rest are the watch's own (its pill, sensor, pump…)
const said = {
  glucose: (r) => (r.mgdl === null ? null : r.mgdl < 40 ? 'LO' : r.mgdl > 400 ? 'HI' : r.mgdl), rate: (r) => r.rate ?? null,
  trend: (r) => (r.rate ?? null) !== null, double: (r) => r.double, deg: (r) => r.deg ?? null, unit: (r) => r.unit, bands: (r) => r.bands,
  history: (r) => r.history,
  freshness: (r) => (r.look === 'fresh' ? 'current' : r.look),
};
for (const c of C.cases) {
  for (const w of c.watch ?? []) {
    const r = R.read(c.payload, C.now + w.at - Math.min(0, w.received ?? 0));
    is(`${c.name} at ${w.at}: age`, !('age' in w.expect) || Math.abs(r.age / 60 - w.expect.age) < 0.06, true);
    for (const [k, v] of Object.entries(w.expect)) if (said[k]) is(`${c.name} at ${w.at}: ${k}`, said[k](r), v);
  }
}
for (const c of C.hist.cases) is('history: ' + c.name, R.history(c.hist), c.slots);
for (const c of C.versions.other) {
  const r = R.read(c.payload, C.now);
  is('version: ' + c.name, [r.update, r.mgdl, r.rate, r.history], [c.update, c.keeps.g?.v ?? null, null, []]);
}
for (const c of C.versions.ignored) is('ignored', R.read(c, C.now), null);
for (const [v, unit, language, want] of U.value) if (language === 'en') is(`${v} in ${unit}`, R.text(v, unit), want);

// the script as the Pebble app starts it: fresh for every request
const manifest = JSON.parse(text('plugin/package.json')).pebble.plugin, declared = manifest.sources[0].properties;
is('its category and item', [manifest.sources[0].category, manifest.sources[0].items], ['health', ['glucose']]);
// the kinds SDK 4.44's build takes (sdk_helpers.py PLUGIN_PERMISSION_KINDS): the guide has a fourth, 'dangerous', and the build stops at it
is('the SDK takes its permission', manifest.definesPermissions.filter((p) => !['exfiltrating', 'read', 'write'].includes(p.kind)), []);
is('a face has to ask', manifest.sources[0].callerPermissions, manifest.definesPermissions.map((p) => p.name));
const SHAPE = {
  shortText: (x) => typeof x.text === 'string' && [...x.text].length <= 14, longText: (x) => typeof x.text === 'string',
  numericValue: (x) => typeof x.value === 'number' && x.unit === 'mg/dL', timestamp: (x) => Number.isInteger(x.value),
  series: (x) => Number.isInteger(x.start) && x.stepSec === 300 && Array.isArray(x.numericValue.values),
};
let fetched, vault = { key: 'k'.repeat(32) }, page;
// Sukrara on the phone: it answers whoever has the key it allows, and forgets it when it is told to
const sukrara = { key: vault.key, answers: true };
function ask(payload, now, request = { category: 'health', item: 'glucose' }) {
  let handler;
  const clock = class extends Date { static now() { return now * 1000; } };
  vm.runInNewContext(src.join('\n'), {
    Pebble: {
      registerSourceHandler: (h) => { handler = h; }, registerConfigHandler: (h) => { page = h; },
      secureStorage: { getItem: async (k) => vault[k] ?? null, setItem: async (k, v) => { vault[k] = v; }, removeItem: async (k) => { delete vault[k]; } },
    },
    Date: clock,
    fetch: async (url, how) => {
      fetched = url;
      if (payload instanceof Error) throw payload;
      if (!sukrara.key || !sukrara.answers) throw new Error('refused by the phone');
      if (how.headers.Authorization !== 'Bearer ' + sukrara.key) return { status: 401 };
      if (how.method === 'POST') { is('its end is told to Sukrara alone', url, `http://127.0.0.1:${K.port}/${K.end}`); sukrara.key = null; }
      return { status: 200, json: async () => payload };
    },
  });
  return new Promise((ok) => handler(request, { data: ok, error: (code, more) => ok({ code, more }) }));
}
for (const c of [...C.cases, ...C.versions.other]) {
  for (const later of [0, 200, 299, 300, 301, 400, 500, 1300]) {
    const now = C.now + later, a = await ask(c.payload, now), r = R.read(c.payload, now), at = `${c.name} after ${later} s`;
    is(at + ': answers', Array.isArray(a.instances), true);
    is(at + ': nothing without a reading', a.instances.length, r.mgdl === null || r.look === 'gone' ? 0 : 1);
    for (const i of a.instances) {
      for (const [k, shapes] of Object.entries(i.properties)) {
        for (const [s, v] of Object.entries(shapes)) {
          is(`${at}: ${k}.${s} is in the manifest`, declared[k]?.includes(s === 'series' ? 'series.numericValue' : s) ?? false, true);
          is(`${at}: ${k}.${s} has its shape`, SHAPE[s](v), true);
        }
      }
      const current = now < r.oldAt;
      for (const k of ['glucose', 'reading', 'trend', 'level', 'history']) if (!current) is(`${at}: no old ${k}`, k in i.properties, false);
      is(at + ': a current value is there', 'glucose' in i.properties, current);
      if (current) is(at + ': never valid once it is old', a.validUntilMs <= r.oldAt * 1000, true);
    }
  }
}
is('only this phone is asked', fetched, `http://127.0.0.1:${K.port}/${K.path}`);
for (const c of F.cases) {
  if (c.age === null || c.ended) continue;
  const g = { t: C.now - c.age, v: c.sgv, rate: null, band: null, deg: null };
  if (c.stale_s) g.old = g.t + c.stale_s + 1;
  const a = await ask({ v: K.version, p: 'face', sent: C.now, unit: 'mgdl', bands: [55, 70, 140, 180, 250, 300], g, hist: '', st: null }, C.now);
  is('freshness: ' + c.name, a.instances[0]?.properties.glucose?.shortText.text ?? null, c.expect.strike ? null : c.expect.text);
}
is('another item', (await ask(null, C.now, { category: 'health', item: 'steps' })).code, 'INVALID_REQUEST');
is('Sukrara away', await ask(new Error('a value: 112'), C.now), { code: 'PLUGIN_UNAVAILABLE' });
is('only what was asked for', Object.keys((await ask(C.cases[0].payload, C.now, { category: 'health', item: 'glucose', properties: ['time'] })).instances[0].properties), ['time']);
// its settings page: connect, refused, away, disconnect
const tell = (m) => new Promise((ok) => page(m, ok)), p0 = C.cases[0].payload, links = { en: K.connect, es: K.connectEs };
await ask(p0, C.now);
is('page: connected', await tell({}), { state: 'on', text: R.text(p0.g.v, p0.unit), at: p0.g.t, unit: p0.unit, links });
await ask(p0, C.now + 1000);
is('page: an old value is never shown', (await tell({})).text, null);
sukrara.key = 'another';
is('page: disconnected in Sukrara', (await tell({})).state, 'refused');
is('a face gets nothing then', await ask(p0, C.now), { code: 'PLUGIN_UNAVAILABLE' });
is('page: connect, not allowed yet', (await tell({ do: 'connect', key: 'n'.repeat(32) })).state, 'refused');
sukrara.key = 'n'.repeat(32);
is('page: allowed', (await tell({})).state, 'on');
sukrara.answers = false;
is('page: Sukrara is off', (await tell({})).state, 'away');
is('page: disconnect while it is off', [(await tell({ do: 'end' })).state, vault.key], ['new', undefined]);
sukrara.answers = true;
await tell({ do: 'connect', key: sukrara.key });
is('page: disconnect', [(await tell({ do: 'end' })).state, vault.key, sukrara.key], ['new', undefined, null]);
const denied = new Error('no'); denied.name = 'NotAllowedError'; vault.key = 'k';
await ask(denied, C.now);
is('page: no local network', (await tell({})).state, 'blocked');
const html = text('plugin/src/config.html');
const number = vm.runInNewContext(`(${html.match(/function number\(key\) \{.*\}/)[0]})`);
is('page: the number that Sukrara shows (PebblePluginTest)', ['0123456789abcdef0123456789abcdef', '0000000a' + 'f'.repeat(24)].map(number), ['8743', '0010']);
is('page: it loads nothing', /(src|href)=|https?:|fetch\(|import /.test(html.replace(/<!--[\s\S]*?-->/g, '')), false);
is('page: both languages say the same things', ...['en', 'es'].map((l) => [...html.match(new RegExp(`\\n    ${l}: \\{([\\s\\S]*?)\\n    \\}`))[1].matchAll(/(?:^|[\s,])(\w+): ['[]/g)].map((x) => x[1])));

console.log(`the plugin: ${checks} checks, ${wrong} wrong`);
process.exit(wrong ? 1 : 0);
