// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// The line under the glucose finds its room on every watch, in both languages, whatever it has to say (shared/pb_line.c,
// contracts/watchface/pebble/SPEC.md §5): nothing passes the edge, and what it says first stays whole. The screens' tests
// (screens/) draw some of these lines; here it is all of them.
#include <pebble.h>
#include <stdio.h>

// what the drawing kit takes from Pebble, for a screen that the test chooses
typedef struct GContext GContext;
typedef struct {
  uint8_t argb;
} GColor;
typedef struct {
  int16_t x, y;
} GPoint;
typedef struct {
  int16_t w, h;
} GSize;
#define GPoint(x, y) ((GPoint){x, y})
#define TRIG_MAX_ANGLE 0x10000
#define TRIG_MAX_RATIO 0xffff
#define DEG_TO_TRIGANGLE(a) ((a)*TRIG_MAX_ANGLE / 360)
static int32_t sin_lookup(int32_t a) { return 0; }
static int32_t cos_lookup(int32_t a) { return TRIG_MAX_RATIO; }
static bool s_round;
#define PBL_DISPLAY_WIDTH kit.w
#define PBL_IF_ROUND_ELSE(a, b) (s_round ? (a) : (b))
#define PBL_IF_COLOR_ELSE(a, b) (a)
#define GColorBlack ((GColor){0xC0})
#define GColorWhite ((GColor){0xFF})
#define GColorFromHEX(hex) ((GColor){(uint8_t)(hex)})

// the value's own drawing, which is no line
typedef void *GFont;
#define graphics_context_set_text_color(g, c) (void)(c)
#define graphics_draw_text(...) (void)0

#include "../shared/pb_line.c"
#include "../faces/face.c"
#include "sk_words.h"
#include "watch.h"

Kit kit;
GFont number_font(uint32_t resource) { return NULL; }
void rect(int x, int y, int w, int h, int r, GColor c) {}
void ring(int x, int y, int r, int stroke, GColor c) {}
void arrow(int x, int y, int len, int deg, GColor c) {}
void strike(int x, int y, int w, int thick, GColor c, GColor ground) {}
void num(NumFont f, const char *s, int x, int y, GColor c, int at) {}
int numw(NumFont f, const char *s) { return 0; }
GColor kcol(int kind) { return GColorBlack; }

// what was drawn: where it begins and ends
static int s_from, s_to;
static void drawn(int from, int to) {
  if (from < s_from) s_from = from;
  if (to > s_to) s_to = to;
}
void markc(int kind, int x, int y, int s, GColor c) { drawn(x - s / 2, x + s / 2); }
void line_icon(int i, int x, int y, int s, GColor c, GColor ground) { drawn(x - s / 2, x + s / 2); }
void icon(int i, int x, int y, int s, GColor c, GColor ground) { drawn(x - s / 2, x + s / 2); }
void txt(int font, const char *s, int x, int y, int at, GColor c) { drawn(x, x + txtw(font, s)); }

