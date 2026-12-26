// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// The app's screens and buttons (app/src/c/state.c) walked as a person does, over the real link, outbox and ring: what a press leads
// to, what the phone's answer changes, and that nothing says *logged* or *muted* before it.
#include "../app/src/c/state.h"

#include <stdio.h>

#include "keyed.h"
#include "pb_ring.h"
#include "watch/watch.h"

static int s_checks, s_wrong;
static void is(const char *what, int32_t got, int32_t want) {
  s_checks++;
  if (got == want) return;
  s_wrong++;
  printf("%s: %d, wanted %d\n", what, (int)got, (int)want);
}
#define ON(what, screen) is(what, st_top(), screen)

static uint8_t s_p[SK_MESSAGE];
static uint16_t s_n;
static void runs(uint32_t ms) { // as main.c: the screens' own time goes with the watch's
  for (uint32_t end = 50; end <= ms; end += 50) {
    watch_runs(50);
    st_time();
  }
}
// built now: the head's two times move together, all the others count from the first
static void sent(int32_t now) {
  int32_t was, g;
  memcpy(&was, s_p + 2, 4);
  memcpy(&g, s_p + 20, 4);
  g += now - was;
  memcpy(s_p + 2, &now, 4);
  memcpy(s_p + 20, &g, 4);
}
static void payload(const uint8_t *ring) {
  sent(watch_clock);
  watch_gets((WatchPart[]){{SK_KEY_PAYLOAD, s_p, s_n}, {SK_KEY_RING, ring, 2}}, ring ? 2 : 1);
  runs(50);
}
static void opens(bool by_phone) {
  pb_link_close();
  pb_send_open(st_told);
  pb_link_on_ring(st_rang);
  pb_link_open(SK_PROFILE_APP, st_changed);
  st_open(by_phone);
  runs(50);
}
static void answers(uint8_t said) {
  uint8_t b[26] = {SK_VERSION, said};
  memcpy(b + 2, st.it.id, 16);
  watch_gets((WatchPart[]){{SK_KEY_ANSWER, b, sizeof b}}, 1);
  runs(50);
}
static void presses(const char *keys) { // U S D B; L = Select held until it logs
  for (; *keys; keys++) {
    if (*keys == 'L') {
      st_hold(true);
      runs(HOLD_MS + 100);
      st_hold(false);
    } else if (*keys == 'S' && st_top() == AMOUNT) {
      st_hold(true);
      runs(100);
      st_hold(false);
    } else {
      st_press(*keys == 'U' ? UP : *keys == 'S' ? SELECT : *keys == 'D' ? DOWN : BACK);
    }
    runs(50);
  }
}
static int row_of(uint8_t what) {
  static Row r[ROWS_MOST];
  int n = st_rows(r);
  for (int i = 0; i < n; i++) {
    if (r[i].what == what) return i;
  }
  return -1;
}
static void chooses(uint8_t what) {
  int at = row_of(what);
  is("the row is there", at >= 0, true);
  while (st.sel < at) presses("D");
  while (st.sel > at) presses("U");
}

