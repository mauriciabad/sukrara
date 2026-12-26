// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// The plugin around Reading (docs/68 "The plugin"): one item, health/glucose, from Sukrara on this phone.
// It reads with a key that its settings page made and the person allowed in Sukrara (docs/68 "The plugin's source").
// Another maker's face can't strike a value through and may not show its age. So from the moment Sukrara would strike it the
// value isn't served at all, only its time and that it is old, and no answer is valid past that moment.
var SUKRARA = 'http://127.0.0.1:' + CONTRACT.port + '/';
var ASK_AGAIN_S = 60;

function arrow(r) {
  if (r.deg === null || r.deg === undefined) return null;
  var one = r.deg <= -67.5 ? '\u2191' : r.deg <= -22.5 ? '\u2197' : r.deg < 22.5 ? '\u2192' : r.deg < 67.5 ? '\u2198' : '\u2193';
  return r.double ? one + one : one;
}

function two(n) { return (n < 10 ? '0' : '') + n; }

function properties(r) {
  var P = {}, current = r.look === 'fresh' || r.look === 'late', at = new Date(r.time * 1000);
  P.name = { shortText: { text: 'Glucose' } };
  P.status = { shortText: { text: r.update ? 'UPDATE' : current ? 'OK' : 'OLD' } };
  // the makers don't agree on its name yet
  P.time = { timestamp: { value: r.time } };
  P.reading_time = { timestamp: { value: r.time } };
  if (!current) return P;
  var words = Reading.text(r.mgdl, r.unit), number = r.mgdl >= 40 && r.mgdl <= 400;
  P.glucose = {
    shortText: { text: words },
    longText: { text: words + (number ? r.unit === 'mmol' ? ' mmol/L' : ' mg/dL' : '') }
  };
  // always mg/dL with its unit, as the plugin most faces read has it; LO and HI are words, no number
  if (number) P.glucose.numericValue = { value: r.mgdl, unit: 'mg/dL', min: 40, max: 400 };
  // the value with its own time, for a face that keeps what it was given
  P.reading = { shortText: { text: words + ' ' + two(at.getHours()) + ':' + two(at.getMinutes()) } };
  P.level = { shortText: { text: Reading.level(r.bands, r.mgdl) } };
  if (arrow(r)) P.trend = { shortText: { text: arrow(r) } };
  if (r.history.length) {
    P.history = { series: { start: r.time - 300 * r.history.length, stepSec: 300,
                            numericValue: { values: r.history.concat(r.mgdl), unit: 'mg/dL' } } };
  }
  return P;
}

// Sukrara's answer; fails with 'new' (no key yet), 'refused' (not the one Sukrara allows) or 'away' (it doesn't answer)
function sukrara(path, method) {
  return Promise.resolve(Pebble.secureStorage.getItem('key')).then(function (key) {
    if (!key) throw new Error('new');
    return fetch(SUKRARA + path, { method: method, headers: { Authorization: 'Bearer ' + key }, body: method === 'POST' ? '{}' : undefined });
  }).then(function (a) {
    if (a.status === 401) throw new Error('refused');
    if (a.status !== 200) throw new Error('away');
    return a.json();
  });
}

Pebble.registerSourceHandler(function (request, respond) {
  if (request.category !== 'health' || request.item !== 'glucose') return respond.error('INVALID_REQUEST');
  return sukrara(CONTRACT.path, 'GET').then(function (p) {
    var now = Math.floor(Date.now() / 1000), r = Reading.read(p, now), until = now + ASK_AGAIN_S;
    if (!r || r.mgdl === null || r.look === 'gone') return respond.data({ validUntilMs: until * 1000, instances: [] });
    if (r.oldAt > now && r.oldAt < until) until = r.oldAt;
    var P = properties(r);
    if (request.properties) Object.keys(P).forEach(function (k) { if (request.properties.indexOf(k) < 0) delete P[k]; });
    respond.data({ validUntilMs: until * 1000, instances: [{ instanceId: 'me', properties: P }] });
  }).catch(function () { respond.error('PLUGIN_UNAVAILABLE'); }); // never what was in the answer: errors are logged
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
