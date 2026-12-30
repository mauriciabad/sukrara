// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#include "sk_outbox.h"

#include <stdio.h>
#include <string.h>

#include "sk_sign.h"

#define SIGNED_MOST 112

static void hex(char *out, const uint8_t *b, int n) {
  static const char digit[] = "0123456789abcdef";
  for (int i = 0; i < n; i++) {
    *out++ = digit[b[i] >> 4];
    *out++ = digit[b[i] & 15];
  }
}

static void uuid(char out[37], const uint8_t id[16]) {
  hex(out, id, 4);
  out[8] = out[13] = out[18] = out[23] = '-';
  hex(out + 9, id + 4, 2);
  hex(out + 14, id + 6, 2);
  hex(out + 19, id + 8, 2);
  hex(out + 24, id + 10, 6);
  out[36] = 0;
}

static void drop(SkOutbox *o, int i) {
  o->n--;
  memmove(&o->items[i], &o->items[i + 1], (o->n - i) * sizeof o->items[0]);
}

static int find(const SkOutbox *o, const uint8_t id[16]) {
  for (int i = 0; i < o->n; i++) {
    if (!memcmp(o->items[i].id, id, 16)) return i;
  }
  return -1;
}

const SkItem *sk_outbox_find(const SkOutbox *o, const uint8_t id[16]) {
  int i = find(o, id);
  return i < 0 ? NULL : &o->items[i];
}

void sk_outbox_seen(SkOutbox *o, int i) {
  if (i < 0 || i >= o->lost_n) return;
  o->lost_n--;
  memmove(&o->lost[i], &o->lost[i + 1], (o->lost_n - i) * sizeof o->lost[0]);
}

// [it] leaves without being done
static void lose(SkOutbox *o, const SkItem *it, uint8_t why) {
  if (o->lost_n >= SK_LOST_MOST) { // the oldest makes room, but no dose for a mute
    int i = 0;
    while (i < o->lost_n && o->lost[i].what == SK_ASK_ENTRY) i++;
    if (i == o->lost_n && it->what != SK_ASK_ENTRY) return;
    sk_outbox_seen(o, i < o->lost_n ? i : 0);
  }
  SkLost *l = &o->lost[o->lost_n++];
  l->what = it->what;
  l->act = it->act;
  l->side = it->side;
  l->k = it->k;
  l->why = why;
  l->at = it->at;
  memcpy(l->id, it->id, sizeof l->id);
  memcpy(l->amount, it->amount, sizeof l->amount);
}

static bool silences(const SkItem *it) { return it->what == SK_ASK_MUTE && (it->act == SK_MUTE_DO_MUTE || it->act == SK_MUTE_DO_LESS); }

static bool again(SkOutbox *o, uint8_t wait) {
  bool any = false;
  for (int i = 0; i < o->n; i++) {
    if (o->items[i].wait != wait) continue;
    o->items[i].wait = SK_WAIT_SEND;
    any = true;
  }
  return any;
}

#if SK_PROFILES & 2
// whether the phone's list has the entry whose id begins with these 4 bytes
static bool logged(const SkPayload *p, const uint8_t id[4]) {
  char h[8];
  hex(h, id, 4);
  for (int i = 0; i < p->tx.i_n; i++) {
    if (!memcmp(p->tx.i[i], h, 8)) return true;
  }
  return false;
}
#endif

