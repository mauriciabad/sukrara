// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// The four screens that Up and Down walk, and what stands there while there is nothing to show (SPEC.md §2, §4).
#include "draw.h"

// Now's number is as large as the screen lets it be in either unit
#if PBL_DISPLAY_WIDTH >= 200 && defined(PBL_RECT)
#define NUM_NOW (view.p->unit ? N_A60 : N_A72)
#else
#define NUM_NOW NUM_BIG
#endif
#ifdef PBL_PLATFORM_APLITE // one size, one page
#undef NUM_SMALL
#define NUM_SMALL NUM_BIG
#endif

#if SK_PROFILES & 2
static int hours(void) {
  static const uint8_t h[] = {3, 6, 12, 24};
  return h[st.hours];
}
#endif

// the ground behind the value: its range's colour, with the range's edge
static SCREEN value_ground(int y) {
  bool plain = !view.value || view.v.old;
  if (view.out) {
    field_up(y, view.v.level, field(view.v.level), field_ink(view.v.level));
    return;
  }
  rect(0, 0, W, y, 0, plain ? COLR(kit.night ? 0x000000 : 0xAAAAAA, PAPER) : field(0));
  if (!COLOUR) {
    rect(0, y, W, 2, 0, INK);
  } else if (kit.night) {
    rect(0, y, W, 2, 0, COLR(plain ? 0xAAAAAA : 0x00AA55, INK));
  }
}
static GColor value_ink(void) { return view.out ? field_ink(view.v.level) : INK; }
static GColor value_field(void) { return !view.value || view.v.old ? COLR(kit.night ? 0x000000 : 0xAAAAAA, PAPER) : field(view.v.level); }

static SCREEN warming(int y) {
  int r = BIG ? 28 : 18;
  ring(CX, y, r, 3, INK);
#if SK_PROFILES & 3
  graphics_context_set_fill_color(kit.g, INK);
  graphics_fill_radial(kit.g, GRect(CX - r + 5, y - r + 5, 2 * r - 9, 2 * r - 9), GOvalScaleModeFitCircle, r, 0, TRIG_MAX_ANGLE * view.r.warm / 1000);
#endif
}

// what stands at the bottom: something that waits, the phone out of reach, the pump, the last treatment with today's time in range
static SCREEN foot(int y) {
#ifdef PBL_PLATFORM_APLITE
  if (!view.loud) { // what Up and Down do
    txt(FB, with_n(T(LAST_D_H), g_hours), CX, y, AT_MIDDLE, INK);
    icon(I_UP, 12, y, 9, INK, PAPER);
    icon(I_DOWN, W - 12, y, 9, INK, PAPER);
    return;
  }
#endif
  if (!view.foot_n) return;
#if SK_PROFILES & 2
  if (!ROUND && view.foot_n == 2 && view.foot[1].icon == I_TIR) {
    const char *in = with_n(T(D_IN_RANGE), view.p->ranges[0].pct);
    if (partsw(view.foot, 1, FB) + txtw(FB, in) + (BIG ? 27 : 21) < W) {
      parts(view.foot, 1, BIG ? 7 : 4, y, AT_LEFT, W / 2, FB, INK, PAPER, true);
      txt(FB, in, W - (BIG ? 8 : 5), y, AT_RIGHT, INK);
      return;
    }
  }
#endif
  parts(view.foot, view.foot_n, CX, y, AT_MIDDLE, room(y), view.loud ? FT : FB, INK, PAPER, true);
}

