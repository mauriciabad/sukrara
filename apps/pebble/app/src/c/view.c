// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#include "draw.h"

#include "pb_ring.h"

View view;
int g_bump;
bool g_flash;
bool g_large;
uint8_t g_dots;

// ---- what there is to show
static void part(Part *p, uint8_t *n, int icon, int mark, const char *t) {
  Part *q = &p[(*n)++];
  q->icon = icon;
  q->mark = mark;
  q->struck = 0;
  snprintf(q->t, sizeof q->t, "%s", t);
}

#if SK_PROFILES & 2
// a refusal is an answer: what waits for a key or an update after one isn't done
bool maybe(const SkItem *it) { return it->sent && it->wait == SK_WAIT_SEND; }

// what waits for the phone, the first of the bottom line
static bool waiting(void) {
  const SkOutbox *o = pb_outbox();
  int doses = 0, unsure = 0;
  const SkItem *one = NULL;
  for (int i = 0; i < o->n; i++) {
    if (o->items[i].wait == SK_WAIT_PERSON) {
      part(view.foot, &view.foot_n, I_PHONE, -1, T(YOUR_PHONE_ASKS));
      return true;
    }
    if (o->items[i].what != SK_ASK_ENTRY) continue;
    doses++;
    unsure += maybe(&o->items[i]);
    one = &o->items[i];
  }
  int lost = st_newest_lost();
  if (lost >= 0 && o->lost[lost].what == SK_ASK_ENTRY) {
    part(view.foot, &view.foot_n, -1, o->lost[lost].k, not_done_row(st_lost(lost), false));
  } else if (doses > 1) {
    part(view.foot, &view.foot_n, I_NOPHONE, -1, with_n(unsure ? T(D_MAY_BE_LOGGED) : T(D_NOT_LOGGED_YET), doses));
  } else if (doses) {
    part(view.foot, &view.foot_n, -1, one->k, not_done_row(one, true));
  } else if (lost >= 0) {
    part(view.foot, &view.foot_n, I_CROSS, -1, not_done(st_lost(lost), false));
  } else if (o->n) {
    part(view.foot, &view.foot_n, I_NOPHONE, -1, not_done(&o->items[0], true));
  } else {
    return false;
  }
  return true;
}
#endif

void view_update(void) {
  const PbData *d = pb_data();
  const SkPayload *p = view.p = &d->payload;
  view.any = d->any;
  view.other = d->any && p->v != SK_VERSION;
  view.line_n = view.foot_n = 0;
  view.out = false;
  view.loud = 0;
  sk_reading(&view.r, p, d->skew, time(NULL));
  view.rings = pb_ring_kinds();
  view.value = d->any && value_now(&view.v, p, &view.r);
#if SK_PROFILES & 3
  view.state = view.value ? V_VALUE
               : !d->any  ? V_WAITING
               : view.r.sensor == SK_LIFE_WARMUP || view.r.sensor == SK_LIFE_ALMOST ? V_WARMING
               : view.r.sensor == SK_LIFE_ENDED ? V_ENDED
               : p->g.on || p->sensor.s > SK_SENSOR_NONE || view.other ? V_NONE : V_NO_SENSOR;
#endif
  view.hist_n = view.any && view.r.chart ? sk_history(&p->hist, view.hist, sizeof view.hist / sizeof *view.hist) : 0;
  if (view.value) {
    view.out = !view.v.old && view.v.level;
    view.line_n = status(view.line, p, &view.r, view.rings);
  }
#if SK_PROFILES & 2
  if (waiting()) {
    view.loud = LOUD_WAITS;
    return;
  }
#endif
  if (!connection_service_peek_pebble_app_connection()) {
    part(view.foot, &view.foot_n, BIG ? I_NOPHONE : -1, -1, T(PHONE_OUT_OF_REACH));
    view.loud = LOUD_AWAY;
  } else if (view.any && !view.other) {
    view.foot_n = since(view.foot, &view.r);
#if SK_PROFILES & 2
    if (view.foot_n == 2 && view.foot[0].mark >= 0) { // the last treatment: how long ago
      strcpy(view.foot[0].t, view.foot[1].t);
      view.foot_n = 1;
      if (!p->ranges_n || !p->ranges[0].on) return;
      part(view.foot, &view.foot_n, I_TIR, -1, with_n("%d%%", p->ranges[0].pct));
    }
#endif
  }
}

