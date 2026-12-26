// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// The program of every watch face: the link to the phone, the minute, the way a new reading moves in, and the face's own drawing.
#include <pebble.h>

#include "face.h"

#define MOVES_MS 420
#define FRAME_MS 40

static Window *s_window;
static Layer *s_layer;
static Face s_face;
static AppTimer *s_old, *s_frame;
static int32_t s_read_at = SK_NIL; // of the reading on the screen, the phone's clock
static uint32_t s_started;         // ms, of the move
static int s_moved = FACE_STILL, s_was; // Face.was

static __attribute__((noinline)) void begin(Layer *layer, GContext *g) {
  GRect b = layer_get_bounds(layer);
  kit_begin(g, b.size, PBL_IF_RECT_ELSE(layer_get_unobstructed_bounds(layer).size.h, b.size.h), s_face.night);
}

static void draw(Layer *layer, GContext *g) {
  begin(layer, g); // apart: what it keeps would be on the stack below every text
  face_draw(&s_face, s_moved);
}

static void show(void);

static void turned_old(void *context) {
  s_old = NULL;
  show();
}

// works out what there is to show, now and at the second when the value turns old
static void show(void) {
  int32_t now = time(NULL), at = face_turns_old(pb_data(), now);
  face_now(&s_face, pb_data(), now, quiet_time_is_active());
  s_face.was = s_was;
  if (s_old) app_timer_cancel(s_old);
  s_old = at ? app_timer_register((at - now) * 1000, turned_old, NULL) : NULL;
  layer_mark_dirty(s_layer);
}

static uint32_t ms(void) {
  time_t s;
  uint16_t part;
  time_ms(&s, &part);
  return (uint32_t)s * 1000 + part;
}

// quick, then a little past its place and back into it
static int eased(int32_t p) {
  int32_t q = p - 1000;
  return 1000 + 2702 * (q * q / 1000 * q / 1000) / 1000 + 1702 * (q * q / 1000) / 1000;
}

static void frame(void *context) {
  uint32_t t = ms() - s_started;
  s_moved = t < MOVES_MS ? eased(t * 1000 / MOVES_MS) : FACE_STILL;
  s_frame = t < MOVES_MS ? app_timer_register(FRAME_MS, frame, NULL) : NULL;
  layer_mark_dirty(s_layer);
}

// A payload was taken. A new reading moves in from the one before, by day: at night nobody looks, and every frame costs battery
static void changed(void) {
  const SkG *g = &pb_data()->payload.g;
  bool newer = g->on && s_read_at != SK_NIL && g->t > s_read_at;
  s_read_at = g->on ? g->t : SK_NIL;
  s_was = s_face.state == FACE_VALUE && !s_face.value.old ? s_face.value.deg : 0;
  show();
  if (!s_frame) s_moved = FACE_STILL;
  if (!newer || s_face.night || s_face.state != FACE_VALUE || s_face.value.old || s_frame) return;
  s_started = ms();
  frame(NULL);
}

static void tick(struct tm *t, TimeUnits u) {
  pb_link_tick(time(NULL));
  show();
}

__attribute__((unused)) static void uncovered(void *context) { layer_mark_dirty(s_layer); }

int main(void) {
  s_window = window_create();
  Layer *root = window_get_root_layer(s_window);
  s_layer = layer_create(layer_get_bounds(root));
  layer_set_update_proc(s_layer, draw);
  layer_add_child(root, s_layer);
  pb_link_open(SK_PROFILE_FACE, changed);
  if (pb_data()->any && pb_data()->payload.g.on) s_read_at = pb_data()->payload.g.t;
  show();
  window_stack_push(s_window, true);
  tick_timer_service_subscribe(MINUTE_UNIT, tick);
  unobstructed_area_service_subscribe((UnobstructedAreaHandlers){.did_change = uncovered}, NULL);
  app_event_loop();
  unobstructed_area_service_unsubscribe();
  tick_timer_service_unsubscribe();
  pb_link_close();
  layer_destroy(s_layer);
  window_destroy(s_window);
}
