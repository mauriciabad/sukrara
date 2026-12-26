// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// TILT: the seam between the time and the glucose leans the way the glucose goes, and its shape is the range's (contracts/
// watchface/pebble/SPEC.md §8). It leans as far as it can without touching a digit; the clock and the value stand on the side where
// the lean leaves room. While an alert rings, the clock's half turns over.
#include "face.h"

typedef struct {
  NumFont clock, value;
  int16_t clock_y, date_y; // the clock's top; the date's middle, −1 = no room for it
  int16_t value_y, line_y;
  int16_t clock_x, value_x, value_w;
  int16_t pad;
  int8_t side;    // where the value stands: −1 left, 0 in the middle, 1 right; the clock is across
  int16_t seam;   // its y in the middle
  int16_t lean;   // how much higher it is at the edge on the value's side of the screen (right when it rises)
} Layout;

static const Face *f;
static Layout l;
static bool any;
static GColor top, top_ink, bottom, bottom_ink;

static int at_most(int v, int most) { return v > most ? most : v < -most ? -most : v; }

// the clock's and the value's place, then the lean that they leave room for. [deg]: the arrow's, [moved]: the seam on its way there
static __attribute__((noinline)) void layout(int moved) {
  bool event = kit.free < H;
  int level = f->value.level, rows = edges(level), below = rows ? (rows - 1) * EDGE_ROW : 0;
#if BIG
  l = (Layout){.clock = N_B66, .value = event ? N_B78 : N_B110, .pad = 10};
#else
  l = (Layout){.clock = N_B54, .value = event ? N_B54 : N_B78, .pad = 7};
#endif
  l.clock_y = ROUND ? (BIG ? 38 : 22) : event ? (BIG ? 8 : 4) : BIG ? 23 : 15;
  l.date_y = event || (ROUND && !BIG) ? -1 : ROUND ? 24 : BIG ? 11 : 8;
  l.line_y = ROUND ? (BIG ? 229 : 159) : kit.free - (BIG ? 13 : 10);
  l.value_y = l.line_y - (BIG ? 16 : 12) - l.value.cap - (f->mmol ? (BIG ? 9 : 5) : 0);
  if (event && !BIG && rows > 1) { // two or three rows between them: they give way a little
    l.clock_y -= 2;
    l.value_y += 2;
  }
  int clock_end = l.clock_y + l.clock.cap;
  l.seam = (clock_end + l.value_y) / 2 + (rows ? EDGE / 2 : 0) - below / 2;

  int deg = f->value.arrow == ARROW_ONE || f->value.arrow == ARROW_TWO ? f->value.deg : 0;
  int clock_w = numw(l.clock, f->clock), half = W / 2;
  l.value_w = numw(l.value, f->value.text);
  l.side = deg > -8 && deg < 8 ? 0 : deg > 0 ? 1 : -1;
  if (ROUND || !l.side) {
    l.clock_x = CX - clock_w / 2 - l.side * 4;
    l.value_x = CX - l.value_w / 2 + l.side * 4;
  } else {
    l.clock_x = l.side > 0 ? l.pad : W - l.pad - clock_w;
    l.value_x = l.side > 0 ? W - l.pad - l.value_w : l.pad;
  }
  // the digit of each that is nearest to the seam limits it. No room at all: flat, never the other way
  int over = l.seam - clock_end - EDGE - (BIG ? 3 : 2), under = l.value_y - l.seam - (BIG ? 5 : 3) - below;
  int over_x = l.side > 0 ? l.clock_x + clock_w - half : half - l.clock_x, under_x = l.side > 0 ? half - l.value_x : l.value_x + l.value_w - half;
  int most = over * half / (over_x > 8 ? over_x : 8), other = under * half / (under_x > 8 ? under_x : 8);
  if (other < most) most = other;
  if (most < 0) most = 0;
  // the seam swings to its place from the lean of the reading before it
  if (moved != FACE_STILL) deg = f->was + (deg - f->was) * moved / FACE_STILL;
  int32_t a = DEG_TO_TRIGANGLE((deg * 42 / 100 + 360) % 360);
  l.lean = at_most(sin_lookup(a) * half / cos_lookup(a), most);
}

