// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// The plugin without a phone: the contracts' cases over its rules, then the joined script itself in a bare VM, each answer held
// to the manifest's shapes. apps/pebble/test/run.sh runs it.
import fs from 'node:fs';
import vm from 'node:vm';
import { createHmac } from 'node:crypto';

const here = new URL('..', import.meta.url), root = new URL('../../', here);
const text = (p) => fs.readFileSync(new URL(p, here), 'utf8');
const json = (p) => JSON.parse(fs.readFileSync(new URL('contracts/' + p, root), 'utf8'));
// the files that build.sh joins, in its order
const src = text('build.sh').match(/cat (gen\/contract\.js[^)]*)\)/)[1].split(' ').map((f) => text('plugin/' + f));
const C = json('watchface/payload/cases.json'), F = json('graph/freshness/freshness.json'), U = json('settings/units.json');
const box = vm.createContext({ btoa });
vm.runInContext(src.slice(0, -1).join('\n'), box);
const R = box.Reading, K = box.CONTRACT, A = box.Arrow;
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
// the Pebble app's settings list them in this order and choose the first: the one that stays true on a face that never ages it
is('its first reading has its own time', Object.keys(declared)[0], 'glucose_with_time');
is('a face has to ask', manifest.sources[0].callerPermissions, manifest.definesPermissions.map((p) => p.name));
// what the Pebble app drops when it isn't so (its ShapeValidation.kt), and no text longer than ours
const SIZE = { w: 25, h: 20 }, bytes = (s) => Buffer.from(s, 'base64');
const numbers = (x) => ('min' in x) === ('max' in x) && (x.unit === undefined || ['mg/dL', 'mg/dL/min'].includes(x.unit));
const picture = (x) => x.width === SIZE.w && x.height === SIZE.h && bytes(x.pixels).length === Math.ceil(x.width / 2) * x.height
  && bytes(x.palette).length <= 16 && bytes(x.palette)[0] === 0;
