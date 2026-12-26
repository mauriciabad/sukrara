// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#include "pb_link.h"

#include "pb_ring.h"
#include "pb_send.h"
#include "pb_store.h"
#include "sk_outbox.h"

#define OUTBOX_BYTES (SK_REQUEST_MOST + 16)
#define RING_BYTES 2
#define ASK_AGAIN_MS 5000
#define ASK_TRIES 3

static PbData s_data;
static uint8_t *s_message; // the kept payload's bytes
static uint16_t s_size;    // how many: the storage may have refused them
static uint8_t s_profile;
static void (*s_changed)(void);
static void (*s_rang)(uint8_t kinds);
static bool s_busy, s_ask, s_asks; // a message is on its way; the payload is to be asked for; that message is the question
static uint8_t s_failed;           // questions in a row that didn't get through

const PbData *pb_data(void) { return &s_data; }

// Takes [b] (its own memory, given away), the payload that arrived or was kept with [skew]; false = not one, freed
static bool take(uint8_t *b, uint16_t n, int32_t skew, int32_t now) {
  SkRead how = sk_read(b, n, s_profile, &s_data.payload);
  if (how == SK_BAD) {
    free(b); // only a kept one, as the app opens: what arrives has been read once
    return false;
  }
  free(s_message);
  s_message = b;
  s_size = n;
  s_data.any = true;
  s_data.skew = skew;
  s_data.clock = now;
  s_data.version = s_data.payload.v;
  return true;
}

static int32_t sent_of(const uint8_t *b) { // the head's: little-endian, as every Pebble is
  int32_t sent;
  memcpy(&sent, b + 2, sizeof sent);
  return sent;
}

// What the phone announces (key RING) is felt here, whatever the payload beside it: this callback's answer tells the phone that no
// notification has to say it (docs/68 "One ring, one way"). The first Pebble can't tell whether it is Quiet Time.
static void announce(DictionaryIterator *it) {
  const Tuple *t = dict_find(it, SK_KEY_RING);
  SkAnnounce a;
  if (!t || t->type != TUPLE_BYTE_ARRAY || !sk_announce(t->value->data, t->length, &a)) return;
  pb_ring_announce(&a);
  if (s_rang) s_rang(a.kinds);
}

static void received(DictionaryIterator *it, void *context) {
  announce(it);
#if SK_PROFILES & 2
  const Tuple *said = dict_find(it, SK_KEY_ANSWER);
  if (said && said->type == TUPLE_BYTE_ARRAY) {
    uint8_t version = pb_send_answer(said->value->data, said->length);
    if (version != SK_VERSION) s_data.version = version;
    s_changed();
  }
#endif
  const Tuple *t = dict_find(it, SK_KEY_PAYLOAD);
  if (!t || t->type != TUPLE_BYTE_ARRAY || t->length < SK_HEAD || t->length > SK_MESSAGE) return;
  int32_t now = time(NULL), sent = sent_of(t->value->data);
  if (s_data.any && !sk_replaces(s_data.payload.sent, sent, now)) return;
  if (sk_read(t->value->data, t->length, s_profile, &s_data.payload) == SK_BAD) { // the kept one is read again
    if (s_message) sk_read(s_message, s_size, s_profile, &s_data.payload);
    return;
  }
  uint8_t *b = malloc(t->length);
  if (!b) { // no memory for two: the newer one is the one that counts
    free(s_message);
    s_message = NULL;
    s_data.any = false;
    b = malloc(t->length);
    if (!b) return;
  }
  memcpy(b, t->value->data, t->length);
  int32_t skew = sk_skew(sent, now);
  if (!take(b, t->length, skew, now)) return;
#if SK_PROFILES & 2
  if (s_profile == SK_PROFILE_APP) pb_send_payload(&s_data.payload, s_data.payload.v == SK_VERSION ? SK_OK : SK_OTHER);
#endif
  pb_store_payload(s_message, t->length, skew);
  s_changed();
}

