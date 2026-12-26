// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// What the person does: the list, the amount with its hold, what the phone answered, mutes, the alert (SPEC.md §2, §3).
#include "draw.h"

#if SK_PROFILES & 2
#define MIDDLE ((W - BAR) / 2 + (ROUND ? 4 : 0)) // of what the action bar leaves

static const char *kind_name(int k) { return k == RAPID ? T(RAPID_INSULIN) : k == LONG ? T(LONG_ACTING) : T(CARBS); }
static const char *kind_with(int k, const char *amount) { return with(k == RAPID ? T(S_RAPID) : k == LONG ? T(S_LONG_ACTING) : T(S_CARBS), amount); }
static const char *of_side(int side, int all, int low, int high) { return sk_word(side == SK_MUTE_SIDE_ALL ? all : side == SK_MUTE_SIDE_LOW ? low : high); }
static bool ends(const SkItem *it) { return it->act == SK_MUTE_DO_UNMUTE || it->act == SK_MUTE_DO_USUAL; }
static const char *until(int32_t t) {
  const char *c = clock_text(t);
  return with(c[0] == '1' && c[1] == ':' ? T(UNTIL_S_ONE) : T(UNTIL_S), c);
}

static const char *repeat(const SkItem *it) { return it->act == SK_MUTE_DO_LESS ? T(REPEAT_LESS) : T(REPEAT_AS_USUAL); }
static const char *alert_word(void) { // why it rings: the value's range, or the alert's own name for a value that is still in range
  static const uint8_t words[] = {[SK_RING_K_VERY_LOW] = SK_W_VERY_LOW, [SK_RING_K_LOW] = SK_W_LOW, [SK_RING_K_HIGH] = SK_W_HIGH,
                                  [SK_RING_K_VERY_HIGH] = SK_W_VERY_HIGH, [SK_RING_K_EXTREMELY_HIGH] = SK_W_EXTREMELY_HIGH_SHORT,
                                  [SK_RING_K_FALLING_FAST] = SK_W_FALLING_FAST, [SK_RING_K_RISING_FAST] = SK_W_RISING_FAST, [SK_RING_K_NO_DATA] = SK_W_NO_READINGS};
  uint8_t k = view.value ? st_alert_kind() : SK_RING_K_NO_DATA;
  return k <= SK_RING_K_EXTREMELY_HIGH && view.v.level ? level_word(view.v.level, true) : sk_word(words[k]);
}

// ---- the list and the rest of an alert
typedef struct {
  int8_t icon, kind;
  bool off;
  char title[32], text[40];
} Line;
static Line s_line;
static Row s_rows[ROWS_MOST];

static void newest(char *b, size_t size, int kind) { // "4.5u, 2h 5m ago"
  const SkTx *t = &view.p->tx;
  for (int i = t->t_n - 1; i >= 0; i--) {
    if (t->k[i] != kind) continue;
    int32_t ago = view.r.now + pb_data()->skew - t->t[i];
    snprintf(b, size, "%s, %s", amount_text(kind, t->a[i]), ago_text(ago > 0 ? ago / 60 : 0, true));
    return;
  }
}

static __attribute__((noinline)) void line_of(const Row *r) {
  Line *l = &s_line;
  const SkOutbox *o = pb_outbox();
  l->icon = l->kind = -1;
  l->off = r->off;
  l->text[0] = 0;
  const char *title = "";
  switch (r->what) {
    case ROW_PEN: {
      const SkItem *it = &o->items[r->i];
      l->icon = I_PHONE;
      title = T(YOUR_PHONE_ASKS);
      snprintf(l->text, sizeof l->text, "%s, %s", item_amount(it), clock_text(it->at));
      break;
    }
    case ROW_ALERT:
      l->icon = I_BELL;
      title = alert_word();
      break;
    case ROW_LOST:
    case ROW_WAITS: {
      bool yet = r->what == ROW_WAITS;
      const SkItem *it = yet ? &o->items[r->i] : st_lost(r->i);
      if (it->what == SK_ASK_ENTRY) {
        l->kind = it->k;
      } else {
        l->icon = it->what == SK_ASK_UNDO ? I_UNDO : ends(it) ? I_BELL : it->act == SK_MUTE_DO_LESS ? I_LESS : I_OFF;
      }
      title = not_done_row(it, yet);
      snprintf(l->text, sizeof l->text, !yet ? "%s" : BIG ? T(S_WAITS_FOR_THE_PHONE) : T(S_WAITING), clock_text(it->at));
      break;
    }
    case ROW_KIND:
      l->kind = r->i;
      title = kind_name(r->i);
      if (!r->off) newest(l->text, sizeof l->text, r->i);
      break;
    case ROW_MUTED: {
      uint8_t side;
      int32_t to;
      l->icon = I_OFF;
      title = of_side(r->i, SK_W_ALL_ALERTS_MUTED, SK_W_LOWS_MUTED, SK_W_HIGHS_MUTED);
      if (st_mute(&side, &to) && to != SK_NEVER) snprintf(l->text, sizeof l->text, T(S_LEFT), ago_text((to - time(NULL) + 59) / 60, false));
      break;
    }
    case ROW_LESS:
    case ROW_USUAL:
      l->icon = r->what == ROW_LESS ? I_LESS : I_BELL;
      title = r->what == ROW_LESS ? T(REPEAT_LESS) : T(REPEAT_AS_USUAL);
      snprintf(l->text, sizeof l->text, "%s", r->i == SK_MUTE_SIDE_LOW ? T(LOWS) : T(HIGHS));
      break;
    default:
      l->icon = I_OFF;
      title = T(MUTE_ALL_ALERTS);
  }
  snprintf(l->title, sizeof l->title, "%s", title);
}

