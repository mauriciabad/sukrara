// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// THE DRAWING KIT of the app and the faces, as approved (contracts/watchface/pebble/SPEC.md §8): the ranges' colours with their
// shapes, numbers, texts, arrows, marks and icons. pb_line.h, on it, draws the value with its arrow and the line under it.
//
// A watch with 64 KB gives an app 2,016 bytes of stack and one text takes up to 1,224 of them. So:
//   - what is drawn on is global (`kit`), and nothing here keeps a text or a row on the stack;
//   - a function per screen, SCREEN, never inlined; first the picture, which gives its stack back, then the texts;
//   - what a screen shows is worked out when the message or the minute comes, not while drawing.
// The screens' tests measure it (test/screens).
#pragma once
#include <pebble.h>

#include "pb_fonts.h"
#include "pb_marks.h"

typedef struct {
  GContext *g;
  int16_t w, h;
  int16_t free; // the height that a timeline event over the face leaves: h without one
  bool night;   // dark, white on black
} Kit;
extern Kit kit;
// first thing in a layer's update
void kit_begin(GContext *g, GSize size, int free, bool night);

#define SCREEN __attribute__((noinline)) void

// ---- the screen ----
#define W (kit.w)
#define H (kit.h)
#define CX (W / 2)
#define CY (H / 2)
#define BIG (PBL_DISPLAY_WIDTH >= 200) // Time 2, Round 2
#define ROUND PBL_IF_ROUND_ELSE(1, 0)
#define COLOUR PBL_IF_COLOR_ELSE(1, 0)
// half the width of the screen at y
int chord(int y);
// how wide a line of text may be with its middle at y, at the most: to the rim of a round screen
int across(int y);

// ---- colours ----
// [hex] on a screen with colours, [two] on one with two
#define COLR(hex, two) PBL_IF_COLOR_ELSE(GColorFromHEX(hex), two)
#define PAPER (kit.night ? GColorBlack : GColorWhite)
#define INK (kit.night ? GColorWhite : GColorBlack)
#define SOFT (kit.night ? COLR(0xAAAAAA, GColorWhite) : COLR(0x555555, GColorBlack))
#define FAINT (kit.night ? COLR(0x555555, GColorLightGray) : COLR(0xAAAAAA, GColorLightGray))
// the field of a range and what is written on it. [level]: sk_level's, −2 very low … 0 in range … 3 extremely high
GColor field(int level);
GColor field_ink(int level);

// ---- the shape of a range: peaks over it, waves under it; one row for high and low, two for very, three for extremely ----
#define EDGE_ROW (BIG ? 7 : 5) // from a row to the next
#define EDGE (BIG ? 8 : 6)     // how high a row is
int edges(int level);          // how many rows, 0 in range
int edge(int level, int x);    // how far the edge stands out at x
// the field with its edge at y: down to [bottom], or up to the top of the screen
void field_down(int y, int level, GColor colour, GColor ink, GColor crest, int bottom);
void field_up(int y, int level, GColor colour, GColor ink);

// ---- shapes ----
void rect(int x, int y, int w, int h, int r, GColor c);
void disc(int x, int y, int r, GColor c);
void ring(int x, int y, int r, int stroke, GColor c);
void line(int x0, int y0, int x1, int y1, int stroke, GColor c);
void poly(const GPoint *p, int n, GColor c);
void poly_line(const GPoint *p, int n, int stroke, GColor c);

// ---- texts, in the watch's own font ----
enum { G14, G14B, G18, G18B, G24, G24B, G28, G28B };
enum { AT_LEFT, AT_MIDDLE, AT_RIGHT };
// one line; y is the middle of its capitals
void txt(int font, const char *s, int x, int y, int at, GColor c);
int txtw(int font, const char *s);
// the largest type of the same weight, from [font] down, in which it fits
int fitf(const char *s, int font, int w);
// wrapped in w from [top] (of its capitals) on; gives where it ends
int para(int font, const char *s, int x, int top, int w, int at, GColor c);

// ---- numbers, in ours ----
// y is the top of its digits
void num(NumFont f, const char *s, int x, int y, GColor c, int at);
int numw(NumFont f, const char *s);
GFont number_font(uint32_t resource);

// ---- arrows and lines ----
// a trend's: degrees, up is positive
void arrow(int x, int y, int len, int deg, GColor c);
// through what is old, with a gap of the ground around it
void strike(int x, int y, int w, int thick, GColor c, GColor ground);

// ---- treatments ----
GColor kcol(int kind);  // on paper
GColor kfill(int kind); // as a field
GColor kink(int kind);  // on that field
void markc(int kind, int x, int y, int s, GColor c);
void mark(int kind, int x, int y, int s); // in its colour
// what keeps a mark apart from what is behind it: its own shape, 2 px larger on every side, whole inside
void mark_edge(int kind, int x, int y, int s, GColor c);

// ---- icons (pb_marks.h); [ground]: what they stand on ----
void icon(int i, int x, int y, int s, GColor c, GColor ground);
// those of the line under the glucose alone: I_BELL, I_OFF, I_DROP, I_DROPOLD, I_STATE. A face that draws no others leaves them out
void line_icon(int i, int x, int y, int s, GColor c, GColor ground);
