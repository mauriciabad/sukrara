// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#include "state.h"

#include "pb_ring.h"

#if SK_PROFILES & 2
State st;
static const uint8_t s_lengths[] = {15, 30, 60, 120, 0};
static const uint8_t s_hours[] = {3, 6, 12, 24};

uint32_t st_ms(void) {
  static uint32_t before, up;
  time_t s;
  uint16_t ms;
  time_ms(&s, &ms);
  uint32_t now = (uint32_t)s * 1000 + ms;
  if ((int32_t)(now - before) > 0) up += now - before; // else the phone set it back
  before = now;
  return up;
}

// ---- the hold. An app's timers follow what the watch counts since it started. The clock can be set in the middle, and an app that was
// busy hears the button's end late, after its own screen's timer: neither may make a dose of a press.
static AppTimer *s_hold;
static void hold_on(void *context) {
  s_hold = st.hold == HOLD_PRESS ? app_timer_register(HOLD_MS - PRESS_MS, hold_on, NULL) : NULL;
  st.hold++;
}
static void hold_ends(void) {
  if (s_hold) app_timer_cancel(s_hold);
  s_hold = NULL;
  st.hold = HOLD_NONE;
}

static bool s_press; // a button brings what is shown now; else it came by itself, and no button counts at first
static uint32_t guard(void) { return s_press ? 0 : GUARD_MS; }

Screen st_top(void) { return st.stack[st.n - 1]; }

static const SkPayload *now_(void) { return &pb_data()->payload; }
static bool near_(void) { return pb_phone_near(); }

const SkReading *st_reading(void) {
  static SkReading r;
  sk_reading(&r, now_(), pb_data()->skew, time(NULL));
  return &r;
}

static void leaves(int i) { // the screen at [i] of the stack
  st.n--;
  memmove(&st.stack[i], &st.stack[i + 1], (st.n - i) * sizeof *st.stack);
}
static bool one_thing(Screen s) { return s >= SENDING && s <= PEN; } // these share [st.it]: one of them stands at a time

static void show(Screen s, Move m) {
  // a screen stands once, so the stack has room for them all: opened again it is the new one, over whatever was over it
  for (int i = st.n - 1; i > 0; i--) {
    if (st.stack[i] == s || (one_thing(s) && one_thing(st.stack[i]))) leaves(i);
  }
  st.stack[st.n++] = s;
  st.move = m;
  st.since = st_ms();
  st.guard = guard();
  hold_ends();
}

static void swap(Screen s, Move m) {
  if (st.n > 1) st.n--;
  show(s, m);
}

static void by_itself(Screen s) {
  show(s, MOVE_IN);
  st.guard = GUARD_MS;
}

static bool browses(void) { return st_top() <= LIST; }
static void unheard(bool opening);

static void back(void) {
  if (st.n > 1) st.n--;
  st.move = MOVE_OUT;
  st.since = st_ms();
  st.guard = guard();
  hold_ends();
  if (st.news && browses()) unheard(false);
}

static void home(void) {
  hold_ends();
  st.n = 1;
  st.stack[0] = NOW;
  st.move = MOVE_OUT;
  st.since = st_ms();
  st.guard = guard();
  st.exit = st.by_phone;
  if (st.news) unheard(false);
}

// ---- what stands on the screens
const SkUsual *st_usual(uint8_t kind) {
  const SkLog *l = &now_()->log;
  if (!pb_data()->any || !l->on) return NULL;
  return kind == SK_ENTRY_K_RAPID ? &l->rapid : kind == SK_ENTRY_K_LONG ? &l->long_ : &l->carbs;
}

bool st_mute(uint8_t *side, int32_t *until) {
  const SkReading *r = st_reading();
  if (!pb_data()->any || r->status != SK_STATUS_MUTED) return false;
  *side = r->side == SK_NIL ? SK_MUTE_SIDE_ALL : r->side == SK_ST_SIDE_LOW ? SK_MUTE_SIDE_LOW : SK_MUTE_SIDE_HIGH;
  *until = r->left == SK_NEVER ? SK_NEVER : r->now + r->left;
  return true;
}

static void row(Row *rows, int *n, uint8_t what, uint8_t i, bool off) {
  if (*n < ROWS_MOST) rows[(*n)++] = (Row){what, i, off};
}

bool st_waits(void) { return pb_outbox()->n || pb_outbox()->lost_n; }

