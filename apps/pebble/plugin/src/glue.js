// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// The plugin around Reading (docs/68 "The plugin"): one item, health/glucose, from Sukrara on this phone, under the names that the
// other glucose plugins and their faces use. What each reading is for: docs/PEBBLE-FACES.md, for who makes faces.
// It reads with a key that its settings page made and the person allowed in Sukrara (docs/68 "The plugin's source").
// Another maker's face can't strike a value through and may not show its age, and many keep what they got last when a reading goes
// missing. So from the moment Sukrara would strike it the value isn't served, no answer is valid past that moment, and what has no
// value says so: "---", and an empty picture in the arrow's place.
var SUKRARA = 'http://127.0.0.1:' + CONTRACT.port + '/';
var ASK_AGAIN_S = 60;
var NO_VALUE = '---';

function text(short, long) { return { shortText: { text: short }, longText: { text: long || short } }; }
function mgdl(v) { return { value: v, unit: 'mg/dL' }; }

// The person's language and clock, as the Pebble app has them; without its answer English and 24 h
function person() {
  if (typeof Pebble.readSource !== 'function') return Promise.resolve({});
  return Promise.resolve(Pebble.readSource({ category: 'preferences', item: 'units', properties: ['locale', 'clock'] })).then(function (e) {
    var p = e.instances[0].properties;
    return { es: /^es/i.test(p.locale.shortText.text), h12: p.clock.shortText.text === '12h' };
  }).catch(function () { return {}; });
}

function clock(s, me) {
  var d = new Date(s * 1000), h = d.getHours(), m = d.getMinutes();
  return (me.h12 ? h % 12 || 12 : (h < 10 ? '0' : '') + h) + ':' + (m < 10 ? '0' : '') + m;
}

// [r]: what Reading made of Sukrara's answer, null = none; [status]: why there is none; [size]: of the pictures, null = not asked for
function properties(r, status, me, size) {
  var P = {}, has = r && r.mgdl !== null && r.look !== 'gone', current = has && r.look !== 'struck';
  var trend = current && r.deg !== null && r.deg !== undefined, n = current ? Reading.level(r.bands, r.mgdl) : null;
  P.name = { shortText: { text: me.es ? 'Glucosa' : 'Glucose' } };
  P.status = { shortText: { text: r && r.update ? 'UPDATE' : current ? 'OK' : has ? 'OLD' : status || 'NO_DATA' } };
  ['glucose', 'summary', 'glucose_with_time'].forEach(function (k) { P[k] = text(NO_VALUE); });
  if (size) P.trend = { icon: Arrow.icon(size, null), image: Arrow.image(size, null, false, 'in_range') };
  if (r) {
    P.limits = { series: { numericValue: { values: [r.bands[0], r.bands[1], r.bands[3], r.bands[4], r.bands[5]], unit: 'mg/dL' },
                           shortText: { values: ['very_low', 'low', 'high', 'very_high', 'extremely_high'] } } };
  }
  if (!has) return P;
  // the makers don't agree on its name yet
  P.time = P.reading_time = { timestamp: { value: r.time }, shortText: { text: clock(r.time, me) } };
  P.glucose_with_time = text(NO_VALUE + ' ' + clock(r.time, me));
  if (!current) return P;

  var words = Reading.text(r.mgdl, r.unit), number = r.mgdl >= 40 && r.mgdl <= 400, unit = r.unit === 'mmol' ? ' mmol/L' : ' mg/dL';
  P.glucose = text(words, words + (number ? unit : ''));
  // always mg/dL with its unit, as the plugin most faces read has it; LO and HI are words, no number
  if (number) P.glucose.numericValue = { value: r.mgdl, unit: 'mg/dL', min: 40, max: 400 };
  // the value with its own time, for a face that keeps what it was given
  P.glucose_with_time = text(words + ' ' + clock(r.time, me));
  P.summary = text(words);
  P.level = { shortText: { text: Reading.levelName(n) }, numericValue: { value: n, min: -2, max: 3 } };
  if (trend) {
    var sign = Reading.sign(r.band), delta = Reading.deltaText(r.rate, r.unit);
    P.summary = text(words + ' ' + sign, words + ' ' + sign + ' ' + delta + unit);
    P.trend = P.trend || {};
    P.trend.shortText = { text: sign };
    P.trend.longText = { text: Reading.words(r.band) };
    P.trend.numericValue = { value: r.rate, unit: 'mg/dL/min' };
    if (size) {
      P.trend.icon = Arrow.icon(size, r.deg, r.double);
      P.trend.image = Arrow.image(size, r.deg, r.double, Reading.levelName(n));
    }
    P.delta = { shortText: { text: delta }, numericValue: mgdl(Reading.delta(r.rate)) };
  }
  if (r.history.length) {
    P.history = { series: { start: r.time - 300 * r.history.length, stepSec: 300, numericValue: {
      values: r.history.concat(r.mgdl).map(function (v) { return v === null ? v : Math.max(40, Math.min(400, v)); }), unit: 'mg/dL' } } };
  }
  return P;
}

