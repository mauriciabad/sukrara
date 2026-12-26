// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#include "pb_send.h"

#include "pb_link.h"
#include "pb_store.h"

#if SK_PROFILES & 2
#define ANSWER_MS 10000 // without an answer by then it is sent again
#define AGAIN_MS 15000
#define AGAIN_MOST_MS 60000

static SkOutbox s_out;
static uint8_t s_going[16]; // the write whose answer is awaited
static bool s_awaits;
static uint32_t s_again = AGAIN_MS;
static AppTimer *s_timer;
static void (*s_told)(const SkNote *note);

const SkOutbox *pb_outbox(void) { return &s_out; }
bool pb_phone_near(void) { return connection_service_peek_pebble_app_connection(); }

static uint32_t seed(void) {
  time_t s;
  uint16_t ms;
  time_ms(&s, &ms);
  return (uint32_t)s * 1000 + ms;
}

static void again(void *context) {
  s_timer = NULL;
  s_awaits = false;
  pb_link_write();
}

static void later(uint32_t ms) {
  if (s_timer) app_timer_cancel(s_timer);
  s_timer = app_timer_register(ms, again, NULL);
}

// from the beginning: something new to send, or the phone has just been heard
static void now_(void) {
  s_out.clock_tries = 0;
  s_again = AGAIN_MS;
  if (!s_awaits) pb_link_write();
}

void pb_send_now(void) { now_(); }

void pb_send_open(void (*told)(const SkNote *note)) {
  s_told = told;
  pb_load_outbox(&s_out);
  // nobody knows what a closed app missed: whatever went out before is asked about anew, and the phone knows it by its id
  s_awaits = false;
}

// [it] was added: kept before anything goes, so that no crash and no empty battery loses it
static const SkItem *kept(const SkItem *it) {
  if (!it) return NULL;
  pb_store_outbox(&s_out);
  now_();
  return it;
}

const SkItem *pb_send_entry(uint8_t kind, int32_t tenths, int32_t at) {
  return kept(sk_outbox_entry(&s_out, kind, tenths, at, time(NULL), seed()));
}
const SkItem *pb_send_mute(uint8_t act, uint8_t side, uint8_t min) { return kept(sk_outbox_mute(&s_out, act, side, min, time(NULL), seed())); }
const SkItem *pb_send_undo(const SkItem *entry) { return kept(sk_outbox_undo(&s_out, entry, time(NULL))); }

bool pb_send_cancel(const uint8_t id[16]) {
  bool gone = sk_outbox_cancel(&s_out, id, time(NULL), seed());
  pb_store_outbox(&s_out);
  now_();
  return gone;
}

void pb_send_pen(const uint8_t id[16], bool anyway) {
  sk_outbox_pen(&s_out, id, anyway);
  pb_store_outbox(&s_out);
  now_();
}

void pb_send_seen(int lost) {
  sk_outbox_seen(&s_out, lost);
  pb_store_outbox(&s_out);
}

static void expire(bool went) {
  static SkNote note;
  while (sk_outbox_expire(&s_out, time(NULL), went, &note)) {
    pb_store_outbox(&s_out);
    if (s_told) s_told(&note);
  }
}

void pb_send_tick(void) { expire(!s_awaits); }

uint16_t pb_send_next(uint8_t *out) {
  if (s_awaits) return 0;
  expire(false); // nothing too old goes for the first time; one that went out is asked about once more
  const SkItem *it = sk_outbox_next(&s_out);
  if (!it) return 0;
  uint16_t n = sk_outbox_request(&s_out, it, time(NULL), out);
  memcpy(s_going, it->id, sizeof s_going);
  if (it->sent != 1) {
    sk_outbox_went(&s_out, s_going);
    pb_store_outbox(&s_out);
  }
  s_awaits = true;
  later(ANSWER_MS);
  return n;
}

static void wait_more(void) {
  later(s_again);
  if (s_again < AGAIN_MOST_MS) s_again *= 2;
}

void pb_send_failed(void) {
  if (!s_awaits) return;
  s_awaits = false;
  wait_more();
}

void pb_send_payload(const SkPayload *p, SkRead how) {
  if (sk_outbox_received(&s_out, p, how, time(NULL))) pb_store_outbox(&s_out);
  now_();
}

uint8_t pb_send_answer(const uint8_t *b, uint16_t n) {
  static SkNote note;
  uint8_t other;
  bool go = sk_outbox_answer(&s_out, b, n, time(NULL), &note, &other);
  pb_store_outbox(&s_out);
  if (s_awaits && n >= 18 && !memcmp(b + 2, s_going, sizeof s_going)) {
    s_awaits = false;
    if (s_timer) app_timer_cancel(s_timer);
    s_timer = NULL;
    if (go) {
      pb_link_write();
    } else if (sk_outbox_next(&s_out)) {
      wait_more();
    }
  }
  if (note.said != SK_NOTHING && s_told) s_told(&note);
  return other;
}
#endif
