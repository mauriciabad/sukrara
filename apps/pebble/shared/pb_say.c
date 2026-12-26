// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#include "pb_say.h"

#include <pebble.h>
#include <stdio.h>

#include "sk_words.h"

bool value_now(Value *v, const SkPayload *p, const SkReading *r) {
  *v = (Value){0};
  if (r->look >= SK_GONE) return false;
  decimals(sk_text(v->text, r->mgdl, p->unit));
  v->old = r->look == SK_STRUCK;
  v->level = v->old ? 0 : sk_level(p, r->mgdl);
  if (r->deg == SK_NIL || r->mgdl < 40 || r->mgdl > 400) return true;
  v->deg = -r->deg / 1000;
  v->arrow = v->old ? ARROW_OLD : !r->arrow ? ARROW_NONE : r->doubled ? ARROW_TWO : ARROW_ONE;
  return true;
}

char *decimals(char *s) {
  char *p = sk_spanish() ? strchr(s, '.') : NULL;
  if (p) *p = ',';
  return s;
}

// whether the line under the glucose says it short: the app on a large screen has room for all of it
#if SK_PROFILES & 2 && PBL_DISPLAY_WIDTH >= 200
#define SHORT false
#else
#define SHORT true
#endif

const char *level_word(int level, bool small) {
  static const uint8_t w[] = {SK_W_VERY_LOW, SK_W_LOW, 0, SK_W_HIGH, SK_W_VERY_HIGH, SK_W_EXTREMELY_HIGH};
  return level ? sk_word(level == 3 && small ? SK_W_EXTREMELY_HIGH_SHORT : w[level + 2]) : "";
}

char *duration(char *b, size_t size, int32_t minutes, bool ago) {
  static char t[20];
  int h = minutes / 60, m = minutes % 60;
  if (!h) {
    snprintf(t, sizeof t, sk_word(SK_W_DM), m);
  } else if (!m) {
    snprintf(t, sizeof t, sk_word(SK_W_DH), h);
  } else {
    snprintf(t, sizeof t, sk_word(SK_W_DH_DM), h, m);
  }
  snprintf(b, size, ago ? sk_word(SK_W_S_AGO) : "%s", t);
  return b;
}

// one more part: without an icon or a mark it goes on with the part before, after a comma
static Part *add(Part *p, int *n, int icon, int mark) {
  if (*n && icon < 0 && mark < 0 && p[*n - 1].t[0]) strcat(p[*n - 1].t, ",");
  Part *a = &p[(*n)++];
  *a = (Part){.icon = icon, .mark = mark};
  return a;
}

static void say(Part *p, const char *t) {
  strncpy(p->t, t, sizeof p->t - 1);
  p->t[sizeof p->t - 1] = 0;
}

// the alert that rings, when the glucose itself doesn't say it: back in range until the phone's next message
static const char *ringing_word(uint16_t rings) {
  static const uint8_t w[] = {SK_W_VERY_LOW, SK_W_LOW, SK_W_HIGH, SK_W_VERY_HIGH, SK_W_EXTREMELY_HIGH_SHORT, SK_W_FALLING_FAST, SK_W_RISING_FAST};
  for (unsigned k = 0; k < sizeof w; k++) {
    if (rings & 1 << k) return sk_word(w[k]);
  }
  return NULL;
}

// a mute that covers this side; in range, whose it is
static void muted(Part *p, int *n, const SkReading *r, int level) {
  if (r->status != SK_STATUS_QUIET && r->status != SK_STATUS_MUTED) return;
  if (level && r->side != SK_NIL && (r->side == SK_ST_SIDE_LOW) != (level < 0)) return;
  static char left[20];
  left[0] = 0;
  if (r->left != SK_NEVER && r->left != SK_NIL) duration(left, sizeof left, (r->left + 59) / 60, false);
  Part *a = add(p, n, I_OFF, -1);
  if (level) {
    say(a, left);
  } else {
    const char *whose = sk_word(r->side == SK_NIL ? SK_W_ALL : r->side == SK_ST_SIDE_LOW ? SK_W_LOWS : SK_W_HIGHS);
    snprintf(a->t, sizeof a->t, left[0] ? "%s, %s" : "%s", whose, left);
  }
}

int status(Part *p, const SkPayload *x, const SkReading *r, uint16_t rings) {
  int n = 0, level = r->look < SK_STRUCK ? sk_level(x, r->mgdl) : 0;
  if (r->look >= SK_GONE) return 0;
  if (r->look == SK_STRUCK) { // an old value has only its age
    Part *a = add(p, &n, rings ? I_BELL : -1, -1);
    duration(a->t, sizeof a->t, r->age_s / 60, true);
    return n;
  }
  const char *is = level ? level_word(level, SHORT) : r->arrow && r->doubled ? sk_word(r->band < 0 ? SK_W_FALLING_FAST : SK_W_RISING_FAST) : ringing_word(rings);
  if (is) say(add(p, &n, rings ? I_BELL : -1, -1), is);
  muted(p, &n, r, level);
  if (r->age_s >= 120) {
    Part *a = add(p, &n, -1, -1);
    duration(a->t, sizeof a->t, r->age_s / 60, true);
  }
  return n;
}

#if SK_PROFILES & 3
static bool pump(Part *p, int *n, const SkReading *r) {
  if (r->iob != SK_NIL) {
    static char t[SK_WORD];
    Part *a = add(p, n, r->iob_old ? I_DROPOLD : I_DROP, -1);
    decimals(sk_units(t, r->iob));
    if (r->iob_old) {
      static char ago[28];
      snprintf(a->t, sizeof a->t, "%su, %s", t, duration(ago, sizeof ago, (r->now - r->pump_at) / 60, true));
      a->struck = strlen(t) + 1;
    } else {
      snprintf(a->t, sizeof a->t, "%su", t);
    }
  }
  if (r->mode != SK_NIL) {
    Part *a = add(p, n, I_STATE, -1);
    snprintf(a->t, sizeof a->t, "%.*s", r->word.n, r->word.s);
  }
  return *n;
}

int since(Part *p, const SkReading *r) {
  int n = 0;
  if (r->pump_at != SK_NIL && pump(p, &n, r)) return n;
  if (!r->last || !r->last->items_n) return 0;
  const SkLastItems *i = &r->last->items[0];
  bool carbs = i->k == SK_LAST_ITEMS_K_CARBS;
  static char t[SK_WORD];
  Part *a = add(p, &n, -1, carbs ? CARBS : RAPID);
  snprintf(a->t, sizeof a->t, carbs ? "%sg" : "%su", decimals(sk_amount(t, i->a, carbs)));
  int32_t ago = r->now - (i->t - r->last->t + r->last_at);
  a = add(p, &n, -1, -1);
  duration(a->t, sizeof a->t, ago > 0 ? ago / 60 : 0, false);
  return n;
}
#endif