// nothing to choose from: no payload, or a phone without a source. The list then has what waits, and nothing else
static bool bare(void) {
  const SkPayload *p = now_();
  return !pb_data()->any || (p->v == SK_VERSION && !p->g.on && p->sensor.s == SK_SENSOR_NONE);
}

int st_rows(Row *rows) {
  static const uint8_t order[] = {SK_ENTRY_K_RAPID, SK_ENTRY_K_LONG, SK_ENTRY_K_CARBS};
  const SkOutbox *o = pb_outbox();
  const SkPayload *p = now_();
  int n = 0;
  if (st.kinds) row(rows, &n, ROW_ALERT, 0, false);
  for (int i = 0; i < o->n; i++) {
    if (o->items[i].wait == SK_WAIT_PERSON) row(rows, &n, ROW_PEN, i, false);
  }
  for (int i = o->lost_n - 1; i >= 0; i--) row(rows, &n, ROW_LOST, i, false);
  for (int i = 0; i < o->n && n < ROWS_MOST - 7; i++) {
    if (o->items[i].wait != SK_WAIT_PERSON) row(rows, &n, ROW_WAITS, i, false);
  }
  if (bare()) return n;
  bool takes = st_usual(0) != NULL;
  // the frozen part of another version's payload doesn't say whether the phone takes entries: they wait here for the update
  bool other = pb_data()->any && p->v != SK_VERSION;
  for (int i = 0; i < 3; i++) row(rows, &n, ROW_KIND, takes && p->log.order_n == 3 ? p->log.order[i] : order[i], !takes && !other);
  uint8_t side = 255;
  int32_t until;
  bool muted = st_mute(&side, &until);
  if (muted && side != SK_MUTE_SIDE_ALL) row(rows, &n, ROW_MUTED, side, false);
  for (int i = 0; i < p->ring_n; i++) {
    if (p->ring[i].relaxed) row(rows, &n, ROW_USUAL, p->ring[i].side == SK_RING_SIDE_LOW ? SK_MUTE_SIDE_LOW : SK_MUTE_SIDE_HIGH, false);
  }
  row(rows, &n, muted && side == SK_MUTE_SIDE_ALL ? ROW_MUTED : ROW_MUTE_ALL, SK_MUTE_SIDE_ALL, false);
  for (int i = 0; i < n; i++) { // a press opens what the person saw chosen, whatever has moved it since
    if (rows[i].what >= ROW_KIND && rows[i].what == st.on.what && rows[i].i == st.on.i) st.sel = i;
  }
  return n;
}

uint8_t st_alert_kind(void) {
  static const uint8_t order[] = {SK_RING_K_VERY_LOW,       SK_RING_K_LOW,          SK_RING_K_EXTREMELY_HIGH, SK_RING_K_VERY_HIGH,
                                  SK_RING_K_HIGH,           SK_RING_K_FALLING_FAST, SK_RING_K_RISING_FAST,    SK_RING_K_NO_DATA};
  for (unsigned i = 0; i < sizeof order; i++) {
    if (st.kinds & 1 << order[i]) return order[i];
  }
  return SK_RING_K_NO_DATA;
}

uint8_t st_alert_side(void) {
  uint8_t k = st_alert_kind();
  return k == SK_RING_K_NO_DATA ? SK_MUTE_SIDE_ALL : k <= SK_RING_K_LOW || k == SK_RING_K_FALLING_FAST ? SK_MUTE_SIDE_LOW : SK_MUTE_SIDE_HIGH;
}

int st_rest(Row *rows) {
  const SkPayload *p = now_();
  uint8_t side = st_alert_side();
  int n = 0;
  for (int i = 0; i < p->ring_n && !n; i++) {
    if (p->ring[i].k != st_alert_kind()) continue;
    if (p->ring[i].relaxed) {
      row(rows, &n, ROW_USUAL, side, false);
    } else if (p->ring[i].less) {
      row(rows, &n, ROW_LESS, side, false);
    }
  }
  if (side != SK_MUTE_SIDE_ALL) row(rows, &n, ROW_KIND, side == SK_MUTE_SIDE_LOW ? SK_ENTRY_K_RAPID : SK_ENTRY_K_LONG, !st_usual(0));
  row(rows, &n, ROW_MUTE_ALL, SK_MUTE_SIDE_ALL, false);
  return n;
}

