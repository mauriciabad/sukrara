// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// An app's payload as the phone pushes it, with the key that signs the watch's writes: the cases have none (only a push carries it).
#pragma once
#include <string.h>

#include "sk_cases.h"

// Into [p] (SK_MESSAGE bytes); how many, 0 = no case can be made one
static uint16_t sk_keyed(uint8_t *p) {
  static SkPayload q;
  for (int i = 0; i < SK_CASES_N; i++) {
    const SkCase *c = &SK_CASES[i];
    if (c->profile != SK_PROFILE_APP || sk_read(c->b, c->n, c->profile, &q) != SK_OK || !q.log.on) continue;
    // one more byte says that the key is there, and its 32 follow
    for (int k = SK_HEAD; k < c->n; k++) {
      if (c->b[k]) continue;
      memcpy(p, c->b, k);
      p[k] = 1;
      for (int b = 0; b < 32; b++) p[k + 1 + b] = 0xa0 + b;
      memcpy(p + k + 33, c->b + k + 1, c->n - k - 1);
      if (sk_read(p, c->n + 32, c->profile, &q) == SK_OK && q.key_on && q.key[0] == 0xa0 && q.key[31] == 0xbf) return c->n + 32;
    }
  }
  return 0;
}