void screen_now(void) {
  NumFont f = NUM_NOW;
  int top = ROUND ? (BIG ? 42 : 30) : BIG ? 32 : 23, line_y = top + f.cap + (BIG ? 18 : 13), n = view.line_n;
  int end = top + f.cap + (n ? (BIG ? 35 : 25) : (BIG ? 13 : 9)) + (view.out ? EDGE + EDGE_ROW * (edges(view.v.level) - 1) - 1 : 0);
  if (!view.value) {
    top = ROUND ? (BIG ? 50 : 34) : BIG ? 40 : 28;
    end = top + (BIG ? 66 : 46);
  }
  bool high = ROUND && !BIG && view.loud == LOUD_WAITS; // a longer line stands where the circle is wider
  int graph_end = ROUND ? (BIG ? 208 : high ? 136 : 143) : H - (BIG ? 27 : 21), foot_y = ROUND ? (BIG ? 222 : high ? 148 : 154) : H - (BIG ? 13 : 10);
  value_ground(end);
  if (view.state == V_WARMING) {
    warming((end + graph_end) / 2 + 4);
  } else {
    graph(GRect(0, end + (BIG ? 8 : 5), W - (BIG ? 24 : 19), graph_end - end - (BIG ? 8 : 5)), g_hours, 0);
  }
#ifndef PBL_PLATFORM_APLITE
  nub(I_PLUS);
  if (ROUND) more(false, true);
#endif
  GColor ink = value_ink(), ground = value_field();
  if (view.value) {
    valrow(CX, top + g_bump, f, &view.v, ink, ground);
    static Part line[PARTS];
    memcpy(line, view.line, sizeof line);
    if (BIG && !view.v.old && view.v.level == 3) { // here there is room for the whole word
      snprintf(line[0].t, sizeof line->t, "%s%s", level_word(3, false), strchr(view.line[0].t, ',') ? "," : "");
    }
    if (n) parts(line, n, CX, line_y, AT_MIDDLE, room(line_y), FT, ink, ground, false);
  } else {
    txt(fitf(state_words(), FH, room(top)), state_words(), CX, top + (BIG ? 8 : 6), AT_MIDDLE, ink);
    txt(FM, state_when(), CX, top + (BIG ? 38 : 28), AT_MIDDLE, ink);
  }
  txt(FB, clock_text(time(NULL)), CX, ROUND ? (BIG ? 24 : 16) : BIG ? 14 : 10, AT_MIDDLE, ink);
  foot(foot_y);
}

#if SK_PROFILES & 2
void screen_graph(void) {
  NumFont f = NUM_SMALL;
  int n = view.line_n, x = BIG ? 8 : 5, top = ROUND ? (BIG ? 28 : 19) : BIG ? 8 : 6;
  int end = top + f.cap + (ROUND && n ? (BIG ? 24 : 17) : ROUND ? (BIG ? 12 : 8) : BIG ? 8 : 6) + (view.out ? EDGE + EDGE_ROW * (edges(view.v.level) - 1) - 1 : 0);
  int beside = 0; // how wide the value with its arrow is
  if (view.value) beside = numw(f, view.v.text) + (view.v.arrow ? f.cap * (BIG ? 80 : 68) / 100 + f.cap / 6 : 0);
  bool below = !ROUND && n && partsw(view.line, n, G14B) > W - 2 * x - beside - 6; // the line has no room beside the value
  int from = end + (ROUND ? 0 : BIG ? 14 : 10) + (BIG ? 8 : 6) + (below ? (BIG ? 6 : 5) : 0), to = ROUND ? (BIG ? 206 : 142) : H - (BIG ? 4 : 3);
  value_ground(end);
  graph(GRect(0, from, W - (BIG ? 22 : 17), to - from), hours(), G_HOURS | (ROUND ? 0 : G_LIMITS) | G_MARKS | G_AMOUNTS);
  nub(I_ZOOM);
  if (ROUND) more(true, true);
  GColor ink = value_ink(), ground = value_field();
  if (!view.value) {
    txt(FT, state_words(), ROUND ? CX : x, top + f.cap / 2, ROUND ? AT_MIDDLE : AT_LEFT, ink);
  } else {
    valrow(ROUND ? CX : x + beside / 2, top, f, &view.v, ink, ground);
    if (ROUND && n) {
      int y = top + f.cap + (BIG ? 13 : 9);
      parts(view.line, n, CX, y, AT_MIDDLE, room(top + f.cap / 2) - 8, FB, ink, ground, false);
    } else if (below) {
      parts(view.line, n, W - x, end + (BIG ? 11 : 9), AT_RIGHT, W * 2 / 3, FB, INK, PAPER, false);
    } else if (n) {
      parts(view.line, n, W - x, top + f.cap / 2, AT_RIGHT, W - 2 * x - beside - 6, FT, ink, ground, false);
    } else if (!ROUND) {
      txt(FB, clock_text(time(NULL)), W - x, top + f.cap / 2, AT_RIGHT, ink);
    }
  }
  const char *h = with_n("%d h", hours());
  if (ROUND) {
    txt(FT, h, CX, BIG ? 224 : 156, AT_MIDDLE, INK);
  } else {
    txt(FB, h, x, end + (BIG ? 11 : 9), AT_LEFT, INK);
  }
}