static __attribute__((noinline)) void line_sign(int x, int y, int s, bool chosen, GColor ink, GColor ground) {
  if (s_line.kind < 0) {
    icon(s_line.icon, x, y, s, ink, ground);
  } else if (s_line.off) {
    ring(x, y, s / 2 - 2, 1, ink);
    line(x - s / 2 + 4, y + s / 2 - 4, x + s / 2 - 4, y - s / 2 + 4, 1, ink);
  } else {
    markc(s_line.kind, x, y, s - 2, PBL_IF_COLOR_ELSE(chosen != kit.night ? kfill(s_line.kind) : kcol(s_line.kind), ink));
  }
}

static SCREEN rows_round(int n, int sel) {
  int h = BIG ? 74 : 56, other = BIG ? 50 : 36, s = BIG ? 18 : 13;
  rect(0, CY - h / 2, W, h, 0, INK);
  more(sel > 1, sel < n - 2);
  for (int d = -1; d <= 1; d++) {
    if (sel + d < 0 || sel + d >= n) continue;
    line_of(&s_rows[sel + d]);
    int y = CY + d * (h + other) / 2, font = s_line.off ? UP(FM) : FH, ty = !d && s_line.text[0] ? y - (BIG ? 12 : 9) : y;
    GColor ink = d ? (s_line.off ? SOFT : INK) : PAPER, ground = d ? PAPER : INK;
    font = fitf(s_line.title, font, room(y) - s - 6 - (d ? 0 : 6));
    int x = CX - (txtw(font, s_line.title) + s + 6) / 2;
    line_sign(x + s / 2, ty, s, !d, ink, ground);
    txt(font, s_line.title, x + s + 6, ty, AT_LEFT, ink);
    if (!d && s_line.text[0]) txt(fitf(s_line.text, UP(FB), W - 16), s_line.text, CX, y + (BIG ? 17 : 13), AT_MIDDLE, ink);
  }
}

static SCREEN rows_rect(int n, int sel, int top) {
  int h = (H - top) / 4, first = sel > 3 ? sel - 3 : 0, s = BIG ? 20 : 15, x = BIG ? 10 : 6, tx = x + s + (BIG ? 10 : 7);
  for (int i = first; i < n && i < first + 4; i++) {
    int y = top + (i - first) * h, middle = y + h / 2;
    bool chosen = i == sel, down = i == first + 3 && i < n - 1, up = i == first && first;
    line_of(&s_rows[i]);
    GColor ink = chosen ? PAPER : s_line.off ? SOFT : INK, ground = chosen ? INK : PAPER;
    if (chosen) rect(0, y, W, h, 0, INK);
    line_sign(x + s / 2, middle, s, chosen, ink, ground);
    if (down) icon(I_DOWN, W - (BIG ? 12 : 9), y + h - (BIG ? 8 : 7), 9, ink, ground);
    if (up) icon(I_UP, W - (BIG ? 12 : 9), y + (BIG ? 8 : 7), 9, ink, ground);
    int font = fitf(s_line.title, UP(s_line.off ? FM : FT), W - tx - 3 - (up || (down && !s_line.text[0]) ? 12 : 0));
    txt(font, s_line.title, tx, s_line.text[0] ? middle - (BIG ? 9 : 7) : middle, AT_LEFT, ink);
    if (s_line.text[0]) txt(fitf(s_line.text, UP(FR), W - tx - 3 - (down ? 12 : 0)), s_line.text, tx, middle + (BIG ? 14 : 11), AT_LEFT, ink);
  }
}

