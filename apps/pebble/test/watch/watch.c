// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#include "watch.h"

#include "sk_contract.h"

int32_t watch_clock;
int watch_asked, watch_buzzes;
bool watch_quiet, watch_full;
uint8_t watch_out[256];
uint16_t watch_out_n;
struct DictionaryIterator {
  Tuple *t[4];
  int n;
};
static DictionaryIterator s_out;
static AppMessageInboxReceived s_received;
static uint32_t s_inbox;
static struct {
  bool on;
  uint8_t b[PERSIST_DATA_MAX_LENGTH];
  size_t n;
} s_kept[32];

Tuple *dict_find(const DictionaryIterator *it, uint32_t key) {
  for (int i = 0; i < it->n; i++) {
    if (it->t[i]->key == key) return it->t[i];
  }
  return NULL;
}
int dict_write_data(DictionaryIterator *it, uint32_t key, const uint8_t *data, uint16_t size) {
  watch_asked += key == SK_KEY_REQUEST;
  watch_out_n = size;
  memcpy(watch_out, data, size);
  return 0;
}
uint32_t dict_size(int n, const uint32_t *lengths) {
  uint32_t all = 1;
  for (int i = 0; i < n; i++) all += 7 + lengths[i];
  return all;
}
AppMessageInboxReceived app_message_register_inbox_received(AppMessageInboxReceived f) { return s_received = f; }
AppMessageResult app_message_open(uint32_t inbox, uint32_t outbox) {
  s_inbox = inbox;
  return APP_MSG_OK;
}
AppMessageResult app_message_outbox_begin(DictionaryIterator **it) {
  *it = &s_out;
  return APP_MSG_OK;
}
AppMessageResult app_message_outbox_send(void) { return APP_MSG_OK; }
void app_message_deregister_callbacks(void) { s_received = NULL; }
bool persist_exists(uint32_t key) { return s_kept[key].on; }
int persist_write_data(uint32_t key, const void *b, size_t n) {
  if (watch_full) return -9; // E_OUT_OF_STORAGE
  memcpy(s_kept[key].b, b, n);
  s_kept[key].on = true;
  s_kept[key].n = n;
  return n;
}
int persist_read_data(uint32_t key, void *b, size_t n) {
  if (!s_kept[key].on) return -7; // E_DOES_NOT_EXIST
  if (s_kept[key].n < n) n = s_kept[key].n;
  memcpy(b, s_kept[key].b, n);
  return n;
}
int persist_write_int(uint32_t key, int32_t v) { return persist_write_data(key, &v, sizeof v); }
int32_t persist_read_int(uint32_t key) {
  int32_t v = 0;
  persist_read_data(key, &v, sizeof v);
  return v;
}
int persist_delete(uint32_t key) {
  s_kept[key].on = false;
  return 0;
}
void vibes_enqueue_custom_pattern(VibePattern p) { watch_buzzes += p.num_segments > 0; }
bool quiet_time_is_active(void) { return watch_quiet; }

static Tuple *tuple(uint32_t key, const uint8_t *b, uint16_t n) {
  Tuple *t = malloc(sizeof *t + n);
  t->key = key;
  t->type = TUPLE_BYTE_ARRAY;
  t->length = n;
  memcpy(t->value->data, b, n);
  return t;
}

bool watch_gets(const WatchPart *parts, int n) {
  DictionaryIterator it = {.n = 0};
  uint32_t size = 1;
  for (int i = 0; i < n; i++) size += 7 + parts[i].n;
  if (size > s_inbox || !s_received) return false;
  for (int i = 0; i < n; i++) it.t[it.n++] = tuple(parts[i].key, parts[i].b, parts[i].n);
  s_received(&it, NULL);
  while (it.n) free(it.t[--it.n]);
  return true;
}

void watch_empty(void) { memset(s_kept, 0, sizeof s_kept); }

const char *watch_language = "en_US";
const char *i18n_get_system_locale(void) { return watch_language; }
