// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// THE OUTBOX (contracts/watchface/payload README "Entries from the watch", "Undo", "Mute"; Garmin's is
// apps/garmin/app/source/Outbox.mc): every entry, undo and mute the person confirms waits here, with the watch's own id,
// until the phone answers for it. The message being taken is not an answer. Plain C: the app stores the struct and sends the
// bytes. Only the app has it (profile app).
#pragma once
#include "sk_contract.h"
#include "sk_payload.h"

#define SK_OUTBOX_MOST 16
#define SK_REQUEST_MOST 80 // bytes of the longest request
#define SK_SENT_SHOWN_S 600
#define SK_CLOCK_TRIES 2

enum { SK_WAIT_SEND, SK_WAIT_KEY, SK_WAIT_PERSON, SK_WAIT_UPDATE };

typedef struct {
  uint8_t what; // SK_ASK_ENTRY, _UNDO, _MUTE
  uint8_t wait; // SK_WAIT_…: only SEND goes now; PERSON = the phone asks whether the pen has logged it already
  uint8_t id[16];
  uint8_t k, f; // an entry: SK_ENTRY_K_…; f: log it although the pen has one near
  uint8_t act, side, min; // a mute: SK_MUTE_DO_…, SK_MUTE_SIDE_…, minutes
  char amount[SK_AMOUNT_MOST + 1];
  int32_t t; // when it was taken, the phone's clock
  int32_t pen_t, pen_a; // the pen's entry near it
} SkItem;

typedef struct {
  uint8_t said; // SK_SAID_…; what the person hears about
  uint8_t what, k, act;
  uint8_t id[16];
  int32_t at;
} SkNote;

typedef struct {
  int32_t lead; // the phone's clock minus the watch's
  uint8_t has_key, n;
  uint8_t clock_tries; // the app sets it to 0 when it starts sending
  uint8_t key[32];
  uint32_t made; // ids made so far
  int32_t sent_at; // when the phone last stored one
  SkItem items[SK_OUTBOX_MOST];
} SkOutbox;

// A payload arrived: the clock's lead, a new key, what waited for an update, the entries the phone has already (their
// answer was lost). [how]: what sk_read said of it. True when the outbox changed.
bool sk_outbox_received(SkOutbox *o, const SkPayload *p, SkRead how, int32_t now);

// The person confirmed it: false = the outbox is full, nothing is kept and the screen must say so. [seed]: any bytes that
// change from call to call (the clock's milliseconds); the key and a counter make the id its own.
bool sk_outbox_entry(SkOutbox *o, uint8_t kind, int32_t tenths, int32_t at, uint32_t seed);
bool sk_outbox_mute(SkOutbox *o, uint8_t act, uint8_t side, uint8_t min, uint32_t seed);
bool sk_outbox_undo(SkOutbox *o, const uint8_t id[16]);
// the answer to the phone's question about the pen: log it anyway, or drop it
void sk_outbox_pen(SkOutbox *o, const uint8_t id[16], bool anyway);

// What goes next, or NULL: nothing without a key, and an undo only after its entry.
const SkItem *sk_outbox_next(const SkOutbox *o);
// Its request, signed, at the watch's clock [now]: how many bytes of [out] (SK_REQUEST_MOST)
uint16_t sk_outbox_request(const SkOutbox *o, const SkItem *it, int32_t now, uint8_t *out);
// the request for the payload of [profile]
uint16_t sk_ask(uint8_t profile, uint8_t *out);

// THE ANSWER RULE: what the phone answered. True = go on with the next one. [note]: what to tell the person (said SK_NOTHING
// = nothing). [other]: the phone's version (sk_update says which
// side to update).
#define SK_NOTHING 255
bool sk_outbox_answer(SkOutbox *o, const uint8_t *b, uint16_t n, int32_t now, SkNote *note, uint8_t *other);

// what the screen says about the outbox
enum { SK_SENDING_NONE, SK_SENDING_WAIT, SK_SENDING_ASK, SK_SENDING_UPDATE, SK_SENDING_SENT };
uint8_t sk_outbox_state(const SkOutbox *o, int32_t now);
// what the signature covers, for the tests: its characters in [out] (at least 100)
uint16_t sk_signed(const SkItem *it, int32_t s, char *out);