static void rows(int n, int sel) {
  bool no_entries = false; // nothing is grey without its reason
  for (int i = 0; i < n; i++) no_entries |= s_rows[i].off;
  if (!ROUND) {
    rows_rect(n, sel, no_entries ? (BIG ? 40 : 30) : 0);
    if (no_entries) para(FR, T(THIS_PHONE_CAN_T_ADD_TREATMENTS), BIG ? 10 : 6, BIG ? 8 : 6, W - 12, AT_LEFT, INK);
    return;
  }
  rows_round(n, sel);
  if (!no_entries) return;
  rect(0, 0, W, CY - (BIG ? 37 : 28), 0, PAPER);
  para(BIG ? FB : FR, T(THIS_PHONE_CAN_T_ADD_TREATMENTS), CX, BIG ? 34 : 26, W * 64 / 100, AT_MIDDLE, INK);
}

void screen_list(void) {
  int n = st_rows(s_rows);
  if (st.sel >= n) st.sel = n - 1; // one has left meanwhile
  rows(n, st.sel);
}
void screen_rest(void) {
  int n = st_rest(s_rows);
  if (st.rest >= n) st.rest = n - 1;
  rows(n, st.rest);
}

static const char *pens(void) {
  static char b[48];
  char amount[SK_WORD + 2];
  strcpy(amount, amount_text(st.it.k, st.it.pen_a));
  snprintf(b, sizeof b, ROUND && !BIG ? T(YOUR_PEN_LOGGED_S_AT_S_SHORT) : T(YOUR_PEN_LOGGED_S_AT_S), amount, clock_text(st.it.pen_t));
  return b;
}

void screen_pen(void) {
  int h = ROUND ? (BIG ? 46 : 34) : BIG ? 54 : 42, top = ROUND ? CY - (BIG ? 14 : 12) : H - 2 * h;
  int font = ROUND ? FH : UP(FT); // the same for both
  for (int i = 0; i < 2; i++) {
    font = fitf(i ? T(ANOTHER_DOSE_LOG_IT) : T(SAME_DOSE_SKIP_IT), font, ROUND ? room(top + i * h + h / 2) - 8 : W - (BIG ? 18 : 12));
  }
  for (int i = 0; i < 2; i++) {
    const char *t = i ? T(ANOTHER_DOSE_LOG_IT) : T(SAME_DOSE_SKIP_IT);
    bool chosen = st.pen == i;
    int y = top + i * h;
    if (chosen) rect(0, y, W, h, 0, INK);
    txt(font, t, ROUND ? CX : BIG ? 12 : 8, y + h / 2, ROUND ? AT_MIDDLE : AT_LEFT, chosen ? PAPER : INK);
    if (!ROUND && st.pen < 0) icon(i ? I_DOWN : I_UP, W - (BIG ? 12 : 9), i ? y + h - (BIG ? 8 : 7) : y + (BIG ? 8 : 7), 9, INK, PAPER);
  }
  if (ROUND) more(st.pen < 0, st.pen < 0); // the buttons that choose them
  para(ROUND ? (BIG ? FT : FB) : BIG ? G28B : G18B, pens(), CX, ROUND ? (BIG ? 38 : 26) : BIG ? 16 : 10, ROUND ? W * 64 / 100 : W - 16, AT_MIDDLE, INK);
}

// ---- the amount: two fields; what Select's press does is its icon, what its hold does stands beside it
static int corner(void) { // from Select to the farthest corner
  int d = W * W + CY * CY, s = 0;
  while (s * s < d) s += 2;
  return s;
}

static SCREEN amount_ground(int x, int top, int w, int h, int time_h, int hold_y, int hold_h, bool held) {
  GColor on = kfill(st.kind);
  if (held) {
    if (COLOUR) disc(W, CY, corner() * st_held() / 100, on);
    return;
  }
  int r = BIG ? 8 : 5;
  if (st.when) {
    graphics_context_set_stroke_color(kit.g, FAINT);
    graphics_context_set_stroke_width(kit.g, 2);
    graphics_draw_round_rect(kit.g, GRect(x, top, w, h), 6);
    rect(x, CY - time_h / 2, w, time_h, r, on);
  } else {
    rect(x, top, w, h, r, on);
  }
  rect(x, hold_y, W - x - (ROUND ? 24 : 10), hold_h, BIG ? 6 : 4, kit.night ? COLR(0x555555, GColorWhite) : GColorBlack);
  bar(I_PLUS, st.when ? BAR_KIND + st.kind : I_CLOCK, I_MINUS);
}