static int32_t tenths_of(const char *amount) {
  int32_t whole = 0, part = 0;
  for (; *amount && *amount != '.'; amount++) whole = whole * 10 + *amount - '0';
  if (*amount == '.' && amount[1]) part = amount[1] - '0';
  return whole * 10 + part;
}

bool st_same_kind(uint8_t kind, int32_t *tenths, int32_t *min) {
  static const uint8_t kinds[] = {SK_TX_K_RAPID, SK_TX_K_LONG, SK_TX_K_CARBS}; // by SK_ENTRY_K_…
  const SkPayload *p = now_();
  const SkOutbox *o = pb_outbox();
  int32_t t = time(NULL), best = INT32_MAX;
  for (int i = 0; pb_data()->any && i < p->tx.t_n; i++) {
    int32_t ago = t + pb_data()->skew - p->tx.t[i];
    if (p->tx.k[i] != kinds[kind] || ago < -SAME_KIND_S || ago > SAME_KIND_S || ago > best) continue;
    best = ago;
    *tenths = p->tx.a[i] / 100;
  }
  for (int i = 0; i < o->n; i++) {
    int32_t ago = t - o->items[i].at;
    if (o->items[i].what != SK_ASK_ENTRY || o->items[i].k != kind || ago > SAME_KIND_S || ago > best) continue;
    best = ago;
    *tenths = tenths_of(o->items[i].amount);
  }
  if (best == INT32_MAX) return false;
  *min = best < 0 ? 0 : best / 60;
  return true;
}

const SkItem *st_lost(int i) {
  static SkItem it;
  const SkLost *l = &pb_outbox()->lost[i];
  it.what = l->what;
  it.act = l->act;
  it.side = l->side;
  it.k = l->k;
  it.at = l->at;
  memcpy(it.id, l->id, sizeof l->id);
  memcpy(it.amount, l->amount, sizeof it.amount);
  return &it;
}

int st_newest_lost(void) {
  const SkOutbox *o = pb_outbox();
  for (int i = o->lost_n - 1; i >= 0; i--) {
    if (o->lost[i].what == SK_ASK_ENTRY) return i;
  }
  return o->lost_n - 1;
}

int st_length(void) { return s_lengths[st.length]; }

// ---- opening one
static void amount(uint8_t kind) {
  const SkUsual *u = st_usual(kind);
  if (!u && !(pb_data()->any && now_()->v != SK_VERSION)) return;
  int32_t a = u && u->usual_n ? u->usual[0] : u && u->last != SK_NIL ? u->last : 0;
  st.kind = kind;
  st.tenths = a >= 100 ? a / 100 : kind == SK_ENTRY_K_RAPID ? 10 : kind == SK_ENTRY_K_LONG ? 100 : 150;
  if (kind == SK_ENTRY_K_CARBS) st.tenths = st.tenths / 10 * 10;
  st.ago = 0;
  st.when = false;
  st.step = 0;
  show(AMOUNT, MOVE_IN);
}

static void mute(uint8_t side, bool muted, int32_t until) {
  st.side = side;
  st.muted = muted;
  st.until = until;
  st.length = 1;
  show(MUTE, MOVE_IN);
}

// it can go now; else its screen says what it waits for
static bool sends(const SkItem *it) { return near_() && it->wait == SK_WAIT_SEND && pb_outbox()->has_key; }

// [it], this [what] and [act], goes; out of reach that is said at once
static void goes(const SkItem *it, uint8_t what, uint8_t act) {
  if (!it) { // the outbox is full: nothing was kept
    st.it.what = what;
    st.it.act = act;
    st.said = SK_NOTHING;
    show(LOST, MOVE_IN);
    return;
  }
  st.it = *it;
  st.gone = false;
  swap(sends(it) ? SENDING : WAITS, MOVE_IN);
}

static void goes_mute(uint8_t act, uint8_t side, uint8_t min) { goes(pb_send_mute(act, side, min), SK_ASK_MUTE, act); }

static void asks(const SkItem *it) {
  st.it = *it;
  st.pen = -1; // neither: each answer takes two buttons
}

// what wasn't done, on the screen that says so
static void lost(int i) {
  st.it = *st_lost(i);
  st.said = pb_outbox()->lost[i].why;
}
static int lost_at(void) { // where the one on that screen is, -1 = nowhere any more
  int i = pb_outbox()->lost_n - 1;
  while (i >= 0 && memcmp(pb_outbox()->lost[i].id, st.it.id, sizeof pb_outbox()->lost[i].id)) i--;
  return i;
}

