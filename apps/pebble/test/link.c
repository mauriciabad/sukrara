// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// The watch's link and storage (shared/pb_link.c, pb_store.c) without a watch: what an announced ring does, and what a damaged
// message, a full storage and a clock that went back leave on the screen. watch/pebble.h stands in for the watch.
#include <stdio.h>

#include <pebble.h>

#include "pb_link.h"
#include "pb_store.h"
#include "sk_cases.h"

// ---- the watch ----
int32_t watch_clock;
struct DictionaryIterator {
  Tuple *t[4];
  int n;
};
static DictionaryIterator s_out;
static AppMessageInboxReceived s_received;
static uint32_t s_inbox;
static int s_asked, s_buzzes, s_changes;
static bool s_quiet, s_full;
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
  s_asked += key == SK_KEY_REQUEST;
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
  if (s_full) return -9; // E_OUT_OF_STORAGE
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
void vibes_enqueue_custom_pattern(VibePattern p) { s_buzzes += p.num_segments > 0; }
bool quiet_time_is_active(void) { return s_quiet; }

// ---- the tests ----
static int s_checks, s_wrong;
static void is(const char *what, int32_t got, int32_t want) {
  s_checks++;
  if (got == want) return;
  s_wrong++;
  printf("%s: %d, wanted %d\n", what, (int)got, (int)want);
}

static void changed(void) { s_changes++; }

static Tuple *tuple(uint32_t key, const uint8_t *b, uint16_t n) {
  Tuple *t = malloc(sizeof *t + n);
  t->key = key;
  t->type = TUPLE_BYTE_ARRAY;
  t->length = n;
  memcpy(t->value->data, b, n);
  return t;
}

// the phone sends a payload, with a ring when [ring] isn't null; false: it doesn't fit the message box, the watch refuses it
static bool phone(const uint8_t *b, uint16_t n, const uint8_t *ring) {
  DictionaryIterator it = {.n = 0};
  uint32_t size = 1 + 7 + n + (ring ? 7 + 2 : 0);
  if (size > s_inbox) return false;
  it.t[it.n++] = tuple(SK_KEY_PAYLOAD, b, n);
  if (ring) it.t[it.n++] = tuple(SK_KEY_RING, ring, 2);
  s_received(&it, NULL);
  while (it.n) free(it.t[--it.n]);
  return true;
}

static void sent_at(uint8_t *b, int32_t t) { memcpy(b + 2, &t, 4); }

static int32_t sent_of(const uint8_t *b) {
  int32_t t;
  memcpy(&t, b + 2, 4);
  return t;
}

static void fresh_watch(void) {
  pb_link_close();
  memset(s_kept, 0, sizeof s_kept);
  s_full = s_quiet = false;
  s_buzzes = s_changes = 0;
}

int main(void) {
  // a face's payload that has a glucose
  const SkCase *c = NULL;
  for (int i = 0; i < SK_CASES_N && !c; i++) {
    if (SK_CASES[i].profile == SK_PROFILE_FACE && SK_CASES[i].b[19]) c = &SK_CASES[i];
  }
  static uint8_t p[SK_MESSAGE];
  memcpy(p, c->b, c->n);
  int32_t t0 = sent_of(p);
  watch_clock = t0;
  const uint8_t low[] = {1 << SK_RING_K_LOW, 0}, through[] = {1 << SK_RING_K_LOW, 4}, none[] = {0, 0};

  // the ring: the phone takes the message's answer for the buzz, and keeps its notification to itself (docs/68)
  pb_link_open(SK_PROFILE_FACE, changed);
  is("a payload alone", phone(p, c->n, NULL), true);
  is("is quiet", s_buzzes, 0);
  is("a ring", phone(p, c->n, low), true);
  is("vibrates once", s_buzzes, 1);
  phone(p, c->n, none);
  is("no kind", s_buzzes, 1);
  sent_at(p, t0 - 60);
  phone(p, c->n, low);
  is("whatever the payload beside it", s_buzzes, 2);
  is("the older payload isn't taken", pb_data()->payload.sent, t0);
  s_quiet = true;
  phone(p, c->n, low);
  is("Quiet Time", s_buzzes, 2);
  phone(p, c->n, through);
  is("Quiet Time, and the person lets it through", s_buzzes, 3);
  static uint8_t longest[SK_MESSAGE];
  is("the longest payload fits with a ring", phone(longest, sizeof longest, through), true);
  is("damaged, its ring still counts", s_buzzes, 4);

  // a full storage: nothing is kept, and the screen goes on with what came
  fresh_watch();
  s_full = true;
  sent_at(p, t0);
  pb_link_open(SK_PROFILE_FACE, changed);
  phone(p, c->n, NULL);
  is("shown though not kept", pb_data()->any && pb_data()->payload.g.on, true);
  uint8_t broken[SK_MESSAGE];
  memcpy(broken, p, c->n);
  sent_at(broken, t0 + 60);
  phone(broken, c->n - 1, NULL);
  is("a damaged message after it changes nothing", pb_data()->payload.sent, t0);
  is("the glucose stays", pb_data()->payload.g.on, true);
  pb_link_close();
  s_asked = 0;
  pb_link_open(SK_PROFILE_FACE, changed);
  is("opened again: nothing kept, never half of it", pb_data()->any, false);
  is("so it asks", s_asked, 1);

  // the storage in order: a restart shows the kept one, ageing; a clock that went back can't tell its age
  fresh_watch();
  pb_link_open(SK_PROFILE_FACE, changed);
  phone(p, c->n, NULL);
  pb_link_close();
  watch_clock = t0 + 600;
  pb_link_open(SK_PROFILE_FACE, changed);
  is("kept", pb_data()->any && pb_data()->payload.sent == t0, true);
  SkReading r;
  sk_reading(&r, &pb_data()->payload, pb_data()->skew, watch_clock);
  is("and older", r.look >= SK_STRUCK, true);
  pb_link_close();
  watch_clock = t0 - 8 * 3600; // the battery was empty for a night, and the clock begins where it can
  pb_link_open(SK_PROFILE_FACE, changed);
  is("last night's glucose isn't shown as new", pb_data()->any, false);
  is("what comes next is", phone(p, c->n, NULL) && pb_data()->any, true);
  pb_link_close();
  watch_clock -= 30;
  pb_link_open(SK_PROFILE_FACE, changed);
  is("a clock set right by half a minute changes nothing", pb_data()->any, true);
  pb_link_close();

  printf("the link and the storage: %d checks, %d wrong\n", s_checks, s_wrong);
  return s_wrong != 0;
}
