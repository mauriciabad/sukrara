// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#include "pb_kit.h"

Kit kit;

void kit_begin(GContext *g, GSize size, int free, bool night) {
  kit = (Kit){.g = g, .w = size.w, .h = size.h, .free = free, .night = night};
  graphics_context_set_antialiased(g, true);
}

int chord(int y) {
  if (!ROUND) return W / 2;
  int r = W / 2, d = y - r, q = r * r - d * d, s = 0;
  if (q <= 0) return 0;
  while ((s + 1) * (s + 1) <= q) s++;
  return s;
}

int across(int y) { return 2 * chord(y + (BIG ? 6 : 4)); }

// ---- colours ----

// Each a step of its own on the watch's real screen, for eyes that can't tell red from green too (SPEC §8)
GColor field(int level) {
#ifdef PBL_COLOR
  static const uint8_t c[] = {GColorDarkCandyAppleRedARGB8, GColorSunsetOrangeARGB8, 0, GColorYellowARGB8, GColorChromeYellowARGB8, GColorShockingPinkARGB8};
  if (level) return (GColor){.argb = c[level + 2]};
  return kit.night ? GColorBlack : GColorMintGreen; // a dark green at night would be a very low's red to such eyes
#else
  return level ? INK : PAPER;
#endif
}

GColor field_ink(int level) {
  if (!level) return INK;
  return PBL_IF_COLOR_ELSE(level == -2 ? GColorWhite : GColorBlack, PAPER);
}

// ---- the shape of a range ----

int edges(int level) { return level < 0 ? -level : level; }

int edge(int level, int x) {
  if (!level) return 0;
  if (level > 0) {
    int p = BIG ? 20 : 14, m = x % p;
    if (m > p / 2) m = p - m;
    return EDGE * m / (p / 2);
  }
  int p = BIG ? 28 : 20, a = BIG ? 4 : 3;
  return a + 1 + sin_lookup(TRIG_MAX_ANGLE * (x % p) / p) * a / TRIG_MAX_RATIO;
}

void field_down(int y, int level, GColor colour, GColor ink, GColor crest, int bottom) {
  for (int x = 0, n = edges(level); x < W; x++) {
    int t = y - edge(level, x);
    rect(x, t, 1, bottom - t, 0, colour);
    if (n) rect(x, t - 1, 1, BIG ? 3 : 2, 0, crest);
    for (int k = 1; k < n; k++) rect(x, t + k * EDGE_ROW + (BIG ? 1 : 0), 1, 2, 0, ink);
  }
}

void field_up(int y, int level, GColor colour, GColor ink) {
  for (int x = 0, n = edges(level); x < W; x++) {
    int t = y - edge(level, x);
    rect(x, 0, 1, t, 0, colour);
    for (int k = 1; k < n; k++) rect(x, t - k * EDGE_ROW - 1, 1, 2, 0, ink);
  }
}

// ---- shapes ----

void rect(int x, int y, int w, int h, int r, GColor c) {
  graphics_context_set_fill_color(kit.g, c);
  graphics_fill_rect(kit.g, GRect(x, y, w, h), r, r ? GCornersAll : GCornerNone);
}

void disc(int x, int y, int r, GColor c) {
  graphics_context_set_fill_color(kit.g, c);
  graphics_fill_circle(kit.g, GPoint(x, y), r);
}

static void stroke_with(int stroke, GColor c) {
  graphics_context_set_stroke_color(kit.g, c);
  graphics_context_set_stroke_width(kit.g, stroke);
}

void ring(int x, int y, int r, int stroke, GColor c) {
  stroke_with(stroke, c);
  graphics_draw_circle(kit.g, GPoint(x, y), r);
}

void line(int x0, int y0, int x1, int y1, int stroke, GColor c) {
  stroke_with(stroke, c);
  graphics_draw_line(kit.g, GPoint(x0, y0), GPoint(x1, y1));
}

void poly(const GPoint *p, int n, GColor c) {
  GPath path = {.num_points = n, .points = (GPoint *)p};
  graphics_context_set_fill_color(kit.g, c);
  gpath_draw_filled(kit.g, &path);
}

void poly_line(const GPoint *p, int n, int stroke, GColor c) {
  GPath path = {.num_points = n, .points = (GPoint *)p};
  stroke_with(stroke, c);
  gpath_draw_outline(kit.g, &path);
}

// ---- texts ----

static const char *const GOTHIC[] = {FONT_KEY_GOTHIC_14, FONT_KEY_GOTHIC_14_BOLD, FONT_KEY_GOTHIC_18, FONT_KEY_GOTHIC_18_BOLD,
                                     FONT_KEY_GOTHIC_24, FONT_KEY_GOTHIC_24_BOLD, FONT_KEY_GOTHIC_28, FONT_KEY_GOTHIC_28_BOLD};
