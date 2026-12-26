// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#include "pb_line.h"

char watch_said[600];
int watch_mark = -1;
Kit kit = {.w = 144, .h = 168, .free = 168};
static void says(const char *s) {
  size_t n = strlen(watch_said);
  snprintf(watch_said + n, sizeof watch_said - n, "|%s", s);
}

void txt(int font, const char *s, int x, int y, int at, GColor c) { says(s); }
int para(int font, const char *s, int x, int top, int w, int at, GColor c) {
  says(s);
  return top;
}
void num(NumFont f, const char *s, int x, int y, GColor c, int at) { says(s); }
void valrow(int x, int y, NumFont f, const Value *v, GColor c, GColor ground) { says(v->text); }
int parts(Part *p, int n, int x, int y, int at, int room, int font, GColor c, GColor ground, bool own) {
  for (int i = 0; i < n; i++) says(p[i].t);
  return font;
}
int partsw(const Part *p, int n, int font) { return 0; }
int parts_fit(Part *p, int n, int font, int room, int most) { return font; }
void parts_at(const Part *p, int n, int x, int y, int at, int font, GColor c, GColor ground, bool own) {
  for (int i = 0; i < n; i++) says(p[i].t);
}
int txtw(int font, const char *s) { return 6 * strlen(s); }
int fitf(const char *s, int font, int w) { return font; }
int numw(NumFont f, const char *s) { return 20 * strlen(s); }
int chord(int y) { return W / 2; }
int edges(int level) { return level < 0 ? -level : level; }
int edge(int level, int x) { return 0; }
GColor field(int level) { return PAPER; }
GColor field_ink(int level) { return INK; }
GColor kcol(int kind) { return INK; }
GColor kfill(int kind) { return PAPER; }
GColor kink(int kind) { return INK; }
void field_down(int y, int level, GColor colour, GColor ink, GColor crest, int bottom) {}
void field_up(int y, int level, GColor colour, GColor ink) {}
void rect(int x, int y, int w, int h, int r, GColor c) {}
void disc(int x, int y, int r, GColor c) {}
void ring(int x, int y, int r, int stroke, GColor c) {}
void line(int x0, int y0, int x1, int y1, int stroke, GColor c) {}
void trend(int x, int y, int len, const Value *v, GColor c) {}
void markc(int kind, int x, int y, int s, GColor c) { watch_mark = kind; }
void mark(int kind, int x, int y, int s) {}
void mark_edge(int kind, int x, int y, int s, GColor c) {}
GFont number_font(uint32_t resource) { return NULL; }
void icon(int i, int x, int y, int s, GColor c, GColor ground) {}