// ---- texts
const char *clock_text(int32_t t) {
  static char b[8];
  time_t at = t;
  strftime(b, sizeof b, clock_is_24h_style() ? "%H:%M" : "%I:%M", localtime(&at));
  return b[0] == '0' ? b + 1 : b;
}
const char *amount_text(uint8_t kind, int32_t milli) {
  static char b[SK_WORD + 2];
  sk_amount(b, milli, kind == CARBS);
  strcat(b, kind == CARBS ? "g" : "u");
  return decimals(b);
}
const char *item_amount(const SkItem *it) {
  static char b[SK_AMOUNT_MOST + 2];
  snprintf(b, sizeof b, "%s%s", it->amount, it->k == CARBS ? "g" : "u");
  return decimals(b);
}
#if SK_PROFILES & 2
const char *not_done(const SkItem *it, bool yet) {
  if (yet && maybe(it) && it->what == SK_ASK_ENTRY) return T(MAY_BE_LOGGED);
  if (yet && maybe(it) && it->what == SK_ASK_MUTE && it->act == SK_MUTE_DO_MUTE) return T(MAY_BE_MUTED);
  static const uint8_t words[][2] = {{SK_W_NOT_LOGGED, SK_W_NOT_LOGGED_YET},   {SK_W_NOT_UNDONE, SK_W_NOT_UNDONE_YET}, // by SK_ASK_…, then
                                     {SK_W_NOT_MUTED, SK_W_NOT_MUTED_YET},     {SK_W_NOT_UNMUTED, SK_W_NOT_UNMUTED_YET}, // by SK_MUTE_DO_…
                                     {SK_W_NOTHING_HAS_CHANGED, SK_W_NOT_CHANGED_YET}, {SK_W_NOTHING_HAS_CHANGED, SK_W_NOT_CHANGED_YET}};
  return sk_word(words[it->what == SK_ASK_MUTE ? 2 + it->act : it->what - SK_ASK_ENTRY][yet]);
}
const char *not_done_row(const SkItem *it, bool yet) {
  return it->what == SK_ASK_ENTRY ? with(!yet ? T(S_NOT_LOGGED) : maybe(it) ? T(S_MAY_BE_LOGGED) : T(S_NOT_LOGGED_YET), item_amount(it)) : not_done(it, yet);
}