static void open_row(const Row *r) {
  const SkOutbox *o = pb_outbox();
  uint8_t side;
  int32_t until;
  switch (r->what) {
    case ROW_ALERT:
      show(ALERT, MOVE_IN);
      break;
    case ROW_PEN:
      asks(&o->items[r->i]);
      show(PEN, MOVE_IN);
      break;
    case ROW_LOST:
      lost(r->i);
      show(LOST, MOVE_IN);
      break;
    case ROW_WAITS:
      st.it = o->items[r->i];
      st.gone = false;
      pb_send_now();
      show(sends(&st.it) ? SENDING : WAITS, MOVE_IN);
      break;
    case ROW_KIND:
      if (!r->off) amount(r->i);
      break;
    case ROW_MUTED:
      if (st_mute(&side, &until)) mute(side, true, until);
      break;
    case ROW_LESS:
    case ROW_USUAL:
      goes_mute(r->what == ROW_LESS ? SK_MUTE_DO_LESS : SK_MUTE_DO_USUAL, r->i, 0);
      break;
    default:
      mute(SK_MUTE_SIDE_ALL, false, 0);
  }
}

static int first_that_works(const Row *rows, int n) {
  for (int i = 0; i < n; i++) {
    if (!rows[i].off) return i;
  }
  return 0;
}

// what nobody was there to hear, one at a time: an alert first, then the phone's question, then what wasn't done
static void unheard(bool opening) {
  const SkOutbox *o = pb_outbox();
  st.news = false;
  uint16_t rings = pb_ring_kinds();
  if (rings & ~st.left) {
    st.kinds = rings;
    show(ALERT, opening ? MOVE_NONE : MOVE_IN);
    st.guard = GUARD_MS;
    return;
  }
  for (int i = 0; i < o->n; i++) {
    if (o->items[i].wait != SK_WAIT_PERSON) continue;
    asks(&o->items[i]);
    by_itself(PEN);
    return;
  }
  if (o->lost_n) {
    lost(st_newest_lost());
    by_itself(LOST);
  }
}

// the time shown and the period begin at the phone's, once: with what was kept, or with the first payload that comes
static void as_the_phone(void) {
  const SkPayload *p = now_();
  if (st.phones || !pb_data()->any || p->v != SK_VERSION) return;
  st.phones = true;
  for (unsigned i = 0; i < sizeof s_hours; i++) {
    if (p->ds.on && p->ds.hours >= s_hours[i]) st.hours = i;
  }
  for (int i = 0; i < p->rep_n; i++) {
    if (p->rep[i].on && p->rep[i].d == p->repD) st.period = i;
  }
}

void st_open(bool by_phone) {
  hold_ends();
  memset(&st, 0, sizeof st);
  st.stack[st.n++] = NOW;
  st.by_phone = by_phone;
  st.since = st_ms();
  if (by_phone) st.guard = GUARD_MS;
  as_the_phone();
  unheard(true);
}

// ---- the buttons
static void step_amount(int d, bool far) {
  st.step = d;
  if (st.when) { // up is later, as the clock goes
    int m = st.ago - d * (far ? 30 : 5);
    st.ago = m < 0 ? 0 : m > 1435 ? 1435 : m;
    return;
  }
  int32_t by = st.kind == SK_ENTRY_K_CARBS ? 50 : 5, most = st.kind == SK_ENTRY_K_CARBS ? 5000 : 1000, a = st.tenths, to = 0;
  const SkUsual *u = st_usual(st.kind);
  for (int i = 0; far && u && i < u->usual_n; i++) { // smallest first
    int32_t v = u->usual[i] / 100;
    if (d > 0 && v > a && !to) to = v;
    if (d < 0 && v < a && v > 0) to = v;
  }
  if (!to) to = d > 0 ? (a / by + (far ? 5 : 1)) * by : ((a + by - 1) / by - (far ? 5 : 1)) * by;
  st.tenths = to < by ? by : to > most ? most : to;
}

static void press_mute(Button b) {
  if (b == SELECT) {
    goes_mute(st.muted ? SK_MUTE_DO_UNMUTE : SK_MUTE_DO_MUTE, st.side, st.muted ? 0 : st_length());
    return;
  }
  int most = st.side == SK_MUTE_SIDE_ALL ? 4 : 3; // only all alerts can stay muted until turned on
  int l = st.length + (b == UP ? 1 : -1);
  st.length = l < 0 ? 0 : l > most ? most : l;
  st.muted = false;
  st.step = b == UP ? 1 : -1;
}

