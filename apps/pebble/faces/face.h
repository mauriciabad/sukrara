// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// What every watch face shares (contracts/watchface/pebble/SPEC.md §4, §5): what there is to show, worked out from the payload and
// the watch's clock when a message or the minute comes. A face draws it: `face_draw`, in its own folder, and nothing else.
#pragma once
#include "pb_line.h"
#include "pb_link.h"

enum { FACE_VALUE, FACE_NO_READINGS, FACE_WARM_UP, FACE_SENSOR_ENDED, FACE_WAITING, FACE_SET_UP };

#define FACE_HOURS 3
#define FACE_SLOTS (FACE_HOURS * 12 + 1)
#define FACE_MARKS 16

typedef struct {
  char clock[6];  // "14:35", "2:35"
  char date[12];  // "SAT 26", "SÁB 26"
  bool night;     // Quiet Time
  uint8_t state;  // FACE_…
  Value value;    // FACE_VALUE's
  int16_t mgdl;
  int16_t was;    // the arrow of the reading before it, degrees; 0 without one
  bool mmol;      // sizes go by the unit, never by the reading
  Part line[PARTS];
  uint8_t parts;
  bool says;      // the line says something about the glucose, not what the phone lends it
  bool rings;     // an alert rings that the glucose is the reason of
  char title[24], detail[32]; // in the value's place in every other state
  int16_t warm;   // how much of the warm-up is over, thousandths
  int32_t age;    // of the newest reading, minutes
  // its readings, every 5 minutes back from the newest one, 0 = none there
  int16_t past[FACE_SLOTS];
  uint8_t marks; // the treatments, newest first
  struct {
    int16_t ago; // minutes
    uint8_t kind;
  } mark[FACE_MARKS];
} Face;

// how the newest reading moves in, thousandths: 0 = as the one before, FACE_STILL = there; past it for a moment on the way
#define FACE_STILL 1000

void face_now(Face *f, const PbData *d, int32_t now, bool night);
// when the value stops being shown as current, or 0 when it isn't: the watch's clock
int32_t face_turns_old(const PbData *d, int32_t now);
// the glucose [ago] minutes before now, between its readings; 0 = nobody measured it
int face_past(const Face *f, int ago);

// ---- each face's own ----
void face_draw(const Face *f, int moved);
