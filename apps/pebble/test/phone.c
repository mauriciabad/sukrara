// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// A watch that the phone's own code talks to: Android's PebbleMeetsWatchTest starts this and is the other end of its input and
// output, so what Sukrara for Android really sends goes through the watch's real C, and what the watch asks and writes goes back.
// One line each, bytes in hex:
//   clock <s> · quiet <0|1> · open <profile>        → ok
//   gets <key>=<hex> …                              → taken | refused   (as the watch's firmware says it)
//   sees                                            → <mg/dL or -> <freshness> <vibrations so far>
//   asks                                            → <what it last asked the phone, or ->
//   entry <kind> <tenths> · mute <act> <side> <min> → <the request it sends, or ->
//   waiting                                         → <how many writes wait> <what the phone said last, SK_SAID_…, or ->
// Nothing of the watch's own way is written here: a ring, a write and its answer go through shared/ as on a wrist (pb_link, pb_ring,
// pb_send).
#include <stdio.h>

#include "pb_link.h"
#include "pb_send.h"
#include "watch/watch.h"

static uint8_t s_said = SK_NOTHING;

static void changed(void) {}
static void told(const SkNote *note) { s_said = note->said; }

static void hex(const uint8_t *b, int n) {
  for (int i = 0; i < n; i++) printf("%02x", b[i]);
  puts(n ? "" : "-");
}

static uint16_t bytes(const char *h, uint8_t *b) {
  uint16_t n = 0;
  for (unsigned x; sscanf(h, "%2x", &x) == 1; h += 2) b[n++] = x;
  return n;
}

static void gets_(char *line) {
  static uint8_t room[4][SK_MESSAGE];
  WatchPart parts[4];
  int n = 0;
  for (char *w = strtok(line, " "); w && n < 4; w = strtok(NULL, " ")) {
    char *h = strchr(w, '=') + 1;
    parts[n] = (WatchPart){.key = atoi(w), .b = room[n], .n = bytes(h, room[n])};
    n++;
  }
  puts(watch_gets(parts, n) ? "taken" : "refused");
  watch_runs(5); // what it does about it, once the message is answered
}

// what goes to the phone for a write that was [kept]
static void sends(bool kept) {
  watch_out_n = 0;
  watch_runs(5);
  hex(watch_out, kept ? watch_out_n : 0);
}

int main(void) {
  static char line[4 * SK_MESSAGE];
  setvbuf(stdout, NULL, _IOLBF, 0);
  while (fgets(line, sizeof line, stdin)) {
    int a = 0, b = 0, c = 0;
    if (sscanf(line, "clock %d", &a) == 1) {
      watch_clock = a;
      puts("ok");
    } else if (sscanf(line, "quiet %d", &a) == 1) {
      watch_quiet = a;
      puts("ok");
    } else if (sscanf(line, "open %d", &a) == 1) {
      if (a == SK_PROFILE_APP) pb_send_open(told);
      pb_link_open(a, changed);
      watch_runs(5);
      puts("ok");
    } else if (!strncmp(line, "gets ", 5)) {
      gets_(line + 5);
    } else if (!strncmp(line, "sees", 4)) {
      SkReading r;
      sk_reading(&r, &pb_data()->payload, pb_data()->skew, watch_clock);
      if (pb_data()->any && r.look < SK_GONE) {
        printf("%d %d %d\n", (int)r.mgdl, r.look, watch_buzzes);
      } else {
        printf("- %d %d\n", SK_GONE, watch_buzzes);
      }
    } else if (!strncmp(line, "asks", 4)) {
      hex(watch_out, watch_out_n);
      watch_out_n = 0;
    } else if (sscanf(line, "entry %d %d", &a, &b) == 2) {
      sends(pb_send_entry(a, b, watch_clock));
    } else if (sscanf(line, "mute %d %d %d", &a, &b, &c) == 3) {
      sends(pb_send_mute(a, b, c));
    } else if (!strncmp(line, "waiting", 7)) {
      if (s_said == SK_NOTHING) {
        printf("%d -\n", pb_outbox()->n);
      } else {
        printf("%d %d\n", pb_outbox()->n, s_said);
      }
    } else {
      puts("?");
    }
  }
}
