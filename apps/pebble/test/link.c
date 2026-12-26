// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// The watch's link and storage (shared/pb_link.c, pb_store.c) without a watch: what an announced ring does, and what a damaged
// message, a full storage and a clock that went back leave on the screen. watch/pebble.h stands in for the watch.
#include <stdio.h>

#include "pb_link.h"
#include "pb_ring.h"
#include "pb_send.h"
#include "pb_store.h"
#include "keyed.h"
#include "watch/watch.h"

// ---- the tests ----
static int s_checks, s_wrong, s_changes;
static bool s_rung;
static void is(const char *what, int32_t got, int32_t want) {
  s_checks++;
  if (got == want) return;
  s_wrong++;
  printf("%s: %d, wanted %d\n", what, (int)got, (int)want);
}

static void changed(void) { s_changes++; }
// the phone sends a payload, with a ring when [ring] isn't null; false: it doesn't fit the message box, the watch refuses it
static bool phone(const uint8_t *b, uint16_t n, const uint8_t *ring) {
  return watch_gets((WatchPart[]){{SK_KEY_PAYLOAD, b, n}, {SK_KEY_RING, ring, 2}}, ring ? 2 : 1);
}

static void sent_at(uint8_t *b, int32_t t) { memcpy(b + 2, &t, 4); }

static int32_t sent_of(const uint8_t *b) {
  int32_t t;
  memcpy(&t, b + 2, 4);
  return t;
}

static SkNote s_note;
static int s_told;
static void told(const SkNote *note) {
  s_note = *note;
  s_told++;
}

// ---- what is logged and muted: from the button to the phone's answer (pb_send), with the app's payload
static bool answers(const uint8_t *id, uint8_t said) {
  uint8_t b[19] = {SK_VERSION, said};
  memcpy(b + 2, id, 16);
  return watch_gets((WatchPart[]){{SK_KEY_ANSWER, b, sizeof b}}, 1);
}

// opens the app as if anew: only what the storage has is left
static void opens(void) {
  pb_link_close();
  pb_send_open(told);
  pb_link_open(SK_PROFILE_APP, changed);
  watch_runs(50);
  watch_out_n = 0;
}

static void writes(const uint8_t *payload, uint16_t n) {
  opens();
  is("the app's payload", watch_gets((WatchPart[]){{SK_KEY_PAYLOAD, payload, n}}, 1), true);
  is("with the key", pb_outbox()->has_key, true);
  watch_runs(50);
  s_told = 0;
  uint8_t id[16], undo[16];
  memcpy(id, pb_send_entry(SK_ENTRY_K_RAPID, 45, watch_clock)->id, 16);
  watch_runs(50);
  is("a dose goes at once", watch_out[1] == SK_ASK_ENTRY && !memcmp(watch_out + 2, id, 16), true);
  is("taken by the phone is no answer: it waits", pb_outbox()->n == 1 && s_told == 0, true);
  watch_out_n = 0;
  watch_runs(9000);
  is("nothing more for ten seconds", watch_out_n, 0);
  watch_runs(1500);
  is("then again, under its id", watch_out_n > 40 && !memcmp(watch_out + 2, id, 16), true);
  answers(id, SK_SAID_STORED);
  is("stored: said, and it is gone", s_told == 1 && s_note.said == SK_SAID_STORED && pb_outbox()->n == 0, true);
  answers(id, SK_SAID_KNOWN);
  is("a second answer says nothing", s_told, 1);
  pb_send_undo(&s_note.it);
  watch_runs(50);
  is("its undo", watch_out[1] == SK_ASK_UNDO && !memcmp(watch_out + 2, id, 16), true);
  answers(id, SK_SAID_DONE);
  is("undone", s_told == 2 && s_note.said == SK_SAID_DONE && s_note.it.what == SK_ASK_UNDO, true);

  // out of reach
  watch_goes(true);
  watch_out_n = 0;
  memcpy(id, pb_send_entry(SK_ENTRY_K_CARBS, 300, watch_clock - 600)->id, 16);
  memcpy(undo, pb_send_entry(SK_ENTRY_K_LONG, 140, watch_clock)->id, 16);
  watch_runs(120000);
  is("out of reach nothing goes", watch_out_n, 0);
  is("so one is taken back whole", pb_send_cancel(undo) && pb_outbox()->n == 1, true);
  opens();
  is("closed and opened: it still waits", pb_outbox()->n == 1 && !memcmp(pb_outbox()->items[0].id, id, 16), true);
  is("as it was", pb_outbox()->items[0].k == SK_ENTRY_K_CARBS && !strcmp(pb_outbox()->items[0].amount, "30"), true);
  watch_goes(false);
  watch_runs(50);
  is("back in reach: first the question, then it goes", watch_out[1] == SK_ASK_ENTRY && !memcmp(watch_out + 2, id, 16), true);
  answers(id, SK_SAID_OFF);
  is("refused: not logged, and said", s_note.said == SK_SAID_OFF && pb_outbox()->lost_n == 1, true);
  opens();
  is("until it is seen", pb_outbox()->lost_n, 1);
  pb_send_seen(0);
  opens();
  is("then no more", pb_outbox()->lost_n, 0);

  // a mute that no longer is what they want
  watch_goes(true);
  s_told = 0;
  pb_send_mute(SK_MUTE_DO_MUTE, SK_MUTE_SIDE_LOW, 30);
  watch_clock += SK_MUTE_LATE_S + 1;
  pb_link_tick(watch_clock);
  is("ten minutes later it leaves, said", s_told == 1 && s_note.said == SK_SAID_WHEN && pb_outbox()->n == 0, true);
  pb_send_mute(SK_MUTE_DO_MUTE, SK_MUTE_SIDE_LOW, 30);
  watch_clock += SK_MUTE_LATE_S + 1;
  watch_out_n = 0;
  watch_goes(false);
  watch_runs(50);
  is("nor does the phone's coming back send it", watch_out[1] != SK_ASK_MUTE && pb_outbox()->n == 0, true);

  // one that went out: the phone may have done it and its answer was lost, so it is asked under the same id before it is given up
  opens();
  memcpy(id, pb_send_mute(SK_MUTE_DO_MUTE, SK_MUTE_SIDE_LOW, 30)->id, 16);
  watch_runs(50);
  watch_clock += SK_MUTE_LATE_S + 1;
  s_told = 0;
  opens();
  watch_runs(50);
  is("opened later: asked about", s_told == 0 && watch_out[1] == SK_ASK_MUTE && !memcmp(watch_out + 2, id, 16), true);
  pb_link_tick(watch_clock);
  is("and waited for", s_told, 0);
  answers(id, SK_SAID_KNOWN);
  is("done, then", s_told == 1 && s_note.said == SK_SAID_KNOWN && pb_outbox()->lost_n == 2, true); // the two from above, not this one
  while (pb_outbox()->lost_n) pb_send_seen(0);

  // a full storage: the payload makes room for a dose
  watch_full = false;
  opens();
  is("kept payload", pb_data()->any, true);
  watch_room = 0;
  pb_send_entry(SK_ENTRY_K_RAPID, 10, watch_clock);
  watch_room = -1;
  opens();
  is("the dose is kept, the payload comes again", pb_outbox()->n == 1 && !pb_data()->any, true);
  pb_link_close();
}

