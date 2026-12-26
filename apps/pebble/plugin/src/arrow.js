// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// The trend's arrow as a picture in the size a face asks for: none of Pebble's own fonts has ↗, so as a text it is an empty box.
// The Pebble app's format: 4 bits a pixel, two in a byte, the left one first, each row filled to a byte; the palette is GColor8.
var Arrow = (function () {
  // visible on black and on white; a face's own field for each level is in docs/PEBBLE-FACES.md
  var COLOUR = { very_low: 0xF0, low: 0xF5, in_range: 0xC8, high: 0xF8, very_high: 0xF4, extremely_high: 0xF7 };
  var BLACK = 0xC0, FINE = 4, WIDTH = 0.12;
  // the arrow that points right, in a square from -1 to 1: its shaft and the two sides of its head; two of them when it is doubled
  var ONE = [[-0.75, 0, 0.75, 0], [0.75, 0, 0.25, -0.5], [0.75, 0, 0.25, 0.5]];
  var TWO = [-0.42, 0.42].reduce(function (all, y) {
    return all.concat([[-0.7, y, 0.7, y], [0.7, y, 0.35, y - 0.3], [0.7, y, 0.35, y + 0.3]]);
  }, []);

  function touches(x, y, l) {
    var dx = l[2] - l[0], dy = l[3] - l[1], at = Math.max(0, Math.min(1, ((x - l[0]) * dx + (y - l[1]) * dy) / (dx * dx + dy * dy)));
    var ex = x - l[0] - at * dx, ey = y - l[1] - at * dy;
    return ex * ex + ey * ey <= WIDTH * WIDTH;
  }

  // [deg]: how far it is turned from the right, up is negative; null = no arrow, an empty picture. The palette's first colour is see-through
  function draw(w, h, deg, doubled, palette) {
    var lines = doubled ? TWO : ONE, turn = (deg || 0) * Math.PI / 180, cos = Math.cos(turn), sin = Math.sin(turn);
    var half = Math.min(w, h) / 2, steps = palette.length - 1, bytes = '', x, y, i, j;
    function at(x, y) {
      if (deg === null || x >= w) return 0;
      var hits = 0;
      for (i = 0; i < FINE * FINE; i++) {
        var px = (x + (i % FINE + 0.5) / FINE - w / 2) / half, py = (y + (Math.floor(i / FINE) + 0.5) / FINE - h / 2) / half;
        for (j = 0; j < lines.length; j++) if (touches(px * cos + py * sin, py * cos - px * sin, lines[j])) { hits++; break; }
      }
      return Math.round(hits / (FINE * FINE) * steps);
    }
    for (y = 0; y < h; y++) for (x = 0; x < w; x += 2) bytes += String.fromCharCode(at(x, y) << 4 | at(x + 1, y));
    return { pixels: btoa(bytes), palette: btoa(String.fromCharCode.apply(null, palette)), width: w, height: h };
  }

  return {
    // one ink on nothing: the face may turn its two colours over
    icon: function (size, deg, doubled) { return draw(size.w, size.h, deg, doubled, [0, BLACK]); },
    // in the level's colour, its edges in the four steps of see-through that a Pebble has
    image: function (size, deg, doubled, level) {
      var c = COLOUR[level] & 0x3F;
      return draw(size.w, size.h, deg, doubled, [0, 0x40 | c, 0x80 | c, 0xC0 | c]);
    }
  };
})();
