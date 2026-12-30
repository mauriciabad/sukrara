// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// The number fonts (apps/pebble/fonts, digits only) with their metrics in px: the ascent, and how tall a digit is. An app's
// package.json lists the sizes that it uses; naming one here costs nothing. The small screens have the smaller sizes: a macro of
// a size that the watch hasn't is an error when it is used.
#pragma once
#include <pebble.h>

typedef struct {
  uint32_t resource;
  int8_t ascent, cap;
} NumFont;

// Atkinson Hyperlegible Next, 700: glucose and amounts
#define N_A28 ((NumFont){RESOURCE_ID_A_28, 28, 19})
#define N_A36 ((NumFont){RESOURCE_ID_A_36, 35, 24})
#define N_A48 ((NumFont){RESOURCE_ID_A_48, 47, 33})
#define N_A54 ((NumFont){RESOURCE_ID_A_54, 53, 37})
#define N_A60 ((NumFont){RESOURCE_ID_A_60, 59, 41})
#define N_A72 ((NumFont){RESOURCE_ID_A_72, 71, 49})
// Barlow Condensed, 700: Tilt
#define N_B54 ((NumFont){RESOURCE_ID_B_54, 54, 38})
#define N_B66 ((NumFont){RESOURCE_ID_B_66, 66, 47})
#define N_B78 ((NumFont){RESOURCE_ID_B_78, 78, 55})
#define N_B110 ((NumFont){RESOURCE_ID_B_110, 110, 78})
// Fredoka, 600: Hills' clock
#define N_F54 ((NumFont){RESOURCE_ID_F_54, 53, 38})
#define N_F70 ((NumFont){RESOURCE_ID_F_70, 68, 49})
