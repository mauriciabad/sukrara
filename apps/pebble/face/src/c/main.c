// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// The Pebble watch face. For now the placeholder look (shared/pb_plain.h) with the time over it: the link, the rules and the
// storage are the real ones, the drawing comes with the approved design.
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
  char clock[8];
  clock_copy_time_string(clock, sizeof clock);
  graphics_draw_text(g, clock, fonts_get_system_font(FONT_KEY_GOTHIC_28_BOLD), GRect(0, b.size.h / 20, b.size.w, 34), GTextOverflowModeFill,
                     GTextAlignmentCenter, NULL);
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
  pb_link_open(SK_PROFILE_FACE, changed);
  tick_timer_service_subscribe(MINUTE_UNIT, tick);
  app_event_loop();
  tick_timer_service_unsubscribe();
  pb_link_close();
  layer_destroy(s_layer);
  window_destroy(s_window);
}
