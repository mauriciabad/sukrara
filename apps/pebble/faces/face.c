// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#include "face.h"

#include "sk_words.h"

static void time_text(char *b, size_t size, const struct tm *t) {
  int h = t->tm_hour;
  if (!clock_is_24h_style()) h = h % 12 ? h % 12 : 12;
  snprintf(b, size, "%d:%02d", h, t->tm_min);
}

// "since 13:05", "desde la 1:05", "since 1:05 pm"; past 12 hours with the day: "since Fri 13:05". [w]: the word, whose forms
// for one o'clock and for a day follow it in words.json
static void at_text(char *b, size_t size, int w, int32_t at, int32_t now) {
  static char t[8], full[20];
  time_t when = at;
  struct tm *tm = localtime(&when);
  time_text(t, sizeof t, tm);
  const char *half = clock_is_24h_style() ? "" : tm->tm_hour < 12 ? " am" : " pm";
  bool far = now - at > 12 * 3600;
  snprintf(full, sizeof full, "%s%s%s%s", far ? sk_word(SK_W_SUN + tm->tm_wday) : "", far ? " " : "", t, half);
  snprintf(b, size, sk_word(far ? w + 2 : t[0] == '1' && t[1] == ':' ? w + 1 : w), full);
}

static void date_text(char *b, size_t size, const struct tm *t) {
  snprintf(b, size, "%s %d", sk_word(SK_W_SUN + t->tm_wday), t->tm_mday);
  for (; *b; b++) { // capitals, the accented ones too: é is C3 A9, É is C3 89
    if (*b >= 'a' && *b <= 'z') *b -= 'a' - 'A';
    if ((uint8_t)*b == 0xC3) *++b &= ~0x20;
  }
}

static void instead(Face *f, int state, int title) {
  f->state = state;
  strncpy(f->title, sk_word(title), sizeof f->title - 1);
}

static void sensor(Face *f, const PbData *d, const SkReading *r, int32_t now) {
  const SkPayload *p = &d->payload;
  int32_t end = p->sensor.s == SK_SENSOR_ACTIVE ? p->sensor.end : SK_NIL;
  switch (r->sensor) {
    case SK_LIFE_WARMUP:
      instead(f, FACE_WARM_UP, SK_W_WARMING_UP);
      f->warm = r->warm;
      at_text(f->detail, sizeof f->detail, SK_W_READY_AT_S, r->ready_at, now);
      return;
    case SK_LIFE_ALMOST:
      instead(f, FACE_WARM_UP, SK_W_WARMING_UP);
      f->warm = 960;
      strncpy(f->detail, sk_word(SK_W_ALMOST_READY), sizeof f->detail - 1);
      return;
    case SK_LIFE_ENDED:
      instead(f, FACE_SENSOR_ENDED, SK_W_SENSOR_ENDED);
      break;
    case SK_LIFE_NONE:
      if (r->read_at == SK_NIL) {
        instead(f, FACE_SET_UP, SK_W_SET_UP_SUKRARA);
        strncpy(f->detail, sk_word(SK_W_ON_YOUR_PHONE), sizeof f->detail - 1);
        return;
      }
      // fall through
    default:
      instead(f, FACE_NO_READINGS, SK_W_NO_READINGS);
  }
  if (r->sensor == SK_LIFE_ENDED && end != SK_NIL) {
    at_text(f->detail, sizeof f->detail, SK_W_AT_S, end - d->skew, now);
  } else if (r->read_at != SK_NIL) {
    at_text(f->detail, sizeof f->detail, SK_W_SINCE_S, r->read_at, now);
  }
}

static void chart(Face *f, const SkPayload *p, const SkReading *r, int32_t t) {
  static int16_t back[FACE_SLOTS - 1];
  f->past[0] = r->mgdl;
  int n = sk_history(&p->hist, back, FACE_SLOTS - 1);
  for (int k = 1; k <= n; k++) f->past[k] = back[n - k];
  for (int i = (p->tx.t_n < p->tx.k_n ? p->tx.t_n : p->tx.k_n) - 1; i >= 0 && f->marks < FACE_MARKS; i--) {
    int32_t ago = (t - p->tx.t[i]) / 60;
    if (ago < 0 || ago >= FACE_HOURS * 60) continue;
    f->mark[f->marks].ago = ago;
    f->mark[f->marks++].kind = p->tx.k[i];
  }
}

void face_now(Face *f, const PbData *d, int32_t now, bool night) {
  static SkReading r;
  *f = (Face){.night = night};
  time_t t = now;
  struct tm *tm = localtime(&t);
  time_text(f->clock, sizeof f->clock, tm);
  date_text(f->date, sizeof f->date, tm);
  if (!d->any) {
    instead(f, FACE_WAITING, SK_W_WAITING);
    strncpy(f->detail, sk_word(SK_W_FOR_YOUR_PHONE), sizeof f->detail - 1);
    return;
  }
  const SkPayload *p = &d->payload;
  sk_reading(&r, p, d->skew, now);
  f->mmol = p->unit;
  f->mgdl = r.mgdl == SK_NIL ? 0 : r.mgdl;
  f->age = r.age_s == SK_NIL ? 0 : r.age_s / 60;
  uint8_t update = sk_update(d->version);
  if (!value_now(&f->value, p, &r)) {
    if (update == SK_UPDATE_NONE) {
      sensor(f, d, &r, now);
      if (f->state != FACE_WARM_UP && f->state != FACE_SET_UP && r.chart) chart(f, p, &r, now + d->skew);
      return;
    }
    instead(f, FACE_NO_READINGS, update == SK_UPDATE_APP ? SK_W_UPDATE_THIS_FACE : SK_W_UPDATE_SUKRARA);
    if (update == SK_UPDATE_PHONE) strncpy(f->detail, sk_word(SK_W_ON_YOUR_PHONE), sizeof f->detail - 1);
    return;
  }
  if (update != SK_UPDATE_NONE) { // its head alone could be read
    f->line[0] = (Part){.icon = -1, .mark = -1};
    strncpy(f->line[0].t, sk_word(update == SK_UPDATE_APP ? SK_W_UPDATE_THIS_FACE : SK_W_UPDATE_SUKRARA), sizeof f->line[0].t - 1);
    f->parts = 1;
    f->says = true;
    return;
  }
  uint16_t rings = sk_rings(p, &r);
  f->rings = rings & ~(1 << SK_RING_K_NO_DATA);
  f->parts = status(f->line, p, &r, rings);
  f->says = f->parts;
  if (!f->parts) f->parts = since(f->line, &r);
  chart(f, p, &r, now + d->skew);
}

int32_t face_turns_old(const PbData *d, int32_t now) {
  const SkG *g = &d->payload.g;
  if (!d->any || !g->on) return 0;
  int32_t at = (g->old != SK_NIL && g->old > g->t ? g->old : g->t + SK_OLD_S + 1) - d->skew;
  return at > now ? at : 0;
}

int face_past(const Face *f, int ago) {
  int back = ago - f->age, k = back / 5, i = back % 5;
  if (back < 0 || k >= FACE_SLOTS) return 0;
  int a = f->past[k], b = k + 1 < FACE_SLOTS ? f->past[k + 1] : 0;
  if (a && b) return a + (b - a) * i / 5;
  return i <= 2 ? a : b;
}
