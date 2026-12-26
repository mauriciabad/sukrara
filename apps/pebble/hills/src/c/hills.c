// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// HILLS: the last three hours are the land (contracts/watchface/pebble/SPEC.md §8). It ends where the readings end; the sun, at
// night the moon, stands at the newest one, and what lies beyond is pale and leans the way it goes. Over 180 mg/dL there is snow,
// under 70 water, and treatments are flags. The ground in front carries the number: smooth in range, else in the range's colour
// and shape. While an alert rings, the sky takes the colour too.
#include "face.h"

// ---- the layout: a pure function of the screen, the unit and what a timeline event leaves free ----

typedef struct {
  NumFont clock, value;
  int16_t date_y, clock_y; // the date's middle, −1 = no room for it; the clock's top
  int16_t top, height;     // the land's: 300 mg/dL and 40
  int16_t ground;          // where the ground in front begins
  int16_t value_y, line_y;
  int16_t sun;             // its radius
  int16_t now;             // x
} Layout;

static Layout layout(bool mmol) {
#if BIG
  Layout l = {.clock = N_F70, .value = mmol ? N_A60 : N_A72, .sun = 11};
#elif defined(PBL_ROUND)
  Layout l = {.clock = N_F54, .value = N_A48, .sun = 7};
#else
  Layout l = {.clock = N_F54, .value = mmol ? N_A48 : N_A54, .sun = 7};
#endif
  if (ROUND) {
    l.date_y = BIG ? 29 : -1;
    l.clock_y = BIG ? 41 : 26;
    l.top = BIG ? 106 : 74;
    l.height = BIG ? 40 : 25;
    l.value_y = BIG ? 170 : mmol ? 113 : 115;
    l.line_y = BIG ? 233 : mmol ? 162 : 160;
    l.now = W - W * 17 / 100;
  } else {
    l.date_y = BIG ? 13 : 9;
    l.clock_y = BIG ? 24 : 17;
    l.top = BIG ? 88 : 64;
    l.height = BIG ? 38 : 29;
    l.value_y = BIG ? 149 : 110;
    l.line_y = BIG ? 213 : 158;
    l.now = W - (BIG ? 34 : 25);
  }
  l.ground = l.top + l.height + (BIG ? 7 : 5);
  if (kit.free == H) return l;
  // a timeline event: the date goes, and the land where there is no room
  l.date_y = -1;
  l.clock_y = BIG ? 7 : 4;
  l.line_y = kit.free - (BIG ? 13 : 10);
  l.value_y = l.line_y - (BIG ? 14 : 10) - l.value.cap;
  l.ground = l.value_y - (BIG ? 14 : 9);
  l.height = 0;
  if (BIG) {
    l.top = 64;
    l.height = l.ground - 6 - l.top;
    l.sun = 7;
  }
  return l;
}

// ---- what the drawing needs all along: worked out first, so that it is on nobody's stack ----

static const Face *f;
static Layout l;
static bool any, out, over; // a value; one out of range; nothing of now: old, no readings, the sensor ended
static int s_top;           // the sun's y: the land's end
static GColor sky, ink, land_c, haze, rim, ground, on_ground;

// the land's y for a glucose: half of its height is the range itself, so that an ordinary afternoon has a shape too
static int height(int v) {
  int p;
  if (v < 40) v = 40;
  if (v > 300) v = 300;
  if (v <= 70) {
    p = (v - 40) * 24 / 30;
  } else if (v <= 180) {
    p = 24 + (v - 70) * 50 / 110;
  } else {
    p = 74 + (v - 180) * 26 / 120;
  }
  return l.top + l.height - 1 - p * (l.height - 1) / 100;
}

static void colours(void) {
#ifdef PBL_COLOR
  if (!kit.night) {
    sky = over ? GColorWhite : GColorCeleste;
    land_c = over ? GColorDarkGray : GColorJaegerGreen;
    haze = GColorMediumAquamarine;
    rim = over ? GColorBlack : GColorDarkGreen;
    ground = over ? GColorLightGray : GColorMintGreen;
  } else {
    sky = over ? GColorBlack : GColorOxfordBlue;
    land_c = over ? GColorDarkGray : GColorMidnightGreen;
    haze = GColorDukeBlue;
    rim = over ? GColorLightGray : GColorCadetBlue;
    ground = GColorBlack;
  }
  ink = on_ground = INK;
  if (out) {
    ground = field(f->value.level);
    on_ground = field_ink(f->value.level);
  }
  if (f->rings) {
    sky = out ? ground : INK;
    ink = out ? on_ground : PAPER;
  }
  if (!any && !over) ground = PAPER; // the sensor warms up, or there is nothing to show yet
#else
  bool dark = kit.night != f->rings;
  sky = dark ? GColorBlack : GColorWhite;
  ink = rim = dark ? GColorWhite : GColorBlack;
  land_c = kit.night && !f->rings ? GColorBlack : ink;
  haze = GColorLightGray;
  ground = out ? INK : PAPER;
  on_ground = out ? PAPER : INK;
#endif
}

