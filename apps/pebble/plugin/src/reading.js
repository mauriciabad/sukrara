// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// The plugin's rules: what shared/sk_reading.c is in C, for the face's payload as JSON (contracts/watchface/payload README "On
// the watch"). No Pebble in it: Node runs it over the contract's cases (test/plugin.mjs). build.sh joins gen/contract.js, this
// and glue.js into the one file a plugin is.
var Reading = (function () {
  function symbol(h, i) { var c = h.charCodeAt(i); return c - (c > 92 ? 36 : 35); }

  // the history's values, oldest first, null = a gap
  function history(h) {
    var out = [], v = 0, i, k;
    for (i = 0; i < h.length; i++) {
      k = symbol(h, i);
      if (k === 89) { out.push(null); continue; }
      if (k === 90) { v = symbol(h, i + 1) * 91 + symbol(h, i + 2); i += 2; } else v += k - 44;
      out.push(v);
    }
    return out;
  }

  // contracts/settings/units.json: half away from zero on the exact quotient
  function mmol(v) { return Math.floor(v / CONTRACT.factor * 10 + 0.5) / 10; }
  function text(v, unit) { return v < 40 ? 'LO' : v > 400 ? 'HI' : unit === 'mmol' ? mmol(v).toFixed(1) : String(v); }

  function level(b, v) {
    return v <= b[0] ? 'very_low' : v < b[1] ? 'low' : v < b[3] ? 'in_range' : v < b[4] ? 'high' : v < b[5] ? 'very_high' : 'extremely_high';
  }

  // The payload [p] at the phone's clock [now] (s); null when it isn't one of the face's. Another version's is read for its
  // glucose alone (THE VERSION RULE). `oldAt`: from then on Sukrara strikes the value through.
  function read(p, now) {
    if (!p || typeof p !== 'object' || p.p !== CONTRACT.profile || p.v !== (p.v | 0) || p.sent !== (p.sent | 0)) return null;
    var own = p.v === CONTRACT.version, g = p.g || null, age = g ? Math.max(0, now - g.t) : null;
    var oldAt = g ? (own && g.old > g.t ? g.old : g.t + CONTRACT.old + 1) : null;
    return {
      unit: p.unit, bands: p.bands, mgdl: g ? g.v : null, time: g ? g.t : null, age: age, oldAt: oldAt,
      look: age === null || age > CONTRACT.gone ? 'gone' : now >= oldAt ? 'struck' : age > CONTRACT.late ? 'late' : 'fresh',
      rate: g && own ? g.rate : null, deg: g && own ? g.deg : null, double: !!(g && own && Math.abs(g.band) === 3),
      history: g && own ? history(p.hist) : [],
      update: own ? null : p.v > CONTRACT.version ? 'app' : 'phone'
    };
  }
  return { read: read, text: text, history: history, level: level };
})();
