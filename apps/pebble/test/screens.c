// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// The app's screens and buttons (app/src/c/state.c) walked as a person does, over the real link, outbox and ring: what a press leads
// to, what the phone's answer changes, and that nothing says *logged* or *muted* before it; and the words that each screen then draws.
#include "../app/src/c/draw.h"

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
// what the screen says now, in one of its texts
static void says(const char *what, const char *text) {
  watch_said[0] = 0;
  view_update();
  switch (st_top()) {
    case NOW:
      if (view.other || view.state == V_WAITING || view.state == V_NO_SENSOR) {
        screen_page();
      } else {
        screen_now();
      }
      break;
    case LIST:
      screen_list();
      break;
    case REST:
      screen_rest();
      break;
    case RANGE:
      screen_range();
      break;
    case AVERAGES:
      screen_averages();
      break;
    case AMOUNT:
      screen_amount();
      break;
    case ALERT:
      screen_alert();
      break;
    default:
      screen_answer();
  }
  s_checks++;
  if (strstr(watch_said, text)) return;
  s_wrong++;
  printf("%s: wanted \"%s\", it says %s\n", what, text, watch_said);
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
// the next payload with the entry [id] in its list: the phone stored it, whatever became of its answer
static void lists(const uint8_t *id) {
  static SkPayload q;
  char h[9];
  sk_read(s_p, s_n, SK_PROFILE_APP, &q);
  uint8_t *at = q.tx.i_n ? memmem(s_p, s_n, q.tx.i[0], 8) : NULL;
  is("the payload has a place for an id", at != NULL, true);
  snprintf(h, sizeof h, "%02x%02x%02x%02x", id[0], id[1], id[2], id[3]);
  if (at) memcpy(at, h, 8);
  payload(NULL);
  runs(GUARD_MS);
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
  runs(GUARD_MS + 50); // what comes by itself counts no button before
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
static void walks_to(int at) {
  for (int i = 0; i < ROWS_MOST && st.sel != at; i++) presses(st.sel < at ? "D" : "U");
  is("on the row", st.sel, at);
}
static void logs(uint8_t kind) { // from the glucose, held until it goes
  presses("S");
  static Row r[ROWS_MOST];
  int n = st_rows(r), at = 0;
  while (at < n - 1 && !(r[at].what == ROW_KIND && r[at].i == kind)) at++;
  walks_to(at);
  presses("SL");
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
  walks_to(at);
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
    is("let go before its time: no dose", pb_outbox()->n, 0); // an hour forward it is also long since anybody pressed
    at_the_amount();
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
  is("no hold runs on", st_held(), 0);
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

// A choice nobody goes on with ends, so presses minutes apart never add up to a dose
static void left_alone(void) {
  at_the_amount();
  presses("U");
  runs(LEFT_MS - 5000);
  ON("most of a minute: still there", AMOUNT);
  presses("U");
  runs(LEFT_MS - 5000);
  ON("each press begins it anew", AMOUNT);
  int32_t a = st.tenths;
  st_rang(1 << SK_RING_K_LOW);
  runs(5 * LEFT_MS);
  ON("an alert stays", ALERT);
  presses("B");
  runs(LEFT_MS - 5000);
  is("its own time doesn't count: the dose under it is as it was", st_top() == AMOUNT && st.tenths == a, true);
  runs(6000);
  ON("then it goes, to the glucose", NOW);
  presses("L");
  runs(1000);
  is("and holding Select there logs nothing", pb_outbox()->n, 0);
  presses("S");
  runs(LEFT_MS + 1100);
  ON("the list too", NOW);
  st_rang(1 << SK_RING_K_LOW);
  runs(1100);
  presses("U");
  runs(LEFT_MS + 1100);
  ON("one that began at an alert goes back to it", ALERT);
  presses("S");
  ON("the rest of it", REST);
  runs(LEFT_MS + 1100);
  ON("as well", ALERT);
  presses("D");
  ON("Down, to stop the vibration: how long to mute", MUTE);
  runs(LEFT_MS + 1100);
  ON("nobody chose: a Select minutes later mutes nothing", ALERT);
  st.kinds = 0;
  presses("B");

  logs(SK_ENTRY_K_RAPID);
  answers(SK_SAID_PEN);
  presses("D");
  is("Log anyway, chosen", st_top() == PEN && st.pen == 1, true);
  runs(LEFT_MS + 1100);
  is("half an answer goes, the question stays", st_top() == PEN && st.pen == -1, true);
  presses("S");
  is("so Select alone logs nothing", st_top() == PEN && pb_outbox()->items[0].wait == SK_WAIT_PERSON, true);
}

// The clock is set back with an amount open: the glucose goes, and the list the amount came from is empty.
static void an_empty_list(void) {
  at_the_amount();
  pb_link_tick(watch_clock);
  pb_link_tick(watch_clock -= 3600);
  presses("B");
  static Row r[ROWS_MOST];
  is("back at a list without a row", st_top() == LIST && st_rows(r) == 0, true);
  view_update();
  screen_list();
  presses("S");
  ON("Select has nothing to open there", LIST);
}

// The answer is lost and the next payload has the dose: what stands on the screen turns into what is true, by itself.
static void lost_answers(void) {
  watch_empty();
  opens(false);
  payload(NULL);
  logs(SK_ENTRY_K_RAPID);
  runs(ANSWER_WITHIN_MS + 1500);
  ON("no answer: not logged yet", WAITS);
  lists(st.it.id);
  is("the phone's list has it: logged", st_top() == DONE && st.said == SK_SAID_KNOWN && !st.gone && pb_outbox()->n == 0, true);
  presses("S");
  is("with its undo, as after an answer", st_top() == SENDING && st.it.what == SK_ASK_UNDO && pb_outbox()->n == 1, true);
  payload(NULL);
  ON("the list that still has it isn't an answer to the undo", SENDING);
  answers(SK_SAID_DONE);
  is("undone", st_top() == DONE && st.it.what == SK_ASK_UNDO, true);
  presses("B");

  logs(SK_ENTRY_K_CARBS);
  ON("on its way", SENDING);
  lists(st.it.id);
  is("listed before those ten seconds are over: logged too", st_top() == DONE && st.said == SK_SAID_KNOWN, true);
  presses("B");
  logs(SK_ENTRY_K_CARBS);
  runs(ANSWER_WITHIN_MS + 1500);
  payload(NULL);
  ON("a list without it says nothing", WAITS);
  presses("S");
  answers(SK_SAID_UNKNOWN);
  presses("B");
  is("nothing left", st_top() == NOW && pb_outbox()->n == 0, true);
}

// What wasn't done is said once, when somebody looks, whatever it was
static void not_done_is_said(void) {
  watch_empty();
  watch_goes(true);
  opens(false);
  payload(NULL);
  presses("S");
  chooses(ROW_MUTE_ALL);
  presses("SS");
  says("a mute that waits", "Not muted yet");
  presses("B");
  pb_link_close();
  watch_clock += SK_MUTE_LATE_S + 60; // the app closed meanwhile
  opens(false);
  ON("opened again", NOW);
  pb_link_tick(watch_clock);
  ON("it gave up: said, though its screen isn't open", LOST);
  says("which", "Not muted");
  says("and when", "All, ");
  says("and what follows", "Nothing has changed");
  runs(1100);
  presses("B");
  is("seen: no more of it", st_top() == NOW && pb_outbox()->lost_n == 0, true);

  // refused while they look at something else, an alert too
  watch_goes(false);
  presses("S");
  chooses(ROW_MUTE_ALL);
  presses("SSB");
  answers(SK_SAID_WHEN);
  ON("refused: said on Now", LOST);
  opens(false);
  is("not yet seen: again when the app opens", st_top() == LOST && st.it.what == SK_ASK_MUTE, true);
  runs(1100);
  presses("B");
  logs(SK_ENTRY_K_RAPID);
  answers(SK_SAID_STORED);
  presses("SB");
  uint8_t id[16];
  memcpy(id, st.it.id, 16);
  st_rang(1 << SK_RING_K_LOW);
  answers(SK_SAID_OFF);
  ON("an undo refused under an alert is said once that is over", LOST);
  says("which", "Not undone");
  runs(1100);
  lists(id);
  ON("a list with that entry isn't its undo", LOST);
  presses("B");
  ON("seen", NOW);

  // a dose comes before a mute
  presses("S");
  chooses(ROW_KIND);
  presses("SLB");
  uint8_t dose[16];
  memcpy(dose, st.it.id, 16);
  presses("S");
  chooses(ROW_MUTE_ALL);
  presses("SSB");
  uint8_t mute[16];
  memcpy(mute, st.it.id, 16);
  presses("S");
  chooses(ROW_MUTE_ALL);
  presses("S");
  memcpy(st.it.id, dose, 16);
  answers(SK_SAID_OFF);
  memcpy(st.it.id, mute, 16);
  answers(SK_SAID_WHEN);
  ON("nothing comes over what they are at", MUTE);
  opens(false);
  is("the dose first", st_top() == LOST && st.it.what == SK_ASK_ENTRY, true);
  lists(dose);
  ON("and it goes when the phone's log has it after all", NOW);
  is("the mute is in the list", row_of(ROW_LOST), 0);
  presses("S");
  says("by its name", "Not muted");
  presses("SB");

  // 16 wait: one more is refused by its own name
  watch_goes(true);
  while (pb_outbox()->n < SK_OUTBOX_MOST) pb_send_entry(SK_ENTRY_K_CARBS, 50, watch_clock);
  presses("S");
  chooses(ROW_MUTE_ALL);
  presses("SS");
  is("no room for a mute", st_top() == LOST && st.said == SK_NOTHING, true);
  says("it is the mute that isn't done", "Not muted");
  says("and why", "Too many are waiting");
  presses("B");
  watch_empty();
  watch_goes(false);
}

// What waits is seen and taken back whatever else is missing: no payload, no source on the phone, another version
static void whatever_is_missing(void) {
  static const char *const pages[] = {"no payload", "no sensor", "another version"};
  for (int page = 0; page < 3; page++) {
    watch_empty();
    watch_goes(false);
    opens(false);
    static uint8_t kept[SK_MESSAGE];
    uint16_t kept_n = s_n;
    memcpy(kept, s_p, s_n);
    bool found = page != 1;
    if (page == 2) { // the frozen part of the next version
      s_p[0] = SK_VERSION + 1;
      payload(NULL);
      is("it says which to update", view.other || pb_data()->payload.v != SK_VERSION, true);
    }
    for (int i = 0; i < SK_CASES_N && !found; i++) {
      static SkPayload q;
      const SkCase *c = &SK_CASES[i];
      if (c->profile != SK_PROFILE_APP) continue;
      SkRead how = sk_read(c->b, c->n, c->profile, &q);
      found = how == SK_OK && !q.g.on && q.sensor.s == SK_SENSOR_NONE;
      if (!found) continue;
      watch_clock = q.sent;
      watch_gets((WatchPart[]){{SK_KEY_PAYLOAD, c->b, c->n}}, 1);
      runs(50);
    }
    is(pages[page], found, true);
    watch_goes(true);
    int before = watch_asked;
    presses("S");
    if (page < 2) is("nothing waits: no list", st_top(), page ? NOW : QR);
    is("nor a question out of reach", watch_asked, before);
    presses(page == 1 ? "" : "B");
    pb_send_entry(SK_ENTRY_K_CARBS, 50, watch_clock);
    says("the page says what waits", "5g not logged yet");
    presses("S");
    ON("and Select opens the list", LIST);
    says("with it", "5g not logged yet");
    static Row r[ROWS_MOST];
    if (page < 2) is("alone: there is nothing to choose from yet", st_rows(r), 1);
    presses("S");
    ON("its screen", WAITS);
    presses("S");
    is("taken back", st_top() == DONE && st.gone && !st_waits(), true);
    presses("B");
    if (page < 2) {
      pb_send_entry(SK_ENTRY_K_CARBS, 50, watch_clock);
      presses("S");
      pb_send_cancel(pb_outbox()->items[0].id);
      st_changed();
      ON("a list whose last row has left closes", NOW);
    }
    memcpy(s_p, kept, s_n = kept_n);
  }
  watch_empty();
  watch_goes(false);
}

// What waits says what is true of it
static void true_words(void) {
  static const struct {
    uint8_t act;
    const char *title, *what;
  } mutes[] = {{SK_MUTE_DO_MUTE, "Not muted yet", "Lows still ring"},
               {SK_MUTE_DO_UNMUTE, "Not unmuted yet", "Lows still ring"},
               {SK_MUTE_DO_LESS, "Not changed yet", "Repeat less"},
               {SK_MUTE_DO_USUAL, "Not changed yet", "Repeat as usual"}};
  for (int i = 0; i < 4; i++) {
    watch_empty();
    watch_goes(true);
    opens(false);
    payload(NULL);
    pb_send_mute(mutes[i].act, SK_MUTE_SIDE_LOW, i ? 0 : 30);
    presses("S");
    chooses(ROW_WAITS);
    presses("S");
    says("a mute that waits", mutes[i].title);
    says("and how it is now", mutes[i].what);
    says("out of reach: what sends it", "Open this app near your phone");
    presses("B");
  }

  // the same while the phone has them muted
  for (int act = SK_MUTE_DO_MUTE; act <= SK_MUTE_DO_UNMUTE; act++) {
    watch_empty();
    watch_goes(true);
    opens(false);
    payload(NULL);
    ((PbData *)pb_data())->payload.st = (SkSt){SK_ST_PAUSED, SK_ST_SIDE_LOW, pb_data()->payload.sent + 600};
    uint8_t side = 9;
    int32_t until;
    is("muted now", st_mute(&side, &until) && side == SK_MUTE_SIDE_LOW, true);
    pb_send_mute(act, SK_MUTE_SIDE_LOW, act ? 0 : 60);
    presses("S");
    chooses(ROW_WAITS);
    presses("S");
    says("what waits while they are muted", act ? "Not unmuted yet" : "Not changed yet");
    says("doesn't say that they ring", "They stay muted");
    presses("B");
  }

  // it went out and nobody heard the answer: the phone may have it, and nothing says that it hasn't
  int32_t end;
  watch_empty();
  watch_goes(false);
  opens(false);
  payload(NULL);
  logs(SK_ENTRY_K_CARBS);
  presses("BB");
  says("sent, on the glucose", "g may be logged");
  is("and in the watch's list of apps", strstr(app_line(&end), "g may be logged") != NULL, true);
  is("for a day", end - watch_clock > 86000 && end - watch_clock <= 86400, true);
  presses("S");
  says("in the list", "g may be logged");
  presses("B");
  runs(ANSWER_WITHIN_MS);
  presses("S");
  walks_to(0);
  presses("S");
  runs(ANSWER_WITHIN_MS + 1500);
  ON("its screen", WAITS);
  says("the same", "|May be logged");
  says("and it isn't the distance", "Waiting for your phone");
  presses("B");
  logs(SK_ENTRY_K_CARBS);
  presses("B");
  says("two of them", "2 may be logged");
  watch_empty();
  opens(false);
  payload(NULL);
  presses("S");
  chooses(ROW_MUTE_ALL);
  presses("SS");
  runs(ANSWER_WITHIN_MS + 1500);
  says("a mute too", "|May be muted|All|Waiting for your phone");
  watch_empty();
  watch_goes(true);
  opens(false);
  payload(NULL);
  is("a glucose in the list of apps has its end", app_line(&end)[0] && end > watch_clock && end <= watch_clock + 1200, true);
  pb_send_entry(SK_ENTRY_K_CARBS, 50, watch_clock);
  is("what never went out stays there", !strcmp(app_line(&end), "5g not logged yet") && !end, true);

  // the key that signs a dose hasn't come, with the phone right there
  watch_empty();
  watch_goes(false);
  opens(false);
  payload(NULL);
  ((SkOutbox *)pb_outbox())->has_key = 0;
  logs(SK_ENTRY_K_CARBS);
  ON("without the key it isn't being sent", WAITS);
  says("and it isn't the distance", "Waiting for your phone");
  ((SkOutbox *)pb_outbox())->has_key = 1;
  presses("BS");
  chooses(ROW_WAITS);
  presses("S");
  ON("with it, it goes", SENDING);
  answers(SK_SAID_SIG);
  runs(50);
  ON("another phone's key: at once", WAITS);
  says("the same", "Waiting for your phone");
  presses("B");

  // an undo: of what the phone never answered for, and of what it has
  watch_empty();
  opens(false);
  payload(NULL);
  for (int stored = 0; stored < 2; stored++) {
    logs(SK_ENTRY_K_CARBS);
    if (stored) answers(SK_SAID_STORED);
    runs(stored ? 50 : ANSWER_WITHIN_MS + 1500);
    presses("S");
    runs(ANSWER_WITHIN_MS + 1500);
    says("an undo that waits", "Not undone yet");
    says("and the dose", stored ? "is still logged" : "may be logged");
    answers(SK_SAID_DONE);
    presses("B");
  }

  // an alert's insulin on a phone that takes no entries
  ((PbData *)pb_data())->payload.log.on = false;
  st_rang(1 << SK_RING_K_HIGH);
  runs(1100);
  presses("S");
  ON("the rest of the alert", REST);
  says("grey has its reason", "This phone can't add treatments");
  watch_empty();
}

// An alert's limits are settings of their own: it says why it rings, and what Up opens, also for a glucose that is in range
static void alerts_in_range(void) {
  static const struct {
    int16_t v;
    uint8_t kind;
    const char *why;
    int mark, opens;
  } rings[] = {{78, SK_RING_K_LOW, "|Low", CARBS, SK_ENTRY_K_CARBS},    {75, SK_RING_K_VERY_LOW, "|Very low", CARBS, SK_ENTRY_K_CARBS},
               {178, SK_RING_K_HIGH, "|High", RAPID, SK_ENTRY_K_RAPID}, {62, SK_RING_K_LOW, "|Low", CARBS, SK_ENTRY_K_CARBS},
               {190, SK_RING_K_FALLING_FAST, "|Falling fast", CARBS, SK_ENTRY_K_CARBS}, {110, SK_RING_K_NO_DATA, "|No readings", -1, -1}};
  watch_empty();
  opens(false);
  payload(NULL);
  for (unsigned i = 0; i < sizeof rings / sizeof *rings; i++) {
    ((PbData *)pb_data())->payload.g.v = rings[i].v;
    st_rang(1 << rings[i].kind);
    runs(1100);
    watch_mark = -1;
    says("why it rings", rings[i].why);
    is("the mark beside Up", watch_mark, rings[i].mark);
    presses("U");
    is("is what Up opens", st_top() == AMOUNT ? st.kind : -1, rings[i].opens);
    presses(st_top() == AMOUNT ? "BB" : "B");
    st.kinds = 0;
  }
}

// What the phone's answer brings comes at a moment nobody can foresee: a press meant for what stood there before does nothing to it
static void by_itself(void) {
  static const struct {
    uint8_t said, to;
  } comes[] = {{SK_SAID_STORED, DONE}, {SK_SAID_PEN, PEN}};
  for (int i = 0; i < 2; i++) {
    watch_empty();
    opens(false);
    payload(NULL);
    logs(SK_ENTRY_K_CARBS);
    uint8_t b[26] = {SK_VERSION, comes[i].said};
    memcpy(b + 2, st.it.id, 16);
    watch_gets((WatchPart[]){{SK_KEY_ANSWER, b, sizeof b}}, 1);
    runs(50);
    presses("S");
    runs(GUARD_MS - 200);
    presses("DS");
    ON("a press in its first second changes nothing", comes[i].to);
    runs(200);
  }
  presses("SS");
  is("Select alone answers nothing", st_top() == PEN && pb_outbox()->n == 1, true);
  presses("US");
  is("the same dose: this one isn't logged", st_top() == DONE && pb_outbox()->n == 0, true);
  says("and it says so", "|Not logged");
  says("with the reason", "Your pen logged");
  runs(SAID_MS + 100);
  ON("then the glucose", NOW);
}

// The first Pebble: every button ends what vibrates, and does its own thing
static void one_page(void) {
  static const int buttons[] = {1, -1, 0};
  pb_link_close();
  watch_empty();
  pb_send_open(st_told);
  pb_link_open(SK_PROFILE_FACE, st_changed);
  runs(1000);
  for (int i = 0; i < 3; i++) {
    int asked = watch_asked;
    pb_ring_announce(&(SkAnnounce){.kinds = 1 << SK_RING_K_VERY_LOW, .repeats = true});
    is("it goes on", pb_ring_repeats(), true);
    one_press(buttons[i]);
    is("a button of the first Pebble ends the vibration", pb_ring_repeats(), false);
    runs(50);
    is("Select asks the phone, the others don't", watch_asked > asked, !buttons[i]);
    is("the hours", g_hours, i ? 2 : 3);
  }
  g_hours = 3;
}

// The numbers of the contract's own cases, as each screen says them: worked out here from what the contract says of each field (whole,
// thousandths, per mille), not with the app's code
static void numbers(void) {
  int seen = 0;
  char b[32];
  for (int i = 0; i < SK_CASES_N; i++) {
    static SkPayload q;
    const SkCase *c = &SK_CASES[i];
    if (c->profile != SK_PROFILE_APP || sk_read(c->b, c->n, c->profile, &q) != SK_OK) continue;
    watch_empty();
    memcpy(&watch_clock, c->b + 2, 4);
    opens(false);
    watch_gets((WatchPart[]){{SK_KEY_PAYLOAD, c->b, c->n}}, 1);
    runs(50);
    if (st_top() == ALERT) {
      runs(1100);
      presses("B");
    }
    if (q.ranges_n && q.ranges[0].on && st_top() == NOW && !q.pump.on && st_reading()->last) { // beside the last treatment
      snprintf(b, sizeof b, "%d%%", (int)q.ranges[0].pct);
      says("Now: today's time in range", b);
    }
    presses("DDD");
    for (int k = 0; k < q.rep_n; k++, presses("S")) {
      const SkRep *r = &q.rep[st.period];
      if (!r->on) continue;
      seen++;
      snprintf(b, sizeof b, q.unit ? "|%.1f" : "|%.0f", r->avg / (q.unit ? 18.0182 : 1.0));
      says("the average", b);
      snprintf(b, sizeof b, "|%.1f%%", r->gmi / 1000.0);
      says("the GMI", b);
      snprintf(b, sizeof b, "|%.0f%%", r->cv / 1000.0);
      says("the variability", b);
    }
    presses("U");
    for (int k = 0; k < q.rep_n; k++, presses("S")) {
      const SkRep *r = &q.rep[st.period];
      if (!r->on || !r->b_n) continue;
      int below = (r->b[0] + r->b[1] + 5) / 10, above = (r->b[4] + r->b[5] + 5) / 10;
      snprintf(b, sizeof b, "|%d%%", above);
      says("above range", b);
      snprintf(b, sizeof b, "|%d%%", below);
      says("below range", b);
      snprintf(b, sizeof b, "|%d", 100 - above - below);
      says("in range", b);
    }
    if (!q.log.on || !q.log.rapid.usual_n) continue;
    presses("UUS");
    chooses(ROW_KIND);
    while (st.on.i != SK_ENTRY_K_RAPID) presses("D");
    presses("S");
    snprintf(b, sizeof b, "|%g", q.log.rapid.usual[0] / 100 / 10.0); // the watch logs tenths
    says("the first usual amount", b);
  }
  is("the cases have periods to look at", seen > 3, true);
  watch_empty();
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
  static const uint8_t windows[] = {3, 6, 12, 24};
  const SkPayload *phone = &pb_data()->payload;
  is("the first payload brings the phone's own time shown", windows[st.hours], phone->ds.hours);
  is("and its period", phone->rep[st.period].d, phone->repD);
  presses("DDDD");
  ON("four screens, the last stays", AVERAGES);
  presses("UU");
  ON("and back", GRAPH);
  int hours = st.hours;
  presses("S");
  is("Select: another window", st.hours != hours, true);
  hours = st.hours;
  payload(NULL);
  is("the next payload leaves what they chose", st.hours, hours);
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
  is("as chosen", it->k == k && it->at == st.it.at && abs(watch_clock - it->at - 600) < 3, true);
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
  runs(1600);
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

  numbers();
  memcpy(&watch_clock, s_p + 2, 4);
  watch_clock += 60;
  opens(false);
  payload(NULL);
  holds();
  left_alone();
  an_empty_list();
  lost_answers();
  not_done_is_said();
  alerts_in_range();
  by_itself();
  one_page();
  whatever_is_missing();
  true_words();
  opens(false);
  payload(NULL);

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

    // left, it is still on: the list leads back to it
    st_rang(ring[0]);
    runs(1100);
    presses("B");
    ON("left", NOW);
    presses("S");
    is("it stands first, and the row after it is chosen", row_of(ROW_ALERT) == 0 && st.sel == 1, true);
    says("by its reason", "Very low");
    presses("UUS");
    ON("opened again", ALERT);
    presses("SBB");
    ON("the rest of it too, and back", LIST);
    chooses(ROW_KIND);
    static Row now[ROWS_MOST];
    st_rows(now);
    uint8_t kind = now[st.sel].i;
    static uint8_t loud[SK_MESSAGE];
    uint16_t loud_n = s_n;
    memcpy(loud, s_p, s_n);
    memcpy(s_p, calm, s_n = calm_n);
    payload(NULL);
    st_rows(now);
    is("over: its row goes, the chosen kind stays chosen", row_of(ROW_ALERT) < 0 && now[st.sel].what == ROW_KIND && now[st.sel].i == kind, true);
    memcpy(s_p, loud, s_n = loud_n);
    watch_clock += 60;
    payload(NULL);
    presses("B");

    // rung again while they choose a dose from it: that dose is still there
    st_rang(ring[0]);
    runs(1100);
    presses("UU");
    is("carbs from the alert", st_top() == AMOUNT && st.kind == SK_ENTRY_K_CARBS, true);
    a = st.tenths;
    payload(ring);
    ON("another ring over it", ALERT);
    runs(1100);
    presses("B");
    is("Back: the dose, as it was", st_top() == AMOUNT && st.tenths == a, true);
    st_rang(ring[0]);
    runs(1100);
    presses("UB");
    ON("another one chosen from the alert goes back to it", ALERT);
    presses("B");
    ON("and no older one is left under it", NOW);

    // what the phone says while the alert is over it
    static const struct {
      const char *what;
      uint8_t said, to;
    } under[] = {{"stored under an alert: logged when they come back", SK_SAID_STORED, DONE},
                 {"refused: not logged", SK_SAID_OFF, LOST},
                 {"the phone's question", SK_SAID_PEN, PEN}};
    for (int u = 0; u < 3; u++) {
      logs(SK_ENTRY_K_RAPID);
      runs(ANSWER_WITHIN_MS + 1500);
      st_rang(ring[0]);
      answers(under[u].said);
      ON("the alert stays", ALERT);
      runs(1100);
      presses("B");
      is(under[u].what, st_top(), under[u].to);
      presses(under[u].to == PEN ? "USB" : "B");
      is("and nothing is left", st_top() == NOW && pb_outbox()->n == 0 && pb_outbox()->lost_n == 0, true);
    }

    presses("S");
    chooses(ROW_MUTE_ALL);
    presses("SSB");
    st_rang(ring[0]);
    answers(SK_SAID_WHEN);
    ON("a mute refused under an alert waits for its turn", ALERT);
    runs(1100);
    presses("B");
    ON("then it is said", LOST);
    runs(1100);
    presses("B");

    opens(true);
    payload(ring);
    runs(1100);
    presses("UL");
    st_rang(ring[0]);
    static uint8_t rings[SK_MESSAGE];
    memcpy(rings, s_p, s_n);
    uint16_t rings_n = s_n;
    memcpy(s_p, calm, s_n = calm_n);
    payload(NULL);
    is("over while a dose is on its way: the app stays for its answer", st_top() == SENDING && !st.exit, true);
    answers(SK_SAID_STORED);
    memcpy(s_p, rings, s_n = rings_n);

    // the phone ends the alert that came over a hold: the hold has ended with it
    opens(false);
    presses("S");
    chooses(ROW_KIND);
    presses("S");
    st_hold(true);
    runs(100);
    payload(ring);
    memcpy(s_p, calm, s_n = calm_n);
    payload(NULL);
    ON("over: the amount again", AMOUNT);
    runs(HOLD_MS);
    is("and its hold logs nothing", pb_outbox()->n, 0);
    memcpy(s_p, rings, s_n = rings_n);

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