static const char *mutes(void) { // what logging it mutes, as the phone's own dialog says it
  const SkUsual *u = st_usual(st.kind);
  if (!u || !u->q.on || u->q.min <= 0) return NULL;
  return with(u->q.side == SK_USUAL_Q_SIDE_HIGH ? T(MUTES_HIGHS_FOR_S) : T(MUTES_LOWS_FOR_S), ago_text(u->q.min, false));
}

void screen_amount(void) {
  static char b[32];
  static int32_t near_a, near_min;
  int k = st.kind, x = MIDDLE, top = ROUND ? (BIG ? 50 : 34) : BIG ? 31 : 22, h = BIG ? 62 : 42, th = BIG ? 28 : 21, hh = BIG ? 30 : 21;
  int hold_y = CY + th / 2 + (BIG ? 5 : 3), w = ROUND ? (BIG ? 152 : 108) : W - BAR - (BIG ? 16 : 10), held = st_held();
  amount_ground(x - w / 2, top, w, h, th, hold_y, hh, held > 0);
  bool same = st_same_kind(k, &near_a, &near_min);
  int y = hold_y + hh + (BIG ? 16 : 12), y2 = ROUND && !BIG ? y : y + (BIG ? 26 : 18); // the small circle has room for one
  int ty = ROUND ? (BIG ? 34 : 24) : BIG ? 16 : 11, s = BIG ? 16 : 12, nx = (ROUND ? CX : x) - (txtw(FB, kind_name(k)) + s + 5) / 2;
  markc(k, nx + s / 2, ty, s - 2, PBL_IF_COLOR_ELSE(held ? INK : kcol(k), INK));
  if (same) {
    snprintf(b, sizeof b, "%s %s", amount_text(k, near_a * 100), ago_text(near_min, true));
    int bw = txtw(FT, b) + (BIG ? 16 : 12), bh = BIG ? 26 : 18;
    if (!mutes()) y2 = y;
    rect(x - bw / 2, y2 - bh / 2, bw, bh, 4, COLR(0xFFAA00, INK));
    txt(FT, b, x, y2, AT_MIDDLE, PBL_IF_COLOR_ELSE(GColorBlack, PAPER));
  }
  NumFont f = NUM_BIG;
  snprintf(b, sizeof b, st.tenths % 10 ? "%d.%d" : "%d", (int)(st.tenths / 10), (int)(st.tenths % 10));
  decimals(b);
  const char *unit = k == CARBS ? "g" : "u";
  int nw = numw(f, b), from = x - (nw + txtw(FH, unit) + 5) / 2, ny = top + (h - f.cap) / 2 - (sk_spanish() && st.tenths % 10 ? (BIG ? 4 : 3) : 0);
  GColor ink = !held && !st.when ? kink(k) : INK;
  num(f, b, from, ny + (st.when ? 0 : g_bump), ink, AT_LEFT);
  txt(FH, unit, from + nw + 5, ny + f.cap - (BIG ? 9 : 8), AT_LEFT, ink);
  txt(FB, kind_name(k), nx + s + 5, ty, AT_LEFT, INK);
  if (st.ago) {
    snprintf(b, sizeof b, "%s, %s", clock_text(time(NULL) - st.ago * 60), ago_text(st.ago, true));
  } else {
    strcpy(b, T(NOW));
  }
  txt(fitf(b, UP(st.ago ? FB : FT), w - 4), b, x, CY, AT_MIDDLE, !held && st.when ? kink(k) : INK);
  const char *hold = held ? T(KEEP_HOLDING) : BIG ? T(HOLD_TO_LOG) : T(HOLD_TO_LOG_SHORT);
  txt(fitf(hold, UP(FT), held ? W - BAR : w - 4), hold, x + (ROUND ? 2 : 0), hold_y + hh / 2, AT_MIDDLE, held ? INK : kit.night ? COLR(0xFFFFFF, GColorBlack) : GColorWhite);
  if (mutes() && !(ROUND && !BIG && same)) txt(fitf(mutes(), UP(FR), ROUND ? room(y) : W - BAR), mutes(), x, y, AT_MIDDLE, INK);
  if (!held) return;
  icon(I_CHECK, W - BAR / 2, CY, BIG ? 26 : 20, INK, PAPER);
  flood(W, CY, corner() * held / 100);
}