// how far each letter of Gothic leads, from Pebble's own font files: space to ~, then these
#define OTHERS "áéíñóú"
int txtw(int font, const char *s) {
  static const uint8_t wide[][101] = {
    { // G14
      3, 3, 5, 7, 7, 11, 8, 3, 5, 5, 7, 7, 3, 5, 3, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 3, 3, 6, 7, 6, 5, 10, 7, 7, 7, 7, 6, 5, 7, 7, 3, 4,
      6, 5, 9, 7, 7, 7, 7, 7, 7, 5, 7, 7, 11, 7, 7, 6, 4, 6, 4, 7, 6, 5, 6, 6, 6, 6, 6, 4, 6, 6, 3, 3, 6, 3, 9, 6, 6, 6, 6, 4, 6, 4, 6, 7,
      9, 6, 7, 5, 4, 3, 4, 7, 6, 6, 3, 6, 6, 6},
    { // G14B
      3, 4, 7, 9, 8, 12, 9, 4, 6, 6, 7, 8, 3, 5, 4, 7, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 4, 4, 5, 8, 5, 7, 10, 8, 8, 8, 8, 7, 7, 8, 8, 4, 6,
      8, 7, 10, 8, 8, 8, 8, 8, 8, 8, 8, 8, 12, 8, 8, 7, 5, 7, 5, 7, 8, 5, 7, 7, 7, 7, 7, 6, 7, 7, 4, 3, 7, 4, 10, 7, 7, 7, 7, 6, 7, 6, 7,
      8, 10, 7, 8, 6, 5, 4, 6, 8, 7, 7, 4, 7, 7, 7},
    { // G18
      3, 3, 5, 7, 7, 12, 9, 3, 5, 5, 7, 9, 3, 6, 3, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 3, 3, 7, 9, 7, 7, 11, 9, 8, 8, 8, 7, 7, 8, 8, 3, 5,
      7, 6, 11, 8, 8, 8, 8, 8, 8, 7, 8, 9, 11, 8, 9, 7, 5, 7, 5, 7, 7, 5, 7, 7, 7, 7, 7, 4, 7, 7, 3, 3, 6, 3, 11, 7, 7, 7, 7, 5, 6, 5, 7,
      7, 11, 7, 7, 6, 6, 3, 6, 7, 7, 7, 3, 7, 7, 7},
    { // G18B
      4, 4, 7, 9, 9, 14, 10, 4, 6, 6, 8, 10, 4, 7, 4, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 4, 4, 8, 10, 8, 8, 12, 9, 9, 9, 9, 8, 8, 9, 9, 4,
      7, 8, 8, 12, 9, 9, 9, 9, 9, 9, 8, 9, 9, 12, 9, 10, 8, 5, 8, 5, 8, 9, 6, 8, 8, 8, 8, 8, 6, 8, 8, 4, 3, 7, 4, 12, 8, 8, 8, 8, 6, 7, 6,
      8, 8, 12, 8, 8, 7, 6, 4, 6, 7, 8, 8, 4, 7, 8, 8},
    { // G24
      4, 3, 6, 11, 9, 14, 10, 3, 6, 6, 11, 11, 4, 6, 4, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9, 4, 4, 8, 11, 8, 7, 15, 8, 9, 9, 9, 7, 7, 9, 9, 3,
      5, 8, 7, 11, 9, 9, 9, 9, 9, 9, 7, 9, 8, 11, 9, 7, 7, 6, 8, 6, 7, 9, 5, 8, 8, 8, 8, 8, 5, 8, 8, 3, 3, 8, 3, 13, 8, 8, 8, 8, 6, 7, 5,
      8, 7, 11, 7, 7, 7, 7, 3, 7, 9, 8, 8, 3, 8, 8, 8},
    { // G24B
      4, 4, 8, 12, 10, 17, 11, 4, 7, 7, 10, 10, 4, 6, 4, 9, 10, 10, 10, 10, 10, 10, 10, 10, 10, 10, 4, 4, 9, 10, 9, 8, 16, 10, 10, 10, 10,
      9, 9, 10, 10, 4, 7, 8, 9, 12, 10, 10, 9, 10, 10, 10, 10, 10, 10, 12, 9, 9, 9, 6, 9, 6, 7, 10, 6, 9, 9, 9, 9, 9, 7, 9, 9, 4, 4, 8, 4,
      14, 9, 9, 9, 9, 6, 7, 7, 9, 9, 12, 9, 9, 8, 7, 4, 7, 9, 9, 9, 4, 9, 9, 9},
  };
  int w = 0;
  for (; *s; s++) {
    if ((uint8_t)*s < 0x80) {
      w += wide[font][*s - 32];
      continue;
    }
    const char *o = OTHERS;
    while (*o && strncmp(o, s, 2)) o += 2;
    if (!*o) {
      printf("  no width for a letter of \"%s\"\n", s);
      exit(1);
    }
    w += wide[font][95 + (o - OTHERS) / 2];
    s++;
  }
  return w;
}

int chord(int y) {
  int r = kit.w / 2, d = y - r, x = 0;
  while (s_round && (x + 1) * (x + 1) <= r * r - d * d) x++;
  return s_round ? x : r;
}

// where each face has its line (hills.c, tilt.c): its middle, in mg/dL and mmol/L, the margins of its room, the arrow before it
static const struct {
  const char *name;
  int w, h, round, y, y2, margins, before, font, plain;
} place[] = {
    {"Hills, small", 144, 168, 0, 158, 158, 12, 0, G18B, G18B},    {"Hills, Time Round", 180, 180, 1, 160, 162, 10, 0, G18B, G18B},
    {"Hills, Time 2", 200, 228, 0, 213, 213, 12, 0, G24B, G18B},   {"Hills, Round 2", 260, 260, 1, 233, 233, 10, 0, G24B, G18B},
    {"Tilt, small", 144, 168, 0, 158, 158, 14, 26, G18B, G18B},    {"Tilt, Time Round", 180, 180, 1, 159, 159, 8, 26, G14B, G14B},
    {"Tilt, Time 2", 200, 228, 0, 215, 215, 20, 34, G24B, G18B},   {"Tilt, Round 2", 260, 260, 1, 229, 229, 8, 34, G24B, G18B},
};

