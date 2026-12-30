// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Toybox.Application;
import Toybox.Lang;
import Toybox.Time;
import Toybox.Time.Gregorian;
import Toybox.WatchUi;

// app.js's INPUT `d` (SPEC §2), from the app's stored payload and the watch clock: what every screen draws from. The
// reference's data() makes it from a made-up day; here AppInput.build makes it from what the phone sent.
(:glance)
class AppData {
    var now as Number = 0; // the watch clock it was built at (epoch s)
    var sent as Boolean = false; // the phone ever sent this app anything
    // a payload of another version (Link.update, docs/48): the app to update, "app" (this one) or "phone" (Sukrara on
    // the phone); null = none. The payload is then its glucose alone
    var update as String? = null;
    var g as Number? = null; // the newest reading, mg/dL (39 LO, 401 HI); null = none
    var rate as Float? = null; // mg/dL/min; null = no trend (and LO / HI)
    var deg as Float = 0.0; // the arrow's rotation (negative = up)
    var doubled as Boolean = false;
    var age as Float = 0.0; // minutes since the reading
    var old as Boolean = false; // struck through (SukraraFace.oldAt: Sukrara on the phone decides when)
    var readAt as String = ""; // the reading's time, "20:38"
    var unit as String = "mgdl";
    var bands as Array = [54, 70, 140, 180, 250, 300] as Array;
    var hm as Array = [] as Array; // the history's minutes before now, oldest first (the reading last)
    var hv as Array = [] as Array; // their mg/dL, null = a gap
    var trm as Array = [] as Array; // the treatments of the window: minutes before now, kind, amount
    var trk as Array = [] as Array;
    var tra as Array = [] as Array;
    var pill as Array? = null; // [kind, text, filled, icon]
    var clock as String = "";
    var clockH as Float = 0.0; // the local clock in hours (the chart's hour labels)
    var sensorState as String = "none"; // Link.inputs' sensor: none, warmup, ok, ending, ended
    var sensorDays as Number? = null; // days left
    var readyAt as String = ""; // warming up: when it's ready
    var warm as Float = 0.0; // warming up: the share done
    // the card's places in priority: ["ring", m item] / ["last", k, minutes] / ["iob", "2.4", old, minutes since the
    // pump's data] / ["mode", kind, word] (a pump's, docs/54 P3)
    var slots as Array = [] as Array;
    var hours as Number = 12; // the chart's window (ds.hours)
    var side as Boolean = true; // the % column (ds.side)
    var ro as Array = [2, 3, 1, 0, 4, 5] as Array; // the rings' band order
    var order as Array = ["rapid", "long", "carbs"] as Array; // the kinds' order (log.order)

    function initialize() {}

    function band(v as Numeric) as String {
        return AppMath.band(v, bands);
    }

    // the value's colour: grey when old, else its band's
    function valColour() as Number {
        return old ? AppMath.GREY : AppMath.pal(band(g as Number));
    }

    function noValue() as Boolean {
        return g == null || age >= 20 || sensorState.equals("warmup");
    }
}

(:glance)
module AppInput {
    function hm(t as Number) as String {
        var c = Gregorian.info(new Time.Moment(t), Time.FORMAT_SHORT);
        return (c.hour as Number) + ":" + (c.min as Number).format("%02d");
    }

    // The glance's input (AppGlance): from its own copy alone (GlanceCopy), never the full payload. Without a copy (an
    // install over another build's storage, until the background's next run or the app's view writes one:
    // GlanceCopy.heal) the phone has still sent before when the link keeps its time: "No readings" until then, not
    // "Waiting for your phone".
    function glance(now as Number) as AppData {
        Link.use(GlanceCopy.load());
        var d = build(now, false);
        // the input holds what the layout needs: the copy goes before the display list is made
        Link.use(null);
        if (!d.sent && Application.Storage.getValue(Link.SENT) instanceof Number) {
            d.sent = true;
        }
        return d;
    }

