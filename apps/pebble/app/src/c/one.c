// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// The first Pebble has one page: Up and Down change the time shown (hours: one more, one less), Select asks the phone again (0). As
// on every watch, any button ends the vibration; Back leaves the app, which ends it too.
#include "draw.h"
#include "pb_link.h"
#include "pb_ring.h"

int g_hours = 3;

void one_press(int hours) {
  pb_ring_stop();
  if (!hours) pb_link_ask();
  g_hours += hours;
  if (g_hours < 1) g_hours = 1;
  if (g_hours > 3) g_hours = 3;
}
