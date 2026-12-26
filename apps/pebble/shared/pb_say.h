// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// What there is to say now, worked out from the payload and the time before anything is drawn: the value with its arrow, and the
// line under it (contracts/watchface/pebble/SPEC.md §5), the same on the faces and on the app's first screen. pb_line.h draws them.
#pragma once
#include "pb_marks.h"
#include "sk_reading.h"

enum { ARROW_NONE, ARROW_ONE, ARROW_TWO, ARROW_OLD }; // _OLD: a hollow ring in its place

typedef struct {
  char text[SK_WORD]; // "112", "6,2", "LO"
  int8_t level;       // of its range, sk_level's; 0 while it is old: nothing of an old value looks current
  bool old;           // struck through
  uint8_t arrow;
  int16_t deg; // the arrow's: up is positive
} Value;
// false: there is no value to show, none came or it is too old
bool value_now(Value *v, const SkPayload *p, const SkReading *r);

// a part of the line: an icon or a treatment's mark, or neither, and its words
typedef struct {
  int8_t icon, mark; // −1 = none
  uint8_t struck;    // how many bytes of its text, from the first, are struck through
  char t[28];
} Part;
#define PARTS 4

const char *level_word(int level, bool small);
// a duration: "35m", "2h 5m" · "35 min", "2 h 5 min"; [ago]: "35m ago" · "hace 35 min". [size]: at least 28
char *duration(char *b, size_t size, int32_t minutes, bool ago);
// what the glucose is, in words: its range out of range, a bell while an alert rings, a mute, the age. How many parts, 0 = it
// needs none. [rings]: sk_rings'
int status(Part *p, const SkPayload *x, const SkReading *r, uint16_t rings);
// what stands there then: the pump's active insulin and state, else the last treatment
int since(Part *p, const SkReading *r);

// a decimal as the watch's language writes it: 6.2 · 6,2. Changes [s]
char *decimals(char *s);
