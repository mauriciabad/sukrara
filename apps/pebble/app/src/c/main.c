// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// The Pebble app: one window that draws the screen of the state (state.c), the buttons, and what moves. Something moves only after a
// button or when a reading arrives while somebody looks, for less than a fifth of a second, and never on the way of an alert.
#include "draw.h"
#include "pb_ring.h"

static Window *s_window;
static Layer *s_layer;
static AppTimer *s_timer;
static uint8_t s_frame, s_bump_frame; // of the screen that comes in, of the number that changed
static int8_t s_bump;                 // where it comes from: 1 = below
#define FRAME_MS 33
static const int8_t s_path[] = {24, 9, -3, 0}; // on a large screen, px: it overshoots a little and stands
#define FRAMES ((int)sizeof s_path)

#if SK_PROFILES & 2
#define LOOKED_AT_MS 30000
static uint32_t s_pressed;
static bool s_holding;
#endif

// apart, so that nothing of it stays on the stack while a screen draws
static __attribute__((noinline)) void begin(Layer *layer, GContext *g) {
  GRect b = layer_get_bounds(layer);
  kit_begin(g, b.size, b.size.h, quiet_time_is_active());
  g_large = preferred_content_size() > (BIG ? PreferredContentSizeLarge : PreferredContentSizeMedium);
  graphics_context_set_antialiased(g, true);
  graphics_context_set_fill_color(g, PAPER);
  graphics_fill_rect(g, GRect(-b.origin.x, -b.origin.y, W, H), 0, GCornerNone);
  graphics_fill_rect(g, GRect(0, 0, W, H), 0, GCornerNone);
}

static void draw(Layer *layer, GContext *g) {
  begin(layer, g);
#if SK_PROFILES & 2
  static void (*const screens[])(void) = {
      [NOW] = screen_now, [GRAPH] = screen_graph, [RANGE] = screen_range, [AVERAGES] = screen_averages, [LIST] = screen_list,
      [AMOUNT] = screen_amount, [SENDING] = screen_sending, [DONE] = screen_answer, [WAITS] = screen_answer, [LOST] = screen_answer,
      [PEN] = screen_pen, [MUTE] = screen_mute, [ALERT] = screen_alert, [REST] = screen_rest, [QR] = screen_qr};
  Screen s = st_top();
  if (s != NOW) {
    screens[s]();
    return;
  }
#endif
  if (view.other || view.state == V_WAITING || view.state == V_NO_SENSOR) {
    screen_page();
  } else {
    screen_now();
  }
}

static void moves(void *context);
static void again(uint32_t ms) {
  if (s_timer) app_timer_cancel(s_timer);
  s_timer = app_timer_register(ms, moves, NULL);
}

// where the screen and the number stand in this frame
static void place(void) {
  int x = 0, y = 0;
#if SK_PROFILES & 2
  int by = s_frame < FRAMES ? s_path[s_frame] * (BIG ? 3 : 2) / 3 : 0;
  if (st.move == MOVE_DOWN) y = by;
  if (st.move == MOVE_UP) y = -by;
  if (st.move == MOVE_IN) x = by;
  if (st.move == MOVE_OUT) x = -by;
#endif
  GRect f = layer_get_frame(s_layer);
  layer_set_bounds(s_layer, GRect(x, y, f.size.w, f.size.h));
  g_bump = s_bump_frame < FRAMES ? s_bump * s_path[s_bump_frame] / 3 : 0;
  layer_mark_dirty(s_layer);
}

static void next(void) { // when it has to be drawn again
  uint32_t ms = 0;
#if SK_PROFILES & 2
  ms = st_wants();
#endif
  if (s_frame < FRAMES || s_bump_frame < FRAMES) ms = FRAME_MS;
  if (ms) again(ms);
}

static void leave(void) {
#if SK_PROFILES & 2
  if (st.exit) window_stack_pop_all(false);
#endif
}

