// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#include "pb_line.h"

// ---- the line ----

#if SK_PROFILES & 2
#define SIGN icon // the app's lines have signs of its own too: no phone, time in range
#else
#define SIGN line_icon
#endif

static bool plain(const Part *p) { return p->icon < 0 && p->mark < 0; }
static bool none(const Part *p) { return plain(p) && !p->t[0]; } // it had no room
static int sign(int font) { return font >= G28 ? 22 : font >= G24 ? 19 : font >= G18 ? (BIG ? 15 : 14) : 11; }
// what goes before a part that isn't the first
static int gap(const Part *p, int font) {
  int g = font >= G24 ? 10 : font >= G18 ? 8 : 6;
  return plain(p) ? g / 2 : g;
}

int partsw(const Part *p, int n, int font) {
  int w = 0;
  for (int i = 0; i < n; i++) {
    if (none(&p[i])) continue;
    w += txtw(font, p[i].t) + (i ? gap(&p[i], font) : 0);
    if (!plain(&p[i])) w += sign(font) + (p[i].t[0] ? 4 : 0);
  }
  return w;
}

// takes a part away, and the comma that led to it
static void leave_out(Part *p) {
  *p = (Part){.icon = -1, .mark = -1};
  int n = strlen(p[-1].t);
  if (n && p[-1].t[n - 1] == ',') p[-1].t[n - 1] = 0;
}

int parts_fit(Part *p, int n, int font, int room, int most) {
  int least = BIG ? G18B : G14B, largest = font;
  Part *mute = NULL, *age = n > 1 && plain(&p[n - 1]) && p[0].mark < 0 ? &p[n - 1] : NULL; // after a treatment it is when that was
  for (int i = 1; i < n; i++) {
    if (p[i].icon == I_OFF && p[i].t[0]) mute = &p[i];
  }
  while (partsw(p, n, font) > room) {
    if (font > least) {
      font -= 2;
    } else if (mute) {
      mute->t[0] = 0;
      mute = NULL;
    } else if (age) {
      leave_out(age);
      age = NULL;
      font = largest; // what stays may be larger again
    } else {
      break;
    }
  }
  while (partsw(p, n, font) > most) {
    if (font > G14) {
      font -= font > G14B ? 2 : 1;
    } else if (n > 1) {
      leave_out(&p[--n]);
    } else { // "Highs, 2h 5m": whose mute it is stays. Not strstr: the C library's takes 1 KB of the watch
      char *rest = strchr(p->t, ',');
      while (rest && rest[1] != ' ') rest = strchr(rest + 1, ',');
      if (!rest) break;
      *rest = 0;
    }
  }
  return font;
}

void parts_at(const Part *p, int n, int x, int y, int at, int font, GColor c, GColor ground, bool own) {
  int s = sign(font);
  if (at != AT_LEFT) x -= partsw(p, n, font) / (at == AT_MIDDLE ? 2 : 1);
  for (int i = 0; i < n; i++, p++) {
    if (none(p)) continue;
    if (i) x += gap(p, font);
    if (p->icon >= 0) {
      SIGN(p->icon, x + s / 2, y, s, own && p->icon == I_DROP ? kcol(RAPID) : own && p->icon == I_STATE ? SOFT : c, ground);
    } else if (p->mark >= 0) {
      markc(p->mark, x + s / 2, y, s - 1, own ? kcol(p->mark) : c);
    }
    if (!plain(p)) x += s + (p->t[0] ? 4 : 0);
    if (!p->t[0]) continue;
    txt(font, p->t, x, y, AT_LEFT, c);
    if (p->struck) {
      static char t[sizeof p->t];
      strncpy(t, p->t, p->struck);
      t[p->struck] = 0;
      rect(x - 1, y, txtw(font, t) + 2, 2, 0, c);
    }
    x += txtw(font, p->t);
  }
}

int parts(Part *p, int n, int x, int y, int at, int room, int font, GColor c, GColor ground, bool own) {
  font = parts_fit(p, n, font, room, room);
  parts_at(p, n, x, y, at, font, c, ground, own);
  return font;
}

// ---- the value ----

void trend(int x, int y, int len, const Value *v, GColor c) {
  if (v->arrow == ARROW_OLD) {
    ring(x, y, len / 4, 3, c);
  } else if (v->arrow == ARROW_TWO) { // side by side, across the way they point
    int32_t a = DEG_TO_TRIGANGLE(((-v->deg) % 360 + 360) % 360);
    int d = len * 28 / 100, dx = -d * sin_lookup(a) / TRIG_MAX_RATIO, dy = d * cos_lookup(a) / TRIG_MAX_RATIO;
    arrow(x + dx, y + dy, len * 9 / 10, v->deg, c);
    arrow(x - dx, y - dy, len * 9 / 10, v->deg, c);
  } else if (v->arrow == ARROW_ONE) {
    arrow(x, y, len, v->deg, c);
  }
}

// The number is the deepest a screen goes into the stack (SPEC.md "The stack"): it is drawn from here and not through num()
void valrow(int x, int y, NumFont f, const Value *v, GColor c, GColor ground) {
  int len = f.cap * (BIG ? 80 : 68) / 100, w = numw(f, v->text);
  x -= (w + (v->arrow ? len + f.cap / 6 : 0)) / 2;
  graphics_context_set_text_color(kit.g, c);
  graphics_draw_text(kit.g, v->text, number_font(f.resource), GRect(x, y - (f.ascent - f.cap), w + 6, 200), GTextOverflowModeFill, GTextAlignmentLeft, NULL);
  if (v->old) strike(x - 3, y + f.cap / 2, w + 6, f.cap > 40 ? 5 : 3, c, ground);
  trend(x + w + f.cap / 6 + len / 2, y + f.cap / 2, len, v, c);
}