// ---- what became of it. The kind's full colour only for what the phone has
void screen_sending(void) {
  const SkItem *it = &st.it;
  const char *t;
  if (it->what == SK_ASK_ENTRY) {
    t = kind_with(it->k, item_amount(it));
  } else if (it->what == SK_ASK_UNDO) {
    t = with(T(TAKING_BACK_S), item_amount(it));
  } else if (it->act == SK_MUTE_DO_MUTE) {
    t = of_side(it->side, SK_W_MUTING_ALL, SK_W_MUTING_LOWS, SK_W_MUTING_HIGHS);
  } else {
    t = it->act == SK_MUTE_DO_UNMUTE ? T(UNMUTING) : repeat(it);
  }
  int dots = BIG ? (ROUND ? 96 : 84) : ROUND ? 66 : 60, y = BIG ? (ROUND ? 140 : 128) : ROUND ? 100 : 94;
  for (int i = 0; i < 3; i++) disc(CX + (i - 1) * (BIG ? 26 : 19), dots, (g_dots % 3 == i ? 9 : 5) - (BIG ? 0 : 1), INK);
  txt(fitf(t, FH, W - 16), t, CX, y, AT_MIDDLE, INK);
  txt(fitf(T(SENDING_TO_YOUR_PHONE), UP(FB), W - 16), T(SENDING_TO_YOUR_PHONE), CX, y + (BIG ? 30 : 24), AT_MIDDLE, INK);
}

static struct {
  int icon, nub, left; // left: how much of the time to undo, 0 to 100
  const char *title, *what, *more;
  GColor ground, ink;
} s_a;

static __attribute__((noinline)) void answer(void) {
  const SkItem *it = &st.it;
  bool mute = it->what == SK_ASK_MUTE, often = mute && it->act >= SK_MUTE_DO_LESS;
  s_a.ground = PAPER;
  s_a.ink = INK;
  s_a.nub = -1;
  s_a.left = 0;
  s_a.what = s_a.more = NULL;
  if (st_top() == LOST) {
    s_a.icon = I_CROSS;
    s_a.title = not_done(it, false);
    if (st.said == SK_NOTHING) {
      s_a.more = T(TOO_MANY_ARE_WAITING_FOR_YOUR_PHONE);
      return;
    }
    static char b[40];
    snprintf(b, sizeof b, "%s, %s", mute ? of_side(it->side, SK_W_ALL, SK_W_LOWS, SK_W_HIGHS) : kind_with(it->k, item_amount(it)), clock_text(it->at));
    s_a.what = b;
    s_a.more = often ? repeat(it) : it->what != SK_ASK_ENTRY ? T(NOTHING_HAS_CHANGED) : st.said == SK_SAID_OFF ? T(THIS_PHONE_CAN_T_ADD_TREATMENTS) : T(LOG_WHAT_S_MISSING_ON_YOUR_PHONE);
    return;
  }
  if (st_top() == WAITS) {
    static char b[40];
    bool update = it->wait == SK_WAIT_UPDATE, near = pb_phone_near(), key = it->wait == SK_WAIT_KEY || !pb_outbox()->has_key;
    s_a.icon = near ? I_PHONE : I_NOPHONE;
    s_a.title = not_done(it, true);
    // near and without the key that signs it, nothing they do here sends it: the phone brings that, and then has the word
    s_a.more = !update ? ((near && key) || (maybe(it) && it->what != SK_ASK_UNDO) ? T(WAITING_FOR_YOUR_PHONE) : T(OPEN_THIS_APP_NEAR_YOUR_PHONE_TO_SEND_IT)) : sk_update(pb_data()->version) == SK_UPDATE_APP ? T(UPDATE_THIS_APP) : T(UPDATE_SUKRARA_ON_YOUR_PHONE);
    if (it->what == SK_ASK_ENTRY) {
      snprintf(b, sizeof b, "%s, %s", kind_with(it->k, item_amount(it)), clock_text(it->at));
      s_a.what = b;
      s_a.nub = I_UNDO;
    } else if (!mute) {
      s_a.what = with(it->unsure ? T(S_MAY_BE_LOGGED) : T(S_IS_STILL_LOGGED), item_amount(it));
    } else {
      uint8_t side;
      int32_t to;
      bool muted = st_mute(&side, &to) && (side == SK_MUTE_SIDE_ALL || side == it->side); // as it is now
      if (muted && it->act == SK_MUTE_DO_MUTE) s_a.title = T(NOT_CHANGED_YET);
      s_a.what = often ? repeat(it) : muted ? T(THEY_STAY_MUTED) : maybe(it) && !ends(it) ? of_side(it->side, SK_W_ALL, SK_W_LOWS, SK_W_HIGHS) : of_side(it->side, SK_W_ALL_ALERTS_STILL_RING, SK_W_LOWS_STILL_RING, SK_W_HIGHS_STILL_RING);
      if (!ends(it)) s_a.nub = I_UNDO;
    }
    return;
  }
  int left = 100 - (int)((st_ms() - st.since) * 100 / UNDO_MS);
  if (st.gone && st.said == SK_SAID_PEN) {
    s_a.icon = I_CROSS;
    s_a.title = T(NOT_LOGGED);
    s_a.what = kind_with(it->k, item_amount(it));
    s_a.more = pens();
    return;
  }
  if (it->what == SK_ASK_ENTRY) {
    const SkUsual *u = st_usual(it->k);
    s_a.icon = I_CHECK;
    s_a.title = T(LOGGED);
    s_a.what = kind_with(it->k, item_amount(it));
    int32_t to = u && u->q.on ? it->at + u->q.min * 60 : 0;
    if (to > time(NULL)) {
      static char b[48];
      snprintf(b, sizeof b, "%s %s", u->q.side == SK_USUAL_Q_SIDE_HIGH ? T(HIGHS_MUTED) : T(LOWS_MUTED), until(to));
      s_a.more = b;
    }
    s_a.ground = kfill(it->k);
    s_a.ink = kink(it->k);
    s_a.nub = I_UNDO;
    s_a.left = left > 0 ? left : 0;
  } else if (!mute || st.gone) {
    s_a.icon = I_UNDO;
    s_a.title = T(UNDONE);
    s_a.what = mute ? T(NOTHING_HAS_CHANGED) : kind_with(it->k, item_amount(it));
  } else if (it->act == SK_MUTE_DO_UNMUTE) {
    s_a.icon = I_BELL;
    s_a.title = T(UNMUTED);
    s_a.what = of_side(it->side, SK_W_ALL_ALERTS_RING_AGAIN, SK_W_LOWS_RING_AGAIN, SK_W_HIGHS_RING_AGAIN);
  } else {
    bool less = it->act == SK_MUTE_DO_LESS;
    s_a.icon = less ? I_LESS : I_BELL;
    s_a.title = repeat(it);
    s_a.what = it->side == SK_MUTE_SIDE_LOW ? T(LOWS) : T(HIGHS);
    if (less) {
      s_a.more = T(UNTIL_YOU_ARE_BACK_IN_RANGE);
      s_a.nub = I_UNDO;
      s_a.left = left > 0 ? left : 0;
    }
  }
}

