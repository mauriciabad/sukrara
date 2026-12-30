// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// HMAC-SHA256 (FIPS 180-4, RFC 2104) for the watch's writes: Pebble's SDK has no hash. Plain C, no memory of its own.
#pragma once
#include <stdint.h>
typedef struct {
  uint32_t h[8], n; // n: bytes taken so far
  uint8_t block[64];
} SkHash;
void sk_hash_start(SkHash *s);
void sk_hash_add(SkHash *s, const void *data, uint16_t n);
void sk_hash_end(SkHash *s, uint8_t out[32]);
void sk_sign(const uint8_t key[32], const char *text, uint16_t n, uint8_t out[32]);