// ---- the numbers of a period
static const SkRep *rep(void) {
  const SkRep *r = &view.p->rep[st.period];
  return st.period < view.p->rep_n && r->on ? r : NULL;
}
static const char *period(void) {
  static const uint8_t days[] = {1, 7, 14, 30};
  int d = rep() ? rep()->d : days[st.period & 3];
  return d == 1 ? "24 h" : with_n(T(D_DAYS), d); // the last day, as the phone counts it: not since midnight
}
#define MET(bit) (rep()->ok >> (bit) & 1)
#define GREEN COLR(0x00AA55, INK)
static void goal(int x, int y, bool met) { icon(met ? I_CHECK : I_CROSS, x, y, BIG ? 14 : 12, met ? GREEN : COLR(0xFF5500, INK), PAPER); }
static int share(int from, int to) { // whole percents of the bands
  int m = 0;
  for (int i = from; i <= to && i < rep()->b_n; i++) m += rep()->b[i];
  return (m + 5) / 10;
}
static void percent(NumFont f, int n, int x, int y) {
  NumFont small = NUM_SMALL;
  const char *s = with_n("%d", n);
  int w = numw(f, s);
  num(f, s, x, y, INK, AT_LEFT);
  num(small, "%", x + w + 1, y + f.cap - small.cap, INK, AT_LEFT);
}

static void part_of_ring(GRect r, int thick, int from, int to, GColor c) { // tenths of a percent, 0 = the bottom
  if (to - from < 12) return;
  graphics_context_set_fill_color(kit.g, c);
  int32_t a = TRIG_MAX_ANGLE * (from + 6) / 1000 + TRIG_MAX_ANGLE / 2, b = TRIG_MAX_ANGLE * (to - 6) / 1000 + TRIG_MAX_ANGLE / 2;
  graphics_fill_radial(kit.g, r, GOvalScaleModeFitCircle, thick, a, b);
}

static SCREEN range_picture(int above, int in, int below) {
  GColor orange = COLR(0xFFAA00, GColorLightGray), red = COLR(0xFF0000, INK);
  if (ROUND) {
    int m = BIG ? 7 : 5, thick = BIG ? 24 : 16;
    GRect r = GRect(m, m, W - 2 * m, H - 2 * m);
    part_of_ring(r, thick, 0, in * 10, GREEN);
    part_of_ring(r, thick, in * 10, (in + above) * 10, orange);
    part_of_ring(r, thick, 1000 - below * 10, 1000, red);
    return;
  }
  int x = BIG ? 10 : 7, w = BIG ? 34 : 24, y = BIG ? 36 : 26, h = H - y - (BIG ? 10 : 7), ha = h * above / 100, hb = below ? h * below / 100 : 0;
  if (hb && hb < 6) hb = 6;
  rect(x, y, w, ha, 0, orange);
  rect(x, y + ha + 2, w, h - ha - hb - 4, 0, PBL_IF_COLOR_ELSE(GREEN, PAPER));
  rect(x, y + h - hb, w, hb, 0, red);
#ifndef PBL_COLOR
  graphics_context_set_stroke_color(kit.g, INK);
  graphics_context_set_stroke_width(kit.g, 1);
  graphics_draw_rect(kit.g, GRect(x, y, w, ha));
  graphics_draw_rect(kit.g, GRect(x, y + ha + 2, w, h - ha - hb - 4));
#endif
}

static void centred(int font, const char *s, int y, bool met) {
  txt(font, s, CX - 8, y, AT_MIDDLE, INK);
  goal(CX - 8 + txtw(font, s) / 2 + (BIG ? 13 : 9), y, met);
}