static SCREEN answer_ground(int x, int y) {
  uint32_t ms = st_ms() - st.since;
  int r = BIG ? 25 : 18, pop = st_top() == DONE && ms < 160 ? 60 + ms / 4 : 100; // the sign lands with the answer
  rect(0, 0, W, H, 0, s_a.ground);
  r = r * pop / 100;
  disc(x, y, r, s_a.ink);
  icon(s_a.icon, x, y, r * 11 / 10, s_a.ground, s_a.ink);
  if (s_a.nub < 0) return;
  int k = BIG ? 16 : 12;
  disc(W + 3, CY, BIG ? 24 : 19, s_a.ink);
  icon(s_a.nub, W - k / 2 - 2, CY, k, s_a.ground, s_a.ink);
  if (!s_a.left) return;
  if (!ROUND) {
    rect(0, H - 6, W * s_a.left / 100, 6, 0, s_a.ink);
    return;
  }
  int w = BIG ? 7 : 5;
  graphics_context_set_stroke_color(kit.g, s_a.ink);
  graphics_context_set_stroke_width(kit.g, w);
  graphics_draw_arc(kit.g, GRect(w / 2, w / 2, W - w, H - w), GOvalScaleModeFitCircle, DEG_TO_TRIGANGLE(102), DEG_TO_TRIGANGLE(102 + s_a.left * 335 / 100));
}

void screen_answer(void) {
  answer();
  bool side = s_a.nub >= 0; // the words are centred in what Select's half circle leaves
  int x = side && !ROUND ? CX - (BIG ? 9 : 8) : CX, w = W - (side ? (ROUND ? (BIG ? 48 : 38) : BIG ? 30 : 24) : 14), y = ROUND ? (BIG ? 62 : 42) : BIG ? 46 : 32;
  answer_ground(x, y);
  y += BIG ? 46 : 33;
  txt(fitf(s_a.title, FH, w), s_a.title, x, y, AT_MIDDLE, s_a.ink);
  y += BIG ? 30 : 23;
  if (s_a.what) {
    txt(fitf(s_a.what, UP(FT), w), s_a.what, x, y, AT_MIDDLE, s_a.ink);
    y += BIG ? 28 : 21;
  }
  if (s_a.more) para(FR, s_a.more, x, y - 4, W - (ROUND ? W * 26 / 100 : BIG ? 40 : 32), AT_MIDDLE, s_a.ink);
}

