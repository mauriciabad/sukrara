// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// THE OUTBOX (contracts/watchface/payload README "Entries from the watch", "Undo", "Mute"; Garmin's is
// apps/garmin/app/source/Outbox.mc): every entry, undo and mute the person confirms waits here, with the watch's own id,
// until the phone answers for it. The message being taken is not an answer. Plain C: pb_store keeps it, pb_send sends the
// bytes. Only the app has it (profile app).
#pragma once
#include "sk_contract.h"
#include "sk_payload.h"

#define SK_OUTBOX_MOST 16
#define SK_LOST_MOST 6
#define SK_REQUEST_MOST 88 // bytes of the longest request
#define SK_CLOCK_TRIES 2
// what silences (mute, less) never waits longer than this for the phone: no alert is silenced by an old press
#define SK_MUTE_LATE_S 600

enum { SK_WAIT_SEND, SK_WAIT_KEY, SK_WAIT_PERSON, SK_WAIT_UPDATE };

#define SK_SENT_BEFORE 2

typedef struct {
  uint8_t what; // SK_ASK_ENTRY, _UNDO, _MUTE
  uint8_t wait; // SK_WAIT_…: only SEND goes now; PERSON = the phone asks whether the pen has logged it already
  uint8_t id[16];
  uint8_t k, f, late; // an entry (an undo: of which): SK_ENTRY_K_…; f: log it although the pen has one near; late: it waited for the key
  uint8_t act, side, min; // a mute: SK_MUTE_DO_…, SK_MUTE_SIDE_…, minutes
  uint8_t unsure; // an undo: of an entry that the phone never answered for
  uint8_t sent; // 0, or it has gone out: the phone may have it, though no answer came. SK_SENT_BEFORE: not with the key that is here now
  char amount[SK_AMOUNT_MOST + 1];
  // when it was taken and when it was confirmed, the watch's clock: the lead of the moment it goes makes them the phone's
  int32_t at, pressed;
  int32_t pen_t, pen_a; // the pen's entry near it
} SkItem;

// what left without being done: an entry that wasn't logged, a mute or an undo that wasn't done. Said until the person has seen it, or the
// phone's log has the entry after all
typedef struct {
  uint8_t what, act, side; // as an item's
  uint8_t k, why; // SK_SAID_…
  uint8_t id[4];
  char amount[SK_AMOUNT_MOST + 1];
  int32_t at;
} SkLost;

typedef struct {
  uint8_t said; // SK_SAID_…: always one when an item has left or asks; SK_NOTHING = it stays as it was
  SkItem it;
} SkNote;

typedef struct {
  int32_t lead; // the phone's clock minus the watch's
  uint8_t has_key, n, lost_n;
  uint8_t clock_tries; // set to 0 when sending starts
  uint8_t key[32];
  uint32_t made; // ids made so far
  SkLost lost[SK_LOST_MOST]; // the newest last
  SkItem items[SK_OUTBOX_MOST]; // the last: what stands before it is stored apart
} SkOutbox;

// A payload arrived: the clock's lead, a new key, what waited for an update, the entries the phone has already (their
// answer was lost). [how]: what sk_read said of it. True when the outbox changed.
bool sk_outbox_received(SkOutbox *o, const SkPayload *p, SkRead how, int32_t now);

// The person confirmed it at the watch's clock [now]: what waits now, or NULL = the outbox is full, nothing is kept and the
// screen must say so. [seed]: any bytes that change from call to call (the clock's milliseconds); the key and a counter
// make the id its own.
const SkItem *sk_outbox_entry(SkOutbox *o, uint8_t kind, int32_t tenths, int32_t at, int32_t now, uint32_t seed);
// Their last word on a side counts: one about the same that hasn't gone out yet leaves for it.
const SkItem *sk_outbox_mute(SkOutbox *o, uint8_t act, uint8_t side, uint8_t min, int32_t now, uint32_t seed);
// takes back an entry that the phone has stored
const SkItem *sk_outbox_undo(SkOutbox *o, const SkItem *entry, int32_t now);
// Takes back what waits: gone at once if it never went out (true); else the phone may have it, and what undoes it goes in its
// place (false: an entry's undo has its id, a mute's end one of its own).
bool sk_outbox_cancel(SkOutbox *o, const uint8_t id[16], int32_t now, uint32_t seed);
// the answer to the phone's question about the pen: log it anyway, or drop it
void sk_outbox_pen(SkOutbox *o, const uint8_t id[16], bool anyway);
const SkItem *sk_outbox_find(const SkOutbox *o, const uint8_t id[16]);
// the person has seen that it wasn't done
void sk_outbox_seen(SkOutbox *o, int i);

// A mute that has waited too long leaves: true = one did, [note] says which (ask again until false). [went]: also one that has gone out. The
// phone may have done it, and says so when it is asked under the same id; it never does one that old now.
bool sk_outbox_expire(SkOutbox *o, int32_t now, bool went, SkNote *note);
// What goes next, or NULL: nothing without a key, and an undo only after its entry.
const SkItem *sk_outbox_next(const SkOutbox *o);
// Its request, signed, at the watch's clock [now]: how many bytes of [out] (SK_REQUEST_MOST)
uint16_t sk_outbox_request(const SkOutbox *o, const SkItem *it, int32_t now, uint8_t *out);
void sk_outbox_went(SkOutbox *o, const uint8_t id[16]);
// the request for the payload of [profile]
uint16_t sk_ask(uint8_t profile, uint8_t *out);

// THE ANSWER RULE: what the phone answered. True = go on with the next one. [note]: what became of the item. [other]: the
// phone's version (sk_update says which side to update).
#define SK_NOTHING 255
bool sk_outbox_answer(SkOutbox *o, const uint8_t *b, uint16_t n, int32_t now, SkNote *note, uint8_t *other);

// what the signature covers, for the tests: its characters in [out] (at least 112)
uint16_t sk_signed(const SkItem *it, int32_t lead, int32_t s, char *out);