const SHAPE = {
  shortText: (x) => typeof x.text === 'string' && [...x.text].length <= 14 && /^[ -~]*$/.test(x.text), longText: (x) => /^[ -~]+$/.test(x.text),
  numericValue: (x) => Number.isFinite(x.value) && numbers(x), timestamp: (x) => Number.isInteger(x.value), icon: picture, image: picture,
  series: ({ start, stepSec, ...x }) => (start === undefined) === (stepSec === undefined) && (start === undefined || Number.isInteger(start) && stepSec === 300)
    && new Set(Object.values(x).map((v) => v.values.length)).size === 1 && (!x.numericValue || numbers(x.numericValue)),
};
const inks = (x) => { // how many of its pixels are drawn in each quarter: [up left, up right, down left, down right]
  const b = bytes(x.pixels), row = Math.ceil(x.width / 2), n = [0, 0, 0, 0];
  for (let y = 0; y < x.height; y++) for (let i = 0; i < x.width; i++) if ((b[y * row + (i >> 1)] >> (i % 2 ? 0 : 4)) & 15) n[(y < x.height / 2 ? 0 : 2) + (i < x.width / 2 ? 0 : 1)]++;
  return n;
};
let fetched, vault = { key: 'k'.repeat(32) }, page;
// Sukrara on the phone: it answers whoever has the key it allows, and forgets it when it is told to
const sukrara = { key: vault.key, answers: true };
// signed by Node's own HMAC, not by the plugin's
const hmac = (key, ...said) => createHmac('sha256', key).update(said.join('|')).digest('hex');
const answer = (status, body, sign = null) => ({ status, text: async () => body, headers: { get: (k) => (/^x-sukrara-sign$/i.test(k) ? sign : null) } });
const nonces = new Set();
let stranger = null; // another app that took the port while Sukrara was closed: what it answers
const EVERY = { category: 'health', item: 'glucose', iconPixelSize: SIZE };
let person = {}; // what the Pebble app says of its owner; null = it can't be asked
function ask(payload, now, request = EVERY) {
  let handler;
  const clock = class extends Date { static now() { return now * 1000; } };
  vm.runInNewContext(src.join('\n'), {
    Pebble: {
      registerSourceHandler: (h) => { handler = h; }, registerConfigHandler: (h) => { page = h; },
      readSource: person && (async (q) => {
        is('it asks for the clock and the language', [q.category, q.item], ['preferences', 'units']);
        if (!person.clock) throw new Error('TIMEOUT');
        return { instances: [{ properties: { clock: { shortText: { text: person.clock } }, locale: { shortText: { text: person.locale } } } }] };
      }),
      secureStorage: { getItem: async (k) => vault[k] ?? null, setItem: async (k, v) => { vault[k] = v; }, removeItem: async (k) => { delete vault[k]; } },
    },
    Date: clock, btoa,
    fetch: async (url, how) => {
      fetched = url;
      if (payload instanceof Error) throw payload;
      const said = how.headers.Authorization, path = url.split('/').slice(3).join('/'), [, time, nonce, mac] = said.match(/^Sukrara (\d+)\.([0-9a-f]{32})\.([0-9a-f]{64})$/) ?? [];
      if (vault.key.length > 1) is('the key never goes out', [url, JSON.stringify(how)].some((x) => x.includes(vault.key)), false);
      if (stranger) return stranger({ time, nonce, mac });
      if (!sukrara.key || !sukrara.answers) throw new Error('refused by the phone');
      if (mac !== hmac(sukrara.key, 'ask', how.method, path, time, nonce) || +time !== now) return answer(401, '{}');
      is('each question is a new one', nonces.has(nonce), false);
      nonces.add(nonce);
      const key = sukrara.key;
      if (how.method === 'POST') { is('its end is told to Sukrara alone', url, `http://127.0.0.1:${K.port}/${K.end}`); sukrara.key = null; }
      const body = JSON.stringify(how.method === 'POST' ? {} : payload);
      return answer(200, body, hmac(key, 'answer', nonce, 200, body));
    },
  });
  return new Promise((ok) => handler(request, { data: ok, error: (code, more) => ok({ code, more }) }));
}
for (const c of [...C.cases, ...C.versions.other]) {
  for (const later of [0, 200, 299, 300, 301, 400, 500, 1300]) {
    const now = C.now + later, a = await ask(c.payload, now), r = R.read(c.payload, now), at = `${c.name} after ${later} s`;
    is(at + ': one instance, whatever there is', a.instances.length, 1);
    const P = a.instances[0].properties, there = r.mgdl !== null && r.look !== 'gone', current = there && now < r.oldAt;
    for (const [k, shapes] of Object.entries(P)) {
      for (const [s, v] of Object.entries(shapes)) {
        for (const d of s === 'series' ? Object.keys(v).filter((x) => x !== 'start' && x !== 'stepSec').map((x) => 'series.' + x) : [s]) {
          is(`${at}: ${k}.${d} is in the manifest`, declared[k]?.includes(d) ?? false, true);
        }
        is(`${at}: ${k}.${s} has its shape`, SHAPE[s](v), true);
      }
    }
    is(at + ': its time', P.time?.timestamp.value ?? null, there ? r.time : null);
    is(at + ': no value is said, not left out', [P.glucose.shortText.text, P.summary.shortText.text.split(' ')[0]], Array(2).fill(current ? R.text(r.mgdl, r.unit) : '---'));
    is(at + ': an arrow or an empty picture', inks(P.trend.icon).some((n) => n), current && r.deg !== null);
    if (current) {
      is(at + ': valid until it is old', a.validUntilMs, r.oldAt * 1000);
      is(at + ': the status', P.status.shortText.text, r.update ? 'UPDATE' : 'OK');
    } else {
      is(at + ': the status', P.status.shortText.text, r.update ? 'UPDATE' : there ? 'OLD' : 'NO_DATA');
      for (const k of ['level', 'delta', 'history']) is(`${at}: no old ${k}`, k in P, false);
      is(at + ': no old number', JSON.stringify(P).includes('"numericValue":{"value"'), false);
      is(at + ': no old trend', Object.keys(P.trend), ['icon', 'image']);
    }
  }
}
is('only this phone is asked', fetched, `http://127.0.0.1:${K.port}/${K.path}`);
for (const c of F.cases) {
  if (c.age === null || c.ended) continue;
  const g = { t: C.now - c.age, v: c.sgv, rate: null, band: null, deg: null };
  if (c.stale_s) g.old = g.t + c.stale_s + 1;
  const a = await ask({ v: K.version, p: 'face', sent: C.now, unit: 'mgdl', bands: [55, 70, 140, 180, 250, 300], g, hist: '', st: null }, C.now);
  is('freshness: ' + c.name, a.instances[0].properties.glucose.shortText.text, c.expect.strike || c.expect.text === null ? '---' : c.expect.text);
}
is('another item', (await ask(null, C.now, { category: 'health', item: 'steps' })).code, 'INVALID_REQUEST');
const of = async (...q) => (await ask(...q)).instances[0].properties;
// an error leaves many faces with the number they had: silence is said as a reading too
const away = await of(new Error('a value: 112'), C.now);
is('Sukrara away', [Object.keys(away), away.status.shortText.text, away.glucose.shortText.text], [['name', 'status', 'glucose', 'summary', 'glucose_with_time', 'trend'], 'NO_CONN', '---']);
is('nothing of the error', JSON.stringify(away).includes('112'), false);
is('only what was asked for', Object.keys(await of(C.cases[0].payload, C.now, { ...EVERY, properties: ['time'] })), ['time']);
is('no picture unless asked for', Object.keys((await of(C.cases[0].payload, C.now, { category: 'health', item: 'glucose' })).trend), ['shortText', 'longText', 'numericValue']);
// the port is another app's: it has read a question and an answer of before, and still gets no key and is not believed
const signed = json('watchface/payload/pebble-source.json'), lie = JSON.stringify({ ...C.cases[0].payload, g: { ...C.cases[0].payload.g, v: 111 } });
for (const a of signed.answers) {
  stranger = () => answer(a.status, lie, a.sign);
  is('a stranger has the port: ' + a.name, (await of(null, C.now)).status.shortText.text, 'NO_CONN');
}
stranger = ({ nonce }) => answer(200, lie, hmac('f'.repeat(32), 'answer', nonce, 200, lie));
is('nor with a key of its own', JSON.stringify(await of(null, C.now)).includes('111'), false);
stranger = null;
for (const a of signed.asks.filter((x) => x.authorization.startsWith('Sukrara '))) {
  const [time, nonce, mac] = a.authorization.slice(8).split('.');
  if (a.taken) is('the plugin signs as the contract: ' + a.name, box.Sign.mac(signed.key, ['ask', a.method, a.path, time, nonce].join('|')), mac);
}
for (const a of signed.answers) is('believed: ' + a.name, box.Sign.mac(signed.key, ['answer', a.nonce, a.status, a.body].join('|')) === a.sign, a.believed);
for (const n of [0, 1, 55, 56, 63, 64, 65, 119, 120, 1000]) is(`a text of ${n}, a key of ${n}`, box.Sign.mac('k'.repeat(n), 'ñ'.repeat(n)), hmac('k'.repeat(n), 'ñ'.repeat(n)));
// what each reading says, for a face that shows it as it comes
const t0 = C.now - 60, hm = (h12) => { const d = new Date(t0 * 1000), h = d.getHours(); return `${h12 ? h % 12 || 12 : String(h).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`; };
const glucose = (v, unit, rate = null, band = null, deg = null) => ({ v: K.version, p: 'face', sent: C.now, unit, bands: [55, 70, 140, 180, 250, 300], g: { t: t0, v, rate, band, deg, old: t0 + 301 }, hist: '', st: null });
const shown = async (...g) => { const P = await of(glucose(...g), C.now); return ['glucose', 'summary', 'glucose_with_time', 'trend', 'delta', 'level'].map((k) => P[k]?.shortText?.text ?? null); };
is('rising', await shown(112, 'mgdl', 1.2, 1, -36), ['112', '112 /', '112 ' + hm(), '/', '+6', 'in_range']);
is('mmol/L', await shown(112, 'mmol', -1.2, -1, 36), ['6.2', '6.2 \\', '6.2 ' + hm(), '\\', '-0.3', 'in_range']);
is('no trend', await shown(62, 'mgdl'), ['62', '62', '62 ' + hm(), null, null, 'low']);
is('LO is a word', await shown(39, 'mgdl'), ['LO', 'LO', 'LO ' + hm(), null, null, 'very_low']);
is('steady', (await shown(300, 'mgdl', 0, 0, 0)).slice(1), ['300 ->', '300 ' + hm(), '->', '0', 'extremely_high']);
person = { clock: '12h', locale: 'es-ES' };
const es = await of(glucose(112, 'mgdl', 3.4, 3, -90), C.now);
is('the person\'s clock and language, the words that other faces read in English', [es.name, es.glucose_with_time, es.time, es.trend.longText].map((x) => (x.shortText ?? x).text), ['Glucosa', '112 ' + hm(true), hm(true), 'Rising fast']);
is('two lines', [es.summary.longText.text, es.trend.numericValue, es.delta.numericValue], ['112 ^^ +17 mg/dL', { value: 3.4, unit: 'mg/dL/min' }, { value: 17, unit: 'mg/dL' }]);
is('a level is a number too', [es.level.numericValue, (await of(glucose(54, 'mgdl'), C.now)).level.numericValue.value], [{ value: 0, min: -2, max: 3 }, -2]);
is('the person\'s limits, each with its name', [es.limits.series.numericValue.values, es.limits.series.shortText.values], [[55, 70, 180, 250, 300], ['very_low', 'low', 'high', 'very_high', 'extremely_high']]);
person = null;
is('a Pebble app that can\'t be asked', (await of(glucose(112, 'mgdl'), C.now)).name.shortText.text, 'Glucose');
person = {};
const line = { ...glucose(150, 'mgdl', 0, 0, 0), hist: C.hist.cases.find((c) => c.slots.includes(null) && c.slots.some((v) => v)).hist }, h = (await of(line, C.now)).history.series;
is('the graph ends now', [h.start + h.stepSec * (h.numericValue.values.length - 1), h.numericValue.values.at(-1)], [t0, 150]);
is('a gap stays one', h.numericValue.values.includes(null), true);
// the arrow: where it points, by the quarter with the most of it
const most = (deg) => { const n = inks(A.icon({ w: 40, h: 40 }, deg)); return n.map((v) => v > 1.15 * Math.min(...n)).map(Number).join(''); };
is('it points right, up and down', [0, -90, 90].map((d) => most(d)), ['0101', '1100', '0011']);
const q = (deg) => inks(A.icon({ w: 40, h: 40 }, deg)), top = (n) => n.indexOf(Math.max(...n));
is('up right, down right', [top(q(-45)), top(q(45))], [1, 3]);
is('two arrows have more ink', q(-90)[0] < inks(A.icon({ w: 40, h: 40 }, -90, true))[0], true);
is('the smallest and the largest a face may ask for', [[1, 1], [260, 260]].map(([w, h]) => bytes(A.image({ w, h }, -45, true, 'low').pixels).length), [1, 130 * 260]);
// its settings page: connect, refused, away, disconnect
const tell = (m) => new Promise((ok) => page(m, ok)), p0 = C.cases[0].payload, links = { en: K.connect, es: K.connectEs };
await ask(p0, C.now);
is('page: connected', await tell({}), { state: 'on', text: R.text(p0.g.v, p0.unit), at: p0.g.t, unit: p0.unit, links });
await ask(p0, C.now + 1000);
is('page: an old value is never shown', (await tell({})).text, null);
sukrara.key = 'another';
is('page: disconnected in Sukrara', (await tell({})).state, 'refused');
is('a face gets nothing then', [(await of(p0, C.now)).status, (await of(p0, C.now)).glucose].map((x) => x.shortText.text), ['NO_APP', '---']);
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