// The phone's new key and its answer about the one before cross: what went out goes once more, with the new key, and ends.
static void keys_cross(uint8_t *p, uint16_t n) {
  opens();
  phone(p, n, NULL);
  uint8_t *key = memmem(p, n, pb_outbox()->key, 32), id[16];
  is("the key stands in the payload", key != NULL, true);
  if (!key) return;
  for (int i = 0; i < 2; i++) { // the payload first, the answer first
    memcpy(id, pb_send_entry(SK_ENTRY_K_RAPID, 45, watch_clock)->id, 16);
    watch_runs(1000);
    is("a dose is on its way", watch_out[1] == SK_ASK_ENTRY && !memcmp(watch_out + 2, id, 16), true);
    watch_out_n = 0;
    key[0]++;
    sent_at(p, watch_clock);
    if (i) answers(id, SK_SAID_SIG);
    phone(p, n, NULL);
    if (!i) answers(id, SK_SAID_SIG);
    watch_runs(50);
    is("it goes again, and says that it waited for the key", watch_out_n > 40 && !memcmp(watch_out + 2, id, 16) && watch_out[28] == 1, true);
    watch_out_n = 0;
    watch_runs(5000);
    is("once", watch_out_n, 0);
    if (i) break;
    answers(id, SK_SAID_WHEN);
    is("not logged, and said", s_note.said == SK_SAID_WHEN && pb_outbox()->n == 0 && pb_outbox()->lost_n == 1, true);
    pb_send_seen(0);
  }
  answers(id, SK_SAID_SIG);
  is("refused with the new key it waits for another", pb_outbox()->items[0].wait, SK_WAIT_KEY);
  watch_runs(60000);
  is("and doesn't go meanwhile", watch_out_n, 0);
  pb_link_close();
}

// ---- Keep vibrating
static int s_flashes;
static void flash(void) { s_flashes++; }
static void repeats(uint8_t *p, uint16_t n, int32_t t0) {
  const uint8_t again[] = {1 << SK_RING_K_VERY_LOW, 1};
  watch_clock = t0;
  sent_at(p, t0);
  pb_ring_each(flash);
  pb_link_open(SK_PROFILE_FACE, changed);
  watch_buzzes = 0;
  phone(p, n, again);
  is("the first at once", watch_buzzes, 1);
  is("this payload says that it rings", (pb_ring_kinds() & 1 << SK_RING_K_VERY_LOW) != 0, true);
  watch_runs(20100);
  is("and every five seconds", watch_buzzes, 5);
  is("the screen with it", s_flashes, 4);
  watch_stills = 0;
  is("a button ends it", pb_ring_stop(), true);
  is("in the middle of a vibration too", watch_stills, 1);
  watch_runs(20000);
  is("for good", watch_buzzes, 5);
  is("the next button has nothing to end", pb_ring_stop(), false);
  phone(p, n, again);
  watch_quiet = true;
  watch_runs(20000);
  is("Quiet Time begins: still", watch_buzzes, 6);
  watch_quiet = false;
  watch_runs(5100);
  is("and ends", watch_buzzes, 7);
  watch_clock = t0 + SK_GONE_S + 1;
  watch_runs(60000);
  is("without a word of the phone it ends by itself", watch_buzzes, 7);
  is("nothing goes on", pb_ring_repeats(), false);
  pb_link_close();
}

