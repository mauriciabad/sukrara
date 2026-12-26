// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// What the person logs, takes back and mutes on the watch, on its way to the phone: the outbox (sk_outbox) in the watch's storage,
// one write at a time through the link (pb_link), and what the phone answered. Only the app has it. An app on a Pebble can send
// only while it is open: what waits goes when the app is open and the phone in reach, now or the next time.
#pragma once
#include <pebble.h>

#include "sk_outbox.h"

// [told]: what became of a write, from the phone's own answer; nothing else may say *logged* or *muted*
void pb_send_open(void (*told)(const SkNote *note));
const SkOutbox *pb_outbox(void);

// Kept in the storage before they return, then sent. NULL: the outbox is full, nothing was kept.
const SkItem *pb_send_entry(uint8_t kind, int32_t tenths, int32_t at);
const SkItem *pb_send_mute(uint8_t act, uint8_t side, uint8_t min);
const SkItem *pb_send_undo(const SkItem *entry);
// as sk_outbox_cancel: true = it never went out and is gone
bool pb_send_cancel(const uint8_t id[16]);
void pb_send_pen(const uint8_t id[16], bool anyway);
void pb_send_seen(int lost);
// try now, whatever the wait: the person looks at what waits
void pb_send_now(void);
bool pb_phone_near(void);

// ---- for pb_link alone
uint16_t pb_send_next(uint8_t *out); // the next write's bytes, 0 = nothing goes now
void pb_send_failed(void);
void pb_send_payload(const SkPayload *p, SkRead how);
uint8_t pb_send_answer(const uint8_t *b, uint16_t n); // the version the phone spoke
void pb_send_tick(void);
