// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// The contracts' cases (gen/sk_cases.c) over the watch's rules, on a computer: apps/pebble/test/run.sh. No Pebble here.
#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "sk_cases.h"
#include "sk_outbox.h"
#include "sk_reading.h"
#include "sk_sign.h"

static int checks, wrong;
static const char *at = "";

static void is(const char *what, int32_t got, int32_t want) {
  checks++;
  if (got == want) return;
  wrong++;
  printf("FAIL %s: %s is %d, should be %d\n", at, what, (int)got, (int)want);
}
static void near(const char *what, int32_t got, int32_t want, int32_t by) {
  checks++;
  if (got != SK_NIL && want != SK_NIL && abs(got - want) <= by) return;
  if (got == want) return;
  wrong++;
  printf("FAIL %s: %s is %d, should be about %d\n", at, what, (int)got, (int)want);
}
static void says(const char *what, const char *got, const char *want) {
  checks++;
  if (!strcmp(got, want)) return;
  wrong++;
  printf("FAIL %s: %s is \"%s\", should be \"%s\"\n", at, what, got, want);
}
static void bytes(const char *what, const uint8_t *got, int n, const uint8_t *want, int m) {
  checks++;
  if (n == m && !memcmp(got, want, n)) return;
  wrong++;
  printf("FAIL %s: %s: %d bytes, should be %d; first unlike at %d\n", at, what, n, m, (int)({
           int i = 0;
           while (i < n && i < m && got[i] == want[i]) i++;
           i;
         }));
}

// ---- the payload ----
typedef struct {
  const int32_t *want;
  int n, i, bad;
} Flat;
static void each(void *c, int32_t v) {
  Flat *f = c;
  if (f->i >= f->n || f->want[f->i] != v) {
    if (!f->bad) printf("FAIL %s: value %d is %d, should be %d\n", at, f->i, (int)v, f->i < f->n ? (int)f->want[f->i] : 0);
    f->bad = 1;
  }
  f->i++;
}

static char *slots(char *b, const SkText *h) {
  static int16_t v[SK_MESSAGE];
  int n = sk_history(h, v, SK_MESSAGE);
  char *o = b;
  *o = 0;
  for (int i = 0; i < n; i++) o += v[i] ? sprintf(o, "%s%d", i ? "," : "", v[i]) : sprintf(o, "%s-", i ? "," : "");
  return b;
}

static void look(const SkPayload *p, const SkLook *l) {
  static char b[8192];
  SkReading r;
  int32_t skew = sk_skew(p->sent, l->received);
  sk_reading(&r, p, skew, l->at);
  for (int i = 0; i < l->wants; i++) {
    const SkCheck *w = &l->want[i];
    b[0] = 0;
    switch (w->key) {
      case CK_GLUCOSE: is("glucose", r.mgdl, w->n); break;
      case CK_AGE: near("age", r.age_s, w->n, 3); break;
      case CK_FRESHNESS: is("freshness", r.look, w->n); break;
      case CK_RING: is("ring", sk_rings(p, &r), w->n); break;
      case CK_RATE: is("rate", r.rate, w->n); break;
      case CK_DEG: is("deg", r.deg, w->n); break;
      case CK_TREND: is("trend", r.rate != SK_NIL, w->n); break;
      case CK_DOUBLE: is("double", r.doubled, w->n); break;
      case CK_UNIT: is("unit", p->unit, w->n); break;
      case CK_BANDS:
        for (int j = 0; j < 6; j++) sprintf(b + strlen(b), "%s%d", j ? "," : "", p->bands[j]);
        says("bands", b, w->s);
        break;
      case CK_HISTORY: says("history", slots(b, &p->hist), w->s); break;
      case CK_STATUS: is("status", r.status, w->n); break;
      case CK_SIDE: is("side", r.side, w->n); break;
      case CK_LEFT: is("left", r.left, w->n); break;
      case CK_LAST:
        for (int j = 0; r.last && j < r.last->items_n; j++) {
          const SkLastItems *x = &r.last->items[j];
          sprintf(b + strlen(b), "%s%s:%d", j ? "," : "", x->k == SK_LAST_ITEMS_K_RAPID ? "rapid" : "carbs", (int)x->a);
        }
        says("last", b, w->s);
        break;
      case CK_LAST_AGO: is("lastAgo", (r.now - r.last_at) / 60, w->n); break;
      case CK_SENSOR: is("sensor", r.sensor, w->n); break;
      case CK_WARM: near("warm", r.warm, w->n, 5); break;
      case CK_READY: is("ready", r.ready_at, w->n); break;
      case CK_SENSOR_LIFE: near("sensorLife", r.life_s, w->n, 4400); break; // a decimal of a day
      case CK_SENSOR_LEFT: near("sensorLeft", r.left_s, w->n, 190); break; // a decimal of an hour
      case CK_TIR: is("tir", r.tir, w->n); break;
      case CK_PUMP: is("pump", r.pump_at != SK_NIL, w->n); break;
      case CK_IOB: is("iob", r.iob, w->n); break;
      case CK_IOB_AGO: is("iobAgo", (r.now - r.pump_at) / 60, w->n); break;
      case CK_IOB_OLD: is("iobOld", r.iob_old, w->n); break;
      case CK_IOB_TEXT: says("iobText", r.iob == SK_NIL ? "" : sk_units(b, r.iob), w->s); break;
      case CK_MODE: is("mode", r.mode, w->n); break;
      case CK_MODE_WORD:
        sprintf(b, "%.*s", r.word.n, r.word.n ? r.word.s : "");
        says("modeWord", b, w->s);
        break;
      default: is("a key check.c doesn't know", w->key, -1);
    }
  }
}