static void press_alert(Button b) {
  uint8_t side = st_alert_side();
  if (b == UP) {
    if (side != SK_MUTE_SIDE_ALL) amount(side == SK_MUTE_SIDE_LOW ? SK_ENTRY_K_CARBS : SK_ENTRY_K_RAPID);
  } else if (b == DOWN) {
    mute(side, false, 0); // one press never mutes: this opens it
  } else {
    st.rest = 0;
    show(REST, MOVE_IN);
  }
}

static void take_back(void) {
  const SkItem *found = sk_outbox_find(pb_outbox(), st.it.id);
  if (!found) return;
  int at = found - pb_outbox()->items;
  if (pb_send_cancel(st.it.id)) {
    st.gone = true;
    st.said = SK_SAID_DONE;
    st.it.what = st.it.what == SK_ASK_ENTRY ? SK_ASK_UNDO : st.it.what;
    swap(DONE, MOVE_IN);
  } else {
    goes(&pb_outbox()->items[at], 0, 0);
  }
}

static bool undoable(void) {
  if (st_top() == DONE) {
    if (st.gone || st_ms() - st.since >= UNDO_MS) return false;
    return (st.it.what == SK_ASK_ENTRY && st.said == SK_SAID_STORED) || (st.it.what == SK_ASK_ENTRY && st.said == SK_SAID_KNOWN)
           || (st.it.what == SK_ASK_MUTE && st.it.act == SK_MUTE_DO_LESS && st.said == SK_SAID_DONE);
  }
  return st.it.what == SK_ASK_ENTRY || (st.it.what == SK_ASK_MUTE && (st.it.act == SK_MUTE_DO_MUTE || st.it.act == SK_MUTE_DO_LESS));
}

static void selected(void) {
  static Row rows[ROWS_MOST];
  int n;
  switch (st_top()) {
    case NOW:
      if (!bare() || st_waits()) {
        n = st_rows(rows);
        int on = st.kinds && n > 1; // the alert stands above; the one they come for is the next
        st.sel = on + first_that_works(rows + on, n - on);
        st.on = rows[st.sel];
        show(LIST, MOVE_IN);
      } else if (pb_data()->any) {
        pb_link_ask();
      } else {
        show(QR, MOVE_IN);
      }
      break;
    case GRAPH:
      st.hours = (st.hours + 1) % sizeof s_hours;
      break;
    case RANGE:
    case AVERAGES:
      if (now_()->rep_n) st.period = (st.period + 1) % now_()->rep_n;
      break;
    case LIST:
      n = st_rows(rows);
      if (st.sel >= 0 && st.sel < n) open_row(&rows[st.sel]); // -1: its last row has left
      break;
    case REST:
      n = st_rest(rows);
      if (st.rest < n) open_row(&rows[st.rest]);
      break;
    case AMOUNT:
      st.when = !st.when;
      st.step = 0;
      break;
    case DONE:
      if (!undoable()) break;
      if (st.it.what == SK_ASK_ENTRY) {
        goes(pb_send_undo(&st.it), SK_ASK_UNDO, 0);
      } else {
        goes_mute(SK_MUTE_DO_USUAL, st.it.side, 0);
      }
      break;
    case WAITS:
      if (undoable()) take_back();
      break;
    case PEN: {
      if (st.pen < 0) break;
      bool anyway = st.pen == 1;
      pb_send_pen(st.it.id, anyway);
      const SkItem *it = sk_outbox_find(pb_outbox(), st.it.id);
      if (anyway && it) {
        goes(it, 0, 0);
      } else {
        st.gone = true; // said: the pen has it, this one isn't logged
        st.said = SK_SAID_PEN;
        swap(DONE, MOVE_IN);
      }
      break;
    }
    case LOST:
      st_press(BACK);
      break;
    default:
      break;
  }
}

