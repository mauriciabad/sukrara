// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// What the tests do to the stand-in for the watch (pebble.h beside it), and what it saw.
#pragma once
#include <pebble.h>

extern int watch_asked, watch_buzzes; // requests that went out; how often it vibrated
extern int watch_stills;              // how often what vibrates was ended
extern bool watch_quiet, watch_full;  // Quiet Time; a storage with no room left
extern const char *watch_language;   // "en_US", "es_ES"
extern bool watch_far;                // the phone is out of reach
extern uint8_t watch_out[256];        // the newest request
extern uint16_t watch_out_n;

extern bool watch_tight;              // no memory for a second payload beside the kept one
extern int watch_room;                // how many more new values the storage takes; -1 = any

typedef struct {
  uint32_t key;
  const uint8_t *b;
  uint16_t n;
} WatchPart;
// A message of the phone: the app's callback runs, and true = the watch then says that it was taken, as the firmware does. False: it is
// longer than the message box the app opened, or no app listens: the callback never sees it.
bool watch_gets(const WatchPart *parts, int n);
// Lets [ms] go by: the timers that fall due run, in their order.
void watch_runs(uint32_t ms);
// The app is busy for [ms]: the time goes by, and what falls due runs only once it is free again.
void watch_blocks(uint32_t ms);
// The phone comes into reach, or leaves it.
void watch_goes(bool far);
// an empty storage
void watch_empty(void);