static uint8_t *copy(const uint8_t *b, int n) { // on the heap at its own size, so that a read past its end is caught
  uint8_t *c = malloc(n ? n : 1);
  memcpy(c, b, n);
  return c;
}

static void payloads(void) {
  static SkPayload p;
  for (int i = 0; i < SK_CASES_N; i++) {
    const SkCase *c = &SK_CASES[i];
    at = c->name;
    uint8_t *b = copy(c->b, c->n);
    is("read", sk_read(b, c->n, c->profile, &p), SK_OK);
    Flat f = {c->flat, c->flats, 0, 0};
    sk_flat(&p, each, &f);
    is("values as sent", f.bad, 0);
    is("how many values", f.i, c->flats);
    is("treatments", c->profile == SK_PROFILE_APP ? sk_treatments(&p) : 0, c->profile == SK_PROFILE_APP ? p.tx.t_n : 0);
    for (int j = 0; j < c->looks; j++) {
      at = c->look[j].name ? c->look[j].name : c->name;
      look(&p, &c->look[j]);
    }
    at = c->name;
    is("another profile", sk_read(b, c->n, (c->profile + 1) % 3, &p), SK_BAD);
    for (int n = 0; n < c->n; n++) { // cut anywhere: never half a payload
      uint8_t *cut = copy(b, n);
      if (sk_read(cut, n, c->profile, &p) != SK_BAD) is("cut at", n, -1);
      checks++;
      free(cut);
    }
    uint8_t *more = malloc(c->n + 1);
    memcpy(more, b, c->n);
    more[c->n] = 0;
    is("with a byte more", sk_read(more, c->n + 1, c->profile, &p), SK_BAD);
    free(more);
    free(b);
  }
  for (int i = 0; i < SK_OTHERS_N; i++) {
    const SkOther *o = &SK_OTHERS[i];
    at = o->name;
    static uint8_t b[SK_HEAD + 9];
    memcpy(b, o->b, SK_HEAD);
    memset(b + SK_HEAD, 0xff, 9); // whatever that version says after the head
    is("another version", sk_read(b, sizeof b, SK_PROFILE_FACE, &p), SK_OTHER);
    is("its glucose's time", p.g.on ? p.g.t : SK_NIL, o->t);
    is("its glucose", p.g.on ? p.g.v : SK_NIL, o->v);
    is("no history", p.hist.n, 0);
    is("no status", p.st.k, 0);
    is("which to update", sk_update(p.v), o->update);
    SkReading r;
    sk_reading(&r, &p, 0, o->t == SK_NIL ? 0 : o->t + SK_OLD_S + 1);
    is("no arrow", r.arrow, 0);
    if (o->t != SK_NIL) is("it ages all the same", r.look, SK_STRUCK);
  }
  at = "the order of messages";
  for (int i = 0; i < SK_ORDERS_N; i++) is("replaces", sk_replaces(SK_ORDERS[i].stored, SK_ORDERS[i].incoming, SK_ORDERS[i].watch), SK_ORDERS[i].replaces);
}