    // [hist]: with the history (the widget page's chart and % column; the glance and the lists leave it out: the
    // glance has 64 KB)
    function build(now as Number, hist as Boolean) as AppData {
        var d = new AppData();
        d.now = now;
        var c = Gregorian.info(new Time.Moment(now), Time.FORMAT_SHORT);
        d.clock = hm(now);
        d.clockH = (c.hour as Number) + (c.min as Number) / 60.0 + (c.sec as Number) / 3600.0;
        var p = Link.payload();
        var x = Link.inputs(now);
        d.update = Link.update();
        if (p == null || x == null) {
            return d;
        }
        d.sent = true;
        var t = now + Link.skew;
        var u = p.get("unit");
        d.unit = u instanceof String ? u : "mgdl";
        var b = p.get("bands");
        if (b instanceof Array && b.size() == 6) {
            d.bands = b;
        }
        var g = p.get("g");
        if (g instanceof Dictionary) {
            var gt = g.get("t") as Number;
            d.g = g.get("v") as Number;
            var r = g.get("rate");
            d.rate = r != null && (d.g as Number) >= 40 && (d.g as Number) <= 400 ? (r as Numeric).toFloat() : null;
            var deg = g.get("deg");
            d.deg = deg != null ? (deg as Numeric).toFloat() : 0.0;
            d.doubled = x.doubled;
            d.age = ((t - gt) < 0 ? 0 : (t - gt)) / 60.0;
            d.old = x.freshness >= SukraraFace.STRUCK;
            d.readAt = hm(gt - Link.skew);
            if (hist) {
                // the history's slots: every 5 min for 12 h, then every 10 (SukraraFace.slotMin)
                var h = x.history;
                var n = h.size();
                for (var i = 0; i < n; i++) {
                    d.hm.add(d.age + SukraraFace.slotMin(n - i));
                    d.hv.add(h[i]);
                }
            }
            d.hm.add(d.age);
            d.hv.add(d.g);
        }
        var tx = p.get("tx");
        if (tx instanceof Dictionary) {
            var tt = tx.get("t") as Array;
            var tk = tx.get("k") as Array;
            var ta = tx.get("a") as Array;
            for (var i = 0; i < tt.size(); i++) {
                d.trm.add((t - (tt[i] as Number)) / 60.0);
                d.trk.add(tk[i]);
                d.tra.add(ta[i]);
            }
        }
        pill(d, x);
        d.sensorState = x.sensor;
        var left = x.sensorLeft;
        if (left != null) {
            d.sensorDays = (left / 24.0 + 0.5).toNumber();
        }
        d.warm = x.warm != null ? x.warm as Float : 0.0;
        if (x.readyAt != null) {
            d.readyAt = hm(x.readyAt as Number);
        }
        var ds = p.get("ds");
        if (ds instanceof Dictionary) {
            var hrs = ds.get("hours");
            d.hours = hrs instanceof Number ? hrs : 12;
            d.side = ds.get("side") != false;
        }
        var ro = p.get("ro");
        if (ro instanceof Array && ro.size() == 6) {
            d.ro = ro;
        }
        var log = p.get("log");
        if (log instanceof Dictionary && log.get("order") instanceof Array) {
            d.order = log.get("order") as Array;
        }
        slots(d, p, t, x);
        return d;
    }

    // the pill (Aura's): Sukrara's need while out of range, or what holds it (quiet, muted) with the time left
    function pill(d as AppData, x as SukraraFace.Reading) as Void {
        if (d.g == null || d.old) {
            return;
        }
        var bk = d.band(d.g as Number);
        var out = !bk.equals("tight") && !bk.equals("target");
        var low = bk.equals("veryLow") || bk.equals("low");
        var st = x.status;
        var lf = x.left;
        var left = lf instanceof Number ? Durations.short(lf, " ") : AppWords.muted();
        var k = low ? "carbs" : "rapid";
        if ("auto".equals(st) && out) {
            d.pill = [k, low ? AppWords.carbs() : AppWords.insulin(), true, k];
        } else if (("quiet".equals(st) || "muted".equals(st)) && out) {
            d.pill = [k, left, false, "bellPause"];
        } else if ("muted".equals(st)) {
            d.pill = ["note", left, false, "bellOff"];
        }
    }

    // the card's places in priority (SPEC §4.1, §8): the main metric; the last treatment (never dimmed) when one is
    // still ahead, else what the card's last place shows meanwhile (`else`); then the other metrics. A pump's (the
    // card's pump card, docs/54 P3): its active insulin, its state, the last treatment, then the metrics
    function slots(d as AppData, p as Dictionary, t as Number, x as SukraraFace.Reading) as Void {
        var m = p.get("m");
        var list = m instanceof Array ? m : [] as Array;
        var pump = x.pumpAt != null;
        if (pump) {
            if (x.iob != null) {
                d.slots.add(["iob", SukraraFace.units(x.iob as Float), x.iobOld, (x.now - (x.pumpAt as Number)) / 60]);
            }
            if (x.mode != null) {
                d.slots.add(["mode", x.mode, x.modeWord]);
            }
        }
        if (list.size() > 0) {
            // the main metric is never dimmed: the phone's `dim` is for the places after it (#250: the 1-day ring
            // came grey; on the phone it's in colour)
            (list[0] as Dictionary).remove("dim");
            if (!pump) {
                d.slots.add(["ring", list[0]]);
            }
        }
        var step = SukraraFace.treatment(p, t);
        var items = step != null ? step.get("items") : null;
        if (items instanceof Array && items.size() > 0) {
            var it = items[0] as Dictionary;
            d.slots.add(["last", it.get("k"), (t - (it.get("t") as Number)) / 60]);
        } else if (!pump) {
            var e = p.get("else");
            if (e instanceof Dictionary && e.get("v") != null) {
                d.slots.add(["ring", e]);
            }
        }
        if (pump && list.size() > 0) {
            d.slots.add(["ring", list[0]]);
        }
        for (var i = 1; i < list.size(); i++) {
            d.slots.add(["ring", list[i]]);
        }
    }
}

// the words the screens draw (strings.xml, en / es)
(:glance)
module AppWords {
    function s(id as ResourceId) as String {
        return WatchUi.loadResource(id) as String;
    }

    function now() as String {
        return s(Rez.Strings.WNow);
    }

    function carbs() as String {
        return s(Rez.Strings.WCarbs);
    }

    function insulin() as String {
        return s(Rez.Strings.WInsulin);
    }

    function muted() as String {
        return s(Rez.Strings.WMuted);
    }
}