static const int8_t MIDDLE[] = {10, 10, 12, 12, 17, 17, 19, 19}; // from the box's top to the middle of the capitals
static const int8_t THIRD[] = {4, 4, 6, 6, 8, 8, 9, 9};          // half a capital's height

static GFont gothic(int font) { return fonts_get_system_font(GOTHIC[font]); }

static GTextAlignment aligned(int at) {
  return at == AT_LEFT ? GTextAlignmentLeft : at == AT_MIDDLE ? GTextAlignmentCenter : GTextAlignmentRight;
}

int txtw(int font, const char *s) {
  return graphics_text_layout_get_content_size(s, gothic(font), GRect(0, 0, 600, 60), GTextOverflowModeFill, GTextAlignmentLeft).w;
}

int fitf(const char *s, int font, int w) {
  while (font > G14B && txtw(font, s) > w) font -= 2;
  return font == G14B && txtw(font, s) > w ? G14 : font;
}

void txt(int font, const char *s, int x, int y, int at, GColor c) {
  int w = txtw(font, s) + 6;
  graphics_context_set_text_color(kit.g, c);
  graphics_draw_text(kit.g, s, gothic(font), GRect(at == AT_LEFT ? x : at == AT_MIDDLE ? x - w / 2 : x - w, y - MIDDLE[font], w, 40),
                     GTextOverflowModeFill, aligned(at), NULL);
}

int para(int font, const char *s, int x, int top, int w, int at, GColor c) {
  GRect r = GRect(at == AT_LEFT ? x : x - w / 2, top - (MIDDLE[font] - THIRD[font]), w, 160);
  graphics_context_set_text_color(kit.g, c);
  graphics_draw_text(kit.g, s, gothic(font), r, GTextOverflowModeWordWrap, aligned(at), NULL);
  return top + graphics_text_layout_get_content_size(s, gothic(font), r, GTextOverflowModeWordWrap, aligned(at)).h;
}

// ---- numbers ----

// The four sizes used last stay loaded: a screen has no more
static GFont number_font(uint32_t resource) {
  static struct {
    uint32_t resource;
    GFont font;
  } kept[4];
  static int next;
  for (int i = 0; i < 4; i++) {
    if (kept[i].font && kept[i].resource == resource) return kept[i].font;
  }
  int i = next++ % 4;
  if (kept[i].font) fonts_unload_custom_font(kept[i].font);
  kept[i].resource = resource;
  return kept[i].font = fonts_load_custom_font(resource_get_handle(resource));
}

int numw(NumFont f, const char *s) {
  return graphics_text_layout_get_content_size(s, number_font(f.resource), GRect(0, 0, 600, 200), GTextOverflowModeFill, GTextAlignmentLeft).w;
}

void num(NumFont f, const char *s, int x, int y, GColor c, int at) {
  int w = numw(f, s) + 6;
  graphics_context_set_text_color(kit.g, c);
  graphics_draw_text(kit.g, s, number_font(f.resource), GRect(at == AT_LEFT ? x : at == AT_MIDDLE ? x - w / 2 : x - w, y - (f.ascent - f.cap), w, 200),
                     GTextOverflowModeFill, aligned(at), NULL);
}

// ---- arrows and lines ----

static GPoint turned(int x, int y, int cx, int cy, int deg) {
  int32_t a = DEG_TO_TRIGANGLE(((-deg) % 360 + 360) % 360), s = sin_lookup(a), k = cos_lookup(a);
  return GPoint(cx + (x * k - y * s) / TRIG_MAX_RATIO, cy + (x * s + y * k) / TRIG_MAX_RATIO);
}

void arrow(int x, int y, int len, int deg, GColor c) {
  int h = len / 2, t = len >= 34 ? 4 : len >= 20 ? 3 : 2, d = len * 40 / 100;
  const int8_t q[7][2] = {{-h, -t}, {h - d, -t}, {h - d, -d}, {h, 0}, {h - d, d}, {h - d, t}, {-h, t}};
  GPoint p[7];
  for (int i = 0; i < 7; i++) p[i] = turned(q[i][0], q[i][1], x, y, deg);
  poly(p, 7, c);
}

void strike(int x, int y, int w, int thick, GColor c, GColor ground) {
  rect(x, y - thick / 2 - 2, w, thick + 4, 0, ground);
  rect(x, y - thick / 2, w, thick, 0, c);
}

