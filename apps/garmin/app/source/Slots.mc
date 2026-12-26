// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Toybox.Application;
import Toybox.Background;
import Toybox.Complications;
import Toybox.Lang;
import Toybox.Time;

// THE COMPLICATIONS the app publishes for any face (contracts/watchface/app/SPEC.md §10, resources/complications):
// index = the complication id in resources/complications/complications.xml, stable across versions. Values are Strings
// of Latin letters and digits only (Garmin's advice; the system fonts draw no arrows: the trend is in CGM-GB-data's
// ranges). Published from the background on every run (faces update with the app closed) and, guarded, from the app.
(:background)
module Slots {
    // the slot table: id → what it publishes (the long labels are CGM+ GB's for the glucose ones, so its faces find them)
    const VALUE = 0; // CGM-GB-value: the value
    const DATA = 1; // CGM-GB-data: the value; ranges [unit, trend, low, high, very low, very high, time, old, too old]
    const GRAPH = 2; // CGM-GB-graph: the value; ranges 288 values, 5 min apart, newest first, 0 = none
    const LOG = 3; // Sukrara log: the watch's last treatment (SPEC §8), or "Log"
    const TOO_OLD_S = 1200;
    const GRAPH_N = 288;

    function publish(now as Number) as Void {
        if (!(Toybox has :Complications) || !(Complications has :updateComplication)) {
            return;
        }
        var p = Link.payload();
        try {
            var v = value(p, now, Expiry.coming(now));
            Complications.updateComplication(VALUE, {:value => v});
            Complications.updateComplication(DATA, {:value => v, :ranges => data(p, now)});
            Complications.updateComplication(GRAPH, {:value => v, :ranges => graph(p)});
            Complications.updateComplication(LOG, {:value => log(p, now, logShows())});
        } catch (e) {
            // a watch that refuses a publish (docs/47 §3: reported once in the simulator): the next run tries again
        }
    }

    // the reading's time on the watch clock, null = none
    function readAt(p as Dictionary?) as Number? {
        var g = p != null ? p.get("g") : null;
        return g instanceof Dictionary ? (g.get("t") as Number) - Link.skew : null;
    }

    // when it turns old, on the watch clock (SukraraFace.oldAt: Sukrara on the phone decides it), null = none
    function oldAt(p as Dictionary?) as Number? {
        var g = p != null ? p.get("g") : null;
        return g instanceof Dictionary ? SukraraFace.oldAt(g) - Link.skew : null;
    }

    // "175", "9.7", "LO", "HI"; "---" when old, with no reading, while the sensor warms up, or when the run that would
    // take it away ([next], Expiry.coming) comes too long after it turns old: nothing else on that face says its age
    function value(p as Dictionary?, now as Number, next as Number) as String {
        var at = readAt(p);
        var old = oldAt(p);
        if (at == null || old == null || now >= old || next > Expiry.until(at, old)) {
            return "---";
        }
        var x = Link.inputs(now);
        var s = x != null ? x.sensor : null;
        if ("warmup".equals(s) || "almost".equals(s)) {
            return "---";
        }
        return Glucose.value((p as Dictionary).get("g").get("v") as Number, unitOf(p));
    }

    function unitOf(p as Dictionary?) as String {
        var u = p != null ? p.get("unit") : null;
        return u instanceof String ? u : "mgdl";
    }

    // CGM+ GB's trend code from THE trend's band (−3 … 3): 0 none, 1 doubled up … 4 flat … 7 doubled down, 9 LO / HI
    function trend(g as Dictionary?) as Number {
        if (g == null) {
            return 0;
        }
        var v = g.get("v") as Number;
        if (v < 40 || v > 400) {
            return 9;
        }
        var b = g.get("band");
        return b instanceof Number ? 4 - b : 0;
    }

    function data(p as Dictionary?, now as Number) as Array<Float> {
        var unit = unitOf(p);
        var b = p != null && p.get("bands") instanceof Array ? p.get("bands") as Array : [55, 70, 140, 180, 250, 300];
        var at = readAt(p);
        var old = oldAt(p);
        return [unit.equals("mmol") ? 1.0 : 0.0, trend(p != null ? p.get("g") as Dictionary? : null).toFloat(),
            Glucose.inUnit(b[1] as Number, unit), Glucose.inUnit(b[3] as Number, unit), Glucose.inUnit(b[0] as Number, unit),
            Glucose.inUnit(b[4] as Number, unit), at != null ? earlier(at) : 0.0, old != null ? earlier(old) : 0.0,
            at != null ? earlier(at + TOO_OLD_S) : 0.0] as Array<Float>;
    }