// Sukrara's answer; fails with 'new' (no key yet), 'refused' (not the one Sukrara allows) or 'away' (it doesn't answer).
// Any app on the phone can take the port while Sukrara is closed. So the key itself never goes there: the question is signed with it,
// good once and for some seconds, and so is the answer to this very question: whoever else has the port can neither read later nor be believed.
function sukrara(path, method) {
  return Promise.resolve(Pebble.secureStorage.getItem('key')).then(function (key) {
    if (!key) throw new Error('new');
    var time = Math.floor(Date.now() / 1000), nonce = Sign.mac(key, ['nonce', Date.now(), Math.random(), Math.random()].join('|')).slice(0, 32);
    return fetch(SUKRARA + path, {
      method: method, body: method === 'POST' ? '{}' : undefined,
      headers: { Authorization: 'Sukrara ' + [time, nonce, Sign.mac(key, ['ask', method, path, time, nonce].join('|'))].join('.') }
    }).then(function (a) {
      if (a.status === 401) throw new Error('refused');
      return a.text().then(function (body) {
        if (a.status !== 200 || a.headers.get('X-Sukrara-Sign') !== Sign.mac(key, ['answer', nonce, a.status, body].join('|'))) throw new Error('away');
        return JSON.parse(body);
      });
    });
  });
}

Pebble.registerSourceHandler(function (request, respond) {
  if (request.category !== 'health' || request.item !== 'glucose') return respond.error('INVALID_REQUEST');
  function side(n) { return Math.max(1, Math.min(260, Math.floor(n) || 1)); }
  var asked = request.properties, wants = function (k) { return !asked || asked.indexOf(k) >= 0; }, size = request.iconPixelSize;
  size = size && wants('trend') ? { w: side(size.w), h: side(size.h) } : null;
  // Sukrara's silence is an answer too, not an error: a face that only listens for data would keep its last number through one
  var answer = sukrara(CONTRACT.path, 'GET').then(function (p) { return { p: p }; }, function (e) {
    return { status: e.message === 'new' || e.message === 'refused' ? 'NO_APP' : 'NO_CONN' };
  });
  return Promise.all([answer, person()]).then(function (a) {
    var now = Math.floor(Date.now() / 1000), r = a[0].p ? Reading.read(a[0].p, now) : null;
    // until when a face that hears no more may show it as current: the moment Sukrara would strike it through
    var until = r && r.oldAt > now ? r.oldAt : now + ASK_AGAIN_S;
    var P = properties(r, a[0].status, a[1], size);
    Object.keys(P).forEach(function (k) { if (!wants(k)) delete P[k]; });
    respond.data({ validUntilMs: until * 1000, instances: [{ instanceId: 'me', properties: P }] });
  }).catch(function () { respond.error('UNKNOWN'); }); // never what was in the answer: errors are logged
});

// Its settings page (config.html): { do: 'connect', key } keeps the key, { do: 'end' } forgets it on both sides; every message is
// answered with how it stands: { state: 'new' | 'refused' | 'away' | 'blocked' | 'on', text, at, unit, links }.
Pebble.registerConfigHandler(function (m, respond) {
  function say(a) { a.links = { en: CONTRACT.connect, es: CONTRACT.connectEs }; respond(a); }
  function forget() { return Pebble.secureStorage.removeItem('key'); }
  var first = m.do === 'connect' ? Pebble.secureStorage.setItem('key', m.key)
    : m.do === 'end' ? sukrara(CONTRACT.end, 'POST').then(forget, forget) : null;
  return Promise.resolve(first).then(function () { return sukrara(CONTRACT.path, 'GET'); }).then(function (p) {
    var r = Reading.read(p, Math.floor(Date.now() / 1000)), current = r && (r.look === 'fresh' || r.look === 'late');
    say({ state: 'on', text: current ? Reading.text(r.mgdl, r.unit) : null, at: r && r.time, unit: r && r.unit });
  }).catch(function (e) {
    say({ state: e.name === 'NotAllowedError' ? 'blocked' : e.message === 'new' || e.message === 'refused' ? e.message : 'away' });
  });
});
