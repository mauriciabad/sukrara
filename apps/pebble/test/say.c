// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// What the watch says under the glucose (shared/pb_say.c, contracts/watchface/pebble/SPEC.md §5), in both languages: one state a
// line, in the order of the SPEC. An icon or a mark stands in brackets.
#include "pb_say.h"
#include "watch.h"

#include <stdio.h>

#define NOW 1794823776

static int s_checks, s_wrong;

static void check(const char *what, const char *got, const char *want) {
  s_checks++;
  if (!strcmp(got, want)) return;
  s_wrong++;
  printf("  %s: \"%s\", expected \"%s\"\n", what, got, want);
}

static const char *joined(const Part *p, int n) {
  static char b[200];
  static const char *const icon[] = {[I_BELL] = "bell", [I_OFF] = "off", [I_DROP] = "drop", [I_DROPOLD] = "old drop", [I_STATE] = "state"};
  static const char *const mark[] = {"rapid", "long", "carbs"};
  b[0] = 0;
  for (int i = 0; i < n; i++, p++) {
    char t[64];
    if (p->icon >= 0 || p->mark >= 0) {
      snprintf(t, sizeof t, "%s[%s]", i ? " " : "", p->icon >= 0 ? icon[p->icon] : mark[p->mark]);
      strcat(b, t);
    }
    snprintf(t, sizeof t, "%s%s", b[0] && p->t[0] ? " " : "", p->t);
    strcat(b, t);
    if (p->struck) {
      snprintf(t, sizeof t, " {%.*s}", p->struck, p->t);
      strcat(b, t);
    }
  }
  return b;
}

// a glucose of [v] read [age] seconds ago, in mg/dL, steady
static SkPayload of(int v, int age) {
  SkPayload p = {.v = SK_VERSION, .p = SK_PROFILE_FACE, .sent = NOW - age, .bands = {54, 70, 140, 180, 250, 300}};
  p.g = (SkG){.on = 1, .t = NOW - age, .v = v, .rate = 0, .band = 0, .deg = 0, .old = SK_NIL};
  return p;
}

static void says(const char *what, const SkPayload *p, const char *en, const char *es) {
  static Part parts[PARTS];
  SkReading r;
  sk_reading(&r, p, 0, NOW);
  for (int i = 0; i < 2; i++) {
    watch_language = i ? "es_ES" : "en_US";
    int n = status(parts, p, &r, sk_rings(p, &r));
    if (!n) n = since(parts, &r);
    check(what, joined(parts, n), i ? es : en);
  }
  watch_language = "en_US";
}

static SkPayload ringing(SkPayload p, uint8_t kind) {
  p.ring[0] = (SkRing){.on = 1, .k = kind};
  p.ring_n = 1;
  return p;
}

static SkPayload muted(SkPayload p, uint8_t k, int side, int until) {
  p.st = (SkSt){.k = k, .side = side, .until = until < 0 ? SK_NEVER : NOW + until};
  return p;
}

static SkPayload with_last(SkPayload p, uint8_t k, int milli, int ago) {
  p.last[0] = (SkLast){.on = 1, .t = NOW - ago, .until = SK_NEVER, .items_n = 1};
  p.last[0].items[0] = (SkLastItems){.on = 1, .k = k, .a = milli, .t = NOW - ago, .m = SK_NEVER};
  p.last_n = 1;
  return p;
}

static SkPayload with_pump(SkPayload p, int iob, const char *word, int ago) {
  p.pump = (SkPump){.on = 1, .t = NOW - ago, .old = NOW - ago + 900, .lost = NOW - ago + 3600, .iob = iob};
  if (word) p.pump.m = (SkPumpM){.on = 1, .k = SK_PUMP_M_K_PAUSED, .w = {word, strlen(word)}, .until = SK_NEVER};
  return p;
}

static void value_is(const char *what, SkPayload p, const char *text, int level, bool old, int arrow, int deg) {
  SkReading r;
  Value v;
  char got[60], want[60];
  sk_reading(&r, &p, 0, NOW);
  bool any = value_now(&v, &p, &r);
  snprintf(got, sizeof got, "%s %d %d %d %d", any ? v.text : "-", v.level, v.old, v.arrow, v.deg);
  snprintf(want, sizeof want, "%s %d %d %d %d", text, level, old, arrow, deg);
  check(what, got, want);
}