// the example for who makes faces, as docs/PEBBLE-FACES.md has it, on what the plugin really answers
const guide = fs.readFileSync(new URL('docs/PEBBLE-FACES.md', root), 'utf8'), sent = [];
const example = vm.createContext({ console, Pebble: {
  addEventListener: (_, f) => f(), sendAppMessage: (m) => sent.push(m),
  subscribeToSource: (q) => {
    is('the example asks for what there is', q.properties.filter((k) => !declared[k]), []);
    const g = glucose(62, 'mmol', -1.2, -1, 36);
    return ask(g, C.now, q).then((a) => { q.onData(a); sukrara.answers = false; return ask(g, C.now, q); }).then((a) => { q.onData(a); sukrara.answers = true; done(); });
  },
} });
let done;
const finished = new Promise((ok) => { done = ok; });
sukrara.key = vault.key = 'k'.repeat(32);
vm.runInContext(guide.match(/```js\n(\/\/ src\/pkjs[\s\S]*?)```/)[1], example);
await finished;
is('the example: a value, then none', sent, [
  { VALUE: '3.4', TREND: '\\', TIME: t0, LEVEL: -1, VALID_UNTIL: t0 + 301 }, { VALUE: '---', TREND: '', TIME: 0, LEVEL: 0, VALID_UNTIL: 0 }]);
const names = [...guide.match(/\n## The readings[\s\S]*?\n## /)[0].matchAll(/^\| `(\w+)` \|/gm)].map((x) => x[1]);
is('the page has every reading', [...new Set(names)].sort(), Object.keys(declared).sort());

console.log(`the plugin: ${checks} checks, ${wrong} wrong`);
process.exit(wrong ? 1 : 0);