// ---- treatments ----

GColor kcol(int kind) {
#ifdef PBL_COLOR
  if (kit.night) return kfill(kind);
  return kind == RAPID ? GColorBlueMoon : kind == CARBS ? GColorOrange : GColorIndigo;
#else
  return INK;
#endif
}

GColor kfill(int kind) {
  return PBL_IF_COLOR_ELSE(kind == RAPID ? GColorPictonBlue : kind == CARBS ? GColorRajah : GColorBabyBlueEyes, INK);
}

GColor kink(int kind) { return PBL_IF_COLOR_ELSE(GColorBlack, PAPER); }

void markc(int kind, int x, int y, int s, GColor c) {
  int h = s / 2;
  if (kind == CARBS) {
    disc(x, y, h - (s > 14), c);
    return;
  }
  GPoint p[3] = {{x - h, y - h * 85 / 100}, {x + h, y - h * 85 / 100}, {x, y + h}};
  if (kind == RAPID) {
    poly(p, 3, c);
    return;
  }
  p[0].x++;
  p[1].x--;
  p[0].y++;
  p[1].y++;
  p[2].y--;
  poly_line(p, 3, s > 14 ? 3 : 2, c);
}

void mark(int kind, int x, int y, int s) { markc(kind, x, y, s, kcol(kind)); }

void mark_edge(int kind, int x, int y, int s, GColor c) {
  int h = s / 2, top = y - h * 85 / 100;
  if (kind == CARBS) {
    disc(x, y, h - (s > 14) + 2, c);
    return;
  }
  // the triangle with a line of 5 px along it, whose corners are round: 2 px everywhere, past the tips too
  GPoint p[3] = {{x - h, top}, {x + h, top}, {x, y + h}};
  poly(p, 3, c);
  poly_line(p, 3, 5, c);
}

// ---- icons ----
// Each kind of them a function of its own, so that its points are on the stack only while it is drawn

#define PART static __attribute__((noinline)) void

PART triangle(int x0, int y0, int x1, int y1, int x2, int y2, GColor c) {
  const GPoint p[3] = {{x0, y0}, {x1, y1}, {x2, y2}};
  poly(p, 3, c);
}

PART bell(int x, int y, int s, GColor c) {
  int h = s / 2, r = s * 29 / 100, low = y + s * 27 / 100, k = s / 8 + 1;
  disc(x, y - h + r + 1, r, c);
  const GPoint p[6] = {{x - r, y - h + r + 1}, {x + r, y - h + r + 1}, {x + r + 1, y + s * 10 / 100}, {x + h - 1, low}, {x - h + 1, low}, {x - r - 1, y + s * 10 / 100}};
  poly(p, 6, c);
  rect(x - h + 1, low - 1, 2 * h - 1, s / 12 + 1, 0, c);
  rect(x - k, y + h - k + 1, 2 * k + 1, k, 0, c);
}

// a line from corner to corner with a gap around it: crossed out
PART crossed(int x, int y, int h, GColor c, GColor ground) {
  line(x - h + 1, y - h + 2, x + h - 1, y + h - 2, 5, ground);
  line(x - h + 1, y - h + 2, x + h - 1, y + h - 2, 2, c);
}

PART arc(int x, int y, int r, int from, int to, int stroke, GColor c) {
  stroke_with(stroke, c);
  graphics_draw_arc(kit.g, GRect(x - r, y - r, 2 * r, 2 * r), GOvalScaleModeFitCircle, DEG_TO_TRIGANGLE(from), DEG_TO_TRIGANGLE(to));
}

PART phone(int x, int y, int h, GColor c) {
  stroke_with(2, c);
  graphics_draw_round_rect(kit.g, GRect(x - h * 6 / 10, y - h, h * 12 / 10 + 1, 2 * h), 2);
  rect(x - 2, y + h - 5, 4, 2, 0, c);
}

PART qr(int x, int y, int h, GColor c, GColor ground) {
  for (int a = 0; a < 3; a++) {
    int qx = x + (a == 1 ? 2 : -h + 1), qy = y + (a == 2 ? 2 : -h + 1), q = h - 2;
    rect(qx, qy, q, q, 0, c);
    rect(qx + 2, qy + 2, q - 4, q - 4, 0, ground);
  }
  rect(x + 3, y + 3, 3, 3, 0, c);
  rect(x + h - 4, y + h - 4, 3, 3, 0, c);
}

