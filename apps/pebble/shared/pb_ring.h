// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// THE ONE WAY A WATCH OF OURS MAKES ITSELF FELT: the phone announces a ring (the message's SK_KEY_RING) and this vibrates, sounds and,
// where the person chose *Keep vibrating*, does it again until a button stops it or the alert is over. The app and the faces use it.
#pragma once
#include <pebble.h>

#include "sk_reading.h"

// Vibrates before it returns: the message's answer, right after, tells the phone that no notification has to say it.
// True = felt; false = the watch's Quiet Time, and the person doesn't let it through.
bool pb_ring_announce(const SkAnnounce *a);
// a button: no more of it. True = it was still going on, or had just begun.
bool pb_ring_stop(void);
// whether it goes on by itself
bool pb_ring_repeats(void);
// the kinds that ring now, a bit each (sk_rings of what the watch has), 0 = nothing
uint16_t pb_ring_kinds(void);
// called each time it vibrates again (the alert screen flashes with it); NULL = nobody
void pb_ring_each(void (*f)(void));
