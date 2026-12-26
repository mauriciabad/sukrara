// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#include "pb_store.h"

#include <pebble.h>

#include "sk_payload.h"

enum { KEY_SIZE = 1, KEY_SKEW = 2, KEY_PAYLOAD = 16 }; // the payload's parts follow KEY_PAYLOAD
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