static void stars(void) {
  static const uint8_t at[][2] = {{8, 30}, {21, 10}, {33, 38}, {48, 6}, {63, 36}, {78, 12}, {90, 30}, {12, 46}, {40, 45}, {70, 44}};
  for (unsigned i = 0; i < sizeof at / sizeof *at; i++) {
    int s = 1 + (i % 3 == 0);
    rect(at[i][0] * W / 100, at[i][1] * kit.free / 100, s, s, 0, GColorWhite);
  }
}

static __attribute__((noinline)) void sun(int x) {
  if (f->value.old) {
    disc(x, s_top, l.sun, sky);
    ring(x, s_top, l.sun - 1, 2, ink);
  } else if (kit.night) {
    disc(x, s_top, l.sun, COLR(0xFFFFAA, ink));
    disc(x - l.sun / 2, s_top - l.sun / 3, l.sun - 3, sky);
  } else {
    disc(x, s_top, l.sun + 1, COLR(f->rings ? 0xFFFFFF : 0xFFAA00, ink));
    disc(x, s_top, l.sun - 1, COLR(0xFFFF00, sky));
  }
}

static int tilted(int deg, int dx) {
  int32_t a = DEG_TO_TRIGANGLE((deg + 360) % 360);
  return sin_lookup(a) * dx / cos_lookup(a);
}

// water from 70 mg/dL down to the land, with waves
static void water(int x, int from, int to) {
  for (int y = from; y < to; y++) {
    bool wave = y < from + 2 && (x + 2) / 4 % 2;
#ifdef PBL_COLOR
    GColor c = wave ? GColorWhite : over ? GColorDarkGray : kit.night ? GColorBlueMoon : GColorVividCerulean;
#else
    GColor c = (y - from) % 4 < 2 && !wave ? ink : sky;
#endif
    rect(x, y, 1, 1, 0, c);
  }
}

// snow from the land's top down to 180 mg/dL, ragged below
static void snow(int x, int y, int to) {
  int s = to - y + x / 3 % 3 * (BIG ? 3 : 2) - 2;
  if (s > to - y + 3) s = to - y + 3;
  rect(x, y, 1, s > 0 ? s : 1, 0, PBL_IF_COLOR_ELSE(GColorWhite, gcolor_equal(land_c, GColorWhite) ? GColorBlack : GColorWhite));
}

static __attribute__((noinline)) void land(int end, int moved) {
  int high = height(180), low = height(70), before = -1, deg = f->value.deg > 60 ? 60 : f->value.deg < -60 ? -60 : f->value.deg;
  bool leans = any && (f->value.arrow == ARROW_ONE || f->value.arrow == ARROW_TWO);
  for (int x = 0; x < W; x++) {
    int v = 0, y;
    bool beyond = any && x > end;
    if (!beyond) {
      v = face_past(f, (l.now - x) * FACE_HOURS * 60 / l.now);
      if (!v && any && f->past[0] && x > end - 4) v = f->past[0];
      if (!v) {
        before = -1;
        continue;
      }
      y = height(v);
      if (moved && x > end - 6) y += s_top - height(f->past[0]);
    } else {
      if (!leans) break;
      y = s_top - tilted(deg, x - end) / 2;
      if (y < l.top) y = l.top;
      if (y > l.top + l.height) y = l.top + l.height;
    }
    rect(x, y, 1, kit.free - y, 0, beyond ? haze : land_c);
    if (v > 180) snow(x, y, high);
    if (v && v < 70) water(x, low, y);
    if (before >= 0 && !beyond) line(x - 1, before, x, y, 2, rim);
    before = y;
  }
}

static __attribute__((noinline)) void flags(void) {
  int s = BIG ? 13 : 9, up = BIG ? 14 : 9, last = W + 99;
  // the newest first, each at its time. An older one beside it makes room to the left: at the right nothing has happened yet
  for (int i = 0; i < f->marks; i++) {
    int v = face_past(f, f->mark[i].ago), kind = f->mark[i].kind;
    if (!v || f->mark[i].ago >= FACE_HOURS * 60 - 10) continue;
    int x = l.now - f->mark[i].ago * l.now / (FACE_HOURS * 60), y = height(v);
    if (x > last - s - 3) {
      x = last - s - 3;
      if ((v = face_past(f, (l.now - x) * FACE_HOURS * 60 / l.now))) y = height(v); // it stands on the land there
    }
    if (x < s / 2 || (ROUND && x < CX - chord(y - up) + s)) continue;
    line(x, y, x, y - up, 2, rim);
    mark_edge(kind, x, y - up, s, f->rings && COLOUR ? GColorWhite : sky);
    markc(kind, x, y - up, s, PBL_IF_COLOR_ELSE(f->rings ? (kind == CARBS ? GColorOrange : GColorBlueMoon) : kcol(kind), ink));
    last = x;
  }
}