void screen_range(void) {
  const SkRep *r = rep();
  nub(I_CAL);
  if (!r) {
    txt(FT, period(), CX, CY - (BIG ? 24 : 18), AT_MIDDLE, INK);
    txt(FT, T(NO_READINGS), CX, CY + (BIG ? 4 : 3), AT_MIDDLE, INK);
    return;
  }
  int above = share(4, 5), below = share(0, 1), in = 100 - above - below;
  range_picture(above, in, below);
  if (ROUND) {
    NumFont f = NUM_BIG, sign = NUM_SMALL;
    if (BIG) {
      percent(f, in, CX - (numw(f, with_n("%d", in)) + numw(sign, "%")) / 2, 72);
    } else {
      num(NUM_MID, with_n("%d%%", in), CX, 52, INK, AT_MIDDLE);
    }
    txt(FB, period(), CX, BIG ? 52 : 36, AT_MIDDLE, SOFT);
    centred(FT, T(IN_RANGE), BIG ? 131 : 91, MET(2));
    centred(FB, with_n(T(D_ABOVE), above), BIG ? 160 : 112, MET(1));
    centred(FB, with_n(T(D_BELOW), below), BIG ? 184 : 128, MET(3));
    return;
  }
  int top = BIG ? 36 : 26, h = H - top - (BIG ? 10 : 7), ha = h * above / 100, x = BIG ? 56 : 40, y = top + ha / 2, least = top + (BIG ? 12 : 8);
  if (y < least) y = least;
  txt(FT, period(), BIG ? 10 : 7, BIG ? 17 : 12, AT_LEFT, INK);
  const char *s = with_n("%d%%", above);
  int w;
#if PBL_DISPLAY_WIDTH >= 200
  w = numw(N_A28, s);
  num(N_A28, s, x, y - N_A28.cap / 2, INK, AT_LEFT);
#else // our numbers have no size so small
  w = txtw(G24B, s);
  txt(G24B, s, x, y, AT_LEFT, INK);
#endif
  goal(x + w + 14, y, MET(1));
  txt(FR, T(ABOVE_RANGE), x, y + (BIG ? 23 : 16), AT_LEFT, INK);
  NumFont f = NUM_BIG;
  int middle = top + ha + (h - ha) * 42 / 100, after = y + (BIG ? 34 : 26) + f.cap / 2; // never into what stands above it
  if (middle < after) middle = after;
  percent(f, in, x - 1, middle - f.cap / 2);
  middle += f.cap / 2 + (BIG ? 16 : 12);
  txt(FT, T(IN_RANGE_SMALL), x, middle, AT_LEFT, INK);
  goal(x + txtw(FT, T(IN_RANGE_SMALL)) + (BIG ? 14 : 11), middle, MET(2));
  y = H - (BIG ? 18 : 13);
  s = with_n("%d%%", below);
  txt(FT, s, x, y, AT_LEFT, INK);
  x += txtw(FT, s) + 6;
  txt(FR, T(BELOW_RANGE), x, y + 1, AT_LEFT, INK);
  goal(x + txtw(FR, T(BELOW_RANGE)) + (BIG ? 13 : 9), y, MET(3));
}

static const char *number(int i) { // 0 average, 1 GMI, 2 variability
  static char b[SK_WORD];
  if (!i) {
    sk_text(b, rep()->avg, view.p->unit);
  } else {
    int32_t tenths = ((i == 1 ? rep()->gmi : rep()->cv) + 50) / 100;
    if (i == 1) {
      snprintf(b, sizeof b, "%d.%d%%", (int)(tenths / 10), (int)(tenths % 10));
    } else {
      snprintf(b, sizeof b, "%d%%", (int)((tenths + 5) / 10));
    }
  }
  return decimals(b);
}

void screen_averages(void) {
  static const uint8_t names[] = {SK_W_AVERAGE_GLUCOSE, SK_W_GMI, SK_W_VARIABILITY};
  nub(I_CAL);
  if (ROUND) more(true, false);
  if (!rep()) {
    screen_range();
    return;
  }
  NumFont small = NUM_SMALL;
  if (ROUND) {
    NumFont f = NUM_BIG;
    int top = BIG ? 54 : 36, x = W * 21 / 100, y = BIG ? 152 : 104;
    rect(CX - W * 30 / 100, BIG ? 138 : 96, W * 60 / 100, 2, 0, FAINT);
    num(f, number(0), CX - 6, top, INK, AT_MIDDLE);
    goal(CX - 6 + numw(f, number(0)) / 2 + 13, top + f.cap / 2, MET(5));
    num(small, number(1), CX - x, y, INK, AT_MIDDLE);
    num(small, number(2), CX + x, y, INK, AT_MIDDLE);
    y += BIG ? 42 : 32;
    txt(FB, period(), CX, BIG ? 32 : 22, AT_MIDDLE, SOFT);
    txt(FT, T(AVERAGE_GLUCOSE), CX, top + f.cap + (BIG ? 18 : 13), AT_MIDDLE, INK);
    txt(FB, T(GMI), CX - x + 4, y, AT_MIDDLE, INK);
    txt(FB, T(VARIABILITY), CX + x - 6, y, AT_MIDDLE, INK);
    return;
  }
  int x = BIG ? 10 : 7, top = BIG ? 38 : 27, h = (H - top) / 3;
  txt(FT, period(), x, BIG ? 17 : 12, AT_LEFT, INK);
  for (int i = 0; i < 3; i++) {
    int y = top + i * h;
    rect(x, y, W - 2 * x, 1, 0, FAINT);
    num(small, number(i), x, y + (BIG ? 27 : 18), INK, AT_LEFT);
    goal(x + numw(small, number(i)) + (BIG ? 18 : 13), y + (BIG ? 27 : 18) + small.cap / 2, MET(5 + i));
    txt(FR, sk_word(names[i]), x, y + (BIG ? 13 : 9), AT_LEFT, INK);
  }
}
#endif