static void moves(int d) {
  static Row rows[ROWS_MOST];
  int n;
  switch (st_top()) {
    case NOW:
    case GRAPH:
    case RANGE:
    case AVERAGES: {
      int s = st.stack[0] + d;
      if (s < NOW || s > AVERAGES || !pb_data()->any || now_()->v != SK_VERSION) break;
      st.stack[0] = s;
      st.move = d > 0 ? MOVE_DOWN : MOVE_UP;
      st.since = st_ms();
      break;
    }
    case LIST:
      n = st_rows(rows);
      if (st.sel + d >= 0 && st.sel + d < n) st.on = rows[st.sel += d];
      break;
    case REST:
      n = st_rest(rows);
      if (st.rest + d >= 0 && st.rest + d < n) st.rest += d;
      break;
    case PEN:
      st.pen = d > 0;
      break;
    case AMOUNT:
      step_amount(-d, false);
      break;
    default:
      break;
  }
}

static bool counts(void) {
  if (st_ms() - st.since < st.guard) return false;
  st.touched = true;
  st.pressed = st_ms();
  pb_ring_stop();
  return true;
}

static void pressed(Button b) {
  if (!counts()) return;
  Screen s = st_top();
  if (b == BACK) {
    if (s == LOST) {
      if (st.said != SK_NOTHING) pb_send_seen(lost_at());
      home();
    } else if (s == ALERT) {
      st.left |= st.kinds;
      back();
      st.exit = st.by_phone && st.n == 1;
    } else if (s == SENDING || s == DONE || s == WAITS || (s == MUTE && st.muted)) {
      home();
    } else if (st.n > 1) {
      back();
    } else {
      st.exit = true;
    }
    return;
  }
  if (s == MUTE) {
    press_mute(b);
  } else if (s == ALERT) {
    press_alert(b);
  } else if (s == LOST) {
    st_press(BACK);
  } else if (b == SELECT) {
    selected();
  } else {
    moves(b == UP ? -1 : 1);
  }
}

void st_press(Button b) {
  s_press = true;
  pressed(b);
  s_press = false;
}

void st_long(Button b) {
  if (st_top() == AMOUNT && b != SELECT && counts()) step_amount(b == UP ? 1 : -1, true);
}

void st_hold(bool down) {
  if (st_top() != AMOUNT) return;
  if (down) {
    hold_ends();
    if (!counts()) return;
    st.hold = HOLD_PRESS;
    st.held = st_ms();
    s_hold = app_timer_register(PRESS_MS, hold_on, NULL);
    return;
  }
  st_time(); // it may have filled since the last picture
  bool press = st.hold == HOLD_PRESS;
  hold_ends();
  if (press) selected();
}

int st_held(void) {
  if (st.hold == HOLD_NONE || st.hold == HOLD_FULL) return st.hold ? 100 : 0;
  uint32_t ms = st_ms() - st.held;
  return ms < PRESS_MS / 2 ? 0 : ms >= HOLD_MS ? 99 : (ms - PRESS_MS / 2) * 100 / (HOLD_MS - PRESS_MS / 2);
}

void st_let_go(void) { hold_ends(); }

// ---- the phone
// where the screen of what goes or waits stands, 0 = nowhere: an alert may be over it
static int its(void) {
  int i = st.n - 1;
  while (i && st.stack[i] != SENDING && st.stack[i] != WAITS) i--;
  return i;
}

void st_told(const SkNote *note) {
  const SkItem *it = &note->it;
  int i = its();
  if (!i || memcmp(it->id, st.it.id, sizeof it->id)) { // it went while they looked at something else
    st.news |= note->said == SK_SAID_PEN || pb_outbox()->lost_n;
    if (st.news && browses()) unheard(false);
    return;
  }
  bool did = note->said == SK_SAID_STORED || note->said == SK_SAID_KNOWN || note->said == SK_SAID_DONE;
  Screen s = DONE;
  asks(it);
  st.said = note->said;
  if (note->said == SK_SAID_PEN) {
    s = PEN;
  } else if (!did) {
    s = LOST;
  } else if (it->what == SK_ASK_MUTE && it->act == SK_MUTE_DO_MUTE && did) {
    s = MUTE;
  }
  if (i < st.n - 1) { // an alert is over it: what became of it is there when they come back
    st.stack[i] = s;
    if (s == MUTE) leaves(i); // they may be choosing another one now; this one stands on Now and in the list
    return;
  }
  if (s == MUTE) {
    st.side = it->side;
    st.muted = true;
    st.until = it->min ? it->pressed + it->min * 60 : SK_NEVER;
    for (unsigned l = 0; l < sizeof s_lengths; l++) {
      if (s_lengths[l] == it->min) st.length = l;
    }
  }
  swap(s, MOVE_IN);
}