static int s_checks, s_wrong;
static char s_said[120];

static const char *said(const Part *p, int n) {
  s_said[0] = 0;
  for (int i = 0; i < n; i++, p++) {
    if (none(p)) continue;
    if (s_said[0]) strcat(s_said, " ");
    if (p->icon >= 0) strcat(s_said, p->icon == I_BELL ? "[bell]" : p->icon == I_OFF ? "[off]" : "[sign]");
    if (p->mark >= 0) strcat(s_said, "[mark]");
    strcat(s_said, p->t);
  }
  return s_said;
}

// one line in one place, as the faces draw it. [first]: how much of its beginning may never go
static const char *fits(unsigned i, int y, const Part *parts, int n, bool says, int first) {
  static Part p[PARTS];
  memcpy(p, parts, sizeof p);
  kit.w = place[i].w, kit.h = place[i].h, s_round = place[i].round;
  int room = 2 * chord(y + (BIG ? 7 : 5)) - place[i].margins, before = place[i].before;
  if (partsw(p, n, G14B) > room - before) before = 0;
  int most = s_round ? 2 * chord(y + (BIG ? 6 : 4)) : room, font = parts_fit(p, n, says ? place[i].font : place[i].plain, room - before, most - before);
  int x = (kit.w - partsw(p, n, font) - before) / 2;
  s_from = 999, s_to = -999;
  parts_at(p, n, x + before, y, AT_LEFT, font, GColorBlack, GColorWhite, false);
  s_checks++;
  int edge = (kit.w - most) / 2;
  if (x < edge || s_to > kit.w - edge || p->icon != parts->icon || strncmp(p->t, parts->t, first)) {
    s_wrong++;
    printf("  %s, %s: \"%s\", %d to %d of %d to %d\n", place[i].name, watch_language, said(p, n), x, s_to, edge, kit.w - edge);
  }
  return said(p, n);
}

static int32_t s_now = 1794823776;

// the payload of a glucose [v] of [age] minutes, a mute (−1 = none, 0 = all, 1 = lows, 2 = highs) for so many minutes, an alert
static SkPayload of(int v, int age, int mute, int until, int ring) {
  SkPayload p = {.v = SK_VERSION, .p = SK_PROFILE_FACE, .sent = s_now, .bands = {54, 70, 140, 180, 250, 300}};
  int32_t t = s_now - age * 60;
  p.g = (SkG){.on = 1, .t = t, .v = v, .old = t + 301};
  if (mute >= 0) p.st = (SkSt){.k = mute ? SK_ST_PAUSED : SK_ST_MUTED, .side = mute == 2 ? SK_ST_SIDE_HIGH : SK_ST_SIDE_LOW, .until = until < 0 ? SK_NEVER : s_now + until * 60};
  if (ring >= 0) p.ring[0] = (SkRing){.on = 1, .k = ring}, p.ring_n = 1;
  return p;
}

static int lines(Part *parts, const SkPayload *p, bool *says) {
  SkReading r;
  memset(parts, 0, PARTS * sizeof *parts);
  sk_reading(&r, p, 0, s_now);
  int n = status(parts, p, &r, sk_rings(p, &r));
  *says = n;
  return n ? n : since(parts, &r);
}

static void expect(unsigned i, SkPayload p, const char *want) {
  Part parts[PARTS];
  bool says;
  int n = lines(parts, &p, &says);
  const char *got = fits(i, place[i].y2, parts, n, says, 1);
  s_checks++;
  if (!strcmp(got, want)) return;
  s_wrong++;
  printf("  %s: \"%s\", expected \"%s\"\n", place[i].name, got, want);
}

static void is(const char *what, int32_t got, int32_t want) {
  s_checks++;
  if (got == want) return;
  s_wrong++;
  printf("%s: %d, wanted %d\n", what, (int)got, (int)want);
}

