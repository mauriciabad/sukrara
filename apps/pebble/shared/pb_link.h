// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// The link to Sukrara on the phone, for the app and the face (docs/68 "The link"): the payload it pushes is read, kept in the
// watch's storage and put in order; the watch asks when it opens and when a reading is late. Only an open app or face
// receives. Nothing of a value goes to the log.
#pragma once
#include <pebble.h>

#include "sk_reading.h"

typedef struct {
  SkPayload payload; // its texts point into the message kept with it
  bool any;          // there is one
  int32_t skew;      // sk_skew when it arrived
  int32_t clock;     // the watch's own, last seen: set back, nobody knows how old the payload is
  uint8_t version;   // the version the phone last spoke: sk_update says which side to update
} PbData;

// [changed]: a payload was taken, or the outbox moved: draw again
void pb_link_open(uint8_t profile, void (*changed)(void));
void pb_link_close(void);
const PbData *pb_data(void);
// the phone announced an alert: [kinds] a bit each (sk_announce); called before the payload beside it is taken, after the buzz
void pb_link_on_ring(void (*rang)(uint8_t kinds));
// asks the phone for the payload now
void pb_link_ask(void);
// the app has something to send (pb_send): it goes as soon as the radio is free
void pb_link_write(void);
// asks the phone for the payload when the kept one is late, at most once a minute (every minute's tick)
void pb_link_tick(int32_t now);
