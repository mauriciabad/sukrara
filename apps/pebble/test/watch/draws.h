// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// A screen of 144 × 168 with colours that draws nothing and remembers the words (draws.c): what an app's own screens say. pebble.h has
// it where a program is built with -DWATCH_DRAWS. How it looks is test/screens', in the emulator.
#pragma once
#include <stdio.h>

typedef void *GFont;
typedef struct {
  int16_t x, y;
} GPoint;
typedef struct {
  int16_t w, h;
} GSize;
typedef struct {
  GPoint origin;
  GSize size;
} GRect;
typedef struct {
  uint8_t argb;
} GColor;
typedef struct GContext GContext;
typedef struct GBitmap GBitmap;
#define GRect(x, y, w, h) ((GRect){{(x), (y)}, {(w), (h)}})
#define GPoint(x, y) ((GPoint){(x), (y)})
#define GColorFromHEX(v) ((GColor){(v) >> 16 & 255})
#define GColorBlack ((GColor){0})
#define GColorWhite ((GColor){255})
#define PBL_COLOR
#define PBL_DISPLAY_WIDTH 144
#define PBL_IF_COLOR_ELSE(a, b) (a)
#define PBL_IF_ROUND_ELSE(a, b) (b)
#define TRIG_MAX_ANGLE 65536
#define DEG_TO_TRIGANGLE(a) ((a) * TRIG_MAX_ANGLE / 360)
enum { GOvalScaleModeFitCircle, GCompOpSet };
enum { RESOURCE_ID_A_28, RESOURCE_ID_A_36, RESOURCE_ID_A_48, RESOURCE_ID_SETUP_ICON };
#define graphics_context_set_fill_color(g, c) (void)(c)
#define graphics_context_set_stroke_color(g, c) (void)(c)
#define graphics_context_set_stroke_width(g, w) (void)(w)
#define graphics_context_set_compositing_mode(g, m) (void)(m)
#define graphics_draw_round_rect(g, r, c) (void)(r)
#define graphics_draw_rect(g, r) (void)(r)
#define graphics_draw_arc(g, r, m, a, b) (void)((a) + (b))
#define graphics_fill_radial(g, r, m, t, a, b) (void)((a) + (b))
#define graphics_draw_bitmap_in_rect(g, b, r) (void)(r)
#define gbitmap_create_with_resource(id) NULL
#define gbitmap_get_bounds(b) GRect(0, 0, 0, 0)
#define gbitmap_destroy(b) (void)(b)

extern char watch_said[600]; // every text drawn since the test emptied it, each after a |
extern int watch_mark;         // the newest treatment's mark drawn in one colour, as beside a button; -1 = none since the test said so