int main(void) {
  static const int values[] = {48, 62, 112, 214, 265, 330}, ages[] = {0, 2, 5}, until[] = {-1, 5, 25, 60, 178, 1438};
  Part parts[PARTS];
  bool says;
  for (int es = 0; es < 2; es++) {
    watch_language = es ? "es_ES" : "en_US";
    for (unsigned i = 0; i < sizeof place / sizeof *place; i++) {
      for (int y = place[i].y;; y = place[i].y2) {
        for (unsigned k = 0; k < 6 * 3 * 4 * 6 * 9; k++) {
          int v = values[k % 6], age = ages[k / 6 % 3], mute = k / 18 % 4 - 1, left = until[k / 72 % 6], ring = k / 432 - 1;
          SkPayload p = of(v, age, mute, left, ring);
          if (ring == SK_RING_K_FALLING_FAST || ring == SK_RING_K_RISING_FAST) p.g.band = ring == SK_RING_K_FALLING_FAST ? -3 : 3;
          int n = lines(parts, &p, &says);
          const char *comma = strstr(parts->t, ", ");
          if (n) fits(i, y, parts, n, says, comma ? comma - parts->t : (int)strcspn(parts->t, ","));
        }
        for (unsigned k = 0; k < 3 * 4; k++) { // a treatment, a pump
          static const int amount[] = {500, 4500, 12500}, ago[] = {0, 45, 178, 239};
          SkPayload p = of(112, 0, -1, 0, -1);
          p.last[0] = (SkLast){.on = 1, .t = s_now - ago[k / 3] * 60, .until = SK_NEVER, .items_n = 1};
          p.last[0].items[0] = (SkLastItems){.on = 1, .k = SK_LAST_ITEMS_K_RAPID, .a = amount[k % 3], .t = p.last[0].t, .m = SK_NEVER};
          p.last_n = 1;
          int n = lines(parts, &p, &says); // before the call: in which order C works out its arguments is the compiler's choice
          fits(i, y, parts, n, says, strlen(parts->t) - 1);
          p.pump = (SkPump){.on = 1, .t = s_now - k * 300, .old = s_now - k * 300 + 900, .lost = s_now + 9999, .iob = amount[k % 3] + 50};
          p.pump.m = (SkPumpM){.on = 1, .k = SK_PUMP_M_K_PAUSED, .w = {"Suspendida", 10}, .until = SK_NEVER};
          n = lines(parts, &p, &says);
          fits(i, y, parts, n, says, 4);
        }
        for (int k = 0; k < 2; k++) {
          Part one = {.icon = -1, .mark = -1};
          strcpy(one.t, sk_word(k ? SK_W_UPDATE_THIS_FACE : SK_W_UPDATE_SUKRARA));
          fits(i, y, (Part[PARTS]){one}, 1, true, strlen(one.t));
        }
        if (y == place[i].y2) break;
      }
    }
  }

  // what gives way, one after another
  SkPayload p = of(330, 4, 0, 25, SK_RING_K_EXTREMELY_HIGH);
  expect(2, p, "[bell]Extrem. alta [off]");
  expect(0, p, "[bell]Extrem. alta [off]");
  expect(1, p, "[bell]Extrem. alta [off]");
  p = of(62, 4, 0, 25, -1);
  expect(2, p, "Baja [off]25 min, hace 4 min");
  expect(0, p, "Baja [off] hace 4 min");
  expect(1, p, "Baja [off]");
  p = of(112, 0, 2, 178, -1);
  expect(0, p, "[off]Altas, 2 h 58 min");
  expect(1, p, "[off]Altas");
  watch_language = "en_US";
  p = of(330, 4, 0, 25, SK_RING_K_EXTREMELY_HIGH);
  expect(1, p, "[bell]Extremely high");

  // a value is struck at its very second: the face's own timer is set for it, not for the next minute
  static PbData d;
  static Face f;
  d.any = true;
  d.version = d.payload.v = SK_VERSION;
  d.payload = p;
  d.payload.g.old = SK_NIL;
  int32_t at = face_turns_old(&d, d.payload.g.t), now = at - 1;
  is("there is such a second", at > d.payload.g.t, true);
  face_now(&f, &d, now, false);
  is("a second before", f.value.old, false);
  face_now(&f, &d, at, false);
  is("at it", f.value.old, true);
  is("and no other follows", face_turns_old(&d, at), 0);

  printf("the line on the faces: %d checks, %d wrong\n", s_checks, s_wrong);
  return s_wrong != 0;
}
