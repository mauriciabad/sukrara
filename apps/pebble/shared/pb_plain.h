// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// A PLACEHOLDER look, until the owner has approved the design (docs/68 "Plan" 5): the value, its arrow as a word, its age and
// what the person must know instead of them. One seam, as on Garmin (apps/garmin/README.md "One seam"): the design replaces the
// layout and the drawing, not what comes before.
//   input   PlainInput, from the payload and the watch's clock, nothing else
//   layout  plain_layout, a pure function of the screen
//   draw    plain_draw
#pragma once
#include <pebble.h>

#include "pb_link.h"

typedef struct {
  char value[SK_WORD]; // "" = none to show
  bool struck, arrow;
  int32_t deg;
  char line[40]; // under it: the age, or why there is no value
} PlainInput;

typedef struct {
  GRect value, line;
  GPoint arrow;
} PlainLayout;

void plain_input(PlainInput *in, const PbData *d, int32_t now);
PlainLayout plain_layout(GSize screen);
void plain_draw(GContext *g, GRect bounds, const PlainInput *in, const PlainLayout *l);