static void colours(void) {
  int level = f->value.level;
  top = PAPER;
  top_ink = bottom_ink = INK;
  bottom = PAPER;
  if (any) {
    if (level) {
      bottom = field(level);
      bottom_ink = field_ink(level);
    } else if (f->value.old) {
      bottom = COLR(kit.night ? 0x000000 : 0xAAAAAA, PAPER);
      if (kit.night) bottom_ink = SOFT;
    } else {
      bottom = field(0);
    }
  }
  if (f->rings) {
    top = INK;
    top_ink = PAPER;
  }
}

SCREEN picture(void) {
  int level = f->value.level, rows = edges(level), half = W / 2;
  // a line where no edge parts the halves: in range by night, without colours, without a value; and the edge of two like halves
  bool seam = !level && (!COLOUR || !any || kit.night), crest = level && gcolor_equal(top, bottom);
  GColor seam_c = kit.night && any && !f->value.old ? COLR(0x00AA55, INK) : INK;
  rect(0, 0, W, kit.free, 0, top);
  for (int x = 0; x < W; x++) {
    int y = l.seam + l.lean * (half - x) / half - edge(level, x);
    rect(x, y, 1, kit.free - y, 0, bottom);
    if (seam) rect(x, y - 2, 1, BIG ? 5 : 4, 0, seam_c);
    if (crest) rect(x, y, 1, 2, 0, bottom_ink);
    for (int k = 1; k < rows; k++) rect(x, y + k * EDGE_ROW, 1, 2, 0, bottom_ink);
  }
}

SCREEN numbers(void) {
  num(l.clock, f->clock, l.clock_x, l.clock_y, top_ink, AT_LEFT);
  if (!any) return;
  num(l.value, f->value.text, l.value_x, l.value_y, bottom_ink, AT_LEFT);
  if (f->value.old) strike(l.value_x - 4, l.value_y + l.value.cap / 2, l.value_w + 8, BIG ? 7 : 5, bottom_ink, bottom);
}

SCREEN date(void) {
  if (l.date_y < 0) return;
  bool middle = ROUND || !l.side;
  txt(BIG ? G18B : G14B, f->date, middle ? CX : l.side > 0 ? l.pad + 1 : W - l.pad, l.date_y, middle ? AT_MIDDLE : l.side > 0 ? AT_LEFT : AT_RIGHT,
      f->rings ? top_ink : SOFT);
}

SCREEN instead(void) {
  int y = (l.seam + kit.free) / 2 - (BIG ? 14 : 10) - (ROUND ? (BIG ? 12 : 8) : 0), y2 = y + (BIG ? 30 : 23), edge_w = BIG ? 8 : 6;
  txt(fitf(f->title, BIG ? G28B : G24B, 2 * chord(y + edge_w) - 8), f->title, CX, y, AT_MIDDLE, INK);
  txt(fitf(f->detail, BIG ? G24 : G18, 2 * chord(y2 + edge_w) - 8), f->detail, CX, y2, AT_MIDDLE, INK);
}

// the arrow and the line, together in the middle. Where the line needs the arrow's room it goes: the lean says the same
SCREEN under(void) {
  static Part p[PARTS];
  memcpy(p, f->line, sizeof p);
  int n = f->parts, len = f->value.arrow == ARROW_NONE ? 0 : BIG ? 26 : 18;
  int room = 2 * chord(l.line_y + (BIG ? 7 : 5)) - (ROUND ? 8 : 2 * l.pad);
  if (len && !f->value.old && partsw(p, n, G14B) > room - len - 8) len = 0;
  int before = len ? len + 8 : 0, font = parts_fit(p, n, ROUND && !BIG ? G14B : BIG && f->says ? G24B : G18B, room - before, (ROUND ? across(l.line_y) : room) - before);
  int x = CX - (partsw(p, n, font) + before) / 2;
  trend(x + len / 2, l.line_y, len, &f->value, bottom_ink);
  parts_at(p, n, x + before, l.line_y, AT_LEFT, font, bottom_ink, bottom, false);
}

void face_draw(const Face *face, int moved) {
  f = face;
  any = f->state == FACE_VALUE;
  layout(moved);
  colours();
  picture();
  numbers();
  date();
  if (any) {
    under();
  } else {
    instead();
  }
}