// A dose goes only when Select stayed down for the whole hold, whatever happens to the clock, the app or the button meanwhile.
static void at_the_amount(void) { // on a watch where nothing waits
  watch_empty();
  opens(false);
  payload(NULL);
  presses("S");
  chooses(ROW_KIND);
  presses("S");
  ON("at the amount", AMOUNT);
}
static void logs_nothing(const char *what) {
  is(what, pb_outbox()->n, 0);
  is("and its screen stays", st_top(), AMOUNT);
}
static void holds(void) {
  static const struct {
    const char *what;
    int32_t s;
  } sets[] = {{"set 5 s forward", 5}, {"set 5 s back", -5}, {"set an hour forward", 3600}, {"set an hour back", -3600}};
  uint16_t ms;
  time_t t;

  for (int first = 0; first < 4; first++) { // the first moments of a second, 0 ms among them
    at_the_amount();
    time_ms(&t, &ms);
    runs((1000 - ms) / 50 * 50);
    watch_runs((1000 - time_ms(&t, &ms)) % 1000 + first);
    is("where the hold begins, ms", time_ms(&t, &ms), first);
    st_hold(true);
    st_time();
    is("only begun, it isn't full", st_held(), 0);
    logs_nothing("begun this very moment: no dose");
    st_hold(false);
    is("let go at once: a press", st.when, true);
  }

  for (unsigned i = 0; i < sizeof sets / sizeof *sets; i++) { // the phone sets the watch's clock
    at_the_amount();
    int32_t before = watch_clock;
    st_hold(true);
    runs(300);
    watch_clock += sets[i].s;
    st_time();
    is(sets[i].what, st_held() < 100, true);
    logs_nothing("in the middle of a hold: no dose");
    runs(300);
    logs_nothing("nor a moment later");
    st_hold(false);
    runs(1000);
    logs_nothing("let go before its time: no dose");
    st_hold(true);
    runs(600);
    watch_clock += sets[i].s;
    runs(300);
    is("held to the end it goes, whatever the clock did", pb_outbox()->n, 1);
    st_hold(false);
    watch_clock = before + 5;
  }

  at_the_amount(); // the app is busy: the button came up long ago, and the screen's own timer is due before anybody hears it
  st_hold(true);
  watch_blocks(1000);
  st_time();
  logs_nothing("busy for longer than a hold: no dose");
  st_hold(false);
  runs(1000);
  logs_nothing("and none when the button is heard");

  at_the_amount(); // the button never comes up: a notification took it
  st_hold(true);
  runs(300);
  st_let_go();
  runs(3000);
  logs_nothing("the button never came up: no dose");
  is("no hold runs on", st_wants(), 0);
  st_hold(false);
  is("its late end is no press", st.when, false);
  presses("S");
  is("and the next press is one", st.when, true);

  at_the_amount(); // closed in the middle, and opened again
  st_hold(true);
  runs(500);
  opens(false);
  runs(3000);
  is("closed in the middle: no dose", pb_outbox()->n, 0);
  payload(NULL);
}