// ---- nothing to show, or not all of it
#ifdef PBL_PLATFORM_APLITE
#define SOLID GCompOpAssign // its software knows no transparency
#else
#define SOLID GCompOpSet
#endif

static SCREEN logo(int x, int y) {
  GBitmap *b = gbitmap_create_with_resource(RESOURCE_ID_SETUP_ICON);
  if (!b) return;
  GRect r = gbitmap_get_bounds(b);
  r.origin = GPoint(x - r.size.w / 2, y + 32 - r.size.h / 2);
  graphics_context_set_compositing_mode(kit.g, SOLID);
  graphics_draw_bitmap_in_rect(kit.g, b, r);
  gbitmap_destroy(b);
}

void screen_page(void) {
  int w = W - (ROUND ? W * 26 / 100 : BIG ? 46 : 36), y = ROUND ? (BIG ? 26 : 18) : BIG ? 14 : 8, font = BIG ? G28B : G18B;
  const char *title, *text;
  if (view.other) {
    bool app = sk_update(view.p->v) == SK_UPDATE_APP;
    title = app ? T(UPDATE_THIS_APP) : T(UPDATE_SUKRARA_ON_YOUR_PHONE);
    text = app ? T(SUKRARA_ON_YOUR_PHONE_IS_NEWER) : T(THIS_APP_IS_NEWER);
#ifdef PBL_PLATFORM_APLITE
    NumFont f = NUM_BIG;
#else
    NumFont f = NUM_MID;
#endif
    int end = f.cap + (BIG ? 28 : 18) + (ROUND ? y - 8 : 0);
    value_ground(end + (view.out ? EDGE : 0));
    if (view.value) valrow(CX, ROUND ? y + 2 : (end - f.cap) / 2, f, &view.v, value_ink(), value_field());
    y = end + (ROUND ? 18 : 14) + (view.out ? EDGE / 2 : 0);
    if (!ROUND) font = FH;
  } else {
    bool waits = view.state == V_WAITING;
    title = waits ? T(WAITING_FOR_YOUR_PHONE) : T(NO_SENSOR_YET);
    text = waits ? T(SUKRARA_FOR_ANDROID_SENDS_YOUR_GLUCOSE_HERE) : T(SET_UP_SUKRARA_ON_YOUR_PHONE);
    logo(CX, y);
    y += 64 + (BIG ? 22 : 10);
  }
#ifndef PBL_PLATFORM_APLITE
  if (st_waits()) text = view.foot[0].t; // what waits comes before how to set it up; Select opens the list
  nub(view.other || st_waits() ? I_PLUS : view.state == V_WAITING ? I_QR : I_RETRY);
#endif
  y = para(font, title, CX, y, w, AT_MIDDLE, INK) + (BIG ? 6 : 4);
  para(FR, text, CX, y, w, AT_MIDDLE, INK);
}

#if SK_PROFILES & 2
// https://sukrara.mauri.app/pebble/ (qr.h): dark on light also at night, or a phone doesn't read it
#include "qr.h"
void screen_qr(void) {
  int m = BIG ? 5 : 4, n = QR_N * m, x = CX - n / 2, y = ROUND ? CY - n / 2 - (BIG ? 8 : 6) : (H - n) / 2 - (BIG ? 14 : 10);
  rect(0, 0, W, H, 0, GColorWhite);
  for (int a = 0; a < QR_N; a++) {
    for (int b = 0; b < QR_N; b++) {
      if (s_code[a] >> b & 1) rect(x + b * m, y + a * m, m, m, 0, GColorBlack);
    }
  }
  txt(FB, "sukrara.mauri.app", CX, y + n + (BIG ? 16 : 13), AT_MIDDLE, GColorBlack);
}
#endif