bool sk_outbox_received(SkOutbox *o, const SkPayload *p, SkRead how, int32_t now) {
  if (how == SK_BAD) return false;
  int32_t lead = p->sent - now;
  bool changed = lead != o->lead;
  o->lead = lead;
  if (how != SK_OK) return changed;
  changed |= again(o, SK_WAIT_UPDATE);
#if SK_PROFILES & 2
  if (p->key_on && (!o->has_key || memcmp(o->key, p->key, 32))) {
    memcpy(o->key, p->key, 32);
    o->has_key = 1;
    // What a new key finds here waited for it, not for the phone to be near: the person may have logged it there meanwhile, so
    // the entry says so and the phone asks (README "What waited for a key"). Not one with the phone's question: they answer it now.
    for (int i = 0; i < o->n; i++) {
      if (o->items[i].sent) o->items[i].sent = SK_SENT_BEFORE;
      if (o->items[i].what == SK_ASK_ENTRY && o->items[i].wait != SK_WAIT_PERSON) o->items[i].late = 1;
      // and what silences was pressed for the glucose this watch showed, maybe another person's: its time is up (sk_outbox_expire)
      if (silences(&o->items[i])) o->items[i].pressed = now - SK_MUTE_LATE_S - 1;
    }
    again(o, SK_WAIT_KEY);
    changed = true;
  }
  for (int i = o->n - 1; i >= 0; i--) {
    if (o->items[i].what != SK_ASK_ENTRY || !logged(p, o->items[i].id)) continue;
    drop(o, i);
    changed = true;
  }
  for (int i = o->lost_n - 1; i >= 0; i--) { // logged after all, on the phone
    if (o->lost[i].what != SK_ASK_ENTRY || !logged(p, o->lost[i].id)) continue;
    sk_outbox_seen(o, i);
    changed = true;
  }
#endif
  return changed;
}

// a new item, or NULL when the outbox is full: an entry waiting is never dropped for another
static SkItem *add(SkOutbox *o, uint8_t what) {
  if (o->n >= SK_OUTBOX_MOST) return NULL;
  SkItem *it = &o->items[o->n++];
  memset(it, 0, sizeof *it);
  it->what = what;
  return it;
}

// a UUID v4 of its own. The watch has no source of chance to trust alone: the phone's key, the count and the clock together
// never repeat.
static void new_id(SkOutbox *o, uint8_t id[16], uint32_t seed) {
  SkHash s;
  uint8_t h[32];
  o->made++;
  sk_hash_start(&s);
  sk_hash_add(&s, o->key, sizeof o->key);
  sk_hash_add(&s, &o->made, sizeof o->made);
  sk_hash_add(&s, &seed, sizeof seed);
  sk_hash_end(&s, h);
  memcpy(id, h, 16);
  id[6] = (id[6] & 0x0f) | 0x40;
  id[8] = (id[8] & 0x3f) | 0x80;
}

const SkItem *sk_outbox_entry(SkOutbox *o, uint8_t kind, int32_t tenths, int32_t at, int32_t now, uint32_t seed) {
  if (tenths <= 0 || tenths > 99999) return NULL;
  SkItem *it = add(o, SK_ASK_ENTRY);
  if (!it) return NULL;
  new_id(o, it->id, seed);
  it->k = kind;
  it->at = at;
  it->pressed = now;
  // as the phone stores it: carbs in whole grams, insulin with one decimal at most
  if (kind == SK_ENTRY_K_CARBS || tenths % 10 == 0) {
    snprintf(it->amount, sizeof it->amount, "%d", (int)(tenths / 10));
  } else {
    snprintf(it->amount, sizeof it->amount, "%d.%d", (int)(tenths / 10), (int)(tenths % 10));
  }
  return it;
}

// muting and how often it repeats are two things: a word on one leaves the other
static bool same_word(const SkItem *it, uint8_t act, uint8_t side) {
  return it->what == SK_ASK_MUTE && it->side == side && (it->act <= SK_MUTE_DO_UNMUTE) == (act <= SK_MUTE_DO_UNMUTE);
}

const SkItem *sk_outbox_mute(SkOutbox *o, uint8_t act, uint8_t side, uint8_t min, int32_t now, uint32_t seed) {
  for (int i = o->n - 1; i >= 0; i--) {
    if (!o->items[i].sent && same_word(&o->items[i], act, side)) drop(o, i);
  }
  SkItem *it = add(o, SK_ASK_MUTE);
  if (!it) return NULL;
  new_id(o, it->id, seed);
  it->act = act;
  it->side = side;
  it->min = min;
  it->at = it->pressed = now;
  return it;
}