int main(void) {
  s_n = sk_keyed(s_p);
  memcpy(&watch_clock, s_p + 2, 4);
  watch_clock += 60;

  opens(false);
  ON("opens at the glucose", NOW);
  presses("S");
  ON("nothing has come: Select shows the address", QR);
  presses("B");
  payload(NULL);
  presses("DDDD");
  ON("four screens, the last stays", AVERAGES);
  presses("UU");
  ON("and back", GRAPH);
  int hours = st.hours;
  presses("S");
  is("Select: another window", st.hours != hours, true);
  presses("BB");
  is("Back leaves", st.exit, true);

  // a dose
  opens(false);
  presses("S");
  ON("the list", LIST);
  chooses(ROW_KIND);
  presses("S");
  ON("the amount", AMOUNT);
  int32_t a = st.tenths, k = st.kind;
  presses("UU");
  is("more", st.tenths > a, true);
  a = st.tenths;
  st_hold(true);
  runs(500);
  is("the hold fills", st_held() > 20 && st_held() < 100, true);
  st_hold(false);
  runs(50);
  is("let go: nothing logged, still the amount", pb_outbox()->n == 0 && st_top() == AMOUNT && !st.when, true);
  presses("S");
  is("pressed: its time", st.when, true);
  presses("DD");
  is("ten minutes ago", st.ago, 10);
  presses("S");
  is("and back to the amount", st.when, false);
  st_hold(true);
  runs(600);
  st_let_go();
  runs(600);
  is("something over the app: no dose", pb_outbox()->n, 0);
  presses("L");
  ON("held: it goes", SENDING);
  const SkItem *it = &pb_outbox()->items[0];
  is("as chosen", it->k == k && it->at == st.it.at && watch_clock - it->at - 600 < 3, true);
  answers(SK_SAID_STORED);
  ON("the phone has it", DONE);
  presses("S");
  is("Select takes it back", st_top() == SENDING && st.it.what == SK_ASK_UNDO, true);
  answers(SK_SAID_DONE);
  is("undone", st_top() == DONE && st.it.what == SK_ASK_UNDO, true);
  runs(SAID_MS + 100);
  ON("then the glucose", NOW);

  // no answer, and out of reach
  presses("S");
  chooses(ROW_KIND);
  presses("SL");
  runs(ANSWER_WITHIN_MS - 500);
  ON("ten seconds of patience", SENDING);
  runs(1000);
  ON("not logged yet", WAITS);
  presses("B");
  ON("Back", NOW);
  presses("S");
  is("it stands first", row_of(ROW_WAITS), 0);
  chooses(ROW_WAITS);
  presses("S");
  ON("looked at, it goes again", SENDING);
  answers(SK_SAID_OFF);
  ON("refused: not logged", LOST);
  presses("B");
  is("seen", st_top() == NOW && pb_outbox()->lost_n == 0, true);
  watch_goes(true);
  presses("S");
  chooses(ROW_KIND);
  presses("SL");
  ON("out of reach it is said at once", WAITS);
  presses("S");
  is("taken back, it never left", st_top() == DONE && st.gone && pb_outbox()->n == 0, true);
  presses("BS");
  chooses(ROW_KIND);
  presses("SL");
  watch_goes(false);
  runs(100);
  answers(SK_SAID_PEN);
  ON("the pen had one", PEN);
  runs(300);
  presses("DS");
  is("another dose: it goes again", st_top() == SENDING && pb_outbox()->items[0].f, true);
  answers(SK_SAID_KNOWN);
  ON("logged", DONE);
  runs(UNDO_MS + 100);
  ON("ten seconds, then the glucose", NOW);

  // a mute
  presses("S");
  chooses(ROW_MUTE_ALL);
  presses("S");
  is("half an hour first", st_top() == MUTE && !st.muted && st_length() == 30, true);
  presses("UUUUU");
  is("until I unmute, no further", st_length(), 0);
  presses("DDDS");
  is("not muted before the phone says so", st_top() == SENDING && !st.muted, true);
  answers(SK_SAID_DONE);
  is("muted", st_top() == MUTE && st.muted && st.until - watch_clock > 1700, true);
  presses("S");
  answers(SK_SAID_DONE);
  is("and unmuted", st_top() == DONE && st.it.act == SK_MUTE_DO_UNMUTE, true);
  presses("B");

  holds();

  // an alert, of a case that rings: over whatever is there, and gone when it is over
  static uint8_t calm[SK_MESSAGE];
  uint16_t calm_n = s_n;
  memcpy(calm, s_p, s_n);
  for (int i = 0; i < SK_CASES_N; i++) {
    static SkPayload q;
    static SkReading r;
    const SkCase *c = &SK_CASES[i];
    if (c->profile != SK_PROFILE_APP || sk_read(c->b, c->n, c->profile, &q) != SK_OK) continue;
    sk_reading(&r, &q, 0, q.sent);
    if (!(sk_rings(&q, &r) & 1 << SK_RING_K_VERY_LOW)) continue;
    presses("S");
    chooses(ROW_KIND);
    presses("SU");
    a = st.tenths;
    st_hold(true);
    memcpy(s_p, c->b, s_n = c->n);
    pb_link_close();
    pb_link_open(SK_PROFILE_APP, st_changed);
    const uint8_t ring[] = {1 << SK_RING_K_VERY_LOW, 1};
    watch_buzzes = 0;
    payload(ring);
    is("it vibrates and shows why", st_top() == ALERT && watch_buzzes == 1, true);
    runs(900);
    is("the hold it came over logs nothing", pb_outbox()->n, 0);
    pb_ring_announce(&(SkAnnounce){.kinds = ring[0], .repeats = true});
    st_rang(ring[0]);
    presses("DD");
    ON("no button counts in its first second", ALERT);
    runs(1000);
    presses("D");
    is("then Down opens Mute for the lows, and mutes nothing", st_top() == MUTE && st.side == SK_MUTE_SIDE_LOW && pb_outbox()->n == 0, true);
    is("the vibration has ended", pb_ring_repeats(), false);
    presses("B");
    ON("back at the alert", ALERT);
    presses("S");
    ON("the rest", REST);
    presses("BB");
    is("and what they were at", st_top() == AMOUNT && st.tenths == a, true);
    presses("BBB");

    opens(true);
    payload(ring);
    ON("the phone opens it", ALERT);
    memcpy(s_p, calm, s_n = calm_n);
    runs(2000);
    payload(NULL);
    is("over: the app closes by itself", st.exit, true);
    break;
  }
  pb_link_close();
  printf("the app's screens: %d checks, %d wrong\n", s_checks, s_wrong);
  return s_wrong != 0;
}
