// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// The Pebble app. For now one page with the placeholder look (shared/pb_plain.h): the link, the rules and the storage are the
// real ones; the chart, the numbers, the list, logging, mute and the alert come with the approved design.
#include <pebble.h>

#include "pb_link.h"
#include "pb_plain.h"

static Window *s_window;
static Layer *s_layer;

static void draw(Layer *layer, GContext *g) {
  GRect b = layer_get_bounds(layer);
  PlainInput in;
  PlainLayout l = plain_layout(b.size);
  plain_input(&in, pb_data(), time(NULL));
  plain_draw(g, b, &in, &l);
}

static void changed(void) { layer_mark_dirty(s_layer); }

static void tick(struct tm *t, TimeUnits u) {
  pb_link_tick(time(NULL));
  changed();
}

int main(void) {
  s_window = window_create();
  Layer *root = window_get_root_layer(s_window);
  s_layer = layer_create(layer_get_bounds(root));
  layer_set_update_proc(s_layer, draw);
  layer_add_child(root, s_layer);
  window_stack_push(s_window, true);
  // the first Pebble has room for the face's payload alone
  pb_link_open(SK_PROFILES & 2 ? SK_PROFILE_APP : SK_PROFILE_FACE, changed);
  tick_timer_service_subscribe(MINUTE_UNIT, tick);
  app_event_loop();
  tick_timer_service_unsubscribe();
  pb_link_close();
  layer_destroy(s_layer);
  window_destroy(s_window);
}