// ---- damaged messages: whatever comes, the decoder and the rules stay inside it (the address and undefined-behaviour checks) ----
static uint32_t dice = 1;
static uint32_t roll(void) {
  dice ^= dice << 13;
  dice ^= dice >> 17;
  return dice ^= dice << 5;
}
static void damaged(void) {
  static SkPayload p;
  static int16_t v[SK_MESSAGE];
  int taken = 0;
  at = "a damaged message";
  for (int i = 0; i < SK_CASES_N; i++) {
    const SkCase *c = &SK_CASES[i];
    for (int k = 0; k < 20000; k++) {
      int n = roll() % 4 ? c->n : (int)(roll() % (c->n + 1));
      uint8_t *b = copy(c->b, n);
      for (int j = roll() % 4; n && j >= 0; j--) b[roll() % n] = roll();
      if (sk_read(b, n, c->profile, &p) != SK_BAD) {
        SkReading r;
        taken++;
        sk_reading(&r, &p, sk_skew(p.sent, SK_CASES[0].look[0].at), SK_CASES[0].look[0].at + (int32_t)(roll() % 100000));
        sk_history(&p.hist, v, SK_MESSAGE);
        sk_rings(&p, &r);
        sk_level(&p, r.mgdl);
        Flat f = {NULL, 0, 0, 1};
        sk_flat(&p, each, &f);
      }
      free(b);
    }
  }
  checks++;
  printf("%d damaged messages, %d of them still payloads\n", SK_CASES_N * 20000, taken);
}

