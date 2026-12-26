// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// HMAC-SHA256 (FIPS 180-4, RFC 2104) for what the plugin and Sukrara say to each other (contracts/watchface/payload/pebble.json,
// source). By hand: a plugin's script has no crypto of its own, on no phone.
var Sign = (function () {
  // the first 32 bits after the point of the square roots of the first 8 primes and of the cube roots of the first 64
  var H = [], K = [], n, d;
  function after(x) { return ((x - Math.floor(x)) * 0x100000000) | 0; }
  for (n = 2; K.length < 64; n++) {
    for (d = 2; d * d <= n && n % d; d++);
    if (d * d <= n) continue;
    if (H.length < 8) H.push(after(Math.sqrt(n)));
    K.push(after(Math.pow(n, 1 / 3)));
  }

  function turn(x, by) { return (x >>> by) | (x << (32 - by)); }

  function hash(bytes) {
    var b = bytes.concat(0x80), bits = bytes.length * 8, h = H.slice(), w = [], i, at;
    while (b.length % 64 !== 56) b.push(0);
    b.push(0, 0, 0, 0, bits >>> 24 & 255, bits >>> 16 & 255, bits >>> 8 & 255, bits & 255);
    for (at = 0; at < b.length; at += 64) {
      var v = h.slice();
      for (i = 0; i < 64; i++) {
        if (i < 16) {
          w[i] = b[at + 4 * i] << 24 | b[at + 4 * i + 1] << 16 | b[at + 4 * i + 2] << 8 | b[at + 4 * i + 3];
        } else {
          var p = w[i - 15], q = w[i - 2];
          w[i] = (w[i - 16] + w[i - 7] + (turn(p, 7) ^ turn(p, 18) ^ p >>> 3) + (turn(q, 17) ^ turn(q, 19) ^ q >>> 10)) | 0;
        }
        var e = v[4], a = v[0];
        var one = (v[7] + (turn(e, 6) ^ turn(e, 11) ^ turn(e, 25)) + (e & v[5] ^ ~e & v[6]) + K[i] + w[i]) | 0;
        var two = ((turn(a, 2) ^ turn(a, 13) ^ turn(a, 22)) + (a & v[1] ^ a & v[2] ^ v[1] & v[2])) | 0;
        v = [(one + two) | 0, a, v[1], v[2], (v[3] + one) | 0, e, v[5], v[6]];
      }
      for (i = 0; i < 8; i++) h[i] = (h[i] + v[i]) | 0;
    }
    return h.reduce(function (out, x) { return out.concat(x >>> 24, x >>> 16 & 255, x >>> 8 & 255, x & 255); }, []);
  }

  function utf8(s) { return unescape(encodeURIComponent(s)).split('').map(function (c) { return c.charCodeAt(0); }); }

  // of [text] with [key], as lowercase hex
  function mac(key, text) {
    var k = utf8(key);
    if (k.length > 64) k = hash(k);
    while (k.length < 64) k.push(0);
    function pad(x) { return k.map(function (b) { return b ^ x; }); }
    return hash(pad(0x5c).concat(hash(pad(0x36).concat(utf8(text))))).map(function (b) { return (b < 16 ? '0' : '') + b.toString(16); }).join('');
  }
  return { mac: mac };
})();