PART calendar(int x, int y, int h, GColor c, GColor ground) {
  rect(x - h, y - h + 1, 2 * h, 2 * h - 1, 2, c);
  rect(x - h + 2, y - h + 5, 2 * h - 4, 2 * h - 8 + (h < 7), 0, ground);
  if (h < 7) {
    rect(x, y + 1, 2, 2, 0, c);
    return;
  }
  for (int i = 0; i < 5; i++) rect(x - h + 3 + i % 3 * (2 * h - 4) / 3, y - h + 6 + i / 3 * (h - 3), 2, 2, 0, c);
}

PART drop(int x, int y, int s, bool hollow, GColor c, GColor ground) {
  int h = s / 2, r = s * 32 / 100, b = y + h - r;
  for (int k = 0; k < (hollow ? 2 : 1); k++) {
    int q = r - k * 2;
    triangle(x, y - h - 2 + k * 5, x - q, b - 1, x + q, b - 1, k ? ground : c);
    disc(x, b, q, k ? ground : c);
  }
}

PART clock_(int x, int y, int h, int stroke, GColor c) {
  ring(x, y, h - 1, stroke, c);
  line(x, y, x, y - h / 2, stroke, c);
  line(x, y, x + h * 4 / 10, y, stroke, c);
}

PART check(int x, int y, int h, int stroke, GColor c) {
  line(x - h + 2, y + 1, x - h / 4, y + h - 3, stroke, c);
  line(x - h / 4, y + h - 3, x + h - 1, y - h + 3, stroke, c);
}

PART cross(int x, int y, int h, int stroke, GColor c) {
  line(x - h + 3, y - h + 3, x + h - 3, y + h - 3, stroke, c);
  line(x - h + 3, y + h - 3, x + h - 3, y - h + 3, stroke, c);
}

void line_icon(int i, int x, int y, int s, GColor c, GColor ground) {
  int h = s / 2;
  if (i == I_BELL || i == I_OFF) {
    bell(x, y, s, c);
    if (i == I_OFF) crossed(x, y, h, c, ground);
  } else if (i == I_STATE) {
    rect(x - h + 2, y - h + 2, 2 * h - 4, 2 * h - 4, 1, c);
  } else {
    drop(x, y, s, i == I_DROPOLD, c, ground);
  }
}

void icon(int i, int x, int y, int s, GColor c, GColor ground) {
  int h = s / 2, w = s >= 20 ? 4 : s >= 13 ? 3 : 2, dot = 2 + (s > 18), d = i == I_DOWN ? 1 : -1;
  switch (i) {
    case I_PLUS:
      rect(x - w / 2, y - h + 1, w, 2 * h - 2, 0, c);
      // fall through
    case I_MINUS:
      rect(x - h + 1, y - w / 2, 2 * h - 2, w, 0, c);
      break;
    case I_CHECK:
      check(x, y, h, w, c);
      break;
    case I_CROSS:
      cross(x, y, h, w, c);
      break;
    case I_UNDO:
      arc(x, y + 1, h - 2, -50, 200, 3, c);
      triangle(x - h - 1, y - 1, x - h + 1, y - h - 1, x, y - h / 2 + 1, c);
      break;
    case I_RETRY:
      arc(x, y, h - 2, 60, 350, 3, c);
      triangle(x + h + 1, y - 2, x + h, y - h - 1, x + 1, y - h / 2 + 1, c);
      break;
    case I_LESS:
      if (s < 18) {
        bell(x, y, s, c);
        break;
      }
      bell(x - s / 6, y, s * 8 / 10, c);
      for (int k = -1; k <= 1; k++) disc(x + h - 3, y - k * (h - 6), 2, c);
      break;
    case I_MORE:
      for (int k = -1; k <= 1; k++) disc(x + k * (h - 3), y, dot, c);
      break;
    case I_ZOOM:
      ring(x - 2, y - 2, h - 3, 3, c);
      line(x + h / 2 - 1, y + h / 2 - 1, x + h - 1, y + h - 1, 3, c);
      break;
    case I_PHONE:
    case I_NOPHONE:
      phone(x, y, h, c);
      if (i == I_NOPHONE) crossed(x, y, h, c, ground);
      break;
    case I_QR:
      qr(x, y, h, c, ground);
      break;
    case I_CLOCK:
      clock_(x, y, h, s >= 18 ? 3 : 2, c);
      break;
    case I_CAL:
      calendar(x, y, h, c, ground);
      break;
    case I_TIR:
      arc(x, y, h - 1, 0, 281, s >= 14 ? 3 : 2, c);
      break;
    case I_DOWN:
    case I_UP:
      triangle(x - h, y - d * h / 2, x + h, y - d * h / 2, x, y + d * h / 2, c);
      break;
    default:
      line_icon(i, x, y, s, c, ground);
  }
}
