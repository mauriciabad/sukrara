// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// What the app shows and what each button does (contracts/watchface/pebble/SPEC.md §2 to §4), without drawing anything: the screens
// read [st]. test/screens.c walks it on a computer. Not for the first Pebble, which has one page (one.c).
#pragma once
#include <pebble.h>

#include "pb_link.h"
#include "pb_send.h"

typedef enum { NOW, GRAPH, RANGE, AVERAGES, LIST, AMOUNT, SENDING, DONE, WAITS, LOST, PEN, MUTE, ALERT, REST, QR } Screen;
typedef enum { UP, SELECT, DOWN, BACK } Button;
typedef enum { MOVE_NONE, MOVE_UP, MOVE_DOWN, MOVE_IN, MOVE_OUT } Move; // where the screen comes from: the way the button points

#define HOLD_MS 800   // held this long: logged
#define PRESS_MS 250  // let go before: a press
#define ANSWER_WITHIN_MS 10000
#define UNDO_MS 10000
#define SAID_MS 3000
#define GUARD_MS 1000 // no button counts so soon after a screen came by itself
#define LEFT_MS 60000 // a choice nobody goes on with ends: three presses of one button, minutes apart, must not log a dose
#define SAME_KIND_S 900

enum { ROW_ALERT, ROW_PEN, ROW_LOST, ROW_WAITS, ROW_KIND, ROW_MUTED, ROW_LESS, ROW_USUAL, ROW_MUTE_ALL };
typedef struct {
  uint8_t what, i; // i: a kind, a side (SK_MUTE_SIDE_…), a place in the outbox or among what wasn't logged
  bool off;        // this phone takes no entries
} Row;
#define ROWS_MOST 24

typedef enum { HOLD_NONE, HOLD_PRESS, HOLD_RUNS, HOLD_FULL } Hold; // Select on the amount: let go now it is a press, or nothing
typedef struct {
  Screen stack[8];
  uint8_t n;
  Move move;        // how the shown one came
  uint32_t since;   // when, ms
  uint32_t guard;   // no button counts for this long after it, ms
  uint32_t pressed; // when a button last counted, ms
  uint8_t hours, period;
  bool phones; // they have been the phone's own
  int8_t sel, rest, pen; // the chosen rows; pen: -1 = none yet
  Row on;          // the chosen one of the list: rows above it come and go by themselves, and the phone changes their order
  // the amount
  uint8_t kind;
  bool when;       // its time is chosen, not the amount
  int8_t step;     // which way the number last went (it moves that way)
  int32_t tenths;
  int16_t ago;     // minutes before now
  uint8_t hold;    // Hold: only the watch's own timers take it on, never its clock, which the phone sets
  uint32_t held;   // since when, ms: for the picture alone
  // the answers: what goes, waits or is done
  SkItem it;
  uint8_t said;    // DONE, LOST: SK_SAID_…; SK_NOTHING: there was no room for it in the outbox
  bool gone;       // DONE: taken back before it went out; with SK_SAID_PEN: skipped, the pen has it
  // the mute
  uint8_t side, length;
  bool muted;
  int32_t until;   // the watch's clock, SK_NEVER
  // the alert
  uint8_t kinds, left; // what rings; what the person has already left
  bool by_phone;   // the phone opened the app for an alert: it closes when that is over
  bool touched, exit;
  bool news;       // something to say that came while they were at something else
} State;
extern State st;

void st_open(bool by_phone);
Screen st_top(void);
void st_press(Button b);
void st_long(Button b); // Up or Down held: the next usual amount
void st_hold(bool down); // Select on the amount
int st_held(void); // how far the hold has come, 0 to 100
void st_let_go(void); // something came over the app, or the finger went away: neither a press nor a hold
void st_told(const SkNote *note);
void st_rang(uint8_t kinds);
void st_changed(void);
void st_time(void); // called at least as often as st_wants says
uint32_t st_wants(void); // ms until it wants st_time again, 0 = nothing moves
uint32_t st_ms(void); // it only goes up, by the watch's clock: no measure for what can't be taken back

const SkReading *st_reading(void); // of now
int st_rows(Row *rows);      // the list
int st_rest(Row *rows);      // the rest of an alert
const SkUsual *st_usual(uint8_t kind); // NULL = this phone takes no entries
bool st_mute(uint8_t *side, int32_t *until); // what the phone has muted now
// a dose of this kind in the last 15 minutes, one that waits too: its tenths and minutes ago
bool st_same_kind(uint8_t kind, int32_t *tenths, int32_t *min);
bool st_waits(void); // whether something waits, or wasn't done
int st_newest_lost(void); // among what wasn't done: a dose before a mute; -1 = nothing
const SkItem *st_lost(int i); // as the item it was, until the next call
int st_length(void); // minutes, 0 = until unmuted
uint8_t st_alert_kind(void); // SK_RING_K_…: what the alert screen is about, the level before the trend
uint8_t st_alert_side(void); // SK_MUTE_SIDE_…: of that alert, not of the value (their limits are settings apart); all = no readings
