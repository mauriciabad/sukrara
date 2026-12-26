// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#include "sk_outbox.h"

#include <stdio.h>
#include <string.h>

#include "sk_sign.h"

#define SIGNED_MOST 100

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

static bool again(SkOutbox *o, uint8_t wait) {
  bool any = false;
  for (int i = 0; i < o->n; i++) {
    if (o->items[i].wait != wait) continue;
    o->items[i].wait = SK_WAIT_SEND;
    any = true;
  }
  return any;
}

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
    again(o, SK_WAIT_KEY);
    changed = true;
  }
  for (int i = o->n - 1; i >= 0; i--) {
    if (o->items[i].what != SK_ASK_ENTRY) continue;
    char id[8];
    hex(id, o->items[i].id, 4);
    for (int j = 0; j < p->tx.i_n; j++) {
      if (memcmp(p->tx.i[j], id, 8)) continue;
      drop(o, i);
      changed = true;
      break;
    }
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

bool sk_outbox_entry(SkOutbox *o, uint8_t kind, int32_t tenths, int32_t at, uint32_t seed) {
  if (tenths <= 0 || tenths > 99999) return false;
  SkItem *it = add(o, SK_ASK_ENTRY);
  if (!it) return false;
  new_id(o, it->id, seed);
  it->k = kind;
  it->t = at + o->lead;
  // as the phone stores it: carbs in whole grams, insulin with one decimal at most
  if (kind == SK_ENTRY_K_CARBS || tenths % 10 == 0) {
    snprintf(it->amount, sizeof it->amount, "%d", (int)(tenths / 10));
  } else {
    snprintf(it->amount, sizeof it->amount, "%d.%d", (int)(tenths / 10), (int)(tenths % 10));
  }
  return true;
}

bool sk_outbox_mute(SkOutbox *o, uint8_t act, uint8_t side, uint8_t min, uint32_t seed) {
  SkItem *it = add(o, SK_ASK_MUTE);
  if (!it) return false;
  new_id(o, it->id, seed);
  it->act = act;
  it->side = side;
  it->min = min;
  return true;
}

bool sk_outbox_undo(SkOutbox *o, const uint8_t id[16]) {
  SkItem *it = add(o, SK_ASK_UNDO);
  if (!it) return false;
  memcpy(it->id, id, 16);
  return true;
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

uint16_t sk_signed(const SkItem *it, int32_t s, char *out) {
  static const char *const kinds[] = {"rapid", "long", "carbs"};
  static const char *const acts[] = {"mute", "unmute", "less", "usual"};
  static const char *const sides[] = {"all", "low", "high"};
  char id[37];
  uuid(id, it->id);
  if (it->what == SK_ASK_ENTRY) {
    return snprintf(out, SIGNED_MOST, "%s|%s|%s|%d|%d|%d", id, kinds[it->k], it->amount, (int)it->t, (int)s, it->f);
  }
  if (it->what == SK_ASK_MUTE) {
    return snprintf(out, SIGNED_MOST, "%s|%s|%s|%d|%d", id, acts[it->act], sides[it->side], it->min, (int)s);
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
    b = put32(b, it->t);
    *b++ = it->f;
    uint8_t n = strlen(it->amount);
    *b++ = n;
    memcpy(b, it->amount, n);
    b += n;
  } else if (it->what == SK_ASK_MUTE) {
    *b++ = it->act;
    *b++ = it->side;
    *b++ = it->min;
  }
  char text[SIGNED_MOST];
  uint16_t n = sk_signed(it, s, text);
  sk_sign(o->key, text, n, b);
  return (uint16_t)(b + 32 - out);
}

// whether [said] can be about [it]: a late second answer about an entry must not end the undo that has its id
static bool about(const SkItem *it, uint8_t said) {
  switch (said) {
    case SK_SAID_STORED:
    case SK_SAID_PEN:
    case SK_SAID_AMOUNT:
    case SK_SAID_WHEN:
    case SK_SAID_KIND:
      return it->what == SK_ASK_ENTRY;
    case SK_SAID_KNOWN:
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
  if (said == SK_SAID_SIG) {
    it->wait = SK_WAIT_KEY;
    return true;
  }
  if (said == SK_SAID_CLOCK) {
    if (n < 22 || o->clock_tries >= SK_CLOCK_TRIES) return false;
    o->clock_tries++;
    o->lead = get32(b + 18) - now;
    return true;
  }
  note->what = it->what;
  note->k = it->k;
  note->act = it->act;
  note->at = now;
  memcpy(note->id, it->id, 16);
  if (said == SK_SAID_PEN) {
    if (n < 26) return false;
    it->wait = SK_WAIT_PERSON;
    it->pen_t = get32(b + 18);
    it->pen_a = get32(b + 22);
    note->said = said;
    return true;
  }
  drop(o, i);
  if (said == SK_SAID_STORED) o->sent_at = now;
  // an undo of what is deleted already is done; what can only be a fault of the watch says nothing
  if (said == SK_SAID_GONE) said = SK_SAID_DONE;
  if (said == SK_SAID_STORED || said == SK_SAID_KNOWN || said == SK_SAID_DONE || said == SK_SAID_WHEN || said == SK_SAID_OFF) note->said = said;
  return true;
}

uint8_t sk_outbox_state(const SkOutbox *o, int32_t now) {
  uint8_t out = o->n ? SK_SENDING_WAIT : o->sent_at && now - o->sent_at < SK_SENT_SHOWN_S ? SK_SENDING_SENT : SK_SENDING_NONE;
  for (int i = 0; i < o->n; i++) {
    if (o->items[i].wait == SK_WAIT_PERSON) return SK_SENDING_ASK;
    if (o->items[i].wait == SK_WAIT_UPDATE) out = SK_SENDING_UPDATE;
  }
  return out;
}