// a circle that fills while the sensor warms up
static __attribute__((noinline)) void warming(void) {
  int y = (l.top - (BIG ? 6 : 4) + l.ground) / 2, r = BIG ? 19 : 14;
  ring(CX, y, r, 3, ink);
  graphics_context_set_fill_color(kit.g, ink);
  graphics_fill_radial(kit.g, GRect(CX - r + 5, y - r + 5, 2 * r - 9, 2 * r - 9), GOvalScaleModeFitCircle, r, 0, TRIG_MAX_ANGLE * f->warm / 1000);
}

static __attribute__((noinline)) void in_front(void) {
  if (out) {
    field_down(l.ground, f->value.level, ground, on_ground, PBL_IF_COLOR_ELSE(GColorWhite, kit.night != f->rings ? GColorBlack : GColorWhite), kit.free);
    return;
  }
  GColor edge_c = COLR(kit.night ? 0x00AA55 : over ? 0x000000 : 0x005500, ink);
  for (int x = 0; x < W; x++) {
    int y = l.ground - 2 + sin_lookup(TRIG_MAX_ANGLE * (x + W / 5) / (W * 13 / 10)) * (BIG ? 4 : 3) / TRIG_MAX_RATIO;
    rect(x, y, 1, kit.free - y, 0, ground);
    rect(x, y, 1, 2, 0, edge_c);
  }
}

SCREEN picture(int moved) {
  bool event = kit.free < H;
  any = f->state == FACE_VALUE;
  over = f->value.old || f->state == FACE_NO_READINGS || f->state == FACE_SENSOR_ENDED;
  out = f->value.level != 0;
  l = layout(f->mmol);
  if (f->value.level == 3) l.ground -= BIG ? 2 : 1; // three rows of peaks: off the digits
  int end = l.now - f->age * l.now / (FACE_HOURS * 60);
  s_top = height(any ? f->mgdl : 110);
  if (moved != FACE_STILL && f->past[1]) s_top = height(f->past[1]) + (s_top - height(f->past[1])) * moved / FACE_STILL;
  colours();
  rect(0, 0, W, kit.free, 0, sky);
  if (kit.night && !f->rings) stars();
  if (l.height) {
    if (any) sun(end);
    land(end, moved != FACE_STILL);
    if (any && !over && !event) flags();
  }
  if (f->state == FACE_WARM_UP && !event) warming();
  in_front();
}

// the texts come after the picture has given its stack back: drawing one takes the most of it
SCREEN texts(void) {
  if (l.date_y >= 0) txt(BIG ? G18B : G14B, f->date, CX, l.date_y, AT_MIDDLE, ink);
  num(l.clock, f->clock, CX, l.clock_y, ink, AT_MIDDLE);
  if (any) return;
  int y = (l.ground + kit.free) / 2 - (BIG ? 12 : 9) - (ROUND ? (BIG ? 10 : 8) : 0), y2 = y + (BIG ? 28 : 20), edge_w = BIG ? 8 : 6;
  txt(fitf(f->title, BIG ? G28B : G24B, 2 * chord(y + edge_w) - 8), f->title, CX, y - 2, AT_MIDDLE, on_ground);
  txt(fitf(f->detail, BIG ? G24 : G18, 2 * chord(y2 + edge_w) - 8), f->detail, CX, y2, AT_MIDDLE, on_ground);
}

// apart from the texts: a number is the deepest there is
SCREEN value(void) {
  valrow(CX, l.value_y, l.value, &f->value, f->value.old && kit.night ? COLR(0xAAAAAA, on_ground) : on_ground, ground);
}

SCREEN under(void) {
  static Part p[PARTS];
  memcpy(p, f->line, sizeof p);
  int room = 2 * chord(l.line_y + (BIG ? 7 : 5)) - (ROUND ? 10 : 12);
  int font = parts_fit(p, f->parts, f->says && BIG ? G24B : G18B, room, ROUND ? across(l.line_y) : room);
  parts_at(p, f->parts, CX, l.line_y, AT_MIDDLE, font, on_ground, ground, false);
}

void face_draw(const Face *face, int moved) {
  f = face;
  picture(moved);
  texts();
  if (!any) return;
  value();
  under();
}