static void fresh_watch(void) {
  pb_link_close();
  watch_empty();
  watch_full = watch_quiet = false;
  watch_buzzes = s_changes = 0;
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
  is("is quiet", watch_buzzes, 0);
  is("a ring", phone(p, c->n, low), true);
  is("vibrates once", watch_buzzes, 1);
  phone(p, c->n, none);
  is("no kind", watch_buzzes, 1);
  sent_at(p, t0 - 60);
  phone(p, c->n, low);
  is("whatever the payload beside it", watch_buzzes, 2);
  is("the older payload isn't taken", pb_data()->payload.sent, t0);
  watch_quiet = true;
  phone(p, c->n, low);
  is("Quiet Time", watch_buzzes, 2);
  phone(p, c->n, through);
  is("Quiet Time, and the person lets it through", watch_buzzes, 3);
  static uint8_t longest[SK_FACE_MESSAGE];
  is("the longest payload fits with a ring", phone(longest, sizeof longest, through), true);
  is("damaged, its ring still counts", watch_buzzes, 4);

  // a full storage: nothing is kept, and the screen goes on with what came
  fresh_watch();
  watch_full = true;
  sent_at(p, t0);
  pb_link_open(SK_PROFILE_FACE, changed);
  phone(p, c->n, NULL);
  is("shown though not kept", pb_data()->any && pb_data()->payload.g.on, true);
  uint8_t broken[SK_FACE_MESSAGE];
  memcpy(broken, p, c->n);
  sent_at(broken, t0 + 60);
  phone(broken, c->n - 1, NULL);
  is("a damaged message after it changes nothing", pb_data()->payload.sent, t0);
  is("the glucose stays", pb_data()->payload.g.on, true);
  watch_tight = true;
  phone(broken, c->n - 1, NULL);
  is("nor where there is no memory for a second one", pb_data()->payload.sent, t0);
  phone(broken, c->n, NULL);
  is("a whole one takes the kept one's place", pb_data()->payload.sent == t0 + 60 && pb_data()->payload.g.on, true);
  watch_tight = false;
  pb_link_close();
  watch_asked = 0;
  pb_link_open(SK_PROFILE_FACE, changed);
  is("opened again: nothing kept, never half of it", pb_data()->any, false);
  watch_runs(5);
  is("so it asks", watch_asked, 1);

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

  // the clock goes back while a face or the app is open: by an hour, and by less than the payload's age
  static const int32_t old[] = {600, 3000}, back[] = {3600, 2700};
  for (int i = 0; i < 2; i++) {
    fresh_watch();
    watch_clock = t0;
    pb_link_open(SK_PROFILE_FACE, changed);
    phone(p, c->n, NULL);
    for (int32_t s = 0; s < old[i]; s += 60) {
      watch_runs(60000);
      pb_link_tick(watch_clock);
    }
    is("an old glucose, ageing", pb_data()->any, true);
    watch_clock -= 30;
    pb_link_tick(watch_clock);
    is("the clock back by half a minute changes nothing", pb_data()->any, true);
    watch_asked = 0;
    pb_link_tick(watch_clock -= back[i]);
    is("set back it isn't shown as new", pb_data()->any, false);
    watch_runs(50);
    is("the phone is asked", watch_asked, 1);
    pb_link_close();
    watch_clock = t0 + 60;
    pb_link_open(SK_PROFILE_FACE, changed);
    is("nor when the clock comes there again", pb_data()->any, false);
    phone(p, c->n, NULL);
    pb_link_tick(watch_clock);
    is("what the phone says next stays", pb_data()->any, true);
    pb_link_close();
  }

  // the app: a payload with the key; the face: one that rings
  uint16_t keyed = sk_keyed(p);
  if (keyed) {
    fresh_watch();
    watch_clock = sent_of(p);
    writes(p, keyed);
    fresh_watch();
    keys_cross(p, keyed);
  }
  is("an app's payload with a key can be made of a case", keyed > 0, true);
  for (int i = 0; i < SK_CASES_N; i++) {
    static SkPayload q;
    static SkReading r2;
    c = &SK_CASES[i];
    if (c->profile != SK_PROFILE_FACE || sk_read(c->b, c->n, c->profile, &q) != SK_OK) continue;
    sk_reading(&r2, &q, 0, q.sent);
    if (!(sk_rings(&q, &r2) & 1 << SK_RING_K_VERY_LOW)) continue;
    fresh_watch();
    memcpy(p, c->b, c->n);
    repeats(p, c->n, q.sent);
    s_rung = true;
    break;
  }
  is("a face's payload that rings is among the cases", s_rung, true);

  printf("the link and the storage: %d checks, %d wrong\n", s_checks, s_wrong);
  return s_wrong != 0;
}