static void drop(Screen s) {
  for (int i = st.n - 1; i > 0; i--) {
    if (st.stack[i] == s) leaves(i);
  }
}

void st_rang(uint8_t kinds) {
  st.kinds |= kinds;
  st.left &= ~kinds;
  drop(REST); // of the one before
  by_itself(ALERT); // over a dose being chosen from the one before, too
}

void st_changed(void) {
  as_the_phone();
  const SkItem *it = its() ? sk_outbox_find(pb_outbox(), st.it.id) : NULL;
  if (it) {
    st.it = *it; // it may wait for something else now
  } else if (its() && st.it.what == SK_ASK_ENTRY) { // its answer was lost, the dose wasn't: the phone's list has it
    static SkNote note;
    note = (SkNote){SK_SAID_KNOWN, st.it};
    st_told(&note);
  }
  if (st_top() == LOST && st.said != SK_NOTHING && st.it.what == SK_ASK_ENTRY && lost_at() < 0) home(); // logged on the phone, after all
  if (st_top() == LIST && bare() && !st_waits()) home(); // its last row has left
  if (!pb_data()->any) return;
  uint16_t rings = pb_ring_kinds();
  Screen top = st_top();
  st.left &= rings;
  st.kinds = rings;
  if (!rings) {
    drop(REST);
    drop(ALERT);
    if (st_top() != top) { // over, or answered on the phone
      st.since = st_ms();
      st.guard = GUARD_MS;
      st.move = MOVE_OUT;
      if (st.by_phone && st.n == 1) st.exit = true; // not from a dose being chosen or on its way
    }
  } else if (browses() && !st.touched) {
    unheard(false); // opened a moment ago, and this is the first the phone says
  }
  uint8_t side;
  int32_t until;
  // unmuted on the phone; not by the payload that was on its way before the answer
  if (top == MUTE && st.muted && st_ms() - st.since > ANSWER_WITHIN_MS && !st_mute(&side, &until)) home();
  if (st.news && browses()) unheard(false); // the alert it waited for is over
}

// a list, an amount or how long to mute, that nobody goes on with
static bool choosing(void) {
  Screen s = st_top();
  return (s == LIST || s == AMOUNT || s == REST || (s == MUTE && !st.muted)) && !st.hold;
}
// the phone's question stays, but not half an answer to it
static bool answering(void) { return st_top() == PEN && st.pen >= 0; }
// ms until it ends. An alert's own time over it doesn't count: the minute begins anew when it is seen again
static uint32_t left(void) {
  uint32_t t = st_ms(), shown = t - st.since, pressed = t - st.pressed, idle = shown < pressed ? shown : pressed;
  return idle < LEFT_MS ? LEFT_MS - idle : 0;
}

void st_time(void) {
  if ((choosing() || answering()) && !left()) {
    if (answering()) st.pen = -1;
    while (choosing()) back(); // to the glucose, or the alert it began at
    return;
  }
  uint32_t ms = st_ms() - st.since;
  switch (st_top()) {
    case AMOUNT:
      if (st.hold == HOLD_FULL) {
        hold_ends();
        s_press = true; // the hold brings it
        goes(pb_send_entry(st.kind, st.tenths, time(NULL) - st.ago * 60), SK_ASK_ENTRY, 0);
        s_press = false;
      }
      break;
    case SENDING:
      if (!sends(&st.it) || ms >= ANSWER_WITHIN_MS) {
        const SkItem *it = sk_outbox_find(pb_outbox(), st.it.id);
        if (it) {
          st.it = *it;
          swap(WAITS, MOVE_NONE);
        } else {
          home();
        }
      }
      break;
    case DONE:
      if (ms >= (undoable() || (st.it.what == SK_ASK_ENTRY && !st.gone) ? UNDO_MS : SAID_MS)) home();
      break;
    case MUTE:
      if (!st.muted) break;
      if (st.until != SK_NEVER && time(NULL) >= st.until) home();
      if (st.by_phone && ms >= UNDO_MS) st.exit = true;
      break;
    default:
      break;
  }
}

uint32_t st_wants(void) {
  if (choosing() || answering()) return left() + 1;
  switch (st_top()) {
    case AMOUNT:
      return 33; // held
    case SENDING:
      return 300;
    case DONE:
      return 200;
    case MUTE:
      return st.muted ? 1000 : 0;
    default:
      return 0;
  }
}
#endif
