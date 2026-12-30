// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#include "watch.h"

#include "sk_contract.h"

#undef malloc
#undef free
bool watch_tight;
static int s_blocks;
void *watch_malloc(size_t n) {
  if (watch_tight && s_blocks) return NULL;
  s_blocks++;
  return malloc(n);
}
void watch_free(void *p) {
  s_blocks -= p != NULL;
  free(p);
}

int32_t watch_clock;
int watch_asked, watch_buzzes;
bool watch_quiet, watch_full, watch_far;
int watch_room = -1;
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
} s_kept[80];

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
static AppMessageOutboxSent s_sent;
static AppMessageOutboxFailed s_failed;
AppMessageOutboxSent app_message_register_outbox_sent(AppMessageOutboxSent f) { return s_sent = f; }
AppMessageOutboxFailed app_message_register_outbox_failed(AppMessageOutboxFailed f) { return s_failed = f; }
static void delivered(void *context) {
  if (watch_far && s_failed) s_failed(&s_out, APP_MSG_NOT_CONNECTED, NULL);
  if (!watch_far && s_sent) s_sent(&s_out, NULL);
}
AppMessageResult app_message_outbox_send(void) {
  app_timer_register(1, delivered, NULL);
  return APP_MSG_OK;
}
void app_message_deregister_callbacks(void) {
  s_received = NULL;
  s_sent = NULL;
  s_failed = NULL;
}
bool persist_exists(uint32_t key) { return s_kept[key].on; }
int persist_write_data(uint32_t key, const void *b, size_t n) {
  if (watch_full || (watch_room == 0 && !s_kept[key].on)) return -9; // E_OUT_OF_STORAGE
  if (watch_room > 0 && !s_kept[key].on) watch_room--;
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
  if (s_kept[key].on && watch_room >= 0) watch_room++;
  s_kept[key].on = false;
  return 0;
}
void vibes_enqueue_custom_pattern(VibePattern p) { watch_buzzes += p.num_segments > 0; }
int watch_stills;
void vibes_cancel(void) { watch_stills++; }
bool quiet_time_is_active(void) { return watch_quiet; }

struct AppTimer {
  uint64_t due;
  AppTimerCallback f;
  void *data;
  bool on;
};
static struct AppTimer s_timers[32];
static uint64_t s_ms;
AppTimer *app_timer_register(uint32_t ms, AppTimerCallback f, void *data) {
  for (int i = 0; i < 32; i++) {
    if (s_timers[i].on) continue;
    s_timers[i] = (struct AppTimer){s_ms + ms, f, data, true};
    return &s_timers[i];
  }
  abort(); // a watch has room for few more
}
void app_timer_cancel(AppTimer *t) { t->on = false; }
void watch_runs(uint32_t ms) {
  for (uint64_t end = s_ms + ms;;) {
    struct AppTimer *t = NULL;
    for (int i = 0; i < 32; i++) {
      if (s_timers[i].on && s_timers[i].due <= end && (!t || s_timers[i].due < t->due)) t = &s_timers[i];
    }
    if (!t) {
      watch_clock += (int32_t)(end / 1000 - s_ms / 1000);
      s_ms = end;
      return;
    }
    if (t->due > s_ms) {
      watch_clock += (int32_t)(t->due / 1000 - s_ms / 1000);
      s_ms = t->due;
    }
    t->on = false;
    t->f(t->data);
  }
}
void watch_blocks(uint32_t ms) {
  watch_clock += (int32_t)((s_ms + ms) / 1000 - s_ms / 1000);
  s_ms += ms;
}
uint16_t time_ms(time_t *s, uint16_t *ms) {
  *s = watch_clock;
  return *ms = s_ms % 1000;
}

static ConnectionHandlers s_reach;
void connection_service_subscribe(ConnectionHandlers h) { s_reach = h; }
void connection_service_unsubscribe(void) { s_reach = (ConnectionHandlers){0}; }
bool connection_service_peek_pebble_app_connection(void) { return !watch_far; }
void watch_goes(bool far) {
  watch_far = far;
  if (s_reach.pebble_app_connection_handler) s_reach.pebble_app_connection_handler(!far);
}
bool clock_is_24h_style(void) { return true; }
struct tm *watch_localtime(const time_t *t) { return gmtime(t); }

static Tuple *tuple(uint32_t key, const uint8_t *b, uint16_t n) {
  Tuple *t = malloc(sizeof *t + n);
  t->key = key;
  t->type = TUPLE_BYTE_ARRAY;
  t->length = n;
  memcpy(t->value->data, b, n);
  return t;
}

// a message is over before the timers it sets run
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
