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
// The screens that log and mute don't exist yet, so nothing in shared/ takes a write from the outbox to the message box or an answer
// back: here this file does it, with the outbox's own functions. Whoever writes that part moves it out of here.
#include <stdio.h>

#include "pb_link.h"
#include "sk_outbox.h"
#include "watch/watch.h"

static SkOutbox s_out;
static SkNote s_note = {.said = SK_NOTHING};
static uint32_t s_seed;

static void changed(void) {}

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
  if (!watch_gets(parts, n)) {
    puts("refused");
    return;
  }
  for (int i = 0; i < n; i++) {
    uint8_t other;
    SkNote note = {.said = SK_NOTHING};
    if (parts[i].key == SK_KEY_PAYLOAD) sk_outbox_received(&s_out, &pb_data()->payload, SK_OK, watch_clock);
    if (parts[i].key == SK_KEY_ANSWER) sk_outbox_answer(&s_out, parts[i].b, parts[i].n, watch_clock, &note, &other);
    if (note.said != SK_NOTHING) s_note = note;
  }
  puts("taken");
}

static void next(bool taken) {
  uint8_t b[SK_REQUEST_MOST];
  const SkItem *it = taken ? sk_outbox_next(&s_out) : NULL;
  hex(b, it ? sk_outbox_request(&s_out, it, watch_clock, b) : 0);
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
      pb_link_open(a, changed);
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
      next(sk_outbox_entry(&s_out, a, b, watch_clock, ++s_seed));
    } else if (sscanf(line, "mute %d %d %d", &a, &b, &c) == 3) {
      next(sk_outbox_mute(&s_out, a, b, c, ++s_seed));
    } else if (!strncmp(line, "waiting", 7)) {
      if (s_note.said == SK_NOTHING) {
        printf("%d -\n", s_out.n);
      } else {
        printf("%d %d\n", s_out.n, s_note.said);
      }
    } else {
      puts("?");
    }
  }
}