const SkItem *sk_outbox_undo(SkOutbox *o, const SkItem *entry, int32_t now) {
  SkItem of = *entry; // it may be one of these
  SkItem *it = add(o, SK_ASK_UNDO);
  if (!it) return NULL;
  *it = of;
  it->what = SK_ASK_UNDO;
  it->wait = SK_WAIT_SEND;
  it->sent = 0;
  it->pressed = now;
  return it;
}

bool sk_outbox_cancel(SkOutbox *o, const uint8_t id[16], int32_t now, uint32_t seed) {
  int i = find(o, id);
  if (i < 0) return true;
  SkItem *it = &o->items[i];
  if (!it->sent) {
    drop(o, i);
    return true;
  }
  if (it->what == SK_ASK_ENTRY) {
    it->what = SK_ASK_UNDO;
    it->unsure = 1;
    if (it->wait == SK_WAIT_PERSON) it->wait = SK_WAIT_SEND;
  } else if (silences(it)) {
    it->act = it->act == SK_MUTE_DO_MUTE ? SK_MUTE_DO_UNMUTE : SK_MUTE_DO_USUAL;
    it->min = 0;
    it->sent = 0;
    new_id(o, it->id, seed);
  }
  it->pressed = now;
  return false;
}

bool sk_outbox_expire(SkOutbox *o, int32_t now, bool went, SkNote *note) {
  for (int i = 0; i < o->n; i++) {
    if (!silences(&o->items[i]) || now - o->items[i].pressed <= SK_MUTE_LATE_S || (o->items[i].sent && !went)) continue;
    note->said = SK_SAID_WHEN;
    note->it = o->items[i];
    lose(o, &note->it, SK_SAID_WHEN);
    drop(o, i);
    return true;
  }
  return false;
}

void sk_outbox_went(SkOutbox *o, const uint8_t id[16]) {
  int i = find(o, id);
  if (i >= 0) o->items[i].sent = 1;
}

void sk_outbox_pen(SkOutbox *o, const uint8_t id[16], bool anyway) {
  int i = find(o, id);
  if (i < 0 || o->items[i].wait != SK_WAIT_PERSON) return;
  if (!anyway) {
    drop(o, i);
    return;
  }
  o->items[i].f = 1;
  o->items[i].wait = SK_WAIT_SEND;
}

const SkItem *sk_outbox_next(const SkOutbox *o) {
  if (!o->has_key) return NULL;
  for (int i = 0; i < o->n; i++) {
    const SkItem *it = &o->items[i];
    if (it->wait != SK_WAIT_SEND) continue;
    if (it->what == SK_ASK_UNDO && find(o, it->id) != i) continue; // its entry is still here, before it
    return it;
  }
  return NULL;
}

uint16_t sk_signed(const SkItem *it, int32_t lead, int32_t s, char *out) {
  static const char *const kinds[] = {"rapid", "long", "carbs"};
  static const char *const acts[] = {"mute", "unmute", "less", "usual"};
  static const char *const sides[] = {"all", "low", "high"};
  char id[37];
  uuid(id, it->id);
  if (it->what == SK_ASK_ENTRY) {
    return snprintf(out, SIGNED_MOST, "%s|%s|%s|%d|%d|%d|%d", id, kinds[it->k], it->amount, (int)(it->at + lead), (int)s,
                    it->f, it->late);
  }
  if (it->what == SK_ASK_MUTE) {
    return snprintf(out, SIGNED_MOST, "%s|%s|%s|%d|%d|%d", id, acts[it->act], sides[it->side], it->min, (int)s,
                    (int)(it->pressed + lead));
  }
  return snprintf(out, SIGNED_MOST, "%s|%d", id, (int)s);
}

static uint8_t *put32(uint8_t *b, int32_t v) {
  for (int i = 0; i < 4; i++) *b++ = (uint32_t)v >> (8 * i);
  return b;
}

static int32_t get32(const uint8_t *b) {
  return (int32_t)((uint32_t)b[0] | (uint32_t)b[1] << 8 | (uint32_t)b[2] << 16 | (uint32_t)b[3] << 24);
}

