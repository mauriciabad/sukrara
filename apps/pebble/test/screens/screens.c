// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#include "screens.h"
#undef time
#undef time_ms
#undef i18n_get_system_locale
#undef clock_is_24h_style
#undef layer_set_update_proc
#undef app_message_register_inbox_received
#undef tick_timer_service_subscribe
#undef graphics_draw_text
#undef app_timer_register
#undef app_timer_cancel
#undef connection_service_peek_pebble_app_connection
#undef window_single_click_subscribe
#undef window_long_click_subscribe
#undef window_raw_click_subscribe
#undef malloc
#undef preferred_content_size
#undef launch_reason

#include "sk_payload.h"
#if SK_PROFILES & 2
#include "pb_send.h"
#endif

// the message's keys: SETUP = a byte of flags, the scene's number (2), the clock (4), the ms after it (2); KEYS = the buttons; SAID = what
// the phone answers to the newest that waits (a byte)
enum { SETUP = 100, KEYS, SAID };
// WALK: the clock stands where the scene says from the first moment, and waits longer than a frame's end when it gets there: a hold, an
// answer that doesn't come. FAR: the phone is out of reach. CLEAR: the app forgets what it kept
enum { NIGHT = 1, SPANISH = 2, TWELVE = 4, WALK = 8, FAR = 16, CLEAR = 32, LARGE = 64 };

static struct __attribute__((packed)) {
  uint8_t flags;
  uint16_t scene;
  int32_t now;
  uint16_t ms;
} s;
static char s_keys[16];
static bool s_began;
static AppMessageInboxReceived s_received;
static TickHandler s_minute;

time_t screens_time(time_t *t) {
  time_t now = s.now ? s.now + (s.flags & WALK ? s.ms / 1000 : 0) : time(NULL);
  if (t) *t = now;
  return now;
}

// a motion begins at 0 and is then where the scene wants it; 1000 = long over
uint16_t screens_time_ms(time_t *sec, uint16_t *ms) {
  if (s.flags & WALK) {
    *sec = screens_time(NULL);
    return *ms = s.ms % 1000;
  }
  *sec = s_began ? s.ms / 1000 : 0;
  *ms = s_began ? s.ms % 1000 : 0;
  s_began = true;
  return *ms;
}

const char *screens_locale(void) { return s.flags & SPANISH ? "es_ES" : "en_US"; }
bool screens_24h(void) { return !(s.flags & TWELVE); }
bool screens_quiet(void) { return s.flags & NIGHT; }
bool screens_near(void) { return !(s.flags & FAR); }
AppLaunchReason screens_reason(void) { return APP_LAUNCH_USER; } // the test opens it over the phone's link
PreferredContentSize screens_size(void) { return s.flags & LARGE ? PreferredContentSizeExtraLarge : PreferredContentSizeMedium; }

// ---- the stack: it ends where the app's own memory begins. It is filled before, and what stays filled was never used ----

extern const uint8_t __pbl_app_info[];
#define STACK ((PBL_DISPLAY_WIDTH >= 200 ? 4096 : 2048) - 32)
#define FILL 0xA5C35A3Cu

static __attribute__((noinline)) void fill(void) {
#ifndef PBL_PLATFORM_APLITE // its software keeps the stack elsewhere
  uint32_t *p = (uint32_t *)((uintptr_t)__pbl_app_info - STACK + 64), *end = (uint32_t *)__builtin_frame_address(0) - 24;
  while (p < end) *p++ = FILL;
#endif
}

static __attribute__((noinline)) int used(void) {
#ifndef PBL_PLATFORM_APLITE
  const uint32_t *p = (const uint32_t *)((uintptr_t)__pbl_app_info - STACK + 64);
  while (*p == FILL) p++;
  return (uintptr_t)__pbl_app_info - (uintptr_t)p;
#else
  return 0;
#endif
}

static int s_deep;    // the most of the buttons and the timers since the last message
static int s_taken;   // the most of the memory, counted where something is taken
static void took(void) {
  int now = heap_bytes_used();
  if (now > s_taken) s_taken = now;
}
void *screens_malloc(size_t n) {
  void *p = malloc(n);
  took();
  return p;
}
static __attribute__((noinline)) void runs(AppTimerCallback f, void *data) {
  fill();
  f(data);
  int u = used();
  if (u > s_deep) s_deep = u;
}

// ---- the timers: a frame's is the watch's own, a longer one of a scene that walks waits for the scene's clock ----

#define FRAME 250
static struct Timer {
  AppTimerCallback f;
  void *data;
  AppTimer *own;
  uint32_t due;
  bool on;
} s_timer[16];

