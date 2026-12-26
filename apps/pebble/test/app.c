// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// The app's own program (app/src/c/main.c) from its start to its end on the stand-in for a watch: the buttons, a finger at the edge, what
// comes over the app, its timers and its line in the watch's list of apps. What the screens say is test/screens.c.
#include "../app/src/c/draw.h"

#include "keyed.h"
#include "watch/watch.h"

typedef struct Window Window;
typedef struct Layer Layer;
typedef void *ClickRecognizerRef;
typedef enum { BUTTON_ID_BACK, BUTTON_ID_UP, BUTTON_ID_SELECT, BUTTON_ID_DOWN } ButtonId;
typedef void (*ClickHandler)(ClickRecognizerRef r, void *x);
static ClickHandler s_select_down, s_select_up;
#define window_single_click_subscribe(b, f) (void)(f)
#define window_long_click_subscribe(b, ms, f, g) (void)(f)
#define window_raw_click_subscribe(b, f, g, x) (void)(s_select_down = (f), s_select_up = (g))
#define window_set_click_config_provider(w, f) f(NULL)
#define window_create() NULL
#define window_get_root_layer(w) NULL
#define window_stack_push(w, a) (void)0
#define window_stack_pop_all(a) (void)0
#define window_destroy(w) (void)0
#define layer_create(r) NULL
#define layer_get_bounds(l) GRect(0, 0, W, H)
#define layer_get_frame(l) GRect(0, 0, W, H)
#define layer_set_bounds(l, r) (void)(r)
#define layer_set_update_proc(l, f) (void)(f)
#define layer_add_child(l, m) (void)(l)
#define layer_mark_dirty(l) (void)0
#define layer_destroy(l) (void)0
typedef int TimeUnits;
#define MINUTE_UNIT 0
#define tick_timer_service_subscribe(u, f) (void)(f)
#define tick_timer_service_unsubscribe() (void)0
#define light_enable_interaction() (void)0
#define graphics_context_set_antialiased(g, on) (void)0
#define graphics_fill_rect(g, r, n, c) (void)(r)
#define preferred_content_size() 0
enum { PreferredContentSizeMedium, PreferredContentSizeLarge };
void kit_begin(GContext *g, GSize size, int free, bool night) {}
enum { APP_LAUNCH_USER, APP_LAUNCH_PHONE };
#define launch_reason() APP_LAUNCH_USER
typedef struct {
  void (*will_focus)(bool in);
} AppFocusHandlers;
static AppFocusHandlers s_focus;
#define app_focus_service_subscribe_handlers(h) (void)(s_focus = (h))
typedef enum { TouchEvent_Touchdown, TouchEvent_PositionUpdate, TouchEvent_Liftoff } TouchEventType;
typedef struct {
  TouchEventType type;
  int16_t x, y;
  bool non_navigational;
} TouchEvent;
static void (*s_touch)(const TouchEvent *e, void *context);
#define touch_service_subscribe(f, x) (void)(s_touch = (f))
typedef struct {
  struct {
    int icon;
    const char *subtitle_template_string;
  } layout;
  time_t expiration_time;
} AppGlanceSlice;
typedef struct AppGlanceReloadSession AppGlanceReloadSession;
static AppGlanceSlice s_slice;
#define APP_GLANCE_SLICE_DEFAULT_ICON 0
#define APP_GLANCE_SLICE_NO_EXPIRATION 0
#define app_glance_add_slice(session, ...) (void)(s_slice = (__VA_ARGS__))
#define app_glance_reload(f, x) f(NULL, 8, x)
static void app_event_loop(void);
#pragma GCC diagnostic ignored "-Wreturn-type" // only main may end without a value
#define main app_main
#include "../app/src/c/main.c"
#undef main

static int s_checks, s_wrong;
static void is(const char *what, int32_t got, int32_t want) {
  s_checks++;
  if (got == want) return;
  s_wrong++;
  printf("%s: %d, wanted %d\n", what, (int)got, (int)want);
}
static void finger(TouchEventType type, int x) { s_touch(&(TouchEvent){.type = type, .x = x, .y = H / 2}, NULL); }
static void select_for(uint32_t ms) {
  s_select_down(NULL, NULL);
  watch_runs(ms);
  s_select_up(NULL, NULL);
  watch_runs(50);
}
static void phone_stored(void) {
  uint8_t b[19] = {SK_VERSION, SK_SAID_STORED};
  memcpy(b + 2, st.it.id, 16);
  watch_gets((WatchPart[]){{SK_KEY_ANSWER, b, sizeof b}}, 1);
}
static void to_the_amount(void) {
  select_for(50);
  select_for(50);
  is("at the amount", st_top(), AMOUNT);
}

