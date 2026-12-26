// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// The screens' tests on the watch's own software (screens.py): `build.sh <app> --screens` puts this before every file of the app, so
// that the app's own code runs unchanged with a clock, a language and a Quiet Time that the test sets, and says how deep its
// drawing, its buttons and its timers went into the stack, how much memory it took, and which text it cut. No other build has it (tools/verify_pbw.py looks).
#pragma once
#include <pebble.h>

time_t screens_time(time_t *t);
uint16_t screens_time_ms(time_t *s, uint16_t *ms);
const char *screens_locale(void);
bool screens_24h(void);
bool screens_quiet(void);
void screens_update_proc(Layer *layer, LayerUpdateProc f);
void screens_inbox(AppMessageInboxReceived f);
void screens_tick(TimeUnits units, TickHandler f);
AppTimer *screens_timer(uint32_t ms, AppTimerCallback f, void *data);
void screens_timer_off(AppTimer *t);
bool screens_near(void);
AppLaunchReason screens_reason(void);
PreferredContentSize screens_size(void);
void screens_click(ButtonId b, ClickHandler f);
void screens_long(ButtonId b, uint16_t ms, ClickHandler f, ClickHandler up);
void screens_raw(ButtonId b, ClickHandler down, ClickHandler up, void *context);
void *screens_malloc(size_t n);
void screens_text(const char *t, GFont font, GRect box, GTextOverflowMode overflow, GTextAlignment at);
extern bool screens_forgets; // the test has cleared what the app kept, and closes it

#ifndef SCREENS_OWN
#undef quiet_time_is_active
#undef localtime
#define time(t) screens_time(t)
#define time_ms(s, ms) screens_time_ms(s, ms)
#define localtime(t) gmtime(t)
#define i18n_get_system_locale() screens_locale()
#define clock_is_24h_style() screens_24h()
#define quiet_time_is_active() screens_quiet()
#define layer_set_update_proc(layer, f) screens_update_proc(layer, f)
#define app_message_register_inbox_received(f) screens_inbox(f)
#define tick_timer_service_subscribe(units, f) screens_tick(units, f)
// Pebble's own is called from where the app calls it, no deeper: a macro doesn't replace its own name again
#define graphics_draw_text(g, t, font, box, overflow, at, a) \
  (graphics_draw_text(g, t, font, box, overflow, at, a), screens_text(t, font, box, overflow, at))
#define app_timer_register(ms, f, data) screens_timer(ms, f, data)
#define app_timer_cancel(t) screens_timer_off(t)
#define connection_service_peek_pebble_app_connection() screens_near()
#define window_single_click_subscribe(b, f) screens_click(b, f)
#define window_long_click_subscribe(b, ms, f, up) screens_long(b, ms, f, up)
#define window_raw_click_subscribe(b, down, up, context) screens_raw(b, down, up, context)
#define malloc(n) screens_malloc(n)
#define launch_reason() screens_reason()
// an app that runs still has its queue, and writes it again when its time to ask comes before it is closed: right for a person, wrong here
#define persist_write_data(key, b, n) (screens_forgets ? (int)(n) : persist_write_data(key, b, n))
#define persist_write_int(key, v) (screens_forgets ? (int)sizeof(int32_t) : persist_write_int(key, v))
#undef preferred_content_size
#define preferred_content_size() screens_size()
#endif
