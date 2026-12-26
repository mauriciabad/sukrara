// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// The app's screens, drawn (contracts/watchface/pebble/SPEC.md §2, §8) from the kit the faces have too. What a screen shows is worked out
// in view_update, when a message or a minute comes, never while drawing: the stack is small (pb_kit.h).
#pragma once
#include "pb_line.h"
#include "sk_words.h"
#include "state.h"

#define FT (BIG ? G24B : G18B) // titles
#define FB (BIG ? G18B : G14B) // words
#define FR (BIG ? G18 : G14)   // their details
#define FH (BIG ? G28B : G24B) // what the screen says
#define FM (BIG ? G24 : G18)
// the watch's texts are set larger than its model's own: what the person does is written one size up, where it fits
extern bool g_large;
#define UP(font) ((font) + (g_large && (font) < G28 ? 2 : 0))
#define BAR (ROUND ? (BIG ? 42 : 36) : BIG ? 34 : 30) // the action bar's width
// the numbers' sizes, by the screen and the unit, never by the reading
#if PBL_DISPLAY_WIDTH >= 200
#define NUM_BIG N_A60
#define NUM_MID N_A48
#define NUM_SMALL N_A36
#else
#define NUM_BIG N_A48
#define NUM_MID N_A36
#define NUM_SMALL N_A28
#endif
#define T(word) sk_word(SK_W_##word)

typedef struct {
  const SkPayload *p;
  SkReading r;
  bool any, other, value; // there is a payload; of another version; it has a value to show
  uint8_t state;          // without a value: V_…
  Value v;
  Part line[PARTS], foot[PARTS];
  uint8_t line_n, foot_n;
  uint8_t loud;    // what stands at the bottom has to be seen: LOUD_…
  bool out;        // out of range, and current
  int16_t hist[SK_PROFILES & 2 ? 220 : 40];
  uint8_t hist_n;
  uint16_t rings;
} View;
enum { LOUD_AWAY = 1, LOUD_WAITS }; // the phone is out of reach, something waits for it
enum { V_VALUE, V_WAITING, V_NO_SENSOR, V_NONE, V_WARMING, V_ENDED };
extern View view;
void view_update(void);
extern int g_hours; // of Now's graph
void one_press(int hours); // a button of the first Pebble (one.c)
extern int g_bump;   // px the changed number still has to go
extern bool g_flash; // it vibrates again: the alert's colours turn over for a moment
extern uint8_t g_dots;

// ---- texts, each in a buffer of its own until the next call
const char *clock_text(int32_t t);             // of the watch's clock
const char *amount_text(uint8_t kind, int32_t milli); // "4.5u", "30g"
const char *item_amount(const SkItem *it);
bool maybe(const SkItem *it); // it went out and no answer came: the phone may have done it
const char *not_done(const SkItem *it, bool yet); // "Not muted yet", "May be muted"
const char *not_done_row(const SkItem *it, bool yet); // the same where a dose says which: "4.5u not logged yet"
const char *app_line(int32_t *ends); // in the watch's list of apps
const char *with(const char *format, const char *s); // one %s
const char *with_n(const char *format, int n);       // one %d, maybe with a %%
const char *ago_text(int32_t minutes, bool ago);
const char *state_words(void); // "No readings"
const char *state_when(void);  // "since 13:05"
int room(int y);               // how wide a line in the middle may be there

// ---- parts of the screens
enum { G_HOURS = 1, G_LIMITS = 2, G_MARKS = 4, G_AMOUNTS = 8 };
void graph(GRect r, int hours, int flags);
#define BAR_ADD 100  // + a kind: its mark with a plus in it
#define BAR_KIND 200 // + a kind: its mark
void bar(int up, int select, int down);
void nub(int i); // Select's half circle at the right edge
void more(bool up, bool down);
void flood(int x, int y, int r); // on a screen with two colours: inside the circle black and white change places

void screen_now(void);
void screen_graph(void);
void screen_range(void);
void screen_averages(void);
void screen_page(void); // nothing to show yet, or another version
void screen_qr(void);
#ifndef PBL_PLATFORM_APLITE
void screen_list(void);
void screen_rest(void);
void screen_amount(void);
void screen_sending(void);
void screen_answer(void); // DONE, WAITS, LOST
void screen_pen(void);
void screen_mute(void);
void screen_alert(void);
#endif