// Our line in the watch's list of apps, written as the app closes: what waits, else the glucose until it turns old. [ends]: the watch's
// clock, 0 = it stays. Of what went out nobody can say more until the app opens, and after a day the phone takes it no more
const char *app_line(int32_t *ends) {
  static char b[48];
  const SkOutbox *o = pb_outbox();
  const SkG *g = &pb_data()->payload.g;
  view_update();
  b[0] = *ends = 0;
  if ((o->n || o->lost_n) && view.foot_n) {
    snprintf(b, sizeof b, "%s", view.foot[0].t);
    for (int i = 0; i < o->n && !o->lost_n; i++) {
      if (maybe(&o->items[i]) && o->items[i].pressed + 86400 > *ends) *ends = o->items[i].pressed + 86400;
    }
  } else if (view.value && !view.v.old) {
    const char *trend = !view.r.arrow ? NULL : view.r.band < 0 ? T(FALLING) : view.r.band > 0 ? T(RISING) : T(STEADY);
    snprintf(b, sizeof b, "%s%s%s. %s", view.v.text, trend ? ", " : "", trend ? trend : "", clock_text(g->t - pb_data()->skew));
    *ends = (g->old != SK_NIL && g->old > g->t ? g->old : g->t + SK_OLD_S) - pb_data()->skew;
  }
  return b;
}
#endif
const char *with(const char *format, const char *s) {
  static char b[2][48]; // one inside another
  static uint8_t i;
  i ^= 1;
  snprintf(b[i], sizeof b[i], format, s);
  return b[i];
}
const char *with_n(const char *format, int n) {
  static char b[28];
  snprintf(b, sizeof b, format, n);
  return b;
}
const char *ago_text(int32_t minutes, bool ago) {
  static char b[32];
  return duration(b, sizeof b, minutes, ago);
}
const char *state_words(void) {
  return view.state == V_WARMING ? T(WARMING_UP) : view.state == V_ENDED ? T(SENSOR_ENDED) : T(NO_READINGS);
}
static const char *at_clock(int many, int one, int32_t t) {
  const char *c = clock_text(t);
  return with(sk_word(c[0] == '1' && c[1] == ':' ? one : many), c);
}
const char *state_when(void) {
#if SK_PROFILES & 3
  if (view.state == V_WARMING) {
    if (view.r.sensor == SK_LIFE_ALMOST) return T(ALMOST_READY);
    return at_clock(SK_W_READY_AT_S, SK_W_READY_AT_S_ONE, view.r.ready_at);
  }
#endif
  if (!view.p->g.on) return "";
  int32_t t = view.p->g.t - pb_data()->skew;
  bool ended = view.state == V_ENDED;
  if (view.r.age_s > 12 * 3600) { // not today, maybe
    static const uint8_t days[] = {SK_W_SUN, SK_W_MON, SK_W_TUE, SK_W_WED, SK_W_THU, SK_W_FRI, SK_W_SAT};
    static char b[16];
    time_t at = t;
    snprintf(b, sizeof b, "%s %s", sk_word(days[localtime(&at)->tm_wday]), clock_text(t));
    return with(ended ? T(AT_S_DAY) : T(SINCE_S_DAY), b);
  }
  return ended ? at_clock(SK_W_AT_S, SK_W_AT_S_ONE, t) : at_clock(SK_W_SINCE_S, SK_W_SINCE_S_ONE, t);
}
int room(int y) {
  if (!ROUND) return W - (BIG ? 14 : 8);
  int half = BIG ? 8 : 6;
  return 2 * chord(y > CY ? y + half : y - half) - (BIG ? 12 : 8);
}

// ---- the graph
static struct {
  int x1, top, h, w, span; // the reading's x; the height; the width and the minutes of it
} s_g;
static int gy(int v) { return s_g.top + s_g.h - 1 - sk_up(v, s_g.h - 1); }
static int gx(int32_t minutes) { return s_g.x1 - minutes * s_g.w / s_g.span; }

// a stretch between two readings: what is out of range filled, the line over it
static __attribute__((noinline)) void stretch(int x0, int v0, int x1, int v1, int low, int high, bool old) {
  int yl = gy(low), yh = gy(high), y0 = gy(v0), y1 = gy(v1);
  GColor above = old ? FAINT : COLR(0xFFAA00, INK), below = old ? FAINT : COLR(kit.night ? 0xFF5555 : 0xFF0000, INK);
  for (int x = x0; x < x1; x++) {
    int y = y0 + (y1 - y0) * (x - x0) / (x1 - x0);
    if (y < yh) rect(x, y, 1, yh - y, 0, above);
    if (y > yl) rect(x, yl, 1, y - yl, 0, below);
  }
  line(x0, y0, x1, y1, 3, old ? SOFT : INK);
}

