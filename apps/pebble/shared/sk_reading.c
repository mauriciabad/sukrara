// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#include "sk_reading.h"

#include <stdio.h>
#include <string.h>

uint8_t sk_look(int32_t age, int32_t old) {
  return age > SK_GONE_S ? SK_GONE : age >= old ? SK_STRUCK : age > SK_LATE_S ? SK_LATE : SK_FRESH;
}

int32_t sk_skew(int32_t sent, int32_t now) { return sent > now ? sent - now : 0; }

bool sk_replaces(int32_t stored, int32_t incoming, int32_t now) { return incoming >= stored || stored - now > SK_AHEAD_S; }

uint8_t sk_update(uint8_t v) { return v == SK_VERSION ? SK_UPDATE_NONE : v > SK_VERSION ? SK_UPDATE_APP : SK_UPDATE_PHONE; }

int sk_level(const SkPayload *p, int32_t v) {
  const int16_t *b = p->bands;
  return v <= b[0] ? -2 : v < b[1] ? -1 : v < b[3] ? 0 : v < b[4] ? 1 : v < b[5] ? 2 : 3;
}

// when the reading turns old: the phone says it (its source's pace, contracts/graph/freshness), else 5 minutes after it
static int32_t old_after(const SkG *g) {
  if (g->old != SK_NIL && g->old > g->t) return g->old - g->t;
  return SK_OLD_S + 1;
}

static void pill(SkReading *r, const SkSt *s, int32_t t) {
  if (!s->k) return;
  if (s->k != SK_ST_NEEDED) {
    r->left = s->until == SK_NEVER ? SK_NEVER : s->until - t;
    if (r->left != SK_NEVER && s->until <= t) { // it has run out: the phone's next message says what follows
      r->left = SK_NIL;
      return;
    }
  }
  r->status = s->k == SK_ST_NEEDED ? SK_STATUS_AUTO : s->k == SK_ST_TAKEN ? SK_STATUS_QUIET : SK_STATUS_MUTED;
  if (s->k != SK_ST_MUTED) r->side = s->side;
}

#if SK_PROFILES & 3
static bool over(int32_t until, int32_t t) { return until != SK_NEVER && t >= until; }

// [a] of [b] seconds, 0 to 1000. Not in 64 bits: dividing those is 750 bytes of library that a watch has no room for
static int32_t thousandths(uint32_t a, uint32_t b) {
  while (b > 2000000) { // a damaged message's
    a >>= 1;
    b >>= 1;
  }
  return a * 1000 / b;
}

static void sensor(SkReading *r, const SkPayload *p, int32_t t, int32_t skew) {
  const SkSensor *s = &p->sensor;
  switch (s->s) {
    case SK_SENSOR_NONE:
      r->sensor = SK_LIFE_NONE;
      break;
    case SK_SENSOR_ENDED:
      r->sensor = SK_LIFE_ENDED;
      break;
    case SK_SENSOR_WARMUP:
      if (t >= s->hold || (p->g.on && p->g.t >= s->start)) break; // a reading since the start ends it early
      r->sensor = t >= s->ready ? SK_LIFE_ALMOST : SK_LIFE_WARMUP;
      r->warm = t >= s->ready ? 1000 : t <= s->start ? 0 : thousandths(t - s->start, s->ready - s->start);
      r->ready_at = s->ready - skew;
      break;
    case SK_SENSOR_ACTIVE:
      if (s->end == SK_NIL) break;
      if (s->start != SK_NIL && s->end > s->start) {
        r->life_s = s->end - s->start;
        r->left_s = s->end > t ? s->end - t : 0;
      }
      if (t >= s->end) {
        r->sensor = SK_LIFE_ENDED;
      } else if (s->warn != SK_NIL && t >= s->warn) {
        r->sensor = SK_LIFE_ENDING;
        r->left_s = s->end - t;
      }
      break;
    default:
      break;
  }
}

static void pump(SkReading *r, const SkPump *x, int32_t t, int32_t skew) {
  if (!x->on || t >= x->lost) return;
  r->pump_at = x->t - skew;
  r->iob = x->iob;
  r->iob_old = t >= x->old;
  if (!x->m.on || r->iob_old || over(x->m.until, t)) return;
  r->mode = x->m.k;
  r->word = x->m.w;
}
#endif

void sk_reading(SkReading *r, const SkPayload *p, int32_t skew, int32_t now) {
  memset(r, 0, sizeof *r);
  int32_t t = (int32_t)((uint32_t)now + (uint32_t)skew);
  r->now = now;
  r->mgdl = r->read_at = r->age_s = r->rate = r->band = r->deg = r->side = r->left = SK_NIL;
  r->look = SK_GONE;
  if (p->g.on) {
    r->mgdl = p->g.v;
    r->read_at = p->g.t - skew;
    r->age_s = now > r->read_at ? now - r->read_at : 0;
    r->look = sk_look(r->age_s, old_after(&p->g));
    r->rate = p->g.rate;
    r->band = p->g.band;
    r->deg = p->g.deg;
    r->doubled = r->band == 3 || r->band == -3;
    r->arrow = r->deg != SK_NIL && r->look <= SK_LATE && r->mgdl >= 40 && r->mgdl <= 400;
    r->chart = r->age_s <= SK_BLANK_S && p->hist.n > 0;
  }
  pill(r, &p->st, t);
#if SK_PROFILES & 3
  r->last_at = r->warm = r->ready_at = r->life_s = r->left_s = r->pump_at = r->iob = r->mode = SK_NIL;
  r->sensor = SK_LIFE_OK;
  if (p->p == SK_PROFILE_FIELD) return;
  for (int i = 0; i < p->last_n && !r->last; i++) {
    if (over(p->last[i].until, t)) continue;
    r->last = &p->last[i];
    r->last_at = p->last[i].t - skew;
  }
  sensor(r, p, t, skew);
  pump(r, &p->pump, t, skew);
#endif
#if SK_PROFILES & 1
  r->tir = p->p == SK_PROFILE_FACE && p->tir.on && t < p->tir.until ? p->tir.pct : SK_NIL;
#endif
}