static uint32_t walked(void) { return (uint32_t)s.now * 1000 + s.ms; }
static void fires(void *context) {
  struct Timer *t = context;
  t->on = false;
  runs(t->f, t->data);
}
AppTimer *screens_timer(uint32_t ms, AppTimerCallback f, void *data) {
  int i = 0;
  while (s_timer[i].on) i++;
  s_timer[i] = (struct Timer){f, data, NULL, walked() + ms, true};
  if (!(s.flags & WALK) || ms < FRAME) s_timer[i].own = app_timer_register(ms, fires, &s_timer[i]);
  return (AppTimer *)&s_timer[i];
}
void screens_timer_off(AppTimer *timer) {
  struct Timer *t = (struct Timer *)timer;
  if (t->on && t->own) app_timer_cancel(t->own);
  t->on = false;
}
static void walk_to(uint16_t ms) {
  for (;;) {
    struct Timer *t = NULL;
    for (unsigned i = 0; i < ARRAY_LENGTH(s_timer); i++) {
      if (s_timer[i].on && !s_timer[i].own && (!t || s_timer[i].due < t->due)) t = &s_timer[i];
    }
    if (!t || t->due > (uint32_t)s.now * 1000 + ms) break;
    if (t->due > walked()) s.ms = t->due - (uint32_t)s.now * 1000;
    fires(t);
  }
  s.ms = ms;
}

// ---- the buttons: U D S B; u d = held; h = Select goes down, r = it comes up ----

static ClickHandler s_click[NUM_BUTTONS], s_held[NUM_BUTTONS], s_down, s_up;
void screens_click(ButtonId b, ClickHandler f) { window_single_click_subscribe(b, s_click[b] = f); }
void screens_long(ButtonId b, uint16_t ms, ClickHandler f, ClickHandler up) { window_long_click_subscribe(b, ms, s_held[b] = f, up); }
void screens_raw(ButtonId b, ClickHandler down, ClickHandler up, void *context) { window_raw_click_subscribe(b, s_down = down, s_up = up, context); }

static void click(void *f) {
  if (f) ((ClickHandler)f)(NULL, NULL);
}
static void ready(void *context) {
  for (const char *k = s_keys; *k; k++) {
    if (*k == 'S' && s_down) runs(click, s_down);
    if (*k == 'S') runs(click, s_down ? s_up : s_click[BUTTON_ID_SELECT]);
    if (*k == 'h') runs(click, s_down);
    if (*k == 'r') runs(click, s_up);
    if (*k == 'U' || *k == 'D' || *k == 'B') runs(click, s_click[*k == 'U' ? BUTTON_ID_UP : *k == 'D' ? BUTTON_ID_DOWN : BUTTON_ID_BACK]);
    if (*k == 'u' || *k == 'd') runs(click, s_held[*k == 'u' ? BUTTON_ID_UP : BUTTON_ID_DOWN]);
  }
  s_keys[0] = 0;
  layer_mark_dirty(window_get_root_layer(window_stack_get_top_window()));
  APP_LOG(APP_LOG_LEVEL_INFO, "scene %d ready", s.scene);
}

// ---- the texts: which one leaves the screen, the circle, or runs under a timeline event ----

static struct {
  char t[16];
  GFont font;
  GRect box;
  GTextOverflowMode overflow;
  GTextAlignment at;
} s_text[24];
static int s_texts;

void screens_text(GContext *g, const char *t, GFont font, GRect box, GTextOverflowMode overflow, GTextAlignment at, GTextAttributes *a) {
  if (s_texts < (int)ARRAY_LENGTH(s_text)) {
    strncpy(s_text[s_texts].t, t, sizeof s_text->t - 1);
    s_text[s_texts].font = font;
    s_text[s_texts].box = box;
    s_text[s_texts].overflow = overflow;
    s_text[s_texts++].at = at;
  }
  graphics_draw_text(g, t, font, box, overflow, at, a);
}

static int half_at(int y, int h) {
  int r = h / 2, d = y - r, q = r * r - d * d, x = 0;
  while (q > 0 && (x + 1) * (x + 1) <= q) x++;
  return x;
}

static void cut(GRect screen, int free) {
  static const char *const own[] = {FONT_KEY_GOTHIC_14, FONT_KEY_GOTHIC_14_BOLD, FONT_KEY_GOTHIC_18, FONT_KEY_GOTHIC_18_BOLD,
                                    FONT_KEY_GOTHIC_24, FONT_KEY_GOTHIC_24_BOLD, FONT_KEY_GOTHIC_28, FONT_KEY_GOTHIC_28_BOLD};
  static const int8_t middle[] = {10, 10, 12, 12, 17, 17, 19, 19}, third[] = {4, 4, 6, 6, 8, 8, 9, 9};
  for (int i = 0; i < s_texts; i++) {
    int k = 0;
    while (k < 8 && fonts_get_system_font(own[k]) != s_text[i].font) k++;
    GRect b = s_text[i].box;
    // the text itself, not its box: longer texts than kept here are wrapped ones, whose width is the box's
    int w = s_text[i].overflow == GTextOverflowModeFill && strlen(s_text[i].t) < 15
                ? graphics_text_layout_get_content_size(s_text[i].t, s_text[i].font, GRect(0, 0, 600, 200), GTextOverflowModeFill, GTextAlignmentLeft).w
                : b.size.w;
    int x = b.origin.x + (s_text[i].at == GTextAlignmentLeft ? 0 : s_text[i].at == GTextAlignmentCenter ? (b.size.w - w) / 2 : b.size.w - w);
    int from = 0, y1 = 0;
    if (k < 8) {
      int y0 = b.origin.y + middle[k] - third[k];
      y1 = b.origin.y + middle[k] + third[k];
#ifdef PBL_ROUND
      int a = half_at(y0, screen.size.h), c = half_at(y1, screen.size.h);
      from = screen.size.w / 2 - (a < c ? a : c);
#else
      (void)y0;
      (void)half_at;
#endif
    }
    if (x < from || x + w > screen.size.w - from || y1 > free) {
      APP_LOG(APP_LOG_LEVEL_INFO, "scene %d CUT %s: %d to %d, down to %d", s.scene, s_text[i].t, x, x + w, y1);
    }
  }
}