int main(void) {
  SkPayload p = of(112, 0);
  says("nothing to say", &p, "", "");
  p = with_last(p, SK_LAST_ITEMS_K_RAPID, 4500, 7500);
  says("the last treatment", &p, "[rapid] 4.5u, 2h 5m", "[rapid] 4,5u, 2 h 5 min");
  p = with_last(p, SK_LAST_ITEMS_K_CARBS, 45000, 3600);
  says("carbs", &p, "[carbs] 45g, 1h", "[carbs] 45g, 1 h");
  p = with_pump(p, 2412, "Suspended", 60);
  says("a pump goes before it", &p, "[drop] 2.4u [state] Suspended", "[drop] 2,4u [state] Suspended");
  p = with_pump(p, 2412, NULL, 1320);
  says("a pump's old value", &p, "[old drop] 2.4u, 22m ago {2.4u}", "[old drop] 2,4u, hace 22 min {2,4u}");
  p = with_pump(p, SK_NIL, NULL, 60);
  says("a pump that says nothing", &p, "[carbs] 45g, 1h", "[carbs] 45g, 1 h");

  static const struct {
    int v;
    const char *en, *es;
  } ranges[] = {{48, "Very low", "Muy baja"}, {62, "Low", "Baja"}, {214, "High", "Alta"}, {265, "Very high", "Muy alta"}, {330, "Extremely high", "Extrem. alta"}, {39, "Very low", "Muy baja"}};
  for (unsigned i = 0; i < sizeof ranges / sizeof *ranges; i++) {
    p = of(ranges[i].v, 0);
    says("a range", &p, ranges[i].en, ranges[i].es);
  }
  p = ringing(of(62, 0), SK_RING_K_LOW);
  says("a low that rings", &p, "[bell] Low", "[bell] Baja");
  p = ringing(of(118, 0), SK_RING_K_FALLING_FAST);
  p.g.band = -3;
  says("falling fast", &p, "[bell] Falling fast", "[bell] Bajada rápida");
  p.ring_n = 0;
  p.g.band = 3;
  says("rising fast, no ring", &p, "Rising fast", "Subida rápida");
  p = ringing(of(72, 0), SK_RING_K_LOW);
  says("back in range while it rings", &p, "[bell] Low", "[bell] Baja");

  p = muted(of(112, 0), SK_ST_MUTED, 0, 1500);
  says("all muted, in range", &p, "[off] All, 25m", "[off] Todas, 25 min");
  p = muted(of(62, 0), SK_ST_MUTED, 0, 1500);
  says("all muted, low", &p, "Low [off] 25m", "Baja [off] 25 min");
  p = muted(of(112, 0), SK_ST_MUTED, 0, -1);
  says("all muted without an end", &p, "[off] All", "[off] Todas");
  p = muted(of(186, 0), SK_ST_TAKEN, SK_ST_SIDE_HIGH, 2971);
  says("a high that was treated", &p, "High [off] 50m", "Alta [off] 50 min");
  p = muted(of(112, 0), SK_ST_PAUSED, SK_ST_SIDE_HIGH, 3000);
  says("highs muted, in range", &p, "[off] Highs, 50m", "[off] Altas, 50 min");
  p = muted(of(62, 0), SK_ST_PAUSED, SK_ST_SIDE_HIGH, 3000);
  says("highs muted, low", &p, "Low", "Baja");
  p = muted(of(112, 0), SK_ST_NEEDED, SK_ST_SIDE_HIGH, 0);
  says("a treatment is needed: no mute", &p, "", "");

  p = of(112, 119);
  says("under two minutes", &p, "", "");
  p = of(62, 180);
  says("late", &p, "Low, 3m ago", "Baja, hace 3 min");
  p = muted(of(62, 180), SK_ST_MUTED, 0, 1500);
  says("late and muted", &p, "Low [off] 25m, 3m ago", "Baja [off] 25 min, hace 3 min");
  p = muted(of(62, 180), SK_ST_MUTED, 0, -1);
  says("late and muted without an end", &p, "Low [off] 3m ago", "Baja [off] hace 3 min");
  p = ringing(muted(of(62, 720), SK_ST_MUTED, 0, 1500), SK_RING_K_LOW);
  says("an old value has only its age", &p, "12m ago", "hace 12 min");
  p = ringing(of(112, 960), SK_RING_K_NO_DATA);
  says("old, and no readings rings", &p, "[bell] 16m ago", "[bell] hace 16 min");

  p = of(112, 0);
  p.g.deg = -38000;
  value_is("rising", p, "112", 0, false, ARROW_ONE, 38);
  p.g.v = 214;
  p.g.band = 3;
  value_is("rising fast", p, "214", 1, false, ARROW_TWO, 38);
  p.g.t -= 720;
  value_is("an old one has no range", p, "214", 0, true, ARROW_OLD, 38);
  p.g.t -= 600;
  value_is("too old", p, "-", 0, false, ARROW_NONE, 0);
  p = of(401, 0);
  value_is("HI has no trend", p, "HI", 3, false, ARROW_NONE, 0);
  p = of(112, 0);
  p.g.deg = p.g.band = SK_NIL;
  value_is("no trend yet", p, "112", 0, false, ARROW_NONE, 0);
  watch_language = "es_ES";
  p.unit = 1;
  value_is("mmol/L in Spanish", p, "6,2", 0, false, ARROW_NONE, 0);

  printf("what the watch says: %d checks, %d wrong\n", s_checks, s_wrong);
  return s_wrong != 0;
}