    // An epoch second as CGM+ GB's Float: the largest 32-bit Float not after [t] (exact only to 128 s there), so a
    // face marks a value old early, never late, and its age is never younger than the truth (never old as current).
    function earlier(t as Number) as Float {
        var e = 0;
        var v = t;
        while (v >= 16777216) {
            v = v >> 1;
            e += 1;
        }
        return ((t >> e) << e).toFloat();
    }

    // the last 24 h every 5 min, newest first: the reading, then the history from its end; 0 = no reading there. The
    // history is every 5 min for 12 h, then every 10 (SukraraFace.slotMin): a 5-min mark between two of those is their
    // mean (the line a graph draws through them), 0 beside a gap
    function graph(p as Dictionary?) as Array<Float> {
        var out = new [GRAPH_N] as Array<Float>;
        var unit = unitOf(p);
        var g = p != null ? p.get("g") : null;
        var h = g instanceof Dictionary ? SukraraFace.readings((p as Dictionary).get("hist")) : [] as Array;
        var n = h.size();
        for (var i = 0; i < GRAPH_N; i++) {
            var v = null;
            if (i == 0) {
                v = g instanceof Dictionary ? g.get("v") : null;
            } else if (i <= SukraraFace.HIST_FINE) {
                v = n - i >= 0 ? h[n - i] : null;
            } else {
                // slot k of the 10-min part is 5 × (2k − 144) min back: mark i is slot (i + 144) / 2, or between two
                var k = (i + SukraraFace.HIST_FINE) / 2;
                var a = n - k >= 0 ? h[n - k] : null;
                if ((i + SukraraFace.HIST_FINE) % 2 == 0) {
                    v = a;
                } else {
                    var b = n - k - 1 >= 0 ? h[n - k - 1] : null;
                    v = a instanceof Number && b instanceof Number ? (a + b) / 2.0 : null;
                }
            }
            out[i] = v instanceof Number || v instanceof Float ? Glucose.inUnit(v, unit) : 0.0;
        }
        return out;
    }

    // what the Log complication shows (the watch setting Log complication shows: since / amount / both)
    function logShows() as String {
        var spec = SettingsSpec.LOG_SLOT();
        var i = null;
        try {
            i = Application.Properties.getValue(spec[0] as String);
        } catch (e) {
            i = null;
        }
        var values = spec[1] as Array<String>;
        return i instanceof Number && i >= 0 && i < values.size() ? values[i] : spec[2] as String;
    }

    // THE WATCH'S LAST TREATMENT (SPEC §8, the card's own rule: payload `last`): the first step of the chain still
    // ahead at the phone's time, its first item {k, a, t, m}; null = none
    function last(p as Dictionary?, now as Number) as Dictionary? {
        if (p == null) {
            return null;
        }
        var step = SukraraFace.treatment(p, now + Link.skew);
        var items = step != null ? step.get("items") : null;
        return items instanceof Array && items.size() > 0 ? items[0] as Dictionary : null;
    }

    // the Log complication: [shows] since "1h 5m", amount "4.5u", both "4.5u 1h5m"; "Log" without a last treatment
    function log(p as Dictionary?, now as Number, shows as String) as String {
        var it = last(p, now);
        if (it == null) {
            return "Log";
        }
        var a = Outbox.amount(it.get("k") as String, (it.get("a") as Numeric).toFloat())
            + ("carbs".equals(it.get("k")) ? "g" : "u");
        var since = now + Link.skew - (it.get("t") as Number);
        if (shows.equals("amount")) {
            return a;
        }
        if (shows.equals("both")) {
            return a + " " + Durations.short(since, "");
        }
        return Durations.short(since, " ");
    }
}

// Sukrara's short durations: "12m", "1h 5m", "7h" (minutes, then hours and minutes; [gap] between them)
(:background :glance)
module Durations {
    function short(s as Number, gap as String) as String {
        var m = (s < 0 ? 0 : s) / 60;
        if (m < 60) {
            return m + "m";
        }
        return (m / 60) + "h" + (m % 60 == 0 ? "" : gap + (m % 60) + "m");
    }
}