static void moves(void *context) {
  s_timer = NULL;
  if (s_frame < FRAMES) s_frame++;
  if (s_bump_frame < FRAMES) s_bump_frame++;
#if SK_PROFILES & 2
  uint32_t shown = st.since;
  g_dots = (st_ms() - st.since) / 300;
  st_time();
  if (st.since != shown) s_frame = 0;
#endif
  place();
  next();
  leave();
}

#if SK_PROFILES & 2
static void bump(int from) {
  s_bump = from;
  s_bump_frame = 0;
}

// a button, or what the phone said, may have brought another screen
static void after(uint32_t shown) {
  if (st.since != shown) {
    s_frame = st.move == MOVE_NONE || st_top() == ALERT ? FRAMES : 0;
    s_bump_frame = FRAMES;
  }
  view_update();
  place();
  next();
  leave();
}

static void flash_over(void *context) {
  g_flash = false;
  layer_mark_dirty(s_layer);
}
static void flash(void) {
  if (st_top() != ALERT) return;
  g_flash = true;
  layer_mark_dirty(s_layer);
  app_timer_register(300, flash_over, NULL);
}

static void rang(uint8_t kinds) {
  uint32_t shown = st.since;
  st_rang(kinds);
  if (!quiet_time_is_active()) light_enable_interaction();
  after(shown);
  flash();
}

static void told(const SkNote *note) {
  uint32_t shown = st.since;
  st_told(note);
  after(shown);
}

static void press(Button b) {
  uint32_t shown = st.since;
  int32_t tenths = st.tenths, ago = st.ago, length = st.length;
  s_pressed = st_ms();
  st_press(b);
  if (st.since == shown && (st.tenths != tenths || st.length != length) && st.ago == ago) bump(st.step);
  after(shown);
}
static void up(ClickRecognizerRef r, void *x) { press(UP); }
static void down(ClickRecognizerRef r, void *x) { press(DOWN); }
static void back(ClickRecognizerRef r, void *x) { press(BACK); }
static void held(Button b) {
  int32_t tenths = st.tenths;
  st_long(b);
  if (st.tenths != tenths) bump(st.step);
  after(st.since);
}
static void up_held(ClickRecognizerRef r, void *x) { held(UP); }
static void down_held(ClickRecognizerRef r, void *x) { held(DOWN); }

static void select_down(ClickRecognizerRef r, void *x) {
  s_holding = st_top() == AMOUNT;
  if (!s_holding) {
    press(SELECT);
    return;
  }
  s_pressed = st_ms();
  st_hold(true);
  after(st.since);
}
static void select_up(ClickRecognizerRef r, void *x) {
  if (!s_holding) return;
  s_holding = false;
  uint32_t shown = st.since;
  st_hold(false);
  after(shown);
}

static void lets_go(void) {
  s_holding = false;
  st_let_go();
  layer_mark_dirty(s_layer);
}

static void clicks(void *context) {
  window_single_click_subscribe(BUTTON_ID_UP, up);
  window_single_click_subscribe(BUTTON_ID_DOWN, down);
  window_single_click_subscribe(BUTTON_ID_BACK, back);
  window_long_click_subscribe(BUTTON_ID_UP, 450, up_held, NULL);
  window_long_click_subscribe(BUTTON_ID_DOWN, 450, down_held, NULL);
  window_raw_click_subscribe(BUTTON_ID_SELECT, select_down, select_up, NULL);
}

#ifdef PBL_TOUCH
// a finger at the right edge is the button beside it, as long as it stays there: slid away, it is neither a press nor a hold
static bool beside(const TouchEvent *e, int zone, int slack) {
  return e->x >= W - BAR - 8 - slack && e->y >= zone * H / 3 - slack && e->y < (zone + 1) * H / 3 + slack;
}
static void touched(const TouchEvent *e, void *context) {
  static int8_t zone = -1;
  if (e->type == TouchEvent_Touchdown) {
    zone = -1;
    for (int i = 0; i < 3 && !e->non_navigational; i++) {
      if (beside(e, i, 0)) zone = i;
    }
    if (zone == 1) select_down(NULL, NULL);
  } else if (e->type == TouchEvent_PositionUpdate) {
    if (zone < 0 || beside(e, zone, 12)) return;
    zone = -1;
    lets_go();
  } else {
    if (zone == 1) select_up(NULL, NULL);
    if (zone == 0) press(UP);
    if (zone == 2) press(DOWN);
    zone = -1;
  }
}
#endif