static __attribute__((noinline)) void graph_line(int left) {
  int low = view.p->bands[1], high = view.p->bands[3], after_x = -1, after_v = 0;
  int32_t age = view.r.age_s / 60;
  for (int k = 0; k <= view.hist_n; k++) { // from the newest back
    int v = k ? view.hist[view.hist_n - k] : view.p->g.on ? view.r.mgdl : 0;
    int x = gx(age + (k ? sk_slot_min(k) : 0));
    if (v <= 0) {
      after_x = -1;
      continue;
    }
    if (after_x >= 0 && x == after_x) continue;
    if (after_x >= 0) stretch(x < left ? left : x, v, after_x, after_v, low, high, view.v.old || !view.value);
    after_x = x;
    after_v = v;
    if (x < left) break;
  }
  if (!view.value) return;
  int dot = BIG ? 5 : 4, x = gx(age), y = gy(view.r.mgdl);
  disc(x, y, dot + 2, PAPER);
  if (view.v.old) {
    ring(x, y, dot - 1, 2, INK);
  } else {
    disc(x, y, dot, INK);
  }
}

#if SK_PROFILES & 2
static __attribute__((noinline)) void graph_marks(int left, bool amounts, int hours) {
  const SkTx *t = &view.p->tx;
  int s = hours > 12 ? 8 : BIG ? 12 : 10, last = 999, font = BIG ? G18B : G14B;
  for (int i = t->t_n - 1; i >= 0; i--) {
    int x = gx((view.r.now + pb_data()->skew - t->t[i]) / 60), y = s_g.top + s_g.h - s / 2 - 2;
    if (x < left + s) break;
    if (x > s_g.x1) x = s_g.x1;
    bool above = last - x < s + 1;
    if (above) {
      y -= s + 2;
    } else {
      last = x;
    }
    mark_edge(t->k[i], x, y, s, PAPER);
    mark(t->k[i], x, y, s);
    if (!amounts) continue;
    const char *b = amount_text(t->k[i], t->a[i]);
    int w = txtw(font, b), from = x - s - w, before = -1; // where the one before it stands
    for (int j = i - 1; j >= 0 && before < 0; j--) {
      int xj = gx((view.r.now + pb_data()->skew - t->t[j]) / 60);
      if (x - xj >= s + 1) before = xj;
    }
    if (before + s <= from && from > CX - chord(y + (y > CY ? 8 : -8)) + 3) txt(font, b, x - s, y, AT_RIGHT, INK);
  }
}
#endif

static __attribute__((noinline)) void graph_ground(GRect r, int flags, int right) {
  int yh = gy(view.p->bands[3]), yl = gy(view.p->bands[1]), xe = r.origin.x + r.size.w - right;
#ifdef PBL_COLOR
  rect(r.origin.x, yh, r.size.w, yl - yh, 0, GColorFromHEX(kit.night ? 0x005500 : 0xAAFFAA));
#endif
  for (int x = r.origin.x; x < xe; x += 4) {
    rect(x, yh, 2, 1, 0, SOFT);
    rect(x, yl, 2, 1, 0, SOFT);
  }
}