// THE EXPIRY (SPEC §10: never old as current): the next background run is when the reading turns old (Slots.oldAt),
// when the complications must turn "---", phone or not. With nothing to turn old, 5 min after this run. Garmin's floor (5
// min after the last temporal run) can hold it back. While the pushes come that never matters; while they are lost it is
// every run, and the value would stand there old until then:
// - a source every minute: it does, 1 to 3 min. No better time exists;
// - a source every 5 minutes: the runs keep in step with it. A run at the second its reading turns old finds the next one
//   just in, which turns old 5 min later, when the next run may come. Out of step (the first run after a start; runs that
//   each start a second late, after an hour) the value may stand a minute old; further out it is "---" at once, and the
//   run waits for the next time in step.
(:background)
module Expiry {
    const EVERY_S = LinkBackground.FETCH_EVERY_S;
    const SLOW_S = 420; // a source every 5 minutes: its readings turn old after 7 to 8 min, the others' after 5
    const LATE_S = 60; // how long such a source's value may stand once old
    const OLDEST_S = 600; // how old the others' may get there

    function slow(readAt as Number, oldAt as Number) as Boolean {
        return oldAt - readAt >= SLOW_S;
    }

    // the last second a reading's value may stand in a complication: a run that comes later comes too late
    function until(readAt as Number, oldAt as Number) as Number {
        return slow(readAt, oldAt) ? oldAt + LATE_S : readAt + OLDEST_S;
    }

    // The next run, given the last temporal one, the kept reading's time and when it turns old, all on the watch clock.
    function next(lastRun as Number?, readAt as Number?, oldAt as Number?, now as Number) as Number {
        var floor = lastRun != null ? lastRun + EVERY_S : now;
        var at = now + EVERY_S;
        if (readAt != null && oldAt != null) {
            if (slow(readAt, oldAt)) {
                // the first of oldAt, + 5 min, + 10 min … that is ahead and that the floor lets run within LATE_S
                var from = floor - LATE_S > now ? floor - LATE_S : now + 1;
                at = oldAt >= from ? oldAt : oldAt + (from - oldAt + EVERY_S - 1) / EVERY_S * EVERY_S;
            } else if (oldAt > now) {
                at = oldAt;
            }
        }
        return at > floor ? at : floor;
    }

    // THE REGISTRATION: what a background run or the app's start registers, given what's registered [reg]
    // (LinkBackground.registered: null, -1 the Duration, a Moment's epoch), and next()'s. The tries in order, each a
    // Moment's epoch or -1 for the 5-minute Duration; none = the right Moment stands, or an earlier one while the
    // reading is old already (the app opened just before it: the old value goes when it was to). A Moment runs once, so
    // the background is never left without one: the expiry; when the watch refuses it (within 5 min of its own last
    // run, which it doesn't always tell: null once the app started) 5 min from now, which no past run is within; last
    // the Duration, which repeats on its own (#217).
    function plan(reg as Number?, lastRun as Number?, readAt as Number?, oldAt as Number?, now as Number) as Array<Number> {
        var at = next(lastRun, readAt, oldAt, now);
        if (reg != null && (reg == at || (reg > now && reg < at && (oldAt == null || oldAt <= now)))) {
            return [] as Array<Number>;
        }
        return (at == now + EVERY_S ? [at, -1] : [at, now + EVERY_S, -1]) as Array<Number>;
    }

    // when the next run comes at the latest, as registered: the Moment, or within 5 min
    function coming(now as Number) as Number {
        var reg = LinkBackground.registered();
        return reg != null && reg >= now ? reg : now + EVERY_S;
    }

    // [p]: the payload kept
    function schedule(now as Number, p as Dictionary?) as Void {
        var last = Background.getLastTemporalEventTime();
        var tries = plan(LinkBackground.registered(), last != null ? last.value() : null, Slots.readAt(p), Slots.oldAt(p), now);
        Trace.log("expiry: last run " + (last != null ? last.value() : "none") + ", registers " + tries);
        for (var i = 0; i < tries.size(); i++) {
            var t = tries[i];
            try {
                Background.registerForTemporalEvent(t == -1 ? new Time.Duration(EVERY_S) : new Time.Moment(t));
            } catch (e) {
                // refused: the next try
                Trace.log("expiry: " + t + " refused, " + e.getErrorMessage());
            }
            if (!LinkBackground.stale(LinkBackground.registered(), now)) {
                return;
            }
        }
    }
}