static void focus(bool in) {
  if (!in) lets_go();
}

// ---- our line in the watch's list of apps: a dose that waits, else the glucose until it turns old
static char s_glance[48];
static time_t s_glance_ends;
static void glance_slice(AppGlanceReloadSession *session, size_t most, void *context) {
  if (most < 1 || !s_glance[0]) return;
  app_glance_add_slice(session, (AppGlanceSlice){
                                    .layout = {.icon = APP_GLANCE_SLICE_DEFAULT_ICON, .subtitle_template_string = s_glance},
                                    .expiration_time = s_glance_ends,
                                });
}
static void glance(void) {
  const SkOutbox *o = pb_outbox();
  const SkG *g = &pb_data()->payload.g;
  view_update();
  s_glance[0] = 0;
  s_glance_ends = APP_GLANCE_SLICE_NO_EXPIRATION;
  if ((o->n || o->lost_n) && view.foot_n) {
    snprintf(s_glance, sizeof s_glance, "%s", view.foot[0].t);
  } else if (view.value && !view.v.old) {
    const char *trend = !view.r.arrow ? NULL : view.r.band < 0 ? T(FALLING) : view.r.band > 0 ? T(RISING) : T(STEADY);
    snprintf(s_glance, sizeof s_glance, "%s%s%s. %s", view.v.text, trend ? ", " : "", trend ? trend : "", clock_text(g->t - pb_data()->skew));
    s_glance_ends = (g->old != SK_NIL && g->old > g->t ? g->old : g->t + SK_OLD_S) - pb_data()->skew;
  }
  app_glance_reload(glance_slice, NULL);
}
#else
static void up(ClickRecognizerRef r, void *x) {
  one_press(1);
  layer_mark_dirty(s_layer);
}
static void down(ClickRecognizerRef r, void *x) {
  one_press(-1);
  layer_mark_dirty(s_layer);
}
static void ask(ClickRecognizerRef r, void *x) { one_press(0); }
static void clicks(void *context) {
  window_single_click_subscribe(BUTTON_ID_UP, up);
  window_single_click_subscribe(BUTTON_ID_DOWN, down);
  window_single_click_subscribe(BUTTON_ID_SELECT, ask);
}
#endif

static void changed(void) {
#if SK_PROFILES & 2
  int32_t before = view.value ? view.r.mgdl : 0;
  uint32_t shown = st.since;
  st_changed();
  bool looks = st.touched && st_ms() - s_pressed < LOOKED_AT_MS;
  view_update();
  if (looks && before && view.value && view.r.mgdl != before) bump(view.r.mgdl > before ? 1 : -1);
  if (st.since != shown) {
    after(shown);
    return;
  }
  place();
  next();
  leave();
#else
  view_update();
  layer_mark_dirty(s_layer);
#endif
}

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
  s_frame = s_bump_frame = FRAMES;
  // the first Pebble has room for the face's payload alone
#if SK_PROFILES & 2
  pb_send_open(told);
  pb_link_on_ring(rang);
  pb_ring_each(flash);
  pb_link_open(SK_PROFILE_APP, changed);
  st_open(launch_reason() == APP_LAUNCH_PHONE);
  app_focus_service_subscribe_handlers((AppFocusHandlers){.will_focus = focus});
#ifdef PBL_TOUCH
  touch_service_subscribe(touched, NULL);
#endif
#else
  pb_link_open(SK_PROFILE_FACE, changed);
#endif
  window_set_click_config_provider(s_window, clicks);
  view_update();
  window_stack_push(s_window, true);
  tick_timer_service_subscribe(MINUTE_UNIT, tick);
  app_event_loop();
  tick_timer_service_unsubscribe();
#if SK_PROFILES & 2
  glance();
#endif
  pb_link_close();
  layer_destroy(s_layer);
  window_destroy(s_window);
}