// ---- around the app's own ----

static struct {
  Layer *layer;
  LayerUpdateProc f;
} s_layer[8];
static int s_layers;

static void update(Layer *layer, GContext *g) {
  s_texts = 0;
  int i = 0;
  while (s_layer[i].layer != layer) i++;
  fill();
  s_layer[i].f(layer, g);
  int u = used();
  took();
  cut(layer_get_bounds(layer), layer_get_unobstructed_bounds(layer).size.h);
  APP_LOG(APP_LOG_LEVEL_INFO, "scene %d drawn, stack %d of %d, buttons %d, memory %d", s.scene, u, STACK, s_deep, s_taken);
}

void screens_update_proc(Layer *layer, LayerUpdateProc f) {
  int i = 0;
  while (i < s_layers && s_layer[i].layer != layer) i++;
  if (i == s_layers) s_layers++;
  s_layer[i].layer = layer;
  s_layer[i].f = f;
  layer_set_update_proc(layer, update);
}

#if SK_PROFILES & 2
// the phone's answer to what waits last, as it would come: only the watch knows the id
static void answered(uint8_t said) {
  static uint8_t b[64];
  const SkOutbox *o = pb_outbox();
  uint8_t answer[26] = {SK_VERSION, said};
  DictionaryIterator it;
  if (!o->n) return;
  const SkItem *item = &o->items[o->n - 1];
  memcpy(answer + 2, item->id, sizeof item->id);
  int32_t pen[2] = {screens_time(NULL) - 240, 4500}; // logged by the pen 4 minutes ago
  memcpy(answer + 18, pen, sizeof pen);
  uint32_t size = sizeof b;
  dict_write_begin(&it, b, size);
  dict_write_data(&it, SK_KEY_ANSWER, answer, sizeof answer);
  size = dict_write_end(&it);
  dict_read_begin_from_buffer(&it, b, size);
  s_received(&it, NULL);
}
#endif

static void received(DictionaryIterator *it, void *context) {
  const Tuple *t = dict_find(it, SETUP), *keys = dict_find(it, KEYS);
  if (t && t->length == sizeof s) {
    uint16_t from = s.ms, to;
    int32_t before = s.now;
    memcpy(&s, t->value->data, sizeof s);
    s_began = false;
    s_deep = 0;
    if (s.flags & CLEAR) {
      for (int i = 0; i < 100; i++) persist_delete(i);
      return;
    }
    if (s.flags & WALK) {
      to = s.ms;
      if (before == s.now) {
        s.ms = from;
        walk_to(to);
      }
      // else another day: who set a timer still has it, and it is due as long after as it was
      for (unsigned i = 0; i < ARRAY_LENGTH(s_timer) && before != s.now; i++) s_timer[i].due += walked() - ((uint32_t)before * 1000 + from);
    }
  }
  if (keys) snprintf(s_keys, sizeof s_keys, "%.*s", keys->length, (const char *)keys->value->data);
  if (dict_find(it, 1) || dict_find(it, 4)) {
    fill();
    s_received(it, context);
    APP_LOG(APP_LOG_LEVEL_INFO, "scene %d message, stack %d of %d", s.scene, used(), STACK);
#if SK_PROFILES & 2
  } else if (dict_find(it, SAID)) {
    fill();
    answered(dict_find(it, SAID)->value->data[0]);
    APP_LOG(APP_LOG_LEVEL_INFO, "scene %d message, stack %d of %d", s.scene, used(), STACK);
#endif
  } else if (s_minute && !keys) {
    time_t now = screens_time(NULL);
    s_minute(gmtime(&now), MINUTE_UNIT);
  }
  app_timer_register(1, ready, NULL);
}

void screens_inbox(AppMessageInboxReceived f) {
  s_received = f;
  app_message_register_inbox_received(received);
}

void screens_tick(TimeUnits units, TickHandler f) {
  s_minute = f;
  tick_timer_service_subscribe(units, f);
}