void graph(GRect r, int hours, int flags) {
  int right = flags & G_LIMITS ? (BIG ? 29 : 22) : 0;
  s_g.x1 = r.origin.x + r.size.w - (BIG ? 10 : 9) - (right ? right - (BIG ? 5 : 4) : 0);
  s_g.w = s_g.x1 - r.origin.x;
  s_g.top = r.origin.y;
  s_g.h = r.size.h - (flags & G_HOURS ? (BIG ? 16 : 13) : 0);
  s_g.span = hours * 60;
  graph_ground(r, flags, right);
  if (view.any && !view.other) graph_line(r.origin.x);
#if SK_PROFILES & 2
  if (flags & G_MARKS && view.any && !view.other) graph_marks(r.origin.x, flags & G_AMOUNTS && hours <= 6, hours);
#endif
  if (flags & G_HOURS) {
    static struct tm at;
    time_t now = time(NULL);
    at = *localtime(&now);
    int minute = at.tm_hour * 60 + at.tm_min, every = hours <= 3 ? 60 : hours <= 6 ? 120 : hours <= 12 ? 180 : 360, base = s_g.top + s_g.h;
    for (int m = minute / every * every; m > minute - s_g.span; m -= every) {
      int x = gx(minute - m), hour = (m / 60 + 48) % 24;
      if (x <= r.origin.x + 8 || x >= s_g.x1 - 4) continue;
      if (!clock_is_24h_style()) hour = (hour + 11) % 12 + 1;
      rect(x, base, 1, 3, 0, SOFT);
      txt(FR, with_n("%d", hour), x, base + (BIG ? 10 : 7), AT_MIDDLE, SOFT);
    }
  }
  if (flags & G_LIMITS) {
    static char b[SK_WORD];
    for (int i = 1; i <= 3; i += 2) {
      sk_text(b, view.p->bands[i], view.p->unit);
      txt(FR, decimals(b), r.origin.x + r.size.w - 1, gy(view.p->bands[i]), AT_RIGHT, INK);
    }
  }
}

// ---- the buttons' signs
void bar(int up, int select, int down) {
  GColor ground = kit.night ? COLR(0x555555, GColorWhite) : GColorBlack, ink = kit.night ? COLR(0xFFFFFF, GColorBlack) : GColorWhite;
  int x = W - BAR / 2, apart = ROUND ? H * 21 / 100 : H / 3, s = ROUND ? (BIG ? 18 : 14) : BIG ? 20 : 16;
  if (ROUND) {
    disc(W - (BIG ? 42 : 37) + W * 8 / 5, CY, W * 8 / 5, ground);
    x = W - (BIG ? 21 : 18);
  } else {
    rect(W - BAR, 0, BAR, H, 0, ground);
    if (!COLOUR) rect(W - BAR, 0, 1, H, 0, ink);
  }
  for (int i = 0; i < 3; i++) {
    int what = i == 0 ? up : i == 1 ? select : down, px = x - (ROUND && i != 1 ? (BIG ? 8 : 7) : 0), py = CY + (i - 1) * apart;
    if (what < 0) continue;
    if (what < BAR_ADD) {
      icon(what, px, py, s, ink, ground);
      continue;
    }
    int k = what % 100, m = (BIG ? 22 : 17) - (what >= BAR_KIND ? 3 : 0);
    markc(k, px, py + (k == RAPID), m, PBL_IF_COLOR_ELSE(kfill(k), ink));
    if (what >= BAR_KIND) continue;
    int o = k == RAPID ? -m / 6 : 0;
    rect(px - m / 5, py + o - 1, m / 5 * 2 + 1, 2, 0, ground);
    rect(px - 1, py + o - m / 5, 2, m / 5 * 2 + 1, 0, ground);
  }
}

void nub(int i) {
  int r = BIG ? 21 : 17, k = BIG ? 14 : 11;
  disc(W + 3, CY, r + 2, PAPER);
  disc(W + 3, CY, r, INK);
  icon(i, W - k / 2 - 2, CY, k, PAPER, INK);
}

void more(bool up, bool down) {
  int s = BIG ? 12 : 9;
  if (up) icon(I_UP, CX, 8, s, SOFT, PAPER);
  if (down) icon(I_DOWN, CX, H - 8, s, SOFT, PAPER);
}

void flood(int cx, int cy, int r) {
#ifndef PBL_COLOR
  GBitmap *b = graphics_capture_frame_buffer(kit.g);
  if (!b) return;
  for (int y = 0; y < H; y++) {
    GBitmapDataRowInfo row = gbitmap_get_data_row_info(b, y);
    int d = r * r - (y - cy) * (y - cy);
    for (int x = 0; x < W && d > 0; x++) {
      if ((x - cx) * (x - cx) < d) row.data[x / 8] ^= 1 << (x % 8);
    }
  }
  graphics_release_frame_buffer(kit.g, b);
#endif
}
