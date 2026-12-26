// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#include "pb_link.h"

#include "pb_store.h"
#include "sk_outbox.h"

#define OUTBOX_BYTES (SK_REQUEST_MOST + 16)

static PbData s_data;
static uint8_t *s_message; // the kept payload's bytes
static uint8_t s_profile;
static void (*s_changed)(void);

const PbData *pb_data(void) { return &s_data; }

// Takes [b] (its own memory, given away), the payload that arrived or was kept with [skew]; false = not one, freed
static bool take(uint8_t *b, uint16_t n, int32_t skew) {
  SkRead how = sk_read(b, n, s_profile, &s_data.payload);
  if (how == SK_BAD) {
    free(b);
    // the decoder cleared the payload: the kept message is read again
    if (s_message) sk_read(s_message, pb_store_size(), s_profile, &s_data.payload);
    return false;
  }
  free(s_message);
  s_message = b;
  s_data.any = true;
  s_data.skew = skew;
  s_data.version = s_data.payload.v;
  return true;
}

static void received(DictionaryIterator *it, void *context) {
  const Tuple *t = dict_find(it, SK_KEY_PAYLOAD);
  if (!t || t->type != TUPLE_BYTE_ARRAY || t->length < SK_HEAD || t->length > SK_MESSAGE) return;
  int32_t now = time(NULL), sent;
  memcpy(&sent, t->value->data + 2, 4); // the head's: little-endian, as every Pebble is
  if (s_data.any && !sk_replaces(s_data.payload.sent, sent, now)) return;
  uint8_t *b = malloc(t->length);
  if (!b) return;
  memcpy(b, t->value->data, t->length);
  int32_t skew = sk_skew(sent, now);
  if (!take(b, t->length, skew)) return;
  pb_store_payload(s_message, t->length, skew);
  s_changed();
}

static void ask(void) {
  DictionaryIterator *it;
  uint8_t b[3];
  if (app_message_outbox_begin(&it) != APP_MSG_OK) return; // one is on its way
  dict_write_data(it, SK_KEY_REQUEST, b, sk_ask(s_profile, b));
  app_message_outbox_send();
}

void pb_link_tick(int32_t now) {
  if (!s_data.any || !s_data.payload.g.on || now + s_data.skew - s_data.payload.g.t > SK_LATE_S) ask();
}

void pb_link_open(uint8_t profile, void (*changed)(void)) {
  s_profile = profile;
  s_changed = changed;
  int32_t skew;
  uint16_t n = pb_store_size();
  uint8_t *b = n ? malloc(n) : NULL;
  if (b && pb_load_payload(b, n, &skew)) {
    take(b, n, skew);
  } else {
    free(b);
  }
  app_message_register_inbox_received(received);
  app_message_open(dict_calc_buffer_size(1, SK_MESSAGE), OUTBOX_BYTES);
  ask();
}

void pb_link_close(void) {
  app_message_deregister_callbacks();
  free(s_message);
  s_message = NULL;
  s_data.any = false;
}
