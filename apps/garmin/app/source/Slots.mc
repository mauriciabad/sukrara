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
            var v = value(p, now);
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

    // "175", "9.7", "LO", "HI"; "---" when old, with no reading, or while the sensor warms up
    function value(p as Dictionary?, now as Number) as String {
        var old = oldAt(p);
        if (old == null || now >= old) {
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
// when the complications must turn "---", phone or not; never sooner than 5 min after the last temporal run (Garmin's
// floor). With nothing to turn old, 5 min after this run. While the pushes don't come the fetch keeps its rhythm this
// way too: each run asks the phone, and the reading it brings turns old 5 min after the one before it. (A run in between
// would only put off, by Garmin's floor, the one that must take the old value away.)
(:background)
module Expiry {
    const EVERY_S = LinkBackground.FETCH_EVERY_S;

    // [oldAt]: when the kept reading turns old on the watch clock (Slots.oldAt)
    function next(lastRun as Number?, oldAt as Number?, now as Number) as Number {
        var at = oldAt != null && oldAt > now ? oldAt : now + EVERY_S;
        var floor = lastRun != null ? lastRun + EVERY_S : 0;
        return at > floor ? at : floor;
    }

    // THE REGISTRATION: what a background run or the app's start registers, given what's registered [reg]
    // (LinkBackground.registered: null, -1 the Duration, a Moment's epoch), the last temporal run, when the reading
    // turns old and now. The tries in order, each a Moment's epoch or -1 for the 5-minute Duration; none = the right Moment
    // stands. A Moment runs once, so the background is never left without one: the expiry; when the watch refuses it
    // (within 5 min of its own last run, which it doesn't always tell: null once the app started) 5 min from now, which
    // no past run is within; last the Duration, which repeats on its own (#217).
    function plan(reg as Number?, lastRun as Number?, oldAt as Number?, now as Number) as Array<Number> {
        var at = next(lastRun, oldAt, now);
        if (reg != null && reg == at) {
            return [] as Array<Number>;
        }
        return (at == now + EVERY_S ? [at, -1] : [at, now + EVERY_S, -1]) as Array<Number>;
    }

    function schedule(now as Number, oldAt as Number?) as Void {
        var last = Background.getLastTemporalEventTime();
        var tries = plan(LinkBackground.registered(), last != null ? last.value() : null, oldAt, now);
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
