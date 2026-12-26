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

#define SETUP 100 // the message's key: a byte of SCREENS_…, the scene's number (2), the clock (4), the ms of the motion (2)
enum { NIGHT = 1, SPANISH = 2, TWELVE = 4 };

static struct __attribute__((packed)) {
  uint8_t flags;
  uint16_t scene;
  int32_t now;
  uint16_t ms;
} s;
static bool s_began;
static AppMessageInboxReceived s_received;
static TickHandler s_minute;

time_t screens_time(time_t *t) {
  time_t now = s.now ? s.now : time(NULL);
  if (t) *t = now;
  return now;
}

// a motion begins at 0 and is then where the scene wants it; 1000 = long over
uint16_t screens_time_ms(time_t *sec, uint16_t *ms) {
  *sec = s_began ? s.ms / 1000 : 0;
  *ms = s_began ? s.ms % 1000 : 0;
  s_began = true;
  return *ms;
}

const char *screens_locale(void) { return s.flags & SPANISH ? "es_ES" : "en_US"; }
bool screens_24h(void) { return !(s.flags & TWELVE); }
bool screens_quiet(void) { return s.flags & NIGHT; }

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
  cut(layer_get_bounds(layer), layer_get_unobstructed_bounds(layer).size.h);
  APP_LOG(APP_LOG_LEVEL_INFO, "scene %d drawn, stack %d of %d, heap %d", s.scene, u, STACK, (int)heap_bytes_free());
}

void screens_update_proc(Layer *layer, LayerUpdateProc f) {
  int i = 0;
  while (i < s_layers && s_layer[i].layer != layer) i++;
  if (i == s_layers) s_layers++;
  s_layer[i].layer = layer;
  s_layer[i].f = f;
  layer_set_update_proc(layer, update);
}

static void received(DictionaryIterator *it, void *context) {
  const Tuple *t = dict_find(it, SETUP);
  if (t && t->length == sizeof s) {
    memcpy(&s, t->value->data, sizeof s);
    s_began = false;
  }
  if (dict_find(it, 1)) {
    fill();
    s_received(it, context);
    APP_LOG(APP_LOG_LEVEL_INFO, "scene %d message, stack %d of %d", s.scene, used(), STACK);
  } else if (s_minute) {
    time_t now = screens_time(NULL);
    s_minute(gmtime(&now), MINUTE_UNIT);
  }
}

void screens_inbox(AppMessageInboxReceived f) {
  s_received = f;
  app_message_register_inbox_received(received);
}

void screens_tick(TimeUnits units, TickHandler f) {
  s_minute = f;
  tick_timer_service_subscribe(units, f);
}
