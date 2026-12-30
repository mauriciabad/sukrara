// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#include "pb_ring.h"

#include "pb_link.h"

// told apart without looking: lows long and more of them, highs short, a trend changes on its way (ms: on, off, on…)
#define VIBES 7
static const uint16_t s_vibes[][VIBES] = {
    [SK_RING_K_VERY_LOW] = {600, 150, 600, 150, 600, 150, 600},
    [SK_RING_K_LOW] = {400, 200, 400, 200, 400},
    [SK_RING_K_HIGH] = {200, 200, 200},
    [SK_RING_K_VERY_HIGH] = {200, 150, 200, 150, 200},
    [SK_RING_K_EXTREMELY_HIGH] = {200, 120, 200, 120, 200, 120, 200},
    [SK_RING_K_FALLING_FAST] = {500, 150, 250, 150, 120},
    [SK_RING_K_RISING_FAST] = {120, 150, 250, 150, 500},
    [SK_RING_K_NO_DATA] = {600},
};
// the most urgent first: two alerts of one moment are one buzz
static const uint8_t s_order[] = {SK_RING_K_VERY_LOW,  SK_RING_K_LOW,         SK_RING_K_FALLING_FAST, SK_RING_K_EXTREMELY_HIGH,
                                  SK_RING_K_VERY_HIGH, SK_RING_K_RISING_FAST, SK_RING_K_HIGH,         SK_RING_K_NO_DATA};

#ifdef PBL_SPEAKER
// Sukrara's tones on the watch: a low falls, a high rises, as the glucose does; MIDI notes, 0 = none
#define NOTES 4
static const uint8_t s_notes[][NOTES] = {
    [SK_RING_K_VERY_LOW] = {88, 81, 88, 76},
    [SK_RING_K_LOW] = {84, 79, 72},
    [SK_RING_K_HIGH] = {72, 79},
    [SK_RING_K_VERY_HIGH] = {72, 79, 84},
    [SK_RING_K_EXTREMELY_HIGH] = {72, 79, 84, 88},
    [SK_RING_K_FALLING_FAST] = {86, 82, 77, 72},
    [SK_RING_K_RISING_FAST] = {72, 77, 82, 86},
    [SK_RING_K_NO_DATA] = {74, 74},
};
#define VOLUME 80
#endif

#define AGAIN_MS 5000
#define SLOWER_MS 15000 // after two minutes: whoever hasn't felt it by then needs it to go on, not to go fast
#define FAST 24

static SkAnnounce s_ring; // what goes on
static bool s_on, s_felt;
static uint16_t s_times;
static AppTimer *s_timer;
static void (*s_each)(void);

void pb_ring_each(void (*f)(void)) { s_each = f; }
bool pb_ring_repeats(void) { return s_on; }

uint16_t pb_ring_kinds(void) {
  static SkReading r;
  const PbData *d = pb_data();
  int32_t now = time(NULL);
  if (!d->any) return 0;
  // no data has no reading that ages: without a word of the phone for this long nobody knows whether it still rings
  if (now + d->skew - d->payload.sent > SK_GONE_S) return 0;
  sk_reading(&r, &d->payload, d->skew, now);
  return sk_rings(&d->payload, &r);
}

static void buzz(void) {
  static uint32_t vibes[VIBES];
  uint8_t kind = s_order[0], n = 0;
  for (unsigned i = 0; i < sizeof s_order; i++) {
    kind = s_order[i];
    if (s_ring.kinds & 1 << kind) break;
  }
  while (n < VIBES && s_vibes[kind][n]) {
    vibes[n] = s_vibes[kind][n];
    n++;
  }
  vibes_enqueue_custom_pattern((VibePattern){.durations = vibes, .num_segments = n});
#ifdef PBL_SPEAKER
  if (s_ring.sound && !quiet_time_is_active()) {
    static SpeakerNote notes[NOTES];
    uint8_t m = 0;
    while (m < NOTES && s_notes[kind][m]) {
      notes[m] = (SpeakerNote){.midi_note = s_notes[kind][m], .waveform = SpeakerWaveformTriangle, .duration_ms = 180};
      m++;
    }
    speaker_play_notes(notes, m, VOLUME);
  }
#endif
}

static void again(void *context) {
  s_timer = NULL;
  s_felt = false;
  if (!s_on) return;
  if (!(pb_ring_kinds() & s_ring.kinds)) { // over, answered or muted on the phone, or its glucose has turned old
    s_on = false;
    return;
  }
  // Quiet Time may have begun meanwhile
  if (!quiet_time_is_active() || s_ring.through_quiet) {
    buzz();
    if (s_each) s_each();
  }
  s_timer = app_timer_register(++s_times < FAST ? AGAIN_MS : SLOWER_MS, again, NULL);
}

bool pb_ring_announce(const SkAnnounce *a) {
  if (quiet_time_is_active() && !a->through_quiet) return false;
  uint8_t before = s_on ? s_ring.kinds : 0;
  s_ring = *a;
  buzz();
  s_felt = true;
  s_ring.kinds |= before; // a rate alert beside a level: it goes on while one of them does
  s_on = a->repeats;
  s_times = 0;
  if (s_timer) app_timer_cancel(s_timer);
  s_timer = app_timer_register(AGAIN_MS, again, NULL);
  return true;
}

bool pb_ring_stop(void) {
  bool was = s_on || s_felt;
  s_on = s_felt = false;
  if (s_timer) app_timer_cancel(s_timer);
  s_timer = NULL;
  if (was) {
    vibes_cancel();
#ifdef PBL_SPEAKER
    speaker_stop();
#endif
  }
  return was;
}