// A finger that holds Select may lie on the glass beside it: it presses by the button alone, whenever it came and whichever it leaves first.
static void one_finger_on_both(void) {
  to_the_amount();
  finger(TouchEvent_Touchdown, W - 4);
  select_for(50);
  finger(TouchEvent_Liftoff, W - 4);
  is("Select pressed with the finger on the glass too counts once", st.when, true);
  press(BACK);
  press(BACK);
  for (int i = 0; i < 4; i++) {
    bool before = i & 1, glass_first = i & 2;
    watch_goes(true);
    to_the_amount();
    if (before) finger(TouchEvent_Touchdown, W - 4);
    s_select_down(NULL, NULL);
    watch_runs(HOLD_MS + 100);
    if (!before) finger(TouchEvent_Touchdown, W - 4);
    is("held out of reach: the dose waits", st_top() == WAITS && pb_outbox()->n == 1, true);
    if (glass_first) finger(TouchEvent_Liftoff, W - 4);
    s_select_up(NULL, NULL);
    if (!glass_first) finger(TouchEvent_Liftoff, W - 4);
    is("and still does when the finger lets go", st_top() == WAITS && pb_outbox()->n == 1, true);
    finger(TouchEvent_Touchdown, W - 4);
    finger(TouchEvent_Liftoff, W - 4);
    is("a finger that comes then takes it back", st_top() == DONE && st.gone && pb_outbox()->n == 0, true);
    watch_goes(false);
    watch_runs(SAID_MS + 2 * GUARD_MS);
  }
  to_the_amount();
  finger(TouchEvent_Touchdown, W - 4);
  s_select_down(NULL, NULL);
  watch_runs(HOLD_MS + 100);
  phone_stored();
  watch_runs(1200);
  s_select_up(NULL, NULL);
  finger(TouchEvent_Liftoff, W - 4);
  is("Logged comes with the finger still there: nothing takes it back", st_top() == DONE && pb_outbox()->n == 0, true);
  press(BACK);
  watch_runs(50);

  finger(TouchEvent_Touchdown, W - 4);
  rang(1 << SK_RING_K_LOW);
  watch_runs(GUARD_MS + 100);
  finger(TouchEvent_Liftoff, W - 4);
  is("nor does a finger from before an alert press anything on it", st_top(), ALERT);
  press(BACK);
  is("at the glucose again", st_top(), NOW);
}

static void app_event_loop(void) { // what the person does between the app's start and its end
  static uint8_t p[SK_MESSAGE];
  uint16_t n = sk_keyed(p);
  memcpy(&watch_clock, p + 2, 4);
  watch_gets((WatchPart[]){{SK_KEY_PAYLOAD, p, n}}, 1);
  watch_runs(50);

  to_the_amount();
  finger(TouchEvent_Touchdown, W - 4);
  watch_runs(3000);
  is("a palm that rests on Select's edge logs nothing", pb_outbox()->n == 0 && st_top() == AMOUNT && !st_held(), true);
  finger(TouchEvent_Liftoff, W - 4);
  is("a finger there is a press", st.when, true);
  finger(TouchEvent_Touchdown, W - 4);
  finger(TouchEvent_PositionUpdate, W / 2);
  finger(TouchEvent_Liftoff, W / 2);
  is("slid away it is none", st.when, true);

  s_select_down(NULL, NULL);
  watch_runs(400);
  s_focus.will_focus(false);
  watch_runs(3000);
  is("a notification over the app ends the hold", pb_outbox()->n, 0);
  s_select_up(NULL, NULL);
  s_focus.will_focus(true);

  watch_runs(LEFT_MS + 1000);
  is("left alone, it goes back to the glucose by itself", st_top(), NOW);
  one_finger_on_both();
  to_the_amount();
  select_for(HOLD_MS + 100);
  is("the button held logs", pb_outbox()->n == 1 && st_top() == SENDING, true);
  phone_stored();
}

int main(void) {
  app_main();
  is("closed: its line is the glucose, and it ends", strstr(s_slice.layout.subtitle_template_string, ". ") && s_slice.expiration_time > watch_clock, true);
  printf("the app from start to end: %d checks, %d wrong\n", s_checks, s_wrong);
  return s_wrong != 0;
}