static void ask_again(void *context) { pb_link_ask(); }

static void failed(DictionaryIterator *it, AppMessageResult why, void *context) {
  s_busy = false;
  if (s_asks) { // every minute's tick asks again too
    if (++s_failed < ASK_TRIES) app_timer_register(ASK_AGAIN_MS, ask_again, NULL);
    pb_link_write();
    return;
  }
#if SK_PROFILES & 2
  pb_send_failed();
#endif
}

// One message at a time: the question for the payload, then the app's writes. From a timer, never from a callback of the radio: signing
// takes more of the stack than those leave on a watch with 64 KB.
static void pump(void *context) {
  static uint8_t b[SK_REQUEST_MOST];
  DictionaryIterator *it;
  if (s_busy) return;
  bool near = connection_service_peek_pebble_app_connection();
  uint16_t n = 0;
  s_asks = s_ask && near;
  s_ask = false;
  if (s_asks) {
    n = sk_ask(s_profile, b);
#if SK_PROFILES & 2
  } else if (s_profile == SK_PROFILE_APP && near) { // out of reach nothing goes out, so what waits can still be taken back whole
    n = pb_send_next(b);
#endif
  }
  if (!n) return;
  if (app_message_outbox_begin(&it) == APP_MSG_OK) {
    dict_write_data(it, SK_KEY_REQUEST, b, n);
    s_busy = app_message_outbox_send() == APP_MSG_OK;
  }
  if (!s_busy) failed(NULL, APP_MSG_BUSY, NULL);
}

void pb_link_write(void) { app_timer_register(1, pump, NULL); }

static void went(DictionaryIterator *it, void *context) {
  s_busy = false;
  if (s_asks) s_failed = 0;
  pb_link_write();
}

// The phone is in reach again, or no more: what waits goes, and the screen says it
static void reach(bool near) {
  if (near) pb_link_ask(); // the app's writes follow it
  s_changed();
}

void pb_link_ask(void) {
  s_ask = true;
  pb_link_write();
}

void pb_link_on_ring(void (*rang)(uint8_t kinds)) { s_rang = rang; }

void pb_link_tick(int32_t now) {
  // the clock was set back: nobody knows how old the kept payload is, and it would look new for as long
  if (now + SK_LATE_S < s_data.clock) {
    s_data.any = false;
    pb_store_payload(NULL, 0, 0); // nor when the clock comes there again
  }
  s_data.clock = now;
  if (!s_data.any || !s_data.payload.g.on || now + s_data.skew - s_data.payload.g.t > SK_LATE_S) pb_link_ask();
#if SK_PROFILES & 2
  if (s_profile == SK_PROFILE_APP) pb_send_tick();
#endif
}

void pb_link_open(uint8_t profile, void (*changed)(void)) {
  s_profile = profile;
  s_changed = changed;
  int32_t skew;
  uint16_t n = pb_store_size();
  uint8_t *b = n ? malloc(n) : NULL;
  int32_t now = time(NULL);
  // one kept from a time the watch hasn't reached: its clock went back (an empty battery), and the age can't be known
  if (b && pb_load_payload(b, n, &skew) && sent_of(b) - skew - now <= SK_LATE_S) {
    take(b, n, skew, now);
  } else {
    free(b);
  }
  s_busy = s_ask = false;
  app_message_register_inbox_received(received);
  app_message_register_outbox_sent(went);
  app_message_register_outbox_failed(failed);
  app_message_open(dict_calc_buffer_size(2, profile == SK_PROFILE_FACE ? SK_FACE_MESSAGE : SK_MESSAGE, RING_BYTES), OUTBOX_BYTES);
  connection_service_subscribe((ConnectionHandlers){.pebble_app_connection_handler = reach});
  pb_link_ask();
}

void pb_link_close(void) {
  pb_ring_stop();
  connection_service_unsubscribe();
  app_message_deregister_callbacks();
  free(s_message);
  s_message = NULL;
  s_data.any = false;
}