char *sk_text(char *b, int32_t v, bool mmol) {
  if (v < 40) return strcpy(b, "LO");
  if (v > 400) return strcpy(b, "HI");
  if (mmol) { // ÷ 18.0182, one decimal, half up (contracts/settings/units.json)
    int tenths = (int)((v * 100000 + 90091) / 180182);
    snprintf(b, SK_WORD, "%d.%d", tenths / 10, tenths % 10);
  } else {
    snprintf(b, SK_WORD, "%d", (int)v);
  }
  return b;
}

// [whole].[f], [f] in [digits] places, without its last zeros
static char *decimal(char *b, int32_t whole, int f, int digits) {
  if (!f) {
    snprintf(b, SK_WORD, "%d", (int)whole);
    return b;
  }
  while (f % 10 == 0) {
    f /= 10;
    digits--;
  }
  snprintf(b, SK_WORD, digits == 3 ? "%d.%03d" : digits == 2 ? "%d.%02d" : "%d.%d", (int)whole, f);
  return b;
}

char *sk_amount(char *b, int32_t m, bool carbs) {
  if (m < 0) m = -m;
  return carbs ? decimal(b, (m + 500) / 1000, 0, 0) : decimal(b, m / 1000, m % 1000, 3);
}

char *sk_units(char *b, int32_t m) {
  bool less = m < 0;
  if (less) m = -m;
  int32_t cents = (m + 5) / 10;
  if (cents == 0) return strcpy(b, "0");
  char *o = b;
  if (less) *o++ = '-';
  if (cents < 100) {
    decimal(o, 0, cents, 2);
  } else {
    int32_t tenths = (m + 50) / 100;
    decimal(o, tenths / 10, tenths % 10, 1);
  }
  return b;
}

static int symbol(char c) {
  int k = (uint8_t)c;
  return k - (k > 92 ? 36 : 35);
}

int sk_history(const SkText *h, int16_t *out, int most) {
  int n = 0, v = 0;
  for (int i = 0; i < h->n && n < most; i++) {
    int k = symbol(h->s[i]);
    if (k == 89) {
      out[n++] = 0;
      continue;
    }
    if (k == 90 && i + 2 < h->n) {
      v = symbol(h->s[i + 1]) * 91 + symbol(h->s[i + 2]);
      i += 2;
    } else {
      v += k - 44;
    }
    out[n++] = (int16_t)(v < 39 ? 39 : v > 401 ? 401 : v); // a damaged one stays a value the chart can hold
  }
  return n;
}

int sk_slot_min(int k) { return k <= 144 ? 5 * k : 5 * (144 + 2 * (k - 144)); }

int sk_across(int32_t ago, int32_t window, int w) {
  if (ago < 0) ago = 0;
  return ago > window ? -1 : w - (ago * w + window / 2) / window; // a day on the widest screen: 22 million
}

int sk_up(int32_t v, int h) {
  static const int16_t at[] = SK_HEIGHTS;
  if (v <= SK_HEIGHT_LEAST) return 0;
  if (v >= SK_HEIGHT_MOST) return h;
  int i = (v - SK_HEIGHT_LEAST) / SK_HEIGHT_STEP, f = (v - SK_HEIGHT_LEAST) % SK_HEIGHT_STEP;
  int32_t x = at[i] * SK_HEIGHT_STEP + (at[i + 1] - at[i]) * f;
  return (int)((x * h + 500 * SK_HEIGHT_STEP) / (1000 * SK_HEIGHT_STEP));
}

uint16_t sk_rings(const SkPayload *p, const SkReading *r) {
  uint16_t out = 0;
  for (int i = 0; i < p->ring_n; i++) {
    if (r->look <= SK_LATE || p->ring[i].k == SK_RING_K_NO_DATA) out |= 1 << p->ring[i].k;
  }
  return out;
}

bool sk_announce(const uint8_t *b, size_t n, SkAnnounce *out) {
  *out = (SkAnnounce){0};
  if (n != 2 || !b[0]) return false;
  *out = (SkAnnounce){.kinds = b[0], .repeats = b[1] & 1, .sound = b[1] & 2, .through_quiet = b[1] & 4};
  return true;
}

#if SK_PROFILES & 2
int sk_treatments(const SkPayload *p) {
  int n = p->tx.t_n;
  if (p->tx.k_n < n) n = p->tx.k_n;
  if (p->tx.a_n < n) n = p->tx.a_n;
  return p->tx.i_n < n ? p->tx.i_n : n;
}
#endif
