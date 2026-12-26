// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// What a watch makes of the payload at the time it draws (contracts/watchface/payload/README.md "On the watch"): the port of
// SukraraFace.Reading (apps/garmin/sdk/source/read/SukraraFace.mc), held to it by the same cases. Plain C without a Pebble
// header, a float or memory of its own, so it runs on a computer too (apps/pebble/test). Decimals are thousandths.
#pragma once
#include <stddef.h>
#include "sk_contract.h"
#include "sk_payload.h"

enum { SK_FRESH, SK_LATE, SK_STRUCK, SK_GONE };
enum { SK_STATUS_NONE, SK_STATUS_AUTO, SK_STATUS_QUIET, SK_STATUS_MUTED };
enum { SK_LIFE_NONE, SK_LIFE_WARMUP, SK_LIFE_ALMOST, SK_LIFE_OK, SK_LIFE_ENDING, SK_LIFE_ENDED };

typedef struct {
  int32_t now;
  // the newest reading; SK_NIL = none
  int32_t mgdl, read_at, age_s;
  uint8_t look; // SK_FRESH…: the one place that says how a value may be shown
  int32_t rate, band, deg;
  bool arrow, doubled;
  bool chart; // its history may still be drawn
  // the pill: seconds left, SK_NEVER, or SK_NIL without a countdown; side SK_ST_SIDE_…, SK_NIL = all or none
  uint8_t status;
  int32_t side, left;
#if SK_PROFILES & 3
  const SkLast *last;
  int32_t last_at;
  uint8_t sensor;
  int32_t warm, ready_at, life_s, left_s;
  int32_t pump_at, iob, mode; // mode SK_PUMP_M_K_…
  bool iob_old;
  SkText word; // the mode as Sukrara's card says it
#endif
#if SK_PROFILES & 1
  int32_t tir;
#endif
} SkReading;

// [skew]: sk_skew of the payload when it arrived; [now]: the watch's clock
void sk_reading(SkReading *r, const SkPayload *p, int32_t skew, int32_t now);
// how a value read [age] ago may be shown; [old]: the age at which it is struck
uint8_t sk_look(int32_t age, int32_t old);
int32_t sk_skew(int32_t sent, int32_t now);
// whether a payload sent at [incoming] replaces the stored one
bool sk_replaces(int32_t stored, int32_t incoming, int32_t now);
// THE VERSION RULE: which side to update, SK_UPDATE_…
uint8_t sk_update(uint8_t version);
// the band of a value: −2 very low, −1 low, 0 in range, 1 high, 2 very high, 3 extremely high
int sk_level(const SkPayload *p, int32_t mgdl);

#define SK_WORD 16 // what the texts below need
// a glucose value, in mg/dL or mmol/L: "112", "6.2", "LO", "HI"
char *sk_text(char *b, int32_t mgdl, bool mmol);
// a treatment's amount exactly as dosed: "1.725", "30"
char *sk_amount(char *b, int32_t milli, bool carbs);
// active insulin as the card writes it: "0.58", "2.4"
char *sk_units(char *b, int32_t milli);

// ---- the chart ----
// the history's values, oldest first, 0 = a gap; how many (at most [most])
int sk_history(const SkText *hist, int16_t *out, int most);
// minutes before the newest reading of the k-th value back from it (1 = the one before)
int sk_slot_min(int k);
// across: the pixel, 0 to [w], of a time [ago] seconds back in a window of [window] seconds; −1 = before it
int sk_across(int32_t ago, int32_t window, int w);
// up: the pixels above the chart's bottom, 0 to [h], of a value
int sk_up(int32_t mgdl, int h);

// ---- what rings (apps/garmin/shared/alert/Ring.mc) ----
// the kinds that ring now, a bit each (1 << SK_RING_K_…): none once the reading is struck, except no data
uint16_t sk_rings(const SkPayload *p, const SkReading *r);
// what the phone asks to be announced now (the message's SK_KEY_RING): the kinds, a bit each as in sk_rings, and how. Only
// this vibrates, never a kind that is new in `ring`: the phone sends it when no notification says the same alert (docs/68)
typedef struct {
  uint8_t kinds;
  bool repeats, sound, through_quiet;
} SkAnnounce;
// false: [b] isn't one, nothing is announced
bool sk_announce(const uint8_t *b, size_t n, SkAnnounce *out);
#if SK_PROFILES & 2
// the day's treatments: how many of its lists' places hold a whole one
int sk_treatments(const SkPayload *p);
#endif