// ---- texts, steps, the chart, what rings ----
static void words(void) {
  char b[8192];
  at = "a history";
  for (int i = 0; i < SK_HISTS_N; i++) {
    SkText h = {SK_HISTS[i].hist, strlen(SK_HISTS[i].hist)};
    says("slots", slots(b, &h), SK_HISTS[i].slots);
  }
  at = "contracts/settings/units.json";
  for (int i = 0; i < SK_TEXTS_N; i++) says("a value", sk_text(b, SK_TEXTS[i].v, SK_TEXTS[i].kind), SK_TEXTS[i].s);
  for (int v = 40; v <= 400; v++) { // half away from zero on the exact quotient
    char want[SK_WORD];
    snprintf(want, sizeof want, "%.1f", floor(v / 18.0182 * 10 + 0.5) / 10);
    says("mmol/L", sk_text(b, v, true), want);
  }
  says("LO", sk_text(b, 39, true), "LO");
  says("HI", sk_text(b, 401, false), "HI");
  at = "contracts/treatments/amounts.json";
  for (int i = 0; i < SK_AMOUNTS_N; i++) says("an amount", sk_amount(b, SK_AMOUNTS[i].v, SK_AMOUNTS[i].kind), SK_AMOUNTS[i].s);
  at = "contracts/pump/cases/amounts.json";
  for (int i = 0; i < SK_UNITS_N; i++) says("active insulin", sk_units(b, SK_UNITS[i].v), SK_UNITS[i].s);

  at = "contracts/graph/freshness/freshness.json";
  const int32_t t = 1794823776;
  for (int i = 0; i < SK_FRESHES_N; i++) {
    const SkFresh *f = &SK_FRESHES[i];
    static SkPayload p;
    memset(&p, 0, sizeof p);
    p.g.on = f->age != SK_NIL;
    p.g.t = t;
    p.g.v = f->v;
    p.g.deg = f->arrow ? 0 : SK_NIL;
    p.g.old = f->stale == SK_NIL ? SK_NIL : t + f->stale + 1;
    SkReading r;
    sk_reading(&r, &p, 0, p.g.on ? t + f->age : t);
    is("look", r.look, f->look);
    is("arrow", r.arrow, f->arrow);
    if (r.look >= SK_STRUCK) {
      p.g.deg = 0;
      sk_reading(&r, &p, 0, p.g.on ? t + f->age : t);
      is("an old value's arrow", r.arrow, 0);
    }
  }

  at = "contracts/watchface/payload/rings.json";
  for (int i = 0; i < SK_RINGS_N; i++) {
    const SkRings *c = &SK_RINGS[i];
    static SkPayload p;
    memset(&p, 0, sizeof p);
    p.g.on = c->age != SK_NIL;
    p.g.t = t;
    p.g.v = 62;
    p.g.old = c->old == SK_NIL ? SK_NIL : t + c->old;
    for (int k = 0; k < 16; k++) {
      if (c->ring >> k & 1) p.ring[p.ring_n++].k = k;
    }
    SkReading r;
    for (int32_t skew = 0; skew <= 120; skew += 120) { // the watch's clock 2 min behind: the phone's counts
      sk_reading(&r, &p, skew, (p.g.on ? t + c->age : t) - skew);
      is(c->name, sk_rings(&p, &r), c->rings);
    }
  }
  // what is announced comes in words of its own, whatever `ring` has
  SkAnnounce a;
  is("two kinds", sk_announce((const uint8_t[]){1 << SK_RING_K_LOW | 1 << SK_RING_K_NO_DATA, 0}, 2, &a), 1);
  is("two kinds, how", a.kinds == (1 << SK_RING_K_LOW | 1 << SK_RING_K_NO_DATA) && !a.repeats && !a.sound && !a.through_quiet, 1);
  is("how", sk_announce((const uint8_t[]){1, 5}, 2, &a) && a.repeats && !a.sound && a.through_quiet, 1);
  is("none", sk_announce((const uint8_t[]){0, 7}, 2, &a), 0);
  is("cut", sk_announce((const uint8_t[]){1}, 1, &a), 0);
  is("longer", sk_announce((const uint8_t[]){1, 0, 0}, 3, &a) || a.kinds, 0);

  at = "the chart";
  is("now", sk_across(0, 10800, 200), 200);
  is("the window's start", sk_across(10800, 10800, 200), 0);
  is("before it", sk_across(10801, 10800, 200), -1);
  is("slot 144", sk_slot_min(144), 720);
  is("slot 216", sk_slot_min(216), 1440);
  is("its foot", sk_up(39, 100), 0);
  is("its top", sk_up(401, 100), 100);
#define HEIGHT(g) (1.509 * (pow(log(g), 1.084) - 5.381))
  for (int v = 40; v <= 300; v++) near("Kovatchev's height", sk_up(v, 1000), (int32_t)lround(1000 * (HEIGHT(v) - HEIGHT(40)) / (HEIGHT(300) - HEIGHT(40))), 8);
}

// ---- the writes ----
static void unhex(uint8_t *out, const char *s, int n) {
  for (int i = 0; i < n; i++) sscanf(s + 2 * i, "%2hhx", &out[i]);
}
static void id_of(uint8_t id[16], const char *s) {
  for (int i = 0; i < 16; s++) {
    if (*s == '-') continue;
    sscanf(s++, "%2hhx", &id[i++]);
  }
}

#define WATCH 1000 // a watch whose clock is far off: the lead makes it the phone's
static SkItem item_of(const SkWrite *w) {
  const int32_t lead = w->s - WATCH;
  SkItem it = {.what = w->what, .k = w->k, .f = w->f, .late = w->late, .act = w->do_, .side = w->side, .min = w->min, .at = w->t - lead,
               .pressed = w->c - lead};
  id_of(it.id, w->id);
  if (w->a) strcpy(it.amount, w->a);
  return it;
}

