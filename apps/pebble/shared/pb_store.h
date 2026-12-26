// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// The watch's storage: values of 256 bytes, and on the four older watches 4 KB for everything. Once full, even writing over a
// value fails, unsaid unless the result is read: every write here is read back by its size.
#pragma once
#include <stdbool.h>
#include <stdint.h>

#include "sk_outbox.h"

// how many bytes the kept payload has; 0 = none
uint16_t pb_store_size(void);
bool pb_store_payload(const uint8_t *b, uint16_t n, int32_t skew);
bool pb_load_payload(uint8_t *b, uint16_t n, int32_t *skew);

#if SK_PROFILES & 2
// What waits for the phone. A payload can come again, a dose can't: when the storage is full the kept payload makes room.
bool pb_store_outbox(const SkOutbox *o);
void pb_load_outbox(SkOutbox *o);
#endif