// ---- mute: one place sets it, shows it, changes it and ends it
void screen_mute(void) {
  int x = MIDDLE - (ROUND ? 2 : 0), top = ROUND ? (BIG ? 42 : 28) : BIG ? 24 : 16, y = top + (BIG ? 54 : 37), side = st.side;
  GColor ground = st.muted ? COLR(0x555555, INK) : PAPER, ink = st.muted ? PBL_IF_COLOR_ELSE(GColorWhite, PAPER) : INK;
  rect(0, 0, W, H, 0, ground);
  icon(I_OFF, x, top, BIG ? 26 : 19, ink, ground);
  bar(I_PLUS, st.muted ? I_BELL : I_OFF, I_MINUS);
  const char *t = st.muted ? of_side(side, SK_W_ALL_ALERTS_MUTED, SK_W_LOWS_MUTED, SK_W_HIGHS_MUTED) : of_side(side, SK_W_MUTE_ALL_ALERTS, SK_W_MUTE_LOWS, SK_W_MUTE_HIGHS);
  txt(fitf(t, UP(FT), W - BAR - (ROUND ? 24 : 6)), t, x, top + (BIG ? 31 : 22), AT_MIDDLE, ink);
  int32_t to = st.muted ? st.until : st_length() ? time(NULL) + st_length() * 60 : SK_NEVER;
  if (to == SK_NEVER) {
    para(FH, T(UNTIL_I_UNMUTE), x, y, W - BAR - (ROUND ? 40 : 12), AT_MIDDLE, ink);
  } else {
    NumFont f = NUM_BIG;
    int m = st.muted ? (to - time(NULL) + 59) / 60 : st_length();
    bool h = m >= 60 && m % 60 == 0;
    const char *n = with_n("%d", h ? m / 60 : m), *unit = h ? "h" : "min";
    int w = numw(f, n), from = x - (w + txtw(FT, unit) + 5) / 2;
    num(f, n, from, y + g_bump, ink, AT_LEFT);
    txt(FT, unit, from + w + 5, y + f.cap - (BIG ? 8 : 6), AT_LEFT, ink);
    t = until(to);
    txt(fitf(t, UP(FT), W - BAR - (ROUND ? 16 : 6)), t, x, y + f.cap + (BIG ? 20 : 14), AT_MIDDLE, ink);
  }
  t = side == SK_MUTE_SIDE_HIGH ? T(VERY_HIGH_TOO) : T(VERY_LOW_TOO); // what is easily forgotten
  txt(fitf(t, UP(FB), W - BAR - (ROUND ? W * 22 / 100 : 6)), t, x, H - (ROUND ? (BIG ? 56 : 38) : BIG ? 34 : 24), AT_MIDDLE, ink);
}

// ---- an alert: a value's range by its colour, word and shape; a trend's words are the reason, the colour stays the value's
static struct {
  int top, from, to, x0, x1; // the number; the graph
  GColor ground, ink;
  bool none, beside; // no readings; the arrow has room beside the number
} s_al;

static SCREEN alert_picture(void) {
  GColor ink = s_al.ink;
  int rows = s_al.none ? 0 : edges(view.v.level), low = view.p->bands[1], high = view.p->bands[3];
  for (int k = 0; k < rows; k++) {
    int y = s_al.from - (BIG ? 12 : 8) - (rows - 1 - k) * EDGE_ROW;
    for (int x = s_al.x0; x < s_al.x1; x++) rect(x, y - edge(view.v.level, x - s_al.x0), 1, BIG ? 3 : 2, 0, ink);
  }
  int h = s_al.to - s_al.from, yl = s_al.to - sk_up(low, h), yh = s_al.to - sk_up(high, h), end = s_al.x1 - (BIG ? 8 : 6);
  for (int x = s_al.x0; x < s_al.x1; x += 6) {
    rect(x, yl, 3, 1, 0, ink);
    rect(x, yh, 3, 1, 0, ink);
  }
  int32_t age = view.r.age_s / 60;
  int px = -1, py = 0;
  for (int k = 0; k <= view.hist_n; k++) { // two hours
    int v = k ? view.hist[view.hist_n - k] : view.r.mgdl, m = age + (k ? sk_slot_min(k) : 0), x = end - m * (end - s_al.x0) / 120;
    if (m > 120) break;
    if (v <= 0) {
      px = -1;
      continue;
    }
    int y = s_al.to - sk_up(v, h);
    if (px >= 0) line(px, py, x, y, 3, ink);
    px = x;
    py = y;
  }
  if (!s_al.none) disc(end - age * (end - s_al.x0) / 120, s_al.to - sk_up(view.r.mgdl, h), BIG ? 6 : 4, ink);
}