static void writes(void) {
  uint8_t out[SK_REQUEST_MOST], other;
  SkNote note;
  at = "RFC 4231, test 2, with its key filled to 32 bytes";
  uint8_t key[32] = "Jefe", mac[32], want[32];
  unhex(want, "5bdcc146bf60754e6a042426089575c75a003f089d2739839dec58b964ec3843", 32);
  sk_sign(key, "what do ya want for nothing?", 28, mac);
  bytes("signature", mac, 32, want, 32);
  for (int i = 0; i < SK_WRITES_N; i++) {
    const SkWrite *w = &SK_WRITES[i];
    at = w->name;
    static SkOutbox o;
    memset(&o, 0, sizeof o);
    o.has_key = 1;
    unhex(o.key, SK_CASE_KEY, 32);
    o.items[o.n++] = item_of(w);
    const int32_t now = WATCH;
    o.lead = w->s - now;
    char text[112];
    sk_signed(&o.items[0], o.lead, w->s, text);
    if (w->request[0] == SK_VERSION) says("signed", text, w->signed_); // else what an app of another version sent
    const SkItem *it = sk_outbox_next(&o);
    is("it goes", it == &o.items[0], 1);
    if (!it) continue;
    int n = sk_outbox_request(&o, it, now, out);
    is("its length", n, w->request_n);
    int skip = w->request[0] == SK_VERSION ? 0 : 1;
    bytes("request", out + skip, (w->sound ? n : n - 32) - skip, w->request + skip, (w->sound ? w->request_n : w->request_n - 32) - skip);

    uint8_t *a = copy(w->answer, w->answer_n);
    uint8_t said = a[1];
    bool go = sk_outbox_answer(&o, a, w->answer_n, now, &note, &other);
    if (said == SK_SAID_V) {
      is("another version: it stays", o.n, 1);
      is("and waits for an update", o.items[0].wait, SK_WAIT_UPDATE);
    } else if (said == SK_SAID_SIG) {
      is("a wrong key: it stays", o.items[0].wait, SK_WAIT_KEY);
    } else if (said == SK_SAID_CLOCK) {
      is("the phone's clock is taken", now + o.lead, 1794823776); // the files' `now`
      is("and it goes again", sk_outbox_next(&o) != NULL, 1);
    } else if (said == SK_SAID_PEN) {
      is("the person is asked", o.items[0].wait == SK_WAIT_PERSON && note.said == SK_SAID_PEN, 1);
      is("nothing goes meanwhile", sk_outbox_next(&o) == NULL, 1);
      is("the pen's amount", o.items[0].pen_a, 4000);
      sk_outbox_pen(&o, o.items[0].id, true);
      is("log it anyway", o.items[0].f, 1);
    } else {
      is("it leaves", o.n, 0);
      bool in = said == SK_SAID_STORED || said == SK_SAID_KNOWN;
      is("what became of it", note.said, said == SK_SAID_GONE || said == SK_SAID_UNKNOWN ? SK_SAID_DONE : said);
      is("not done, until it is seen", o.lost_n, !in && note.said != SK_SAID_DONE);
    }
    is("on with the next", go, said != SK_SAID_V);
    for (int m = 0; m < w->answer_n; m++) { // an answer cut anywhere stays inside it
      uint8_t *cut = copy(a, m);
      SkOutbox c = o;
      c.items[0] = item_of(w);
      c.n = 1;
      sk_outbox_answer(&c, cut, m, now, &note, &other);
      free(cut);
    }
    free(a);
  }

  at = "the outbox";
  static SkOutbox o;
  static SkPayload p;
  memset(&o, 0, sizeof o);
  const int32_t now = 1794823776;
  is("an entry waits without a key", sk_outbox_entry(&o, SK_ENTRY_K_RAPID, 45, now, now, 1) && sk_outbox_next(&o) == NULL, 1);
  says("its amount", o.items[0].amount, "4.5");
  is("its id is a version 4", o.items[0].id[6] >> 4, 4);
  is("no entry of nothing", sk_outbox_entry(&o, SK_ENTRY_K_RAPID, 0, now, now, 1) == NULL, 1);
  p.sent = now + 60;
  p.key_on = 1;
  is("a payload brings the key", sk_outbox_received(&o, &p, SK_OK, now), 1);
  is("and the phone's clock", o.lead, 60);
  is("now it goes", sk_outbox_next(&o) == &o.items[0], 1);
  is("and says that it waited for the key", o.items[0].late, 1);
  sk_outbox_entry(&o, SK_ENTRY_K_LONG, 140, now, now, 2);
  sk_outbox_received(&o, &p, SK_OK, now);
  is("one confirmed with the key doesn't, whatever comes", o.items[1].late, 0);
  is("nothing gone out: taken back at once", sk_outbox_cancel(&o, o.items[1].id, now, 3) && o.n == 1, 1);
  SkOutbox two = o; // the phone shows another person's glucose now, and has a key of theirs
  SkPayload theirs = p;
  SkNote left;
  theirs.key[0] ^= 1;
  sk_outbox_mute(&two, SK_MUTE_DO_MUTE, SK_MUTE_SIDE_LOW, 30, now, 4);
  sk_outbox_mute(&two, SK_MUTE_DO_UNMUTE, SK_MUTE_SIDE_HIGH, 0, now, 5);
  sk_outbox_received(&two, &p, SK_OK, now);
  is("the same key again: a mute stays", sk_outbox_expire(&two, now, false, &left), 0);
  sk_outbox_received(&two, &theirs, SK_OK, now);
  is("another key: it goes, not sent", sk_outbox_expire(&two, now, false, &left) && left.said == SK_SAID_WHEN && left.it.min == 30, 1);
  is("alone", sk_outbox_expire(&two, now, false, &left) == false && two.n == 2 && two.items[1].act == SK_MUTE_DO_UNMUTE, 1);
  o.lead = 9000; // a wrong clock for a moment
  char text[112];
  sk_signed(&o.items[0], 60, now + 60, text);
  is("the dose's time is the phone's of the moment it goes", strstr(text, "|4.5|1794823836|1794823836|0|1") != NULL, 1);
  o.lead = 60;
  sk_outbox_undo(&o, &o.items[0], now);
  is("its undo after it", sk_outbox_next(&o) == &o.items[0], 1);
  o.items[0].wait = SK_WAIT_PERSON;
  is("nor while its entry waits for the person", sk_outbox_next(&o) == NULL, 1);
  o.items[0].wait = SK_WAIT_SEND;
  uint8_t a[19] = {SK_VERSION, SK_SAID_STORED};
  memcpy(a + 2, o.items[0].id, 16);
  sk_outbox_answer(&o, a, 19, now, &note, &other);
  is("then the undo", o.n == 1 && sk_outbox_next(&o)->what == SK_ASK_UNDO, 1);
  sk_outbox_answer(&o, a, 19, now, &note, &other);
  is("a second answer about the entry doesn't end it", o.n, 1);
  a[1] = SK_SAID_DONE;
  sk_outbox_answer(&o, a, 18, now, &note, &other);
  is("its own does", o.n, 0);

  // gone out and unanswered: the phone may have it, so what takes it back goes in its place
  const SkItem *it = sk_outbox_entry(&o, SK_ENTRY_K_RAPID, 45, now, now, 4);
  memcpy(a + 2, it->id, 16);
  sk_outbox_went(&o, it->id);
  is("not simply dropped", sk_outbox_cancel(&o, a + 2, now, 5), 0);
  is("but undone there", o.n == 1 && o.items[0].what == SK_ASK_UNDO && !memcmp(o.items[0].id, a + 2, 16), 1);
  a[1] = SK_SAID_STORED;
  sk_outbox_answer(&o, a, 19, now, &note, &other);
  is("the entry's answer, late, changes nothing", o.n == 1 && note.said == SK_NOTHING, 1);
  a[1] = SK_SAID_UNKNOWN;
  sk_outbox_answer(&o, a, 18, now, &note, &other);
  is("it never got there: undone", o.n == 0 && note.said == SK_SAID_DONE, 1);

  sk_outbox_entry(&o, SK_ENTRY_K_CARBS, 300, now, now, 1);
  sk_outbox_entry(&o, SK_ENTRY_K_CARBS, 300, now, now, 1);
  says("grams", o.items[1].amount, "30");
  is("two ids", memcmp(o.items[0].id, o.items[1].id, 16) != 0, 1);
  memcpy(a + 2, o.items[1].id, 16);
  a[1] = SK_SAID_OFF;
  char first[2][9];
  for (int i = 0; i < 2; i++) sprintf(first[i], "%02x%02x%02x%02x", o.items[i].id[0], o.items[i].id[1], o.items[i].id[2], o.items[i].id[3]);
  sk_outbox_answer(&o, a, 18, now, &note, &other);
  is("refused: said until it is seen", o.lost_n == 1 && o.lost[0].why == SK_SAID_OFF, 1);
  memcpy(p.tx.i[0], first[0], 8);
  memcpy(p.tx.i[1], first[1], 8);
  p.tx.i_n = 2;
  sk_outbox_received(&o, &p, SK_OK, now);
  is("one the phone's list has already leaves", o.n, 0);
  is("and what wasn't logged is, after all", o.lost_n, 0);

  // mutes
  sk_outbox_mute(&o, SK_MUTE_DO_MUTE, SK_MUTE_SIDE_LOW, 30, now, 1);
  sk_outbox_mute(&o, SK_MUTE_DO_LESS, SK_MUTE_SIDE_LOW, 0, now, 2);
  sk_outbox_mute(&o, SK_MUTE_DO_UNMUTE, SK_MUTE_SIDE_LOW, 0, now, 3);
  is("their last word on a side; how often is another thing", o.n == 2 && o.items[0].act == SK_MUTE_DO_LESS && o.items[1].act == SK_MUTE_DO_UNMUTE, 1);
  sk_outbox_mute(&o, SK_MUTE_DO_MUTE, SK_MUTE_SIDE_HIGH, 30, now, 4);
  is("ten minutes a mute waits", sk_outbox_expire(&o, now + 600, true, &note), 0);
  is("no longer", sk_outbox_expire(&o, now + 601, true, &note) && note.said == SK_SAID_WHEN && note.it.act == SK_MUTE_DO_LESS, 1);
  is("nor the other", sk_outbox_expire(&o, now + 601, true, &note) && note.it.side == SK_MUTE_SIDE_HIGH, 1);
  is("who unmutes wants to be woken: that stays", sk_outbox_expire(&o, now + 80000, true, &note) || o.n != 1, 0);
  is("both are said, until they are seen", o.lost_n == 2 && o.lost[0].act == SK_MUTE_DO_LESS && o.lost[1].side == SK_MUTE_SIDE_HIGH, 1);
  for (int i = 0; i < 9; i++) { // more than it keeps: doses push mutes out, a mute no dose
    a[1] = SK_SAID_OFF;
    memcpy(a + 2, (i < SK_LOST_MOST ? sk_outbox_entry(&o, SK_ENTRY_K_CARBS, 300 + i * 10, now, now, 20 + i) : sk_outbox_mute(&o, SK_MUTE_DO_MUTE, SK_MUTE_SIDE_HIGH, 30, now, 20 + i))->id, 16);
    sk_outbox_answer(&o, a, 18, now, &note, &other);
  }
  is("six doses, all kept", o.lost_n == SK_LOST_MOST && o.lost[0].what == SK_ASK_ENTRY && !strcmp(o.lost[0].amount, "30") && !strcmp(o.lost[5].amount, "35"), 1);
  sk_outbox_mute(&o, SK_MUTE_DO_MUTE, SK_MUTE_SIDE_ALL, 30, now, 5);
  uint8_t id[16];
  memcpy(id, o.items[1].id, 16);
  sk_outbox_went(&o, id);
  is("a mute that may be there is ended there", sk_outbox_cancel(&o, id, now, 6), 0);
  is("under an id of its own", o.items[1].act == SK_MUTE_DO_UNMUTE && memcmp(o.items[1].id, id, 16) != 0, 1);

  while (o.n < SK_OUTBOX_MOST) sk_outbox_entry(&o, SK_ENTRY_K_RAPID, 10, now, now, o.n);
  is("full: refused, nothing dropped", sk_outbox_entry(&o, SK_ENTRY_K_RAPID, 10, now, now, 9) || o.n != SK_OUTBOX_MOST, 0);
  is("the ask", sk_ask(SK_PROFILE_APP, out), 3);
}

int main(void) {
  payloads();
  words();
  writes();
  damaged();
  printf("%d checks, %d wrong. A payload in memory: %zu bytes; a reading: %zu; the outbox: %zu\n", checks, wrong, sizeof(SkPayload), sizeof(SkReading),
         sizeof(SkOutbox));
  return wrong != 0;
}