uint16_t sk_ask(uint8_t profile, uint8_t *out) {
  out[0] = SK_VERSION;
  out[1] = SK_ASK_ASK;
  out[2] = profile;
  return 3;
}

uint16_t sk_outbox_request(const SkOutbox *o, const SkItem *it, int32_t now, uint8_t *out) {
  int32_t s = now + o->lead;
  uint8_t *b = out;
  *b++ = SK_VERSION;
  *b++ = it->what;
  memcpy(b, it->id, 16);
  b = put32(b + 16, s);
  if (it->what == SK_ASK_ENTRY) {
    *b++ = it->k;
    b = put32(b, it->at + o->lead);
    *b++ = it->f;
    *b++ = it->late;
    uint8_t n = strlen(it->amount);
    *b++ = n;
    memcpy(b, it->amount, n);
    b += n;
  } else if (it->what == SK_ASK_MUTE) {
    *b++ = it->act;
    *b++ = it->side;
    *b++ = it->min;
    b = put32(b, it->pressed + o->lead);
  }
  char text[SIGNED_MOST];
  uint16_t n = sk_signed(it, o->lead, s, text);
  sk_sign(o->key, text, n, b);
  return (uint16_t)(b + 32 - out);
}

// whether [said] can be about [it]: a late second answer about an entry must not end the undo that has its id
static bool about(const SkItem *it, uint8_t said) {
  switch (said) {
    case SK_SAID_STORED:
    case SK_SAID_PEN:
    case SK_SAID_AMOUNT:
    case SK_SAID_KIND:
      return it->what == SK_ASK_ENTRY;
    case SK_SAID_KNOWN:
    case SK_SAID_WHEN:
      return it->what != SK_ASK_UNDO;
    case SK_SAID_UNKNOWN:
    case SK_SAID_FOREIGN:
    case SK_SAID_GONE:
      return it->what == SK_ASK_UNDO;
    case SK_SAID_DONE:
      return it->what != SK_ASK_ENTRY;
    case SK_SAID_ACTION:
      return it->what == SK_ASK_MUTE;
    default:
      return said <= SK_SAID_BAD;
  }
}

bool sk_outbox_answer(SkOutbox *o, const uint8_t *b, uint16_t n, int32_t now, SkNote *note, uint8_t *other) {
  note->said = SK_NOTHING;
  *other = SK_VERSION;
  if (n < 18) return false;
  int i = find(o, b + 2);
  if (i < 0) return false;
  SkItem *it = &o->items[i];
  uint8_t said = b[1];
  if (b[0] != SK_VERSION || said == SK_SAID_V) { // it waits until a payload of this version comes
    *other = b[0];
    it->wait = SK_WAIT_UPDATE;
    return false;
  }
  if (!about(it, said)) return false;
  if (said == SK_SAID_SIG) { // about the key before this one, when the payload with the new one crossed it: no other comes
    it->wait = it->sent == SK_SENT_BEFORE ? SK_WAIT_SEND : SK_WAIT_KEY;
    return true;
  }
  if (said == SK_SAID_CLOCK) {
    if (n < 22 || o->clock_tries >= SK_CLOCK_TRIES) return false;
    o->clock_tries++;
    o->lead = get32(b + 18) - now;
    return true;
  }
  if (said == SK_SAID_PEN) {
    if (n < 26) return false;
    it->wait = SK_WAIT_PERSON;
    it->pen_t = get32(b + 18) - o->lead; // the watch's clock, as `at`
    it->pen_a = get32(b + 22);
    note->said = said;
    note->it = *it;
    return true;
  }
  note->it = *it;
  drop(o, i);
  // an undo of what is deleted already, or never arrived, is done
  if (said == SK_SAID_GONE || said == SK_SAID_UNKNOWN) said = SK_SAID_DONE;
  if (said != SK_SAID_STORED && said != SK_SAID_KNOWN && said != SK_SAID_DONE) lose(o, &note->it, said);
  note->said = said;
  return true;
}