void screen_alert(void) {
  static Part p;
  uint8_t kind = st_alert_kind();
  bool falling = kind == SK_RING_K_FALLING_FAST, rising = kind == SK_RING_K_RISING_FAST;
  s_al.none = !view.value;
  int x = MIDDLE - (ROUND ? 2 : 0), y = ROUND ? (BIG ? 44 : 31) : BIG ? 22 : 16, rows = s_al.none ? 0 : edges(view.v.level);
  GColor a = s_al.none || view.v.old ? COLR(kit.night ? 0x000000 : 0xAAAAAA, PAPER) : field(view.v.level), b = s_al.none || view.v.old ? INK : field_ink(view.v.level);
  s_al.ground = g_flash ? b : a;
  s_al.ink = g_flash ? a : b;
  bool wide = view.p->unit; // 22.2 needs more than 400
  NumFont f = wide ? NUM_MID : NUM_BIG;
  s_al.x0 = ROUND ? (BIG ? 26 : 20) : BIG ? 10 : 7;
  s_al.x1 = W - BAR - (ROUND ? 4 : BIG ? 10 : 7);
  s_al.top = y + (BIG ? 24 : 17);
  s_al.from = s_al.none ? y + (BIG ? 56 : 40) : rows ? s_al.top + f.cap + (BIG ? 10 : 7) + EDGE + (rows - 1) * EDGE_ROW + (BIG ? 12 : 8) : s_al.top + f.cap + (BIG ? 14 : 9);
  s_al.to = H - (ROUND ? (BIG ? 52 : 36) : BIG ? 34 : 24);
  int al = f.cap * (BIG ? 80 : 68) / 100;
  s_al.beside = view.v.arrow && numw(f, view.v.text) + f.cap / 6 + al <= W - BAR - (ROUND ? 24 : BIG ? 10 : 8);
  rect(0, 0, W, H, 0, s_al.ground);
  alert_picture();
  int side = st_alert_side(); // as Up does
  bar(side == SK_MUTE_SIDE_ALL || !st_usual(0) ? -1 : BAR_ADD + (side == SK_MUTE_SIDE_LOW ? CARBS : RAPID), I_MORE, I_OFF);
  p.icon = I_BELL;
  p.mark = -1;
  p.struck = 0;
  const char *t = alert_word();
  snprintf(p.t, sizeof p.t, "%s", t);
  parts(&p, 1, x, y, AT_MIDDLE, ROUND ? 2 * (x - CX + chord(y - 8)) - 14 : W - BAR - 8, FH, s_al.ink, s_al.ground, false);
  if (s_al.none) {
    txt(FM, state_when(), x, y + (BIG ? 32 : 23), AT_MIDDLE, s_al.ink);
    return;
  }
  static Value v;
  v = view.v;
  if (!s_al.beside) v.arrow = ARROW_NONE;
  valrow(x, s_al.top, f, &v, s_al.ink, s_al.ground);
  // the trend's word, or for a trend's own alert the range's; an arrow without room beside the number goes to it
  if (falling || rising) {
    t = level_word(view.v.level, true);
    if (!view.v.level) t = T(IN_RANGE);
  } else if (view.v.old) {
    t = ago_text(view.r.age_s / 60, true);
  } else {
    t = !view.r.arrow ? "" : view.r.doubled ? (view.r.band < 0 ? T(FALLING_FAST) : T(RISING_FAST)) : view.r.band < 0 ? T(FALLING) : view.r.band > 0 ? T(RISING) : T(STEADY);
  }
  int s = s_al.beside || !view.v.arrow ? 0 : BIG ? 24 : 18, sy = H - (ROUND ? (BIG ? 32 : 22) : BIG ? 16 : 11), sx = (ROUND ? CX : x) - (txtw(FT, t) + (s ? s + 7 : 0)) / 2;
  if (s) trend(sx + s / 2, sy, s, &view.v, s_al.ink);
  txt(FT, t, sx + (s ? s + 7 : 0), sy, AT_LEFT, s_al.ink);
}
#endif
