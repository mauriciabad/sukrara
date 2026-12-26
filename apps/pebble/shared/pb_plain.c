// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#include "pb_plain.h"

#include "sk_words.h"

void plain_input(PlainInput *in, const PbData *d, int32_t now) {
  memset(in, 0, sizeof *in);
  if (!d->any) {
    strncpy(in->line, sk_word(SK_W_WAITING_FOR_THE_PHONE), sizeof in->line - 1);
    return;
  }
  SkReading r;
  sk_reading(&r, &d->payload, d->skew, now);
  if (r.look < SK_GONE) {
    sk_text(in->value, r.mgdl, d->payload.unit);
    in->struck = r.look == SK_STRUCK;
    in->arrow = r.arrow;
    in->deg = r.deg;
  }
  uint8_t update = sk_update(d->version);
  if (update != SK_UPDATE_NONE) {
    strncpy(in->line, sk_word(update == SK_UPDATE_APP ? SK_W_UPDATE_THIS_APP : SK_W_UPDATE_SUKRARA), sizeof in->line - 1);
  } else if (r.look == SK_GONE) {
    strncpy(in->line, sk_word(SK_W_NO_READINGS), sizeof in->line - 1);
  } else if (r.look > SK_FRESH) {
    snprintf(in->line, sizeof in->line, "%d %s", (int)(r.age_s / 60), sk_word(SK_W_MIN));
  }
}

PlainLayout plain_layout(GSize s) {
  int middle = s.h / 2;
  return (PlainLayout){
      .value = GRect(0, middle - 40, s.w, 50),
      .line = GRect(s.w / 10, middle + 14, s.w * 8 / 10, 56),
      .arrow = GPoint(s.w / 2, middle - 54),
  };
}

void plain_draw(GContext *g, GRect bounds, const PlainInput *in, const PlainLayout *l) {
  graphics_context_set_fill_color(g, GColorBlack);
  graphics_fill_rect(g, bounds, 0, GCornerNone);
  graphics_context_set_text_color(g, GColorWhite);
  graphics_context_set_stroke_color(g, GColorWhite);
  graphics_draw_text(g, in->value, fonts_get_system_font(FONT_KEY_BITHAM_42_BOLD), l->value, GTextOverflowModeFill, GTextAlignmentCenter, NULL);
  graphics_draw_text(g, in->line, fonts_get_system_font(FONT_KEY_GOTHIC_24_BOLD), l->line, GTextOverflowModeWordWrap, GTextAlignmentCenter, NULL);
  if (in->struck) {
    int y = l->value.origin.y + 28;
    graphics_context_set_stroke_width(g, 3);
    graphics_draw_line(g, GPoint(l->value.size.w / 4, y), GPoint(l->value.size.w * 3 / 4, y));
  }
  if (in->arrow) {
    int32_t a = in->deg / 100 * TRIG_MAX_ANGLE / 3600; // negative = up, 0 = to the right
    int x = cos_lookup(a) * 12 / TRIG_MAX_RATIO, y = sin_lookup(a) * 12 / TRIG_MAX_RATIO;
    graphics_context_set_stroke_width(g, 3);
    graphics_draw_line(g, GPoint(l->arrow.x - x, l->arrow.y - y), GPoint(l->arrow.x + x, l->arrow.y + y));
    graphics_context_set_fill_color(g, GColorWhite);
    graphics_fill_circle(g, GPoint(l->arrow.x + x, l->arrow.y + y), 4);
  }
}
