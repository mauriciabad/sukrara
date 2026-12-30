// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#include "pb_store.h"

#include <pebble.h>

#include "sk_payload.h"

enum { KEY_SIZE = 1, KEY_SKEW = 2, KEY_PAYLOAD = 16, KEY_OUTBOX = 40, KEY_ITEM = 48 }; // the payload's parts and the outbox's items follow theirs
#define PART PERSIST_DATA_MAX_LENGTH

uint16_t pb_store_size(void) {
  int32_t n = persist_exists(KEY_SIZE) ? persist_read_int(KEY_SIZE) : 0;
  return n >= SK_HEAD && n <= SK_MESSAGE ? n : 0;
}

bool pb_store_payload(const uint8_t *b, uint16_t n, int32_t skew) {
  // no size while the parts change: a watch that stops here keeps nothing, never half of two payloads
  persist_delete(KEY_SIZE);
  for (uint16_t at = 0; at < n; at += PART) {
    uint16_t m = n - at < PART ? n - at : PART;
    if (persist_write_data(KEY_PAYLOAD + at / PART, b + at, m) != m) return false;
  }
  persist_write_int(KEY_SKEW, skew);
  return persist_write_int(KEY_SIZE, n) == (int)sizeof(int32_t);
}

bool pb_load_payload(uint8_t *b, uint16_t n, int32_t *skew) {
  *skew = persist_read_int(KEY_SKEW);
  for (uint16_t at = 0; at < n; at += PART) {
    uint16_t m = n - at < PART ? n - at : PART;
    if (persist_read_data(KEY_PAYLOAD + at / PART, b + at, m) != m) return false;
  }
  return true;
}

#if SK_PROFILES & 2
#define HEAD offsetof(SkOutbox, items)
#define FORM (SK_VERSION * 1000 + (int)sizeof(SkItem)) // what another version of this app wrote is not read as this one's
_Static_assert(HEAD + 4 <= PART, "the outbox's head is one value");

static bool put(uint32_t key, const void *b, size_t n) {
  if (persist_write_data(key, b, n) == (int)n) return true;
  persist_delete(KEY_SIZE);
  for (int i = 0; i * PART < SK_MESSAGE; i++) persist_delete(KEY_PAYLOAD + i);
  return persist_write_data(key, b, n) == (int)n;
}

// Each value is written whole or not at all. The items first, one that moved up stands twice for a moment: the loader sees its id.
bool pb_store_outbox(const SkOutbox *o) {
  static struct {
    int32_t form;
    uint8_t head[HEAD];
  } h;
  bool all = true;
  for (int i = 0; i < o->n; i++) all &= put(KEY_ITEM + i, &o->items[i], sizeof o->items[i]);
  h.form = FORM;
  memcpy(h.head, o, HEAD);
  all &= put(KEY_OUTBOX, &h, sizeof h);
  for (int i = o->n; i < SK_OUTBOX_MOST && persist_exists(KEY_ITEM + i); i++) persist_delete(KEY_ITEM + i);
  return all;
}

void pb_load_outbox(SkOutbox *o) {
  static struct {
    int32_t form;
    uint8_t head[HEAD];
  } h;
  memset(o, 0, sizeof *o);
  if (persist_read_data(KEY_OUTBOX, &h, sizeof h) != (int)sizeof h || h.form != FORM) return;
  memcpy(o, h.head, HEAD);
  o->n = 0;
  for (int i = 0; i < SK_OUTBOX_MOST; i++) {
    SkItem *it = &o->items[o->n];
    if (persist_read_data(KEY_ITEM + i, it, sizeof *it) != (int)sizeof *it) break;
    if (!sk_outbox_find(o, it->id)) o->n++;
  }
  memset(&o->items[o->n], 0, (SK_OUTBOX_MOST - o->n) * sizeof o->items[0]);
}
#endif
